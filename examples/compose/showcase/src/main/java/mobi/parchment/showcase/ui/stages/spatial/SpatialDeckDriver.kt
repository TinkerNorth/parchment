// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.spatial

import mobi.parchment.compose.lazy.ParchmentCardDeckState
import mobi.parchment.compose.lazy.ParchmentCardSwipeDirection
import mobi.parchment.showcase.domain.stages.SpatialDeckCommand

/** The native gesture host also owns the saved undo ring for the two comparison renderers. */
internal class SpatialDeckDriver(
    val state: ParchmentCardDeckState,
    private val count: Int,
) {
    fun dispatch(command: SpatialDeckCommand): String =
        when (command) {
            SpatialDeckCommand.DISMISS_LEFT -> dismiss(ParchmentCardSwipeDirection.LEFT)
            SpatialDeckCommand.DISMISS_RIGHT -> dismiss(ParchmentCardSwipeDirection.RIGHT)
            SpatialDeckCommand.DISMISS_UP -> dismiss(ParchmentCardSwipeDirection.UP)
            SpatialDeckCommand.DISMISS_DOWN -> dismiss(ParchmentCardSwipeDirection.DOWN)
            SpatialDeckCommand.UNDO -> if (state.undo()) "undo" else "undo:empty"
            SpatialDeckCommand.RESET -> {
                state.reset()
                "reset"
            }
        }

    private fun dismiss(direction: ParchmentCardSwipeDirection): String {
        if (state.topIndex >= count) return "deck:empty"
        state.dismiss(direction)
        return "dismiss:${direction.name.lowercase()}"
    }
}
