package dev.vivac.launcher.airpods

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** A point in the room, in metres, as the phone's own tracking measures it: [y] is up. */
data class Spot(val x: Double, val y: Double, val z: Double) {
    fun distance(other: Spot): Double = sqrt((x - other.x) * (x - other.x) + (y - other.y) * (y - other.y) + (z - other.z) * (z - other.z))
}

/** Where the phone is and which way it points along the floor ([fx], [fz]). */
data class Pose(val at: Spot, val fx: Double, val fz: Double)

/**
 * What a walk with the phone has gathered: how strongly the AirPod was heard, place by place. Readings taken
 * within a hand's width of each other are averaged into one, which steadies them and keeps the sum small.
 */
data class Survey(val cells: Map<Triple<Int, Int, Int>, Pair<Double, Int>> = emptyMap(), val readings: Int = 0) {
    val places: Int get() = cells.size

    /** This survey after hearing the AirPod at [rssi] dBm with the phone at [at]. */
    fun heard(at: Spot, rssi: Double): Survey {
        val key = Triple(floor(at.x / CELL).toInt(), floor(at.y / CELL).toInt(), floor(at.z / CELL).toInt())
        val (sum, count) = cells[key] ?: (0.0 to 0)
        return Survey(cells + (key to (sum + rssi to count + 1)), readings + 1)
    }

    /** Each place's centre and its averaged reading. */
    internal fun points(): List<Pair<Spot, Double>> =
        cells.map { (k, v) -> Spot((k.first + 0.5) * CELL, (k.second + 0.5) * CELL, (k.third + 0.5) * CELL) to v.first / v.second }

    private companion object {
        const val CELL = 0.2
    }
}

/** Placing one AirPod in the room: the walk's [survey] so far, where the phone is now, and the [fix] once there is one. */
data class Locating(val part: Part, val survey: Survey = Survey(), val pose: Pose? = null, val fix: Fix? = null)

/** Where the AirPod seems to be, and the [margin] in metres within which other places fit the readings as well. */
data class Fix(val spot: Spot, val margin: Double) {
    /** The way to it from where the phone is. */
    fun from(pose: Pose): Guide {
        val dx = spot.x - pose.at.x
        val dz = spot.z - pose.at.z
        // Seen from above, the tracking has x to the right and z towards the viewer: facing +x, +z is on the right.
        val turn = Math.toDegrees(atan2(pose.fx * dz - pose.fz * dx, pose.fx * dx + pose.fz * dz))
        return Guide(hypot(dx, dz), turn, spot.y - pose.at.y)
    }
}

/** The way to the AirPod: [metres] along the floor, [turn] degrees from where the phone points (right is positive), [rise] metres up. */
data class Guide(val metres: Double, val turn: Double, val rise: Double) {
    val side: String
        get() = when {
            abs(turn) <= 35 -> "delante"
            abs(turn) >= 145 -> "detrás"
            turn > 0 -> "a tu derecha"
            else -> "a tu izquierda"
        }

    val line: String get() = "A ${length(metres)}, $side"

    val height: String
        get() = when {
            abs(rise) < 0.25 -> "A la altura del móvil"
            rise < 0 -> "${length(-rise)} más abajo que el móvil"
            else -> "${length(rise)} más arriba que el móvil"
        }

    private fun length(m: Double): String = if (m < 1) "${(m * 10).roundToInt() * 10} cm" else "%.1f m".format(m).replace('.', ',')
}

/**
 * Finds where a radio source is from how strongly it was heard along a walk. Signal fades with distance in a
 * known shape (so many dB for every tenfold of distance), so each candidate place is scored by how well that
 * shape fits the readings, and the best one is the fix. Walls and bodies bend the shape: this gives a place to
 * look within a metre or two, not a pin.
 */
object Locate {
    private const val FEWEST = 12
    private const val REACH = 1.5
    private const val AROUND = 5.0
    private const val ABOVE = 2.5
    private const val COARSE = 0.5
    private const val FINE = 0.1
    private const val CLOSEST = 0.2
    private const val AS_GOOD = 1.2

    /** The fix for [survey], or null while the walk is too short or too few places were heard from. */
    fun fix(survey: Survey): Fix? {
        val points = survey.points()
        if (points.size < FEWEST) return null
        val xs = points.map { it.first.x }
        val ys = points.map { it.first.y }
        val zs = points.map { it.first.z }
        if (hypot(xs.max() - xs.min(), zs.max() - zs.min()) < REACH) return null

        val scored = ArrayList<Pair<Spot, Double>>()
        var x = xs.min() - AROUND
        while (x <= xs.max() + AROUND) {
            var y = ys.min() - ABOVE
            while (y <= ys.max() + ABOVE) {
                var z = zs.min() - AROUND
                while (z <= zs.max() + AROUND) {
                    val spot = Spot(x, y, z)
                    scored += spot to misfit(spot, points)
                    z += COARSE
                }
                y += COARSE
            }
            x += COARSE
        }
        val (rough, roughFit) = scored.minBy { it.second }
        var best = rough
        var bestFit = roughFit
        var i = -COARSE
        while (i <= COARSE) {
            var j = -COARSE
            while (j <= COARSE) {
                var k = -COARSE
                while (k <= COARSE) {
                    val spot = Spot(rough.x + i, rough.y + j, rough.z + k)
                    val fit = misfit(spot, points)
                    if (fit < bestFit) { best = spot; bestFit = fit }
                    k += FINE
                }
                j += FINE
            }
            i += FINE
        }
        // Every place that fits nearly as well is as likely: how far they spread is the margin.
        val alike = scored.filter { it.second <= roughFit * AS_GOOD + 1e-9 }
        val margin = sqrt(alike.sumOf { it.first.distance(rough).let { d -> d * d } } / alike.size)
        return Fix(best, margin.coerceAtLeast(FINE))
    }

    /**
     * How badly a source at [spot] explains the readings: the best straight line of reading against the
     * logarithm of distance is fitted, its slope kept within what air and rooms allow, and what is left over
     * is the misfit.
     */
    private fun misfit(spot: Spot, points: List<Pair<Spot, Double>>): Double {
        val n = points.size
        var sl = 0.0; var sr = 0.0; var sll = 0.0; var slr = 0.0
        val logs = DoubleArray(n)
        for (index in 0 until n) {
            val l = -10 * log10(points[index].first.distance(spot).coerceAtLeast(CLOSEST))
            logs[index] = l
            val r = points[index].second
            sl += l; sr += r; sll += l * l; slr += l * r
        }
        val spreadOfLogs = n * sll - sl * sl
        val slope = (if (spreadOfLogs > 1e-9) (n * slr - sl * sr) / spreadOfLogs else 2.0).coerceIn(1.6, 4.0)
        val base = (sr - slope * sl) / n
        var left = 0.0
        for (index in 0 until n) {
            val miss = points[index].second - (base + slope * logs[index])
            left += miss * miss
        }
        return left / n
    }
}
