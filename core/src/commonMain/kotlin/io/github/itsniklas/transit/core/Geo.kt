package io.github.itsniklas.transit.core

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A geographic point, always latitude-first.
 *
 * The JavaScript carried two conventions — `offsetLL`/`observerFor` took and returned
 * `[lon, lat]` while `haversine`/`minDist` took `[lat, lon]`, reconciled by a single
 * hand-written swap inside `ribbon()`. One type removes the whole class of bug.
 */
data class LatLon(val lat: Double, val lon: Double) {
    val isFinite: Boolean get() = lat.isFinite() && lon.isFinite()
}

/** A local east-north displacement in metres. */
data class Enu(val dE: Double, val dN: Double)

/** {dLat, dLng} multipliers such that 1.0 is about one metre at this latitude. */
data class PerpDeg(val dLat: Double, val dLon: Double)

object Geo {

    /** Flat-earth offset. Equirectangular with the original's baked 111320 m/deg. */
    fun offset(p: LatLon, dE: Double, dN: Double): LatLon {
        val dLat = dN / Units.M_PER_DEG
        val dLon = dE / (Units.M_PER_DEG * cos(p.lat * PI / 180.0))
        return LatLon(p.lat + dLat, p.lon + dLon)
    }

    /** Great-circle distance in metres. */
    fun haversine(a: LatLon, b: LatLon): Double {
        val lat1 = a.lat * PI / 180.0
        val lat2 = b.lat * PI / 180.0
        val dLat = (b.lat - a.lat) * PI / 180.0
        val dLon = (b.lon - a.lon) * PI / 180.0
        val h = sin(dLat / 2.0) * sin(dLat / 2.0) +
            cos(lat1) * cos(lat2) * sin(dLon / 2.0) * sin(dLon / 2.0)
        return 2.0 * Units.EARTH_R_M * asin(sqrt(h))
    }

    /**
     * Minimum distance from [p] to any VERTEX of [line] — not to its segments.
     * Brute force, matching the original's `minDist`. Infinite for an empty line.
     */
    fun minDist(p: LatLon, line: List<LatLon>): Double {
        var best = Double.POSITIVE_INFINITY
        for (q in line) {
            val d = haversine(p, q)
            if (d < best) best = d
        }
        return best
    }

    /**
     * Direction from [a] to [b], degrees clockwise from north.
     *
     * Flat-earth, like everything else here: over the tens of kilometres this app draws,
     * the great-circle initial bearing differs by well under a degree, and this is only ever
     * used to orient a tick mark.
     */
    fun bearingDeg(a: LatLon, b: LatLon): Double {
        val dN = b.lat - a.lat
        val dE = (b.lon - a.lon) * cos((a.lat + b.lat) * 0.5 * PI / 180.0)
        if (dN == 0.0 && dE == 0.0) return 0.0
        return (atan2(dE, dN) * 180.0 / PI + 360.0) % 360.0
    }

    /**
     * East-north tangent perpendicular to A->B, as degree multipliers.
     * Note the original averages the two latitudes for `cosLat` and scales the
     * longitudes by it before differencing.
     */
    fun unitPerp(a: LatLon, b: LatLon): PerpDeg {
        val cosLat = cos((a.lat + b.lat) * 0.5 * PI / 180.0)
        val eA = a.lon * cosLat
        val nA = a.lat
        val eB = b.lon * cosLat
        val nB = b.lat
        var dx = eB - eA
        var dy = nB - nA
        val norm = hypot(dx, dy)
        if (norm < 1e-9) return PerpDeg(0.0, 0.0)
        dx /= norm
        dy /= norm
        // perpendicular (rotate 90 degrees): (-dy, dx) in (E, N)
        val pE = -dy
        val pN = dx
        return PerpDeg(pN / Units.M_PER_DEG, pE / (Units.M_PER_DEG * cosLat))
    }
}
