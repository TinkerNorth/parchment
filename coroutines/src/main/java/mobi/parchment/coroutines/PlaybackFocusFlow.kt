// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.coroutines

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.OnActivePlaybackItemListener
import mobi.parchment.widget.adapterview.PlaybackEligibilityPredicate
import mobi.parchment.widget.adapterview.PlaybackFocusConfig

/**
 * Emits the latest distinct [PlaybackFocusState] for each collector by wrapping
 * [AbstractAdapterView.observePlaybackFocus] on the main looper.
 *
 * Each collection owns an independent
 * [mobi.parchment.widget.adapterview.ActivePlaybackFocusController] that is closed automatically
 * when collection ends or is cancelled. Slow collectors may skip intermediate states via
 * conflation.
 *
 * @param config playback focus configuration controlling visibility threshold, hysteresis, dwell
 *   delay, and velocity gating
 * @param eligibility optional predicate filtering which items qualify for playback and
 *   pre-buffering, or `null` to treat all items as eligible
 * @return cold conflated flow of distinct [PlaybackFocusState] updates
 */
public fun AbstractAdapterView<*, *>.activePlaybackFocus(
    config: PlaybackFocusConfig = PlaybackFocusConfig.defaults(),
    eligibility: PlaybackEligibilityPredicate? = null,
): Flow<PlaybackFocusState> =
    callbackFlow {
        ensureActive()
        val controller = observePlaybackFocus(config, eligibility, PlaybackFocusEmitter(channel))
        awaitClose { controller.close() }
    }.conflate()
        .flowOn(Dispatchers.Main.immediate)
        .distinctUntilChanged()

private class PlaybackFocusEmitter(
    private val states: SendChannel<PlaybackFocusState>,
) : OnActivePlaybackItemListener {
    override fun onActivePlaybackItemChanged(
        activePosition: Int,
        activeStableId: Long,
        nextCandidatePosition: Int,
        nextCandidateStableId: Long,
        scrollingTooFast: Boolean,
    ) {
        states.trySend(
            PlaybackFocusState(
                activePosition = activePosition,
                activeStableId = activeStableId,
                nextCandidatePosition = nextCandidatePosition,
                nextCandidateStableId = nextCandidateStableId,
                isScrollingTooFast = scrollingTooFast,
            ),
        )
    }
}
