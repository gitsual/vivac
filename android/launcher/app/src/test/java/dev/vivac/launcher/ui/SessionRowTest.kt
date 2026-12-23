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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.draw
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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

    private fun awake() = compose.onNodeWithTag("session-row").fetchSemanticsNode().config[AwakeKey]

    @Test
    fun `a session whose turn it is is drawn awake`() {
        compose.setContent { SessionRow("claude", "api", AgentState.TURN, "", { clicks++ }) }
        assertEquals(true, awake())
    }

    @Test
    fun `a session that works, needs the person or listens is not awake`() {
        var state by androidx.compose.runtime.mutableStateOf<AgentState?>(AgentState.WORKING)
        compose.setContent { SessionRow("claude", "api", state, "", { clicks++ }) }
        for (s in listOf(AgentState.WORKING, AgentState.NEEDS, AgentState.LISTEN, null)) {
            state = s
            compose.waitForIdle()
            assertEquals("$s", false, awake())
        }
    }

    @Test
    fun `offline or as the mirror, a session whose turn it is is not awake`() {
        var offline by androidx.compose.runtime.mutableStateOf(true)
        compose.setContent { SessionRow("claude", "api", AgentState.TURN, "", { clicks++ }, offline = offline, mirror = !offline) }
        assertEquals(false, awake())
        offline = false
        compose.waitForIdle()
        assertEquals(false, awake())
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

    @Test
    fun `the halo paints its rings outside the shape and leaves its inside alone`() {
        val bitmap = ImageBitmap(120, 90)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), Size(120f, 90f)) {
            drawContext.transform.inset(10f, 10f, 10f, 10f)
            halo(8.dp)
        }
        val px = IntArray(120 * 90).also { bitmap.readPixels(it) }
        assertTrue("the ring just outside the left edge is painted", (4..9).any { px[45 * 120 + it] != 0 })
        assertTrue("the inside stays empty", px[45 * 120 + 60] == 0 && px[45 * 120 + 14] == 0)
    }

    @Test
    fun `the dashed frame paints dashes and leaves gaps`() {
        val bitmap = ImageBitmap(120, 90)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), Size(120f, 90f)) { dashedFrame(Color.White) }
        val px = IntArray(120 * 90).also { bitmap.readPixels(it) }
        assertTrue("some pixels are painted", px.any { it != 0 })
        assertTrue("the middle stays empty", px[45 * 120 + 60] == 0)
    }
}
