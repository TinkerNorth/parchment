// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.view.SoundEffectConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import mobi.parchment.compose.lazy.internal.core.Disposal
import java.util.Collections
import kotlin.math.ceil
import kotlin.math.roundToInt

private const val HASH_MULTIPLIER = 31
private const val HALF = 0.5f
private const val TRACK_WIDTH_DP = 4
private const val THUMB_RADIUS_DP = 8
private const val FOCUS_RING_PADDING_DP = 3
private const val FOCUS_RING_STROKE_DP = 2
private const val TICK_RADIUS_DP = 2
private const val MIN_TICK_SPACING_MULTIPLIER = 3f
private const val DEFAULT_TRACK_COLOR = 0x33000000L
private const val DEFAULT_THUMB_COLOR = 0xFF1A73E8L
private const val DEFAULT_TICK_COLOR = 0x66000000L

/**
 * Immutable validated list of [ParchmentSection] descriptors for [ParchmentSectionScrubber].
 *
 * @param sections Ordered sections with unique keys and nondecreasing populated positions.
 */
@Immutable
public class ParchmentSectionList(
    sections: List<ParchmentSection>,
) {
    private val copied: List<ParchmentSection> = Collections.unmodifiableList(sections.toList())
    private val populatedStarts: IntArray
    private val populatedIndices: IntArray

    init {
        val seenKeys = HashSet<Long>(copied.size)
        var lastStart = -1
        var populatedCount = 0
        for (section in copied) {
            require(seenKeys.add(section.key)) { "Duplicate section key ${section.key}." }
            if (section.firstPosition >= 0) {
                require(section.firstPosition >= lastStart) {
                    "Populated section starts must be nondecreasing."
                }
                lastStart = section.firstPosition
                populatedCount++
            }
        }
        val starts = IntArray(populatedCount)
        val indices = IntArray(populatedCount)
        var cursor = 0
        for (index in copied.indices) {
            val start = copied[index].firstPosition
            if (start >= 0) {
                starts[cursor] = start
                indices[cursor] = index
                cursor++
            }
        }
        populatedStarts = starts
        populatedIndices = indices
    }

    /** Immutable ordered list of section descriptors. */
    public val sections: List<ParchmentSection>
        get() = copied

    /** Number of sections in this list. */
    public val size: Int
        get() = copied.size

    /**
     * Looks up one section.
     *
     * @param index Zero-based position in the ordered list.
     * @return Section at the requested position.
     */
    public operator fun get(index: Int): ParchmentSection = copied[index]

    /**
     * Finds the last populated section starting at or before the visible row.
     *
     * @param firstVisiblePosition Index of the first visible row.
     * @return Section index, zero before any populated section, or -1 for empty lists or negative positions.
     */
    public fun indexForPosition(firstVisiblePosition: Int): Int {
        if (copied.isEmpty() || firstVisiblePosition < 0) return -1
        var low = 0
        var high = populatedStarts.lastIndex
        var matchedSlot = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (populatedStarts[mid] <= firstVisiblePosition) {
                matchedSlot = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return if (matchedSlot >= 0) populatedIndices[matchedSlot] else 0
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        return other is ParchmentSectionList && sameSections(copied, other.copied)
    }

    override fun hashCode(): Int {
        var result = 1
        for (section in copied) {
            result = HASH_MULTIPLIER * result + section.key.hashCode()
            result = HASH_MULTIPLIER * result + section.label.hashCode()
            result = HASH_MULTIPLIER * result + section.firstPosition
        }
        return result
    }

    override fun toString(): String = "ParchmentSectionList(size=${copied.size})"

    public companion object {
        /**
         * Validates an ordered set of section descriptors.
         *
         * @param sections Descriptors in display order.
         * @return An immutable copy of the supplied sections.
         */
        public fun of(vararg sections: ParchmentSection): ParchmentSectionList = ParchmentSectionList(sections.asList())
    }
}

private fun sameSections(
    first: List<ParchmentSection>,
    second: List<ParchmentSection>,
): Boolean =
    first.size == second.size &&
        first.indices.all { index ->
            val a = first[index]
            val b = second[index]
            a.key == b.key && a.firstPosition == b.firstPosition && a.label == b.label
        }

/**
 * Color palette for [ParchmentSectionScrubber].
 *
 * @param trackColor Rail color.
 * @param thumbColor Selected section and focus ring color.
 * @param tickColor Color of the section markers.
 */
@Immutable
public class ParchmentScrubberColors(
    public val trackColor: Color,
    public val thumbColor: Color,
    public val tickColor: Color,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentScrubberColors) return false
        return trackColor == other.trackColor && thumbColor == other.thumbColor && tickColor == other.tickColor
    }

    override fun hashCode(): Int {
        var result = trackColor.hashCode()
        result = HASH_MULTIPLIER * result + thumbColor.hashCode()
        result = HASH_MULTIPLIER * result + tickColor.hashCode()
        return result
    }

    public companion object {
        /** Default high-contrast scrubber rail color palette. */
        public val Default: ParchmentScrubberColors =
            ParchmentScrubberColors(
                trackColor = Color(DEFAULT_TRACK_COLOR),
                thumbColor = Color(DEFAULT_THUMB_COLOR),
                tickColor = Color(DEFAULT_TICK_COLOR),
            )
    }
}

