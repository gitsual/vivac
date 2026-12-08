package dev.vivac.launcher.pc

import org.junit.Assert.assertEquals
import org.junit.Test

class PadGesturesTest {
    private val sent = mutableListOf<String>()
    private val pad = PadGestures({ sent += it }, slop = 10f, speed = 2f, scrollPerPx = 4f, longPressMs = 400)

    @Test
    fun `a tap is a left click, two fingers a right click, three a middle one`() {
        pad.down(1, 100f, 100f, 0); pad.up(1, 80)
        pad.down(1, 100f, 100f, 1000); pad.down(2, 200f, 100f, 1010); pad.up(1, 1060); pad.up(2, 1070)
        pad.down(1, 0f, 0f, 2000); pad.down(2, 10f, 0f, 2000); pad.down(3, 20f, 0f, 2000)
        pad.up(1, 2050); pad.up(2, 2050); pad.up(3, 2050)
        assertEquals(listOf("c left", "c right", "c middle"), sent)
    }

    @Test
    fun `one finger moves the pointer, faster than the finger, and whole pixels add up`() {
        pad.down(1, 0f, 0f, 0)
        pad.move(1, 4f, 0f, 10) // inside the slop: nothing yet
        pad.move(1, 12f, 3f, 20)
        pad.move(1, 12.25f, 3f, 30)
        pad.move(1, 12.5f, 3f, 40)
        pad.up(1, 50)
        // 12 px across and 3 down at speed 2; then two quarter pixels make one more.
        assertEquals(listOf("m 24 6", "m 1 0"), sent)
    }

    @Test
    fun `two fingers scroll the way a touch screen does`() {
        pad.down(1, 100f, 300f, 0); pad.down(2, 200f, 300f, 0)
        // Both fingers go 30 px up: the page goes down (wheel negative); 20 px left: the page goes right.
        pad.move(1, 80f, 270f, 20); pad.move(2, 180f, 270f, 20)
        pad.up(1, 40); pad.up(2, 40)
        // Each finger's move counts half: together they make the whole travel, and no click follows.
        assertEquals(listOf("w 40 -60", "w 40 -60"), sent)
    }

    @Test
    fun `holding still then moving drags with the left button down`() {
        pad.down(1, 0f, 0f, 0)
        pad.tick(399)
        pad.tick(400)
        pad.move(1, 20f, 0f, 500)
        pad.up(1, 600)
        assertEquals(listOf("b left 1", "m 40 0", "b left 0"), sent)
    }

    @Test
    fun `a moved finger is never a click, and a lone tick does nothing`() {
        pad.tick(5000)
        pad.down(1, 0f, 0f, 0); pad.move(1, 50f, 0f, 10); pad.up(1, 20)
        pad.move(9, 1f, 1f, 30); pad.up(9, 40)
        assertEquals(listOf("m 100 0"), sent)
    }

    @Test
    fun `a long press that never moves is a held click`() {
        pad.down(1, 0f, 0f, 0)
        pad.move(1, 2f, 0f, 450) // still within the slop, past the hold time
        pad.up(1, 600)
        assertEquals(listOf("b left 1", "b left 0"), sent)
    }
}
