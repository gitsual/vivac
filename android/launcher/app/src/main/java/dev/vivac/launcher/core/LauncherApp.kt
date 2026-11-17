package dev.vivac.launcher.core

import android.content.Context
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import dev.vivac.launcher.campamento.CampamentoScreen
import dev.vivac.launcher.campamento.PhoneFacts
import dev.vivac.launcher.campamento.WidgetDeck
import dev.vivac.launcher.petate.AppMenuSheet
import dev.vivac.launcher.petate.PetateScreen
import dev.vivac.launcher.widgets.CampMenuSheet
import dev.vivac.launcher.widgets.PageMenu
import dev.vivac.launcher.widgets.PlacedWidget
import dev.vivac.launcher.widgets.WidgetPickerSheet
import dev.vivac.launcher.widgets.WidgetMenuSheet

/** How placed widgets are drawn: their live view (Android's AppWidgetHostView in production), told its size. */
interface WidgetViews {
    /** The live view; holding a finger on it calls [onLongPress]. */
    fun view(context: Context, id: Int, onLongPress: () -> Unit): View?
    fun resize(view: View, widthDp: Float, heightDp: Float)
}

/** The whole launcher on screen, driven by [launcher]. */
@Composable
fun LauncherApp(launcher: Launcher, stamp: String, facts: PhoneFacts, actions: Actions, widgetViews: WidgetViews) {
    BackHandler(enabled = launcher.screen == Screen.PETATE || launcher.editing) { launcher.back() }
    AnimatedContent(launcher.screen, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "screen") { current ->
        when (current) {
            Screen.CAMPAMENTO -> CampamentoScreen(
                stamp = stamp,
                facts = facts,
                apps = launcher.visibleApps(),
                home = launcher.home,
                onOpenApp = launcher::openApp,
                onAppMenu = launcher::openMenu,
                onOpenPetate = launcher::openPetate,
                onOpenSettings = actions::systemSettings,
                onOpenAbout = actions::securityUpdates,
                onShowNotifications = actions::showNotifications,
                board = launcher.board,
                page = launcher.currentPage,
                onPage = launcher::showPage,
                deck = WidgetDeck(
                    view = widgetViews::view,
                    resizeView = widgetViews::resize,
                    label = launcher::widgetLabel,
                    editing = launcher.editing,
                    pageCount = launcher.board.pages.size,
                    onResize = launcher::resizeWidget,
                    onShift = launcher::shiftWidget,
                    onRemove = launcher::removeWidget,
                    onMenu = launcher::openWidgetMenu,
                ),
                onCampMenu = { launcher.openCampMenu() },
                onDoneEditing = launcher::finishEditing,
                onDrop = launcher::drop,
            )
            Screen.PETATE -> PetateScreen(
                apps = launcher.apps,
                hidden = launcher.home.hidden.toSet(),
                focusSearch = launcher.focusSearch,
                onOpenApp = launcher::openFromPetate,
                onAppMenu = launcher::openMenu,
                recent = launcher.visibleRecent().mapNotNull { pkg -> launcher.apps.find { it.packageName == pkg } },
            )
        }
    }
    launcher.campMenu?.let { page ->
        CampMenuSheet(
            page = PageMenu(
                page = page,
                placed = launcher.placedWidgets().map { PlacedWidget(it.id, it.label) },
                apps = launcher.board.pages[page].apps.size,
            ),
            dotsAllowed = actions.dotsAllowed(),
            onAdd = launcher::showPicker,
            onNewPage = launcher::newPage,
            onRemovePage = { launcher.removePage(page) },
            onEdit = launcher::startEditing,
            onRemove = launcher::removeWidget,
            onAllowDots = launcher::allowDots,
            onDismiss = launcher::dismissCampMenu,
        )
    }
    launcher.picker?.let { options ->
        WidgetPickerSheet(options, onPick = launcher::addWidget, onDismiss = launcher::dismissPicker)
    }
    launcher.widgetMenu?.let { id ->
        val placed = launcher.board.placed(id) ?: return@let
        val page = launcher.board.pageOf(id)
        val onPage = launcher.board.pages[page].items
        WidgetMenuSheet(
            label = launcher.widgetLabel(id),
            cols = placed.cols,
            rows = placed.rows,
            page = page,
            pages = launcher.board.pages.size,
            first = onPage.firstOrNull() == placed,
            last = onPage.lastOrNull() == placed,
            onResize = { cols, rows -> launcher.resizeWidget(id, cols, rows) },
            onShift = { launcher.reorderWidget(id, it) },
            onMove = { launcher.moveWidget(id, it) },
            onRemove = { launcher.removeWidget(id) },
            onDismiss = launcher::dismissWidgetMenu,
        )
    }
    launcher.menu?.let { m ->
        AppMenuSheet(
            app = m.app,
            entries = m.entries,
            canReadShortcuts = m.canReadShortcuts,
            onDismiss = launcher::dismissMenu,
            onPick = launcher::pick,
        )
    }
}
