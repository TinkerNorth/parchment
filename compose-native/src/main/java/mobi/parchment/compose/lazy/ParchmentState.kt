// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.os.Bundle
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.MutatorMutex
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.lazy.layout.LazyLayoutPinnedItemList
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import mobi.parchment.compose.lazy.internal.core.CarouselPageSource
import mobi.parchment.compose.lazy.internal.core.PendingScrollTarget
import mobi.parchment.compose.lazy.internal.core.ScrollTargetResolver
import mobi.parchment.compose.lazy.internal.core.SpatialScrollEngine
import mobi.parchment.compose.lazy.internal.core.animateToTarget
import mobi.parchment.compose.lazy.internal.focus.ParchmentFocusMemory

private class PendingRestoreState(
    @JvmField var firstIndex: Int,
    @JvmField var firstOffset: Int,
    @JvmField var pixels: Long,
    @JvmField var anchor: ParchmentAnchor?,
    @JvmField val target: PendingScrollTarget?,
    @JvmField val afterJump: Long = 0L,
) {
    @JvmField var fraction: Double = 0.0

    // Only the matching placement may finish a restore. The list is already retained
    // in the current layout snapshot.
    @JvmField var measuredItems: List<ParchmentItemInfo>? = null
}

/**
 * Hoistable, saveable scroll state for native Parchment lazy layouts.
 *
 * A [ParchmentState] owns a 64-bit pixel offset and enforces strict single-owner attachment so
 * two active layouts cannot silently corrupt the same scroll position.
 *
 * @param initialFirstVisibleItemIndex zero-based index to show on the first layout
 * @param initialFirstVisibleItemScrollOffset initial leading offset into the item in pixels
 */
