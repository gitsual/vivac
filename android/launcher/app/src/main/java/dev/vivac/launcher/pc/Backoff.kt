package dev.vivac.launcher.pc

/**
 * How long to wait before the next try at reaching the computer: [unitMs] (one second) five times running, then 3, 6,
 * 12, 24, 48 units and never past 60. [reset] starts over; call it when the network changes, a cable goes in or the
 * switch comes on, since any of those may have just made the computer reachable.
 */
class Backoff(private val unitMs: Long = 1000) {
    private var tries = 0

    fun next(): Long {
        val n = tries++
        return unitMs * if (n < FAST) 1 else LADDER[(n - FAST).coerceAtMost(LADDER.lastIndex)]
    }

    @Synchronized
    fun reset() { tries = 0 }

    private companion object {
        const val FAST = 5
        val LADDER = longArrayOf(3, 6, 12, 24, 48, 60)
    }
}
