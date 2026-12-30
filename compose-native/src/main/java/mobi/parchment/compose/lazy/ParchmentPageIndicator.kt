// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.content.res.Resources
import android.graphics.Rect
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.packFloats
import androidx.compose.ui.util.unpackFloat1
import androidx.compose.ui.util.unpackFloat2
import mobi.parchment.compose.lazy.internal.core.CarouselPageSource
import mobi.parchment.compose.lazy.internal.core.CircularVirtualSpace
import mobi.parchment.compose.lazy.internal.core.ParchmentA11y
import mobi.parchment.compose.lazy.internal.core.ViewportItemMetrics
import mobi.parchment.compose.lazy.internal.core.constrainPackedSize
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.nextDown
import kotlin.math.roundToInt
import mobi.parchment.compose.lazy.library.R as NativeR

private const val HASH_MULTIPLIER = 31
private const val HALF_FACTOR = 0.5f
private const val WORM_HALF_PHASE_MULTIPLIER = 2f
private const val DEFAULT_ACTIVE_COLOR = 0xFF1A73E8L
private const val DEFAULT_INACTIVE_COLOR = 0x4D000000L
private const val DEFAULT_DOT_SIZE_DP = 8
private const val DEFAULT_DOT_SPACING_DP = 6
private const val DEFAULT_ACTIVE_PILL_WIDTH_DP = 24
private const val DEFAULT_BAR_HEIGHT_DP = 3
private const val DEFAULT_MAX_VISIBLE_DOTS = 7
private const val MIN_VISIBLE_DOTS = 5
private const val MAX_VISIBLE_DOTS = 9
private const val DEFAULT_SEGMENTED_FALLBACK_WIDTH_DP = 160
private const val EDGE_DOT_MIN_SCALE = 0.45f
private const val EDGE_DOT_CORE_DISTANCE = 1.5f
private const val MIN_VISIBLE_DOT_SCALE = 0.01f

/**
 * Visual indicator animation style rendered by [ParchmentPageIndicator].
 */
public enum class ParchmentIndicatorStyle {
    /** Sliding capsule that stretches toward the next dot and snaps cleanly on settle. */
    WORM,

    /** Active dot expands into a wider pill while the leaving dot shrinks back to a circle. */
    EXPANDING_PILL,

    /** Fixed-size windowed dots (`5..9`) with smooth edge scale-down in `O(1)` draw calls. */
    SCROLLING_DOTS,

    /** Full-width segmented story bars whose active segment fills from `autoPlayProgress`. */
    SEGMENTED_BAR,
}

/**
 * Immutable active and inactive color pair for [ParchmentPageIndicator].
 *
 * @property activeColor color used for the active page capsule, dot, or filled bar segment
 * @property inactiveColor color used for inactive dots or unfilled bar tracks
 */
@Immutable
public class ParchmentIndicatorColors(
    public val activeColor: Color,
    public val inactiveColor: Color,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        return other is ParchmentIndicatorColors &&
            activeColor == other.activeColor &&
            inactiveColor == other.inactiveColor
    }

    override fun hashCode(): Int = HASH_MULTIPLIER * activeColor.hashCode() + inactiveColor.hashCode()

    override fun toString(): String = "ParchmentIndicatorColors(activeColor=$activeColor, inactiveColor=$inactiveColor)"

    public companion object {
        /** Default high-contrast active/inactive indicator palette. */
        public val Default: ParchmentIndicatorColors =
            ParchmentIndicatorColors(
                activeColor = Color(DEFAULT_ACTIVE_COLOR),
                inactiveColor = Color(DEFAULT_INACTIVE_COLOR),
            )
    }
}

/**
 * Immutable geometry dimensions for [ParchmentPageIndicator].
 *
 * @property dotSize positive circular diameter used for dots and capsule height
 * @property spacing nonnegative gap between adjacent dots or segmented bars
 * @property activeIndicatorWidth positive expanded pill width (must be at least [dotSize])
 * @property barHeight positive height for [ParchmentIndicatorStyle.SEGMENTED_BAR] tracks
 * @property maxVisibleDots visible dot window size (`5..9`) for [ParchmentIndicatorStyle.SCROLLING_DOTS]
 */
