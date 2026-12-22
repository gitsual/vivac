package dev.vivac.launcher.pc

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PuestoHostTest {
    @get:Rule val compose = createComposeRule()
    private val model = PuestoModel(listOf(Hop("Móvil", "Wi‑Fi", true)), "Emparejado con arch · también fuera de casa", null)
    private val host = PcHost(listOf(Snap(0, "2026-12-21T23:26:46", false, 6, true)), listOf("off", "reboot", "suspend"))

    @Test
    fun `power and loading ask first, and say what cannot be undone from the phone`() {
        val did = mutableListOf<String>()
        compose.setContent {
            PuestoPage(model, true, {}, false, {}, host = host, onSave = { did += "save" }, onLoad = { did += "load $it" }, onPower = { did += "power $it" })
        }
        compose.onNodeWithText("Guardar sesión ahora").performScrollTo().performClick()
        assertEquals(listOf("save"), did)
        compose.onNodeWithText("21 dic, 23:26 · 6 ventanas · la de siempre").performScrollTo().performClick()
        assertEquals("a tap only asks", listOf("save"), did)
        compose.onNodeWithText("Cargar esta sesión").performScrollTo().performClick()
        assertEquals(listOf("save", "load 0"), did)
        compose.onNodeWithText("Apagar").performScrollTo().performClick()
        compose.onNodeWithText("No podrás volver a encenderlo desde el móvil.", substring = true).performScrollTo().assertIsDisplayed()
        assertEquals(listOf("save", "load 0"), did)
        compose.onNodeWithText("Sí, apagar").performScrollTo().performClick()
        assertEquals(listOf("save", "load 0", "power off"), did)
    }

    @Test
    fun `without the computer's answer the sections are not there`() {
        compose.setContent { PuestoPage(model, true, {}, false, {}) }
        compose.onNodeWithText("Puesto").assertIsDisplayed()
        assertEquals(0, compose.onAllNodes(androidx.compose.ui.test.hasText("Apagar")).fetchSemanticsNodes().size)
    }

    @Test
    fun `the way to the computer lists every hop, with the first thing in the way above it`() {
        val broken = PuestoModel(
            listOf(Hop("Móvil", "Wi‑Fi", true), Hop("Tailscale", "Apagado en el móvil", false), Hop("Ordenador", "Sin respuesta", false)),
            "Sin emparejar", "Activa Tailscale en el móvil",
        )
        compose.setContent { PuestoPage(broken, true, {}, false, {}) }
        compose.onNodeWithText("Activa Tailscale en el móvil").assertIsDisplayed()
        compose.onNodeWithContentDescription("Tailscale: Apagado en el móvil").assertIsDisplayed()
        compose.onNodeWithContentDescription("Ordenador: Sin respuesta").assertIsDisplayed()
    }
}