@Stable
public class ParchmentState(
    initialFirstVisibleItemIndex: Int = 0,
    initialFirstVisibleItemScrollOffset: Int = 0,
) : ScrollableState {
    init {
        require(initialFirstVisibleItemIndex >= 0) { "Initial first visible index must be nonnegative." }
    }

    /** [MutableInteractionSource] emitting scroll drag interactions for this layout. */
    public val interactionSource: MutableInteractionSource = MutableInteractionSource()

    /** Lookahead and working-range settings apply on the next measure, including while stationary. */
    public var prefetchConfig: ParchmentPrefetchConfig by mutableStateOf(ParchmentPrefetchConfig.Default)

    private var candidateOverscanState: Int by mutableIntStateOf(0)

    /**
     * Optional nonnegative pre-projection overscan margin in pixels admitted around the viewport
     * so 3D-transformed cards entering from just outside the viewport remain composed and ready.
     */
    public var candidateOverscanPx: Int
        get() = candidateOverscanState
        set(value) {
            require(value >= 0) { "candidateOverscanPx must be nonnegative." }
            candidateOverscanState = value
        }

    internal val scrollEngine: SpatialScrollEngine = SpatialScrollEngine(this)
    internal val pinnedItems: LazyLayoutPinnedItemList = LazyLayoutPinnedItemList()
    internal val focusMemory: ParchmentFocusMemory = ParchmentFocusMemory()
    internal var suppressOffscreenPinned: Boolean = false
    internal var hasFocusedDescendant: Boolean by mutableStateOf(false)
    internal var keyInteractionEpoch: Int by mutableIntStateOf(0)
    internal var anchor: ParchmentAnchor? = null
    internal var carouselAnchorStep: Int = 0
        private set
    internal var totalItemsCount: Int by mutableIntStateOf(0)
    internal var scrollCommandGeneration: Int by mutableIntStateOf(0)
    internal var programmaticJumpGeneration: Int = 0

    // A signed offset can leave the previous row visible, so the first visible index is ambiguous.
    internal var pendingJumpIndex: Int = -1
        private set

    // Keep the signed request separate. A later drag can carry it beyond the Int range.
    internal var pendingJumpScrollOffset: Int = 0
        private set

    internal var targetResolver: ScrollTargetResolver? = null
    internal var pendingTarget: PendingScrollTarget? =
        if (initialFirstVisibleItemIndex > 0 || initialFirstVisibleItemScrollOffset != 0) {
            PendingScrollTarget(initialFirstVisibleItemIndex, initialFirstVisibleItemScrollOffset)
        } else {
            null
        }

    private var pendingRestore: PendingRestoreState? =
        pendingTarget?.let { PendingRestoreState(it.index, it.scrollOffset, 0L, null, it) }

    private var prediction: PendingRestoreState? = null
    private var attachedOwner: Any? = null
    internal val scrollMutations = ScrollMutations(scrollEngine)

    /** First currently visible item index in the attached layout. */
    public var firstVisibleItemIndex: Int by mutableIntStateOf(initialFirstVisibleItemIndex)
        private set

    /** Nonnegative leading scroll offset in pixels of [firstVisibleItemIndex]. */
    public var firstVisibleItemScrollOffset: Int by mutableIntStateOf(initialFirstVisibleItemScrollOffset)
        private set

    private val measuredLayout = mutableStateOf(ParchmentLayoutInfo.Empty)
    private val detachedLayout = mutableStateOf(false)

    // Keep the last measurement for state readers and restoration. Dwell observers need a
    // separate signal when the host goes away or an equal window gets a new provider.
    @get:JvmSynthetic
    internal val layoutDetached: State<Boolean>
        get() = detachedLayout

    /** The applied layout as a read-only observable input for dwell trackers. */
    @get:JvmSynthetic
    internal val layoutState: State<ParchmentLayoutInfo>
        get() = measuredLayout

    /** Latest snapshot-backed [ParchmentLayoutInfo] emitted by the attached measure pass. */
    public var layoutInfo: ParchmentLayoutInfo by measuredLayout
        private set

    /** Current 64-bit cumulative scroll offset in pixels. */
    public val scrollOffsetPixels: Long
        get() = scrollEngine.offset

    override val isScrollInProgress: Boolean
        get() = scrollMutations.inProgress

    override val canScrollForward: Boolean
        get() = scrollEngine.canScrollForward

    override val canScrollBackward: Boolean
        get() = scrollEngine.canScrollBackward

    override val lastScrolledForward: Boolean
        get() = scrollEngine.lastScrolledForward

    override val lastScrolledBackward: Boolean
        get() = scrollEngine.lastScrolledBackward

    override suspend fun scroll(
        scrollPriority: MutatePriority,
        block: suspend ScrollScope.() -> Unit,
    ) {
        scrollMutations.run(scrollPriority, block)
    }

    override fun dispatchRawDelta(delta: Float): Float = scrollEngine.consume(delta)

    /**
     * Jumps immediately to [index] with optional leading [scrollOffset] in pixels.
     *
     * @param index zero-based position in the collection
     * @param scrollOffset leading offset into the item in pixels
     */
    public suspend fun scrollToItem(
        index: Int,
        scrollOffset: Int = 0,
    ): Unit = requestScroll(index, scrollOffset, animate = false)

    /**
     * Smoothly animates scroll position to [index] with optional leading [scrollOffset] in pixels.
     *
     * @param index zero-based position in the collection
     * @param scrollOffset leading offset into the item in pixels
     */
    public suspend fun animateScrollToItem(
        index: Int,
        scrollOffset: Int = 0,
    ): Unit = requestScroll(index, scrollOffset, animate = true)

    internal fun applyScrollRequest(
        index: Int,
        scrollOffset: Int,
        target: Long?,
        animate: Boolean,
    ) {
        scrollEngine.postJumpPixels = 0L
        scrollEngine.postJumpFraction = 0.0
        discardRestore()
        pendingJumpIndex = -1
        pendingTarget = null
        if (target == null) {
            targetResolver?.pageInput?.discardDeferredMovement()
            anchor = null
            pendingTarget = PendingScrollTarget(index, scrollOffset)
            firstVisibleItemIndex = index
            firstVisibleItemScrollOffset = scrollOffset
        } else if (!animate) {
            pendingJumpIndex = index
            pendingJumpScrollOffset = scrollOffset
            scrollEngine.jumpTo(target)
        }
    }

    internal val currentItemCount: Int
        get() = targetResolver?.itemCount ?: totalItemsCount

    internal fun attach(
        owner: Any,
        resolver: ScrollTargetResolver,
    ) {
        check(attachedOwner == null || attachedOwner === owner) {
            "ParchmentState can only be attached to one layout at a time."
        }
        attachedOwner = owner
        targetResolver = resolver
    }

    internal fun detach(owner: Any) {
        if (attachedOwner === owner) {
            attachedOwner = null
            targetResolver = null
            pendingRestore?.measuredItems = null
            detachedLayout.value = true
            hasFocusedDescendant = false
            focusMemory.pendingHeader = null
            scrollEngine.detachHost()
            scrollMutations.interrupt()
        }
    }

    internal fun applyEmptyMeasure(info: ParchmentLayoutInfo) {
        scrollEngine.viewportAvailable = false
        pendingRestore?.measuredItems = null
        layoutInfo = info
        detachedLayout.value = false
        totalItemsCount = info.totalItemsCount
        if (info.totalItemsCount == 0) {
            scrollEngine.updateBounds(0L)
            firstVisibleItemIndex = 0
            firstVisibleItemScrollOffset = 0
            anchor = null
        }
    }

    internal fun prepareForMeasure(reapplyJump: Boolean = false) {
        scrollEngine.viewportAvailable = true
        if (reapplyJump && pendingJumpIndex >= 0) {
            pendingTarget = PendingScrollTarget(pendingJumpIndex, pendingJumpScrollOffset)
            pendingJumpIndex = -1
            anchor = null
        }
        val restore = pendingRestore ?: return
        scrollEngine.restoreSavedOffset(restore.pixels)
        scrollEngine.postJumpPixels = restore.afterJump
        scrollEngine.postJumpFraction = restore.fraction
        pendingTarget = restore.target
        anchor = restore.anchor
    }

    internal val restoringPosition: Boolean
        get() = pendingRestore != null

    internal val predictingPosition: Boolean
        get() = pendingRestore != null && pendingRestore === prediction

    // After restoration a lookahead can still predict a larger window than the visible
    // one on every frame. Reuse one buffer for the live edge and its fractional input.
    internal fun retainForLookahead() {
        if (restoringPosition || pendingTarget != null || pendingJumpIndex >= 0) return
        val current = anchor ?: return
        val saved = prediction ?: PendingRestoreState(0, 0, 0L, null, null).also { prediction = it }
        saved.firstIndex = firstVisibleItemIndex
        saved.firstOffset = firstVisibleItemScrollOffset
        saved.pixels = scrollEngine.offset
        saved.fraction = scrollEngine.fraction
        saved.anchor = current
        pendingRestore = saved
    }

    internal fun finishRestore(items: List<ParchmentItemInfo>) {
        if (pendingRestore?.measuredItems === items) discardRestore()
    }

    internal fun discardRestore() {
        val restore = pendingRestore ?: return
        restore.measuredItems = null
        pendingRestore = null
    }

    internal fun applyMeasureResult(
        info: ParchmentLayoutInfo,
        firstIndex: Int,
        firstOffset: Int,
        nextAnchor: ParchmentAnchor?,
        awaitPlacement: Boolean = false,
    ) {
        if (awaitPlacement) pendingRestore?.measuredItems = info.visibleItemsInfo else discardRestore()
        pendingTarget = null
        pendingJumpIndex = -1
        scrollEngine.postJumpPixels = 0L
        scrollEngine.postJumpFraction = 0.0
        focusMemory.updateInsets(info)
        layoutInfo = info
        detachedLayout.value = false
        totalItemsCount = info.totalItemsCount
        firstVisibleItemIndex = firstIndex
        firstVisibleItemScrollOffset = firstOffset
        anchor = nextAnchor
        carouselAnchorStep = (targetResolver as? CarouselPageSource)?.carouselStep ?: 0
    }

    public companion object {
        private const val KEY_INDEX = "index"
        private const val KEY_OFFSET = "offset"
        private const val KEY_AFTER_JUMP = "after_jump"
        private const val KEY_SCROLL_PIXELS = "scroll_pixels"
        private const val KEY_HAS_ANCHOR = "has_anchor"
        private const val KEY_ANCHOR_ID = "anchor_id"
        private const val KEY_ANCHOR_POSITION = "anchor_position"
        private const val KEY_ANCHOR_EDGE = "anchor_edge"
        private const val KEY_CAROUSEL_STEP = "carousel_step"

        /** Saveable `Bundle` [Saver] preserving 64-bit scroll offset and stable-ID reading anchor. */
        public val Saver: Saver<ParchmentState, Bundle> =
            object : Saver<ParchmentState, Bundle> {
                override fun SaverScope.save(value: ParchmentState): Bundle {
                    val bundle = Bundle()
                    val restore = value.pendingRestore
                    val jump = value.pendingJumpIndex
                    val target =
                        if (jump >= 0) {
                            PendingScrollTarget(jump, value.pendingJumpScrollOffset)
                        } else {
                            restore?.target ?: value.pendingTarget
                        }
                    val savedAnchor =
                        if (restore != null) {
                            restore.anchor
                        } else if (jump >= 0) {
                            null
                        } else {
                            value.anchor
                        }
                    val pixels = if (target != null && savedAnchor == null) 0L else value.scrollOffsetPixels
                    val index = restore?.firstIndex ?: target?.index ?: value.firstVisibleItemIndex
                    val offset = restore?.firstOffset ?: target?.scrollOffset ?: value.firstVisibleItemScrollOffset
                    bundle.putInt(KEY_INDEX, index)
                    bundle.putInt(KEY_OFFSET, offset)
                    // Keep the drag separate so it starts at the measured end if the jump clamps.
                    val afterJump = restore?.afterJump ?: value.scrollEngine.postJumpPixels
                    if (target != null && afterJump != 0L) {
                        bundle.putLong(KEY_AFTER_JUMP, afterJump)
                    }
                    bundle.putLong(KEY_SCROLL_PIXELS, restore?.pixels ?: pixels)
                    bundle.putBoolean(KEY_HAS_ANCHOR, savedAnchor != null)
                    if (savedAnchor != null) {
                        bundle.putLong(KEY_ANCHOR_ID, savedAnchor.itemId)
                        bundle.putInt(KEY_ANCHOR_POSITION, savedAnchor.position)
                        bundle.putInt(KEY_ANCHOR_EDGE, savedAnchor.edgeFromPadding)
                        if (value.carouselAnchorStep > 0) bundle.putInt(KEY_CAROUSEL_STEP, value.carouselAnchorStep)
                    }
                    return bundle
                }

                override fun restore(value: Bundle): ParchmentState {
                    val state =
                        ParchmentState(
                            initialFirstVisibleItemIndex = value.getInt(KEY_INDEX).coerceAtLeast(0),
                            initialFirstVisibleItemScrollOffset = value.getInt(KEY_OFFSET),
                        )
                    state.scrollEngine.restoreSavedOffset(value.getLong(KEY_SCROLL_PIXELS))
                    state.scrollEngine.postJumpPixels = value.getLong(KEY_AFTER_JUMP)
                    // (0, 0) normally needs no pending target, unless a drag followed that jump.
                    if (state.scrollEngine.postJumpPixels != 0L && state.pendingTarget == null) {
                        state.pendingTarget = PendingScrollTarget(0, 0)
                    }
                    if (value.getBoolean(KEY_HAS_ANCHOR)) {
                        state.anchor =
                            ParchmentAnchor(
                                itemId = value.getLong(KEY_ANCHOR_ID),
                                position = value.getInt(KEY_ANCHOR_POSITION).coerceAtLeast(0),
                                edgeFromPadding = value.getInt(KEY_ANCHOR_EDGE),
                            )
                        state.carouselAnchorStep = value.getInt(KEY_CAROUSEL_STEP)
                        state.pendingTarget = null
                    }
                    if (state.anchor != null || state.scrollOffsetPixels > 0L || state.scrollEngine.postJumpPixels != 0L) {
                        state.pendingRestore =
                            PendingRestoreState(
                                state.firstVisibleItemIndex,
                                state.firstVisibleItemScrollOffset,
                                state.scrollOffsetPixels,
                                state.anchor,
                                state.pendingTarget,
                                state.scrollEngine.postJumpPixels,
                            )
                    }
                    return state
                }
            }
    }
}

