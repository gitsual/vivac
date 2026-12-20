package dev.vivac.launcher.theme

import android.graphics.RectF
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.PathParser
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GlyphsUxTest {
    private val ux = mapOf(
        "CLAUDE" to Glyph.CLAUDE, "CODEX" to Glyph.CODEX, "HERMES" to Glyph.HERMES, "NEEDS" to Glyph.NEEDS,
        "TURN" to Glyph.TURN, "WORKING" to Glyph.WORKING, "LISTEN" to Glyph.LISTEN, "RESUME" to Glyph.RESUME,
        "NOWIFI" to Glyph.NOWIFI, "CLOCK" to Glyph.CLOCK, "BACK" to Glyph.BACK, "MORE" to Glyph.MORE, "MIC" to Glyph.MIC,
        "CHECK_ALL" to Glyph.CHECK_ALL, "SWAP" to Glyph.SWAP, "PC" to Glyph.PC, "PAD" to Glyph.PAD, "PHONE" to Glyph.PHONE,
        "CAMP" to Glyph.CAMP, "GPU" to Glyph.GPU, "FOLDER" to Glyph.FOLDER, "CHEV" to Glyph.CHEV,
    )

    @Test
    fun `every new glyph is non empty and parses`() {
        assertEquals(22, ux.size)
        ux.forEach { (name, d) ->
            assertTrue("$name empty", d.isNotBlank())
            val b = RectF()
            PathParser().parsePathString(d).toPath().asAndroidPath().computeBounds(b, true)
            assertTrue("$name has no extent", b.width() > 0f || b.height() > 0f)
        }
    }

    @Test
    fun `glyphs that existed before are untouched`() {
        assertEquals("M3 20L12 4l9 16z M12 20v-6", Glyph.TENT)
        assertEquals("M5 5h4v4H5z M15 5h4v4h-4z M5 15h4v4H5z M15 15h4v4h-4z", Glyph.GRID)
        assertEquals("M4 17l6-6-6-6M12 19h8", Glyph.PROMPT)
    }

    @Test
    fun `the design's paths are copied verbatim`() {
        assertEquals("M12 3v18 M3 12h18 M5.6 5.6l12.8 12.8 M18.4 5.6L5.6 18.4", Glyph.CLAUDE)
        assertEquals("M15 5l-7 7 7 7", Glyph.BACK)
        assertEquals("M2 20h20 M4 20L12 6l8 14 M12 6l-1.5-2.5 M12 6l1.5-2.5 M9 20l3-6 3 6", Glyph.CAMP)
    }
}
