package dev.vivac.launcher.pc

import android.app.Application
import android.content.Intent
import android.content.pm.ActivityInfo
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
    private val url = "http://192.0.2.10:8225/#k3y&mob&bare"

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
        // a web view left to wrap its content lays the page out with no height: its "100%" is nothing
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, web.layoutParams.height)
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, web.layoutParams.width)
        compose.onNodeWithContentDescription("Volver").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(1, back)
    }

    @Test
    fun `it opens as a phone, and its top row asks the page for the computer's view`() {
        compose.setContent { BrowserScreen("Toledo", url) {} }
        compose.onNodeWithText("Vista tablet").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals("window.vivacMode()", shadowOf(webView()!!).lastEvaluatedJavascript)
    }

    @Test
    fun `a computer that does not offer its browser says so and loads nothing`() {
        compose.setContent { BrowserScreen("Toledo", null) {} }
        compose.onNodeWithText("El ordenador no ofrece su navegador a este móvil").assertIsDisplayed()
        compose.onAllNodesWithText("Vista tablet").assertCountEquals(0)
        assertNull(webView())
    }

    @Test
    fun `a finger that lands on the page stays with the page, whatever the launcher does with drags around it`() {
        val asked = mutableListOf<Boolean>()
        val around = object : FrameLayout(compose.activity) {
            override fun requestDisallowInterceptTouchEvent(disallow: Boolean) { asked.add(disallow) }
        }
        val page = View(compose.activity).also { around.addView(it) }
        fun touch(action: Int) = MotionEvent.obtain(0, 0, action, 10f, 10f, 0).let { e -> KeepTouch.onTouch(page, e).also { e.recycle() } }
        assertEquals(false, touch(MotionEvent.ACTION_MOVE))
        assertEquals(emptyList<Boolean>(), asked)
        assertEquals(false, touch(MotionEvent.ACTION_DOWN))  // not consumed: the page still gets it
        assertEquals(listOf(true), asked)
    }

    @Test
    fun `the computer's own view turns the phone on its side, and leaving it turns the phone back`() {
        var wide by mutableStateOf(false)
        var shown by mutableStateOf(true)
        val before = compose.activity.requestedOrientation
        compose.setContent { if (shown) Sideways(wide) }
        compose.waitForIdle()
        assertEquals(before, compose.activity.requestedOrientation)
        wide = true; compose.waitForIdle()
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, compose.activity.requestedOrientation)
        wide = false; compose.waitForIdle()
        assertEquals(before, compose.activity.requestedOrientation)
        wide = true; compose.waitForIdle()
        shown = false; compose.waitForIdle()
        assertEquals(before, compose.activity.requestedOrientation)
    }

    @Test
    fun `it opens as a phone and its button offers the tablet's view next`() {
        compose.setContent { BrowserScreen("Toledo", url) {} }
        compose.onNodeWithText("Vista tablet").assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun `a browser row has its own glyph`() {
        assertEquals(Glyph.WEB, agentGlyph("web"))
    }
}
