package io.github.itsniklas.transit.android

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.android.gms.maps.GoogleMapOptions
import com.google.android.gms.maps.MapView
import com.google.android.gms.maps.MapsInitializer
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.Marker
import io.github.itsniklas.transit.core.Defaults
import io.github.itsniklas.transit.core.LatLon
import io.github.itsniklas.transit.engine.MapOverlays

/**
 * Hosts the raw Google Maps [MapView] inside Compose.
 *
 * We drive the SDK directly rather than through `maps-compose` because every dynamic
 * overlay is a retained native object mutated in place, so none of that library's
 * composables would be used — and `maps-compose:8.4.0` declares `minCompileSdk=37`
 * while dragging `androidx.core:1.19.0` (`minAGP=9.1.0`).
 *
 * [onReady] fires on the main thread, which is both where the SDK requires overlay
 * mutation and where the engine loop runs.
 */
@Composable
fun GoogleMapHost(
    modifier: Modifier = Modifier,
    initialCentre: LatLon,
    onReady: (MapOverlays) -> Unit,
    onMapClick: () -> Unit,
    onPlacePosition: (LatLon) -> Unit,
    onSelect: (String) -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density

    val mapView = remember {
        MapsInitializer.initialize(context, MapsInitializer.Renderer.LATEST, null)
        MapView(
            context,
            GoogleMapOptions().camera(
                CameraPosition.fromLatLngZoom(
                    LatLng(initialCentre.lat, initialCentre.lon),
                    Defaults.MAP_ZOOM,
                ),
            ),
        ).also {
            // Called eagerly: the activity composes while the lifecycle is still
            // CREATED, so ON_START/ON_RESUME below still arrive, but onCreate must have
            // run before getMapAsync will deliver.
            it.onCreate(null)
        }
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            mapView.onDestroy()
        }
    }

    AndroidView(factory = { mapView }, modifier = modifier)

    LaunchedEffect(mapView) {
        mapView.getMapAsync { map ->
            val icons = IconCache(density)
            val overlays = GmsOverlays(map, icons, density, onSelect)
            overlays.attachClickHandlers()

            map.uiSettings.apply {
                // Rotation and tilt must stay off: plane icons are drawn with
                // flat = true so their rotation is map-relative, and a two-finger
                // twist would otherwise leave every heading wrong by the map bearing.
                isRotateGesturesEnabled = false
                isTiltGesturesEnabled = false
                isZoomControlsEnabled = false
                isMapToolbarEnabled = false
            }

            // Keep Google's logo (bottom-left) and Terms link (bottom-right) clear of
            // our panels — a Maps Platform policy requirement, not cosmetics.
            map.setPadding(0, 0, 0, (28 * density).toInt())

            map.setOnMapClickListener { onMapClick() }
            map.setOnMapLongClickListener { at ->
                onPlacePosition(LatLon(at.latitude, at.longitude))
            }
            map.setOnMarkerDragListener(
                object : com.google.android.gms.maps.GoogleMap.OnMarkerDragListener {
                    override fun onMarkerDragStart(marker: Marker) {
                        overlays.setUserDragging(true)
                    }

                    override fun onMarkerDrag(marker: Marker) = Unit

                    override fun onMarkerDragEnd(marker: Marker) {
                        overlays.setUserDragging(false)
                        onPlacePosition(LatLon(marker.position.latitude, marker.position.longitude))
                    }
                },
            )

            onReady(overlays)
        }
    }
}
