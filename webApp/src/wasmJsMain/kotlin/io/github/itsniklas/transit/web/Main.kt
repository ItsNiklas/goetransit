package io.github.itsniklas.transit.web

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import io.github.itsniklas.transit.engine.Config
import io.github.itsniklas.transit.engine.RenderSnapshot
import io.github.itsniklas.transit.ui.LiveScreen
import io.github.itsniklas.transit.ui.LiveScreenActions
import io.github.itsniklas.transit.ui.TransitTheme

/**
 * Web shell. The shared UI and engine already compile here; what is missing is the map
 * and the traffic feed (plan phase P7).
 *
 * The map will be a DOM element hosted through `HtmlElementView`, which places it *over*
 * the Compose canvas and intercepts pointer events inside its rect — so on web the map
 * has to be a docked pane rather than a full-bleed background with sheets over it.
 */
@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    ComposeViewport {
        TransitTheme {
            var config by remember { mutableStateOf(Config()) }
            LiveScreen(
                snapshot = RenderSnapshot(),
                config = config,
                following = false,
                nowMs = 0.0,
                actions = LiveScreenActions(
                    onConfigChange = { config = it },
                    onLock = {},
                    onUnlock = {},
                    onToggleFollow = {},
                    onShowLog = {},
                ),
                mapHost = { modifier ->
                    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            "Map pending — see plan phase P7",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
            )
        }
    }
}
