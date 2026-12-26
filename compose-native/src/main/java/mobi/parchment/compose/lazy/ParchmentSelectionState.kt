// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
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

    public var selectedKeys: List<Long> by mutableStateOf(emptyList())
        private set

    public var isRestoreRequired: Boolean by mutableStateOf(initialRestoreRequired)
        private set

    init {
        for (key in initialSelectedKeys) {
            orderedSet.add(key)
        }
        selectedKeys = orderedSet.toList()
    }

    public val count: Int
        get() = selectedKeys.size

    public fun isSelected(key: Long): Boolean = key in orderedSet

    public fun toggle(key: Long) {
        val removed = orderedSet.remove(key)
        if (!removed) {
            orderedSet.add(key)
        }
        selectedKeys = orderedSet.toList()
    }

    public fun setSelected(
        key: Long,
        selected: Boolean,
    ) {
        val changed = if (selected) orderedSet.add(key) else orderedSet.remove(key)
        if (changed) {
            selectedKeys = orderedSet.toList()
        }
    }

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
            selectedKeys = orderedSet.toList()
        }
    }

    public fun clear() {
        if (orderedSet.isNotEmpty()) {
            orderedSet.clear()
            selectedKeys = emptyList()
        }
        isRestoreRequired = false
    }

    public fun restoreSelectedKeys(keys: LongArray) {
        orderedSet.clear()
        for (key in keys) {
            orderedSet.add(key)
        }
        selectedKeys = orderedSet.toList()
        isRestoreRequired = false
    }

    public companion object {
        public const val DEFAULT_MAX_SAVED_KEYS: Int = 512
        private const val KEY_IDS = "ids"
        private const val KEY_MAX = "max"
        private const val KEY_TRUNCATED = "truncated"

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

@Composable
public fun rememberParchmentSelectionState(maxSavedKeys: Int = DEFAULT_MAX_SAVED_KEYS): ParchmentSelectionState =
    rememberSaveable(maxSavedKeys, saver = ParchmentSelectionState.Saver) {
        ParchmentSelectionState(maxSavedKeys = maxSavedKeys)
    }
