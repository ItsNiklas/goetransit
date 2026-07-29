package io.github.itsniklas.transit.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Below this the aircraft is predicted as flying straight. Degrees per second. */
const val TURN_THRESHOLD_DPS: Double = 1.0

/** chord/path at or above this means "straight". */
const val STRAIGHT_RATIO: Double = 0.998

/** Straightness is judged over up to this many samples — about 90 s at 6 s polls. */
const val STRAIGHT_WINDOW: Int = 15

/** Turn rate is the median over this many recent samples. */
const val TURN_WINDOW: Int = 5

/** One trailing position sample. */
data class HistorySample(
    val lat: Double,
    val lon: Double,
    val tMs: Double,
    val track: Double,
    val trackRate: Double,
)

/** Which smoothing branch fired, for the debug readout. */
data class EffMeta(val mode: String, val ratio: Double?)

/** The smoothed track/track-rate plus the branch that produced them. */
data class Effective(val track: Double, val trackRate: Double, val meta: EffMeta)

/** Mean of bearings via unit vectors, so 359 deg and 1 deg average to 0, not 180. */
fun meanTrack(samples: List<HistorySample>): Double {
    var x = 0.0
    var y = 0.0
    for (h in samples) {
        val r = h.track * Units.DEG_TO_RAD
        x += cos(r)
        y += sin(r)
    }
    return (atan2(y, x) * Units.RAD_TO_DEG).mod(360.0)
}

/**
 * Ratio of straight-line distance to distance actually flown, in [0, 1]. A value of 1
 * is a perfectly straight path. Returns 1 for a window too short to judge, so a
 * stationary or barely-moved aircraft counts as straight rather than wildly turning.
 */
private fun List<HistorySample>.straightness(): Double {
    var flown = 0.0
    for (i in 1 until size) {
        flown += Geo.haversine(
            LatLon(this[i - 1].lat, this[i - 1].lon),
            LatLon(this[i].lat, this[i].lon),
        )
    }
    if (flown <= MIN_PATH_FOR_STRAIGHTNESS_M) return 1.0
    val direct = Geo.haversine(
        LatLon(first().lat, first().lon),
        LatLon(last().lat, last().lon),
    )
    return direct / flown
}

/** Below this, treat the reported turn rate as noise. */
private fun Double.gateToTurn(): Double = if (abs(this) >= TURN_THRESHOLD_DPS) this else 0.0

/** Shorter than this and the path is too small to say anything about its shape. */
private const val MIN_PATH_FOR_STRAIGHTNESS_M = 200.0

/**
 * Smooth the reported turn rate, because raw ADS-B `track_rate` is noisy enough to draw
 * a cruising aircraft as a curve.
 *
 *  1. Measure how straight the recent flown path actually is. Geometry beats the
 *     reported rate: if the aircraft has flown a straight line, it is not turning,
 *     whatever a single noisy sample claims.
 *  2. Otherwise take the median recent rate.
 *  3. Either way, discard anything under [TURN_THRESHOLD_DPS] as noise.
 */
fun effectiveState(raw: Kinematics, history: List<HistorySample>): Effective {
    if (history.size < 3) {
        return Effective(
            track = raw.track,
            trackRate = raw.trackRate.gateToTurn(),
            meta = EffMeta("no history yet", null),
        )
    }

    val window = history.takeLast(STRAIGHT_WINDOW)
    val straightness = window.straightness()

    if (straightness >= STRAIGHT_RATIO) {
        return Effective(
            track = meanTrack(window),
            trackRate = 0.0,
            meta = EffMeta("straight (${window.size} samples)", straightness),
        )
    }
    val ratio = straightness

    // --- turning: median of the recent rates, which rejects single-sample spikes ---
    val recent = history.takeLast(TURN_WINDOW).map { it.trackRate }
    val median = recent.sorted()[recent.size / 2]

    return Effective(
        track = raw.track,
        trackRate = if (abs(median) >= TURN_THRESHOLD_DPS) median else 0.0,
        meta = EffMeta("turning (median of ${recent.size})", ratio),
    )
}
