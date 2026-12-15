package dev.vivac.launcher.core

import dev.vivac.launcher.airpods.AirPodsEvent
import dev.vivac.launcher.airpods.AirPodsLink
import dev.vivac.launcher.airpods.AirPodsState
import dev.vivac.launcher.airpods.Charge
import dev.vivac.launcher.airpods.ListeningMode
import dev.vivac.launcher.airpods.Part
import dev.vivac.launcher.airpods.Said
import dev.vivac.launcher.avisos.Control
import dev.vivac.launcher.avisos.Quick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FakeAirPodsLink : AirPodsLink {
    val calls = mutableListOf<String>()
    var on: ((AirPodsEvent) -> Unit)? = null
    override fun reach(on: (AirPodsEvent) -> Unit) { calls += "reach"; this.on = on }
    override fun setMode(mode: ListeningMode) { calls += "mode:$mode" }
    override fun leave() { calls += "leave"; on = null }
}

class LauncherAirPodsTest {
    private val actions = FakeActions()
    private val link = FakeAirPodsLink()
    private val airPods = Quick.Of(Control.AIRPODS)
    private fun launcher(link: AirPodsLink? = this.link) =
        Launcher(FakeSource(emptyList()), FakeStore(), actions, FakeWidgets(), airPodsLink = link).also { it.refresh() }

    @Test
    fun `vivac asks nothing of the AirPods until you tap their switch`() {
        actions.bluetoothLit = true
        val l = launcher()
        l.openAvisos()
        l.syncSwitches()
        assertEquals(AirPodsState.Resting, l.airPods)
        assertEquals(emptyList<String>(), link.calls)
        assertFalse(l.isOn(airPods))
        assertTrue(l.isDim(airPods).not())
    }

    @Test
    fun `with Bluetooth off the switch is dim and a tap only says why`() {
        actions.bluetoothLit = false
        val l = launcher()
        assertTrue(l.isDim(airPods))
        l.runQuick(airPods)
        assertEquals(listOf("say:Enciende el Bluetooth para usar los AirPods."), actions.calls)
        assertEquals(emptyList<String>(), link.calls)
        assertEquals(Screen.CAMPAMENTO, l.screen)
        // Only the AirPods switch depends on Bluetooth.
        assertFalse(l.isDim(Quick.Of(Control.WIFI)))
        assertFalse(l.isDim(Quick.App("com.tailscale.ipn")))
    }

    @Test
    fun `a tap with Bluetooth on opens their screen and reaches for them`() {
        actions.bluetoothLit = true
        val l = launcher()
        l.runQuick(airPods)
        assertEquals(Screen.AIRPODS, l.screen)
        assertEquals(AirPodsState.Reaching, l.airPods)
        assertEquals(listOf("reach"), link.calls)
        assertFalse(l.isOn(airPods))
    }

    @Test
    fun `once linked, the screen fills in with what they report`() {
        actions.bluetoothLit = true
        val l = launcher()
        l.runQuick(airPods)
        link.on!!(AirPodsEvent.Linked)
        assertEquals(AirPodsState.Linked(), l.airPods)
        assertTrue(l.isOn(airPods))
        link.on!!(AirPodsEvent.Heard(Said.Battery(mapOf(Part.LEFT to Charge(82, false)))))
        link.on!!(AirPodsEvent.Heard(Said.Mode(ListeningMode.TRANSPARENCY)))
        assertEquals(AirPodsState.Linked(mapOf(Part.LEFT to Charge(82, false)), ListeningMode.TRANSPARENCY), l.airPods)
    }

    @Test
    fun `picking a mode asks the AirPods for it, and the screen changes when they answer`() {
        actions.bluetoothLit = true
        val l = launcher()
        l.pickListeningMode(ListeningMode.NOISE)
        assertEquals(emptyList<String>(), link.calls)
        l.runQuick(airPods)
        link.on!!(AirPodsEvent.Linked)
        l.pickListeningMode(ListeningMode.NOISE)
        assertEquals("mode:NOISE", link.calls.last())
        assertEquals(AirPodsState.Linked(), l.airPods)
        link.on!!(AirPodsEvent.Heard(Said.Mode(ListeningMode.NOISE)))
        assertEquals(ListeningMode.NOISE, (l.airPods as AirPodsState.Linked).mode)
    }

    @Test
    fun `when the channel fails the screen says why, and trying again reaches once more`() {
        actions.bluetoothLit = true
        val l = launcher()
        l.runQuick(airPods)
        link.on!!(AirPodsEvent.Lost("Los AirPods no contestan."))
        assertEquals(AirPodsState.Lost("Los AirPods no contestan."), l.airPods)
        assertFalse(l.isOn(airPods))
        l.reachAirPods()
        assertEquals(AirPodsState.Reaching, l.airPods)
        assertEquals(listOf("reach", "leave", "reach"), link.calls)
    }

    @Test
    fun `Back lets go of the AirPods and returns to the shade`() {
        actions.bluetoothLit = true
        val l = launcher()
        l.runQuick(airPods)
        link.on!!(AirPodsEvent.Linked)
        assertTrue(l.back())
        assertEquals(Screen.AVISOS, l.screen)
        assertEquals(AirPodsState.Resting, l.airPods)
        assertEquals("leave", link.calls.last())
    }

    @Test
    fun `when vivac leaves the screen (another app, or the phone locks) it lets go and their screen closes`() {
        actions.bluetoothLit = true
        val l = launcher()
        l.restAirPods()
        assertEquals(Screen.CAMPAMENTO, l.screen)
        l.runQuick(airPods)
        link.on!!(AirPodsEvent.Linked)
        l.restAirPods()
        assertEquals(AirPodsState.Resting, l.airPods)
        assertEquals(Screen.AVISOS, l.screen)
        assertEquals("leave", link.calls.last())
    }

    @Test
    fun `Home lets go of them too`() {
        actions.bluetoothLit = true
        val l = launcher()
        l.runQuick(airPods)
        l.onHomePressed()
        assertEquals(Screen.CAMPAMENTO, l.screen)
        assertEquals(AirPodsState.Resting, l.airPods)
        assertEquals("leave", link.calls.last())
        // Nothing to let go of the second time.
        l.onHomePressed()
        assertEquals(1, link.calls.count { it == "leave" })
    }

    @Test
    fun `Bluetooth going off while on their screen lets go and returns to the shade`() {
        actions.bluetoothLit = true
        val l = launcher()
        l.runQuick(airPods)
        link.on!!(AirPodsEvent.Linked)
        actions.bluetoothLit = false
        l.syncSwitches()
        assertEquals(AirPodsState.Resting, l.airPods)
        assertEquals(Screen.AVISOS, l.screen)
        assertEquals("leave", link.calls.last())
        assertTrue(l.isDim(airPods))
    }

    @Test
    fun `on a phone without the line to them, the switch says so and stays put`() {
        actions.bluetoothLit = true
        val l = launcher(link = null)
        l.runQuick(airPods)
        assertEquals(listOf("say:Este teléfono no deja a vivac hablar con los AirPods."), actions.calls)
        assertEquals(Screen.CAMPAMENTO, l.screen)
        l.pickListeningMode(ListeningMode.OFF)
        l.reachAirPods()
        assertEquals(AirPodsState.Resting, l.airPods)
    }
}
