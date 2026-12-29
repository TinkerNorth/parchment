// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.layout

import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.layout.LazyLayout
import androidx.compose.foundation.lazy.layout.LazyLayoutItemProvider
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasurePolicy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.CoroutineScope
import mobi.parchment.compose.lazy.AnimationFrameContext
import mobi.parchment.compose.lazy.ParchmentItemAnimator
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentSnapshot
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.VisibleItemAnimationInput
import mobi.parchment.compose.lazy.internal.core.ParchmentPrefetcher
import mobi.parchment.compose.lazy.internal.core.ParchmentSemantics
import mobi.parchment.compose.lazy.internal.core.ScrollSurfaceOptions
import mobi.parchment.compose.lazy.internal.core.ScrollTargetResolver
import mobi.parchment.compose.lazy.internal.focus.BeyondBoundsNavigator
import mobi.parchment.compose.lazy.internal.focus.CircularFocusWrapTracker
import mobi.parchment.compose.lazy.internal.focus.FocusNav
import mobi.parchment.compose.lazy.internal.focus.ParchmentBeyondBoundsElement

internal abstract class BaseParchmentLayoutController(
    protected val state: ParchmentState,
    scope: CoroutineScope,
    graphicsContext: GraphicsContext?,
) : LazyLayoutMeasurePolicy,
    ScrollTargetResolver,
    ParchmentSemantics,
    BeyondBoundsNavigator {
    val prefetcher: ParchmentPrefetcher = ParchmentPrefetcher()
    val animator: ParchmentItemAnimator = ParchmentItemAnimator(scope, graphicsContext)

    protected var lastScrollOffset: Long? = null
    protected var extraFocusIndex: Int = -1
    protected var extraFocusForward: Boolean = true
    protected val wrapTracker: CircularFocusWrapTracker = CircularFocusWrapTracker()
    protected var measuredViewportExtent: Int by mutableIntStateOf(0)
    internal var layoutConfigVersion: Int by mutableIntStateOf(0)

    abstract val activeItemProvider: LazyLayoutItemProvider

    override val scrollHostState: ParchmentState
        get() = state

    override val viewportExtent: Int
        get() = measuredViewportExtent

    override val itemCount: Int
        get() = activeItemProvider.itemCount

    override val scrollOffset: Long
        get() = state.scrollOffsetPixels

    override val maxScrollOffset: Long
        get() = state.scrollEngine.maximum

    override val isCircular: Boolean
        get() = false

    override val circularPeriod: Long
        get() = 0L

    override fun indexForKey(key: Any): Int = activeItemProvider.getIndex(key)

    open fun dispose() {
        prefetcher.cancelAll()
        animator.releaseAll()
    }

    override fun onDetached() {
        dispose()
    }

    protected open fun canScrollToIndex(position: Int): Boolean =
        state.scrollEngine.host != null && position in 0 until itemCount && measuredViewportExtent > 0

    override fun scrollToIndex(position: Int): Boolean {
        val target = if (canScrollToIndex(position)) scrollOffsetForItem(position, 0) else null
        if (target == null) return false
        state.scrollEngine.jumpTo(target)
        return true
    }

    override fun <T> searchBeyondBounds(
        forward: Boolean,
        focusedBounds: () -> Rect?,
        block: () -> T?,
    ): T? = searchBeyondBounds(forward, focusedBounds, 1) { block() }

    protected fun prepareAnimatorFrame(
        provider: ParchmentSnapshot,
        offset: Long,
        shift: IntOffset,
        animationsDisabled: Boolean,
        entries: List<VisibleItemAnimationInput>,
    ) {
        val frame =
            AnimationFrameContext(offset, shift, animationsDisabled) { k ->
                provider.positionForStableId(k) >= 0
            }
        animator.prepareFrame(entries = entries, frame = frame)
    }

    protected fun <T> searchLinearBeyondBounds(
        forward: Boolean,
        maxSteps: Int,
        baseIndex: Int,
        circular: Boolean,
        block: (hasMoreContent: Boolean) -> T?,
    ): T? {
        val count = itemCount
        if (count <= 0) return null
        return FocusNav.runBeyondBoundsFocusSearch(
            host = state.scrollEngine.host,
            maxSteps = maxSteps,
            hasTarget = { step ->
                val raw = if (forward) baseIndex + step else baseIndex - step
                if (circular) step <= count else raw in 0 until count
            },
            onStep = { step ->
                if (step == 0) {
                    extraFocusIndex = -1
                    extraFocusForward = true
                } else {
                    val raw = if (forward) baseIndex + step else baseIndex - step
                    extraFocusIndex = if (circular) Math.floorMod(raw, count) else raw
                    extraFocusForward = forward
                }
            },
            block = { hasMore ->
                val found = block(hasMore)
                val probed = extraFocusIndex
                if (circular && found != null && probed >= 0) {
                    wrapTracker.record(probed, forward, state.scrollEngine.offset)
                }
                found
            },
        )
    }

    protected fun resetEmptyMeasure(
        provider: ParchmentSnapshot,
        animationsDisabled: Boolean,
        emptyInfo: ParchmentLayoutInfo,
    ) {
        lastScrollOffset = null
        prefetcher.cancelAll()
        prepareAnimatorFrame(provider, 0L, IntOffset.Zero, animationsDisabled, emptyList())
        state.scrollEngine.updateBounds(0L)
        state.applyMeasureResult(emptyInfo, 0, 0, null)
    }
}

@Composable
internal fun ParchmentLazyHost(
    state: ParchmentState,
    controller: BaseParchmentLayoutController,
    modifier: Modifier,
    contentPadding: PaddingValues,
    scrollOptions: ScrollSurfaceOptions,
    leadingInsetPx: (() -> Float)? = null,
    extraModifier: Modifier = Modifier,
    bringIntoViewSpec: BringIntoViewSpec? = null,
) {
    FocusNav.BindResolver(state, controller)
    val withBeyond =
        modifier.then(ParchmentBeyondBoundsElement(controller, scrollOptions.orientation, scrollOptions.reverseLayout))
    val baseModifier =
        with(FocusNav) {
            withBeyond
                .applyScrollSurface(
                    state = state,
                    engine = state.scrollEngine,
                    interactionSource = state.interactionSource,
                    contentPadding = contentPadding,
                    options = scrollOptions,
                    bringIntoViewSpec = bringIntoViewSpec,
                    leadingInsetPx = leadingInsetPx,
                ).applySemantics(controller)
        }
    val surfaceModifier =
        if (extraModifier === Modifier) {
            baseModifier.drawWithContent {
                check(controller.animator.frameRevision >= 0)
                drawContent()
                controller.animator.drawDisappearing(this)
            }
        } else {
            baseModifier.then(extraModifier)
        }
    LazyLayout(
        itemProvider = { controller.activeItemProvider },
        modifier = surfaceModifier,
        prefetchState = controller.prefetcher.prefetchState,
        measurePolicy = controller,
    )
}
