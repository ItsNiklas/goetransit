package io.github.itsniklas.transit.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.material3.rememberStandardBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import io.github.itsniklas.transit.core.Body
import io.github.itsniklas.transit.core.format
import io.github.itsniklas.transit.engine.Config
import io.github.itsniklas.transit.engine.RenderSnapshot

class LiveScreenActions(
    val onConfigChange: (Config) -> Unit,
    /** Commit to an aircraft. Sticky — only [onUnlock] releases it. */
    val onLock: (String) -> Unit,
    val onUnlock: () -> Unit,
    val onToggleFollow: () -> Unit,
    val onShowLog: () -> Unit,
)

/**
 * Map with a bottom sheet over it.
 *
 * The sheet lists the upcoming transits, or — once you lock onto an aircraft — everything
 * known about that one, including where it will cross the disc.
 *
 * @param nowMs current wall clock, refreshed about twice a second, so countdowns tick
 *   smoothly instead of stepping whenever the traffic feed happens to reply.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveScreen(
    snapshot: RenderSnapshot,
    config: Config,
    following: Boolean,
    nowMs: Double,
    actions: LiveScreenActions,
    mapHost: @Composable (Modifier) -> Unit,
) {
    // Hideable on purpose: dragging the sheet off the bottom gets it out of the way when what
    // you need is the map. There is a button to bring it back, because once it is gone there
    // is nothing left to grab.
    val sheetState = rememberStandardBottomSheetState(
        initialValue = SheetValue.PartiallyExpanded,
        skipHiddenState = false,
    )
    val scaffoldState = rememberBottomSheetScaffoldState(bottomSheetState = sheetState)
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var settingsOpen by remember { mutableStateOf(false) }
    val sheetHidden = sheetState.currentValue == SheetValue.Hidden

    LaunchedEffect(snapshot.status.lastError) {
        snapshot.status.lastError?.let { snackbarHostState.showSnackbar("Traffic feed: $it") }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val selected = snapshot.selected
        // Locked onto an aircraft: give its details a real share of the screen.
        val peek = if (selected != null) maxHeight * 0.42f else 208.dp

        BottomSheetScaffold(
            scaffoldState = scaffoldState,
            sheetPeekHeight = peek,
            sheetContent = {
                if (selected != null) {
                    SelectedPane(
                        selected = selected,
                        body = config.body,
                        nowMs = nowMs,
                        onClose = actions.onUnlock,
                    )
                } else {
                    TransitSheet(
                        snapshot = snapshot,
                        nowMs = nowMs,
                        onLock = actions.onLock,
                    )
                }
            },
            topBar = {
                TopAppBar(
                    title = { AppBarTitle(snapshot, config) },
                    actions = {
                        IconButton(
                            onClick = {
                                val next = if (config.body == Body.SUN) Body.MOON else Body.SUN
                                actions.onConfigChange(config.copy(body = next))
                            },
                        ) {
                            Icon(
                                imageVector = if (config.body == Body.SUN) AppIcons.Sun else AppIcons.Moon,
                                contentDescription = if (config.body == Body.SUN) {
                                    "Tracking the sun; switch to the moon"
                                } else {
                                    "Tracking the moon; switch to the sun"
                                },
                                tint = MaterialTheme.colorScheme.secondary,
                            )
                        }
                        IconButton(onClick = actions.onShowLog) {
                            Icon(
                                imageVector = AppIcons.History,
                                contentDescription = "Aircraft you locked onto",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = { settingsOpen = true }) {
                            Icon(
                                imageVector = AppIcons.Tune,
                                contentDescription = "Settings",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                    ),
                )
            },
            snackbarHost = { SnackbarHost(snackbarHostState) },
            sheetContainerColor = MaterialTheme.colorScheme.surface,
        ) {
            Box(Modifier.fillMaxSize()) {
                mapHost(Modifier.fillMaxSize())

                if (snapshot.needsPosition) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(16.dp),
                    ) {
                        Text(
                            "Where are you? Tap the location button, or long-press the map.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        )
                    }
                }

                if (sheetHidden) {
                    ExtendedFloatingActionButton(
                        onClick = { scope.launch { sheetState.partialExpand() } },
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = 16.dp, bottom = 16.dp),
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ) {
                        Text(sheetSummary(snapshot), style = MaterialTheme.typography.labelLarge)
                    }
                }

                FloatingActionButton(
                    onClick = actions.onToggleFollow,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 16.dp)
                        .padding(bottom = if (sheetHidden) 16.dp else peek + 16.dp),
                    containerColor = if (following) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surface
                    },
                    contentColor = if (following) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    elevation = FloatingActionButtonDefaults.elevation(6.dp),
                ) {
                    Icon(
                        AppIcons.MyLocation,
                        contentDescription = if (following) {
                            "Stop following your position"
                        } else {
                            "Follow your position"
                        },
                    )
                }
            }
        }
    }

    if (settingsOpen) {
        SettingsSheet(
            config = config,
            snapshot = snapshot,
            onConfigChange = actions.onConfigChange,
            onDismiss = { settingsOpen = false },
        )
    }
}

/** What the sheet holds, for the button that brings it back. */
private fun sheetSummary(snapshot: RenderSnapshot): String {
    snapshot.selected?.let { return it.callsign }
    return when (val n = snapshot.rows.size) {
        0 -> "No transits"
        1 -> "1 transit"
        else -> "$n transits"
    }
}

@Composable
private fun AppBarTitle(snapshot: RenderSnapshot, config: Config) {
    val body = if (config.body == Body.SUN) "Sun" else "Moon"
    val el = snapshot.status.bodyElDeg
    val detail = if (el <= 0.0) {
        "below the horizon"
    } else {
        "${el.format(0)}° up · ${snapshot.status.acTotal} aircraft"
    }
    Column {
        Text("Transit", style = MaterialTheme.typography.titleLarge)
        Text(
            "$body · $detail",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
