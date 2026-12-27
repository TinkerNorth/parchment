// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import mobi.parchment.widget.adapterview.SectionScrubber
import mobi.parchment.widget.adapterview.SectionScrubber.Section
import kotlin.math.roundToInt

private const val HASH_MULTIPLIER = 31
private const val HALF = 0.5f
private const val TRACK_WIDTH_DP = 4
private const val THUMB_RADIUS_DP = 8
private const val TICK_RADIUS_DP = 2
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

    init {
        val seenKeys = HashSet<Long>(copied.size)
        var lastStart = -1
        for (section in copied) {
            require(seenKeys.add(section.key)) { "Duplicate section key ${section.key}." }
            if (section.firstPosition >= 0) {
                require(section.firstPosition >= lastStart) {
                    "Populated section starts must be nondecreasing."
                }
                lastStart = section.firstPosition
            }
        }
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
        var matched = -1
        for (index in copied.indices) {
            val start = copied[index].firstPosition
            if (start >= 0 && start <= firstVisiblePosition) {
                matched = index
            }
        }
        return if (matched >= 0) matched else 0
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
    val coroutineScope = rememberCoroutineScope()
    var dragging by remember { mutableStateOf(false) }
    var dragIndex by remember { mutableIntStateOf(0) }
    var lastDispatched by remember(sections) { mutableIntStateOf(-1) }
    val maxIndex = (sections.size - 1).coerceAtLeast(0)
    val interactive = enabled && sections.size > 0
    val activeIndex by remember(sections, state) {
        derivedStateOf {
            val raw = if (dragging) dragIndex else sections.indexForPosition(state.firstVisibleItemIndex)
            raw.coerceIn(0, maxIndex)
        }
    }
    val selectIndex: (Int) -> Unit = { target ->
        if (interactive) {
            val clamped = target.coerceIn(0, maxIndex)
            dragIndex = clamped
            if (clamped != lastDispatched) {
                lastDispatched = clamped
                val section = sections[clamped]
                onSectionSelected?.invoke(section)
                if (section.firstPosition >= 0) {
                    coroutineScope.launch { state.scrollToItem(section.firstPosition) }
                }
            }
        }
    }
    val scrubberModifier =
        modifier
            .scrubberSemantics(sections, activeIndex, interactive, selectIndex)
            .scrubberGestures(
                sections = sections,
                interactive = interactive,
                onDragActive = { active ->
                    dragging = active
                    if (active) lastDispatched = -1
                },
                onSelect = selectIndex,
            )
    Canvas(modifier = scrubberModifier) {
        drawScrubberRail(sections.size, activeIndex, colors)
    }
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
    interactive: Boolean,
    onDragActive: (Boolean) -> Unit,
    onSelect: (Int) -> Unit,
): Modifier =
    pointerInput(sections, interactive) {
        if (!interactive) return@pointerInput
        detectTapGestures { offset ->
            onDragActive(false)
            onSelect(scrubberIndexForY(offset.y, size.height, sections.size))
        }
    }.pointerInput(sections, interactive) {
        if (!interactive) return@pointerInput
        detectVerticalDragGestures(
            onDragStart = { start ->
                onDragActive(true)
                onSelect(scrubberIndexForY(start.y, size.height, sections.size))
            },
            onDragEnd = { onDragActive(false) },
            onDragCancel = { onDragActive(false) },
            onVerticalDrag = { change, _ ->
                change.consume()
                onSelect(scrubberIndexForY(change.position.y, size.height, sections.size))
            },
        )
    }

private fun DrawScope.drawScrubberRail(
    sectionCount: Int,
    activeIndex: Int,
    colors: ParchmentScrubberColors,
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
    for (index in 0 until sectionCount) {
        val fraction = if (maxIndex == 0) 0f else index.toFloat() / maxIndex.toFloat()
        drawCircle(colors.tickColor, radius = tickRadius, center = Offset(centerX, topY + span * fraction))
    }
    val activeFraction = if (maxIndex == 0) 0f else activeIndex.toFloat() / maxIndex.toFloat()
    drawCircle(colors.thumbColor, radius = thumbRadius, center = Offset(centerX, topY + span * activeFraction))
}

internal fun scrubberIndexForY(
    y: Float,
    heightPx: Int,
    sectionCount: Int,
): Int {
    if (sectionCount <= 1 || heightPx <= 0) return 0
    val fraction = (y / heightPx.toFloat()).coerceIn(0f, 1f)
    return (fraction * (sectionCount - 1)).roundToInt().coerceIn(0, sectionCount - 1)
}
