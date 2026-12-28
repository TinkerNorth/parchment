// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.runtime.saveable.rememberSaveable
import mobi.parchment.widget.adapterview.ShelfStateStore

private val defaultSaver: ShelfSaver = ShelfSaver(ShelfStateStore.DEFAULT_MAX_SAVED_ENTRIES)

/**
 * Remembers and saves a [ShelfStateStore] across configuration changes and process recreation
 * using [ShelfStateStore.DEFAULT_MAX_SAVED_ENTRIES].
 *
 * @return saved [ShelfStateStore] instance scoped to the current composition
 */
@Composable
public fun rememberShelfStateStore(): ShelfStateStore = rememberSaveable(saver = defaultSaver, init = ::ShelfStateStore)

/**
 * Remembers and saves a [ShelfStateStore] bounded to at most [maxSavedEntries] LRU entries across
 * configuration changes and process recreation.
 *
 * @param maxSavedEntries positive maximum number of saved shelf states retained in LRU order
 * @return saved [ShelfStateStore] instance scoped to the current composition
 */
@Composable
public fun rememberShelfStateStore(maxSavedEntries: Int): ShelfStateStore {
    require(maxSavedEntries >= 1) { "maxSavedEntries must be >= 1, got $maxSavedEntries" }
    val saver =
        remember(maxSavedEntries) {
            if (maxSavedEntries == ShelfStateStore.DEFAULT_MAX_SAVED_ENTRIES) {
                defaultSaver
            } else {
                ShelfSaver(maxSavedEntries)
            }
        }
    return rememberSaveable(maxSavedEntries, saver = saver) {
        ShelfStateStore(maxSavedEntries)
    }
}

private class ShelfSaver(
    private val maxSavedEntries: Int,
) : Saver<ShelfStateStore, Bundle> {
    override fun SaverScope.save(value: ShelfStateStore): Bundle = value.saveState()

    override fun restore(value: Bundle): ShelfStateStore {
        val store = ShelfStateStore(maxSavedEntries)
        store.restoreState(value)
        return store
    }
}