internal class ScrollMutations(
    private val engine: SpatialScrollEngine,
) : ScrollScope {
    private val mutex = MutatorMutex()
    private var activeMutation: Job? = null
    private var protectedRequests = 0
    var interruption = 0
        private set

    var inProgress: Boolean by mutableStateOf(false)
        private set

    val interruptible: Boolean
        get() = protectedRequests == 0

    override fun scrollBy(pixels: Float): Float = if (activeMutation?.isActive == true) engine.consume(pixels) else 0f

    suspend fun run(
        scrollPriority: MutatePriority,
        block: suspend ScrollScope.() -> Unit,
    ) {
        val started = interruption
        // Respect user input even while the previous mutation is still releasing the lock.
        val highPriority = scrollPriority != MutatePriority.Default
        if (highPriority) protectedRequests++
        try {
            mutex.mutateWith(this, scrollPriority) {
                if (started != interruption) throw CancellationException("Scroll superseded before acquiring the lock")
                activeMutation = currentCoroutineContext()[Job]
                inProgress = true
                try {
                    block()
                } finally {
                    activeMutation = null
                    inProgress = false
                }
            }
        } finally {
            if (highPriority && started == interruption) protectedRequests--
        }
    }

    fun interrupt() {
        interruption++
        protectedRequests = 0
        activeMutation?.cancel()
    }
}

