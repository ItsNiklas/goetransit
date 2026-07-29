package io.github.itsniklas.transit.engine

import io.github.itsniklas.transit.core.Geo
import io.github.itsniklas.transit.core.LatLon
import io.github.itsniklas.transit.core.Units
import io.github.itsniklas.transit.core.formatCountdown
import io.github.itsniklas.transit.core.isActiveNow
import io.github.itsniklas.transit.core.predict
import io.github.itsniklas.transit.core.typeCategory
import kotlin.math.abs
import kotlin.math.max

/**
 * Drives the animation: one step per displayed frame.
 *
 * Traffic only arrives every six seconds, so between reports every aircraft is moved
 * forward along its predicted path and the drawn observer line eases toward the freshly
 * predicted one. Without this the whole map would visibly jump on each poll.
 *
 * Nothing here touches Compose. Output goes straight into map objects that already exist,
 * which is what keeps animation off the recomposition path entirely.
 */
class FrameEngine(
    private val engine: LiveEngine,
    private val overlays: MapOverlays,
) {
    private var lastFrameMs: Double = 0.0
    private var lastCommitMs: Double = 0.0

    /** Aircraft whose prediction overlays are currently on the map. */
    private val drawnRibbons = HashSet<String>()

    /** @return the aircraft that are transit candidates this frame. */
    fun frameStep(nowMs: Double): Set<String> {
        val dtFrame = if (lastFrameMs == 0.0) 0.0 else (nowMs - lastFrameMs) / 1000.0
        lastFrameMs = nowMs
        val ease = engine.easeFactor(dtFrame)

        val cfg = engine.config
        val user = engine.userPoint

        // The easing above is cheap arithmetic and runs every frame so motion stays
        // smooth. Handing new geometry to the map SDK is not cheap, so that happens at a
        // fixed rate instead — fast enough to look continuous, and, unlike a
        // pixels-per-frame test, it does not quietly stop once you zoom out far enough
        // that a frame's movement rounds to nothing.
        val commit = nowMs - lastCommitMs >= COMMIT_INTERVAL_MS
        if (commit) lastCommitMs = nowMs

        for (hex in engine.evicted) {
            overlays.clear(hex)
            drawnRibbons.remove(hex)
        }

        val active = HashSet<String>()

        for (s in engine.aircraft) {
            if (!s.raw.lat.isFinite() || !s.raw.lon.isFinite()) continue

            // Where the aircraft is now, given where it was when the feed last reported.
            val sincePoll = max(0.0, (nowMs - s.t0Ms) / 1000.0)
            // Once per aircraft per frame: this allocates, and it was previously built
            // three separate times below.
            val smoothed = s.kinematicsSmoothed()
            val dr = predict(smoothed, sincePoll)
            s.drLat = dr.lat
            s.drLon = dr.lon
            s.drTrackDeg = dr.trackDeg

            val locked = s.hex == engine.lockedHex

            // Every aircraft the feed reports gets an icon, whether or not it can produce
            // a transit — the map should show the traffic that is actually up there.
            if (commit) overlays.setPlane(
                id = s.hex,
                at = LatLon(dr.lat, dr.lon),
                headingDeg = dr.trackDeg.toFloat(),
                cat = typeCategory(s.raw.t, s.raw.category),
                argb = s.colorArgb,
                selected = locked,
            )

            val target = s.target
            val displayed = s.displayed
            val isCandidate = target != null && displayed != null && isActiveNow(
                displayedObservers = displayed.observers,
                steps = target.steps,
                dMin = target.dMin,
                userPt = user,
                reachM = cfg.reachM,
                trackForVelocity = smoothed.track,
                trackRateForVelocity = smoothed.trackRate,
                gsKt = s.raw.gs,
                baroRateFpm = s.raw.baroRate,
            ) != null

            if (!isCandidate) {
                if (drawnRibbons.remove(s.hex)) overlays.clearPrediction(s.hex)
                // An aircraft you deliberately locked onto stays worth watching even when it
                // will not cross the body from where you are — where it has been and where
                // it is going is the answer to "so why isn't this one a candidate?". Any
                // aircraft on the map can be locked, and most of them are this case.
                if (locked) {
                    if (commit) drawLockedPath(s, target, cfg.windowSec)
                } else {
                    overlays.clearTrack(s.hex)
                }
                continue
            }
            active.add(s.hex)
            target!!
            displayed!!

            // Ease the drawn line toward the prediction, offset by how far the aircraft
            // has moved since the feed reported it.
            val latOffset = dr.lat - s.raw.lat
            val lonOffset = dr.lon - s.raw.lon
            var largestMoveM = 0.0

            val predicted = target.ribbon.observers
            if (displayed.observers.size == predicted.size) {
                for (i in predicted.indices) {
                    val cur = displayed.observers[i]
                    val next = LatLon(
                        cur.lat + (predicted[i].lat + latOffset - cur.lat) * ease,
                        cur.lon + (predicted[i].lon + lonOffset - cur.lon) * ease,
                    )
                    val movedM = (abs(next.lat - cur.lat) + abs(next.lon - cur.lon)) * Units.M_PER_DEG
                    if (movedM > largestMoveM) largestMoveM = movedM
                    displayed.observers[i] = next
                }
            }
            if (displayed.band.size == target.band.size) {
                for (i in target.band.indices) {
                    val cur = displayed.band[i]
                    displayed.band[i] = LatLon(
                        cur.lat + (target.band[i].lat + latOffset - cur.lat) * ease,
                        cur.lon + (target.band[i].lon + lonOffset - cur.lon) * ease,
                    )
                }
            }

            val isNew = drawnRibbons.add(s.hex)
            if (!isNew && (!commit || largestMoveM < Tuning.MIN_REDRAW_MOVE_M)) continue

            val dim = engine.lockedHex != null && !locked
            overlays.setRibbon(
                id = s.hex,
                pts = displayed.observers,
                argb = s.colorArgb,
                widthDp = if (dim) 2f else if (locked) 5f else 3.5f,
                alpha = if (dim) 0.22f else 0.9f,
            )
            if (displayed.band.size >= 4) {
                overlays.setBand(
                    id = s.hex,
                    ring = displayed.band,
                    argb = s.colorArgb,
                    fillAlpha = if (dim) 0.05f else 0.16f,
                )
            }
            // The near end of the line — where to stand for a transit happening right now.
            if (displayed.observers.size >= 2) {
                val end = displayed.observers[0]
                overlays.setEndTick(
                    id = s.hex,
                    at = end,
                    bearingDeg = Geo.bearingDeg(end, displayed.observers[1]).toFloat(),
                    argb = s.colorArgb,
                    alpha = if (dim) 0.3f else 1f,
                )
            }

            // Countdown markers along the line, spaced so there are a handful rather than
            // thirty. Chosen by sample index, not by a modulo on the time: in a turn the
            // sample step is whatever keeps the curve smooth — 7 s, 11 s — and no sample
            // would land on a round half minute, so a modulo test silently emits none.
            val every = pillStride(target.stepSec, cfg.windowSec)
            var pill = 0
            var i = every
            while (i < target.steps.size) {
                val step = target.steps[i]
                val at = displayed.observers.getOrNull(i)
                if (at != null && step.dtS > 0.0) {
                    overlays.setPill("${s.hex}#$pill", at, formatCountdown(step.dtS), s.colorArgb)
                    pill++
                }
                i += every
            }
            overlays.trimPills(s.hex, pill)

            if (locked) {
                drawLockedPath(s, target, cfg.windowSec)
            } else {
                overlays.clearTrack(s.hex)
            }
        }

        if (commit) {
            overlays.setUser(
                engine.userPoint,
                engine.lastAccuracyM,
                engine.lastBearingDeg,
                engine.following,
            )
            overlays.setReach(engine.userPoint, cfg.reachM)
            overlays.commit()
        }
        return active
    }

    /**
     * Where the locked aircraft has been and where it is going.
     *
     * The flown trail comes from the position history; the dashed track ahead comes from the
     * ribbon's own aircraft path when there is one, and otherwise straight from the motion
     * model — an aircraft with no transit has no ribbon, and that is exactly the case where
     * seeing the path matters most.
     *
     * Not offset by the dead-reckoning delta, unlike the ribbon: this curve is where the
     * aircraft will actually be, so the icon rides along it instead of beside it.
     */
    private fun drawLockedPath(s: AcState, target: Target?, windowSec: Double) {
        val ahead = target?.ribbon?.track?.takeIf { it.size >= 2 }
            ?: predictedPath(s, windowSec)
        if (ahead.size >= 2) overlays.setGroundTrack(s.hex, ahead, s.colorArgb)
        if (s.history.size >= 2) {
            overlays.setTrail(s.hex, s.history.map { LatLon(it.lat, it.lon) }, s.colorArgb)
        }
    }

    /** Coarse forward path, for an aircraft with no ribbon to borrow one from. */
    private fun predictedPath(s: AcState, windowSec: Double): List<LatLon> {
        val k = s.kinematicsSmoothed()
        if (!k.lat.isFinite() || !k.lon.isFinite()) return emptyList()
        val steps = 12
        return (0..steps).map { i ->
            val p = predict(k, windowSec * i / steps)
            LatLon(p.lat, p.lon)
        }.filter { it.isFinite }
    }

    private companion object {
        /** At most this many countdown labels per line. */
        const val MAX_PILLS = 7

        /**
         * How many samples apart to put countdown labels.
         *
         * A label every 30 s means thirty of them across a fifteen-minute window, which covers
         * the map it is drawn on and hides the very thing you are trying to read. Rounded to a
         * whole number of samples so each label sits exactly on a predicted point.
         */
        fun pillStride(stepSec: Double, windowSec: Double): Int {
            if (stepSec <= 0.0) return 1
            val samples = (windowSec / stepSec).toInt()
            return max(1, (samples + MAX_PILLS - 1) / MAX_PILLS)
        }

        /**
         * 10 Hz. An airliner covers about 25 m in that time, which is well under a pixel
         * at the zoom levels this app is used at, so motion still reads as continuous
         * while the map SDK does a sixth of the work of every-frame updates.
         */
        const val COMMIT_INTERVAL_MS = 100.0
    }
}
