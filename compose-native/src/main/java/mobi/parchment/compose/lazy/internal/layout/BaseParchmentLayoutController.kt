// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.layout

import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.layout.LazyLayout
import androidx.compose.foundation.lazy.layout.LazyLayoutItemProvider
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasurePolicy
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineScope
import mobi.parchment.compose.lazy.ParchmentAxisConfig
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentPatternScope
import mobi.parchment.compose.lazy.ParchmentSnapshot
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.PatternItemProvider
import mobi.parchment.compose.lazy.inputJump
import mobi.parchment.compose.lazy.internal.core.ExtentResolveResult
import mobi.parchment.compose.lazy.internal.core.ExtentReuseMode
import mobi.parchment.compose.lazy.internal.core.ParchmentItemAnimator
import mobi.parchment.compose.lazy.internal.core.ParchmentPrefetcher
import mobi.parchment.compose.lazy.internal.core.ParchmentSemantics
import mobi.parchment.compose.lazy.internal.core.ResolvedContentPadding
import mobi.parchment.compose.lazy.internal.core.ScrollSurfaceOptions
import mobi.parchment.compose.lazy.internal.core.ScrollTargetResolver
import mobi.parchment.compose.lazy.internal.focus.BeyondBoundsNavigator
import mobi.parchment.compose.lazy.internal.focus.CircularFocusWrapTracker
import mobi.parchment.compose.lazy.internal.focus.FocusNav
import mobi.parchment.compose.lazy.internal.focus.LocalParchmentSurface
import mobi.parchment.compose.lazy.internal.focus.ParchmentBeyondBoundsElement

internal abstract class BaseParchmentLayoutController(
    @JvmField protected val state: ParchmentState,
    scope: CoroutineScope,
    graphicsContext: GraphicsContext?,
) : LazyLayoutMeasurePolicy,
    ScrollTargetResolver,
    ParchmentSemantics,
    BeyondBoundsNavigator {
    @JvmField val prefetcher: ParchmentPrefetcher = ParchmentPrefetcher()

    @JvmField val animator: ParchmentItemAnimator = ParchmentItemAnimator(scope, graphicsContext)
    private val motionScale = scope.coroutineContext[MotionDurationScale]

    val reducedMotion: Boolean
        get() = (motionScale?.scaleFactor ?: 1f) == 0f

    @JvmField protected var lastScrollOffset: Long? = null

    @JvmField protected var extraFocusIndex: Int = -1

    @JvmField protected var extraFocusForward: Boolean = true

    @JvmField protected val wrapTracker: CircularFocusWrapTracker = CircularFocusWrapTracker()
    protected var measuredViewportExtent: Int by mutableIntStateOf(0)
    internal var layoutConfigVersion: Int by mutableIntStateOf(0)
    private var measuredVersion = 0
    private var measuredProvider: ParchmentSnapshot? = null
    private var measuredSize = IntSize.Zero
    private var measuredPadding: ResolvedContentPadding? = null
    private var providerChanged = false

    override val needsRemeasure: Boolean
        get() = measuredVersion != layoutConfigVersion || measuredProvider !== activeSnapshot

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
        measuredProvider = null
        prefetcher.cancelAll()
        animator.releaseAll()
    }

    override fun onDetached() {
        dispose()
    }

    protected open fun canScrollToIndex(position: Int): Boolean =
        state.scrollEngine.host != null && position in 0 until itemCount && measuredViewportExtent > 0

    override fun scrollToIndex(position: Int): Boolean = canScrollToIndex(position) && state.inputJump(this, position)

    override fun <T> searchBeyondBounds(
        forward: Boolean,
        focusedBounds: () -> Rect?,
        block: () -> T?,
    ): T? = searchBeyondBounds(forward, focusedBounds, 1) { block() }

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

    protected fun anchorMovedOnResume(data: ParchmentSnapshot): Boolean = lastScrollOffset == null && anchorMoved(data)

    protected fun anchorMoved(provider: ParchmentSnapshot): Boolean {
        val saved = state.anchor
        if (!providerChanged || saved == null) return false
        return saved.position >= provider.itemCount || provider.idAt(saved.position) != saved.itemId
    }

    protected fun LazyLayoutMeasureScope.prepareMeasure(
        provider: ParchmentSnapshot,
        viewport: IntSize,
        padding: ResolvedContentPadding,
        animationsDisabled: Boolean,
        boundedChildMain: Boolean = true,
    ): Boolean {
        val vertical = orientation == Orientation.Vertical
        val main = if (vertical) viewport.height else viewport.width
        val cross = if (vertical) viewport.width else viewport.height
        val count = provider.itemCount
        val resized = measuredSize != viewport
        val changed = padding.geometryChanged(measuredPadding, resized, measuredVersion != layoutConfigVersion)
        val lookahead = predictsPosition(boundedChildMain, changed, state)
        val newData = measuredProvider !== provider
        lastScrollOffset = state.prepareRestore(lastScrollOffset, lookahead && changed, animator, newData)
        measuredViewportExtent = if (padding.hasContent(main, cross, count)) main else 0
        val prediction = lookahead && state.restoringPosition
        val disabled = animationsDisabled || prediction || (count > 0 && measuredViewportExtent == 0)
        animator.frame.reset(provider, disabled, animator.hasActiveAnimations)
        if (measuredViewportExtent > 0) {
            prefetcher.onMeasure(
                cross - padding.crossTotalPx,
                main - padding.beforePx - padding.afterPx,
                boundedChildMain,
                measuredVersion != layoutConfigVersion,
            )
            state.retainResizeInput(measuredSize, cross, vertical, lastScrollOffset)
            state.prepareInput(this@BaseParchmentLayoutController, resized, provider)
            prefetcher.motion.prepare(state, lastScrollOffset)
            providerChanged = newData
            measuredProvider = provider
            measuredVersion = layoutConfigVersion
            measuredSize = viewport
            measuredPadding = padding
            return true
        }

        measuredProvider = null
        lastScrollOffset = null
        prefetcher.cancelAll()
        if (count == 0) wrapTracker.clear()
        val offset = if (count == 0) 0L else state.scrollOffsetPixels
        if (!prediction) animator.frame.prepare(animator, IntOffset.Zero)
        val axis = ParchmentAxisConfig(orientation, reverseLayout, padding.beforePx, padding.afterPx)
        state.applyEmptyMeasure(ParchmentLayoutInfo(emptyList(), offset, offset, count, viewport, axis))
        return false
    }
}

