package io.github.itsniklas.transit.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A 64-bit LCG plus Box-Muller, so every scenario below is byte-identical on every run
 * and on every target. `Random.Default` would let a bad filter pass on a lucky seed.
 */
private class Lcg(private var state: Long) {
    fun nextDouble(): Double {
        state = state * 6364136223846793005L + 1442695040888963407L
        return (state ushr 11).toDouble() / (1L shl 53).toDouble()
    }

    fun nextGaussian(): Double {
        val u1 = max(nextDouble(), 1e-12)
        val u2 = nextDouble()
        return sqrt(-2.0 * ln(u1)) * cos(2.0 * PI * u2)
    }
}

/**
 * The filter is judged on behaviour, not on internals: spread against the raw input,
 * distance from a known truth, and whether the flags it publishes are usable.
 */
class PositionFilterTest {

    private val home = LatLon(51.5413, 9.9158)
    private val t0 = 1_785_232_800_000.0

    /** One fix drawn from a circular Gaussian of [accM] about [truth]. */
    private fun jitter(rng: Lcg, truth: LatLon, accM: Double): LatLon =
        Geo.offset(truth, accM * rng.nextGaussian(), accM * rng.nextGaussian())

    private fun fixAt(
        p: LatLon,
        tMs: Double,
        accM: Double? = 5.0,
        altM: Double? = null,
        speedMps: Double? = null,
        bearingDeg: Double? = null,
    ) = RawFix(p.lat, p.lon, accM, altM, speedMps, bearingDeg, tMs)

    private fun rms(v: List<Double>): Double = sqrt(v.sumOf { it * it } / v.size)

    /** Signed east-north offset from [a] to [b], metres, for along/cross-track splits. */
    private fun offsetM(a: LatLon, b: LatLon): Pair<Double, Double> = Pair(
        (b.lon - a.lon) * Units.M_PER_DEG * cos(a.lat * Units.DEG_TO_RAD),
        (b.lat - a.lat) * Units.M_PER_DEG,
    )

    private fun alongCourse(a: LatLon, b: LatLon, courseDeg: Double): Double {
        val (dE, dN) = offsetM(a, b)
        val c = courseDeg * Units.DEG_TO_RAD
        return dE * sin(c) + dN * cos(c)
    }

    /** Smallest signed angle from [b] to [a], degrees. */
    private fun bearingError(a: Double, b: Double): Double = ((a - b + 180.0).mod(360.0)) - 180.0

    // ------------------------------------------------------------------ standing still

    /**
     * Standing still under 5 m fixes. The filtered track must be several times tighter
     * than the raw one — a filter that merely copies its input passes nothing here — and
     * it must not invent motion, because a phantom bearing rotates the whole readout.
     */
    @Test
    fun standingStillIsFarSteadierThanTheRawStream() {
        val rng = Lcg(20260729L)
        val f = PositionFilter()
        val rawErr = mutableListOf<Double>()
        val filtErr = mutableListOf<Double>()
        val altErr = mutableListOf<Double>()
        var movingFrames = 0
        var bearingFrames = 0
        var maxSpeed = 0.0

        for (i in 0 until 120) {
            val p = jitter(rng, home, 5.0)
            val alt = 200.0 + 15.0 * rng.nextGaussian()
            val out = f.update(fixAt(p, t0 + i * 1000.0, altM = alt))
            if (out.moving) movingFrames++
            if (out.bearingDeg != null) bearingFrames++
            maxSpeed = max(maxSpeed, out.speedMps)
            assertTrue(out.accuracyM >= 2.0, "the filter must not claim sub-2 m accuracy")
            // Skip the first 20 while the estimate is still settling from one raw fix.
            if (i >= 20) {
                rawErr += Geo.haversine(p, home)
                filtErr += Geo.haversine(out.point, home)
                altErr += abs(out.altitudeM!! - 200.0)
            }
        }

        val ratio = rms(rawErr) / rms(filtErr)
        assertTrue(
            ratio >= 2.5,
            "filtered spread ${rms(filtErr)} m vs raw ${rms(rawErr)} m is only ${ratio}x tighter",
        )
        assertTrue(filtErr.max() < 8.0, "worst filtered excursion ${filtErr.max()} m is too far")
        assertEquals(0, movingFrames, "a stationary observer must never read as moving")
        assertEquals(0, bearingFrames, "no bearing may be published while stationary")
        assertTrue(maxSpeed < MOVING_ON_MPS, "position noise faked ${maxSpeed} m/s of speed")
        assertTrue(altErr.max() < 20.0, "smoothed altitude wandered ${altErr.max()} m")
    }

