// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.core

import androidx.collection.MutableLongObjectMap
import androidx.collection.MutableLongSet
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.AnimationVector2D
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.VectorConverter
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import mobi.parchment.compose.lazy.ParchmentItemAnimationSpec
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentSnapshot
import mobi.parchment.widget.adapterview.StableIdLookup
import kotlin.math.abs
import kotlin.math.nextDown
import kotlin.math.roundToInt

internal class VisibleItemAnimationInput(
    @JvmField val key: Long,
    var offset: IntOffset,
    val size: IntSize,
    @JvmField val spec: ParchmentItemAnimationSpec?,
)

internal class AnimationFrameContext {
    @JvmField val entries = ArrayList<VisibleItemAnimationInput>()

    @JvmField var snapshot: StableIdLookup? = null

    @JvmField var animationsDisabled = false

    @JvmField var hasVisible = false
    private var trackAll = false
    private var previousPageStride = 0
    var jumpOrigins: MutableLongObjectMap<ParchmentItemInfo>? = null
        private set
    var scrollShift = IntOffset.Zero

    fun reset(
        provider: StableIdLookup?,
        disabled: Boolean,
        active: Boolean,
    ) {
        entries.clear()
        snapshot = provider
        animationsDisabled = disabled
        hasVisible = false
        trackAll = active
        jumpOrigins = null
    }

    // A jump requested after an edit uses the new indices. Compare the same slot across
    // frames so a concurrent key swap can still animate independently of the jump.
    fun prepareJump(
        previous: List<ParchmentItemInfo>,
        provider: ParchmentSnapshot,
    ) {
        if (!trackAll || animationsDisabled) return
        val origins = MutableLongObjectMap<ParchmentItemInfo>(previous.size)
        for (i in previous.indices) {
            val item = previous[i]
            if (item.index < provider.itemCount) origins[provider.idAt(item.index)] = item
        }
        jumpOrigins = origins
    }

    private fun jumpShift(origins: MutableLongObjectMap<ParchmentItemInfo>): IntOffset {
        for (i in entries.indices) {
            val current = entries[i]
            val old = origins[current.key] ?: continue
            return current.offset - old.offset
        }
        return IntOffset.Zero
    }

    fun record(
        key: Long,
        offset: IntOffset,
        size: IntSize,
        spec: ParchmentItemAnimationSpec?,
    ) {
        hasVisible = true
        if (!animationsDisabled && (trackAll || spec?.isEnabled == true)) {
            entries.add(VisibleItemAnimationInput(key, offset, size, spec))
        }
    }

    fun prepare(
        animator: ParchmentItemAnimator,
        shift: IntOffset,
        pageStride: Int = 0,
    ) {
        scrollShift = jumpOrigins?.let(::jumpShift) ?: shift
        val resized = previousPageStride > 0 && pageStride > 0 && previousPageStride != pageStride
        val scale = if (resized) pageStride.toDouble() / previousPageStride else 1.0
        previousPageStride = pageStride
        animator.prepareFrame(entries, this, scale)
        jumpOrigins = null
    }
}

internal class ItemAnimationPlacement(
    val offset: IntOffset,
    @JvmField val alpha: Float,
    @JvmField val layer: GraphicsLayer?,
)

private class ActiveItemSlot(
    @JvmField val placement: Animatable<IntOffset, AnimationVector2D> =
        Animatable(IntOffset.Zero, IntOffset.VectorConverter),
    @JvmField val alpha: Animatable<Float, AnimationVector1D> = Animatable(1f),
    @JvmField var placementJob: Job? = null,
    @JvmField var fadeInJob: Job? = null,
    @JvmField var layer: GraphicsLayer? = null,
) {
    var pendingPlacementDelta: IntOffset? = null

    @JvmField var pendingAlpha: Float? = null
}

private class DisappearingItemSlot(
    @JvmField val key: Long,
    var offset: IntOffset,
    @JvmField val layer: GraphicsLayer,
    @JvmField var job: Job? = null,
    @JvmField var released: Boolean = false,
)

