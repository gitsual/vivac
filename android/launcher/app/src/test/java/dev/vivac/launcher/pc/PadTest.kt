package dev.vivac.launcher.pc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PadTest {
    @Test
    fun `every order is one line the computer's vivac-pc-pad reads`() {
        assertEquals("VIVAC-PAD 1 abc", Pad.hello("abc"))
        assertEquals("m 3 -4", Pad.move(3, -4))
        assertEquals("w -120 240", Pad.scroll(-120, 240))
        assertEquals("c left", Pad.click(Button.LEFT))
        assertEquals("c right", Pad.click(Button.RIGHT))
        assertEquals("c middle", Pad.click(Button.MIDDLE))
        assertEquals("b left 1", Pad.press(Button.LEFT, true))
        assertEquals("b left 0", Pad.press(Button.LEFT, false))
        assertEquals("k alt+tab", Pad.key("alt+tab"))
        assertEquals("p", Pad.PING)
    }

    @Test
    fun `text goes on one line, and nothing is sent for nothing`() {
        assertEquals("t hola ñandú", Pad.type("hola ñandú"))
        assertEquals("t dos líneas", Pad.type("dos\nlíneas"))
        assertNull(Pad.type(""))
    }

    @Test
    fun `the answer to hello names the computer, or refuses`() {
        assertEquals("arch", Pad.accepted("OK arch"))
        assertEquals("ordenador", Pad.accepted("OK "))
        assertNull(Pad.accepted("NO"))
        assertNull(Pad.accepted(null))
    }

    @Test
    fun `a route reads as the user calls it`() {
        assertEquals("USB", Route.USB.label)
        assertEquals("Wi‑Fi", Route.WIFI.label)
    }

    @Test
    fun `the link announces itself as on or off, one line each`() {
        assertEquals("L on", Pad.link(true))
        assertEquals("L off", Pad.link(false))
    }
}
