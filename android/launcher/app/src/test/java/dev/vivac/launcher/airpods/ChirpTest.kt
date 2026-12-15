package dev.vivac.launcher.airpods

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ChirpTest {
    @Test
    fun `the call is one second long, loud in its beeps and silent between them`() {
        val call = Chirp.samples(rate = 8_000)
        assertEquals(8_000, call.size)
        // Three beeps in the first half, then a rest before it comes round again.
        assertTrue(call.take(800).maxOf { abs(it.toInt()) } > 20_000)
        assertTrue(call.drop(4_800).all { it.toInt() == 0 })
    }

    @Test
    fun `each beep starts and ends softly, so it does not click`() {
        val call = Chirp.samples(rate = 8_000)
        assertTrue(abs(call[0].toInt()) < 500)
        assertTrue(abs(call[799].toInt()) < 2_000)
    }

    @Test
    fun `the loudness climbs from quiet to full over a few seconds and stays there`() {
        assertEquals(0.1f, Chirp.gain(0), 0.001f)
        assertTrue(Chirp.gain(2_000) > Chirp.gain(1_000))
        assertEquals(1f, Chirp.gain(4_000), 0.001f)
        assertEquals(1f, Chirp.gain(60_000), 0.001f)
    }
}
