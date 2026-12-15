package dev.vivac.launcher.airpods

import org.junit.Assert.assertEquals
import org.junit.Test

class AirPodsTest {
    private val battery = Said.Battery(mapOf(Part.LEFT to Charge(82, charging = false), Part.RIGHT to Charge(79, charging = false)))

    @Test
    fun `what the AirPods say is kept only while vivac is linked to them`() {
        assertEquals(AirPodsState.Resting, AirPodsState.Resting.heard(battery))
        assertEquals(AirPodsState.Reaching, AirPodsState.Reaching.heard(battery))
        assertEquals(AirPodsState.Lost("Fuera de alcance"), AirPodsState.Lost("Fuera de alcance").heard(battery))
        assertEquals(AirPodsState.Linked(battery = battery.parts), AirPodsState.Linked().heard(battery))
    }

    @Test
    fun `a newer charge replaces only the parts it names`() {
        val before = AirPodsState.Linked(battery = battery.parts + (Part.CASE to Charge(64, charging = true)))
        val after = before.heard(Said.Battery(mapOf(Part.LEFT to Charge(81, charging = false))))
        assertEquals(
            AirPodsState.Linked(battery = mapOf(Part.LEFT to Charge(81, false), Part.RIGHT to Charge(79, false), Part.CASE to Charge(64, true))),
            after,
        )
    }

    @Test
    fun `the mode they report is the mode shown, and the charge stays`() {
        val before = AirPodsState.Linked(battery = battery.parts, mode = ListeningMode.OFF)
        assertEquals(before.copy(mode = ListeningMode.NOISE), before.heard(Said.Mode(ListeningMode.NOISE)))
    }

    @Test
    fun `settings, name and places are kept as they arrive`() {
        val linked = AirPodsState.Linked()
            .heard(Said.Has(Setting.CONVERSATION, Setting.ON))
            .heard(Said.Named("AirPods", "A3532"))
            .heard(Said.Ears(listOf(Ear.IN, Ear.CASE)))
        assertEquals(AirPodsState.Linked(settings = mapOf(Setting.CONVERSATION to Setting.ON), name = "AirPods", model = "A3532", ears = listOf(Ear.IN, Ear.CASE)), linked)
    }

    @Test
    fun `what is remembered survives being written down, and what cannot be read is dropped`() {
        val parts = mapOf(Part.LEFT to Remembered(Charge(82, charging = true), 1000), Part.CASE to Remembered(Charge(40, charging = false), 2000))
        assertEquals(parts, AirPodsMemory.decode(AirPodsMemory.encode(parts)))
        assertEquals(emptyMap<Part, Remembered>(), AirPodsMemory.decode(null))
        assertEquals(mapOf(Part.RIGHT to Remembered(Charge(5, false), 9)), AirPodsMemory.decode("NOSE:1:0:1;LEFT:x:0:1;LEFT:5;RIGHT:5:0:9;CASE:5:0:y"))
    }

    @Test
    fun `how long ago a reading was is said in the unit that fits`() {
        val minute = 60_000L
        assertEquals("ahora", AirPodsMemory.ago(10_000, 5_000))
        assertEquals("ahora", AirPodsMemory.ago(0, 5_000))
        assertEquals("hace 12 min", AirPodsMemory.ago(12 * minute, 0))
        assertEquals("hace 3 h", AirPodsMemory.ago(200 * minute, 0))
        assertEquals("hace 2 días", AirPodsMemory.ago(50 * 60 * minute, 0))
    }
}
