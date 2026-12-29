// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import androidx.compose.runtime.Immutable

private const val CALLBACKS_HASH_MULTIPLIER = 31

/**
 * Opt-in item click, long-click, focus, and stable-ID multi-selection callbacks for Parchment
 * Compose hosts.
 *
 * @property onItemClick optional callback invoked with adapter position and item ID when an item is clicked
 * @property onItemLongClick optional callback invoked with adapter position and item ID when an item is long-clicked
 * @property multiSelectEnabled whether stable-ID multi-selection mode is enabled on the host
 * @property onCheckedItemsChanged optional callback invoked with checked stable item IDs when
 * selection changes
 * @property onItemFocused optional callback invoked with adapter position and item ID when an item
 * receives focus
 */
@Immutable
public class ParchmentItemCallbacks(
    public val onItemClick: ((position: Int, itemId: Long) -> Unit)? = null,
    public val onItemLongClick: ((position: Int, itemId: Long) -> Boolean)? = null,
    public val multiSelectEnabled: Boolean = false,
    public val onCheckedItemsChanged: ((checkedIds: LongArray) -> Unit)? = null,
    public val onItemFocused: ((position: Int, itemId: Long) -> Unit)? = null,
) {
    /**
     * Binary-compatibility constructor forwarding precompiled 4-parameter callers to the full
     * [ParchmentItemCallbacks] constructor.
     *
     * @param onItemClick optional callback invoked with adapter position and item ID when an item is clicked
     * @param onItemLongClick optional callback invoked with adapter position and item ID when an item is long-clicked
     * @param multiSelectEnabled whether stable-ID multi-selection mode is enabled on the host
     * @param onCheckedItemsChanged optional callback invoked with checked stable item IDs when
     * selection changes
     */
    @Deprecated(
        message = "Binary compatibility constructor for callers compiled before onItemFocused was added.",
        level = DeprecationLevel.HIDDEN,
    )
    public constructor(
        onItemClick: ((position: Int, itemId: Long) -> Unit)? = null,
        onItemLongClick: ((position: Int, itemId: Long) -> Boolean)? = null,
        multiSelectEnabled: Boolean = false,
        onCheckedItemsChanged: ((checkedIds: LongArray) -> Unit)? = null,
    ) : this(
        onItemClick = onItemClick,
        onItemLongClick = onItemLongClick,
        multiSelectEnabled = multiSelectEnabled,
        onCheckedItemsChanged = onCheckedItemsChanged,
        onItemFocused = null,
    )

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentItemCallbacks) return false
        return onItemClick == other.onItemClick &&
            onItemLongClick == other.onItemLongClick &&
            multiSelectEnabled == other.multiSelectEnabled &&
            onCheckedItemsChanged == other.onCheckedItemsChanged &&
            onItemFocused == other.onItemFocused
    }

    override fun hashCode(): Int {
        var result = onItemClick?.hashCode() ?: 0
        result = CALLBACKS_HASH_MULTIPLIER * result + (onItemLongClick?.hashCode() ?: 0)
        result = CALLBACKS_HASH_MULTIPLIER * result + multiSelectEnabled.hashCode()
        result = CALLBACKS_HASH_MULTIPLIER * result + (onCheckedItemsChanged?.hashCode() ?: 0)
        return CALLBACKS_HASH_MULTIPLIER * result + (onItemFocused?.hashCode() ?: 0)
    }

    public companion object {
        /** Empty callback set with click, long-click, focus, and multi-select disabled. */
        public val None: ParchmentItemCallbacks = ParchmentItemCallbacks()
    }
}
