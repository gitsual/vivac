package dev.vivac.launcher.ui

import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vivac.launcher.theme.Glyph
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LinkBarTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `S8 the bar is 48 dp, its switches 44 dp with a label, and a toggle reports the new value`() {
        val got = mutableListOf<Boolean>()
        compose.setContent {
            LinkBar(Glyph.WIFI, "Wi‑Fi · 192.168.1.4", listOf(LinkSwitch(Glyph.PC, "Enlace", true) { got += it }, LinkSwitch(Glyph.EYE, "Espejo", false, onChange = { got += it })))
        }
        compose.onNodeWithTag("link-bar").assertHeightIsEqualTo(48.dp)
        compose.onNodeWithText("Wi‑Fi · 192.168.1.4").assertIsDisplayed()
        compose.onNodeWithText("Enlace").assertIsDisplayed()
        compose.onNodeWithTag("link-switch-Enlace").assertHeightIsEqualTo(44.dp).assertIsOn().performClick()
        compose.onNodeWithTag("link-switch-Espejo").assertIsOff().performClick()
        assertEquals(listOf(false, true), got)
    }

    @Test
    fun `a bar with no switches is just the route`() {
        compose.setContent { LinkBar(Glyph.NOWIFI, "Buscando…", emptyList()) }
        compose.onNodeWithText("Buscando…").assertIsDisplayed()
    }

    @Test
    fun `a disabled switch can not be toggled and a description replaces the label for a screen reader`() {
        val got = mutableListOf<Boolean>()
        compose.setContent { LinkBar(Glyph.WIFI, "USB", listOf(LinkSwitch(Glyph.PC, "Enlace", true, enabled = false, description = "Conexión") { got += it })) }
        compose.onNodeWithContentDescription("Conexión").assertIsNotEnabled().performClick()
        assertEquals(emptyList<Boolean>(), got)
    }
}
