// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.clipScrollableContainer
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.lazy.layout.LazyLayout
import androidx.compose.foundation.lazy.layout.LazyLayoutItemProvider
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasurePolicy
import androidx.compose.foundation.overscroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.layout.RemeasurementModifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlin.math.roundToLong

private const val MIN_VELOCITY_DT_NANOS = 1_000_000L
private const val NANOS_PER_SECOND = 1_000_000_000f
private const val MAX_VELOCITY_PX_PER_SEC = 50_000f
private const val VELOCITY_STALE_NANOS = 100_000_000L

/**
 * 64-bit pixel scroll engine with double-precision subpixel accumulation.
 *
 * Only local gesture deltas are rounded to whole pixels, preventing float precision loss on
 * sparse multi-million-pixel virtual surfaces.
 */
internal class SpatialScrollEngine : RemeasurementModifier {
    var offset: Long by mutableLongStateOf(0L)
        private set
    var maximum: Long by mutableLongStateOf(0L)
        private set
    var fraction: Double by mutableDoubleStateOf(0.0)
        private set
    var host: Remeasurement? by mutableStateOf(null)
        private set
    var lastScrolledForward: Boolean by mutableStateOf(false)
        private set
    var lastScrolledBackward: Boolean by mutableStateOf(false)
        private set
    var lastConsumedPixels: Long = 0L
        private set

    @JvmField internal var layoutDirection: LayoutDirection = LayoutDirection.Ltr
    var zOrderRevision: Int by mutableIntStateOf(0)
        private set

    @JvmField internal val velocityTracker: ScrollVelocityTracker = ScrollVelocityTracker()

    @JvmField internal val spatialEvalCache: SpatialMotionFrameCache = SpatialMotionFrameCache()
    val scrollVelocityPxPerSec: Float
        get() = velocityTracker.velocityPxPerSec
    internal var velocityClockNanos: () -> Long
        get() = velocityTracker.clockNanos
        set(value) {
            velocityTracker.clockNanos = value
        }

    override fun onRemeasurementAvailable(remeasurement: Remeasurement) {
        host = remeasurement
    }

    fun detachHost() {
        host = null
        velocityTracker.clear()
        spatialEvalCache.clear()
    }

    fun canScrollForward(): Boolean = host != null && (offset < maximum || fraction < 0.0)

    fun canScrollBackward(): Boolean = host != null && (offset > 0L || fraction > 0.0)

    fun consume(delta: Float): Float {
        val attached = if (delta.isFinite()) host else null
        if (attached == null) return 0f
        val minMove = (-offset).toDouble()
        val maxMove = (maximum - offset).toDouble()
        val movement = (fraction + delta.toDouble()).coerceIn(minMove, maxMove)
        val consumed = movement - fraction
        val pixels = movement.roundToLong()
        val nextOffset =
            if (pixels > 0L && offset > maximum - pixels) {
                maximum
            } else if (pixels < 0L && offset < -pixels) {
                0L
            } else {
                offset + pixels
            }
        val actualPixels = nextOffset - offset
        fraction = movement - actualPixels.toDouble()
        lastConsumedPixels = actualPixels
        val consumedPx = consumed.toFloat()
        if (actualPixels != 0L) {
            offset = nextOffset
            lastScrolledForward = actualPixels > 0L
            lastScrolledBackward = actualPixels < 0L
            velocityTracker.record(consumedPx)
            attached.forceRemeasure()
        } else if (consumedPx != 0f) {
            velocityTracker.record(consumedPx)
        } else {
            velocityTracker.clear()
        }
        return consumedPx
    }

    fun updateBounds(nextMaximum: Long) {
        val clampedMax = nextMaximum.coerceAtLeast(0L)
        maximum = clampedMax
        if (offset > clampedMax || (offset == clampedMax && fraction > 0.0)) {
            offset = clampedMax
            fraction = 0.0
        }
    }

    fun jumpTo(target: Long) {
        val clamped = target.coerceIn(0L, maximum)
        val delta = clamped - offset
        offset = clamped
        fraction = 0.0
        lastConsumedPixels = delta
        velocityTracker.clear()
        if (delta != 0L) {
            lastScrolledForward = delta > 0L
            lastScrolledBackward = delta < 0L
        }
        host?.forceRemeasure()
    }

