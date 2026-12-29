// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.os.Bundle
import androidx.compose.animation.core.animate
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.lazy.layout.LazyLayoutPinnedItemList
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlin.math.abs

private const val DEFAULT_GLIDE_VIEWPORT_PX = 800
private const val GLIDE_VIEWPORT_MULTIPLIER = 2L
private const val MAX_CONVERGENCE_PASSES = 2

internal interface ScrollTargetResolver {
    val viewportExtent: Int
    val itemCount: Int

    fun indexForKey(key: Any): Int = -1

    fun onDetached() {}

    fun scrollOffsetForItem(
        index: Int,
        edgeFromPadding: Int,
    ): Long?
}

internal class PendingScrollTarget(
    @JvmField val index: Int,
    @JvmField val scrollOffset: Int,
)

/**
 * Hoistable, saveable scroll state for native Parchment lazy layouts.
 *
 * A [ParchmentState] owns a 64-bit pixel offset and enforces strict single-owner attachment so
 * two active layouts cannot silently corrupt the same scroll position.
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

    /** Lookahead prefetch and working-range configuration applied on scroll passes. */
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

    internal val scrollEngine: SpatialScrollEngine = SpatialScrollEngine()
    internal val pinnedItems: LazyLayoutPinnedItemList = LazyLayoutPinnedItemList()
    internal var suppressOffscreenPinned: Boolean = false
    internal var hasFocusedDescendant: Boolean by mutableStateOf(false)
    internal var keyInteractionEpoch: Int by mutableIntStateOf(0)
    internal var anchor: ParchmentAnchor? = null
    internal var totalItemsCount: Int by mutableIntStateOf(0)
    internal var scrollCommandGeneration: Int by mutableIntStateOf(0)
    internal var programmaticJumpGeneration: Int = 0
    internal var targetResolver: ScrollTargetResolver? = null
    internal var pendingTarget: PendingScrollTarget? =
        if (initialFirstVisibleItemIndex > 0 || initialFirstVisibleItemScrollOffset != 0) {
            PendingScrollTarget(initialFirstVisibleItemIndex, initialFirstVisibleItemScrollOffset)
        } else {
            null
        }

    private val scrollableState: ScrollableState = ScrollableState { delta -> scrollEngine.consume(delta) }
    private var attachedOwner: Any? = null

    /** First currently visible item index in the attached layout. */
    public var firstVisibleItemIndex: Int by mutableIntStateOf(initialFirstVisibleItemIndex)
        private set

    /** Nonnegative leading scroll offset in pixels of [firstVisibleItemIndex]. */
    public var firstVisibleItemScrollOffset: Int by mutableIntStateOf(initialFirstVisibleItemScrollOffset)
        private set

    /** Latest snapshot-backed [ParchmentLayoutInfo] emitted by the attached measure pass. */
    public var layoutInfo: ParchmentLayoutInfo by mutableStateOf(ParchmentLayoutInfo.Empty)
        private set

    /** Current 64-bit cumulative scroll offset in pixels. */
    public val scrollOffsetPixels: Long
        get() = scrollEngine.offset

    override val isScrollInProgress: Boolean
        get() = scrollableState.isScrollInProgress

    override val canScrollForward: Boolean
        get() = scrollEngine.canScrollForward()

    override val canScrollBackward: Boolean
        get() = scrollEngine.canScrollBackward()

    override val lastScrolledForward: Boolean
        get() = scrollEngine.lastScrolledForward

    override val lastScrolledBackward: Boolean
        get() = scrollEngine.lastScrolledBackward

    override suspend fun scroll(
        scrollPriority: MutatePriority,
        block: suspend ScrollScope.() -> Unit,
    ) {
        scrollableState.scroll(scrollPriority, block)
    }

    override fun dispatchRawDelta(delta: Float): Float = scrollableState.dispatchRawDelta(delta)

    /** Jumps immediately to [index] with optional leading [scrollOffset] in pixels. */
    public suspend fun scrollToItem(
        index: Int,
        scrollOffset: Int = 0,
    ) {
        require(index >= 0) { "Target index must be nonnegative." }
        scrollCommandGeneration++
        scroll {
            val resolver = targetResolver
            val resolved = resolver?.scrollOffsetForItem(index, scrollOffset)
            if (resolved != null) {
                pendingTarget = null
                scrollEngine.jumpTo(resolved)
            } else {
                pendingTarget = PendingScrollTarget(index, scrollOffset)
                firstVisibleItemIndex = index
                firstVisibleItemScrollOffset = scrollOffset
            }
        }
    }

    /** Smoothly animates scroll position to [index] with optional leading [scrollOffset] in pixels. */
    public suspend fun animateScrollToItem(
        index: Int,
        scrollOffset: Int = 0,
    ) {
        require(index >= 0) { "Target index must be nonnegative." }
        scrollCommandGeneration++
        scroll {
            val resolver = targetResolver
            val target = resolver?.scrollOffsetForItem(index, scrollOffset)
            if (target == null) {
                pendingTarget = PendingScrollTarget(index, scrollOffset)
                firstVisibleItemIndex = index
                firstVisibleItemScrollOffset = scrollOffset
                return@scroll
            }
            pendingTarget = null
            animateToTarget(target, resolver.viewportExtent) {
                targetResolver?.scrollOffsetForItem(index, scrollOffset)
            }
        }
    }

    internal suspend fun ScrollScope.animateToTarget(
        target: Long,
        viewportExtent: Int,
        resolveTarget: (() -> Long?)? = null,
    ) {
        val glideSpan = viewportExtent.coerceAtLeast(DEFAULT_GLIDE_VIEWPORT_PX).toLong() * GLIDE_VIEWPORT_MULTIPLIER
        var desiredTarget = target
        var pass = 0
        var converged = false
        while (pass <= MAX_CONVERGENCE_PASSES && !converged) {
            var currentTarget = desiredTarget.coerceIn(0L, scrollEngine.maximum)
            val totalDelta = currentTarget - scrollEngine.offset
            if (abs(totalDelta) > glideSpan) {
                val approach = if (totalDelta > 0L) currentTarget - glideSpan else currentTarget + glideSpan
                programmaticJumpGeneration++
                scrollEngine.jumpTo(approach)
                val jumpRebase = scrollEngine.offset - approach
                if (jumpRebase != 0L) {
                    currentTarget =
                        (resolveTarget?.invoke() ?: (currentTarget + jumpRebase))
                            .coerceIn(0L, scrollEngine.maximum)
                }
            }
            if (currentTarget != scrollEngine.offset) {
                currentTarget = runGlideAnimation(currentTarget, resolveTarget)
            }
            val refreshed = resolveTarget?.invoke()
            val liveTarget = (refreshed ?: currentTarget).coerceIn(0L, scrollEngine.maximum)
            val withinPixel = abs(liveTarget - scrollEngine.offset) <= 1L
            if (liveTarget == scrollEngine.offset) {
                converged = true
            } else if (refreshed == null || pass >= MAX_CONVERGENCE_PASSES || withinPixel) {
                programmaticJumpGeneration++
                scrollEngine.jumpTo(liveTarget)
                converged = true
            } else {
                desiredTarget = refreshed
                pass++
            }
        }
    }

    private suspend fun ScrollScope.runGlideAnimation(
        initialTarget: Long,
        resolveTarget: (() -> Long?)?,
    ): Long {
        var currentTarget = initialTarget
        val remaining = (currentTarget - scrollEngine.offset).toFloat()
        var previous = 0f
        var lastOffset = scrollEngine.offset
        animate(initialValue = 0f, targetValue = remaining) { value, _ ->
            val asyncRebase = scrollEngine.offset - lastOffset
            if (asyncRebase != 0L) {
                currentTarget =
                    (resolveTarget?.invoke() ?: (currentTarget + asyncRebase))
                        .coerceIn(0L, scrollEngine.maximum)
            }
            val beforeStep = scrollEngine.offset
            val consumed = scrollBy(value - previous)
            previous += consumed
            val actualStep = scrollEngine.offset - beforeStep
            val syncRebase = if (actualStep != 0L) actualStep - scrollEngine.lastConsumedPixels else 0L
            if (syncRebase != 0L) {
                currentTarget =
                    (resolveTarget?.invoke() ?: (currentTarget + syncRebase))
                        .coerceIn(0L, scrollEngine.maximum)
            }
            lastOffset = scrollEngine.offset
        }
        val postAsyncRebase = scrollEngine.offset - lastOffset
        if (postAsyncRebase != 0L) {
            currentTarget =
                (resolveTarget?.invoke() ?: (currentTarget + postAsyncRebase))
                    .coerceIn(0L, scrollEngine.maximum)
        }
        return currentTarget
    }

    internal fun currentItemCount(): Int = targetResolver?.itemCount ?: totalItemsCount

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
            hasFocusedDescendant = false
            scrollEngine.detachHost()
        }
    }

    internal fun applyMeasureResult(
        info: ParchmentLayoutInfo,
        firstIndex: Int,
        firstOffset: Int,
        nextAnchor: ParchmentAnchor?,
    ) {
        layoutInfo = info
        totalItemsCount = info.totalItemsCount
        firstVisibleItemIndex = firstIndex
        firstVisibleItemScrollOffset = firstOffset
        anchor = nextAnchor
    }

    public companion object {
        private const val KEY_INDEX = "index"
        private const val KEY_OFFSET = "offset"
        private const val KEY_SCROLL_PIXELS = "scroll_pixels"
        private const val KEY_HAS_ANCHOR = "has_anchor"
        private const val KEY_ANCHOR_ID = "anchor_id"
        private const val KEY_ANCHOR_POSITION = "anchor_position"
        private const val KEY_ANCHOR_EDGE = "anchor_edge"

        /** Saveable `Bundle` [Saver] preserving 64-bit scroll offset and stable-ID reading anchor. */
        public val Saver: Saver<ParchmentState, Bundle> =
            object : Saver<ParchmentState, Bundle> {
                override fun SaverScope.save(value: ParchmentState): Bundle {
                    val bundle = Bundle()
                    bundle.putInt(KEY_INDEX, value.firstVisibleItemIndex)
                    bundle.putInt(KEY_OFFSET, value.firstVisibleItemScrollOffset)
                    bundle.putLong(KEY_SCROLL_PIXELS, value.scrollOffsetPixels)
                    val savedAnchor = value.anchor
                    bundle.putBoolean(KEY_HAS_ANCHOR, savedAnchor != null)
                    if (savedAnchor != null) {
                        bundle.putLong(KEY_ANCHOR_ID, savedAnchor.itemId)
                        bundle.putInt(KEY_ANCHOR_POSITION, savedAnchor.position)
                        bundle.putInt(KEY_ANCHOR_EDGE, savedAnchor.edgeFromPadding)
                    }
                    return bundle
                }

                override fun restore(value: Bundle): ParchmentState {
                    val state =
                        ParchmentState(
                            initialFirstVisibleItemIndex = value.getInt(KEY_INDEX),
                            initialFirstVisibleItemScrollOffset = value.getInt(KEY_OFFSET),
                        )
                    state.scrollEngine.restoreSavedOffset(value.getLong(KEY_SCROLL_PIXELS))
                    if (value.getBoolean(KEY_HAS_ANCHOR)) {
                        state.anchor =
                            ParchmentAnchor(
                                itemId = value.getLong(KEY_ANCHOR_ID),
                                position = value.getInt(KEY_ANCHOR_POSITION),
                                edgeFromPadding = value.getInt(KEY_ANCHOR_EDGE),
                            )
                        state.pendingTarget = null
                    }
                    return state
                }
            }
    }
}

/**
 * Remembers and saves a [ParchmentState] starting at [initialFirstVisibleItemIndex] and
 * [initialFirstVisibleItemScrollOffset].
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
