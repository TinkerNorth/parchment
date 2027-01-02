// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.widget.AdapterView
import androidx.annotation.MainThread
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.setValue
import mobi.parchment.compose.internal.HostControllerBridge
import mobi.parchment.compose.internal.HostLifecycleCallbacks
import mobi.parchment.widget.adapterview.AbstractAdapterView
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
 * Compose observes reads of configuration properties, including while detached. Change settings
 * on the main thread from an event handler or effect. Setters update an attached Android view
 * immediately, so discarding a mutable snapshot cannot undo the view update.
 *
 * @property state reading-position state store owned or shared by this controller
 */
@Stable
@Suppress("TooManyFunctions")
public sealed class ParchmentHostController(
    public val state: ShelfStateStore,
) {
    private val lifecycleAdapter = ControllerLifecycleAdapter(this)

    internal val bridge: HostControllerBridge = HostControllerBridge(lifecycleAdapter)

    // Keep the exact instance passed to the view when a setting is replaced by an equal object.
    private var itemMotionPolicyValue by mutableStateOf<ItemMotionPolicy?>(null, referentialEqualityPolicy())
    private var hapticDetentConfigValue by mutableStateOf<HapticDetentConfig?>(null, referentialEqualityPolicy())
    private var prependAnchorPolicyValue by mutableStateOf(PrependAnchorPolicy.DEFAULT)
    private var foldHingeBoundsValue by mutableStateOf<FoldHingeBounds?>(null, referentialEqualityPolicy())
    private var focusAlignmentValue by mutableStateOf<SnapAlignment?>(null, referentialEqualityPolicy())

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
        get() = bridge.focus.focusedPosition

    /** Snapshot-backed list of currently checked stable item IDs. */
    public val checkedItemIds: List<Long>
        get() = bridge.checkedItemIds

    /** Whether persisted checked item IDs await restoration on the attached host. */
    public val isCheckedItemRestoreRequired: Boolean
        get() = bridge.isCheckedItemRestoreRequired

    /**
     * Snapshot-backed opt-in prefetch and working-range configuration for the attached host.
     * Defaults to `null` (disabled). Resetting to `null` or [ParchmentHostPrefetchConfig.Disabled]
     * cancels active speculative preparations immediately.
     */
    @set:MainThread
    public var prefetchConfig: ParchmentHostPrefetchConfig?
        get() = bridge.prefetchConfig
        set(value) {
            bridge.updatePrefetchConfig(value)
        }

    /**
     * Opt-in per-item visual transform policy applied to the attached host and retained across
     * reattachments, or `null` when disabled.
     */
    @set:MainThread
    public var itemMotionPolicy: ItemMotionPolicy?
        get() = itemMotionPolicyValue
        set(value) {
            itemMotionPolicyValue = value
            attachedView?.setItemMotionPolicy(value)
        }

    /**
     * Velocity-aware haptic detent configuration applied to the attached host and retained across
     * reattachments, or `null` when disabled.
     */
    @set:MainThread
    public var hapticDetentConfig: HapticDetentConfig?
        get() = hapticDetentConfigValue
        set(value) {
            hapticDetentConfigValue = value
            attachedView?.setHapticDetentConfig(value)
        }

    /**
     * Prepend anchoring policy applied to the attached host and retained across reattachments.
     */
    @set:MainThread
    public var prependAnchorPolicy: PrependAnchorPolicy
        get() = prependAnchorPolicyValue
        set(value) {
            prependAnchorPolicyValue = value
            attachedView?.setPrependAnchorPolicy(value)
        }

    /**
     * Foldable hinge bounds in host-view pixel coordinates applied to the attached host and
     * retained across reattachments, or `null` when flat or cleared.
     */
    @set:MainThread
    public var foldHingeBounds: FoldHingeBounds?
        get() = foldHingeBoundsValue
        set(value) {
            foldHingeBoundsValue = value
            val view = attachedView ?: return
            view.setFoldHingeBounds(value)
            if (view.isLayoutRequested) {
                bridge.schedulePostLayoutSync(view)
            }
        }

    /**
     * Reading-line alignment for keyboard-focused descendants on the padded scroll axis, retained
     * across reattachments, or `null` when focus keyline alignment is disabled.
     */
    @set:MainThread
    public var focusAlignment: SnapAlignment?
        get() = focusAlignmentValue
        set(value) {
            focusAlignmentValue = value
            attachedView?.setFocusAlignment(value)
        }

    /**
     * Jumps immediately to adapter [position] when attached; no-ops while detached.
     *
     * @param position target adapter position
     */
    @MainThread
    public fun scrollToPosition(position: Int) {
        bridge.focus.clearPendingFocus()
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
        bridge.focus.clearPendingFocus()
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
        bridge.focus.clearPendingFocus()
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

    /** Re-evaluates the active [itemMotionPolicy] across attached child views; no-ops while detached. */
    @MainThread
    public fun refreshItemMotion() {
        attachedView?.refreshItemMotion()
    }

    /**
     * Scrolls to reveal adapter [position] when needed and requests focus on that item view.
     *
     * If [position] is already drawn, focus is requested immediately; if offscreen, a generation-scoped
     * focus request is applied after the reveal layout pass completes. Returns `false` when
     * detached, not attached to a window, out of bounds, or unable to focus a drawn item.
     *
     * @param position target adapter position
     * @return `true` if focus was granted immediately or scheduled for an offscreen reveal pass
     */
    @MainThread
    public fun focusPosition(position: Int): Boolean {
        val view = attachedView
        return bridge.focus.focusPosition(view, position) {
            if (view != null) {
                bridge.schedulePostLayoutSync(view)
            }
        }
    }

    /**
     * Registers deterministic single-winner autoplay playback focus observation owned by this
     * controller.
     *
     * May be called before or after attachment; the returned [ParchmentPlaybackFocusHandle]
     * automatically binds to the active host view and rebinds across detach/reattach transitions
     * until [ParchmentPlaybackFocusHandle.close] is called.
     *
     * @param config playback focus configuration controlling visibility, dwell, hysteresis, and
     * velocity gating
     * @param eligibility optional predicate filtering eligible items, or `null` to treat all items
     * as eligible
     * @param listener callback notified when the active playback item, pre-buffer candidate, or
     * velocity suppression state changes
     * @return closeable [ParchmentPlaybackFocusHandle] tracking playback focus across host lifecycles
     */
    @MainThread
    public fun observePlaybackFocus(
        config: PlaybackFocusConfig = PlaybackFocusConfig.defaults(),
        eligibility: PlaybackEligibilityPredicate? = null,
        listener: OnActivePlaybackItemListener,
    ): ParchmentPlaybackFocusHandle = bridge.observePlaybackFocus(config, eligibility, listener)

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

    internal fun applyAllSettings(view: AbstractAdapterView<*, *>) {
        view.setItemMotionPolicy(itemMotionPolicyValue)
        view.setHapticDetentConfig(hapticDetentConfigValue)
        view.setPrependAnchorPolicy(prependAnchorPolicyValue)
        view.setFoldHingeBounds(foldHingeBoundsValue)
        view.setFocusAlignment(focusAlignmentValue)
        applyViewSettings(view)
    }

    internal open fun applyViewSettings(view: AbstractAdapterView<*, *>) {}

    internal open fun resetViewSettings(view: AbstractAdapterView<*, *>) {}

    internal open fun syncViewState(view: AbstractAdapterView<*, *>) {}

    internal open fun clearViewState() {}
}

private class ControllerLifecycleAdapter(
    private val controller: ParchmentHostController,
) : HostLifecycleCallbacks {
    override fun applySettings(view: AbstractAdapterView<*, *>) {
        controller.applyAllSettings(view)
    }

    override fun resetSettings(view: AbstractAdapterView<*, *>) {
        controller.resetViewSettings(view)
    }

    override fun syncState(view: AbstractAdapterView<*, *>) {
        controller.syncViewState(view)
    }

    override fun clearState() {
        controller.clearViewState()
    }
}
