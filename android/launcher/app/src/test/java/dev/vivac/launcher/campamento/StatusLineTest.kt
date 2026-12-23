package dev.vivac.launcher.campamento

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import dev.vivac.launcher.apps.InstalledApp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class StatusLineTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `it says the hour, the apps with notices, the connections and the battery, and a tap on the notices opens them`() {
        var opened = 0
        val apps = listOf(InstalledApp("Termux", "com.termux", false), InstalledApp("Organic Maps", "app.organicmaps", false))
        compose.setContent { StatusLine("15:48", apps, { opened++ }, PhoneStatus(), 71, charging = true) }
        compose.onNodeWithTag("status:hour").assertTextEquals("15:48")
        compose.onNodeWithContentDescription("Batería al 71 %, cargando").assertIsDisplayed()
        compose.onNodeWithContentDescription("Avisos de Termux y Organic Maps").performClick()
        assertEquals(1, opened)
    }

    @Test
    fun `with no notices there is nothing to tap`() {
        compose.setContent { StatusLine("15:48", emptyList(), {}, PhoneStatus(), 71, charging = false) }
        assertEquals(0, compose.onAllNodesWithContentDescription("Avisos de", substring = true).fetchSemanticsNodes().size)
        compose.onNodeWithContentDescription("Batería al 71 %").assertIsDisplayed()
    }
}
