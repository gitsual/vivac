package dev.vivac.launcher.pc

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HermesScreenTest {
    @get:Rule val compose = createComposeRule()

    private val w = "0xabc:9"
    private val sent = mutableListOf<String>()
    private var backs = 0
    private val session = NativeSession { sent += it }

    private fun show() {
        session.setOnline(true); session.setVisible(true)
        session.hear("""caps {"v":1,"sess":1,"send":1}""")
        session.hear("""sess {"s":[{"w":"$w","a":"0xabc","ws":4,"agent":"hermes","state":"","title":"tele","last":"","dir":""}]}""")
        session.hear("""term {"w":"$w","l":["hermes ready"]}""")
        sent.clear()
        compose.setContent { HermesScreen(session.model.value, w, session, true, voice = null) { backs++ } }
    }

    @Test
    fun `it has one terminal with the pinned text and the structure of the design`() {
        show()
        compose.onAllNodesWithTag("terminal").assertCountEquals(1)
        compose.onNodeWithText("hermes ready", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Hermes").assertIsDisplayed()
        compose.onNodeWithContentDescription("Interrumpir (Esc)").assertIsDisplayed()
    }

    @Test
    fun `the qwen4 strip, the handoff and the answer actions are pending, disabled and silent`() {
        show()
        listOf("qwen4-35b-a3b en la GPU", "Mejor otra cosa", "Pasar a Claude").forEach {
            compose.onNodeWithContentDescription("$it, pendiente").assertIsNotEnabled().performClick()
        }
        assertEquals(emptyList<String>(), sent)
    }

    @Test
    fun `back goes back`() {
        show()
        compose.onNodeWithContentDescription("Volver").performClick()
        assertEquals(1, backs)
    }
}
