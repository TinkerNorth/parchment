// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.layout

import androidx.collection.MutableLongObjectMap
import androidx.collection.MutableLongSet
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.lazy.layout.LazyLayoutPinnableItem
import androidx.compose.foundation.lazy.layout.LazyLayoutPinnedItemList
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.KeyInputModifierNode
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ParentDataModifierNode
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import mobi.parchment.compose.lazy.LocalParchmentCarouselItemInfo
import mobi.parchment.compose.lazy.ParchmentCarouselItemInfo
import mobi.parchment.compose.lazy.ParchmentCarouselOptions
import mobi.parchment.compose.lazy.ParchmentItemAnimationSpec
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentSnapshot
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentZIndexProvider
import mobi.parchment.compose.lazy.PatternItemProvider
import mobi.parchment.compose.lazy.SnapshotItemProvider
import mobi.parchment.compose.lazy.chainZIndexParentData
import mobi.parchment.compose.lazy.computeCarouselContentShiftPx
import mobi.parchment.compose.lazy.extractItemAnimationSpec
import mobi.parchment.compose.lazy.extractZIndexProvider
import mobi.parchment.compose.lazy.internal.core.setJumpOffset
import mobi.parchment.compose.lazy.internal.focus.parchmentItemFocusAndSemantics
import mobi.parchment.engine.CarouselEngine
import kotlin.math.abs
import kotlin.math.roundToLong

private const val HASH_MULTIPLIER = 31
private const val INFO_STORE_PRUNE_THRESHOLD = 64

internal object CarouselFocusBringIntoViewSpec : BringIntoViewSpec {
    override fun calculateScrollDistance(
        offset: Float,
        size: Float,
        containerSize: Float,
    ): Float = 0f
}

internal class CarouselItemInfoStore {
    private val states = MutableLongObjectMap<MutableState<ParchmentCarouselItemInfo>>()

    @JvmField var focusController: CarouselLayoutController? = null

    fun stateFor(key: Long): State<ParchmentCarouselItemInfo> {
        val existing = states[key]
        if (existing != null) return existing
        val created = mutableStateOf(ParchmentCarouselItemInfo.Default)
        states[key] = created
        return created
    }

    fun update(
        key: Long,
        exposedExtentPx: Int,
        fullExtentPx: Int,
    ) {
        Snapshot.withoutReadObservation {
            val existing = states[key]
            if (existing == null) {
                states[key] = mutableStateOf(ParchmentCarouselItemInfo.fromExtents(exposedExtentPx, fullExtentPx))
            } else {
                val current = existing.value
                if (current.exposedExtentPx != exposedExtentPx || current.fullExtentPx != fullExtentPx) {
                    existing.value = ParchmentCarouselItemInfo.fromExtents(exposedExtentPx, fullExtentPx)
                }
            }
        }
    }

    fun pruneOutside(activeKeys: MutableLongSet) {
        if (states.size <= INFO_STORE_PRUNE_THRESHOLD) return
        states.removeIf { key, _ -> key !in activeKeys }
    }

    fun clear() {
        states.clear()
        focusController = null
    }
}

