// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.content.res.Resources
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import mobi.parchment.compose.lazy.internal.core.CriticalSpringDriver
import mobi.parchment.compose.lazy.internal.core.Disposal
import mobi.parchment.compose.lazy.internal.core.ParchmentA11y
import mobi.parchment.compose.lazy.internal.motion.DeckGestureRuntime
import mobi.parchment.compose.lazy.internal.motion.DeckGestureSupport
import kotlin.math.abs
import kotlin.math.roundToInt
import mobi.parchment.compose.lazy.library.R as NativeR

private const val DEFAULT_CARD_DECK_VISIBLE_DEPTH = 3
private const val DEFAULT_CARD_DECK_SCALE_STEP = 0.05f
private const val MAX_CARD_DECK_SCALE_STEP = 0.5f
private const val MIN_CARD_DECK_SCALE = 0.25f
private const val DEFAULT_CARD_DECK_OFFSET_STEP_DP = 18
private const val DEFAULT_CARD_DECK_FAN_ROTATION_DEG = 2.5f
private const val MIN_DISMISS_THRESHOLD_FRACTION = 0.1f
private const val MAX_DISMISS_THRESHOLD_FRACTION = 0.95f
private const val DECK_DRAG_TORQUE_DEG = 14f
private const val DECK_CARD_MAX_DIM_ALPHA = 0.22f
private const val DECK_HALF_SCALE_FACTOR = 0.5f
private const val DECK_MAX_HEADROOM_DIVISOR = 2
private const val MAX_LAYOUT_SIZE_PX = 0x00FFFFFF
private const val DECK_MAX_CUSTOM_ACTIONS = 5
private const val ACTION_DISMISS_LEFT = "Dismiss left"
private const val ACTION_DISMISS_RIGHT = "Dismiss right"
private const val ACTION_DISMISS_UP = "Dismiss up"
private const val ACTION_DISMISS_DOWN = "Dismiss down"
private const val ACTION_UNDO = "Undo"
private const val ACTION_BRING_TO_FRONT = "Bring to front"

internal val ALL_DECK_SWIPE_DIRECTIONS: ParchmentCardSwipeDirections =
    ParchmentCardSwipeDirections(
        ParchmentCardSwipeDirection.LEFT,
        ParchmentCardSwipeDirection.RIGHT,
        ParchmentCardSwipeDirection.UP,
        ParchmentCardSwipeDirection.DOWN,
    )

private fun resolveDeckDismissLabel(
    resources: Resources?,
    direction: ParchmentCardSwipeDirection,
): String =
    when {
        direction == ParchmentCardSwipeDirection.LEFT ->
            ParchmentA11y.string(
                resources,
                NativeR.string.parchment_compose_card_deck_dismiss_left,
                ACTION_DISMISS_LEFT,
            )
        direction == ParchmentCardSwipeDirection.RIGHT ->
            ParchmentA11y.string(
                resources,
                NativeR.string.parchment_compose_card_deck_dismiss_right,
                ACTION_DISMISS_RIGHT,
            )
        direction == ParchmentCardSwipeDirection.UP ->
            ParchmentA11y.string(
                resources,
                NativeR.string.parchment_compose_card_deck_dismiss_up,
                ACTION_DISMISS_UP,
            )
        else ->
            ParchmentA11y.string(
                resources,
                NativeR.string.parchment_compose_card_deck_dismiss_down,
                ACTION_DISMISS_DOWN,
            )
    }

/**
 * Receiver scope used to declare lazily composed cards for [LazyParchmentCardDeck].
 */
@ParchmentScopeMarker
@Stable
public class ParchmentCardDeckScope internal constructor() {
    private val collector: PatternContentCollector = PatternContentCollector()

    /**
     * Adds a single card with optional stable [key] and [contentType].
     *
     * @param key optional stable item identifier
     * @param contentType optional content type for slot reuse
     * @param content composable card content
     */
    public fun item(
        key: Long? = null,
        contentType: Any? = null,
        content: @Composable () -> Unit,
    ) {
        collector.item(key = key, contentType = contentType) { content() }
    }

