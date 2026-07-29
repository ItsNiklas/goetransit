package io.github.itsniklas.transit.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Aircraft planforms, as the real thing looks from above.
 *
 * The outlines are the Wikimedia Commons top-view silhouettes by Peter James Lowden
 * ("Boeing 7x7 silhouette.svg", "FlyingPete Icons-Cessna172-withProp.svg", CC BY-SA 4.0),
 * carried here as their original `d` attributes so they stay diffable against the source
 * and the attribution stays honest. Only the helicopter is drawn by hand — no Commons
 * equivalent existed.
 *
 * Two conventions, and both matter:
 *  - the origin is the centre of the shape, and
 *  - the **nose points toward negative y** ("up"), with the longest dimension 1.0.
 *
 * Nose-up is what a map marker needs: the Maps SDK rotates a flat marker clockwise from
 * north, so a nose-up bitmap turned by the aircraft's track lands on the right heading
 * with no correction. The disc preview reuses the same outlines, rotated onto the
 * apparent path across the body.
 *
 * Shared here rather than in either renderer so the icon on the map and the shadow on the
 * disc are always the same aircraft.
 */
class Silhouette(
    /** Closed polygons, each a flat run of x, y pairs. Overlaps union — never subtract. */
    val polygons: List<FloatArray>,
    /** Thin lines: rotor blades and the like. */
    val strokes: List<FloatArray> = emptyList(),
    /** Drawn at low opacity — the helicopter's rotor disc. */
    val faint: List<FloatArray> = emptyList(),
    /**
     * The length as a fraction of the unit box.
     *
     * Not always 1: a Cessna 172's wings are longer than its fuselage, so the span sets the
     * box and the length is 0.745 of it. The disc preview scales by true angular length, so
     * it needs this to avoid drawing a light aircraft as if it were airliner-sized.
     */
    val lengthFraction: Float,
) {
    /**
     * Radius of the smallest circle at the origin containing the whole shape, in units of the
     * aircraft's own **length**.
     *
     * Rotation-independent, which is why it is a circle and not a box: the disc preview turns
     * the silhouette to whatever angle the pass happens to have, so the frame has to hold the
     * shape at every orientation.
     *
     * Above 0.5 for anything whose span beats its length — a Cessna 172 (11.0 m across, 8.3 m
     * long) and a helicopter's rotor both do. Sizing the frame from length alone leaves those
     * hanging out over every edge, which is exactly what "the size is majorly off, especially
     * for helicopters" looked like.
     */
    val boundingRadius: Float = run {
        var maxSq = 0f
        for (run in polygons + strokes + faint) {
            var i = 0
            while (i + 1 < run.size) {
                val d = run[i] * run[i] + run[i + 1] * run[i + 1]
                if (d > maxSq) maxSq = d
                i += 2
            }
        }
        val frac = if (lengthFraction > 1e-6f) lengthFraction else 1f
        kotlin.math.sqrt(maxSq) / frac
    }
}

/**
 * One Commons outline, still in its own coordinates.
 *
 * The SVG wrapped each path in `scale(s) translate(tx,ty)` with `rotate(90)` on the path
 * itself, which lands the nose on +x. Applying that and then a further -90 degrees gives
 * the closed form used in [polygon]. Verified against the composed matrix.
 */
private class CommonsPath(val scale: Float, val tx: Float, val ty: Float, val d: String)

