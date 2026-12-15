package dev.vivac.launcher.avisos

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AvisosDimTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `a switch that cannot be used now says so, and a tap still reaches vivac to explain`() {
        val airPods = Quick.Of(Control.AIRPODS)
        val ran = mutableListOf<Quick>()
        compose.setContent {
            AvisosScreen(
                avisos = emptyList(), apps = emptyList(), now = 0, quick = listOf(Quick.Of(Control.WIFI), airPods),
                isOn = { false }, editing = false, act = AvisosActions(run = { ran += it }), isDim = { it == airPods },
            )
        }
        compose.onNodeWithContentDescription("Wi-Fi").assertIsDisplayed()
        compose.onNodeWithContentDescription("AirPods, no disponible").performClick()
        assertEquals(listOf<Quick>(airPods), ran)
    }
}
