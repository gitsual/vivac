package dev.vivac.launcher.apps

import android.Manifest
import android.app.Application
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vivac.launcher.airpods.Place
import dev.vivac.launcher.core.Launcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class AirPodsDroppedTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val where = app.getSystemService(LocationManager::class.java)
    private val all = arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_BACKGROUND_LOCATION)

    private fun dropped(name: String?, action: String = BluetoothDevice.ACTION_ACL_DISCONNECTED) = Intent(action).apply {
        if (name != null) {
            val device = app.getSystemService(BluetoothManager::class.java).adapter.getRemoteDevice("00:11:22:33:44:55")
            shadowOf(device).setName(name)
            putExtra(BluetoothDevice.EXTRA_DEVICE, device)
        }
    }

    private fun fix(lat: Double, lon: Double, accuracy: Float) = Location(LocationManager.FUSED_PROVIDER).apply {
        latitude = lat; longitude = lon; this.accuracy = accuracy; time = System.currentTimeMillis()
    }

    private fun noted(): Place? = Place.decode(app.getSharedPreferences("home", Context.MODE_PRIVATE).getString(Launcher.KEY_AIRPODS_PLACE, null))

    private fun ready() {
        shadowOf(app).grantPermissions(*all)
        shadowOf(where).setProviderEnabled(LocationManager.FUSED_PROVIDER, true)
    }

    @Test
    fun `when the AirPods drop off, where the phone is becomes their last place`() {
        ready()
        AirPodsDropped().onReceive(app, dropped("AirPods Pro de Álvaro"))
        shadowOf(where).simulateLocation(fix(39.862832, -4.027323, accuracy = 11.6f))
        shadowOf(Looper.getMainLooper()).idle()
        val place = noted()!!
        assertEquals("39.862832,-4.027323", place.coordinates)
        assertEquals(12, place.radius)
        // The wait running out afterwards changes nothing.
        shadowOf(Looper.getMainLooper()).idleFor(9, TimeUnit.SECONDS)
        assertEquals(place, noted())
    }

    @Test
    fun `when the phone does not say where it is in time, the last place it knew is used`() {
        ready()
        shadowOf(where).setLastKnownLocation(LocationManager.FUSED_PROVIDER, fix(40.0, -3.5, accuracy = 0.2f))
        AirPodsDropped().onReceive(app, dropped("AirPods"))
        assertNull(noted())
        shadowOf(Looper.getMainLooper()).idleFor(9, TimeUnit.SECONDS)
        assertEquals("40.0,-3.5", noted()!!.coordinates)
        assertEquals(1, noted()!!.radius)
    }

    @Test
    fun `with no place known at all, nothing is noted`() {
        ready()
        AirPodsDropped().onReceive(app, dropped("AirPods"))
        shadowOf(Looper.getMainLooper()).idleFor(9, TimeUnit.SECONDS)
        assertNull(noted())
    }

    @Test
    fun `anything else dropping off, or any other news, is ignored`() {
        ready()
        AirPodsDropped().onReceive(app, dropped("JBL Flip"))
        AirPodsDropped().onReceive(app, dropped(null))
        AirPodsDropped().onReceive(app, dropped("AirPods", action = BluetoothDevice.ACTION_ACL_CONNECTED))
        shadowOf(where).simulateLocation(fix(1.0, 1.0, accuracy = 5f))
        shadowOf(Looper.getMainLooper()).idleFor(9, TimeUnit.SECONDS)
        assertNull(noted())
    }

    @Test
    fun `without leave to know the place at all times, nothing is asked or noted`() {
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.ACCESS_FINE_LOCATION)
        shadowOf(where).setProviderEnabled(LocationManager.FUSED_PROVIDER, true)
        shadowOf(where).setLastKnownLocation(LocationManager.FUSED_PROVIDER, fix(40.0, -3.5, accuracy = 5f))
        AirPodsDropped().onReceive(app, dropped("AirPods"))
        shadowOf(Looper.getMainLooper()).idleFor(9, TimeUnit.SECONDS)
        assertNull(noted())
    }
}