    /**
     * The same parked observer, but over several streams and at the accuracy the filter
     * assumes when the platform reports none. The velocity window measures the *filtered*
     * track, and for the first seconds after a seed that track is genuinely travelling:
     * the estimate is walking from one raw fix toward the truth, tens of metres of it on a
     * 30 m fix. Bound the window by the current variance alone and that walk reads as
     * several m/s of motion — a compass rose spinning on a tripod. One lucky seed hides
     * this; a handful does not.
     */
    @Test
    fun theAcquisitionWalkAfterASeedIsNotMistakenForMotion() {
        for (accM in listOf(5.0, 30.0)) {
            for (seed in listOf(6L, 13L, 17L, 24L)) {
                val rng = Lcg(seed)
                val f = PositionFilter()
                var maxSpeed = 0.0
                for (i in 0 until 180) {
                    val out = f.update(fixAt(jitter(rng, home, accM), t0 + i * 1000.0, accM = accM))
                    maxSpeed = max(maxSpeed, out.speedMps)
                    assertTrue(
                        !out.moving,
                        "acc $accM seed $seed frame $i: a parked observer read as moving",
                    )
                    assertNull(
                        out.bearingDeg,
                        "acc $accM seed $seed frame $i: bearing fitted to the acquisition walk",
                    )
                }
                assertTrue(maxSpeed < MOVING_OFF_MPS, "acc $accM seed $seed faked $maxSpeed m/s")
            }
        }
    }

    // ------------------------------------------------------------------------- driving

    /**
     * 25 m/s on a fixed course, with the platform supplying speed and bearing as a real
     * one does. The interesting failure is not noise but lag: a position-only filter
     * trails a constant-velocity target by tens of metres, so the along-track error is
     * asserted separately from the total.
     */
    @Test
    fun aSteadyDriveIsTrackedWithoutFallingBehind() {
        val course = 60.0
        val v = 25.0
        val rng = Lcg(777001L)
        val f = PositionFilter()
        val errs = mutableListOf<Double>()
        val along = mutableListOf<Double>()
        lateinit var out: FilteredPosition

        for (i in 0 until 120) {
            val t = i.toDouble()
            val truth = Geo.offset(
                home,
                v * t * sin(course * Units.DEG_TO_RAD),
                v * t * cos(course * Units.DEG_TO_RAD),
            )
            val p = jitter(rng, truth, 5.0)
            out = f.update(
                fixAt(p, t0 + t * 1000.0, altM = 200.0, speedMps = v, bearingDeg = course),
            )
            if (i >= 20) {
                errs += Geo.haversine(out.point, truth)
                along += alongCourse(truth, out.point, course)
            }
        }

        assertTrue(errs.max() < 20.0, "worst deviation from truth ${errs.max()} m")
        val bias = along.sum() / along.size
        assertTrue(abs(bias) < 4.0, "mean along-track bias $bias m — the filter is lagging")
        assertEquals(v, out.speedMps, 1.0, "reported speed should converge on the true speed")
        val bearing = assertNotNull(out.bearingDeg)
        assertTrue(abs(bearingError(bearing, course)) < 3.0, "bearing $bearing")
        assertTrue(out.moving, "25 m/s must read as moving")
    }

