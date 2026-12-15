package dev.vivac.launcher.apps

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vivac.launcher.core.Front
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowUsageStatsManager

@RunWith(AndroidJUnit4::class)
class AndroidFrontsTest {
    private val app = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val now = 10 * 60 * 60 * 1000L

    private fun allow(mode: Int) = shadowOf(app.getSystemService(AppOpsManager::class.java))
        .setMode(AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), app.packageName, mode)

    private fun note(pkg: String, cls: String, at: Long, type: Int = UsageEvents.Event.ACTIVITY_RESUMED) =
        shadowOf(app.getSystemService(UsageStatsManager::class.java)).addEvent(
            ShadowUsageStatsManager.EventBuilder.buildEvent().setPackage(pkg).setClass(cls).setTimeStamp(at).setEventType(type).build(),
        )

    @Test
    fun `the activities that came to the front, oldest first, and only those`() {
        allow(AppOpsManager.MODE_ALLOWED)
        note("com.old", "com.old.Main", now - AndroidFronts.WINDOW_MS - 1)
        note("com.spotify.music", "com.spotify.music.MainActivity", now - 5_000)
        note("com.spotify.music", "com.spotify.music.MainActivity", now - 2_000, UsageEvents.Event.ACTIVITY_PAUSED)
        note("com.android.launcher3", "com.android.quickstep.RecentsActivity", now - 1_900)
        note("com.late", "com.late.Main", now + 1)
        assertEquals(
            listOf(Front("com.spotify.music", "com.spotify.music.MainActivity"), Front("com.android.launcher3", "com.android.quickstep.RecentsActivity")),
            AndroidFronts(app).upTo(now),
        )
    }

    @Test
    fun `without usage access nothing is known`() {
        allow(AppOpsManager.MODE_IGNORED)
        note("com.spotify.music", "com.spotify.music.MainActivity", now - 5_000)
        assertEquals(emptyList<Front>(), AndroidFronts(app).upTo(now))
    }
}
