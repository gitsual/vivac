package dev.vivac.launcher.airpods

/** What happens on the line to the AirPods. */
sealed interface AirPodsEvent {
    /** The channel opened and they were greeted. */
    data object Linked : AirPodsEvent

    /** They said something vivac shows. */
    data class Heard(val said: Said) : AirPodsEvent

    /** The channel did not open, or dropped; [why] is said on screen. */
    data class Lost(val why: String) : AirPodsEvent
}

/** The line to the AirPods. Nothing is asked of them until [reach]. */
interface AirPodsLink {
    /** Opens their channel; what happens then arrives on [on], on the main thread. */
    fun reach(on: (AirPodsEvent) -> Unit)

    /** Asks for a listening mode; they answer with the one they took. */
    fun setMode(mode: ListeningMode)

    /** Closes the channel; nothing more arrives. */
    fun leave()
}
