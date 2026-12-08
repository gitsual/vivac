package dev.vivac.launcher.pc

import org.junit.Assert.assertEquals
import org.junit.Test

class KeysymsTest {
    @Test
    fun `latin-1 is its own code`() {
        assertEquals(0x61, Keysyms.of('a'))
        assertEquals(0x20, Keysyms.of(' '))
        assertEquals(0xF1, Keysyms.of('ñ'))
        assertEquals(0xFF, Keysyms.of(0xFF))
    }

    @Test
    fun `everything else is a unicode keysym`() {
        assertEquals(0x010020AC, Keysyms.of('€'))
        assertEquals(0x0101F600, Keysyms.of(0x1F600))
    }

    @Test
    fun `newline and tab are the keys, and the named ones are fixed`() {
        assertEquals(0xff0d, Keysyms.of('\n'))
        assertEquals(0xff09, Keysyms.of('\t'))
        assertEquals(0xff0d, Keysyms.RETURN)
        assertEquals(0xff08, Keysyms.BACKSPACE)
        assertEquals(0xff1b, Keysyms.ESCAPE)
        assertEquals(0xff09, Keysyms.TAB)
    }
}
