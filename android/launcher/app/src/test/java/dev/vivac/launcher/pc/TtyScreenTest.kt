package dev.vivac.launcher.pc

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vivac.launcher.theme.Ink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The terminal of a session as the computer shows it: its colours, its scrollback, and completion into the field. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h915dp")
class TtyScreenTest {
    @get:Rule val compose = createComposeRule()

    private val w = "0xabc:7"
    private val other = "0xdef:9"
    private val sent = mutableListOf<String>()
    private val picked = mutableListOf<String>()
    private val copied = mutableListOf<String>()
    private var model by mutableStateOf(Workspaces())
    private val session = NativeSession { sent.add(it) }
    private val drafts = Drafts()

    private val withTty = """{"v":1,"sess":1,"send":1,"edit":1,"tty":1}"""
    private val colours = (0 until 16).joinToString(",") { "\"#0000%02x\"".format(it) }
    private val pal = ""","pal":{"fg":"#c0caf5","bg":"#1a1b26","c":[$colours]}"""

    private fun entry(key: String, agent: String = "term") = """{"w":"$key","a":"0xabc","ws":12,"agent":"$agent","state":"","title":"bash","last":"$","dir":"~/proj"}"""

    private fun hear(line: String) { session.hear(line); model = session.model.value; compose.waitForIdle() }

    private fun rows(n: Int, from: Int = 0) = (from until from + n).joinToString(",") { "\"row $it\"" }

    private fun show(caps: String = withTty, tty: String? = """{"w":"$w","l":["\u001b[1;31mred\u001b[0m plain","$ "]$pal}""", agent: String = "term", open: String = w) {
        session.setOnline(true); session.setVisible(true)
        session.hear("caps $caps")
        session.hear("""sess {"s":[${entry(w, agent)},${entry(other)}]}""")
        session.hear("""term {"w":"$w","l":["old view"]}""")
        if (tty != null) session.hear("tty $tty")
        model = session.model.value
        sent.clear()
        compose.setContent {
            var at by androidx.compose.runtime.remember { mutableStateOf(open) }
            PcSessionScreen(model, at, session, true, onSelect = { picked += it.w; at = it.w }, onBack = {}, voice = null, onCopy = { copied += it }, draft = drafts.of(at))
        }
    }

    private fun type(text: String) { compose.onNodeWithTag("composer").performTextReplacement(text); compose.waitForIdle() }

    private fun field() = compose.onNodeWithTag("composer").fetchSemanticsNode().config
    private fun fieldText() = field()[SemanticsProperties.EditableText].text
    private fun cursor() = field()[SemanticsProperties.TextSelectionRange].start

    private fun key(name: String) = compose.onNodeWithContentDescription("Tecla $name").performClick().also { compose.waitForIdle() }

    @Test
    fun `a terminal shows the computer's lines in its colours, on its ground, in place of the plain view`() {
        show()
        compose.onAllNodesWithText("old view", substring = true).assertCountEquals(0)
        val line = compose.onNodeWithText("red plain").assertIsDisplayed().fetchSemanticsNode().config[SemanticsProperties.Text].single()
        val red = line.spanStyles.single()
        assertEquals(0 to 3, red.start to red.end)
        assertEquals(Color(0xFF000001), red.item.color)
        assertEquals(FontWeight.Bold, red.item.fontWeight)
        assertEquals(Color(0xFF1A1B26), compose.onNodeWithTag("terminal").fetchSemanticsNode().config[TtyGroundKey])
    }

    @Test
    fun `without the computer's colours the terminal wears the phone's`() {
        show(tty = """{"w":"$w","l":["\u001b[32mgreen\u001b[0m"]}""")
        assertEquals(Ink.deep, compose.onNodeWithTag("terminal").fetchSemanticsNode().config[TtyGroundKey])
        val line = compose.onNodeWithText("green").fetchSemanticsNode().config[SemanticsProperties.Text].single()
        assertEquals(Color(Ansi.FALLBACK[2]), line.spanStyles.single().item.color)
    }

    @Test
    fun `every way a line is drawn reaches the text`() {
        val pal = TtyPalette(0xFFEEEEEE.toInt(), 0xFF111111.toInt(), Ansi.FALLBACK)
        val text = ttyText(Ansi.parse("\u001b[2;3;4;44mx\u001b[0;2;31my", pal), pal)
        assertEquals("xy", text.text)
        val (x, y) = text.spanStyles.map { it.item }
        assertEquals(Color(0xFFEEEEEE).copy(alpha = 0.6f), x.color)
        assertEquals(Color(Ansi.FALLBACK[4]), x.background)
        assertEquals(FontStyle.Italic, x.fontStyle)
        assertEquals(TextDecoration.Underline, x.textDecoration)
        assertEquals(Color(Ansi.FALLBACK[1]).copy(alpha = 0.6f), y.color)
        assertEquals(Color.Unspecified, y.background)
    }

    @Test
    fun `a computer that sends no coloured terminal keeps the plain view`() {
        show(caps = """{"v":1,"sess":1,"send":1}""", tty = null)
        compose.onNodeWithText("old view", substring = true).assertIsDisplayed()
    }

    @Test
    fun `the coloured terminal of another window is not this one's`() {
        show(tty = """{"w":"$other","l":["theirs"]}""")
        compose.onNodeWithText("old view", substring = true).assertIsDisplayed()
    }

