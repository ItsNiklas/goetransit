package io.github.itsniklas.transit.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReachAndFormatTest {

    /**
     * Both of these took the app down on a real phone, from the same cause: locking onto an
     * aircraft that has no transit leaves a NaN where a number is expected, and `roundToInt`
     * throws rather than returning anything.
     */
    @Test
    fun countdownsSurviveTheAbsenceOfATransit() {
        assertEquals("—", formatCountdown(Double.NaN))
        assertEquals("—", formatEta(Double.NaN))
        assertEquals("—", formatEta(null))
        assertEquals("—", formatCountdown(Double.POSITIVE_INFINITY))
        // Still correct for the ordinary cases.
        assertEquals("now", formatEta(0.2))
        assertEquals("in 1:00", formatEta(60.0))
        assertEquals("in 0:59", formatEta(59.4))
        // The rounding boundary: 59.6 s must not print as 0:60.
        assertEquals("in 1:00", formatEta(59.6))
    }

    /** Ascending and roughly geometric, so the slider's feel is even end to end. */
    @Test
    fun reachStopsAreAscendingAndLogarithmic() {
        val stops = Defaults.REACH_STOPS_M
        for (i in 1 until stops.size) {
            assertTrue(stops[i] > stops[i - 1], "not ascending at $i")
            val ratio = stops[i] / stops[i - 1]
            assertTrue(ratio in 1.2..2.1, "step $i jumps by ${ratio}x")
        }
        // Walking distances are represented at all, which the old 5-to-80 km range was not.
        assertTrue(stops.first() <= 500.0)
        assertTrue(stops.count { it <= 2_000.0 } >= 5)
        assertTrue(Defaults.REACH_DEFAULT_M in stops)
    }

    @Test
    fun reachIndexSnapsToTheNearestStop() {
        val stops = Defaults.REACH_STOPS_M
        assertEquals(0, Defaults.nearestReachIndex(0.0))
        assertEquals(stops.size - 1, Defaults.nearestReachIndex(1_000_000.0))
        for (i in stops.indices) {
            assertEquals(i, Defaults.nearestReachIndex(stops[i]))
        }
    }

    /**
     * The question the old slider could not answer: 80 km inside a 15-minute look-ahead is
     * over an hour of driving, so it was offering transits nobody could reach.
     */
    @Test
    fun travelTimeExposesUnreachableDistances() {
        val (walkMode, walk) = travelTimeS(250.0)
        assertEquals(TravelMode.WALK, walkMode)
        assertTrue(walk in 150.0..250.0, "250 m on foot took ${walk}s")

        val (driveMode, drive) = travelTimeS(80_000.0)
        assertEquals(TravelMode.DRIVE, driveMode)
        assertTrue(drive > 15 * 60, "80 km should not fit in a 15 minute window")

        // The top of the new scale is still beyond any look-ahead the app offers, and says so
        // rather than pretending otherwise.
        assertTrue(travelTimeS(Defaults.REACH_STOPS_M.last()).second > 15 * 60)
        // The default is reachable inside the longest look-ahead, so the app does not open on
        // a radius full of transits nobody could ever get to.
        assertTrue(travelTimeS(Defaults.REACH_DEFAULT_M).second <= 15 * 60)
        // And several stops fit inside a ten-minute window, so the control is useful at any
        // look-ahead rather than only the longest.
        assertTrue(Defaults.REACH_STOPS_M.count { travelTimeS(it).second <= 600.0 } >= 5)
    }

    /** A slider whose values are round should not print trailing zeros. */
    @Test
    fun roundDistancesReadAsRoundNumbers() {
        assertEquals("250 m", formatRoundDistance(250.0))
        assertEquals("750 m", formatRoundDistance(750.0))
        assertEquals("1 km", formatRoundDistance(1_000.0))
        assertEquals("1.5 km", formatRoundDistance(1_500.0))
        assertEquals("5 km", formatRoundDistance(5_000.0))
        assertEquals("7.5 km", formatRoundDistance(7_500.0))
        assertEquals("50 km", formatRoundDistance(50_000.0))
        for (m in Defaults.REACH_STOPS_M) {
            assertTrue(!formatRoundDistance(m).contains(".0"), "trailing zero at $m")
        }
        // Monotone, so a bigger radius never reads as a shorter trip.
        var prev = 0.0
        for (m in Defaults.REACH_STOPS_M) {
            val t = travelTimeS(m).second
            assertTrue(t > prev, "travel time not increasing at $m")
            prev = t
        }
    }

    /** Orients the tick at the end of the walk-to line. */
    @Test
    fun bearingIsClockwiseFromNorth() {
        val here = LatLon(51.5413, 9.9158)
        assertEquals(0.0, Geo.bearingDeg(here, LatLon(51.6413, 9.9158)), 0.01)
        assertEquals(90.0, Geo.bearingDeg(here, LatLon(51.5413, 10.0158)), 0.01)
        assertEquals(180.0, Geo.bearingDeg(here, LatLon(51.4413, 9.9158)), 0.01)
        assertEquals(270.0, Geo.bearingDeg(here, LatLon(51.5413, 9.8158)), 0.01)
        // Degenerate input is 0, not NaN — it feeds a marker rotation.
        assertEquals(0.0, Geo.bearingDeg(here, here), 0.0)
    }
}