private class JumpJobHolder {
    var job: Job? = null
}

private class ScrubberGestureCallbacks(
    @JvmField val onTap: (Int) -> Unit,
    @JvmField val onDragStart: (Int) -> Unit,
    @JvmField val onDragMove: (Int) -> Unit,
    @JvmField val onDragFinish: () -> Unit,
)

/**
 * Pure Compose vertical section scrubber rail bound two-way to [ParchmentState] without scroll
 * feedback loops using [ParchmentSection] descriptors.
 *
 * @param sections Section labels and their first positions.
 * @param state Scroll state of the associated list.
 * @param modifier Modifier for the entire rail, including padding.
 * @param enabled Whether taps, drags, keyboard and accessibility actions are enabled.
 * @param colors Rail, thumb and marker colors.
 * @param contentPadding Insets applied equally to drawing, input and accessibility bounds.
 * @param onSectionSelected Called for each selection, including empty sections.
 */
@Composable
public fun ParchmentSectionScrubber(
    sections: ParchmentSectionList,
    state: ParchmentState,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ParchmentScrubberColors = ParchmentScrubberColors.Default,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    onSectionSelected: ((ParchmentSection) -> Unit)? = null,
) {
    val interactive = enabled && sections.size > 0
    var dragging by remember(sections, state, interactive) { mutableStateOf(false) }
    var dragIndex by remember { mutableIntStateOf(0) }
    val keyNavIndex = remember(sections, state, interactive) { mutableIntStateOf(-1) }
    var focused by remember { mutableStateOf(false) }
    val maxIndex = (sections.size - 1).coerceAtLeast(0)
    val activeIndex by remember(sections, state, interactive) {
        derivedStateOf {
            val raw =
                when {
                    dragging -> dragIndex
                    keyNavIndex.intValue >= 0 -> keyNavIndex.intValue
                    else -> sections.indexForPosition(state.firstVisibleItemIndex)
                }
            raw.coerceIn(0, maxIndex)
        }
    }
    val callbacksState =
        rememberScrubberCallbacks(
            sections = sections,
            state = state,
            interactive = interactive,
            onSectionSelected = onSectionSelected,
            onDraggingChanged = {
                dragging = it
                keyNavIndex.intValue = -1
            },
            onDragIndexChanged = { dragIndex = it },
        )
    val scrubberModifier =
        modifier
            .padding(contentPadding)
            .scrubberSemantics(sections, activeIndex, interactive) { target ->
                callbacksState.value.onTap(target)
            }.onFocusChanged { focusState ->
                focused = focusState.isFocused
                if (!focusState.isFocused) keyNavIndex.intValue = -1
            }.scrubberKeyNavigation(sections, state, activeIndex, keyNavIndex, interactive, callbacksState)
            .focusable(enabled = interactive)
            .scrubberGestures(
                sections = sections,
                state = state,
                interactive = interactive,
                callbacksState = callbacksState,
            )
    Canvas(modifier = scrubberModifier) {
        drawScrubberRail(
            sectionCount = sections.size,
            activeIndex = activeIndex,
            colors = colors,
            reverseLayout = state.layoutInfo.reverseLayout,
            focused = focused,
        )
    }
}

@Composable
private fun Modifier.scrubberKeyNavigation(
    sections: ParchmentSectionList,
    state: ParchmentState,
    activeIndex: Int,
    keyNavIndex: androidx.compose.runtime.MutableIntState,
    interactive: Boolean,
    callbacksState: State<ScrubberGestureCallbacks>,
): Modifier {
    if (!interactive) return this
    val view = LocalView.current
    return onKeyEvent { event ->
        val current = if (keyNavIndex.intValue >= 0) keyNavIndex.intValue else activeIndex
        val reverse = state.layoutInfo.reverseLayout
        val target = resolveScrubberKeyTarget(event.key, event.type, current, sections.size, reverse)
        if (target < 0) return@onKeyEvent false
        if (view.isSoundEffectsEnabled) {
            val down = (target > current) xor reverse
            view.playSoundEffect(if (down) SoundEffectConstants.NAVIGATION_DOWN else SoundEffectConstants.NAVIGATION_UP)
        }
        callbacksState.value.onTap(target)
        keyNavIndex.intValue = target
        true
    }
}

