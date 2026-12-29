// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.widget.AdapterView
import androidx.annotation.MainThread
import androidx.compose.runtime.Stable
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.ActivePlaybackFocusController
import mobi.parchment.widget.adapterview.FoldHingeBounds
import mobi.parchment.widget.adapterview.HapticDetentConfig
import mobi.parchment.widget.adapterview.ItemMotionPolicy
import mobi.parchment.widget.adapterview.OnActivePlaybackItemListener
import mobi.parchment.widget.adapterview.PlaybackEligibilityPredicate
import mobi.parchment.widget.adapterview.PlaybackFocusConfig
import mobi.parchment.widget.adapterview.PrependAnchorPolicy
import mobi.parchment.widget.adapterview.ScrollCompletion.Outcome
import mobi.parchment.widget.adapterview.ScrollState
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.SnapAlignment
import mobi.parchment.widget.adapterview.ViewportState

/**
 * Hoistable single-owner controller for an attached Parchment Compose host.
 *
 * Imperative commands safely no-op while detached. Attaching the same controller to two live hosts
 * simultaneously fails fast with [IllegalStateException].
 *
 * @property state reading-position state store owned or shared by this controller
 */
@Stable
@Suppress("TooManyFunctions")
public open class ParchmentHostController(
    public val state: ShelfStateStore,
) {
    internal val bridge: HostControllerBridge = HostControllerBridge(this)

    private var itemMotionPolicy: ItemMotionPolicy? = null
    private var hapticDetentConfig: HapticDetentConfig? = null
    private var prependAnchorPolicy: PrependAnchorPolicy = PrependAnchorPolicy.DEFAULT
    private var foldHingeBounds: FoldHingeBounds? = null
    private var focusAlignment: SnapAlignment? = null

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
        get() = bridge.firstVisiblePosition

    /** Last visible adapter position, or `-1` when empty or detached. */
    public val lastVisiblePosition: Int
        get() = bridge.lastVisiblePosition

    /** Leading visible child edge offset in pixels relative to host padding. */
    public val firstVisibleEdgePx: Int
        get() = bridge.viewport.firstVisibleEdgePixels

    /** Cumulative signed scroll offset in pixels. */
    public val scrollOffsetPx: Long
        get() = bridge.viewport.scrollOffsetPixels

    /** Current item count reported by the attached adapter. */
    public val itemCount: Int
        get() = bridge.itemCount

    /** Current scroll motion state of the attached host. */
    public val scrollState: ScrollState
        get() = bridge.scrollState

    /**
     * Snapshot-backed adapter position of the currently focused item inside the attached host, or
     * [AdapterView.INVALID_POSITION] (`-1`) when no item has focus or the host is detached.
     */
    public val focusedPosition: Int
        get() = bridge.focusedPosition

    /** Snapshot-backed list of currently checked stable item IDs. */
    public val checkedItemIds: List<Long>
        get() = bridge.checkedItemIds

    /** Whether persisted checked item IDs await restoration on the attached host. */
    public val isCheckedItemRestoreRequired: Boolean
        get() = bridge.isCheckedItemRestoreRequired

    /**
     * Snapshot-backed opt-in prefetch and working-range configuration for the attached host.
     * Defaults to `null` (disabled). Resetting to `null` or [ParchmentPrefetchConfig.Disabled]
     * cancels active speculative preparations immediately.
     */
    @set:MainThread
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
    @MainThread
    public fun scrollToPosition(position: Int) {
        bridge.clearPendingFocus()
        attachedView?.scrollToPosition(position)
    }

    /**
     * Jumps immediately to adapter [position] aligned at [edgeFromPaddingPx] pixels from host
     * padding when attached; no-ops while detached.
     *
     * @param position target adapter position
     * @param edgeFromPaddingPx signed offset from the start padding edge in pixels
     */
    @MainThread
    public fun scrollToPositionWithOffset(
        position: Int,
        edgeFromPaddingPx: Int,
    ) {
        bridge.clearPendingFocus()
        attachedView?.scrollToPositionWithOffset(position, edgeFromPaddingPx)
    }

    /**
     * Scrolls synchronously by [distancePx] pixels along the main axis when attached.
     *
     * @param distancePx signed scroll distance in pixels
     * @return consumed pixel distance, or `0` while detached
     */
    @MainThread
    public fun scrollByPixels(distancePx: Int): Int {
        bridge.clearPendingFocus()
        return attachedView?.scrollByPixels(distancePx) ?: 0
    }

    /** Stops any active fling or smooth scroll animation on the attached host. */
    @MainThread
    public fun stopScroll() {
        attachedView?.stopScroll()
    }

    /**
     * Updates the selected adapter [position] on the attached host.
     *
     * @param position target adapter position
     */
    @MainThread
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
    @MainThread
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
    @MainThread
    public fun restoreCheckedItemIds(ids: LongArray) {
        val view = attachedView ?: return
        view.restoreCheckedItemIds(ids)
        bridge.syncCheckedState(view)
    }

    /** Clears all active multi-select choices on the attached host and syncs [checkedItemIds]. */
    @MainThread
    public fun clearChoices() {
        val view = attachedView ?: return
        view.clearChoices()
        bridge.syncCheckedState(view)
    }

    /**
     * Installs or clears an opt-in per-item visual transform [policy] on the attached host and
     * retains it across reattachments.
     *
     * @param policy per-item motion policy, or `null` to disable
     */
    @MainThread
    public fun setItemMotionPolicy(policy: ItemMotionPolicy?) {
        itemMotionPolicy = policy
        attachedView?.setItemMotionPolicy(policy)
    }

    /** Re-evaluates the active [ItemMotionPolicy] across attached child views; no-ops while detached. */
    @MainThread
    public fun refreshItemMotion() {
        attachedView?.refreshItemMotion()
    }

    /**
     * Configures or clears velocity-aware haptic detents on the attached host and retains [config]
     * across reattachments.
     *
     * @param config haptic detent configuration, or `null` to disable
     */
    @MainThread
    public fun setHapticDetentConfig(config: HapticDetentConfig?) {
        hapticDetentConfig = config
        attachedView?.setHapticDetentConfig(config)
    }

    /**
     * Configures how the viewport anchor reacts when items are prepended at the start of the
     * collection, retaining [policy] across reattachments.
     *
     * @param policy prepend anchoring policy
     */
    @MainThread
    public fun setPrependAnchorPolicy(policy: PrependAnchorPolicy) {
        prependAnchorPolicy = policy
        attachedView?.setPrependAnchorPolicy(policy)
    }

    /**
     * Supplies or clears foldable hinge geometry in host-view pixel coordinates and retains
     * [bounds] across reattachments.
     *
     * @param bounds foldable hinge bounds in host coordinates, or `null` to clear
     */
    @MainThread
    public fun setFoldHingeBounds(bounds: FoldHingeBounds?) {
        foldHingeBounds = bounds
        val view = attachedView ?: return
        view.setFoldHingeBounds(bounds)
        if (view.isLayoutRequested) {
            bridge.schedulePostLayoutSync(view)
        }
    }

    /**
     * Aligns the keyboard-focused descendant on the padded scroll axis and retains [alignment]
     * across reattachments. Pass `null` to clear focus keyline alignment.
     *
     * @param alignment reading-line alignment for focused descendants, or `null` to disable
     */
    @MainThread
    public fun setFocusAlignment(alignment: SnapAlignment?) {
        focusAlignment = alignment
        attachedView?.setFocusAlignment(alignment)
    }

    /**
     * Scrolls to reveal adapter [position] when needed and requests focus on that item view.
     *
     * If [position] is already drawn, focus is requested immediately; if offscreen, a one-shot
     * focus request is applied after the reveal layout pass completes. Returns `false` when
     * detached, not attached to a window, out of bounds, or unable to focus a drawn item.
     *
     * @param position target adapter position
     * @return `true` if focus was granted immediately or scheduled for an offscreen reveal pass
     */
    @MainThread
    public fun focusPosition(position: Int): Boolean = bridge.focusPosition(position)

    /**
     * Observes deterministic single-winner autoplay playback focus across eligible items of the
     * attached host, returning `null` while detached.
     *
     * The caller owns the returned [ActivePlaybackFocusController] and should call
     * [ActivePlaybackFocusController.close] when observation is no longer needed.
     *
     * @param config playback focus configuration controlling visibility, dwell, hysteresis, and
     * velocity gating
     * @param eligibility optional predicate filtering eligible items, or `null` to treat all items
     * as eligible
     * @param listener callback notified when the active playback item, pre-buffer candidate, or
     * velocity suppression state changes
     * @return closeable [ActivePlaybackFocusController], or `null` while detached
     */
    @MainThread
    public fun observePlaybackFocus(
        config: PlaybackFocusConfig = PlaybackFocusConfig.defaults(),
        eligibility: PlaybackEligibilityPredicate? = null,
        listener: OnActivePlaybackItemListener,
    ): ActivePlaybackFocusController? = attachedView?.observePlaybackFocus(config, eligibility, listener)

    /**
     * Starts an animated scroll to [position] on the main looper and awaits its terminal [Outcome].
     * Returns `null` when detached or when the collection rejects the request.
     *
     * Cancellation before main-thread dispatch skips the request. After submission, cancellation
     * stops only this wait.
     *
     * @param position target adapter position
     * @return terminal scroll [Outcome], or `null` when detached or rejected
     */
    public suspend fun smoothScrollToPosition(position: Int): Outcome? =
        bridge.awaitScroll { receipt ->
            attachedView?.smoothScrollToPosition(position, receipt) == true
        }

    internal fun applyHostSettings(view: AbstractAdapterView<*, *>) {
        view.setItemMotionPolicy(itemMotionPolicy)
        view.setHapticDetentConfig(hapticDetentConfig)
        view.setPrependAnchorPolicy(prependAnchorPolicy)
        view.setFoldHingeBounds(foldHingeBounds)
        view.setFocusAlignment(focusAlignment)
    }

    internal open fun resetViewSettings(view: AbstractAdapterView<*, *>) {}

    internal open fun syncViewState(view: AbstractAdapterView<*, *>) {}

    internal open fun clearViewState() {}
}

internal fun ParchmentHostController.applySettings(view: AbstractAdapterView<*, *>) {
    applyHostSettings(view)
    when (this) {
        is ParchmentListController -> applyListSettings(view)
        is ParchmentShelfController -> applyShelfSettings(view)
        is ParchmentGridController -> applyGridSettings(view)
        is ParchmentPatternGridController -> applyPatternSettings(view)
        is ParchmentParallaxController -> applyParallaxSettings(view)
    }
}
