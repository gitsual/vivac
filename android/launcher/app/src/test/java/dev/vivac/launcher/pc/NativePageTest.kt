package dev.vivac.launcher.pc

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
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
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativePageTest {
    @get:Rule val compose = createComposeRule()
    private val calls = mutableListOf<String>()
    private var jpeg: ByteArray? = null
    private var live by mutableStateOf(snap())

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
            picture = { calls += "picture $it"; jpeg },
        )
    }

    private fun pngBytes(): ByteArray {
        val bmp = android.graphics.Bitmap.createBitmap(8, 8, android.graphics.Bitmap.Config.ARGB_8888)
        return java.io.ByteArrayOutputStream().also { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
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
    fun `the header focuses the window, the cross closes it`() {
        show()
        compose.onNodeWithContentDescription("Ir a claude").performClick()
        compose.onNodeWithContentDescription("Cerrar shell").performClick()
        assertEquals(listOf("focus 0xa1", "close 0xb2"), calls)
    }

    @Test
    fun `a tap on the body asks for one picture, shows it, and a window on a hidden desktop is focused first`() {
        jpeg = pngBytes()
        show()
        compose.onNodeWithTag("native:body:0xa1").performClick()
        compose.waitUntil(3000) { calls.contains("picture 0xa1") }
        compose.onNodeWithContentDescription("Ventana claude").assertExists()
        assertEquals("on the shown desktop no focus is needed", listOf("picture 0xa1"), calls)
        calls.clear()
        compose.onNodeWithContentDescription("Escritorio 13").performClick()
        compose.onNodeWithTag("native:body:0xc3").performClick()
        compose.waitUntil(3000) { calls.contains("picture 0xc3") }
        assertEquals(listOf("focus 0xc3", "picture 0xc3"), calls)
    }

    @Test
    fun `no picture says so and does not crash`() {
        jpeg = null
        show()
        compose.onNodeWithTag("native:body:0xa1").performClick()
        compose.onNodeWithText("Sin imagen").assertIsDisplayed()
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
        compose.setContent { NativePage(snap(), onSwap = { calls += "swap" }, onFocus = {}, onClose = {}, onMove = { _, _ -> }, picture = { null }) }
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
}
