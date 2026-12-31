// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import mobi.parchment.compose.lazy.internal.core.ExtentResolveResult
import mobi.parchment.compose.lazy.internal.core.ExtentReuseMode
import mobi.parchment.compose.lazy.internal.core.PendingScrollTarget
import mobi.parchment.compose.lazy.internal.core.PrependAnchorCore

internal class PendingRestoreState(
    @JvmField var firstIndex: Int,
    @JvmField var firstOffset: Int,
    @JvmField var pixels: Long,
    @JvmField var anchor: ParchmentAnchor?,
    @JvmField val target: PendingScrollTarget?,
    @JvmField val afterJump: Long = 0L,
) {
    @JvmField var fraction: Double = 0.0

    @JvmField var motionOrigin: Long = 0L

    @JvmField var prepend: ExtentResolveResult? = null

    @JvmField var onPlacement: (() -> Unit)? = null

    // Only the matching placement may finish a restore. The list is already retained
    // in the current layout snapshot.
    @JvmField var measuredItems: List<ParchmentItemInfo>? = null
}

// After restoration a lookahead can still predict a larger window than the visible
// one on every frame. Reuse one buffer for the live edge and its fractional input.
internal fun ParchmentState.retainForLookahead(previousOffset: Long?) {
    if (restoringPosition) return
    val target =
        if (pendingJumpIndex >= 0) {
            PendingScrollTarget(pendingJumpIndex, pendingJumpScrollOffset)
        } else {
            pendingTarget
        }
    if (target != null) {
        val drag = scrollEngine.postJumpPixels
        val saved = PendingRestoreState(target.index, target.scrollOffset, 0L, null, target, drag)
        saved.fraction = scrollEngine.postJumpFraction
        pendingRestore = saved
    } else if (previousOffset != null) {
        anchor?.let { retainLiveEdge(it, previousOffset) }
    }
}

private fun ParchmentState.retainLiveEdge(
    current: ParchmentAnchor,
    previousOffset: Long,
) {
    val saved = prediction ?: PendingRestoreState(0, 0, 0L, null, null).also { prediction = it }
    saved.motionOrigin = previousOffset
    saved.firstIndex = firstVisibleItemIndex
    saved.firstOffset = firstVisibleItemScrollOffset
    saved.pixels = scrollEngine.offset
    saved.fraction = scrollEngine.fraction
    // A deferred drag has already moved the engine, but the last measured key still
    // describes the old edge. Carry that movement through either predicted size.
    val movement = saved.pixels - previousOffset
    saved.anchor =
        if (movement == 0L) {
            current
        } else {
            val edge = current.edgeFromPadding.toLong() - movement
            val bounded = edge.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong())
            ParchmentAnchor(current.itemId, current.position, bounded.toInt())
        }
    pendingRestore = saved
}

// The first lookahead can consume a prepend in the extent cache. Keep the policy
// available until the ordinary layout has used it with the actual constraints.
internal fun ParchmentState.predictedPrepend(result: ExtentResolveResult): ExtentResolveResult? {
    val saved = pendingRestore
    if (saved == null || saved !== prediction) return null
    if (result.mode == ExtentReuseMode.PREPENDED) saved.prepend = result
    return saved.prepend
}

internal fun ParchmentState.dispatchPrependEvent(
    callback: ((ParchmentPrependEvent) -> Unit)?,
    event: ParchmentPrependEvent,
) {
    if (callback == null) return
    if (predictingPosition) {
        pendingRestore?.onPlacement = { PrependAnchorCore.dispatchPrependEvent(callback, event) }
    } else {
        PrependAnchorCore.dispatchPrependEvent(callback, event)
    }
}

internal inline fun ParchmentState.finishRestore(
    items: List<ParchmentItemInfo>,
    onCommit: () -> Unit,
) {
    val saved = pendingRestore ?: return
    if (saved.measuredItems !== items) return
    onCommit()
    val onPlacement = saved.onPlacement
    discardRestore()
    onPlacement?.invoke()
}

internal fun ParchmentState.discardRestore() {
    val restore = pendingRestore ?: return
    restore.measuredItems = null
    restore.onPlacement = null
    restore.prepend = null
    pendingRestore = null
}
