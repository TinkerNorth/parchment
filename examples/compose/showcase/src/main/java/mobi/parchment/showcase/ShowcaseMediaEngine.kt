// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import android.view.ViewGroup
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider

@Immutable
internal class MillionRowExtentProvider(
    private val rowHeightPx: Int,
) : ItemExtentProvider {
    override fun getItemExtent(
        position: Int,
        viewport: ViewGroup?,
        vertical: Boolean,
    ): Int = rowHeightPx

    override fun getItemExtentPrefix(
        exclusiveEnd: Int,
        viewport: ViewGroup?,
        vertical: Boolean,
    ): Long = exclusiveEnd.toLong() * rowHeightPx.toLong()
}

@Stable
internal class ShowcaseSeekCoalescer {
    var sourceGeneration: Int = 1
        private set

    var requestCount: Int = 0
        private set

    var appliedCount: Int = 0
        private set

    var droppedCount: Int = 0
        private set

    var pendingPositionMs: Long? = null
        private set

    var appliedPositionMs: Long = 0L
        private set

    fun requestSeek(positionMs: Long) {
        if (pendingPositionMs != null) {
            droppedCount++
        }
        requestCount++
        pendingPositionMs = positionMs.coerceAtLeast(0L)
    }

    fun flushAtRest(generation: Int = sourceGeneration): Boolean {
        val target = pendingPositionMs
        if (target == null || generation != sourceGeneration) {
            return false
        }
        pendingPositionMs = null
        appliedPositionMs = target
        appliedCount++
        return true
    }

    fun replaceSource() {
        sourceGeneration++
        if (pendingPositionMs != null) {
            droppedCount++
            pendingPositionMs = null
        }
        appliedPositionMs = 0L
    }
}
