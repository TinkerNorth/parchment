// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.core

import android.os.Handler
import android.os.Looper
import mobi.parchment.compose.lazy.ParchmentAnchor
import mobi.parchment.compose.lazy.ParchmentPrependAnchorPolicy
import mobi.parchment.compose.lazy.ParchmentPrependEvent
import mobi.parchment.compose.lazy.ParchmentSnapshot
import mobi.parchment.compose.lazy.SegmentedSnapshot
import mobi.parchment.compose.lazy.SnapshotItemProvider
import mobi.parchment.compose.lazy.findStableIdNear

private const val SMALL_SNAPSHOT = 256
private const val MIN_COUNT_FOR_SECOND = 2
private const val MIN_COUNT_FOR_THIRD = 3

internal class PrependAnchorOptions(
    @JvmField val policy: ParchmentPrependAnchorPolicy = ParchmentPrependAnchorPolicy.PIN_START_IF_AT_START,
    @JvmField val onPrepend: ((ParchmentPrependEvent) -> Unit)? = null,
)

internal enum class ExtentReuseMode {
    UNCHANGED,
    APPENDED,
    PREPENDED,
    REBUILT,
}

internal class ExtentResolveResult(
    @JvmField val mode: ExtentReuseMode,
    @JvmField val prependedCount: Int = 0,
    @JvmField val oldFirstId: Long = 0L,
    @JvmField val hasOldFirstId: Boolean = false,
    @JvmField val insertIndex: Int = 0,
) {
    val isReusable: Boolean
        get() = mode == ExtentReuseMode.UNCHANGED || mode == ExtentReuseMode.APPENDED
}

/**
 * Bounded snapshot fingerprint supporting pure tail append, trailing
 * LoadState-footer append, leading static-header/separator prepend, and rotation rejection.
 */
internal class SnapshotBoundaryMeta(
    snapshot: ParchmentSnapshot?,
) {
    private val source = if (snapshot is SnapshotItemProvider) snapshot.snapshot else snapshot
    private val smallIds: LongArray?

    @JvmField val count: Int

    @JvmField val firstId: Long

    @JvmField val secondId: Long

    @JvmField val thirdId: Long

    @JvmField val midIndex: Int

    @JvmField val midId: Long

    @JvmField val penultimateId: Long

    @JvmField val lastId: Long

    init {
        smallIds =
            if (source is SegmentedSnapshot && source.itemCount <= SMALL_SNAPSHOT) {
                LongArray(source.itemCount) { source.idAt(it) }
            } else {
                null
            }
        val size = snapshot?.itemCount ?: 0
        if (snapshot == null || size <= 0) {
            count = 0
            firstId = 0L
            secondId = 0L
            thirdId = 0L
            midIndex = 0
            midId = 0L
            penultimateId = 0L
            lastId = 0L
        } else {
            count = size
            firstId = snapshot.idAt(0)
            secondId = if (size >= MIN_COUNT_FOR_SECOND) snapshot.idAt(1) else firstId
            thirdId = if (size >= MIN_COUNT_FOR_THIRD) snapshot.idAt(2) else secondId
            midIndex = size ushr 1
            midId = snapshot.idAt(midIndex)
            penultimateId = if (size >= MIN_COUNT_FOR_SECOND) snapshot.idAt(size - 2) else firstId
            lastId = snapshot.idAt(size - 1)
        }
    }

    fun refreshed(provider: SnapshotItemProvider): SnapshotBoundaryMeta =
        if (provider.snapshot === source) this else PrependAnchorCore.capture(provider)

    fun afterRebuild(
        provider: ParchmentSnapshot,
        anchor: ParchmentAnchor?,
    ): ExtentResolveResult {
        val packed = PrependAnchorCore.detectPrependPacked(provider, this, anchor)
        return if (packed < 0L) {
            ExtentResolveResult(ExtentReuseMode.REBUILT)
        } else {
            ExtentResolveResult(
                mode = ExtentReuseMode.PREPENDED,
                prependedCount = PrependAnchorCore.unpackDelta(packed),
                oldFirstId = PrependAnchorCore.unpackAnchorFirstId(packed, this),
                hasOldFirstId = true,
                insertIndex = PrependAnchorCore.unpackInsertIndex(packed),
            )
        }
    }

    fun containsMovedKey(
        next: ParchmentSnapshot,
        start: Int,
        delta: Int,
    ): Boolean {
        val stable = source?.takeUnless { it is SegmentedSnapshot }
        if (stable == null && smallIds == null) return false
        val probes = minOf(delta, SMALL_SNAPSHOT)
        return (start until start + probes).any { index ->
            val id = next.idAt(index)
            (stable?.positionForStableId(id) ?: -1) >= 0 || smallIds?.contains(id) == true
        }
    }
}