    @Test
    fun `the terminal follows its newest line`() {
        show(tty = """{"w":"$w","l":[${rows(200)}]}""")
        compose.onNodeWithText("row 199").assertIsDisplayed()
        hear("""tty {"w":"$w","l":[${rows(201)}]}""")
        compose.onNodeWithText("row 200").assertIsDisplayed()
    }

    @Test
    fun `scrolled up it stays on what is being read while more arrives, and follows again from the bottom`() {
        show(tty = """{"w":"$w","l":[${rows(200)}]}""")
        compose.onNodeWithTag("terminal").performTouchInput { swipeDown() }
        compose.waitForIdle()
        compose.onAllNodesWithText("row 199").assertCountEquals(0)
        val reading = (0 until 199).first { compose.onAllNodesWithText("row $it").fetchSemanticsNodes().isNotEmpty() }
        val top = compose.onNodeWithText("row $reading").fetchSemanticsNode().boundsInRoot.top
        hear("""tty {"w":"$w","l":[${rows(205)}]}""")
        compose.onAllNodesWithText("row 204").assertCountEquals(0)
        assertEquals(top, compose.onNodeWithText("row $reading").fetchSemanticsNode().boundsInRoot.top, 0.5f)
        repeat(3) { compose.onNodeWithTag("terminal").performTouchInput { swipeUp() }; compose.waitForIdle() }
        compose.onNodeWithText("row 204").assertIsDisplayed()
        hear("""tty {"w":"$w","l":[${rows(206)}]}""")
        compose.onNodeWithText("row 205").assertIsDisplayed()
    }

    @Test
    fun `a long press copies the terminal's text without its escapes`() {
        show()
        compose.onNodeWithTag("terminal").performSemanticsAction(SemanticsActions.OnLongClick)
        assertEquals(listOf("red plain\n$ "), copied)
    }

    @Test
    fun `a swipe to the side still asks for the next session`() {
        show()
        compose.onNodeWithTag("terminal").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertEquals(listOf(other), picked)
    }

    @Test
    fun `Tab asks the computer to complete what the field holds, and the answer fills the field with the cursor at its end`() {
        show()
        type("git st")
        key("Tab")
        assertEquals(listOf("s c $w tab git st"), sent)
        hear("""comp {"w":"$w","t":"git status "}""")
        assertEquals("git status ", fieldText())
        assertEquals(11, cursor())
    }

    @Test
    fun `Tab with an empty field asks nothing`() {
        show()
        key("Tab")
        assertEquals(emptyList<String>(), sent)
    }

    @Test
    fun `the arrows ask for the earlier and the later command, and the same answer twice fills the field twice`() {
        show()
        key("Subir")
        key("Bajar")
        assertEquals(listOf("s c $w up", "s c $w down"), sent)
        hear("""comp {"w":"$w","t":"make test"}""")
        assertEquals("make test", fieldText())
        type("mine")
        hear("""comp {"w":"$w","t":"make test"}""")
        assertEquals("make test", fieldText())
    }

    @Test
    fun `the other keys still press their key`() {
        show()
        for ((name, combo) in listOf("Ctrl+C" to "ctrl+c", "Esc" to "esc")) {
            compose.onNodeWithContentDescription("Tecla $name").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
            key(name)
            assertEquals("s k $w $combo", sent.last())
        }
    }

    @Test
    fun `a completion for another window does not touch this field, nor does one that came before the screen`() {
        session.setOnline(true)
        session.hear("caps $withTty")
        session.hear("""comp {"w":"$w","t":"stale"}""")
        show()
        assertEquals("", fieldText())
        hear("""comp {"w":"$other","t":"theirs"}""")
        assertEquals("", fieldText())
    }

    @Test
    fun `without the tty capability the keys press as before`() {
        show(caps = """{"v":1,"sess":1,"send":1}""", tty = null)
        type("git st")
        key("Tab"); key("Subir"); key("Bajar")
        assertEquals(listOf("s k $w tab", "s k $w up", "s k $w down"), sent)
    }

    @Test
    fun `what is typed for a terminal stays on the phone until it is sent, as a line and then Enter`() {
        show()
        type("ls -la")
        assertEquals(emptyList<String>(), sent)
        compose.onNodeWithContentDescription("Enviar").performClick()
        compose.waitForIdle()
        assertEquals(listOf("s t $w ls -la", "s k $w enter"), sent)
        assertEquals("", fieldText())
    }

    @Test
    fun `sending an empty field to a terminal presses Enter, from the button and from the keyboard`() {
        show()
        compose.onNodeWithContentDescription("Enviar").assertIsEnabled().performClick()
        compose.onNodeWithTag("composer").performImeAction()
        compose.waitForIdle()
        assertEquals(listOf("s k $w enter", "s k $w enter"), sent)
    }

    @Test
    fun `an agent's empty field still sends nothing`() {
        show(caps = """{"v":1,"sess":1,"send":1,"tty":1}""", tty = null, agent = "codex")
        compose.onNodeWithTag("composer").performImeAction()
        compose.waitForIdle()
        assertEquals(emptyList<String>(), sent)
    }

    @Test
    fun `an agent's typing still reaches its prompt with caps edit`() {
        show(tty = null, agent = "claude")
        type("hi")
        assertTrue(sent.toString(), sent.any { it.startsWith("s e $w ") })
    }
}