    fun setOffsetSilently(target: Long) {
        offset = target.coerceIn(0L, maximum)
        fraction = 0.0
        velocityTracker.clear()
    }

    fun notifyZOrderChanged() {
        zOrderRevision++
    }

    fun restoreSavedOffset(savedOffset: Long) {
        offset = savedOffset.coerceAtLeast(0L)
        fraction = 0.0
        velocityTracker.clear()
    }
}

internal class ScrollVelocityTracker {
    var velocityPxPerSec: Float = 0f
        private set
    var clockNanos: () -> Long = { System.nanoTime() }
    private var lastVelocityNanos: Long = 0L
    private var pendingDeltaPx: Float = 0f
    private var wasScrollInProgress: Boolean = false

    fun record(
        deltaPx: Float,
        nowNanos: Long = clockNanos(),
    ) {
        if (!deltaPx.isFinite() || deltaPx == 0f) return
        val previous = lastVelocityNanos
        if (previous == 0L) {
            lastVelocityNanos = nowNanos
            pendingDeltaPx = 0f
        } else {
            pendingDeltaPx += deltaPx
            val dtNanos = nowNanos - previous
            if (dtNanos >= MIN_VELOCITY_DT_NANOS) {
                val velocity = pendingDeltaPx * NANOS_PER_SECOND / dtNanos.toFloat()
                velocityPxPerSec = velocity.coerceIn(-MAX_VELOCITY_PX_PER_SEC, MAX_VELOCITY_PX_PER_SEC)
                lastVelocityNanos = nowNanos
                pendingDeltaPx = 0f
            }
        }
    }

    fun clear() {
        velocityPxPerSec = 0f
        lastVelocityNanos = 0L
        pendingDeltaPx = 0f
        wasScrollInProgress = false
    }

    fun current(
        scrollInProgress: Boolean,
        nowNanos: Long = clockNanos(),
    ): Float {
        if (scrollInProgress) {
            wasScrollInProgress = true
        } else if (wasScrollInProgress) {
            clear()
        }
        val previous = lastVelocityNanos
        if (previous != 0L && nowNanos - previous > VELOCITY_STALE_NANOS) {
            velocityPxPerSec = 0f
            pendingDeltaPx = 0f
        }
        return velocityPxPerSec
    }
}

internal class ResolvedContentPadding(
    @JvmField val beforePx: Int,
    @JvmField val afterPx: Int,
    @JvmField val crossStartPx: Int,
    @JvmField val crossEndPx: Int,
) {
    val crossTotalPx: Int
        get() = crossStartPx + crossEndPx
}

internal fun Density.resolveContentPadding(
    paddingValues: PaddingValues,
    orientation: Orientation,
    layoutDirection: LayoutDirection,
    reverseLayout: Boolean,
): ResolvedContentPadding {
    val topPx = paddingValues.calculateTopPadding().roundToPx().coerceAtLeast(0)
    val bottomPx = paddingValues.calculateBottomPadding().roundToPx().coerceAtLeast(0)
    val startPx = paddingValues.calculateStartPadding(layoutDirection).roundToPx().coerceAtLeast(0)
    val endPx = paddingValues.calculateEndPadding(layoutDirection).roundToPx().coerceAtLeast(0)
    return if (orientation == Orientation.Vertical) {
        ResolvedContentPadding(
            beforePx = if (reverseLayout) bottomPx else topPx,
            afterPx = if (reverseLayout) topPx else bottomPx,
            crossStartPx = startPx,
            crossEndPx = endPx,
        )
    } else {
        ResolvedContentPadding(
            beforePx = if (reverseLayout) endPx else startPx,
            afterPx = if (reverseLayout) startPx else endPx,
            crossStartPx = topPx,
            crossEndPx = bottomPx,
        )
    }
}

internal class ScrollSurfaceOptions(
    @JvmField val orientation: Orientation,
    @JvmField val reverseLayout: Boolean,
    @JvmField val flingBehavior: FlingBehavior,
    @JvmField val userScrollEnabled: Boolean,
    @JvmField val overscrollEffect: OverscrollEffect?,
    @JvmField val clipToPadding: Boolean,
)

