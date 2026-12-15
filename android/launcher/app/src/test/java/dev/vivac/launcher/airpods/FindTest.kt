package dev.vivac.launcher.airpods

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FindTest {
    private fun bytes(hex: String) = hex.trim().split(" ").map { it.toInt(16).toByte() }.toByteArray()

    /** What one AirPod out of its case sent, as the Pixel heard it on 15-12 (the sealed tail is made up). */
    private val real = bytes("07 19 01 36 20 00 F9 8F 11 00 04 30 3E 00 00 00 00 00 00 00 00 00 00 00 00 00 00")

    @Test
    fun `an AirPod saying it is near is told from Apple's other broadcasts`() {
        assertEquals(Sighted(0x3620, Part.RIGHT), Beacon.read(real))
        // Find My's broadcast, a handoff, and something too short to be whole.
        assertNull(Beacon.read(bytes("12 19 10 36 20 00 F9 8F 11 00 04 30 3E 00 00 00 00 00 00 00 00 00 00 00 00 00 00")))
        assertNull(Beacon.read(bytes("0C 0E 00 36 20 00 F9 8F 11 00 04 30 3E 00 00 00")))
        assertNull(Beacon.read(bytes("07 19 01 36")))
        assertNull(Beacon.read(ByteArray(0)))
    }

    @Test
    fun `each AirPod says which of the two it is`() {
        // The capture of 15-12 was the right one, out of the case, with the left one shut inside.
        assertEquals(Part.RIGHT, Beacon.read(real)!!.part)
        val left = real.copyOf().also { it[5] = 0x20 }
        assertEquals(Part.LEFT, Beacon.read(left)!!.part)
        // The other bits of the status do not change who speaks.
        assertEquals(Part.LEFT, Beacon.read(real.copyOf().also { it[5] = 0x2B })!!.part)
        assertEquals(Part.RIGHT, Beacon.read(real.copyOf().also { it[5] = 0x0B })!!.part)
    }

    @Test
    fun `a reading hovering at the edge of two words keeps the word it had`() {
        // Settled just above the edge between "muy cerca" and "cerca" (-62).
        var trail = Trail().heard(-61, at = 0)
        assertEquals(Near.CLOSE, trail.near)
        // A dip just under the edge does not change the word...
        trail = trail.heard(-66, at = 500)
        assertTrue(trail.level!! < -62)
        assertEquals(Near.CLOSE, trail.near)
        // ...a clear move past it does, and coming back needs to be as clear.
        repeat(6) { trail = trail.heard(-72, at = 1_000 + it * 500L) }
        assertEquals(Near.ROOM, trail.near)
        trail = trail.heard(-52, at = 5_000)
        assertTrue(trail.level!! > -66)
        assertEquals(Near.ROOM, trail.near)
        repeat(6) { trail = trail.heard(-52, at = 5_500 + it * 500L) }
        assertEquals(Near.CLOSE, trail.near)
    }

    @Test
    fun `the first time they are heard, that strength is the reading`() {
        val trail = Trail().heard(-58, at = 1_000)
        assertEquals(-58.0, trail.level!!, 0.001)
        assertEquals(Near.CLOSE, trail.near)
        assertEquals(Trend.STEADY, trail.trend)
    }

    @Test
    fun `one stray reading does not move the figure far`() {
        val trail = Trail().heard(-60, at = 0).heard(-90, at = 300)
        assertTrue(trail.level!! > -70)
        assertTrue(trail.level!! < -60)
    }

    @Test
    fun `nothing heard yet is no reading at all`() {
        assertNull(Trail().level)
        assertNull(Trail().near)
        assertEquals(Trend.STEADY, Trail().trend)
    }

    @Test
    fun `each strength has its word`() {
        fun at(rssi: Int) = Trail().heard(rssi, at = 0).near
        assertEquals(Near.HERE, at(-45))
        assertEquals(Near.CLOSE, at(-60))
        assertEquals(Near.ROOM, at(-72))
        assertEquals(Near.FAR, at(-84))
        assertEquals(Near.EDGE, at(-95))
    }

    @Test
    fun `walking towards them reads as closer, and away as farther`() {
        var closer = Trail()
        listOf(-80, -77, -74, -70, -66, -62).forEachIndexed { i, rssi -> closer = closer.heard(rssi, at = i * 500L) }
        assertEquals(Trend.CLOSER, closer.trend)

        var away = Trail()
        listOf(-60, -64, -68, -72, -76, -80).forEachIndexed { i, rssi -> away = away.heard(rssi, at = i * 500L) }
        assertEquals(Trend.AWAY, away.trend)

        var still = Trail()
        listOf(-70, -71, -69, -70, -71, -70).forEachIndexed { i, rssi -> still = still.heard(rssi, at = i * 500L) }
        assertEquals(Trend.STEADY, still.trend)
    }

    @Test
    fun `the trend looks only at the last few seconds`() {
        var trail = Trail()
        // Far a while ago, then a long steady stretch close by: no longer "closer".
        trail = trail.heard(-90, at = 0)
        (1..20).forEach { trail = trail.heard(-60, at = 10_000 + it * 500L) }
        assertEquals(Trend.STEADY, trail.trend)
    }

    @Test
    fun `a trail falls silent a few seconds after its last reading`() {
        val trail = Trail().heard(-60, at = 1_000)
        assertFalse(trail.silent(now = 5_000))
        assertTrue(trail.silent(now = 7_001))
        assertTrue(Trail().silent(now = 0))
    }

    @Test
    fun `each AirPod has its own reading, and one going silent does not disturb the other`() {
        val search = Search()
            .heard(Part.LEFT, -80, at = 0)
            .heard(Part.RIGHT, -55, at = 100)
            .heard(Part.LEFT, -79, at = 400)
        assertEquals(-55.0, search.trail(Part.RIGHT, now = 500)!!.level!!, 0.001)
        assertTrue(search.trail(Part.LEFT, now = 500)!!.level!! < -75)
        // The right one stops; the left one keeps speaking.
        val later = search.heard(Part.LEFT, -78, at = 8_000)
        assertNull(later.trail(Part.RIGHT, now = 8_100))
        assertTrue(later.trail(Part.LEFT, now = 8_100)!!.level!! < -70)
    }

    @Test
    fun `with nobody speaking there is no reading`() {
        assertNull(Search().trail(Part.LEFT, now = 0))
        assertNull(Search().heard(Part.LEFT, -60, at = 0).trail(Part.LEFT, now = 60_000))
        assertNull(Search().heard(Part.LEFT, -60, at = 0).trail(Part.RIGHT, now = 100))
    }

    @Test
    fun `the last place is written and read back`() {
        val place = Place(lat = 39.862832, lon = -4.027323, radius = 12, at = 1_765_800_000_000)
        assertEquals(place, Place.decode(Place.encode(place)))
        assertEquals("39.862832,-4.027323", place.coordinates)
    }

    @Test
    fun `a place that cannot be read is no place`() {
        assertNull(Place.decode(null))
        assertNull(Place.decode(""))
        assertNull(Place.decode("39.8:-4.0"))
        assertNull(Place.decode("here:there:12:5"))
    }
}
