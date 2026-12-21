// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.os.Bundle
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.SaverScope
import mobi.parchment.widget.adapterview.StableIdLookup

/** One complete data snapshot. The lookup and the forward IDs must describe the same order. */
internal interface MosaicSnapshot : StableIdLookup {
    val itemCount: Int

    fun idAt(position: Int): Long
}

internal data class MosaicAnchor(
    val itemId: Long,
    val position: Int,
    val edgeFromPadding: Int,
) {
    init {
        require(position >= 0) { "An anchor needs a valid position" }
    }

    /** Returns null while loading and -1 when the completed snapshot is empty. */
    fun positionIn(items: MosaicSnapshot?): Int? {
        if (items == null) return null
        val count = items.itemCount
        require(count >= 0) { "Negative snapshot size" }
        val found = items.positionForStableId(itemId)
        return if (found == -1) {
            minOf(position, count - 1)
        } else {
            require(found in 0 until count) { "Stable ID lookup returned an invalid position" }
            require(items.idAt(found) == itemId) { "Stable ID lookup and snapshot disagree" }
            found
        }
    }

    companion object : Saver<MosaicAnchor, Bundle> {
        private const val ID = "id"
        private const val POSITION = "position"
        private const val EDGE = "edge"

        override fun SaverScope.save(value: MosaicAnchor): Bundle {
            val state = Bundle()
            state.putLong(ID, value.itemId)
            state.putInt(POSITION, value.position)
            state.putInt(EDGE, value.edgeFromPadding)
            return state
        }

        override fun restore(value: Bundle): MosaicAnchor {
            val id = value.getLong(ID)
            val position = value.getInt(POSITION)
            val edge = value.getInt(EDGE)
            return MosaicAnchor(id, position, edge)
        }
    }
}
