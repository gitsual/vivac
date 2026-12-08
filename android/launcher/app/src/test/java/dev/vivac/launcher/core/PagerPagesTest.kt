package dev.vivac.launcher.core

import org.junit.Assert.assertEquals
import org.junit.Test

class PagerPagesTest {
    @Test
    fun `camp and laderas alone map one to one`() {
        val p = PagerPages(pad = false, screen = false, shown = 3)
        assertEquals(3, p.count)
        assertEquals(listOf(PageView.Camp, PageView.Ladera(1), PageView.Ladera(2)), (0 until 3).map(p::viewAt))
        assertEquals(listOf(0, 1, 2), (0 until 3).map(p::pageAt))
        assertEquals(listOf(0, 1, 2), listOf(0, 1, 2).map(p::indexOf))
        assertEquals("pages not shown fall on the camp", 0, p.indexOf(Launcher.SCREEN_PAGE))
        assertEquals(0, p.indexOf(-1))
        assertEquals("past the last: the last", 2, p.indexOf(9))
    }

    @Test
    fun `the pad leads and the screen follows the camp`() {
        val p = PagerPages(pad = true, screen = true, shown = 2)
        assertEquals(4, p.count)
        assertEquals(listOf(PageView.Pad, PageView.Camp, PageView.Screen, PageView.Ladera(1)), (0 until 4).map(p::viewAt))
        assertEquals(listOf(-1, 0, Launcher.SCREEN_PAGE, 1), (0 until 4).map(p::pageAt))
        assertEquals(listOf(0, 1, 2, 3), listOf(-1, 0, Launcher.SCREEN_PAGE, 1).map(p::indexOf))
    }

    @Test
    fun `the screen alone sits at index one`() {
        val p = PagerPages(pad = false, screen = true, shown = 2)
        assertEquals(listOf(PageView.Camp, PageView.Screen, PageView.Ladera(1)), (0 until 3).map(p::viewAt))
        assertEquals(1, p.indexOf(Launcher.SCREEN_PAGE))
        assertEquals(2, p.indexOf(1))
        assertEquals(0, p.indexOf(-1))
    }
}
