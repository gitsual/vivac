package dev.vivac.launcher.airpods

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AacpTest {
    private fun bytes(hex: String): ByteArray = hex.split(" ").map { it.toInt(16).toByte() }.toByteArray()

    @Test
    fun `the channel is the AirPods' own, and it opens with the greeting they wait for`() {
        assertEquals(0x1001, Aacp.PSM)
        assertArrayEquals(bytes("00 00 04 00 01 00 02 00 00 00 00 00 00 00 00 00"), Aacp.hello())
    }

    @Test
    fun `asking to be told is one packet`() {
        assertArrayEquals(bytes("04 00 04 00 0F 00 FF FF FF FF"), Aacp.tellMe())
    }

    @Test
    fun `each listening mode is asked for with its own byte`() {
        assertArrayEquals(bytes("04 00 04 00 09 00 0D 01 00 00 00"), Aacp.setMode(ListeningMode.OFF))
        assertArrayEquals(bytes("04 00 04 00 09 00 0D 02 00 00 00"), Aacp.setMode(ListeningMode.NOISE))
        assertArrayEquals(bytes("04 00 04 00 09 00 0D 03 00 00 00"), Aacp.setMode(ListeningMode.TRANSPARENCY))
        assertArrayEquals(bytes("04 00 04 00 09 00 0D 04 00 00 00"), Aacp.setMode(ListeningMode.ADAPTIVE))
    }

    @Test
    fun `a battery packet gives each part's level and whether it charges`() {
        val said = Aacp.read(bytes("04 00 04 00 04 00 03 02 01 64 02 01 04 01 63 01 01 08 01 11 02 01"))
        assertEquals(
            Said.Battery(mapOf(Part.RIGHT to Charge(100, charging = false), Part.LEFT to Charge(99, charging = true), Part.CASE to Charge(17, charging = false))),
            said,
        )
    }

    @Test
    fun `a part that is away has no charge to show, and a part vivac does not know is left out`() {
        val said = Aacp.read(bytes("04 00 04 00 04 00 03 04 01 50 02 01 08 01 00 04 01 01 01 40 02 01"))
        assertEquals(Said.Battery(mapOf(Part.LEFT to Charge(80, charging = false))), said)
    }

    @Test
    fun `a level beyond full reads as full`() {
        val said = Aacp.read(bytes("04 00 04 00 04 00 01 04 01 7F 02 01"))
        assertEquals(Said.Battery(mapOf(Part.LEFT to Charge(100, charging = false))), said)
    }

    @Test
    fun `a battery packet cut short is not believed`() {
        assertNull(Aacp.read(bytes("04 00 04 00 04 00 03 02 01 64 02 01 04 01 63")))
        assertNull(Aacp.read(bytes("04 00 04 00 04 00")))
    }

    @Test
    fun `the listening mode they are in is read, whoever changed it`() {
        assertEquals(Said.Mode(ListeningMode.TRANSPARENCY), Aacp.read(bytes("04 00 04 00 09 00 0D 03 00 00 00")))
        assertEquals(Said.Mode(ListeningMode.ADAPTIVE), Aacp.read(bytes("04 00 04 00 09 00 0D 04 00 00 00")))
    }

    @Test
    fun `a mode vivac does not know, another setting, or a short packet says nothing`() {
        assertNull(Aacp.read(bytes("04 00 04 00 09 00 0D 09 00 00 00")))
        assertNull(Aacp.read(bytes("04 00 04 00 09 00 7F 01 00 00 00")))
        assertNull(Aacp.read(bytes("04 00 04 00 09 00 0D")))
    }

    @Test
    fun `anything else on the channel says nothing`() {
        assertNull(Aacp.read(bytes("04 00 04 00 0C 00 FC 9D 7A 60 45 94 01 01")))
        assertNull(Aacp.read(bytes("01 00 04 00 85 00 01 00 03")))
        assertNull(Aacp.read(bytes("04 00 04")))
        assertNull(Aacp.read(ByteArray(0)))
    }

    @Test
    fun `what real AirPods sent the Pixel on 15-12-2026 reads as it was, both full, case away, transparency`() {
        assertEquals(
            Said.Battery(mapOf(Part.LEFT to Charge(100, charging = false), Part.RIGHT to Charge(100, charging = false))),
            Aacp.read(bytes("04 00 04 00 04 00 03 04 01 64 02 01 02 01 64 02 01 08 01 00 04 01")),
        )
        assertEquals(Said.Mode(ListeningMode.TRANSPARENCY), Aacp.read(bytes("04 00 04 00 09 00 0D 03 00 00 00")))
        // Their answer to the greeting, the name and model, the other settings: nothing vivac shows.
        assertNull(Aacp.read(bytes("01 00 04 00 00 00 01 00 03 00 00 00 00 00 00 00 00 00")))
        assertNull(Aacp.read(bytes("04 00 04 00 2B 00 01 00 00 A1 2C 83 11 01 00 00 00")))
    }

    @Test
    fun `the settings a pair reports are read with their value, as the Pixel's did`() {
        assertEquals(Said.Has(Setting.CONVERSATION, Setting.OFF), Aacp.read(bytes("04 00 04 00 09 00 28 02 00 00 00")))
        assertEquals(Said.Has(Setting.CASE_TONE, Setting.ON), Aacp.read(bytes("04 00 04 00 09 00 31 01 00 00 00")))
        assertEquals(Said.Has(Setting.ADAPTIVE_STRENGTH, 50), Aacp.read(bytes("04 00 04 00 09 00 2E 32 00 00 00")))
        assertEquals(Said.Has(Setting.CHIME, 80), Aacp.read(bytes("04 00 04 00 09 00 1F 50 50 00 00")))
        assertEquals(Said.Has(Setting.HOLD_SPEED, 0), Aacp.read(bytes("04 00 04 00 09 00 18 00 00 00 00")))
    }

    @Test
    fun `changing a setting is one packet, and the tones' volume travels twice`() {
        assertArrayEquals(bytes("04 00 04 00 09 00 28 01 00 00 00"), Aacp.set(Setting.CONVERSATION, Setting.ON))
        assertArrayEquals(bytes("04 00 04 00 09 00 2E 64 00 00 00"), Aacp.set(Setting.ADAPTIVE_STRENGTH, 100))
        assertArrayEquals(bytes("04 00 04 00 09 00 1F 3C 3C 00 00"), Aacp.set(Setting.CHIME, 60))
    }

    @Test
    fun `where each AirPod is comes as two places, and one vivac cannot place is left out`() {
        assertEquals(Said.Ears(listOf(Ear.IN, Ear.CASE)), Aacp.read(bytes("04 00 04 00 06 00 00 02")))
        assertEquals(Said.Ears(listOf(Ear.OUT)), Aacp.read(bytes("04 00 04 00 06 00 01 03")))
        assertNull(Aacp.read(bytes("04 00 04 00 06 00 01")))
    }

    @Test
    fun `their name and model are the first two texts of the packet about them`() {
        val head = bytes("04 00 04 00 1D 00 02 D5 00 04 00")
        val packet = head + "AirPods\u0000A3532\u0000Apple Inc.\u0000".toByteArray()
        assertEquals(Said.Named("AirPods", "A3532"), Aacp.read(packet))
        assertNull(Aacp.read(head))
        assertNull(Aacp.read(head + "solo".toByteArray()))
        assertNull(Aacp.read(head + " \u0000A1\u0000".toByteArray()))
    }

    @Test
    fun `a new name is sent with its length, cut at a whole character when too long`() {
        assertArrayEquals(bytes("04 00 04 00 1A 00 01 04 00") + "Niño".toByteArray().copyOf(4), Aacp.rename("Niñ"))
        val long = Aacp.rename("á".repeat(40))
        assertEquals(32, long[7].toInt())
        assertEquals(9 + 32, long.size)
    }

    @Test
    fun `each mode has the name the screen shows`() {
        assertEquals(listOf("Desactivado", "Cancelación de ruido", "Transparencia", "Adaptativo"), ListeningMode.entries.map { it.title })
    }
}
