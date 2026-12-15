package dev.vivac.launcher.airpods

/** The air around the phone, listened to for AirPods, and the map. Nothing is listened to until [listen]. */
interface AirPodsFinder {
    /**
     * Starts listening. Each time an AirPod is heard, [on] gets which of the two spoke and how strong (dBm),
     * on the main thread. Returns why it cannot listen, to say on screen, or null when it has started.
     */
    fun listen(on: (part: Part, rssi: Int) -> Unit): String?

    /** Stops listening; nothing more arrives. */
    fun hush()

    /**
     * Starts following where the phone is in the room, by its camera; [on] gets each new pose on the main
     * thread. Returns why it cannot, to say on screen, or null when it has started.
     */
    fun watch(on: (Pose) -> Unit): String?

    /** Stops following the phone; the camera is let go of. */
    fun rest()

    /** Shows [place] on the phone's map. */
    fun show(place: Place)

    /**
     * Plays a call through the AirPods' own speakers, round and round until [quiet]. They have no order of
     * their own for this, so it goes over the sound link: only AirPods connected to the phone can sound.
     * Returns why it cannot, to say on screen, or null when it is sounding.
     */
    fun ring(): String?

    /** Stops the call. */
    fun quiet()
}
