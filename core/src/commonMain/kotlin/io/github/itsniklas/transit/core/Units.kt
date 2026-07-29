package io.github.itsniklas.transit.core

import kotlin.math.PI

/** Unit conversions, kept bit-identical to the JavaScript original. */
object Units {
    const val FT_PER_M: Double = 3.28084
    const val KT_TO_MS: Double = 0.514444
    const val FPM_TO_MS: Double = 0.00508
    const val FT_TO_M: Double = 0.3048

    /** Mean Earth radius, metres. */
    const val EARTH_R_M: Double = 6371008.8

    /**
     * Metres per degree of latitude on the local tangent plane.
     *
     * Derived from [EARTH_R_M] rather than hard-coded, so the flat-earth approximation
     * and the haversine agree. A literal 111320 implies a 6378 km radius, which
     * disagrees with a 6371 km haversine by 0.11% — about 20 m over an 18 km ribbon,
     * which is the same order as the curvature correction we go to trouble to apply.
     */
    const val M_PER_DEG: Double = EARTH_R_M * PI / 180.0

    const val DEG_TO_RAD: Double = PI / 180.0
    const val RAD_TO_DEG: Double = 180.0 / PI

    fun flToMeters(fl: Double): Double = fl * 100.0 / FT_PER_M
}
