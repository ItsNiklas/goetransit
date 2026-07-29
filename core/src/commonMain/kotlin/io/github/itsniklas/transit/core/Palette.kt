package io.github.itsniklas.transit.core

import kotlin.math.abs

/**
 * Deterministic per-aircraft colour, derived from the ICAO hex ident.
 *
 * The original returned a CSS `hsl(h, 75%, 45%)` string and let the browser rasterise
 * it. The hash is reproduced bit-exactly: JavaScript's `(h * 31 + c) >>> 0` is a 32-bit
 * unsigned truncation, which Kotlin's `Int` multiplication already wraps identically —
 * only the final unsigned modulo needs care.
 */
fun hexColorHue(hex: String): Int {
    var h = 0
    for (ch in hex) h = h * 31 + ch.code
    // >>> 0 in JS, then % 360 on the unsigned value.
    return (h.toUInt() % 360u).toInt()
}

/** Packed ARGB, opaque. */
fun hexColorArgb(hex: String): Int = hslToArgb(hexColorHue(hex).toDouble(), 0.75, 0.45)

/**
 * CSS Color 4 `hsl()` to packed opaque ARGB.
 * h in degrees, s and l in [0, 1].
 */
fun hslToArgb(h: Double, s: Double, l: Double): Int {
    val hp = ((h % 360.0) + 360.0) % 360.0 / 60.0
    val c = (1.0 - abs(2.0 * l - 1.0)) * s
    val x = c * (1.0 - abs(hp % 2.0 - 1.0))
    val m = l - c / 2.0

    val (r1, g1, b1) = when {
        hp < 1.0 -> Triple(c, x, 0.0)
        hp < 2.0 -> Triple(x, c, 0.0)
        hp < 3.0 -> Triple(0.0, c, x)
        hp < 4.0 -> Triple(0.0, x, c)
        hp < 5.0 -> Triple(x, 0.0, c)
        else -> Triple(c, 0.0, x)
    }

    fun ch(v: Double): Int = ((v + m).coerceIn(0.0, 1.0) * 255.0 + 0.5).toInt()
    return (0xFF shl 24) or (ch(r1) shl 16) or (ch(g1) shl 8) or ch(b1)
}