internal fun resolveScrubberKeyTarget(
    key: Key,
    type: KeyEventType,
    activeIndex: Int,
    sectionCount: Int,
    reverseLayout: Boolean,
): Int {
    if (type != KeyEventType.KeyDown || sectionCount <= 0) return -1
    val last = sectionCount - 1
    val clamped = activeIndex.coerceIn(0, last)
    val step = if (reverseLayout) -1 else 1
    val target =
        when (key) {
            Key.DirectionUp, Key.PageUp, Key.ChannelUp -> clamped - step
            Key.DirectionDown, Key.PageDown, Key.ChannelDown -> clamped + step
            Key.MoveHome -> if (reverseLayout) last else 0
            Key.MoveEnd -> if (reverseLayout) 0 else last
            else -> -1
        }
    return if (target in 0..last && target != clamped) target else -1
}

@Composable
private fun rememberScrubberCallbacks(
    sections: ParchmentSectionList,
    state: ParchmentState,
    interactive: Boolean,
    onSectionSelected: ((ParchmentSection) -> Unit)?,
    onDraggingChanged: (Boolean) -> Unit,
    onDragIndexChanged: (Int) -> Unit,
): State<ScrubberGestureCallbacks> {
    val coroutineScope = rememberCoroutineScope()
    val latestOnSectionSelected by rememberUpdatedState(onSectionSelected)
    var lastDispatched by remember(sections, state) { mutableIntStateOf(-1) }
    val jumpJobHolder = remember(sections, state, interactive) { JumpJobHolder() }
    val maxIndex = (sections.size - 1).coerceAtLeast(0)

    DisposableEffect(jumpJobHolder) {
        Disposal {
            jumpJobHolder.job?.cancel()
            jumpJobHolder.job = null
        }
    }

    val dispatchSection: (target: Int, force: Boolean) -> Unit = { target, force ->
        if (interactive) {
            val clamped = target.coerceIn(0, maxIndex)
            onDragIndexChanged(clamped)
            if (force || clamped != lastDispatched) {
                lastDispatched = clamped
                val section = sections[clamped]
                latestOnSectionSelected?.invoke(section)
                if (section.firstPosition >= 0) {
                    jumpJobHolder.job?.cancel()
                    jumpJobHolder.job = coroutineScope.launch { state.scrollToItem(section.firstPosition) }
                }
            }
        }
    }
    return rememberUpdatedState(
        ScrubberGestureCallbacks(
            onTap = { target ->
                onDraggingChanged(false)
                lastDispatched = -1
                dispatchSection(target, true)
                lastDispatched = -1
            },
            onDragStart = { target ->
                onDraggingChanged(true)
                lastDispatched = -1
                dispatchSection(target, true)
            },
            onDragMove = { target -> dispatchSection(target, false) },
            onDragFinish = {
                onDraggingChanged(false)
                lastDispatched = -1
            },
        ),
    )
}

private fun Modifier.scrubberSemantics(
    sections: ParchmentSectionList,
    activeIndex: Int,
    interactive: Boolean,
    onSelect: (Int) -> Unit,
): Modifier =
    semantics {
        if (!interactive) disabled()
        if (sections.size > 0) {
            val maxIndex = sections.size - 1
            stateDescription = sections[activeIndex.coerceIn(0, maxIndex)].label
            progressBarRangeInfo =
                ProgressBarRangeInfo(
                    current = activeIndex.toFloat(),
                    range = 0f..maxIndex.toFloat(),
                    steps = (sections.size - 2).coerceAtLeast(0),
                )
            if (interactive) {
                setProgress { value ->
                    if (!value.isFinite()) return@setProgress false
                    onSelect(value.roundToInt().coerceIn(0, maxIndex))
                    true
                }
            }
        }
    }

