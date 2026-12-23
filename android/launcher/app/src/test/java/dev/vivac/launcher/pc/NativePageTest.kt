package dev.vivac.launcher.pc

import androidx.compose.ui.test.performTouchInput
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vivac.launcher.core.PageView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativePageTest {
    @get:Rule val compose = createComposeRule()
    private val calls = mutableListOf<String>()
    private val asked = mutableListOf<String>()
    private var live by mutableStateOf(snap())
    private var link by mutableStateOf(true)
    private var online by mutableStateOf(true)
    private var screenOn by mutableStateOf(false)
    private var seen by mutableStateOf<LastSeen?>(null)
    private val views = listOf(PageView.Pad, PageView.Native, PageView.Camp)

    private fun snap(set: Int = 11): Workspaces {
        val ws = (set until set + 10).joinToString(",") { id ->
            val inIt = when (id) {
                11 -> """{"a":"0xa1","c":"kitty","t":"claude"},{"a":"0xb2","c":"kitty","t":"shell"}"""
                13 -> """{"a":"0xc3","c":"firefox","t":"Firefox"}"""
                else -> ""
            }.takeIf { set == 11 }.orEmpty()
            """{"id":$id,"windows":[$inIt]}"""
        }
        return Workspaces().after("snap", """{"set":$set,"shown":$set,"focus":"0xa1","ws":[$ws]}""")
    }

    private fun entry(w: String, ws: Int, agent: String, state: String, title: String, last: String = "") =
        """{"w":"$w","a":"${w.substringBefore(':')}","ws":$ws,"agent":"$agent","state":"$state","title":"$title","last":"$last","dir":""}"""

    private fun withSessions(vararg e: String, caps: String = """{"v":1,"sess":1,"send":1}""") =
        snap().after("caps", caps).after("sess", """{"s":[${e.joinToString(",")}]}""")

    private var touchpad = true

    private fun show(model: Workspaces = snap()) {
        live = model
        compose.setContent { page() }
    }

    @androidx.compose.runtime.Composable
    private fun page(withBar: Boolean = true) {
        NativePage(
            live,
            views = views,
            showPage = { calls += "page $it" },
            onSwap = { calls += "swap" },
            onOpen = { calls += "open ${it.w}" },
            onFocus = { calls += "focus $it" },
            onNewSession = { calls += "new" },
            onOthers = { calls += "others" },
            onMove = { s, desk -> calls += "move ${s.w} $desk" },
            onTouchpad = if (touchpad) ({ calls += "touchpad" }) else null,
            route = "USB",
            screenOn = screenOn,
            setScreen = if (withBar) ({ asked += "screen $it" }) else null,
            setLink = if (withBar) ({ asked += "link $it"; link = it }) else null,
            online = online,
            link = link,
            lastSeen = seen,
            zone = java.time.ZoneOffset.UTC,
        )
    }

    private fun top(tag: String, i: Int): Float = compose.onAllNodesWithTag(tag)[i].fetchSemanticsNode().boundsInRoot.top

    @Test
    fun `S1 sessions are grouped by desktop, in the desktops' order, and each desktop ordered`() {
        show(
            withSessions(
                entry("0x1:1", 18, "hermes", "listen", "tele"),
                entry("0x2:1", 12, "claude", "turn", "api"),
                entry("0x3:1", 12, "codex", "needs", "web", "rm -rf build?"),
            ),
        )
        compose.onNodeWithText("Escritorio 12").assertIsDisplayed()
        compose.onNodeWithText("Escritorio 18").assertIsDisplayed()
        assertEquals(listOf("web", "api", "tele"), (0 until 3).map { i -> compose.onAllNodesWithTag("session-row")[i].fetchSemanticsNode().config[SemanticsProperties.ContentDescription].first().substringBefore(",") })
        assertTrue(top("session-row", 0) < top("session-row", 1) && top("session-row", 1) < top("session-row", 2))
        compose.onNodeWithText("Te necesita").assertIsDisplayed()
        compose.onNodeWithText("Tu turno").assertIsDisplayed()
        compose.onNodeWithText("Escuchando").assertIsDisplayed()
    }

    private val moving = """{"v":1,"sess":1,"send":1,"move":1}"""

    private fun carry(row: String, toDesk: Int, letGo: Boolean = true) {
        val from = compose.onNodeWithContentDescription(row, substring = true).fetchSemanticsNode().boundsInRoot.center
        val to = compose.onNodeWithContentDescription("Destino: escritorio $toDesk,", substring = true).fetchSemanticsNode().boundsInRoot.center
        compose.onNodeWithContentDescription(row, substring = true).performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            repeat(10) { moveBy(androidx.compose.ui.geometry.Offset((to.x - from.x) / 10, (to.y - from.y) / 10)) }
            if (letGo) up()
        }
        compose.waitForIdle()
    }

    private fun deskTop(id: Int) = compose.onNodeWithContentDescription("Destino: escritorio $id,", substring = true).fetchSemanticsNode().boundsInRoot.top

    @Test
    fun `the twenty desktops are places to drop in the list itself, empty ones as gaps in their order, with no grid on top`() {
        show(withSessions(entry("0x2:1", 12, "claude", "turn", "api"), entry("0x3:1", 12, "codex", "working", "web"), entry("0x4:1", 14, "claude", "turn", "docs"), caps = moving))
        compose.onAllNodesWithTag("desk-grid").assertCountEquals(0)
        (1..20).forEach { compose.onNodeWithContentDescription("Destino: escritorio $it,", substring = true).assertIsDisplayed() }
        compose.onNodeWithContentDescription("Destino: escritorio 12, 2 sesiones").assertIsDisplayed()
        compose.onNodeWithContentDescription("Destino: escritorio 14, 1 sesión").assertIsDisplayed()
        compose.onNodeWithContentDescription("Destino: escritorio 3, vacío").assertIsDisplayed()
        assertTrue(deskTop(3) < deskTop(12) && deskTop(12) < deskTop(13) && deskTop(13) < deskTop(14) && deskTop(14) < deskTop(15))
        assertEquals(deskTop(15), deskTop(20))
        assertTrue(deskTop(12) < top("session-row", 0) && top("session-row", 1) < deskTop(13))
    }

    @Test
    fun `a row held and carried onto a desktop that already holds sessions joins them`() {
        show(withSessions(entry("0x2:1", 12, "claude", "turn", "api"), entry("0x4:1", 14, "claude", "turn", "docs"), caps = moving))
        carry("api", 14)
        assertEquals(listOf("move 0x2:1 14"), calls)
    }

    @Test
    fun `a session held at the bottom edge scrolls the list down to the desktops out of sight, and can be dropped there`() {
        show(withSessions(*(1..8).map { entry("0x$it:1", it, "claude", "turn", "tarea$it") }.toTypedArray(), caps = moving))
        compose.onNodeWithContentDescription("Destino: escritorio 20,", substring = true).assertIsNotDisplayed()
        val bottom = compose.onRoot().fetchSemanticsNode().boundsInRoot.bottom
        val from = compose.onNodeWithContentDescription("tarea1", substring = true).fetchSemanticsNode().boundsInRoot.center
        compose.onNodeWithContentDescription("tarea1", substring = true).performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            repeat(4) { moveBy(androidx.compose.ui.geometry.Offset(0f, (bottom - 10f - from.y) / 4)) }
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Destino: escritorio 20,", substring = true).assertIsDisplayed()
        val to = compose.onNodeWithContentDescription("Destino: escritorio 20,", substring = true).fetchSemanticsNode().boundsInRoot.center
        compose.onRoot().performTouchInput { moveTo(to); up() }
        compose.waitForIdle()
        assertEquals(listOf("move 0x1:1 20"), calls)
    }

    @Test
    fun `the pull of an edge grows as the finger nears it and is nothing in the middle`() {
        assertEquals(0f, edgePull(500f, 100f, 900f, 80f))
        assertEquals(0f, edgePull(180f, 100f, 900f, 80f))
        assertEquals(-0.5f, edgePull(140f, 100f, 900f, 80f))
        assertEquals(-1f, edgePull(60f, 100f, 900f, 80f))
        assertEquals(0.5f, edgePull(860f, 100f, 900f, 80f))
        assertEquals(1f, edgePull(950f, 100f, 900f, 80f))
        assertEquals(0f, edgePull(50f, 0f, 0f, 80f))
    }

    @Test
    fun `a row held and carried to an empty desktop sends its session there`() {
        show(withSessions(entry("0x2:1", 12, "claude", "turn", "api"), entry("0x3:1", 12, "codex", "working", "web"), caps = moving))
        carry("api", 3, letGo = false)
        compose.onNodeWithText("SUELTA EN UN ESCRITORIO").assertIsDisplayed()
        compose.onNodeWithTag("session:ghost").assertExists()
        assertEquals(deskStyle(Attention.NONE, selected = false, target = true), compose.onNodeWithContentDescription("Destino: escritorio 3, vacío").fetchSemanticsNode().config[DeskStyleKey])
        compose.onNodeWithContentDescription("api", substring = true).performTouchInput { up() }
        compose.onNodeWithTag("session:ghost").assertDoesNotExist()
        assertEquals(listOf("move 0x2:1 3"), calls)
    }

    @Test
    fun `dropped on its own desktop or on nothing, or cancelled, a session stays, and a tap still opens it`() {
        show(withSessions(entry("0x2:1", 12, "claude", "turn", "api"), caps = moving))
        carry("api", 12)
        compose.onNodeWithContentDescription("api", substring = true).performTouchInput {
            down(center); advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100); moveBy(androidx.compose.ui.geometry.Offset(0f, 30f)); up()
        }
        compose.onNodeWithContentDescription("api", substring = true).performTouchInput {
            down(center); advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100); moveBy(androidx.compose.ui.geometry.Offset(0f, 30f)); cancel()
        }
        compose.onNodeWithTag("session:ghost").assertDoesNotExist()
        assertEquals(emptyList<String>(), calls)
        compose.onNodeWithContentDescription("api", substring = true).performClick()
        assertEquals(listOf("open 0x2:1"), calls)
    }

    @Test
    fun `a computer that does not move sessions, or one that is away, shows no desktops to carry to`() {
        show(withSessions(entry("0x2:1", 12, "claude", "turn", "api")))
        compose.onAllNodesWithContentDescription("Destino: escritorio", substring = true).assertCountEquals(0)
        compose.onNodeWithContentDescription("api", substring = true).performTouchInput {
            down(center); advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100); moveBy(androidx.compose.ui.geometry.Offset(0f, -200f)); up()
        }
        compose.onNodeWithTag("session:ghost").assertDoesNotExist()
        assertEquals(emptyList<String>(), calls.filter { it.startsWith("move") })
    }

    private fun header(ws: Int) = compose.onNodeWithText("Escritorio $ws").fetchSemanticsNode().config
    private fun descriptionOf(ws: Int) = header(ws).getOrNull(SemanticsProperties.ContentDescription)

    @Test
    fun `the header of a desktop that needs you is a block with the hand, the words and the suffix, not selectable`() {
        show(withSessions(entry("0x1:1", 12, "claude", "turn", "api"), entry("0x2:1", 12, "codex", "needs", "web"), entry("0x3:1", 13, "claude", "turn", "db")))
        assertEquals(deskStyle(Attention.ASK, selected = false), header(12).getOrNull(DeskStyleKey))
        assertEquals(listOf("Escritorio 12, necesita atención"), descriptionOf(12))
        compose.onNodeWithText("te necesita").assertIsDisplayed()
        compose.onNodeWithTag("needs-mark", useUnmergedTree = true).assertIsDisplayed()
        assertEquals("merged into one node", "Escritorio 12, te necesita", header(12)[SemanticsProperties.Text].joinToString { it.text })
        assertNull(header(12).getOrNull(SemanticsProperties.Selected))
        compose.onNodeWithText("Escritorio 12").assertHasNoClickAction()
        assertNull("the other desktop stays plain", header(13).getOrNull(DeskStyleKey))
        assertNull(descriptionOf(13))
        compose.onAllNodesWithText("te necesita").assertCountEquals(1)
    }

    @Test
    fun `the header goes plain on the next record once the prompt is gone`() {
        show(withSessions(entry("0x1:1", 12, "claude", "needs", "api")))
        compose.onNodeWithText("te necesita").assertIsDisplayed()
        live = withSessions(entry("0x1:1", 12, "claude", "working", "api"))
        compose.waitForIdle()
        compose.onNodeWithText("te necesita").assertDoesNotExist()
        compose.onNodeWithTag("needs-mark", useUnmergedTree = true).assertDoesNotExist()
        assertNull(header(12).getOrNull(DeskStyleKey))
        assertNull(descriptionOf(12))
    }

    @Test
    fun `nothing is lit offline, in the last seen list or without the session feed`() {
        live = withSessions(entry("0x1:1", 12, "claude", "needs", "api"))
        online = false
        seen = LastSeen(0, listOf(SeenSession("claude", "api", 12, "")))
        show(live)
        assertNull(header(12).getOrNull(DeskStyleKey))
        assertNull(descriptionOf(12))
        compose.onNodeWithText("te necesita").assertDoesNotExist()
        online = true
        live = Workspaces().after("snap", """{"set":11,"shown":11,"focus":"","ws":[{"id":11,"windows":[{"a":"0xa1","c":"kitty","t":"✳ claude needs you"}]}]}""")
        compose.waitForIdle()
        assertNull(header(11).getOrNull(DeskStyleKey))
        assertNull(descriptionOf(11))
        compose.onNodeWithText("te necesita").assertDoesNotExist()
    }

    @Test
    fun `a session on a desktop of the other set lights its header and not the swap action`() {
        show(withSessions(entry("0x1:1", 3, "claude", "needs", "far")))
        assertEquals(deskStyle(Attention.ASK, selected = false), header(3).getOrNull(DeskStyleKey))
        val swap = compose.onNodeWithContentDescription("Ver 1–10: cambiar los juegos de escritorios").fetchSemanticsNode().config
        assertNull(swap.getOrNull(DeskStyleKey))
    }

    @Test
    fun `sessions of desktops outside the phone's set are listed too`() {
        show(withSessions(entry("0x1:1", 3, "claude", "turn", "far")))
        compose.onNodeWithText("Escritorio 3").assertIsDisplayed()
        compose.onNodeWithText("far").assertIsDisplayed()
    }

    @Test
    fun `S3 an unknown state shows no word and no block`() {
        show(withSessions(entry("0x1:1", 12, "claude", "", "api")))
        compose.onNodeWithText("api").assertIsDisplayed()
        listOf("Te necesita", "Tu turno", "Trabajando", "Escuchando").forEach { compose.onAllNodesWithText(it).assertCountEquals(0) }
        compose.onAllNodesWithTag("state-block", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun `S4 without caps the rows are plain kitty windows, no state, no permission buttons, and a tap focuses`() {
        show()
        compose.onAllNodesWithTag("session-row").assertCountEquals(2)
        compose.onNodeWithText("claude").assertIsDisplayed()
        listOf("Te necesita", "Tu turno", "Trabajando", "Escuchando").forEach { compose.onAllNodesWithText(it).assertCountEquals(0) }
        compose.onAllNodesWithTag("ask-card").assertCountEquals(0)
        compose.onNodeWithText("claude").performClick()
        assertEquals(listOf("focus 0xa1"), calls)
    }

    @Test
    fun `with caps a tap opens the session screen by its key`() {
        show(withSessions(entry("0xabc:7", 12, "claude", "turn", "api")))
        compose.onNodeWithText("api").performClick()
        assertEquals(listOf("open 0xabc:7"), calls)
    }

    @Test
    fun `S5 the list shows no terminal at all`() {
        show(withSessions(entry("0xabc:7", 12, "claude", "working", "api", "building")))
        compose.onAllNodesWithTag("terminal").assertCountEquals(0)
    }

    @Test
    fun `the header names the page and its desktops and the swap action is described`() {
        show()
        compose.onAllNodesWithText("Ordenador")[0].assertIsDisplayed()
        compose.onNodeWithText("escritorios 11–20").assertIsDisplayed()
        compose.onNodeWithContentDescription("Ver 1–10: cambiar los juegos de escritorios").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(listOf("swap"), calls)
    }

    @Test
    fun `a swapped set reads 1 to 10 and offers 11 to 20`() {
        show(snap(set = 1))
        compose.onNodeWithText("escritorios 1–10").assertIsDisplayed()
        compose.onNodeWithContentDescription("Ver 11–20: cambiar los juegos de escritorios").assertIsDisplayed()
    }

    @Test
    fun `the page has no rail of pages on top, the swipe is the way across`() {
        show(withSessions(entry("0x1:1", 12, "claude", "needs", "api")))
        compose.onAllNodesWithTag("rail-cell").assertCountEquals(0)
        compose.onNodeWithContentDescription("Página Inicio").assertDoesNotExist()
        compose.onNodeWithText("escritorios 11–20").assertIsDisplayed()
    }

    @Test
    fun `a mirror row shows while the phone is the computer's screen`() {
        show()
        compose.onAllNodesWithText("espejo").assertCountEquals(0)
        screenOn = true
        compose.waitForIdle()
        compose.onNodeWithText("espejo").assertIsDisplayed()
        compose.onNodeWithText("espejo").performClick()
        assertEquals(listOf("screen false"), asked)
    }

    @Test
    fun `Otras ventanas is a 48 dp button naming the non-kitty windows, and opens its screen`() {
        show()
        compose.onNodeWithContentDescription("Otras ventanas: Firefox").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(listOf("others"), calls)
        compose.onNodeWithContentDescription("Ir a Firefox").assertDoesNotExist()
    }

    @Test
    fun `Touchpad is a 48 dp button at the head of the page that opens the touchpad`() {
        show()
        compose.onNodeWithContentDescription("Touchpad y teclado del ordenador").assertHeightIsAtLeast(48.dp).assertIsDisplayed().performClick()
        assertEquals(listOf("touchpad"), calls)
    }

    @Test
    fun `with no touchpad there is no Touchpad button`() {
        touchpad = false
        show()
        compose.onNodeWithContentDescription("Touchpad y teclado del ordenador").assertDoesNotExist()
    }

    @Test
    fun `with no other windows the button says so and still opens the screen`() {
        show(Workspaces().after("snap", """{"set":11,"shown":11,"focus":"","ws":[{"id":11,"windows":[]}]}"""))
        compose.onNodeWithContentDescription("Otras ventanas: ninguna").performClick()
        assertEquals(listOf("others"), calls)
    }

    @Test
    fun `Nueva sesion is a 48 dp primary button`() {
        show()
        compose.onNodeWithText("Nueva sesión en el ordenador").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(listOf("new"), calls)
    }

    @Test
    fun `S14 the phone sessions page is pending, disabled, and sends nothing`() {
        show()
        compose.onNodeWithContentDescription("Ir a las sesiones del móvil, pendiente").assertIsNotEnabled().performClick()
        compose.onNodeWithText("Pendiente").assertIsDisplayed()
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun `the thin bar shows the route and the two switches`() {
        show()
        compose.onNodeWithText("USB").assertIsDisplayed()
        compose.onNodeWithContentDescription("Pantalla del móvil").performClick()
        compose.onNodeWithContentDescription("Conexión con el ordenador").performClick()
        assertEquals(listOf("screen true", "link false"), asked)
    }

    @Test
    fun `without the bar's callbacks the switches are not drawn`() {
        compose.setContent { NativePage(snap(), views, {}, {}, {}, {}, {}, {}) }
        compose.onAllNodesWithTag("link-bar").assertCountEquals(0)
    }

    @Test
    fun `with the link off the page stays, says so, disables its controls but the switches, and Ordenador turns it back on`() {
        link = false
        online = false
        show()
        compose.onNodeWithText("Apagado").assertIsDisplayed()
        compose.onNodeWithText("Conexión con el ordenador apagada").assertIsDisplayed()
        compose.onNodeWithText("claude").assertDoesNotExist()
        compose.onNodeWithContentDescription("Ver 1–10: cambiar los juegos de escritorios").assertIsNotEnabled()
        compose.onNodeWithText("Nueva sesión en el ordenador").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Pantalla del móvil").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Conexión con el ordenador").assertIsEnabled()
        compose.onNodeWithContentDescription("Pantalla del móvil").performClick()
        assertEquals("disabled: nothing was sent", emptyList<String>(), calls + asked)
        compose.onNodeWithContentDescription("Conexión con el ordenador").performClick()
        assertEquals(listOf("link true"), asked)
    }

    @Test
    fun `S10 offline it shows the last list greyed, the time, no state words, and a tap goes nowhere`() {
        online = false
        seen = LastSeen((10 * 60 + 42) * 60_000L, listOf(SeenSession("claude", "api", 12, "~/proj"), SeenSession("codex", "web", 3, "")))
        show()
        compose.onNodeWithText("Buscando el ordenador…").assertIsDisplayed()
        compose.onNodeWithText("Buscando…").assertIsDisplayed()
        compose.onNodeWithText("Vistas por última vez 10:42").assertIsDisplayed()
        compose.onNodeWithText("Escritorio 12").assertIsDisplayed()
        compose.onNodeWithText("Escritorio 3").assertIsDisplayed()
        compose.onAllNodesWithText("sin conexión").assertCountEquals(2)
        listOf("Te necesita", "Tu turno", "Trabajando", "Escuchando").forEach { compose.onAllNodesWithText(it).assertCountEquals(0) }
        compose.onNodeWithText("api").performClick()
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun `S12 never connected it still says it is looking and that nothing was saved`() {
        online = false
        show()
        compose.onNodeWithText("Buscando el ordenador…").assertIsDisplayed()
        compose.onNodeWithText("Sin sesiones guardadas").assertIsDisplayed()
        compose.onAllNodesWithTag("session-row").assertCountEquals(0)
    }

    @Test
    fun `S13 the live list replaces the stored one as the computer answers`() {
        online = false
        seen = LastSeen(0, listOf(SeenSession("claude", "old", 12, "")))
        show()
        compose.onNodeWithText("old").assertIsDisplayed()
        online = true
        live = withSessions(entry("0xabc:7", 12, "claude", "turn", "fresh"))
        compose.waitForIdle()
        compose.onNodeWithText("fresh").assertIsDisplayed()
        compose.onAllNodesWithText("old").assertCountEquals(0)
        compose.onAllNodesWithText("Sin sesiones guardadas").assertCountEquals(0)
    }

    @Test
    fun `with the link on but the computer away it looks for it, controls disabled, switches live`() {
        online = false
        show()
        compose.onNodeWithText("Buscando el ordenador…").assertIsDisplayed()
        compose.onNodeWithText("Apagado").assertDoesNotExist()
        compose.onNodeWithContentDescription("Conexión con el ordenador").assertIsEnabled()
        online = true
        compose.waitForIdle()
        compose.onNodeWithText("claude").assertIsDisplayed()
        compose.onNodeWithContentDescription("Pantalla del móvil").assertIsEnabled()
    }

    @Test
    fun `tailRows wraps each line to the width and keeps the last rows that fit`() {
        assertEquals(listOf("abcd", "efgh", "ij"), tailRows(listOf("abcdefghij"), 4, 10))
        assertEquals(listOf("efgh", "ij"), tailRows(listOf("abcdefghij"), 4, 2))
        assertEquals(listOf("two", "xyz"), tailRows(listOf("one", "two", "xyz"), 3, 2))
        assertEquals("trailing spaces never take a row", listOf("ab"), tailRows(listOf("ab   "), 4, 3))
        assertEquals("a blank line stays a row", listOf("a", "", "b"), tailRows(listOf("a", "", "b"), 4, 3))
        assertEquals(emptyList<String>(), tailRows(listOf("abc"), 4, 0))
        assertEquals("a width below one is one", listOf("b"), tailRows(listOf("ab"), 0, 1))
        assertEquals("box drawing is cut like any other char", listOf("┌──┐", "│  │"), tailRows(listOf("┌──┐│  │"), 4, 2))
    }

    @Test
    fun `tailRows shows a separator wider than the card as one row`() {
        assertEquals(listOf("────", ">"), tailRows(listOf("─".repeat(208), ">"), 4, 10))
        assertEquals(listOf("━━━"), tailRows(listOf("━".repeat(9)), 3, 10))
        assertEquals("a short one is kept as it is", listOf("──"), tailRows(listOf("──"), 4, 10))
    }

    @Test
    fun `tailRows breaks at a space so no word is split across rows`() {
        assertEquals(listOf("y búsqueda", "por una"), tailRows(listOf("y búsqueda por una"), 11, 10))
        assertEquals("the space at the break is dropped, never starts a row", listOf("ab cd", "ef"), tailRows(listOf("ab cd ef"), 5, 10))
        assertEquals("a word longer than the row is still cut", listOf("abcdef", "gh ij"), tailRows(listOf("abcdefgh ij"), 6, 10))
        assertEquals("indentation stays on the first row", listOf("  - one", "two"), tailRows(listOf("  - one two"), 8, 10))
    }

    @Test
    fun `promptSplit takes the shell or Claude prompt apart from the rest`() {
        assertEquals("lorty@arch ~ ${'$'} " to "make", promptSplit("lorty@arch ~ ${'$'} make"))
        assertEquals("> " to "hello", promptSplit("> hello"))
        assertEquals("" to "plain output", promptSplit("plain output"))
        assertEquals("a long line without a prompt".repeat(3), promptSplit("a long line without a prompt".repeat(3)).second)
    }
}
