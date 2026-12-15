package dev.vivac.launcher.core

import dev.vivac.launcher.airpods.AirPodsFinder
import dev.vivac.launcher.airpods.AirPodsState
import dev.vivac.launcher.airpods.Near
import dev.vivac.launcher.airpods.Place
import dev.vivac.launcher.avisos.Control
import dev.vivac.launcher.avisos.Quick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FakeAirPodsFinder(var refuses: String? = null) : AirPodsFinder {
    val calls = mutableListOf<String>()
    var on: ((String, Int) -> Unit)? = null
    override fun listen(on: (String, Int) -> Unit): String? {
        calls += "listen"
        if (refuses == null) this.on = on
        return refuses
    }
    override fun hush() { calls += "hush"; on = null }
    override fun show(place: Place) { calls += "show:${place.coordinates}" }
}

class LauncherAirPodsFindTest {
    private val actions = FakeActions().also { it.bluetoothLit = true }
    private val store = FakeStore()
    private var now = 1_000_000L
    private val link = FakeAirPodsLink()
    private val finder = FakeAirPodsFinder()
    private val airPods = Quick.Of(Control.AIRPODS)
    private fun launcher(finder: AirPodsFinder? = this.finder) =
        Launcher(FakeSource(emptyList()), store, actions, FakeWidgets(), airPodsLink = link, airPodsFinder = finder, clock = { now }).also { it.refresh() }

    private fun onTheirScreen(finder: AirPodsFinder? = this.finder) = launcher(finder).also { it.runQuick(airPods) }

    @Test
    fun `opening their screen does not listen to the air until you ask to find them`() {
        val l = onTheirScreen()
        assertTrue(l.canSeekAirPods)
        assertNull(l.airPodsSearch)
        assertEquals(emptyList<String>(), finder.calls)
    }

    @Test
    fun `asking to find them starts listening, and each time they are heard the reading moves`() {
        val l = onTheirScreen()
        l.seekAirPods()
        assertEquals(listOf("listen"), finder.calls)
        assertNull(l.airPodsSearch!!.lead(l.now()))
        finder.on!!("AA", -58)
        now += 400
        finder.on!!("AA", -57)
        assertEquals(Near.CLOSE, l.airPodsSearch!!.lead(l.now())!!.near)
    }

    @Test
    fun `asking twice listens once`() {
        val l = onTheirScreen()
        l.seekAirPods()
        l.seekAirPods()
        assertEquals(listOf("listen"), finder.calls)
    }

    @Test
    fun `when the phone will not let vivac listen, it says why and no search starts`() {
        finder.refuses = "Permite a vivac la ubicación y vuelve a pulsar Buscar."
        val l = onTheirScreen()
        l.seekAirPods()
        assertNull(l.airPodsSearch)
        assertEquals("say:Permite a vivac la ubicación y vuelve a pulsar Buscar.", actions.calls.last())
    }

    @Test
    fun `stopping the search stops listening, and what arrives late is dropped`() {
        val l = onTheirScreen()
        l.seekAirPods()
        val late = finder.on!!
        l.stopSeekingAirPods()
        assertEquals(listOf("listen", "hush"), finder.calls)
        assertNull(l.airPodsSearch)
        late("AA", -50)
        assertNull(l.airPodsSearch)
        // Stopping what is not running asks nothing.
        l.stopSeekingAirPods()
        assertEquals(listOf("listen", "hush"), finder.calls)
    }

    @Test
    fun `leaving their screen, by Cerrar or because vivac left the front, stops listening`() {
        val l = onTheirScreen()
        l.seekAirPods()
        l.back()
        assertEquals("hush", finder.calls.last())
        assertNull(l.airPodsSearch)

        l.runQuick(airPods)
        l.seekAirPods()
        l.restAirPods()
        assertEquals("hush", finder.calls.last())
        assertNull(l.airPodsSearch)
    }

    @Test
    fun `Bluetooth going off stops the search`() {
        val l = onTheirScreen()
        l.seekAirPods()
        actions.bluetoothLit = false
        l.syncSwitches()
        assertEquals("hush", finder.calls.last())
        assertNull(l.airPodsSearch)
        assertEquals(Screen.AVISOS, l.screen)
    }

    @Test
    fun `trying the channel again does not stop a search under way`() {
        val l = onTheirScreen()
        l.seekAirPods()
        l.reachAirPods()
        assertEquals(listOf("listen"), finder.calls)
        assertEquals(AirPodsState.Reaching, l.airPods)
    }

    @Test
    fun `the last place they dropped off the phone is read when their screen opens, and shown on the map on request`() {
        val l = launcher()
        assertNull(l.airPodsPlace)
        l.showAirPodsPlace()
        assertEquals(emptyList<String>(), finder.calls)
        // Written meanwhile by the part of vivac that hears them drop off.
        val place = Place(39.862832, -4.027323, radius = 12, at = 900_000)
        store.put(mapOf(Launcher.KEY_AIRPODS_PLACE to Place.encode(place)))
        l.runQuick(airPods)
        assertEquals(place, l.airPodsPlace)
        l.showAirPodsPlace()
        assertEquals(listOf("show:39.862832,-4.027323"), finder.calls)
    }

    @Test
    fun `on a phone that cannot listen to the air, finding is not offered and asking does nothing`() {
        val l = onTheirScreen(finder = null)
        assertFalse(l.canSeekAirPods)
        l.seekAirPods()
        l.showAirPodsPlace()
        l.stopSeekingAirPods()
        assertNull(l.airPodsSearch)
    }
}
