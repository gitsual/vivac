package dev.vivac.launcher.core

import org.junit.Assert.assertEquals
import org.junit.Test

class PagerPagesTest {
    private val pad = -1
    private val screen = Launcher.SCREEN_PAGE
    private val native = Launcher.NATIVE_PAGE

    @Test
    fun `camp and laderas alone map one to one`() {
        val p = PagerPages(pad = false, screen = false, shown = 3)
        assertEquals(3, p.count)
        assertEquals(listOf(PageView.Camp, PageView.Ladera(1), PageView.Ladera(2)), (0 until 3).map(p::viewAt))
        assertEquals(listOf(0, 1, 2), (0 until 3).map(p::pageAt))
        assertEquals(listOf(0, 1, 2), listOf(0, 1, 2).map(p::indexOf))
        assertEquals("pages not shown fall on the camp", 0, p.indexOf(screen))
        assertEquals(0, p.indexOf(native))
        assertEquals(0, p.indexOf(pad))
        assertEquals("past the last: the last", 2, p.indexOf(9))
    }

    @Test
    fun `all eight combinations keep the order pad, native, screen, camp, laderas, and round-trip`() {
        for (mask in 0 until 8) {
            val hasPad = mask and 1 != 0
            val hasNative = mask and 2 != 0
            val hasScreen = mask and 4 != 0
            val p = PagerPages(pad = hasPad, screen = hasScreen, native = hasNative, shown = 2)
            val ids = listOfNotNull(pad.takeIf { hasPad }, native.takeIf { hasNative }, screen.takeIf { hasScreen }) + listOf(0, 1)
            assertEquals("mask $mask", ids.size, p.count)
            assertEquals("mask $mask", ids, (0 until p.count).map(p::pageAt))
            assertEquals("mask $mask", (0 until p.count).toList(), ids.map(p::indexOf))
            val camp = ids.indexOf(0)
            // A page that is not there falls on the camp.
            for ((there, id) in listOf(hasPad to pad, hasNative to native, hasScreen to screen)) if (!there) assertEquals("mask $mask id $id", camp, p.indexOf(id))
        }
    }

    @Test
    fun `with all three the ids sit at the documented indexes`() {
        val p = PagerPages(pad = true, screen = true, native = true, shown = 2)
        assertEquals(listOf(PageView.Pad, PageView.Native, PageView.Screen, PageView.Camp, PageView.Ladera(1)), (0 until 5).map(p::viewAt))
        assertEquals(listOf(-1, -3, -2, 0, 1), (0 until 5).map(p::pageAt))
    }

    @Test
    fun `only native present sits directly left of the camp`() {
        val p = PagerPages(pad = false, screen = false, native = true, shown = 2)
        assertEquals(listOf(Launcher.NATIVE_PAGE, 0, 1), (0 until 3).map(p::pageAt))
        assertEquals(0, p.indexOf(Launcher.NATIVE_PAGE))
        assertEquals(1, p.indexOf(0))
    }
}
