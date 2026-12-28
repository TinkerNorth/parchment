// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview

import kotlin.math.abs

private const val INT_BITS = 32
private const val LOW_INT_MASK = 0xFFFF_FFFFL
private const val CIRCULAR_EPOCH_CYCLES = 2048L
private const val HALF_DIVISOR = 2
private const val HERO_PEEK_DIVISOR = 3
private const val CENTERED_PEEK_DIVISOR = 4
private const val CENTERED_MIN_ITEMS = 3
private const val CENTERED_GAP_RESERVE = 3
private const val CENTERED_LOOKAHEAD_SLOTS = 3L

internal fun packSlotBounds(
    start: Int,
    end: Int,
): Long = (start.toLong() shl INT_BITS) or (end.toLong() and LOW_INT_MASK)

internal fun unpackSlotStart(packed: Long): Int = (packed ushr INT_BITS).toInt()

internal fun unpackSlotEnd(packed: Long): Int = (packed and LOW_INT_MASK).toInt()

/**
 * Immutable layout input bundle for [CarouselSurface].
 */
internal class CarouselSurfaceSpec(
    val viewportExtentPx: Int,
    val spacingPx: Int,
    val preferredCardExtentPx: Int,
    val previewPx: Int,
    val preset: MaskedCarouselView.Preset,
    val circular: Boolean = false,
)

/**
 * Thin geometry surface supporting all five [MaskedCarouselView.Preset] modes along either axis
 * with optional 64-bit circular wrapping.
 *
 * Finite [MaskedCarouselView.Preset.HERO] and [MaskedCarouselView.Preset.MULTI_BROWSE] delegate
 * directly to package-private [CarouselGeometry].
 */
internal class CarouselSurface(
    spec: CarouselSurfaceSpec,
    val itemCount: Int,
) {
    constructor(
        widthPx: Int,
        spacingPx: Int,
        preferredCardWidthPx: Int,
        previewPx: Int,
        multiBrowse: Boolean,
        itemCount: Int,
    ) : this(
        spec =
            CarouselSurfaceSpec(
                viewportExtentPx = widthPx,
                spacingPx = spacingPx,
                preferredCardExtentPx = preferredCardWidthPx,
                previewPx = previewPx,
                preset =
                    if (multiBrowse) {
                        MaskedCarouselView.Preset.MULTI_BROWSE
                    } else {
                        MaskedCarouselView.Preset.HERO
                    },
                circular = false,
            ),
        itemCount = itemCount,
    )

    val preset: MaskedCarouselView.Preset = spec.preset

    private val engine: CarouselGeometryEngine = createCarouselEngine(spec, itemCount.coerceAtLeast(0))

    val fullWidth: Int
        get() = engine.fullWidth

    val largeCount: Int
        get() = engine.largeCount

    val step: Int
        get() = engine.step

    val maxScroll: Long
        get() = engine.maxScroll

    val isCircular: Boolean
        get() = engine.isCircular

    val periodLength: Long
        get() = engine.periodLength

    val centerScrollOffset: Long
        get() = engine.centerScrollOffset

    fun clamp(scroll: Long): Long = scroll.coerceIn(0L, maxScroll)

    fun focalScroll(position: Int): Long = engine.focalScroll(position)

    fun nearestFocalScroll(
        position: Int,
        currentScroll: Long,
    ): Long {
        val count = itemCount
        return when {
            count <= 0 -> 0L
            !isCircular || periodLength <= 0L -> focalScroll(position.coerceIn(0, count - 1))
            else -> {
                val targetInPeriod = Math.floorMod(position, count).toLong() * step.toLong()
                resolveNearestCircularScroll(currentScroll, periodLength, targetInPeriod, maxScroll)
            }
        }
    }

    fun first(scroll: Long): Int = engine.firstSlot(scroll).toInt()

    fun endExclusive(scroll: Long): Int = engine.endExclusiveSlot(scroll).toInt()

    fun start(
        position: Int,
        scroll: Long,
    ): Int = unpackSlotStart(engine.slotBounds(position.toLong(), scroll))

    fun end(
        position: Int,
        scroll: Long,
    ): Int = unpackSlotEnd(engine.slotBounds(position.toLong(), scroll))

    fun firstSlot(scroll: Long): Long = engine.firstSlot(scroll)

    fun endExclusiveSlot(scroll: Long): Long = engine.endExclusiveSlot(scroll)

    fun slotBounds(
        slot: Long,
        scroll: Long,
    ): Long = engine.slotBounds(slot, scroll)
}