internal class MaskedCarouselItemProvider(
    private val delegate: PatternItemProvider,
    private val maskShape: Shape,
    private val options: ParchmentCarouselOptions = ParchmentCarouselOptions.Default,
    private val infoStore: CarouselItemInfoStore = CarouselItemInfoStore(),
    private val pinnedItems: LazyLayoutPinnedItemList? = null,
) : SnapshotItemProvider by delegate {
    private val itemAnimationSpecs = HashMap<Int, ParchmentItemAnimationSpec?>()

    fun animationSpecAt(index: Int): ParchmentItemAnimationSpec? = itemAnimationSpecs[index]

    @Composable
    override fun Item(
        index: Int,
        key: Any,
    ) {
        val pinned = pinnedItems
        if (pinned != null) {
            LazyLayoutPinnableItem(key, index, pinned) {
                MaskedCardHost(index, key)
            }
        } else {
            MaskedCardHost(index, key)
        }
    }

    @Composable
    private fun MaskedCardHost(
        index: Int,
        key: Any,
    ) {
        val longKey = key as? Long ?: delegate.idAt(index)
        val infoState = infoStore.stateFor(longKey)
        val zIndexForwarder = remember(longKey) { CarouselZIndexForwarder() }
        Layout(
            content = {
                CompositionLocalProvider(LocalParchmentCarouselItemInfo provides infoState) {
                    delegate.Item(index, key)
                }
            },
            modifier =
                Modifier
                    .then(CarouselZIndexForwarderElement(zIndexForwarder, index, infoStore))
                    .parchmentItemFocusAndSemantics(key, index)
                    .clip(maskShape)
                    .focusGroup(),
        ) { measurables, bounds ->
            measureMaskedCard(index, measurables, bounds, zIndexForwarder)
        }
    }

    private fun MeasureScope.measureMaskedCard(
        index: Int,
        measurables: List<Measurable>,
        bounds: Constraints,
        zIndexForwarder: CarouselZIndexForwarder,
    ): MeasureResult {
        val vertical = options.orientation == Orientation.Vertical
        val shown = if (vertical) bounds.minHeight else bounds.minWidth
        val full = if (vertical) bounds.maxHeight else bounds.maxWidth
        val childConstraints =
            if (vertical) {
                Constraints.fixed(bounds.maxWidth, full)
            } else {
                Constraints.fixed(full, bounds.maxHeight)
            }
        recordChildParentData(index, measurables, zIndexForwarder)
        val shift = computeCarouselContentShiftPx(full, shown, options.itemMaskParallaxFactor)
        return when (measurables.size) {
            0 -> {
                val width = if (vertical) bounds.maxWidth else shown
                val height = if (vertical) shown else bounds.maxHeight
                layout(width, height) {}
            }
            1 -> placeSingleCard(measurables[0].measure(childConstraints), shown, shift)
            else -> placeMultiCard(measurables, childConstraints, shown, shift)
        }
    }

    private fun MeasureScope.placeSingleCard(
        artwork: Placeable,
        shown: Int,
        shift: Int,
    ): MeasureResult {
        val vertical = options.orientation == Orientation.Vertical
        val width = if (vertical) artwork.width else shown
        val height = if (vertical) shown else artwork.height
        return layout(width, height) {
            if (vertical) artwork.place(0, shift) else artwork.placeRelative(shift, 0)
        }
    }

    private fun MeasureScope.placeMultiCard(
        measurables: List<Measurable>,
        childConstraints: Constraints,
        shown: Int,
        shift: Int,
    ): MeasureResult {
        val vertical = options.orientation == Orientation.Vertical
        val placeables = ArrayList<Placeable>(measurables.size)
        var maxCross = 0
        for (i in measurables.indices) {
            val child = measurables[i].measure(childConstraints)
            placeables.add(child)
            val cross = if (vertical) child.width else child.height
            if (cross > maxCross) maxCross = cross
        }
        val width = if (vertical) maxCross else shown
        val height = if (vertical) shown else maxCross
        return layout(width, height) {
            for (child in placeables) {
                if (vertical) child.place(0, shift) else child.placeRelative(shift, 0)
            }
        }
    }

    private fun recordChildParentData(
        index: Int,
        measurables: List<Measurable>,
        zIndexForwarder: CarouselZIndexForwarder,
    ) {
        var foundSpec: ParchmentItemAnimationSpec? = null
        var foundZProvider: ParchmentZIndexProvider? = null
        for (i in measurables.indices) {
            val data = measurables[i].parentData
            if (foundSpec == null) {
                foundSpec = extractItemAnimationSpec(data)
            }
            if (foundZProvider == null) {
                foundZProvider = extractZIndexProvider(data)
            }
        }
        zIndexForwarder.delegate = foundZProvider
        if (foundSpec != null || itemAnimationSpecs.containsKey(index)) {
            itemAnimationSpecs[index] = foundSpec
        }
    }
}

internal class CarouselZIndexForwarder : ParchmentZIndexProvider {
    @JvmField var delegate: ParchmentZIndexProvider? = null

    override fun resolveZIndex(): Float = delegate?.resolveZIndex() ?: 0f
}

private class CarouselZIndexForwarderElement(
    private val forwarder: CarouselZIndexForwarder,
    private val index: Int,
    private val infoStore: CarouselItemInfoStore,
) : ModifierNodeElement<CarouselZIndexForwarderNode>() {
    override fun create(): CarouselZIndexForwarderNode = CarouselZIndexForwarderNode(forwarder, index, infoStore)

    override fun update(node: CarouselZIndexForwarderNode) {
        node.forwarder = forwarder
        node.index = index
        node.infoStore = infoStore
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "carouselZIndexForwarder"
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        return other is CarouselZIndexForwarderElement &&
            forwarder == other.forwarder &&
            index == other.index &&
            infoStore === other.infoStore
    }

    override fun hashCode(): Int {
        var result = forwarder.hashCode()
        result = HASH_MULTIPLIER * result + index
        return HASH_MULTIPLIER * result + infoStore.hashCode()
    }
}

