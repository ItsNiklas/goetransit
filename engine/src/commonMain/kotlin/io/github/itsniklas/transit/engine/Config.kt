package io.github.itsniklas.transit.engine

import io.github.itsniklas.transit.core.Body
import io.github.itsniklas.transit.core.Defaults

/** What the user can change. */
data class Config(
    val body: Body = Body.SUN,
    /** How far you are willing to travel, metres. One of [Defaults.REACH_STOPS_M]. */
    val reachM: Double = Defaults.REACH_DEFAULT_M,
    /**
     * How far ahead to predict, seconds.
     *
     * Long enough that the default [reachM] is actually reachable inside it — otherwise the
     * app opens warning you that its own defaults do not agree, which is exactly the
     * incoherence the 80 km / 15 min pairing used to have.
     */
    val windowSec: Double = 900.0,
)

object Tuning {
    /** How often to ask for traffic. */
    const val POLL_INTERVAL_MS = 6_000L

    /**
     * How often to re-ask for just the aircraft you are locked onto.
     *
     * The feed carries roughly one position per second per aircraft, so the six-second area
     * poll throws most of that away and leaves the countdown dead-reckoned from data up to
     * six seconds old — worst at exactly the wrong moment. A single-aircraft query is one
     * record instead of a few hundred, and 6s + 2s averages 0.67 requests a second, inside
     * airplanes.live's published one-per-second guidance.
     */
    const val LOCKED_POLL_INTERVAL_MS = 2_000L

    /** Forget an aircraft this long after its last report. */
    const val STALE_AFTER_MS = 13_000L

    /** Trailing positions kept per aircraft; about six minutes of polls. */
    const val HISTORY_MAX = 60

    /** Positions closer than this in both axes are the same sample. */
    const val HISTORY_DEDUPE_DEG = 1e-5

    /** Default spacing between predicted points, seconds. */
    const val STEP_SEC_BASE = 30.0

    /** Above this turn rate, sample more finely so a curve still looks like a curve. */
    const val ADAPTIVE_STEP_ABOVE_DPS = 0.5

    /** Time constant for easing the drawn line toward the freshly predicted one. */
    const val EASE_TAU_S = 0.6

    /** Ignore frame gaps longer than this, so a stall does not make the line jump. */
    const val MAX_FRAME_DT_S = 0.1

    /**
     * Do not rewrite map geometry for movement smaller than this. Deliberately an
     * absolute distance and not a fraction of a pixel: a pixel-based threshold grows
     * without limit as you zoom out, and past a certain zoom nothing ever redraws.
     */
    const val MIN_REDRAW_MOVE_M = 1.0

    /** Request timeout. Without one, a hung request on bad signal stalls polling for good. */
    const val REQUEST_TIMEOUT_MS = 5_500L
}
