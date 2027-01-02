// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.layout

import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentSnapshot
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.internal.core.ExtentResolveResult
import mobi.parchment.compose.lazy.internal.core.ExtentReuseMode
import mobi.parchment.compose.lazy.internal.core.ParchmentItemAnimator
import mobi.parchment.compose.lazy.internal.core.ResolvedContentPadding
import mobi.parchment.compose.lazy.internal.core.finishRestore
import mobi.parchment.compose.lazy.internal.core.predictedPrepend
import mobi.parchment.compose.lazy.internal.core.retainForLookahead

// The platform can measure a full window and then an inset viewport before placing either.
// A reused extent cache still needs to resolve the original key against the final viewport.
internal fun ExtentResolveResult.forRestore(state: ParchmentState): ExtentResolveResult =
    if (state.restoringPosition) state.predictedPrepend(this) ?: RESTORE_EXTENTS else this

internal fun LazyLayoutMeasureScope.prepareItemAnimation(
    state: ParchmentState,
    animator: ParchmentItemAnimator,
    shift: IntOffset,
) {
    // A prediction must not replace or release the actual window's animation layers.
    if (!state.restoringPosition || !isLookingAhead) animator.frame.prepare(animator, shift)
}

internal inline fun LazyLayoutMeasureScope.layoutItems(
    state: ParchmentState,
    size: IntSize,
    items: List<ParchmentItemInfo>,
    crossinline onCommit: () -> Unit = {},
    crossinline place: Placeable.PlacementScope.() -> Unit,
): MeasureResult {
    if (!state.restoringPosition || isLookingAhead) return layout(size.width, size.height) { place() }
    return layout(size.width, size.height) {
        place()
        state.finishRestore(items, onCommit)
    }
}

// A wider prediction can shorten wrapped rows. Insets can change the available
// space without a change in the outer size or the PaddingValues instance.
internal fun ResolvedContentPadding.geometryChanged(
    previous: ResolvedContentPadding?,
    resized: Boolean,
    reconfigured: Boolean,
): Boolean =
    previous == null ||
        resized ||
        reconfigured ||
        beforePx != previous.beforePx ||
        afterPx != previous.afterPx ||
        crossStartPx != previous.crossStartPx ||
        crossEndPx != previous.crossEndPx

internal fun ParchmentState.prepareInput(
    controller: BaseParchmentLayoutController,
    resized: Boolean,
    provider: ParchmentSnapshot,
) {
    prepareForMeasure(pendingJumpIndex >= 0 && (resized || controller.needsRemeasure))
    if (pendingTarget != null) {
        Snapshot.withoutReadObservation {
            controller.animator.frame.prepareJump(layoutInfo.visibleItemsInfo, provider)
        }
    }
}

internal fun ParchmentState.prepareRestore(
    previous: Long?,
    changedLookahead: Boolean,
    animator: ParchmentItemAnimator,
    changedProvider: Boolean,
): Long? {
    if (changedProvider) pendingRestore?.prepend = null
    if (changedLookahead) {
        Snapshot.withoutReadObservation { retainForLookahead(previous) }
    }
    if (!restoringPosition) return previous
    // Track displacement from the last visible rows, never the prediction.
    if (previous != null && !predictingPosition) Snapshot.withoutReadObservation { animator.releaseAll() }
    return predictionOrigin
}

internal fun ResolvedContentPadding.hasContent(
    main: Int,
    cross: Int,
    count: Int,
): Boolean = count > 0 && main > beforePx.toLong() + afterPx && cross > crossStartPx.toLong() + crossEndPx

private val RESTORE_EXTENTS = ExtentResolveResult(ExtentReuseMode.REBUILT)

internal fun LazyLayoutMeasureScope.predictsPosition(
    bounded: Boolean,
    changed: Boolean,
    state: ParchmentState,
): Boolean = !bounded && (changed || state.restoringPosition) && isLookingAhead
