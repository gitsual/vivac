package dev.vivac.launcher.apps

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import dev.vivac.launcher.MainActivity
import dev.vivac.launcher.core.GlobalAction
import dev.vivac.launcher.core.Launcher

/**
 * Turns the screen off when you double-tap the camp, and runs the global actions a gesture asks for (recent apps,
 * quick settings, power menu, screenshot). If you choose it, it also closes Android's notification shade as it
 * opens and shows vivac's Avisos instead. It reads no window content: the only events it hears are SystemUI's
 * window changes, and of those only the shade's own title.
 */
class LockService : AccessibilityService() {
    private val bar by lazy { OwnBar(this) }
    private val prefs by lazy { getSharedPreferences("home", Context.MODE_PRIVATE) }
    private val chosen = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if (key == Launcher.KEY_OWN_SHADE) sync() }
    private val screen = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = sync()
    }

    override fun onServiceConnected() {
        current = this
        prefs.registerOnSharedPreferenceChangeListener(chosen)
        registerReceiver(screen, android.content.IntentFilter().apply { addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_USER_PRESENT) })
        sync()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        if (current === this) current = null
        prefs.unregisterOnSharedPreferenceChangeListener(chosen)
        runCatching { unregisterReceiver(screen) }
        bar.hide()
        return super.onUnbind(intent)
    }

    /**
     * vivac's bar covers Android's while you have chosen it, the phone is unlocked and the screen is on. A phone that
     * locks a while after the screen goes off is still unlocked then, and the bar would keep asking twice a second.
     */
    private fun sync() {
        if (chose() && !locked() && screenOn()) bar.show() else bar.hide()
    }

    private fun screenOn(): Boolean = getSystemService(android.os.PowerManager::class.java).isInteractive

    private fun chose(): Boolean = prefs.getString(Launcher.KEY_OWN_SHADE, null) == "1"
    private fun locked(): Boolean = getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.packageName?.toString() != Shade.SYSTEM_UI) return
        if (!ownShade()) return
        if (!Shade.opened(event.eventType, event.packageName, event.contentChangeTypes, event.text, titles(this))) return
        performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
        startActivity(Intent(MainActivity.ACTION_OPEN_AVISOS).setClass(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /**
     * Chosen in settings, with Avisos able to show notices, the phone unlocked, no shade vivac itself asked for and
     * no notification just in: that one is Android's banner dropping in, not you pulling the shade down.
     */
    private fun ownShade(): Boolean =
        SystemClock.uptimeMillis() >= quietUntil &&
            SystemClock.uptimeMillis() - DotsListener.arrived >= BANNER_MS &&
            chose() && DotsListener.isAllowed(this) && !locked()

    override fun onInterrupt() = Unit

    companion object {
        private const val QUIET_MS = 2_000L

        /** Android announces a banner that drops in for a new notification exactly as it announces the shade. */
        private const val BANNER_MS = 1_500L
        private var current: LockService? = null
        private var quietUntil = 0L
        val running: Boolean get() = current != null

        /** What SystemUI calls its shade; replaced in tests. */
        var titles: (Context) -> Set<String> = Shade::titles

        /** vivac is about to open Android's shade on purpose: leave it alone for a moment. */
        fun letShade() { quietUntil = SystemClock.uptimeMillis() + QUIET_MS }

        /** False when you have not switched the service on in Accessibility. */
        fun lock(): Boolean = current?.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) ?: false

        /** Recent apps, quick settings, the power menu or a screenshot; false when the service is off. */
        fun perform(action: GlobalAction): Boolean {
            if (action == GlobalAction.QUICK_SETTINGS) letShade()
            return current?.performGlobalAction(code(action)) ?: false
        }

        fun code(action: GlobalAction): Int = when (action) {
            GlobalAction.RECENTS -> GLOBAL_ACTION_RECENTS
            GlobalAction.QUICK_SETTINGS -> GLOBAL_ACTION_QUICK_SETTINGS
            GlobalAction.POWER -> GLOBAL_ACTION_POWER_DIALOG
            GlobalAction.SCREENSHOT -> GLOBAL_ACTION_TAKE_SCREENSHOT
        }
    }
}
