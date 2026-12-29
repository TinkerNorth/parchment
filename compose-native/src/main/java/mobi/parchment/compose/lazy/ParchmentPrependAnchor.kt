// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Immutable

private const val HASH_MULTIPLIER = 31
private var cachedPrependMainHandler: Handler? = null

internal fun dispatchPrependEvent(
    callback: ((ParchmentPrependEvent) -> Unit)?,
    event: ParchmentPrependEvent,
) {
    if (callback == null) return
    val mainLooper = runCatching { Looper.getMainLooper() }.getOrNull()
    if (mainLooper != null) {
        val handler =
            cachedPrependMainHandler?.takeIf { it.looper === mainLooper }
                ?: Handler(mainLooper).also { cachedPrependMainHandler = it }
        handler.post { callback(event) }
    } else {
        callback(event)
    }
}

/**
 * Policy governing how scroll position responds when items are prepended to the leading edge of a
 * Parchment lazy layout.
 */
@Immutable
public enum class ParchmentPrependAnchorPolicy {
    /**
     * Always maintains the exact viewport pixel position of the previously visible anchor item
     * across top prepends (even when previously positioned at index `0`, offset `0`), emitting a
     * [ParchmentPrependEvent] so callers can display a "New items" affordance.
     */
    MAINTAIN_VIEWPORT_ANCHOR,

    /**
     * Keeps the viewport pinned at scroll offset `0` when already resting at the very start so
     * newly prepended items appear immediately; otherwise maintains the exact viewport pixel edge
     * of the current reading anchor with zero jump and emits [ParchmentPrependEvent].
     */
    PIN_START_IF_AT_START,

    /** Leaves the current scroll offset untouched across top prepends. */
    NONE,
}

/**
 * Immutable event emitted when a top prepend is absorbed by a Parchment lazy layout while holding
 * the viewport anchored to an existing item.
 *
 * @property prependedCount positive number of items inserted before the previous leading item
 * @property firstNewItemIndex nonnegative index of the first newly prepended item (`0`)
 * @property anchorKey stable 64-bit key of the existing item kept anchored in the viewport
 */
@Immutable
public class ParchmentPrependEvent(
    public val prependedCount: Int,
    public val firstNewItemIndex: Int,
    public val anchorKey: Long,
) {
    init {
        require(prependedCount > 0) { "prependedCount must be positive." }
        require(firstNewItemIndex >= 0) { "firstNewItemIndex must be nonnegative." }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentPrependEvent) return false
        return prependedCount == other.prependedCount &&
            firstNewItemIndex == other.firstNewItemIndex &&
            anchorKey == other.anchorKey
    }

    override fun hashCode(): Int {
        var result = prependedCount
        result = HASH_MULTIPLIER * result + firstNewItemIndex
        result = HASH_MULTIPLIER * result + anchorKey.hashCode()
        return result
    }

    override fun toString(): String =
        "ParchmentPrependEvent(prependedCount=$prependedCount, " +
            "firstNewItemIndex=$firstNewItemIndex, anchorKey=$anchorKey)"
}

internal class PrependAnchorOptions(
    val policy: ParchmentPrependAnchorPolicy = ParchmentPrependAnchorPolicy.PIN_START_IF_AT_START,
    val onPrepend: ((ParchmentPrependEvent) -> Unit)? = null,
) {
    companion object {
        val Default: PrependAnchorOptions = PrependAnchorOptions()
    }
}

internal enum class ExtentReuseMode {
    UNCHANGED,
    APPENDED,
    PREPENDED,
    REBUILT,
}

internal class ExtentResolveResult(
    val mode: ExtentReuseMode,
    val prependedCount: Int = 0,
    val oldFirstId: Long = 0L,
    val hasOldFirstId: Boolean = false,
) {
    val isReusable: Boolean
        get() = mode == ExtentReuseMode.UNCHANGED || mode == ExtentReuseMode.APPENDED
}

internal class SnapshotBoundaryMeta(
    val count: Int,
    val firstId: Long,
    val secondId: Long,
    val lastId: Long,
) {
    companion object {
        val Empty: SnapshotBoundaryMeta = SnapshotBoundaryMeta(0, 0L, 0L, 0L)

        fun capture(snapshot: ParchmentSnapshot): SnapshotBoundaryMeta {
            val count = snapshot.itemCount
            return if (count <= 0) {
                Empty
            } else {
                SnapshotBoundaryMeta(
                    count = count,
                    firstId = snapshot.idAt(0),
                    secondId = if (count >= 2) snapshot.idAt(1) else snapshot.idAt(0),
                    lastId = snapshot.idAt(count - 1),
                )
            }
        }
    }
}

internal class ResolvedPrependTarget(
    val pinToStart: Boolean,
    val anchorPosition: Int,
    val anchorEdgeFromPadding: Int,
    val event: ParchmentPrependEvent?,
)

