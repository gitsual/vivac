package dev.vivac.launcher.apps

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process
import dev.vivac.launcher.core.Front

/** Which activities came to the front lately, as Android's usage log has them; nothing until you allow usage access. */
class AndroidFronts(private val context: Context) {
    /** Oldest first, over the [WINDOW_MS] up to [now]. */
    fun upTo(now: Long): List<Front> {
        val ops = context.getSystemService(AppOpsManager::class.java)
        if (ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) != AppOpsManager.MODE_ALLOWED) return emptyList()
        val events = context.getSystemService(UsageStatsManager::class.java).queryEvents(now - WINDOW_MS, now)
        val event = UsageEvents.Event()
        return buildList {
            while (events.getNextEvent(event)) {
                if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED) add(Front(event.packageName, event.className.orEmpty()))
            }
        }
    }

    companion object {
        /** The app you were in may have been in front for a long while (music, a film) before the gesture. */
        const val WINDOW_MS = 6 * 60 * 60 * 1000L
    }
}