    /**
     * Adds [count] indexed cards with optional stable [key] and [contentType] providers.
     *
     * @param count number of cards to emit
     * @param key optional stable identifier provider for each card index
     * @param contentType optional content type provider for each card index
     * @param itemContent composable card content for each index
     */
    public fun items(
        count: Int,
        key: ((index: Int) -> Long)? = null,
        contentType: (index: Int) -> Any? = { null },
        itemContent: @Composable (index: Int) -> Unit,
    ) {
        collector.items(count = count, key = key, contentType = contentType) { index ->
            itemContent(index)
        }
    }

    /**
     * Binds an immutable [snapshot] providing O(1) stable-ID lookup for deck cards.
     *
     * @param snapshot immutable backing snapshot supplying item count and stable IDs
     * @param contentType optional content type provider for each snapshot position
     * @param itemContent composable card content for each position
     */
    public fun snapshot(
        snapshot: ParchmentSnapshot,
        contentType: (position: Int) -> Any? = { null },
        itemContent: @Composable (position: Int) -> Unit,
    ) {
        collector.snapshot(snapshot = snapshot, contentType = contentType) { position ->
            itemContent(position)
        }
    }

    internal fun build(): PatternItemProvider = collector.build()
}

/**
 * Convenience overload adding all elements of [items] to [ParchmentCardDeckScope].
 *
 * @param T element type
 * @param items ordered list of card models
 * @param key optional stable identifier extractor for each element
 * @param contentType optional content type extractor for each element
 * @param itemContent composable card content for each element
 */
public inline fun <T> ParchmentCardDeckScope.items(
    items: List<T>,
    noinline key: ((item: T) -> Long)? = null,
    crossinline contentType: (item: T) -> Any? = { null },
    crossinline itemContent: @Composable (item: T) -> Unit,
) {
    items(
        count = items.size,
        key = items.itemKey(key),
        contentType = { index -> contentType(items[index]) },
    ) { index ->
        itemContent(items[index])
    }
}

/**
 * Convenience overload adding all elements of [items] with their ordinal indices.
 *
 * @param T element type
 * @param items ordered list of card models
 * @param key optional stable identifier extractor for each index and element
 * @param contentType optional content type extractor for each index and element
 * @param itemContent composable card content for each index and element
 */
public inline fun <T> ParchmentCardDeckScope.itemsIndexed(
    items: List<T>,
    noinline key: ((index: Int, item: T) -> Long)? = null,
    crossinline contentType: (index: Int, item: T) -> Any? = { _, _ -> null },
    crossinline itemContent: @Composable (index: Int, item: T) -> Unit,
) {
    items(
        count = items.size,
        key = items.indexedItemKey(key),
        contentType = { index -> contentType(index, items[index]) },
    ) { index ->
        itemContent(index, items[index])
    }
}

/**
 * Interactive 3D wallet and swipe-peel card deck that lazily composes only the top
 * `visibleDepth + 1` cards, reserves bottom stack headroom inside its layout bounds, drives
 * zero-recomposition 2D drag peels gated by [allowedDirections] with torque tilt and real-time
 * underlying stack reveal, settles flings and snap-backs through Parchment's critically-damped
 * `ScrollPhysicsEngine` spring, supports tap-to-focus on peeking background cards, respects
 * reduced motion, and exposes TalkBack custom accessibility actions.
 *
 * @param modifier layout modifier applied to the deck container
 * @param state hoistable, saveable [ParchmentCardDeckState] controlling top card and undo stack
 * @param visibleDepth number of cards visibly stacked at rest (`>= 1`)
 * @param scaleStep per-depth scale decrement in `0f..0.5f`
 * @param offsetStep vertical peeking step in `Dp` exposed below each preceding card
 * @param fanRotationDeg alternating Z-rotation angle in degrees applied per background depth
 * @param dismissThresholdFraction normalized distance fraction in `0.1f..0.95f` required to commit
 * @param allowedDirections physical swipe and accessibility actions. The D-pad uses permitted
 *     horizontal directions when present, or vertical directions for vertical-only decks.
 *     The other axis stays available for focus navigation.
 * @param onCardDismissed optional callback invoked after a card commits a dismiss gesture
 * @param cardShape optional clipping [Shape] (such as a rounded rectangle) enabling the
 *     `saveLayer`-free `BlendMode.SrcOver` dimming fast path on GPU-constrained TV hardware
 * @param content DSL block declaring lazily composed deck cards
 */