@Immutable
public class ParchmentIndicatorDimensions(
    public val dotSize: Dp = DEFAULT_DOT_SIZE_DP.dp,
    public val spacing: Dp = DEFAULT_DOT_SPACING_DP.dp,
    public val activeIndicatorWidth: Dp = DEFAULT_ACTIVE_PILL_WIDTH_DP.dp,
    public val barHeight: Dp = DEFAULT_BAR_HEIGHT_DP.dp,
    public val maxVisibleDots: Int = DEFAULT_MAX_VISIBLE_DOTS,
) {
    init {
        require(dotSize.value.isFinite() && dotSize > 0.dp) { "dotSize must be finite and positive." }
        require(spacing.value.isFinite() && spacing >= 0.dp) { "spacing must be finite and nonnegative." }
        require(activeIndicatorWidth.value.isFinite() && activeIndicatorWidth >= dotSize) {
            "activeIndicatorWidth must be finite and at least dotSize."
        }
        require(barHeight.value.isFinite() && barHeight > 0.dp) { "barHeight must be finite and positive." }
        require(maxVisibleDots in MIN_VISIBLE_DOTS..MAX_VISIBLE_DOTS) {
            "maxVisibleDots must be in $MIN_VISIBLE_DOTS..$MAX_VISIBLE_DOTS."
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        return other is ParchmentIndicatorDimensions &&
            dotSize == other.dotSize &&
            spacing == other.spacing &&
            activeIndicatorWidth == other.activeIndicatorWidth &&
            barHeight == other.barHeight &&
            maxVisibleDots == other.maxVisibleDots
    }

    override fun hashCode(): Int {
        var result = dotSize.hashCode()
        result = HASH_MULTIPLIER * result + spacing.hashCode()
        result = HASH_MULTIPLIER * result + activeIndicatorWidth.hashCode()
        result = HASH_MULTIPLIER * result + barHeight.hashCode()
        return HASH_MULTIPLIER * result + maxVisibleDots
    }

    override fun toString(): String =
        "ParchmentIndicatorDimensions(dotSize=$dotSize, spacing=$spacing, " +
            "activeIndicatorWidth=$activeIndicatorWidth, barHeight=$barHeight, maxVisibleDots=$maxVisibleDots)"

    public companion object {
        /** Default indicator sizing (`8.dp` dots, `6.dp` spacing, `24.dp` pill, `3.dp` bar, `7` dots). */
        public val Default: ParchmentIndicatorDimensions = ParchmentIndicatorDimensions()
    }
}

/**
 * Pure draw-phase page indicator bound to [state] that reads scroll layout state and
 * [autoPlayProgress] strictly inside its `Canvas` draw block, causing zero recompositions during
 * scrolling or auto-play timer updates.
 *
 * @param state hoistable [ParchmentState] whose fractional page position drives the indicator
 * @param modifier layout modifier applied to the indicator canvas
 * @param style visual animation style ([ParchmentIndicatorStyle])
 * @param circular whether page indices wrap seamlessly from the last item back to `0`
 * @param autoPlayProgress lambda returning normalized `[0f, 1f]` fill progress for the active bar
 *     in [ParchmentIndicatorStyle.SEGMENTED_BAR]
 * @param colors active and inactive indicator colors
 * @param dimensions dot, spacing, pill, bar height, and scrolling window dimensions
 */
@Composable
public fun ParchmentPageIndicator(
    state: ParchmentState,
    modifier: Modifier = Modifier,
    style: ParchmentIndicatorStyle = ParchmentIndicatorStyle.EXPANDING_PILL,
    circular: Boolean = false,
    autoPlayProgress: () -> Float = { 0f },
    colors: ParchmentIndicatorColors = ParchmentIndicatorColors.Default,
    dimensions: ParchmentIndicatorDimensions = ParchmentIndicatorDimensions.Default,
) {
    val layoutDirection = LocalLayoutDirection.current
    val resources = LocalResources.current
    val drawer = remember { IndicatorDrawer() }
    val activePage =
        remember(state, circular, layoutDirection) {
            derivedStateOf(structuralEqualityPolicy()) {
                val progress = IndicatorMath.resolveProgress(state, circular, layoutDirection)
                IndicatorMath.resolveActiveSegmentIndex(progress, circular) + 1
            }
        }
    val indicatorModifier =
        modifier
            .indicatorSemantics(state, activePage, resources)
            .indicatorIntrinsicSize(state, style, dimensions)
    Canvas(modifier = indicatorModifier) {
        val progress = IndicatorMath.resolveProgress(state, circular, layoutDirection)
        if (progress.pageCount > 0) {
            when {
                style == ParchmentIndicatorStyle.WORM ->
                    drawer.run { drawWorm(progress, circular, colors, dimensions) }
                style == ParchmentIndicatorStyle.EXPANDING_PILL ->
                    drawer.run { drawExpandingPill(progress, circular, colors, dimensions) }
                style == ParchmentIndicatorStyle.SCROLLING_DOTS ->
                    drawer.run { drawScrollingDots(progress, circular, colors, dimensions) }
                else ->
                    drawer.run { drawSegmentedBar(progress, circular, autoPlayProgress(), colors, dimensions) }
            }
        }
    }
}

private fun Modifier.indicatorIntrinsicSize(
    state: ParchmentState,
    style: ParchmentIndicatorStyle,
    dimensions: ParchmentIndicatorDimensions,
): Modifier =
    layout { measurable, constraints ->
        val size = indicatorConstraints(state, style, dimensions, constraints)
        val placeable = measurable.measure(size)
        layout(size.maxWidth, size.maxHeight) { placeable.place(0, 0) }
    }

internal fun Density.indicatorConstraints(
    state: ParchmentState,
    style: ParchmentIndicatorStyle,
    dimensions: ParchmentIndicatorDimensions,
    constraints: Constraints,
): Constraints {
    val desiredHeight =
        if (style == ParchmentIndicatorStyle.SEGMENTED_BAR) {
            dimensions.barHeight.roundToPx()
        } else {
            dimensions.dotSize.roundToPx()
        }
    val desiredWidth =
        if (constraints.hasFixedWidth) {
            constraints.maxWidth
        } else if (style == ParchmentIndicatorStyle.SEGMENTED_BAR) {
            if (constraints.hasBoundedWidth) {
                constraints.maxWidth
            } else {
                DEFAULT_SEGMENTED_FALLBACK_WIDTH_DP.dp.roundToPx()
            }
        } else {
            computeIndicatorPreferredWidthPx(
                count = state.totalItemsCount.coerceAtLeast(0),
                style = style,
                dimensions = dimensions,
                density = this,
            )
        }
    val size = constraints.constrainPackedSize(desiredWidth, desiredHeight)
    return Constraints.fixed(size.width, size.height)
}

private fun Modifier.indicatorSemantics(
    state: ParchmentState,
    activePage: State<Int>,
    resources: Resources?,
): Modifier =
    semantics {
        val count = state.totalItemsCount
        if (count > 0) {
            val activeNumber = activePage.value
            contentDescription =
                ParchmentA11y.formattedString(
                    resources = resources,
                    resId = NativeR.string.parchment_compose_page_indicator_description,
                    firstArg = activeNumber,
                    secondArg = count,
                    fallback = "Page $activeNumber of $count",
                )
        }
    }

private fun computeIndicatorPreferredWidthPx(
    count: Int,
    style: ParchmentIndicatorStyle,
    dimensions: ParchmentIndicatorDimensions,
    density: Density,
): Int {
    if (count <= 0) return 0
    val visible =
        if (style == ParchmentIndicatorStyle.SCROLLING_DOTS) {
            minOf(count, dimensions.maxVisibleDots)
        } else {
            count
        }
    return with(density) {
        val dotSizePx = dimensions.dotSize.roundToPx()
        val spacingPx = dimensions.spacing.roundToPx()
        val activeWidthPx =
            if (style == ParchmentIndicatorStyle.EXPANDING_PILL) {
                dimensions.activeIndicatorWidth.roundToPx()
            } else {
                dotSizePx
            }
        val pitch = dotSizePx.toLong() + spacingPx
        (activeWidthPx + (visible - 1L) * pitch).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }
}

// Keep the count and fractional page together without allocating on draw or semantics reads.
@JvmInline
internal value class IndicatorProgress private constructor(
    private val packed: Long,
) {
    constructor(pageCount: Int, exactPage: Float) : this(
        (pageCount.toLong() shl Int.SIZE_BITS) or exactPage.toRawBits().toUInt().toLong(),
    )

    val pageCount: Int get() = (packed ushr Int.SIZE_BITS).toInt()
    val exactPage: Float get() = Float.fromBits(packed.toInt())
    val basePage: Int get() = exactPage.toInt().coerceIn(0, (pageCount - 1).coerceAtLeast(0))
    val fraction: Float get() = (exactPage - basePage.toFloat()).coerceIn(0f, 1f)

    fun nextPage(circular: Boolean): Int =
        when {
            pageCount <= 1 -> basePage
            basePage + 1 < pageCount -> basePage + 1
            circular -> 0
            else -> basePage
        }

    fun pillWeight(
        index: Int,
        next: Int,
    ): Float =
        when {
            index == basePage && index == next -> 1f
            index == basePage -> 1f - fraction
            index == next -> fraction
            else -> 0f
        }
}

internal class ScrollingDotWindow {
    @JvmField var firstVirtualIndex: Int = 0

    @JvmField var lastVirtualIndex: Int = -1

    @JvmField var windowCenter: Float = 0f

    @JvmField var halfWindow: Float = 0f

    @JvmField var hasMoreLeading: Boolean = false

    @JvmField var hasMoreTrailing: Boolean = false
}

internal object IndicatorMath {
    fun resolveProgress(
        state: ParchmentState,
        circular: Boolean,
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
    ): IndicatorProgress {
        val info = state.layoutInfo
        val carousel = state.targetResolver as? CarouselPageSource
        return if (carousel != null && carousel.carouselStep > 0 && carousel.carouselItemCount > 0) {
            val step = carousel.carouselStep.toLong()
            val rawPage =
                if (carousel.carouselIsCircular) {
                    val period = carousel.carouselItemCount * step
                    val inPeriod = CircularVirtualSpace.wrapCircularPosition(info.viewportStartOffset, period)
                    (inPeriod.toDouble() / step).toFloat()
                } else {
                    finiteCarouselPage(info.viewportStartOffset, step, carousel.carouselMaxScroll)
                }
            normalizePageProgress(rawPage, carousel.carouselItemCount, carousel.carouselIsCircular)
        } else {
            resolveProgressFromLayoutInfo(info, circular, layoutDirection)
        }
    }

    private fun finiteCarouselPage(
        offset: Long,
        step: Long,
        maximum: Long,
    ): Float {
        val bounded = offset.coerceIn(0L, maximum)
        val page = bounded / step
        val start = page * step
        val interval = minOf(step, maximum - start)
        if (interval == 0L) return page.toFloat()
        val distance = bounded - start
        val progress = (page + distance.toDouble() / interval).toFloat()
        // A large page number can round the last pixel before a midpoint up to the midpoint.
        val prematureTie = distance * 2L < interval && progress.toDouble() == page + HALF_FACTOR.toDouble()
        return if (prematureTie) progress.nextDown() else progress
    }

    fun resolveProgressFromLayoutInfo(
        info: ParchmentLayoutInfo,
        circular: Boolean,
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
    ): IndicatorProgress {
        val total = info.totalItemsCount
        val visible = info.visibleItemsInfo
        if (total <= 1 || visible.isEmpty()) {
            return IndicatorProgress(total.coerceAtLeast(0), 0f)
        }

        val vertical = info.orientation == Orientation.Vertical
        val viewportMain = if (vertical) info.viewportSize.height else info.viewportSize.width
        val mirrored =
            CircularVirtualSpace.isEffectiveReverseScrolling(info.orientation, info.reverseLayout, layoutDirection)
        val first = visible[0]
        val firstStart = ViewportItemMetrics.logicalItemStart(first, vertical, viewportMain, mirrored)
        val firstExtent = if (vertical) first.size.height else first.size.width
        val stride =
            if (visible.size >= 2) {
                val secondStart = ViewportItemMetrics.logicalItemStart(visible[1], vertical, viewportMain, mirrored)
                abs(secondStart - firstStart).coerceAtLeast(1)
            } else {
                firstExtent.coerceAtLeast(1)
            }
        val scrolledPast = (info.beforeContentPadding - firstStart).toFloat()
        val rawPage = first.index.toFloat() + (scrolledPast / stride.toFloat())
        return normalizePageProgress(rawPage, total, circular)
    }

    fun normalizePageProgress(
        rawPage: Float,
        pageCount: Int,
        circular: Boolean,
    ): IndicatorProgress {
        if (pageCount <= 1) return IndicatorProgress(pageCount.coerceAtLeast(0), 0f)
        val safeRaw = if (rawPage.isFinite()) rawPage else 0f
        val page =
            if (circular) {
                val count = pageCount.toFloat()
                val remainder = safeRaw % count
                // Adding the count to a positive remainder erases small fractions on large lists.
                if (remainder < 0f) (remainder + count) % count else remainder
            } else {
                safeRaw.coerceIn(0f, (pageCount - 1).toFloat())
            }
        return IndicatorProgress(pageCount, page)
    }

    fun computeWormSpan(
        basePage: Int,
        fraction: Float,
        dotSizePx: Float,
        spacingPx: Float,
    ): Long {
        val pitch = dotSizePx + spacingPx
        val clamped = fraction.coerceIn(0f, 1f)
        val headProgress = (clamped * WORM_HALF_PHASE_MULTIPLIER).coerceIn(0f, 1f)
        val tailProgress = ((clamped - HALF_FACTOR) * WORM_HALF_PHASE_MULTIPLIER).coerceIn(0f, 1f)
        val baseLeft = basePage.toFloat() * pitch
        val left = baseLeft + tailProgress * pitch
        val right = baseLeft + dotSizePx + headProgress * pitch
        return packFloats(left, right)
    }

    fun computeExpandingPillWidth(
        index: Int,
        progress: IndicatorProgress,
        circular: Boolean,
        dotSizePx: Float,
        activeWidthPx: Float,
    ): Float {
        val extra = (activeWidthPx - dotSizePx).coerceAtLeast(0f)
        return dotSizePx + extra * progress.pillWeight(index, progress.nextPage(circular))
    }

    fun computeScrollingDotScale(
        absRelFromCenter: Float,
        halfWindow: Float,
        hasMoreOnSide: Boolean,
    ): Float {
        if (!hasMoreOnSide) {
            return if (absRelFromCenter <= halfWindow + HALF_FACTOR) 1f else 0f
        }
        val edgeDistance = halfWindow - absRelFromCenter
        return when {
            edgeDistance >= EDGE_DOT_CORE_DISTANCE -> 1f
            edgeDistance >= 0f ->
                EDGE_DOT_MIN_SCALE + ((edgeDistance / EDGE_DOT_CORE_DISTANCE) * (1f - EDGE_DOT_MIN_SCALE))
            edgeDistance > -1f -> EDGE_DOT_MIN_SCALE * (1f + edgeDistance)
            else -> 0f
        }
    }

    fun computeScrollingDotWindow(
        progress: IndicatorProgress,
        circular: Boolean,
        maxVisibleDots: Int,
        window: ScrollingDotWindow = ScrollingDotWindow(),
    ): ScrollingDotWindow {
        val count = progress.pageCount
        val visibleSlots = minOf(maxVisibleDots, count).coerceAtLeast(1)
        val half = (visibleSlots - 1).toFloat() * HALF_FACTOR
        val wraps = circular && count > 1
        val allVisible = !wraps && count <= maxVisibleDots
        val end = (count - 1).toFloat() - half
        val center =
            when {
                wraps -> progress.exactPage
                allVisible -> half
                else -> progress.exactPage.coerceIn(half, end)
            }
        val first = floor(center - half).toInt() - 1
        val last = (ceil(center + half).toLong() + 1L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        window.firstVirtualIndex = if (wraps) first else first.coerceAtLeast(0)
        window.lastVirtualIndex = if (wraps) last else last.coerceAtMost(count - 1)
        window.windowCenter = center
        window.halfWindow = half
        window.hasMoreLeading = wraps || (!allVisible && center > half)
        window.hasMoreTrailing = wraps || (!allVisible && center < end)
        return window
    }

    fun computeSegmentedBarFill(
        index: Int,
        activeIndex: Int,
        autoPlayProgress: Float,
    ): Float =
        when {
            index < activeIndex -> 1f
            index > activeIndex -> 0f
            else -> if (autoPlayProgress.isFinite()) autoPlayProgress.coerceIn(0f, 1f) else 0f
        }

    fun resolveActiveSegmentIndex(
        progress: IndicatorProgress,
        circular: Boolean,
    ): Int {
        if (progress.pageCount <= 1) return 0
        val rounded = progress.exactPage.roundToInt()
        return if (circular) {
            Math.floorMod(rounded, progress.pageCount)
        } else {
            rounded.coerceIn(0, progress.pageCount - 1)
        }
    }
}

private class IndicatorDrawer {
    private val window = ScrollingDotWindow()
    private val clip = Rect()

    private inline fun firstMatching(
        count: Int,
        matches: (Int) -> Boolean,
    ): Int {
        var low = 0
        var high = count
        while (low < high) {
            val mid = low + (high - low) / 2
            if (matches(mid)) high = mid else low = mid + 1
        }
        return low
    }

    fun DrawScope.drawWorm(
        progress: IndicatorProgress,
        circular: Boolean,
        colors: ParchmentIndicatorColors,
        dimensions: ParchmentIndicatorDimensions,
    ) {
        val count = progress.pageCount
        val dotSizePx = dimensions.dotSize.toPx()
        val spacingPx = dimensions.spacing.toPx()
        val pitch = dotSizePx + spacingPx
        val totalWidth = count * dotSizePx + (count - 1).coerceAtLeast(0) * spacingPx
        val startX = (size.width - totalWidth) * HALF_FACTOR
        val topY = (size.height - dotSizePx) * HALF_FACTOR
        val radius = dotSizePx * HALF_FACTOR
        val corner = CornerRadius(radius, radius)
        val isRtl = layoutDirection == LayoutDirection.Rtl

        if (!drawContext.canvas.nativeCanvas.getClipBounds(clip)) return
        val first = firstMatching(count) { startX + it * pitch + radius + radius > clip.left }
        val end = firstMatching(count) { startX + it * pitch + radius - radius >= clip.right }
        val from = if (isRtl) count - end else first
        val toExclusive = if (isRtl) count - first else end
        for (index in from until toExclusive) {
            val slotIndex = visualSlot(index, count, isRtl)
            val centerX = startX + slotIndex * pitch + radius
            drawCircle(colors.inactiveColor, radius = radius, center = Offset(centerX, topY + radius))
        }

        val atTerminalItem = count > 1 && progress.basePage == count - 1
        val wrappingSeam = circular && atTerminalItem && progress.fraction > 0f
        if (wrappingSeam) {
            val lastSlot = if (isRtl) 0 else count - 1
            val firstSlot = if (isRtl) count - 1 else 0
            drawCircle(
                color = colors.activeColor.copy(alpha = colors.activeColor.alpha * (1f - progress.fraction)),
                radius = radius,
                center = Offset(startX + lastSlot * pitch + radius, topY + radius),
            )
            drawCircle(
                color = colors.activeColor.copy(alpha = colors.activeColor.alpha * progress.fraction),
                radius = radius,
                center = Offset(startX + firstSlot * pitch + radius, topY + radius),
            )
        } else {
            val packed = IndicatorMath.computeWormSpan(progress.basePage, progress.fraction, dotSizePx, spacingPx)
            val rawLeft = unpackFloat1(packed)
            val rawRight = unpackFloat2(packed)
            val left = if (isRtl) startX + totalWidth - rawRight else startX + rawLeft
            val capsuleWidth = (rawRight - rawLeft).coerceAtLeast(dotSizePx)
            drawRoundRect(
                color = colors.activeColor,
                topLeft = Offset(left, topY),
                size = Size(capsuleWidth, dotSizePx),
                cornerRadius = corner,
            )
        }
    }

    fun DrawScope.drawExpandingPill(
        progress: IndicatorProgress,
        circular: Boolean,
        colors: ParchmentIndicatorColors,
        dimensions: ParchmentIndicatorDimensions,
    ) {
        val count = progress.pageCount
        val dotSizePx = dimensions.dotSize.toPx()
        val spacingPx = dimensions.spacing.toPx()
        val activeWidthPx = dimensions.activeIndicatorWidth.toPx()
        val totalWidth = activeWidthPx + (count - 1).coerceAtLeast(0) * (dotSizePx + spacingPx)
        val topY = (size.height - dotSizePx) * HALF_FACTOR
        val radius = dotSizePx * HALF_FACTOR
        val corner = CornerRadius(radius, radius)
        val isRtl = layoutDirection == LayoutDirection.Rtl
        val extra = (activeWidthPx - dotSizePx).coerceAtLeast(0f)

        val nextPage = progress.nextPage(circular)
        if (!drawContext.canvas.nativeCanvas.getClipBounds(clip)) return
        val baseSlot = visualSlot(progress.basePage, count, isRtl)
        val nextSlot = visualSlot(nextPage, count, isRtl)
        val pitch = dotSizePx + spacingPx
        var cursorX = (size.width - totalWidth) * HALF_FACTOR
        var slot = 0
        while (slot < count && cursorX < clip.right) {
            if (slot != baseSlot && slot != nextSlot && cursorX + dotSizePx <= clip.left) {
                val stop = nextActiveSlot(slot, count, baseSlot, nextSlot)
                if (cursorX + pitch == cursorX) {
                    slot = stop
                } else {
                    val skip = exactPitchSteps(cursorX, pitch, stop - slot)
                    cursorX = (cursorX + pitch.toDouble() * skip).toFloat()
                    slot += skip
                }
                while (slot < stop && cursorX + dotSizePx <= clip.left) {
                    cursorX += pitch
                    slot++
                }
                continue
            }
            val index = visualSlot(slot, count, isRtl)
            val pillWidth =
                IndicatorMath.computeExpandingPillWidth(index, progress, circular, dotSizePx, activeWidthPx)
            val activeWeight =
                if (extra > 0f) {
                    ((pillWidth - dotSizePx) / extra).coerceIn(0f, 1f)
                } else {
                    progress.pillWeight(index, nextPage)
                }
            val color = lerp(colors.inactiveColor, colors.activeColor, activeWeight)
            drawRoundRect(
                color = color,
                topLeft = Offset(cursorX, topY),
                size = Size(pillWidth, dotSizePx),
                cornerRadius = corner,
            )
            cursorX += pillWidth + spacingPx
            slot++
        }
    }

    private fun visualSlot(
        index: Int,
        count: Int,
        isRtl: Boolean,
    ): Int = if (isRtl) count - 1 - index else index

    private fun nextActiveSlot(
        slot: Int,
        count: Int,
        base: Int,
        next: Int,
    ): Int = minOf(if (base > slot) base else count, if (next > slot) next else count)

    // Toward zero the cursor's precision can only increase. A whole number of current
    // ULPs per step therefore gives exactly the same positions as repeated Float additions.
    private fun exactPitchSteps(
        cursor: Float,
        pitch: Float,
        count: Int,
    ): Int {
        val limit = minOf(0, clip.left)
        if (cursor >= limit || pitch % Math.ulp(cursor) != 0f) return 0
        return minOf(count, ((limit.toDouble() - cursor) / pitch).toInt())
    }

    fun DrawScope.drawScrollingDots(
        progress: IndicatorProgress,
        circular: Boolean,
        colors: ParchmentIndicatorColors,
        dimensions: ParchmentIndicatorDimensions,
    ) {
        val dotSizePx = dimensions.dotSize.toPx()
        val spacingPx = dimensions.spacing.toPx()
        val pitch = dotSizePx + spacingPx
        val baseRadius = dotSizePx * HALF_FACTOR
        val centerX = size.width * HALF_FACTOR
        val centerY = size.height * HALF_FACTOR
        val isRtl = layoutDirection == LayoutDirection.Rtl
        IndicatorMath.computeScrollingDotWindow(progress, circular, dimensions.maxVisibleDots, window)

        for (virtualIndex in window.firstVirtualIndex..window.lastVirtualIndex) {
            val relFromCenter = virtualIndex.toFloat() - window.windowCenter
            val hasMoreOnSide = if (relFromCenter < 0f) window.hasMoreLeading else window.hasMoreTrailing
            val scale = IndicatorMath.computeScrollingDotScale(abs(relFromCenter), window.halfWindow, hasMoreOnSide)
            if (scale >= MIN_VISIBLE_DOT_SCALE) {
                val activeWeight = (1f - abs(virtualIndex.toFloat() - progress.exactPage)).coerceIn(0f, 1f)
                val xOffset = if (isRtl) -relFromCenter * pitch else relFromCenter * pitch
                val color = lerp(colors.inactiveColor, colors.activeColor, activeWeight)
                drawCircle(
                    color = color,
                    radius = baseRadius * scale,
                    center = Offset(centerX + xOffset, centerY),
                )
            }
        }
    }

    fun DrawScope.drawSegmentedBar(
        progress: IndicatorProgress,
        circular: Boolean,
        autoPlayProgress: Float,
        colors: ParchmentIndicatorColors,
        dimensions: ParchmentIndicatorDimensions,
    ) {
        val count = progress.pageCount
        val spacingPx = dimensions.spacing.toPx()
        val barHeightPx = minOf(dimensions.barHeight.toPx(), size.height)
        val totalGaps = (count - 1).coerceAtLeast(0) * spacingPx
        val segWidth = ((size.width - totalGaps) / count.toFloat()).coerceAtLeast(1f)
        val topY = (size.height - barHeightPx) * HALF_FACTOR
        val corner = CornerRadius(barHeightPx * HALF_FACTOR, barHeightPx * HALF_FACTOR)
        val activeIndex = IndicatorMath.resolveActiveSegmentIndex(progress, circular)
        val isRtl = layoutDirection == LayoutDirection.Rtl

        if (!drawContext.canvas.nativeCanvas.getClipBounds(clip)) return
        val pitch = segWidth + spacingPx
        val first = firstMatching(count) { it * pitch + segWidth > clip.left }
        val end = firstMatching(count) { it * pitch >= clip.right }
        val from = if (isRtl) count - end else first
        val toExclusive = if (isRtl) count - first else end
        for (index in from until toExclusive) {
            val segLeft = visualSlot(index, count, isRtl) * pitch
            drawRoundRect(
                color = colors.inactiveColor,
                topLeft = Offset(segLeft, topY),
                size = Size(segWidth, barHeightPx),
                cornerRadius = corner,
            )
            val fill = IndicatorMath.computeSegmentedBarFill(index, activeIndex, autoPlayProgress)
            if (fill > 0f) {
                val fillWidth = segWidth * fill
                val fillLeft = if (isRtl) segLeft + segWidth - fillWidth else segLeft
                drawRoundRect(
                    color = colors.activeColor,
                    topLeft = Offset(fillLeft, topY),
                    size = Size(fillWidth, barHeightPx),
                    cornerRadius = corner,
                )
            }
        }
    }
}
