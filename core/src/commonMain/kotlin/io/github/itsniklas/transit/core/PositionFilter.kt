package io.github.itsniklas.transit.core

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A raw platform fix, exactly as the OS hands it over. Every optional field really is
 * optional: the browser Geolocation API omits speed and heading indoors, and Android
 * reports `hasSpeed() == false` on the first fix after a cold start.
 */
data class RawFix(
    val lat: Double,
    val lon: Double,
    val accuracyM: Double?,
    val altitudeM: Double?,
    val speedMps: Double?,
    val bearingDeg: Double?,
    val timestampMs: Double,
)

/**
 * The filter's estimate of where the observer actually is.
 *
 * [accuracyM] is the filter's own one-sigma, not the fix's — after fusing a few good
 * fixes it is legitimately better than any single report, and after a rejected burst it
 * is legitimately worse.
 *
 * [bearingDeg] is the direction of travel (north-clockwise degrees), null whenever the
 * observer is essentially stationary. A bearing derived from metre-scale noise points
 * nowhere in particular, and a compass rose that spins while the photographer stands
 * still is worse than no compass rose at all.
 */
data class FilteredPosition(
    val lat: Double,
    val lon: Double,
    val accuracyM: Double,
    val altitudeM: Double?,
    val speedMps: Double,
    val bearingDeg: Double?,
    val moving: Boolean,
) {
    /** Convenience for the geometry, which speaks [LatLon] everywhere. */
    val point: LatLon get() = LatLon(lat, lon)
}

/**
 * Motion turns on here and off at [MOVING_OFF_MPS] — about 5 km/h on, 1.8 km/h off.
 *
 * The gap is not cosmetic. Two thresholds are what keep the flag from chattering when
 * the speed estimate hovers at walking pace, and the ON threshold sits above the speed
 * that pure position noise can fake through [WINDOW_MAX_AGE_S] (measured at ~1 m/s for
 * 5 m fixes), so a standing observer never reads "moving".
 */
const val MOVING_ON_MPS: Double = 1.4
const val MOVING_OFF_MPS: Double = 0.5

/** Faster than this over the ground and the fix is lying — 70 m/s is 250 km/h. */
const val MAX_PLAUSIBLE_SPEED_MPS: Double = 70.0

/** Consecutive disagreeing fixes tolerated before the filter concedes it is wrong. */
const val MAX_CONSECUTIVE_REJECTS: Int = 5

/** Reported accuracy assumed when the platform gives none. Deliberately pessimistic. */
private const val ASSUMED_ACCURACY_M = 30.0

/** A fix claiming better than this is not believed; one claiming worse is capped. */
private const val ACCURACY_INPUT_FLOOR_M = 1.0
private const val ACCURACY_INPUT_CEIL_M = 500.0

/**
 * Never report better than this. The Kalman variance only knows about the noise it was
 * told about; multipath and datum error do not average away, so a sub-metre claim would
 * be a lie no matter how many fixes agreed.
 */
private const val ACCURACY_FLOOR_M = 2.0

/**
 * Reject a fix whose own accuracy is this much worse than the estimate we already hold,
 * but only once it is also absolutely bad. Merely mediocre fixes need no special case:
 * the gain already scales them into irrelevance.
 */
private const val ACCURACY_REJECT_FACTOR = 8.0
private const val ACCURACY_REJECT_MIN_M = 60.0

/** Sigmas of measurement + estimate noise allowed on top of the speed budget. */
private const val REJECT_MARGIN_SIGMAS = 3.0

/** A gap this long makes the old estimate worthless; start over rather than argue. */
private const val STALE_GAP_S = 20.0

/**
 * Process noise, metres per root-second, as `floor + fraction * speed`. The floor covers
 * a body that is not supposed to be moving at all; the speed term is the share of the
 * distance travelled that the dead-reckoned prediction gets wrong, which is what makes
 * the filter loosen up on the motorway and clamp down while parked.
 */