private class CarouselZIndexForwarderNode(
    @JvmField var forwarder: CarouselZIndexForwarder,
    @JvmField var index: Int,
    @JvmField var infoStore: CarouselItemInfoStore,
) : Modifier.Node(),
    ParentDataModifierNode,
    KeyInputModifierNode,
    FocusEventModifierNode {
    private var wasFocused: Boolean = false

    override fun Density.modifyParentData(parentData: Any?): Any =
        chainZIndexParentData(
            parentData = parentData,
            provider = forwarder,
        )

    override fun onPreKeyEvent(event: KeyEvent): Boolean = false

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.type == KeyEventType.KeyDown) {
            val axis =
                when (event.key) {
                    Key.DirectionLeft, Key.DirectionRight -> Orientation.Horizontal
                    Key.DirectionUp, Key.DirectionDown -> Orientation.Vertical
                    else -> return false
                }
            infoStore.focusController?.finishFocusAlignment(index, axis)
        }
        return false
    }

    override fun onFocusEvent(focusState: FocusState) {
        val focused = focusState.isFocused || focusState.hasFocus
        if (focused && !wasFocused) {
            infoStore.focusController?.onCardFocused(index)
        }
        wasFocused = focused
    }

    override fun onDetach() {
        wasFocused = false
    }
}

@Stable
internal class CarouselFocalSnapFlingBehavior(
    private val state: ParchmentState,
    private val controller: CarouselLayoutController,
    private val densityDpi: Float,
) : FlingBehavior {
    override suspend fun ScrollScope.performFling(initialVelocity: Float): Float =
        when {
            !initialVelocity.isFinite() -> 0f
            state.layoutInfo.visibleItemsInfo.isEmpty() -> initialVelocity
            else -> {
                val flight = SnapFlight(state, this, densityDpi, controller.isCircular, initialVelocity)
                val delta = controller.nearestFocalDelta(flight.remainingDelta, initialVelocity)
                flight.settleToTarget(delta)
            }
        }
}

internal fun resolveTapToFocusIndex(
    info: ParchmentLayoutInfo,
    tapPosition: Offset,
    fullExtentPx: Int,
): Int {
    if (fullExtentPx <= 0) return -1
    val vertical = info.orientation == Orientation.Vertical
    val x = tapPosition.x
    val y = tapPosition.y
    var hitIndex = -1
    for (item in info.visibleItemsInfo) {
        val left = item.offset.x.toFloat()
        val top = item.offset.y.toFloat()
        val insideX = x >= left && x <= left + item.size.width.toFloat()
        val insideY = y >= top && y <= top + item.size.height.toFloat()
        if (insideX && insideY) {
            val itemStart = if (vertical) item.offset.y else item.offset.x
            val itemExtent = if (vertical) item.size.height else item.size.width
            val viewportExtent = if (vertical) info.viewportSize.height else info.viewportSize.width
            val exposed =
                if (viewportExtent > 0) {
                    (minOf(itemStart + itemExtent, viewportExtent) - maxOf(itemStart, 0)).coerceAtLeast(0)
                } else {
                    itemExtent
                }
            hitIndex = if (exposed < fullExtentPx) item.index else -1
            break
        }
    }
    return hitIndex
}

internal fun resolveOffscreenFocusX(
    isLeading: Boolean,
    itemWidth: Int,
    viewportWidth: Int,
    isRtl: Boolean,
    reverseLayout: Boolean = false,
): Int {
    val logicalStart = if (isLeading) -itemWidth else viewportWidth
    val mirror = isRtl xor reverseLayout
    return if (mirror) viewportWidth - logicalStart - itemWidth else logicalStart
}

