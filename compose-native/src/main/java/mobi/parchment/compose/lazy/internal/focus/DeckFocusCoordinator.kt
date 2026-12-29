// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.focus

import androidx.compose.ui.focus.FocusRequester

/** The composable snapshots ownership before the outgoing card's focus target detaches. */
internal class DeckFocusCoordinator {
    @JvmField val container = FocusRequester()

    @JvmField val card = FocusRequester()

    @JvmField var hasFocus = false
    private var topKey: Long? = null

    fun commit(
        nextKey: Long?,
        ownedFocus: Boolean,
    ) {
        val changed = topKey != nextKey
        topKey = nextKey
        if (changed && ownedFocus) {
            if (nextKey == null || !card.requestFocus()) {
                hasFocus = container.requestFocus()
            }
        }
    }
}