internal class ResolvedPrependTarget(
    @JvmField val pinToStart: Boolean,
    @JvmField val anchorPosition: Int,
    @JvmField val anchorEdgeFromPadding: Int,
    @JvmField val event: ParchmentPrependEvent?,
)

internal object PrependAnchorCore {
    val DEFAULT_OPTIONS: PrependAnchorOptions = PrependAnchorOptions()
    val EMPTY_BOUNDARY: SnapshotBoundaryMeta = SnapshotBoundaryMeta(null)

    private const val MIN_COUNT_FOR_SECOND = 2
    private const val MIN_COUNT_FOR_THIRD = 3
    private const val INT_BITS = 32
    private const val LOW_INT_MASK = 0xFFFF_FFFFL
    private const val MERGED_SEPARATOR = 2L shl INT_BITS
    private var cachedMainHandler: Handler? = null

    fun capture(snapshot: ParchmentSnapshot): SnapshotBoundaryMeta =
        if (snapshot.itemCount <= 0) EMPTY_BOUNDARY else SnapshotBoundaryMeta(snapshot)

    fun dispatchPrependEvent(
        callback: ((ParchmentPrependEvent) -> Unit)?,
        event: ParchmentPrependEvent,
    ) {
        if (callback == null) return
        val mainLooper = runCatching { Looper.getMainLooper() }.getOrNull()
        if (mainLooper != null) {
            val handler =
                cachedMainHandler?.takeIf { it.looper === mainLooper }
                    ?: Handler(mainLooper).also { cachedMainHandler = it }
            handler.post { callback(event) }
        } else {
            callback(event)
        }
    }

    fun isSnapshotUnchanged(
        provider: ParchmentSnapshot,
        prev: SnapshotBoundaryMeta,
        anchor: ParchmentAnchor?,
    ): Boolean {
        val count = provider.itemCount
        val endsMatch =
            prev.count > 0 &&
                count == prev.count &&
                provider.idAt(0) == prev.firstId &&
                provider.idAt(count - 1) == prev.lastId
        val secondThirdOk =
            endsMatch &&
                (count < MIN_COUNT_FOR_SECOND || provider.idAt(1) == prev.secondId) &&
                (count < MIN_COUNT_FOR_THIRD || provider.idAt(2) == prev.thirdId)
        val midPenOk =
            secondThirdOk &&
                provider.idAt(prev.midIndex) == prev.midId &&
                (count < MIN_COUNT_FOR_SECOND || provider.idAt(count - 2) == prev.penultimateId)
        return midPenOk && PrependBoundaryVerifier.isAnchorStable(provider, anchor, prev.count)
    }

