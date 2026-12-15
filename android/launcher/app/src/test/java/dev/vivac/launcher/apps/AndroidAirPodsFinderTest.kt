package dev.vivac.launcher.apps

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanRecord
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vivac.launcher.airpods.Place
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class AndroidAirPodsFinderTest {
    private val activity: Activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val adapter: BluetoothAdapter = activity.getSystemService(BluetoothManager::class.java).adapter
    private val scanner = adapter.bluetoothLeScanner
    private val heard = mutableListOf<String>()

    private class FakeEyes(var blind: String? = null) : Eyes {
        val calls = mutableListOf<String>()
        var on: ((dev.vivac.launcher.airpods.Pose) -> Unit)? = null
        override fun open(on: (dev.vivac.launcher.airpods.Pose) -> Unit): String? { calls += "open"; this.on = on; return blind }
        override fun close() { calls += "close" }
    }

    private val eyes = FakeEyes()
    private val journal = java.io.File(activity.cacheDir, "search.csv")
    private fun finder(scanner: (() -> android.bluetooth.le.BluetoothLeScanner?)? = null, isAirPods: (android.media.AudioDeviceInfo) -> Boolean = { false }) =
        if (scanner == null) AndroidAirPodsFinder(activity, isAirPods = isAirPods, eyes = eyes, journal = journal)
        else AndroidAirPodsFinder(activity, scanner, isAirPods, eyes, journal)

    private fun allow() = shadowOf(activity).grantPermissions(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.ACCESS_FINE_LOCATION)

    /** A broadcast as the radio hands it over: Apple's manufacturer data [apple] (hex), or none at all. */
    private fun broadcast(address: String, rssi: Int, apple: String?): ScanResult {
        val data = apple?.split(" ")?.map { it.toInt(16).toByte() }.orEmpty()
        val raw = if (apple == null) byteArrayOf(2, 1, 6) else byteArrayOf((data.size + 3).toByte(), 0xFF.toByte(), 0x4C, 0x00) + data
        val record = ScanRecord::class.java.getMethod("parseFromBytes", ByteArray::class.java).invoke(null, raw) as ScanRecord
        return ScanResult(adapter.getRemoteDevice(address), 0, 1, 0, 0, 0, rssi, 0, record, 0)
    }

    private val airPod = "07 19 01 36 20 00 F9 8F 11 00 04 30 3E 00 00 00 00 00 00 00 00 00 00 00 00 00 00"

    @Test
    fun `without the permissions, listening asks for them, says why, and scans nothing`() {
        val why = finder().listen { part, rssi -> heard += "$part:$rssi" }
        assertEquals("Permite a vivac «Dispositivos cercanos» y la ubicación, y vuelve a pulsar Buscar.", why)
        assertArrayEquals(arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.ACCESS_FINE_LOCATION), shadowOf(activity).lastRequestedPermission.requestedPermissions)
        assertTrue(shadowOf(scanner).scanCallbacks.isEmpty())
    }

    @Test
    fun `with them, it scans fast for Apple's near broadcasts and passes on only AirPods`() {
        allow()
        assertNull(finder().listen { part, rssi -> heard += "$part:$rssi" })
        val scan = shadowOf(scanner).activeScans.single()
        assertEquals(ScanSettings.SCAN_MODE_LOW_LATENCY, scan.scanSettings()!!.scanMode)
        assertEquals(0x004C, scan.scanFilters()!!.single().manufacturerId)
        val callback: ScanCallback = shadowOf(scanner).scanCallbacks.single()
        callback.onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, broadcast("00:11:22:33:44:55", -58, airPod))
        // Apple's, but not AirPods; and something with no manufacturer data at all.
        callback.onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, broadcast("00:11:22:33:44:56", -40, "12 02 00 03"))
        callback.onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, broadcast("00:11:22:33:44:57", -40, null))
        // The left one speaks too, from another address.
        callback.onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, broadcast("00:11:22:33:44:58", -70, airPod.replace("36 20 00", "36 20 20")))
        assertEquals(listOf("RIGHT:-58", "LEFT:-70"), heard)
    }

    @Test
    fun `hushing stops the scan, and hushing again asks nothing`() {
        allow()
        val finder = finder()
        finder.listen { _, _ -> }
        finder.hush()
        assertTrue(shadowOf(scanner).scanCallbacks.isEmpty())
        finder.hush()
    }

    @Test
    fun `with the radio not ready it says so`() {
        allow()
        val finder = finder(scanner = { null })
        assertEquals("El Bluetooth no está listo para buscar.", finder.listen { _, _ -> })
        finder.hush()
    }

    @Test
    fun `the last place opens on the phone's map as a pin`() {
        finder().show(Place(39.862832, -4.027323, radius = 12, at = 0))
        val sent = shadowOf(activity).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, sent.action)
        assertEquals("geo:39.862832,-4.027323?q=39.862832,-4.027323(AirPods)", sent.dataString)
    }

    private val audio = activity.getSystemService(android.media.AudioManager::class.java)

    private fun outputs(vararg types: Int) =
        shadowOf(audio).setOutputDevices(types.map { org.robolectric.shadows.AudioDeviceInfoBuilder.newBuilder().setType(it).build() })

    @Test
    fun `with the AirPods not connected for sound, it says they cannot sound and touches nothing`() {
        outputs(android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
        audio.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, 3, 0)
        // Some other Bluetooth speaker is not them.
        val finder = finder()
        assertEquals("Los AirPods no están conectados al teléfono: solo pueden sonar fuera del estuche.", finder.ring())
        assertEquals(3, audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC))
        finder.quiet()
    }

    @Test
    fun `the phone tells the AirPods from other outputs by their name`() {
        outputs(android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
        // The test phone's output has no name at all: not AirPods.
        assertEquals("Los AirPods no están conectados al teléfono: solo pueden sonar fuera del estuche.", AndroidAirPodsFinder(activity, eyes = eyes, journal = null).ring())
    }

    @Test
    fun `connected, the call sounds with the media volume full, and stopping it puts the volume back`() {
        outputs(android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
        audio.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, 3, 0)
        val finder = finder(isAirPods = { true })
        assertNull(finder.ring())
        assertEquals(audio.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC), audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC))
        // The loudness climbs for a few seconds and then nothing more is scheduled.
        shadowOf(android.os.Looper.getMainLooper()).idleFor(6, java.util.concurrent.TimeUnit.SECONDS)
        finder.quiet()
        assertEquals(3, audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC))
        finder.quiet()
    }

    @Test
    fun `stopping while the loudness is still climbing stops the climb too`() {
        outputs(android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
        val finder = finder(isAirPods = { true })
        finder.ring()
        shadowOf(android.os.Looper.getMainLooper()).idleFor(1, java.util.concurrent.TimeUnit.SECONDS)
        finder.quiet()
        shadowOf(android.os.Looper.getMainLooper()).idleFor(6, java.util.concurrent.TimeUnit.SECONDS)
    }

    @Test
    fun `without the camera permission, placing asks for it, says why, and opens nothing`() {
        val why = finder().watch { }
        assertEquals("Permite a vivac la cámara y vuelve a pulsar Situar: con ella el móvil sabe dónde está.", why)
        assertArrayEquals(arrayOf(Manifest.permission.CAMERA), shadowOf(activity).lastRequestedPermission.requestedPermissions)
        assertEquals(emptyList<String>(), eyes.calls)
    }

    @Test
    fun `with it, the phone's poses are passed on, and resting closes the eyes`() {
        shadowOf(activity).grantPermissions(Manifest.permission.CAMERA)
        val finder = finder()
        val poses = mutableListOf<dev.vivac.launcher.airpods.Pose>()
        assertNull(finder.watch { poses += it })
        val pose = dev.vivac.launcher.airpods.Pose(dev.vivac.launcher.airpods.Spot(1.0, 1.2, -0.5), 1.0, 0.0)
        eyes.on!!(pose)
        assertEquals(listOf(pose), poses)
        finder.rest()
        assertEquals(listOf("open", "close"), eyes.calls)
    }

    @Test
    fun `when the eyes cannot open, their reason is the answer`() {
        shadowOf(activity).grantPermissions(Manifest.permission.CAMERA)
        eyes.blind = "Este teléfono no puede."
        assertEquals("Este teléfono no puede.", finder().watch { })
    }

    @Test
    fun `a search is written down, what was heard and the walk, for the computer to read`() {
        allow()
        shadowOf(activity).grantPermissions(Manifest.permission.CAMERA)
        val finder = finder()
        finder.listen { _, _ -> }
        finder.watch { }
        shadowOf(scanner).scanCallbacks.single().onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, broadcast("00:11:22:33:44:55", -58, airPod))
        eyes.on!!(dev.vivac.launcher.airpods.Pose(dev.vivac.launcher.airpods.Spot(1.0, 1.25, -0.5), 1.0, 0.0))
        finder.hush()
        val lines = journal.readLines().map { it.substringAfter(',') }
        assertEquals(listOf("A,44:55,-58,$airPod", "P,1.000,1.250,-0.500,1.000,0.000"), lines)
        // The next search starts the journal afresh; a pose with no search under way is not written.
        finder.listen { _, _ -> }
        finder.hush()
        eyes.on!!(dev.vivac.launcher.airpods.Pose(dev.vivac.launcher.airpods.Spot(0.0, 0.0, 0.0), 1.0, 0.0))
        assertEquals(emptyList<String>(), journal.readLines())
    }
}
