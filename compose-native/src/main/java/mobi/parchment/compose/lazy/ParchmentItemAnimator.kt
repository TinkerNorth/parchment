// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.AnimationVector2D
import androidx.compose.animation.core.VectorConverter
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal class VisibleItemAnimationInput(
    val key: Long,
    val offset: IntOffset,
    val size: IntSize,
    val spec: ParchmentItemAnimationSpec?,
)

internal class AnimationFrameContext(
    val scrollOffset: Long,
    val scrollShift: IntOffset,
    val animationsDisabled: Boolean,
    val isStillInSnapshot: (Long) -> Boolean,
)

internal class ItemAnimationPlacement(
    val offset: IntOffset,
    val alpha: Float,
    val layer: GraphicsLayer?,
)

private class PreviousItemSnapshot(
    val offset: IntOffset,
    val spec: ParchmentItemAnimationSpec?,
)

private class ActiveItemSlot(
    val placement: Animatable<IntOffset, AnimationVector2D> = Animatable(IntOffset.Zero, IntOffset.VectorConverter),
    val alpha: Animatable<Float, AnimationVector1D> = Animatable(1f),
    var placementJob: Job? = null,
    var fadeInJob: Job? = null,
    var layer: GraphicsLayer? = null,
)

private class DisappearingItemSlot(
    val key: Long,
    var offset: IntOffset,
    val layer: GraphicsLayer,
    var job: Job? = null,
    var released: Boolean = false,
)

/**
 * Coordinates item fade-in, scroll-delta-compensated placement, and GraphicsLayer fade-out
 * animations for keyed tiles inside native Parchment lazy layouts.
 */
internal class ParchmentItemAnimator(
    private val scope: CoroutineScope,
    private val graphicsContext: GraphicsContext?,
) {
    private val activeSlots = HashMap<Long, ActiveItemSlot>()
    private val previousItems = HashMap<Long, PreviousItemSnapshot>()
    private val disappearing = ArrayList<DisappearingItemSlot>()
    private var lastScrollOffset: Long? = null

    var frameRevision: Int by mutableIntStateOf(0)
        private set

    fun prepareFrame(
        entries: List<VisibleItemAnimationInput>,
        frame: AnimationFrameContext,
    ) {
        val prevScroll = lastScrollOffset
        val scrollDelta = if (prevScroll != null) frame.scrollOffset - prevScroll else 0L
        lastScrollOffset = frame.scrollOffset

        if (frame.animationsDisabled) {
            releaseAll()
            previousItems.clear()
            for (entry in entries) {
                previousItems[entry.key] = PreviousItemSnapshot(entry.offset, entry.spec)
            }
            return
        }

        for (slot in disappearing) {
            slot.offset += frame.scrollShift
        }

        val visibleKeys = HashSet<Long>(entries.size)
        val hadPrevious = previousItems.isNotEmpty()
        for (entry in entries) {
            visibleKeys.add(entry.key)
            updateVisibleEntry(entry, frame.scrollShift, hadPrevious, scrollDelta)
        }
        processRemovedEntries(visibleKeys, frame)
        previousItems.clear()
        for (entry in entries) {
            previousItems[entry.key] = PreviousItemSnapshot(entry.offset, entry.spec)
        }
    }

    fun placementFor(
        key: Long,
        targetOffset: IntOffset,
    ): ItemAnimationPlacement {
        val slot = activeSlots[key]
        val delta = slot?.placement?.value ?: IntOffset.Zero
        val alpha = slot?.alpha?.value ?: 1f
        return ItemAnimationPlacement(targetOffset + delta, alpha, slot?.layer)
    }

    fun drawDisappearing(drawScope: ContentDrawScope) {
        if (disappearing.isEmpty()) return
        for (slot in disappearing) {
            if (!slot.released) {
                drawScope.translate(slot.offset.x.toFloat(), slot.offset.y.toFloat()) {
                    drawLayer(slot.layer)
                }
            }
        }
    }

    fun releaseAll() {
        for (slot in activeSlots.values) {
            slot.placementJob?.cancel()
            slot.fadeInJob?.cancel()
            slot.layer?.let { graphicsContext?.releaseGraphicsLayer(it) }
        }
        activeSlots.clear()
        val copy = disappearing.toList()
        disappearing.clear()
        for (slot in copy) {
            slot.job?.cancel()
            releaseDisappearing(slot)
        }
    }

    private fun updateVisibleEntry(
        entry: VisibleItemAnimationInput,
        scrollShift: IntOffset,
        hadPrevious: Boolean,
        scrollDelta: Long,
    ) {
        val iterator = disappearing.iterator()
        while (iterator.hasNext()) {
            val item = iterator.next()
            if (item.key == entry.key) {
                iterator.remove()
                item.job?.cancel()
                releaseDisappearing(item)
            }
        }

        val spec = entry.spec
        if (spec == null) {
            activeSlots.remove(entry.key)?.let { old ->
                old.placementJob?.cancel()
                old.fadeInJob?.cancel()
                old.layer?.let { graphicsContext?.releaseGraphicsLayer(it) }
            }
            return
        }

        val slot = activeSlots.getOrPut(entry.key) { ActiveItemSlot() }
        if (spec.fadeOutSpec != null && slot.layer == null) {
            slot.layer = graphicsContext?.createGraphicsLayer()
        }
        val previous = previousItems[entry.key]
        if (previous != null) {
            val displacement = previous.offset + scrollShift - entry.offset
            val placementSpec = spec.placementSpec
            if (displacement != IntOffset.Zero && placementSpec != null) {
                val startDelta = slot.placement.value + displacement
                slot.placementJob?.cancel()
                slot.placementJob =
                    scope.launch {
                        slot.placement.snapTo(startDelta)
                        slot.placement.animateTo(IntOffset.Zero, placementSpec) { frameRevision++ }
                    }
            }
        } else if (hadPrevious && scrollDelta == 0L && spec.fadeInSpec != null) {
            val fadeInSpec = spec.fadeInSpec
            slot.fadeInJob?.cancel()
            slot.fadeInJob =
                scope.launch {
                    slot.alpha.snapTo(0f)
                    slot.alpha.animateTo(1f, fadeInSpec) { frameRevision++ }
                }
        }
    }

    private fun processRemovedEntries(
        visibleKeys: Set<Long>,
        frame: AnimationFrameContext,
    ) {
        for ((key, previous) in previousItems) {
            val slot = if (key !in visibleKeys) activeSlots.remove(key) else null
            if (slot == null) continue
            slot.placementJob?.cancel()
            slot.fadeInJob?.cancel()
            val fadeOutSpec = previous.spec?.fadeOutSpec
            val layer = slot.layer
            val removed = !frame.isStillInSnapshot(key)
            if (removed && fadeOutSpec != null && layer != null) {
                val item = DisappearingItemSlot(key, previous.offset + frame.scrollShift, layer)
                disappearing.add(item)
                val initialAlpha = slot.alpha.value
                item.job =
                    scope.launch {
                        try {
                            val fadeOut = Animatable(initialAlpha)
                            fadeOut.animateTo(0f, fadeOutSpec) {
                                item.layer.alpha = value
                                frameRevision++
                            }
                        } finally {
                            releaseDisappearing(item)
                        }
                    }
            } else if (layer != null) {
                graphicsContext?.releaseGraphicsLayer(layer)
            }
        }
    }

    private fun releaseDisappearing(item: DisappearingItemSlot) {
        if (!item.released) {
            item.released = true
            graphicsContext?.releaseGraphicsLayer(item.layer)
        }
        disappearing.remove(item)
        frameRevision++
    }
}
