// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.kit

import androidx.compose.runtime.Immutable
import mobi.parchment.compose.lazy.ParchmentSnapshot
import mobi.parchment.showcase.data.SHOWCASE_MILLION_ROWS

@Immutable
internal class MillionArchiveSnapshot(
    override val itemCount: Int = SHOWCASE_MILLION_ROWS,
    private val keyBase: Long,
) : ParchmentSnapshot {
    override fun idAt(position: Int): Long {
        require(position in 0 until itemCount) { "Position $position out of bounds for $itemCount." }
        return keyBase + position.toLong()
    }

    override fun positionForStableId(stableId: Long): Int {
        val delta = stableId - keyBase
        return if (delta in 0L until itemCount.toLong()) delta.toInt() else -1
    }
}
