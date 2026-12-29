// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.data

import android.os.Bundle
import mobi.parchment.showcase.domain.CustomStudioConfig
import mobi.parchment.showcase.domain.CustomStudioLayout
import mobi.parchment.showcase.domain.CustomStudioOrientation
import mobi.parchment.showcase.domain.CustomStudioSnap
import mobi.parchment.showcase.domain.stages.MediaBrowserState
import mobi.parchment.showcase.domain.stages.MediaPages
import mobi.parchment.showcase.domain.stages.MediaSeekState
import mobi.parchment.showcase.domain.stages.initialStudioConfig

internal fun MediaBrowserState.toBundle(): Bundle =
    Bundle().apply {
        putIntArray("media_pages", pages.indices.toIntArray())
        putBoolean("media_offline", offlineCache)
        putLong("media_selected_id", selectedClipId)
        putBoolean("media_explicit", explicitSelection)
        putBoolean("media_paused", playbackPaused)
        putInt("media_prefetch", prefetchEvents)
        putLong("media_seen", seenMask)
        putInt("media_seek_version", seekVersion)
        putInt("gen", seek.sourceGeneration)
        putInt("app", seek.appliedCount)
        putInt("drop", seek.droppedCount)
        putLong("applied_ms", seek.appliedPositionMs)
        seek.pendingPositionMs?.let { putLong("pending_ms", it) }
    }

internal fun restoreMediaState(
    state: Bundle,
    firstClipId: Long,
): MediaBrowserState =
    MediaBrowserState(
        firstClipId = firstClipId,
        pages = MediaPages.restore(state.getIntArray("media_pages")),
        offlineCache = state.getBoolean("media_offline"),
        selectedClipId = state.getLong("media_selected_id", firstClipId),
        explicitSelection = state.getBoolean("media_explicit"),
        playbackPaused = state.getBoolean("media_paused"),
        prefetchEvents = state.getInt("media_prefetch").coerceAtLeast(0),
        seenMask = state.getLong("media_seen"),
        seekVersion = state.getInt("media_seek_version").coerceAtLeast(0),
        seek =
            MediaSeekState(
                sourceGeneration = state.getInt("gen", 1).coerceAtLeast(1),
                appliedCount = state.getInt("app").coerceAtLeast(0),
                droppedCount = state.getInt("drop").coerceAtLeast(0),
                appliedPositionMs = state.getLong("applied_ms").coerceAtLeast(0L),
                pendingPositionMs = state.getLong("pending_ms", -1L).takeIf { it >= 0L },
            ),
    )

internal fun CustomStudioConfig.toBundle(): Bundle =
    Bundle().apply {
        putString("layout", layout.code)
        putString("axis", orientation.code)
        putString("snap", snap.code)
        putInt("columns", columns)
        putInt("spacing", spacingDp)
        putBoolean("circular", circular)
        putBoolean("reverse", reverseLayout)
        putBoolean("dividers", showDividers)
        putBoolean("reduced", reducedMotion)
    }

internal fun restoreStudioConfig(state: Bundle): CustomStudioConfig {
    val defaults = initialStudioConfig()
    return defaults.copy(
        layout = CustomStudioLayout.entries.firstOrNull { it.code == state.getString("layout") } ?: defaults.layout,
        orientation =
            CustomStudioOrientation.entries.firstOrNull { it.code == state.getString("axis") } ?: defaults.orientation,
        snap = CustomStudioSnap.entries.firstOrNull { it.code == state.getString("snap") } ?: defaults.snap,
        columns = state.getInt("columns", defaults.columns).coerceAtLeast(1),
        spacingDp = state.getInt("spacing", defaults.spacingDp).coerceAtLeast(0),
        circular = state.getBoolean("circular"),
        reverseLayout = state.getBoolean("reverse"),
        showDividers = state.getBoolean("dividers"),
        reducedMotion = state.getBoolean("reduced"),
    )
}
