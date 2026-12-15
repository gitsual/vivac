package dev.vivac.launcher.apps

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.view.WindowManager
import androidx.test.core.app.ApplicationProvider
import dev.vivac.launcher.core.Launcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowWindowManagerImpl
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
class OwnBarTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val windows get() = (shadowOf(app.getSystemService(WindowManager::class.java)) as ShadowWindowManagerImpl).views

    @Test
    fun `the bar is one window over Android's, as tall as it, that touches pass through`() {
        var android = true to 90
        val bar = OwnBar(app, { android })
        bar.follow()
        bar.hide()
        assertFalse(bar.shown)
        bar.show()
        bar.show()
        assertTrue(bar.shown)
        assertEquals(1, windows.size)
        val params = windows.single().layoutParams as WindowManager.LayoutParams
        assertEquals(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, params.type)
        assertTrue(params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE != 0)
        assertEquals(90, params.height)
        assertTrue(bar.covering)
        android = false to 0
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(600))
        assertFalse("a full-screen app hides Android's bar, and vivac's with it", bar.covering)
        assertEquals(90, (windows.single().layoutParams as WindowManager.LayoutParams).height)
        app.sendBroadcast(Intent(Intent.ACTION_TIME_TICK))
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(Regex("\\d\\d:\\d\\d").matches(bar.hour))
        bar.hide()
        assertEquals(0, windows.size)
        OwnBar(app).apply { show(); hide() }
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun `the service shows the bar only while you have chosen it and the phone is unlocked`() {
        val prefs = app.getSharedPreferences("home", Context.MODE_PRIVATE)
        val keyguard = shadowOf(app.getSystemService(android.app.KeyguardManager::class.java))
        val service = org.robolectric.Robolectric.setupService(LockService::class.java)
        ReflectionHelpers.callInstanceMethod<Unit>(service, "onServiceConnected")
        assertEquals(0, windows.size)
        prefs.edit().putString(Launcher.KEY_OWN_SHADE, "1").commit()
        prefs.edit().putString("other", "1").commit()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, windows.size)
        keyguard.setKeyguardLocked(true)
        app.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0, windows.size)
        keyguard.setKeyguardLocked(false)
        app.sendBroadcast(Intent(Intent.ACTION_USER_PRESENT))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, windows.size)
        service.onUnbind(null)
        assertEquals(0, windows.size)
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun `the bar goes with the screen even when the phone locks later, and it polls nothing meanwhile`() {
        val prefs = app.getSharedPreferences("home", Context.MODE_PRIVATE)
        val power = shadowOf(app.getSystemService(android.os.PowerManager::class.java))
        prefs.edit().putString(Launcher.KEY_OWN_SHADE, "1").commit()
        val service = org.robolectric.Robolectric.setupService(LockService::class.java)
        ReflectionHelpers.callInstanceMethod<Unit>(service, "onServiceConnected")
        assertEquals(1, windows.size)
        // "Lock after a while": the screen is off and the keyguard is not up yet.
        power.setIsInteractive(false)
        app.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0, windows.size)
        // Back on before it locked: no unlock is announced, the screen coming on is enough.
        power.setIsInteractive(true)
        app.sendBroadcast(Intent(Intent.ACTION_SCREEN_ON))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, windows.size)
        service.onUnbind(null)
        // The bar's composition winds down on the looper; left pending, it keeps later Compose tests from idling.
        shadowOf(Looper.getMainLooper()).idle()
    }
}
