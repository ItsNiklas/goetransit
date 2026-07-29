package io.github.itsniklas.transit.core

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * Solar and lunar position.
 *
 * Algorithms follow SunCalc (https://github.com/mourner/suncalc),
 * (c) 2011-2015 Vladimir Agafonkin, BSD-2-Clause, which in turn follows the standard
 * low-precision series from Meeus. Accuracy is around an arcminute — ample here, since
 * the sun and moon are about 32 arcminutes across and the aircraft position from ADS-B
 * is the dominant error term by orders of magnitude.
 *
 * One deliberate departure from SunCalc: the moon's altitude is corrected from
 * geocentric to **topocentric**. SunCalc omits that, which puts the moon up to 0.95 deg
 * too high near the horizon — several lunar radii, and enough to move the observer
 * ribbon a few hundred metres on the ground. For an app whose entire job is telling you
 * where to stand, that matters.
 */
internal object SunCalc {

    private const val RAD = PI / 180.0
    private const val DAY_MS = 86_400_000.0

    /** Julian day of the Unix epoch, and of J2000.0. */
    private const val J1970 = 2440588.0
    private const val J2000 = 2451545.0

    /** Obliquity of the ecliptic. */
    private const val OBLIQUITY = RAD * 23.4397

    /** Equatorial radius, km — for the lunar parallax correction. */
    private const val EARTH_RADIUS_KM = 6378.137

    private fun daysSinceJ2000(epochMs: Double): Double =
        epochMs / DAY_MS - 0.5 + J1970 - J2000

    private fun rightAscension(lon: Double, lat: Double): Double =
        atan2(sin(lon) * cos(OBLIQUITY) - tan(lat) * sin(OBLIQUITY), cos(lon))

    private fun declination(lon: Double, lat: Double): Double =
        asin(sin(lat) * cos(OBLIQUITY) + cos(lat) * sin(OBLIQUITY) * sin(lon))

    private fun azimuth(hourAngle: Double, phi: Double, dec: Double): Double =
        atan2(sin(hourAngle), cos(hourAngle) * sin(phi) - tan(dec) * cos(phi))

    private fun altitude(hourAngle: Double, phi: Double, dec: Double): Double =
        asin(sin(phi) * sin(dec) + cos(phi) * cos(dec) * cos(hourAngle))

    private fun siderealTime(d: Double, lw: Double): Double =
        RAD * (280.16 + 360.9856235 * d) - lw

    /** Meeus 16.4. Valid for positive altitudes; clamped below the horizon. */
    private fun atmosphericRefraction(h: Double): Double {
        val a = if (h < 0.0) 0.0 else h
        return 0.0002967 / tan(a + 0.00312536 / (a + 0.08901179))
    }

    private class Equatorial(val ra: Double, val dec: Double, val distanceKm: Double)

    private fun sunPosition(d: Double): Equatorial {
        val meanAnomaly = RAD * (357.5291 + 0.98560028 * d)
        val equationOfCentre = RAD * (
            1.9148 * sin(meanAnomaly) +
                0.02 * sin(2.0 * meanAnomaly) +
                0.0003 * sin(3.0 * meanAnomaly)
            )
        val perihelion = RAD * 102.9372
        val eclipticLongitude = meanAnomaly + equationOfCentre + perihelion + PI
        return Equatorial(
            ra = rightAscension(eclipticLongitude, 0.0),
            dec = declination(eclipticLongitude, 0.0),
            distanceKm = 149_598_000.0,
        )
    }

    private fun moonPosition(d: Double): Equatorial {
        val eclipticLon = RAD * (218.316 + 13.176396 * d)
        val meanAnomaly = RAD * (134.963 + 13.064993 * d)
        val meanDistance = RAD * (93.272 + 13.229350 * d)

        val lon = eclipticLon + RAD * 6.289 * sin(meanAnomaly)
        val lat = RAD * 5.128 * sin(meanDistance)
        val distanceKm = 385_001.0 - 20_905.0 * cos(meanAnomaly)

        return Equatorial(
            ra = rightAscension(lon, lat),
            dec = declination(lon, lat),
            distanceKm = distanceKm,
        )
    }

    /**
     * @return azimuth measured from **south**, clockwise, and altitude — both radians.
     * [bodyDir] converts the azimuth to the north-clockwise convention used everywhere
     * else in this app.
     */
    fun position(epochMs: Double, lat: Double, lon: Double, body: Body): AzEl {
        val lw = RAD * -lon
        val phi = RAD * lat
        val d = daysSinceJ2000(epochMs)

        val c = when (body) {
            Body.SUN -> sunPosition(d)
            Body.MOON -> moonPosition(d)
        }
        val hourAngle = siderealTime(d, lw) - c.ra

        var h = altitude(hourAngle, phi, c.dec)

        // Geocentric -> topocentric. Negligible for the sun (about 9 arcseconds) but up
        // to 0.95 deg for the moon, so apply it generally rather than special-casing.
        val horizontalParallax = asin(EARTH_RADIUS_KM / c.distanceKm)
        h -= horizontalParallax * cos(h)

        h += atmosphericRefraction(h)

        return AzEl(azimuth(hourAngle, phi, c.dec), h)
    }
}
