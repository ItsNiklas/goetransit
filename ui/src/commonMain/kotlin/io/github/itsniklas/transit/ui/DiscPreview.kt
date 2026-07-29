package io.github.itsniklas.transit.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import io.github.itsniklas.transit.core.Body
import io.github.itsniklas.transit.core.Cat
import io.github.itsniklas.transit.core.DiscModel
import io.github.itsniklas.transit.core.silhouetteFor
import kotlin.math.min

/**
 * What you will actually see through the lens: the aircraft's silhouette on the body's
 * disc, at true relative size, on the path it will take across it.
 *
 * The geometry comes straight from [DiscModel], so this drawing and the numbers in the
 * pane beside it cannot disagree. Nothing is clamped — a pass that misses by a wide
 * margin genuinely leaves the frame, which is the honest answer.
 */
@Composable
fun DiscPreview(
    disc: DiscModel,
    body: Body,
    cat: Cat,
    aircraftArgb: Int,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier) {
        // The model works in units where 100 = one body radius, over a square viewport of
        // half-extent `disc.half`. Map that onto whatever space we have.
        val viewport = (disc.half * 2).toFloat()
        val scale = min(size.width, size.height) / viewport
        val centre = Offset(size.width / 2f, size.height / 2f)
        val discRadiusPx = 100f * scale

        // Anchored to the disc, not to the canvas.
        //
        // A radial gradient with no centre or radius resolves against the drawing area, and
        // this runs inside a translate to the middle of it — so the bright centre landed a
        // full half-canvas away, off in a corner, and the disc was lit from the wrong place
        // entirely. The SVG this replaced used objectBoundingBox units, which fit the circle
        // automatically; Compose needs to be told.
        //
        // Stops chosen for limb darkening: the sun is near enough uniform out to about 0.8 of
        // its radius and falls off sharply at the very edge, which is what makes the disc read
        // as a sphere rather than a flat token.
        val bodyBrush = if (body == Body.SUN) {
            Brush.radialGradient(
                0.00f to Color(0xFFFFD76E),
                0.80f to Color(0xFFFFB023),
                1.00f to Color(0xFFF28500),
                center = Offset.Zero,
                radius = discRadiusPx,
            )
        } else {
            Brush.radialGradient(
                0.00f to Color(0xFFE9EBF1),
                1.00f to Color(0xFFB6BCCA),
                center = Offset.Zero,
                radius = discRadiusPx,
            )
        }

        translate(centre.x, centre.y) {
            drawCircle(
                brush = bodyBrush,
                radius = discRadiusPx,
                center = Offset.Zero,
            )
            drawCircle(
                color = Color.Black.copy(alpha = 0.18f),
                radius = discRadiusPx,
                center = Offset.Zero,
                style = Stroke(width = 1f * scale.coerceAtLeast(0.6f)),
            )

            // The path the aircraft traces across the sky.
            drawLine(
                color = Color.Black.copy(alpha = 0.45f),
                start = Offset(disc.chordX1.toFloat() * scale, disc.chordY1.toFloat() * scale),
                end = Offset(disc.chordX2.toFloat() * scale, disc.chordY2.toFloat() * scale),
                strokeWidth = 1.6f * scale.coerceAtLeast(0.6f),
                pathEffect = PathEffect.dashPathEffect(
                    floatArrayOf(6f * scale, 5f * scale),
                ),
                cap = StrokeCap.Round,
            )

            // Up is up: a tick marking the zenith direction.
            drawLine(
                color = Color.Black.copy(alpha = 0.30f),
                start = Offset(0f, -discRadiusPx),
                end = Offset(0f, -discRadiusPx - 9f * scale),
                strokeWidth = 1.6f * scale.coerceAtLeast(0.6f),
            )

            val lengthPx = disc.lenPx.toFloat() * scale
            if (lengthPx > 0.6f) {
                translate(disc.px.toFloat() * scale, disc.py.toFloat() * scale) {
                    rotate(disc.rotationDeg.toFloat(), pivot = Offset.Zero) {
                        drawSilhouette(cat, lengthPx, aircraftArgb)
                    }
                }
            }
        }
    }
}

/**
 * The shared planform, scaled so its length matches the aircraft's true angular size.
 *
 * [lengthPx] is the aircraft's *length*, but the outline is normalised on its longest
 * dimension — for a Cessna that is the wingspan, so scaling the outline by the length would
 * draw it a third too big. Dividing by the outline's own length fraction fixes the size
 * without distorting the shape.
 */
private fun DrawScope.drawSilhouette(cat: Cat, lengthPx: Float, argb: Int) {
    val silhouette = silhouetteFor(cat)
    val scale = lengthPx / silhouette.lengthFraction

    fun pathOf(polys: List<FloatArray>): Path {
        val path = Path()
        for (poly in polys) {
            var i = 0
            while (i < poly.size) {
                if (i == 0) {
                    path.moveTo(poly[i] * scale, poly[i + 1] * scale)
                } else {
                    path.lineTo(poly[i] * scale, poly[i + 1] * scale)
                }
                i += 2
            }
            path.close()
        }
        return path
    }

    // Dark, because against a bright disc an aircraft is a shadow.
    if (silhouette.faint.isNotEmpty()) {
        drawPath(pathOf(silhouette.faint), Color(0x3314181D))
    }
    drawPath(pathOf(silhouette.polygons), Color(0xFF14181D))
    for (s in silhouette.strokes) {
        drawLine(
            color = Color(0xFF14181D),
            start = Offset(s[0] * scale, s[1] * scale),
            end = Offset(s[2] * scale, s[3] * scale),
            strokeWidth = (scale * 0.03f).coerceAtLeast(1f),
            cap = StrokeCap.Round,
        )
    }
}
