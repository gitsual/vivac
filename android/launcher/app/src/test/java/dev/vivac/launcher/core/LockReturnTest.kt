package dev.vivac.launcher.core

import org.junit.Assert.assertEquals
import org.junit.Test

class LockReturnTest {
    private val own = "dev.vivac.launcher"
    private val teams = Front("com.microsoft.teams", "com.microsoft.teams.Chats")
    private val recents = Front("com.android.launcher3", LockReturn.RECENTS)
    private val home = Front(own, "dev.vivac.launcher.MainActivity")

    @Test
    fun `locked half way through the recents gesture, the app that was in front comes back`() {
        assertEquals(teams.pkg, LockReturn.target(listOf(home, teams, recents), own))
        // Android may already have noted vivac coming to the front as the screen went off.
        assertEquals(teams.pkg, LockReturn.target(listOf(teams, recents, home), own))
        assertEquals(teams.pkg, LockReturn.target(listOf(teams, recents, recents, home), own))
    }

    @Test
    fun `recents opened from the camp brings nothing back`() {
        assertEquals(null, LockReturn.target(listOf(teams, recents, home, recents, home), own))
    }

    @Test
    fun `an app that closed by itself with the screen off stays closed`() {
        // A call that ended: no recents gesture came before vivac.
        assertEquals(null, LockReturn.target(listOf(teams, home), own))
        assertEquals(null, LockReturn.target(listOf(teams), own))
    }

    @Test
    fun `nothing known brings nothing back`() {
        assertEquals(null, LockReturn.target(emptyList(), own))
        assertEquals(null, LockReturn.target(listOf(recents), own))
        assertEquals(null, LockReturn.target(listOf(home), own))
    }

    private val gesture = { listOf(teams, recents, home) }
    private fun lockedMidGesture() = LockReturn(own).also { assertEquals(null, it.resumed(interactive = false, locked = true, now = 0, fronts = gesture)) }

    @Test
    fun `the app is handed back once, at the unlock`() {
        val back = lockedMidGesture()
        // The screen is on again but the keyguard still covers vivac.
        assertEquals(null, back.resumed(interactive = true, locked = true, now = 5_000) { error("only read with the screen off") })
        assertEquals(teams.pkg, back.unlocked(now = 5_100))
        assertEquals(null, back.unlocked(now = 5_200))
    }

    @Test
    fun `it is handed back even when vivac shows before Android says the phone is unlocked`() {
        val back = lockedMidGesture()
        assertEquals(teams.pkg, back.resumed(interactive = true, locked = false, now = 5_000) { emptyList() })
        assertEquals(null, back.unlocked(now = 5_100))
    }

    @Test
    fun `unlocking into another app and going home later brings nothing back`() {
        val back = lockedMidGesture()
        back.paused()
        assertEquals(null, back.unlocked(now = 5_000))
        assertEquals(null, back.resumed(interactive = true, locked = false, now = 60_000) { emptyList() })
        // And it is forgotten for good.
        back.paused()
        assertEquals(null, back.resumed(interactive = true, locked = false, now = 60_100) { emptyList() })
    }

    @Test
    fun `locked on the camp, unlocking stays on the camp`() {
        val back = LockReturn(own)
        assertEquals(null, back.resumed(interactive = false, locked = true, now = 0) { listOf(teams, home) })
        assertEquals(null, back.unlocked(now = 1_000))
        // A later lock mid gesture is a new story: the earlier unlock does not make it stale.
        assertEquals(null, back.resumed(interactive = false, locked = true, now = 100_000, fronts = gesture))
        assertEquals(teams.pkg, back.resumed(interactive = true, locked = false, now = 200_000) { emptyList() })
    }
}
