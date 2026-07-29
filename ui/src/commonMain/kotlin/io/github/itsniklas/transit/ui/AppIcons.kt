package io.github.itsniklas.transit.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * The handful of glyphs the standard icon set does not include. Hand-built rather than
 * pulling in the whole extended icon library for three shapes.
 */
object AppIcons {

    val Sun: ImageVector by lazy {
        icon("Sun") {
            path(fill = SolidColor(Color.White)) {
                // core
                moveTo(12f, 7f)
                arcToRelative(5f, 5f, 0f, true, true, -0.01f, 0f)
                close()
            }
            // rays
            path(fill = SolidColor(Color.White)) {
                ray(12f, 1.5f, 12f, 4f)
                ray(12f, 20f, 12f, 22.5f)
                ray(1.5f, 12f, 4f, 12f)
                ray(20f, 12f, 22.5f, 12f)
                ray(4.2f, 4.2f, 6f, 6f)
                ray(18f, 18f, 19.8f, 19.8f)
                ray(19.8f, 4.2f, 18f, 6f)
                ray(6f, 18f, 4.2f, 19.8f)
            }
        }
    }

    val Moon: ImageVector by lazy {
        icon("Moon") {
            path(fill = SolidColor(Color.White)) {
                // Crescent: a disc with a second disc subtracted by drawing an arc pair.
                moveTo(14.5f, 2.5f)
                arcToRelative(9.5f, 9.5f, 0f, true, false, 6.5f, 16.4f)
                arcToRelative(7.6f, 7.6f, 0f, true, true, -6.5f, -16.4f)
                close()
            }
        }
    }

    val Pause: ImageVector by lazy {
        icon("Pause") {
            path(fill = SolidColor(Color.White)) {
                moveTo(7f, 5f); lineTo(10.5f, 5f); lineTo(10.5f, 19f); lineTo(7f, 19f); close()
                moveTo(13.5f, 5f); lineTo(17f, 5f); lineTo(17f, 19f); lineTo(13.5f, 19f); close()
            }
        }
    }

    /** A crosshair, for "follow my position". */
    val MyLocation: ImageVector by lazy {
        icon("MyLocation") {
            path(fill = SolidColor(Color.White)) {
                moveTo(11f, 2f); lineTo(13f, 2f); lineTo(13f, 5.1f); lineTo(11f, 5.1f); close()
                moveTo(11f, 18.9f); lineTo(13f, 18.9f); lineTo(13f, 22f); lineTo(11f, 22f); close()
                moveTo(2f, 11f); lineTo(5.1f, 11f); lineTo(5.1f, 13f); lineTo(2f, 13f); close()
                moveTo(18.9f, 11f); lineTo(22f, 11f); lineTo(22f, 13f); lineTo(18.9f, 13f); close()
            }
            path(fill = SolidColor(Color.White)) {
                moveTo(12f, 6.5f)
                arcToRelative(5.5f, 5.5f, 0f, true, true, -0.01f, 0f)
                close()
                moveTo(12f, 8.5f)
                arcToRelative(3.5f, 3.5f, 0f, true, false, 0.01f, 0f)
                close()
            }
            path(fill = SolidColor(Color.White)) {
                moveTo(12f, 10f)
                arcToRelative(2f, 2f, 0f, true, true, -0.01f, 0f)
                close()
            }
        }
    }

    val Tune: ImageVector by lazy {
        icon("Tune") {
            path(fill = SolidColor(Color.White)) {
                moveTo(3f, 6f); lineTo(13f, 6f); lineTo(13f, 8f); lineTo(3f, 8f); close()
                moveTo(17f, 6f); lineTo(21f, 6f); lineTo(21f, 8f); lineTo(17f, 8f); close()
                moveTo(3f, 16f); lineTo(7f, 16f); lineTo(7f, 18f); lineTo(3f, 18f); close()
                moveTo(11f, 16f); lineTo(21f, 16f); lineTo(21f, 18f); lineTo(11f, 18f); close()
            }
            path(fill = SolidColor(Color.White)) {
                moveTo(15f, 4f); lineTo(17f, 4f); lineTo(17f, 10f); lineTo(15f, 10f); close()
                moveTo(7f, 14f); lineTo(9f, 14f); lineTo(9f, 20f); lineTo(7f, 20f); close()
            }
        }
    }

    val Home: ImageVector by lazy {
        icon("Home") {
            path(fill = SolidColor(Color.White)) {
                moveTo(12f, 3f); lineTo(22f, 11f); lineTo(19.5f, 11f); lineTo(19.5f, 21f)
                lineTo(14f, 21f); lineTo(14f, 14.5f); lineTo(10f, 14.5f); lineTo(10f, 21f)
                lineTo(4.5f, 21f); lineTo(4.5f, 11f); lineTo(2f, 11f); close()
            }
        }
    }

    val Close: ImageVector by lazy {
        icon("Close") {
            path(fill = SolidColor(Color.White)) {
                moveTo(5.6f, 4.2f); lineTo(12f, 10.6f); lineTo(18.4f, 4.2f); lineTo(19.8f, 5.6f)
                lineTo(13.4f, 12f); lineTo(19.8f, 18.4f); lineTo(18.4f, 19.8f); lineTo(12f, 13.4f)
                lineTo(5.6f, 19.8f); lineTo(4.2f, 18.4f); lineTo(10.6f, 12f); lineTo(4.2f, 5.6f)
                close()
            }
        }
    }

    val History: ImageVector by lazy {
        icon("History") {
            path(fill = SolidColor(Color.White)) {
                moveTo(12f, 3.5f)
                arcToRelative(8.5f, 8.5f, 0f, true, true, -8.2f, 10.7f)
                lineTo(5.8f, 13.7f)
                arcToRelative(6.5f, 6.5f, 0f, true, false, 6.2f, -8.2f)
                close()
                moveTo(11.1f, 7.4f); lineTo(12.9f, 7.4f); lineTo(12.9f, 12.4f)
                lineTo(16.8f, 14.6f); lineTo(15.9f, 16.1f); lineTo(11.1f, 13.3f)
                close()
                moveTo(3.4f, 8.2f); lineTo(8.2f, 8.2f); lineTo(3.4f, 13f)
                close()
            }
        }
    }

    val Play: ImageVector by lazy {
        icon("Play") {
            path(fill = SolidColor(Color.White)) {
                moveTo(8f, 5f); lineTo(19f, 12f); lineTo(8f, 19f); close()
            }
        }
    }
}

private fun icon(
    name: String,
    block: androidx.compose.ui.graphics.vector.ImageVector.Builder.() -> Unit,
): ImageVector = ImageVector.Builder(
    name = name,
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply(block).build()

/** A short thick line, drawn as a quad so it works inside a single fill path. */
private fun androidx.compose.ui.graphics.vector.PathBuilder.ray(
    x1: Float,
    y1: Float,
    x2: Float,
    y2: Float,
) {
    val w = 1.0f
    val dx = x2 - x1
    val dy = y2 - y1
    val len = kotlin.math.sqrt(dx * dx + dy * dy)
    if (len == 0f) return
    val nx = -dy / len * w / 2f
    val ny = dx / len * w / 2f
    moveTo(x1 + nx, y1 + ny)
    lineTo(x2 + nx, y2 + ny)
    lineTo(x2 - nx, y2 - ny)
    lineTo(x1 - nx, y1 - ny)
    close()
}