private interface CarouselGeometryEngine {
    val fullWidth: Int
    val largeCount: Int
    val step: Int
    val maxScroll: Long
    val isCircular: Boolean
    val periodLength: Long
    val centerScrollOffset: Long

    fun focalScroll(position: Int): Long

    fun firstSlot(scroll: Long): Long

    fun endExclusiveSlot(scroll: Long): Long

    fun slotBounds(
        slot: Long,
        scroll: Long,
    ): Long
}

private fun createCarouselEngine(
    spec: CarouselSurfaceSpec,
    itemCount: Int,
): CarouselGeometryEngine {
    val width = spec.viewportExtentPx.coerceAtLeast(0)
    val spacing = spec.spacingPx.coerceAtLeast(0)
    val preferred = spec.preferredCardExtentPx.coerceAtLeast(1)
    val preview = spec.previewPx.coerceAtLeast(0)
    return when (spec.preset) {
        MaskedCarouselView.Preset.HERO,
        MaskedCarouselView.Preset.MULTI_BROWSE,
        -> createKeylineEngine(spec, itemCount)
        MaskedCarouselView.Preset.CENTERED_HERO ->
            CenteredHeroEngine(width, spacing, preview, spec.circular, itemCount)
        MaskedCarouselView.Preset.UNCONTAINED ->
            LinearCarouselEngine(width, spacing, preferred, fullScreen = false, circular = spec.circular, itemCount)
        MaskedCarouselView.Preset.FULL_SCREEN ->
            LinearCarouselEngine(width, spacing, width.coerceAtLeast(1), true, spec.circular, itemCount)
    }
}

private fun createKeylineEngine(
    spec: CarouselSurfaceSpec,
    itemCount: Int,
): CarouselGeometryEngine {
    val width = spec.viewportExtentPx.coerceAtLeast(0)
    val spacing = spec.spacingPx.coerceAtLeast(0)
    val preferred = spec.preferredCardExtentPx.coerceAtLeast(1)
    val preview = spec.previewPx.coerceAtLeast(0)
    val multi = spec.preset == MaskedCarouselView.Preset.MULTI_BROWSE
    val legacy = CarouselGeometry(width, spacing, preferred, preview, multi, itemCount)
    val canWrap =
        spec.circular &&
            width > 0 &&
            legacy.step() > 0 &&
            itemCount >= legacy.largeCount() + HALF_DIVISOR
    return if (canWrap) {
        CircularKeylineEngine(width, spacing, preferred, preview, multi, itemCount)
    } else {
        LegacyCarouselEngine(legacy)
    }
}

private class LegacyCarouselEngine(
    private val geometry: CarouselGeometry,
) : CarouselGeometryEngine {
    override val fullWidth: Int
        get() = geometry.fullWidth()

    override val largeCount: Int
        get() = geometry.largeCount()

    override val step: Int
        get() = geometry.step()

    override val maxScroll: Long
        get() = geometry.maxScroll()

    override val isCircular: Boolean = false
    override val periodLength: Long = 0L
    override val centerScrollOffset: Long = 0L

    override fun focalScroll(position: Int): Long = geometry.focalScroll(position)

    override fun firstSlot(scroll: Long): Long = geometry.first(scroll).toLong()

    override fun endExclusiveSlot(scroll: Long): Long = geometry.endExclusive(scroll).toLong()

    override fun slotBounds(
        slot: Long,
        scroll: Long,
    ): Long {
        val pos = slot.toInt()
        return packSlotBounds(geometry.start(pos, scroll), geometry.end(pos, scroll))
    }
}