    /**
     * Returns `0` for pure tail append, `1` for append before a stable trailing footer, or `-1`
     * when the snapshot transition is not an O(1) append.
     */
    fun detectAppendFooterCount(
        provider: ParchmentSnapshot,
        prev: SnapshotBoundaryMeta,
        anchor: ParchmentAnchor?,
    ): Int {
        val oldCount = prev.count
        val newCount = provider.itemCount
        val grewWithSameLead =
            oldCount > 0 &&
                newCount > oldCount &&
                provider.idAt(0) == prev.firstId &&
                (oldCount < MIN_COUNT_FOR_THIRD || provider.idAt(1) == prev.secondId)
        return when {
            !grewWithSameLead -> -1
            PrependBoundaryVerifier.matchesPureTailAppend(provider, prev, anchor) -> 0
            PrependBoundaryVerifier.matchesFooterTailAppend(provider, prev, anchor) -> 1
            else -> -1
        }
    }

    /**
     * Returns a packed prepend or `-1L` for other changes. The low word holds the net increase
     * before the first retained row. The high word distinguishes insertion at zero, insertion
     * after a header, and replacement of a leading separator.
     */
    fun detectPrependPacked(
        provider: ParchmentSnapshot,
        prev: SnapshotBoundaryMeta,
        anchor: ParchmentAnchor?,
    ): Long {
        val oldCount = prev.count
        if (oldCount <= 0 || provider.itemCount <= 0) return -1L
        val firstMovedTo = provider.positionForStableId(prev.firstId)
        return when {
            firstMovedTo > 0 ->
                if (PrependBoundaryVerifier.verifyAligned(provider, prev, anchor, 0, firstMovedTo)) {
                    firstMovedTo.toLong() and LOW_INT_MASK
                } else {
                    -1L
                }
            firstMovedTo == 0 && oldCount >= MIN_COUNT_FOR_SECOND -> {
                val delta = provider.positionForStableId(prev.secondId) - 1
                if (delta > 0 && PrependBoundaryVerifier.verifyAligned(provider, prev, anchor, 1, delta)) {
                    (1L shl INT_BITS) or (delta.toLong() and LOW_INT_MASK)
                } else {
                    -1L
                }
            }
            firstMovedTo < 0 && oldCount >= MIN_COUNT_FOR_SECOND -> {
                val delta = provider.positionForStableId(prev.secondId) - 1
                if (delta > 0 && PrependBoundaryVerifier.verifyMergedSeparator(provider, prev, anchor, delta)) {
                    MERGED_SEPARATOR or (delta.toLong() and LOW_INT_MASK)
                } else {
                    -1L
                }
            }
            else -> -1L
        }
    }

    fun unpackInsertIndex(packed: Long): Int = ((packed ushr INT_BITS).toInt()) and 1

    fun replacesLeadingSeparator(packed: Long): Boolean = (packed and MERGED_SEPARATOR) != 0L

    fun unpackDelta(packed: Long): Int = (packed and LOW_INT_MASK).toInt()

    fun unpackAnchorFirstId(
        packed: Long,
        prev: SnapshotBoundaryMeta,
    ): Long {
        val upper = (packed ushr INT_BITS).toInt()
        return if (upper != 0) prev.secondId else prev.firstId
    }

    fun resolvePrependAnchor(
        provider: ParchmentSnapshot,
        previousOffset: Long,
        previousAnchor: ParchmentAnchor?,
        resolveResult: ExtentResolveResult,
        policy: ParchmentPrependAnchorPolicy,
    ): ResolvedPrependTarget? {
        if (resolveResult.mode != ExtentReuseMode.PREPENDED || resolveResult.prependedCount <= 0) return null
        return if (policy == ParchmentPrependAnchorPolicy.NONE) {
            null
        } else if (policy == ParchmentPrependAnchorPolicy.PIN_START_IF_AT_START) {
            val anchorAtTop =
                previousAnchor == null ||
                    (previousAnchor.position <= resolveResult.insertIndex && previousAnchor.edgeFromPadding >= 0)
            if (previousOffset == 0L && anchorAtTop) {
                ResolvedPrependTarget(true, 0, 0, null)
            } else {
                PrependBoundaryVerifier.buildAnchoredTarget(provider, previousAnchor, resolveResult)
            }
        } else {
            PrependBoundaryVerifier.buildAnchoredTarget(provider, previousAnchor, resolveResult)
        }
    }
}

