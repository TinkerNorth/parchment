// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import android.os.Bundle
import android.view.ViewGroup
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider

private const val KEY_SOURCE_GEN: String = "gen"
private const val KEY_REQUEST_COUNT: String = "req"
private const val KEY_APPLIED_COUNT: String = "app"
private const val KEY_DROPPED_COUNT: String = "drop"
private const val KEY_HAS_PENDING: String = "has_pending"
private const val KEY_PENDING_MS: String = "pending_ms"
private const val KEY_APPLIED_MS: String = "applied_ms"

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

    fun saveToBundle(): Bundle =
        Bundle().apply {
            putInt(KEY_SOURCE_GEN, sourceGeneration)
            putInt(KEY_REQUEST_COUNT, requestCount)
            putInt(KEY_APPLIED_COUNT, appliedCount)
            putInt(KEY_DROPPED_COUNT, droppedCount)
            putBoolean(KEY_HAS_PENDING, pendingPositionMs != null)
            putLong(KEY_PENDING_MS, pendingPositionMs ?: 0L)
            putLong(KEY_APPLIED_MS, appliedPositionMs)
        }

    fun restoreFromBundle(bundle: Bundle?) {
        if (bundle == null) return
        sourceGeneration = bundle.getInt(KEY_SOURCE_GEN, 1).coerceAtLeast(1)
        requestCount = bundle.getInt(KEY_REQUEST_COUNT, 0).coerceAtLeast(0)
        appliedCount = bundle.getInt(KEY_APPLIED_COUNT, 0).coerceAtLeast(0)
        droppedCount = bundle.getInt(KEY_DROPPED_COUNT, 0).coerceAtLeast(0)
        pendingPositionMs =
            if (bundle.getBoolean(KEY_HAS_PENDING, false)) {
                bundle.getLong(KEY_PENDING_MS, 0L).coerceAtLeast(0L)
            } else {
                null
            }
        appliedPositionMs = bundle.getLong(KEY_APPLIED_MS, 0L).coerceAtLeast(0L)
    }
}