private class CircularKeylineEngine(
    width: Int,
    spacing: Int,
    preferred: Int,
    preview: Int,
    multi: Boolean,
    private val itemCount: Int,
) : CarouselGeometryEngine {
    private val gap: Int = if (itemCount < HALF_DIVISOR) 0 else minOf(spacing, (width - HALF_DIVISOR).coerceAtLeast(0))
    private val maxPeek: Int = if (multi) minOf(preview, (preferred - 1).coerceAtLeast(0)) else preview
    private val requestedPeek: Int =
        minOf(maxPeek, minOf(width / HERO_PEEK_DIVISOR, (width - gap - 1).coerceAtLeast(0)))

    override val largeCount: Int =
        minOf(
            itemCount,
            maxOf(1, if (multi) ((width - requestedPeek) / (preferred + gap.toLong())).toInt() else 1),
        )

    override val fullWidth: Int = ((width - requestedPeek - largeCount * gap) / largeCount).coerceAtLeast(1)
    private val peek: Int = minOf((width - largeCount * (fullWidth + gap)).coerceAtLeast(0), minOf(maxPeek, fullWidth))
    private val margin: Int = ((width - largeCount * (fullWidth + gap) - peek).coerceAtLeast(0)) / HALF_DIVISOR
    private val occupiedEnd: Int = margin + largeCount * (fullWidth + gap) + peek

    override val step: Int = fullWidth + gap
    override val isCircular: Boolean = true
    override val periodLength: Long = itemCount.toLong() * step.toLong()
    override val maxScroll: Long = periodLength * CIRCULAR_EPOCH_CYCLES
    override val centerScrollOffset: Long = periodLength * (CIRCULAR_EPOCH_CYCLES / HALF_DIVISOR.toLong())

    override fun focalScroll(position: Int): Long {
        val index = Math.floorMod(position, itemCount).toLong()
        return (centerScrollOffset + index * step.toLong()).coerceIn(0L, maxScroll)
    }

    override fun firstSlot(scroll: Long): Long = scroll.coerceIn(0L, maxScroll) / step.toLong()

    override fun endExclusiveSlot(scroll: Long): Long = firstSlot(scroll) + largeCount.toLong() + HALF_DIVISOR.toLong()

    override fun slotBounds(
        slot: Long,
        scroll: Long,
    ): Long {
        val bounded = scroll.coerceIn(0L, maxScroll)
        val frame = bounded / step.toLong()
        val fraction = bounded - frame * step.toLong()
        val start =
            interpolateEdge(
                restingEdge(slot - frame, end = false),
                restingEdge(slot - frame - 1L, end = false),
                fraction,
                step,
            )
        val end =
            interpolateEdge(
                restingEdge(slot - frame, end = true),
                restingEdge(slot - frame - 1L, end = true),
                fraction,
                step,
            )
        return packSlotBounds(start, end)
    }

    private fun restingEdge(
        local: Long,
        end: Boolean,
    ): Int =
        when {
            local < 0L -> margin
            local < largeCount.toLong() -> margin + local.toInt() * step + if (end) fullWidth else 0
            local == largeCount.toLong() -> margin + largeCount * step + if (end) peek else 0
            else -> occupiedEnd
        }
}

