package dev.vivac.launcher.pc

/**
 * Whether the computer's screen line is worth keeping: while one of the computer's pages is in view (touchpad,
 * workspaces or screen), and for [lingerMs] after leaving them, so a swipe back and forth does not redial each time.
 * Anywhere else (the camp, the laderas) the line stays closed and costs no data.
 */
class ScreenDemand(private val lingerMs: Long = 30_000) {
    private var lastOnComputer: Long? = null

    fun wanted(page: Int, nowMs: Long): Boolean {
        if (page < 0) { lastOnComputer = nowMs; return true }
        return lingerLeft(nowMs) > 0
    }

    /** How long the line is still wanted after leaving the computer's pages; 0 when it is not. */
    fun lingerLeft(nowMs: Long): Long = lastOnComputer?.let { (it + lingerMs - nowMs).coerceAtLeast(0) } ?: 0
}
