package dev.vivac.launcher.airpods

/** One AirPod heard on the air: its [model], and which of the two was speaking. */
data class Sighted(val model: Int, val part: Part)

/** What AirPods broadcast over Bluetooth LE, as far as finding them needs it. */
object Beacon {
    private const val NEARBY = 0x07
    private const val LENGTH = 0x19
    private const val LEFT_SPEAKS = 0x20

    /**
     * Reads Apple's manufacturer [data] when it is an AirPod saying it is near; null for any other broadcast of
     * Apple's. Each AirPod speaks for itself (the case has no voice of its own: it is heard through the one
     * inside it), and one bit of its status says whether it is the left one.
     */
    fun read(data: ByteArray): Sighted? {
        if (data.size < LENGTH + 2 || data[0].toInt() != NEARBY || data[1].toInt() != LENGTH) return null
        val model = ((data[3].toInt() and 0xFF) shl 8) or (data[4].toInt() and 0xFF)
        return Sighted(model, if (data[5].toInt() and LEFT_SPEAKS != 0) Part.LEFT else Part.RIGHT)
    }
}

/** How near the AirPods seem from how strongly they are heard. [title] is what the screen says. */
enum class Near(val title: String, val floor: Int) {
    HERE("Aquí mismo", -50),
    CLOSE("Muy cerca", -62),
    ROOM("Cerca", -74),
    FAR("Lejos", -86),
    EDGE("Muy lejos", Int.MIN_VALUE),
}

/** Whether the signal has been growing or fading over the last few seconds. */
enum class Trend(val title: String) {
    CLOSER("Te acercas"),
    AWAY("Te alejas"),
    STEADY("Sin cambio"),
}

/**
 * One thing heard on the air, followed over time. The strength jumps about from one reading to the next, so
 * [level] is a running average (in dBm); [recent] keeps that average over the last few seconds, for the trend.
 */
data class Trail(val level: Double? = null, val at: Long = 0, val recent: List<Pair<Long, Double>> = emptyList(), val near: Near? = null) {
    /** This trail after hearing it once more, at [rssi] dBm. */
    fun heard(rssi: Int, at: Long): Trail {
        val next = level?.let { it + WEIGHT * (rssi - it) } ?: rssi.toDouble()
        return Trail(next, at, recent.filter { at - it.first <= WINDOW } + (at to next), band(next))
    }

    /**
     * The word for [level]. A reading hovering at the edge between two words would flick from one to the other,
     * so the word in use is kept until the reading is clearly past the edge.
     */
    private fun band(level: Double): Near {
        val plain = Near.entries.first { level >= it.floor }
        val held = near ?: return plain
        val stillHeld = level >= held.floor - HOLD && (held == Near.HERE || level < Near.entries[held.ordinal - 1].floor + HOLD)
        return if (stillHeld) held else plain
    }

    val trend: Trend
        get() {
            val change = (level ?: return Trend.STEADY) - (recent.firstOrNull()?.second ?: return Trend.STEADY)
            return when {
                change > STEP -> Trend.CLOSER
                change < -STEP -> Trend.AWAY
                else -> Trend.STEADY
            }
        }

    /** Whether nothing has been heard of it for too long to trust the reading. */
    fun silent(now: Long): Boolean = level == null || now - at > SILENCE

    private companion object {
        const val WEIGHT = 0.3
        const val WINDOW = 4_000L
        const val STEP = 3.0
        const val SILENCE = 6_000L
        const val HOLD = 2.0
    }
}

/**
 * A search by signal. Each AirPod speaks for itself, so each has its own trail: one reading that followed
 * whichever was loudest would jump from one to the other.
 */
data class Search(val trails: Map<Part, Trail> = emptyMap()) {
    /** This search after hearing [part] at [rssi] dBm. */
    fun heard(part: Part, rssi: Int, at: Long): Search = Search(trails + (part to (trails[part] ?: Trail()).heard(rssi, at)))

    /** [part]'s trail at [now], if it is still speaking. */
    fun trail(part: Part, now: Long): Trail? = trails[part]?.takeUnless { it.silent(now) }
}

/** Where the phone was when the AirPods last dropped off it: within [radius] metres, at [at] (epoch milliseconds). */
data class Place(val lat: Double, val lon: Double, val radius: Int, val at: Long) {
    /** Latitude and longitude as a map takes them. */
    val coordinates: String get() = "$lat,$lon"

    companion object {
        fun encode(place: Place): String = "${place.lat}:${place.lon}:${place.radius}:${place.at}"

        /** Reads what [encode] wrote; null for anything else. */
        fun decode(raw: String?): Place? {
            val fields = raw.orEmpty().split(":")
            if (fields.size != 4) return null
            return Place(fields[0].toDoubleOrNull() ?: return null, fields[1].toDoubleOrNull() ?: return null, fields[2].toIntOrNull() ?: return null, fields[3].toLongOrNull() ?: return null)
        }
    }
}
