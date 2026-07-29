package io.github.itsniklas.transit.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SilhouetteTest {

    /**
     * The failure mode this exists for: SVG's implicit-lineto rule says the coordinate pairs
     * after a lowercase `m` are relative linetos with no command letter of their own. A parser
     * that expects an explicit `l` reads one point and stops, and every aircraft renders as a
     * dot — which looks like a scaling bug, not a parsing bug.
     */
    @Test
    fun everyOutlineIsAPolygonAndNotAPoint() {
        for (cat in Cat.entries) {
            val s = silhouetteFor(cat)
            val vertices = s.polygons.sumOf { it.size } / 2
            assertTrue(vertices >= 12, "$cat has only $vertices vertices")
            for (poly in s.polygons) {
                assertEquals(0, poly.size % 2, "$cat has an odd coordinate count")
            }
        }
        // The airliner outlines are the detailed Commons ones; a constructed planform would
        // have a dozen points, not a hundred.
        assertTrue(silhouetteFor(Cat.JET).polygons[0].size / 2 > 60)
        assertTrue(silhouetteFor(Cat.QUAD).polygons[0].size / 2 > 100)
    }

    /**
     * Nose toward -y, centred, and inside the unit box.
     *
     * Load-bearing on the map: the Maps SDK turns a flat marker clockwise from north, so a
     * nose-up bitmap rotated by the aircraft's track points the right way with no correction.
     * Nose-right — which is how the SVG sources are drawn — leaves every aircraft 90 degrees
     * off its own flight path.
     */
    @Test
    fun noseIsUpAndTheShapeIsCentred() {
        for (cat in Cat.entries) {
            val s = silhouetteFor(cat)
            var minX = Float.MAX_VALUE
            var maxX = -Float.MAX_VALUE
            var minY = Float.MAX_VALUE
            var maxY = -Float.MAX_VALUE
            var noseX = 0f
            for (poly in s.polygons) {
                var i = 0
                while (i < poly.size) {
                    val x = poly[i]
                    val y = poly[i + 1]
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) { minY = y; noseX = x }
                    if (y > maxY) maxY = y
                    i += 2
                }
            }
            assertTrue(minY >= -0.5001f && maxY <= 0.5001f, "$cat y out of box: $minY..$maxY")
            assertTrue(minX >= -0.5001f && maxX <= 0.5001f, "$cat x out of box: $minX..$maxX")
            // The frontmost point is the nose, and it sits on the centreline.
            assertTrue(abs(noseX) < 0.02f, "$cat nose off centre at x=$noseX")
            assertTrue(abs(minX + maxX) < 0.02f, "$cat not centred in x")
            assertEquals(maxY - minY, s.lengthFraction, 1e-4f, "$cat length fraction")
        }
    }

    /**
     * A Cessna 172's span (11.0 m) exceeds its length (8.3 m), so the span sets the unit box
     * and the length is 0.745 of it. Scaling the outline by the length alone draws a light
     * aircraft a third too large on the disc.
     */
    @Test
    fun lightAircraftIsWiderThanItIsLong() {
        assertEquals(0.745f, silhouetteFor(Cat.GA).lengthFraction, 0.01f)
        assertEquals(1.0f, silhouetteFor(Cat.JET).lengthFraction, 1e-4f)
    }

    @Test
    fun helicopterHasBladesAndARotorDisc() {
        val heli = silhouetteFor(Cat.HELI)
        assertEquals(2, heli.strokes.size)
        assertEquals(1, heli.faint.size)
    }

    /** Parsed once, not per frame: this runs for every icon bitmap and every disc redraw. */
    @Test
    fun outlinesAreCached() {
        assertTrue(silhouetteFor(Cat.WIDE) === silhouetteFor(Cat.WIDE))
    }

    /**
     * The disc preview turns the silhouette onto the aircraft's apparent path.
     *
     * Nose-up is (0, -1); a clockwise screen rotation by theta sends it to
     * (sin theta, -cos theta), and the direction of travel in the preview's y-down frame is
     * (cos phi, -sin phi). Only theta = 90 - phi satisfies that. Rotating by -phi is right for
     * a nose-right drawing and leaves the aircraft flying sideways for a nose-up one.
     */
    @Test
    fun discRotationPointsTheNoseAlongTheApparentPath() {
        val r = bodyRadius(Body.SUN)
        for (phiDeg in listOf(0.0, 37.0, 90.0, 143.0, 180.0, -45.0, -120.0)) {
            val phi = phiDeg * PI / 180.0
            val m = MissResult(
                foot = Foot(distanceM = 0.0, dtS = 60.0, dtRaw = 60.0, idx = 0, t = 0.0),
                missRad = 0.3 * r,
                slantM = 10_000.0,
                altAtFoot = 10_000.0,
                elAtFoot = 1.0,
                azAtFoot = 2.0,
                sky = SkyFrame(
                    ox = 0.3 * r,
                    oy = 0.0,
                    vx = 1e-3 * cos(phi),
                    vy = 1e-3 * sin(phi),
                    vNorm = 1e-3,
                ),
            )
            val disc = discGeometry(m, r, lenM = 40.0)!!
            val theta = disc.rotationDeg * PI / 180.0
            val noseX = sin(theta)
            val noseY = -cos(theta)
            val wantX = cos(phi)
            val wantY = -sin(phi)
            assertTrue(
                hypot(noseX - wantX, noseY - wantY) < 1e-9,
                "phi=$phiDeg: nose (${noseX}, ${noseY}) should be (${wantX}, ${wantY})",
            )
        }
    }
}