@Composable
public fun LazyParchmentCardDeck(
    modifier: Modifier = Modifier,
    state: ParchmentCardDeckState = rememberParchmentCardDeckState(),
    visibleDepth: Int = DEFAULT_CARD_DECK_VISIBLE_DEPTH,
    scaleStep: Float = DEFAULT_CARD_DECK_SCALE_STEP,
    offsetStep: Dp = DEFAULT_CARD_DECK_OFFSET_STEP_DP.dp,
    fanRotationDeg: Float = DEFAULT_CARD_DECK_FAN_ROTATION_DEG,
    dismissThresholdFraction: Float = DEFAULT_DECK_DISMISS_THRESHOLD_FRACTION,
    allowedDirections: ParchmentCardSwipeDirections = ALL_DECK_SWIPE_DIRECTIONS,
    onCardDismissed: ((index: Int, key: Long, direction: ParchmentCardSwipeDirection) -> Unit)? = null,
    cardShape: Shape? = null,
    content: ParchmentCardDeckScope.() -> Unit,
) {
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()
    val reducedMotion = (coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f) == 0f
    val latestContent = rememberUpdatedState(content)
    val latestOnDismissed = rememberUpdatedState(onCardDismissed)
    val provider =
        remember(latestContent) {
            derivedStateOf { ParchmentCardDeckScope().apply(latestContent.value).build() }
        }.value
    val top = state.topIndex.coerceAtMost(provider.itemCount)
    val visibleCount = computeDeckVisibleCount(top, provider.itemCount, visibleDepth)
    val offsetStepPx = with(density) { offsetStep.toPx() }
    val visualConfig =
        DeckVisualConfig(visibleDepth, scaleStep, offsetStepPx, fanRotationDeg, dismissThresholdFraction, cardShape)
    val densityDpi = density.density * CriticalSpringDriver.DEFAULT_SNAP_DENSITY_DPI
    val bounds = remember { DeckBoundsHolder() }
    val runtime =
        remember(state, allowedDirections, densityDpi, reducedMotion) {
            DeckGestureRuntime(allowedDirections, latestOnDismissed, coroutineScope, densityDpi, reducedMotion, bounds)
        }
    val hostView = LocalView.current
    val resources = LocalResources.current
    val topSlot = if (visibleCount > 0) DeckCardSlotInfo(top, provider.idAt(top), 0, visibleCount) else null
    val focus = runtime.focus
    val ownedFocus = focus.hasFocus
    DisposableEffect(runtime, topSlot?.cardKey, dismissThresholdFraction) {
        Disposal { state.cancelActiveInteraction() }
    }
    val deckModifier =
        modifier
            .onFocusChanged { focus.hasFocus = it.hasFocus }
            .onKeyEvent { event -> runtime.handleKeyEvent(event, state, topSlot, hostView) }
            .focusRequester(focus.container)
            .focusGroup()
            .focusable(enabled = visibleCount > 0 || state.canUndo)
            .semantics {
                if (state.canUndo) customActions = listOf(deckUndoAction(state, resources))
            }
    Layout(
        modifier = deckModifier,
        content = {
            for (depth in (visibleCount - 1) downTo 0) {
                val cardIndex = top + depth
                val cardKey = provider.idAt(cardIndex)
                key(cardKey) {
                    val slot = DeckCardSlotInfo(cardIndex, cardKey, depth, visibleCount)
                    DeckCardSlot(slot, provider, state, visualConfig, runtime)
                }
            }
        },
    ) { measurables, constraints ->
        with(DeckLayoutMath) { measureDeck(measurables, constraints, visualConfig, runtime.bounds, state) }
    }
    SideEffect {
        state.syncItemCount(provider.itemCount)
        focus.commit(topSlot?.cardKey, ownedFocus)
    }
}

