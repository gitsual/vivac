package dev.vivac.launcher.apps

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vivac.launcher.airpods.AirPodsEvent
import dev.vivac.launcher.airpods.AirPodsLink
import dev.vivac.launcher.airpods.AirPodsRefused
import dev.vivac.launcher.airpods.ListeningMode
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class AndroidAirPodsTest {
    private val activity: Activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val adapter: BluetoothAdapter = activity.getSystemService(BluetoothManager::class.java).adapter

    private class FakeLine : AirPodsLink {
        val calls = mutableListOf<String>()
        override fun reach(on: (AirPodsEvent) -> Unit) { calls += "reach" }
        override fun setMode(mode: ListeningMode) { calls += "mode:$mode" }
        override fun leave() { calls += "leave" }
    }

    private fun bond(vararg names: String) {
        val devices = names.mapIndexed { i, name ->
            adapter.getRemoteDevice("00:11:22:33:44:5$i").also { shadowOf(it).setName(name) }
        }
        shadowOf(adapter).setBondedDevices(devices.toSet())
    }

    @Test
    fun `without the nearby devices permission, reaching asks for it and touches nothing`() {
        val line = FakeLine()
        val events = mutableListOf<AirPodsEvent>()
        AndroidAirPods(activity, line).reach { events += it }
        assertEquals(listOf<AirPodsEvent>(AirPodsEvent.Lost("Permite a vivac el acceso a «Dispositivos cercanos» y pulsa Reintentar.")), events)
        assertArrayEquals(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), shadowOf(activity).lastRequestedPermission.requestedPermissions)
        assertEquals(emptyList<String>(), line.calls)
    }

    @Test
    fun `with the permission, everything goes to the line`() {
        shadowOf(activity).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        val line = FakeLine()
        val airPods = AndroidAirPods(activity, line)
        airPods.reach { }
        airPods.setMode(ListeningMode.ADAPTIVE)
        airPods.leave()
        assertEquals(listOf("reach", "mode:ADAPTIVE", "leave"), line.calls)
    }

    @Test
    fun `with no AirPods paired, the channel is refused with that reason`() {
        shadowOf(activity).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        bond("Coche", "Reloj")
        val refused = assertThrows(AirPodsRefused::class.java) { AndroidAirPods.open(activity) { } }
        assertEquals("No hay AirPods emparejados con este teléfono.", refused.why)
    }

    @Test
    fun `with AirPods paired, their channel opens after the phone is told to allow it`() {
        shadowOf(activity).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        bond("Coche", "AirPods Pro de Álvaro")
        var unlocked = 0
        val channel = AndroidAirPods.open(activity) { unlocked += 1 }
        assertEquals(1, unlocked)
        channel.output.write(byteArrayOf(1, 2, 3))
        channel.input.available()
        channel.close()
    }

    @Test
    fun `allowing the hidden call never throws, whatever the phone says`() {
        AndroidAirPods.unlock()
        assertTrue(true)
    }

    @Test
    fun `the real line is made without touching the AirPods`() {
        AndroidAirPods(activity).leave()
    }
}
