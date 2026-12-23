package dev.vivac.launcher.pc

import android.app.Application
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vivac.launcher.ui.agentGlyph
import dev.vivac.launcher.theme.Glyph
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class BrowserScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val url = "http://192.0.2.10:8225/#k3y"

    private fun webView(v: View = compose.activity.window.decorView): WebView? =
        v as? WebView ?: (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { webView(g.getChildAt(it)) } }

    @Test
    fun `the viewer loads in a web view of its own, with scripts on, under the window's title`() {
        var back = 0
        compose.setContent { BrowserScreen("Celebration - YouTube", url) { back++ } }
        compose.onNodeWithText("Celebration - YouTube").assertIsDisplayed()
        val web = webView()!!
        assertEquals(url, shadowOf(web).lastLoadedUrl)
        assertTrue(web.settings.javaScriptEnabled && web.settings.domStorageEnabled)
        compose.onNodeWithContentDescription("Volver").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(1, back)
    }

    @Test
    fun `it opens in the phone's own browser on request`() {
        compose.setContent { BrowserScreen("Toledo", url) {} }
        compose.onNodeWithText("Abrir fuera").assertHeightIsAtLeast(48.dp).performClick()
        val intent = shadowOf(ApplicationProvider.getApplicationContext<Application>()).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals(url, intent.dataString)
    }

    @Test
    fun `a computer that does not offer its browser says so and loads nothing`() {
        compose.setContent { BrowserScreen("Toledo", null) {} }
        compose.onNodeWithText("El ordenador no ofrece su navegador a este móvil").assertIsDisplayed()
        compose.onAllNodesWithText("Abrir fuera").assertCountEquals(0)
        assertNull(webView())
    }

    @Test
    fun `a browser row has its own glyph`() {
        assertEquals(Glyph.WEB, agentGlyph("web"))
    }
}