/**
 * Coordinates item fade-in, scroll-delta-compensated placement, and GraphicsLayer fade-out
 * animations for keyed tiles inside native Parchment lazy layouts.
 */
internal class ParchmentItemAnimator(
    private val scope: CoroutineScope,
    private val graphicsContext: GraphicsContext?,
) {
    @JvmField val frame = AnimationFrameContext()
    private val activeSlots = MutableLongObjectMap<ActiveItemSlot>()
    private var previousItems = MutableLongObjectMap<VisibleItemAnimationInput>()
    private var scratchPreviousItems = MutableLongObjectMap<VisibleItemAnimationInput>()
    private val visibleKeys = MutableLongSet()
    private val disappearing = ArrayList<DisappearingItemSlot>()
    private var previousInSnapshot: StableIdLookup? = null
    private var hadPreviousFrame: Boolean = false

    var frameRevision: Int by mutableIntStateOf(0)
        private set

    val hasActiveAnimations: Boolean
        get() = activeSlots.isNotEmpty() || disappearing.isNotEmpty()

    var lastRemovedStartOffset: IntOffset? = null
        private set

    fun prepareFrame(
        entries: List<VisibleItemAnimationInput>,
        frame: AnimationFrameContext,
        pageScale: Double = 1.0,
    ) {
        if (frame.animationsDisabled) {
            if (hasActiveAnimations || previousItems.isNotEmpty()) {
                Snapshot.withoutReadObservation { releaseAll() }
            }
            previousInSnapshot = null
            hadPreviousFrame = false
            return
        }

        var hasAnyTrackedSpec = false
        for (index in entries.indices) {
            if (entries[index].spec?.isEnabled == true) {
                hasAnyTrackedSpec = true
                break
            }
        }
        if (!hasActiveAnimations && previousItems.isEmpty() && !hasAnyTrackedSpec) {
            previousInSnapshot = frame.snapshot
            hadPreviousFrame = hadPreviousFrame || frame.hasVisible || entries.isNotEmpty()
            return
        }

        Snapshot.withoutReadObservation {
            if (pageScale != 1.0) rebasePages(frame, pageScale, previousItems, activeSlots)
            prepareAnimatedFrame(entries, frame)
        }
    }

    fun placementFor(
        key: Long,
        targetOffset: IntOffset,
    ): ItemAnimationPlacement {
        val slot = activeSlots[key]
        val delta = slot?.pendingPlacementDelta ?: slot?.placement?.value ?: IntOffset.Zero
        val alpha = slot?.pendingAlpha ?: slot?.alpha?.value ?: 1f
        return ItemAnimationPlacement(targetOffset + delta, alpha, slot?.layer)
    }

    fun drawDisappearing(drawScope: ContentDrawScope) {
        check(frameRevision >= 0)
        if (disappearing.isEmpty()) return
        for (index in disappearing.indices) {
            val slot = disappearing[index]
            if (!slot.released) {
                drawScope.translate(slot.offset.x.toFloat(), slot.offset.y.toFloat()) {
                    drawLayer(slot.layer)
                }
            }
        }
    }

    fun releaseAll() {
        frame.reset(null, disabled = true, active = false)
        activeSlots.forEachValue { slot ->
            slot.placementJob?.cancel()
            slot.fadeInJob?.cancel()
            slot.layer?.let { graphicsContext?.releaseGraphicsLayer(it) }
        }
        activeSlots.clear()
        previousItems.clear()
        scratchPreviousItems.clear()
        previousInSnapshot = null
        hadPreviousFrame = false
        while (disappearing.isNotEmpty()) {
            val slot = disappearing.removeAt(disappearing.lastIndex)
            slot.job?.cancel()
            releaseDisappearing(slot)
        }
    }

    private fun prepareAnimatedFrame(
        entries: List<VisibleItemAnimationInput>,
        frame: AnimationFrameContext,
    ) {
        if (disappearing.isNotEmpty()) {
            for (index in disappearing.indices) {
                disappearing[index].offset += frame.scrollShift
            }
        }

        visibleKeys.clear()
        scratchPreviousItems.clear()
        val hadPrevious = hadPreviousFrame || previousItems.isNotEmpty()
        for (index in entries.indices) {
            val entry = entries[index]
            visibleKeys += entry.key
            updateVisibleEntry(entry, frame.scrollShift, hadPrevious)
            if (entry.spec?.isEnabled == true) {
                scratchPreviousItems[entry.key] = entry
            }
        }
        processRemovedEntries(frame)
        visibleKeys.clear()

        previousItems.clear()
        val nextPrevious = scratchPreviousItems
        scratchPreviousItems = previousItems
        previousItems = nextPrevious
        previousInSnapshot = frame.snapshot
        hadPreviousFrame = hadPreviousFrame || frame.hasVisible || entries.isNotEmpty()
    }

    private fun updateVisibleEntry(
        entry: VisibleItemAnimationInput,
        scrollShift: IntOffset,
        hadPrevious: Boolean,
    ) {
        if (disappearing.isNotEmpty()) {
            for (index in disappearing.lastIndex downTo 0) {
                if (disappearing[index].key == entry.key) {
                    val item = disappearing.removeAt(index)
                    item.job?.cancel()
                    releaseDisappearing(item)
                }
            }
        }

        val spec = entry.spec?.takeIf { it.isEnabled }
        if (spec == null) {
            activeSlots.remove(entry.key)?.let { old ->
                old.placementJob?.cancel()
                old.fadeInJob?.cancel()
                old.layer?.let { graphicsContext?.releaseGraphicsLayer(it) }
            }
            return
        }

        val slot = activeSlots.getOrPut(entry.key) { ActiveItemSlot() }
        if (spec.fadeOutSpec == null) {
            slot.layer?.let { graphicsContext?.releaseGraphicsLayer(it) }
            slot.layer = null
        } else if (slot.layer == null) {
            slot.layer = graphicsContext?.createGraphicsLayer()
        }
        animateEntryTransition(entry, spec, slot, scrollShift, hadPrevious)
    }

    private fun animateEntryTransition(
        entry: VisibleItemAnimationInput,
        spec: ParchmentItemAnimationSpec,
        slot: ActiveItemSlot,
        scrollShift: IntOffset,
        hadPrevious: Boolean,
    ) {
        val previous = previousItems[entry.key]
        if (previous != null) {
            val displacement = previous.offset + scrollShift - entry.offset
            val placementSpec = spec.placementSpec
            if (displacement != IntOffset.Zero && placementSpec != null) {
                val currentDelta =
                    slot.pendingPlacementDelta ?: Snapshot.withoutReadObservation { slot.placement.value }
                val startDelta = currentDelta + displacement
                slot.pendingPlacementDelta = startDelta
                slot.placementJob?.cancel()
                slot.placementJob =
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        slot.placement.snapTo(startDelta)
                        if (slot.pendingPlacementDelta == startDelta) {
                            slot.pendingPlacementDelta = null
                        }
                        slot.placement.animateTo(IntOffset.Zero, placementSpec) {
                            frameRevision = Snapshot.withoutReadObservation { frameRevision } + 1
                        }
                    }
            }
        } else if (
            hadPrevious && spec.fadeInSpec != null && (previousInSnapshot?.positionForStableId(entry.key) ?: -1) < 0
        ) {
            val fadeInSpec = spec.fadeInSpec
            slot.pendingAlpha = 0f
            slot.fadeInJob?.cancel()
            slot.fadeInJob =
                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    slot.alpha.snapTo(0f)
                    slot.pendingAlpha = null
                    slot.alpha.animateTo(1f, fadeInSpec) {
                        frameRevision = Snapshot.withoutReadObservation { frameRevision } + 1
                    }
                }
        }
    }

    private fun processRemovedEntries(frame: AnimationFrameContext) {
        previousItems.forEach { key, previous ->
            val slot = if (key !in visibleKeys) activeSlots.remove(key) else null
            if (slot == null) return@forEach
            slot.placementJob?.cancel()
            slot.fadeInJob?.cancel()
            val fadeOutSpec = previous.spec?.fadeOutSpec
            val layer = slot.layer
            if (fadeOutSpec != null && checkNotNull(frame.snapshot).positionForStableId(key) < 0) {
                val activeDelta = slot.pendingPlacementDelta ?: Snapshot.withoutReadObservation { slot.placement.value }
                val initialAlpha = slot.pendingAlpha ?: Snapshot.withoutReadObservation { slot.alpha.value }
                val startOffset = previous.offset + activeDelta + frame.scrollShift
                lastRemovedStartOffset = startOffset
                if (layer != null) {
                    launchFadeOut(DisappearingItemSlot(key, startOffset, layer), initialAlpha, fadeOutSpec)
                }
            } else if (layer != null) {
                graphicsContext?.releaseGraphicsLayer(layer)
            }
        }
    }

    private fun launchFadeOut(
        item: DisappearingItemSlot,
        initialAlpha: Float,
        fadeOutSpec: FiniteAnimationSpec<Float>,
    ) {
        item.layer.alpha = initialAlpha
        disappearing += item
        item.job =
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    val fadeOut = Animatable(initialAlpha)
                    fadeOut.animateTo(0f, fadeOutSpec) {
                        item.layer.alpha = value
                        frameRevision = Snapshot.withoutReadObservation { frameRevision } + 1
                    }
                } finally {
                    releaseDisappearing(item)
                }
            }
    }

    private fun releaseDisappearing(item: DisappearingItemSlot) {
        if (!item.released) {
            item.released = true
            graphicsContext?.releaseGraphicsLayer(item.layer)
        }
        val removed = disappearing.remove(item)
        if (removed || item.released) {
            frameRevision = Snapshot.withoutReadObservation { frameRevision } + 1
        }
    }
}

