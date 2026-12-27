// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import mobi.parchment.compose.lazy.ParchmentSelectionState.Companion.DEFAULT_MAX_SAVED_KEYS

/**
 * Saveable, snapshot-backed ordered stable-ID multi-selection controller for native Parchment
 * lazy layouts.
 *
 * When saved selection exceeds [maxSavedKeys], [Saver] persists the bounded prefix and sets
 * [isRestoreRequired] to `true` after restoration so the caller can rehydrate the complete set.
 */
@Stable
public class ParchmentSelectionState(
    initialSelectedKeys: LongArray = LongArray(0),
    public val maxSavedKeys: Int = DEFAULT_MAX_SAVED_KEYS,
    initialRestoreRequired: Boolean = false,
) {
    init {
        require(maxSavedKeys > 0) { "maxSavedKeys must be positive." }
    }

    private val orderedSet = LinkedHashSet<Long>(initialSelectedKeys.size)
    private var selectionVersion: Int by mutableIntStateOf(0)

    /** Snapshot-backed ordered list of currently selected stable 64-bit item keys. */
    public var selectedKeys: List<Long> by mutableStateOf(emptyList())
        private set

    /** Whether saved selection state was truncated by [maxSavedKeys] and awaits app restoration. */
    public var isRestoreRequired: Boolean by mutableStateOf(initialRestoreRequired)
        private set

    init {
        for (key in initialSelectedKeys) {
            orderedSet.add(key)
        }
        selectedKeys = orderedSet.toList()
    }

    /** Number of currently selected keys. */
    public val count: Int
        get() = selectedKeys.size

    /** Returns `true` if stable [key] is currently selected. */
    public fun isSelected(key: Long): Boolean {
        check(selectionVersion >= 0)
        return key in orderedSet
    }

    /** Toggles the selection state of stable [key]. */
    public fun toggle(key: Long) {
        val removed = orderedSet.remove(key)
        if (!removed) {
            orderedSet.add(key)
        }
        publishSelection()
    }

    /** Sets the selection state of stable [key] to [selected]. */
    public fun setSelected(
        key: Long,
        selected: Boolean,
    ) {
        val changed = if (selected) orderedSet.add(key) else orderedSet.remove(key)
        if (changed) {
            publishSelection()
        }
    }

    /** Selects the inclusive contiguous range between [fromKey] and [toKey] within [orderedKeys]. */
    public fun selectRange(
        orderedKeys: LongArray,
        fromKey: Long,
        toKey: Long,
    ) {
        val fromIndex = orderedKeys.indexOf(fromKey)
        val toIndex = orderedKeys.indexOf(toKey)
        if (fromIndex < 0 || toIndex < 0) return
        val start = minOf(fromIndex, toIndex)
        val end = maxOf(fromIndex, toIndex)
        var changed = false
        for (index in start..end) {
            if (orderedSet.add(orderedKeys[index])) changed = true
        }
        if (changed) {
            publishSelection()
        }
    }

    /**
     * Selects the inclusive contiguous range between [fromKey] and [toKey] within [snapshot]
     * without materializing a full key array.
     */
    public fun selectRange(
        snapshot: ParchmentSnapshot,
        fromKey: Long,
        toKey: Long,
    ) {
        val count = snapshot.itemCount
        val fromIndex = snapshot.positionForStableId(fromKey)
        val toIndex = snapshot.positionForStableId(toKey)
        if (fromIndex !in 0 until count || toIndex !in 0 until count) return
        val start = minOf(fromIndex, toIndex)
        val end = maxOf(fromIndex, toIndex)
        var changed = false
        for (index in start..end) {
            if (orderedSet.add(snapshot.idAt(index))) changed = true
        }
        if (changed) {
            publishSelection()
        }
    }

    /** Clears all selected keys and resets [isRestoreRequired]. */
    public fun clear() {
        if (orderedSet.isNotEmpty()) {
            orderedSet.clear()
            selectedKeys = emptyList()
            selectionVersion = (selectionVersion + 1) and Int.MAX_VALUE
        }
        isRestoreRequired = false
    }

    /** Replaces the selection set with [keys] and clears [isRestoreRequired]. */
    public fun restoreSelectedKeys(keys: LongArray) {
        orderedSet.clear()
        for (key in keys) {
            orderedSet.add(key)
        }
        publishSelection()
        isRestoreRequired = false
    }

    private fun publishSelection() {
        selectedKeys = orderedSet.toList()
        selectionVersion = (selectionVersion + 1) and Int.MAX_VALUE
    }

    public companion object {
        /** Default bounded cap on keys persisted inside [Saver]. */
        public const val DEFAULT_MAX_SAVED_KEYS: Int = 512
        private const val KEY_IDS = "ids"
        private const val KEY_MAX = "max"
        private const val KEY_TRUNCATED = "truncated"

        /** Bounded `Bundle` [Saver] preserving selected keys and truncation flags across recreation. */
        public val Saver: Saver<ParchmentSelectionState, Bundle> =
            object : Saver<ParchmentSelectionState, Bundle> {
                override fun SaverScope.save(value: ParchmentSelectionState): Bundle {
                    val bundle = Bundle()
                    val list = value.selectedKeys
                    val truncated = value.isRestoreRequired || list.size > value.maxSavedKeys
                    val savedCount = minOf(list.size, value.maxSavedKeys)
                    val array = LongArray(savedCount) { list[it] }
                    bundle.putLongArray(KEY_IDS, array)
                    bundle.putInt(KEY_MAX, value.maxSavedKeys)
                    bundle.putBoolean(KEY_TRUNCATED, truncated)
                    return bundle
                }

                override fun restore(value: Bundle): ParchmentSelectionState {
                    val ids = value.getLongArray(KEY_IDS) ?: LongArray(0)
                    val max = value.getInt(KEY_MAX, DEFAULT_MAX_SAVED_KEYS).coerceAtLeast(1)
                    val truncated = value.getBoolean(KEY_TRUNCATED, false)
                    return ParchmentSelectionState(
                        initialSelectedKeys = ids,
                        maxSavedKeys = max,
                        initialRestoreRequired = truncated,
                    )
                }
            }
    }
}

/** Remembers and saves a [ParchmentSelectionState] bounded to [maxSavedKeys] across recreation. */
@Composable
public fun rememberParchmentSelectionState(maxSavedKeys: Int = DEFAULT_MAX_SAVED_KEYS): ParchmentSelectionState =
    rememberSaveable(maxSavedKeys, saver = ParchmentSelectionState.Saver) {
        ParchmentSelectionState(maxSavedKeys = maxSavedKeys)
    }