private val B738 = CommonsPath(
    scale = 0.016611f, tx = 32f, ty = -32f,
    d = "m 32,1.9 0.3,0.1 0.8,1.2 0.9,3.1 0.6,3.1 0.5,5.2 0,9.1 2.9,2.4 -0.1,-1 0,-1.5 0.1,-1.2 0.2,-0.4 2.7,0 0.2,0.4 0.1,1.2 0,1.5 -0.3,2.3 -0.4,0 -0.1,0.3 1.8,1 15.9,8.3 0.9,0.8 0.5,1.2 0,1.9 -0.4,-0.9 -0.7,-0.9 -11.4,-3.6 -0.1,0.8 -0.3,0.7 -0.3,-0.7 -0.1,-1 -4.2,-1 -0.1,0.8 -0.3,0.7 -0.3,-0.7 -0.1,-1 -1.2,-0.2 -0.6,0 -0.1,0.9 -0.3,0.7 -0.3,-0.7 -0.1,-0.9 -3.5,0 0,11.6 -0.1,2.7 -0.3,2.5 -0.7,2.4 9.1,7 0,2 -10.7,-3.2 -0.3,1 -0.2,0 -0.3,-1 -10.7,3.2 0,-2 9.2,-7 -0.7,-2.4 -0.4,-2.5 -0.1,-2.7 0,-11.6 -3.5,0 -0.1,0.9 -0.3,0.7 -0.3,-0.7 -0.1,-0.9 -0.6,0 -1.2,0.2 -0.1,1 -0.3,0.7 -0.3,-0.7 -0.1,-0.8 -4.2,1 -0.1,1 -0.3,0.7 -0.3,-0.7 -0.1,-0.8 -11.4,3.6 -0.7,0.9 -0.4,0.9 0,-1.9 0.5,-1.2 0.9,-0.8 15.9,-8.3 1.8,-1 -0.1,-0.3 -0.5,0 -0.2,-2.3 0,-1.5 0.1,-1.2 0.2,-0.4 2.7,0 0.2,0.4 0.1,1.2 0,1.5 -0.1,1 2.9,-2.4 0,-9.1 0.5,-5.2 0.6,-3.1 1,-3.1 0.7,-1.2 z",
)

private val B757 = CommonsPath(
    scale = 0.018248f, tx = 32f, ty = -32f,
    d = "m 32,4.6 0.2,0.1 0.3,0.3 0.6,0.8 0.7,1.7 0.3,2 0.1,2.5 0,12.8 0.6,1.1 3.1,1.7 -0.1,-1.1 0,-1.2 0.2,-1.1 0.1,-0.2 2.4,0 0.1,0.2 0.2,1.1 0,1.2 -0.2,1.6 -0.2,0 -0.1,0.7 13.3,7.1 0.3,0.5 0,2.3 -7.3,-2 -0.1,0.9 -0.2,-0.3 -0.1,-0.7 -3.3,-0.9 -0.1,0.7 -0.1,0.2 -0.1,-0.2 -0.1,-0.8 -2.1,-0.5 -1.4,0 -0.1,0.8 -0.1,0.2 -0.1,-0.2 -0.1,-0.8 -4.4,0 0,10.7 -0.1,1.9 -0.4,3.6 0.4,0.7 6.6,4.5 0,2.1 -7.8,-1.9 -0.2,0.8 -0.6,1.9 -0.2,0 -0.6,-1.9 -0.2,-0.8 -7.8,1.9 0,-2.1 6.6,-4.5 0.4,-0.7 -0.4,-3.6 -0.1,-1.9 0,-10.7 -4.4,0 -0.1,0.8 -0.1,0.2 -0.1,-0.2 -0.1,-0.8 -1.4,0 -2.1,0.5 -0.1,0.8 -0.1,0.2 -0.1,-0.2 -0.1,-0.7 -3.3,0.9 -0.1,0.7 -0.2,0.3 -0.1,-0.9 -7.3,2 0,-2.3 0.3,-0.5 13.3,-7.1 -0.1,-0.7 -0.2,0 -0.2,-1.6 0,-1.2 0.2,-1.1 0.1,-0.2 2.4,0 0.1,0.2 0.2,1.1 0,1.2 -0.1,1.1 3.1,-1.7 0.6,-1.1 0,-12.8 0.1,-2.5 0.3,-2 0.7,-1.7 0.6,-0.8 0.3,-0.3 z",
)

