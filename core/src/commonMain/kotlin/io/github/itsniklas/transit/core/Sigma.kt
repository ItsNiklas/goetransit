package io.github.itsniklas.transit.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.tan

/** Hard cap so a misbehaving turn cannot paint the whole map. */
const val SIGMA_PERP_CAP_M: Double = 5000.0

/**
 * Perpendicular one-sigma for the confidence band, metres. Quadrature sum of:
 *  - a 10 m position floor
 *  - staleness: seenPos * v * 0.5
 *  - crosstrack from track-rate uncertainty: 0.5 * v * sigmaTheta * dt (quadratic in dt)
 *  - altitude error projected through the body: 0.3 * |vertical| * dt * cot(e)
 *
 * Note this deliberately sees the RAW track rate, not the smoothed one, so the band
 * still widens for a noisy aircraft even when the ribbon is drawn as straight.
 */
fun sigmaPerp(k: Kinematics, dtS: Double, e: Double): Double {
    val vMs = k.gs * Units.KT_TO_MS
    val trackRateDps = max(abs(k.trackRate), 0.05)
    val sigmaThetaRad = trackRateDps * dtS * Units.DEG_TO_RAD
    val sigmaCrosstrackM = vMs * sigmaThetaRad * dtS / 2.0

    val baroRateMs = max(abs(k.baroRate * Units.FPM_TO_MS), 1.0)
    val sigmaAltM = baroRateMs * dtS * 0.3
    val cotE = 1.0 / tan(e)
    val sigmaAltProjM = sigmaAltM * cotE

    val sigmaAgeM = k.seenPos * vMs * 0.5
    val sigmaPosM = 10.0

    val sigma = sqrt(
        sigmaPosM * sigmaPosM +
            sigmaAgeM * sigmaAgeM +
            sigmaCrosstrackM * sigmaCrosstrackM +
            sigmaAltProjM * sigmaAltProjM,
    )
    return min(sigma, SIGMA_PERP_CAP_M)
}
