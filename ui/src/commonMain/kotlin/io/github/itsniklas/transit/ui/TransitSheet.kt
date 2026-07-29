package io.github.itsniklas.transit.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.itsniklas.transit.core.MISS_ANGLE_MEANINGFUL_DEG
import io.github.itsniklas.transit.core.format
import io.github.itsniklas.transit.core.formatEta
import io.github.itsniklas.transit.engine.RenderSnapshot
import io.github.itsniklas.transit.engine.TransitCandidate

/**
 * The list of aircraft that could cross the body, best first. Peeks with the top
 * candidate; drag up for the rest.
 */
@Composable
fun TransitSheet(
    snapshot: RenderSnapshot,
    nowMs: Double,
    onLock: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth().navigationBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (snapshot.rows.isEmpty()) "No transits" else "Upcoming transits",
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.weight(1f))
            if (snapshot.rows.isNotEmpty()) {
                Text(
                    "${snapshot.rows.size}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (snapshot.rows.isEmpty()) {
            EmptyState(snapshot)
        } else {
            LazyColumn(Modifier.heightIn(max = 560.dp)) {
                items(snapshot.rows, key = { it.hex }) { row ->
                    CandidateRow(row, nowMs, row.hex == snapshot.lockedHex, onLock)
                    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun EmptyState(snapshot: RenderSnapshot) {
    val reason = when {
        snapshot.status.bodyElDeg <= 0.0 ->
            "The body is below the horizon, so nothing can cross it. Try the other one."
        snapshot.status.acTotal == 0 -> "No aircraft in range yet."
        snapshot.status.nPass == 0 ->
            "${snapshot.status.acTotal} aircraft nearby, but none high or fast enough to be " +
                "worth predicting."
        else ->
            "${snapshot.status.nPass} aircraft tracked, none passing within your reach radius. " +
                "Please wait."
    }
    Text(
        reason,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
    )
}

@Composable
private fun CandidateRow(
    row: TransitCandidate,
    nowMs: Double,
    locked: Boolean,
    onLock: (String) -> Unit,
) {
    // Derived from an absolute instant, so it counts down every tick rather than
    // jumping when the traffic feed replies.
    val secondsToTransit = (row.transitAtEpochMs - nowMs) / 1000.0

    ListItem(
        modifier = Modifier.fillMaxWidth().clickable { onLock(row.hex) },
        colors = ListItemDefaults.colors(
            containerColor = when {
                locked -> MaterialTheme.colorScheme.primaryContainer
                row.isBest -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                else -> Color.Transparent
            },
        ),
        leadingContent = {
            Box(
                Modifier.size(12.dp).clip(CircleShape).background(Color(row.colorArgb)),
            )
        },
        headlineContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    row.callsign,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    row.flightLevel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    row.modelName,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (row.onDisc) {
                    Text(
                        "Crosses the disc for ${(row.durationS ?: 0.0).format(1)} s",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.tertiary,
                        fontWeight = FontWeight.Medium,
                    )
                } else {
                    Text(
                        missLabel(row.missDeg),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    "Walk ${row.offLineKm.format(2)} km · ${row.slantKm.format(0)} km away · " +
                        turnLabel(row.turnRateDps),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        trailingContent = {
            Text(
                formatEta(secondsToTransit),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (row.onDisc) {
                    MaterialTheme.colorScheme.secondary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        },
    )
}

/**
 * How far off the disc it will pass.
 *
 * The angle is a linearised offset, so it stops meaning anything once you are further from the
 * line than the aircraft is overhead — a plain "254 degrees" is arithmetic, not geometry. Past
 * that the useful statement is that it is nowhere near, and the walk distance beside it is the
 * number to act on.
 */
private fun missLabel(deg: Double): String =
    if (deg > MISS_ANGLE_MEANINGFUL_DEG) "Nowhere near the disc" else "Misses by ${deg.format(2)}°"

/**
 * A turn worth knowing about. Below the threshold the aircraft is predicted as flying
 * straight, so saying "0.3°/s right" would imply a precision the prediction does not use.
 */
private fun turnLabel(dps: Double): String = when {
    !dps.isFinite() -> "straight"
    dps >= 1.0 -> "turning right ${dps.format(1)}°/s"
    dps <= -1.0 -> "turning left ${(-dps).format(1)}°/s"
    else -> "straight"
}