@Composable
private fun DeckCardSlot(
    slot: DeckCardSlotInfo,
    provider: PatternItemProvider,
    state: ParchmentCardDeckState,
    visualConfig: DeckVisualConfig,
    runtime: DeckGestureRuntime,
) {
    val resources = LocalResources.current
    val latestSlot = rememberUpdatedState(slot)
    val latestConfig = rememberUpdatedState(visualConfig)
    val zOrder = (slot.visibleCount - slot.depth).toFloat()
    val outerBase =
        if (slot.depth == 0) {
            Modifier.zIndex(zOrder).focusRequester(runtime.focus.card).focusGroup()
        } else {
            Modifier
                .zIndex(zOrder)
                .focusProperties {
                    canFocus = false
                    onEnter = { cancelFocusChange() }
                }.focusGroup()
                .deckCardLayer(slot, state, visualConfig, runtime)
        }
    val outerModifier =
        if (slot.depth >= visualConfig.visibleDepth) {
            outerBase.clearAndSetSemantics { hideFromAccessibility() }
        } else {
            outerBase.semantics {
                val actions =
                    buildDeckAccessibilityActions(
                        slot,
                        state,
                        runtime.allowedDirections,
                        runtime.onDismissed.value,
                        resources,
                    )
                if (actions.isNotEmpty()) customActions = actions
            }
        }
    val innerBase = Modifier.deckCardGesture(slot.cardKey, latestSlot, state, latestConfig, runtime)
    val innerModifier =
        when {
            slot.depth == 0 -> innerBase.deckCardLayer(slot, state, visualConfig, runtime)
            visualConfig.cardShape == null ->
                with(DeckLayoutMath) { innerBase.deckUnshapedDim(slot.depth, state, visualConfig.visibleDepth) }
            else -> innerBase
        }
    Box(modifier = outerModifier, propagateMinConstraints = true) {
        Box(modifier = innerModifier, propagateMinConstraints = true) {
            provider.Item(slot.cardIndex, slot.cardKey)
            if (slot.depth > 0 && visualConfig.cardShape != null) {
                Box(
                    Modifier
                        .matchParentSize()
                        .graphicsLayer {
                            alpha =
                                DeckLayoutMath.computeBackgroundDimAlpha(slot.depth, state, visualConfig.visibleDepth)
                            compositingStrategy = CompositingStrategy.ModulateAlpha
                        }.background(Color.Black, RectangleShape),
                )
            }
        }
    }
}

private fun Modifier.deckCardGesture(
    cardKey: Long,
    latestSlot: State<DeckCardSlotInfo>,
    state: ParchmentCardDeckState,
    latestConfig: State<DeckVisualConfig>,
    runtime: DeckGestureRuntime,
): Modifier =
    pointerInput(cardKey, runtime, latestConfig.value.dismissThresholdFraction) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val currentSlot = latestSlot.value
            val currentConfig = latestConfig.value
            if (currentSlot.depth == 0) {
                if (!runtime.allowedDirections.isEmpty()) {
                    with(DeckGestureSupport) {
                        trackTopCardDrag(currentSlot, state, currentConfig.dismissThresholdFraction, runtime)
                    }
                }
            } else if (currentSlot.depth < currentConfig.visibleDepth) {
                val initial = state.generation
                val slop = viewConfiguration.touchSlop
                var change: PointerInputChange? =
                    currentEvent.changes.singleOrNull()?.takeIf { it.id == down.id && !it.isConsumed }
                while (change != null && change.pressed) {
                    change =
                        awaitPointerEvent(PointerEventPass.Initial)
                            .changes
                            .singleOrNull()
                            ?.takeIf {
                                it.id == down.id &&
                                    !it.isConsumed &&
                                    state.generation == initial &&
                                    (it.position - down.position).getDistance() <= slop
                            }
                }
                if (change != null) {
                    val position = change.position
                    if (position.x in 0f..size.width.toFloat() && position.y in 0f..size.height.toFloat()) {
                        change.consume()
                        state.bringToFront(currentSlot.cardIndex)
                    }
                }
            }
        }
    }

