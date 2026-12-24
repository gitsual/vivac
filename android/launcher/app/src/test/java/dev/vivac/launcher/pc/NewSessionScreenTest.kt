package dev.vivac.launcher.pc

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NewSessionScreenTest {
    @get:Rule val compose = createComposeRule()

    private val sent = mutableListOf<String>()
    private var backs = 0
    private var online by mutableStateOf(true)
    private val session = NativeSession { sent.add(it) }

    private fun show(caps: String = """{"v":1,"sess":1,"send":1,"dirs":1,"launch":["claude","codex"]}""", dirs: String? = """{"d":[{"i":0,"label":"~/m2/a"},{"i":1,"label":"~/m2/b"}]}""") {
        session.setOnline(true); session.setVisible(true)
        session.hear("caps $caps")
        if (dirs != null) session.hear("dirs $dirs")
        sent.clear()
        compose.setContent { val model by session.model.collectAsState(); NewSessionScreen(model, session, online) { backs++ } }
        compose.waitForIdle()
    }

    @Test
    fun `it is titled, and opening it asks the computer for its folders`() {
        show()
        compose.onNodeWithText("Nueva sesión").assertIsDisplayed()
        compose.onNodeWithText("desde la página Ordenador").assertIsDisplayed()
        assertEquals(listOf("n dirs"), sent)
    }

    @Test
    fun `agents the computer can launch are enabled, Hermes is pending, and the folders are listed`() {
        show(caps = """{"v":1,"sess":1,"send":1,"dirs":1,"launch":["claude"]}""")
        compose.onNodeWithText("Claude Code").assertHeightIsAtLeast(48.dp).assertIsEnabled()
        compose.onNodeWithText("Codex").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Hermes, pendiente").assertIsDisplayed()
        compose.onNodeWithText("~/m2/a").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("~/m2/b").assertIsDisplayed()
    }

    @Test
    fun `S15 Codex in the second folder opens exactly one order, and goes back`() {
        show()
        sent.clear()
        compose.onNodeWithText("Codex").performClick()
        compose.onNodeWithText("~/m2/b").performClick()
        compose.onNodeWithText("Abrir Codex en el ordenador").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(listOf("s new codex 1"), sent)
        assertEquals(1, backs)
    }

    @Test
    fun `the first launchable agent and the first folder are chosen at first, and the choice is a block`() {
        show()
        compose.onNodeWithText("Claude Code").assertIsSelected()
        compose.onNodeWithText("~/m2/a").assertIsSelected()
        compose.onNodeWithText("Abrir Claude Code en el ordenador").performClick()
        assertEquals(listOf("n dirs", "s new claude 0"), sent)
    }

    @Test
    fun `a computer with a browser offers it, and it opens with one order and no folder`() {
        show(caps = """{"v":1,"sess":1,"send":1,"dirs":1,"launch":["claude"],"webnew":1}""", dirs = null)
        sent.clear()
        compose.onNodeWithText("Navegador").assertHeightIsAtLeast(48.dp).performClick()
        compose.onAllNodesWithText("Carpeta del PC").assertCountEquals(0)
        compose.onNodeWithText("Abrir el navegador en el ordenador").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(listOf("s new web"), sent)
        assertEquals(1, backs)
    }

    @Test
    fun `a computer that says nothing of a browser does not offer one`() {
        show()
        compose.onAllNodesWithText("Navegador").assertCountEquals(0)
    }

    @Test
    fun `offline the browser does not open`() {
        online = false
        show(caps = """{"v":1,"sess":1,"send":1,"dirs":1,"launch":["claude"],"webnew":1}""")
        sent.clear()
        compose.onNodeWithText("Navegador").performClick()
        compose.onNodeWithText("Abrir el navegador en el ordenador").assertIsNotEnabled()
        assertEquals(emptyList<String>(), sent)
    }

    @Test
    fun `a computer that opens terminals offers one, in a folder like an agent`() {
        show(caps = """{"v":1,"sess":1,"send":1,"dirs":1,"launch":["claude"],"term":1}""")
        compose.onNodeWithText("Terminal").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("~/m2/b").performClick()
        sent.clear()
        compose.onNodeWithText("Abrir Terminal en el ordenador").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(listOf("s new term 1"), sent)
    }

    @Test
    fun `a computer that does not say it opens terminals offers none`() {
        show()
        compose.onAllNodesWithText("Terminal").assertCountEquals(0)
    }

    private val placed = """{"v":1,"sess":1,"send":1,"dirs":1,"launch":["claude","codex"],"webnew":1,"newws":1}"""

    @Test
    fun `the desktop is chosen before opening, and the screen waits until the computer says a window showed up`() {
        show(caps = placed)
        sent.clear()
        compose.onNodeWithText("El que esté a la vista").assertIsSelected()
        compose.onNodeWithContentDescription("Escritorio 20").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("Codex").performClick()
        compose.onNodeWithContentDescription("Escritorio 7").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("Abrir Codex en el ordenador").performScrollTo().performClick()
        assertEquals(listOf("s new codex 0 7"), sent)
        compose.onNodeWithText("Abriendo en el escritorio 7…").assertIsNotEnabled()
        assertEquals(0, backs)
        session.hear("""new {"agent":"codex","ok":1,"ws":7}""")
        compose.waitForIdle()
        assertEquals(1, backs)
    }

    private fun textColor(text: String): androidx.compose.ui.graphics.Color {
        val out = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult].action!!(out)
        return out.single().layoutInput.style.color
    }

    @Test
    fun `a desktop with windows or sessions is told apart from a free one, and is still there to choose`() {
        show(caps = placed)
        session.hear("""snap {"set":11,"shown":11,"focus":"","ws":[{"id":11,"windows":[]},{"id":12,"windows":[{"a":"0x1","c":"mpv","t":"x"}]}]}""")
        session.hear("""rest {"ws":[{"id":3,"windows":[{"a":"0x2","c":"mpv","t":"y"}]},{"id":4,"windows":[]}]}""")
        session.hear("""sess {"s":[{"w":"0xabc:7","a":"0xabc","ws":5,"agent":"codex","state":"","title":"t","last":"","dir":""}]}""")
        compose.waitForIdle()
        for (n in listOf(3, 5, 12)) compose.onNodeWithContentDescription("Escritorio $n, ocupado").performScrollTo().assertHeightIsAtLeast(48.dp)
        for (n in listOf(4, 11, 20)) compose.onNodeWithContentDescription("Escritorio $n").assertExists()
        assertEquals(dev.vivac.launcher.theme.Ink.text, textColor("3 •"))
        assertEquals(dev.vivac.launcher.theme.Ink.textMuted, textColor("4"))
        sent.clear()
        compose.onNodeWithContentDescription("Escritorio 3, ocupado").performClick()
        assertEquals("the chosen one is the papel block, busy or not", dev.vivac.launcher.theme.Brand.noche900, textColor("3 •"))
        compose.onNodeWithText("Abrir Claude Code en el ordenador").performScrollTo().performClick()
        assertEquals(listOf("s new claude 0 3"), sent)
    }

    @Test
    fun `a launch that shows no window says so and can be tried again, without leaving`() {
        show(caps = placed)
        sent.clear()
        compose.onNodeWithText("Navegador").performClick()
        compose.onNodeWithText("Abrir el navegador en el ordenador").performScrollTo().performClick()
        assertEquals(listOf("s new web"), sent)
        compose.onNodeWithText("Abriendo…").assertIsNotEnabled()
        session.hear("""new {"agent":"web","ok":0}""")
        compose.waitForIdle()
        compose.onNodeWithText("No se abrió ninguna ventana en el ordenador").assertIsDisplayed()
        compose.onNodeWithText("Abrir el navegador en el ordenador").assertIsEnabled()
        assertEquals(0, backs)
    }

    @Test
    fun `a computer that does not place windows offers no desktops`() {
        show()
        compose.onAllNodesWithText("El que esté a la vista").assertCountEquals(0)
    }

    @Test
    fun `S15 choosing Hermes says pending and the button does nothing`() {
        show()
        sent.clear()
        compose.onNodeWithText("Hermes").performClick()
        compose.onNodeWithContentDescription("Abrir Hermes en el ordenador, pendiente").assertIsNotEnabled().performClick()
        assertEquals(emptyList<String>(), sent)
        assertEquals(0, backs)
    }

    @Test
    fun `S16 without launch in caps, or without folders, or offline, the button is disabled`() {
        show(caps = """{"v":1,"sess":1}""")
        compose.onNodeWithText("Abrir Claude Code en el ordenador").assertIsNotEnabled().performClick()
        assertEquals(emptyList<String>(), sent)
    }

    @Test
    fun `no folders yet leaves the button disabled and says so`() {
        show(dirs = null)
        compose.onNodeWithText("Esperando las carpetas del ordenador…").assertIsDisplayed()
        compose.onNodeWithText("Abrir Claude Code en el ordenador").assertIsNotEnabled()
    }

    @Test
    fun `offline the button is disabled`() {
        online = false
        show()
        compose.onNodeWithText("Abrir Claude Code en el ordenador").assertIsNotEnabled()
    }

    @Test
    fun `the phone mode and the GPU row are pending and send nothing`() {
        show()
        sent.clear()
        compose.onNodeWithContentDescription("En el móvil, pendiente").assertIsNotEnabled().performClick()
        compose.onNodeWithContentDescription("Hermes + qwen4-35b-a3b, pendiente").assertIsNotEnabled().performClick()
        compose.onNodeWithContentDescription("GPU del ordenador, pendiente").assertIsNotEnabled()
        compose.onAllNodesWithText("Pendiente").assertCountEquals(4)
        assertEquals(emptyList<String>(), sent)
    }

    @Test
    fun `where it runs comes first, with the computer chosen, then what runs and the computer's folder`() {
        show()
        compose.onNodeWithText("En el ordenador").assertIsSelected()
        val top = { text: String -> compose.onNodeWithText(text).fetchSemanticsNode().boundsInRoot.top }
        val order = listOf("Dónde se procesa", "En el ordenador", "Con qué", "Claude Code", "Carpeta del PC", "~/m2/a")
        assertEquals(order, order.sortedBy(top))
    }

    @Test
    fun `back goes back`() {
        show()
        compose.onNodeWithContentDescription("Volver").performClick()
        assertEquals(1, backs)
    }
}
