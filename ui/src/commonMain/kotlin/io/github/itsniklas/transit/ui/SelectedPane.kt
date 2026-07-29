package io.github.itsniklas.transit.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.itsniklas.transit.core.Body
import io.github.itsniklas.transit.core.DISC_ARROWS
import io.github.itsniklas.transit.core.MISS_ANGLE_MEANINGFUL_DEG
import io.github.itsniklas.transit.core.apparentSize
import io.github.itsniklas.transit.core.format
import io.github.itsniklas.transit.core.formatEta
import io.github.itsniklas.transit.engine.SelectedAircraft

/**
 * Everything about the aircraft you have locked onto: the disc preview on the left, the
 * numbers on the right, and the raw feed data below.
 *
 * Any aircraft on the map can be locked, and most of them will never cross the sun from
 * where you are standing. That is not an error state and it is not empty — the flown path
 * and the feed data are still on screen, and the pane says plainly why there is no
 * countdown instead of showing a row of dashes.
 */
@Composable
fun SelectedPane(
    selected: SelectedAircraft,
    body: Body,
    nowMs: Double,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val secondsToTransit = selected.transitAtEpochMs?.let { (it - nowMs) / 1000.0 }

    Column(
        modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState()),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(Color(selected.colorArgb)),
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(selected.callsign, style = MaterialTheme.typography.titleLarge)
                Text(
                    selected.modelName,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    buildString {
                        selected.registration?.let { append(it).append(" · ") }
                        append(selected.flightLevel)
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onClose) {
                Icon(
                    AppIcons.Close,
                    contentDescription = "Stop following this aircraft",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.size(8.dp))

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.width(150.dp).aspectRatio(1f),
            ) {
                val disc = selected.disc
                when {
                    disc == null -> DiscPlaceholder(
                        if (selected.missR == null) "no crossing" else "too low",
                    )
                    disc.inView -> DiscPreview(
                        disc = disc,
                        body = body,
                        cat = selected.cat,
                        aircraftArgb = selected.colorArgb,
                        // fillMaxSize, not fillMaxWidth: a Canvas is a Spacer with a draw
                        // behind it, so leaving the height unconstrained collapses it to the
                        // incoming minimum and the drawing has nowhere to go.
                        modifier = Modifier.fillMaxSize().padding(6.dp),
                    )
                    else -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                DISC_ARROWS[disc.arrowIndex],
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                "off frame",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val missDeg = selected.missDeg
                if (missDeg == null) {
                    Text(
                        "No transit from here",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        "Its path never lines up with the ${bodyWord(body)} within your reach " +
                            "radius. Following it anyway — the flown path is on the map.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    if (selected.onDisc) {
                        Text(
                            "Crosses the disc",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.tertiary,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "for ${(selected.durationS ?: 0.0).format(2)} s",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    } else if (missDeg > MISS_ANGLE_MEANINGFUL_DEG) {
                        // See MISS_ANGLE_MEANINGFUL_DEG: the linearised angle has diverged, so
                        // the walk distance below is the only number worth reading here.
                        Text(
                            "Nowhere near the disc",
                            style = MaterialTheme.typography.titleMedium,
                        )
                    } else {
                        Text(
                            "Misses by ${missDeg.format(2)}°",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            "${(selected.missR ?: 0.0).format(1)} disc radii",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        formatEta(secondsToTransit),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    selected.offLineKm?.let {
                        Text(
                            "Walk ${it.format(2)} km to the line",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.size(16.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
        Spacer(Modifier.size(12.dp))

        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            DetailRow("Ground speed", "${selected.gsKt.format(0)} kt")
            DetailRow(
                "Altitude",
                "${selected.altitudeFt.format(0)} ft · ${verticalLabel(selected.verticalFpm)}",
            )
            DetailRow("Track", "${selected.trackDeg.mod(360.0).format(0)}°")
            selected.typeCode?.let { DetailRow("Type code", it) }
            DetailRow(
                "Turn rate",
                "${selected.rawTurnRateDps.format(2)}°/s reported → " +
                    "${selected.usedTurnRateDps.format(2)}°/s used",
            )
            DetailRow("Path", selected.smoothingMode)
            selected.straightness?.let {
                DetailRow("Straightness", it.format(4))
            }
            DetailRow("Position fixes", "${selected.positionFixes}")
            DetailRow("Feed age", "${selected.dataAgeS.format(1)} s")
            selected.slantKm?.let { DetailRow("Slant range", "${it.format(1)} km") }
            DetailRow("Aircraft length", "${selected.lengthM.format(0)} m")
            // The size the preview draws it at, as a number rather than a judgement.
            selected.slantKm?.let { slant ->
                val size = apparentSize(selected.lengthM, slant * 1000.0, selected.bodyRadiusRad)
                DetailRow(
                    "Apparent size",
                    "${size.format(2)}× the ${bodyWord(body)}'s width",
                )
            }
            DetailRow(
                "Prediction",
                "${selected.ribbonPoints} points every ${selected.sampleStepS.format(0)} s",
            )
            DetailRow(
                "Uncertainty",
                "±${selected.sigmaNowM.format(0)} m now → " +
                    "±${selected.sigmaEndM.format(0)} m at +${selected.lookAheadMin.format(0)} min",
            )
        }
    }
}

@Composable
private fun DiscPlaceholder(text: String) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

private fun bodyWord(body: Body): String = if (body == Body.SUN) "sun" else "moon"

private fun verticalLabel(fpm: Double): String = when {
    !fpm.isFinite() -> "—"
    fpm > 100 -> "climbing ${fpm.format(0)} fpm"
    fpm < -100 -> "descending ${(-fpm).format(0)} fpm"
    else -> "level"
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodySmall)
    }
}
