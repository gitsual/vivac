package dev.vivac.launcher.airpods

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.log10
import kotlin.math.sqrt
import kotlin.random.Random

class LocateTest {
    /** What a phone at [at] would hear of a source at [source]: the textbook fall-off, plus [noise] dB of scatter. */
    private fun heard(at: Spot, source: Spot, noise: Double = 0.0, random: Random = Random(7)): Double {
        val d = sqrt((at.x - source.x).let { it * it } + (at.y - source.y).let { it * it } + (at.z - source.z).let { it * it }).coerceAtLeast(0.2)
        return -55 - 10 * 2.2 * log10(d) + (random.nextDouble() * 2 - 1) * noise
    }

    /** A walk round a room, 4 m by 3 m, raising and lowering the phone between 0.6 m and 1.8 m as it goes. */
    private fun walk(source: Spot, noise: Double = 0.0): Survey {
        val random = Random(7)
        var survey = Survey()
        for (i in 0 until 400) {
            val t = i / 400.0
            val x = when { t < 0.3 -> 4 * t / 0.3; t < 0.5 -> 4.0; t < 0.8 -> 4 - 4 * (t - 0.5) / 0.3; else -> 0.0 }
            val z = when { t < 0.3 -> 0.0; t < 0.5 -> 3 * (t - 0.3) / 0.2; t < 0.8 -> 3.0; else -> 3 - 3 * (t - 0.8) / 0.2 }
            val y = 1.2 + 0.6 * kotlin.math.sin(t * 40)
            val at = Spot(x, y, z)
            survey = survey.heard(at, heard(at, source, noise, random))
        }
        return survey
    }

    private fun miss(fix: Fix, source: Spot) = fix.spot.distance(source)

    @Test
    fun `with a clean signal, a walk round the room pins the source, height included`() {
        val source = Spot(2.5, 0.3, 1.0)
        val fix = Locate.fix(walk(source))!!
        assertTrue("missed by ${miss(fix, source)} m", miss(fix, source) < 0.4)
        assertEquals(0.3, fix.spot.y, 0.4)
    }

    @Test
    fun `with the scatter of a real room it still lands within a couple of metres, and owns up to its margin`() {
        val source = Spot(3.0, 0.4, 2.0)
        val fix = Locate.fix(walk(source, noise = 5.0))!!
        assertTrue("missed by ${miss(fix, source)} m", miss(fix, source) < 2.0)
        assertTrue(fix.margin > 0.2)
    }

    @Test
    fun `something up high is told from something on the floor`() {
        val high = Locate.fix(walk(Spot(2.0, 2.1, 1.5)))!!
        val low = Locate.fix(walk(Spot(2.0, 0.0, 1.5)))!!
        assertTrue(high.spot.y > 1.5)
        assertTrue(low.spot.y < 0.6)
    }

    @Test
    fun `standing still, or with only a few readings, there is no fix yet`() {
        assertNull(Locate.fix(Survey()))
        var still = Survey()
        repeat(200) { still = still.heard(Spot(0.0, 1.2, 0.0), -60.0) }
        assertNull(Locate.fix(still))
        var short = Survey()
        repeat(5) { short = short.heard(Spot(it * 1.0, 1.2, 0.0), -60.0 - it) }
        assertNull(Locate.fix(short))
    }

    @Test
    fun `readings taken at the same place are averaged into one`() {
        var survey = Survey()
        survey = survey.heard(Spot(0.01, 1.0, 0.02), -60.0).heard(Spot(0.05, 1.03, 0.0), -70.0).heard(Spot(2.0, 1.0, 0.0), -50.0)
        assertEquals(2, survey.places)
        assertEquals(3, survey.readings)
    }

    @Test
    fun `the way to it is told from where the phone is and where it points`() {
        val fix = Fix(Spot(2.0, 0.2, 0.0), margin = 0.5)
        // Phone at the origin, 1.2 m up, pointing along +x: dead ahead, two metres on, a metre lower.
        val ahead = fix.from(Pose(Spot(0.0, 1.2, 0.0), fx = 1.0, fz = 0.0))
        assertEquals(2.0, ahead.metres, 0.001)
        assertEquals(0.0, ahead.turn, 0.5)
        assertEquals(-1.0, ahead.rise, 0.001)
        assertEquals("delante", ahead.side)
        // Pointing along +z (to the right of +x seen from above, y up): it is to the left.
        assertEquals("a tu izquierda", fix.from(Pose(Spot(0.0, 1.2, 0.0), fx = 0.0, fz = 1.0)).side)
        assertEquals("a tu derecha", fix.from(Pose(Spot(0.0, 1.2, 0.0), fx = 0.0, fz = -1.0)).side)
        assertEquals("detrás", fix.from(Pose(Spot(0.0, 1.2, 0.0), fx = -1.0, fz = 0.0)).side)
    }

    @Test
    fun `the way is said in plain words`() {
        assertEquals("A 2,1 m, delante", Guide(metres = 2.14, turn = 5.0, rise = 0.0).line)
        assertEquals("A 40 cm, a tu derecha", Guide(metres = 0.42, turn = 80.0, rise = 0.0).line)
        assertEquals("80 cm más abajo que el móvil", Guide(1.0, 0.0, rise = -0.84).height)
        assertEquals("1,3 m más arriba que el móvil", Guide(1.0, 0.0, rise = 1.31).height)
        assertEquals("A la altura del móvil", Guide(1.0, 0.0, rise = 0.1).height)
    }
}
