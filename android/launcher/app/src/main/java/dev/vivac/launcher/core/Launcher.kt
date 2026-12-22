package dev.vivac.launcher.core

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.vivac.launcher.apps.AppSource
import dev.vivac.launcher.apps.InstalledApp
import dev.vivac.launcher.apps.Profile
import dev.vivac.launcher.campamento.Dock
import dev.vivac.launcher.campamento.Home
import dev.vivac.launcher.campamento.HomeChange
import dev.vivac.launcher.campamento.Placed
import dev.vivac.launcher.campamento.Shelved
import dev.vivac.launcher.campamento.WidgetBoard
import dev.vivac.launcher.pc.SpeechModel
import dev.vivac.launcher.petate.AppMenu
import dev.vivac.launcher.petate.AppShortcut
import dev.vivac.launcher.petate.FoundShortcut
import dev.vivac.launcher.petate.MenuEntry
import dev.vivac.launcher.widgets.WidgetOption

enum class Screen { CAMPAMENTO, PETATE, AJUSTES, AVISOS, SISTEMA, AIRPODS }

/** How apps are drawn: vivac's glyphs (the default), the system's themed icons, the apps' own, or a pack's. */
enum class IconStyle(val title: String) {
    GLYPHS("Glifos de vivac"),
    THEMED("Iconos temáticos"),
    ORIGINAL("Los de cada app"),
    PACK("Pack de iconos"),
}

/** One app's own icon, whatever the general style: vivac's glyph, the app's icon, or one drawable from a pack. */
sealed interface IconOverride {
    data object Glyph : IconOverride
    data object App : IconOverride
    data class Pack(val pack: String, val drawable: String) : IconOverride

    companion object {
        fun encode(o: IconOverride) = when (o) {
            Glyph -> "glyph"
            App -> "app"
            is Pack -> "pack:${o.pack}:${o.drawable}"
        }

        fun decode(raw: String): IconOverride? = when {
            raw == "glyph" -> Glyph
            raw == "app" -> App
            raw.startsWith("pack:") -> raw.removePrefix("pack:").split(":", limit = 2).takeIf { it.size == 2 }?.let { Pack(it[0], it[1]) }
            else -> null
        }
    }
}

/** An installed icon pack (ADW/Nova convention). */
data class IconPackInfo(val packageName: String, val label: String)

/** What a swipe on the camp does, as you choose it in vivac's settings. */
/** How dark the night lies over your wallpaper: light shows more of it, dark keeps the camp quieter. */
enum class Veil(val title: String, val alpha: Float) {
    CLARO("Claro", 0.38f),
    MEDIO("Medio", 0.62f),
    OSCURO("Oscuro", 0.82f),
}

/** The camp's two-finger gestures, each set to any [Gesture] like the swipes. */
enum class TwoFinger(val title: String) {
    PINCH("Pellizcar"),
    TWO_UP("Dos dedos hacia arriba"),
    TWO_DOWN("Dos dedos hacia abajo"),
    ;

    val key get() = "gesture.$name"
    val appKey get() = "gestureApp.$name"
}

enum class Gesture(val title: String) {
    PETATE("Abrir el petate"),
    SEARCH("Buscar"),
    NOTIFICATIONS("Ver los avisos"),
    LOCK("Apagar la pantalla"),
    RECENTS("Ver las apps abiertas"),
    QUICK_SETTINGS("Ajustes rápidos"),
    POWER("Menú de apagado"),
    SCREENSHOT("Hacer una captura"),
    APP("Abrir una app"),
    NOTHING("Nada"),
}

/** Where an app sits on the home screen, as a drag sees it: picked up from one zone, dropped in another. */
sealed interface Zone {
    data object Dock : Zone
    data object Via : Zone
    data class Ladera(val page: Int) : Zone
    /** Not on the home screen yet (dragged in from the Petate). */
    data object Petate : Zone
    /** Into a folder on a ladera (dropped on it). */
    data class Folder(val id: String) : Zone
}

/** The two answers Android sends back while placing a widget. */
enum class WidgetStep { BIND, CONFIGURE }

/** What the at-a-glance widget shows: when the next alarm rings and the next event, each null when there is none. */
data class Glance(val nextAlarm: Long?, val nextEvent: CalendarEvent?)

/** What a flick on an app does: one of its shortcuts, or another app. */
sealed interface Flick {
    data class App(val packageName: String) : Flick
    data class Shortcut(val id: String, val label: String) : Flick

    fun encode(): String = when (this) {
        is App -> "app:$packageName"
        is Shortcut -> "shortcut:" + java.net.URLEncoder.encode(id, "UTF-8") + ":" + java.net.URLEncoder.encode(label, "UTF-8")
    }

    companion object {
        fun decode(raw: String): Flick? {
            val parts = raw.split(":")
            return when {
                parts.size == 2 && parts[0] == "app" -> App(parts[1])
                parts.size == 3 && parts[0] == "shortcut" -> Shortcut(java.net.URLDecoder.decode(parts[1], "UTF-8"), java.net.URLDecoder.decode(parts[2], "UTF-8"))
                else -> null
            }
        }
    }
}

/** The app whose flick you are choosing, with its shortcuts to offer. */
data class FlickAsk(val app: InstalledApp, val shortcuts: List<AppShortcut>)

/** An app asked to be opened with a pause first, and how long it was used today (null: unknown). */
data class PauseAsk(val app: InstalledApp, val todayMs: Long?) {
    companion object {
        fun describe(ms: Long): String {
            val minutes = ms / 60_000
            return when {
                minutes < 1 -> "menos de un minuto"
                minutes < 60 -> "$minutes min"
                else -> "${minutes / 60} h ${"%02d".format(minutes % 60)} min"
            }
        }
    }
}

