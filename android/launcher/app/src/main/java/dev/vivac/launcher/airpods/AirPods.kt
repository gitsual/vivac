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
    data class Linked(
        val battery: Map<Part, Charge> = emptyMap(),
        val mode: ListeningMode? = null,
        /** The settings this pair reported, as they have them. */
        val settings: Map<Setting, Int> = emptyMap(),
        val name: String? = null,
        val model: String? = null,
        val ears: List<Ear> = emptyList(),
    ) : AirPodsState

    /** The channel did not open, or dropped; [why] is said on screen. */
    data class Lost(val why: String) : AirPodsState

    /** This state after the AirPods said something: only a linked one keeps it. */
    fun heard(said: Said): AirPodsState = when (this) {
        is Linked -> when (said) {
            is Said.Battery -> copy(battery = battery + said.parts)
            is Said.Mode -> copy(mode = said.mode)
            is Said.Has -> copy(settings = settings + (said.setting to said.value))
            is Said.Named -> copy(name = said.name, model = said.model)
            is Said.Ears -> copy(ears = said.places)
        }
        else -> this
    }
}

/** A part's charge as it was last heard, and when (epoch milliseconds): shown faint once the part falls silent. */
data class Remembered(val charge: Charge, val at: Long)

/** What vivac remembers of the AirPods between one time you ask and the next. */
object AirPodsMemory {
    /** One part per entry: part, level, charging, when. */
    fun encode(parts: Map<Part, Remembered>): String =
        parts.entries.joinToString(";") { (part, r) -> "${part.name}:${r.charge.level}:${if (r.charge.charging) 1 else 0}:${r.at}" }

    /** Reads what [encode] wrote; entries it cannot read are dropped. */
    fun decode(raw: String?): Map<Part, Remembered> = raw.orEmpty().split(";").mapNotNull { entry ->
        val fields = entry.split(":")
        val part = Part.entries.firstOrNull { it.name == fields[0] } ?: return@mapNotNull null
        val level = fields.getOrNull(1)?.toIntOrNull() ?: return@mapNotNull null
        val at = fields.getOrNull(3)?.toLongOrNull() ?: return@mapNotNull null
        part to Remembered(Charge(level, charging = fields[2] == "1"), at)
    }.toMap()

    /** How long ago [at] was, as the screen says it. */
    fun ago(now: Long, at: Long): String {
        val minutes = ((now - at) / 60_000).coerceAtLeast(0)
        return when {
            minutes < 1 -> "ahora"
            minutes < 60 -> "hace $minutes min"
            minutes < 48 * 60 -> "hace ${minutes / 60} h"
            else -> "hace ${minutes / (24 * 60)} días"
        }
    }
}
