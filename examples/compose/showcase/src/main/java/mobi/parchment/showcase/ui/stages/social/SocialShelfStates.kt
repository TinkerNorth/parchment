// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.social

import android.os.Bundle
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.runtime.setValue
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.showcase.domain.stages.ShelfHistory

private const val SHELF_HISTORY_LIMIT = 64
private const val NATIVE_IDS = "native"
private const val FOUNDATION_IDS = "foundation"

internal class SocialShelfStates {
    private var native by mutableStateOf(ShelfHistory<ParchmentState>(SHELF_HISTORY_LIMIT))
    private var foundation by mutableStateOf(ShelfHistory<LazyListState>(SHELF_HISTORY_LIMIT))

    fun nativeRow(
        id: Long,
        create: () -> ParchmentState = { ParchmentState() },
    ): ParchmentState {
        native = native.access(id, create)
        return native.latest
    }

    fun foundationRow(
        id: Long,
        create: () -> LazyListState = { LazyListState() },
    ): LazyListState {
        foundation = foundation.access(id, create)
        return foundation.latest
    }

    fun forget(id: Long) {
        native = native.forget(id)
        foundation = foundation.forget(id)
    }

    fun clear() {
        native = ShelfHistory(SHELF_HISTORY_LIMIT)
        foundation = ShelfHistory(SHELF_HISTORY_LIMIT)
    }

    fun save(scope: SaverScope): Bundle =
        Bundle().apply {
            putLongArray(NATIVE_IDS, native.entries.map { it.id }.toLongArray())
            for ((id, state) in native.entries) {
                putBundle("native_$id", with(ParchmentState.Saver) { scope.save(state) })
            }
            putLongArray(FOUNDATION_IDS, foundation.entries.map { it.id }.toLongArray())
            for ((id, state) in foundation.entries) {
                val position = intArrayOf(state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset)
                putIntArray("foundation_$id", position)
            }
        }

    fun restore(bundle: Bundle) {
        clear()
        for (id in bundle.getLongArray(NATIVE_IDS) ?: longArrayOf()) {
            val state = bundle.getBundle("native_$id")?.let(ParchmentState.Saver::restore) ?: continue
            nativeRow(id) { state }
        }
        for (id in bundle.getLongArray(FOUNDATION_IDS) ?: longArrayOf()) {
            val saved = bundle.getIntArray("foundation_$id") ?: continue
            if (saved.size == 2) {
                foundationRow(id) { LazyListState(saved[0].coerceAtLeast(0), saved[1].coerceAtLeast(0)) }
            }
        }
    }
}
