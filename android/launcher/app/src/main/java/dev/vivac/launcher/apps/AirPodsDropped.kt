package dev.vivac.launcher.apps

import android.Manifest
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import dev.vivac.launcher.airpods.Place
import dev.vivac.launcher.core.Launcher
import kotlin.math.roundToInt

/** How long the phone gets to say where it is before vivac settles for the last place it knew. */
private const val PATIENCE_MS = 8_000L

/**
 * Hears the AirPods drop off the phone (Android says so by itself; vivac asks nothing of them) and notes where
 * the phone was: their last place. Does nothing unless vivac is allowed the location at all times.
 */
class AirPodsDropped : BroadcastReceiver() {
    @android.annotation.SuppressLint("MissingPermission")
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != BluetoothDevice.ACTION_ACL_DISCONNECTED) return
        val allowed = listOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            .all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        if (!allowed) return
        @Suppress("DEPRECATION")
        val device: BluetoothDevice? = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        if (device?.name?.contains("AirPods") != true) return
        val where = context.getSystemService(LocationManager::class.java) ?: return
        val pending = goAsync()
        val giveUp = CancellationSignal()
        var settled = false
        fun settle(found: Location?) {
            if (settled) return
            settled = true
            (found ?: where.getLastKnownLocation(LocationManager.FUSED_PROVIDER))?.let { note(context, it) }
            pending?.finish()
        }
        where.getCurrentLocation(LocationManager.FUSED_PROVIDER, giveUp, context.mainExecutor) { settle(it) }
        Handler(Looper.getMainLooper()).postDelayed({ giveUp.cancel(); settle(null) }, PATIENCE_MS)
    }

    private fun note(context: Context, at: Location) {
        val place = Place(at.latitude, at.longitude, radius = at.accuracy.roundToInt().coerceAtLeast(1), at = System.currentTimeMillis())
        context.getSharedPreferences("home", Context.MODE_PRIVATE).edit().putString(Launcher.KEY_AIRPODS_PLACE, Place.encode(place)).apply()
    }
}
