// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import androidx.compose.runtime.Stable
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.ScrollCompletion.Outcome
import mobi.parchment.widget.adapterview.ScrollState
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.ViewportState

/**
 * Hoistable single-owner controller for an attached Parchment Compose host.
 *
 * Imperative commands safely no-op while detached. Attaching the same controller to two live hosts
 * simultaneously fails fast with [IllegalStateException].
 */
@Stable
public open class ParchmentHostController(
    public val state: ShelfStateStore,
) {
    internal val bridge: HostControllerBridge = HostControllerBridge()

    internal val attachedView: AbstractAdapterView<*, *>?
        get() = bridge.attachedView

    /** Whether this controller is currently attached to a live host view. */
    public val isAttached: Boolean
        get() = bridge.isAttached

    /** Latest snapshot-backed viewport reading of the attached host, or [ViewportState.EMPTY]. */
    public val viewport: ViewportState
        get() = bridge.viewport

    /** First visible adapter position, or `-1` when empty or detached. */
    public val firstVisiblePosition: Int
        get() = bridge.viewport.firstVisiblePosition

    /** Last visible adapter position, or `-1` when empty or detached. */
    public val lastVisiblePosition: Int
        get() = bridge.viewport.lastVisiblePosition

    /** Leading visible child edge offset in pixels relative to host padding. */
    public val firstVisibleEdgePx: Int
        get() = bridge.viewport.firstVisibleEdgePixels

    /** Cumulative signed scroll offset in pixels. */
    public val scrollOffsetPx: Long
        get() = bridge.viewport.scrollOffsetPixels

    /** Current item count reported by the attached adapter. */
    public val itemCount: Int
        get() = bridge.viewport.itemCount

    /** Current scroll motion state of the attached host. */
    public val scrollState: ScrollState
        get() = bridge.viewport.scrollState

    /** Snapshot-backed list of currently checked stable item IDs. */
    public val checkedItemIds: List<Long>
        get() = bridge.checkedItemIds

    /** Whether persisted checked item IDs await restoration on the attached host. */
    public val isCheckedItemRestoreRequired: Boolean
        get() = bridge.isCheckedItemRestoreRequired

    /**
     * Opt-in prefetch and working-range configuration for the attached host. Defaults to `null`
     * (disabled). Resetting to `null` or [ParchmentPrefetchConfig.Disabled] cancels active
     * speculative preparations immediately.
     */
    public var prefetchConfig: ParchmentPrefetchConfig?
        get() = bridge.prefetchConfig
        set(value) {
            bridge.updatePrefetchConfig(value)
        }

    /**
     * Jumps immediately to adapter [position] when attached; no-ops while detached.
     *
     * @param position target adapter position
     */
    public fun scrollToPosition(position: Int) {
        attachedView?.scrollToPosition(position)
    }

    /**
     * Jumps immediately to adapter [position] aligned at [edgeFromPaddingPx] pixels from host
     * padding when attached; no-ops while detached.
     *
     * @param position target adapter position
     * @param edgeFromPaddingPx signed offset from the start padding edge in pixels
     */
    public fun scrollToPositionWithOffset(
        position: Int,
        edgeFromPaddingPx: Int,
    ) {
        attachedView?.scrollToPositionWithOffset(position, edgeFromPaddingPx)
    }

    /**
     * Scrolls synchronously by [distancePx] pixels along the main axis when attached.
     *
     * @param distancePx signed scroll distance in pixels
     * @return consumed pixel distance, or `0` while detached
     */
    public fun scrollByPixels(distancePx: Int): Int = attachedView?.scrollByPixels(distancePx) ?: 0

    /** Stops any active fling or smooth scroll animation on the attached host. */
    public fun stopScroll() {
        attachedView?.stopScroll()
    }

    /**
     * Updates the selected adapter [position] on the attached host.
     *
     * @param position target adapter position
     */
    public fun selectPosition(position: Int) {
        attachedView?.setSelection(position)
    }

    /**
     * Returns whether adapter [position] is currently checked under multi-select mode.
     *
     * @param position adapter item position
     * @return `true` when attached and checked, `false` otherwise
     */
    public fun isItemChecked(position: Int): Boolean = attachedView?.isItemChecked(position) ?: false

    /**
     * Sets the checked state of adapter [position] when attached and syncs [checkedItemIds].
     *
     * @param position adapter item position
     * @param checked desired checked state
     */
    public fun setItemChecked(
        position: Int,
        checked: Boolean,
    ) {
        val view = attachedView ?: return
        view.setItemChecked(position, checked)
        bridge.syncCheckedState(view)
    }

    /**
     * Restores previously saved checked stable item [ids] onto the attached host.
     *
     * @param ids stable item IDs to mark checked
     */
    public fun restoreCheckedItemIds(ids: LongArray) {
        val view = attachedView ?: return
        view.restoreCheckedItemIds(ids)
        bridge.syncCheckedState(view)
    }

    /** Clears all active multi-select choices on the attached host and syncs [checkedItemIds]. */
    public fun clearChoices() {
        val view = attachedView ?: return
        view.clearChoices()
        bridge.syncCheckedState(view)
    }

    /**
     * Starts an animated scroll to [position] on the main looper and awaits its terminal [Outcome].
     * Returns `null` when detached or when the collection rejects the request.
     *
     * Cancellation before main-thread dispatch skips the request. After submission, cancellation
     * stops only this wait.
     */
    public suspend fun smoothScrollToPosition(position: Int): Outcome? =
        bridge.awaitScroll { receipt ->
            attachedView?.smoothScrollToPosition(position, receipt) == true
        }
}

internal fun ParchmentHostController.applySettings(view: AbstractAdapterView<*, *>) {
    when (this) {
        is ParchmentListController -> applyListSettings(view)
        is ParchmentGridController -> applyGridSettings(view)
        is ParchmentPatternGridController -> applyPatternSettings(view)
    }
}
