// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.os.Bundle
import androidx.collection.mutableLongSetOf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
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
 *
 * @param initialSelectedKeys Stable IDs in selection order, ignoring duplicates.
 * @param maxSavedKeys Maximum number of stable IDs persisted across recreation.
 * @param initialRestoreRequired Whether the initial IDs are a truncated selection.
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

    internal var keySet by mutableStateOf(ParchmentKeySet.from(initialSelectedKeys), referentialEqualityPolicy())
        private set

    /** Controller for the active drag or Shift-key preview, shared by layouts using this selection. */
    public val rangeSelectState: ParchmentDragRangeSelectState = ParchmentDragRangeSelectState()

    /** Snapshot-backed ordered list of currently selected stable 64-bit item keys. */
    public val selectedKeys: List<Long>
        get() = keySet.ordered

    /** Whether saved selection state was truncated by [maxSavedKeys] and awaits app restoration. */
    public var isRestoreRequired: Boolean by mutableStateOf(initialRestoreRequired)
        private set

    /** Number of currently selected keys. */
    public val count: Int
        get() = keySet.size

    /**
     * Checks membership in the current selection.
     *
     * @param key Stable item key.
     * @return Whether the key is selected.
     */
    public fun isSelected(key: Long): Boolean = key in keySet

    /**
     * Toggles selection of one item.
     *
     * @param key Stable item key.
     */
    public fun toggle(key: Long) {
        setSelected(key, !isSelected(key))
    }

    /**
     * Updates one item without disturbing the order of other selections.
     *
     * @param key Stable item key.
     * @param selected Desired selection state.
     */
    public fun setSelected(
        key: Long,
        selected: Boolean,
    ) {
        if (isSelected(key) == selected) return
        keySet = if (selected) keySet.append(1) { key } else keySet.excluding(mutableLongSetOf(key))
    }

    /**
     * Selects an inclusive range when both endpoints exist.
     *
     * @param orderedKeys Collection order.
     * @param fromKey First endpoint key.
     * @param toKey Second endpoint key.
     */
    public fun selectRange(
        orderedKeys: LongArray,
        fromKey: Long,
        toKey: Long,
    ) {
        select(orderedKeys.indexOf(fromKey), orderedKeys.indexOf(toKey)) { orderedKeys[it] }
    }

    /**
     * Selects an inclusive range without materializing the whole collection.
     *
     * @param snapshot Current collection order.
     * @param fromKey First endpoint key.
     * @param toKey Second endpoint key.
     */
    public fun selectRange(
        snapshot: ParchmentSnapshot,
        fromKey: Long,
        toKey: Long,
    ) {
        val from = snapshot.positionForStableId(fromKey)
        val to = snapshot.positionForStableId(toKey)
        if (maxOf(from, to) < snapshot.itemCount) select(from, to) { snapshot.idAt(it) }
    }

    private fun select(
        from: Int,
        to: Int,
        source: ParchmentKeySet.Source,
    ) {
        val start = minOf(from, to)
        if (start < 0) return
        publish(keySet.append(maxOf(from, to) - start + 1) { source.keyAt(start + it) })
    }

    /** Clears all selected keys and resets [isRestoreRequired]. */
    public fun clear() {
        if (count > 0) keySet = ParchmentKeySet()
        isRestoreRequired = false
    }

    /**
     * Replaces the selection and clears [isRestoreRequired].
     *
     * @param keys Ordered stable item keys.
     */
    public fun restoreSelectedKeys(keys: LongArray) {
        publish(ParchmentKeySet.from(keys))
        isRestoreRequired = false
    }

    internal fun publish(keys: ParchmentKeySet): Boolean {
        if (keySet.sameOrder(keys)) return false
        keySet = keys
        return true
    }

    public companion object {
        /** Default bounded cap on keys persisted inside [Saver]. */
        public const val DEFAULT_MAX_SAVED_KEYS: Int = 512
        private const val KEY_IDS = "ids"
        private const val KEY_MAX = "max"
        private const val KEY_TRUNCATED = "truncated"

        /**
         * Saves committed keys and truncation flags across recreation. A pending range preview
         * is discarded so recreation behaves like cancelling the interrupted gesture.
         */
        public val Saver: Saver<ParchmentSelectionState, Bundle> =
            object : Saver<ParchmentSelectionState, Bundle> {
                override fun SaverScope.save(value: ParchmentSelectionState): Bundle {
                    val bundle = Bundle()
                    val list = value.rangeSelectState.committedKeys?.ordered ?: value.selectedKeys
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

/**
 * Remembers and saves the selection across recreation.
 *
 * @param maxSavedKeys Maximum number of stable IDs saved.
 * @return The remembered selection.
 */
@Composable
public fun rememberParchmentSelectionState(maxSavedKeys: Int = DEFAULT_MAX_SAVED_KEYS): ParchmentSelectionState {
    require(maxSavedKeys > 0) { "maxSavedKeys must be positive." }
    return rememberSaveable(maxSavedKeys, saver = ParchmentSelectionState.Saver) {
        ParchmentSelectionState(maxSavedKeys = maxSavedKeys)
    }
}
