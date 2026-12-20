package dev.vivac.launcher.ui

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SessionRowTest {
    @get:Rule val compose = createComposeRule()

    private var clicks = 0

    @Test
    fun `S4 working with nothing to quote shows the word and no second line`() {
        compose.setContent { SessionRow("claude", "api", AgentState.WORKING, "", { clicks++ }) }
        compose.onNodeWithText("Trabajando").assertIsDisplayed()
        compose.onAllNodesWithTag("row-last", useUnmergedTree = true).assertCountEquals(0)
        compose.onNodeWithTag("session-row").assertHeightIsAtLeast(80.dp).assertHasClickAction()
    }

    @Test
    fun `the last line shows when there is one and the whole row is the button`() {
        compose.setContent { SessionRow("codex", "web", AgentState.NEEDS, "rm -rf build?", { clicks++ }) }
        compose.onNodeWithTag("row-last", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("session-row").performClick()
        assertEquals(1, clicks)
    }

    @Test
    fun `an unknown state shows no word`() {
        compose.setContent { SessionRow("hermes", "x", null, "", { clicks++ }) }
        compose.onAllNodesWithText("Te necesita").assertCountEquals(0)
        compose.onAllNodesWithText("Trabajando").assertCountEquals(0)
        compose.onAllNodesWithText("Tu turno").assertCountEquals(0)
        compose.onAllNodesWithText("Escuchando").assertCountEquals(0)
    }

    @Test
    fun `S5 an offline row cannot be clicked and says sin conexion`() {
        compose.setContent { SessionRow("claude", "api", AgentState.NEEDS, "quote", { clicks++ }, offline = true) }
        compose.onNodeWithText("sin conexión").assertIsDisplayed()
        compose.onAllNodesWithText("Te necesita").assertCountEquals(0)
        compose.onNodeWithTag("session-row").assertHasNoClickAction().performClick()
        assertEquals(0, clicks)
    }

    @Test
    fun `S6 a mirror row is at least 72 dp and says espejo`() {
        compose.setContent { SessionRow("claude", "movil", AgentState.TURN, "", { clicks++ }, mirror = true) }
        compose.onNodeWithText("espejo").assertIsDisplayed()
        compose.onNodeWithTag("session-row").assertHeightIsAtLeast(72.dp)
    }
}