private object PrependBoundaryVerifier {
    private const val MIN_COUNT_FOR_SECOND = 2
    private const val MIN_COUNT_FOR_THIRD = 3

    fun isAnchorStable(
        provider: ParchmentSnapshot,
        anchor: ParchmentAnchor?,
        oldCount: Int,
    ): Boolean {
        if (anchor == null) return true
        val pos = anchor.position
        return pos in 0 until oldCount && pos < provider.itemCount && provider.idAt(pos) == anchor.itemId
    }

    fun matchesPureTailAppend(
        provider: ParchmentSnapshot,
        prev: SnapshotBoundaryMeta,
        anchor: ParchmentAnchor?,
    ): Boolean =
        provider.idAt(prev.count - 1) == prev.lastId &&
            provider.idAt(prev.midIndex) == prev.midId &&
            isAnchorStable(provider, anchor, prev.count)

    fun matchesFooterTailAppend(
        provider: ParchmentSnapshot,
        prev: SnapshotBoundaryMeta,
        anchor: ParchmentAnchor?,
    ): Boolean {
        val oldCount = prev.count
        val newCount = provider.itemCount
        val footerEndsOk =
            oldCount >= MIN_COUNT_FOR_SECOND &&
                provider.idAt(oldCount - 2) == prev.penultimateId &&
                provider.idAt(newCount - 1) == prev.lastId
        val midOk = prev.midIndex >= oldCount - 1 || provider.idAt(prev.midIndex) == prev.midId
        val anchorOk =
            anchor == null ||
                (anchor.position == oldCount - 1 && anchor.itemId == prev.lastId) ||
                isAnchorStable(provider, anchor, oldCount - 1)
        return footerEndsOk && midOk && anchorOk
    }

    fun verifyAligned(
        provider: ParchmentSnapshot,
        prev: SnapshotBoundaryMeta,
        anchor: ParchmentAnchor?,
        insertIndex: Int,
        delta: Int,
    ): Boolean {
        val retainedOld = minOf(prev.count, provider.itemCount - delta)
        val minRetained = insertIndex + 1
        val guardOk = retainedOld >= minRetained && isRotationGuardSatisfied(provider, prev, insertIndex, delta)
        val interiorOk =
            guardOk &&
                isItemConsistent(provider, prev, insertIndex + 1, delta, retainedOld) &&
                isMidAndTailConsistent(provider, prev, insertIndex, delta, retainedOld)
        return interiorOk && isPrependAnchorConsistent(provider, anchor, insertIndex, delta, retainedOld)
    }

    fun verifyMergedSeparator(
        provider: ParchmentSnapshot,
        prev: SnapshotBoundaryMeta,
        anchor: ParchmentAnchor?,
        delta: Int,
    ): Boolean {
        val retainedOld = minOf(prev.count, provider.itemCount - delta)
        val guardOk =
            retainedOld >= MIN_COUNT_FOR_SECOND &&
                isRotationGuardSatisfied(provider, prev, 0, delta) &&
                provider.idAt(1) != prev.lastId
        val interiorOk =
            guardOk &&
                isItemConsistent(provider, prev, 2, delta, retainedOld) &&
                isMidAndTailConsistent(provider, prev, 1, delta, retainedOld)
        val anchorOk =
            anchor == null ||
                anchor.position == 0 ||
                isPrependAnchorConsistent(provider, anchor, 1, delta, retainedOld)
        return interiorOk && anchorOk
    }

