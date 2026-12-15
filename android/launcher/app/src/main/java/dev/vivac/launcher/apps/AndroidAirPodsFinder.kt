package dev.vivac.launcher.apps

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import dev.vivac.launcher.airpods.AirPodsFinder
import dev.vivac.launcher.airpods.Beacon
import dev.vivac.launcher.airpods.Place

private const val REQ_FIND = 7021
private const val APPLE = 0x004C

/**
 * The real air: a Bluetooth LE scan for what AirPods broadcast, running only between [listen] and [hush], and
 * the phone's map. Android hands scan results only to apps allowed the location, so it asks for that too.
 */
class AndroidAirPodsFinder(
    private val activity: Activity,
    private val scanner: () -> BluetoothLeScanner? = { activity.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner },
) : AirPodsFinder {
    private var scan: ScanCallback? = null

    @android.annotation.SuppressLint("MissingPermission")
    override fun listen(on: (from: String, rssi: Int) -> Unit): String? {
        val needed = arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.ACCESS_FINE_LOCATION)
        if (needed.any { activity.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) {
            activity.requestPermissions(needed, REQ_FIND)
            return "Permite a vivac «Dispositivos cercanos» y la ubicación, y vuelve a pulsar Buscar."
        }
        val air = scanner() ?: return "El Bluetooth no está listo para buscar."
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val data = result.scanRecord?.getManufacturerSpecificData(APPLE) ?: return
                if (Beacon.model(data) != null) on(result.device.address, result.rssi)
            }
        }
        // Only Apple's "near" broadcasts, as fast as the radio gives them: this runs while you are looking.
        val nearby = ScanFilter.Builder().setManufacturerData(APPLE, byteArrayOf(0x07), byteArrayOf(0xFF.toByte())).build()
        air.startScan(listOf(nearby), ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), callback)
        scan = callback
        return null
    }

    @android.annotation.SuppressLint("MissingPermission")
    override fun hush() {
        scan?.let { scanner()?.stopScan(it) }
        scan = null
    }

    override fun show(place: Place) {
        val pin = Uri.parse("geo:${place.coordinates}?q=${place.coordinates}(AirPods)")
        runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, pin)) }
    }
}
