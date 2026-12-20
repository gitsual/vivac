package dev.vivac.launcher.ui

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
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
class PageHeaderTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `S7 the action is at least 48 dp, described, and does its thing`() {
        var taps = 0
        compose.setContent { PageHeader("Ordenador", "escritorios 11–20", HeaderAction(Glyph.SWAP, "Ver 1–10", onClick = { taps++ })) }
        compose.onNodeWithText("Ordenador").assertIsDisplayed()
        compose.onNodeWithText("escritorios 11–20").assertIsDisplayed()
        compose.onNodeWithContentDescription("Ver 1–10").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick()
        assertEquals(1, taps)
    }

    @Test
    fun `without an action there is only the title and the cota`() {
        compose.setContent { PageHeader("Ordenador", "escritorios 11–20") }
        compose.onNodeWithText("Ordenador").assertIsDisplayed()
        compose.onAllNodesWithContentDescription("Ver 1–10").assertCountEquals(0)
    }
}
