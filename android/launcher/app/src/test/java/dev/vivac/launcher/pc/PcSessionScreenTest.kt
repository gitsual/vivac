package dev.vivac.launcher.pc

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.performTextReplacement
import org.robolectric.annotation.Config
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.click
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import dev.vivac.launcher.theme.Type
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onAllNodesWithContentDescription
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PcSessionScreenTest {
    @get:Rule val compose = createComposeRule()

    private val w = "0xabc:7"
    private val sent = mutableListOf<String>()
    private val voices = mutableListOf<Pair<String, Int>>()
    private val picked = mutableListOf<String>()
    private var backs = 0
    private var online by mutableStateOf(true)
    private var model by mutableStateOf(Workspaces())

    private val edit = """{"v":1,"sess":1,"send":1,"edit":1}"""

    /** The link drops the line: nothing is accepted. */
    private var refusing = false
    /** What to run when the link drops with these lines unconfirmed. */
    private val unconfirmed = mutableListOf<() -> Unit>()
    private val session = NativeSession(
        sendVoice = { win, wav -> voices += win to wav.size },
        sure = { line, lost -> (!refusing && sent.add(line)).also { if (it) unconfirmed += lost } },
        send = { !refusing && sent.add(it) },
    )

    private fun dropLink() { unconfirmed.toList().also { unconfirmed.clear() }.forEach { it() }; compose.waitForIdle() }

    private fun entry(key: String, state: String, title: String, ask: String = "", ws: Int = 12) =
        """{"w":"$key","a":"0xabc","ws":$ws,"agent":"claude","state":"$state","title":"$title","last":"","dir":"~/proj"$ask}"""

    private val ask = ""","ask":{"id":"a1b2c3d4","q":"Run this?","cmd":"ls -la","opts":[{"k":"1","label":"Sí, esta vez"},{"k":"2","label":"Sí, siempre"},{"k":"4","label":"Otra cosa"},{"k":"3","label":"No"}]}"""

    private fun setUp(vararg sessions: String, caps: String = """{"v":1,"sess":1,"send":1}""", term: String? = """{"w":"$w","l":["make","built"]}""") {
        session.setOnline(true); session.setVisible(true)
        session.hear("caps $caps")
        session.hear("sess {\"s\":[${sessions.joinToString(",")}]}")
        if (term != null) session.hear("term $term")
        sent.clear()
        model = session.model.value
        compose.setContent {
            PcSessionScreen(model, w, session, online, onSelect = { picked += it.w }, onBack = { backs++ }, voice = null)
        }
    }

    @Test
    fun `with little height left, as with the keyboard up, the composer and the first answer still fit`() {
        val long = ""","ask":{"id":"a1b2c3d4","q":"Run this?","cmd":"${"touch b.txt ".repeat(40)}","opts":[{"k":"1","label":"Yes"},{"k":"2","label":"Yes, always"},{"k":"3","label":"Auto"},{"k":"4","label":"No"}]}"""
        session.setOnline(true); session.setVisible(true)
        session.hear("caps {\"v\":1,\"sess\":1,\"send\":1}")
        session.hear("sess {\"s\":[${entry(w, "needs", "api", long)}]}")
        model = session.model.value
        compose.setContent {
            androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.size(400.dp, 420.dp)) {
                PcSessionScreen(model, w, session, online, onSelect = {}, onBack = {}, voice = null)
            }
        }
        val limit = with(compose.density) { 420.dp.toPx() }
        val bottom = { node: androidx.compose.ui.test.SemanticsNodeInteraction -> node.fetchSemanticsNode().let { it.positionInRoot.y + it.size.height } }
        org.junit.Assert.assertTrue("the composer is pushed below the screen", bottom(compose.onNodeWithText("Mensaje")) <= limit)
        org.junit.Assert.assertTrue("the dictate button is pushed below the screen", bottom(compose.onNodeWithContentDescription("Dictar")) <= limit)
        compose.onNodeWithTag("composer").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithContentDescription("Dictar").assertHeightIsAtLeast(44.dp)
        compose.onNodeWithText("Yes").assertHeightIsAtLeast(16.dp)
    }

    @Test
    fun `there is exactly one terminal and it shows the pinned text`() {
        setUp(entry(w, "turn", "api"))
        compose.onAllNodesWithTag("terminal").assertCountEquals(1)
        compose.onNodeWithTag("terminal").assertIsDisplayed()
        compose.onNodeWithText("built", substring = true).assertIsDisplayed()
    }

    @Test
    fun `phone-native S9 when the computer never answers the pin the terminal is empty and nothing breaks`() {
        setUp(entry(w, "turn", "api"), term = null)
        compose.onAllNodesWithTag("terminal").assertCountEquals(1)
        compose.onNodeWithText("Esperando el texto de la sesión…").assertIsDisplayed()
    }

    @Test
    fun `the text of another window is not shown in this one`() {
        setUp(entry(w, "turn", "api"), term = """{"w":"0xabc:9","l":["secret"]}""")
        compose.onAllNodesWithText("secret", substring = true).assertCountEquals(0)
    }

    @Test
    fun `the top row is the desktops with sessions, the open one selected, one that needs you lit, a tap opens its session`() {
        setUp(entry(w, "turn", "api"), entry("0xabc:8", "working", "web"), entry("0xabc:9", "needs", "db", ws = 14))
        compose.onNodeWithContentDescription("Escritorio 12: api, web").assertHeightIsAtLeast(44.dp).assertIsSelected()
        compose.onNodeWithContentDescription("Escritorio 14: db, necesita atención").assertHeightIsAtLeast(44.dp)
        compose.onAllNodesWithTag("needs-mark", useUnmergedTree = true).assertCountEquals(1)
        compose.onAllNodesWithTag("needs-dot", useUnmergedTree = true).assertCountEquals(0)
        compose.onNodeWithContentDescription("Escritorio 14: db, necesita atención").performClick()
        assertEquals(listOf("0xabc:9"), picked)
    }

    private fun styleOf(description: String) = compose.onNodeWithContentDescription(description).fetchSemanticsNode().config.getOrNull(DeskStyleKey)

    @Test
    fun `an unselected chip that needs you is coral with the hand, and the open plain one stays papel`() {
        setUp(entry(w, "turn", "api"), entry("0xabc:9", "needs", "db", ws = 14), entry("0xabc:10", "turn", "far", ws = 15))
        assertEquals(deskStyle(Attention.ASK, selected = false), styleOf("Escritorio 14: db, necesita atención"))
        assertEquals(deskStyle(Attention.NONE, selected = true), styleOf("Escritorio 12: api"))
        assertEquals(deskStyle(Attention.NONE, selected = false), styleOf("Escritorio 15: far"))
    }

    @Test
    fun `the selected chip that needs you keeps its fill with the coral border and the dot`() {
        setUp(entry(w, "needs", "api"))
        compose.onNodeWithContentDescription("Escritorio 12: api, necesita atención").assertIsSelected()
        assertEquals(deskStyle(Attention.ASK, selected = true), styleOf("Escritorio 12: api, necesita atención"))
        compose.onAllNodesWithTag("needs-dot", useUnmergedTree = true).assertCountEquals(1)
        compose.onAllNodesWithTag("needs-mark", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun `offline no chip is lit`() {
        online = false
        setUp(entry(w, "turn", "api"), entry("0xabc:9", "needs", "db", ws = 14))
        assertEquals(deskStyle(Attention.NONE, selected = false), styleOf("Escritorio 14: db"))
        compose.onAllNodesWithTag("needs-mark", useUnmergedTree = true).assertCountEquals(0)
        compose.onAllNodesWithTag("needs-dot", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun `a desktop with several sessions opens a menu of them by title, and no row of them takes room below`() {
        setUp(entry(w, "turn", "api"), entry("0xabc:8", "working", "web"), entry("0xabc:9", "needs", "db", ws = 14))
        compose.onAllNodesWithContentDescription("Sesión web").assertCountEquals(0)
        compose.onNodeWithContentDescription("Escritorio 12: api, web").performClick()
        assertEquals(emptyList<String>(), picked)
        compose.onNodeWithContentDescription("Sesión api").assertIsSelected()
        compose.onAllNodesWithContentDescription("Sesión db").assertCountEquals(0)
        compose.onNodeWithContentDescription("Sesión web").assertHeightIsAtLeast(44.dp).performClick()
        assertEquals(listOf("0xabc:8"), picked)
        compose.onAllNodesWithContentDescription("Sesión web").assertCountEquals(0)
    }

    @Test
    fun `the menu of another desktop's sessions opens without leaving the open session`() {
        setUp(entry(w, "turn", "api"), entry("0xabc:8", "working", "web", ws = 14), entry("0xabc:9", "needs", "db", ws = 14))
        compose.onNodeWithContentDescription("Escritorio 14: web, db, necesita atención").performClick()
        assertEquals(emptyList<String>(), picked)
        compose.onNodeWithContentDescription("Sesión db").performClick()
        assertEquals(listOf("0xabc:9"), picked)
    }

    @Test
    fun `the status rows of the agent show under the title`() {
        setUp(entry(w, "turn", "api"), caps = edit, term = """{"w":"$w","l":["make"],"in":"","foot":["Opus 5.5 · proj 80%","⏵⏵ bypass permissions on"]}""")
        compose.onNodeWithText("Opus 5.5 · proj 80%").assertIsDisplayed()
    }

    @Test
    fun `the mode row and the list of agents are never status rows, even when the mode could not be read`() {
        setUp(entry(w, "turn", "api"), caps = edit, term = """{"w":"$w","l":["make"],"in":"","foot":["proj main","⏵⏵ bypass permissions on (shift+tab to cycle)","● main","◯ part-a  La parte A"]}""")
        compose.onNodeWithText("proj main").assertIsDisplayed()
        compose.onAllNodesWithText("bypass permissions on", substring = true).assertCountEquals(0)
        compose.onAllNodesWithText("part-a", substring = true).assertCountEquals(0)
        compose.onAllNodesWithText("● main").assertCountEquals(0)
    }

    private val withAgents = """{"v":1,"sess":1,"send":1,"hist":1,"mode":1,"model":1,"agents":1}"""
    private val twoAgents = """ags {"w":"$w","a":[{"i":"apart-a-01","name":"part-a","desc":"La parte A"},{"i":"apart-b-02","name":"part-b","desc":""}]}"""

    @Test
    fun `a session with agents gets a third selector, beside Modo and Modelo, that goes to each one's conversation and back`() {
        setUp(entry(w, "turn", "api"), caps = withAgents, term = status)
        compose.onAllNodesWithTag("select-agent").assertCountEquals(0)
        session.hear(twoAgents); session.hear("""hist {"w":"$w","all":[{"id":"aaaa0001","r":"u","t":"hola"}]}"""); model = session.model.value
        compose.onNodeWithTag("select-mode").assertIsDisplayed(); compose.onNodeWithTag("select-model").assertIsDisplayed()
        // Three in a row: each shows its choice alone, and still says what it is to a screen reader.
        compose.onNodeWithText("Bypass").assertIsDisplayed(); compose.onNodeWithText("Opus 5.5").assertIsDisplayed()
        compose.onNodeWithContentDescription("Modelo: Opus 5.5. Cambiar").assertIsDisplayed()
        compose.onNodeWithContentDescription("Conversación: Principal. Cambiar").assertIsDisplayed().performClick()
        compose.onNodeWithText("part-a · La parte A").assertIsDisplayed()
        compose.onNodeWithText("part-b").assertIsDisplayed().performClick()
        assertEquals("n ag apart-b-02", sent.last())
        session.hear("""hist {"w":"$w","ag":"apart-b-02","all":[{"id":"bbbb0001","r":"u","t":"haz la parte B"}]}"""); model = session.model.value
        compose.onNodeWithText("haz la parte B").assertIsDisplayed()
        compose.onAllNodesWithText("hola").assertCountEquals(0)
        compose.onNodeWithText("Lo que escribas va a la conversación principal").assertIsDisplayed()
        compose.onNodeWithContentDescription("Conversación: part-b. Cambiar").performClick()
        compose.onNodeWithText("Principal").performClick()
        assertEquals("n ag -", sent.last())
    }

    @Test
    fun `the agent whose conversation is shown can be stopped, after asking, and the answer is told`() {
        setUp(entry(w, "turn", "api"), caps = withAgents.replace("}", ""","agstop":1}"""), term = status)
        session.hear(twoAgents); session.hear("""hist {"w":"$w","all":[{"id":"aaaa0001","r":"u","t":"hola"}]}"""); model = session.model.value
        compose.onAllNodesWithText("Detener agente").assertCountEquals(0)
        session.hear("""hist {"w":"$w","ag":"apart-b-02","all":[{"id":"bbbb0001","r":"u","t":"haz la parte B"}]}"""); model = session.model.value
        compose.onNodeWithText("Detener agente").assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("¿Detener este agente?").assertIsDisplayed()
        compose.onNodeWithText("Cancelar").performClick()
        assertTrue(sent.none { it.startsWith("s ax") })
        compose.onNodeWithText("Detener agente").performClick()
        compose.onNodeWithText("Detener").performClick()
        assertEquals("s ax $w apart-b-02", sent.last())
        session.hear("""agx {"w":"$w","i":"apart-b-02","ok":0,"why":"missing"}"""); model = session.model.value
        compose.onNodeWithText("«part-b» ya no está en marcha").assertIsDisplayed()
        session.hear("""agx {"w":"$w","i":"apart-b-02","ok":1}"""); model = session.model.value
        compose.onNodeWithText("«part-b» detenido").assertIsDisplayed()
        session.hear("""agx {"w":"$w","i":"apart-b-02","ok":0,"why":"busy"}"""); model = session.model.value
        compose.onNodeWithText("No se pudo detener «part-b»").assertIsDisplayed()
    }

    @Test
    fun `a computer that can not stop agents offers no button`() {
        setUp(entry(w, "turn", "api"), caps = withAgents, term = status)
        session.hear(twoAgents); session.hear("""hist {"w":"$w","ag":"apart-b-02","all":[{"id":"bbbb0001","r":"u","t":"haz la parte B"}]}"""); model = session.model.value
        compose.onNodeWithText("Lo que escribas va a la conversación principal").assertIsDisplayed()
        compose.onAllNodesWithText("Detener agente").assertCountEquals(0)
    }

    @Test
    fun `agents alone are enough for the selectors row, and an older computer never gets one`() {
        setUp(entry(w, "turn", "api"), caps = """{"v":1,"sess":1,"send":1,"hist":1,"agents":1}""")
        session.hear(twoAgents); model = session.model.value
        compose.onNodeWithTag("select-agent").assertIsDisplayed()
        compose.onAllNodesWithTag("select-mode").assertCountEquals(0)
    }

    @Test
    fun `with caps edit the field shows what is typed on the computer and typing edits that prompt`() {
        setUp(entry(w, "turn", "api"), caps = edit, term = """{"w":"$w","l":["make"],"in":"hola"}""")
        compose.onNodeWithTag("composer").assertTextContains("hola")
        compose.onNodeWithTag("composer").performTextInput(" x")
        assertEquals("the computer's text is made real first: it may be Claude's grey suggestion", listOf("s k $w right", "s e $w 0  x"), sent)
    }

    @Test
    fun `text the computer put in the field is accepted there before Enter, or Claude would submit nothing`() {
        setUp(entry(w, "turn", "api"), caps = edit, term = """{"w":"$w","l":["make"],"in":"run the tests"}""")
        send()
        assertEquals(listOf("s k $w right", "s k $w enter"), sent)
        assertEquals("", fieldText())
    }

    @Test
    fun `a refused key leaves the computer's text in the field`() {
        setUp(entry(w, "turn", "api"), caps = edit, term = """{"w":"$w","l":["make"],"in":"run the tests"}""")
        refusing = true
        send()
        assertEquals("run the tests", fieldText())
        refusing = false
        send()
        assertEquals(listOf("s k $w right", "s k $w enter"), sent)
    }

    @Test
    fun `a refused Enter leaves the message in the field`() {
        setUp(entry(w, "turn", "api"), caps = edit, term = """{"w":"$w","l":["make"],"in":""}""")
        compose.onNodeWithTag("composer").performTextInput("ls")
        refusing = true
        send()
        assertEquals("ls", fieldText())
        refusing = false
        send()
        assertEquals(listOf("s e $w 0 ls", "s k $w enter"), sent)
    }

    @Test
    fun `Enviar sits right of the mic and with caps edit only presses Enter, the text is already there`() {
        setUp(entry(w, "turn", "api"), caps = edit, term = """{"w":"$w","l":["make"],"in":""}""")
        val mic = compose.onNodeWithContentDescription("Dictar").fetchSemanticsNode().boundsInRoot
        val send = compose.onNodeWithContentDescription("Enviar").assertHeightIsAtLeast(48.dp).fetchSemanticsNode().boundsInRoot
        assertTrue("send right of the mic: $send vs $mic", send.left >= mic.right)
        compose.onNodeWithTag("composer").performTextInput("ls")
        compose.onNodeWithContentDescription("Enviar").performClick()
        assertEquals(listOf("s e $w 0 ls", "s k $w enter"), sent)
        compose.onAllNodesWithText("ls").assertCountEquals(0)
    }

    @Test
    fun `Enviar without caps edit types the text then Enter, as the keyboard does`() {
        setUp(entry(w, "turn", "api"))
        compose.onNodeWithTag("composer").performTextInput("ls")
        compose.onNodeWithContentDescription("Enviar").performClick()
        assertEquals(listOf("s t $w ls", "s k $w enter"), sent)
    }

    @Test
    fun `S18 swiping the terminal moves to the next or the previous session`() {
        setUp(entry("0xabc:6", "turn", "first"), entry(w, "turn", "api"), entry("0xabc:8", "turn", "last"))
        compose.onNodeWithTag("terminal").performTouchInput { swipeLeft() }
        compose.onNodeWithTag("terminal").performTouchInput { swipeRight() }
        assertEquals(listOf("0xabc:8", "0xabc:6"), picked)
    }

    @Test
    fun `swiping past the first or the last stays where it is`() {
        setUp(entry(w, "turn", "api"))
        compose.onNodeWithTag("terminal").performTouchInput { swipeLeft() }
        compose.onNodeWithTag("terminal").performTouchInput { swipeRight() }
        assertEquals(emptyList<String>(), picked)
    }

    @Test
    fun `back goes back, it is 48 dp and described`() {
        setUp(entry(w, "turn", "api"))
        compose.onNodeWithContentDescription("Volver").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(1, backs)
    }

    @Test
    fun `the title is the session's name alone`() {
        setUp(entry(w, "turn", "api"))
        compose.onNodeWithText("api", useUnmergedTree = true).assertExists()
        compose.onAllNodesWithText("claude · Escritorio 12", substring = true).assertCountEquals(0)
    }

    @Test
    fun `S7 the card has the question, the command and one 48 dp button for each option, three visible and the rest behind Mas`() {
        setUp(entry(w, "needs", "api", ask))
        compose.onNodeWithTag("ask-card").assertIsDisplayed()
        compose.onNodeWithText("Run this?").assertIsDisplayed()
        compose.onNodeWithText("ls -la").assertIsDisplayed()
        compose.onNodeWithText("Sí, esta vez").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("Sí, siempre").assertIsDisplayed()
        compose.onNodeWithText("Otra cosa").assertIsDisplayed()
        compose.onAllNodesWithText("No").assertCountEquals(0)
        compose.onNodeWithText("Más").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("No").performClick()
        assertEquals(listOf("s k $w 3 a1b2c3d4"), sent)
    }

    @Test
    fun `a tap sends the option's own key with the prompt's id and then the buttons wait for a new prompt`() {
        setUp(entry(w, "needs", "api", ask))
        compose.onNodeWithText("Sí, esta vez").performClick()
        assertEquals(listOf("s k $w 1 a1b2c3d4"), sent)
        compose.onNodeWithText("Sí, siempre").assertIsNotEnabled().performClick()
        compose.onNodeWithText("Otra cosa").assertIsNotEnabled()
        assertEquals(1, sent.size)
        // A new prompt (new id) is answerable again.
        session.hear("sess {\"s\":[${entry(w, "needs", "api", ask.replace("a1b2c3d4", "ffeeddcc"))}]}")
        model = session.model.value
        compose.waitForIdle()
        compose.onNodeWithText("Sí, esta vez").assertIsEnabled().performClick()
        assertEquals("s k $w 1 ffeeddcc", sent.last())
    }

    @Test
    fun `S8 without caps send the card, the composer and the mic are disabled, say so, and send nothing`() {
        setUp(entry(w, "needs", "api", ask), caps = """{"v":1,"sess":1}""")
        compose.onNodeWithText("Requiere PC actualizado").assertIsDisplayed()
        compose.onNodeWithContentDescription("Sí, esta vez, requiere PC actualizado").assertIsNotEnabled().performClick()
        compose.onNodeWithContentDescription("Detener (Esc)").assertIsNotEnabled().performClick()
        compose.onNodeWithContentDescription("Dictar").assertIsNotEnabled().performClick()
        compose.onNodeWithTag("composer").assertIsNotEnabled()
        assertEquals(emptyList<String>(), sent)
    }

    @Test
    fun `offline nothing can be tapped`() {
        setUp(entry(w, "needs", "api", ask))
        online = false
        compose.waitForIdle()
        compose.onNodeWithText("Sí, esta vez").assertIsNotEnabled().performClick()
        compose.onNodeWithContentDescription("Detener (Esc)").assertIsNotEnabled()
        compose.onNodeWithTag("composer").assertIsNotEnabled()
        assertEquals(emptyList<String>(), sent)
    }

    @Test
    fun `S9 the composer sends the text to that window then Enter to it, never the focused window`() {
        setUp(entry(w, "turn", "api"))
        compose.onNodeWithText("Mensaje").assertIsDisplayed()
        compose.onNodeWithTag("composer").assertHeightIsAtLeast(48.dp).performTextInput("ls")
        compose.onNodeWithTag("composer").performImeAction()
        assertEquals(listOf("s t $w ls", "s k $w enter"), sent)
        compose.onAllNodesWithText("ls").assertCountEquals(0)
    }

    @Test
    fun `an empty message sends nothing`() {
        setUp(entry(w, "turn", "api"))
        compose.onNodeWithTag("composer").performImeAction()
        assertEquals(emptyList<String>(), sent)
    }

    @Test
    fun `while Claude works with nothing typed, Enviar turns into a 48 dp stop square that presses Esc, and there is no control for Ctrl C`() {
        setUp(entry(w, "working", "api"))
        compose.onAllNodesWithContentDescription("Enviar").assertCountEquals(0)
        compose.onNodeWithContentDescription("Detener (Esc)").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(listOf("s k $w esc"), sent)
        compose.onAllNodesWithText("Ctrl", substring = true, ignoreCase = true).assertCountEquals(0)
    }

    @Test
    fun `with Claude waiting there is nothing to stop, only Enviar`() {
        setUp(entry(w, "turn", "api"))
        compose.onAllNodesWithContentDescription("Detener (Esc)").assertCountEquals(0)
        compose.onNodeWithContentDescription("Enviar").assertIsDisplayed()
    }

    @Test
    fun `text typed while Claude works brings Enviar back in the same spot, and emptying it brings the stop back`() {
        setUp(entry(w, "working", "api"))
        val stop = rootBounds("Detener (Esc)")
        compose.onNodeWithTag("composer").performTextInput("ls")
        compose.onAllNodesWithContentDescription("Detener (Esc)").assertCountEquals(0)
        assertEquals(stop, rootBounds("Enviar"))
        compose.onNodeWithContentDescription("Enviar").performClick()
        assertEquals(listOf("s t $w ls", "s k $w enter"), sent)
        compose.onNodeWithContentDescription("Detener (Esc)").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp")
    fun `the status line sits over the row of desktops, and a long text with the keyboard up takes its room`() {
        session.setOnline(true); session.setVisible(true)
        session.hear("caps {\"v\":1,\"sess\":1,\"send\":1}")
        session.hear("sess {\"s\":[${entry(w, "turn", "api")}]}")
        model = session.model.value
        compose.setContent {
            PcSessionScreen(model, w, session, online, onSelect = {}, onBack = {}, voice = null, keyboard = true, top = { androidx.compose.material3.Text("15:48 avisos") })
        }
        val line = compose.onNodeWithText("15:48 avisos").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("over the desktops", line.bottom <= rootBounds("Escritorio 12: api").top)
        type(prompt)
        compose.onAllNodesWithText("15:48 avisos").assertCountEquals(0)
    }

    private fun cardAwake() = compose.onNodeWithTag("composer-card").fetchSemanticsNode().config[dev.vivac.launcher.ui.AwakeKey]

    @Test
    fun `the message card is awake while it is the person's turn, and only then`() {
        setUp(entry(w, "turn", "api"))
        assertEquals(true, cardAwake())
        session.hear("sess {\"s\":[${entry(w, "working", "api")}]}")
        model = session.model.value
        compose.waitForIdle()
        assertEquals(false, cardAwake())
    }

    @Test
    fun `offline the message card is not awake`() {
        setUp(entry(w, "turn", "api"))
        online = false
        compose.waitForIdle()
        assertEquals(false, cardAwake())
    }

    @Test
    fun `nothing sits to the left of the message field`() {
        setUp(entry(w, "working", "api"))
        val card = compose.onNodeWithTag("composer-card").fetchSemanticsNode().boundsInRoot
        val field = compose.onNodeWithTag("composer").fetchSemanticsNode().boundsInRoot
        assertEquals(card.left + 4 * compose.density.density, field.left, 1f)
    }

    @Test
    fun `the mic records and the note goes to that window only with caps send`() {
        val note = VoiceNote(FakeRecorder(), send = { error("never the focus-bound note") })
        note.sendTo = { win, wav -> session.voice(win, wav) }
        session.setOnline(true); session.setVisible(true)
        session.hear("""caps {"v":1,"sess":1,"send":1}""")
        session.hear("sess {\"s\":[${entry(w, "turn", "api")}]}")
        model = session.model.value
        compose.setContent { PcSessionScreen(model, w, session, online, onSelect = {}, onBack = {}, voice = VoicePort(note, FakeMic(), { sent += "say $it" })) }
        compose.onNodeWithContentDescription("Dictar").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithContentDescription("Enviar dictado").performClick()
        assertEquals(1, voices.size)
        assertEquals(w, voices[0].first)
        compose.onNodeWithContentDescription("Dictar").assertIsDisplayed()
    }

    private var voiceNow = 1000L
    private val voicePlayer = FakePlayer()
    private val voiceRec = FakeRecorder()

    private fun withVoice(mic: FakeMic = FakeMic()): VoiceNote {
        val note = VoiceNote(voiceRec, clock = { voiceNow }, send = { error("never the focus-bound note") }, player = voicePlayer)
        note.sendTo = { win, wav -> session.voice(win, wav) }
        session.setOnline(true); session.setVisible(true)
        session.hear("""caps {"v":1,"sess":1,"send":1}""")
        session.hear("sess {\"s\":[${entry(w, "turn", "api")}]}")
        model = session.model.value
        compose.setContent { PcSessionScreen(model, w, session, online, onSelect = {}, onBack = {}, voice = VoicePort(note, mic, { sent += "say $it" })) }
        return note
    }

    private fun hold(ms: Long = 600, then: androidx.compose.ui.test.TouchInjectionScope.() -> Unit = {}) =
        compose.onNodeWithContentDescription("Dictar").performTouchInput { down(center); advanceEventTime(ms); then() }

    @Test
    fun `holding the mic records with the time in sight, and letting go sends it`() {
        val note = withVoice()
        hold()
        assertTrue(note.state.value is VoiceState.Recording)
        compose.onNodeWithTag("voice-time").assertTextContains("0:00")
        compose.onNodeWithText("Desliza para cancelar", substring = true).assertIsDisplayed()
        compose.onAllNodesWithTag("composer").assertCountEquals(0)
        compose.onNodeWithContentDescription("Dictar").performTouchInput { advanceEventTime(600); up() }
        assertEquals(listOf(w to 48), voices)
        compose.onNodeWithTag("composer").assertIsDisplayed()
    }

    @Test
    fun `sliding left while holding cancels the note`() {
        val note = withVoice()
        hold { moveBy(androidx.compose.ui.geometry.Offset(-400f, 0f)) }
        assertEquals(VoiceState.Idle, note.state.value)
        compose.onNodeWithContentDescription("Dictar").performTouchInput { up() }
        assertTrue(voices.isEmpty())
        assertEquals("cancel", voiceRec.calls.last())
    }

    @Test
    fun `sliding up while holding leaves it recording hands-free`() {
        val note = withVoice()
        hold { moveBy(androidx.compose.ui.geometry.Offset(0f, -400f)); up() }
        assertEquals(VoiceState.Recording(1000, locked = true), note.state.value)
        assertTrue(voices.isEmpty())
        compose.onNodeWithContentDescription("Borrar dictado").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithContentDescription("Pausar dictado").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithContentDescription("Escuchar dictado").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithContentDescription("Enviar dictado").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("Grabando").assertIsDisplayed()
    }

    @Test
    fun `a hands-free note pauses, plays back, goes on and is deleted`() {
        val note = withVoice()
        compose.onNodeWithContentDescription("Dictar").performClick()
        voiceNow += 5_000
        compose.onNodeWithContentDescription("Pausar dictado").performClick()
        assertEquals(VoiceState.Paused(5000), note.state.value)
        compose.onNodeWithText("En pausa").assertIsDisplayed()
        compose.onNodeWithTag("voice-time").assertTextContains("0:05")
        compose.onNodeWithContentDescription("Escuchar dictado").performClick()
        assertEquals(1, voicePlayer.played.size)
        compose.onNodeWithContentDescription("Parar la escucha").performClick()
        assertEquals(1, voicePlayer.stops)
        compose.onNodeWithContentDescription("Seguir grabando").performClick()
        assertTrue(note.state.value is VoiceState.Recording)
        compose.onNodeWithContentDescription("Borrar dictado").performClick()
        assertEquals(VoiceState.Idle, note.state.value)
        assertTrue(voices.isEmpty())
        compose.onNodeWithContentDescription("Dictar").assertIsDisplayed()
    }

    @Test
    fun `on a phone as wide as the Pixel the hands-free bar says what it is doing without cutting the word`() {
        val note = VoiceNote(voiceRec, clock = { voiceNow }, send = {}, player = voicePlayer)
        session.setOnline(true); session.setVisible(true)
        session.hear("""caps {"v":1,"sess":1,"send":1}""")
        session.hear("sess {\"s\":[${entry(w, "turn", "api")}]}")
        model = session.model.value
        compose.setContent {
            androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.size(411.dp, 800.dp)) {
                PcSessionScreen(model, w, session, online, onSelect = {}, onBack = {}, voice = VoicePort(note, FakeMic(), {}))
            }
        }
        compose.onNodeWithContentDescription("Dictar").performClick()
        val whole = { text: String ->
            val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            compose.onNodeWithText(text).fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult].action!!(layouts)
            assertTrue("\"$text\" is cut short", !layouts.single().hasVisualOverflow)
        }
        whole("Grabando")
        compose.onNodeWithContentDescription("Pausar dictado").performClick()
        whole("En pausa")
    }

    @Test
    fun `at its cap a note from the composer is sent by itself`() {
        withVoice()
        compose.onNodeWithContentDescription("Dictar").performClick()
        voiceNow += 61_000
        compose.mainClock.advanceTimeBy(1_500)
        compose.waitForIdle()
        assertEquals(listOf(w to 48), voices)
    }

    @Test
    fun `a microphone that will not open says so`() {
        voiceRec.failStart = true
        val note = withVoice()
        hold()
        assertEquals(VoiceState.Idle, note.state.value)
        assertEquals(listOf("say No se pudo abrir el micrófono"), sent.filter { it.startsWith("say") })
    }

    @Test
    fun `without microphone permission it says so and records nothing`() {
        val note = VoiceNote(FakeRecorder(), send = {})
        session.setOnline(true); session.setVisible(true)
        session.hear("""caps {"v":1,"sess":1,"send":1}""")
        session.hear("sess {\"s\":[${entry(w, "turn", "api")}]}")
        model = session.model.value
        compose.setContent { PcSessionScreen(model, w, session, online, onSelect = {}, onBack = {}, voice = VoicePort(note, FakeMic(grant = false), { sent += "say $it" })) }
        compose.onNodeWithContentDescription("Dictar").performClick()
        assertEquals(listOf("say Sin permiso de micrófono"), sent.filter { it.startsWith("say") })
        compose.onNodeWithContentDescription("Dictar").assertIsDisplayed()
    }

    @Test
    fun `a session that is gone shows its place empty and the composer off`() {
        setUp(entry("0xabc:8", "turn", "other"))
        compose.onNodeWithText("Sesión cerrada").assertIsDisplayed()
        compose.onNodeWithTag("composer").assertIsNotEnabled()
        compose.onAllNodesWithContentDescription("Detener (Esc)").assertCountEquals(0)
        compose.onNodeWithContentDescription("Enviar").assertIsNotEnabled()
    }

    private val full = """{"v":1,"sess":1,"send":1,"hist":1,"mode":1}"""

    private fun talk(vararg turns: Pair<String, String>) {
        session.hear("hist {\"w\":\"$w\",\"all\":[" + turns.mapIndexed { i, (r, t) -> """{"id":"id$i","r":"$r","t":"$t"}""" }.joinToString(",") + "]}")
        model = session.model.value
    }

    @Test
    fun `the conversation shows the person's prompts apart from the replies and the tool calls`() {
        setUp(entry(w, "turn", "api"), caps = full, term = """{"w":"$w","l":["make"],"mode":"bypass"}""")
        talk("u" to "arreglá el bug", "t" to "Bash · git status", "a" to "Listo, ya está")
        compose.onNodeWithTag("hist-u").assertTextContains("arreglá el bug").assertIsDisplayed()
        compose.onNodeWithTag("hist-a").assertIsDisplayed()
        compose.onNodeWithText("Listo, ya está").assertIsDisplayed()
        compose.onNodeWithTag("hist-t-cmd").assertTextContains("Comando", substring = true).assertTextContains("git status", substring = true)
        compose.onNodeWithContentDescription("Tu mensaje: arreglá el bug").assertExists()
        compose.onAllNodesWithTag("terminal").assertCountEquals(0)
    }

    @Test
    fun `the conversation scrolls back to the oldest turn`() {
        setUp(entry(w, "turn", "api"), caps = full)
        talk(*Array(60) { (if (it % 2 == 0) "u" else "a") to "turno $it" })
        compose.onNodeWithText("turno 59").assertIsDisplayed()
        compose.onAllNodesWithText("turno 0").assertCountEquals(0)
        compose.onNodeWithTag("conversation").performScrollToNode(hasText("turno 0"))
        compose.onNodeWithText("turno 0").assertIsDisplayed()
    }


    @Test
    fun `without a conversation the screen is the terminal and there is no switch`() {
        setUp(entry(w, "turn", "api"), caps = full)
        compose.onNodeWithTag("terminal").assertIsDisplayed()
        compose.onAllNodesWithText("Pantalla").assertCountEquals(0)
    }

    @Test
    fun `the mode chip shows Claude's mode and picks another`() {
        setUp(entry(w, "turn", "api"), caps = full, term = """{"w":"$w","l":["make"],"in":"","foot":["Opus 5.5","⏵⏵ bypass permissions on (shift+tab to cycle)"],"mode":"bypass"}""")
        talk("u" to "hola")
        compose.onAllNodesWithText("bypass permissions on", substring = true).assertCountEquals(0)
        compose.onNodeWithText("Opus 5.5").assertIsDisplayed()
        compose.onNodeWithText("Modo: Bypass").assertIsDisplayed().performClick()
        listOf("Automático", "Manual", "Aceptar ediciones", "Plan").forEach { compose.onNodeWithText(it).assertIsDisplayed() }
        compose.onAllNodesWithText("Pantalla").assertCountEquals(0)
        compose.onNodeWithText("Plan").performClick()
        assertEquals(listOf("s m $w plan"), sent)
        compose.onAllNodesWithText("Aceptar ediciones").assertCountEquals(0)
    }

    @Test
    fun `a mode the session never reaches says so`() {
        setUp(entry(w, "turn", "api"), caps = full, term = """{"w":"$w","l":["make"],"mode":"auto"}""")
        compose.onNodeWithText("Modo: Automático").performClick()
        compose.onNodeWithText("Bypass").performClick()
        compose.mainClock.advanceTimeBy(7_000)
        compose.onNodeWithText("Bypass no está disponible en esta sesión", substring = true).assertIsDisplayed()
    }

    @Test
    fun `an old computer shows no mode chip`() {
        setUp(entry(w, "turn", "api"), term = """{"w":"$w","l":["make"],"mode":"bypass"}""")
        compose.onAllNodesWithText("Modo: Bypass").assertCountEquals(0)
    }

    @Test
    fun `each new turn scrolls the conversation down to it`() {
        setUp(entry(w, "turn", "api"), caps = full)
        talk(*Array(40) { (if (it % 2 == 0) "u" else "a") to "turno $it" })
        session.hear("hist {\"w\":\"$w\",\"add\":[{\"id\":\"new1\",\"r\":\"a\",\"t\":\"respuesta nueva\"}]}")
        model = session.model.value
        compose.onNodeWithText("respuesta nueva").assertIsDisplayed()
        compose.onNodeWithTag("conversation").performScrollToNode(hasText("turno 0"))
        session.hear("hist {\"w\":\"$w\",\"add\":[{\"id\":\"new2\",\"r\":\"u\",\"t\":\"y ahora qué\"}]}")
        model = session.model.value
        compose.onNodeWithText("y ahora qué").assertIsDisplayed()
    }

    private val all = """{"v":1,"sess":1,"send":1,"hist":1,"mode":1,"model":1}"""

    private fun showTerminal() {
        session.setOnline(true); session.setVisible(true)
        session.hear("caps $all")
        session.hear("""sess {"s":[{"w":"$w","a":"0xabc","ws":12,"agent":"term","state":"","title":"bash","last":"$","dir":"~/proj"}]}""")
        session.hear("""term {"w":"$w","l":["$ ls","file","$"]}""")
        model = session.model.value
        sent.clear()
        compose.setContent { PcSessionScreen(model, w, session, online, onSelect = {}, onBack = {}, voice = null) }
    }

    @Test
    fun `a terminal has its own keys under what it shows, each at least 48 dp, and each presses that key there`() {
        showTerminal()
        compose.onNodeWithText("file", substring = true).assertIsDisplayed()
        for ((name, key) in listOf("Ctrl+C" to "ctrl+c", "Tab" to "tab", "Subir" to "up", "Bajar" to "down", "Esc" to "esc")) {
            compose.onNodeWithContentDescription("Tecla $name").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick()
            assertEquals("s k $w $key", sent.last())
        }
    }

    @Test
    fun `an agent's session has no terminal keys`() {
        showShort()
        compose.onAllNodesWithContentDescription("Tecla Ctrl+C").assertCountEquals(0)
    }
    private val status = """{"w":"$w","l":["make"],"in":"","foot":["Opus 5.5 │ launcher ██░░░░ 29%","⏵⏵ bypass permissions on"],"mode":"bypass","model":"Opus 5.5","ctx":29}"""

    @Test
    fun `the header is one title line, a context bar and the chips, with nothing said twice`() {
        setUp(entry(w, "turn", "api ".repeat(19)), caps = all, term = status)
        compose.onAllNodesWithText("Escritorio 12", substring = true).assertCountEquals(0)
        compose.onAllNodesWithText("launcher ██", substring = true).assertCountEquals(0)
        compose.onNodeWithContentDescription("Contexto usado: 29 %").assertIsDisplayed()
        compose.onNodeWithText("Modelo: Opus 5.5").assertIsDisplayed()
        val title = compose.onNodeWithText("api api api api", substring = true).fetchSemanticsNode()
        val line = with(compose.density) { Type.section.lineHeight.toDp() }
        assertTrue("the title takes one line", with(compose.density) { title.size.height.toDp() } <= line * 1.2f)
    }

    @Test
    fun `the model chip lists the models Claude offers and takes one`() {
        setUp(entry(w, "turn", "api"), caps = all, term = status)
        compose.onNodeWithText("Modelo: Opus 5.5").performClick()
        assertEquals(listOf("s models $w"), sent)
        compose.onNodeWithText("Leyendo modelos…").assertIsDisplayed()
        session.hear("models {\"w\":\"$w\",\"m\":[\"Default\",\"Opus 5.5\",\"Sonnet 5.6\"]}")
        model = session.model.value
        compose.onNodeWithText("Sonnet 5.6").assertIsDisplayed().performClick()
        assertEquals("s model $w Sonnet 5.6", sent.last())
        compose.onAllNodesWithText("Default").assertCountEquals(0)
    }

    @Test
    fun `while Claude works or something is typed the model can not be changed`() {
        setUp(entry(w, "working", "api"), caps = all, term = status)
        compose.onNodeWithText("Modelo: Opus 5.5").assertIsNotEnabled()
    }

    @Test
    fun `mode and model are two dropdowns sharing the row half and half`() {
        setUp(entry(w, "turn", "api"), caps = all, term = status)
        val mode = compose.onNodeWithTag("select-mode").fetchSemanticsNode().size.width
        val mdl = compose.onNodeWithTag("select-model").fetchSemanticsNode().size.width
        assertEquals(mode.toFloat(), mdl.toFloat(), 2f)
        assertTrue("each takes about half the row", with(compose.density) { mode.toDp() } > 150.dp)
    }

    @Test
    fun `each kind of tool call has its own colour and name`() {
        setUp(entry(w, "turn", "api"), caps = full)
        talk("t" to "Bash · git status", "t" to "Edit · /x/y.kt", "t" to "Read · /x/z.kt", "t" to "Grep · TODO", "t" to "Agent · explore", "t" to "WebFetch · https://a.b", "t" to "mcp__x__y")
        mapOf("cmd" to "Comando", "edit" to "Edición", "read" to "Lectura", "search" to "Búsqueda", "agent" to "Agente", "web" to "Web", "other" to "Herramienta")
            .forEach { (kind, name) -> compose.onNodeWithTag("hist-t-$kind").assertTextContains(name, substring = true) }
    }

    @Test
    fun `a sent prompt shows in the conversation at once and the computer's copy replaces it`() {
        setUp(entry(w, "turn", "api"), caps = """{"v":1,"sess":1,"send":1,"edit":1,"hist":1}""", term = """{"w":"$w","l":[],"in":""}""")
        talk("a" to "listo")
        compose.onNodeWithTag("composer").performTextInput("hacé el test")
        compose.onNodeWithContentDescription("Enviar").performClick()
        model = session.model.value
        compose.onNodeWithText("hacé el test").assertIsDisplayed()
        session.hear("hist {\"w\":\"$w\",\"add\":[{\"id\":\"real1\",\"r\":\"u\",\"t\":\"hacé el test\"}]}")
        model = session.model.value
        compose.onAllNodesWithText("hacé el test").assertCountEquals(1)
    }

    private val queueing = """{"v":1,"sess":1,"send":1,"edit":1,"hist":1,"queue":1}"""

    @Test
    fun `a prompt sent while Claude works is shown as waiting in the queue, not as sent`() {
        setUp(entry(w, "working", "api"), caps = queueing, term = """{"w":"$w","l":[],"in":""}""")
        talk("a" to "listo")
        compose.onNodeWithTag("composer").performTextInput("y después esto")
        compose.onNodeWithContentDescription("Enviar").performClick()
        model = session.model.value
        compose.onNodeWithTag("hist-u").assertIsDisplayed()
        session.hear("queue {\"w\":\"$w\",\"q\":[\"y después esto\"]}")
        model = session.model.value
        compose.onAllNodesWithTag("hist-u").assertCountEquals(0)
        compose.onNodeWithContentDescription("En cola: y después esto. Editar").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("EN COLA · TOCA PARA EDITAR").assertIsDisplayed()
    }

    @Test
    fun `a tap on a waiting prompt takes the queue back into the prompt, and what was taken back is not shown as sent`() {
        setUp(entry(w, "working", "api"), caps = queueing, term = """{"w":"$w","l":[],"in":""}""")
        talk("a" to "listo")
        session.hear("queue {\"w\":\"$w\",\"q\":[\"uno\",\"dos\"]}")
        model = session.model.value
        sent.clear()
        compose.onNodeWithContentDescription("En cola: dos. Editar").performClick()
        assertEquals(listOf("s k $w up"), sent)
        session.hear("queue {\"w\":\"$w\",\"q\":[]}")
        model = session.model.value
        compose.onAllNodesWithTag("hist-queued").assertCountEquals(0)
        compose.onAllNodesWithText("uno").assertCountEquals(0)
    }

    @Test
    fun `the queue of another window, or of a conversation sent again whole, is not shown`() {
        setUp(entry(w, "working", "api"), caps = queueing)
        talk("a" to "listo")
        session.hear("queue {\"w\":\"0xabc:9\",\"q\":[\"ajeno\"]}")
        session.hear("queue {\"w\":\"$w\",\"q\":[\"propio\"]}")
        model = session.model.value
        compose.onAllNodesWithTag("hist-queued").assertCountEquals(1)
        talk("a" to "de nuevo")
        compose.onAllNodesWithTag("hist-queued").assertCountEquals(0)
    }

    @Test
    fun `offline a waiting prompt can not be taken back`() {
        setUp(entry(w, "working", "api"), caps = queueing)
        talk("a" to "listo")
        session.hear("queue {\"w\":\"$w\",\"q\":[\"uno\"]}")
        model = session.model.value
        online = false
        compose.waitForIdle()
        sent.clear()
        compose.onNodeWithContentDescription("En cola: uno. Editar").performClick()
        compose.onNodeWithText("EN COLA").assertIsDisplayed()
        assertEquals(emptyList<String>(), sent)
    }

    @Test
    fun `swiping the conversation moves between sessions too`() {
        setUp(entry("0xabc:6", "turn", "first"), entry(w, "turn", "api"), entry("0xabc:8", "turn", "last"), caps = full)
        talk("a" to "listo")
        compose.onNodeWithTag("conversation").performTouchInput { swipeLeft() }
        compose.onNodeWithTag("conversation").performTouchInput { swipeRight() }
        assertEquals(listOf("0xabc:8", "0xabc:6"), picked)
    }

    @Test
    fun `a code block in a reply shows without its fence and language`() {
        setUp(entry(w, "turn", "api"), caps = full)
        talk("a" to "Corré esto:\\n```bash\\nmake test\\n```")
        compose.onNodeWithText("make test").assertIsDisplayed()
        compose.onAllNodesWithText("```", substring = true).assertCountEquals(0)
    }

    @Test
    fun `only the reply is formatted, the person's words and the tool lines stay as typed`() {
        setUp(entry(w, "turn", "api"), caps = full)
        talk("u" to "**a** `x`", "t" to "Read · **notes**.md", "a" to "# Hecho\\n\\n**todo**")
        compose.onNodeWithText("**a** `x`").assertIsDisplayed()
        compose.onNodeWithText("**notes**.md").assertIsDisplayed()
        compose.onNodeWithText("Hecho").assertIsDisplayed()
        compose.onNodeWithText("todo").assertIsDisplayed()
    }

    private fun drag(text: String) {
        compose.onNodeWithText(text, substring = true).performTouchInput { swipeLeft() }
        compose.waitForIdle()
    }

    @Test
    fun `a wide code block scrolls sideways without changing session, also at its edges`() {
        setUp(entry(w, "turn", "api"), entry("0xdef:8", "turn", "web"), caps = full)
        val wide = "inicio " + "x".repeat(200)
        talk("a" to "```\\n$wide\\n```")
        fun code(gesture: androidx.compose.ui.test.TouchInjectionScope.() -> Unit) {
            compose.onNodeWithTag("md-code").performTouchInput(gesture)
            compose.waitForIdle()
        }
        fun left() = compose.onNodeWithText("inicio", substring = true).fetchSemanticsNode().positionInRoot.x
        val before = left()
        code { swipeLeft() }
        assertTrue("it scrolled", left() < before)
        repeat(8) { code { swipeLeft() } }
        repeat(12) { code { swipeRight() } }
        assertEquals(emptyList<String>(), picked)
    }

    @Test
    fun `a drag on reply text or on code that fits changes session`() {
        setUp(entry(w, "turn", "api"), entry("0xdef:8", "turn", "web"), caps = full)
        talk("a" to "un párrafo suficientemente largo para arrastrar\\n\\n```\\nmake test                    .\\n```")
        drag("un párrafo")
        assertEquals(listOf("0xdef:8"), picked)
        drag("make test")
        assertEquals(2, picked.size)
    }

    private val long = "palabra ".repeat(100)

    private fun rootBounds(description: String) = compose.onNodeWithContentDescription(description).fetchSemanticsNode().boundsInRoot

    @Test
    @Config(qualifiers = "w411dp-h915dp")
    fun `mic and send stay on the same spot from one line to twenty`() {
        setUp(entry(w, "working", "api"))
        val buttons = listOf("Dictar", "Enviar")
        compose.onNodeWithTag("composer").performTextInput("ls")
        val one = buttons.map(::rootBounds)
        compose.onNodeWithTag("composer").performTextReplacement(long)
        assertEquals(one, buttons.map(::rootBounds))
        val field = compose.onNodeWithTag("composer").fetchSemanticsNode().boundsInRoot
        val card = compose.onNodeWithTag("composer-card").fetchSemanticsNode().boundsInRoot
        assertTrue("the text ends above the buttons", field.bottom <= one.first().top + 0.5f)
        assertEquals("the text takes the card's width", card.width - 8 * compose.density.density, field.width, 1f)
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp")
    fun `starting a hold under a long text leaves mic and send where they were`() {
        val note = withVoice()
        compose.onNodeWithTag("composer").performTextInput(long)
        val before = listOf("Dictar", "Enviar").map(::rootBounds)
        hold()
        assertTrue(note.state.value is VoiceState.Recording)
        compose.onNodeWithTag("voice-time").assertIsDisplayed()
        assertEquals(before, listOf("Dictar", "Enviar").map(::rootBounds))
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp")
    fun `the field keeps the focus while the card restacks both ways`() {
        setUp(entry(w, "turn", "api"))
        compose.onNodeWithTag("composer").performClick()
        compose.onNodeWithTag("composer").performTextInput("ls")
        compose.onNodeWithTag("composer").assertIsFocused().performTextReplacement(long)
        compose.onNodeWithTag("composer").assertIsFocused().performTextReplacement("ls")
        compose.onNodeWithTag("composer").assertIsFocused()
    }

    private var keyboard by mutableStateOf(true)
    private val prompt = "primera " + "palabra ".repeat(110) + "última"

    /** The session screen in the room a keyboard leaves on a phone, with every secondary row there is. */
    private fun showShort(needs: String = "", tall: Int = 560) {
        session.setOnline(true); session.setVisible(true)
        session.hear("caps $all")
        session.hear("sess {\"s\":[${entry(w, if (needs.isEmpty()) "turn" else "needs", "api", needs)},${entry("0xabc:8", "turn", "web")}]}")
        session.hear("""term {"w":"$w","l":["make","built"],"in":"","foot":["proj main","⏵⏵ bypass permissions on"],"mode":"bypass","model":"Opus 5.5","ctx":29}""")
        model = session.model.value
        compose.setContent {
            androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.size(411.dp, tall.dp)) {
                PcSessionScreen(model, w, session, online, onSelect = {}, onBack = {}, voice = null, keyboard = keyboard)
            }
        }
    }

    private fun secondary() = listOf(
        compose.onAllNodesWithTag("select-mode"), compose.onAllNodesWithTag("select-model"),
        compose.onAllNodesWithContentDescription("Contexto usado: 29 %"), compose.onAllNodesWithText("proj main"),
    )

    private fun type(text: String) {
        compose.onNodeWithTag("composer").performTextReplacement(text)
        compose.waitForIdle()
    }

    private fun height(tag: String) = with(compose.density) { compose.onNodeWithTag(tag).fetchSemanticsNode().size.height.toDp() }

    private fun cursor() = compose.onNodeWithTag("composer").fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.TextSelectionRange].start

    @Test
    @Config(qualifiers = "w411dp-h915dp")
    fun `a long text with the keyboard open hides the secondary rows and keeps the terminal`() {
        showShort()
        type(prompt)
        secondary().forEach { it.assertCountEquals(0) }
        compose.onNodeWithContentDescription("Volver").assertIsDisplayed()
        compose.onNodeWithContentDescription("Escritorio 12: api, web").assertIsDisplayed()
        compose.onNodeWithText("api").assertIsDisplayed()
        assertTrue("terminal ${height("terminal")}", height("terminal") >= 96.dp)
        val card = compose.onNodeWithTag("composer-card").fetchSemanticsNode().boundsInRoot
        assertTrue("the card fits", card.bottom <= with(compose.density) { 560.dp.toPx() })
        assertEquals("the card's full height is in sight", with(compose.density) { height("composer-card").toPx() }, card.height, 1f)
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp")
    fun `a text longer than the card scrolls inside it, first word to last`() {
        showShort()
        type(prompt)
        repeat(4) { compose.onNodeWithTag("composer").performTouchInput { swipeDown() } }
        compose.onNodeWithTag("composer").performTouchInput { click(androidx.compose.ui.geometry.Offset(16f, 20f)) }
        assertTrue("first word in reach, cursor at ${cursor()}", cursor() < "primera".length)
        compose.mainClock.advanceTimeBy(1_000)
        repeat(4) { compose.onNodeWithTag("composer").performTouchInput { swipeUp() } }
        compose.onNodeWithTag("composer").performTouchInput { click(androidx.compose.ui.geometry.Offset(width - 16f, height - 20f)) }
        assertTrue("last word in reach, cursor at ${cursor()}", cursor() > prompt.length - "última".length)
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp")
    fun `the secondary rows come back when the keyboard closes or the text shortens`() {
        showShort()
        type(prompt)
        keyboard = false
        compose.waitForIdle()
        secondary().forEach { it.assertCountEquals(1) }
        assertTrue("terminal ${height("terminal")}", height("terminal") >= 96.dp)
        keyboard = true
        compose.waitForIdle()
        secondary().forEach { it.assertCountEquals(0) }
        type("ls")
        secondary().forEach { it.assertCountEquals(1) }
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp")
    fun `with a question waiting nothing is hidden and the field stops at five lines, the answers in reach`() {
        showShort(ask)
        type(prompt)
        secondary().forEach { it.assertCountEquals(1) }
        val five = with(compose.density) { Type.body.lineHeight.toDp() } * 5 + 24.dp
        assertTrue("field ${height("composer")}, five lines are $five", height("composer") <= five + 1.dp)
        assertTrue("field ${height("composer")} shows more than four lines", height("composer") > five - 20.dp)
        compose.onNodeWithText("Sí, esta vez").performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp")
    fun `with height to spare a long text leaves the first answer on screen`() {
        showShort(ask, tall = 720)
        type(prompt)
        compose.onNodeWithText("Sí, esta vez").assertIsDisplayed()
    }

    private fun send() {
        compose.onNodeWithContentDescription("Enviar").performClick()
        compose.waitForIdle()
    }

    @Test
    fun `with caps edit Enter is not pressed until the computer has the text`() {
        setUp(entry(w, "turn", "api"), caps = edit, term = """{"w":"$w","l":["make"],"in":""}""")
        refusing = true
        compose.onNodeWithTag("composer").performTextInput("ls")
        send()
        assertEquals(emptyList<String>(), sent)
        compose.onNodeWithTag("composer").assertTextContains("ls")
        refusing = false
        send()
        assertEquals(listOf("s e $w 0 ls", "s k $w enter"), sent)
        compose.onAllNodesWithText("ls").assertCountEquals(0)
    }

    @Test
    fun `an edit refused offline is sent once the computer is back, without Enter`() {
        setUp(entry(w, "turn", "api"), caps = edit, term = """{"w":"$w","l":["make"],"in":""}""")
        refusing = true
        compose.onNodeWithTag("composer").performTextInput("ls")
        online = false
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(2_000)
        compose.onNodeWithTag("composer").assertTextContains("ls")
        refusing = false
        online = true
        compose.waitForIdle()
        assertEquals(listOf("s e $w 0 ls"), sent)
    }

    @Test
    fun `without caps edit a refused message stays in the field and presses nothing`() {
        setUp(entry(w, "turn", "api"))
        refusing = true
        compose.onNodeWithTag("composer").performTextInput("ls")
        send()
        compose.onNodeWithTag("composer").assertTextContains("ls")
        assertEquals(emptyList<String>(), sent)
    }

    private val almost = "a".repeat(3990)
    private val tooLong = "Demasiado largo: 4090 / 4000 bytes"

    private fun fieldText() = compose.onNodeWithTag("composer").fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text

    @Test
    fun `over 4000 bytes the card says so, keeps every character and leaves the computer's prompt alone`() {
        setUp(entry(w, "turn", "api"), caps = edit, term = """{"w":"$w","l":["make"],"in":""}""")
        compose.onNodeWithTag("composer").performTextReplacement(almost)
        compose.onAllNodesWithText("Demasiado largo", substring = true).assertCountEquals(0)
        sent.clear()
        compose.onNodeWithTag("composer").performTextReplacement(almost + "b".repeat(100))
        compose.onNodeWithText(tooLong).assertIsDisplayed()
        session.hear("""term {"w":"$w","l":["make"],"in":"lo del PC"}""")
        model = session.model.value
        compose.mainClock.advanceTimeBy(2_000)
        send()
        assertEquals(almost + "b".repeat(100), fieldText())
        assertEquals(emptyList<String>(), sent)
        compose.onNodeWithTag("composer").performTextReplacement(almost + "b".repeat(10))
        assertEquals(listOf("s e $w 0 ${"b".repeat(10)}"), sent)
        compose.onAllNodesWithText("Demasiado largo", substring = true).assertCountEquals(0)
    }

    @Test
    fun `without caps edit Enviar over the limit sends nothing and keeps the field`() {
        setUp(entry(w, "turn", "api"))
        compose.onNodeWithTag("composer").performTextReplacement(almost + "b".repeat(100))
        compose.onNodeWithText(tooLong).assertIsDisplayed()
        send()
        assertEquals(emptyList<String>(), sent)
        assertEquals(almost + "b".repeat(100), fieldText())
    }

    /** The computer's screen for window [key]: what its prompt holds. */
    private fun prompt(typed: String, key: String = w) {
        session.hear("""term {"w":"$key","l":["make"],"in":"$typed"}""")
        model = session.model.value
        compose.waitForIdle()
    }

    /** Two sessions, [open] the one on screen, each with its own draft. */
    private fun setUpTwo(open: () -> String) {
        val drafts = Drafts()
        session.setOnline(true); session.setVisible(true)
        session.hear("caps $edit")
        session.hear("sess {\"s\":[${entry(w, "turn", "api")},${entry(other, "turn", "web")}]}")
        sent.clear()
        model = session.model.value
        compose.setContent { PcSessionScreen(model, open(), session, online, onSelect = {}, onBack = {}, voice = null, draft = drafts.of(open())) }
    }

    private val other = "0xabc:8"

    @Test
    fun `a sent message does not write itself back while the computer catches up`() {
        setUp(entry(w, "turn", "api"), caps = edit, term = """{"w":"$w","l":["make"],"in":""}""")
        compose.onNodeWithTag("composer").performTextInput("ls")
        send()
        prompt("ls")
        assertEquals("", fieldText())
        prompt("")
        compose.onNodeWithTag("composer").performTextInput("pwd")
        send()
        assertEquals(listOf("s e $w 0 ls", "s k $w enter", "s e $w 0 pwd", "s k $w enter"), sent)
    }

    @Test
    fun `a message written fast goes as a few edits, whole, so the computer's short queue never drops one`() {
        setUp(entry(w, "turn", "api"), caps = edit, term = """{"w":"$w","l":["make"],"in":""}""")
        val message = "a message typed quickly"
        message.forEach { compose.onNodeWithTag("composer").performTextInput("$it") }
        send()
        assertEquals(listOf("s e $w 0 a", "s e $w 0 ${message.drop(1)}", "s k $w enter"), sent)
    }

    @Test
    fun `what was written in a burst reaches the computer without Enviar`() {
        setUp(entry(w, "turn", "api"), caps = edit, term = """{"w":"$w","l":["make"],"in":""}""")
        "abc".forEach { compose.onNodeWithTag("composer").performTextInput("$it") }
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertEquals(listOf("s e $w 0 a", "s e $w 0 bc"), sent)
    }

    @Test
    fun `the pace holds after the first batch too`() {
        setUp(entry(w, "turn", "api"), caps = edit, term = """{"w":"$w","l":["make"],"in":""}""")
        compose.mainClock.autoAdvance = false
        fun key(c: Char) { compose.onNodeWithTag("composer").performTextInput("$c"); compose.mainClock.advanceTimeByFrame(); compose.mainClock.advanceTimeByFrame() }
        key('a'); key('b')
        compose.mainClock.advanceTimeBy(520)
        key('c')
        assertEquals("c came right after a batch", listOf("s e $w 0 a", "s e $w 0 b"), sent)
        compose.mainClock.advanceTimeBy(600)
        assertEquals(listOf("s e $w 0 a", "s e $w 0 b", "s e $w 0 c"), sent)
    }

    @Test
    fun `sending to one session and at once to another reaches each, and an unsent text stays with its own`() {
        var open by mutableStateOf(w)
        setUpTwo { open }
        "one".forEach { compose.onNodeWithTag("composer").performTextInput("$it") }
        open = other
        compose.waitForIdle()
        assertEquals("the rest of the text goes to the window it was written for", listOf("s e $w 0 o", "s e $w 0 ne"), sent)
        assertEquals("", fieldText())
        "two".forEach { compose.onNodeWithTag("composer").performTextInput("$it") }
        send()
        open = w
        compose.waitForIdle()
        assertEquals("one", fieldText())
        send()
        assertEquals(listOf("s e $other 0 t", "s e $other 0 wo", "s k $other enter", "s k $w enter"), sent.drop(2))
    }

    @Test
    fun `a message lost with the link comes back to its own field and goes whole the next time`() {
        var open by mutableStateOf(w)
        setUpTwo { open }
        compose.onNodeWithTag("composer").performTextInput("ls")
        send()
        open = other
        compose.waitForIdle()
        dropLink()
        assertEquals("not in the other session", "", fieldText())
        sent.clear()
        open = w
        compose.waitForIdle()
        assertEquals("ls", fieldText())
        send()
        assertEquals(listOf("s e $w 2 ls", "s k $w enter"), sent)
    }

    @Test
    fun `without caps edit a lost message comes back to the field`() {
        setUp(entry(w, "turn", "api"))
        compose.onNodeWithTag("composer").performTextInput("ls")
        send()
        dropLink()
        assertEquals("ls", fieldText())
    }

    @Test
    fun `a suggestion lost before it was accepted is typed whole`() {
        setUp(entry(w, "turn", "api"), caps = edit, term = """{"w":"$w","l":["make"],"in":"run it"}""")
        send()
        dropLink()
        assertEquals("run it", fieldText())
        send()
        assertEquals(listOf("s k $w right", "s k $w enter", "s e $w 6 run it", "s k $w enter"), sent)
    }
}
