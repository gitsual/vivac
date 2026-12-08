package dev.vivac.launcher.pc

import android.app.Application
import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowToast
import java.io.IOException

@RunWith(AndroidJUnit4::class)
class PackageInstallerApkTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val installer get() = app.packageManager.packageInstaller

    @Test
    fun `an APK goes into a session for vivac itself, committed back to vivac's receiver`() {
        assertTrue(PackageInstallerApk(app).install(byteArrayOf(1, 2, 3)))
        val session = installer.allSessions.single()
        assertEquals(app.packageName, session.appPackageName)
        // Android answers through the PendingIntent: the receiver hears it (Robolectric's answer carries no status).
        assertEquals(null, ShadowToast.getTextOfLatestToast())
        shadowOf(installer).setSessionSucceeds(session.sessionId)
        ShadowLooper.idleMainLooper()
        assertTrue(ShadowToast.getTextOfLatestToast() != null)
    }

    @Test
    fun `a session that cannot be opened is no install`() {
        assertFalse(PackageInstallerApk(app) { throw IOException("no room") }.install(byteArrayOf(1)))
    }

    @Test
    fun `Android asking the user opens its confirmation as a new task`() {
        val confirm = Intent("android.content.pm.action.CONFIRM_INSTALL")
        UpdateReceiver().onReceive(app, status(PackageInstaller.STATUS_PENDING_USER_ACTION).putExtra(Intent.EXTRA_INTENT, confirm))
        val started = shadowOf(app).nextStartedActivity
        assertEquals(confirm.action, started.action)
        assertTrue(started.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        // Without the confirmation to open, nothing starts.
        UpdateReceiver().onReceive(app, status(PackageInstaller.STATUS_PENDING_USER_ACTION))
        assertEquals(null, shadowOf(app).nextStartedActivity)
    }

    @Test
    fun `every other answer is said`() {
        UpdateReceiver().onReceive(app, status(PackageInstaller.STATUS_SUCCESS))
        assertEquals("vivac actualizado", ShadowToast.getTextOfLatestToast())
        UpdateReceiver().onReceive(app, status(PackageInstaller.STATUS_FAILURE_ABORTED))
        assertEquals("Actualización cancelada", ShadowToast.getTextOfLatestToast())
        UpdateReceiver().onReceive(app, status(PackageInstaller.STATUS_FAILURE_INCOMPATIBLE).putExtra(PackageInstaller.EXTRA_STATUS_MESSAGE, "firma distinta"))
        assertEquals("No se pudo instalar: firma distinta", ShadowToast.getTextOfLatestToast())
        UpdateReceiver().onReceive(app, Intent())
        assertEquals("No se pudo instalar", ShadowToast.getTextOfLatestToast())
    }

    private fun status(code: Int) = Intent().putExtra(PackageInstaller.EXTRA_STATUS, code)
}
