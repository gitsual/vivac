package dev.vivac.launcher.core

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.vivac.launcher.apps.AppSource
import dev.vivac.launcher.apps.InstalledApp
import dev.vivac.launcher.campamento.Dock
import dev.vivac.launcher.campamento.DockSlot
import dev.vivac.launcher.campamento.Home
import dev.vivac.launcher.campamento.HomeChange
import dev.vivac.launcher.campamento.Board
import dev.vivac.launcher.campamento.Shelved
import dev.vivac.launcher.petate.AppMenu
import dev.vivac.launcher.petate.MenuEntry
import dev.vivac.launcher.widgets.WidgetOption

enum class Screen { CAMPAMENTO, PETATE }

/** Where an app sits on the home screen, as a drag sees it: picked up from one zone, dropped in another. */
sealed interface Zone {
    data object Dock : Zone
    data object Via : Zone
    data class Ladera(val page: Int) : Zone
    /** Not on the home screen yet (dragged in from the Petate). */
    data object Petate : Zone
}

/** The two answers Android sends back while placing a widget. */
enum class WidgetStep { BIND, CONFIGURE }

data class OpenMenu(val app: InstalledApp, val entries: List<MenuEntry>, val canReadShortcuts: Boolean)

data class PlacedLabel(val id: Int, val label: String)

/**
 * vivac's state and decisions, free of Android: what is on screen, the layout you chose,
 * and what happens when you tap, long-press or come back from a system dialog.
 */
