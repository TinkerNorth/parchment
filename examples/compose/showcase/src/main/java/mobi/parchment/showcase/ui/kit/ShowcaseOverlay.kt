// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.kit

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

internal enum class ShowcaseOverlay {
    CONTROLS,
    DETAIL,
}

private class OverlaySlot {
    var content by mutableStateOf<(@Composable BoxScope.() -> Unit)?>(null)
}

private val LocalOverlays =
    staticCompositionLocalOf<Map<ShowcaseOverlay, OverlaySlot>> {
        error("A stage must be hosted by ShowcaseOverlayHost")
    }

/** Each screen owns its slots. A detail covers the drawer, which covers both panes and the TV hints. */
@Composable
internal fun ShowcaseOverlayHost(content: @Composable () -> Unit) {
    val slots = remember { ShowcaseOverlay.entries.associateWith { OverlaySlot() } }
    val controls = slots.getValue(ShowcaseOverlay.CONTROLS).content
    val detail = slots.getValue(ShowcaseOverlay.DETAIL).content
    CompositionLocalProvider(LocalOverlays provides slots) {
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().tvFocusBlocked(controls != null || detail != null)) { content() }
            if (controls != null) {
                // The drawer must release its focus trap before detail requests focus.
                val layer = Modifier.fillMaxSize()
                Box(if (detail == null) layer.tvFocusTrapGroup() else layer.tvFocusBlocked(true), content = controls)
            }
            if (detail != null) {
                Box(Modifier.fillMaxSize().tvFocusTrapGroup(), content = detail)
            }
        }
    }
}

/** Keep stage state in its original composition while rendering the modal at the root. */
@Composable
internal fun ShowcaseStageOverlay(
    layer: ShowcaseOverlay,
    visible: Boolean,
    modifier: Modifier = Modifier,
    background: @Composable BoxScope.() -> Unit,
    overlay: @Composable BoxScope.() -> Unit,
) {
    Box(modifier.fillMaxSize(), content = background)
    if (visible) {
        val slot = LocalOverlays.current.getValue(layer)
        val current by rememberUpdatedState(overlay)
        DisposableEffect(slot) {
            val renderer: @Composable BoxScope.() -> Unit = { current() }
            slot.content = renderer
            onDispose {
                if (slot.content === renderer) slot.content = null
            }
        }
    }
}