private fun Modifier.deckCardLayer(
    slot: DeckCardSlotInfo,
    state: ParchmentCardDeckState,
    config: DeckVisualConfig,
    runtime: DeckGestureRuntime,
): Modifier =
    graphicsLayer {
        val cardShape = config.cardShape
        if (cardShape != null) {
            shape = cardShape
            clip = true
        }
        val reducedMotion = runtime.reducedMotion
        if (slot.depth == 0) {
            translationX = if (reducedMotion) 0f else state.dragOffsetX
            translationY = if (reducedMotion) 0f else state.dragOffsetY
            rotationZ = if (reducedMotion) 0f else state.swipeProgressX * DECK_DRAG_TORQUE_DEG
            scaleX = 1f
            scaleY = 1f
            alpha = 1f
            shadowElevation = 0f
        } else {
            runtime.bounds.version.intValue
            val dragFraction = maxOf(abs(state.swipeProgressX), abs(state.swipeProgressY)).coerceIn(0f, 1f)
            val isReserve = slot.depth >= config.visibleDepth
            val maxDepth = (config.visibleDepth - 1).coerceAtLeast(0).toFloat()
            val rawDepth = (slot.depth.toFloat() - dragFraction).coerceAtLeast(0f)
            val scaleDepth = if (isReserve) rawDepth else rawDepth.coerceAtMost(maxDepth)
            val scale = (1f - scaleDepth * config.scaleStep).coerceAtLeast(MIN_CARD_DECK_SCALE)
            val offsetDepth =
                if (isReserve) {
                    (maxDepth - (1f - dragFraction)).coerceAtLeast(0f)
                } else {
                    scaleDepth
                }
            val shiftY =
                offsetDepth * runtime.bounds.effectiveOffsetStepPx +
                    runtime.bounds.cardHeightPx * (1f - scale) * DECK_HALF_SCALE_FACTOR
            val fanSign = if ((slot.cardIndex and 1) == 0) 1f else -1f
            val rotDepth = if (isReserve) maxDepth * dragFraction else scaleDepth
            scaleX = scale
            scaleY = scale
            translationX = 0f
            translationY = shiftY
            rotationZ = if (reducedMotion) 0f else fanSign * rotDepth * config.fanRotationDeg
            alpha = 1f
            shadowElevation = 0f
        }
    }

internal fun computeDeckVisibleCount(
    topIndex: Int,
    itemCount: Int,
    visibleDepth: Int,
): Int {
    val remaining = (itemCount - topIndex).coerceAtLeast(0)
    return if (remaining <= visibleDepth) remaining else visibleDepth + 1
}

internal fun buildDeckAccessibilityActions(
    slot: DeckCardSlotInfo,
    state: ParchmentCardDeckState,
    allowedDirections: ParchmentCardSwipeDirections,
    onDismissed: ((Int, Long, ParchmentCardSwipeDirection) -> Unit)?,
    resources: Resources? = null,
): List<CustomAccessibilityAction> {
    if (slot.depth > 0) {
        val label =
            ParchmentA11y.string(
                resources,
                NativeR.string.parchment_compose_card_deck_bring_to_front,
                ACTION_BRING_TO_FRONT,
            )
        return listOf(
            CustomAccessibilityAction(label) {
                state.bringToFront(slot.cardIndex)
                true
            },
        )
    }
    val actions = ArrayList<CustomAccessibilityAction>(DECK_MAX_CUSTOM_ACTIONS)
    for (dir in ParchmentCardSwipeDirection.entries) {
        if (dir in allowedDirections) {
            val label = resolveDeckDismissLabel(resources, dir)
            actions +=
                CustomAccessibilityAction(label) {
                    if (state.topIndex == slot.cardIndex) {
                        state.dismiss(dir)
                        onDismissed?.invoke(slot.cardIndex, slot.cardKey, dir)
                        true
                    } else {
                        false
                    }
                }
        }
    }
    if (state.canUndo) actions += deckUndoAction(state, resources)
    return actions
}

private fun deckUndoAction(
    state: ParchmentCardDeckState,
    resources: Resources?,
): CustomAccessibilityAction {
    val label = ParchmentA11y.string(resources, NativeR.string.parchment_compose_card_deck_undo, ACTION_UNDO)
    return CustomAccessibilityAction(label) { state.undo() }
}