internal fun isAnchorStable(
    provider: ParchmentSnapshot,
    anchor: ParchmentAnchor?,
    oldCount: Int,
): Boolean {
    if (anchor == null) return true
    val pos = anchor.position
    return pos in 0 until oldCount && pos < provider.itemCount && provider.idAt(pos) == anchor.itemId
}

internal fun isSnapshotUnchanged(
    provider: ParchmentSnapshot,
    prev: SnapshotBoundaryMeta,
    anchor: ParchmentAnchor?,
): Boolean {
    val count = provider.itemCount
    val countMatch = prev.count > 0 && count == prev.count
    val endsMatch = countMatch && provider.idAt(0) == prev.firstId && provider.idAt(count - 1) == prev.lastId
    val secondMatch = count < 2 || provider.idAt(1) == prev.secondId
    return endsMatch && secondMatch && isAnchorStable(provider, anchor, prev.count)
}

internal fun detectPrependDelta(
    provider: ParchmentSnapshot,
    prev: SnapshotBoundaryMeta,
    anchor: ParchmentAnchor?,
): Int {
    val newCount = provider.itemCount
    val firstMovedTo = if (prev.count > 0 && newCount > 0) provider.positionForStableId(prev.firstId) else -1
    val retainedOld = if (firstMovedTo > 0) minOf(prev.count, newCount - firstMovedTo) else 0
    if (retainedOld <= 0) return 0
    val secondConsistent = isSecondItemConsistent(provider, prev, firstMovedTo, retainedOld)
    val tailConsistent = newCount != prev.count + firstMovedTo || provider.idAt(newCount - 1) == prev.lastId
    val anchorConsistent = isPrependAnchorConsistent(provider, anchor, firstMovedTo, retainedOld)
    return if (secondConsistent && tailConsistent && anchorConsistent) firstMovedTo else 0
}

internal fun resolvePrependAnchor(
    provider: ParchmentSnapshot,
    previousOffset: Long,
    previousAnchor: ParchmentAnchor?,
    resolveResult: ExtentResolveResult,
    policy: ParchmentPrependAnchorPolicy,
): ResolvedPrependTarget? {
    if (resolveResult.mode != ExtentReuseMode.PREPENDED || resolveResult.prependedCount <= 0) return null
    return when (policy) {
        ParchmentPrependAnchorPolicy.NONE -> null
        ParchmentPrependAnchorPolicy.PIN_START_IF_AT_START -> {
            val anchorAtTop =
                previousAnchor == null ||
                    (previousAnchor.position == 0 && previousAnchor.edgeFromPadding >= 0)
            if (previousOffset == 0L && anchorAtTop) {
                ResolvedPrependTarget(
                    pinToStart = true,
                    anchorPosition = 0,
                    anchorEdgeFromPadding = 0,
                    event = null,
                )
            } else {
                buildAnchoredPrependTarget(provider, previousAnchor, resolveResult)
            }
        }
        ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR ->
            buildAnchoredPrependTarget(provider, previousAnchor, resolveResult)
    }
}

private fun isSecondItemConsistent(
    provider: ParchmentSnapshot,
    prev: SnapshotBoundaryMeta,
    firstMovedTo: Int,
    retainedOld: Int,
): Boolean {
    if (prev.count < 2) return true
    val secondMovedTo = provider.positionForStableId(prev.secondId)
    return if (retainedOld >= 2) {
        secondMovedTo == firstMovedTo + 1
    } else {
        secondMovedTo < 0
    }
}

private fun isPrependAnchorConsistent(
    provider: ParchmentSnapshot,
    anchor: ParchmentAnchor?,
    firstMovedTo: Int,
    retainedOld: Int,
): Boolean {
    if (anchor == null) return true
    val movedPos = provider.positionForStableId(anchor.itemId)
    return if (movedPos >= 0) {
        movedPos == anchor.position + firstMovedTo
    } else {
        anchor.position >= retainedOld
    }
}

private fun buildAnchoredPrependTarget(
    provider: ParchmentSnapshot,
    previousAnchor: ParchmentAnchor?,
    resolveResult: ExtentResolveResult,
): ResolvedPrependTarget? {
    val anchorMoved = previousAnchor?.let { provider.positionForStableId(it.itemId) } ?: -1
    val firstMoved = if (resolveResult.hasOldFirstId) provider.positionForStableId(resolveResult.oldFirstId) else -1
    return when {
        previousAnchor != null && anchorMoved >= 0 ->
            ResolvedPrependTarget(
                pinToStart = false,
                anchorPosition = anchorMoved,
                anchorEdgeFromPadding = previousAnchor.edgeFromPadding,
                event = ParchmentPrependEvent(resolveResult.prependedCount, 0, previousAnchor.itemId),
            )
        firstMoved >= 0 ->
            ResolvedPrependTarget(
                pinToStart = false,
                anchorPosition = firstMoved,
                anchorEdgeFromPadding = 0,
                event = ParchmentPrependEvent(resolveResult.prependedCount, 0, resolveResult.oldFirstId),
            )
        else -> null
    }
}
