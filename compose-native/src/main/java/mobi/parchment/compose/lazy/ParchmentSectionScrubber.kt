// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.view.SoundEffectConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import mobi.parchment.widget.adapterview.SectionScrubber
import mobi.parchment.widget.adapterview.SectionScrubber.Section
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
 * Immutable validated list of [SectionScrubber.Section] descriptors for [ParchmentSectionScrubber].
 */
@Immutable
public class ParchmentSectionList(
    sections: List<SectionScrubber.Section>,
) {
    private val copied: List<SectionScrubber.Section> = sections.toList()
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
    public val sections: List<SectionScrubber.Section>
        get() = copied

    /** Number of sections in this list. */
    public val size: Int
        get() = copied.size

    /** Returns the [SectionScrubber.Section] at [index]. */
    public operator fun get(index: Int): SectionScrubber.Section = copied[index]

    /** Resolves the active section index for [firstVisiblePosition], or `-1` when empty or negative. */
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
        /** Creates a validated [ParchmentSectionList] from ordered [sections]. */
        public fun of(vararg sections: Section): ParchmentSectionList = ParchmentSectionList(sections.asList())
    }
}

private fun sameSections(
    first: List<SectionScrubber.Section>,
    second: List<SectionScrubber.Section>,
): Boolean =
    first.size == second.size &&
        first.indices.all { index ->
            val a = first[index]
            val b = second[index]
            a.key == b.key && a.firstPosition == b.firstPosition && a.label == b.label
        }

/**
 * Color palette for [ParchmentSectionScrubber].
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
    val onTap: (Int) -> Unit,
    val onDragStart: (Int) -> Unit,
    val onDragMove: (Int) -> Unit,
    val onDragFinish: () -> Unit,
)

/**
 * Pure Compose vertical section scrubber rail bound two-way to [ParchmentState] without scroll
 * feedback loops, reusing Parchment's [SectionScrubber.Section] descriptors.
 */
@Composable
public fun ParchmentSectionScrubber(
    sections: ParchmentSectionList,
    state: ParchmentState,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ParchmentScrubberColors = ParchmentScrubberColors.Default,
    onSectionSelected: ((SectionScrubber.Section) -> Unit)? = null,
) {
    var dragging by remember { mutableStateOf(false) }
    var dragIndex by remember { mutableIntStateOf(0) }
    val keyNavIndex = remember(sections, state) { mutableIntStateOf(-1) }
    var focused by remember { mutableStateOf(false) }
    val view = LocalView.current
    val maxIndex = (sections.size - 1).coerceAtLeast(0)
    val interactive = enabled && sections.size > 0
    val activeIndex by remember(sections, state) {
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
                if (it) keyNavIndex.intValue = -1
            },
            onDragIndexChanged = { dragIndex = it },
        )
    val scrubberModifier =
        modifier
            .scrubberSemantics(sections, activeIndex, interactive) { target ->
                callbacksState.value.onTap(target)
            }.onFocusChanged { focusState ->
                focused = focusState.isFocused
                if (!focusState.isFocused) keyNavIndex.intValue = -1
            }.scrubberKeyNavigation(sections, state, activeIndex, keyNavIndex, interactive, callbacksState, view)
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

@Suppress("LongParameterList")
private fun Modifier.scrubberKeyNavigation(
    sections: ParchmentSectionList,
    state: ParchmentState,
    activeIndex: Int,
    keyNavIndex: androidx.compose.runtime.MutableIntState,
    interactive: Boolean,
    callbacksState: State<ScrubberGestureCallbacks>,
    view: android.view.View,
): Modifier =
    onKeyEvent { event ->
        val current = if (keyNavIndex.intValue >= 0) keyNavIndex.intValue else activeIndex
        val target =
            if (interactive) {
                resolveScrubberKeyTarget(
                    key = event.key,
                    type = event.type,
                    activeIndex = current,
                    sectionCount = sections.size,
                    reverseLayout = state.layoutInfo.reverseLayout,
                )
            } else {
                -1
            }
        if (target >= 0) {
            keyNavIndex.intValue = target
            if (view.isSoundEffectsEnabled) {
                val sound =
                    if (target >= current) {
                        SoundEffectConstants.NAVIGATION_DOWN
                    } else {
                        SoundEffectConstants.NAVIGATION_UP
                    }
                view.playSoundEffect(sound)
            }
            callbacksState.value.onTap(target)
            true
        } else {
            false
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
    return when (key) {
        Key.DirectionUp -> {
            val next = clamped + if (reverseLayout) 1 else -1
            if (next in 0..last) next else -1
        }
        Key.DirectionDown -> {
            val next = clamped + if (reverseLayout) -1 else 1
            if (next in 0..last) next else -1
        }
        Key.PageUp, Key.ChannelUp -> (clamped - 1).coerceAtLeast(0)
        Key.PageDown, Key.ChannelDown -> (clamped + 1).coerceAtMost(last)
        Key.MoveHome -> 0
        Key.MoveEnd -> last
        else -> -1
    }
}

@Composable
private fun rememberScrubberCallbacks(
    sections: ParchmentSectionList,
    state: ParchmentState,
    interactive: Boolean,
    onSectionSelected: ((SectionScrubber.Section) -> Unit)?,
    onDraggingChanged: (Boolean) -> Unit,
    onDragIndexChanged: (Int) -> Unit,
): State<ScrubberGestureCallbacks> {
    val coroutineScope = rememberCoroutineScope()
    val latestOnSectionSelected by rememberUpdatedState(onSectionSelected)
    var lastDispatched by remember(sections, state) { mutableIntStateOf(-1) }
    val jumpJobHolder = remember(state) { JumpJobHolder() }
    val maxIndex = (sections.size - 1).coerceAtLeast(0)

    DisposableEffect(jumpJobHolder) {
        onDispose {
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
        if (sections.size > 0) {
            val maxIndex = sections.size - 1
            stateDescription = sections[activeIndex.coerceIn(0, maxIndex)].label
            progressBarRangeInfo =
                ProgressBarRangeInfo(
                    current = activeIndex.toFloat(),
                    range = 0f..maxIndex.toFloat(),
                    steps = (sections.size - 2).coerceAtLeast(0),
                )
            setProgress { value ->
                if (!interactive) {
                    false
                } else {
                    onSelect(value.roundToInt())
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
    if (sectionCount <= 0) return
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
    if (sectionCount <= 1 || heightPx <= 0) return 0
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
