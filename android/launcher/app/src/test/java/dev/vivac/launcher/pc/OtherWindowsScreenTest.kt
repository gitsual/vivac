package dev.vivac.launcher.pc

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.cancel
import androidx.compose.ui.test.center
import androidx.compose.ui.test.down
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.moveBy
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.up
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vivac.launcher.theme.Ink
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OtherWindowsScreenTest {
    @get:Rule val compose = createComposeRule()
    private val calls = mutableListOf<String>()
    private var live by mutableStateOf(snap())
    private var online by mutableStateOf(true)

    /** The computer answers a swap with a fresh snapshot of the other set, as the real one does. */
    private fun swapped() { live = snap(if (live.set == 11) 1 else 11) }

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

    private fun show() {
        compose.setContent {
            OtherWindowsScreen(
                live,
                online = online,
                onFocus = { calls += "focus $it" },
                onClose = { calls += "close $it" },
                onMove = { a, n -> calls += "move $a $n" },
                onSwap = { calls += "swap"; swapped() },
                onBack = { calls += "back" },
            )
        }
    }

    @Test
    fun `ten pills for the set in view, the shown one selected, and its windows as cards`() {
        show()
        compose.onNodeWithText("Otras ventanas").assertIsDisplayed()
        for (id in 11..20) compose.onNodeWithContentDescription("Escritorio $id").assertHeightIsAtLeast(44.dp).assertWidthIsAtLeast(44.dp)
        compose.onNodeWithContentDescription("Escritorio 11").assertIsSelected()
        compose.onNodeWithContentDescription("Escritorio 12").assertIsNotSelected()
        compose.onNodeWithContentDescription("Ir a claude").assertIsDisplayed()
        compose.onNodeWithContentDescription("Ir a shell").assertIsDisplayed()
        compose.onNodeWithContentDescription("Ir a Firefox").assertDoesNotExist()
        compose.onNodeWithText("Ver 1–10").assertIsDisplayed()
    }

    @Test
    fun `a pill looks at its desktop without sending anything, and an empty one says so`() {
        show()
        compose.onNodeWithContentDescription("Escritorio 13").performClick()
        compose.onNodeWithContentDescription("Ir a Firefox").assertIsDisplayed()
        compose.onNodeWithContentDescription("Escritorio 13").assertIsSelected()
        compose.onNodeWithContentDescription("Escritorio 11").assertIsNotSelected()
        compose.onNodeWithContentDescription("Escritorio 12").performClick()
        compose.onNodeWithText("Escritorio 12 vacío").assertIsDisplayed()
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun `a card shows title and class, never terminal text, and the focused window is selected`() {
        live = snap().after("text", """{"t":[{"a":"0xa1","l":["lorty@arch ~ ${'$'} make","built ok"]}]}""")
        show()
        compose.onNodeWithText("built ok", substring = true).assertDoesNotExist()
        compose.onAllNodesWithText("kitty", substring = true).assertCountEquals(2)
        compose.onNodeWithContentDescription("Ir a claude").assertIsSelected().assertHeightIsAtLeast(48.dp)
        compose.onNodeWithContentDescription("Ir a shell").assertIsNotSelected()
        live = live.after("meta", """{"shown":11,"focus":"0xb2"}""")
        compose.onNodeWithContentDescription("Ir a shell").assertIsSelected()
        compose.onNodeWithContentDescription("Ir a claude").assertIsNotSelected()
    }

    @Test
    fun `a tap focuses the window, the cross closes it, both big enough`() {
        show()
        compose.onNodeWithContentDescription("Ir a claude").performClick()
        compose.onNodeWithContentDescription("Cerrar shell").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick()
        assertEquals(listOf("focus 0xa1", "close 0xb2"), calls)
    }

    @Test
    fun `a window with no title is named by its class`() {
        live = Workspaces().after("snap", """{"set":11,"shown":11,"focus":"","ws":[{"id":11,"windows":[{"a":"0xd4","c":"foot","t":""}]}]}""")
        show()
        compose.onNodeWithContentDescription("Ir a foot").assertIsDisplayed()
    }

    @Test
    fun `the handle carries a window to a pill, the pill says so, and letting go moves it`() {
        show()
        val handle = compose.onNodeWithContentDescription("Llevar claude a otro escritorio")
        handle.assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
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
    fun `dropped on nothing, on its own desktop, or cancelled, nothing moves`() {
        show()
        val handle = compose.onNodeWithContentDescription("Llevar claude a otro escritorio")
        handle.performTouchInput { down(center); moveBy(Offset(0f, 20f)); up() }
        handle.performTouchInput { down(center); moveBy(Offset(0f, 20f)); cancel() }
        val own = compose.onNodeWithContentDescription("Escritorio 11").fetchSemanticsNode().boundsInRoot.center
        val from = handle.fetchSemanticsNode().boundsInRoot.center
        handle.performTouchInput { down(center); moveBy(Offset(own.x - from.x, own.y - from.y)); up() }
        compose.onNodeWithTag("native:ghost").assertDoesNotExist()
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun `the other-ten button swaps and the pills follow the set the computer answers with`() {
        show()
        compose.onNodeWithText("Ver 1–10").performClick()
        assertEquals(listOf("swap"), calls)
        compose.onNodeWithContentDescription("Escritorio 1").assertIsSelected()
        compose.onNodeWithText("Ver 11–20").performClick()
        compose.onNodeWithContentDescription("Escritorio 11").assertIsSelected()
    }

    @Test
    fun `holding a carried window over the other-ten button swaps once, and a drop moves to that desktop`() {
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

    /** A computer that also tells of the other ten desktops (`caps.rest`): a film on 3. */
    private fun twenty() = snap().after("caps", """{"v":1,"rest":1}""").after("rest", """{"ws":[{"id":3,"windows":[{"a":"0xe5","c":"mpv","t":"film"}]},{"id":4,"windows":[]}]}""")

    @Test
    fun `a computer that tells of all twenty gets twenty pills in four rows of five, and no button to trade the sets`() {
        live = twenty()
        show()
        val at = { id: Int -> compose.onNodeWithContentDescription("Escritorio $id").assertHeightIsAtLeast(48.dp).fetchSemanticsNode().boundsInRoot }
        for (row in (1..20).chunked(5)) {
            assertEquals("one row: $row", 1, row.map { at(it).top }.distinct().size)
            assertEquals("left to right: $row", row, row.sortedBy { at(it).left })
        }
        assertEquals("rows top to bottom", listOf(1, 6, 11, 16), listOf(16, 11, 6, 1).sortedBy { at(it).top })
        compose.onNodeWithContentDescription("Escritorio 11").assertIsSelected()
        compose.onNodeWithText("escritorios 1–20").assertIsDisplayed()
        compose.onAllNodesWithText("Ver 1–10").assertCountEquals(0)
        assertEquals("a taken desktop of the other ten keeps the dot by its number", Ink.text, textColor("3 •"))
        assertEquals(Ink.textMuted, textColor("4"))
    }

    @Test
    fun `a desktop of the other ten shows its windows, and they are focused and closed like any other`() {
        live = twenty()
        show()
        compose.onNodeWithContentDescription("Escritorio 3").performClick()
        compose.onNodeWithContentDescription("Escritorio 3").assertIsSelected()
        compose.onNodeWithContentDescription("Ir a film").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("Cerrar film").performClick()
        compose.onNodeWithContentDescription("Escritorio 4").performClick()
        compose.onNodeWithText("Escritorio 4 vacío").assertIsDisplayed()
        assertEquals(listOf("focus 0xe5", "close 0xe5"), calls)
    }

    private fun carry(name: String, to: String) {
        val handle = compose.onNodeWithContentDescription("Llevar $name a otro escritorio")
        val from = handle.fetchSemanticsNode().boundsInRoot.center
        val pill = compose.onNodeWithContentDescription(to).fetchSemanticsNode().boundsInRoot.center
        handle.performTouchInput { down(center); repeat(10) { moveBy(Offset((pill.x - from.x) / 10, (pill.y - from.y) / 10)) }; up() }
    }

    @Test
    fun `a window is carried between the two tens either way, and dropped on its own desktop it stays`() {
        live = twenty()
        show()
        carry("claude", "Escritorio 3")
        compose.onNodeWithContentDescription("Escritorio 3").performClick()
        carry("film", "Escritorio 15")
        carry("film", "Escritorio 3")
        assertEquals(listOf("move 0xa1 3", "move 0xe5 15"), calls)
    }

    @Test
    fun `back goes back`() {
        show()
        compose.onNodeWithContentDescription("Volver").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(listOf("back"), calls)
    }

    @Test
    fun `offline the screen says so, disables the controls and sends nothing`() {
        online = false
        show()
        compose.onNodeWithText("Buscando el ordenador…").assertIsDisplayed()
        compose.onNodeWithContentDescription("Ir a claude").assertDoesNotExist()
        compose.onNodeWithContentDescription("Escritorio 12").assertIsNotEnabled().performClick()
        compose.onNodeWithContentDescription("Ver los escritorios 1–10").assertIsNotEnabled().performClick()
        compose.onNodeWithContentDescription("Volver").assertIsEnabled()
        assertEquals(emptyList<String>(), calls)
        online = true
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Ir a claude").assertIsDisplayed()
        compose.onNodeWithContentDescription("Escritorio 12").assertIsEnabled()
    }

    private fun sess(ws: Int, state: String, kid: Int = ws) =
        """{"w":"0xabc:$kid","a":"0xabc","ws":$ws,"agent":"claude","state":"$state","title":"t","last":"","dir":""}"""

    private fun withSessions(vararg e: String) =
        snap().after("caps", """{"v":1,"sess":1,"send":1}""").after("sess", """{"s":[${e.joinToString(",")}]}""")

    private fun configOf(description: String) = compose.onNodeWithContentDescription(description).fetchSemanticsNode().config
    private fun styleOf(description: String) = configOf(description).getOrNull(DeskStyleKey)

    private fun textColor(text: String): Color {
        val out = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(out)
        return out.single().layoutInput.style.color
    }

    private val plain = deskStyle(Attention.NONE, selected = false).copy(border = Ink.borderControl, borderWidth = 1.dp)

    @Test
    fun `the selected pill is the papel block and a plain one keeps its thin border and number`() {
        show()
        assertEquals(deskStyle(Attention.NONE, selected = true), styleOf("Escritorio 11"))
        assertEquals(plain, styleOf("Escritorio 12"))
        assertEquals(plain, styleOf("Escritorio 13"))
        assertEquals(Ink.onPrimary, textColor("11 •"))
        assertEquals("empty stays muted", Ink.textMuted, textColor("12"))
        assertEquals("occupied keeps the dot by its number", Ink.text, textColor("13 •"))
    }

    @Test
    fun `the pill of a desktop that needs you is coral with the hand, and keeps its number`() {
        live = withSessions(sess(12, "turn"), sess(13, "needs"), sess(14, "turn"))
        show()
        assertEquals(deskStyle(Attention.ASK, selected = false), styleOf("Escritorio 13, necesita atención"))
        assertEquals(plain, styleOf("Escritorio 12"))
        assertEquals(plain, styleOf("Escritorio 14"))
        assertEquals(Ink.onPrimary, textColor("13 •"))
        compose.onAllNodesWithTag("needs-mark", useUnmergedTree = true).assertCountEquals(1)
        compose.onAllNodesWithTag("needs-dot", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun `the selected pill that needs you keeps its fill with the coral border and the dot`() {
        live = withSessions(sess(11, "needs"))
        show()
        compose.onNodeWithContentDescription("Escritorio 11, necesita atención").assertIsSelected()
        assertEquals(deskStyle(Attention.ASK, selected = true), styleOf("Escritorio 11, necesita atención"))
        compose.onAllNodesWithTag("needs-dot", useUnmergedTree = true).assertCountEquals(1)
        compose.onAllNodesWithTag("needs-mark", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun `a window held over a lit pill shows the drag style with the hand, and leaving brings the signal back`() {
        live = withSessions(sess(15, "needs"))
        show()
        val handle = compose.onNodeWithContentDescription("Llevar claude a otro escritorio")
        val from = handle.fetchSemanticsNode().boundsInRoot.center
        val pill = compose.onNodeWithContentDescription("Escritorio 15, necesita atención").fetchSemanticsNode().boundsInRoot.center
        handle.performTouchInput { down(center); repeat(10) { moveBy(Offset((pill.x - from.x) / 10, (pill.y - from.y) / 10)) } }
        assertEquals(deskStyle(Attention.ASK, selected = false, target = true), styleOf("Escritorio 15, necesita atención"))
        compose.onAllNodesWithTag("needs-mark", useUnmergedTree = true).assertCountEquals(1)
        assertEquals(Ink.text, textColor("15"))
        handle.performTouchInput { repeat(10) { moveBy(Offset((from.x - pill.x) / 10, (from.y - pill.y) / 10)) } }
        assertEquals(deskStyle(Attention.ASK, selected = false), styleOf("Escritorio 15, necesita atención"))
        handle.performTouchInput { cancel() }
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun `no pill is lit offline or without the session feed`() {
        live = withSessions(sess(13, "needs"))
        online = false
        show()
        assertEquals(plain, styleOf("Escritorio 13"))
        compose.onAllNodesWithTag("needs-mark", useUnmergedTree = true).assertCountEquals(0)
        online = true
        live = Workspaces().after("snap", """{"set":11,"shown":11,"focus":"","ws":[{"id":13,"windows":[{"a":"0xa1","c":"kitty","t":"✳ claude needs you"}]}]}""")
        compose.waitForIdle()
        assertEquals(plain, styleOf("Escritorio 13"))
        compose.onAllNodesWithTag("needs-mark", useUnmergedTree = true).assertCountEquals(0)
    }
}