private val B777 = CommonsPath(
    scale = 0.018116f, tx = 32f, ty = -32f,
    d = "m 32,4.4 0.1,0 0.2,0.1 0.3,0.3 0.5,0.8 0.7,1.7 0.5,2 0.3,2.5 0,10.9 0.3,0.6 0.5,0.6 3.3,2.2 -0.2,-1.1 0,-1.6 0.2,-1.4 0.1,-0.2 3,0 0.1,0.2 0.2,1.4 0,1.6 -0.2,1.4 -0.4,0 -0.4,1.3 16.4,10.8 0.2,0.5 0.1,1.5 -9,-3.1 -0.1,0.6 -0.1,0.2 -0.1,-0.2 -0.1,-0.7 -4.2,-1.4 -0.1,0.6 -0.1,0.2 -0.1,-0.2 -0.1,-0.7 -2.5,-0.8 -1.8,0 -0.1,0.7 -0.1,0.2 -0.1,-0.2 -0.1,-0.7 -4.5,0 0,10.6 -0.2,1.9 -0.7,3.8 7.6,6.2 0.1,0.7 0,0.7 -0.1,0.7 -8.5,-3.1 -0.2,0.4 -0.5,1.8 -0.2,0 -0.5,-1.8 -0.2,-0.4 -8.5,3.1 -0.1,-0.7 0,-0.7 0.1,-0.7 7.6,-6.2 -0.7,-3.8 -0.2,-1.9 0,-10.6 -4.5,0 -0.1,0.7 -0.1,0.2 -0.1,-0.2 -0.1,-0.7 -1.8,0 -2.5,0.8 -0.1,0.7 -0.1,0.2 -0.1,-0.2 -0.1,-0.6 -4.2,1.4 -0.1,0.7 -0.1,0.2 -0.1,-0.2 -0.1,-0.6 -9,3.1 0.1,-1.5 0.2,-0.5 16.4,-10.8 -0.4,-1.3 -0.4,0 -0.2,-1.4 0,-1.6 0.2,-1.4 0.1,-0.2 3,0 0.1,0.2 0.2,1.4 0,1.6 -0.2,1.1 3.3,-2.2 0.5,-0.6 0.3,-0.6 0,-10.9 0.3,-2.5 0.5,-2 0.7,-1.7 0.5,-0.8 0.3,-0.3 0.2,-0.1 z",
)

private val B744 = CommonsPath(
    scale = 0.016155f, tx = 32.05f, ty = -32f,
    d = "m 32,1.1 0.1,0 0.2,0.1 0.2,0.2 0.3,0.4 0.4,0.9 0.5,1.6 0.6,2.4 0.3,2.3 0.2,2.8 0,6.1 0.2,1.3 0.6,0.9 6.1,5.6 -0.1,-0.7 -0.3,0 -0.2,-1.2 0,-1.2 0.1,-1 0.1,-0.3 2.1,0 0.1,0.3 0.1,1 0,1.2 -0.2,1.2 -0.3,0 -0.2,1.8 6.4,5.8 -0.1,-0.7 0,-1.2 0.1,-1 0.1,-0.3 2.1,0 0.1,0.3 0.1,1 0,1.2 -0.1,1.2 -0.3,0 -0.2,1.1 8.3,7.1 0.2,0.3 0.1,0.3 0.7,2.7 0,0.9 -0.7,-0.7 -9.1,-5.4 -1.9,-1.1 0,0.4 -0.1,0.5 -0.3,-0.5 -0.1,-0.7 -3.1,-1.8 0,0.4 -0.1,0.5 -0.3,-0.5 -0.1,-0.7 -1.4,-0.8 -3.2,-1 0,0.5 -0.1,0.5 -0.3,-0.5 -0.1,-0.7 -2,-0.6 0,0.5 -0.1,0.5 -0.3,-0.5 -0.1,-0.7 -2.2,-0.7 0,12.1 -0.3,3.7 -0.3,2.6 -0.4,1.9 0.2,0.4 7.4,6.6 0.2,0.3 0.1,0.3 0,1.9 -9.1,-2.5 -0.5,1.6 0,1.6 -0.1,0.1 -0.1,-0.1 0,-1.6 -0.5,-1.6 -9.1,2.5 0,-1.9 0.1,-0.3 0.2,-0.3 7.4,-6.6 0.2,-0.4 -0.4,-1.9 -0.3,-2.6 -0.3,-3.7 0,-12.1 -2.2,0.7 -0.1,0.7 -0.3,0.5 -0.1,-0.5 0,-0.5 -2,0.6 -0.1,0.7 -0.3,0.5 -0.1,-0.5 0,-0.5 -3.2,1 -1.4,0.8 -0.1,0.7 -0.3,0.5 -0.1,-0.5 0,-0.4 -3.1,1.8 -0.1,0.7 -0.3,0.5 -0.1,-0.5 0,-0.4 -11,6.5 -0.7,0.7 0,-0.9 0.7,-2.7 0.1,-0.3 0.2,-0.3 8.3,-7.1 -0.1,-1.1 -0.3,0 -0.2,-1.2 0,-1.2 0.1,-1 0.1,-0.3 2.1,0 0.1,0.3 0.1,1 0,1.2 -0.1,0.7 6.4,-5.8 -0.2,-1.8 -0.3,0 -0.2,-1.2 0,-1.2 0.1,-1 0.1,-0.3 2.1,0 0.1,0.3 0.1,1 0,1.2 -0.2,1.2 -0.3,0 -0.1,0.7 6.1,-5.6 0.7,-0.9 0.2,-1.3 -0.1,-6.1 0.2,-2.8 0.3,-2.3 0.6,-2.4 0.5,-1.6 0.4,-0.9 0.3,-0.4 0.2,-0.2 0.2,-0.1 z",
)

