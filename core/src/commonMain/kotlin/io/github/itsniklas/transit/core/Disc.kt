package io.github.itsniklas.transit.core

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sin

/**
 * Geometry of the on-disc preview. 100 units = one body radius; y points DOWN, as in
 * the SVG the original drew.
 *
 * The silhouette sits at the chord's closest approach to the disc centre,
 * C = O - (O.vhat)vhat, so its distance from centre *is* the miss. Never clamped: a
 * far-off pass honestly leaves the view, and [arrowIndex] then says which way it went.
 */
data class DiscModel(
    /** Rotation of the apparent path, radians. */
    val phi: Double,
    /** Unit vector along the apparent path, sky frame. */
    val vhx: Double,
    val vhy: Double,
    /** Closest-approach point in units of body radii. */
    val cxR: Double,
    val cyR: Double,
    /** Closest-approach point in draw units (y already flipped). */
    val px: Double,
    val py: Double,
    /** Miss in body radii, and in degrees. */
    val missR: Double,
    val missDeg: Double,
    /** The aircraft's true angular length, in draw units. */
    val lenPx: Double,
    /** From 1.0 up — the view zooms out so the whole aircraft and its miss stay visible. */
    val zoom: Double,
    /** Half-extent of the square viewport in draw units. */
    val half: Double,
    val inView: Boolean,
    /** 0..7, starting at "east" and going counter-clockwise. */
    val arrowIndex: Int,
    val chordX1: Double,
    val chordY1: Double,
    val chordX2: Double,
    val chordY2: Double,
    /** Degrees, for rotating the silhouette in a y-down frame. */
    val rotationDeg: Double,
)

/** Matches the original's 8-way caption arrows, indexed by [DiscModel.arrowIndex]. */
val DISC_ARROWS: List<String> = listOf("→", "↗", "↑", "↖", "←", "↙", "↓", "↘")

/** How far the preview will zoom out. See [discGeometry]. */
private const val MAX_ZOOM = 8.0

/**
 * Beyond this, the reported miss is not a meaningful angle any more.
 *
 * The on-sky miss is a linearised offset — the ground offset divided by the slant range —
 * which is exact to a fraction of a percent for the fraction of a degree that matters and
 * diverges without bound once you are further off the line than the aircraft is away. Standing
 * 15 km off the line of something 3 km up yields "254 degrees", which is arithmetic rather
 * than geometry. Past this the honest statement is that the aircraft is nowhere near the body,
 * and the distance to walk is the number worth reading.
 */
const val MISS_ANGLE_MEANINGFUL_DEG: Double = 90.0

/**
 * The aircraft's apparent length as a multiple of the body's diameter.
 *
 * The honest answer to "how big will it look": below about 0.1 it is a speck on the disc,
 * around 0.5 an unmistakable aeroplane, above 1.0 bigger than the sun itself.
 */
fun apparentSize(lenM: Double, slantM: Double, bodyRadiusRad: Double): Double =
    lenM / slantM / (2.0 * bodyRadiusRad)

/**
 * @param lenM the type's length in metres (dims.first).
 * @param shapeRadius the silhouette's bounding radius in units of its length — see
 *   [Silhouette.boundingRadius]. Sizing the frame from the length alone leaves wide-winged
 *   types hanging over the edges at every orientation.
 */
fun discGeometry(m: MissResult, r: Double, lenM: Double, shapeRadius: Double = 0.5): DiscModel? {
    val sky = m.sky ?: return null
    if (!m.missRad.isFinite()) return null

    val phi = atan2(sky.vy, sky.vx)
    val vhx = cos(phi)
    val vhy = sin(phi)
    val dot = (sky.ox * vhx + sky.oy * vhy) / r
    val cxR = sky.ox / r - dot * vhx
    val cyR = sky.oy / r - dot * vhy
    val px = cxR * 100.0
    val py = -cyR * 100.0 // draw-space y points down
    val missR = m.missRad / r
    val missDeg = m.missRad * 180.0 / PI
    val lenPx = lenM / m.slantM / r * 100.0
    // Open the frame up until the aircraft and its offset from centre both fit.
    //
    // The cap matters more than it looks. Angular length is length over slant range, so a
    // helicopter at 1500 ft is about 2.6 solar diameters long and a light aircraft at 3000 ft
    // nearly one — the old 2x ceiling could not contain either, and drew them as a black slab
    // running off every edge. That reads as a broken scale rather than as a big aeroplane.
    // 8x holds ten solar diameters, which covers anything that is still flying.
    val zoom = min(MAX_ZOOM, max(1.0, (hypot(px, py) + lenPx * shapeRadius + 10.0) / 130.0))
    val half = round(130.0 * zoom)
    val inView = hypot(px, py) <= half - 8.0
    val arrowIndex =
        (round(((atan2(cyR, cxR) * 180.0 / PI + 360.0) % 360.0) / 45.0).toInt()) % 8

    val sx = vhx
    val sy = -vhy
    return DiscModel(
        phi = phi, vhx = vhx, vhy = vhy, cxR = cxR, cyR = cyR, px = px, py = py,
        missR = missR, missDeg = missDeg, lenPx = lenPx, zoom = zoom, half = half,
        inView = inView, arrowIndex = arrowIndex,
        chordX1 = px - sx * 600.0, chordY1 = py - sy * 600.0,
        chordX2 = px + sx * 600.0, chordY2 = py + sy * 600.0,
        // The silhouette is drawn nose toward -y, and this frame's y already points down,
        // so a clockwise turn of (90 - phi) lands the nose on the direction of travel
        // (cos phi, -sin phi). Rotating by -phi alone — right for a nose-right drawing —
        // leaves every aircraft square across its own flight path.
        rotationDeg = 90.0 - phi * 180.0 / PI,
    )
}
