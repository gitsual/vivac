package dev.vivac.launcher.pc

import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasText
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PadScreenTest {
    @get:Rule val compose = createComposeRule()
    private val sent = mutableListOf<String>()
    private var left = 0
    private var voiced = 0

    private fun show(state: PcState.Online = PcState.Online(Route.USB, "arch")) {
        compose.setContent { PadScreen(state, { sent += it }, { left++ }) }
    }

    @Test
    fun `it names the computer and how it is reached`() {
        show(PcState.Online(Route.WIFI, "arch"))
        compose.onNodeWithText("arch").assertExists()
        compose.onNodeWithText("Wi‑Fi").assertExists()
        compose.onNodeWithText("Campamento").performClick()
        assertEquals(1, left)
    }

    @Test
    fun `the pad clicks, and the buttons click either side`() {
        show()
        compose.onNodeWithText("USB").assertExists()
        compose.onNodeWithTag("pad").performTouchInput { click(center) }
        compose.onNodeWithText("Clic").performClick()
        compose.onNodeWithText("Clic derecho").performClick()
        compose.waitForIdle()
        assertEquals(listOf("c left", "c left", "c right"), sent)
    }

    @Test
    fun `the keys send their combos, and every control is big enough for a finger`() {
        show()
        for ((label, _) in PadKeys.ALL) {
            compose.onNodeWithTag("keys").performScrollToNode(hasText(label))
            compose.onNodeWithText(label).assertHeightIsAtLeast(48.dp).performClick()
        }
        listOf("Clic", "Clic derecho", "Campamento", "Pantalla del móvil").forEach { compose.onNodeWithText(it).assertHeightIsAtLeast(48.dp) }
        compose.waitForIdle()
        assertEquals(PadKeys.ALL.map { "k ${it.second}" }, sent)
    }

    @Test
    fun `typing is gone, speaking takes its place`() {
        val note = VoiceNote(FakeRecorder(), send = { voiced++ })
        compose.setContent { PadScreen(PcState.Online(Route.USB, "arch"), { sent += it }, { left++ }, voice = VoicePort(note, FakeMic(), {})) }
        compose.onNodeWithTag("type").assertDoesNotExist()
        compose.onNodeWithText("Grabar").performClick()
        compose.onNodeWithText("Enviar").performClick()
        compose.waitForIdle()
        assertEquals(1, voiced)
    }

    @Test
    fun `the phone's screen toggle shows what was asked until the computer follows, or gives up`() {
        var on by mutableStateOf(false)
        val asked = mutableListOf<Boolean>()
        compose.setContent { PadScreen(PcState.Online(Route.USB, "arch"), { sent += it }, { left++ }, screenOn = on, setScreen = { asked += it }) }
        val toggle = compose.onNode(isToggleable())
        toggle.assertIsOff().performClick()
        assertEquals(listOf(true), asked)
        toggle.assertIsOn()
        compose.mainClock.advanceTimeBy(SCREEN_WAIT_MS + 100)
        toggle.assertIsOff() // the computer never followed
        toggle.performClick()
        on = true // it did, this time
        compose.mainClock.advanceTimeBy(SCREEN_WAIT_MS + 100)
        toggle.assertIsOn()
        toggle.performClick()
        assertEquals(listOf(true, true, false), asked)
        toggle.assertIsOff()
    }

    @Test
    fun `the phone's screen and the computer link share one row, side by side`() {
        compose.setContent { PadScreen(PcState.Online(Route.USB, "arch"), { }, { }, setLink = { }) }
        val screen = compose.onNodeWithText("Pantalla del móvil", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val link = compose.onNodeWithText("Conexión con el ordenador", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue("screen $screen, link $link", screen.right <= link.left && screen.top < link.bottom && link.top < screen.bottom)
        compose.onNodeWithText("Actualizar desde el ordenador").assertDoesNotExist()
    }
}
