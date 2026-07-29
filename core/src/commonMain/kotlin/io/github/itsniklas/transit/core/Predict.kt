package io.github.itsniklas.transit.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * The inputs a prediction needs, decoupled from the wire format.
 *
 * IMPORTANT: the original assembles this at THREE call sites with three different
 * field mixes — `buildTarget` keeps the smoothed `trackRate` but overrides `track`
 * with the RAW value, while `computeMiss` and the dead-reckoner use the smoothed
 * `track`. Collapsing them into one "effective" object silently moves ribbons.
 * See Smoothing.kt.
 */
data class Kinematics(
    val lat: Double,
    val lon: Double,
    /** Feet. NaN when the feed reported "ground" or omitted it. */
    val altBaroFt: Double,
    /** Knots. */
    val gs: Double,
    /** Degrees true, north-clockwise. */
    val track: Double,
    /** Degrees per second, signed; positive is a right turn. */
    val trackRate: Double,
    /** Feet per minute. */
    val baroRate: Double,
    /** Seconds since the last position report. */
    val seenPos: Double,
)

data class Predicted(
    val lat: Double,
    val lon: Double,
    val altM: Double,
    /** Deliberately NOT wrapped to [0, 360), matching the original. */
    val trackDeg: Double,
)

/**
 * Forward-predict an aircraft dt seconds from its sample time with a
 * coordinated-turn model: constant ground speed, constant track rate.
 *
 *   omega = trackRate (rad/s, signed)
 *   r     = v / omega                     (signed turn radius, m)
 *   theta(t) = theta0 + omega * t
 *   dE(t) = r * (cos theta0  - cos theta(t))
 *   dN(t) = r * (sin theta(t) - sin theta0)
 *
 * As omega -> 0 this reduces by Taylor expansion to v*t*(sin theta0, cos theta0).
 */
fun predict(k: Kinematics, dtS: Double): Predicted {
    val v = k.gs * Units.KT_TO_MS
    val vs = k.baroRate * Units.FPM_TO_MS
    val omega = k.trackRate * Units.DEG_TO_RAD
    val theta0 = k.track * Units.DEG_TO_RAD

    val dE: Double
    val dN: Double
    if (abs(omega) < 1e-4 || v < 1e-3) {
        dE = v * sin(theta0) * dtS
        dN = v * cos(theta0) * dtS
    } else {
        val r = v / omega // signed radius
        val thetaT = theta0 + omega * dtS
        dE = r * (cos(theta0) - cos(thetaT))
        dN = r * (sin(thetaT) - sin(theta0))
    }

    // The original does this conversion inline rather than through offsetLL, so the
    // 111320 constant appears twice. Kept as one constant here; the arithmetic is
    // identical.
    val lat = k.lat + dN / Units.M_PER_DEG
    val lon = k.lon + dE / (Units.M_PER_DEG * cos(k.lat * PI / 180.0))
    val altM = k.altBaroFt * Units.FT_TO_M + vs * dtS
    return Predicted(lat, lon, altM, k.track + k.trackRate * dtS)
}
