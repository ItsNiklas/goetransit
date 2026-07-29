package io.github.itsniklas.transit.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A plane stays active until PASS_GRACE_S *after* its pass — `dtRaw` goes negative
 * once the transit point is behind the plane. Never gate on time-to-transit instead,
 * or planes vanish at T-0 mid-shoot.
 *
 * This value must exist in exactly one place.
 */
const val PASS_GRACE_S: Double = 20.0

/** Foot of the perpendicular from the observer onto the ribbon. */
data class Foot(
    val distanceM: Double,
    /** Time to the transit point, clamped to the ribbon. */
    val dtS: Double,
    /** Unclamped: extrapolates past the ribbon head and goes NEGATIVE after the pass. */
    val dtRaw: Double,
    val idx: Int,
    val t: Double,
)

/**
 * The sky frame at the body: x points along increasing azimuth, y toward the zenith.
 * [ox]/[oy] are the image offset in radians, [vx]/[vy] the apparent velocity.
 */
data class SkyFrame(
    val ox: Double,
    val oy: Double,
    val vx: Double,
    val vy: Double,
    val vNorm: Double,
)

data class MissResult(
    val foot: Foot,
    val missRad: Double,
    val slantM: Double,
    val altAtFoot: Double,
    val elAtFoot: Double,
    val azAtFoot: Double,
    /** Null when the body is too low for a slant range to be meaningful. */
    val sky: SkyFrame?,
)

/**
 * Foot of the perpendicular from [userPt] onto [line], with the time-from-now
 * interpolated linearly between the bracketing steps. Works in a local tangent plane.
 *
 * Returns null when [line] and [steps] disagree in length — that mismatch is real,
 * because the displayed line is lerped independently of the steps.
 */
fun nearestFootOnRibbon(userPt: LatLon, line: List<LatLon>, steps: List<RibbonStep>): Foot? {
    if (line.size < 2 || steps.size != line.size) return null
    val cosLat = cos(userPt.lat * PI / 180.0)

    val ax = DoubleArray(line.size)
    val ay = DoubleArray(line.size)
    for ((i, p) in line.withIndex()) {
        if (!p.isFinite) return null
        ax[i] = (p.lon - userPt.lon) * Units.M_PER_DEG * cosLat
        ay[i] = (p.lat - userPt.lat) * Units.M_PER_DEG
    }

    var best: Foot? = null
    for (i in 0 until line.size - 1) {
        val dx = ax[i + 1] - ax[i]
        val dy = ay[i + 1] - ay[i]
        val lenSq = dx * dx + dy * dy
        if (lenSq < 1.0) continue
        val tRaw = -(ax[i] * dx + ay[i] * dy) / lenSq
        val t = max(0.0, min(1.0, tRaw))
        val fx = ax[i] + t * dx
        val fy = ay[i] + t * dy
        val dist = hypot(fx, fy)
        if (best == null || dist < best.distanceM) {
            val dtA = steps[i].dtS
            val dtB = steps[i + 1].dtS
            best = Foot(
                distanceM = dist,
                dtS = dtA + t * (dtB - dtA),
                dtRaw = dtA + tRaw * (dtB - dtA),
                idx = i,
                t = t,
            )
        }
    }
    return best
}

/**
 * On-sky angular miss from the body's centre.
 *
 * A ground offset from the ribbon shifts the aircraft's image by the component of that
 * offset perpendicular to the line of sight, divided by slant range. The component
 * along the body azimuth is foreshortened by sin(el); only the perpendicular component
 * maps one-to-one. A flat `distance / slant` overestimates the miss by up to 1/sin(el).
 *
 * The miss is the perpendicular distance from the disc centre to the apparent path:
 * |O x Vhat|.
 *
 * [trackForVelocity]/[trackRateForVelocity] come from the SMOOTHED state while [gsKt]
 * and [baroRateFpm] come from the RAW record — the original's field mix, preserved.
 */
fun computeMiss(
    displayedObservers: List<LatLon>,
    steps: List<RibbonStep>,
    userPt: LatLon,
    trackForVelocity: Double,
    trackRateForVelocity: Double,
    gsKt: Double,
    baroRateFpm: Double,
): MissResult? {
    if (displayedObservers.size < 2) return null
    val foot = nearestFootOnRibbon(userPt, displayedObservers, steps) ?: return null

    val stepA = steps[foot.idx]
    val stepB = steps.getOrNull(foot.idx + 1) ?: stepA
    val altAtFoot = stepA.altM + foot.t * (stepB.altM - stepA.altM)
    val elAtFoot = stepA.el + foot.t * (stepB.el - stepA.el)

    var dAz = stepB.az - stepA.az
    if (dAz > PI) dAz -= 2 * PI else if (dAz < -PI) dAz += 2 * PI
    val azAtFoot = stepA.az + foot.t * dAz

    val slantM = if (elAtFoot > 0.02) altAtFoot / sin(elAtFoot) else Double.POSITIVE_INFINITY
    if (!slantM.isFinite()) {
        return MissResult(
            foot, Double.POSITIVE_INFINITY, slantM, altAtFoot, elAtFoot, azAtFoot, null,
        )
    }

    val p0 = displayedObservers[foot.idx]
    val p1 = displayedObservers[min(foot.idx + 1, displayedObservers.size - 1)]
    val footLat = p0.lat + (p1.lat - p0.lat) * foot.t
    val footLon = p0.lon + (p1.lon - p0.lon) * foot.t

    val cosLat = cos(userPt.lat * PI / 180.0)
    val dE = (userPt.lon - footLon) * Units.M_PER_DEG * cosLat
    val dN = (userPt.lat - footLat) * Units.M_PER_DEG

    val sinE = sin(elAtFoot)
    val cosE = cos(elAtFoot)
    val rightE = cos(azAtFoot)
    val rightN = -sin(azAtFoot)
    val upE = -sin(azAtFoot) * sinE
    val upN = -cos(azAtFoot) * sinE

    // Negated: the image shifts opposite to observer motion.
    val ox = -(dE * rightE + dN * rightN) / slantM
    val oy = -(dE * upE + dN * upN) / slantM

    val tau = (trackForVelocity + trackRateForVelocity * foot.dtS) * Units.DEG_TO_RAD
    val v = gsKt * Units.KT_TO_MS
    val vE = v * sin(tau)
    val vN = v * cos(tau)
    val vx = vE * rightE + vN * rightN
    val vy = vE * upE + vN * upN + (baroRateFpm * Units.FPM_TO_MS) * cosE
    val vNorm = hypot(vx, vy)

    val missRad = if (vNorm > 1e-6) abs(ox * vy - oy * vx) / vNorm else hypot(ox, oy)

    return MissResult(
        foot, missRad, slantM, altAtFoot, elAtFoot, azAtFoot,
        SkyFrame(ox, oy, vx, vy, vNorm),
    )
}

/**
 * Chord-crossing duration in seconds, from the apparent angular sky speed.
 * Null unless the pass is actually on the disc. Flying along the body azimuth appears
 * slower (by sin el), so the transit lasts longer than a flat gs/slant estimate.
 */
fun transitDuration(m: MissResult, r: Double): Double? {
    val sky = m.sky ?: return null
    if (!(m.missRad < r) || !m.slantM.isFinite()) return null
    val halfChord = sqrt(r * r - m.missRad * m.missRad)
    return 2.0 * halfChord * m.slantM / max(sky.vNorm, 1.0)
}
