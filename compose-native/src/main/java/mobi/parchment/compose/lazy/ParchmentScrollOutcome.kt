// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import mobi.parchment.compose.lazy.internal.core.CircularVirtualSpace
import mobi.parchment.compose.lazy.internal.core.animateToTarget

/**
 * Deterministic outcome returned by [ParchmentState.revealItem].
 */
@Immutable
public enum class ParchmentScrollOutcome {
    /** The target item is now completely revealed inside the visible viewport. */
    COMPLETED,

    /** User touch or external scroll interrupted the reveal before completion. */
    INTERRUPTED,

    /** A newer programmatic scroll command superseded this reveal. */
    REPLACED,

    /** The target stable key was missing before or removed during the reveal. */
    TARGET_REMOVED,
}

/**
 * Reveals the item identified by stable [key] inside the visible viewport, returning a
 * deterministic [ParchmentScrollOutcome] distinguishing completion, user interruption,
 * programmatic replacement, and target removal.
 *
 * @param key stable ID of the item to reveal
 * @param animate whether to scroll smoothly to the target
 * @return the completion, interruption, replacement or removal outcome
 */
public suspend fun ParchmentState.revealItem(
    key: Long,
    animate: Boolean = true,
): ParchmentScrollOutcome {
    val generation = ++scrollCommandGeneration
    val initialIndex = targetResolver?.indexForKey(key) ?: -1
    val earlyOutcome =
        when {
            initialIndex < 0 -> ParchmentScrollOutcome.TARGET_REMOVED
            targetResolver?.needsRemeasure != true && isItemCompletelyVisible(key) -> ParchmentScrollOutcome.COMPLETED
            scrollMutations.inProgress && targetResolver?.deferredJumps != null -> ParchmentScrollOutcome.INTERRUPTED
            else -> null
        }
    return earlyOutcome ?: executeRevealScroll(key, animate, generation)
}

private suspend fun ParchmentState.executeRevealScroll(
    key: Long,
    animate: Boolean,
    generation: Int,
): ParchmentScrollOutcome =
    try {
        var finalTarget: Long? = null
        scroll {
            val resolver = refreshedResolver()
            val resolvedIndex = resolver?.indexForKey(key) ?: -1
            val target = if (resolvedIndex >= 0) resolver?.scrollOffsetForItem(resolvedIndex, 0) else null
            finalTarget = target
            if (resolver != null && target != null) {
                applyScrollRequest(resolvedIndex, 0, target, animate)
                if (animate) {
                    val correction =
                        animateToTarget(this@executeRevealScroll, target, resolver.viewportExtent) {
                            val latestResolver = targetResolver
                            val latestIndex = latestResolver?.indexForKey(key) ?: -1
                            val refreshed =
                                if (latestIndex >= 0) latestResolver?.scrollOffsetForItem(latestIndex, 0) else null
                            finalTarget = refreshed
                            refreshed
                        }
                    if (correction != null && finalTarget != null) scrollEngine.jumpTo(correction)
                }
            }
        }
        resolveRevealPostState(key, generation, finalTarget)
    } catch (cancelled: CancellationException) {
        if (!currentCoroutineContext().isActive) {
            throw cancelled
        }
        if (scrollCommandGeneration != generation) {
            ParchmentScrollOutcome.REPLACED
        } else {
            ParchmentScrollOutcome.INTERRUPTED
        }
    }

private fun ParchmentState.resolveRevealPostState(
    key: Long,
    generation: Int,
    targetOffset: Long?,
): ParchmentScrollOutcome {
    val resolver = targetResolver
    val resolvedIndex = resolver?.indexForKey(key) ?: -1
    return when {
        scrollCommandGeneration != generation -> ParchmentScrollOutcome.REPLACED
        resolvedIndex < 0 -> ParchmentScrollOutcome.TARGET_REMOVED
        resolver?.needsRemeasure == true -> ParchmentScrollOutcome.INTERRUPTED
        isRevealSatisfied(key, targetOffset, resolver?.viewportExtent ?: 0) -> ParchmentScrollOutcome.COMPLETED
        else -> ParchmentScrollOutcome.INTERRUPTED
    }
}

private fun ParchmentState.isRevealSatisfied(
    key: Long,
    targetOffset: Long?,
    viewportExtent: Int,
): Boolean {
    val info = layoutInfo
    if (info.visibleItemsInfo.isNotEmpty() && info.viewportStartOffset == scrollOffsetPixels) {
        return isItemVisibleInViewport(key)
    }
    return isItemVisibleInViewport(key) || isTargetOffsetReached(targetOffset, viewportExtent)
}

private fun ParchmentState.isTargetOffsetReached(
    targetOffset: Long?,
    viewportExtent: Int,
): Boolean {
    if (targetOffset == null) return false
    val current = scrollOffsetPixels
    val windowEnd = current + viewportExtent.coerceAtLeast(0).toLong()
    return targetOffset == current || (viewportExtent > 0 && targetOffset in current until windowEnd)
}

internal fun ParchmentState.isItemVisibleInViewport(key: Long): Boolean {
    val info = layoutInfo
    val item = info.visibleItemsInfo.firstOrNull { it.key == key } ?: return false
    val vertical = info.orientation == Orientation.Vertical
    val start = (if (vertical) item.offset.y else item.offset.x).toLong() - info.viewportOriginPx
    val extent = if (vertical) item.size.height else item.size.width
    val viewportMain = if (vertical) info.viewportSize.height else info.viewportSize.width
    val mirrored =
        CircularVirtualSpace.isEffectiveReverseScrolling(
            info.orientation,
            info.reverseLayout,
            scrollEngine.layoutDirection,
        )
    val contentStart = if (mirrored) info.afterContentPadding else info.beforeContentPadding
    val contentEnd = viewportMain - if (mirrored) info.beforeContentPadding else info.afterContentPadding
    return start + extent.coerceAtLeast(1) > contentStart && start < contentEnd
}

internal fun ParchmentState.isItemCompletelyVisible(key: Long): Boolean {
    val info = layoutInfo
    val item = info.visibleItemsInfo.firstOrNull { it.key == key } ?: return false
    val vertical = info.orientation == Orientation.Vertical
    val start = (if (vertical) item.offset.y else item.offset.x).toLong() - info.viewportOriginPx
    val extent = if (vertical) item.size.height else item.size.width
    val viewportMain = if (vertical) info.viewportSize.height else info.viewportSize.width
    val mirrored =
        CircularVirtualSpace.isEffectiveReverseScrolling(
            info.orientation,
            info.reverseLayout,
            scrollEngine.layoutDirection,
        )
    val contentStart = if (mirrored) info.afterContentPadding else info.beforeContentPadding
    val contentEnd = viewportMain - if (mirrored) info.beforeContentPadding else info.afterContentPadding
    return start >= contentStart && start + extent <= contentEnd
}