private const val PROCESS_NOISE_FLOOR_MPS = 0.7
private const val PROCESS_NOISE_SPEED_FRAC = 0.15

/** Dead reckoning needs a velocity worth propagating and a bounded gap to propagate it. */
private const val DEAD_RECKON_MIN_MPS = 1.0
private const val DEAD_RECKON_MAX_DT_S = 10.0

/**
 * Exponential time constants. Speed falls faster than it rises: a drop means the brakes
 * are on, and believing it late is what makes a filtered position sail past the point
 * where the car actually stopped.
 */
private const val SPEED_TAU_RISE_S = 3.0
private const val SPEED_TAU_FALL_S = 1.0
private const val BEARING_TAU_S = 2.0

/**
 * Altitude is smoothed an order of magnitude harder than position. Vertical GPS error is
 * 1.5-3x the horizontal error, and the value is only used as the observer height in the
 * ground-shift solve, where being 5 m wrong for 30 s beats being 20 m noisy forever.
 */
private const val ALTITUDE_TAU_S = 30.0

/** Trailing filtered positions kept for the fallback velocity estimate. */
private const val HISTORY_CAP = 64
private const val WINDOW_MAX_AGE_S = 10.0
private const val WINDOW_MIN_AGE_S = 2.0

/**
 * Displacement over the window is only believed beyond this many sigma, subtracted in
 * quadrature. Two smoothed positions ten seconds apart differ by metres of noise even
 * when nothing moved; without the subtraction a parked phone reports a slow drift, and
 * dead reckoning would then chase its own tail.
 *
 * The sigma is the worse of the window's two ends, not the current one. For the first
 * seconds after a seed the old end is a single raw fix while the estimate has already
 * converged, so the estimate's own walk toward truth — tens of metres on a 30 m fix — is
 * real travel of the filtered position, and a bound built from the new end alone reads it
 * as motion.
 */
private const val WINDOW_NOISE_SIGMAS = 3.0

/** The fix's own bearing is only meaningful once it is moving this fast. */
private const val BEARING_FROM_FIX_MIN_MPS = 2.0

/** Unit-vector length below which the recent directions disagree too much to publish. */
private const val BEARING_MIN_MAGNITUDE = 0.4

/**
 * Turns raw GPS fixes into something a map can follow without twitching.
 *
 * The estimator is a scalar Kalman filter on horizontal position: one variance in m^2
 * for both axes, inflated by process noise each step and collapsed by the fix's own
 * reported accuracy. Gain `var / (var + accuracy^2)` falls out of that, and it does the
 * right thing for free — a 4 m fix is nearly adopted, a 60 m fix barely moves the needle.
 *
 * The prediction step dead-reckons along the current velocity estimate instead of
 * standing still. A position-only filter has no way to know it is being dragged along a
 * motorway, so it trails the truth by `(1-K) * v * dt / K` — tens of metres at 25 m/s,
 * exactly the lag that makes "walk 300 m north" readouts crawl. Propagating first turns
 * that systematic lag into ordinary noise. Dead reckoning is gated on [moving] so a
 * standing observer can never be pushed around by a direction fitted to noise.
 *
 * Velocity comes from the fix when the platform provides it (Doppler-derived, far better
 * than differencing positions) and otherwise from the smoothed track over the last
 * [WINDOW_MAX_AGE_S], which is why the window is long: telling 1.4 m/s from 5 m of noise
 * needs a baseline, not a faster filter.
 *
 * Not thread-safe, and not meant to be: one instance per location stream.
 */
class PositionFilter {

    private var seeded = false
    private var lat = 0.0
    private var lon = 0.0

    /** Position variance in m^2, shared by both axes. */
    private var varM2 = 0.0

    private var altM: Double? = null
    private var speedMps = 0.0