private class CenteredHeroEngine(
    private val width: Int,
    spacing: Int,
    preview: Int,
    circular: Boolean,
    private val itemCount: Int,
) : CarouselGeometryEngine {
    private val twoCardMode: Boolean = itemCount == HALF_DIVISOR && width > 0
    private val gap: Int =
        when {
            itemCount < HALF_DIVISOR || width <= 0 -> 0
            twoCardMode -> minOf(spacing, (width - HALF_DIVISOR).coerceAtLeast(0))
            else -> minOf(spacing, ((width - CENTERED_GAP_RESERVE).coerceAtLeast(0)) / HALF_DIVISOR)
        }
    private val peek: Int = resolveCenteredPeek(width, gap, preview, itemCount, twoCardMode)

    override val largeCount: Int = if (itemCount <= 0 || width <= 0) 0 else 1

    override val fullWidth: Int =
        when {
            largeCount == 0 -> 0
            itemCount == 1 -> width
            twoCardMode -> (width - gap - peek).coerceAtLeast(1)
            else -> (width - HALF_DIVISOR * (peek + gap)).coerceAtLeast(1)
        }

    private val effectivePeek: Int = minOf(peek, fullWidth)
    private val occupiedSpan: Int =
        when {
            largeCount == 0 -> 0
            itemCount == 1 -> fullWidth
            twoCardMode -> fullWidth + gap + effectivePeek
            else -> fullWidth + HALF_DIVISOR * (effectivePeek + gap)
        }
    private val margin: Int = ((width - occupiedSpan).coerceAtLeast(0)) / HALF_DIVISOR
    private val occupiedEnd: Int = margin + occupiedSpan

    override val step: Int = if (largeCount == 0) 0 else fullWidth + gap
    override val isCircular: Boolean = circular && itemCount >= CENTERED_MIN_ITEMS && step > 0
    override val periodLength: Long = if (isCircular) itemCount.toLong() * step.toLong() else 0L
    override val maxScroll: Long =
        when {
            step <= 0 || itemCount <= 1 -> 0L
            isCircular -> periodLength * CIRCULAR_EPOCH_CYCLES
            else -> (itemCount - 1).toLong() * step.toLong()
        }
    override val centerScrollOffset: Long =
        if (isCircular) periodLength * (CIRCULAR_EPOCH_CYCLES / HALF_DIVISOR.toLong()) else 0L

    override fun focalScroll(position: Int): Long =
        when {
            itemCount <= 1 || step <= 0 -> 0L
            isCircular -> {
                val index = Math.floorMod(position, itemCount).toLong()
                (centerScrollOffset + index * step.toLong()).coerceIn(0L, maxScroll)
            }
            else -> (position.coerceIn(0, itemCount - 1).toLong() * step.toLong()).coerceIn(0L, maxScroll)
        }

    override fun firstSlot(scroll: Long): Long =
        when {
            itemCount <= 1 || step <= 0 -> 0L
            isCircular -> (scroll.coerceIn(0L, maxScroll) / step.toLong()) - 1L
            twoCardMode -> 0L
            else -> {
                val clamped = scroll.coerceIn(0L, maxScroll)
                val baseFrame = minOf((itemCount - HALF_DIVISOR).toLong(), clamped / step.toLong())
                (baseFrame - 1L).coerceAtLeast(0L)
            }
        }

    override fun endExclusiveSlot(scroll: Long): Long =
        when {
            itemCount <= 0 || width <= 0 -> 0L
            itemCount == 1 || twoCardMode -> itemCount.toLong()
            isCircular -> (scroll.coerceIn(0L, maxScroll) / step.toLong()) + CENTERED_LOOKAHEAD_SLOTS
            else -> {
                val clamped = scroll.coerceIn(0L, maxScroll)
                val baseFrame = minOf((itemCount - HALF_DIVISOR).toLong(), clamped / step.toLong())
                minOf(itemCount.toLong(), baseFrame + CENTERED_LOOKAHEAD_SLOTS)
            }
        }

    override fun slotBounds(
        slot: Long,
        scroll: Long,
    ): Long =
        when {
            largeCount == 0 -> packSlotBounds(0, 0)
            itemCount == 1 ->
                if (slot == 0L) {
                    packSlotBounds(margin, margin + fullWidth)
                } else {
                    packSlotBounds(occupiedEnd, occupiedEnd)
                }
            else -> interpolateCenteredBounds(slot, scroll)
        }

    private fun interpolateCenteredBounds(
        slot: Long,
        scroll: Long,
    ): Long {
        val bounded = scroll.coerceIn(0L, maxScroll)
        val frame =
            if (isCircular) {
                bounded / step.toLong()
            } else {
                minOf((itemCount - HALF_DIVISOR).toLong(), bounded / step.toLong())
            }
        val fraction = bounded - frame * step.toLong()
        val start =
            interpolateEdge(
                restingEdge(slot, frame, end = false),
                restingEdge(slot, frame + 1L, end = false),
                fraction,
                step,
            )
        val end =
            interpolateEdge(
                restingEdge(slot, frame, end = true),
                restingEdge(slot, frame + 1L, end = true),
                fraction,
                step,
            )
        return packSlotBounds(start, end)
    }

    private fun restingEdge(
        slot: Long,
        frame: Long,
        end: Boolean,
    ): Int {
        val local = slot - frame
        return when {
            twoCardMode -> restingTwoCardEdge(local, frame == 1L, end)
            isCircular -> restingSymmetricEdge(local, end)
            frame == 0L -> restingFirstEdge(local, end)
            frame == (itemCount - 1).toLong() -> restingLastEdge(local, end)
            else -> restingSymmetricEdge(local, end)
        }
    }

    private fun restingTwoCardEdge(
        local: Long,
        last: Boolean,
        end: Boolean,
    ): Int =
        when {
            last && local == -1L -> margin + if (end) effectivePeek else 0
            local < 0L -> margin
            local == 0L -> margin + (if (last) effectivePeek + gap else 0) + if (end) fullWidth else 0
            !last && local == 1L -> margin + fullWidth + gap + if (end) effectivePeek else 0
            else -> occupiedEnd
        }

    private fun restingFirstEdge(
        local: Long,
        end: Boolean,
    ): Int =
        when {
            local < 0L -> margin
            local == 0L -> margin + if (end) fullWidth else 0
            local == 1L -> margin + fullWidth + gap + if (end) effectivePeek else 0
            local == HALF_DIVISOR.toLong() ->
                margin + fullWidth + gap + effectivePeek + gap + if (end) effectivePeek else 0
            else -> occupiedEnd
        }

    private fun restingLastEdge(
        local: Long,
        end: Boolean,
    ): Int =
        when {
            local < -HALF_DIVISOR.toLong() -> margin
            local == -HALF_DIVISOR.toLong() -> margin + if (end) effectivePeek else 0
            local == -1L -> margin + effectivePeek + gap + if (end) effectivePeek else 0
            local == 0L -> margin + HALF_DIVISOR * (effectivePeek + gap) + if (end) fullWidth else 0
            else -> occupiedEnd
        }

    private fun restingSymmetricEdge(
        local: Long,
        end: Boolean,
    ): Int =
        when {
            local < -1L -> margin
            local == -1L -> margin + if (end) effectivePeek else 0
            local == 0L -> margin + effectivePeek + gap + if (end) fullWidth else 0
            local == 1L -> margin + effectivePeek + gap + fullWidth + gap + if (end) effectivePeek else 0
            else -> occupiedEnd
        }
}

