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

    public val isAttached: Boolean
        get() = bridge.isAttached

    public val viewport: ViewportState
        get() = bridge.viewport

    public val firstVisiblePosition: Int
        get() = bridge.viewport.firstVisiblePosition

    public val lastVisiblePosition: Int
        get() = bridge.viewport.lastVisiblePosition

    public val firstVisibleEdgePx: Int
        get() = bridge.viewport.firstVisibleEdgePixels

    public val scrollOffsetPx: Long
        get() = bridge.viewport.scrollOffsetPixels

    public val itemCount: Int
        get() = bridge.viewport.itemCount

    public val scrollState: ScrollState
        get() = bridge.viewport.scrollState

    public val checkedItemIds: List<Long>
        get() = bridge.checkedItemIds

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

    public fun scrollToPosition(position: Int) {
        attachedView?.scrollToPosition(position)
    }

    public fun scrollToPositionWithOffset(
        position: Int,
        edgeFromPaddingPx: Int,
    ) {
        attachedView?.scrollToPositionWithOffset(position, edgeFromPaddingPx)
    }

    public fun scrollByPixels(distancePx: Int): Int = attachedView?.scrollByPixels(distancePx) ?: 0

    public fun stopScroll() {
        attachedView?.stopScroll()
    }

    public fun selectPosition(position: Int) {
        attachedView?.setSelection(position)
    }

    public fun isItemChecked(position: Int): Boolean = attachedView?.isItemChecked(position) ?: false

    public fun setItemChecked(
        position: Int,
        checked: Boolean,
    ) {
        val view = attachedView ?: return
        view.setItemChecked(position, checked)
        bridge.syncCheckedState(view)
    }

    public fun restoreCheckedItemIds(ids: LongArray) {
        val view = attachedView ?: return
        view.restoreCheckedItemIds(ids)
        bridge.syncCheckedState(view)
    }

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
