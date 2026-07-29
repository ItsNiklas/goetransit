package io.github.itsniklas.transit.android

import android.app.Application
import io.github.itsniklas.transit.core.Defaults
import io.github.itsniklas.transit.core.LatLon
import io.github.itsniklas.transit.engine.CaptureLog
import io.github.itsniklas.transit.engine.LiveEngine
import io.github.itsniklas.transit.engine.createAdsbClient

/**
 * The engine is Application-scoped, not tied to an Activity or a ViewModel.
 *
 * A configuration change must not wipe the 60-sample position history: without it every
 * aircraft drops into the smoothing routine's `boot (<3 hist)` branch for about
 * 18 seconds, degrading prediction at exactly the moment you rotate the phone to frame
 * a shot.
 */
class TransitApp : Application() {

    lateinit var engine: LiveEngine
        private set

    lateinit var prefs: PrefsStore
        private set

    lateinit var location: FusedLocationSource
        private set

    lateinit var captures: CaptureLog
        private set

    override fun onCreate() {
        super.onCreate()
        prefs = PrefsStore(this)
        location = FusedLocationSource(this)
        captures = CaptureLog(PrefsCaptureStore(this))

        val clock = { System.currentTimeMillis().toDouble() }
        engine = LiveEngine(client = createAdsbClient(clock), clock = clock)
        engine.setUserPoint(
            p = prefs.load() ?: LatLon(Defaults.FALLBACK_LAT, Defaults.FALLBACK_LON),
            elevationM = prefs.loadElevation(),
            fromGps = prefs.loadElevation() != null,
        )
    }
}
