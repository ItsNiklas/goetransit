package io.github.itsniklas.transit.android

import android.annotation.SuppressLint
import android.content.Context
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import io.github.itsniklas.transit.core.RawFix
import io.github.itsniklas.transit.engine.LocationSource
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/**
 * Continuous high-accuracy location, as a Flow.
 *
 * This is a live follow rather than a one-shot: while it runs, the observer position
 * tracks the phone and the miss, countdown and disc preview update as you walk to the
 * ribbon. No foreground service is needed because the activity is visible.
 *
 * Caller must hold ACCESS_FINE_LOCATION. A coarse-only grant still produces fixes, but
 * they are deliberately throttled and fuzzed by the platform and are useless for
 * metre-accurate transit geometry — the UI warns about that case.
 */
class FusedLocationSource(context: Context) : LocationSource {

    private val client = LocationServices.getFusedLocationProviderClient(context)

    @SuppressLint("MissingPermission")
    override fun updates(): Flow<RawFix> = callbackFlow {
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1_000L)
            .setMinUpdateIntervalMillis(500L)
            .setWaitForAccurateLocation(false)
            .build()

        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val loc = result.lastLocation ?: return
                trySend(
                    RawFix(
                        lat = loc.latitude,
                        lon = loc.longitude,
                        accuracyM = if (loc.hasAccuracy()) loc.accuracy.toDouble() else null,
                        altitudeM = if (loc.hasAltitude()) loc.altitude else null,
                        speedMps = if (loc.hasSpeed()) loc.speed.toDouble() else null,
                        bearingDeg = if (loc.hasBearing()) loc.bearing.toDouble() else null,
                        timestampMs = loc.time.toDouble(),
                    ),
                )
            }
        }

        client.requestLocationUpdates(request, callback, null)
        awaitClose { client.removeLocationUpdates(callback) }
    }
}
