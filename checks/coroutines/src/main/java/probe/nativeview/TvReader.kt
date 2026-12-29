// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package probe.nativeview

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import mobi.parchment.coroutines.PlaybackFocusState
import mobi.parchment.coroutines.WorkingRangeEvent
import mobi.parchment.coroutines.activePlaybackFocus
import mobi.parchment.coroutines.awaitSmoothScrollToPosition
import mobi.parchment.coroutines.workingRangeEvents
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.PlaybackEligibilityPredicate
import mobi.parchment.widget.adapterview.PlaybackFocusConfig
import mobi.parchment.widget.adapterview.ScrollCompletion.Outcome
import mobi.parchment.widget.adapterview.SnapAlignment

fun observeBoundedWorkingRangeEvents(view: AbstractAdapterView<*, *>): Flow<WorkingRangeEvent> =
    view.workingRangeEvents(capacity = 32, onBufferOverflow = BufferOverflow.DROP_OLDEST)

fun observePlaybackFocus(
    view: AbstractAdapterView<*, *>,
    config: PlaybackFocusConfig = PlaybackFocusConfig.defaults(),
    eligibility: PlaybackEligibilityPredicate? = null,
): Flow<PlaybackFocusState> = view.activePlaybackFocus(config = config, eligibility = eligibility)

suspend fun seekAligned(
    view: AbstractAdapterView<*, *>,
    position: Int,
    alignment: SnapAlignment?,
): Outcome? = view.awaitSmoothScrollToPosition(position = position, alignment = alignment)