internal object DeckLayoutMath {
    fun MeasureScope.measureDeck(
        measurables: List<Measurable>,
        constraints: Constraints,
        config: DeckVisualConfig,
        bounds: DeckBoundsHolder,
        state: ParchmentCardDeckState,
    ): MeasureResult {
        val visibleDepth = config.visibleDepth
        val offsetStepPx = config.offsetStepPx
        val desiredHeadroomPx = (offsetStepPx * (visibleDepth - 1)).roundToInt().coerceAtLeast(0)
        val reservedPx =
            when {
                !constraints.hasBoundedHeight -> desiredHeadroomPx
                constraints.maxHeight <= 1 -> 0
                else -> minOf(desiredHeadroomPx, constraints.maxHeight / DECK_MAX_HEADROOM_DIVISOR)
            }
        val cardMinHeight = (constraints.minHeight - reservedPx).coerceAtLeast(0)
        val cardMaxHeight =
            if (constraints.hasBoundedHeight) {
                (constraints.maxHeight - reservedPx).coerceAtLeast(cardMinHeight)
            } else {
                Constraints.Infinity
            }
        val cardConstraints = constraints.copy(minHeight = cardMinHeight, maxHeight = cardMaxHeight)
        val placeables = ArrayList<Placeable>(measurables.size)
        var maxCardWidth = 0
        var maxCardHeight = 0
        for (i in measurables.indices) {
            val child = measurables[i].measure(cardConstraints)
            placeables += child
            if (child.width > maxCardWidth) maxCardWidth = child.width
            if (child.height > maxCardHeight) maxCardHeight = child.height
        }
        // MeasureScope.layout permits 24-bit dimensions even with an unbounded parent.
        val headroomPx = minOf(reservedPx, MAX_LAYOUT_SIZE_PX - maxCardHeight)
        val effectiveOffsetStepPx =
            if (visibleDepth > 1 && desiredHeadroomPx > headroomPx) {
                headroomPx.toFloat() / (visibleDepth - 1).toFloat()
            } else {
                offsetStepPx
            }
        val deckWidth = constraints.constrainWidth(maxCardWidth)
        val deckHeight = constraints.constrainHeight(if (placeables.isEmpty()) 0 else maxCardHeight + headroomPx)
        bounds.update(deckWidth, deckHeight, maxCardHeight, effectiveOffsetStepPx)
        return layout(deckWidth, deckHeight) {
            // Cards are ordered deepest first. Alpha alone leaves the reserve's children hittable.
            val first = if (placeables.size > visibleDepth && !state.hasSwipeProgress) 1 else 0
            for (i in first until placeables.size) {
                placeables[i].placeRelative(0, 0)
            }
        }
    }

    fun computeBackgroundOffsetYPx(
        slotDepth: Int,
        state: ParchmentCardDeckState,
        config: DeckVisualConfig,
        bounds: DeckBoundsHolder,
    ): Float {
        val dragFraction = maxOf(abs(state.swipeProgressX), abs(state.swipeProgressY)).coerceIn(0f, 1f)
        val isReserve = slotDepth >= config.visibleDepth
        val maxDepth = (config.visibleDepth - 1).coerceAtLeast(0).toFloat()
        val rawDepth = (slotDepth.toFloat() - dragFraction).coerceAtLeast(0f)
        val scaleDepth = if (isReserve) rawDepth else rawDepth.coerceAtMost(maxDepth)
        val offsetDepth =
            if (isReserve) {
                (maxDepth - (1f - dragFraction)).coerceAtLeast(0f)
            } else {
                scaleDepth
            }
        val scale = (1f - scaleDepth * config.scaleStep).coerceAtLeast(MIN_CARD_DECK_SCALE)
        val scaleShrinkHalfPx = bounds.cardHeightPx * (1f - scale) * DECK_HALF_SCALE_FACTOR
        return offsetDepth * bounds.effectiveOffsetStepPx + scaleShrinkHalfPx
    }

