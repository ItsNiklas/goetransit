package io.github.itsniklas.transit.core

import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The transit geometry, tested on its own terms: does it produce the right answer, and
 * does it hold the invariants the rest of the app relies on.
 */
class GeometryTest {

    private val epochMs = 1_785_232_800_000.0 // 2026-07-28T10:00:00Z, sun high over Germany
    private val cruising = Kinematics(
        lat = 51.5413, lon = 9.9158, altBaroFt = 35_000.0,
        gs = 450.0, track = 270.0, trackRate = 0.0, baroRate = 0.0, seenPos = 1.0,
    )

    /**
     * The observer stands several kilometres from the aircraft, where the body's
     * elevation differs measurably through Earth curvature. Evaluating the body at the
     * aircraft and stopping there puts the ribbon ~20 m off; one refinement at the
     * guessed observer converges to centimetres.
     */
    @Test
    fun observerSolutionConvergesAndTheFirstGuessIsNotGoodEnough() {
        val altM = 35_000.0 * Units.FT_TO_M
        val zObs = 200.0

        val atAircraft = bodyDir(epochMs, Body.SUN, cruising.lat, cruising.lon)
        val guess = observerFor(cruising.lat, cruising.lon, altM, atAircraft.a, atAircraft.e, zObs)

        val atObserver = bodyDir(epochMs, Body.SUN, guess.lat, guess.lon)
        val refined = observerFor(cruising.lat, cruising.lon, altM, atObserver.a, atObserver.e, zObs)

        val correction = Geo.haversine(guess, refined)
        assertTrue(correction > 5.0, "the refinement should move the observer metres, got $correction m")

        val third = bodyDir(epochMs, Body.SUN, refined.lat, refined.lon)
        val settled = observerFor(cruising.lat, cruising.lon, altM, third.a, third.e, zObs)
        assertTrue(Geo.haversine(refined, settled) < 0.20, "a second refinement should be centimetres")
    }

    @Test
    fun ribbonIsSampledInclusivelyAndStaysAligned() {
        val ribbon = buildRibbon(cruising, epochMs, Body.SUN, windowSec = 600.0, stepSec = 30.0, zObsM = 200.0)
        assertEquals(21, ribbon.size, "10 minutes at 30 s steps, both ends included")
        assertTrue(!ribbon.belowHorizonAll)
        assertEquals(ribbon.size, ribbon.observers.size)
        assertEquals(ribbon.size, ribbon.track.size)
        // Sample times advance uniformly.
        ribbon.steps.forEachIndexed { i, s -> assertEquals(i * 30.0, s.dtS, 1e-9) }
    }

    @Test
    fun ribbonIsEmptyWhenTheBodyIsBelowTheHorizon() {
        val midnight = 1_768_442_400_000.0 // 2026-01-15T02:00:00Z
        val ribbon = buildRibbon(cruising, midnight, Body.SUN, 600.0, 30.0, 200.0)
        assertTrue(ribbon.isEmpty)
        assertTrue(ribbon.belowHorizonAll)
    }

    @Test
    fun aircraftOnTheRibbonHasAZeroMissAndTheMissGrowsAsYouWalkAway() {
        val ribbon = buildRibbon(cruising, epochMs, Body.SUN, 600.0, 30.0, 200.0)
        val onLine = ribbon.observers[10]

        val exact = computeMiss(
            ribbon.observers, ribbon.steps, onLine,
            cruising.track, cruising.trackRate, cruising.gs, cruising.baroRate,
        )
        assertNotNull(exact)
        assertTrue(
            exact.missRad < bodyRadius(Body.SUN),
            "standing on the ribbon should put the aircraft on the disc, got ${exact.missRad}",
        )

        // Step 2 km perpendicular-ish and the miss must grow.
        val offLine = Geo.offset(onLine, 2000.0, 2000.0)
        val worse = computeMiss(
            ribbon.observers, ribbon.steps, offLine,
            cruising.track, cruising.trackRate, cruising.gs, cruising.baroRate,
        )
        assertNotNull(worse)
        assertTrue(worse.missRad > exact.missRad, "moving off the line should increase the miss")
    }

