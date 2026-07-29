package io.github.itsniklas.transit.engine

import io.github.itsniklas.transit.core.Defaults
import io.github.itsniklas.transit.core.Geo
import io.github.itsniklas.transit.core.HistorySample
import io.github.itsniklas.transit.core.LatLon
import io.github.itsniklas.transit.core.MissResult
import io.github.itsniklas.transit.core.Units
import io.github.itsniklas.transit.core.aircraftModelOrType
import io.github.itsniklas.transit.core.bandPolygon
import io.github.itsniklas.transit.core.bodyDir
import io.github.itsniklas.transit.core.bodyRadius
import io.github.itsniklas.transit.core.buildRibbon
import io.github.itsniklas.transit.core.dimsFor
import io.github.itsniklas.transit.core.discGeometry
import io.github.itsniklas.transit.core.effectiveState
import io.github.itsniklas.transit.core.formatFlightLevel
import io.github.itsniklas.transit.core.isActiveNow
import io.github.itsniklas.transit.core.sigmaPerp
import io.github.itsniklas.transit.core.silhouetteFor
import io.github.itsniklas.transit.core.transitDuration
import io.github.itsniklas.transit.core.typeCategory
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

/**
 * Polls the traffic feed and does the heavy geometry once per poll.
 *
 * Single-threaded on the main dispatcher; only the network call suspends off it. Roughly
 * forty aircraft times twenty-one predicted points times two body evaluations is a few
 * milliseconds, and moving that to a background thread while the renderer reads the same
 * mutable state would just buy a data race. If it ever does get too slow, spread it
 * across frames aircraft-by-aircraft — each one is independent.
 */
