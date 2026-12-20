package dev.vivac.launcher.ui

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vivac.launcher.core.Launcher
import dev.vivac.launcher.core.PageView
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PageRailTest {
    @get:Rule val compose = createComposeRule()

    private val shown = mutableListOf<Int>()
    private val real = listOf(PageView.Pad, PageView.Native, PageView.Camp)

    private fun show(current: PageView, needs: Set<PageView> = emptySet(), views: List<PageView> = real) =
        compose.setContent { PageRail(views, current, needs) { shown += it } }

    @Test
    fun `S3 shows exactly the real pages, 44 dp, the current one selected with the needs dot`() {
        show(PageView.Native, setOf(PageView.Native))
        compose.onAllNodesWithTag("rail-cell").assertCountEquals(3)
        compose.onNodeWithContentDescription("Página Touchpad").assertHeightIsEqualTo(44.dp).assertWidthIsAtLeast(44.dp).assertIsNotSelected()
        compose.onNodeWithContentDescription("Página Inicio").assertHeightIsEqualTo(44.dp).assertIsNotSelected()
        compose.onNodeWithContentDescription("Página Ordenador, necesita atención").assertHeightIsEqualTo(44.dp).assertIsSelected()
        compose.onNodeWithTag("needs-dot", useUnmergedTree = true).assertWidthIsEqualTo(8.dp).assertHeightIsEqualTo(8.dp)
    }

    @Test
    fun `only the pages that exist get a cell`() {
        show(PageView.Camp, views = listOf(PageView.Camp))
        compose.onAllNodesWithTag("rail-cell").assertCountEquals(1)
        compose.onAllNodesWithTag("needs-dot", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun `a tap asks for that page by its launcher id`() {
        show(PageView.Camp)
        compose.onNodeWithContentDescription("Página Touchpad").performClick()
        compose.onNodeWithContentDescription("Página Ordenador").performClick()
        compose.onNodeWithContentDescription("Página Inicio").performClick()
        assertEquals(listOf(-1, Launcher.NATIVE_PAGE, 0), shown)
    }

    @Test
    fun `a page with no rail cell, such as a ladera, gives none`() {
        assertEquals(null, PageView.Ladera(2).railPage())
    }
}
