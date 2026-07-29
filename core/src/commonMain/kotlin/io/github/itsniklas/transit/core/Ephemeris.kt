package io.github.itsniklas.transit.core

import kotlin.math.PI

enum class Body(val key: String) {
    SUN("sun"),
    MOON("moon");

    companion object {
        fun of(key: String?): Body = if (key == "moon") MOON else SUN
    }
}

/**
 * Body direction as this app uses it: [a] is azimuth in radians measured
 * north-clockwise and wrapped to [0, 2pi); [e] is altitude in radians and may be
 * negative (callers gate on it).
 */
data class AzEl(val a: Double, val e: Double)

/** Angular radius of the photographed body, radians. Sun 16.0', moon 15.5' (mean). */
val BODY_R_RAD: Map<Body, Double> = mapOf(
    Body.SUN to (16.0 / 60.0) * PI / 180.0,
    Body.MOON to (15.5 / 60.0) * PI / 180.0,
)

fun bodyRadius(body: Body): Double = BODY_R_RAD.getValue(body)

/**
 * Where the body is, as seen from a point on the ground.
 *
 * The ephemeris reports azimuth from south; this converts to north-clockwise, which is
 * the convention used everywhere else here (and the one aircraft tracks use).
 */
fun bodyDir(epochMs: Double, body: Body, lat: Double, lon: Double): AzEl {
    val p = SunCalc.position(epochMs, lat, lon, body)
    val a = (p.a + PI).mod(2 * PI)
    return AzEl(a, p.e)
}