internal fun restoreCarouselScrollOffset(
    state: ParchmentState,
    provider: ParchmentSnapshot,
    geometry: CarouselEngine,
    reusable: Boolean,
) {
    val pending = state.pendingTarget
    when {
        pending != null && provider.itemCount > 0 -> {
            state.pendingTarget = null
            val bounded = pending.index.coerceIn(0, provider.itemCount - 1)
            state.scrollEngine.setJumpOffset(geometry.focalScroll(bounded) + pending.scrollOffset.toLong())
        }
        reusable -> Unit
        provider.itemCount == 0 -> {
            state.scrollEngine.setOffsetSilently(0L)
            state.anchor = null
        }
        state.pendingJumpIndex >= 0 -> {
            val bounded = state.pendingJumpIndex.coerceAtMost(provider.itemCount - 1)
            state.scrollEngine.setJumpOffset(geometry.focalScroll(bounded) + state.pendingJumpScrollOffset)
        }
        else -> restoreCarouselAnchor(state, provider, geometry)
    }
}

private fun restoreCarouselAnchor(
    state: ParchmentState,
    provider: ParchmentSnapshot,
    geometry: CarouselEngine,
) {
    val saved = state.anchor ?: return
    val resolved = saved.positionIn(provider) ?: return
    val edge = geometry.reflowEdge(saved.edgeFromPadding, state.carouselAnchorStep)
    state.scrollEngine.setOffsetSilently(geometry.focalScroll(resolved) - edge)
}

private fun CarouselEngine.reflowEdge(
    edge: Int,
    previousStep: Int,
): Long {
    val step = step()
    if (step == previousStep || step <= 0) return edge.toLong()
    val scaled =
        if (previousStep > 0) (edge.toDouble() * step / previousStep).roundToLong() else edge.toLong()
    return if (preset() == CarouselEngine.Preset.FULL_SCREEN) {
        // Rounding must not hand focus to a neighbor or put a narrow viewport entirely in a gap.
        val limit = minOf((step - 1) / 2, fullWidth() - 1).toLong()
        scaled.coerceIn(-limit, limit)
    } else {
        scaled
    }
}

internal fun resolveCarouselAnchorItem(
    infos: List<ParchmentItemInfo>,
    vertical: Boolean,
    viewportExtent: Int,
): ParchmentItemInfo? {
    if (infos.isEmpty()) return null
    var best = infos[0]
    var bestExtent = -1
    for (i in infos.indices) {
        val candidate = infos[i]
        val start = if (vertical) candidate.offset.y else candidate.offset.x
        val rawExtent = if (vertical) candidate.size.height else candidate.size.width
        val extent =
            if (viewportExtent > 0) {
                (minOf(start + rawExtent, viewportExtent) - maxOf(start, 0)).coerceAtLeast(0)
            } else {
                rawExtent
            }
        if (extent > bestExtent) {
            best = candidate
            bestExtent = extent
        }
    }
    return best
}

internal fun nearestCarouselFocalDelta(
    engine: CarouselEngine,
    currentScrollOffset: Long,
    projectedDelta: Double,
    velocity: Float,
): Double {
    val step = engine.step().toLong()
    val maxScroll = engine.maxScroll()
    val itemCount = engine.itemCount()
    if (step <= 0L || maxScroll <= 0L || itemCount <= 0) return 0.0
    val projectedScroll = (currentScrollOffset.toDouble() + projectedDelta).coerceIn(0.0, maxScroll.toDouble())
    val lowerScroll: Long
    val upperScroll: Long
    if (engine.isCircular()) {
        val maxSlot = maxScroll / step
        val lowerSlot = (projectedScroll.toLong() / step).coerceIn(0L, maxSlot)
        val upperSlot = minOf(maxSlot, lowerSlot + 1L)
        lowerScroll = lowerSlot * step
        upperScroll = upperSlot * step
    } else {
        val maxFocalIndex = ((maxScroll + step - 1L) / step).toInt().coerceAtMost(itemCount - 1)
        val lowerIndex = (projectedScroll.toLong() / step).toInt().coerceIn(0, maxFocalIndex)
        val upperIndex = minOf(maxFocalIndex, lowerIndex + 1)
        lowerScroll = engine.focalScroll(lowerIndex)
        upperScroll = engine.focalScroll(upperIndex)
    }
    val distLower = abs(projectedScroll - lowerScroll.toDouble())
    val distUpper = abs(upperScroll.toDouble() - projectedScroll)
    val targetScroll =
        when {
            distLower < distUpper -> lowerScroll
            distUpper < distLower -> upperScroll
            velocity > 0f -> upperScroll
            else -> lowerScroll
        }
    return (targetScroll - currentScrollOffset).toDouble()
}