class LiveEngine(
    private val client: TrafficSource,
    private val clock: () -> Double,
    var queryRadiusNm: Int = Defaults.QUERY_RADIUS_NM,
) {
    /**
     * Centre of the traffic query. Follows the observer rather than being fixed anywhere, so
     * the app works wherever you are; it only moves once you have travelled far enough that
     * the old circle would start cutting aircraft off.
     */
    var queryCentre: LatLon = LatLon(Defaults.FALLBACK_LAT, Defaults.FALLBACK_LON)
        private set
    /** Insertion-ordered, so equal-miss aircraft keep a stable relative order. */
    private val states = LinkedHashMap<String, AcState>()

    var config: Config = Config()
        private set

    var userPoint: LatLon = LatLon(Defaults.FALLBACK_LAT, Defaults.FALLBACK_LON)
        private set

    /** False until a real position has been supplied, from storage, GPS or the map. */
    var hasRealPosition: Boolean = false
        private set

    /**
     * Observer height above sea level, metres. Taken from GPS rather than asked for:
     * the device already knows, and a wrong guess here shifts the whole line along the
     * body's direction.
     */
    var observerElevM: Double = 0.0
        private set

    var observerElevFromGps: Boolean = false
        private set

    var following: Boolean = false
        private set

    /** Reported horizontal accuracy of the last fix, for the location puck's halo. */
    var lastAccuracyM: Double? = null
        private set

    /** Direction of travel, for the puck's heading cone. Null when standing still. */
    var lastBearingDeg: Double? = null
        private set

    /**
     * The aircraft you are committed to.
     *
     * Locking is deliberately sticky: a stray tap on the map must not throw away the
     * aircraft you were lining up, because the moment before the shot is exactly when a
     * stray tap happens. Only the explicit close action unlocks.
     */
    var lockedHex: String? = null
        private set

    private var lastPollNowMs: Double = 0.0
    private var lastFetchMs: Long = 0
    private var errors: Int = 0
    private var lastError: String? = null
    private var generation: Long = 0

    /**
     * Set by anything that changes the answer, and consumed on the next frame.
     *
     * Moving the observer counts: the reach test, the distance to each line, and the
     * ordering of the list all happen in [render], so feeding a new position only to the
     * animation loop would leave the list stale and mis-ordered while you walk.
     */
    private var needsRender: Boolean = true

    val snapshot: RenderSnapshot get() = currentSnapshot
    private var currentSnapshot: RenderSnapshot = RenderSnapshot()

    val aircraft: Collection<AcState> get() = states.values

    // ---- inputs -------------------------------------------------------------

    fun updateConfig(newConfig: Config) {
        config = newConfig
        needsRender = true
    }

    fun setUserPoint(
        p: LatLon,
        elevationM: Double? = null,
        fromGps: Boolean = false,
        accuracyM: Double? = null,
        bearingDeg: Double? = null,
    ) {
        userPoint = p
        hasRealPosition = true
        if (fromGps) {
            lastAccuracyM = accuracyM
            lastBearingDeg = bearingDeg
        }
        // Follow the observer with the traffic query, but only in large steps.
        if (Geo.haversine(queryCentre, p) > Defaults.QUERY_RECENTRE_M) queryCentre = p
        if (elevationM != null && elevationM.isFinite()) {
            observerElevM = elevationM
            observerElevFromGps = fromGps
        }
        needsRender = true
    }

    fun setFollowing(value: Boolean) {
        following = value
        needsRender = true
    }

    /** Lock onto an aircraft, or swap the lock to a different one. */
    fun lock(hex: String) {
        lockedHex = hex
        needsRender = true
    }

    /** The only way out of a lock. Map taps deliberately do not do this. */
    fun unlock() {
        lockedHex = null
        needsRender = true
    }

    fun consumeNeedsRender(): Boolean {
        val was = needsRender
        needsRender = false
        return was
    }

    // ---- polling ------------------------------------------------------------

    suspend fun pollOnce() {
        val started = clock()
        try {
            val snap = client.poll(queryCentre.lat, queryCentre.lon, queryRadiusNm)
            lastFetchMs = (clock() - started).toLong()
            lastPollNowMs = snap.nowMs
            ingest(snap)
            lastError = null
        } catch (e: Throwable) {
            errors++
            lastError = e.message ?: e.toString()
        }
        needsRender = true
    }

    /**
     * Refresh just the aircraft you are locked onto.
     *
     * Runs on its own faster timer between area polls, so the countdown on the one that
     * matters is driven by seconds-old data rather than dead-reckoned from up to six
     * seconds ago.
     */
    suspend fun pollLockedOnce() {
        val hex = lockedHex ?: return
        val snap = try {
            client.pollHex(hex) ?: return
        } catch (_: Throwable) {
            // Not worth surfacing or counting: the area poll is still running and will pick
            // this aircraft up within six seconds regardless.
            return
        }
        val wallNow = clock()
        var absorbed = false
        for (a in snap.aircraft) {
            if (a.hex != hex || !a.lat.isFinite() || !a.lon.isFinite()) continue
            absorb(a, snap.nowMs, wallNow)
            absorbed = true
        }
        // Deliberately no eviction pass. This poll saw exactly one aircraft, so applying the
        // usual "not in this snapshot means gone" rule would clear the entire map.
        if (absorbed) needsRender = true
    }

    private fun absorb(a: io.github.itsniklas.transit.core.AdsbAircraft, tMs: Double, wallNow: Double) {
        val s = states.getOrPut(a.hex) { AcState(a.hex) }
        s.raw = a
        s.callsign = a.callsign
        s.t0Ms = tMs
        s.lastSeenMs = wallNow
        s.pushHistory(
            HistorySample(
                lat = a.lat,
                lon = a.lon,
                tMs = tMs,
                track = if (a.track.isFinite()) a.track else 0.0,
                trackRate = a.trackRate,
            ),
        )
        s.effective = effectiveState(a.toKinematics(), s.history.toList())
    }

    private fun ingest(snap: AdsbSnapshot) {
        val wallNow = clock()
        for (a in snap.aircraft) {
            if (!a.lat.isFinite() || !a.lon.isFinite()) continue
            absorb(a, snap.nowMs, wallNow)
        }

        val cutoff = wallNow - Tuning.STALE_AFTER_MS
        val dead = states.values.filter { it.lastSeenMs < cutoff }.map { it.hex }
        for (hex in dead) {
            states.remove(hex)
            if (lockedHex == hex) lockedHex = null
        }
        evicted = dead
    }

    /** Aircraft dropped by the last poll, so their map overlays can go too. */
    var evicted: List<String> = emptyList()
        private set

    // ---- the heavy pass -----------------------------------------------------

    fun render(): RenderSnapshot {
        val cfg = config
        val user = userPoint
        val r = bodyRadius(cfg.body)

        var nPass = 0
        var nReach = 0
        val candidates = ArrayList<Pair<AcState, MissResult>>()

        for (s in states.values) {
            if (!s.raw.passes()) {
                s.target = null
                s.displayed = null
                s.lastMiss = null
                continue
            }
            nPass++

            val target = buildTarget(s, cfg, detailed = lockedHex == null || s.hex == lockedHex)
            s.target = target

            val reachable = target.dMin <= cfg.reachM &&
                target.ribbon.size >= 2 &&
                target.ribbon.observers.all { it.isFinite } &&
                target.band.all { it.isFinite }
            if (!reachable) {
                s.displayed = null
                s.lastMiss = null
                continue
            }
            nReach++

            s.seedDisplayed(target)
            val displayed = s.displayed ?: continue
            val smoothed = s.kinematicsSmoothed()

            val miss = isActiveNow(
                displayedObservers = displayed.observers,
                steps = target.steps,
                dMin = target.dMin,
                userPt = user,
                reachM = cfg.reachM,
                trackForVelocity = smoothed.track,
                trackRateForVelocity = smoothed.trackRate,
                gsKt = s.raw.gs,
                baroRateFpm = s.raw.baroRate,
            )
            s.lastMiss = miss
            if (miss != null) candidates.add(s to miss)
        }

        candidates.sortBy { it.second.missRad }

        val rows = candidates.mapIndexed { i, (s, m) -> candidateFor(s, m, r, isBest = i == 0) }

        val dir = bodyDir(clock(), cfg.body, user.lat, user.lon)
        val status = StatusLines(
            acTotal = states.size,
            nPass = nPass,
            nReach = nReach,
            nActive = candidates.size,
            pollAgeS = if (lastPollNowMs > 0) max(0.0, (clock() - lastPollNowMs) / 1000.0) else 0.0,
            fetchMs = lastFetchMs,
            errors = errors,
            bodyAzDeg = dir.a * Units.RAD_TO_DEG,
            bodyElDeg = dir.e * Units.RAD_TO_DEG,
            observerElevM = observerElevM,
            observerElevFromGps = observerElevFromGps,
            lastError = lastError,
        )

        generation++
        currentSnapshot = RenderSnapshot(
            rows = rows,
            status = status,
            selected = lockedHex?.let { detailFor(it, r) },
            lockedHex = lockedHex,
            needsPosition = !hasRealPosition,
            generation = generation,
        )
        return currentSnapshot
    }

    /**
     * @param detailed full sampling. When you are locked onto one aircraft, the others are
     *   sampled at half the resolution: they still populate the list and still draw a usable
     *   line, at half the ephemeris work, and the one you actually care about keeps full
     *   fidelity. Every sample costs two body evaluations, so this roughly halves the
     *   per-poll cost in the case that matters.
     */
    private fun buildTarget(s: AcState, cfg: Config, detailed: Boolean): Target {
        val k = s.kinematicsForRibbon()

        // Sample more finely in a turn, so each segment spans at most about 15 degrees
        // of arc and the drawn line still reads as a curve.
        val omegaDps = abs(k.trackRate)
        var stepSec = if (omegaDps > Tuning.ADAPTIVE_STEP_ABOVE_DPS) {
            max(5.0, round(15.0 / omegaDps))
        } else {
            Tuning.STEP_SEC_BASE
        }
        if (!detailed) stepSec *= 2.0

        val ribbon = buildRibbon(k, s.t0Ms, cfg.body, cfg.windowSec, stepSec, observerElevM)
        val band = bandPolygon(ribbon.observers, ribbon.steps)
        val dMin = if (ribbon.isEmpty) {
            Double.POSITIVE_INFINITY
        } else {
            Geo.minDist(userPoint, ribbon.observers)
        }
        return Target(ribbon, band, dMin, stepSec)
    }

    private fun candidateFor(s: AcState, m: MissResult, r: Double, isBest: Boolean) =
        TransitCandidate(
            hex = s.hex,
            callsign = s.callsign,
            colorArgb = s.colorArgb,
            typeCode = s.raw.t,
            modelName = aircraftModelOrType(s.raw.t),
            cat = typeCategory(s.raw.t, s.raw.category),
            flightLevel = formatFlightLevel(s.raw.altBaroFt),
            isBest = isBest,
            turnRateDps = s.effective?.trackRate ?: s.raw.trackRate,
            transitAtEpochMs = s.t0Ms + m.foot.dtRaw * 1000.0,
            missDeg = m.missRad * Units.RAD_TO_DEG,
            missR = m.missRad / r,
            onDisc = m.missRad < r,
            durationS = transitDuration(m, r),
            gsKt = s.raw.gs,
            slantKm = m.slantM / 1000.0,
            offLineKm = m.foot.distanceM / 1000.0,
        )

    private fun detailFor(hex: String, r: Double): SelectedAircraft? {
        val s = states[hex] ?: return null
        val m = s.lastMiss
        val target = s.target
        val eff = s.effective
        val k = s.kinematicsForRibbon()
        val dims = dimsFor(s.raw.t, s.raw.category)
        val endEl = target?.steps?.lastOrNull()?.el

        return SelectedAircraft(
            hex = s.hex,
            callsign = s.callsign,
            registration = s.raw.r,
            typeCode = s.raw.t,
            modelName = aircraftModelOrType(s.raw.t),
            cat = typeCategory(s.raw.t, s.raw.category),
            colorArgb = s.colorArgb,
            flightLevel = formatFlightLevel(s.raw.altBaroFt),
            altitudeFt = s.raw.altBaroFt,
            gsKt = s.raw.gs,
            verticalFpm = s.raw.baroRate,
            trackDeg = s.drTrackDeg,
            rawTurnRateDps = s.raw.trackRate,
            usedTurnRateDps = eff?.trackRate ?: 0.0,
            smoothingMode = eff?.meta?.mode ?: "—",
            straightness = eff?.meta?.ratio,
            positionFixes = s.history.size,
            dataAgeS = s.raw.seenPos,
            transitAtEpochMs = m?.let { s.t0Ms + it.foot.dtRaw * 1000.0 },
            missDeg = m?.let { it.missRad * Units.RAD_TO_DEG },
            missR = m?.let { it.missRad / r },
            onDisc = m != null && m.missRad < r,
            durationS = m?.let { transitDuration(it, r) },
            slantKm = m?.let { it.slantM / 1000.0 },
            offLineKm = m?.let { it.foot.distanceM / 1000.0 },
            lengthM = dims.first,
            ribbonPoints = target?.ribbon?.size ?: 0,
            sampleStepS = target?.stepSec ?: 0.0,
            sigmaNowM = target?.steps?.firstOrNull()?.sigmaM ?: Double.NaN,
            sigmaEndM = endEl?.let { sigmaPerp(k, config.windowSec, it) } ?: Double.NaN,
            lookAheadMin = config.windowSec / 60.0,
            disc = m?.let {
                val cat = typeCategory(s.raw.t, s.raw.category)
                discGeometry(
                    it,
                    r,
                    dims.first,
                    shapeRadius = silhouetteFor(cat).boundingRadius.toDouble(),
                )
            },
            bodyRadiusRad = r,
        )
    }

    fun stateOf(hex: String): AcState? = states[hex]

    /** Easing factor for one animation step. */
    internal fun easeFactor(dtS: Double): Double {
        val dt = min(dtS, Tuning.MAX_FRAME_DT_S)
        return 1.0 - exp(-dt / Tuning.EASE_TAU_S)
    }
}