internal fun ParchmentState.inputJump(
    owner: ScrollTargetResolver,
    index: Int,
): Boolean {
    if (targetResolver !== owner || !scrollMutations.interruptible) return false
    return owner.deferredJumps?.defer(index, 0) ?: resolveInputJump(owner, index)
}

private fun ParchmentState.resolveInputJump(
    owner: ScrollTargetResolver,
    index: Int,
): Boolean {
    val generation = scrollCommandGeneration
    val interruption = scrollMutations.interruption
    val stale = owner.needsRemeasure
    val target = if (stale) null else owner.scrollOffsetForItem(index, 0)
    // A sizing callback can submit a newer request while resolving the target.
    val current =
        targetResolver === owner &&
            generation == scrollCommandGeneration &&
            interruption == scrollMutations.interruption
    val accepted = current && (stale || target != null) && interruptForInput(jump = true)
    if (accepted) {
        applyScrollRequest(index, 0, target, animate = false)
        if (stale) scrollEngine.host?.forceRemeasure()
    }
    return accepted
}

internal fun ParchmentState.interruptForInput(jump: Boolean): Boolean {
    if (!scrollMutations.interruptible) return false
    if (jump) scrollCommandGeneration++
    // Cancelling a mutation can synchronously run its finally block and start a newer command.
    val owner = targetResolver
    val generation = scrollCommandGeneration
    val expected = scrollMutations.interruption + 1
    scrollMutations.interrupt()
    val current = owner === targetResolver && generation == scrollCommandGeneration
    return current && expected == scrollMutations.interruption && scrollMutations.interruptible
}