class Launcher(
    private val source: AppSource,
    private val store: Store,
    private val actions: Actions,
    private val widgets: WidgetHost,
    /** The widget id waiting for the bind dialog or its setup screen, restored after process death. */
    pendingWidget: Int = -1,
    /** The home page that widget goes to once it is ready. */
    pendingPage: Int = 0,
) {
    var apps by mutableStateOf(emptyList<InstalledApp>()); private set
    var home by mutableStateOf(Home.decode(store.get(KEY_DOCK), store.get(KEY_PINNED), store.get(KEY_HIDDEN))); private set
    var board by mutableStateOf(loadBoard()); private set
    /** The home page in view: 0 is the Campamento, 1 onwards the laderas. */
    var currentPage by mutableStateOf(0); private set
    /** The widget whose card is open (after a long press on it). */
    var widgetMenu by mutableStateOf<Int?>(null); private set
    var screen by mutableStateOf(Screen.CAMPAMENTO); private set
    var focusSearch by mutableStateOf(false); private set
    var menu by mutableStateOf<OpenMenu?>(null); private set
    /** The page whose menu is open (long press on its background), or null. */
    var campMenu by mutableStateOf<Int?>(null); private set
    var picker by mutableStateOf<List<WidgetOption>?>(null); private set
    /** Widgets show their handles for resizing, moving and removing. */
    var editing by mutableStateOf(false); private set
    var pendingWidget = pendingWidget; private set
    var pendingPage = pendingPage; private set
    /** "Último largo": what you opened through vivac, newest first. vivac's own history, no usage permission. */
    var recent by mutableStateOf(store.get(KEY_RECENT).orEmpty().split(",").filter { it.isNotBlank() }); private set

    fun refresh() {
        apps = source.installed()
        // An empty list means Android is not ready (e.g. right after boot), not that every app is gone:
        // never let that wipe the dock and pins.
        if (apps.isNotEmpty()) {
            val installed = apps.map { it.packageName }.toSet()
            val kept = home.keepOnly(installed)
            if (kept != home) apply(HomeChange(kept))
            if (recent.any { it !in installed }) saveRecent(recent.filter { it in installed })
            board.keepApps(installed).takeIf { it != board }?.let(::saveBoard)
        }
    }

    /** Hidden apps never reach the Campamento (dock, pins); only the Petate's "Ocultas" shows them. */
    fun visibleApps(): List<InstalledApp> {
        val hidden = home.hidden.toSet()
        return apps.filter { it.packageName !in hidden }
    }

    /** The dock as it is on screen: your choice, or the default favourites until you edit it. */
    fun shownDock(): List<String> =
        Dock.pick(visibleApps().map { it.packageName }.toSet(), home.dock, home.dockChosen).filterIsInstance<DockSlot.App>().map { it.packageName }

    fun openPetate(search: Boolean) {
        focusSearch = search
        screen = Screen.PETATE
    }

    fun openApp(packageName: String) {
        actions.open(packageName)
        saveRecent((listOf(packageName) + (recent - packageName)).take(RECENT_MAX))
    }

    fun openFromPetate(packageName: String) {
        openApp(packageName)
        screen = Screen.CAMPAMENTO
    }

    /** The last pitch as the Petate shows it: hidden apps stay out. */
    fun visibleRecent(): List<String> = recent.filter { it !in home.hidden }

    /** Back: out of edit mode, or from the Petate to the camp. False when there was nowhere to go back to. */
    fun back(): Boolean {
        if (editing) {
            editing = false
            return true
        }
        if (screen == Screen.CAMPAMENTO) return false
        screen = Screen.CAMPAMENTO
        return true
    }

    /** Pressing Home while vivac is in front: close whatever is open and return to the camp. */
    fun onHomePressed() {
        menu = null
        campMenu = null
        picker = null
        widgetMenu = null
        editing = false
        currentPage = 0
        screen = Screen.CAMPAMENTO
    }

    fun openMenu(packageName: String) {
        val app = apps.find { it.packageName == packageName } ?: return
        val entries = AppMenu.build(
            actions.shortcuts(packageName),
            app.isSystem,
            inDock = packageName in shownDock(),
            pinned = packageName in home.pinned,
            hidden = packageName in home.hidden,
            onLadera = packageName in board.apps,
        )
        menu = OpenMenu(app, entries, actions.canReadShortcuts())
    }

    fun dismissMenu() { menu = null }

    fun pick(entry: MenuEntry) {
        val app = menu?.app ?: return
        menu = null
        val pkg = app.packageName
        when (entry) {
            is MenuEntry.Shortcut -> actions.openShortcut(pkg, entry.shortcut.id)
            is MenuEntry.Dock -> apply(home.copy(dock = shownDock()).toggleDock(pkg))
            is MenuEntry.Pin -> apply(home.togglePin(pkg))
            is MenuEntry.Ladera -> saveBoard(if (entry.onLadera) board.removeApp(pkg) else board.addApp(pkg, ladera()))
            is MenuEntry.Hide -> {
                apply(HomeChange(home.toggleHidden(pkg)))
                if (pkg in home.hidden) saveBoard(board.removeApp(pkg))
            }
            MenuEntry.Info -> actions.info(pkg)
            MenuEntry.Uninstall -> actions.uninstall(pkg)
        }
    }

    /** Long press on a page's background: its menu, acting on that page. */
    fun openCampMenu(page: Int = currentPage) {
        showPage(page)
        campMenu = currentPage
    }

    fun dismissCampMenu() { campMenu = null }

    /** The widgets on the page whose menu is open (else the one in front), named for the menu. */
    fun placedWidgets(): List<PlacedLabel> = board.pages[campMenu ?: currentPage].ids.map { PlacedLabel(it, widgets.label(it)) }

    fun widgetLabel(id: Int): String = widgets.label(id)

    fun showPicker() {
        pendingPage = campMenu ?: currentPage
        campMenu = null
        picker = widgets.options()
    }

    /** A new, empty ladera at the end, shown straight away. */
    fun newPage() {
        campMenu = null
        saveBoard(board.addPage())
        currentPage = board.pages.lastIndex
    }

    /** Takes a ladera away with its widgets (never the Campamento) and shows the page before it. */
    fun removePage(index: Int) {
        campMenu = null
        val (next, freed) = board.removePage(index)
        if (next === board) return
        freed.forEach(widgets::delete)
        saveBoard(next)
        currentPage = index - 1
    }

    fun startEditing() {
        campMenu = null
        editing = true
    }

    fun finishEditing() { editing = false }

    fun dismissPicker() { picker = null }

    fun allowDots() {
        campMenu = null
        actions.notificationAccess()
    }

    /** Placing a widget: allocate an id, get the bind permission if needed, then its configuration if it has one. */
    fun addWidget(option: WidgetOption) {
        picker = null
        val id = widgets.allocate()
        pendingWidget = id
        if (widgets.bindIfAllowed(id, option)) afterBind(id) else widgets.requestBind(id, option)
    }

    fun onWidgetResult(step: WidgetStep, ok: Boolean) {
        val id = pendingWidget
        if (id == -1) return
        when {
            !ok -> { widgets.delete(id); pendingWidget = -1 }
            step == WidgetStep.BIND -> afterBind(id)
            else -> placeWidget(id)
        }
    }

    /**
     * A dragged app let go over [to] at [index]: it ends up at that place, leaving where it was. A full dock or
     * route refuses it and says why; dropping it where it already was changes nothing.
     */
    fun drop(packageName: String, from: Zone, to: Zone, index: Int) {
        if (from == to && position(packageName, from) == index) return
        val dock = shownDock().toMutableList()
        val pinned = home.pinned.toMutableList()
        var next = board
        when (from) {
            Zone.Dock -> dock.remove(packageName)
            Zone.Via -> pinned.remove(packageName)
            is Zone.Ladera -> if (to !is Zone.Ladera) next = next.removeApp(packageName)
            Zone.Petate -> Unit
        }
        when (to) {
            Zone.Dock -> {
                if (dock.size >= Home.DOCK_MAX) return actions.say("El dock ya tiene ${Home.DOCK_MAX} apps: quita una primero.")
                dock.add(index.coerceIn(0, dock.size), packageName)
            }
            Zone.Via -> {
                if (pinned.size >= Home.PINNED_MAX) return actions.say("La vía ya tiene ${Home.PINNED_MAX} largos: quita uno primero.")
                pinned.add(index.coerceIn(0, pinned.size), packageName)
            }
            is Zone.Ladera -> next = next.insertApp(packageName, to.page, index)
            Zone.Petate -> Unit
        }
        val dockTouched = from == Zone.Dock || to == Zone.Dock
        apply(HomeChange(home.copy(dock = if (dockTouched) dock else home.dock, pinned = pinned, dockChosen = home.dockChosen || dockTouched)))
        if (next != board) saveBoard(next)
    }

    private fun position(packageName: String, zone: Zone): Int = when (zone) {
        Zone.Dock -> shownDock().indexOf(packageName)
        Zone.Via -> home.pinned.indexOf(packageName)
        is Zone.Ladera -> board.pages.getOrNull(zone.page)?.items.orEmpty().indexOfFirst { it is Shelved && it.packageName == packageName }
        Zone.Petate -> -1
    }

    /** The ladera an app goes to: the one in view, else the last one, else a new one. */
    private fun ladera(): Int = currentPage.takeIf { it > 0 } ?: board.pages.lastIndex.takeIf { it > 0 } ?: 1

    /** The pager settled on [page], or the launcher sends you there. */
    fun showPage(page: Int) { currentPage = page.coerceIn(board.pages.indices) }

    fun openWidgetMenu(id: Int) { widgetMenu = id }
    fun dismissWidgetMenu() { widgetMenu = null }

    fun resizeWidget(id: Int, cols: Int, rows: Int) = saveBoard(board.resize(id, cols, rows))

    /** Earlier (-1) or later (+1) among the things on its page. */
    fun reorderWidget(id: Int, delta: Int) = saveBoard(board.reorder(id, delta))

    /** Moves a widget one page back or forth (only to pages that exist) and follows it there. */
    fun shiftWidget(id: Int, by: Int) {
        val next = board.shift(id, by)
        if (next === board) return
        saveBoard(next)
        currentPage = next.pageOf(id)
    }

    /** Sends a widget to [page] (one past the last opens a new ladera) and shows you where it went. */
    fun moveWidget(id: Int, page: Int) {
        widgetMenu = null
        saveBoard(board.moveTo(id, page))
        showPage(board.pageOf(id))
    }

    fun removeWidget(id: Int) {
        widgetMenu = null
        campMenu = null
        widgets.delete(id)
        saveBoard(board.remove(id))
    }

    private fun afterBind(id: Int) {
        if (widgets.needsConfiguring(id)) widgets.requestConfigure(id) else placeWidget(id)
    }

    private fun placeWidget(id: Int) {
        pendingWidget = -1
        val (cols, rows) = widgets.defaultCells(id)
        // The page it was meant for may have gone while its dialogs were open.
        saveBoard(board.add(pendingPage.coerceIn(board.pages.indices), id, cols, rows))
    }

    /**
     * The stored pages. The first time, the old `widgets` list (the Campamento's flat ids, or the laderas'
     * id:page:rows with apps) is moved over and stored the new way. Gone widgets are dropped.
     */
    private fun loadBoard(): Board {
        val raw = store.get(KEY_BOARD)
        val loaded = raw?.let(Board::decode) ?: Board.legacy(store.get(KEY_WIDGETS)) { widgets.defaultCells(it).second }
        val kept = loaded.keep(widgets::exists)
        if (raw == null) store.put(mapOf(KEY_BOARD to kept.encode()))
        return kept
    }

    private fun saveBoard(next: Board) {
        board = next
        store.put(mapOf(KEY_BOARD to next.encode()))
    }

    private fun saveRecent(next: List<String>) {
        recent = next
        store.put(mapOf(KEY_RECENT to next.joinToString(",")))
    }

    private fun apply(change: HomeChange) {
        val next = change.home ?: return actions.say(change.refusal.orEmpty())
        home = next
        store.put(mapOf(KEY_PINNED to next.encodePinned(), KEY_HIDDEN to next.encodeHidden()) + (next.storedDock()?.let { mapOf(KEY_DOCK to it) } ?: emptyMap()))
    }

    companion object {
        const val KEY_DOCK = "dock"
        const val KEY_PINNED = "pinned"
        const val KEY_HIDDEN = "hidden"
        /** Before pages: the Campamento's widget ids "1,2,3", later the laderas' "id:page:rows,@package:page". Read once, to move them over. */
        const val KEY_WIDGETS = "widgets"
        const val KEY_BOARD = "board"
        const val KEY_RECENT = "recent"
        const val RECENT_MAX = 5
    }
}
