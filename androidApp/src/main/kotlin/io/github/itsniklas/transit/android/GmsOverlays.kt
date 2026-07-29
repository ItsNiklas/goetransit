package io.github.itsniklas.transit.android

import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.model.Circle
import com.google.android.gms.maps.model.CircleOptions
import com.google.android.gms.maps.model.Dash
import com.google.android.gms.maps.model.Gap
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.Marker
import com.google.android.gms.maps.model.MarkerOptions
import com.google.android.gms.maps.model.PatternItem
import com.google.android.gms.maps.model.Polygon
import com.google.android.gms.maps.model.PolygonOptions
import com.google.android.gms.maps.model.Polyline
import com.google.android.gms.maps.model.PolylineOptions
import io.github.itsniklas.transit.core.Cat
import io.github.itsniklas.transit.core.LatLon
import io.github.itsniklas.transit.engine.MapCamera
import io.github.itsniklas.transit.engine.MapOverlays
import kotlin.math.abs
import kotlin.math.cos

private fun LatLon.gms() = LatLng(lat, lon)
private fun List<LatLon>.gms() = map { it.gms() }

/** Replace the alpha channel of a packed ARGB colour. */
private fun withAlpha(argb: Int, alpha: Float): Int {
    val a = (alpha.coerceIn(0f, 1f) * 255f).toInt()
    return (a shl 24) or (argb and 0x00FFFFFF)
}

/**
 * [MapOverlays] over the raw Maps SDK.
 *
 * Every object is created once and thereafter mutated in place, so geometry stays in
 * latitude/longitude space and is transformed by the map's own renderer along with the
 * basemap — no swim during pan or fling, and no Compose involvement in the frame path.
 *
 * All mutation happens on the main thread, which is both where the SDK requires it and
 * where the engine loop already runs.
 */
