package dev.vivac.launcher.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vivac.launcher.apps.InstalledApp
import dev.vivac.launcher.campamento.PhoneFacts
import dev.vivac.launcher.campamento.Placed
import dev.vivac.launcher.widgets.WidgetOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Several home pages (the Campamento and its laderas), the grid and edit mode, driven through [LauncherApp]. */
@RunWith(AndroidJUnit4::class)
class HomePagesTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val termux = InstalledApp("Termux", "com.termux", false)
    private val facts = PhoneFacts("2026111301", "1 nov 2026", 25, 117, 99, true)
    private val clock = WidgetOption("clock/Clock", "Reloj", "Reloj", "clock", "2 × 2")

    private val store = FakeStore()
    private val actions = FakeActions()
    private val widgets = FakeWidgets()
    private val drawn = mutableListOf<Int>()
    /** The last size each widget's view was told, in dp. */
    private val sizes = mutableMapOf<Int, Pair<Float, Float>>()
    private val views = object : WidgetViews {
        override fun view(context: Context, id: Int, onLongPress: () -> Unit): View { drawn += id; return TextView(context).apply { text = "w$id"; tag = id } }
        override fun resize(view: View, widthDp: Float, heightDp: Float) { sizes[view.tag as Int] = widthDp to heightDp }
    }
    private lateinit var launcher: Launcher

    private fun SemanticsNodeInteraction.tap() = performSemanticsAction(SemanticsActions.OnClick)

    private fun show(board: String, placed: Map<Int, String> = emptyMap()) {
        widgets.placed = placed.toMutableMap()
        store.values["board"] = board
        launcher = Launcher(FakeSource(listOf(termux)), store, actions, widgets).also { it.refresh() }
        compose.setContent { LauncherApp(launcher, "mar 17 nov · 15:48", facts, actions, views) }
    }

    private fun goTo(page: Int) {
        compose.runOnUiThread { launcher.showPage(page) }
        compose.waitForIdle()
    }

    private fun customAction(description: String, label: String) {
        val node = compose.onNodeWithContentDescription(description).fetchSemanticsNode()
        val action = node.config[SemanticsActions.CustomActions].first { it.label == label }
        compose.runOnUiThread { action.action() }
        compose.waitForIdle()
    }

    private fun draw() {
        val root = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { root.draw(Canvas(bitmap)) }
    }

    @Test
    fun `the Campamento alone shows no page dots`() {
        show("")
        compose.onNodeWithText("CAMPAMENTO").assertExists()
        compose.onNodeWithContentDescription("Campamento, página 1 de 1").assertDoesNotExist()
    }

    @Test
    fun `a ladera shows page dots, and swiping sideways changes page`() {
        show("|")
        compose.onNodeWithContentDescription("Campamento, página 1 de 2").assertExists()
        // Inside the pages, which sit within the camp's side margins.
        compose.onRoot().performTouchInput { swipeLeft(startX = width * 0.8f, endX = width * 0.2f) }
        compose.waitForIdle()
        assertEquals(1, launcher.currentPage)
        compose.onNodeWithText("LADERA 1").assertExists()
        compose.onNodeWithText("Ladera vacía · mantén pulsado para añadir un widget").assertExists()
        compose.onNodeWithContentDescription("Ladera 1, página 2 de 2").assertExists()
        compose.onRoot().performTouchInput { swipeRight(startX = width * 0.2f, endX = width * 0.8f) }
        compose.waitForIdle()
        assertEquals(0, launcher.currentPage)
        compose.onNodeWithText("CAMPAMENTO").assertExists()
        draw()
    }

    @Test
    fun `a ladera keeps the camp's vertical swipes`() {
        show("|")
        goTo(1)
        compose.onRoot().performTouchInput { swipeDown() }
        assertEquals(listOf("notifications"), actions.calls)
        compose.onRoot().performTouchInput { swipeUp() }
        compose.waitForIdle()
        assertEquals(Screen.PETATE, launcher.screen)
    }

    @Test
    fun `the camp menu makes a new ladera and shows it`() {
        show("")
        compose.onNodeWithText("LA CORDADA").performTouchInput { longClick() }
        compose.onNodeWithText("Campamento").assertExists()
        // The Campamento can never be taken away.
        compose.onNodeWithText("Quitar esta ladera").assertDoesNotExist()
        compose.onNodeWithText("Nueva ladera").tap()
        compose.waitForIdle()
        assertEquals(2, launcher.board.pages.size)
        assertEquals(1, launcher.currentPage)
        compose.onNodeWithText("LADERA 1").assertExists()
    }

    @Test
    fun `long press on a ladera opens its own menu, which adds a widget there`() {
        widgets.offered = listOf(clock)
        widgets.cells[1] = 2 to 2
        show("|")
        goTo(1)
        compose.onNodeWithText("Ladera vacía · mantén pulsado para añadir un widget").performTouchInput { longClick() }
        compose.onNodeWithText("Ladera 1").assertExists()
        compose.onNodeWithText("Ordenar widgets").assertDoesNotExist()
        compose.onNodeWithText("Añadir widget aquí").tap()
        compose.onNodeWithText("Reloj").tap()
        compose.waitForIdle()
        assertEquals(listOf(Placed(1, 2, 2)), launcher.board.pages[1].widgets)
        assertTrue(1 in drawn)
        compose.onNodeWithText("Ladera vacía · mantén pulsado para añadir un widget").assertDoesNotExist()
    }

    @Test
    fun `removing a ladera says its widgets go too, then frees them`() {
        show("|5:4:1,6:2:2", mapOf(5 to "Tiempo", 6 to "Notas"))
        compose.runOnUiThread { launcher.openCampMenu(1) }
        compose.onNodeWithText("Se quitan también sus 2 widgets.").assertExists()
        compose.onNodeWithText("Quitar «Tiempo»").assertExists()
        compose.onNodeWithText("Quitar esta ladera").tap()
        compose.waitForIdle()
        assertEquals(1, launcher.board.pages.size)
        assertEquals(listOf("delete:5", "delete:6"), widgets.calls)
    }

    @Test
    fun `a ladera with one widget says it goes too`() {
        show("|5:4:1", mapOf(5 to "Tiempo"))
        compose.runOnUiThread { launcher.openCampMenu(1) }
        compose.onNodeWithText("Se quita también su widget.").assertExists()
        compose.onNodeWithText("Ordenar widgets").assertExists()
    }

    @Test
    fun `removing an empty ladera says so`() {
        show("||")
        compose.runOnUiThread { launcher.openCampMenu(2) }
        compose.onNodeWithText("Está vacía.").assertExists()
        compose.onNodeWithText("Quitar esta ladera").tap()
        compose.waitForIdle()
        assertEquals(2, launcher.board.pages.size)
        assertEquals(1, launcher.currentPage)
    }

    @Test
    fun `widgets are laid out on the grid and told their size`() {
        show("1:4:2,2:2:1,3:2:1", mapOf(1 to "Reloj", 2 to "Tiempo", 3 to "Notas"))
        val width = sizes.getValue(1).first
        // A full-width widget two rows high; two half-width ones side by side, one row high.
        assertEquals(2 * 90f + 12f, sizes.getValue(1).second)
        assertEquals((width - 12f) / 2, sizes.getValue(2).first, 0.5f)
        assertEquals(90f, sizes.getValue(3).second)
        compose.runOnUiThread { launcher.resizeWidget(2, 1, 3) }
        compose.waitForIdle()
        assertEquals((width - 3 * 12f) / 4, sizes.getValue(2).first, 0.5f)
        assertEquals(3 * 90f + 2 * 12f, sizes.getValue(2).second)
    }

    @Test
    fun `ordering widgets shows their handles until Listo`() {
        show("1:4:1", mapOf(1 to "Reloj"))
        compose.runOnUiThread { launcher.openCampMenu(0) }
        compose.onNodeWithText("Ordenar widgets").tap()
        compose.waitForIdle()
        assertTrue(launcher.editing)
        compose.onNodeWithContentDescription("Cambiar tamaño de «Reloj»").assertExists()
        compose.onNodeWithText("4 × 1").assertExists()
        draw()
        compose.onNodeWithText("Listo").performClick()
        assertFalse(launcher.editing)
        compose.onNodeWithContentDescription("Cambiar tamaño de «Reloj»").assertDoesNotExist()
    }

    @Test
    fun `system back leaves edit mode`() {
        show("1:4:1", mapOf(1 to "Reloj"))
        compose.runOnUiThread { launcher.startEditing() }
        compose.waitForIdle()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        assertFalse(launcher.editing)
    }

    @Test
    fun `in edit mode a widget moves to the next page and back, never past the ends`() {
        show("1:4:1|", mapOf(1 to "Reloj"))
        compose.runOnUiThread { launcher.startEditing() }
        compose.onNodeWithContentDescription("Mover a la página anterior").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Mover a la página siguiente").assertIsEnabled().performClick()
        compose.waitForIdle()
        assertEquals(listOf(1), launcher.board.pages[1].ids)
        assertEquals(1, launcher.currentPage)
        compose.onNodeWithContentDescription("Mover a la página siguiente").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Mover a la página anterior").performClick()
        compose.waitForIdle()
        assertEquals(listOf(1), launcher.board.pages[0].ids)
    }

    @Test
    fun `in edit mode a widget is removed from its own button, and its touches stay with vivac`() {
        show("1:4:2", mapOf(1 to "Reloj"))
        compose.runOnUiThread { launcher.startEditing() }
        // A long press on the widget while editing is not a long press on the background.
        compose.onNodeWithContentDescription("Widget «Reloj», 4 × 2").performTouchInput { longClick() }
        assertNull(launcher.campMenu)
        compose.onNodeWithContentDescription("Quitar «Reloj»").performClick()
        assertEquals(listOf("delete:1"), widgets.calls)
        assertTrue(launcher.board.ids.isEmpty())
    }

    @Test
    fun `TalkBack resizes through the widget's actions`() {
        show("1:2:2", mapOf(1 to "Reloj"))
        compose.runOnUiThread { launcher.startEditing() }
        customAction("Widget «Reloj», 2 × 2", "Más ancho")
        customAction("Widget «Reloj», 3 × 2", "Más alto")
        assertEquals(Placed(1, 3, 3), launcher.board.pages[0].widgets[0])
        customAction("Widget «Reloj», 3 × 3", "Más estrecho")
        customAction("Widget «Reloj», 2 × 3", "Más bajo")
        assertEquals(Placed(1, 2, 2), launcher.board.pages[0].widgets[0])
    }

    @Test
    fun `at the grid's limits only the sizes still possible are offered`() {
        show("1:4:6,2:1:1", mapOf(1 to "Reloj", 2 to "Notas"))
        compose.runOnUiThread { launcher.startEditing() }
        val labels = { d: String -> compose.onNodeWithContentDescription(d).fetchSemanticsNode().config[SemanticsActions.CustomActions].map { it.label } }
        assertEquals(listOf("Más estrecho", "Más bajo"), labels("Widget «Reloj», 4 × 6"))
        assertEquals(listOf("Más ancho", "Más alto"), labels("Widget «Notas», 1 × 1"))
    }

    @Test
    fun `dragging the corner handle resizes in whole cells, committed on release`() {
        show("1:4:1", mapOf(1 to "Reloj"))
        compose.runOnUiThread { launcher.startEditing() }
        val density = compose.activity.resources.displayMetrics.density
        compose.onNodeWithContentDescription("Cambiar tamaño de «Reloj»").performTouchInput {
            down(center)
            // Far to the left (as narrow as it gets) and one row's worth down.
            moveBy(Offset(-400f * density, 0f))
            moveBy(Offset(0f, 100f * density))
        }
        compose.waitForIdle()
        // While the finger is down the card follows, the layout is not saved yet.
        compose.onNodeWithText("1 × 2").assertExists()
        assertEquals(Placed(1, 4, 1), launcher.board.pages[0].widgets[0])
        compose.onNodeWithContentDescription("Cambiar tamaño de «Reloj»").performTouchInput { up() }
        compose.waitForIdle()
        assertEquals(Placed(1, 1, 2), launcher.board.pages[0].widgets[0])
        assertEquals("1:1:2", store.values["board"])
    }

    @Test
    fun `a tap on the handle without dragging changes nothing`() {
        show("1:4:1", mapOf(1 to "Reloj"))
        compose.runOnUiThread { launcher.startEditing() }
        compose.onNodeWithContentDescription("Cambiar tamaño de «Reloj»").performTouchInput { down(center); up() }
        compose.waitForIdle()
        assertEquals(Placed(1, 4, 1), launcher.board.pages[0].widgets[0])
    }

    @Test
    fun `a ladera with widgets scrolls them, and draws in edit mode`() {
        show("|1:4:3,2:4:3,3:2:2", mapOf(1 to "a", 2 to "b", 3 to "c"))
        goTo(1)
        assertTrue(drawn.containsAll(listOf(1, 2, 3)))
        compose.onNodeWithText("LADERA 1").assertExists()
        compose.runOnUiThread { launcher.startEditing() }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Widget «c», 2 × 2").assertExists()
        draw()
    }

    @Test
    fun `apps on a ladera take a cell each next to its widgets, and open on a tap`() {
        show("|5:2:1,@com.termux", mapOf(5 to "Tiempo"))
        goTo(1)
        assertTrue(5 in drawn)
        compose.onAllNodesWithText("Termux").assertCountEquals(2)
        compose.onNodeWithText("Mantén pulsado un widget o una app para traerlos a esta ladera.").assertExists()
        // The ladera's tile is the one above the dock.
        val tiles = compose.onAllNodes(hasClickAction() and hasAnyDescendant(hasText("Termux")), useUnmergedTree = true)
        val onLadera = tiles.fetchSemanticsNodes().indices.minBy { tiles[it].fetchSemanticsNode().boundsInRoot.top }
        tiles[onLadera].performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf("open:com.termux"), actions.calls)
        draw()
    }

    @Test
    fun `an app not shown (hidden, or not listed yet after boot) takes no cell`() {
        store.values["hidden"] = "com.termux"
        show("|@com.termux")
        goTo(1)
        compose.onNodeWithText("Mantén pulsado un widget o una app para traerlos a esta ladera.").assertExists()
        compose.onAllNodesWithText("Termux").assertCountEquals(0)
    }

    @Test
    fun `removing a ladera with a widget and apps says the widget goes and the apps stay in the petate`() {
        show("|5:4:1,@com.termux", mapOf(5 to "Tiempo"))
        compose.runOnUiThread { launcher.openCampMenu(1) }
        compose.onNodeWithText("Se quita también su widget. Sus apps siguen en el petate.").assertExists()
    }

    @Test
    fun `removing a ladera of apps only says they stay in the petate`() {
        show("|@com.termux")
        compose.runOnUiThread { launcher.openCampMenu(1) }
        compose.onNodeWithText("Sus apps siguen en el petate.").assertExists()
        compose.onNodeWithText("Quitar esta ladera").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(1, launcher.board.pages.size)
        assertEquals(emptyList<String>(), launcher.board.apps)
    }

    @Test
    fun `holding a widget on a ladera opens its card there`() {
        show("|5:2:1", mapOf(5 to "Tiempo"))
        goTo(1)
        compose.runOnUiThread { launcher.openWidgetMenu(5) }
        compose.onNodeWithText("WIDGET · LADERA 1").assertExists()
        compose.onNodeWithText("Ladera nueva").assertExists()
    }
}
