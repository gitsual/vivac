package dev.vivac.launcher.ui

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AgentTileTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `S1 an unknown state shows no block and the description is the agent alone`() {
        compose.setContent { AgentTile("claude", null) }
        compose.onNodeWithContentDescription("claude").assertWidthIsEqualTo(48.dp).assertHeightIsEqualTo(48.dp)
        compose.onAllNodesWithTag("state-block").assertCountEquals(0)
    }

    @Test
    fun `S2 needs says so in the description and hangs a 24 dp block`() {
        compose.setContent { AgentTile("codex", AgentState.NEEDS) }
        compose.onNodeWithContentDescription("codex, Te necesita").assertWidthIsEqualTo(48.dp)
        compose.onNodeWithTag("state-block").assertWidthIsEqualTo(24.dp).assertHeightIsEqualTo(24.dp)
    }

    @Test
    fun `a muted tile keeps its agent and drops the block`() {
        compose.setContent { AgentTile("hermes", AgentState.TURN, muted = true) }
        compose.onNodeWithContentDescription("hermes").assertWidthIsEqualTo(48.dp)
        compose.onAllNodesWithTag("state-block").assertCountEquals(0)
    }
}
