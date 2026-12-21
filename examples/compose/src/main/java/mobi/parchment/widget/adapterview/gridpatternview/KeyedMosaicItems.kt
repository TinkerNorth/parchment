// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview

import androidx.compose.foundation.lazy.layout.LazyLayoutItemProvider
import mobi.parchment.compose.MosaicSnapshot

internal interface KeyedMosaicItems :
    LazyLayoutItemProvider,
    MosaicSnapshot {
    override fun getKey(index: Int): Long = idAt(index)

    override fun getIndex(key: Any): Int = if (key is Long) positionForStableId(key) else -1
}