// A partially visible page can fall outside a smaller viewport. Keep the nearest
// retained page at its new edge and express its neighbors in the new stride.
private fun rebasePages(
    frame: AnimationFrameContext,
    scale: Double,
    previous: MutableLongObjectMap<VisibleItemAnimationInput>,
    active: MutableLongObjectMap<ActiveItemSlot>,
) {
    fun origin(key: Long) = frame.jumpOrigins?.get(key)?.offset ?: previous[key]?.offset
    val anchor =
        frame.entries.minByOrNull {
            val old = origin(it.key) ?: return@minByOrNull Long.MAX_VALUE
            abs(old.x.toLong()) + abs(old.y.toLong())
        } ?: return
    val before = origin(anchor.key) ?: return
    // Compose interpolates positions as floats. Leave room for the final rounding at the Int boundary.
    val limit =
        Int.MAX_VALUE
            .toFloat()
            .nextDown()
            .toInt()

    fun project(
        position: Int,
        old: Int,
        next: Int,
        delta: Int,
        target: Int,
    ): Int {
        val projected = next + (position.toDouble() - old + delta) * scale
        // Both the start coordinate and the displacement from the target must fit.
        val low = maxOf(target, 0) - limit
        val high = minOf(target, 0) + limit
        return projected.roundToInt().coerceIn(low, high)
    }

    for (i in frame.entries.indices) {
        val entry = frame.entries[i]
        val page = previous[entry.key] ?: continue
        val slot = active[page.key]
        val delta = slot?.pendingPlacementDelta ?: slot?.placement?.value ?: IntOffset.Zero
        val projected =
            IntOffset(
                project(page.offset.x, before.x, anchor.offset.x, delta.x, entry.offset.x),
                project(page.offset.y, before.y, anchor.offset.y, delta.y, entry.offset.y),
            )
        // The animator adds the shift and active delta back when it retargets the placement.
        page.offset = projected - frame.scrollShift - delta
    }
}
