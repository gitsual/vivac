package dev.vivac.launcher.airpods

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AirPodsScreenTest {
    @get:Rule val compose = createComposeRule()

    private val calls = mutableListOf<String>()

    private fun show(state: AirPodsState) = compose.setContent {
        AirPodsScreen(state, onMode = { calls += "mode:$it" }, onRetry = { calls += "retry" }, onClose = { calls += "close" })
    }

    @Test
    fun `while reaching it says so and offers no modes yet`() {
        show(AirPodsState.Reaching)
        compose.onNodeWithText("AirPods").assertIsDisplayed()
        compose.onNodeWithText("Conectando…").assertIsDisplayed()
        compose.onAllNodesWithText("Transparencia").assertCountEquals(0)
    }

    @Test
    fun `linked, each part shows its charge, a part that is away shows a dash, and a charging one says so`() {
        show(AirPodsState.Linked(mapOf(Part.LEFT to Charge(82, charging = false), Part.RIGHT to Charge(12, charging = true))))
        compose.onNodeWithContentDescription("Izquierdo, 82 %").assertIsDisplayed()
        compose.onNodeWithContentDescription("Derecho, 12 %, cargando").assertIsDisplayed()
        compose.onNodeWithContentDescription("Estuche, sin datos").assertIsDisplayed()
    }

    @Test
    fun `the mode they are in is the chosen one, and tapping another asks for it`() {
        show(AirPodsState.Linked(mode = ListeningMode.TRANSPARENCY))
        compose.onNodeWithText("Transparencia").assertIsSelected()
        compose.onNodeWithText("Adaptativo").assertIsNotSelected()
        compose.onNodeWithText("Cancelación de ruido").performClick()
        compose.onNodeWithText("Desactivado").performClick()
        assertEquals(listOf("mode:NOISE", "mode:OFF"), calls)
    }

    @Test
    fun `when the channel failed it says why and offers to try again`() {
        show(AirPodsState.Lost("Los AirPods no contestan."))
        compose.onNodeWithText("Los AirPods no contestan.").assertIsDisplayed()
        compose.onNodeWithText("Reintentar").performClick()
        assertEquals(listOf("retry"), calls)
    }

    @Test
    fun `at rest it offers to connect, and Cerrar leaves`() {
        show(AirPodsState.Resting)
        compose.onNodeWithText("Conectar").performClick()
        compose.onNodeWithText("Cerrar").performClick()
        assertEquals(listOf("retry", "close"), calls)
    }
}