class GmsOverlays(
    private val map: GoogleMap,
    private val icons: IconCache,
    private val density: Float,
    private val onSelect: (String) -> Unit,
) : MapOverlays {

    private class Layers {
        var ribbon: Polyline? = null
        var band: Polygon? = null
        var track: Polyline? = null
        var trail: Polyline? = null
        var endTick: Marker? = null
        var plane: Marker? = null
        var planeKey: Int = 0
        var planeLat: Double = Double.NaN
        var planeLon: Double = Double.NaN
        var planeHeading: Float = Float.NaN
        val pills = ArrayList<Marker>()
        val pillText = ArrayList<String>()
    }

    private val layers = HashMap<String, Layers>()
    private var userMarker: Marker? = null
    private var accuracyCircle: Circle? = null
    private var reachCircle: Circle? = null
    private var userFollowing: Boolean? = null
    private var userDragging = false
    private var userDirectional: Boolean? = null

    private val dashPattern: List<PatternItem> =
        listOf(Dash(6f * density), Gap(5f * density))

    private fun layersOf(id: String) = layers.getOrPut(id) { Layers() }

    override fun setRibbon(id: String, pts: List<LatLon>, argb: Int, widthDp: Float, alpha: Float) {
        if (pts.size < 2) return
        val l = layersOf(id)
        val color = withAlpha(argb, alpha)
        val existing = l.ribbon
        if (existing == null) {
            l.ribbon = map.addPolyline(
                PolylineOptions()
                    .addAll(pts.gms())
                    .color(color)
                    .width(widthDp * density)
                    .zIndex(20f)
                    .clickable(true),
            ).also { it.tag = id }
        } else {
            existing.points = pts.gms()
            existing.color = color
            existing.width = widthDp * density
        }
    }

    override fun setBand(id: String, ring: List<LatLon>, argb: Int, fillAlpha: Float) {
        if (ring.size < 4) return
        val l = layersOf(id)
        val fill = withAlpha(argb, fillAlpha)
        val existing = l.band
        if (existing == null) {
            l.band = map.addPolygon(
                PolygonOptions()
                    .addAll(ring.gms())
                    .fillColor(fill)
                    .strokeWidth(0f)
                    .clickable(false)
                    .zIndex(10f),
            )
        } else {
            existing.points = ring.gms()
            existing.fillColor = fill
        }
    }

    override fun setGroundTrack(id: String, pts: List<LatLon>, argb: Int) {
        if (pts.size < 2) return
        val l = layersOf(id)
        val existing = l.track
        if (existing == null) {
            l.track = map.addPolyline(
                PolylineOptions()
                    .addAll(pts.gms())
                    .color(withAlpha(argb, 0.8f))
                    .width(2f * density)
                    .pattern(dashPattern)
                    .zIndex(15f),
            )
        } else {
            existing.points = pts.gms()
        }
    }

    override fun setTrail(id: String, pts: List<LatLon>, argb: Int) {
        if (pts.size < 2) return
        val l = layersOf(id)
        val existing = l.trail
        if (existing == null) {
            l.trail = map.addPolyline(
                PolylineOptions()
                    .addAll(pts.gms())
                    .color(withAlpha(argb, 0.45f))
                    .width(2f * density)
                    .zIndex(12f),
            )
        } else {
            existing.points = pts.gms()
        }
    }

    override fun setEndTick(id: String, at: LatLon, bearingDeg: Float, argb: Int, alpha: Float) {
        val l = layersOf(id)
        val existing = l.endTick
        if (existing == null) {
            l.endTick = map.addMarker(
                MarkerOptions()
                    .position(at.gms())
                    .icon(icons.endTick(argb))
                    .anchor(0.5f, 0.5f)
                    // Flat, so the tick stays across the line rather than across the screen.
                    .flat(true)
                    .rotation(bearingDeg)
                    .alpha(alpha)
                    .zIndex(30f),
            )?.also { it.tag = id }
        } else {
            existing.position = at.gms()
            existing.rotation = bearingDeg
            existing.alpha = alpha
        }
    }

    override fun setPlane(
        id: String,
        at: LatLon,
        headingDeg: Float,
        cat: Cat,
        argb: Int,
        selected: Boolean,
    ) {
        val l = layersOf(id)
        val key = (cat.ordinal shl 25) xor (argb and 0x00FFFFFF) xor (if (selected) 1 shl 24 else 0)
        val existing = l.plane
        if (existing == null) {
            l.planeLat = at.lat
            l.planeLon = at.lon
            l.planeHeading = headingDeg
            l.plane = map.addMarker(
                MarkerOptions()
                    .position(at.gms())
                    .icon(icons.plane(cat, argb, selected))
                    // flat = true is mandatory: with the default the rotation is
                    // screen-relative, so after any two-finger twist every heading is
                    // wrong by the map bearing.
                    .flat(true)
                    .rotation(headingDeg)
                    .anchor(0.5f, 0.5f)
                    .zIndex(40f),
            )?.also { it.tag = id }
            l.planeKey = key
        } else {
            // Skip writes that would not move anything: each one costs a JNI hop and a
            // renderer invalidation, and with dozens of aircraft that adds up.
            val movedM = (abs(at.lat - l.planeLat) + abs(at.lon - l.planeLon)) * 111_195.0
            if (movedM > 0.5 || abs(headingDeg - l.planeHeading) > 0.5f) {
                existing.position = at.gms()
                existing.rotation = headingDeg
                l.planeLat = at.lat
                l.planeLon = at.lon
                l.planeHeading = headingDeg
            }
            if (l.planeKey != key) {
                existing.setIcon(icons.plane(cat, argb, selected))
                l.planeKey = key
            }
        }
    }

    override fun setPill(id: String, at: LatLon, text: String, argb: Int) {
        // id is "<hex>#<n>"
        val hex = id.substringBefore('#')
        val n = id.substringAfter('#').toIntOrNull() ?: return
        val l = layersOf(hex)
        while (l.pills.size <= n) {
            val m = map.addMarker(
                MarkerOptions()
                    .position(at.gms())
                    .icon(icons.pill(text, argb))
                    .anchor(0f, 1.1f)
                    .zIndex(35f),
            ) ?: return
            l.pills.add(m)
            l.pillText.add(text)
        }
        val marker = l.pills[n]
        marker.position = at.gms()
        // The label for a given point along the line is fixed, so re-uploading the bitmap
        // every update is pure waste.
        if (l.pillText[n] != text) {
            marker.setIcon(icons.pill(text, argb))
            l.pillText[n] = text
        }
        marker.isVisible = true
    }

    override fun trimPills(id: String, keep: Int) {
        val l = layers[id] ?: return
        for (i in keep until l.pills.size) l.pills[i].isVisible = false
    }

    override fun setUser(
        at: LatLon,
        accuracyM: Double?,
        bearingDeg: Double?,
        following: Boolean,
    ) {
        if (following != userFollowing) {
            // The two states are different objects, so swap rather than mutate.
            userMarker?.remove(); userMarker = null
            accuracyCircle?.remove(); accuracyCircle = null
            userFollowing = following
        }

        val marker = userMarker ?: map.addMarker(
            MarkerOptions()
                .position(at.gms())
                .apply {
                    if (following) {
                        icon(icons.locationPuck(bearingDeg != null))
                        anchor(0.5f, 0.5f)
                        flat(true)
                        rotation(bearingDeg?.toFloat() ?: 0f)
                    } else {
                        draggable(true)
                        title("Drag to move, or long-press the map")
                    }
                }
                .zIndex(50f),
        )?.also { userMarker = it } ?: return

        if (!userDragging) marker.position = at.gms()

        if (following) {
            // Swap between the plain dot and the heading cone as the bearing appears and
            // disappears, and point the cone where we are actually going.
            val directional = bearingDeg != null
            if (directional != userDirectional) {
                marker.setIcon(icons.locationPuck(directional))
                userDirectional = directional
            }
            if (bearingDeg != null) marker.rotation = bearingDeg.toFloat()

            val radius = (accuracyM ?: 0.0).coerceAtLeast(0.0)
            if (radius > 1.0) {
                val circle = accuracyCircle ?: map.addCircle(
                    CircleOptions()
                        .center(at.gms())
                        .radius(radius)
                        .strokeWidth(0f)
                        .fillColor(0x261A73E8)
                        .zIndex(4f),
                ).also { accuracyCircle = it }
                circle.center = at.gms()
                circle.radius = radius
            }
        }
    }

    /** Suppress position writes while a finger owns the marker. */
    fun setUserDragging(dragging: Boolean) {
        userDragging = dragging
    }

    override fun setReach(at: LatLon, radiusM: Double) {
        val existing = reachCircle
        if (existing == null) {
            reachCircle = map.addCircle(
                CircleOptions()
                    .center(at.gms())
                    .radius(radiusM)
                    .strokeColor(0xFF33AA77.toInt())
                    .strokeWidth(1f * density)
                    .fillColor(0x1433AA77)
                    .zIndex(5f),
            )
        } else {
            existing.center = at.gms()
            existing.radius = radiusM
        }
    }

    override fun clear(id: String) {
        val l = layers.remove(id) ?: return
        l.ribbon?.remove()
        l.band?.remove()
        l.track?.remove()
        l.trail?.remove()
        l.endTick?.remove()
        l.plane?.remove()
        for (p in l.pills) p.remove()
    }

    override fun clearPrediction(id: String) {
        val l = layers[id] ?: return
        l.ribbon?.remove(); l.ribbon = null
        l.band?.remove(); l.band = null
        l.track?.remove(); l.track = null
        l.trail?.remove(); l.trail = null
        l.endTick?.remove(); l.endTick = null
        for (p in l.pills) p.remove()
        l.pills.clear()
        l.pillText.clear()
    }

    override fun clearTrack(id: String) {
        val l = layers[id] ?: return
        l.track?.remove(); l.track = null
        l.trail?.remove(); l.trail = null
    }

    override fun commit() = Unit // overlays are applied eagerly on Android

    /** Wire marker and polyline taps to selection. */
    fun attachClickHandlers() {
        map.setOnMarkerClickListener { marker ->
            val id = marker.tag as? String
            if (id != null) {
                onSelect(id)
                true
            } else {
                false
            }
        }
        map.setOnPolylineClickListener { line ->
            (line.tag as? String)?.let(onSelect)
        }
    }

    /** Current position of the draggable observer marker, if it exists. */
    fun userMarkerPosition(): LatLon? = userMarker?.position?.let { LatLon(it.latitude, it.longitude) }
}

/** [MapCamera] over the raw Maps SDK. Zoom is never changed programmatically. */
class GmsCamera(private val map: GoogleMap) : MapCamera {
    override val ready: Boolean get() = true

    override fun panTo(at: LatLon) {
        map.moveCamera(
            com.google.android.gms.maps.CameraUpdateFactory.newLatLng(LatLng(at.lat, at.lon)),
        )
    }

    /**
     * Web-Mercator ground resolution at the current zoom and latitude. Feeds the
     * quarter-pixel threshold that suppresses redundant geometry rebuilds.
     */
    override fun metresPerPixel(): Double {
        val cam = map.cameraPosition
        val latRad = cam.target.latitude * Math.PI / 180.0
        return 156543.03392 * cos(latRad) / Math.pow(2.0, cam.zoom.toDouble())
    }
}
