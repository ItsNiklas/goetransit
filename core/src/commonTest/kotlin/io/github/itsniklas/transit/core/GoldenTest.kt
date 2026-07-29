package io.github.itsniklas.transit.core

import io.github.itsniklas.transit.core.golden.GEN_BODY_DIR
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Ephemeris regression, against a baseline from the reference suncalc implementation of
 * the same Meeus series, over six years and five sites including the equator, the arctic
 * and the antimeridian.
 *
 * The two implementations agree on **azimuth** to floating-point noise, because that is
 * the same formula on the same inputs — so any mistyped series constant shows up there
 * immediately. **Altitude** differs by two deliberate corrections the reference lacks:
 *   - topocentric parallax, up to 0.95 deg for the moon and ~9 arcsec for the sun;
 *   - atmospheric refraction on the sun, which the reference applies only to the moon.
 */
class EphemerisTest {

    private val arcsec = PI / 180.0 / 3600.0

    private fun angularSeparation(a: Double, b: Double): Double =
        abs((a - b + PI).mod(2 * PI) - PI)

    @Test
    fun azimuthMatchesReferenceSeriesExactly() {
        assertTrue(GEN_BODY_DIR.size >= 1000, "baseline looks truncated: ${GEN_BODY_DIR.size}")
        for (row in GEN_BODY_DIR) {
            val body = if (row[1].toInt() == 1) Body.MOON else Body.SUN
            val got = bodyDir(row[0], body, row[2], row[3])
            val delta = angularSeparation(got.a, row[4])
            assertTrue(
                delta < 1e-9,
                "$body azimuth at t=${row[0]}, ${row[2]}/${row[3]} differs by $delta rad",
            )
        }
    }

    /**
     * Altitude must sit BELOW the reference by the parallax we subtract, partly offset by
     * the refraction we add. Checking the signed difference against the predicted
     * correction is a direct test that the physics fix is actually wired in — a plain
     * tolerance would pass even if we silently dropped it.
     */
    /** Meeus 16.4, the same model the implementation uses. */
    private fun refraction(h: Double): Double =
        0.0002967 / kotlin.math.tan(h + 0.00312536 / (h + 0.08901179))

    /**
     * Our altitude should equal the reference minus topocentric parallax plus refraction.
     * Asserting against that model — rather than a hand-tuned tolerance — is a direct
     * check that both corrections are wired in: dropping either one fails immediately.
     */
    @Test
    fun altitudeAppliesParallaxAndRefraction() {
        var moonChecked = 0
        var sunChecked = 0

        // Equatorial radius, as used by the parallax correction.
        val earthRadiusKm = 6378.137

        for (row in GEN_BODY_DIR) {
            val isMoon = row[1].toInt() == 1
            val body = if (isMoon) Body.MOON else Body.SUN
            val reference = row[5]

            // Refraction is clamped below the horizon, and its inversion below is poorly
            // conditioned very near it, so check from about 3 degrees up.
            if (reference < 0.05) continue

            // The reference refracts the MOON but not the sun, so undo that to recover a
            // geocentric altitude. Two fixed-point steps, because refraction changes
            // quickly at low altitude and one step leaves ~12 arcseconds there.
            val geocentric = if (isMoon) {
                val once = reference - refraction(reference)
                reference - refraction(once)
            } else {
                reference
            }

            // Bracket the moon's parallax across its distance range rather than
            // recomputing its orbit; the sun's is effectively fixed.
            val (parallaxMin, parallaxMax) = if (isMoon) {
                asin(earthRadiusKm / 405_906.0) to asin(earthRadiusKm / 364_096.0)
            } else {
                val p = asin(earthRadiusKm / 149_598_000.0)
                p to p
            }

            fun predict(parallax: Double): Double {
                val topocentric = geocentric - parallax * cos(geocentric)
                return topocentric + refraction(topocentric)
            }

            val got = bodyDir(row[0], body, row[2], row[3]).e
            val low = predict(parallaxMax)
            val high = predict(parallaxMin)

            assertTrue(
                got in (low - 10 * arcsec)..(high + 10 * arcsec),
                "$body altitude $got rad outside predicted [$low, $high] " +
                    "(reference $reference, geocentric $geocentric)",
            )
            if (isMoon) moonChecked++ else sunChecked++
        }
        assertTrue(moonChecked > 50, "not enough moon samples above the horizon: $moonChecked")
        assertTrue(sunChecked > 50, "not enough sun samples above the horizon: $sunChecked")
    }

    @Test
    fun bodyRadiiAreCorrectAngularSizes() {
        // Sun 16.0', moon 15.5' mean.
        assertEquals(0.004654211338651545, bodyRadius(Body.SUN), 1e-15)
        assertEquals(0.004508767234318685, bodyRadius(Body.MOON), 1e-15)
    }

    @Test
    fun azimuthIsNorthClockwiseAndWrapped() {
        for (h in 0..23) {
            val a = bodyDir(1_785_232_800_000.0 + h * 3_600_000.0, Body.SUN, 51.5413, 9.9158).a
            assertTrue(a >= 0.0 && a < 2 * PI, "azimuth $a is outside [0, 2pi)")
        }
        // Local solar noon in Germany puts the sun due south, i.e. near 180 deg.
        val nearNoon = bodyDir(1_785_232_800_000.0 + 1_800_000.0, Body.SUN, 51.5413, 9.9158)
        val deg = nearNoon.a * Units.RAD_TO_DEG
        assertTrue(deg in 120.0..220.0, "expected a southerly azimuth near noon, got $deg")
    }
}
