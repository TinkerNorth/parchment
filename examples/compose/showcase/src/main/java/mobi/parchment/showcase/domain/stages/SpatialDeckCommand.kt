// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.domain.stages

import mobi.parchment.showcase.domain.SpatialGalleryMode

internal enum class SpatialDeckCommand {
    DISMISS_LEFT,
    DISMISS_RIGHT,
    DISMISS_UP,
    DISMISS_DOWN,
    UNDO,
    RESET,
}

internal fun deckDismissal(
    currentId: Long?,
    dismissedId: Long,
    direction: String,
): SpatialDeckCommand? =
    if (currentId == dismissedId) {
        SpatialDeckCommand.entries.firstOrNull { it.name == "DISMISS_$direction" }
    } else {
        null
    }

internal fun adjacentSpatialMode(
    current: SpatialGalleryMode,
    forward: Boolean,
): SpatialGalleryMode {
    val modes = SpatialGalleryMode.entries
    val delta = if (forward) 1 else -1
    return modes[(current.ordinal + delta).mod(modes.size)]
}

internal fun spatialPagerTarget(
    current: Int,
    count: Int,
    right: Boolean,
    rtl: Boolean,
): Int? {
    val delta = if (right != rtl) 1 else -1
    return (current + delta).takeIf { it in 0 until count }
}
