package dev.vivac.launcher.core

import dev.vivac.launcher.airpods.AirPodsFinder
import dev.vivac.launcher.airpods.AirPodsState
import dev.vivac.launcher.airpods.Near
import dev.vivac.launcher.airpods.Part
import dev.vivac.launcher.airpods.Pose
import dev.vivac.launcher.airpods.Spot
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
    var on: ((Part, Int) -> Unit)? = null
    var blind: String? = null
    var onPose: ((dev.vivac.launcher.airpods.Pose) -> Unit)? = null
    override fun watch(on: (dev.vivac.launcher.airpods.Pose) -> Unit): String? { calls += "watch"; if (blind == null) onPose = on; return blind }
    override fun rest() { calls += "rest"; onPose = null }
    override fun listen(on: (Part, Int) -> Unit): String? {
        calls += "listen"
        if (refuses == null) this.on = on
        return refuses
    }
    override fun hush() { calls += "hush"; on = null }
    override fun show(place: Place) { calls += "show:${place.coordinates}" }
    var mute: String? = null
    override fun ring(): String? { calls += "ring"; return mute }
    override fun quiet() { calls += "quiet" }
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
        assertNull(l.airPodsSearch!!.trail(Part.LEFT, l.now()))
        finder.on!!(Part.LEFT, -58)
        now += 400
        finder.on!!(Part.LEFT, -57)
        assertEquals(Near.CLOSE, l.airPodsSearch!!.trail(Part.LEFT, l.now())!!.near)
        assertNull(l.airPodsSearch!!.trail(Part.RIGHT, l.now()))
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
        late(Part.LEFT, -50)
        assertNull(l.airPodsSearch)
        // Stopping what is not running asks nothing.
        l.stopSeekingAirPods()
        assertEquals(listOf("listen", "hush"), finder.calls)
    }

    @Test
    fun `from the search, Cerrar or Back goes back to their screen, and from there out to the shade`() {
        val l = onTheirScreen()
        l.seekAirPods()
        assertTrue(l.back())
        assertEquals("hush", finder.calls.last())
        assertNull(l.airPodsSearch)
        assertEquals(Screen.AIRPODS, l.screen)
        // The channel to them is still the one that was open: only the search ended.
        assertEquals(listOf("reach"), link.calls)
        assertTrue(l.back())
        assertEquals(Screen.AVISOS, l.screen)
        assertEquals("leave", link.calls.last())
    }

    @Test
    fun `vivac leaving the front stops listening and closes their screen`() {
        val l = onTheirScreen()
        l.seekAirPods()
        l.restAirPods()
        assertEquals("hush", finder.calls.last())
        assertNull(l.airPodsSearch)
        assertEquals(Screen.AVISOS, l.screen)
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

    @Test
    fun `asking them to sound plays the call once, and stopping it stops it`() {
        val l = onTheirScreen()
        l.ringAirPods()
        l.ringAirPods()
        assertEquals(listOf("ring"), finder.calls)
        assertTrue(l.airPodsRinging)
        l.quietAirPods()
        l.quietAirPods()
        assertEquals(listOf("ring", "quiet"), finder.calls)
        assertFalse(l.airPodsRinging)
    }

    @Test
    fun `when they cannot sound it says why`() {
        finder.mute = "Los AirPods no están conectados al teléfono."
        val l = onTheirScreen()
        l.ringAirPods()
        assertFalse(l.airPodsRinging)
        assertEquals("say:Los AirPods no están conectados al teléfono.", actions.calls.last())
    }

    @Test
    fun `the call is never played into an ear`() {
        val l = onTheirScreen()
        link.on!!(dev.vivac.launcher.airpods.AirPodsEvent.Linked)
        link.on!!(dev.vivac.launcher.airpods.AirPodsEvent.Heard(dev.vivac.launcher.airpods.Said.Ears(listOf(dev.vivac.launcher.airpods.Ear.IN, dev.vivac.launcher.airpods.Ear.OUT))))
        l.ringAirPods()
        assertEquals(emptyList<String>(), finder.calls)
        assertEquals("say:Tienes un auricular puesto: quítatelo antes de hacerlos sonar.", actions.calls.last())
        // Out of the ear, it sounds.
        link.on!!(dev.vivac.launcher.airpods.AirPodsEvent.Heard(dev.vivac.launcher.airpods.Said.Ears(listOf(dev.vivac.launcher.airpods.Ear.OUT, dev.vivac.launcher.airpods.Ear.CASE))))
        l.ringAirPods()
        assertEquals(listOf("ring"), finder.calls)
    }

    @Test
    fun `leaving their screen, vivac leaving the front or Bluetooth going off all stop the call`() {
        val l = onTheirScreen()
        l.ringAirPods()
        l.back()
        assertEquals("quiet", finder.calls.last())

        l.runQuick(airPods)
        l.ringAirPods()
        l.restAirPods()
        assertEquals(2, finder.calls.count { it == "quiet" })

        l.runQuick(airPods)
        l.ringAirPods()
        actions.bluetoothLit = false
        l.syncSwitches()
        assertEquals(3, finder.calls.count { it == "quiet" })
        assertFalse(l.airPodsRinging)
    }

    @Test
    fun `on a phone that cannot, asking them to sound does nothing`() {
        val l = onTheirScreen(finder = null)
        l.ringAirPods()
        l.quietAirPods()
        assertFalse(l.airPodsRinging)
    }

    private fun pose(x: Double, y: Double = 1.2, z: Double = 0.0) = Pose(Spot(x, y, z), fx = 1.0, fz = 0.0)

    @Test
    fun `placing one of them needs a search under way, and starts following the phone`() {
        val l = onTheirScreen()
        l.locateAirPod(Part.LEFT)
        assertEquals(emptyList<String>(), finder.calls)
        l.seekAirPods()
        l.locateAirPod(Part.LEFT)
        assertEquals(listOf("listen", "watch"), finder.calls)
        assertEquals(Part.LEFT, l.airPodsLocating!!.part)
        assertNull(l.airPodsLocating!!.pose)
    }

    @Test
    fun `while placing, each time that AirPod is heard the reading is noted where the phone is`() {
        val l = onTheirScreen()
        l.seekAirPods()
        l.locateAirPod(Part.LEFT)
        // Heard before the phone knows where it is: not noted.
        finder.on!!(Part.LEFT, -60)
        assertEquals(0, l.airPodsLocating!!.survey.readings)
        finder.onPose!!(pose(0.0))
        finder.on!!(Part.LEFT, -60)
        // The other one speaking is not this one's reading.
        finder.on!!(Part.RIGHT, -40)
        finder.onPose!!(pose(1.0))
        finder.on!!(Part.LEFT, -55)
        assertEquals(2, l.airPodsLocating!!.survey.readings)
        assertEquals(2, l.airPodsLocating!!.survey.places)
        assertEquals(pose(1.0), l.airPodsLocating!!.pose)
    }

    @Test
    fun `a long enough walk gives a fix, and it is kept`() {
        val l = onTheirScreen()
        l.seekAirPods()
        l.locateAirPod(Part.RIGHT)
        val source = Spot(2.0, 0.3, 1.0)
        for (i in 0 until 240) {
            val t = i / 240.0
            val at = Spot(4 * t, 1.2 + 0.5 * kotlin.math.sin(t * 30), 3 * kotlin.math.sin(t * 6))
            finder.onPose!!(Pose(at, 1.0, 0.0))
            finder.on!!(Part.RIGHT, (-55 - 22 * kotlin.math.log10(at.distance(source).coerceAtLeast(0.2))).toInt())
        }
        val fix = l.airPodsLocating!!.fix!!
        assertTrue("missed by ${fix.spot.distance(source)}", fix.spot.distance(source) < 1.0)
    }

    @Test
    fun `when the phone cannot follow itself it says why and nothing is placed`() {
        finder.blind = "Permite a vivac la cámara y vuelve a pulsar Situar."
        val l = onTheirScreen()
        l.seekAirPods()
        l.locateAirPod(Part.LEFT)
        assertNull(l.airPodsLocating)
        assertEquals("say:Permite a vivac la cámara y vuelve a pulsar Situar.", actions.calls.last())
    }

    @Test
    fun `back steps out of placing, then out of the search, then out of their screen`() {
        val l = onTheirScreen()
        l.seekAirPods()
        l.locateAirPod(Part.LEFT)
        assertTrue(l.back())
        assertEquals("rest", finder.calls.last())
        assertNull(l.airPodsLocating)
        assertTrue(l.airPodsSearch != null)
        assertTrue(l.back())
        assertNull(l.airPodsSearch)
        assertEquals(Screen.AIRPODS, l.screen)
    }

    @Test
    fun `stopping the search stops placing too, and placing another one lets go of the first`() {
        val l = onTheirScreen()
        l.seekAirPods()
        l.locateAirPod(Part.LEFT)
        l.locateAirPod(Part.RIGHT)
        assertEquals(listOf("listen", "watch", "rest", "watch"), finder.calls)
        assertEquals(Part.RIGHT, l.airPodsLocating!!.part)
        l.stopSeekingAirPods()
        assertEquals(listOf("rest", "hush"), finder.calls.takeLast(2))
        assertNull(l.airPodsLocating)
        // A pose arriving late changes nothing.
        l.stopLocatingAirPod()
        assertNull(l.airPodsLocating)
    }

    @Test
    fun `on a phone that cannot, placing does nothing`() {
        val l = onTheirScreen(finder = null)
        l.locateAirPod(Part.LEFT)
        assertNull(l.airPodsLocating)
    }
}
