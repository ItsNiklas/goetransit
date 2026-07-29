package io.github.itsniklas.transit.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.util.LruCache
import com.google.android.gms.maps.model.BitmapDescriptor
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import io.github.itsniklas.transit.core.CAT_SIZE
import io.github.itsniklas.transit.core.Cat
import io.github.itsniklas.transit.core.silhouetteFor
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Bitmaps for aircraft icons and countdown markers.
 *
 * Bounded: the per-aircraft hue has 360 values across nine classes and traffic churns
 * through the area for hours, so an unbounded cache grows without limit. Reusing bitmaps
 * is also what lets these be plain markers rather than composables, which is the
 * difference between smooth and janky once there are a few dozen aircraft.
 */
class IconCache(private val density: Float) {

    private val planes = LruCache<Int, BitmapDescriptor>(256)
    private val pills = LruCache<String, BitmapDescriptor>(128)
    private val pucks = LruCache<Int, BitmapDescriptor>(4)
    private val ticks = LruCache<Int, BitmapDescriptor>(64)

    fun plane(cat: Cat, argb: Int, selected: Boolean): BitmapDescriptor {
        val key = (cat.ordinal shl 25) xor (argb and 0x00FFFFFF) xor (if (selected) 1 shl 24 else 0)
        planes.get(key)?.let { return it }
        val made = BitmapDescriptorFactory.fromBitmap(drawPlane(cat, argb, selected))
        planes.put(key, made)
        return made
    }

    fun pill(text: String, argb: Int): BitmapDescriptor {
        val key = "$argb|$text"
        pills.get(key)?.let { return it }
        val made = BitmapDescriptorFactory.fromBitmap(drawPill(text, argb))
        pills.put(key, made)
        return made
    }

    /**
     * The end of the walk-to line, as a tick across it.
     *
     * A dot conveys nothing about which way the line runs; a perpendicular tick reads as
     * the end of a ruler. Drawn as a marker rather than a two-point polyline so it keeps a
     * constant pixel size at every zoom, and flat so it turns with the map.
     */
    fun endTick(argb: Int): BitmapDescriptor {
        ticks.get(argb)?.let { return it }
        val half = 9f * density
        val d = (half * 2 + 4f * density).toInt()
        val bmp = Bitmap.createBitmap(d, d, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val cx = d / 2f
        // Drawn along x: a flat marker at rotation 0 points its bitmap north, so a
        // horizontal bar turned by the line's own bearing ends up across it.
        for ((colour, width) in listOf(Color.WHITE to 4.4f, argb to 2.4f)) {
            c.drawLine(
                cx - half, cx, cx + half, cx,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = colour
                    strokeWidth = width * density
                    strokeCap = Paint.Cap.ROUND
                },
            )
        }
        val made = BitmapDescriptorFactory.fromBitmap(bmp)
        ticks.put(argb, made)
        return made
    }

    /**
     * The shared silhouette, drawn nose-up.
     *
     * Nose-up is required, not cosmetic: a flat marker is rotated clockwise from north by
     * the Maps SDK, so a nose-up bitmap turned by the aircraft's track points the right
     * way with no correction. Drawing it nose-right leaves every aircraft 90 degrees off.
     *
     * Three passes, in this order:
     *  1. the whole outline stroked in white **carrying the shadow**, which puts a halo and
     *     a drop shadow under the aircraft in one draw and keeps it readable over both a
     *     bright field and a dark forest;
     *  2. the fill in the aircraft's colour;
     *  3. a hairline dark edge, so the engine pods and tailplane stay visible where the
     *     fill and the basemap happen to be a similar tone.
     *
     * The outline is stroked once over the *whole* path, never per polygon: stroking each
     * piece separately draws white *inside* the wing where an engine pod overlaps it.
     */
    private fun drawPlane(cat: Cat, argb: Int, selected: Boolean): Bitmap {
        val silhouette = silhouetteFor(cat)
        // The same size whether or not it is locked. Growing the icon on selection moves the
        // aircraft's apparent position under your finger and makes the map jump; the ring is
        // enough to say which one you are on.
        val px = (CAT_SIZE.getValue(cat) * density).toInt().coerceAtLeast(16)
        // Room for the halo, the shadow's blur and its downward offset.
        val pad = (SHADOW_BLUR_DP + SHADOW_DY_DP + 3f) * density
        val canvasPx = (px + pad * 2f).toInt()
        val bmp = Bitmap.createBitmap(canvasPx, canvasPx, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)

        val cx = canvasPx / 2f
        val cy = canvasPx / 2f
        val scale = px.toFloat()

        fun pathOf(polys: List<FloatArray>): Path {
            val path = Path()
            for (poly in polys) {
                var i = 0
                while (i < poly.size) {
                    val x = cx + poly[i] * scale
                    val y = cy + poly[i + 1] * scale
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    i += 2
                }
                path.close()
            }
            // Non-zero winding, so an engine pod overlapping the wing unions with it
            // instead of punching a hole through it.
            path.fillType = Path.FillType.WINDING
            return path
        }

        val body = pathOf(silhouette.polygons)

        // The rotor disc, under everything.
        if (silhouette.faint.isNotEmpty()) {
            c.drawPath(
                pathOf(silhouette.faint),
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = argb
                    style = Paint.Style.FILL
                    alpha = 46
                },
            )
        }

