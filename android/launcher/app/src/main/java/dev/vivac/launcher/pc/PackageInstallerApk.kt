package dev.vivac.launcher.pc

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.widget.Toast

/**
 * Installs over vivac with Android's [PackageInstaller]: one session, the APK written into it, committed with a
 * PendingIntent to [UpdateReceiver]. Asks Android not to need the user (allowed for an app updating itself, API 31+);
 * when it still wants a confirmation, the receiver shows it.
 */
class PackageInstallerApk(
    private val context: Context,
    private val installer: () -> PackageInstaller = { context.packageManager.packageInstaller },
) : ApkInstaller {
    override fun install(apk: ByteArray): Boolean = try {
        val pi = installer()
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.size.toLong())
            setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = pi.createSession(params)
        pi.openSession(id).use { session ->
            session.openWrite("vivac.apk", 0, apk.size.toLong()).use { out -> out.write(apk); session.fsync(out) }
            val done = Intent(context, UpdateReceiver::class.java).setPackage(context.packageName)
            // Mutable: Android fills in the status extras.
            val sender = PendingIntent.getBroadcast(context, id, done, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
            session.commit(sender.intentSender)
        }
        true
    } catch (_: Exception) {
        false
    }
}

/** Android's verdict on an update: its confirmation when it wants the user, otherwise a word on screen. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION") val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> say(context, "vivac actualizado")
            PackageInstaller.STATUS_FAILURE_ABORTED -> say(context, "Actualización cancelada")
            else -> say(context, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)?.let { "No se pudo instalar: $it" } ?: "No se pudo instalar")
        }
    }

    private fun say(context: Context, text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()
}
