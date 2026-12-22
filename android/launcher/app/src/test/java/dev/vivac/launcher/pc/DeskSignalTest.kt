package dev.vivac.launcher.pc

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import dev.vivac.launcher.theme.Brand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeskSignalTest {
    @Test
    fun `a plain desktop is dark with no border and no mark`() {
        assertEquals(DeskStyle(Attention.NONE, false, Brand.noche800, Brand.papel100, null, 0.dp, DeskMark.NONE), deskStyle(Attention.NONE, selected = false))
    }

    @Test
    fun `a selected desktop is the papel block with dark content`() {
        assertEquals(DeskStyle(Attention.NONE, true, Brand.papel100, Brand.noche900, null, 0.dp, DeskMark.NONE), deskStyle(Attention.NONE, selected = true))
    }

    @Test
    fun `ask fills the desktop coral and replaces the dot with the hand`() {
        assertEquals(DeskStyle(Attention.ASK, false, Brand.frontal400, Brand.noche900, null, 0.dp, DeskMark.NEEDS), deskStyle(Attention.ASK, selected = false))
    }

    @Test
    fun `selected ask keeps the papel fill and adds a coral border and the dot`() {
        assertEquals(DeskStyle(Attention.ASK, true, Brand.papel100, Brand.noche900, Brand.frontal400, 2.dp, DeskMark.DOT), deskStyle(Attention.ASK, selected = true))
    }

    @Test
    fun `a drag target wins over signal and selection and keeps the signal mark`() {
        for (selected in listOf(false, true)) {
            assertEquals(
                DeskStyle(Attention.ASK, selected, Brand.noche850, Brand.papel100, Brand.frontal400, 2.dp, DeskMark.NEEDS),
                deskStyle(Attention.ASK, selected, target = true),
            )
            assertEquals(
                DeskStyle(Attention.NONE, selected, Brand.noche850, Brand.papel100, Brand.frontal400, 2.dp, DeskMark.NONE),
                deskStyle(Attention.NONE, selected, target = true),
            )
        }
    }

    private fun contrast(a: Color, b: Color): Float {
        val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (hi + 0.05f) / (lo + 0.05f)
    }

    @Test
    fun `the text of every style reads at 4,5 to 1 or better on its fill`() {
        for (kind in Attention.entries) for (selected in listOf(false, true)) for (target in listOf(false, true)) {
            val s = deskStyle(kind, selected, target)
            assertTrue("$kind selected=$selected target=$target: ${contrast(s.content, s.fill)}", contrast(s.content, s.fill) >= 4.5f)
        }
    }
}
