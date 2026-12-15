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
        val why = AndroidAirPodsFinder(activity).listen { from, rssi -> heard += "$from:$rssi" }
        assertEquals("Permite a vivac «Dispositivos cercanos» y la ubicación, y vuelve a pulsar Buscar.", why)
        assertArrayEquals(arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.ACCESS_FINE_LOCATION), shadowOf(activity).lastRequestedPermission.requestedPermissions)
        assertTrue(shadowOf(scanner).scanCallbacks.isEmpty())
    }

    @Test
    fun `with them, it scans fast for Apple's near broadcasts and passes on only AirPods`() {
        allow()
        assertNull(AndroidAirPodsFinder(activity).listen { from, rssi -> heard += "$from:$rssi" })
        val scan = shadowOf(scanner).activeScans.single()
        assertEquals(ScanSettings.SCAN_MODE_LOW_LATENCY, scan.scanSettings()!!.scanMode)
        assertEquals(0x004C, scan.scanFilters()!!.single().manufacturerId)
        val callback: ScanCallback = shadowOf(scanner).scanCallbacks.single()
        callback.onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, broadcast("00:11:22:33:44:55", -58, airPod))
        // Apple's, but not AirPods; and something with no manufacturer data at all.
        callback.onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, broadcast("00:11:22:33:44:56", -40, "12 02 00 03"))
        callback.onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, broadcast("00:11:22:33:44:57", -40, null))
        assertEquals(listOf("00:11:22:33:44:55:-58"), heard)
    }

    @Test
    fun `hushing stops the scan, and hushing again asks nothing`() {
        allow()
        val finder = AndroidAirPodsFinder(activity)
        finder.listen { _, _ -> }
        finder.hush()
        assertTrue(shadowOf(scanner).scanCallbacks.isEmpty())
        finder.hush()
    }

    @Test
    fun `with the radio not ready it says so`() {
        allow()
        val finder = AndroidAirPodsFinder(activity, scanner = { null })
        assertEquals("El Bluetooth no está listo para buscar.", finder.listen { _, _ -> })
        finder.hush()
    }

    @Test
    fun `the last place opens on the phone's map as a pin`() {
        AndroidAirPodsFinder(activity).show(Place(39.862832, -4.027323, radius = 12, at = 0))
        val sent = shadowOf(activity).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, sent.action)
        assertEquals("geo:39.862832,-4.027323?q=39.862832,-4.027323(AirPods)", sent.dataString)
    }
}