        val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = (if (selected) 2.8f else 2.0f) * density
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
            setShadowLayer(
                SHADOW_BLUR_DP * density,
                0f,
                SHADOW_DY_DP * density,
                0x70000000,
            )
        }
        c.drawPath(body, halo)
        c.drawPath(
            body,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = argb
                style = Paint.Style.FILL
            },
        )
        c.drawPath(
            body,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0x59000000
                style = Paint.Style.STROKE
                strokeWidth = 0.7f * density
                strokeJoin = Paint.Join.ROUND
            },
        )

        // Rotor blades, for the helicopter.
        for (s in silhouette.strokes) {
            val x1 = cx + s[0] * scale
            val y1 = cy + s[1] * scale
            val x2 = cx + s[2] * scale
            val y2 = cy + s[3] * scale
            c.drawLine(x1, y1, x2, y2, Paint(halo).apply { setShadowLayer(0f, 0f, 0f, 0) })
            c.drawLine(
                x1, y1, x2, y2,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = argb
                    style = Paint.Style.STROKE
                    strokeWidth = 1.6f * density
                    strokeCap = Paint.Cap.ROUND
                },
            )
        }

        if (selected) {
            c.drawCircle(
                cx, cy, px / 2f + 2.5f * density,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    style = Paint.Style.STROKE
                    strokeWidth = 2f * density
                    alpha = 225
                    setShadowLayer(2.5f * density, 0f, 1f * density, 0x55000000)
                },
            )
        }
        return bmp
    }

    private fun drawPill(text: String, argb: Int): Bitmap {
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1B1B1F")
            textSize = 10f * density
        }
        val bounds = Rect()
        textPaint.getTextBounds(text, 0, text.length, bounds)
        val padH = 5f * density
        val padV = 3f * density
        val bar = 3f * density
        val w = (bounds.width() + padH * 2 + bar).toInt().coerceAtLeast(10)
        val h = (bounds.height() + padV * 2).toInt().coerceAtLeast(10)

        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawRoundRect(
            0f, 0f, w.toFloat(), h.toFloat(), 4f * density, 4f * density,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; alpha = 238 },
        )
        c.drawRect(0f, 0f, bar, h.toFloat(), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = argb })
        c.drawText(text, bar + padH, h - padV - bounds.bottom.toFloat(), textPaint)
        return bmp
    }

    /**
     * The blue location puck.
     *
     * When the direction of travel is known it gains a cone pointing that way — the same
     * affordance every navigation app uses, and what tells you at a glance whether you are
     * walking toward the line or away from it. The cone is baked pointing "up" and the marker
     * is rotated instead, so one bitmap serves every heading.
     */
    fun locationPuck(directional: Boolean): BitmapDescriptor {
        val key = if (directional) 1 else 0
        pucks.get(key)?.let { return it }

        val d = ((if (directional) 40 else 24) * density).toInt()
        val bmp = Bitmap.createBitmap(d, d, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val cx = d / 2f
        val cy = d / 2f
        val dotR = 5.5f * density

        if (directional) {
            val reach = d / 2f - 1f
            val halfAngle = 30.0
            val cone = Path().apply {
                moveTo(cx, cy)
                val steps = 14
                for (i in 0..steps) {
                    val a = (-90.0 - halfAngle + 2.0 * halfAngle * i / steps) * PI / 180.0
                    lineTo(cx + (cos(a) * reach).toFloat(), cy + (sin(a) * reach).toFloat())
                }
                close()
            }
            c.drawPath(
                cone,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(
                        cx, cy, reach,
                        intArrayOf(Color.parseColor("#8C1A73E8"), Color.parseColor("#001A73E8")),
                        floatArrayOf(0f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                },
            )
        }

        c.drawCircle(
            cx, cy, dotR + 3f * density,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE },
        )
        c.drawCircle(
            cx, cy, dotR,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1A73E8") },
        )

        val made = BitmapDescriptorFactory.fromBitmap(bmp)
        pucks.put(key, made)
        return made
    }

    private companion object {
        /** Enough blur to lift the icon off the basemap without looking like a sticker. */
        const val SHADOW_BLUR_DP = 3.0f
        const val SHADOW_DY_DP = 1.4f
    }
}
