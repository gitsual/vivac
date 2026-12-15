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
        assertNull(Aacp.read(bytes("04 00 04 00 09 00 28 01 00 00 00")))
        assertNull(Aacp.read(bytes("04 00 04 00 09 00 0D")))
    }

    @Test
    fun `anything else on the channel says nothing`() {
        assertNull(Aacp.read(bytes("04 00 04 00 06 00 00 01")))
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
        assertNull(Aacp.read(bytes("04 00 04 00 09 00 1F 50 50 00 00")))
        assertNull(Aacp.read(bytes("04 00 04 00 2B 00 01 00 00 A1 2C 83 11 01 00 00 00")))
    }

    @Test
    fun `each mode has the name the screen shows`() {
        assertEquals(listOf("Desactivado", "Cancelación de ruido", "Transparencia", "Adaptativo"), ListeningMode.entries.map { it.title })
    }
}