    /** Same drive, but the platform reports neither speed nor bearing. */
    @Test
    fun aSteadyDriveIsStillTrackedWithNoReportedVelocity() {
        val course = 60.0
        val v = 25.0
        val rng = Lcg(777001L)
        val f = PositionFilter()
        val errs = mutableListOf<Double>()
        val along = mutableListOf<Double>()
        lateinit var out: FilteredPosition

        for (i in 0 until 120) {
            val t = i.toDouble()
            val truth = Geo.offset(
                home,
                v * t * sin(course * Units.DEG_TO_RAD),
                v * t * cos(course * Units.DEG_TO_RAD),
            )
            out = f.update(fixAt(jitter(rng, truth, 5.0), t0 + t * 1000.0, altM = 200.0))
            if (i >= 20) {
                errs += Geo.haversine(out.point, truth)
                along += alongCourse(truth, out.point, course)
            }
        }

        assertTrue(errs.max() < 20.0, "worst deviation from truth ${errs.max()} m")
        val bias = along.sum() / along.size
        assertTrue(abs(bias) < 4.0, "mean along-track bias $bias m — the filter is lagging")
        assertEquals(v, out.speedMps, 2.5, "speed derived from displacement should land near 25")
        val bearing = assertNotNull(out.bearingDeg)
        assertTrue(abs(bearingError(bearing, course)) < 6.0, "bearing $bearing")
        assertTrue(out.moving)
    }

    /**
     * Driving due north with the reported bearing jittering across 0. Averaging the
     * angles as scalars would answer ~180, i.e. exactly backwards; the unit-vector mean
     * answers ~0.
     */
    @Test
    fun bearingAveragesAcrossNorthAndNotThroughSouth() {
        val rng = Lcg(31415L)
        val f = PositionFilter()
        lateinit var out: FilteredPosition
        for (i in 0 until 80) {
            val t = i.toDouble()
            val truth = Geo.offset(home, 0.0, 20.0 * t)
            out = f.update(
                fixAt(
                    jitter(rng, truth, 5.0), t0 + t * 1000.0,
                    speedMps = 20.0, bearingDeg = if (i % 2 == 0) 358.0 else 2.0,
                ),
            )
        }
        val bearing = assertNotNull(out.bearingDeg)
        assertTrue(
            abs(bearingError(bearing, 0.0)) < 5.0,
            "bearing $bearing should be near north, not near south",
        )
    }

    // ---------------------------------------------------------------- outlier handling

    /** One fix 5 km off must not move the estimate at all. */
    @Test
    fun aSingleWildOutlierIsRejected() {
        val rng = Lcg(4242L)
        val f = PositionFilter()
        lateinit var out: FilteredPosition
        for (i in 0 until 40) {
            out = f.update(fixAt(jitter(rng, home, 5.0), t0 + i * 1000.0, altM = 200.0))
        }
        val before = out.point

        val wild = Geo.offset(home, 3000.0, 4000.0)
        assertTrue(Geo.haversine(home, wild) > 4900.0, "the outlier must really be 5 km away")
        out = f.update(fixAt(wild, t0 + 40_000.0, altM = 200.0))
        assertTrue(
            Geo.haversine(before, out.point) < 0.5,
            "the outlier dragged the estimate ${Geo.haversine(before, out.point)} m",
        )
        assertTrue(Geo.haversine(out.point, home) < 5.0)

        for (i in 41 until 51) {
            out = f.update(fixAt(jitter(rng, home, 5.0), t0 + i * 1000.0, altM = 200.0))
        }
        assertTrue(
            Geo.haversine(out.point, home) < 6.0,
            "the filter should be right back on truth, not sulking near the outlier",
        )

        // A fix that admits to 400 m of error is not evidence either, however plausible
        // its position looks next to a 5 km jump.
        val vague = Geo.offset(home, 300.0, 0.0)
        val after = f.update(fixAt(vague, t0 + 52_000.0, accM = 400.0, altM = 200.0))
        assertTrue(
            Geo.haversine(out.point, after.point) < 0.5,
            "a 400 m-accuracy fix must not move a 2 m estimate",
        )
    }

    /**
     * The other half of outlier rejection: when the fixes keep insisting, they are right
     * and the filter is wrong. Rejecting forever would strand a user who came out of a
     * tunnel or whose phone was handed a stale cached position at startup.
     */
    @Test
    fun aGenuineTeleportIsEventuallyAdopted() {
        val rng = Lcg(90125L)
        val f = PositionFilter()
        lateinit var out: FilteredPosition
        for (i in 0 until 30) {
            out = f.update(fixAt(jitter(rng, home, 5.0), t0 + i * 1000.0, altM = 200.0))
        }

        val elsewhere = Geo.offset(home, 5000.0, 0.0)
        val dists = mutableListOf<Double>()
        for (i in 30 until 60) {
            out = f.update(fixAt(jitter(rng, elsewhere, 5.0), t0 + i * 1000.0, altM = 200.0))
            dists += Geo.haversine(out.point, elsewhere)
        }

        assertTrue(
            dists[2] > 1000.0,
            "the first few fixes at the new spot must still be treated as outliers",
        )
        assertTrue(
            dists[9] < 25.0,
            "after ten insistent fixes the filter must have moved; it is ${dists[9]} m away",
        )
        assertTrue(
            dists.drop(10).max() < 20.0,
            "and it must settle there, not oscillate: ${dists.drop(10).max()} m",
        )
    }

