package dev.vivac.launcher.pc

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMultiModalInput
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The messages a client sent after its handshake: update requests (3), keys (4) and pointer events (5). */
sealed interface Said {
    data class Pointer(val mask: Int, val x: Int, val y: Int) : Said
    data class Key(val down: Boolean, val keysym: Int) : Said
    data object Request : Said
}

fun parseSaid(b: ByteArray): List<Said> {
    val out = mutableListOf<Said>()
    var i = 0
    fun u(k: Int) = b[k].toInt() and 0xFF
    while (i < b.size) when (u(i)) {
        3 -> { out += Said.Request; i += 10 }
        4 -> { out += Said.Key(u(i + 1) == 1, (u(i + 4) shl 24) or (u(i + 5) shl 16) or (u(i + 6) shl 8) or u(i + 7)); i += 8 }
        5 -> { out += Said.Pointer(u(i + 1), (u(i + 2) shl 8) or u(i + 3), (u(i + 4) shl 8) or u(i + 5)); i += 6 }
        else -> error("unknown message ${u(i)} at $i")
    }
    return out
}

@RunWith(AndroidJUnit4::class)
class ScreenPageTest {
    @get:Rule val compose = createComposeRule()
    private val scope = CoroutineScope(Dispatchers.Default)
    private val conn = FakeRfbConn()
    private val session = ScreenSession({ conn }, Dispatchers.Default, Backoff(unitMs = 2))

    // The reader blocks in the fake socket, deaf to cancellation: hang up so its thread is given back.
    @After fun stop() { scope.cancel(); conn.server.hangUp() }

    private fun pointers() = parseSaid(conn.afterHandshake()).filterIsInstance<Said.Pointer>()
    private fun keys() = parseSaid(conn.afterHandshake()).filterIsInstance<Said.Key>()

    private fun online() {
        conn.server.feed(Wire.hello38(40, 20, "arch"))
        scope.launch { session.run() }
        session.visible = true
        compose.waitUntil(3000) { session.state.value is ScreenState.Online }
        val before = session.frames.value
        conn.server.feed(Wire.update(Wire.rawRect(0, 0, 1, 1, 0xFF0000)))
        compose.waitUntil(3000) { session.frames.value > before }
        compose.waitForIdle()
    }

    @Test
    fun `offline it says it is waiting for the computer`() {
        compose.setContent { ScreenPage(session) }
        compose.onNodeWithText("Esperando la pantalla del ordenador").assertExists()
    }

    @Test
    fun `a tap clicks the computer, a long press right-clicks, a drag holds the button`() {
        compose.setContent { ScreenPage(session) }
        online()
        compose.onNodeWithTag("screen").performTouchInput { click(center) }
        compose.waitUntil(3000) { pointers().map { it.mask } == listOf(1, 0) }
        assertTrue(pointers().first().let { it.x in 15..25 && it.y in 5..15 })
        compose.onNodeWithTag("screen").performTouchInput { longClick(center) }
        compose.waitUntil(3000) { pointers().map { it.mask }.takeLast(2) == listOf(4, 0) }
        compose.onNodeWithTag("screen").performTouchInput { swipe(center, center + Offset(200f, 0f), 300) }
        compose.waitUntil(3000) { pointers().last().mask == 0 && pointers().count { it.mask == 1 } > 3 }
    }

    @Test
    fun `holding a finger still right-clicks while it is still down, and the lift adds nothing`() {
        compose.setContent { ScreenPage(session) }
        online()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("screen").performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(300)
        Thread.sleep(200)
        assertEquals("not yet", emptyList<Int>(), pointers().map { it.mask })
        compose.mainClock.advanceTimeBy(300)
        compose.waitUntil(3000) { pointers().map { it.mask } == listOf(4, 0) }
        compose.onNodeWithTag("screen").performTouchInput { up() }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        Thread.sleep(200)
        assertEquals(listOf(4, 0), pointers().map { it.mask })
    }

    @Test
    fun `the edges are left to the pager`() {
        compose.setContent { ScreenPage(session) }
        online()
        compose.onNodeWithTag("screen").performTouchInput { click(Offset(2f, centerY)); click(Offset(width - 2f, centerY)) }
        compose.onNodeWithTag("screen").performTouchInput { click(center) }
        compose.waitUntil(3000) { pointers().size >= 2 }
        assertTrue("only the centre tap reached the computer: ${pointers()}", pointers().size == 2 && pointers().all { it.x in 15..25 })
    }