private suspend fun ParchmentState.requestScroll(
    index: Int,
    scrollOffset: Int,
    animate: Boolean,
) {
    require(index >= 0) { "Target index must be nonnegative." }
    currentCoroutineContext().ensureActive()
    val deferred = targetResolver?.deferredJumps
    if (!animate && deferred != null && scrollMutations.interruptible) {
        deferred.defer(index, scrollOffset)
        return
    }
    scrollCommandGeneration++
    val caller = currentCoroutineContext()[Job]
    scroll {
        val resolver = if (animate) refreshedResolver() else targetResolver
        val available = resolver?.takeIf { it.itemCount > 0 && it.viewportExtent > 0 }
        val stale = !animate && available?.needsRemeasure == true
        val target = available?.takeUnless { stale }?.scrollOffsetForItem(index, scrollOffset)
        currentCoroutineContext().ensureActive()
        applyScrollRequest(index, scrollOffset, target, animate)
        if (stale) scrollEngine.host?.forceRemeasure()
        if (animate && target != null) {
            scrollEngine.animationOwner = caller
            try {
                val correction =
                    animateToTarget(this@requestScroll, target, available.viewportExtent) {
                        targetResolver?.scrollOffsetForItem(index, scrollOffset)
                    }
                if (correction != null) applyScrollRequest(index, scrollOffset, correction, animate = false)
            } finally {
                scrollEngine.animationOwner = null
            }
        }
    }
}

internal fun ParchmentState.refreshedResolver(): ScrollTargetResolver? {
    val resolver = targetResolver
    if (resolver?.needsRemeasure != true) return resolver
    if (resolver.viewportExtent > 0 && resolver.itemCount > 0) {
        scrollEngine.host?.forceRemeasure()
    }
    return targetResolver?.takeUnless { it.needsRemeasure }
}

/**
 * Remembers and saves a [ParchmentState] starting at [initialFirstVisibleItemIndex] and
 * [initialFirstVisibleItemScrollOffset].
 *
 * @param initialFirstVisibleItemIndex zero-based index to show on the first layout
 * @param initialFirstVisibleItemScrollOffset initial leading offset into the item in pixels
 * @return a saveable collection state that survives recreation
 */
@Composable
public fun rememberParchmentState(
    initialFirstVisibleItemIndex: Int = 0,
    initialFirstVisibleItemScrollOffset: Int = 0,
): ParchmentState =
    rememberSaveable(saver = ParchmentState.Saver) {
        ParchmentState(
            initialFirstVisibleItemIndex = initialFirstVisibleItemIndex,
            initialFirstVisibleItemScrollOffset = initialFirstVisibleItemScrollOffset,
        )
    }
