package dev.vivac.launcher.pc

import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import org.junit.Assert.assertTrue
import org.robolectric.annotation.Config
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
    private val session = NativeSession { sent.add(it) }

    private fun show(tall: Int? = null) {
        session.setOnline(true); session.setVisible(true)
        session.hear("""caps {"v":1,"sess":1,"send":1}""")
        session.hear("""sess {"s":[{"w":"$w","a":"0xabc","ws":4,"agent":"hermes","state":"","title":"tele","last":"","dir":""}]}""")
        session.hear("""term {"w":"$w","l":["hermes ready"]}""")
        sent.clear()
        compose.setContent {
            androidx.compose.foundation.layout.Box(tall?.let { Modifier.size(411.dp, it.dp) } ?: Modifier) {
                HermesScreen(session.model.value, w, session, true, voice = null) { backs++ }
            }
        }
    }

    @Test
    fun `it has one terminal with the pinned text and the structure of the design`() {
        show()
        compose.onAllNodesWithTag("terminal").assertCountEquals(1)
        compose.onNodeWithText("hermes ready", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Hermes").assertIsDisplayed()
        compose.onNodeWithContentDescription("Detener (Esc)").assertIsDisplayed()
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

    private fun bounds(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    @Test
    @Config(qualifiers = "w411dp-h915dp")
    fun `the card leaves no empty space beside a long text`() {
        show()
        val extra = listOf(2, 5, 20).map { n ->
            // Each word is nearly the card's width, so it takes its own line.
            compose.onNodeWithTag("composer").performTextReplacement(List(n) { "m".repeat(24) }.joinToString(" "))
            val card = bounds("composer-card")
            val field = bounds("composer")
            assertEquals("$n lines", card.width - 8 * compose.density.density, field.width, 1f)
            assertTrue("$n lines", field.bottom <= compose.onNodeWithContentDescription("Enviar").fetchSemanticsNode().boundsInRoot.top + 0.5f)
            card.height - field.height
        }
        assertEquals(extra[0], extra[1], 0.5f)
        assertEquals(extra[0], extra[2], 0.5f)
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp")
    fun `the field keeps the focus while the card restacks both ways`() {
        show()
        compose.onNodeWithTag("composer").performClick()
        compose.onNodeWithTag("composer").performTextInput("ls")
        val one = bounds("composer-card").height
        compose.onNodeWithTag("composer").performTextReplacement("palabra ".repeat(20))
        assertTrue(bounds("composer-card").height > one)
        compose.onNodeWithTag("composer").assertIsFocused().performTextReplacement("ls")
        compose.onNodeWithTag("composer").assertIsFocused()
        assertEquals(one, bounds("composer-card").height, 0.5f)
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp")
    fun `a long text with the keyboard open keeps the terminal and scrolls inside a card that fits`() {
        show(tall = 560)
        val prompt = "primera " + "palabra ".repeat(110) + "última"
        compose.onNodeWithTag("composer").performTextReplacement(prompt)
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Volver").assertIsDisplayed()
        compose.onNodeWithText("Hermes").assertIsDisplayed()
        val terminal = compose.onNodeWithTag("terminal").fetchSemanticsNode().size.height
        assertTrue("terminal $terminal", terminal >= 96 * compose.density.density)
        val card = compose.onNodeWithTag("composer-card").fetchSemanticsNode()
        assertTrue("the card fits", card.boundsInRoot.bottom <= 560 * compose.density.density)
        assertEquals("the whole card is in sight", card.size.height.toFloat(), card.boundsInRoot.height, 1f)
        fun cursor() = compose.onNodeWithTag("composer").fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange].start
        repeat(8) { compose.onNodeWithTag("composer").performTouchInput { swipeDown() } }
        compose.onNodeWithTag("composer").performTouchInput { click(Offset(16f, 20f)) }
        assertTrue("first word in reach, cursor at ${cursor()}", cursor() < "primera".length)
        compose.mainClock.advanceTimeBy(1_000)
        repeat(8) { compose.onNodeWithTag("composer").performTouchInput { swipeUp() } }
        compose.onNodeWithTag("composer").performTouchInput { click(Offset(width - 16f, height - 20f)) }
        assertTrue("last word in reach, cursor at ${cursor()}", cursor() > prompt.length - "última".length)
    }
}
