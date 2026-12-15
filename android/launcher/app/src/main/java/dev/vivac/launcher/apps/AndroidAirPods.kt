package dev.vivac.launcher.apps

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import dev.vivac.launcher.airpods.Aacp
import dev.vivac.launcher.airpods.AirPodsChannel
import dev.vivac.launcher.airpods.AirPodsEvent
import dev.vivac.launcher.airpods.AirPodsLink
import dev.vivac.launcher.airpods.AirPodsRefused
import dev.vivac.launcher.airpods.ChannelAirPods
import dev.vivac.launcher.airpods.ListeningMode
import org.lsposed.hiddenapibypass.HiddenApiBypass

private const val REQ_NEARBY = 7020

/**
 * The real line to the AirPods: their L2CAP channel over classic Bluetooth, on the pair already connected to
 * the phone. Asks for the nearby-devices permission the first time you reach for them; does nothing before that.
 */
class AndroidAirPods(
    private val activity: Activity,
    private val line: AirPodsLink = ChannelAirPods({ open(activity) }, post = { Handler(Looper.getMainLooper()).post(it) }),
) : AirPodsLink {
    override fun reach(on: (AirPodsEvent) -> Unit) {
        if (activity.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            activity.requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), REQ_NEARBY)
            on(AirPodsEvent.Lost("Permite a vivac el acceso a «Dispositivos cercanos» y pulsa Reintentar."))
            return
        }
        line.reach(on)
    }

    override fun setMode(mode: ListeningMode) = line.setMode(mode)

    override fun leave() = line.leave()

    companion object {
        /**
         * Android keeps classic L2CAP sockets out of the public API (it offers RFCOMM and Bluetooth LE only), and
         * the AirPods speak on nothing else: this lifts the bar for Bluetooth's classes, in this process alone.
         */
        internal fun unlock() {
            runCatching { HiddenApiBypass.addHiddenApiExemptions("Landroid/bluetooth/") }
        }

        /** Opens the channel to the paired AirPods; blocks while it connects. Needs the nearby-devices permission. */
        @android.annotation.SuppressLint("MissingPermission")
        internal fun open(context: Context, unlock: () -> Unit = ::unlock): AirPodsChannel {
            val paired = context.getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices.orEmpty()
            val airPods = paired.firstOrNull { it.name?.contains("AirPods") == true }
                ?: throw AirPodsRefused("No hay AirPods emparejados con este teléfono.")
            unlock()
            val socket = BluetoothDevice::class.java.getMethod("createL2capSocket", Int::class.javaPrimitiveType).invoke(airPods, Aacp.PSM) as BluetoothSocket
            socket.connect()
            return object : AirPodsChannel {
                override val input = socket.inputStream
                override val output = socket.outputStream
                override fun close() = socket.close()
            }
        }
    }
}