    /**
     * Direction of travel as a unit-ish vector, north and east components — the same
     * trick `meanTrack` uses for aircraft, so 359 deg and 1 deg average to 0 and not to
     * 180. Kept incrementally rather than over a sample list (`meanTrack`'s shape) since
     * fixes arrive one at a time and the weighting here is exponential, not flat. Its
     * length doubles as a consistency measure: conflicting directions shrink it.
     */
    private var dirN = 0.0
    private var dirE = 0.0

    private var moving = false
    private var lastMs = 0.0
    private var rejects = 0

    /** Ring of accepted output positions. Preallocated; `update` allocates nothing here. */
    private val histLat = DoubleArray(HISTORY_CAP)
    private val histLon = DoubleArray(HISTORY_CAP)
    private val histMs = DoubleArray(HISTORY_CAP)

    /** Variance each sample was published with, for the window's noise bound. */
    private val histVar = DoubleArray(HISTORY_CAP)
    private var histCount = 0
    private var histHead = 0

    private var latest: FilteredPosition? = null

    fun reset() {
        seeded = false
        lat = 0.0
        lon = 0.0
        varM2 = 0.0
        altM = null
        speedMps = 0.0
        dirN = 0.0
        dirE = 0.0
        moving = false
        lastMs = 0.0
        rejects = 0
        histCount = 0
        histHead = 0
        latest = null
    }

    /**
     * Fuse one fix and return the current best estimate. Never returns null: a fix that
     * is ignored or rejected yields the estimate the filter already held.
     *
     * A non-finite fix never enters the state — one NaN would poison every later
     * comparison, since `NaN > limit` is false and so nothing would ever be rejected
     * again. With no estimate to fall back on it is echoed back instead: the geometry
     * downstream already checks [LatLon.isFinite], and inventing a plausible coordinate
     * would hide the problem rather than fix it.
     */
    fun update(fix: RawFix): FilteredPosition {
        val accM = sanitizedAccuracy(fix.accuracyM)
        if (!fix.lat.isFinite() || !fix.lon.isFinite() || !fix.timestampMs.isFinite()) {
            return latest ?: passthrough(fix, accM)
        }
        if (!seeded) return seed(fix, accM)

        val dtS = (fix.timestampMs - lastMs) / 1000.0
        // Out-of-order delivery happens on Android when a cached fix arrives late. The
        // fix is not wrong, just stale, so ignore it — but count it, because a device
        // whose clock runs backwards would otherwise freeze the filter forever.
        if (dtS < 0.0) return countReject(fix, accM)
        if (dtS > STALE_GAP_S) return seed(fix, accM)

        val jumpM = Geo.haversine(LatLon(lat, lon), LatLon(fix.lat, fix.lon))
        val allowedM = MAX_PLAUSIBLE_SPEED_MPS * dtS +
            REJECT_MARGIN_SIGMAS * (accM + sqrt(varM2))
        val impossibleJump = jumpM > allowedM
        val hopelessAccuracy = accM > ACCURACY_REJECT_FACTOR * max(sqrt(varM2), ACCURACY_FLOOR_M) &&
            accM > ACCURACY_REJECT_MIN_M

        // --- predict: dead reckon, then admit we are less sure than we were ---
        deadReckon(dtS)
        val qMps = PROCESS_NOISE_FLOOR_MPS + PROCESS_NOISE_SPEED_FRAC * speedMps
        varM2 += dtS * qMps * qMps
        lastMs = fix.timestampMs

        if (impossibleJump || hopelessAccuracy) {
            rejects++
            // Several fixes in a row cannot all be wrong in the same direction. If they
            // disagree with us this persistently, we are the ones who are wrong.
            if (rejects >= MAX_CONSECUTIVE_REJECTS) return seed(fix, accM)
            pushHistory()
            updateVelocity(dtS, fix, trustFix = false)
            return publish()
        }
        rejects = 0

        // --- correct ---
        val k = varM2 / (varM2 + accM * accM)
        val toFix = enuBetween(LatLon(lat, lon), LatLon(fix.lat, fix.lon))
        val blended = Geo.offset(LatLon(lat, lon), k * toFix.dE, k * toFix.dN)
        lat = blended.lat
        lon = blended.lon
        varM2 *= (1.0 - k)

        pushHistory()
        updateVelocity(dtS, fix, trustFix = true)
        smoothAltitude(dtS, fix.altitudeM)
        return publish()
    }