class DimensionsTest {

    /**
     * The disc preview scales the silhouette by true angular length, so an unknown type must
     * not inherit a narrowbody's 40 m. A Daher TBM is 10.7 m: four times smaller, which is the
     * difference between a recognisable aeroplane and a speck.
     */
    @Test
    fun unknownTypesFallBackToTheirClassAndNotToAnAirliner() {
        assertEquals(10.7, dimsFor("TBM9").first, 0.01)
        // Not in the table, but the rules class it as light.
        assertTrue(dimsFor("P28B").first < 15.0, "light aircraft got ${dimsFor("P28B").first} m")
        assertTrue(dimsFor("R22").first < 15.0)
        assertTrue(dimsFor("A339").first > 55.0)
        // A widebody with no table entry still gets a widebody's length.
        assertTrue(dimsFor("B77L").first > 55.0, "unknown widebody got ${dimsFor("B77L").first} m")
        // With nothing at all to go on, the generic narrowbody remains.
        assertEquals(DEFAULT_DIMS, dimsFor(null))
        assertEquals(DEFAULT_DIMS, dimsFor(""))
        // The emitter category alone is enough to avoid the worst case.
        assertTrue(dimsFor(null, "A1").first < 15.0, "light emitter category ignored")
    }

    /** Every table entry is a plausible aircraft, so a typo cannot pass unnoticed. */
    @Test
    fun tabledDimensionsArePlausible() {
        for ((code, dims) in TYPE_DIMS) {
            val (len, span) = dims
            assertTrue(len in 5.0..85.0, "$code length $len")
            assertTrue(span in 5.0..85.0, "$code span $span")
            // Nothing flies with a span over three times its length, or under a third.
            assertTrue(span / len in 0.33..3.0, "$code aspect ${span / len}")
        }
    }
}

class DiscScaleTest {

    private fun disc(
        lenM: Double,
        slantM: Double,
        missR: Double,
        cat: Cat = Cat.JET,
    ): DiscModel {
        val r = bodyRadius(Body.SUN)
        val m = MissResult(
            foot = Foot(distanceM = 0.0, dtS = 60.0, dtRaw = 60.0, idx = 0, t = 0.0),
            missRad = missR * r,
            slantM = slantM,
            altAtFoot = slantM,
            elAtFoot = 1.0,
            azAtFoot = 2.0,
            sky = SkyFrame(ox = missR * r, oy = 0.0, vx = 1e-3, vy = 0.0, vNorm = 1e-3),
        )
        return discGeometry(m, r, lenM, silhouetteFor(cat).boundingRadius.toDouble())!!
    }

    /**
     * The whole aircraft has to fit the frame.
     *
     * Angular size is length over slant range, so anything low is enormous: a light helicopter
     * at 1500 ft is about 2.6 solar diameters long. The old 2x zoom ceiling could not contain
     * that and drew it as a slab running off every edge, which reads as a broken scale.
     */
    @Test
    fun theFrameOpensUntilTheAircraftFits() {
        val cases = listOf(
            listOf("737 at FL350", 39.5, 10_700.0, Cat.JET),
            listOf("A380 at FL380", 72.7, 11_600.0, Cat.QUAD),
            listOf("C172 at 3000 ft", 8.3, 950.0, Cat.GA),
            listOf("H135 at 1500 ft", 12.2, 500.0, Cat.HELI),
            listOf("H135 at 500 ft", 12.2, 170.0, Cat.HELI),
            listOf("TBM at 5000 ft", 10.7, 1_600.0, Cat.GA),
        )
        for (c in cases) {
            val name = c[0] as String
            val lenM = c[1] as Double
            val slantM = c[2] as Double
            val cat = c[3] as Cat
            val d = disc(lenM, slantM, missR = 0.3, cat = cat)
            // The bounding CIRCLE has to fit, not just the length: the silhouette is turned to
            // whatever angle the pass has, and a Cessna is wider than it is long.
            val drawnRadius = d.lenPx * silhouetteFor(cat).boundingRadius
            assertTrue(
                hypot(d.px, d.py) + drawnRadius <= d.half,
                "$name: reaches ${hypot(d.px, d.py) + drawnRadius} in a half-frame of ${d.half}",
            )
            assertTrue(d.zoom >= 1.0, "$name zoomed in past the disc")
        }
    }

