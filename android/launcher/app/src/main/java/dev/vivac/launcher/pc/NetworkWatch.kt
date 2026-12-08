package dev.vivac.launcher.pc

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.BatteryManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/** Where the phone is connected, and when that changes. Nothing here wakes while nobody collects [changes]. */
interface NetworkWatch {
    fun current(): NetSnapshot
    /** The snapshot now, then each time it differs. */
    val changes: Flow<NetSnapshot>
}

/** A network that never changes: what tests and previews use. */
class FixedNetwork(private val snapshot: NetSnapshot) : NetworkWatch {
    override fun current() = snapshot
    override val changes: Flow<NetSnapshot> = kotlinx.coroutines.flow.flowOf(snapshot)
}

/**
 * Android's view: the default network's transport (no location, no phone permission) and whether USB data is connected,
 * from the sticky `USB_STATE` broadcast, or, if Android gives none, whether the phone is plugged into a USB port.
 */
class AndroidNetworkWatch(private val context: Context) : NetworkWatch {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)

    override fun current(): NetSnapshot {
        val caps = connectivity?.activeNetwork?.let { connectivity.getNetworkCapabilities(it) }
        return NetSnapshot(
            usb = usbConnected(context.registerReceiver(null, IntentFilter(USB_STATE))),
            wifi = caps?.let { it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || it.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) } ?: false,
            cell = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ?: false,
        )
    }

    private fun usbConnected(sticky: Intent?): Boolean {
        if (sticky != null) return sticky.getBooleanExtra("connected", false)
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        return (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) and BatteryManager.BATTERY_PLUGGED_USB != 0
    }

    override val changes: Flow<NetSnapshot> = callbackFlow {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { trySend(current()) }
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) { trySend(current()) }
            override fun onLost(network: Network) { trySend(current()) }
        }
        val usb = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { trySend(current()) }
        }
        // The sticky answer comes straight back, so registering with the receiver also gives the first snapshot below.
        ContextCompat.registerReceiver(context, usb, IntentFilter(USB_STATE), ContextCompat.RECEIVER_NOT_EXPORTED)
        connectivity?.registerDefaultNetworkCallback(callback)
        trySend(current())
        awaitClose {
            connectivity?.unregisterNetworkCallback(callback)
            context.unregisterReceiver(usb)
        }
    }.distinctUntilChanged()

    private companion object { const val USB_STATE = "android.hardware.usb.action.USB_STATE" }
}
