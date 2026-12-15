package dev.vivac.launcher.airpods

/** What AirPods broadcast over Bluetooth LE, as far as finding them needs it. */
object Beacon {
    private const val NEARBY = 0x07
    private const val LENGTH = 0x19

    /**
     * The model in Apple's manufacturer [data] when it is a pair of AirPods saying it is near; null for any
     * other broadcast of Apple's.
     */
    fun model(data: ByteArray): Int? {
        if (data.size < LENGTH + 2 || data[0].toInt() != NEARBY || data[1].toInt() != LENGTH) return null
        return ((data[3].toInt() and 0xFF) shl 8) or (data[4].toInt() and 0xFF)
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
data class Trail(val level: Double? = null, val at: Long = 0, val recent: List<Pair<Long, Double>> = emptyList()) {
    /** This trail after hearing it once more, at [rssi] dBm. */
    fun heard(rssi: Int, at: Long): Trail {
        val next = level?.let { it + WEIGHT * (rssi - it) } ?: rssi.toDouble()
        return Trail(next, at, recent.filter { at - it.first <= WINDOW } + (at to next))
    }

    val near: Near? get() = level?.let { l -> Near.entries.first { l >= it.floor } }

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
    }
}

/**
 * A search by signal. AirPods change the address they broadcast from, and other people's broadcast too, so each
 * address has its own trail and the strongest one still speaking is the one followed.
 */
data class Search(val trails: Map<String, Trail> = emptyMap()) {
    /** This search after hearing [from] at [rssi] dBm; trails gone silent are dropped. */
    fun heard(from: String, rssi: Int, at: Long): Search =
        Search(trails.filter { it.key == from || !it.value.silent(at) } + (from to (trails[from] ?: Trail()).heard(rssi, at)))

    /** The trail to follow at [now]: the strongest still speaking, if any. */
    fun lead(now: Long): Trail? = trails.values.filter { !it.silent(now) }.maxByOrNull { it.level ?: Double.NEGATIVE_INFINITY }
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