private val B727 = CommonsPath(
    scale = 0.016026f, tx = 32f, ty = -32f,
    d = "m 32,0.8 0.3,0.1 0.7,1.5 0.5,1.8 0.7,3 0.4,3.3 0,13.9 7,5.8 12.3,8.5 0.2,0.4 0.2,0.7 0.2,1 0.1,0.8 0,0.8 -0.3,0 0,0.1 -0.2,0 0,-0.3 -13.3,-5.7 -6.2,-1.4 0,3 -0.1,4.7 0.4,-0.1 0.1,-1.3 0.2,-0.2 1.5,0 0.2,0.2 0,2 -0.2,3.3 -0.2,1.1 -0.4,1 -1.1,0 -0.2,-0.2 -1.2,0.7 -0.2,1.9 -0.7,3.4 6.4,5.4 0.3,0.4 0.1,0.5 0,1.2 -0.2,0.7 -6.9,-2.2 -0.1,1.1 -0.1,0.9 -0.1,0.5 -0.1,0.1 -0.1,-0.1 -0.1,-0.5 -0.1,-0.9 -0.1,-1.1 -6.9,2.2 -0.2,-0.7 0,-1.2 0.1,-0.5 0.3,-0.4 6.4,-5.4 -0.7,-3.4 -0.2,-1.9 -1.2,-0.7 -0.2,0.2 -1.1,0 -0.4,-1 -0.2,-1.1 -0.2,-3.3 0,-2 0.2,-0.2 1.5,0 0.2,0.2 0.1,1.3 0.4,0.1 -0.1,-4.7 0,-3 -6.2,1.4 -13.3,5.7 0,0.3 -0.2,0 0,-0.1 -0.3,0 0,-0.8 0.1,-0.8 0.2,-1 0.2,-0.7 0.2,-0.4 12.3,-8.5 7,-5.8 0,-13.9 0.4,-3.3 0.7,-3 0.5,-1.8 0.7,-1.5",
)

private val CESSNA = CommonsPath(
    scale = 0.016129f, tx = 33.2f, ty = -32f,
    d = "m 32,10.1 0.4,0.8 0.3,1 4.7,0 0,0.2 -4.6,0.1 0.1,0.6 0.6,0 0.6,0.2 0.3,0.4 0.2,0.7 0.4,4.3 0.1,3 11.2,0 15.8,0.8 0.6,0.4 0.3,0.8 0,5 -16.7,2.1 -11.3,0 -2,16.2 8.2,1.6 0.5,0.3 0.1,0.5 0,2.9 -0.2,0.4 -0.4,0.2 -7.9,1.1 -1,-2.5 -0.1,5 -0.2,0.1 -0.2,-0.1 -0.1,-5 -1,2.5 -7.9,-1.1 -0.4,-0.2 -0.2,-0.4 0,-2.9 0.1,-0.5 0.5,-0.3 8.2,-1.6 -2,-16.2 -11.3,0 -16.7,-2.1 0,-5 0.3,-0.8 0.6,-0.4 15.8,-0.8 11.2,0 0.1,-3 0.4,-4.3 0.2,-0.7 0.3,-0.4 0.6,-0.2 0.6,0 0.1,-0.6 -4.7,-0.1 0,-0.2 4.8,0 0.3,-1 z",
)


/**
 * The path's vertices, transformed into the nose-up unit box.
 *
 * These `d` strings are one `m` followed by dozens of coordinate pairs and nothing else:
 * per SVG's implicit-lineto rule, pairs after a lowercase `m` are **relative linetos**. A
 * parser that misses that rule draws each silhouette as a single point.
 */
