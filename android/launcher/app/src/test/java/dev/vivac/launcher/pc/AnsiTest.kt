package dev.vivac.launcher.pc

import org.junit.Assert.assertEquals
import org.junit.Test

class AnsiTest {
    private val e = "\u001b"
    private val c = List(16) { 0xFF000000.toInt() or (it * 0x101010) }
    private val pal = TtyPalette(fg = 0xFFEEEEEE.toInt(), bg = 0xFF111111.toInt(), c = c)

    private fun run(start: Int, end: Int, fg: Int? = null, bg: Int? = null, bold: Boolean = false, dim: Boolean = false, italic: Boolean = false, underline: Boolean = false) =
        AnsiRun(start, end, fg, bg, bold, dim, italic, underline)

    private fun parse(line: String) = Ansi.parse(line, pal)

    @Test
    fun `a line without escapes is its own text, with nothing to colour`() {
        assertEquals(AnsiLine("$ ls -la", emptyList()), parse("$ ls -la"))
    }

    @Test
    fun `the sixteen colours come from the computer's palette, normal and bright, text and ground`() {
        assertEquals(AnsiLine("ab", listOf(run(0, 1, fg = c[1]), run(1, 2, fg = c[12]))), parse("$e[31ma$e[94mb"))
        assertEquals(AnsiLine("ab", listOf(run(0, 1, bg = c[2]), run(1, 2, bg = c[15]))), parse("$e[42ma$e[107mb"))
    }

    @Test
    fun `a reset, written or empty, ends the colour, and 39 and 49 end one each`() {
        assertEquals(AnsiLine("abc", listOf(run(0, 1, fg = c[1]))), parse("$e[31ma$e[0mb$e[32m$e[mc"))
        assertEquals(AnsiLine("abc", listOf(run(0, 1, fg = c[1], bg = c[4]), run(1, 2, bg = c[4]))), parse("$e[31;44ma$e[39mb$e[49mc"))
    }

    @Test
    fun `bold, dim, italic and underline go on and off`() {
        assertEquals(
            AnsiLine("abcd", listOf(run(0, 1, bold = true, dim = true, italic = true, underline = true), run(1, 2, italic = true, underline = true), run(2, 3, underline = true))),
            parse("$e[1;2;3;4ma$e[22mb$e[23mc$e[24md"),
        )
    }

    @Test
    fun `reverse swaps text and ground, the defaults too`() {
        assertEquals(AnsiLine("abc", listOf(run(0, 1, fg = pal.bg, bg = pal.fg), run(1, 2, fg = c[4], bg = c[1]))), parse("$e[7ma$e[31;44mb$e[27;0mc"))
    }

    @Test
    fun `the 256 colours are the palette, the cube and the grey ramp`() {
        assertEquals(AnsiLine("abc", listOf(run(0, 1, fg = c[9]), run(1, 2, fg = 0xFFFF0000.toInt()), run(2, 3, fg = 0xFF080808.toInt()))), parse("$e[38;5;9ma$e[38;5;196mb$e[38;5;232mc"))
        assertEquals(AnsiLine("ab", listOf(run(0, 1, bg = 0xFF5F87AF.toInt()), run(1, 2, bg = 0xFFEEEEEE.toInt()))), parse("$e[48;5;67ma$e[48;5;255mb"))
    }

    @Test
    fun `true colour is taken as written, for text and ground`() {
        assertEquals(AnsiLine("a", listOf(run(0, 1, fg = 0xFF0A141E.toInt(), bg = 0xFFFFFE01.toInt()))), parse("$e[38;2;10;20;30;48;2;255;254;1ma"))
    }

    @Test
    fun `the colon form says the same`() {
        assertEquals(AnsiLine("abc", listOf(run(0, 1, fg = 0xFF0A141E.toInt()), run(1, 2, fg = 0xFF0A141E.toInt(), bg = c[3]), run(2, 3, fg = 0xFF010203.toInt(), bg = c[3], underline = true))), parse("$e[38:2:10:20:30ma$e[48:5:3mb$e[38:2::1:2:3;4:3mc"))
        assertEquals(AnsiLine("ab", listOf(run(0, 1, underline = true))), parse("$e[4:3ma$e[4:0mb"))
    }

    @Test
    fun `what is not understood is ignored and never breaks the line`() {
        // unknown numbers, numbers that are not, colours off their range or cut short
        assertEquals(AnsiLine("abcdefg", listOf(run(6, 7, fg = c[1]))), parse("$e[5;99;?1ma$e[38;5;300mb$e[38;2;1;2mc$e[38;9;1md$e[38me$e[38:5mf$e[48:2:1:999:3;31:7mg"))
        // another kind of sequence, a lone escape, one that never ends, and a control character
        assertEquals(AnsiLine("abcd", emptyList()), parse("a$e[2Kb${e}c\u0007d$e[31"))
        assertEquals(AnsiLine("", emptyList()), parse(e))
    }

    @Test
    fun `runs that follow each other alike are one, and one over nothing is not kept`() {
        assertEquals(AnsiLine("ab", listOf(run(0, 2, fg = c[1]))), parse("$e[31ma$e[31mb$e[32m"))
    }

    @Test
    fun `the plain text is the line without its escapes`() {
        assertEquals("ok done", Ansi.plain("$e[1;32mok$e[0m done"))
    }

    @Test
    fun `the phone's own table has the sixteen colours`() {
        assertEquals(16, Ansi.FALLBACK.size)
    }

    @Test
    fun `scrolled up, the row in sight is found again after more output`() {
        val old = listOf("a", "b", "c", "d")
        // two rows more below: the row that was third from the end is now fifth
        assertEquals(4, ttyShift(old, old + listOf("e", "f"), 2))
        // at its cap the list loses from the top what it gains below
        assertEquals(3, ttyShift(old, listOf("b", "c", "d", "e"), 2))
        // the very first row has none before it to tell it by
        assertEquals(4, ttyShift(old, old + "e", 3))
        // a screen that was redrawn: the row is not there, the place stays
        assertEquals(2, ttyShift(old, listOf("x", "y", "z"), 2))
        assertEquals(2, ttyShift(old, listOf("x", "b", "z", "w", "v"), 2))
        assertEquals(9, ttyShift(old, old, 9))
    }
}
