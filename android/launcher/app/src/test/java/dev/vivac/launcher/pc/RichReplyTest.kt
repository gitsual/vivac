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
import androidx.compose.ui.test.onAllNodesWithText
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
    fun `a table is a grid that fits the width and wraps what is long`() {
        val long = "una frase bastante larga que no cabe en una sola línea de la columna y tiene que partirse en varias"
        show("| Qué | Dónde |\n|---|---|\n| Móvil | $long |\n| Puente | `main` |")
        compose.onNodeWithTag("md-table").assertIsDisplayed()
        compose.onNodeWithTag("md-table-rows").assertDoesNotExist()
        val table = compose.onNodeWithTag("md-table").getBoundsInRoot()
        assertEquals(411.dp, table.right - table.left)
        for (t in listOf("Qué", "Dónde", "Móvil", long, "Puente", "main")) {
            val b = compose.onNodeWithText(t).assertIsDisplayed().getBoundsInRoot()
            assertTrue("$t inside the table", b.left >= table.left && b.right <= table.right)
        }
        fun at(t: String) = compose.onNodeWithText(t).getBoundsInRoot()
        assertEquals(at("Qué").left, at("Móvil").left)
        assertEquals(at("Dónde").left, at(long).left)
        assertEquals(at("Qué").top, at("Dónde").top)
        assertTrue("the long cell wraps", at(long).bottom - at(long).top > 20.dp)
        assertTrue("rows do not overlap", at("Puente").top >= at(long).bottom)
    }

    @Test
    fun `a table with more columns than fit is drawn row by row, each value under its head`() {
        val heads = (1..9).joinToString(" | ") { "c$it" }
        val row = { n: Int -> (1..9).joinToString(" | ") { "v$n$it" } }
        show("| $heads |\n|${"---|".repeat(9)}\n| ${row(1)} |\n| ${row(2)} |")
        compose.onNodeWithTag("md-table-rows").assertIsDisplayed()
        compose.onNodeWithTag("md-table").assertDoesNotExist()
        compose.onAllNodesWithText("c9").assertCountEquals(2)
        for (t in listOf("v11", "v19", "v21", "v29")) {
            val b = compose.onNodeWithText(t).assertIsDisplayed().getBoundsInRoot()
            assertTrue("$t fits", b.left >= 0.dp && b.right <= 411.dp)
        }
        assertTrue(compose.onNodeWithText("v21").getBoundsInRoot().top > compose.onNodeWithText("v19").getBoundsInRoot().bottom)
    }

    @Test
    fun `columns share the width by what they hold`() {
        assertEquals(listOf(50, 150), shareWidth(intArrayOf(50, 400), 200).toList())
        assertEquals(listOf(100, 100), shareWidth(intArrayOf(50, 50), 200).toList())
        assertEquals(listOf(145, 145, 10), shareWidth(intArrayOf(300, 300, 10), 300).toList())
        assertEquals(listOf(301), shareWidth(intArrayOf(0), 301).toList())
        for (wanted in listOf(intArrayOf(7, 900, 33, 1), intArrayOf(1000, 1000, 1000), intArrayOf(3, 3, 3))) {
            assertEquals(333, shareWidth(wanted, 333).sum())
        }
    }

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
