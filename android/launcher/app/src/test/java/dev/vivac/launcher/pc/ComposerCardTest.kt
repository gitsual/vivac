package dev.vivac.launcher.pc

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vivac.launcher.theme.Type
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The card of the message field: one row while the text takes one line, field above the buttons from two. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h915dp")
class ComposerCardTest {
    @get:Rule val compose = createComposeRule()

    private var text by mutableStateOf("hola")
    private var strip by mutableStateOf(false)

    private fun show() = compose.setContent {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomStart) {
            ComposerCard(
                text,
                Type.body,
                Modifier.testTag("card"),
                attach = { Button("stop") },
                field = { m ->
                    BasicTextField(text, { text = it }, m.heightIn(min = 48.dp).testTag("field"), textStyle = Type.body,
                        decorationBox = { inner -> Box(Modifier.heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 12.dp), contentAlignment = Alignment.CenterStart) { inner() } })
                },
                strip = if (strip) ({ Box(Modifier.testTag("strip").heightIn(min = 48.dp)) }) else null,
                mic = { Button("mic") },
                send = { Button("send") },
            )
        }
    }

    @androidx.compose.runtime.Composable
    private fun Button(tag: String) = Box(Modifier.size(48.dp).testTag(tag))

    private fun bounds(tag: String): Rect = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    private fun px(dp: Int) = with(compose.density) { dp.dp.toPx() }

    private fun lines(n: Int) = (1..n).joinToString("\n") { "línea $it" }

    @Test
    fun `with one line stop, field, mic and send share a row`() {
        show()
        val field = bounds("field")
        listOf("stop", "mic", "send").forEach { assertEquals(it, field.center.y, bounds(it).center.y, 1f) }
        assertTrue(bounds("stop").right <= field.left)
        assertTrue(field.right <= bounds("mic").left)
        assertTrue(bounds("mic").right <= bounds("send").left)
        assertEquals(px(56), bounds("card").height, 1f)
    }

    @Test
    fun `from two lines the field spans the card above the buttons, with the same space around it at any length`() {
        show()
        val extra = listOf(2, 5, 20).map { n ->
            text = lines(n)
            compose.waitForIdle()
            val card = bounds("card")
            val field = bounds("field")
            assertEquals("$n lines, left", card.left + px(4), field.left, 1f)
            assertEquals("$n lines, right", card.right - px(4), field.right, 1f)
            listOf("stop", "mic", "send").forEach { assertTrue("$n lines, $it below the field", field.bottom <= bounds(it).top + 0.5f) }
            card.height - field.height
        }
        assertEquals(extra[0], extra[1], 0.5f)
        assertEquals(extra[0], extra[2], 0.5f)
        assertEquals(px(56), extra[0], 1f)
    }

    @Test
    fun `the buttons keep their place when the card restacks`() {
        show()
        val before = listOf("stop", "mic", "send").map(::bounds)
        text = lines(20)
        compose.waitForIdle()
        assertEquals(before, listOf("stop", "mic", "send").map(::bounds))
    }

    @Test
    fun `text that wraps only beside the buttons already stacks`() {
        // Too long for the narrow field, short enough for one line across the card.
        text = "una frase que no cabe junto a los botones"
        show()
        assertTrue(bounds("field").bottom <= bounds("mic").top + 0.5f)
    }

    @Test
    fun `a very long line stacks without being measured`() {
        text = "x".repeat(81)
        show()
        assertTrue(bounds("field").bottom <= bounds("mic").top + 0.5f)
    }

    @Test
    fun `a strip takes the room between stop and mic in the button row`() {
        strip = true
        text = lines(3)
        show()
        val row = bounds("strip")
        assertEquals(bounds("mic").center.y, row.center.y, 1f)
        assertEquals(bounds("stop").right + px(6), row.left, 1f)
        assertEquals(bounds("mic").left - px(6), row.right, 1f)
    }

    @Test
    fun `long means more than six lines with the keyboard open and nothing asked`() {
        assertTrue(isLong(7, keyboard = true, asking = false))
        assertEquals(false, isLong(6, keyboard = true, asking = false))
        assertEquals(false, isLong(20, keyboard = false, asking = false))
        assertEquals(false, isLong(20, keyboard = true, asking = true))
    }
}
