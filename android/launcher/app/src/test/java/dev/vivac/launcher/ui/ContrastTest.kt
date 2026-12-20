package dev.vivac.launcher.ui

import androidx.compose.ui.graphics.Color
import dev.vivac.launcher.theme.Brand
import dev.vivac.launcher.theme.Ink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContrastTest {
    private fun lum(c: Color): Double {
        fun ch(v: Float): Double = v.toDouble().let { if (it <= 0.03928) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4) }
        return 0.2126 * ch(c.red) + 0.7152 * ch(c.green) + 0.0722 * ch(c.blue)
    }

    private fun ratio(a: Color, b: Color): Double {
        val x = lum(a)
        val y = lum(b)
        return (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05)
    }

    @Test
    fun `the helper gives the known extremes`() {
        assertEquals(21.0, ratio(Color.White, Color.Black), 0.01)
        assertEquals(1.0, ratio(Color.Red, Color.Red), 0.0001)
    }

    @Test
    fun `text pairs reach 4_5`() {
        val pairs = mapOf(
            "P100/N900" to (Brand.papel100 to Brand.noche900),
            "P300/N900" to (Brand.papel300 to Brand.noche900),
            "F300/N950" to (Brand.frontal300 to Brand.noche950),
            "N900/P100" to (Brand.noche900 to Brand.papel100),
            "N900/F400" to (Brand.noche900 to Brand.frontal400),
            "P300/N800" to (Brand.papel300 to Brand.noche800),
            "muted offline" to (Ink.textMuted to Ink.deep),
        )
        pairs.forEach { (n, p) -> assertTrue("$n = ${ratio(p.first, p.second)}", ratio(p.first, p.second) >= 4.5) }
    }

    @Test
    fun `control borders reach 3 for non-text`() {
        assertTrue(ratio(Ink.borderControl, Ink.surface) >= 3.0)
        assertTrue(ratio(Ink.borderControl, Ink.deep) >= 3.0)
    }
}
