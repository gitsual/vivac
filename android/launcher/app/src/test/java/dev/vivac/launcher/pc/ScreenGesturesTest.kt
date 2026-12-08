package dev.vivac.launcher.pc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScreenGesturesTest {
    @Test
    fun `a wide frame in a tall view is letterboxed top and bottom`() {
        val f = Fit.of(100f, 200f, 200, 100)!!
        assertEquals(Fit(0f, 75f, 100f, 50f, 200, 100), f)
        assertEquals(FramePoint(100, 50), f.toFrame(50f, 100f))
        assertEquals("clamped into the frame", FramePoint(0, 0), f.toFrame(-5f, 0f))
        assertEquals(FramePoint(199, 99), f.toFrame(500f, 500f))
    }

    @Test
    fun `a tall frame in a wide view is pillarboxed`() {
        assertEquals(Fit(75f, 0f, 50f, 100f, 100, 200), Fit.of(200f, 100f, 100, 200))
        assertNull("nothing to fit", Fit.of(0f, 100f, 10, 10))
        assertNull(Fit.of(10f, 10f, 0, 10))
    }

    private val fit = Fit(0f, 0f, 100f, 100f, 100, 100)
    private fun touch() = ScreenTouch(fit, stepPx = 10f, slopPx = 5f, longPressMs = 500)

    @Test
    fun `a tap clicks left where it lands`() {
        val t = touch()
        assertEquals(emptyList<PointerOut>(), t.update(0, listOf(Pt(10f, 20f))))
        assertEquals(listOf(PointerOut(1, 10, 20), PointerOut(0, 10, 20)), t.update(100, emptyList()))
    }

    @Test
    fun `a long press clicks right`() {
        val t = touch()
        t.update(0, listOf(Pt(10f, 20f)))
        t.update(300, listOf(Pt(12f, 21f)))
        assertEquals(listOf(PointerOut(4, 10, 20), PointerOut(0, 10, 20)), t.update(600, emptyList()))
    }

    @Test
    fun `holding still for the long press clicks right at once, and the lift then adds nothing`() {
        val t = touch()
        t.update(0, listOf(Pt(10f, 20f)))
        assertEquals("too early", emptyList<PointerOut>(), t.onHold(400))
        assertEquals(listOf(PointerOut(4, 10, 20), PointerOut(0, 10, 20)), t.onHold(500))
        assertEquals("fires once", emptyList<PointerOut>(), t.onHold(900))
        assertEquals("moving after the hold does nothing", emptyList<PointerOut>(), t.update(950, listOf(Pt(60f, 60f))))
        assertEquals("nor a second finger", emptyList<PointerOut>(), t.update(960, listOf(Pt(60f, 60f), Pt(70f, 70f))))
        assertEquals(emptyList<PointerOut>(), t.update(1000, emptyList()))
        assertEquals("the next touch starts afresh", emptyList<PointerOut>(), t.update(2000, listOf(Pt(30f, 30f))))
        assertEquals(listOf(PointerOut(1, 30, 30), PointerOut(0, 30, 30)), t.update(2100, emptyList()))
    }

    @Test
    fun `the hold timer does nothing when no finger waits still`() {
        val t = touch()
        assertEquals("idle", emptyList<PointerOut>(), t.onHold(500))
        t.update(0, listOf(Pt(10f, 10f)))
        t.update(10, listOf(Pt(30f, 10f)))
        assertEquals("dragging", emptyList<PointerOut>(), t.onHold(600))
    }

    @Test
    fun `one finger dragging holds the left button`() {
        val t = touch()
        t.update(0, listOf(Pt(10f, 10f)))
        assertEquals(listOf(PointerOut(1, 10, 10), PointerOut(1, 30, 10)), t.update(10, listOf(Pt(30f, 10f))))
        assertEquals(listOf(PointerOut(1, 40, 15)), t.update(20, listOf(Pt(40f, 15f))))
        assertEquals("a second finger mid-drag changes nothing", emptyList<PointerOut>(), t.update(30, listOf(Pt(40f, 15f), Pt(60f, 60f))))
        assertEquals(listOf(PointerOut(0, 40, 15)), t.update(40, emptyList()))
    }

    @Test
    fun `two fingers scroll one wheel step every step of travel, content following the fingers`() {
        val t = touch()
        t.update(0, listOf(Pt(40f, 50f)))
        assertEquals(emptyList<PointerOut>(), t.update(5, listOf(Pt(40f, 50f), Pt(60f, 50f))))
        // Fingers up by 25: two steps of button 5 (down), at the fingers' middle.
        assertEquals(List(2) { listOf(PointerOut(16, 50, 25), PointerOut(0, 50, 25)) }.flatten(),
            t.update(10, listOf(Pt(40f, 25f), Pt(60f, 25f))))
        // Down by 15: with the 5 left over upwards, one step of button 4 (up).
        assertEquals(listOf(PointerOut(8, 50, 40), PointerOut(0, 50, 40)), t.update(20, listOf(Pt(40f, 40f), Pt(60f, 40f))))
        assertEquals(listOf(PointerOut(64, 40, 40), PointerOut(0, 40, 40)), t.update(30, listOf(Pt(30f, 40f), Pt(50f, 40f))))
        assertEquals(listOf(PointerOut(32, 50, 40), PointerOut(0, 50, 40)), t.update(40, listOf(Pt(40f, 40f), Pt(60f, 40f))))
        assertEquals("one finger left after scrolling does nothing", emptyList<PointerOut>(), t.update(50, listOf(Pt(40f, 40f))))
        assertEquals("nor does lifting it", emptyList<PointerOut>(), t.update(60, emptyList()))
        assertEquals("an empty update with nothing down is nothing", emptyList<PointerOut>(), t.update(70, emptyList()))
    }
}
