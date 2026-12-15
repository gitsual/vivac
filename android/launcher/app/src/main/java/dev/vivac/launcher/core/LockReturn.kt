package dev.vivac.launcher.core

/** An activity that came to the front. */
data class Front(val pkg: String, val cls: String)

/**
 * With another home app, Android's recents is an activity of its own, and it always closes towards home when the
 * screen goes off: press the power button half way through the gesture and you unlock on vivac, not on the app you
 * were in. This remembers that app as vivac is brought forward with the screen off, and hands it back once, at the
 * next unlock.
 */
class LockReturn(private val own: String, private val freshMs: Long = 2_000) {
    private var pending: String? = null
    private var front = false
    private var unlockedAt: Long? = null

    /** vivac came to the front; [fronts] is read only with the screen off. The app to open now, if any. */
    fun resumed(interactive: Boolean, locked: Boolean, now: Long, fronts: () -> List<Front>): String? {
        front = true
        if (interactive) return take(locked, now)
        pending = target(fronts(), own)
        unlockedAt = null
        return null
    }

    fun paused() { front = false }

    /** Android says the phone was unlocked. The app to open now, if any. */
    fun unlocked(now: Long): String? {
        unlockedAt = now
        return take(locked = false, now)
    }

    private fun take(locked: Boolean, now: Long): String? {
        if (locked || !front) return null
        val app = pending ?: return null
        pending = null
        // Unlocked into something else and home only later: that is you going home, and there is nothing to undo.
        val at = unlockedAt
        return app.takeIf { at == null || now - at <= freshMs }
    }

    companion object {
        /** Android's recents while another app is the home app. */
        const val RECENTS = "com.android.quickstep.RecentsActivity"

        /**
         * The app the recents gesture started from, given what came to the front (oldest first) up to the moment
         * vivac was brought forward with the screen off; null unless recents came right before, over an app.
         */
        fun target(fronts: List<Front>, own: String): String? {
            val before = if (fronts.lastOrNull()?.pkg == own) fronts.dropLast(1) else fronts
            if (before.lastOrNull()?.cls != RECENTS) return null
            return before.lastOrNull { it.cls != RECENTS }?.pkg?.takeIf { it != own }
        }
    }
}
