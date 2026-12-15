package dev.vivac.launcher.airpods

/**
 * Where vivac stands with the AirPods. It rests until you ask: no scan and no channel to them before that.
 */
sealed interface AirPodsState {
    /** Nothing asked of the AirPods. */
    data object Resting : AirPodsState

    /** You asked; the channel is opening. */
    data object Reaching : AirPodsState

    /** The channel is open; [battery] and [mode] fill in as the AirPods report them. */
    data class Linked(val battery: Map<Part, Charge> = emptyMap(), val mode: ListeningMode? = null) : AirPodsState

    /** The channel did not open, or dropped; [why] is said on screen. */
    data class Lost(val why: String) : AirPodsState

    /** This state after the AirPods said something: only a linked one keeps it. */
    fun heard(said: Said): AirPodsState = when (this) {
        is Linked -> when (said) {
            is Said.Battery -> copy(battery = battery + said.parts)
            is Said.Mode -> copy(mode = said.mode)
        }
        else -> this
    }
}