    // -------------------------------------------------------------------- moving flag

    /**
     * Drive, then coast at a speed inside the hysteresis band, then stop. The middle
     * phase is the point: at ~0.8 m/s the flag must stay set, because it was set on the
     * way up and nothing has fallen below the release threshold. A single-threshold
     * implementation drops out there, and a naive one chatters once per fix.
     */
    @Test
    fun theMovingFlagIsHystereticAndDoesNotChatter() {
        val rng = Lcg(60606L)
        val f = PositionFilter()
        var flips = 0
        var previous = false
        var travelled = 0.0
        var movingWhileCoasting: Boolean? = null
        lateinit var out: FilteredPosition

        for (i in 0 until 120) {
            val t = i.toDouble()
            val reported = when {
                i < 40 -> 25.0
                i < 80 -> if (i % 2 == 0) 0.6 else 1.2
                else -> 0.0
            }
            travelled += reported
            val truth = Geo.offset(home, 0.0, travelled)
            out = f.update(
                fixAt(
                    jitter(rng, truth, 5.0), t0 + t * 1000.0,
                    altM = 200.0, speedMps = reported, bearingDeg = 0.0,
                ),
            )
            if (out.moving != previous) {
                flips++
                previous = out.moving
            }
            if (i == 79) movingWhileCoasting = out.moving
        }

        assertEquals(true, movingWhileCoasting, "0.6-1.2 m/s after driving must still be moving")
        assertEquals(2, flips, "the flag should switch exactly twice: on, then off")
        assertTrue(!out.moving, "a stopped observer must read as stopped")
        assertNull(out.bearingDeg, "and must publish no bearing")
    }

    /**
     * Reported speed near zero is noisy in its own right; it must not be enough to trip
     * the flag or to publish a bearing, however random the reported heading is.
     */
    @Test
    fun jitteryReportedSpeedNearZeroDoesNotCountAsMoving() {
        for (seed in listOf(1L, 3L, 99L, 31337L)) {
            val rng = Lcg(seed)
            val f = PositionFilter()
            for (i in 0 until 200) {
                val p = jitter(rng, home, 5.0)
                val speed = abs(0.5 * rng.nextGaussian())
                val bearing = rng.nextDouble() * 360.0
                val out = f.update(
                    fixAt(p, t0 + i * 1000.0, altM = 200.0, speedMps = speed, bearingDeg = bearing),
                )
                assertTrue(!out.moving, "seed $seed frame $i: sub-m/s jitter read as motion")
                assertNull(out.bearingDeg, "seed $seed frame $i: bearing from noise")
            }
        }
    }

    // ---------------------------------------------------------------------- altitude

    /**
     * Position and altitude both step at the same fix. Position should be most of the way
     * there within ten fixes; altitude deliberately should not, because vertical GPS
     * error is larger and the value only sets the observer height in the ground-shift
     * solve, where quiet beats quick. It must still converge — heavy is not stuck.
     */
    @Test
    fun altitudeIsSmoothedFarHarderThanPositionButStillConverges() {
        val rng = Lcg(2718L)
        val f = PositionFilter()
        lateinit var out: FilteredPosition
        for (i in 0 until 40) {
            out = f.update(fixAt(jitter(rng, home, 5.0), t0 + i * 1000.0, altM = 200.0))
        }
        val basePoint = out.point
        val baseAlt = assertNotNull(out.altitudeM)

        val stepM = 40.0
        val stepped = Geo.offset(home, 0.0, stepM)
        var posAfterTen = 0.0
        var altAfterTen = 0.0
        for (i in 40 until 240) {
            out = f.update(fixAt(jitter(rng, stepped, 5.0), t0 + i * 1000.0, altM = 300.0))
            if (i == 49) {
                posAfterTen = offsetM(basePoint, out.point).second / stepM
                altAfterTen = (out.altitudeM!! - baseAlt) / (300.0 - baseAlt)
            }
        }

        assertTrue(posAfterTen > 0.75, "position only adopted $posAfterTen of a 40 m step in 10 s")
        assertTrue(altAfterTen < 0.45, "altitude adopted $altAfterTen of its step in 10 s — too eager")
        assertTrue(altAfterTen < posAfterTen / 2.0, "altitude must be the heavier of the two")
        val settled = (out.altitudeM!! - baseAlt) / (300.0 - baseAlt)
        assertTrue(settled > 0.9, "after 200 s the altitude must have arrived, got $settled")
    }

