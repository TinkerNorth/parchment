// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.travel

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import mobi.parchment.compose.ParchmentParallaxController
import mobi.parchment.compose.lazy.ParchmentHingeBounds
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.showcase.domain.ShowcaseEngine
import mobi.parchment.showcase.domain.stages.travelHinge
import mobi.parchment.widget.adapterview.ScrollState

@Immutable
internal data class TravelScrollSample(
    val isUserGesture: Boolean,
    val isSettled: Boolean,
    val index: Int,
)

@Stable
internal data class TravelStageStates(
    val stageState: ParchmentState,
    val stripState: ParchmentState,
    val viewController: ParchmentParallaxController,
    val foundationState: LazyListState,
)

@Immutable
internal object TravelScrollSync {
    fun toStageHinge(
        screenHinge: ParchmentHingeBounds,
        stageTopYPx: Int,
        stageHeightPx: Int,
    ): ParchmentHingeBounds {
        if (screenHinge.isVerticalHinge || !screenHinge.isSeparating || screenHinge.isEmpty) return screenHinge
        val hinge =
            travelHinge(screenHinge.topPx, screenHinge.bottomPx, stageTopYPx, stageHeightPx)
        return if (hinge == null) {
            ParchmentHingeBounds.None
        } else {
            ParchmentHingeBounds(
                leftPx = screenHinge.leftPx,
                topPx = hinge.topPx,
                rightPx = screenHinge.rightPx,
                bottomPx = hinge.bottomPx,
                isVerticalHinge = false,
                isSeparating = true,
            )
        }
    }

    fun sample(
        engine: ShowcaseEngine,
        maxIndex: Int,
        states: TravelStageStates,
    ): TravelScrollSample =
        when (engine) {
            ShowcaseEngine.PARCHMENT_NATIVE -> sampleNative(states.stageState, maxIndex)
            ShowcaseEngine.PARCHMENT_VIEW -> sampleView(states.viewController, maxIndex)
            ShowcaseEngine.FOUNDATION -> sampleFoundation(states.foundationState, maxIndex)
        }

    private fun sampleNative(
        state: ParchmentState,
        maxIndex: Int,
    ): TravelScrollSample {
        val index =
            when {
                !state.canScrollForward && state.scrollOffsetPixels > 0L -> maxIndex
                state.scrollOffsetPixels <= 0L -> 0
                else -> state.firstVisibleItemIndex.coerceIn(0, maxIndex)
            }
        return TravelScrollSample(
            isUserGesture = state.isScrollInProgress,
            isSettled = !state.isScrollInProgress,
            index = index,
        )
    }

    private fun sampleView(
        controller: ParchmentParallaxController,
        maxIndex: Int,
    ): TravelScrollSample {
        val first = controller.firstVisiblePosition
        val last = controller.lastVisiblePosition
        val index =
            when {
                first < 0 -> -1
                last >= maxIndex && first > 0 -> maxIndex
                else -> first.coerceIn(0, maxIndex)
            }
        return TravelScrollSample(
            isUserGesture = controller.scrollState == ScrollState.dragging,
            isSettled = controller.scrollState == ScrollState.idle,
            index = index,
        )
    }

    private fun sampleFoundation(
        state: LazyListState,
        maxIndex: Int,
    ): TravelScrollSample {
        val atBottom = !state.canScrollForward && state.canScrollBackward
        val atTop = state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0
        val index =
            when {
                atBottom -> maxIndex
                atTop -> 0
                else -> state.firstVisibleItemIndex.coerceIn(0, maxIndex)
            }
        return TravelScrollSample(
            isUserGesture = state.isScrollInProgress,
            isSettled = !state.isScrollInProgress,
            index = index,
        )
    }
}
