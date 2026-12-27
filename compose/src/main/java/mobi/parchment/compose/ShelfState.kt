// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.runtime.saveable.rememberSaveable
import mobi.parchment.widget.adapterview.ShelfStateStore

/**
 * Remembers and saves a [ShelfStateStore] across configuration changes and process recreation.
 *
 * @return saved [ShelfStateStore] instance scoped to the current composition
 */
@Composable
public fun rememberShelfStateStore(): ShelfStateStore = rememberSaveable(saver = ShelfSaver, init = ::ShelfStateStore)

private object ShelfSaver : Saver<ShelfStateStore, Bundle> {
    override fun SaverScope.save(value: ShelfStateStore): Bundle = value.saveState()

    override fun restore(value: Bundle): ShelfStateStore {
        val store = ShelfStateStore()
        store.restoreState(value)
        return store
    }
}