    @Test
    fun transitDurationIsNullOffTheDiscAndPlausibleOnIt() {
        val ribbon = buildRibbon(cruising, epochMs, Body.SUN, 600.0, 30.0, 200.0)
        val r = bodyRadius(Body.SUN)

        val onLine = computeMiss(
            ribbon.observers, ribbon.steps, ribbon.observers[10],
            cruising.track, cruising.trackRate, cruising.gs, cruising.baroRate,
        )!!
        val duration = transitDuration(onLine, r)
        assertNotNull(duration)
        // A jet crossing the sun takes on the order of a second.
        assertTrue(duration in 0.05..10.0, "implausible transit duration: $duration s")

        // Off the line means PERPENDICULAR to it. Walking along the ribbon keeps you on
        // it by construction — that is the whole point of the ribbon being a line — so
        // the offset has to cross it. For a westbound aircraft the ribbon runs roughly
        // east-west, so displace in latitude.
        val farAway = computeMiss(
            ribbon.observers, ribbon.steps, Geo.offset(ribbon.observers[10], 0.0, 60_000.0),
            cruising.track, cruising.trackRate, cruising.gs, cruising.baroRate,
        )!!
        assertTrue(farAway.missRad > r, "60 km off the line must be off the disc")
        assertNull(transitDuration(farAway, r), "a far-off pass has no chord to cross")
    }

    /**
     * The aircraft must stay selectable through its own transit. The foot's raw time
     * goes negative once the pass is behind it, and the grace window is what keeps the
     * row on screen while you are actually shooting.
     */
    @Test
    fun anAircraftSurvivesItsOwnPassForTheGraceWindow() {
        val ribbon = buildRibbon(cruising, epochMs, Body.SUN, 600.0, 30.0, 200.0)
        val steps = ribbon.steps
        val obs = ribbon.observers

        // Sit beyond the head of the ribbon so the projection extrapolates backwards.
        val behind = Geo.offset(obs.first(), 0.0, -8000.0)
        val m = computeMiss(obs, steps, behind, cruising.track, cruising.trackRate, cruising.gs, cruising.baroRate)
        assertNotNull(m)

        val stillActive = isActiveNow(
            obs, steps, dMin = 0.0, userPt = behind, reachM = 100_000.0,
            trackForVelocity = cruising.track, trackRateForVelocity = cruising.trackRate,
            gsKt = cruising.gs, baroRateFpm = cruising.baroRate,
        )
        // Whatever the sign of dtRaw here, the predicate must agree with the grace rule.
        if (m.foot.dtRaw >= -PASS_GRACE_S) {
            assertNotNull(stillActive, "inside the grace window the aircraft must stay active")
        } else {
            assertNull(stillActive, "beyond the grace window it must drop out")
        }
    }

    @Test
    fun reachGateRejectsDistantRibbons() {
        val ribbon = buildRibbon(cruising, epochMs, Body.SUN, 600.0, 30.0, 200.0)
        val here = ribbon.observers[0]
        assertNull(
            isActiveNow(
                ribbon.observers, ribbon.steps, dMin = 50_000.0, userPt = here, reachM = 20_000.0,
                trackForVelocity = cruising.track, trackRateForVelocity = cruising.trackRate,
                gsKt = cruising.gs, baroRateFpm = cruising.baroRate,
            ),
            "a ribbon beyond the reach radius is not a candidate",
        )
    }

    @Test
    fun confidenceBandWidensWithTimeAndIsCapped() {
        val near = sigmaPerp(cruising, dtS = 30.0, e = 0.9)
        val far = sigmaPerp(cruising, dtS = 600.0, e = 0.9)
        assertTrue(far > near, "uncertainty must grow with prediction distance")
        assertTrue(sigmaPerp(cruising.copy(trackRate = 12.0), dtS = 900.0, e = 0.05) <= SIGMA_PERP_CAP_M)
    }

    @Test
    fun turningAircraftCurvesAndStraightOnesDoNot() {
        val straight = predict(cruising, 60.0)
        val expectedM = cruising.gs * Units.KT_TO_MS * 60.0
        // Heading 270 means due west: longitude decreases, latitude barely moves.
        assertTrue(straight.lon < cruising.lon)
        assertEquals(cruising.lat, straight.lat, 1e-6)

        val turning = predict(cruising.copy(trackRate = 3.0), 60.0)
        assertTrue(abs(turning.lat - cruising.lat) > 1e-4, "a 3 deg/s turn must change latitude")
        assertEquals(270.0 + 180.0, turning.trackDeg, 1e-9, "track advances with the turn")

        // Sanity: distance flown along a straight path matches ground speed.
        val flown = Geo.haversine(LatLon(cruising.lat, cruising.lon), LatLon(straight.lat, straight.lon))
        assertEquals(expectedM, flown, expectedM * 0.001)
    }

    @Test
    fun slantRangeFollowsElevation() {
        val ribbon = buildRibbon(cruising, epochMs, Body.SUN, 600.0, 30.0, 200.0)
        val step = ribbon.steps.first()
        val expected = step.altM / sin(step.el)
        val m = computeMiss(
            ribbon.observers, ribbon.steps, ribbon.observers.first(),
            cruising.track, cruising.trackRate, cruising.gs, cruising.baroRate,
        )!!
        assertEquals(expected, m.slantM, expected * 1e-6)
        assertTrue(m.slantM > step.altM, "slant range always exceeds altitude")
    }
}
