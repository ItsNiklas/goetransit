package io.github.itsniklas.transit.core

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Small formatting helpers. `commonMain` has no `String.format`, so these exist rather
 * than being platform-specific — they are locale-independent by construction, which is
 * what we want for coordinates and angles anyway.
 */

/** Fixed decimal places, e.g. `12.3456.format(2) == "12.35"`. */
fun Double.format(decimals: Int): String {
    if (isNaN()) return "—"
    if (isInfinite()) return if (this > 0) "∞" else "-∞"
    if (decimals <= 0) return roundToLong().toString()

    var pow = 1L
    repeat(decimals) { pow *= 10 }
    val scaled = (abs(this) * pow).roundToLong()
    val sign = if (this < 0 && scaled != 0L) "-" else ""
    return "$sign${scaled / pow}.${(scaled % pow).toString().padStart(decimals, '0')}"
}

/**
 * `m:ss`, for a countdown.
 *
 * Non-finite input is a dash, not a crash: `roundToInt` throws on NaN, and an aircraft
 * with no computed transit legitimately has no time to one.
 */
fun formatCountdown(seconds: Double): String {
    if (!seconds.isFinite()) return "—"
    val total = seconds.roundToInt().coerceAtLeast(0)
    return "${total / 60}:${(total % 60).toString().padStart(2, '0')}"
}

/**
 * Time until the aircraft reaches the transit point.
 *
 * [secondsRaw] is unclamped and goes negative once the pass is behind the aircraft,
 * which is how "now" is detected.
 */
fun formatEta(secondsRaw: Double?): String = when {
    secondsRaw == null || !secondsRaw.isFinite() -> "—"
    secondsRaw <= 0.5 -> "now"
    else -> "in ${formatCountdown(secondsRaw)}"
}

/** Flight level, or a dash when the feed has no usable altitude. */
fun formatFlightLevel(altBaroFt: Double): String =
    if (altBaroFt.isFinite()) "FL${(altBaroFt / 100.0).roundToInt()}" else "—"

/**
 * A round distance, for a control whose values are already round.
 *
 * "5 km" rather than "5.00 km", and "1.5 km" rather than "1.50 km" — trailing zeros on a
 * slider read as precision the setting does not have.
 */
fun formatRoundDistance(metres: Double): String = when {
    !metres.isFinite() -> "—"
    metres < 1000.0 -> "${metres.roundToInt()} m"
    else -> {
        val km = metres / 1000.0
        if (abs(km - km.roundToInt()) < 0.05) "${km.roundToInt()} km" else "${km.format(1)} km"
    }
}
