package dev.vivac.launcher.pc

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.down
import androidx.compose.ui.test.moveBy
import androidx.compose.ui.test.up
import androidx.compose.ui.test.cancel
import androidx.compose.ui.test.center
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativePageTest {
    @get:Rule val compose = createComposeRule()
    private val calls = mutableListOf<String>()
    private val viewed = mutableListOf<Int>()
    private val asked = mutableListOf<String>()
    private var live by mutableStateOf(snap())
    private var link by mutableStateOf(true)
    private var online by mutableStateOf(true)

    /** The computer answers a swap with a fresh snapshot of the other set, as the real one does. */
    private fun swapped() { live = snap(shown = if (live.set == 11) 1 else 11, set = if (live.set == 11) 1 else 11) }

    private fun snap(shown: Int = 11, set: Int = 11): Workspaces {
        val ws = (set until set + 10).joinToString(",") { id ->
            val inIt = when (id) {
                11 -> """{"a":"0xa1","c":"kitty","t":"claude"},{"a":"0xb2","c":"kitty","t":"shell"}"""
                13 -> """{"a":"0xc3","c":"foot","t":"logs"}"""
                else -> ""
            }.takeIf { set == 11 }.orEmpty()
            """{"id":$id,"windows":[$inIt]}"""
        }
        return Workspaces().after("snap", """{"set":$set,"shown":$shown,"focus":"0xa1","ws":[$ws]}""")
    }

    private fun show(model: Workspaces = snap()) {
        live = model
        compose.setContent { page() }
    }

    @androidx.compose.runtime.Composable
    private fun page() {
        NativePage(
            live,
            onSwap = { calls += "swap"; swapped() },
            onFocus = { calls += "focus $it" }, onClose = { calls += "close $it" }, onMove = { a, n -> calls += "move $a $n" },
            onViewing = { viewed += it },
            route = "USB",
            screenOn = false,
            setScreen = { asked += "screen $it" },
            setLink = { asked += "link $it"; link = it },
            online = online,
            link = link,
        )
    }

    @Test
    fun `ten pills for the set in view, the one shown open, and the windows of it as cards`() {
        show()
        compose.onNodeWithText("ORDENADOR · 11–20").assertIsDisplayed()
        for (id in 11..20) compose.onNodeWithContentDescription("Escritorio $id", substring = true).assertExists()
        compose.onNodeWithContentDescription("Escritorio 11, abierto").assertIsDisplayed()
        compose.onNodeWithText("claude").assertIsDisplayed()
        compose.onNodeWithText("shell").assertIsDisplayed()
        compose.onNodeWithText("logs").assertDoesNotExist()
        compose.onNodeWithText("Ver 1–10").assertIsDisplayed()
    }

    @Test
    fun `a pill looks at its desktop, and an empty one says so`() {
        show()
        compose.onNodeWithContentDescription("Escritorio 13").performClick()
        compose.onNodeWithText("logs").assertIsDisplayed()
        compose.onNodeWithContentDescription("Escritorio 13, abierto").assertExists()
        compose.onNodeWithContentDescription("Escritorio 12").performClick()
        compose.onNodeWithText("Escritorio 12 vacío").assertIsDisplayed()
        assertEquals("looking is not doing: nothing was sent", emptyList<String>(), calls)
    }

    @Test
    fun `the window with the computer's focus is marked, the others are not, and the mark follows the focus`() {
        show()
        compose.onNodeWithContentDescription("Ir a claude").assertIsSelected()
        compose.onNodeWithContentDescription("Ir a shell").assertIsNotSelected()
        compose.onNodeWithText("Seleccionada").assertIsDisplayed()
        live = live.after("meta", """{"shown":11,"focus":"0xb2"}""")
        compose.onNodeWithContentDescription("Ir a shell").assertIsSelected()
        compose.onNodeWithContentDescription("Ir a claude").assertIsNotSelected()
    }

    @Test
    fun `the header focuses the window, the cross closes it`() {
        show()
        compose.onNodeWithContentDescription("Ir a claude").performClick()
        compose.onNodeWithContentDescription("Cerrar shell").performClick()
        assertEquals(listOf("focus 0xa1", "close 0xb2"), calls)
    }

    @Test
    fun `the thin bar tops the page, above the desktops row, with the route and the two switches`() {
        show()
        compose.onNodeWithText("USB").assertIsDisplayed()
        val bar = compose.onNodeWithTag("pc:switches").fetchSemanticsNode().boundsInRoot
        val row = compose.onNodeWithText("ORDENADOR · 11–20").fetchSemanticsNode().boundsInRoot
        assertTrue("bar ${bar} above row ${row}", bar.bottom <= row.top)
        assertEquals(40f, bar.height / compose.density.density, 1f)
        compose.onNodeWithContentDescription("Pantalla del móvil").performClick()
        compose.onNodeWithContentDescription("Conexión con el ordenador").performClick()
        assertEquals(listOf("screen true", "link false"), asked)
    }

    @Test
    fun `without the bar's callbacks it is not drawn`() {
        compose.setContent { NativePage(snap(), onSwap = {}, onFocus = {}, onClose = {}, onMove = { _, _ -> }) }
        compose.onNodeWithTag("pc:switches").assertDoesNotExist()
    }

    @Test
    fun `a card shows the terminal text of its window, the prompt apart, and never a picture`() {
        val withText = snap().after("text", """{"t":[{"a":"0xa1","l":["lorty@arch ~ ${'$'} make","built ok"]}]}""")
        show(withText)
        compose.onNodeWithTag("native:body:0xa1").assertTextContains("lorty@arch ~ ${'$'} make", substring = true)
        compose.onNodeWithTag("native:body:0xa1").assertTextContains("built ok", substring = true)
        // The other kitty window has no text: app and title, as for any window that is not a terminal.
        compose.onNodeWithTag("native:body:0xb2").assertTextContains("kitty · shell")
        compose.onNodeWithTag("native:body:0xa1").performClick()
        compose.onNodeWithTag("native:body:0xb2").performClick()
        assertEquals("a tap on the body asks for nothing", emptyList<String>(), calls)
    }

    @Test
    fun `a window that is not a terminal shows its app and title`() {
        show()
        compose.onNodeWithContentDescription("Escritorio 13").performClick()
        compose.onNodeWithTag("native:body:0xc3").assertTextContains("foot · logs")
    }

    @Test
    fun `the page says which desktop it looks at, at first and at each pill`() {
        show()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Escritorio 13").performClick()
        compose.waitForIdle()
        assertEquals(listOf(11, 13), viewed)
    }

    @Test
    fun `a long terminal line wraps inside the card and its end, the typed text, stays in view`() {
        val typed = "lorty@arch ~ ${'$'} " + "x".repeat(90) + "END"
        show(snap().after("text", """{"t":[{"a":"0xa1","l":["old output","$typed"]}]}"""))
        val shown = compose.onNodeWithTag("native:body:0xa1").fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.Text]
            .joinToString("") { it.text }.split("\n")
        assertTrue("the end of the typed line is visible: $shown", shown.last().endsWith("END"))
        assertTrue("it wrapped: $shown", shown.size > 2)
        assertTrue("no row is wider than the longest wrap: $shown", shown.all { it.length <= 60 })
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
    fun `promptSplit takes the shell or Claude prompt apart from the rest`() {
        assertEquals("lorty@arch ~ ${'$'} " to "make", promptSplit("lorty@arch ~ ${'$'} make"))
        assertEquals("> " to "hello", promptSplit("> hello"))
        assertEquals("" to "plain output", promptSplit("plain output"))
        assertEquals("a long line without a prompt".repeat(3), promptSplit("a long line without a prompt".repeat(3)).second)
    }

    @Test
    fun `the other-ten button really swaps, it asks the computer and the label follows the set it answers with`() {
        show()
        compose.onNodeWithText("Ver 1–10").performClick()
        assertEquals(listOf("swap"), calls)
        compose.onNodeWithText("ORDENADOR · 1–10").assertIsDisplayed()
        compose.onNodeWithContentDescription("Escritorio 1, abierto").assertExists()
        compose.onNodeWithText("Ver 11–20").performClick()
        assertEquals(listOf("swap", "swap"), calls)
        compose.onNodeWithText("ORDENADOR · 11–20").assertIsDisplayed()
    }

    @Test
    fun `without an answer the page does not pretend, the button asks and the set stays as the computer said`() {
        compose.setContent { NativePage(snap(), onSwap = { calls += "swap" }, onFocus = {}, onClose = {}, onMove = { _, _ -> }) }
        compose.onNodeWithText("Ver 1–10").performClick()
        compose.onNodeWithText("ORDENADOR · 11–20").assertIsDisplayed()
        compose.onNodeWithText("Ver 1–10").assertIsDisplayed()
        assertEquals(listOf("swap"), calls)
    }

    @Test
    fun `a swapped set (1 to 10) offers 11 to 20 as the other`() {
        show(snap(shown = 1, set = 1))
        compose.onNodeWithText("ORDENADOR · 1–10").assertIsDisplayed()
        compose.onNodeWithText("Ver 11–20").assertIsDisplayed()
    }

    @Test
    fun `the six dots carry a window to a pill, the pill under the finger says so, and letting go moves it`() {
        show()
        val handle = compose.onNodeWithContentDescription("Llevar claude a otro escritorio")
        val from = handle.fetchSemanticsNode().boundsInRoot.center
        val pill = compose.onNodeWithContentDescription("Escritorio 15").fetchSemanticsNode().boundsInRoot.center
        handle.performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset((pill.x - from.x) / 10, (pill.y - from.y) / 10)) }
        }
        compose.onNodeWithText("SUELTA EN UN ESCRITORIO").assertIsDisplayed()
        compose.onNodeWithTag("native:ghost").assertExists()
        handle.performTouchInput { up() }
        compose.onNodeWithTag("native:ghost").assertDoesNotExist()
        assertEquals(listOf("move 0xa1 15"), calls)
    }

    @Test
    fun `dropped on nothing, or cancelled, nothing moves`() {
        show()
        val handle = compose.onNodeWithContentDescription("Llevar claude a otro escritorio")
        handle.performTouchInput { down(center); moveBy(Offset(0f, 20f)); up() }
        handle.performTouchInput { down(center); moveBy(Offset(0f, 20f)); cancel() }
        compose.onNodeWithTag("native:ghost").assertDoesNotExist()
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun `holding a carried window over the other-ten button swaps once, and a drop there moves to that desktop`() {
        show()
        val handle = compose.onNodeWithContentDescription("Llevar claude a otro escritorio")
        val from = handle.fetchSemanticsNode().boundsInRoot.center
        val swap = compose.onNodeWithContentDescription("Ver los escritorios 1–10").fetchSemanticsNode().boundsInRoot.center
        handle.performTouchInput { down(center); repeat(10) { moveBy(Offset((swap.x - from.x) / 10, (swap.y - from.y) / 10)) } }
        compose.onNodeWithText("Ver 11–20").assertIsDisplayed()
        assertEquals("one swap for the whole hover", listOf("swap"), calls)
        val pill = compose.onNodeWithContentDescription("Escritorio 5").fetchSemanticsNode().boundsInRoot.center
        handle.performTouchInput { repeat(10) { moveBy(Offset((pill.x - swap.x) / 10, (pill.y - swap.y) / 10)) }; up() }
        assertEquals(listOf("swap", "move 0xa1 5"), calls)
    }

    @Test
    fun `with the link off the page stays, says so, disables everything but the switches, and Ordenador turns it back on`() {
        link = false
        online = false
        show()
        compose.onNodeWithText("Apagado").assertIsDisplayed()
        compose.onNodeWithText("Conexión con el ordenador apagada").assertIsDisplayed()
        compose.onNodeWithText("claude").assertDoesNotExist()
        compose.onNodeWithContentDescription("Escritorio 11", substring = true).assertIsNotEnabled()
        compose.onNodeWithContentDescription("Ver los escritorios 1–10").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Pantalla del móvil").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Conexión con el ordenador").assertIsEnabled()
        compose.onNodeWithContentDescription("Escritorio 13").performClick()
        compose.onNodeWithContentDescription("Ver los escritorios 1–10").performClick()
        compose.onNodeWithContentDescription("Pantalla del móvil").performClick()
        assertEquals("disabled: nothing was sent", emptyList<String>(), calls + asked)
        compose.onNodeWithContentDescription("Conexión con el ordenador").performClick()
        assertEquals(listOf("link true"), asked)
    }

    @Test
    fun `with the link on but the computer away it looks for it, controls disabled, switches live`() {
        online = false
        show()
        compose.onNodeWithText("Buscando el ordenador…").assertIsDisplayed()
        compose.onNodeWithText("Apagado").assertDoesNotExist()
        compose.onNodeWithContentDescription("Escritorio 12").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Conexión con el ordenador").assertIsEnabled()
        online = true
        compose.waitForIdle()
        compose.onNodeWithText("claude").assertIsDisplayed()
        compose.onNodeWithContentDescription("Escritorio 12").assertIsEnabled()
        compose.onNodeWithContentDescription("Pantalla del móvil").assertIsEnabled()
    }
}
