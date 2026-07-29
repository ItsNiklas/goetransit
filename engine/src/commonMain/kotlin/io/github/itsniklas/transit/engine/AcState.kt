package io.github.itsniklas.transit.engine

import io.github.itsniklas.transit.core.AdsbAircraft
import io.github.itsniklas.transit.core.Effective
import io.github.itsniklas.transit.core.HistorySample
import io.github.itsniklas.transit.core.Kinematics
import io.github.itsniklas.transit.core.LatLon
import io.github.itsniklas.transit.core.MissResult
import io.github.itsniklas.transit.core.Ribbon
import io.github.itsniklas.transit.core.RibbonStep
import io.github.itsniklas.transit.core.hexColorArgb
import kotlin.math.abs

/**
 * Freshly computed prediction for one aircraft. Rebuilt on the slow clock.
 */
class Target(
    val ribbon: Ribbon,
    val band: List<LatLon>,
    /** Closest approach from the user to the observer line, metres. */
    val dMin: Double,
    val stepSec: Double,
) {
    val steps: List<RibbonStep> get() = ribbon.steps
}

/**
 * What is actually on screen: the observer line and band, exponentially eased toward
 * the target plus the dead-reckoning offset.
 *
 * Kept separate from [Target] because `steps` (times, azimuth, elevation, sigma) are
 * NEVER eased. Index alignment between [observers] and `target.steps` is therefore
 * load-bearing, and is re-seeded whenever the lengths change.
 */
class Displayed(
    var observers: MutableList<LatLon>,
    var band: MutableList<LatLon>,
)

/**
 * Per-aircraft runtime. Deliberately plain and mutable: it is invisible to Compose's
 * snapshot system, so mutating it every frame cannot trigger recomposition.
 */
class AcState(val hex: String) {

    lateinit var raw: AdsbAircraft
        internal set

    var callsign: String = hex
        internal set

    /** Deterministic per-aircraft colour, packed ARGB. */
    val colorArgb: Int = hexColorArgb(hex)

    /** Server sample epoch of the poll that produced [raw] — the dead-reckoning origin. */
    var t0Ms: Double = 0.0
        internal set

    /** Local wall-clock of the last time we saw this aircraft, for staleness eviction. */
    var lastSeenMs: Double = 0.0
        internal set

    val history: ArrayDeque<HistorySample> = ArrayDeque()

    /** Smoothed track / track-rate, recomputed once per poll. */
    var effective: Effective? = null
        internal set

    var target: Target? = null
        internal set

    var displayed: Displayed? = null
        internal set

    /** Last computed miss, cached for the sidebar. */
    var lastMiss: MissResult? = null
        internal set

    /** Dead-reckoned position for this frame. */
    var drLat: Double = 0.0
        internal set
    var drLon: Double = 0.0
        internal set
    var drTrackDeg: Double = 0.0
        internal set

    /**
     * The three distinct kinematics mixes the original used. Collapsing them changes
     * the geometry, so they are named explicitly here.
     */

    /** For the ribbon: smoothed track RATE, but the RAW track. */
    fun kinematicsForRibbon(): Kinematics {
        val eff = effective
        return raw.toKinematics().copy(trackRate = eff?.trackRate ?: raw.trackRate)
    }

    /** For dead reckoning and for the apparent-velocity term: fully smoothed. */
    fun kinematicsSmoothed(): Kinematics {
        val eff = effective ?: return raw.toKinematics()
        return raw.toKinematics().copy(track = eff.track, trackRate = eff.trackRate)
    }

    internal fun pushHistory(sample: HistorySample) {
        val last = history.lastOrNull()
        if (last != null &&
            abs(last.lat - sample.lat) < Tuning.HISTORY_DEDUPE_DEG &&
            abs(last.lon - sample.lon) < Tuning.HISTORY_DEDUPE_DEG
        ) {
            return
        }
        history.addLast(sample)
        while (history.size > Tuning.HISTORY_MAX) history.removeFirst()
    }

    /** Re-seed the displayed geometry when the target's vertex counts change. */
    internal fun seedDisplayed(t: Target) {
        val d = displayed
        val obs = t.ribbon.observers
        if (d == null || d.observers.size != obs.size || d.band.size != t.band.size) {
            displayed = Displayed(obs.toMutableList(), t.band.toMutableList())
        }
    }
}
