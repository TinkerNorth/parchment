// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.widget.AdapterView
import androidx.annotation.MainThread
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.ActivePlaybackFocusController
import mobi.parchment.widget.adapterview.OnActivePlaybackItemListener
import mobi.parchment.widget.adapterview.PlaybackEligibilityPredicate
import mobi.parchment.widget.adapterview.PlaybackFocusConfig

/**
 * Closeable handle owning a deterministic playback-focus observation registered on a
 * [ParchmentHostController].
 *
 * Unlike a raw view-bound [ActivePlaybackFocusController], this handle may be created before the
 * controller attaches and automatically rebinds across host view detach/reattach transitions until
 * [close] is called.
 *
 * @param config Selection and visibility rules applied on every host attachment.
 * @param eligibility Optional filter for items that can receive playback focus.
 * @param listener Receives changes to the active playback item.
 * @param onClose Removes the closed handle from its owning host controller.
 */
public class ParchmentPlaybackFocusHandle internal constructor(
    private val config: PlaybackFocusConfig,
    private val eligibility: PlaybackEligibilityPredicate?,
    private val listener: OnActivePlaybackItemListener,
    private val onClose: (ParchmentPlaybackFocusHandle) -> Unit,
) : AutoCloseable {
    private var activeController: ActivePlaybackFocusController? = null

    /** Whether this handle has been permanently closed. */
    public var isClosed: Boolean = false
        private set

    /**
     * Adapter position of the currently active playback winner, or [AdapterView.INVALID_POSITION]
     * (`-1`) when detached, closed, paused, or when no item qualifies.
     */
    public val activePosition: Int
        get() = activeController?.activePosition ?: AdapterView.INVALID_POSITION

    /**
     * Stable item ID of the currently active playback winner, or [AdapterView.INVALID_ROW_ID]
     * (`Long.MIN_VALUE`) when unavailable.
     */
    public val activeStableId: Long
        get() = activeController?.activeStableId ?: AdapterView.INVALID_ROW_ID

    /**
     * Adapter position of the nearest eligible item ahead in the scroll direction for
     * pre-buffering, or [AdapterView.INVALID_POSITION] (`-1`) when none.
     */
    public val nextCandidatePosition: Int
        get() = activeController?.nextCandidatePosition ?: AdapterView.INVALID_POSITION

    /**
     * Stable item ID of the next pre-buffer candidate, or [AdapterView.INVALID_ROW_ID] when
     * unavailable.
     */
    public val nextCandidateStableId: Long
        get() = activeController?.nextCandidateStableId ?: AdapterView.INVALID_ROW_ID

    /**
     * Whether live scroll velocity currently exceeds [PlaybackFocusConfig.getMaxScrollVelocityPxPerSec]
     * and playback switching is suppressed.
     */
    public val isScrollingTooFast: Boolean
        get() = activeController?.isScrollingTooFast == true

    /**
     * Immediately evaluates playback focus against the currently attached host view; safely no-ops
     * while detached or closed.
     */
    @MainThread
    public fun evaluateNow() {
        if (isClosed) return
        activeController?.evaluateNow()
    }

    /**
     * Closes this observation, detaching any active underlying playback-focus controller and
     * preventing future rebindings. Calling [close] more than once is a safe no-op.
     */
    @MainThread
    override fun close() {
        if (isClosed) return
        isClosed = true
        detachFromHost()
        onClose(this)
    }

    internal fun attachToHost(view: AbstractAdapterView<*, *>) {
        if (isClosed) return
        detachFromHost()
        activeController = view.observePlaybackFocus(config, eligibility, listener)
    }

    internal fun detachFromHost() {
        val current = activeController ?: return
        activeController = null
        current.close()
    }
}
