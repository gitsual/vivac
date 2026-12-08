package dev.vivac.launcher.pc

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowNetworkCapabilities

@RunWith(AndroidJUnit4::class)
class NetworkWatchTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val cm = context.getSystemService(ConnectivityManager::class.java)
    private val watch = AndroidNetworkWatch(context)

    private fun caps(vararg transports: Int): NetworkCapabilities =
        ShadowNetworkCapabilities.newInstance().also { c -> transports.forEach { shadowOf(c).addTransportType(it) } }

    /** Makes [transports] the phone's default network, as Android would report it. */
    private fun connect(vararg transports: Int): Network {
        val net = cm.activeNetwork ?: error("no default network in the shadow")
        shadowOf(cm).setNetworkCapabilities(net, caps(*transports))
        return net
    }

    private fun usb(connected: Boolean) = context.sendStickyBroadcast(
        Intent("android.hardware.usb.action.USB_STATE").putExtra("connected", connected),
    )

    @Test
    fun `nothing connected reads as nothing`() {
        connect()
        assertEquals(NetSnapshot(), watch.current())
    }

    @Test
    fun `Wi-Fi, Ethernet and cellular are told apart, a VPN over Wi-Fi still counts as Wi-Fi`() {
        connect(NetworkCapabilities.TRANSPORT_WIFI)
        assertEquals(NetSnapshot(wifi = true), watch.current())
        connect(NetworkCapabilities.TRANSPORT_ETHERNET)
        assertEquals(NetSnapshot(wifi = true), watch.current())
        connect(NetworkCapabilities.TRANSPORT_CELLULAR)
        assertEquals(NetSnapshot(cell = true), watch.current())
        connect(NetworkCapabilities.TRANSPORT_VPN, NetworkCapabilities.TRANSPORT_WIFI)
        assertEquals(NetSnapshot(wifi = true), watch.current())
    }

    @Test
    fun `the cable counts only while USB data is connected, from the sticky broadcast`() {
        usb(true)
        assertEquals(true, watch.current().usb)
        usb(false)
        assertEquals(false, watch.current().usb)
    }

    @Test
    fun `without a USB broadcast, being plugged into a USB port is the fallback`() {
        context.sendStickyBroadcast(Intent(Intent.ACTION_BATTERY_CHANGED).putExtra("plugged", android.os.BatteryManager.BATTERY_PLUGGED_USB))
        assertEquals(true, watch.current().usb)
        context.sendStickyBroadcast(Intent(Intent.ACTION_BATTERY_CHANGED).putExtra("plugged", android.os.BatteryManager.BATTERY_PLUGGED_AC))
        assertEquals(false, watch.current().usb)
    }

    @Test
    fun `a change of network or a cable in or out is a new snapshot on the flow`() = runBlocking {
        val net = connect(NetworkCapabilities.TRANSPORT_CELLULAR)
        val seen = mutableListOf<NetSnapshot>()
        val job = launch(kotlinx.coroutines.Dispatchers.Default) { watch.changes.collect { seen += it } }
        withTimeout(5000) { while (seen.isEmpty()) kotlinx.coroutines.delay(5) }
        assertEquals(NetSnapshot(cell = true), seen.first())
        shadowOf(cm).setNetworkCapabilities(net, caps(NetworkCapabilities.TRANSPORT_WIFI))
        shadowOf(cm).networkCallbacks.forEach { it.onCapabilitiesChanged(net, caps(NetworkCapabilities.TRANSPORT_WIFI)) }
        withTimeout(5000) { while (seen.last() != NetSnapshot(wifi = true)) kotlinx.coroutines.delay(5) }
        shadowOf(cm).networkCallbacks.forEach { it.onLost(net) }
        shadowOf(cm).networkCallbacks.forEach { it.onAvailable(net) }
        usb(true)
        withTimeout(5000) { while (seen.last() != NetSnapshot(usb = true, wifi = true)) { shadowOf(android.os.Looper.getMainLooper()).idle(); kotlinx.coroutines.delay(5) } }
        job.cancelAndJoin()
        assertEquals(0, shadowOf(cm).networkCallbacks.size)
    }
}