private class LinearCarouselEngine(
    private val width: Int,
    spacing: Int,
    preferred: Int,
    private val fullScreen: Boolean,
    circular: Boolean,
    private val itemCount: Int,
) : CarouselGeometryEngine {
    private val gap: Int =
        when {
            itemCount < HALF_DIVISOR || width <= 0 -> 0
            fullScreen -> spacing
            else -> minOf(spacing, (width - HALF_DIVISOR).coerceAtLeast(0))
        }

    override val fullWidth: Int =
        when {
            itemCount <= 0 || width <= 0 -> 0
            fullScreen -> width
            else -> preferred.coerceIn(1, width)
        }

    override val step: Int = if (fullWidth <= 0) 0 else fullWidth + gap

    override val largeCount: Int =
        when {
            fullWidth <= 0 -> 0
            fullScreen -> 1
            else -> minOf(itemCount, maxOf(1, (width + gap) / step))
        }

    private val minCircularItems: Int =
        if (step <= 0) {
            Int.MAX_VALUE
        } else if (fullScreen) {
            HALF_DIVISOR
        } else {
            ((width + step - 1) / step) + 1
        }

    override val isCircular: Boolean = circular && itemCount >= minCircularItems && step > 0
    override val periodLength: Long = if (isCircular) itemCount.toLong() * step.toLong() else 0L
    override val maxScroll: Long =
        when {
            step <= 0 || itemCount <= 1 -> 0L
            isCircular -> periodLength * CIRCULAR_EPOCH_CYCLES
            fullScreen -> (itemCount - 1).toLong() * step.toLong()
            else -> {
                val total = itemCount.toLong() * fullWidth.toLong() + (itemCount - 1).toLong() * gap.toLong()
                (total - width.toLong()).coerceAtLeast(0L)
            }
        }
    override val centerScrollOffset: Long =
        if (isCircular) periodLength * (CIRCULAR_EPOCH_CYCLES / HALF_DIVISOR.toLong()) else 0L

    override fun focalScroll(position: Int): Long =
        when {
            itemCount <= 1 || step <= 0 -> 0L
            isCircular -> {
                val index = Math.floorMod(position, itemCount).toLong()
                (centerScrollOffset + index * step.toLong()).coerceIn(0L, maxScroll)
            }
            else -> (position.coerceIn(0, itemCount - 1).toLong() * step.toLong()).coerceIn(0L, maxScroll)
        }

    override fun firstSlot(scroll: Long): Long {
        if (itemCount <= 0 || step <= 0) return 0L
        val bounded = scroll.coerceIn(0L, maxScroll)
        val base = bounded / step.toLong()
        val remainder = (bounded % step.toLong()).toInt()
        val candidate = if (remainder >= fullWidth) base + 1L else base
        return if (isCircular) candidate else candidate.coerceIn(0L, (itemCount - 1).toLong())
    }

    override fun endExclusiveSlot(scroll: Long): Long {
        if (itemCount <= 0 || width <= 0 || step <= 0) return 0L
        val bounded = scroll.coerceIn(0L, maxScroll)
        val raw = ((bounded + width.toLong() - 1L) / step.toLong()) + 1L
        return if (isCircular) raw else minOf(itemCount.toLong(), raw)
    }

    override fun slotBounds(
        slot: Long,
        scroll: Long,
    ): Long {
        if (fullWidth <= 0) return packSlotBounds(0, 0)
        val bounded = scroll.coerceIn(0L, maxScroll)
        val rawStart = slot * step.toLong() - bounded
        val rawEnd = rawStart + fullWidth.toLong()
        return when {
            rawEnd <= 0L -> packSlotBounds(0, 0)
            rawStart >= width.toLong() -> packSlotBounds(width, width)
            else -> packSlotBounds(rawStart.toInt(), rawEnd.toInt())
        }
    }
}