    /** An ordinary airliner still fills a comfortable share of the frame, not a speck. */
    @Test
    fun ordinaryAirlinersAreNotShrunkByTheNewCeiling() {
        val d = disc(39.5, 10_700.0, missR = 0.3)
        assertEquals(1.0, d.zoom, 1e-9, "a 737 overhead should need no zoom out")
        assertTrue(d.lenPx / (2 * d.half) > 0.25, "737 fills only ${d.lenPx / (2 * d.half)}")
    }

    /** The readout in the pane and the drawing come from the same angular size. */
    @Test
    fun apparentSizeMatchesWhatIsDrawn() {
        val r = bodyRadius(Body.SUN)
        for ((lenM, slantM) in listOf(39.5 to 10_700.0, 12.2 to 500.0, 8.3 to 950.0)) {
            val d = disc(lenM, slantM, missR = 0.0)
            // lenPx is in units where the disc RADIUS is 100, so a diameter is 200.
            assertEquals(d.lenPx / 200.0, apparentSize(lenM, slantM, r), 1e-9)
        }
        // The sanity anchor: a 737 at FL350 is a bit under half the sun's width.
        assertEquals(0.40, apparentSize(39.5, 10_700.0, r), 0.02)
        // And a helicopter low down is several times it.
        assertTrue(apparentSize(12.2, 500.0, r) > 2.0)
    }
}

class TypeCategoryTest {

    /**
     * A table because the rules are ordered and overlapping, so a fix for one family
     * routinely breaks another. Each of these has actually been wrong at some point.
     */
    @Test
    fun typesLandInTheRightClass() {
        val expected = listOf(
            // The trap this comment has always carried: C17 is a Globemaster, C172 is a Cessna.
            "C17" to Cat.QUAD, "C172" to Cat.GA, "C152" to Cat.GA, "C208" to Cat.PROP,
            "B744" to Cat.QUAD, "A388" to Cat.QUAD, "A400" to Cat.QUAD,
            "B752" to Cat.B757, "B753" to Cat.B757,
            "B77W" to Cat.WIDE, "A359" to Cat.WIDE, "B789" to Cat.WIDE, "A333" to Cat.WIDE,
            "B738" to Cat.JET, "A20N" to Cat.JET, "BCS3" to Cat.JET,
            // RJ is the rear-engined T-tail shape, so the E-Jets sit in JET with the 737
            // outline rather than under the 727 trijet.
            "CRJ9" to Cat.RJ, "E145" to Cat.RJ, "MD82" to Cat.RJ, "F100" to Cat.RJ,
            "E190" to Cat.JET, "E295" to Cat.JET,
            "AT76" to Cat.PROP, "DH8D" to Cat.PROP, "B190" to Cat.PROP, "SB20" to Cat.PROP,
            // Beech: a jet, two turboprops and four pistons, all sharing a prefix.
            "BE40" to Cat.BIZ,
            "BE20" to Cat.PROP, "BE30" to Cat.PROP, "B350" to Cat.PROP, "BE9L" to Cat.PROP,
            "BE35" to Cat.GA, "BE33" to Cat.GA, "BE58" to Cat.GA, "BE76" to Cat.GA,
            "GLF6" to Cat.BIZ, "C56X" to Cat.BIZ, "LJ45" to Cat.BIZ, "PC24" to Cat.BIZ,
            "TBM9" to Cat.GA, "PC12" to Cat.GA, "P28A" to Cat.GA, "SR22" to Cat.GA,
            "DA42" to Cat.GA, "RV14" to Cat.GA, "M20P" to Cat.GA,
            "EC35" to Cat.HELI, "R44" to Cat.HELI, "H125" to Cat.HELI, "A139" to Cat.HELI,
        )
        for ((code, want) in expected) {
            assertEquals(want, typeCategory(code, null), "$code")
        }
    }

    /**
     * A type the app can name should also be a type it can size and draw.
     *
     * The Bonanza was the case that made this worth asserting: the model table knew
     * "Beechcraft Bonanza 35" while the rules matched nothing, so it was drawn as an airliner
     * and told it was 38 m long.
     */
    @Test
    fun everyNamedLightAircraftIsSizedLikeOne() {
        val suspicious = knownAircraftTypes.filter { code ->
            val name = aircraftModelName(code) ?: return@filter false
            val light = listOf("Cessna 1", "Cessna 2", "Piper", "Bonanza", "Baron", "Cirrus",
                "Diamond", "Mooney", "Robin", "Van's").any { name.startsWith(it) }
            light && dimsFor(code).first > 20.0
        }
        assertTrue(suspicious.isEmpty(), "named light aircraft sized as airliners: $suspicious")
    }
}
