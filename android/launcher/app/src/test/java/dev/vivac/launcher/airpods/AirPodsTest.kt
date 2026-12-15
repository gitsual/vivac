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
}
