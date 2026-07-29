package io.github.itsniklas.transit.core

/**
 * Starting values. Nothing here is tied to a particular place — the observer position comes
 * from the device, from what the user last set, or from a long-press on the map, and the
 * traffic query follows it.
 */
object Defaults {
    /**
     * Where to point the map before anything better is known.
     *
     * Only ever used on a genuinely first run with no stored position, no location
     * permission and no last-known fix. Any of those overrides it immediately, so treat
     * this as a placeholder rather than a home.
     */
    const val FALLBACK_LAT: Double = 51.5413
    const val FALLBACK_LON: Double = 9.9158

    /**
     * Radius of the traffic query, nautical miles.
     *
     * Has to comfortably exceed the reach radius plus how far an aircraft travels inside the
     * look-ahead window, or aircraft would appear only once they were nearly overhead.
     * 60 NM is about 111 km.
     */
    const val QUERY_RADIUS_NM: Int = 60

    /**
     * Re-centre the traffic query once the observer has moved this far from it. Re-querying on
     * every step would be wasteful; never re-querying would strand a driver at the edge of
     * their original circle.
     */
    const val QUERY_RECENTRE_M: Double = 25_000.0

    /** Initial map zoom: wide enough to see a whole reach radius. */
    const val MAP_ZOOM: Float = 9.5f

    /**
     * The reach radius you can pick from, metres.
     *
     * Roughly logarithmic, because the useful range spans two and a half orders of
     * magnitude and the decisions at each end are different in kind. Under about two
     * kilometres you are choosing between street corners and want fifty-metre resolution;
     * past ten you are choosing a village to drive to and a kilometre is noise. A linear
     * slider gives the walking case three of its pixels and wastes the rest on distances
     * you cannot reach in time.
     *
     * The old range started at 5 km and ran to 80 km — the bottom cut off every transit you
     * could simply walk to, and the top was unreachable within any look-ahead window the
     * app offers. [travelTimeS] is what makes that visible instead of implied.
     */
    val REACH_STOPS_M: List<Double> = listOf(
        250.0, 500.0, 750.0,
        1_000.0, 1_500.0, 2_000.0, 3_000.0,
        5_000.0, 7_500.0, 10_000.0, 15_000.0,
        20_000.0, 30_000.0, 50_000.0,
    )

    /** Somewhere in the middle: a few minutes' drive, or a long walk. */
    val REACH_DEFAULT_M: Double = 5_000.0

    /** Snap an arbitrary distance to the nearest stop, so a restored value lands on one. */
    fun nearestReachIndex(metres: Double): Int {
        var best = 0
        for (i in REACH_STOPS_M.indices) {
            if (kotlin.math.abs(REACH_STOPS_M[i] - metres) <
                kotlin.math.abs(REACH_STOPS_M[best] - metres)
            ) {
                best = i
            }
        }
        return best
    }
}

/** How you would cover the distance to the line. */
enum class TravelMode { WALK, DRIVE }

/**
 * Rough door-to-door time to cover [metres], by whichever way is quicker.
 *
 * Deliberately crude — this is not navigation, it answers "can I even get there before it
 * passes?". Walking is 4.5 km/h because you are carrying a tripod. Driving is 40 km/h of
 * actual progress plus a flat six minutes for reaching the car, parking at the other end and
 * walking the last bit, which is what any short trip through built-up ground really costs.
 *
 * Taking the *minimum* rather than switching mode at a fixed distance matters: a hard
 * threshold makes the estimate fall as the radius grows (2 km on foot is 27 minutes, 3 km by
 * car is 11), so a wider search would read as a shorter trip. The minimum of two increasing
 * functions is increasing, so the number can only ever go up. The crossover lands near 500 m,
 * which is about where driving genuinely starts to win.
 */
fun travelTimeS(metres: Double): Pair<TravelMode, Double> {
    val walk = metres / (4.5 / 3.6)
    val drive = 360.0 + metres / (40.0 / 3.6)
    return if (walk <= drive) TravelMode.WALK to walk else TravelMode.DRIVE to drive
}
