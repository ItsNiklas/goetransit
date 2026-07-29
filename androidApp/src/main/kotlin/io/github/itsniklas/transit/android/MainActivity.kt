package io.github.itsniklas.transit.android

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.itsniklas.transit.core.LatLon
import io.github.itsniklas.transit.engine.Config
import io.github.itsniklas.transit.engine.FrameEngine
import io.github.itsniklas.transit.engine.LiveEngine
import io.github.itsniklas.transit.engine.RenderSnapshot
import io.github.itsniklas.transit.engine.Tuning
import io.github.itsniklas.transit.engine.CaptureEntry
import io.github.itsniklas.transit.engine.CaptureLog
import io.github.itsniklas.transit.engine.smoothed
import io.github.itsniklas.transit.ui.CaptureLogSheet
import io.github.itsniklas.transit.ui.LiveScreen
import io.github.itsniklas.transit.ui.LiveScreenActions
import io.github.itsniklas.transit.ui.TransitTheme
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {

    private val app: TransitApp get() = application as TransitApp

    /** When the current lock started, so log entries group per pass rather than per poll. */
    private var lockedAt: Double = 0.0

    private var locationGranted by mutableStateOf(false)
    private var preciseLocation by mutableStateOf(false)

    private val requestLocation = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        val fine = result[Manifest.permission.ACCESS_FINE_LOCATION] == true
        val coarse = result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        locationGranted = fine || coarse
        // Approximate-only grants are fuzzed and throttled by the platform, which is no
        // use for metre-accurate geometry.
        preciseLocation = fine
        if (locationGranted) app.engine.setFollowing(true)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Used outdoors, screen on, while walking to the line.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        locationGranted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        preciseLocation = locationGranted

        setContent { TransitTheme { App(app.engine) } }
    }

    @Composable
    private fun App(engine: LiveEngine) {
        var snapshot by remember { mutableStateOf(RenderSnapshot()) }
        var config by remember { mutableStateOf(Config()) }
        var following by remember { mutableStateOf(engine.following) }
        var frameEngine by remember { mutableStateOf<FrameEngine?>(null) }
        var logOpen by remember { mutableStateOf(false) }
        var logEntries by remember { mutableStateOf(app.captures.all) }

        // Drives every countdown on screen. Half a second is fast enough to look live and
        // slow enough that it costs nothing.
        val nowMs = remember { mutableDoubleStateOf(System.currentTimeMillis().toDouble()) }
        LaunchedEffect(Unit) {
            while (true) {
                nowMs.value = System.currentTimeMillis().toDouble()
                delay(500)
            }
        }


        // Both loops stop while the app is not visible. Without this they keep polling the
        // network and requesting a frame sixty times a second in the background, which is
        // wasted battery and, on a loaded device, starves whatever is in front.
        val lifecycle = LocalLifecycleOwner.current.lifecycle

        // Traffic arrives every six seconds.
        LaunchedEffect(lifecycle) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    engine.pollOnce()
                    snapshot = engine.render()
                    // Remember what we are locked onto while we still know its registration:
                    // once it drops off the feed that information is gone, and it is exactly
                    // what identifies the photo afterwards.
                    snapshot.selected?.let { sel ->
                        val eta = sel.transitAtEpochMs
                            ?.let { (it - System.currentTimeMillis()) / 1000.0 }
                        app.captures.record(
                            CaptureEntry(
                                hex = sel.hex,
                                callsign = sel.callsign,
                                registration = sel.registration,
                                typeCode = sel.typeCode,
                                modelName = sel.modelName,
                                lockedAtMs = lockedAt,
                                bestMissR = sel.missR,
                                crossedDisc = sel.onDisc,
                                likelyCapture = CaptureLog.isLikelyCapture(sel.onDisc, eta),
                                flightLevel = sel.flightLevel,
                                observerLat = engine.userPoint.lat,
                                observerLon = engine.userPoint.lon,
                            ),
                        )
                        logEntries = app.captures.all
                    }
                    delay(Tuning.POLL_INTERVAL_MS)
                }
            }
        }

        // The one you are locked onto gets asked for more often, on its own timer. The feed
        // carries about a position per second per aircraft, so refreshing only every six
        // seconds throws most of that away for the aircraft whose countdown you are watching.
        LaunchedEffect(lifecycle) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    delay(Tuning.LOCKED_POLL_INTERVAL_MS)
                    if (engine.lockedHex != null) engine.pollLockedOnce()
                }
            }
        }

        // Animation: move the aircraft and ease the lines between reports.
        LaunchedEffect(frameEngine, lifecycle) {
            val fe = frameEngine ?: return@LaunchedEffect
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                var seenGeneration = -1L
                while (true) {
                    withFrameNanos {
                        // Anything that changes the answer — a new position, a slider, a
                        // selection — asks for the heavy pass to run again here.
                        if (engine.consumeNeedsRender()) engine.render()
                        fe.frameStep(System.currentTimeMillis().toDouble())
                    }
                    if (engine.snapshot.generation != seenGeneration) {
                        seenGeneration = engine.snapshot.generation
                        snapshot = engine.snapshot
                    }
                }
            }
        }

        // Following your position: each fix also supplies the observer elevation, which is
        // what the ground-shift solver needs and what the user would otherwise have to guess.
        LaunchedEffect(following, locationGranted) {
            if (!following || !locationGranted) return@LaunchedEffect
            app.location.smoothed().collect { fix ->
                engine.setUserPoint(
                    p = fix.point,
                    elevationM = fix.altitudeM,
                    fromGps = true,
                    accuracyM = fix.accuracyM,
                    // Null while standing still, which is what makes the puck drop its cone
                    // instead of spinning it on noise.
                    bearingDeg = fix.bearingDeg,
                )
                app.prefs.save(fix.point, fix.altitudeM)
            }
        }

        val actions = remember {
            LiveScreenActions(
                onConfigChange = { c -> config = c; engine.updateConfig(c) },
                onLock = { hex ->
                    if (engine.lockedHex != hex) lockedAt = System.currentTimeMillis().toDouble()
                    engine.lock(hex)
                },
                onUnlock = { engine.unlock() },
                onToggleFollow = {
                    if (!locationGranted) {
                        requestLocation.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION,
                            ),
                        )
                    } else {
                        following = !following
                        engine.setFollowing(following)
                    }
                },
                onShowLog = { logEntries = app.captures.all; logOpen = true },
            )
        }

        // Picking up the permission grant, which happens outside composition.
        LaunchedEffect(locationGranted) {
            if (locationGranted && engine.following) following = true
        }

        if (logOpen) {
            CaptureLogSheet(
                entries = logEntries,
                nowMs = nowMs.value,
                onClear = { app.captures.clear(); logEntries = app.captures.all },
                onDismiss = { logOpen = false },
            )
        }

        LiveScreen(
            snapshot = snapshot,
            config = config,
            following = following,
            nowMs = nowMs.value,
            actions = actions,
            mapHost = { modifier ->
                GoogleMapHost(
                    modifier = modifier,
                    initialCentre = engine.userPoint,
                    onReady = { overlays -> frameEngine = FrameEngine(engine, overlays) },
                    // Deliberately does nothing to the lock. A stray tap on the map at
                    // the moment of the shot must not throw away the aircraft.
                    onMapClick = {},
                    // Dragging the pin or long-pressing the map is how you set the
                    // observer position by hand, so it also stops following.
                    onPlacePosition = { p ->
                        following = false
                        engine.setFollowing(false)
                        engine.setUserPoint(p)
                        app.prefs.save(p, null)
                    },
                    onSelect = { hex ->
                        if (engine.lockedHex != hex) lockedAt = System.currentTimeMillis().toDouble()
                        engine.lock(hex)
                    },
                )
            },
        )
    }
}
