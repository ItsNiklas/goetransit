package io.github.itsniklas.transit.engine

import io.github.itsniklas.transit.core.Cat
import io.github.itsniklas.transit.core.FilteredPosition
import io.github.itsniklas.transit.core.LatLon
import io.github.itsniklas.transit.core.PositionFilter
import io.github.itsniklas.transit.core.RawFix
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * The map seam.
 *
 * Every overlay is a RETAINED NATIVE MAP OBJECT that we mutate in place, so it lives in
 * latitude/longitude space and is transformed by the map's own renderer together with
 * the basemap. That is what keeps overlays from swimming against the tiles during a
 * pan or fling — there is no shared frame lock between a GL map's camera interpolation
 * and Compose's draw phase, so anything drawn in a Compose canvas over the map would
 * lag it by up to a frame.
 *
 * Consequence: there is deliberately no `screenOf(LatLon)`. Labels and pills are map
 * objects too, on every platform.
 *
 * Implementations are constructed in an entry-point module and injected downward, so
 * neither this module nor `:ui` needs `expect`/`actual`.
 */
interface MapOverlays {
    fun setRibbon(id: String, pts: List<LatLon>, argb: Int, widthDp: Float, alpha: Float)
    fun setBand(id: String, ring: List<LatLon>, argb: Int, fillAlpha: Float)
    fun setGroundTrack(id: String, pts: List<LatLon>, argb: Int)
    fun setTrail(id: String, pts: List<LatLon>, argb: Int)
    /**
     * Marks where the line ends, as a tick laid across it.
     *
     * @param bearingDeg direction the line runs at that point, so the tick can sit square
     *   to it. A dot says nothing about the line's direction and reads as a stray speck.
     */
    fun setEndTick(id: String, at: LatLon, bearingDeg: Float, argb: Int, alpha: Float)
    fun setPlane(id: String, at: LatLon, headingDeg: Float, cat: Cat, argb: Int, selected: Boolean)
    fun setPill(id: String, at: LatLon, text: String, argb: Int)
    /**
     * The observer.
     *
     * When [following] the platform draws the familiar blue location puck with its
     * accuracy halo; otherwise a draggable pin, because then the position is something
     * you set by hand.
     */
    fun setUser(at: LatLon, accuracyM: Double?, bearingDeg: Double?, following: Boolean)
    fun setReach(at: LatLon, radiusM: Double)

    /** Remove everything belonging to one aircraft, icon included. */
    fun clear(id: String)

    /**
     * Remove only the prediction overlays — line, band, marker, countdowns, track —
     * leaving the aircraft icon in place. An aircraft that stops being a candidate is
     * still up there and should still be visible.
     */
    fun clearPrediction(id: String)

    /** Remove the predicted-track and flown-trail lines for one aircraft. */
    fun clearTrack(id: String)

    /** Remove pills beyond [keep] for one aircraft, after the step count shrinks. */
    fun trimPills(id: String, keep: Int)

    /** End-of-frame flush. A no-op where overlays are applied eagerly. */
    fun commit()
}

/** Camera control. Zoom is never changed programmatically — the original never did. */
interface MapCamera {
    val ready: Boolean
    fun panTo(at: LatLon)

    /** Feeds the sub-pixel threshold that suppresses redundant geometry rebuilds. */
    fun metresPerPixel(): Double
}

/**
 * Continuous location updates, raw as the platform reports them.
 *
 * A live follow, not a one-shot: while it is active the observer position tracks the
 * device and the miss, countdown and disc preview update as you walk, which is the whole
 * point. Smoothing happens downstream in [smoothed] — the platform's job is to report,
 * not to filter.
 */
interface LocationSource {
    /** Emits until cancelled. Implementations request high accuracy. */
    fun updates(): Flow<RawFix>
}

/**
 * The same stream, run through a [PositionFilter].
 *
 * Raw satellite fixes jitter by metres while you stand still and lag while you drive, and
 * the app turns that jitter straight into a "walk 1.24 km to the line" readout that will
 * not sit still. Filtering here rather than in each platform's location code means the
 * Android and web builds behave identically.
 */
fun LocationSource.smoothed(): Flow<FilteredPosition> {
    // One filter per collection, so restarting the follow starts from a clean estimate
    // rather than a stale one from wherever you were last time.
    val filter = PositionFilter()
    return updates().map { filter.update(it) }
}

/** Persistence for the single thing the original stored: the observer position. */
interface UserPointStore {
    fun load(): LatLon?
    fun save(p: LatLon)
}
