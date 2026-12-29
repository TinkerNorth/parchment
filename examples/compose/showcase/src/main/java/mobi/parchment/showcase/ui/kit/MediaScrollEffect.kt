// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.kit

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import mobi.parchment.showcase.domain.stages.MediaToolbarAction

@Composable
internal fun MediaScrollEffect(
    session: MediaSession,
    isScrolling: () -> Boolean,
) {
    val scrolling by rememberUpdatedState(isScrolling)
    LaunchedEffect(session) {
        var wasScrolling = false
        snapshotFlow { scrolling() }.collect { inProgress ->
            if (inProgress) session.scrollStarted()
            if (wasScrolling && !inProgress) session.apply(MediaToolbarAction.FLUSH_SEEK)
            wasScrolling = inProgress
        }
    }
}
