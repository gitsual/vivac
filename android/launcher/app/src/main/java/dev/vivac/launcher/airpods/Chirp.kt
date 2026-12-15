package dev.vivac.launcher.airpods

import kotlin.math.PI
import kotlin.math.sin

/** The call vivac plays through the AirPods so you can hear where they are. */
object Chirp {
    private const val PITCH = 2_400.0
    private const val BEEPS = 3
    private const val CLIMB_MS = 4_000f
    private const val QUIET = 0.1f

    /**
     * One second of the call at [rate] samples a second, to be played round and round: three short high beeps
     * (where small speakers are loudest), each faded in and out, then a rest.
     */
    fun samples(rate: Int): ShortArray {
        val beep = rate / 10
        val slot = rate / 5
        return ShortArray(rate) { i ->
            val within = i % slot
            if (i >= BEEPS * slot || within >= beep) return@ShortArray 0
            val fade = sin(PI * within / beep)
            (Short.MAX_VALUE * fade * sin(2 * PI * PITCH * i / rate)).toInt().toShort()
        }
    }

    /** How loud the call is [elapsedMs] after it started, from quiet to full: it never starts at full in an ear. */
    fun gain(elapsedMs: Long): Float = (QUIET + (1f - QUIET) * elapsedMs / CLIMB_MS).coerceIn(QUIET, 1f)
}
