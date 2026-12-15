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

    private fun show(state: AirPodsState, remembered: Map<Part, Remembered> = emptyMap(), now: Long = 0, find: Finding = Finding()) = compose.setContent {
        AirPodsScreen(
            state,
            AirPodsActions(
                mode = { calls += "mode:$it" }, set = { s, v -> calls += "set:$s:$v" }, rename = { calls += "rename:$it" }, retry = { calls += "retry" }, close = { calls += "close" },
                seek = { calls += "seek" }, stopSeeking = { calls += "stop" }, showPlace = { calls += "place" }, ring = { calls += "ring" }, quiet = { calls += "quiet" },
            ),
            remembered, now, find,
        )
    }

    @Test
    fun `Hacer sonar starts the call and says what can sound, and while it sounds the button stops it`() {
        show(AirPodsState.Linked(), find = Finding(offered = true))
        compose.onNodeWithText("Hacer sonar").performScrollTo().performClick()
        compose.onNodeWithText("El estuche no puede sonar desde vivac.", substring = true).performScrollTo().assertIsDisplayed()
        assertEquals(listOf("ring"), calls)
    }

    @Test
    fun `while the call sounds, the button stops it, in the search too`() {
        show(AirPodsState.Linked(), find = Finding(offered = true, search = Search(), ringing = true))
        compose.onAllNodesWithText("Hacer sonar").assertCountEquals(0)
        compose.onNodeWithText("Parar el sonido").performScrollTo().performClick()
        assertEquals(listOf("quiet"), calls)
    }

    @Test
    fun `on a phone that cannot listen to the air, finding is not offered`() {
        show(AirPodsState.Lost("Los AirPods no contestan."))
        compose.onAllNodesWithText("ENCONTRAR").assertCountEquals(0)
        compose.onAllNodesWithText("Buscar por señal").assertCountEquals(0)
    }

    @Test
    fun `finding is offered whether or not they answer, and with no last place yet it says so`() {
        show(AirPodsState.Lost("Los AirPods no contestan."), find = Finding(offered = true))
        compose.onNodeWithText("ENCONTRAR").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Aún no hay un último sitio guardado.").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithText("Mapa").assertCountEquals(0)
        compose.onNodeWithText("Buscar por señal").performScrollTo().performClick()
        assertEquals(listOf("seek"), calls)
    }

    @Test
    fun `the last place says how long ago and how exact it is, and Mapa opens it`() {
        show(AirPodsState.Linked(), now = 3 * 3_600_000L, find = Finding(offered = true, place = Place(39.86, -4.02, radius = 12, at = 3_600_000L)))
        compose.onNodeWithText("Último sitio").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("hace 2 h · a menos de 12 m").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Mapa").performScrollTo().performClick()
        assertEquals(listOf("place"), calls)
    }

    @Test
    fun `while searching, the screen is the reading alone, with how near, which way it is going and how strong`() {
        var trail = Trail()
        listOf(-80, -76, -72, -66, -60, -54, -50, -48, -47, -46).forEachIndexed { i, rssi -> trail = trail.heard(rssi, at = i * 400L) }
        show(AirPodsState.Linked(mode = ListeningMode.NOISE), now = 4_000, find = Finding(offered = true, search = Search(mapOf("AA" to trail))))
        compose.onNodeWithContentDescription("${trail.near!!.title}. Te acercas.").assertIsDisplayed()
        compose.onNodeWithText("Te acercas · ${Math.round(trail.level!!)} dBm").assertIsDisplayed()
        compose.onAllNodesWithText("Transparencia").assertCountEquals(0)
        compose.onAllNodesWithText("Buscar por señal").assertCountEquals(0)
        compose.onNodeWithText("Dejar de buscar").performClick()
        assertEquals(listOf("stop"), calls)
    }

    @Test
    fun `while searching with nothing heard, it says there is no signal and what to do`() {
        show(AirPodsState.Lost("Los AirPods no contestan."), now = 60_000, find = Finding(offered = true, search = Search(mapOf("AA" to Trail().heard(-60, at = 0)))))
        compose.onNodeWithContentDescription("Sin señal.").assertIsDisplayed()
        compose.onNodeWithText("Muévete despacio por donde puedan estar.", substring = true).assertIsDisplayed()
        compose.onAllNodesWithText("Los AirPods no contestan.").assertCountEquals(0)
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