    /** Adopt the fix wholesale and forget everything else. */
    private fun seed(fix: RawFix, accM: Double): FilteredPosition {
        seeded = true
        lat = fix.lat
        lon = fix.lon
        varM2 = accM * accM
        altM = fix.altitudeM?.takeIf { it.isFinite() }
        speedMps = fix.speedMps?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
        dirN = 0.0
        dirE = 0.0
        // If the platform says we are doing 25 m/s, we are; but a re-seed has no
        // direction yet, so dead reckoning stays parked until a bearing forms.
        moving = speedMps >= MOVING_ON_MPS
        lastMs = fix.timestampMs
        rejects = 0
        histCount = 0
        histHead = 0
        pushHistory()
        return publish()
    }

    /** Junk in, junk out — but visibly, and without touching the state. */
    private fun passthrough(fix: RawFix, accM: Double): FilteredPosition = FilteredPosition(
        lat = fix.lat,
        lon = fix.lon,
        accuracyM = max(accM, ACCURACY_FLOOR_M),
        altitudeM = fix.altitudeM?.takeIf { it.isFinite() },
        speedMps = 0.0,
        bearingDeg = null,
        moving = false,
    )

    /** Ignore this fix, but let a persistent disagreement eventually force a re-seed. */
    private fun countReject(fix: RawFix, accM: Double): FilteredPosition {
        rejects++
        if (rejects >= MAX_CONSECUTIVE_REJECTS) return seed(fix, accM)
        return latest ?: publish()
    }

    /**
     * Move the estimate along the last known velocity. Skipped unless [moving], which is
     * what stops the pair "speed derived from displacement" / "displacement produced by
     * dead reckoning" from feeding each other into a phantom drift while parked.
     */
    private fun deadReckon(dtS: Double) {
        if (!moving || speedMps < DEAD_RECKON_MIN_MPS) return
        val mag = hypot(dirN, dirE)
        if (mag < BEARING_MIN_MAGNITUDE) return
        val stepM = speedMps * min(dtS, DEAD_RECKON_MAX_DT_S)
        val moved = Geo.offset(LatLon(lat, lon), stepM * dirE / mag, stepM * dirN / mag)
        lat = moved.lat
        lon = moved.lon
    }

    private fun updateVelocity(dtS: Double, fix: RawFix, trustFix: Boolean) {
        var windowSpeed: Double? = null
        var windowBearing: Double? = null
        val start = windowStart()
        if (start >= 0) {
            val ageS = (lastMs - histMs[start]) / 1000.0
            val from = LatLon(histLat[start], histLon[start])
            val here = LatLon(lat, lon)
            val travelledM = Geo.haversine(from, here)
            val noiseM =
                WINDOW_NOISE_SIGMAS * max(sqrt(max(varM2, histVar[start])), ACCURACY_FLOOR_M)
            // Quadrature, not plain subtraction: the noise is independent of the motion,
            // so it inflates the length rather than adding to it, and this correction
            // vanishes once the displacement is real. Both ends of the baseline carry
            // error, so the bound uses the worse of the two; in the steady state they are
            // equal and this is the same number the current variance alone would give.
            val signalM = sqrt(max(0.0, travelledM * travelledM - noiseM * noiseM))
            windowSpeed = signalM / ageS
            if (signalM > 0.0) {
                val d = enuBetween(from, here)
                windowBearing = (atan2(d.dE, d.dN) * Units.RAD_TO_DEG).mod(360.0)
            }
        }

        val reported = fix.speedMps?.takeIf { trustFix && it.isFinite() && it >= 0.0 }
        val targetSpeed = reported ?: windowSpeed
        if (targetSpeed != null) {
            val tau = if (targetSpeed >= speedMps) SPEED_TAU_RISE_S else SPEED_TAU_FALL_S
            speedMps += alphaFor(dtS, tau) * (targetSpeed - speedMps)
        }
        moving = when {
            speedMps >= MOVING_ON_MPS -> true
            speedMps <= MOVING_OFF_MPS -> false
            else -> moving
        }

        val fixBearing = fix.bearingDeg?.takeIf {
            trustFix && it.isFinite() && (reported ?: speedMps) >= BEARING_FROM_FIX_MIN_MPS
        }
        val targetBearing = fixBearing ?: windowBearing?.takeIf { moving }
        if (targetBearing != null) {
            val rad = targetBearing * Units.DEG_TO_RAD
            val a = alphaFor(dtS, BEARING_TAU_S)
            dirN += a * (cos(rad) - dirN)
            dirE += a * (sin(rad) - dirE)
        }
    }

