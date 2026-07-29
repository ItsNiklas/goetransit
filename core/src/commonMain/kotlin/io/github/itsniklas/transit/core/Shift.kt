package io.github.itsniklas.transit.core

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * Ground shift (metres, east-north) such that an observer at point + shift sees the
 * aircraft in line with the body. [dhM] is aircraft altitude minus observer elevation.
 *
 * No guard against e -> 0 or e < 0; the callers gate on e > 0.02 rad.
 */
fun shift(dhM: Double, a: Double, e: Double): Enu {
    val k = dhM / tan(e)
    return Enu(-k * sin(a), -k * cos(a))
}

/**
 * Given an aircraft position and altitude (metres MSL), a body direction, and a fixed
 * observer elevation, return the observer's ground point.
 */
fun observerFor(
    acLat: Double,
    acLon: Double,
    acAltM: Double,
    a: Double,
    e: Double,
    zObsM: Double,
): LatLon {
    val s = shift(acAltM - zObsM, a, e)
    return Geo.offset(LatLon(acLat, acLon), s.dE, s.dN)
}