private fun Modifier.scrubberGestures(
    sections: ParchmentSectionList,
    state: ParchmentState,
    interactive: Boolean,
    callbacksState: State<ScrubberGestureCallbacks>,
): Modifier =
    pointerInput(sections, state, interactive) {
        if (!interactive) return@pointerInput
        val thumbRadiusPx = THUMB_RADIUS_DP.dp.toPx()
        detectTapGestures { offset ->
            val index =
                scrubberIndexForY(
                    y = offset.y,
                    heightPx = size.height,
                    sectionCount = sections.size,
                    thumbRadiusPx = thumbRadiusPx,
                    reverseLayout = state.layoutInfo.reverseLayout,
                )
            callbacksState.value.onTap(index)
        }
    }.pointerInput(sections, state, interactive) {
        if (!interactive) return@pointerInput
        val thumbRadiusPx = THUMB_RADIUS_DP.dp.toPx()
        detectVerticalDragGestures(
            onDragStart = { start ->
                val index =
                    scrubberIndexForY(
                        y = start.y,
                        heightPx = size.height,
                        sectionCount = sections.size,
                        thumbRadiusPx = thumbRadiusPx,
                        reverseLayout = state.layoutInfo.reverseLayout,
                    )
                callbacksState.value.onDragStart(index)
            },
            onDragEnd = { callbacksState.value.onDragFinish() },
            onDragCancel = { callbacksState.value.onDragFinish() },
            onVerticalDrag = { change, _ ->
                change.consume()
                val index =
                    scrubberIndexForY(
                        y = change.position.y,
                        heightPx = size.height,
                        sectionCount = sections.size,
                        thumbRadiusPx = thumbRadiusPx,
                        reverseLayout = state.layoutInfo.reverseLayout,
                    )
                callbacksState.value.onDragMove(index)
            },
        )
    }

private fun DrawScope.drawScrubberRail(
    sectionCount: Int,
    activeIndex: Int,
    colors: ParchmentScrubberColors,
    reverseLayout: Boolean = false,
    focused: Boolean = false,
) {
    if (sectionCount <= 0 || size.isEmpty()) return
    val maxIndex = (sectionCount - 1).coerceAtLeast(0)
    val centerX = size.width * HALF
    val thumbRadius = THUMB_RADIUS_DP.dp.toPx()
    val topY = thumbRadius
    val bottomY = (size.height - thumbRadius).coerceAtLeast(topY)
    drawLine(
        color = colors.trackColor,
        start = Offset(centerX, topY),
        end = Offset(centerX, bottomY),
        strokeWidth = TRACK_WIDTH_DP.dp.toPx(),
        cap = StrokeCap.Round,
    )
    val span = bottomY - topY
    val tickRadius = TICK_RADIUS_DP.dp.toPx()
    val tickStep = computeScrubberTickStep(sectionCount, span, tickRadius)
    var index = 0
    while (index < sectionCount) {
        val rawFraction = if (maxIndex == 0) 0f else index.toFloat() / maxIndex.toFloat()
        val fraction = if (reverseLayout) 1f - rawFraction else rawFraction
        drawCircle(colors.tickColor, radius = tickRadius, center = Offset(centerX, topY + span * fraction))
        index += tickStep
    }
    val rawActiveFraction = if (maxIndex == 0) 0f else activeIndex.toFloat() / maxIndex.toFloat()
    val activeFraction = if (reverseLayout) 1f - rawActiveFraction else rawActiveFraction
    val thumbCenter = Offset(centerX, topY + span * activeFraction)
    drawCircle(colors.thumbColor, radius = thumbRadius, center = thumbCenter)
    if (focused) {
        drawCircle(
            color = colors.thumbColor,
            radius = thumbRadius + FOCUS_RING_PADDING_DP.dp.toPx(),
            center = thumbCenter,
            style = Stroke(width = FOCUS_RING_STROKE_DP.dp.toPx()),
        )
    }
}

internal fun computeScrubberTickStep(
    sectionCount: Int,
    spanPx: Float,
    tickRadiusPx: Float,
): Int =
    when {
        sectionCount <= 1 || tickRadiusPx <= 0f -> 1
        spanPx <= 0f -> sectionCount
        else -> {
            val rawSpacing = spanPx / (sectionCount - 1).toFloat()
            val minSpacing = MIN_TICK_SPACING_MULTIPLIER * tickRadiusPx
            if (rawSpacing < minSpacing) {
                ceil((minSpacing / rawSpacing).toDouble()).toInt().coerceAtLeast(1)
            } else {
                1
            }
        }
    }

internal fun scrubberIndexForY(
    y: Float,
    heightPx: Int,
    sectionCount: Int,
    thumbRadiusPx: Float = 0f,
    reverseLayout: Boolean = false,
): Int {
    val validPosition = y.isFinite() && thumbRadiusPx.isFinite()
    if (sectionCount <= 1 || heightPx <= 0 || !validPosition) return 0
    val inset = thumbRadiusPx.coerceAtLeast(0f)
    val topY = inset
    val bottomY = (heightPx.toFloat() - inset).coerceAtLeast(topY)
    val span = bottomY - topY
    val rawFraction =
        if (span <= 0f) {
            0f
        } else {
            ((y - topY) / span).coerceIn(0f, 1f)
        }
    val fraction = if (reverseLayout) 1f - rawFraction else rawFraction
    return (fraction * (sectionCount - 1)).roundToInt().coerceIn(0, sectionCount - 1)
}