// Rebuilding the extent cache restores the saved key. Carry the current
// input through that restore only when the child changes breadth during it.
internal fun ParchmentState.retainResizeInput(
    measuredSize: IntSize,
    cross: Int,
    vertical: Boolean,
    previousOffset: Long?,
) {
    val pixels = scrollEngine.measuringPixels
    if (pixels == 0L || scrollEngine.forwardThreshold == Long.MAX_VALUE) return
    val previous = if (vertical) measuredSize.width else measuredSize.height
    val ordinaryDrag = pendingTarget == null && pendingJumpIndex < 0
    if (ordinaryDrag && previous != cross && previousOffset == scrollEngine.offset - pixels) {
        scrollEngine.postJumpPixels = pixels
        scrollEngine.postJumpFraction = scrollEngine.fraction
    }
}

/** An unchanged surface still needs a finite offset after leaving virtual space. */
internal fun ExtentResolveResult.forFiniteLayout(wasCircular: Boolean): ExtentResolveResult =
    if (wasCircular && isReusable) ExtentResolveResult(ExtentReuseMode.REBUILT) else this

/** Keep content changes in the derived provider, preserving the controller and its layout caches. */
@Composable
internal fun <C : BaseParchmentLayoutController> rememberPatternController(
    state: ParchmentState,
    content: ParchmentPatternScope.() -> Unit,
    create: (ParchmentState, State<PatternItemProvider>, CoroutineScope, GraphicsContext) -> C,
): C {
    val scope = rememberCoroutineScope()
    val graphicsContext = LocalGraphicsContext.current
    val latestContent = rememberUpdatedState(content)
    return remember(state, scope, graphicsContext) {
        val provider = derivedStateOf { PatternItemProvider.collect(state.pinnedItems, latestContent.value) }
        create(state, provider, scope, graphicsContext)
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
    val beyondElement =
        remember(controller, scrollOptions.orientation, scrollOptions.reverseLayout) {
            ParchmentBeyondBoundsElement(controller, scrollOptions.orientation, scrollOptions.reverseLayout)
        }
    val withBeyond = modifier.then(beyondElement)
    val baseModifier =
        with(FocusNav) {
            withBeyond
                .applyScrollSurface(
                    state = state,
                    contentPadding = contentPadding,
                    options = scrollOptions,
                    bringIntoViewSpec = bringIntoViewSpec,
                    leadingInsetPx = leadingInsetPx,
                ).applySemantics(controller)
        }
    val drawModifier =
        remember(controller) {
            Modifier.drawWithContent {
                check(controller.animator.frameRevision >= 0)
                drawContent()
                controller.animator.drawDisappearing(this)
            }
        }
    val surfaceModifier =
        if (extraModifier === Modifier) {
            baseModifier.then(drawModifier)
        } else {
            baseModifier.then(extraModifier)
        }
    val itemProvider = remember(controller) { { controller.activeItemProvider } }
    CompositionLocalProvider(LocalParchmentSurface provides controller) {
        LazyLayout(
            itemProvider = itemProvider,
            modifier = surfaceModifier,
            prefetchState = controller.prefetcher.prefetchState,
            measurePolicy = controller,
        )
    }
}