@Composable
internal fun Modifier.parchmentScrollSurface(
    state: ScrollableState,
    engine: SpatialScrollEngine,
    interactionSource: MutableInteractionSource,
    contentPadding: PaddingValues,
    options: ScrollSurfaceOptions,
    bringIntoViewSpec: BringIntoViewSpec? = null,
    leadingInsetPx: (() -> Float)? = null,
): Modifier {
    val layoutDirection = LocalLayoutDirection.current
    engine.layoutDirection = layoutDirection
    val reverseDirection =
        ScrollableDefaults.reverseDirection(
            layoutDirection = layoutDirection,
            orientation = options.orientation,
            reverseScrolling = options.reverseLayout,
        )
    val clipped =
        if (options.clipToPadding) {
            clipScrollableContainer(options.orientation).clipToContentPadding(contentPadding, layoutDirection)
        } else {
            clipScrollableContainer(options.orientation)
        }
    val withOverscroll =
        if (options.overscrollEffect != null) {
            clipped.overscroll(options.overscrollEffect)
        } else {
            clipped
        }
    val effectiveBringIntoViewSpec =
        if (leadingInsetPx != null) {
            val baseSpec = bringIntoViewSpec ?: LocalBringIntoViewSpec.current
            remember(baseSpec, leadingInsetPx) { StickyInsetBringIntoViewSpec(baseSpec, leadingInsetPx) }
        } else {
            bringIntoViewSpec
        }
    return withOverscroll
        .then(engine)
        .scrollable(
            state = state,
            orientation = options.orientation,
            overscrollEffect = options.overscrollEffect,
            enabled = options.userScrollEnabled,
            reverseDirection = reverseDirection,
            flingBehavior = options.flingBehavior,
            interactionSource = interactionSource,
            bringIntoViewSpec = effectiveBringIntoViewSpec,
        )
}

private fun Modifier.clipToContentPadding(
    contentPadding: PaddingValues,
    layoutDirection: LayoutDirection,
): Modifier =
    drawWithContent {
        val left = contentPadding.calculateLeftPadding(layoutDirection).toPx().coerceAtLeast(0f)
        val top = contentPadding.calculateTopPadding().toPx().coerceAtLeast(0f)
        val right = (size.width - contentPadding.calculateRightPadding(layoutDirection).toPx()).coerceAtLeast(left)
        val bottom = (size.height - contentPadding.calculateBottomPadding().toPx()).coerceAtLeast(top)
        clipRect(left = left, top = top, right = right, bottom = bottom) {
            this@drawWithContent.drawContent()
        }
    }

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
        return runBeyondBoundsFocusSearch(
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
internal fun BindParchmentResolver(
    state: ParchmentState,
    resolver: ScrollTargetResolver,
) {
    DisposableEffect(state, resolver) {
        state.attach(resolver, resolver)
        onDispose {
            resolver.onDetached()
            state.detach(resolver)
        }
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
    BindParchmentResolver(state, controller)
    val baseModifier =
        modifier
            .then(ParchmentBeyondBoundsElement(controller, scrollOptions.orientation, scrollOptions.reverseLayout))
            .parchmentScrollSurface(
                state = state,
                engine = state.scrollEngine,
                interactionSource = state.interactionSource,
                contentPadding = contentPadding,
                options = scrollOptions,
                bringIntoViewSpec = bringIntoViewSpec,
                leadingInsetPx = leadingInsetPx,
            ).parchmentSemantics(controller)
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

@Composable
internal fun Modifier.parchmentParallaxSurface(
    state: ParchmentState,
    resolver: ParallaxStageResolver,
    scrollOptions: ScrollSurfaceOptions,
): Modifier {
    BindParchmentResolver(state, resolver)
    return this
        .then(ParchmentBeyondBoundsElement(resolver, Orientation.Vertical, false))
        .parchmentScrollSurface(
            state = state,
            engine = state.scrollEngine,
            interactionSource = state.interactionSource,
            contentPadding = PaddingValues(0.dp),
            options = scrollOptions,
        ).parchmentSemantics(resolver)
}
