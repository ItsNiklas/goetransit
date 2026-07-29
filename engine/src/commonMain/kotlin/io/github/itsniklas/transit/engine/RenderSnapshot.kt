package io.github.itsniklas.transit.engine

import io.github.itsniklas.transit.core.Cat
import io.github.itsniklas.transit.core.DiscModel

/**
 * Everything the UI is allowed to see, rebuilt when the traffic poll lands or the user
 * changes something. Immutable on purpose: it is the only structural state that reaches
 * the composition, so the per-frame animation cannot trigger recomposition.
 */
data class RenderSnapshot(
    val rows: List<TransitCandidate> = emptyList(),
    val status: StatusLines = StatusLines(),
    /** Present only while an aircraft is locked. */
    val selected: SelectedAircraft? = null,
    val lockedHex: String? = null,
    /** True until a real observer position is known, so the UI can ask for one. */
    val needsPosition: Boolean = false,
    val generation: Long = 0,
)

/**
 * One aircraft that could cross the body, ordered best-first by angular miss.
 *
 * Order is settled when the poll lands rather than continuously: re-sorting every frame
 * would let two aircraft with near-equal miss swap places several times a second.
 */
data class TransitCandidate(
    val hex: String,
    val callsign: String,
    val colorArgb: Int,
    /** Raw ICAO designator, e.g. "B752". */
    val typeCode: String?,
    /** Spelled out, e.g. "Boeing 757-200" — what the row actually shows. */
    val modelName: String,
    val cat: Cat,
    val flightLevel: String,
    val isBest: Boolean,
    /** Degrees per second, signed. Positive is a right turn; near zero is straight. */
    val turnRateDps: Double,
    /**
     * Wall-clock instant the aircraft reaches the transit point. The countdown is
     * derived from this in the UI so it ticks every second, instead of jumping whenever
     * the traffic poll happens to land.
     */
    val transitAtEpochMs: Double,
    val missDeg: Double,
    val missR: Double,
    val onDisc: Boolean,
    val durationS: Double?,
    val gsKt: Double,
    val slantKm: Double,
    val offLineKm: Double,
)

data class StatusLines(
    val acTotal: Int = 0,
    val nPass: Int = 0,
    val nReach: Int = 0,
    val nActive: Int = 0,
    val pollAgeS: Double = 0.0,
    val fetchMs: Long = 0,
    val errors: Int = 0,
    val bodyAzDeg: Double = 0.0,
    val bodyElDeg: Double = 0.0,
    val observerElevM: Double = 0.0,
    val observerElevFromGps: Boolean = false,
    val lastError: String? = null,
)

/**
 * The full picture for the aircraft you have locked onto: what it is, what the feed says,
 * and where it will cross the disc.
 */
data class SelectedAircraft(
    val hex: String,
    val callsign: String,
    val registration: String?,
    val typeCode: String?,
    val modelName: String,
    val cat: Cat,
    val colorArgb: Int,
    val flightLevel: String,
    val altitudeFt: Double,
    val gsKt: Double,
    val verticalFpm: Double,
    val trackDeg: Double,
    val rawTurnRateDps: Double,
    val usedTurnRateDps: Double,
    val smoothingMode: String,
    val straightness: Double?,
    val positionFixes: Int,
    val dataAgeS: Double,
    /**
     * Everything from here to [offLineKm] is null when this aircraft has no transit from
     * where you are standing — it is too far off the line, or the body is below the horizon.
     *
     * Nullable rather than NaN on purpose. You can lock onto any aircraft on the map, most
     * of which will never cross the sun, and a NaN that flows into a countdown or into the
     * capture log is a crash: `roundToInt` refuses to round it, and JSON cannot encode it.
     * Both of those happened. A null cannot be formatted by accident.
     */
    val transitAtEpochMs: Double?,
    val missDeg: Double?,
    val missR: Double?,
    val onDisc: Boolean,
    val durationS: Double?,
    val slantKm: Double?,
    val offLineKm: Double?,
    val lengthM: Double,
    val ribbonPoints: Int,
    val sampleStepS: Double,
    val sigmaNowM: Double,
    val sigmaEndM: Double,
    val lookAheadMin: Double,
    /** Null when the body is too low for the sky projection to mean anything. */
    val disc: DiscModel?,
    val bodyRadiusRad: Double,
)