    fun buildAnchoredTarget(
        provider: ParchmentSnapshot,
        previousAnchor: ParchmentAnchor?,
        resolveResult: ExtentResolveResult,
    ): ResolvedPrependTarget? {
        val anchorMoved =
            previousAnchor?.let {
                val shifted = if (it.position < resolveResult.insertIndex) 0 else resolveResult.prependedCount
                provider.findStableIdNear(it.itemId, it.position + shifted)
            } ?: -1
        val firstMoved =
            if (anchorMoved < 0 && resolveResult.hasOldFirstId) {
                provider.findStableIdNear(resolveResult.oldFirstId, resolveResult.prependedCount)
            } else {
                -1
            }
        return when {
            previousAnchor != null && anchorMoved >= 0 ->
                ResolvedPrependTarget(
                    pinToStart = false,
                    anchorPosition = anchorMoved,
                    anchorEdgeFromPadding = previousAnchor.edgeFromPadding,
                    event =
                        ParchmentPrependEvent(
                            prependedCount = resolveResult.prependedCount,
                            firstNewItemIndex = resolveResult.insertIndex,
                            anchorKey = previousAnchor.itemId,
                        ),
                )
            firstMoved >= 0 ->
                ResolvedPrependTarget(
                    pinToStart = false,
                    anchorPosition = firstMoved,
                    anchorEdgeFromPadding = 0,
                    event =
                        ParchmentPrependEvent(
                            prependedCount = resolveResult.prependedCount,
                            firstNewItemIndex = resolveResult.insertIndex,
                            anchorKey = resolveResult.oldFirstId,
                        ),
                )
            else -> null
        }
    }

    private fun isRotationGuardSatisfied(
        provider: ParchmentSnapshot,
        prev: SnapshotBoundaryMeta,
        insertIndex: Int,
        delta: Int,
    ): Boolean {
        val count = provider.itemCount
        val evictsTail = count - delta < prev.count
        val tailRetained =
            count >= MIN_COUNT_FOR_SECOND &&
                provider.idAt(count - 1) == prev.lastId &&
                provider.idAt(count - 2) == prev.penultimateId
        if ((evictsTail && tailRetained) || prev.containsMovedKey(provider, insertIndex, delta)) return false
        val firstInserted = provider.idAt(insertIndex)
        val singleOk = firstInserted != prev.lastId
        val multiOk =
            prev.count < MIN_COUNT_FOR_SECOND ||
                (
                    firstInserted != prev.midId &&
                        firstInserted != prev.penultimateId &&
                        provider.idAt(insertIndex + delta - 1) != prev.lastId
                )
        return singleOk && multiOk
    }

    private fun isItemConsistent(
        provider: ParchmentSnapshot,
        prev: SnapshotBoundaryMeta,
        oldIndex: Int,
        delta: Int,
        retainedOld: Int,
    ): Boolean {
        val requiredCount = oldIndex + 1
        if (prev.count < requiredCount) return true
        val oldId = if (oldIndex == 1) prev.secondId else prev.thirdId
        val movedTo = provider.positionForStableId(oldId)
        return if (retainedOld >= requiredCount) movedTo == delta + oldIndex else movedTo < 0
    }

    private fun isMidAndTailConsistent(
        provider: ParchmentSnapshot,
        prev: SnapshotBoundaryMeta,
        insertIndex: Int,
        delta: Int,
        retainedOld: Int,
    ): Boolean {
        val newCount = provider.itemCount
        val midIndex = prev.midIndex
        val midOk =
            midIndex < insertIndex ||
                midIndex >= retainedOld ||
                (midIndex + delta in 0 until newCount && provider.idAt(midIndex + delta) == prev.midId)
        val tailOk = newCount != prev.count + delta || provider.idAt(newCount - 1) == prev.lastId
        return midOk && tailOk
    }

    private fun isPrependAnchorConsistent(
        provider: ParchmentSnapshot,
        anchor: ParchmentAnchor?,
        insertIndex: Int,
        delta: Int,
        retainedOld: Int,
    ): Boolean =
        when {
            anchor == null -> true
            anchor.position < insertIndex ->
                anchor.position < provider.itemCount && provider.idAt(anchor.position) == anchor.itemId
            anchor.position < retainedOld -> provider.idAt(anchor.position + delta) == anchor.itemId
            else -> provider.positionForStableId(anchor.itemId) < 0
        }
}