data class OpenMenu(
    val app: InstalledApp,
    val entries: List<MenuEntry>,
    val canReadShortcuts: Boolean,
    /** The widgets this app offers, to add straight from its menu. */
    val widgets: List<WidgetOption> = emptyList(),
)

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
    /** Your contacts and calendars; none in tests that do not need them. */
    private val directory: Directory? = null,
    /** The phone's notifications for vivac's own shade; none in tests that do not need them. */
    val notices: Notices? = null,
    /** Where the switch's state is left for the computer to read over adb; nowhere in tests that do not need it. */
    private val linkFlag: dev.vivac.launcher.pc.LinkFlag = dev.vivac.launcher.pc.LinkFlag { },
    /** Called as the switch goes off, while the line to the computer is still up, so it can say goodbye. */
    private val onFarewell: () -> Unit = {},
    /** The line to the AirPods; none on a phone that cannot have it, or in tests that do not need it. */
    private val airPodsLink: dev.vivac.launcher.airpods.AirPodsLink? = null,
    /** The air listened to for the AirPods, and the map; none on a phone without it, or in tests that do not need it. */
    private val airPodsFinder: dev.vivac.launcher.airpods.AirPodsFinder? = null,
    /** The hour, in epoch milliseconds. */
    private val clock: () -> Long = System::currentTimeMillis,
) {
    var apps by mutableStateOf(emptyList<InstalledApp>()); private set
    var home by mutableStateOf(Home.decode(store.get(KEY_DOCK), store.get(KEY_PINNED), store.get(KEY_HIDDEN))); private set
    var board by mutableStateOf(loadBoard()); private set
    /** The home page in view: 0 is the Campamento, 1 onwards the laderas, -1 the computer's (while it answers). */
    var page by mutableStateOf(0); private set

    /** Whether the computer answers, so its page waits left of the camp. */
    var pcPage by mutableStateOf(false); private set

    /** Whether vivac talks to the computer at all (touchpad and workspaces); on until you switch it off. */
    val pcLinkEnabled: Boolean get() = linkOn
    private var linkOn by mutableStateOf(store.get(KEY_PC_LINK) != "0")

    init { leaveFlag(linkOn) }

    /** The flag file for the computer; when it cannot be written the user hears of it, since the computer may not notice. */
    private fun leaveFlag(on: Boolean) {
        try { linkFlag.write(on) } catch (_: java.io.IOException) { actions.say("No se pudo guardar el interruptor: el ordenador puede tardar en enterarse") }
    }

    /** The newest build of vivac the computer offered to install; asked about once, even across restarts. */
    val updateTried: Long get() = store.get(KEY_UPDATE_TRIED)?.toLongOrNull() ?: 0L

    fun setUpdateTried(code: Long) = store.put(mapOf(KEY_UPDATE_TRIED to code.toString()))

    /** Whether Tailscale may be dialled over mobile data (it costs data); off until the user allows it. */
    val tsOnCell: Boolean get() = tsCell
    private var tsCell by mutableStateOf(store.get(KEY_TS_CELL) == "1")

    fun setTsOnCell(on: Boolean) {
        tsCell = on
        store.put(mapOf(KEY_TS_CELL to if (on) "1" else "0"))
    }

    /** The model this phone transcribes with. It stays out of copies: it says what was downloaded here. */
    var speechModel by mutableStateOf(SpeechModel.of(store.get(KEY_SPEECH_MODEL))); private set

    fun chooseSpeechModel(model: SpeechModel) {
        speechModel = model
        store.put(mapOf(KEY_SPEECH_MODEL to model.name))
    }

    /** Switches the whole computer link; off, the touchpad goes and the camp shows (the workspaces page stays, disabled, to switch it on). */
    fun setPcLinkEnabled(on: Boolean) {
        // The file first: with no network the computer reads it over the cable, and the sockets come after it.
        leaveFlag(on)
        if (!on) onFarewell()
        linkOn = on
        store.put(mapOf(KEY_PC_LINK to if (on) "1" else "0"))
        if (!on) pcAvailable(false)
    }

    /** The computer came or went; gone, its touchpad goes too and the camp shows. */
    fun pcAvailable(on: Boolean) {
        pcPage = on && pcLinkEnabled
        // Only the touchpad needs the computer; the workspaces page stays, with its switches, so the link can be turned on again.
        if (!on && page == -1) page = 0
    }

    /** The widget whose card is open (after a long press on it). */
    var editing by mutableStateOf<Int?>(null); private set
    var screen by mutableStateOf(Screen.CAMPAMENTO); private set
    var focusSearch by mutableStateOf(false); private set
    var menu by mutableStateOf<OpenMenu?>(null); private set
    var campMenu by mutableStateOf(false); private set
    var picker by mutableStateOf<List<WidgetOption>?>(null); private set
    var pendingWidget = pendingWidget; private set
    /** "Último largo": what you opened through vivac, newest first. vivac's own history, no usage permission. */
    var recent by mutableStateOf(store.get(KEY_RECENT).orEmpty().split(",").filter { it.isNotBlank() }); private set

    /** Names you gave apps, by package. */
    private var names = decodeNames(store.get(KEY_NAMES))
    /** Categories you gave apps, by package; the rest keep Android's. */
    private var categoryFor = decodeNames(store.get(KEY_CATEGORY_FOR))
    /** The app whose category you are changing (from its menu). */
    var categorizing by mutableStateOf<InstalledApp?>(null); private set
    private var installed = emptyList<InstalledApp>()
    /** The app whose name you are changing (from its menu). */
    var renaming by mutableStateOf<InstalledApp?>(null); private set
    /** Locked: nothing on the home screen can be dragged until you unlock it from the camp menu. */
    var locked by mutableStateOf(store.get(KEY_LOCKED) == "1"); private set

    /** Double tap on the camp's ground turns the screen off; off until you choose it. */
    var doubleTapLock by mutableStateOf(store.get(KEY_DOUBLE_TAP) == "1"); private set

    /** Android's shade gives way to Avisos wherever you pull it down; off until you choose it. */
    var ownShade by mutableStateOf(store.get(KEY_OWN_SHADE) == "1"); private set

    fun toggleOwnShade() {
        ownShade = !ownShade
        store.put(mapOf(KEY_OWN_SHADE to if (ownShade) "1" else "0"))
        if (!ownShade || actions.accessibilityOn()) return
        actions.say("Para cambiar la cortina de Android por Avisos, activa «vivac» en Accesibilidad. Solo se entera de cuándo se abre la cortina; no lee nada.")
        actions.accessibilitySettings()
    }

    /** The device-admin way to turn the screen off, for those who would rather not switch on accessibility. */
    fun useLockAdmin() = actions.askLockAdmin()

    fun toggleDoubleTapLock() {
        campMenu = false
        doubleTapLock = !doubleTapLock
        store.put(mapOf(KEY_DOUBLE_TAP to if (doubleTapLock) "1" else "0"))
        if (doubleTapLock && !actions.lockScreenReady()) askForLockService()
    }

    fun onDoubleTap() {
        if (doubleTapLock && !actions.lockScreen()) askForLockService()
    }

    private fun global(action: GlobalAction) {
        if (actions.global(action)) return
        actions.say("Para eso, activa «vivac» en Accesibilidad. Solo hace lo que le pides con un gesto; no lee nada.")
        actions.accessibilitySettings()
    }

    private fun askForLockService() {
        actions.say("Para apagar la pantalla con doble toque, activa «vivac» en Accesibilidad. Solo apaga la pantalla; no lee nada.")
        actions.accessibilitySettings()
    }

    /** The phone's wallpaper behind the camp (under vivac's night veil), or the plain night ground. */
    var showWallpaper by mutableStateOf(store.get(KEY_WALLPAPER) == "1"); private set

    fun toggleWallpaper() {
        campMenu = false
        showWallpaper = !showWallpaper
        store.put(mapOf(KEY_WALLPAPER to if (showWallpaper) "1" else "0"))
    }

    var veil by mutableStateOf(readVeil()); private set

    /** The camp goes soft behind an open menu or sheet. */
    var blurSheets by mutableStateOf(store.get(KEY_BLUR_SHEETS) != "0"); private set
    /** Your wallpaper, blurred behind the camp (Android's cross-window blur). */
    var blurWallpaper by mutableStateOf(store.get(KEY_BLUR_WALLPAPER) == "1"); private set

    fun toggleBlurSheets() {
        blurSheets = !blurSheets
        store.put(mapOf(KEY_BLUR_SHEETS to if (blurSheets) "1" else "0"))
    }

    fun toggleBlurWallpaper() {
        blurWallpaper = !blurWallpaper
        store.put(mapOf(KEY_BLUR_WALLPAPER to if (blurWallpaper) "1" else "0"))
    }

    /** Any menu or sheet is open over the screen. */
    val sheetOpen: Boolean
        get() = campMenu || menu != null || picker != null || renaming != null || iconPicker != null ||
            pickingQuickApps || addingTo != null || folderPicker != null || openFolder != null || categorizing != null || pausing != null || flicking != null

    fun chooseVeil(v: Veil) {
        veil = v
        store.put(mapOf(KEY_VEIL to v.name))
    }

    private fun readVeil() = Veil.entries.firstOrNull { it.name == store.get(KEY_VEIL) } ?: Veil.MEDIO

    fun changeWallpaper() {
        campMenu = false
        actions.pickWallpaper()
    }

    /** The camp's night, standing still, on the lock screen. */
    fun paintLockScreen() {
        actions.say(if (actions.setLockNight(true)) "La noche de vivac ya está en la pantalla de bloqueo." else LOCK_REFUSED)
    }

    fun restoreLockScreen() {
        actions.say(if (actions.setLockNight(false)) "La pantalla de bloqueo vuelve a tu fondo de pantalla." else LOCK_REFUSED)
    }

    /** Columns in the Petate's grid: 4 or 5. */
    var columns by mutableStateOf(store.get(KEY_COLUMNS)?.toIntOrNull()?.coerceIn(4, 5) ?: 4); private set
    /** Names under the tiles. */
    var labels by mutableStateOf(store.get(KEY_LABELS) != "0"); private set
    /** Widgets drawn in vivac's colours (a tint over their own). */
    var tintWidgets by mutableStateOf(store.get(KEY_TINT_WIDGETS) != "0"); private set

    fun toggleTintWidgets() {
        tintWidgets = !tintWidgets
        store.put(mapOf(KEY_TINT_WIDGETS to if (tintWidgets) "1" else "0"))
    }
    /** How many notifications, instead of a plain dot. */
    var showCounts by mutableStateOf(store.get(KEY_COUNTS) == "1"); private set
    var swipeUp by mutableStateOf(gesture(KEY_SWIPE_UP, Gesture.PETATE)); private set
    var swipeDown by mutableStateOf(gesture(KEY_SWIPE_DOWN, Gesture.NOTIFICATIONS)); private set

    var iconStyle by mutableStateOf(IconStyle.entries.firstOrNull { it.name == store.get(KEY_ICONS) } ?: IconStyle.GLYPHS); private set
    /** The pack used when [iconStyle] is [IconStyle.PACK]. */
    var iconPack by mutableStateOf(store.get(KEY_ICON_PACK)?.takeIf { it.isNotBlank() }); private set

    /** Icons you chose app by app (from its menu). */
    var iconFor by mutableStateOf(decodeIcons(store.get(KEY_ICON_FOR))); private set
    /** The app whose icon you are choosing. */
    var iconPicker by mutableStateOf<InstalledApp?>(null); private set

    fun cancelIconPicker() { iconPicker = null }

    /** [icon] null: back to the general style. */
    fun setIcon(packageName: String, icon: IconOverride?) {
        iconPicker = null
        iconFor = if (icon == null) iconFor - packageName else iconFor + (packageName to icon)
        store.put(mapOf(KEY_ICON_FOR to iconFor.entries.joinToString(",") { (p, o) -> p + "=" + IconOverride.encode(o) }))
    }

    private fun decodeIcons(raw: String?): Map<String, IconOverride> = raw.orEmpty().split(",").mapNotNull { part ->
        val (pkg, value) = part.split("=", limit = 2).takeIf { it.size == 2 } ?: return@mapNotNull null
        IconOverride.decode(value)?.let { pkg to it }
    }.toMap()

    fun chooseIcons(style: IconStyle) {
        iconStyle = style
        store.put(mapOf(KEY_ICONS to style.name))
    }

    fun chooseIconPack(packageName: String) {
        iconPack = packageName
        iconStyle = IconStyle.PACK
        store.put(mapOf(KEY_ICON_PACK to packageName, KEY_ICONS to IconStyle.PACK.name))
    }

    private fun gesture(key: String, default: Gesture) = Gesture.entries.firstOrNull { it.name == store.get(key) } ?: default

    /** The Petate's search also looks through your contacts, and your calendars. Off until you choose. */
    var searchContacts by mutableStateOf(store.get(KEY_CONTACTS) == "1"); private set

    /** Searches that opened something, newest first. Private: kept out of backups. */
    var searches by mutableStateOf(store.get(KEY_SEARCHES).orEmpty().split("\n").filter { it.isNotBlank() }); private set

    fun recordSearch(query: String) {
        val q = query.trim()
        if (q.length < 2) return
        searches = (listOf(q) + searches.filterNot { it.equals(q, ignoreCase = true) }).take(5)
        store.put(mapOf(KEY_SEARCHES to searches.joinToString("\n")))
    }

    fun clearSearches() {
        searches = emptyList()
        store.put(mapOf(KEY_SEARCHES to ""))
    }

    /** Hidden apps show only after your fingerprint or PIN. Kept out of backups, so a file cannot switch it off. */
    var protectHidden by mutableStateOf(store.get(KEY_PROTECT_HIDDEN) == "1"); private set

    fun toggleProtectHidden() {
        if (!protectHidden) return chooseProtectHidden(true)
        actions.authenticate("Dejar de proteger las apps ocultas") { chooseProtectHidden(false) }
    }

    private fun chooseProtectHidden(on: Boolean) {
        protectHidden = on
        store.put(mapOf(KEY_PROTECT_HIDDEN to if (on) "1" else "0"))
    }

    /** Shows the hidden apps through [then], after your fingerprint or PIN when they are protected. */
    fun seeHidden(then: () -> Unit) {
        if (protectHidden) actions.authenticate("Ver las apps ocultas", then) else then()
    }
    var searchCalendar by mutableStateOf(store.get(KEY_CALENDAR) == "1"); private set

    fun toggleContacts() {
        searchContacts = !searchContacts
        store.put(mapOf(KEY_CONTACTS to if (searchContacts) "1" else "0"))
        if (searchContacts && directory?.canReadContacts() == false) directory.askContacts()
    }

    var searchFiles by mutableStateOf(store.get(KEY_FILES) == "1"); private set

    fun toggleFiles() {
        searchFiles = !searchFiles
        store.put(mapOf(KEY_FILES to if (searchFiles) "1" else "0"))
        if (searchFiles && directory?.canReadFiles() == false) directory.askFiles()
    }

    fun findFiles(query: String): List<FoundFile> {
        val d = directory ?: return emptyList()
        if (!searchFiles || query.isBlank() || !d.canReadFiles()) return emptyList()
        return d.files(query.trim()).take(4)
    }

    fun openFile(file: FoundFile) { directory?.openFile(file); screen = Screen.CAMPAMENTO }

    fun toggleCalendar() {
        searchCalendar = !searchCalendar
        store.put(mapOf(KEY_CALENDAR to if (searchCalendar) "1" else "0"))
        if (searchCalendar && directory?.canReadCalendar() == false) directory.askCalendar()
    }

    fun findContacts(query: String): List<Contact> {
        val d = directory ?: return emptyList()
        if (!searchContacts || query.isBlank() || !d.canReadContacts()) return emptyList()
        return d.contacts(query.trim()).take(3)
    }

    fun findEvents(query: String): List<CalendarEvent> {
        val d = directory ?: return emptyList()
        if (!searchCalendar || query.isBlank() || !d.canReadCalendar()) return emptyList()
        return d.events(query.trim()).take(3)
    }

    fun openContact(contact: Contact) { directory?.openContact(contact); screen = Screen.CAMPAMENTO }
    fun openEvent(event: CalendarEvent) { directory?.openEvent(event); screen = Screen.CAMPAMENTO }

    /** vivac's own shade, which needs notification access; without it, Android's. */
    fun openAvisos() {
        syncSwitches()
        if (notices != null && actions.dotsAllowed()) screen = Screen.AVISOS else actions.showNotifications()
    }

    /**
     * Whether Android's status bar hides: on the camp, where a pull from the top opens vivac's shade, and on that
     * shade and the petate. Each shows the hour, the connections and the battery itself.
     */
    val hidesStatusBar: Boolean get() = screen == Screen.CAMPAMENTO || screen == Screen.AVISOS || screen == Screen.PETATE

    /** Android's own shade, for its quick settings. */
    fun openAndroidShade() = actions.showNotifications()

    fun openAviso(key: String) {
        notices?.open(key)
        screen = Screen.CAMPAMENTO
    }

    fun dismissAviso(key: String) { notices?.dismiss(key) }

    fun actAviso(key: String, index: Int) { notices?.act(key, index) }

    fun replyAviso(key: String, text: String) {
        val said = text.trim().takeIf { it.isNotEmpty() } ?: return
        if (notices?.reply(key, said) != true) actions.say("No se pudo responder desde aquí: ábrelo para contestar.")
    }

    /** vivac's settings hub: the phone's settings, grouped and named the vivac way. */
    fun openSystem() {
        campMenu = false
        screen = Screen.SISTEMA
    }

    fun openSystemPage(page: SystemPage) = actions.systemPage(page)

    /** A settings page found in the petate: it opens, and the petate closes behind it. */
    fun openSettingsPage(page: SystemPage) {
        actions.systemPage(page)
        screen = Screen.CAMPAMENTO
    }

    /** The torch as the phone has it: read again whenever the shade opens or vivac comes back. */
    var torch by mutableStateOf(actions.torchOn()); private set
    var wifi by mutableStateOf(actions.wifiOn()); private set
    var bluetooth by mutableStateOf(actions.bluetoothOn()); private set

    /** Reads the switches Android or another app may have changed behind vivac's back. */
    fun syncSwitches() {
        torch = actions.torchOn()
        wifi = actions.wifiOn()
        bluetooth = actions.bluetoothOn()
        // Bluetooth went off under the AirPods: nothing left to hold, and their screen has nothing to show.
        if (!bluetooth && (airPods != dev.vivac.launcher.airpods.AirPodsState.Resting || screen == Screen.AIRPODS)) {
            leaveAirPods()
            stopSeekingAirPods()
            quietAirPods()
            screen = Screen.AVISOS
        }
        rotation = actions.autoRotate()
        notices?.quiet()?.let { quiet = it }
    }

    /** Where vivac stands with the AirPods: resting until you tap their switch. */
    var airPods by mutableStateOf<dev.vivac.launcher.airpods.AirPodsState>(dev.vivac.launcher.airpods.AirPodsState.Resting); private set

    /** Opens the AirPods' channel, afresh if one was open or failed. Only ever called because you asked. */
    fun reachAirPods() {
        val link = airPodsLink ?: return
        leaveAirPods()
        airPods = dev.vivac.launcher.airpods.AirPodsState.Reaching
        link.reach { event ->
            airPods = when (event) {
                dev.vivac.launcher.airpods.AirPodsEvent.Linked -> dev.vivac.launcher.airpods.AirPodsState.Linked()
                is dev.vivac.launcher.airpods.AirPodsEvent.Heard -> airPods.heard(event.said).also { remember(event.said) }
                is dev.vivac.launcher.airpods.AirPodsEvent.Lost -> dev.vivac.launcher.airpods.AirPodsState.Lost(event.why)
            }
        }
    }

    /** Each part's charge as last heard, kept between one time you ask and the next: a silent part shows it, faint. */
    var airPodsRemembered by mutableStateOf(dev.vivac.launcher.airpods.AirPodsMemory.decode(store.get(KEY_AIRPODS))); private set

    /** The hour now, for saying how old a remembered charge is. */
    fun now(): Long = clock()

    private fun remember(said: dev.vivac.launcher.airpods.Said) {
        if (said !is dev.vivac.launcher.airpods.Said.Battery) return
        val at = clock()
        airPodsRemembered = airPodsRemembered + said.parts.mapValues { dev.vivac.launcher.airpods.Remembered(it.value, at) }
        store.put(mapOf(KEY_AIRPODS to dev.vivac.launcher.airpods.AirPodsMemory.encode(airPodsRemembered)))
    }

    /** Asks the AirPods for a listening mode; the screen changes when they answer. */
    fun pickListeningMode(mode: dev.vivac.launcher.airpods.ListeningMode) {
        if (airPods is dev.vivac.launcher.airpods.AirPodsState.Linked) airPodsLink?.send(dev.vivac.launcher.airpods.Aacp.setMode(mode))
    }

    /** Changes one of the AirPods' settings: sent, and shown at once (they do not always answer). */
    fun setAirPods(setting: dev.vivac.launcher.airpods.Setting, value: Int) {
        val linked = airPods as? dev.vivac.launcher.airpods.AirPodsState.Linked ?: return
        val within = if (setting.kind == dev.vivac.launcher.airpods.Kind.LEVEL) value.coerceIn(0, 100) else value
        airPodsLink?.send(dev.vivac.launcher.airpods.Aacp.set(setting, within))
        airPods = linked.copy(settings = linked.settings + (setting to within))
    }

    /** Gives the AirPods a new name. */
    fun renameAirPods(name: String) {
        val linked = airPods as? dev.vivac.launcher.airpods.AirPodsState.Linked ?: return
        val clean = name.trim().ifEmpty { return }
        airPodsLink?.send(dev.vivac.launcher.airpods.Aacp.rename(clean))
        airPods = linked.copy(name = clean)
    }

    /** vivac is no longer in front (another app, or the phone locked): the AirPods are let go of, and their screen closes. */
    fun restAirPods() {
        leaveAirPods()
        stopSeekingAirPods()
        quietAirPods()
        if (screen == Screen.AIRPODS) screen = Screen.AVISOS
    }

    /** Whether this phone can listen to the air for the AirPods. */
    val canSeekAirPods: Boolean get() = airPodsFinder != null

    /** The search by signal under way, with what has been heard so far; null while vivac is not listening. */
    var airPodsSearch by mutableStateOf<dev.vivac.launcher.airpods.Search?>(null); private set

    /** Where the phone was when the AirPods last dropped off it, as read when their screen opened. */
    var airPodsPlace by mutableStateOf<dev.vivac.launcher.airpods.Place?>(null); private set

    /** Starts listening to the air for the AirPods. Only ever called because you asked. */
    fun seekAirPods() {
        val finder = airPodsFinder ?: return
        if (airPodsSearch != null) return
        val why = finder.listen { part, rssi ->
            airPodsSearch = airPodsSearch?.heard(part, rssi, clock())
            val placing = airPodsLocating
            val pose = placing?.pose
            if (placing != null && pose != null && placing.part == part) {
                val survey = placing.survey.heard(pose.at, rssi.toDouble())
                // Fitting is the costly part: done every few readings, and a fix once had is kept until bettered.
                val fix = if (survey.readings % FIX_EVERY == 0) dev.vivac.launcher.airpods.Locate.fix(survey) ?: placing.fix else placing.fix
                airPodsLocating = placing.copy(survey = survey, fix = fix)
            }
        }
        if (why != null) actions.say(why) else airPodsSearch = dev.vivac.launcher.airpods.Search()
    }

    /** Stops listening to the air, if vivac was, and placing with it. */
    fun stopSeekingAirPods() {
        if (airPodsSearch == null) return
        stopLocatingAirPod()
        airPodsFinder?.hush()
        airPodsSearch = null
    }

    /** The AirPod being placed in the room, with the walk so far; null while none is. */
    var airPodsLocating by mutableStateOf<dev.vivac.launcher.airpods.Locating?>(null); private set

    /** Starts placing [part] in the room: the phone follows its own position while the search hears that AirPod. */
    fun locateAirPod(part: dev.vivac.launcher.airpods.Part) {
        val finder = airPodsFinder ?: return
        if (airPodsSearch == null) return
        stopLocatingAirPod()
        val why = finder.watch { pose -> airPodsLocating = airPodsLocating?.copy(pose = pose) }
        if (why != null) actions.say(why) else airPodsLocating = dev.vivac.launcher.airpods.Locating(part)
    }

    /** Stops placing, if vivac was; the search by signal goes on. */
    fun stopLocatingAirPod() {
        if (airPodsLocating == null) return
        airPodsFinder?.rest()
        airPodsLocating = null
    }

    /** Whether vivac is playing its call through the AirPods. */
    var airPodsRinging by mutableStateOf(false); private set

    /** Plays the call through the AirPods so you can hear where they are; never into an ear vivac knows of. */
    fun ringAirPods() {
        val finder = airPodsFinder ?: return
        if (airPodsRinging) return
        val worn = (airPods as? dev.vivac.launcher.airpods.AirPodsState.Linked)?.ears.orEmpty().contains(dev.vivac.launcher.airpods.Ear.IN)
        val why = if (worn) "Tienes un auricular puesto: quítatelo antes de hacerlos sonar." else finder.ring()
        if (why != null) actions.say(why) else airPodsRinging = true
    }

    /** Stops the call, if it was sounding. */
    fun quietAirPods() {
        if (!airPodsRinging) return
        airPodsFinder?.quiet()
        airPodsRinging = false
    }

    /** Shows the AirPods' last place on the phone's map, when there is one. */
    fun showAirPodsPlace() {
        airPodsFinder?.show(airPodsPlace ?: return)
    }

    /** Closes the AirPods' channel, if vivac had asked for it. */
    private fun leaveAirPods() {
        if (airPods == dev.vivac.launcher.airpods.AirPodsState.Resting) return
        airPodsLink?.leave()
        airPods = dev.vivac.launcher.airpods.AirPodsState.Resting
    }

    /** The shade's quick switches, in your order. */
    var quick by mutableStateOf(dev.vivac.launcher.avisos.QuickTiles.decode(store.get(KEY_QUICK))); private set
    /** Changing which switches the shade has, and their order. */
    var editingQuick by mutableStateOf(false); private set
    /** Choosing apps to have as switches. */
    var pickingQuickApps by mutableStateOf(false); private set
    var quiet by mutableStateOf(notices?.quiet() ?: false); private set
    var rotation by mutableStateOf(actions.autoRotate()); private set
    var brightness by mutableStateOf(actions.brightness()); private set
    // Asked for the permission once already: a drag of the bar does not open the page over and over.
    private var askedToWrite = false

    /** Moves the screen's brightness; without permission to change settings, asks for it once. */
    fun changeBrightness(level: Float) {
        if (actions.setBrightness(level)) { brightness = level; return }
        if (askedToWrite) return
        askedToWrite = true
        actions.say("Para cambiar el brillo desde aquí, deja que vivac cambie ajustes del sistema.")
        actions.systemPage(SystemPage.PERMISO_AJUSTES)
    }

    /** What a quick switch does: switches the torch, quiet or rotation itself; anything else opens Android's page for it, or the app. */
    fun runQuick(q: dev.vivac.launcher.avisos.Quick) {
        val c = when (q) {
            is dev.vivac.launcher.avisos.Quick.App -> return openApp(q.packageName).also { screen = Screen.CAMPAMENTO }
            is dev.vivac.launcher.avisos.Quick.Of -> q.control
        }
        when (c) {
            dev.vivac.launcher.avisos.Control.LINTERNA -> toggleTorch()
            // One tap, as in Android's own shade, when Shizuku lets vivac; else Android's page, as before.
            dev.vivac.launcher.avisos.Control.WIFI -> {
                val on = actions.wifiOn()
                if (actions.setWifi(!on)) wifi = !on else actions.systemPage(SystemPage.WIFI)
            }
            dev.vivac.launcher.avisos.Control.BLUETOOTH -> {
                val on = actions.bluetoothOn()
                if (actions.setBluetooth(!on)) bluetooth = !on else actions.systemPage(SystemPage.BLUETOOTH)
            }
            // Their own screen, and the first thing vivac ever asks of them. Without Bluetooth, nothing.
            dev.vivac.launcher.avisos.Control.AIRPODS -> when {
                !actions.bluetoothOn() -> actions.say("Enciende el Bluetooth para usar los AirPods.")
                airPodsLink == null -> actions.say("Este teléfono no deja a vivac hablar con los AirPods.")
                else -> {
                    screen = Screen.AIRPODS
                    airPodsPlace = dev.vivac.launcher.airpods.Place.decode(store.get(KEY_AIRPODS_PLACE))
                    reachAirPods()
                }
            }
            dev.vivac.launcher.avisos.Control.NO_MOLESTAR -> {
                if (notices?.setQuiet(!quiet) == true) quiet = !quiet else actions.say("No molestar necesita el acceso a las notificaciones.")
            }
            dev.vivac.launcher.avisos.Control.ROTACION -> {
                if (actions.setAutoRotate(!rotation)) rotation = !rotation
                else {
                    actions.say("Para girar la pantalla desde aquí, deja que vivac cambie ajustes del sistema.")
                    actions.systemPage(SystemPage.PERMISO_AJUSTES)
                }
            }
            dev.vivac.launcher.avisos.Control.GRABAR, dev.vivac.launcher.avisos.Control.ANDROID -> openAndroidShade()
            dev.vivac.launcher.avisos.Control.AJUSTES -> openSystem()
            else -> actions.systemPage(PAGE_OF.getValue(c))
        }
    }

    /** A long press on a switch: Android's page for it (to choose a network or a device); a tap for the rest. */
    fun moreQuick(q: dev.vivac.launcher.avisos.Quick) {
        val page = (q as? dev.vivac.launcher.avisos.Quick.Of)?.control?.let { PAGE_OF[it] }
        if (page != null) actions.systemPage(page) else runQuick(q)
    }

    /** Whether a switch shows as on: only the ones vivac itself switches have a state. */
    fun isOn(q: dev.vivac.launcher.avisos.Quick): Boolean = when ((q as? dev.vivac.launcher.avisos.Quick.Of)?.control) {
        dev.vivac.launcher.avisos.Control.LINTERNA -> torch
        dev.vivac.launcher.avisos.Control.WIFI -> wifi
        dev.vivac.launcher.avisos.Control.BLUETOOTH -> bluetooth
        dev.vivac.launcher.avisos.Control.AIRPODS -> airPods is dev.vivac.launcher.airpods.AirPodsState.Linked
        dev.vivac.launcher.avisos.Control.NO_MOLESTAR -> quiet
        dev.vivac.launcher.avisos.Control.ROTACION -> rotation
        else -> false
    }

    /** Whether a switch cannot be used now: the AirPods' one, while Bluetooth is off. */
    fun isDim(q: dev.vivac.launcher.avisos.Quick): Boolean =
        (q as? dev.vivac.launcher.avisos.Quick.Of)?.control == dev.vivac.launcher.avisos.Control.AIRPODS && !actions.bluetoothOn()

    fun toggleQuickEditing() { editingQuick = !editingQuick }
    fun addQuick(q: dev.vivac.launcher.avisos.Quick) = saveQuick(dev.vivac.launcher.avisos.QuickTiles.add(quick, q))
    fun removeQuick(q: dev.vivac.launcher.avisos.Quick) = saveQuick(dev.vivac.launcher.avisos.QuickTiles.remove(quick, q))
    fun moveQuick(q: dev.vivac.launcher.avisos.Quick, delta: Int) = saveQuick(dev.vivac.launcher.avisos.QuickTiles.move(quick, q, delta))
    fun openQuickApps() { pickingQuickApps = true }
    fun closeQuickApps() { pickingQuickApps = false }

    /** An app is a switch in the shade, or stops being one. */
    fun toggleQuickApp(packageName: String) {
        val q = dev.vivac.launcher.avisos.Quick.App(packageName)
        saveQuick(if (q in quick) dev.vivac.launcher.avisos.QuickTiles.remove(quick, q) else dev.vivac.launcher.avisos.QuickTiles.add(quick, q))
    }

    private fun saveQuick(next: List<dev.vivac.launcher.avisos.Quick>) {
        quick = next
        store.put(mapOf(KEY_QUICK to dev.vivac.launcher.avisos.QuickTiles.encode(next)))
    }

    /** Clears every one of an app's notices that can be cleared. */
    fun dismissApp(packageName: String) {
        val n = notices ?: return
        n.live.value.filter { it.packageName == packageName && it.clearable }.forEach { n.dismiss(it.key) }
    }

    fun noticeSettings(packageName: String) = actions.notificationSettings(packageName)

    /** Fixed notices you hid from vivac's shade, by [dev.vivac.launcher.avisos.Avisos.hideId]; Android still shows them. */
    var hiddenNotices by mutableStateOf(store.get(KEY_HIDDEN_NOTICES).orEmpty().split("\n").filter { it.isNotBlank() }.toSet()); private set

    fun hideNotice(id: String) = saveHiddenNotices(hiddenNotices + id)

    fun showHiddenNotices() = saveHiddenNotices(emptySet())

    private fun saveHiddenNotices(next: Set<String>) {
        hiddenNotices = next
        store.put(mapOf(KEY_HIDDEN_NOTICES to next.joinToString("\n")))
    }

    /** Whether the shade shows its fixed notices folded into one row. */
    var fixedFolded by mutableStateOf(store.get(KEY_FIXED_FOLDED) == "1"); private set

    fun toggleFixedFolded() {
        fixedFolded = !fixedFolded
        store.put(mapOf(KEY_FIXED_FOLDED to if (fixedFolded) "1" else "0"))
    }

    fun toggleTorch() {
        val lit = actions.torchOn()
        if (actions.torch(!lit)) torch = !lit else actions.say("La linterna no se puede encender ahora.")
    }

    fun openSettings() {
        campMenu = false
        screen = Screen.AJUSTES
    }

    fun chooseColumns(n: Int) {
        columns = n.coerceIn(4, 5)
        store.put(mapOf(KEY_COLUMNS to columns.toString()))
    }

    fun toggleLabels() {
        labels = !labels
        store.put(mapOf(KEY_LABELS to if (labels) "1" else "0"))
    }

    fun toggleCounts() {
        showCounts = !showCounts
        store.put(mapOf(KEY_COUNTS to if (showCounts) "1" else "0"))
    }

    /** The app a swipe opens when its gesture is [Gesture.APP]. */
    var swipeUpApp by mutableStateOf(store.get(KEY_SWIPE_UP_APP)); private set
    var swipeDownApp by mutableStateOf(store.get(KEY_SWIPE_DOWN_APP)); private set

    fun chooseSwipeUp(g: Gesture, app: String? = swipeUpApp) {
        swipeUp = g; swipeUpApp = app
        store.put(mapOf(KEY_SWIPE_UP to g.name, KEY_SWIPE_UP_APP to app.orEmpty()))
    }

    fun chooseSwipeDown(g: Gesture, app: String? = swipeDownApp) {
        swipeDown = g; swipeDownApp = app
        store.put(mapOf(KEY_SWIPE_DOWN to g.name, KEY_SWIPE_DOWN_APP to app.orEmpty()))
    }

    /** What each two-finger gesture does; nothing until you choose. */
    var twoFinger by mutableStateOf(readTwoFinger()); private set

    private fun readTwoFinger(): Map<TwoFinger, Pair<Gesture, String?>> =
        TwoFinger.entries.associateWith { gesture(it.key, Gesture.NOTHING) to store.get(it.appKey)?.takeIf(String::isNotBlank) }

    fun gestureOf(t: TwoFinger): Gesture = twoFinger.getValue(t).first
    fun appOf(t: TwoFinger): String? = twoFinger.getValue(t).second

    fun chooseTwoFinger(t: TwoFinger, g: Gesture, app: String? = appOf(t)) {
        twoFinger = twoFinger + (t to (g to app))
        store.put(mapOf(t.key to g.name, t.appKey to app.orEmpty()))
    }

    fun onTwoFinger(t: TwoFinger) = perform(gestureOf(t), appOf(t))

    fun onSwipeUp() = perform(swipeUp, swipeUpApp)
    fun onSwipeDown() = perform(swipeDown, swipeDownApp)

    private fun perform(g: Gesture, app: String? = null) {
        when (g) {
            Gesture.PETATE -> openPetate(false)
            Gesture.SEARCH -> openPetate(true)
            // vivac's own shade needs notification access; without it, Android's.
            Gesture.NOTIFICATIONS -> openAvisos()
            Gesture.LOCK -> if (!actions.lockScreen()) askForLockService()
            Gesture.RECENTS -> global(GlobalAction.RECENTS)
            Gesture.QUICK_SETTINGS -> global(GlobalAction.QUICK_SETTINGS)
            Gesture.POWER -> global(GlobalAction.POWER)
            Gesture.SCREENSHOT -> global(GlobalAction.SCREENSHOT)
            Gesture.APP -> app?.takeIf { pkg -> apps.any { it.packageName == pkg } }?.let(::openApp)
            Gesture.NOTHING -> Unit
        }
    }

    fun toggleLock() {
        campMenu = false
        locked = !locked
        store.put(mapOf(KEY_LOCKED to if (locked) "1" else "0"))
        actions.say(if (locked) "Campamento bloqueado: nada se mueve hasta que lo desbloquees." else "Campamento desbloqueado.")
    }

    /** The phone's work profile and private space, as of the last refresh. */
    var profiles by mutableStateOf(emptyList<Profile>()); private set

    fun openInProfile(packageName: String, profile: Long) {
        actions.openInProfile(packageName, profile)
        screen = Screen.CAMPAMENTO
    }

    fun lockProfile(profile: Profile) = actions.lockProfile(profile.id, !profile.locked)

    fun refresh() {
        syncSwitches()
        installed = source.installed()
        apps = named()
        profiles = source.profiles()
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
        Dock.pick(visibleApps().map { it.packageName }.toSet(), home.dock, home.dockChosen)

    /** The shortcuts the Petate's search looks through, gathered each time it opens. */
    var petateShortcuts by mutableStateOf(emptyList<FoundShortcut>()); private set

    fun openShortcutFromPetate(found: FoundShortcut) {
        actions.openShortcut(found.app.packageName, found.shortcut.id)
        screen = Screen.CAMPAMENTO
    }

    fun openPetate(search: Boolean) {
        val visible = visibleApps().associateBy { it.packageName }
        petateShortcuts = actions.allShortcuts().mapNotNull { (pkg, s) -> visible[pkg]?.let { FoundShortcut(it, s) } }
        focusSearch = search
        screen = Screen.PETATE
    }

    /** Flick actions you set, by package (encoded [Flick]s). */
    private var flickFor by mutableStateOf(decodeNames(store.get(KEY_FLICK_FOR)))
    /** Apps that have a flick action. */
    val flickApps: Set<String> get() = flickFor.keys
    var flicking by mutableStateOf<FlickAsk?>(null); private set

    fun flickOf(packageName: String): Flick? = flickFor[packageName]?.let(Flick::decode)

    /** Null takes the flick away: the swipe is the camp's again. */
    fun chooseFlick(packageName: String, flick: Flick?) {
        flicking = null
        flickFor = if (flick == null) flickFor - packageName else flickFor + (packageName to flick.encode())
        store.put(mapOf(KEY_FLICK_FOR to encodeNames(flickFor)))
    }

    fun cancelFlick() { flicking = null }

    fun onFlick(packageName: String) {
        when (val f = flickOf(packageName)) {
            is Flick.App -> openApp(f.packageName)
            is Flick.Shortcut -> actions.openShortcut(packageName, f.id)
            null -> Unit
        }
    }

    /** Apps that open only after a pause, by package. */
    var pauseFor by mutableStateOf(store.get(KEY_PAUSE_FOR).orEmpty().split(",").filter { it.isNotBlank() }.toSet()); private set
    /** The pause on screen, before an app in [pauseFor] opens. */
    var pausing by mutableStateOf<PauseAsk?>(null); private set

    private fun savePauseFor(set: Set<String>) {
        pauseFor = set
        store.put(mapOf(KEY_PAUSE_FOR to set.joinToString(",")))
    }

    /** Opens it after all: the pause was taken. */
    fun confirmPause() {
        val ask = pausing ?: return
        pausing = null
        launch(ask.app.packageName)
    }

    fun cancelPause() { pausing = null }

    fun askUsageAccess() = actions.askUsageAccess()

    fun openApp(packageName: String) {
        if (packageName in pauseFor) {
            val app = apps.find { it.packageName == packageName }
            if (app != null) return run { pausing = PauseAsk(app, actions.usageToday(packageName)) }
        }
        launch(packageName)
    }

    private fun launch(packageName: String) {
        actions.open(packageName)
        saveRecent((listOf(packageName) + (recent - packageName)).take(RECENT_MAX))
    }

    fun openFromPetate(packageName: String) {
        openApp(packageName)
        screen = Screen.CAMPAMENTO
    }

    /** The last pitch as the Petate shows it: hidden apps stay out. */
    fun visibleRecent(): List<String> = recent.filter { it !in home.hidden }

    /** Back: from the Petate to the camp. False when there was nowhere to go back to. */
    /** Whether Back has something to do; on the camp's first page it does not, as on any home screen. */
    val canGoBack: Boolean get() = screen != Screen.CAMPAMENTO || editing != null || editingQuick || page != 0

    fun back(): Boolean {
        if (editing != null) { editing = null; return true }
        if (editingQuick) { editingQuick = false; return true }
        // On a ladera, Back walks to the page before, down to the camp.
        if (screen == Screen.CAMPAMENTO && page > 0) { page -= 1; return true }
        // From the computer's page, Back comes home.
        if (screen == Screen.CAMPAMENTO && page < 0) { page = 0; return true }
        if (screen == Screen.CAMPAMENTO) return false
        // The AirPods' screen sits over the shade, and leaving it lets go of them.
        // From the search, back is one step: to their screen, still linked.
        if (screen == Screen.AIRPODS && airPodsLocating != null) { stopLocatingAirPod(); return true }
        if (screen == Screen.AIRPODS && airPodsSearch != null) { stopSeekingAirPods(); return true }
        if (screen == Screen.AIRPODS) { leaveAirPods(); quietAirPods(); screen = Screen.AVISOS; return true }
        screen = Screen.CAMPAMENTO
        return true
    }

    /** Pressing Home while vivac is in front: close whatever is open and return to the camp. */
    fun onHomePressed() {
        menu = null
        campMenu = false
        picker = null
        editing = null
        page = 0
        leaveAirPods()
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
            paused = packageName in pauseFor,
        )
        menu = OpenMenu(app, entries, actions.canReadShortcuts(), widgets.options().filter { it.appPackage == packageName })
    }

    fun dismissMenu() { menu = null }

    /** A widget picked from an app's menu: placed like one from the camp's picker. */
    fun addWidgetFromMenu(option: WidgetOption) {
        menu = null
        addWidget(option)
    }

    fun pick(entry: MenuEntry) {
        val app = menu?.app ?: return
        menu = null
        val pkg = app.packageName
        when (entry) {
            is MenuEntry.Shortcut -> actions.openShortcut(pkg, entry.shortcut.id)
            is MenuEntry.UnpinShortcut -> unpinShortcut(pkg, entry.shortcut.id)
            is MenuEntry.PinShortcut -> {
                saveBoard(board.addShortcut(pkg, entry.shortcut.id, entry.shortcut.label, ladera()))
                actions.pinShortcuts(pkg, board.shortcutsOf(pkg))
            }
            is MenuEntry.Dock -> apply(home.copy(dock = shownDock()).toggleDock(pkg))
            is MenuEntry.Pin -> apply(home.togglePin(pkg))
            is MenuEntry.Ladera -> saveBoard(if (entry.onLadera) board.removeApp(pkg) else board.addApp(pkg, ladera()))
            is MenuEntry.Hide -> {
                apply(HomeChange(home.toggleHidden(pkg)))
                if (pkg in home.hidden) saveBoard(board.removeApp(pkg))
            }
            is MenuEntry.Pause -> savePauseFor(if (entry.paused) pauseFor - pkg else pauseFor + pkg)
            MenuEntry.Rename -> renaming = app
            MenuEntry.ToFolder -> folderPicker = app
            MenuEntry.ChangeIcon -> iconPicker = app
            MenuEntry.Category -> categorizing = app
            MenuEntry.Flick -> flicking = FlickAsk(app, actions.shortcuts(pkg).filter { it.label.isNotBlank() })
            MenuEntry.Info -> actions.info(pkg)
            MenuEntry.Uninstall -> actions.uninstall(pkg)
        }
    }

    fun openCampMenu() { campMenu = true }
    fun dismissCampMenu() { campMenu = false }

    /** Every widget on the camp, the ones stacked under another included, so any of them can be removed. */
    fun placedWidgets(): List<PlacedLabel> = board.ids.flatMap { stackOf(it) }.map { PlacedLabel(it, widgetLabel(it)) }

    /** vivac's own widgets on the board, by their (negative) id. */
    var vivacWidgets by mutableStateOf(dev.vivac.launcher.campamento.VivacWidget.decode(store.get(KEY_VIVAC_WIDGETS))); private set

    fun vivacWidget(id: Int): dev.vivac.launcher.campamento.VivacWidget? = vivacWidgets[id]

    /** A widget's name: vivac's say what they show and whose; the apps' own, what Android calls them. */
    fun widgetLabel(id: Int): String = vivacWidgets[id]?.let { w ->
        val app = labelOf(w.packageName)
        when (w) {
            is dev.vivac.launcher.campamento.VivacWidget.Chats -> "Chats de $app"
            is dev.vivac.launcher.campamento.VivacWidget.Atajos -> "Atajos de $app"
            dev.vivac.launcher.campamento.VivacWidget.Glance -> "De un vistazo"
        }
    } ?: widgets.label(id)

    private fun labelOf(packageName: String) = apps.find { it.packageName == packageName }?.label ?: packageName

    fun showPicker() {
        campMenu = false
        stackingOn = null
        picker = vivacOptions() + widgets.options()
    }

    /** vivac's own widgets the picker offers: chats for each chat app you have, shortcuts for each app that shares some. */
    private fun vivacOptions(): List<WidgetOption> {
        val visible = visibleApps()
        val chats = visible.filter { it.packageName in CHAT_APPS }.map { app ->
            val w = dev.vivac.launcher.campamento.VivacWidget.Chats(app.packageName)
            WidgetOption(w.key, "Chats · vivac", app.label, app.packageName, "4 × ${w.rows}")
        }
        val atajos = if (!actions.canReadShortcuts()) emptyList() else visible.filter { actions.shortcuts(it.packageName).isNotEmpty() }.map { app ->
            val w = dev.vivac.launcher.campamento.VivacWidget.Atajos(app.packageName)
            WidgetOption(w.key, "Atajos · vivac", app.label, app.packageName, "4 × ${w.rows}")
        }
        val glance = dev.vivac.launcher.campamento.VivacWidget.Glance.let { WidgetOption(it.key, "De un vistazo · vivac", "vivac", it.packageName, "4 × ${it.rows}") }
        return listOf(glance) + chats + atajos
    }

    /** The next alarm always; the next event only when you let the petate search your calendar. */
    fun glance(): Glance {
        val dir = directory
        val event = if (searchCalendar && dir != null && dir.canReadCalendar()) dir.events("").firstOrNull() else null
        return Glance(actions.nextAlarm(), event)
    }

    private fun addVivacWidget(w: dev.vivac.launcher.campamento.VivacWidget) {
        val id = (vivacWidgets.keys.minOrNull() ?: 0) - 1
        saveVivacWidgets(vivacWidgets + (id to w))
        land(id)
    }

    private fun saveVivacWidgets(next: Map<Int, dev.vivac.launcher.campamento.VivacWidget>) {
        vivacWidgets = next
        store.put(mapOf(KEY_VIVAC_WIDGETS to dev.vivac.launcher.campamento.VivacWidget.encode(next)))
    }

    /** The shortcuts a vivac shortcuts widget shows. */
    fun shortcutsOf(packageName: String): List<dev.vivac.launcher.petate.AppShortcut> = actions.shortcuts(packageName)

    fun dismissPicker() { picker = null; stackingOn = null }

    /** Widgets stacked under another, by the id of the one on top; the board holds only the top one. */
    private var stacks by mutableStateOf(decodeStacks(store.get(KEY_STACKS)))
    /** The stack the picker is adding to, if it was opened from a widget's "Apilar otro". */
    private var stackingOn: Int? = null

    fun stackOf(id: Int): List<Int> = listOf(id) + stacks[id].orEmpty().filter { if (it < 0) it in vivacWidgets else widgets.exists(it) }

    fun stackOn(id: Int) {
        editing = null
        showPicker()
        stackingOn = id
    }

    /** Takes [id] out of [top]'s stack onto the camp, as a widget of its own. */
    fun unstack(top: Int, id: Int) {
        editing = null
        saveStacks(stacks + (top to stacks[top].orEmpty().minus(id)))
        saveBoard(board.add(id))
    }

    private fun saveStacks(next: Map<Int, List<Int>>) {
        stacks = next.filterValues { it.isNotEmpty() }
        store.put(mapOf(KEY_STACKS to stacks.entries.joinToString(",") { (top, under) -> "$top=" + under.joinToString("|") }))
    }

    /** A new widget lands in the stack it was asked for, else at the end of the camp. */
    private fun land(id: Int) {
        val top = stackingOn
        stackingOn = null
        if (top != null && board.placed(top) != null) saveStacks(stacks + (top to stacks[top].orEmpty() + id)) else saveBoard(board.add(id))
    }

    fun backUp() {
        campMenu = false
        actions.backUp()
    }

    fun askImport() {
        campMenu = false
        actions.pickImport()
    }

    /** Another launcher's home replaces the dock, the route and the laderas; your widgets stay where they are. */
    fun importLayout(rows: List<Launcher3Row>) {
        val camp = LayoutImport.toCamp(rows, apps.map { it.packageName }.toSet())
        if (camp.count == 0) return actions.say("Ese archivo no es una copia de Nova ni de Lawnchair.")
        apply(HomeChange(home.copy(dock = camp.dock, pinned = camp.route, dockChosen = true)))
        saveBoard(WidgetBoard(board.items.filterIsInstance<Placed>() + camp.laderas).tidied())
        val pages = camp.laderas.map { it.page }.distinct().size
        actions.say("Importado: ${camp.dock.size} en el dock, ${camp.route.size} en el campamento y ${camp.count - camp.dock.size - camp.route.size} en $pages laderas.")
    }

    fun askRestore() {
        campMenu = false
        actions.pickBackup()
    }

    fun exportLayout(): String = Backup.export(store)

    /** Puts a copy back: every choice it holds replaces the current one, this phone's widgets stay. */
    fun restoreLayout(text: String, done: String = "Campamento restaurado.") {
        if (!Backup.restore(text, store)) return actions.say("Ese archivo no es una copia del campamento de vivac.")
        home = Home.decode(store.get(KEY_DOCK), store.get(KEY_PINNED), store.get(KEY_HIDDEN))
        board = loadBoard()
        recent = store.get(KEY_RECENT).orEmpty().split(",").filter { it.isNotBlank() }
        names = decodeNames(store.get(KEY_NAMES))
        categoryFor = decodeNames(store.get(KEY_CATEGORY_FOR))
        flickFor = decodeNames(store.get(KEY_FLICK_FOR))
        pauseFor = store.get(KEY_PAUSE_FOR).orEmpty().split(",").filter { it.isNotBlank() }.toSet()
        locked = store.get(KEY_LOCKED) == "1"
        doubleTapLock = store.get(KEY_DOUBLE_TAP) == "1"
        ownShade = store.get(KEY_OWN_SHADE) == "1"
        showWallpaper = store.get(KEY_WALLPAPER) == "1"
        veil = readVeil()
        blurSheets = store.get(KEY_BLUR_SHEETS) != "0"
        blurWallpaper = store.get(KEY_BLUR_WALLPAPER) == "1"
        columns = store.get(KEY_COLUMNS)?.toIntOrNull()?.coerceIn(4, 5) ?: 4
        labels = store.get(KEY_LABELS) != "0"
        showCounts = store.get(KEY_COUNTS) == "1"
        swipeUp = gesture(KEY_SWIPE_UP, Gesture.PETATE)
        swipeDown = gesture(KEY_SWIPE_DOWN, Gesture.NOTIFICATIONS)
        swipeUpApp = store.get(KEY_SWIPE_UP_APP)
        twoFinger = readTwoFinger()
        swipeDownApp = store.get(KEY_SWIPE_DOWN_APP)
        iconStyle = IconStyle.entries.firstOrNull { it.name == store.get(KEY_ICONS) } ?: IconStyle.GLYPHS
        iconPack = store.get(KEY_ICON_PACK)?.takeIf { it.isNotBlank() }
        iconFor = decodeIcons(store.get(KEY_ICON_FOR))
        refresh()
        actions.say(done)
    }

    /** Whole camps saved under a name, oldest first; switching restores one as a copy would (this phone's widgets stay). */
    var camps by mutableStateOf(readCamps().keys.toList()); private set
    var currentCamp by mutableStateOf(store.get(KEY_PROFILE_NOW)?.takeIf { it in camps }); private set

    fun saveCamp(name: String) {
        val n = name.trim()
        if (n.isEmpty()) return
        writeCamps(readCamps().also { it[n] = Backup.export(store) })
        markCamp(n)
    }

    fun switchCamp(name: String) {
        val copy = readCamps()[name] ?: return
        restoreLayout(copy, "Campamento «$name».")
        markCamp(name)
    }

    fun deleteCamp(name: String) {
        writeCamps(readCamps().also { it.remove(name) })
        if (currentCamp == name) markCamp(null)
    }

    private fun markCamp(name: String?) {
        currentCamp = name
        store.put(mapOf(KEY_PROFILE_NOW to name.orEmpty()))
    }

    private fun readCamps(): LinkedHashMap<String, String> = LinkedHashMap(
        store.get(KEY_PROFILES).orEmpty().lines().filter { "=" in it }.associate { line ->
            val (k, v) = line.split("=", limit = 2)
            java.net.URLDecoder.decode(k, "UTF-8") to java.net.URLDecoder.decode(v, "UTF-8")
        },
    )

    private fun writeCamps(all: Map<String, String>) {
        store.put(mapOf(KEY_PROFILES to all.entries.joinToString("\n") { (k, v) -> java.net.URLEncoder.encode(k, "UTF-8") + "=" + java.net.URLEncoder.encode(v, "UTF-8") }))
        camps = all.keys.toList()
    }


    fun becomeHome() {
        campMenu = false
        actions.askToBeHome()
    }

    fun allowDots() {
        campMenu = false
        actions.notificationAccess()
    }

    /** Placing a widget: allocate an id, get the bind permission if needed, then its configuration if it has one. */
    fun addWidget(option: WidgetOption) {
        picker = null
        dev.vivac.launcher.campamento.VivacWidget.fromKey(option.key)?.let { return addVivacWidget(it) }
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
        if (locked) return
        if (from == to && position(packageName, from) == index) return
        val dock = shownDock().toMutableList()
        val pinned = home.pinned.toMutableList()
        var next = board
        when (from) {
            Zone.Dock -> dock.remove(packageName)
            Zone.Via -> pinned.remove(packageName)
            // Off a ladera, its cell stays empty so the others keep their places.
            is Zone.Ladera -> if (to !is Zone.Ladera) next = next.vacate(packageName)
            // Out of the petate: an app already where it lands moves rather than appearing twice.
            Zone.Petate -> if (to == Zone.Dock) dock.remove(packageName) else if (to == Zone.Via) pinned.remove(packageName)
            is Zone.Folder -> Unit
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
            is Zone.Folder -> next = next.addToFolder(to.id, packageName)
        }
        val dockTouched = from == Zone.Dock || to == Zone.Dock
        apply(HomeChange(home.copy(dock = if (dockTouched) dock else home.dock, pinned = pinned, dockChosen = home.dockChosen || dockTouched)))
        if (next != board) saveBoard(next)
    }

    private fun position(packageName: String, zone: Zone): Int = when (zone) {
        Zone.Dock -> shownDock().indexOf(packageName)
        Zone.Via -> home.pinned.indexOf(packageName)
        is Zone.Ladera -> board.onPage(zone.page).indexOfFirst { it is Shelved && it.packageName == packageName }
        Zone.Petate, is Zone.Folder -> -1
    }

    /** The ladera an app goes to: the one in view, else the last one, else a new one. */
    private fun ladera(): Int = page.takeIf { it > 0 } ?: (board.pages - 1).takeIf { it > 0 } ?: 1

    /** Shows [page]: the camp, a ladera, or the empty one past the last, where a new ladera starts. */
    fun showPage(page: Int) {
        this.page = when (page) {
            NATIVE_PAGE -> NATIVE_PAGE
            PUESTO_PAGE -> PUESTO_PAGE
            else -> page.coerceIn(if (pcPage) -1 else 0, board.pages)
        }
    }

    /** The ladera the app picker is adding to, while it is open. */
    var addingTo by mutableStateOf<Int?>(null); private set

    /** Opens the app picker for the ladera in view; the camp has its own route and dock. */
    fun openAdder() { addingTo = page.takeIf { it > 0 } }

    fun closeAdder() { addingTo = null }

    /** Puts an app on the ladera being added to, or takes it off if it is there already. */
    fun toggleOnLadera(packageName: String) {
        val at = addingTo ?: return
        saveBoard(if (Shelved(packageName, at) in board.items) board.removeApp(packageName) else board.addApp(packageName, at))
        // Emptied, the ladera is gone: the picker stays on the empty one at the end.
        addingTo = at.coerceAtMost(board.pages)
    }

    fun editWidget(id: Int) { editing = id }
    fun stopEditing() { editing = null }

    /** The rows a widget is drawn at: the ones you chose, else its own. */
    fun widgetRows(id: Int): Int = board.placed(id)?.rows?.takeIf { it > 0 } ?: vivacWidgets[id]?.rows ?: widgets.defaultRows(id)

    fun resizeWidget(id: Int, delta: Int) = saveBoard(board.resize(id, widgetRows(id) + delta))

    fun shiftWidget(id: Int, delta: Int) = saveBoard(board.shift(id, delta))

    /** Sends a widget to [page] (one past the last opens a new ladera) and shows you where it went. */
    fun moveWidget(id: Int, page: Int) {
        editing = null
        saveBoard(board.moveTo(id, page))
        showPage(board.placed(id)?.page ?: 0)
    }

    /** A shortcut or folder dragged onto a ladera lands at [index] there. */
    fun moveItem(item: dev.vivac.launcher.campamento.Item, to: Zone, index: Int) {
        if (to is Zone.Ladera && !locked) saveBoard(board.moveItem(item, to.page, index))
    }

    /** A widget dragged onto a page lands at [index] there; only pages (the camp and the laderas) take widgets. */
    fun dropWidget(id: Int, to: Zone, index: Int) {
        if (to is Zone.Ladera && !locked) saveBoard(board.insertWidget(id, to.page, index))
    }

    /** The name Android gives the app, to go back to. */
    fun originalLabel(packageName: String): String? = installed.find { it.packageName == packageName }?.label

    /** Gives the app [label]; blank, or its own name, goes back to that. */
    fun rename(packageName: String, label: String) {
        renaming = null
        val name = label.trim()
        names = if (name.isEmpty() || name == originalLabel(packageName)) names - packageName else names + (packageName to name)
        store.put(mapOf(KEY_NAMES to encodeNames(names)))
        apps = named()
    }

    /** The app being put in a folder: the sheet that lists folders, or makes one. */
    var folderPicker by mutableStateOf<InstalledApp?>(null); private set
    /** The folder open on screen. */
    var openFolder by mutableStateOf<String?>(null); private set

    fun cancelFolderPicker() { folderPicker = null }

    /** A new folder with the app, in its place on a ladera or on the one in view; it opens to be named. */
    fun newFolder(packageName: String) {
        folderPicker = null
        saveBoard(board.newFolder("Carpeta", packageName, ladera()).let { it.withoutDockAndVia(packageName) })
        openFolder = board.folderOf(packageName)?.id
    }

    fun putInFolder(packageName: String, id: String) {
        folderPicker = null
        saveBoard(board.addToFolder(id, packageName).withoutDockAndVia(packageName))
    }

    /** An app in a folder lives there alone: it leaves the dock and the route. */
    private fun WidgetBoard.withoutDockAndVia(packageName: String): WidgetBoard {
        val inDock = packageName in shownDock()
        if (inDock || packageName in home.pinned) {
            apply(HomeChange(home.copy(dock = if (inDock) shownDock() - packageName else home.dock, pinned = home.pinned - packageName, dockChosen = home.dockChosen || inDock)))
        }
        return this
    }

    fun openFolder(id: String) { if (board.folder(id) != null) openFolder = id }
    fun closeFolder() { openFolder = null }

    fun renameFolder(id: String, name: String) {
        if (name.isNotBlank()) saveBoard(board.renameFolder(id, name.trim()))
    }

    fun takeOutOfFolder(id: String, packageName: String) {
        saveBoard(board.removeFromFolder(id, packageName))
        if (board.folder(id) == null) openFolder = null
    }

    fun cancelRename() {
        renaming = null
    }

    private fun named() = installed.map { app ->
        val renamed = names[app.packageName]?.let { app.copy(label = it) } ?: app
        categoryFor[app.packageName]?.let { renamed.copy(category = it) } ?: renamed
    }

    /** A blank [name] gives the app back Android's category. */
    fun chooseCategory(packageName: String, name: String) {
        categorizing = null
        val n = name.trim()
        categoryFor = if (n.isEmpty()) categoryFor - packageName else categoryFor + (packageName to n)
        store.put(mapOf(KEY_CATEGORY_FOR to encodeNames(categoryFor)))
        apps = named()
    }

    fun cancelCategory() { categorizing = null }

    fun openPinned(packageName: String, id: String) = actions.openShortcut(packageName, id)

    /** A held shortcut on a ladera: take it off, or see its app's info. */
    fun openShortcutMenu(packageName: String, id: String, label: String) {
        val app = apps.find { it.packageName == packageName } ?: return
        menu = OpenMenu(app, listOf(MenuEntry.UnpinShortcut(AppShortcut(id, label)), MenuEntry.Info), canReadShortcuts = true)
    }

    fun unpinShortcut(packageName: String, id: String) {
        saveBoard(board.removeShortcut(packageName, id))
        actions.pinShortcuts(packageName, board.shortcutsOf(packageName))
    }

    /** Reads the layout again: another screen (an app's "add to home screen") may have changed it meanwhile. */
    fun reload() {
        board = loadBoard()
    }

    fun removeWidget(id: Int) {
        editing = null
        campMenu = false
        if (id < 0) saveVivacWidgets(vivacWidgets - id) else widgets.delete(id)
        val under = stacks[id].orEmpty()
        when {
            // The top of a stack goes: the next one takes its place, with the rest under it.
            under.isNotEmpty() -> {
                saveBoard(board.replace(id, under.first()))
                saveStacks(stacks - id + (under.first() to under.drop(1)))
            }
            else -> {
                stacks.entries.firstOrNull { id in it.value }?.let { (top, list) -> saveStacks(stacks + (top to list - id)) }
                saveBoard(board.remove(id))
            }
        }
    }

    private fun afterBind(id: Int) {
        if (widgets.needsConfiguring(id)) widgets.requestConfigure(id) else placeWidget(id)
    }

    private fun placeWidget(id: Int) {
        pendingWidget = -1
        land(id)
    }

    /** The saved board, without widgets Android no longer has, its laderas tidied (rows before a widget keep their free cells). */
    private fun loadBoard() = WidgetBoard.decode(store.get(KEY_WIDGETS)).let { b ->
        val ours = dev.vivac.launcher.campamento.VivacWidget.decode(store.get(KEY_VIVAC_WIDGETS))
        WidgetBoard(b.items.filter { it !is Placed || (if (it.id < 0) it.id in ours else widgets.exists(it.id)) }).tidied()
    }

    private fun saveBoard(next: WidgetBoard) {
        board = next
        store.put(mapOf(KEY_WIDGETS to next.encode()))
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
        /**
         * The computer's workspaces 11-20, as a page of vivac's own, between the touchpad and the camp. Negative, so every
         * rule for laderas (page > 0) leaves it out and Back from it goes home as from the touchpad; not -1, the touchpad.
         */
        const val NATIVE_PAGE = -3
        /** The puesto: how the phone reaches the computer, directly left of the camp. */
        const val PUESTO_PAGE = -2
        const val KEY_DOCK = "dock"
        const val KEY_PINNED = "pinned"
        const val KEY_HIDDEN = "hidden"
        const val KEY_WIDGETS = "widgets"
        const val KEY_RECENT = "recent"
        const val KEY_NAMES = "names"
        const val KEY_LOCKED = "locked"
        const val KEY_DOUBLE_TAP = "doubleTapLock"
        const val KEY_OWN_SHADE = "ownShade"
        const val KEY_PC_LINK = "pcLink"
        const val KEY_TS_CELL = "tsOnCell"
        const val KEY_SPEECH_MODEL = "speechModel"
        const val KEY_UPDATE_TRIED = "updateTried"
        const val KEY_WALLPAPER = "wallpaper"
        const val KEY_VEIL = "veil"
        const val KEY_BLUR_SHEETS = "blurSheets"
        const val KEY_BLUR_WALLPAPER = "blurWallpaper"
        private const val LOCK_REFUSED = "Android no dejó cambiar la pantalla de bloqueo."
        const val KEY_COLUMNS = "columns"
        const val KEY_LABELS = "labels"
        const val KEY_TINT_WIDGETS = "tintWidgets"
        const val KEY_COUNTS = "counts"
        const val KEY_SWIPE_UP = "swipeUp"
        const val KEY_SWIPE_DOWN = "swipeDown"
        const val KEY_SWIPE_UP_APP = "swipeUpApp"
        const val KEY_SWIPE_DOWN_APP = "swipeDownApp"
        const val KEY_QUICK = "quick"
        const val KEY_AIRPODS = "airPodsLast"
        const val KEY_AIRPODS_PLACE = "airPodsPlace"
        private const val FIX_EVERY = 8
        const val KEY_HIDDEN_NOTICES = "hiddenNotices"
        const val KEY_FIXED_FOLDED = "fixedFolded"
        const val KEY_VIVAC_WIDGETS = "vivacWidgets"

        /** Chat apps whose notifications make a vivac chats widget. */
        private val CHAT_APPS = setOf(
            "com.whatsapp", "com.whatsapp.w4b", "org.thoughtcrime.securesms", "im.molly.app", "org.telegram.messenger",
            "com.google.android.apps.messaging", "com.android.messaging", "org.fossify.messages", "chat.simplex.app",
        )

        /** The Android page each quick switch opens, for the ones vivac cannot switch itself. */
        private val PAGE_OF = mapOf(
            dev.vivac.launcher.avisos.Control.WIFI to SystemPage.WIFI,
            dev.vivac.launcher.avisos.Control.BLUETOOTH to SystemPage.BLUETOOTH,
            dev.vivac.launcher.avisos.Control.DATOS to SystemPage.DATOS,
            dev.vivac.launcher.avisos.Control.AVION to SystemPage.AVION,
            dev.vivac.launcher.avisos.Control.ALARMA to SystemPage.ALARMAS,
            dev.vivac.launcher.avisos.Control.AHORRO to SystemPage.AHORRO,
            dev.vivac.launcher.avisos.Control.MICRO to SystemPage.PRIVACIDAD,
            dev.vivac.launcher.avisos.Control.CAMARA to SystemPage.PRIVACIDAD,
            dev.vivac.launcher.avisos.Control.UBICACION to SystemPage.UBICACION,
            dev.vivac.launcher.avisos.Control.ENVIAR to SystemPage.ENVIAR,
            dev.vivac.launcher.avisos.Control.COMPARTIR to SystemPage.COMPARTIR,
            dev.vivac.launcher.avisos.Control.VOLUMEN to SystemPage.VOLUMEN,
            dev.vivac.launcher.avisos.Control.NFC to SystemPage.NFC,
            dev.vivac.launcher.avisos.Control.TEMA to SystemPage.TEMA,
            dev.vivac.launcher.avisos.Control.LUZ to SystemPage.LUZ,
        )
        const val KEY_ICONS = "icons"
        const val KEY_CONTACTS = "searchContacts"
        const val KEY_FILES = "searchFiles"
        const val KEY_PROTECT_HIDDEN = "protectHidden"
        const val KEY_SEARCHES = "searches"
        const val KEY_PROFILES = "profiles"
        const val KEY_CATEGORY_FOR = "categoryFor"
        const val KEY_PAUSE_FOR = "pauseFor"
        const val KEY_FLICK_FOR = "flickFor"
        const val KEY_STACKS = "stacks"

        private fun decodeStacks(raw: String?): Map<Int, List<Int>> = raw.orEmpty().split(",").mapNotNull { part ->
            val top = part.substringBefore("=").toIntOrNull() ?: return@mapNotNull null
            top to part.substringAfter("=", "").split("|").mapNotNull { it.toIntOrNull() }
        }.toMap().filterValues { it.isNotEmpty() }
        const val KEY_PROFILE_NOW = "profileNow"
        const val KEY_CALENDAR = "searchCalendar"
        const val KEY_ICON_PACK = "iconPack"
        const val KEY_ICON_FOR = "iconFor"

        private fun encodeNames(names: Map<String, String>) =
            names.entries.joinToString(",") { (pkg, name) -> pkg + "=" + java.net.URLEncoder.encode(name, "UTF-8") }

        private fun decodeNames(raw: String?): Map<String, String> = raw.orEmpty().split(",").mapNotNull { part ->
            val (pkg, name) = part.split("=", limit = 2).takeIf { it.size == 2 } ?: return@mapNotNull null
            pkg to java.net.URLDecoder.decode(name, "UTF-8")
        }.toMap()
        const val RECENT_MAX = 5
    }
}
