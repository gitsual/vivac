package dev.vivac.launcher.pc

import android.app.Application
import android.content.Intent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h915dp")
class RichReplyTest {
    @get:Rule val compose = createComposeRule()


    private val opened = mutableListOf<String>()

    private fun show(md: String) = compose.setContent { RichReply(parseReply(md), open = { opened += it }) }

    // Compose 1.7 keeps a text's links out of the merged tree (TalkBack reads them as the text's own link spans).
    private fun links() = compose.onAllNodes(hasClickAction(), useUnmergedTree = true)

    @Test
    fun `markers disappear and headings are headings`() {
        show("# Uno\n\n## Dos\n\n### Tres\n\na **b** *c* ~~d~~ `e`\n\n> cita\n\n***\n\n```\n**x** [y](http://z.org)\n```")
        for (t in listOf("Uno", "Dos", "Tres")) compose.onNodeWithText(t).assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        compose.onNodeWithText("a b c d e").assertIsDisplayed()
        compose.onNodeWithText("cita").assertIsDisplayed()
        compose.onNodeWithTag("md-rule").assertIsDisplayed()
        compose.onNodeWithText("**x** [y](http://z.org)").assertIsDisplayed()
        links().assertCountEquals(0)
    }

    @Test
    fun `lists show numbers from their start, bullets, checks and nesting`() {
        show("3. tres\n4. cuatro\n\n- uno\n  - dentro\n\nx\n\n- [x] hecho\n- [ ] falta")
        for (t in listOf("3.", "4.", "tres", "cuatro", "uno", "dentro", "hecho", "falta")) compose.onNodeWithText(t).assertIsDisplayed()
        compose.onNodeWithContentDescription("Hecho").assertIsDisplayed()
        compose.onNodeWithContentDescription("Pendiente").assertIsDisplayed()
        assertTrue(compose.onNodeWithText("dentro").getBoundsInRoot().left > compose.onNodeWithText("uno").getBoundsInRoot().left)
    }

    @Test
    fun `a link shows where it goes and opens only on Abrir`() {
        show("[docs](https://example.org/a?b=1)\n\nhttps://example.org/x")
        links().assertCountEquals(2)
        links()[0].performClick()
        compose.onNodeWithText("https://example.org/a?b=1").assertIsDisplayed()
        assertEquals(emptyList<String>(), opened)
        compose.onNodeWithText("Cancelar").assertHasClickAction().assertHeightIsAtLeast(44.dp).performClick()
        links().assertCountEquals(2)
        assertEquals(emptyList<String>(), opened)
        links()[1].performClick()
        compose.onNodeWithText("Abrir").assertHeightIsAtLeast(44.dp).performClick()
        assertEquals(listOf("https://example.org/x"), opened)
        links().assertCountEquals(2)
    }

    @Test
    fun `two links in one sentence are reached one by one`() {
        show("ver [uno](https://a.org) y [dos](https://b.org)")
        links().assertCountEquals(2)
        links()[1].performClick()
        compose.onNodeWithText("https://b.org").assertIsDisplayed()
    }

    @Test
    fun `an unsafe destination is only text`() {
        show("[a](javascript:alert(1)) https://bank.com@evil.net")
        links().assertCountEquals(0)
    }

    @Test
    fun `a confirmed link goes to the browser as a new task`() {
        compose.setContent { RichReply(parseReply("[web](HTTPS://example.org/q)")) }
        links()[0].performClick()
        val app = shadowOf(ApplicationProvider.getApplicationContext<Application>())
        assertNull(app.nextStartedActivity)
        compose.onNodeWithText("Abrir").performClick()
        val sent = app.nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, sent.action)
        assertEquals("https://example.org/q", sent.dataString)
        assertTrue(sent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }
}
