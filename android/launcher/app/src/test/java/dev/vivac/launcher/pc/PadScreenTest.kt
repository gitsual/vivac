package dev.vivac.launcher.pc

import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasText
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PadScreenTest {
    @get:Rule val compose = createComposeRule()
    private val sent = mutableListOf<String>()
    private var left = 0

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
    fun `text is typed on the computer, and the keys send their combos`() {
        show()
        compose.onNodeWithTag("type").performTextInput("hola ñ")
        compose.onNodeWithText("Enviar").performClick()
        compose.onNodeWithTag("type").performTextInput("otra")
        compose.onNodeWithTag("type").performImeAction()
        compose.onNodeWithText("Enviar").performClick() // empty: nothing
        for ((label, _) in PadKeys.ALL) {
            compose.onNodeWithTag("keys").performScrollToNode(hasText(label))
            compose.onNodeWithText(label).performClick()
        }
        compose.waitForIdle()
        assertEquals(listOf("t hola ñ", "t otra") + PadKeys.ALL.map { "k ${it.second}" }, sent)
    }
}
