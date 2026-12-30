// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.social

import android.os.Bundle
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.runtime.setValue
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.showcase.domain.stages.ShelfHistory

private const val SHELF_HISTORY_LIMIT = 64
private const val NATIVE_IDS = "native"
private const val FOUNDATION_IDS = "foundation"
private val shelfHistory = ShelfHistory(SHELF_HISTORY_LIMIT)

private class ShelfRows<T : Any> {
    private var order by mutableStateOf(emptyList<Long>())
    private val rows = mutableStateMapOf<Long, T>()

    fun access(
        id: Long,
        create: () -> T,
    ): T {
        val state = rows.getOrPut(id, create)
        val oldest = order.firstOrNull()
        order = shelfHistory.access(order, id)
        if (oldest != null && oldest !in order) rows.remove(oldest)
        return state
    }

    fun forget(id: Long) {
        order = shelfHistory.forget(order, id)
        rows.remove(id)
    }

    fun clear() {
        order = emptyList()
        rows.clear()
    }

    fun save(
        bundle: Bundle,
        key: String,
        saveRow: (Long, T) -> Unit,
    ) {
        bundle.putLongArray(key, order.toLongArray())
        for (id in order) saveRow(id, rows.getValue(id))
    }
}

internal class SocialShelfStates {
    private val native = ShelfRows<ParchmentState>()
    private val foundation = ShelfRows<LazyListState>()

    fun nativeRow(
        id: Long,
        create: () -> ParchmentState = { ParchmentState() },
    ): ParchmentState = native.access(id, create)

    fun foundationRow(
        id: Long,
        create: () -> LazyListState = { LazyListState() },
    ): LazyListState = foundation.access(id, create)

    fun forget(id: Long) {
        native.forget(id)
        foundation.forget(id)
    }

    fun clear() {
        native.clear()
        foundation.clear()
    }

    fun save(scope: SaverScope): Bundle =
        Bundle().apply {
            native.save(this, NATIVE_IDS) { id, state ->
                putBundle("native_$id", with(ParchmentState.Saver) { scope.save(state) })
            }
            foundation.save(this, FOUNDATION_IDS) { id, state ->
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