    private fun smoothAltitude(dtS: Double, reported: Double?) {
        val z = reported?.takeIf { it.isFinite() } ?: return
        val prev = altM
        altM = if (prev == null) z else prev + alphaFor(dtS, ALTITUDE_TAU_S) * (z - prev)
    }

    private fun publish(): FilteredPosition {
        val mag = hypot(dirN, dirE)
        val bearing = if (moving && mag >= BEARING_MIN_MAGNITUDE) {
            (atan2(dirE, dirN) * Units.RAD_TO_DEG).mod(360.0)
        } else {
            null
        }
        val out = FilteredPosition(
            lat = lat,
            lon = lon,
            accuracyM = max(sqrt(varM2), ACCURACY_FLOOR_M),
            altitudeM = altM,
            speedMps = speedMps,
            bearingDeg = bearing,
            moving = moving,
        )
        latest = out
        return out
    }

    private fun pushHistory() {
        histLat[histHead] = lat
        histLon[histHead] = lon
        histMs[histHead] = lastMs
        histVar[histHead] = varM2
        histHead = (histHead + 1) % HISTORY_CAP
        if (histCount < HISTORY_CAP) histCount++
    }

    /**
     * Index of the longest usable baseline: the oldest sample still inside
     * [WINDOW_MAX_AGE_S]. Negative when the history is too short to say anything, which
     * is also the honest answer for the first couple of seconds after a re-seed.
     */
    private fun windowStart(): Int {
        val oldest = if (histCount < HISTORY_CAP) 0 else histHead
        for (i in 0 until histCount) {
            val idx = (oldest + i) % HISTORY_CAP
            val ageS = (lastMs - histMs[idx]) / 1000.0
            if (ageS <= WINDOW_MAX_AGE_S) return if (ageS >= WINDOW_MIN_AGE_S) idx else -1
        }
        return -1
    }
}

private fun sanitizedAccuracy(reported: Double?): Double {
    val a = reported ?: return ASSUMED_ACCURACY_M
    if (!a.isFinite() || a <= 0.0) return ASSUMED_ACCURACY_M
    return min(max(a, ACCURACY_INPUT_FLOOR_M), ACCURACY_INPUT_CEIL_M)
}

/** Fraction of the way to a new value after [dtS], for an exponential of constant [tauS]. */
private fun alphaFor(dtS: Double, tauS: Double): Double = 1.0 - exp(-max(dtS, 0.0) / tauS)

/**
 * Inverse of [Geo.offset]: the east-north displacement in metres from [from] to [to], in
 * the same flat-earth model, so an `enuBetween` then `offset` round trip is exact.
 */
private fun enuBetween(from: LatLon, to: LatLon): Enu = Enu(
    dE = (to.lon - from.lon) * Units.M_PER_DEG * cos(from.lat * Units.DEG_TO_RAD),
    dN = (to.lat - from.lat) * Units.M_PER_DEG,
)
