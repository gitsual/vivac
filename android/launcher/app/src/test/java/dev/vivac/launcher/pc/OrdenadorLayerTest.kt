package dev.vivac.launcher.pc

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OrdenadorLayerTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `a pushed screen keeps clear of the camera at the top and the gesture bar at the bottom`() {
        val nav = OrdenadorNav().newSession()
        compose.setContent {
            Box(Modifier.size(400.dp, 800.dp)) {
                OrdenadorLayer(nav, onBack = {}, insets = WindowInsets(left = 0.dp, top = 40.dp, right = 0.dp, bottom = 24.dp)) {
                    Box(Modifier.fillMaxSize().testTag("content"))
                }
            }
        }
        val b = compose.onNodeWithTag("content").getUnclippedBoundsInRoot()
        assertEquals(40f, b.top.value, 0.5f)
        assertEquals(800f - 24f, b.bottom.value, 0.5f)
        val layer = compose.onNodeWithTag("pushed-screen").getUnclippedBoundsInRoot()
        assertEquals("the background still reaches the edges", 0f, layer.top.value, 0.5f)
    }
}
