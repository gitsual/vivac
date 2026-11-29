package dev.vivac.launcher.apps

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.WindowInsets
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import dev.vivac.launcher.campamento.PhoneFacts
import dev.vivac.launcher.campamento.Stamp
import dev.vivac.launcher.campamento.StatusStrip
import dev.vivac.launcher.theme.Ink
import java.time.LocalDateTime

/**
 * vivac's own status bar over Android's, in every app: the hour, the connections and the battery, drawn exactly as
 * on the camp. It is a window only an accessibility service may add; touches pass through it, so pulling down from
 * the top still works. It steps aside whenever the app in front hides the status bar (a video, a game, vivac's own
 * screens, which already show the strip).
 */
class OwnBar(private val context: Context, bars: (() -> Pair<Boolean, Int>)? = null) {
    /** Whether Android's status bar shows right now, and how tall it is. */
    private val bars = bars ?: ::measured
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val windows = context.getSystemService(WindowManager::class.java)
    private val status = AndroidStatus(context)
    internal var hour by mutableStateOf(""); private set
    private var battery by mutableStateOf(0)
    private var charging by mutableStateOf(false)
    private var visible by mutableStateOf(true)

    /** False while the app in front hides the status bar. */
    internal val covering: Boolean get() = visible
    private var view: ComposeView? = null
    private var owner: Owner? = null

    val shown: Boolean get() = view != null

    private val clock = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = tick()
    }

    fun show() {
        if (view != null) return
        val owner = Owner().also { this.owner = it }
        val bar = ComposeView(context)
        bar.setViewTreeLifecycleOwner(owner)
        bar.setViewTreeSavedStateRegistryOwner(owner)
        bar.setContent {
            val connections by status.live.collectAsState()
            if (visible) {
                Box(Modifier.fillMaxSize().background(Ink.surface).padding(horizontal = 20.dp).testTag("ownBar"), contentAlignment = Alignment.Center) {
                    StatusStrip(hour, connections, battery, charging, compact = true)
                }
            }
        }
        windows.addView(bar, params(height()))
        view = bar
        owner.move(Lifecycle.State.RESUMED)
        val times = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
        }
        context.registerReceiver(clock, times)
        status.start()
        tick()
        follow()
    }

    fun hide() {
        val bar = view ?: return
        view = null
        handler.removeCallbacksAndMessages(null)
        status.stop()
        context.unregisterReceiver(clock)
        owner?.move(Lifecycle.State.DESTROYED)
        owner = null
        windows.removeView(bar)
    }

    /**
     * Follows Android's bar: as tall as it is, and gone while the app in front hides it. A window above the status
     * bar is never told about it, so the bar asks, twice a second while it is up.
     */
    internal fun follow() {
        val bar = view ?: return
        val (showing, tall) = bars()
        visible = showing
        val now = bar.layoutParams as WindowManager.LayoutParams
        if (tall > 0 && tall != now.height) windows.updateViewLayout(bar, now.apply { height = tall })
        handler.postDelayed(::follow, FOLLOW_MS)
    }

    private fun measured(): Pair<Boolean, Int> {
        val insets = windows.currentWindowMetrics.windowInsets
        return insets.isVisible(WindowInsets.Type.statusBars()) to insets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top
    }

    private fun tick() {
        hour = Stamp.format(LocalDateTime.now()).substringAfter(" · ")
        val facts = PhoneFacts.read(context)
        battery = facts.batteryPercent
        charging = facts.charging
    }

    private fun height(): Int {
        val id = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id != 0) context.resources.getDimensionPixelSize(id) else (24 * context.resources.displayMetrics.density).toInt()
    }

    private fun params(height: Int) = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        height,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        title = "vivac status bar"
    }

    /** Compose needs a lifecycle and a saved-state registry; a service window has neither. */
    private companion object { const val FOLLOW_MS = 500L }

    private class Owner : LifecycleOwner, SavedStateRegistryOwner {
        private val registry = LifecycleRegistry(this)
        private val saved = SavedStateRegistryController.create(this).also { it.performRestore(null) }
        override val lifecycle: Lifecycle get() = registry
        override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry
        fun move(state: Lifecycle.State) { registry.currentState = state }
    }
}