    fun computeBackgroundDimAlpha(
        slotDepth: Int,
        state: ParchmentCardDeckState,
        visibleDepth: Int,
    ): Float {
        if (slotDepth <= 0) return 0f
        val dragFraction = maxOf(abs(state.swipeProgressX), abs(state.swipeProgressY)).coerceIn(0f, 1f)
        val invisibleBackCard = slotDepth >= visibleDepth && dragFraction <= 0f
        return if (invisibleBackCard) {
            0f
        } else {
            val rawDepth = (slotDepth.toFloat() - dragFraction).coerceAtLeast(0f)
            val ratio = (rawDepth / visibleDepth.toFloat()).coerceIn(0f, 1f)
            ratio * DECK_CARD_MAX_DIM_ALPHA
        }
    }

    fun Modifier.deckUnshapedDim(
        slotDepth: Int,
        state: ParchmentCardDeckState,
        visibleDepth: Int,
    ): Modifier =
        drawWithCache {
            val paint = Paint()
            val bounds = Rect(0f, 0f, size.width, size.height)
            onDrawWithContent {
                val dim = computeBackgroundDimAlpha(slotDepth, state, visibleDepth)
                drawDeckCardDim(dim, null, paint, bounds)
            }
        }

    fun ContentDrawScope.drawDeckCardDim(
        dim: Float,
        cardShape: Shape?,
        layerPaint: Paint?,
        bounds: Rect,
    ) {
        if (dim <= 0f || size.width <= 0f || size.height <= 0f) {
            drawContent()
        } else if (cardShape != null || layerPaint == null) {
            drawContent()
            drawRect(color = Color.Black, alpha = dim, blendMode = BlendMode.SrcOver)
        } else {
            drawIntoCanvas { canvas ->
                canvas.saveLayer(bounds, layerPaint)
                try {
                    drawContent()
                    drawRect(color = Color.Black, alpha = dim, blendMode = BlendMode.SrcAtop)
                } finally {
                    canvas.restore()
                }
            }
        }
    }
}

internal class DeckCardSlotInfo(
    @JvmField val cardIndex: Int,
    @JvmField val cardKey: Long,
    @JvmField val depth: Int,
    @JvmField val visibleCount: Int,
)

internal class DeckVisualConfig(
    @JvmField val visibleDepth: Int,
    @JvmField val scaleStep: Float,
    @JvmField val offsetStepPx: Float,
    @JvmField val fanRotationDeg: Float,
    @JvmField val dismissThresholdFraction: Float,
    @JvmField val cardShape: Shape? = null,
) {
    init {
        require(visibleDepth >= 1 && scaleStep in 0f..MAX_CARD_DECK_SCALE_STEP) {
            "visibleDepth must be at least 1 and scaleStep in 0..0.5."
        }
        require(offsetStepPx >= 0f && offsetStepPx.isFinite() && fanRotationDeg.isFinite()) {
            "offsetStep must be nonnegative and fanRotationDeg must be finite."
        }
        require(dismissThresholdFraction in MIN_DISMISS_THRESHOLD_FRACTION..MAX_DISMISS_THRESHOLD_FRACTION) {
            "dismissThresholdFraction must be in 0.1..0.95."
        }
    }
}

internal class DeckBoundsHolder(
    @JvmField var widthPx: Float = 1f,
    @JvmField var heightPx: Float = 1f,
    @JvmField var cardHeightPx: Float = 1f,
    @JvmField var effectiveOffsetStepPx: Float = 0f,
) {
    @JvmField val version = mutableIntStateOf(0)

    fun update(
        width: Int,
        height: Int,
        cardHeight: Int,
        offsetStepPx: Float,
    ) {
        val nextW = width.toFloat().coerceAtLeast(1f)
        val nextH = height.toFloat().coerceAtLeast(1f)
        val nextCardH = cardHeight.toFloat().coerceAtLeast(1f)
        val nextStep = offsetStepPx.coerceAtLeast(0f)
        val sizeChanged = widthPx != nextW || heightPx != nextH
        if (sizeChanged || cardHeightPx != nextCardH || effectiveOffsetStepPx != nextStep) {
            widthPx = nextW
            heightPx = nextH
            cardHeightPx = nextCardH
            effectiveOffsetStepPx = nextStep
            version.intValue++
        }
    }
}
