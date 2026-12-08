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
    fun `the screen leads, then the pad, then the camp and the laderas`() {
        val p = PagerPages(pad = true, screen = true, shown = 2)
        assertEquals(4, p.count)
        assertEquals(listOf(PageView.Screen, PageView.Pad, PageView.Camp, PageView.Ladera(1)), (0 until 4).map(p::viewAt))
        assertEquals(listOf(Launcher.SCREEN_PAGE, -1, 0, 1), (0 until 4).map(p::pageAt))
        assertEquals(listOf(0, 1, 2, 3), listOf(Launcher.SCREEN_PAGE, -1, 0, 1).map(p::indexOf))
    }

    @Test
    fun `the screen alone sits directly left of the camp`() {
        val p = PagerPages(pad = false, screen = true, shown = 2)
        assertEquals(listOf(PageView.Screen, PageView.Camp, PageView.Ladera(1)), (0 until 3).map(p::viewAt))
        assertEquals(listOf(Launcher.SCREEN_PAGE, 0, 1), (0 until 3).map(p::pageAt))
        assertEquals(0, p.indexOf(Launcher.SCREEN_PAGE))
        assertEquals(2, p.indexOf(1))
        assertEquals("the pad not shown falls on the camp", 1, p.indexOf(-1))
    }

    @Test
    fun `the pad alone sits directly left of the camp`() {
        val p = PagerPages(pad = true, screen = false, shown = 2)
        assertEquals(listOf(PageView.Pad, PageView.Camp, PageView.Ladera(1)), (0 until 3).map(p::viewAt))
        assertEquals(0, p.indexOf(-1))
        assertEquals("the screen not shown falls on the camp", 1, p.indexOf(Launcher.SCREEN_PAGE))
        assertEquals(2, p.indexOf(1))
    }
}