    // ------------------------------------------------------------ seeding and lifecycle

    @Test
    fun theFirstFixIsAdoptedWholesaleAndResetForgetsEverything() {
        val f = PositionFilter()
        val first = f.update(RawFix(home.lat, home.lon, null, null, null, null, t0))
        assertEquals(home.lat, first.lat, 0.0, "the first fix has nothing to be blended with")
        assertEquals(home.lon, first.lon, 0.0)
        assertEquals(30.0, first.accuracyM, 1e-9, "no reported accuracy means assume the worst")
        assertEquals(0.0, first.speedMps, 0.0)
        assertNull(first.altitudeM)
        assertNull(first.bearingDeg)
        assertTrue(!first.moving)

        // 55 km in one second is not a place we can have got to.
        val absurd = LatLon(home.lat + 0.5, home.lon)
        val rejected = f.update(fixAt(absurd, t0 + 1000.0, accM = 3.0))
        assertEquals(home.lat, rejected.lat, 1e-12, "an impossible speed must be rejected")

        f.reset()
        val reseeded = f.update(fixAt(absurd, t0 + 2000.0, accM = 3.0))
        assertEquals(absurd.lat, reseeded.lat, 0.0, "after reset there is nothing to disagree with")
        assertEquals(3.0, reseeded.accuracyM, 1e-9)
    }

    @Test
    fun outOfOrderFixesAreIgnoredAndLongGapsReSeed() {
        val rng = Lcg(31L)
        val f = PositionFilter()
        lateinit var out: FilteredPosition
        for (i in 0 until 20) {
            out = f.update(fixAt(jitter(rng, home, 5.0), t0 + i * 1000.0, altM = 200.0))
        }
        val held = out.point

        // A late-delivered cached fix, timestamped 14 s before the newest one.
        val stale = Geo.offset(home, 0.0, 1000.0)
        out = f.update(fixAt(stale, t0 + 5_000.0, altM = 200.0))
        assertEquals(0.0, Geo.haversine(held, out.point), 1e-9, "a stale fix must change nothing")

        // Ten minutes later, 30 km away: entirely possible, and the old estimate is worthless.
        val far = Geo.offset(home, 30_000.0, 0.0)
        out = f.update(fixAt(far, t0 + 620_000.0, accM = 8.0, altM = 210.0))
        assertEquals(0.0, Geo.haversine(far, out.point), 1e-6, "after a long gap, trust the fix")
        assertEquals(8.0, out.accuracyM, 1e-9)
    }

    /**
     * A NaN must never enter the state: comparisons against it are all false, so the
     * outlier gate would stop rejecting anything ever again.
     */
    @Test
    fun nonFiniteFixesNeverPoisonTheEstimate() {
        val f = PositionFilter()
        val junk = f.update(fixAt(LatLon(Double.NaN, home.lon), t0))
        assertTrue(!junk.lat.isFinite(), "junk in, junk out — but visibly")

        val good = f.update(fixAt(home, t0 + 1000.0))
        assertEquals(home.lat, good.lat, 0.0, "the first finite fix must seed cleanly")

        val infinite = f.update(fixAt(LatLon(Double.POSITIVE_INFINITY, home.lon), t0 + 2000.0))
        assertEquals(home.lat, infinite.lat, 0.0, "and later junk must return the held estimate")
        assertTrue(infinite.accuracyM.isFinite())
    }
}