    @Test
    fun `two fingers scroll the computer`() {
        compose.setContent { ScreenPage(session) }
        online()
        compose.onNodeWithTag("screen").performMultiModalInput {
            touch {
                down(0, Offset(centerX - 100f, centerY + 200f))
                down(1, Offset(centerX + 100f, centerY + 200f))
                repeat(10) { step ->
                    moveTo(0, Offset(centerX - 100f, centerY + 200f - 40f * (step + 1)))
                    moveTo(1, Offset(centerX + 100f, centerY + 200f - 40f * (step + 1)))
                }
                up(0)
                up(1)
            }
        }
        compose.waitUntil(3000) { pointers().any { it.mask == ScreenTouch.WHEEL_DOWN } }
        assertTrue(pointers().none { it.mask == ScreenTouch.LEFT })
    }

    @Test
    fun `the controls send the keys a phone lacks and a voice note, all big enough for a finger`() {
        var voiced = 0
        val note = VoiceNote(FakeRecorder(), send = { voiced++ })
        compose.setContent { ScreenPage(session, voice = VoicePort(note, FakeMic(), {})) }
        online()
        compose.onNodeWithTag("screen-line").assertDoesNotExist()
        compose.onNodeWithContentDescription("Voz y teclas").assertHeightIsAtLeast(48.dp).performClick()
        listOf("Intro" to Keysyms.RETURN, "Borrar" to Keysyms.BACKSPACE, "Esc" to Keysyms.ESCAPE, "Tab" to Keysyms.TAB).forEach { (label, sym) ->
            compose.onNodeWithText(label).assertHeightIsAtLeast(48.dp).performClick()
            compose.waitUntil(3000) { keys().takeLast(2) == listOf(Said.Key(true, sym), Said.Key(false, sym)) }
        }
        compose.onNodeWithText("Grabar").performClick()
        compose.onNodeWithText("Enviar").performClick()
        compose.waitForIdle()
        assertTrue(voiced == 1)
        compose.onNodeWithContentDescription("Voz y teclas").performClick()
        compose.onNodeWithText("Intro").assertDoesNotExist()
    }

    @Test
    fun `it says how the screen is reached, and the toggle turns the phone's screen off`() {
        val asked = mutableListOf<Boolean>()
        compose.setContent { ScreenPage(session, setScreen = { asked += it }) }
        online()
        compose.onNodeWithText("USB").assertExists()
        compose.onNodeWithContentDescription("Pantalla del móvil").assertIsOn().assertHeightIsAtLeast(40.dp).performClick()
        assertTrue(asked == listOf(false))
    }

    @Test
    fun `one thin top bar with the route on the left, then Pantalla and Ordenador as short switches with full descriptions`() {
        val screen = mutableListOf<Boolean>()
        val link = mutableListOf<Boolean>()
        compose.setContent { ScreenPage(session, setScreen = { screen += it }, setLink = { link += it }) }
        online()
        compose.onNodeWithTag("pc:switches").assertHeightIsEqualTo(40.dp)
        compose.onAllNodesWithText("USB").assertCountEquals(1)
        val bar = compose.onNodeWithTag("pc:switches").fetchSemanticsNode().boundsInRoot
        val chip = compose.onNodeWithText("USB").fetchSemanticsNode().boundsInRoot
        val first = compose.onNodeWithText("Pantalla").fetchSemanticsNode().boundsInRoot
        val second = compose.onNodeWithText("Ordenador").fetchSemanticsNode().boundsInRoot
        assertTrue("the chip sits inside the bar: $chip in $bar", chip.top >= bar.top && chip.bottom <= bar.bottom)
        assertTrue("route, Pantalla, Ordenador from left to right", chip.right <= first.left && first.right <= second.left)
        compose.onNodeWithContentDescription("Pantalla del móvil").assertIsOn().performClick()
        compose.onNodeWithContentDescription("Conexión con el ordenador").assertIsOn().performClick()
        assertEquals(listOf(false), screen)
        assertEquals(listOf(false), link)
        compose.onAllNodes(isToggleable()).assertCountEquals(2)
    }
}
