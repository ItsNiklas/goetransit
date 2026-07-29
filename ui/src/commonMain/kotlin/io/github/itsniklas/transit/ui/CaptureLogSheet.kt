package io.github.itsniklas.transit.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.itsniklas.transit.core.format
import io.github.itsniklas.transit.engine.CaptureEntry

/**
 * What you locked onto, and when.
 *
 * This exists for after the fact: you come home with frames of a silhouette crossing the sun
 * and no way to tell from the photo which aircraft it was. The registration is the piece that
 * makes the shot identifiable, and it is exactly what the picture cannot tell you.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CaptureLogSheet(
    entries: List<CaptureEntry>,
    nowMs: Double,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Locked on", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.weight(1f))
                if (entries.isNotEmpty()) {
                    TextButton(onClick = onClear) { Text("Clear") }
                }
            }

            if (entries.isEmpty()) {
                Text(
                    "Nothing yet. Lock onto an aircraft and it will be remembered here, so you " +
                        "can identify the photo afterwards.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(24.dp),
                )
            } else {
                LazyColumn(Modifier.padding(bottom = 16.dp)) {
                    items(entries, key = { "${it.hex}${it.lockedAtMs}" }) { entry ->
                        CaptureRow(entry, nowMs)
                        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun CaptureRow(entry: CaptureEntry, nowMs: Double) {
    ListItem(
        headlineContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    // The registration is the useful part, so it leads.
                    entry.registration ?: entry.callsign,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    relativeTime(nowMs - entry.lockedAtMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    entry.modelName ?: entry.typeCode ?: "Unknown aircraft",
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (entry.likelyCapture) {
                    // The one thing this list is for: go and look at these frames first.
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        shape = RoundedCornerShape(6.dp),
                    ) {
                        Text(
                            "likely capture",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                }
                Text(
                    buildString {
                        append(entry.callsign)
                        append(" · ").append(entry.flightLevel)
                        append(" · ")
                        val best = entry.bestMissR
                        when {
                            entry.crossedDisc -> append("crossed the disc")
                            best != null -> append("closest ").append(best.format(1))
                                .append(" radii")
                            else -> append("no transit from there")
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (entry.crossedDisc) {
                        MaterialTheme.colorScheme.tertiary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        },
    )
}

/** Coarse ages only: nobody needs "3 minutes and 12 seconds ago" for this. */
private fun relativeTime(ageMs: Double): String {
    val minutes = ageMs / 60_000.0
    return when {
        !minutes.isFinite() -> ""
        minutes < 1 -> "just now"
        minutes < 60 -> "${minutes.format(0)} min ago"
        minutes < 60 * 24 -> "${(minutes / 60).format(0)} h ago"
        else -> "${(minutes / 1440).format(0)} d ago"
    }
}
