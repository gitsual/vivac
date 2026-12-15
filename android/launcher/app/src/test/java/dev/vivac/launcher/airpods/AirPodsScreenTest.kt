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
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AirPodsScreenTest {
    @get:Rule val compose = createComposeRule()

    private val calls = mutableListOf<String>()

    private fun show(state: AirPodsState, remembered: Map<Part, Remembered> = emptyMap(), now: Long = 0) = compose.setContent {
        AirPodsScreen(
            state,
            AirPodsActions(mode = { calls += "mode:$it" }, set = { s, v -> calls += "set:$s:$v" }, rename = { calls += "rename:$it" }, retry = { calls += "retry" }, close = { calls += "close" }),
            remembered, now,
        )
    }

    @Test
    fun `a part that is silent now shows its last charge and how long ago, and a speaking one its live charge`() {
        show(
            AirPodsState.Linked(mapOf(Part.RIGHT to Charge(96, charging = false)), ears = listOf(Ear.OUT, Ear.CASE)),
            remembered = mapOf(Part.LEFT to Remembered(Charge(70, charging = true), 0), Part.RIGHT to Remembered(Charge(50, false), 0)),
            now = 12 * 60_000L,
        )
        compose.onNodeWithContentDescription("Izquierdo, 70 %, hace 12 min").assertIsDisplayed()
        compose.onNodeWithContentDescription("Derecho, 96 %").assertIsDisplayed()
        compose.onNodeWithContentDescription("Estuche, sin datos").assertIsDisplayed()
        compose.onNodeWithText("Ahora: fuera · en el estuche").assertIsDisplayed()
    }

    @Test
    fun `only the settings they reported are offered, each changed its own way`() {
        show(AirPodsState.Linked(settings = mapOf(Setting.CONVERSATION to Setting.OFF, Setting.CASE_TONE to Setting.ON, Setting.CHIME to 80, Setting.HOLD_SPEED to 2, Setting.DOUBLE_SPEED to 7)))
        compose.onAllNodesWithText("Volumen personalizado").assertCountEquals(0)
        compose.onNodeWithText("Detección de conversación").performScrollTo().performClick()
        compose.onNodeWithText("Sonidos del estuche").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Menos: Volumen de los tonos").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Más: Volumen de los tonos").performScrollTo().performClick()
        compose.onNodeWithText("La más lenta").performScrollTo().performClick()
        // A speed vivac has no name for shows as its number.
        compose.onNodeWithText("7").performScrollTo().assertIsDisplayed()
        assertEquals(listOf("set:CONVERSATION:1", "set:CASE_TONE:2", "set:CHIME:70", "set:CHIME:90", "set:HOLD_SPEED:0"), calls)
    }

    @Test
    fun `their name and model show, and Cambiar lets you type another`() {
        show(AirPodsState.Linked(name = "AirPods", model = "A3532"))
        compose.onNodeWithText("Modelo A3532").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Cambiar").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Nombre nuevo").performTextReplacement("Cascos")
        compose.onNodeWithText("Guardar").performClick()
        assertEquals(listOf("rename:Cascos"), calls)
        compose.onNodeWithText("Cambiar").assertIsDisplayed()
    }

    @Test
    fun `a pair with a name but no model shows the name alone`() {
        show(AirPodsState.Linked(name = "Cascos", model = null))
        compose.onNodeWithText("Cascos").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithText("Modelo", substring = true).assertCountEquals(0)
    }

    @Test
    fun `while reaching it says so and offers no modes yet`() {
        show(AirPodsState.Reaching)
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
