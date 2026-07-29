package io.github.itsniklas.transit.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.itsniklas.transit.core.Body
import io.github.itsniklas.transit.core.Defaults
import io.github.itsniklas.transit.core.TravelMode
import io.github.itsniklas.transit.core.format
import io.github.itsniklas.transit.core.formatRoundDistance
import io.github.itsniklas.transit.core.travelTimeS
import io.github.itsniklas.transit.engine.Config
import io.github.itsniklas.transit.engine.RenderSnapshot
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    config: Config,
    snapshot: RenderSnapshot,
    onConfigChange: (Config) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text("Settings", style = MaterialTheme.typography.headlineSmall)

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Body", style = MaterialTheme.typography.titleSmall)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = config.body == Body.SUN,
                        onClick = { onConfigChange(config.copy(body = Body.SUN)) },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                        label = { Text("Sun") },
                    )
                    SegmentedButton(
                        selected = config.body == Body.MOON,
                        onClick = { onConfigChange(config.copy(body = Body.MOON)) },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                        label = { Text("Moon") },
                    )
                }
            }

            ReachSlider(config, onConfigChange)

            SettingSlider(
                title = "Look ahead",
                value = "${(config.windowSec / 60.0).roundToInt()} min",
                explanation = "How far into the future to predict each aircraft.",
                position = (config.windowSec / 60.0).toFloat(),
                range = 2f..15f,
                steps = 12,
            ) { onConfigChange(config.copy(windowSec = it.toDouble() * 60.0)) }

            Spacer(Modifier.padding(top = 4.dp))
            DiagnosticsBlock(snapshot)
        }
    }
}

/**
 * How far you are willing to travel — on a log-ish scale, and honest about the time.
 *
 * The slider steps through [Defaults.REACH_STOPS_M] rather than sweeping a linear range,
 * because the two ends are different decisions: down at a few hundred metres you are picking
 * a street corner, and up at tens of kilometres you are picking a village. A linear 5-to-80
 * km sweep — what this used to be — spends every pixel on the second and offers nothing for
 * the first.
 *
 * The travel estimate is the point of the whole control. It is the difference between
 * "50 km" as a number and "50 km, which is 77 minutes, and the aircraft arrives in 10".
 */
@Composable
private fun ReachSlider(config: Config, onConfigChange: (Config) -> Unit) {
    val stops = Defaults.REACH_STOPS_M
    val index = Defaults.nearestReachIndex(config.reachM)
    val (mode, seconds) = travelTimeS(stops[index])
    val minutes = (seconds / 60.0).roundToInt().coerceAtLeast(1)
    val tooFar = seconds > config.windowSec

    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Reach radius", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.weight(1f))
            Text(
                formatRoundDistance(stops[index]),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Slider(
            value = index.toFloat(),
            onValueChange = { onConfigChange(config.copy(reachM = stops[it.roundToInt()])) },
            valueRange = 0f..(stops.size - 1).toFloat(),
            steps = stops.size - 2,
        )
        Text(
            buildString {
                append("About ").append(minutes).append(" min ")
                append(if (mode == TravelMode.WALK) "on foot" else "by car")
                append(if (tooFar) ", longer than you are looking ahead." else " to the far edge.")
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (tooFar) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

@Composable
private fun SettingSlider(
    title: String,
    value: String,
    explanation: String,
    position: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onChange: (Float) -> Unit,
) {
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.weight(1f))
            Text(
                value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Slider(
            value = position.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            steps = steps,
        )
        Text(
            explanation,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Kept out of the main screen: useful when something looks wrong, noise otherwise. */
@Composable
private fun DiagnosticsBlock(snapshot: RenderSnapshot) {
    val s = snapshot.status
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Diagnostics", style = MaterialTheme.typography.titleSmall)
        DiagnosticRow("Aircraft in range", "${s.acTotal}")
        DiagnosticRow("Worth predicting", "${s.nPass}")
        DiagnosticRow("Within reach", "${s.nReach}")
        DiagnosticRow("Transit candidates", "${s.nActive}")
        DiagnosticRow("Body position", "az ${s.bodyAzDeg.format(1)}° · el ${s.bodyElDeg.format(1)}°")
        DiagnosticRow("Last update", "${s.pollAgeS.format(1)} s ago (${s.fetchMs} ms)")
        if (s.errors > 0) DiagnosticRow("Feed errors", "${s.errors}")
        DiagnosticRow(
            "Your elevation",
            if (s.observerElevFromGps) {
                "${s.observerElevM.format(0)} m (from GPS)"
            } else {
                "${s.observerElevM.format(0)} m (unknown — turn on location)"
            },
        )
    }
}

@Composable
private fun DiagnosticRow(label: String, value: String) {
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