private fun CommonsPath.polygon(): FloatArray {
    val nums = ArrayList<Float>(256)
    for (tok in d.split(' ', ',', '\n')) {
        if (tok.isEmpty()) continue
        when (tok[0]) {
            'm', 'M', 'z', 'Z' -> continue
            else -> nums.add(tok.toFloat())
        }
    }
    val out = FloatArray(nums.size and 1.inv())
    var x = 0f
    var y = 0f
    var i = 0
    while (i + 1 < nums.size) {
        x += nums[i]
        y += nums[i + 1]
        out[i] = scale * (x + ty)
        out[i + 1] = scale * (y - tx)
        i += 2
    }
    return out
}

/** Which outline each class flies. Mirrors the shapes the web version shipped. */
private fun pathFor(cat: Cat): CommonsPath = when (cat) {
    Cat.QUAD -> B744
    Cat.WIDE -> B777
    Cat.B757 -> B757
    Cat.JET -> B738
    Cat.RJ, Cat.BIZ -> B727
    Cat.PROP, Cat.GA -> CESSNA
    // Handled separately; never reached.
    Cat.HELI -> B738
}

/** Parsed once per class: the strings never change, and this runs on the frame path. */
private val cache = HashMap<Cat, Silhouette>()

fun silhouetteFor(cat: Cat): Silhouette = cache.getOrPut(cat) {
    if (cat == Cat.HELI) helicopter() else fromCommons(pathFor(cat))
}

private fun fromCommons(p: CommonsPath): Silhouette {
    val poly = p.polygon()
    var minY = Float.MAX_VALUE
    var maxY = -Float.MAX_VALUE
    var i = 1
    while (i < poly.size) {
        if (poly[i] < minY) minY = poly[i]
        if (poly[i] > maxY) maxY = poly[i]
        i += 2
    }
    return Silhouette(polygons = listOf(poly), lengthFraction = maxY - minY)
}

/** An ellipse as a polygon. Smooth enough at icon sizes, and cheap. */
private fun ellipse(cx: Float, cy: Float, rx: Float, ry: Float, segments: Int = 28): FloatArray {
    val out = FloatArray(segments * 2)
    for (k in 0 until segments) {
        val a = 2.0 * PI * k / segments
        out[k * 2] = cx + rx * cos(a).toFloat()
        out[k * 2 + 1] = cy + ry * sin(a).toFloat()
    }
    return out
}

/**
 * A light helicopter from above: rotor disc, cabin, tail boom, fin, two blades.
 *
 * Hand-drawn because Commons has no matching top view. The rotor disc is what makes a
 * helicopter read as a helicopter at icon size — the fuselage alone looks like a bug.
 */
private fun helicopter(): Silhouette {
    val hubY = -0.22f
    // Proportioned off a light twin (H135: 12.2 m long, 1.8 m across the cabin, 10.2 m rotor).
    // The cabin is about a seventh of the length wide, not a third — too fat and it reads as a
    // beetle rather than a helicopter once it is only a few dozen pixels across.
    val cabin = ellipse(cx = 0f, cy = -0.265f, rx = 0.105f, ry = 0.235f)
    val boom = floatArrayOf(
        -0.052f, -0.10f,
        -0.021f, 0.40f,
        0.021f, 0.40f,
        0.052f, -0.10f,
    )
    val fin = floatArrayOf(
        -0.030f, 0.40f,
        0.030f, 0.40f,
        0.052f, 0.50f,
        -0.052f, 0.50f,
    )
    // Tail rotor, offset to one side as on the real thing.
    val tailRotor = ellipse(cx = 0.055f, cy = 0.440f, rx = 0.020f, ry = 0.055f, segments = 16)
    val hub = ellipse(cx = 0f, cy = hubY, rx = 0.045f, ry = 0.045f, segments = 12)
    val rotorDisc = ellipse(cx = 0f, cy = hubY, rx = 0.42f, ry = 0.42f, segments = 36)
    // Blades at plus and minus 45 degrees through the hub, so the disc reads as spinning
    // rather than as a solid ring.
    val t = 0.42f * 0.7071f
    val blades = listOf(
        floatArrayOf(-t, hubY - t, t, hubY + t),
        floatArrayOf(-t, hubY + t, t, hubY - t),
    )
    return Silhouette(
        polygons = listOf(cabin, boom, fin, tailRotor, hub),
        strokes = blades,
        faint = listOf(rotorDisc),
        lengthFraction = 1.0f,
    )
}
