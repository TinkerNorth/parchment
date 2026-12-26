// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive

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
            isItemCompletelyVisible(key) -> ParchmentScrollOutcome.COMPLETED
            else -> null
        }
    return earlyOutcome ?: executeRevealScroll(key, animate, generation)
}

private suspend fun ParchmentState.executeRevealScroll(
    key: Long,
    animate: Boolean,
    generation: Long,
): ParchmentScrollOutcome =
    try {
        scroll {
            val resolver = targetResolver
            val resolvedIndex = resolver?.indexForKey(key) ?: -1
            val target = if (resolvedIndex >= 0) resolver?.scrollOffsetForItem(resolvedIndex, 0) else null
            if (resolver != null && target != null) {
                pendingTarget = null
                if (animate) {
                    animateToTarget(target, resolver.viewportExtent)
                } else {
                    scrollEngine.jumpTo(target)
                }
            }
        }
        resolveRevealPostState(key, generation)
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
    generation: Long,
): ParchmentScrollOutcome =
    when {
        scrollCommandGeneration != generation -> ParchmentScrollOutcome.REPLACED
        (targetResolver?.indexForKey(key) ?: -1) < 0 -> ParchmentScrollOutcome.TARGET_REMOVED
        else -> ParchmentScrollOutcome.COMPLETED
    }

internal fun ParchmentState.isItemCompletelyVisible(key: Long): Boolean {
    val info = layoutInfo
    val item = info.visibleItemsInfo.firstOrNull { it.key == key } ?: return false
    val vertical = info.orientation == Orientation.Vertical
    val start = if (vertical) item.offset.y else item.offset.x
    val extent = if (vertical) item.size.height else item.size.width
    val viewportMain = if (vertical) info.viewportSize.height else info.viewportSize.width
    val contentStart = info.beforeContentPadding
    val contentEnd = viewportMain - info.afterContentPadding
    return start >= contentStart && start + extent <= contentEnd
}