private fun resolveCenteredPeek(
    width: Int,
    gap: Int,
    preview: Int,
    itemCount: Int,
    twoCardMode: Boolean,
): Int =
    when {
        itemCount < HALF_DIVISOR || width <= 0 -> 0
        twoCardMode -> minOf(preview, minOf(width / HERO_PEEK_DIVISOR, (width - gap - 1).coerceAtLeast(0)))
        else -> {
            val avail = ((width - HALF_DIVISOR * gap - 1).coerceAtLeast(0)) / HALF_DIVISOR
            minOf(preview, minOf(width / CENTERED_PEEK_DIVISOR, avail))
        }
    }

private fun interpolateEdge(
    from: Int,
    to: Int,
    fraction: Long,
    step: Int,
): Int {
    val stepLong = step.toLong()
    val numerator = (stepLong - fraction) * from.toLong() + fraction * to.toLong() + stepLong / HALF_DIVISOR
    return (numerator / stepLong).toInt()
}

private fun resolveNearestCircularScroll(
    currentOffset: Long,
    periodLength: Long,
    targetInPeriod: Long,
    maxScroll: Long,
): Long {
    val normalizedTarget = Math.floorMod(targetInPeriod, periodLength)
    val currentCycle = Math.floorDiv(currentOffset, periodLength)
    val base = currentCycle * periodLength + normalizedTarget
    var best = base.coerceIn(0L, maxScroll)
    var bestDist = abs(best - currentOffset)
    val prev = base - periodLength
    if (prev in 0L..maxScroll && abs(prev - currentOffset) < bestDist) {
        best = prev
        bestDist = abs(prev - currentOffset)
    }
    val next = base + periodLength
    if (next in 0L..maxScroll && abs(next - currentOffset) < bestDist) {
        best = next
    }
    return best
}
