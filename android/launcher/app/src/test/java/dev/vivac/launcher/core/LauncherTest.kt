package dev.vivac.launcher.core

import dev.vivac.launcher.apps.InstalledApp
import dev.vivac.launcher.campamento.Board
import dev.vivac.launcher.campamento.Page
import dev.vivac.launcher.campamento.Placed
import dev.vivac.launcher.campamento.Shelved
import dev.vivac.launcher.petate.AppShortcut
import dev.vivac.launcher.petate.MenuEntry
import dev.vivac.launcher.widgets.WidgetOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherTest {
    private val termux = InstalledApp("Termux", "com.termux", false)
    private val signal = InstalledApp("Signal", "org.thoughtcrime.securesms", false)
    private val maps = InstalledApp("Organic Maps", "app.organicmaps", false)
    private val settings = InstalledApp("Ajustes", "com.android.settings", true)
    private val clock = WidgetOption("clock/Clock", "Reloj", "Reloj", "clock", "2 × 2")

    private val source = FakeSource(listOf(termux, signal, maps, settings))
    private val store = FakeStore()
    private val actions = FakeActions()
    private val widgets = FakeWidgets()
    private fun launcher() = Launcher(source, store, actions, widgets).also { it.refresh() }

    @Test
    fun `it starts on the camp with the default dock of installed favourites`() {
        val l = launcher()
        assertEquals(Screen.CAMPAMENTO, l.screen)
        assertEquals(listOf("com.termux", "org.thoughtcrime.securesms"), l.shownDock())
    }

    @Test
    fun `opening the petate from the search pill asks for the keyboard, home brings you back`() {
        val l = launcher()
        l.openPetate(search = true)
        assertEquals(Screen.PETATE, l.screen)
        assertTrue(l.focusSearch)
        l.onHomePressed()
        assertEquals(Screen.CAMPAMENTO, l.screen)
    }

    @Test
    fun `opening an app from the petate returns to the camp`() {
        val l = launcher()
        l.openPetate(search = false)
        l.openFromPetate("app.organicmaps")
        assertEquals(listOf("open:app.organicmaps"), actions.calls)
        assertEquals(Screen.CAMPAMENTO, l.screen)
    }

    @Test
    fun `the menu lists shortcuts and the toggles for the current state`() {
        actions.shortcuts = mapOf("com.termux" to listOf(AppShortcut("s", "Sesión")))
        val l = launcher()
        l.openMenu("com.termux")
        val menu = l.menu!!
        assertEquals(termux, menu.app)
        assertEquals(
            listOf(MenuEntry.Shortcut(AppShortcut("s", "Sesión")), MenuEntry.Dock(true), MenuEntry.Pin(false), MenuEntry.Ladera(false), MenuEntry.Hide(false), MenuEntry.Info, MenuEntry.Uninstall),
            menu.entries,
        )
    }

    @Test
    fun `a menu for an app that is gone does not open`() {
        val l = launcher()
        l.openMenu("not.there")
        assertNull(l.menu)
    }

    @Test
    fun `picking dock, pin and hide changes the layout and stores it`() {
        val l = launcher()
        l.openMenu("app.organicmaps"); l.pick(MenuEntry.Dock(false))
        assertEquals(listOf("com.termux", "org.thoughtcrime.securesms", "app.organicmaps"), l.home.dock)
        l.openMenu("app.organicmaps"); l.pick(MenuEntry.Pin(false))
        l.openMenu("com.termux"); l.pick(MenuEntry.Hide(false))
        assertNull(l.menu)
        assertEquals(listOf("org.thoughtcrime.securesms", "app.organicmaps"), l.home.dock)
        assertEquals("app.organicmaps", store.values["pinned"])
        assertEquals("com.termux", store.values["hidden"])
        assertFalse(termux in l.visibleApps())
    }

    @Test
    fun `a refused change is said out loud and changes nothing`() {
        store.values["dock"] = "a,b,c,com.termux"
        source.apps = source.apps + listOf("a", "b", "c").map { InstalledApp(it, it, false) }
        val l = launcher()
        l.openMenu("app.organicmaps"); l.pick(MenuEntry.Dock(false))
        assertEquals(listOf("say:El dock ya tiene 4 apps: quita una primero."), actions.calls)
    }

    @Test
    fun `shortcut, info and uninstall entries hand over to Android`() {
        val l = launcher()
        l.openMenu("com.termux"); l.pick(MenuEntry.Shortcut(AppShortcut("s", "Sesión")))
        l.openMenu("com.termux"); l.pick(MenuEntry.Info)
        l.openMenu("com.termux"); l.pick(MenuEntry.Uninstall)
        assertEquals(listOf("shortcut:com.termux/s", "info:com.termux", "uninstall:com.termux"), actions.calls)
    }

    @Test
    fun `layout is read back from storage and uninstalled apps are forgotten`() {
        store.values += mapOf("dock" to "app.organicmaps,gone", "pinned" to "gone,com.termux", "hidden" to "gone")
        val l = launcher()
        assertEquals(listOf("app.organicmaps"), l.home.dock)
        assertEquals(listOf("com.termux"), l.home.pinned)
        assertEquals("app.organicmaps", store.values["dock"])
    }

    @Test
    fun `an empty app list right after boot never wipes the layout`() {
        store.values["dock"] = "app.organicmaps"
        source.apps = emptyList()
        val l = launcher()
        assertEquals(listOf("app.organicmaps"), l.home.dock)
    }

    @Test
    fun `a widget Android already allows is placed straight away`() {
        widgets.offered = listOf(clock)
        val l = launcher()
        l.openCampMenu()
        l.showPicker()
        assertNull(l.campMenu)
        assertEquals(listOf(clock), l.picker)
        widgets.cells[1] = 2 to 2
        l.addWidget(clock)
        assertNull(l.picker)
        assertEquals(listOf(Placed(1, 2, 2)), l.board.pages[0].widgets)
        assertEquals("1:2:2", store.values["board"])
    }

    @Test
    fun `a widget needing permission waits for the bind dialog, then its configuration`() {
        widgets.allowed = false
        widgets.configurable = setOf(clock.key)
        val l = launcher()
        l.addWidget(clock)
        assertEquals(listOf("askBind:1"), widgets.calls)
        widgets.accept(1)
        l.onWidgetResult(WidgetStep.BIND, ok = true)
        assertEquals(listOf("askBind:1", "configure:1"), widgets.calls)
        assertTrue(l.board.ids.isEmpty())
        l.onWidgetResult(WidgetStep.CONFIGURE, ok = true)
        assertEquals(listOf(1), l.board.ids)
        assertEquals(-1, l.pendingWidget)
    }

    @Test
    fun `a cancelled bind or configuration frees the widget id`() {
        widgets.allowed = false
        val l = launcher()
        l.addWidget(clock)
        l.onWidgetResult(WidgetStep.BIND, ok = false)
        assertEquals(listOf("askBind:1", "delete:1"), widgets.calls)
        assertTrue(l.board.ids.isEmpty())
        assertEquals(-1, l.pendingWidget)
    }

    @Test
    fun `a stray result with nothing pending is ignored`() {
        val l = launcher()
        l.onWidgetResult(WidgetStep.CONFIGURE, ok = true)
        assertTrue(l.board.ids.isEmpty())
        assertTrue(widgets.calls.isEmpty())
    }

    @Test
    fun `the pending widget survives the activity being recreated`() {
        widgets.allowed = false
        val l = launcher()
        l.addWidget(clock)
        val again = Launcher(source, store, actions, widgets, pendingWidget = l.pendingWidget).also { it.refresh() }
        widgets.accept(1)
        again.onWidgetResult(WidgetStep.BIND, ok = true)
        assertEquals(listOf(1), again.board.ids)
    }

    @Test
    fun `removing a widget frees it, and widgets whose app is gone are dropped on start`() {
        widgets.placed = mutableMapOf(1 to "a", 2 to "b")
        store.values["widgets"] = "1,2,3"
        val l = launcher()
        assertEquals(listOf(1, 2), l.board.ids)
        l.openCampMenu()
        l.removeWidget(1)
        assertNull(l.campMenu)
        assertEquals(listOf(2), l.board.ids)
        assertEquals(listOf("delete:1"), widgets.calls)
        assertEquals(listOf(PlacedLabel(2, "b")), l.placedWidgets())
    }

    @Test
    fun `allowing dots closes the camp menu and opens the system page`() {
        val l = launcher()
        l.openCampMenu()
        l.allowDots()
        assertNull(l.campMenu)
        assertEquals(listOf("notificationAccess"), actions.calls)
    }

    @Test
    fun `back from the petate and dismissing sheets`() {
        val l = launcher()
        l.openPetate(false)
        assertTrue(l.back())
        assertEquals(Screen.CAMPAMENTO, l.screen)
        assertFalse(l.back())
        l.openMenu("com.termux"); l.dismissMenu(); assertNull(l.menu)
        l.openCampMenu(); l.dismissCampMenu(); assertNull(l.campMenu)
        widgets.offered = listOf(clock); l.showPicker(); l.dismissPicker(); assertNull(l.picker)
    }

    @Test
    fun `home pressed closes any open sheet too`() {
        val l = launcher()
        l.openMenu("com.termux")
        l.onHomePressed()
        assertNull(l.menu)
    }

    @Test
    fun `the last pitch remembers what you opened, newest first, five at most, without repeats`() {
        val l = launcher()
        l.openApp("com.termux")
        l.openFromPetate("app.organicmaps")
        l.openApp("com.termux")
        assertEquals(listOf("com.termux", "app.organicmaps"), l.recent)
        listOf("a", "b", "c", "d").forEach { l.openApp(it) }
        assertEquals(listOf("d", "c", "b", "a", "com.termux"), l.recent)
    }

    @Test
    fun `the last pitch survives a restart and forgets uninstalled apps`() {
        launcher().apply { openApp("org.thoughtcrime.securesms"); openApp("com.termux") }
        source.apps = listOf(termux, maps, settings)
        assertEquals(listOf("com.termux"), launcher().recent)
    }

    @Test
    fun `hidden apps stay out of the last pitch`() {
        val l = launcher()
        l.openApp("com.termux")
        l.openApp("app.organicmaps")
        l.openMenu("app.organicmaps")
        l.pick(MenuEntry.Hide(false))
        assertEquals(listOf("com.termux"), l.visibleRecent())
    }

    private fun withWidgets(vararg ids: Int): Launcher {
        ids.forEach { widgets.placed[it] = "w$it" }
        store.values["widgets"] = ids.joinToString(",")
        return launcher()
    }

    @Test
    fun `a long press on a widget opens its card, and dismissing closes it`() {
        val l = withWidgets(1, 2)
        l.openWidgetMenu(2)
        assertEquals(2, l.widgetMenu)
        l.dismissWidgetMenu()
        assertNull(l.widgetMenu)
    }

    @Test
    fun `resizing from the card is kept, within the grid`() {
        val l = withWidgets(1)
        l.resizeWidget(1, 2, 3)
        assertEquals(Placed(1, 2, 3), l.board.placed(1))
        assertEquals("1:2:3", store.values["board"])
        l.resizeWidget(1, 0, 0)
        assertEquals(Placed(1, 1, 1), l.board.placed(1))
    }

    @Test
    fun `moving a widget to a new ladera shows that ladera, and home brings you back to the camp`() {
        val l = withWidgets(1, 2)
        l.openWidgetMenu(2)
        l.moveWidget(2, page = l.board.pages.size)
        assertEquals(2, l.board.pages.size)
        assertEquals(listOf(2), l.board.pages[1].ids)
        assertEquals(1, l.currentPage)
        assertNull(l.widgetMenu)
        l.onHomePressed()
        assertEquals(0, l.currentPage)
        l.showPage(5)
        assertEquals(1, l.currentPage)
    }

    @Test
    fun `widgets move earlier and later on their page`() {
        val l = withWidgets(1, 2)
        l.reorderWidget(2, -1)
        assertEquals(listOf(2, 1), l.board.ids)
        assertEquals("2:4:1,1:4:1", store.values["board"])
    }

    @Test
    fun `removing a widget from its card closes the card`() {
        val l = withWidgets(1)
        l.openWidgetMenu(1)
        l.removeWidget(1)
        assertNull(l.widgetMenu)
        assertEquals(emptyList<Int>(), l.board.ids)
    }

    @Test
    fun `an app goes on the ladera you are looking at, or the last one, or a new one`() {
        val l = launcher()
        l.openMenu("com.termux"); l.pick(MenuEntry.Ladera(false))
        assertEquals(listOf(Shelved("com.termux")), l.board.pages[1].items)
        l.showPage(0)
        l.openMenu("app.organicmaps"); l.pick(MenuEntry.Ladera(false))
        assertEquals(listOf("com.termux", "app.organicmaps"), l.board.apps)
        l.openMenu("app.organicmaps")
        assertEquals(true, l.menu!!.entries.contains(MenuEntry.Ladera(true)))
        l.pick(MenuEntry.Ladera(true))
        assertEquals(listOf("com.termux"), l.board.apps)
    }

    @Test
    fun `hiding or uninstalling an app takes it off its ladera`() {
        val l = launcher()
        l.openMenu("com.termux"); l.pick(MenuEntry.Ladera(false))
        l.openMenu("app.organicmaps"); l.pick(MenuEntry.Ladera(false))
        l.openMenu("com.termux"); l.pick(MenuEntry.Hide(false))
        assertEquals(listOf("app.organicmaps"), l.board.apps)
        source.apps = listOf(termux, signal, settings)
        l.refresh()
        assertEquals(emptyList<String>(), l.board.apps)
    }

    private val tailscale = InstalledApp("Tailscale", "com.tailscale.ipn", false)
    private fun many() = Launcher(FakeSource(listOf(termux, signal, maps, settings, tailscale)), store, actions, widgets).also { it.refresh() }

    @Test
    fun `dragging within the dock reorders it, starting from the default favourites`() {
        val l = many()
        assertEquals(listOf("com.termux", "org.thoughtcrime.securesms", "com.tailscale.ipn"), l.shownDock())
        l.drop("com.tailscale.ipn", from = Zone.Dock, to = Zone.Dock, index = 0)
        assertEquals(listOf("com.tailscale.ipn", "com.termux", "org.thoughtcrime.securesms"), l.shownDock())
    }

    @Test
    fun `dragging within the route reorders the pitches`() {
        store.values["pinned"] = "com.termux,app.organicmaps,org.thoughtcrime.securesms"
        val l = many()
        l.drop("org.thoughtcrime.securesms", from = Zone.Via, to = Zone.Via, index = 0)
        assertEquals(listOf("org.thoughtcrime.securesms", "com.termux", "app.organicmaps"), l.home.pinned)
    }

    @Test
    fun `an app dragged from the route to the dock leaves the route, and back again`() {
        store.values["pinned"] = "app.organicmaps"
        val l = many()
        l.drop("app.organicmaps", from = Zone.Via, to = Zone.Dock, index = 1)
        assertEquals(listOf("com.termux", "app.organicmaps", "org.thoughtcrime.securesms", "com.tailscale.ipn"), l.shownDock())
        assertEquals(emptyList<String>(), l.home.pinned)
        l.drop("com.termux", from = Zone.Dock, to = Zone.Via, index = 0)
        assertEquals(listOf("com.termux"), l.home.pinned)
        assertEquals(false, "com.termux" in l.shownDock())
    }

    @Test
    fun `a full dock refuses one more and says why, keeping things where they were`() {
        store.values["dock"] = "com.termux,org.thoughtcrime.securesms,com.tailscale.ipn,com.android.settings"
        store.values["pinned"] = "app.organicmaps"
        val l = many()
        l.drop("app.organicmaps", from = Zone.Via, to = Zone.Dock, index = 0)
        assertEquals(listOf("app.organicmaps"), l.home.pinned)
        assertEquals(4, l.shownDock().size)
        assertTrue(actions.calls.any { it.startsWith("say:") })
    }

    @Test
    fun `apps move between the camp and a ladera, and within a ladera, by dragging`() {
        val l = many()
        l.drop("com.termux", from = Zone.Dock, to = Zone.Ladera(1), index = 0)
        assertEquals(listOf("com.termux"), l.board.apps)
        assertEquals(false, "com.termux" in l.shownDock())
        l.drop("app.organicmaps", from = Zone.Petate, to = Zone.Ladera(1), index = 0)
        assertEquals(listOf("app.organicmaps", "com.termux"), l.board.apps)
        l.drop("com.termux", from = Zone.Ladera(1), to = Zone.Ladera(1), index = 0)
        assertEquals(listOf("com.termux", "app.organicmaps"), l.board.apps)
        l.drop("com.termux", from = Zone.Ladera(1), to = Zone.Via, index = 0)
        assertEquals(listOf("app.organicmaps"), l.board.apps)
        assertEquals(listOf("com.termux"), l.home.pinned)
    }

    @Test
    fun `dropping where it already is changes nothing`() {
        store.values["pinned"] = "com.termux"
        val l = many()
        l.drop("com.termux", from = Zone.Via, to = Zone.Via, index = 0)
        assertEquals(listOf("com.termux"), l.home.pinned)
        assertEquals(emptyList<String>(), actions.calls)
    }

    @Test
    fun `a dock you emptied stays empty, also after a restart`() {
        val l = many()
        l.shownDock().forEach { l.drop(it, from = Zone.Dock, to = Zone.Ladera(1), index = 0) }
        assertEquals(emptyList<String>(), l.shownDock())
        assertEquals(emptyList<String>(), many().shownDock())
    }

    @Test
    fun `pinning before ever choosing a dock keeps the default favourites after a restart`() {
        val l = many()
        l.openMenu("app.organicmaps"); l.pick(MenuEntry.Pin(false))
        assertEquals(listOf("com.termux", "org.thoughtcrime.securesms", "com.tailscale.ipn"), many().shownDock())
    }

    @Test
    fun `the old flat widget list moves onto the Campamento at full width and is stored the new way`() {
        widgets.placed = mutableMapOf(1 to "a", 2 to "b")
        widgets.cells = mutableMapOf(1 to (2 to 2), 2 to (4 to 3))
        store.values["widgets"] = "1,2,3"
        val l = launcher()
        assertEquals(Board(listOf(Page(listOf(Placed(1, 4, 2), Placed(2, 4, 3))))), l.board)
        assertEquals("1:4:2,2:4:3", store.values["board"])
    }

    @Test
    fun `the stored pages win over the old list, and gone widgets are dropped from every page`() {
        widgets.placed = mutableMapOf(1 to "a", 3 to "c")
        store.values += mapOf("board" to "1:2:2|2:1:1,3:1:1|", "widgets" to "9")
        val l = launcher()
        assertEquals(listOf(Page(listOf(Placed(1, 2, 2))), Page(listOf(Placed(3, 1, 1))), Page()), l.board.pages)
    }

    @Test
    fun `a new screen is added from the camp menu and shown`() {
        val l = launcher()
        l.openCampMenu(0)
        l.newPage()
        assertNull(l.campMenu)
        assertEquals(2, l.board.pages.size)
        assertEquals(1, l.currentPage)
        assertEquals("|", store.values["board"])
    }

    @Test
    fun `the camp menu adds widgets to the page it was opened from`() {
        widgets.offered = listOf(clock)
        widgets.cells[1] = 3 to 2
        store.values["board"] = "|"
        val l = launcher()
        l.openCampMenu(1)
        assertEquals(1, l.campMenu)
        assertEquals(1, l.currentPage)
        l.showPicker()
        l.addWidget(clock)
        assertEquals(listOf(Page(), Page(listOf(Placed(1, 3, 2)))), l.board.pages)
    }

    @Test
    fun `the camp menu lists the widgets of its own page`() {
        widgets.placed = mutableMapOf(1 to "Reloj", 2 to "Tiempo")
        store.values["board"] = "1:4:1|2:2:2"
        val l = launcher()
        l.openCampMenu(1)
        assertEquals(listOf(PlacedLabel(2, "Tiempo")), l.placedWidgets())
        l.dismissCampMenu()
        l.showPage(0)
        assertEquals(listOf(PlacedLabel(1, "Reloj")), l.placedWidgets())
    }

    @Test
    fun `removing a screen frees its widgets and shows the one before it, the Campamento stays`() {
        widgets.placed = mutableMapOf(1 to "a", 2 to "b", 3 to "c")
        store.values["board"] = "1:4:1|2:2:2,3:1:1|"
        val l = launcher()
        l.openCampMenu(1)
        l.removePage(1)
        assertNull(l.campMenu)
        assertEquals(listOf("delete:2", "delete:3"), widgets.calls)
        assertEquals(listOf(Page(listOf(Placed(1, 4, 1))), Page()), l.board.pages)
        assertEquals(0, l.currentPage)
        assertEquals("1:4:1|", store.values["board"])
        l.removePage(0)
        assertEquals(2, l.board.pages.size)
        assertEquals(listOf("delete:2", "delete:3"), widgets.calls)
    }

    @Test
    fun `showing a page stays within the pages there are`() {
        store.values["board"] = "|"
        val l = launcher()
        l.showPage(5)
        assertEquals(1, l.currentPage)
        l.showPage(-1)
        assertEquals(0, l.currentPage)
    }

    @Test
    fun `edit mode resizes and moves widgets between pages, following them, and back leaves it`() {
        widgets.placed = mutableMapOf(1 to "a", 2 to "b")
        store.values["board"] = "1:4:1,2:2:2|"
        val l = launcher()
        l.openCampMenu(0)
        l.startEditing()
        assertTrue(l.editing)
        assertNull(l.campMenu)
        l.resizeWidget(2, 3, 9)
        assertEquals(Placed(2, 3, 6), l.board.pages[0].widgets[1])
        assertEquals("1:4:1,2:3:6|", store.values["board"])
        l.shiftWidget(2, +1)
        assertEquals(listOf(Placed(2, 3, 6)), l.board.pages[1].widgets)
        assertEquals(1, l.currentPage)
        // Past the last page nothing moves: no screen is made on the fly.
        l.shiftWidget(2, +1)
        assertEquals(2, l.board.pages.size)
        assertEquals(1, l.currentPage)
        l.shiftWidget(2, -1)
        assertEquals(listOf(1, 2), l.board.pages[0].ids)
        assertEquals(0, l.currentPage)
        assertTrue(l.back())
        assertFalse(l.editing)
        l.startEditing()
        l.finishEditing()
        assertFalse(l.editing)
    }

    @Test
    fun `removing a widget in edit mode keeps editing`() {
        widgets.placed = mutableMapOf(1 to "a")
        store.values["board"] = "1:4:1"
        val l = launcher()
        l.startEditing()
        l.removeWidget(1)
        assertTrue(l.editing)
        assertEquals(listOf("delete:1"), widgets.calls)
        assertTrue(l.board.ids.isEmpty())
    }

    @Test
    fun `home pressed goes back to the Campamento page and out of edit mode`() {
        store.values["board"] = "|"
        val l = launcher()
        l.showPage(1)
        l.startEditing()
        l.onHomePressed()
        assertEquals(0, l.currentPage)
        assertFalse(l.editing)
    }

    @Test
    fun `the page a widget is waiting for survives the activity being recreated`() {
        widgets.allowed = false
        widgets.offered = listOf(clock)
        store.values["board"] = "|"
        val l = launcher()
        l.openCampMenu(1)
        l.showPicker()
        l.addWidget(clock)
        assertEquals(1, l.pendingPage)
        val again = Launcher(source, store, actions, widgets, pendingWidget = l.pendingWidget, pendingPage = l.pendingPage).also { it.refresh() }
        widgets.accept(1)
        again.onWidgetResult(WidgetStep.BIND, ok = true)
        assertEquals(listOf(1), again.board.pages[1].ids)
    }

    @Test
    fun `a widget whose screen went away while it was set up lands on the last screen`() {
        widgets.allowed = false
        widgets.offered = listOf(clock)
        store.values["board"] = "||"
        val l = launcher()
        l.openCampMenu(2)
        l.showPicker()
        l.addWidget(clock)
        l.removePage(2)
        widgets.accept(1)
        l.onWidgetResult(WidgetStep.BIND, ok = true)
        assertEquals(listOf(1), l.board.pages[1].ids)
    }

    @Test
    fun `the laderas list moves over with its pages, heights and apps, and gone widgets are dropped`() {
        widgets.placed = mutableMapOf(1 to "a", 2 to "b", 3 to "c")
        widgets.cells = mutableMapOf(1 to (2 to 2))
        store.values["widgets"] = "1:0:0,2:1:3,@com.termux:1,9:1:2,@app.organicmaps:2,3:2:0"
        val l = launcher()
        assertEquals(
            Board(
                listOf(
                    Page(listOf(Placed(1, 4, 2))),
                    Page(listOf(Placed(2, 4, 3), Shelved("com.termux"))),
                    Page(listOf(Shelved("app.organicmaps"), Placed(3, 4, 1))),
                ),
            ),
            l.board,
        )
        assertEquals("1:4:2|2:4:3,@com.termux|@app.organicmaps,3:4:1", store.values["board"])
        // The old list is left as it was: nothing reads it again once the board is stored.
        assertEquals("1:0:0,2:1:3,@com.termux:1,9:1:2,@app.organicmaps:2,3:2:0", store.values["widgets"])
        assertEquals(l.board, launcher().board)
    }

    @Test
    fun `apps from the laderas list that are no longer installed leave on the first refresh`() {
        store.values["widgets"] = "@com.termux:1,@gone.app:1"
        val l = launcher()
        assertEquals(listOf("com.termux"), l.board.apps)
        assertEquals("|@com.termux", store.values["board"])
    }

    @Test
    fun `with nothing stored the board starts as the Campamento alone and is stored`() {
        val l = launcher()
        assertEquals(Board(), l.board)
        assertEquals("", store.values["board"])
    }

    @Test
    fun `an app goes on the ladera in view when there is one`() {
        store.values["board"] = "||"
        val l = launcher()
        l.showPage(1)
        l.openMenu("com.termux"); l.pick(MenuEntry.Ladera(false))
        assertEquals(listOf("com.termux"), l.board.pages[1].apps)
        l.showPage(0)
        l.openMenu("app.organicmaps"); l.pick(MenuEntry.Ladera(false))
        assertEquals(listOf("app.organicmaps"), l.board.pages[2].apps)
    }

    @Test
    fun `removing a ladera with apps on it only takes the apps off it`() {
        store.values["board"] = "|@com.termux"
        val l = launcher()
        l.removePage(1)
        assertEquals(Board(), l.board)
        assertEquals(emptyList<String>(), widgets.calls)
    }
}
