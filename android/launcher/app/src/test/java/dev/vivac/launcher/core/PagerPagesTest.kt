package dev.vivac.launcher.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class PagerPagesTest {
    private val pad = -1
    private val native = Launcher.NATIVE_PAGE

    @Test
    fun `the dock shows on the camp and the laderas, never on the computer's pages`() {
        val p = PagerPages(pad = true, native = true, shown = 3)
        assertFalse(p.showsDock(p.indexOf(-1)))
        assertFalse(p.showsDock(p.indexOf(Launcher.NATIVE_PAGE)))
        assertTrue(p.showsDock(p.indexOf(0)))
        assertTrue(p.showsDock(p.indexOf(2)))
        assertTrue("no computer pages: the camp still has it", PagerPages(pad = false, shown = 2).showsDock(0))
    }

    @Test
    fun `camp and laderas alone map one to one`() {
        val p = PagerPages(pad = false, shown = 3)
        assertEquals(3, p.count)
        assertEquals(listOf(PageView.Camp, PageView.Ladera(1), PageView.Ladera(2)), (0 until 3).map(p::viewAt))
        assertEquals(listOf(0, 1, 2), (0 until 3).map(p::pageAt))
        assertEquals(listOf(0, 1, 2), listOf(0, 1, 2).map(p::indexOf))
        assertEquals("pages not shown fall on the camp", 0, p.indexOf(native))
        assertEquals(0, p.indexOf(pad))
        assertEquals("past the last: the last", 2, p.indexOf(9))
    }

    @Test
    fun `the four combinations keep the order pad, native, camp, laderas, and round-trip`() {
        for (mask in 0 until 4) {
            val hasPad = mask and 1 != 0
            val hasNative = mask and 2 != 0
            val p = PagerPages(pad = hasPad, native = hasNative, shown = 2)
            val ids = listOfNotNull(pad.takeIf { hasPad }, native.takeIf { hasNative }) + listOf(0, 1)
            assertEquals("mask $mask", ids.size, p.count)
            assertEquals("mask $mask", ids, (0 until p.count).map(p::pageAt))
            assertEquals("mask $mask", (0 until p.count).toList(), ids.map(p::indexOf))
            val camp = ids.indexOf(0)
            for ((there, id) in listOf(hasPad to pad, hasNative to native)) if (!there) assertEquals("mask $mask id $id", camp, p.indexOf(id))
        }
    }

    @Test
    fun `with both, the touchpad is leftmost and the workspaces sit next to the camp`() {
        val p = PagerPages(pad = true, native = true, shown = 2)
        assertEquals(listOf(PageView.Pad, PageView.Native, PageView.Camp, PageView.Ladera(1)), (0 until 4).map(p::viewAt))
        assertEquals(listOf(-1, Launcher.NATIVE_PAGE, 0, 1), (0 until 4).map(p::pageAt))
    }

    @Test
    fun `only native present sits directly left of the camp`() {
        val p = PagerPages(pad = false, native = true, shown = 2)
        assertEquals(listOf(Launcher.NATIVE_PAGE, 0, 1), (0 until 3).map(p::pageAt))
        assertEquals(0, p.indexOf(Launcher.NATIVE_PAGE))
        assertEquals(1, p.indexOf(0))
    }

    @Test
    fun `puesto sits directly left of the camp, the workspaces left of it`() {
        val p = PagerPages(pad = false, native = true, puesto = true, shown = 2)
        assertEquals(listOf(PageView.Native, PageView.Puesto, PageView.Camp, PageView.Ladera(1)), (0 until 4).map(p::viewAt))
        assertEquals(listOf(Launcher.NATIVE_PAGE, Launcher.PUESTO_PAGE, 0, 1), (0 until 4).map(p::pageAt))
        assertEquals(1, p.indexOf(Launcher.PUESTO_PAGE))
        assertEquals(2, p.campIndex)
        assertFalse("no dock on puesto", p.showsDock(p.indexOf(Launcher.PUESTO_PAGE)))
        assertEquals(0, PagerPages(pad = false, puesto = true, shown = 1).indexOf(Launcher.PUESTO_PAGE))
        assertEquals("not shown: the camp", 0, PagerPages(pad = false, shown = 1).indexOf(Launcher.PUESTO_PAGE))
    }

    @Test
    fun `views lists the pages the rail shows, in pager order, without the laderas`() {
        assertEquals(listOf(PageView.Pad, PageView.Native, PageView.Camp), PagerPages(pad = true, native = true, shown = 3).views)
        assertEquals(listOf(PageView.Native, PageView.Camp), PagerPages(pad = false, native = true, shown = 3).views)
        assertEquals(listOf(PageView.Pad, PageView.Camp), PagerPages(pad = true, shown = 1).views)
        assertEquals(listOf(PageView.Camp), PagerPages(pad = false, shown = 2).views)
    }
}
