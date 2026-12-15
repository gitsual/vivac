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
        assertEquals(0x3620, Beacon.model(real))
        // Find My's broadcast, a handoff, and something too short to be whole.
        assertNull(Beacon.model(bytes("12 19 10 36 20 00 F9 8F 11 00 04 30 3E 00 00 00 00 00 00 00 00 00 00 00 00 00 00")))
        assertNull(Beacon.model(bytes("0C 0E 00 36 20 00 F9 8F 11 00 04 30 3E 00 00 00")))
        assertNull(Beacon.model(bytes("07 19 01 36")))
        assertNull(Beacon.model(ByteArray(0)))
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
    fun `of several things on the air, the strongest still speaking leads`() {
        val search = Search()
            .heard("AA", -80, at = 0)
            .heard("BB", -55, at = 100)
            .heard("AA", -79, at = 400)
        assertEquals(-55.0, search.lead(now = 500)!!.level!!, 0.001)
        // BB stops; AA keeps speaking and takes the lead.
        val later = search.heard("AA", -78, at = 8_000)
        assertEquals("AA", later.trails.keys.single())
        assertTrue(later.lead(now = 8_100)!!.level!! < -70)
    }

    @Test
    fun `with nobody speaking there is no lead`() {
        assertNull(Search().lead(now = 0))
        assertNull(Search().heard("AA", -60, at = 0).lead(now = 60_000))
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
