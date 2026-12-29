// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.view.SoundEffectConstants
import android.view.View
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import mobi.parchment.widget.adapterview.ScrollPhysicsSurface
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.roundToInt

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
private const val DECK_EXIT_DISTANCE_MULTIPLIER = 1.45f
private const val DECK_INITIAL_FRAME_LEAD_NANOS = 8_000_000L
private const val DECK_MAX_CUSTOM_ACTIONS = 5
private const val ACTION_DISMISS_LEFT = "Dismiss left"
private const val ACTION_DISMISS_RIGHT = "Dismiss right"
private const val ACTION_DISMISS_UP = "Dismiss up"
private const val ACTION_DISMISS_DOWN = "Dismiss down"
private const val ACTION_UNDO = "Undo"
private const val ACTION_BRING_TO_FRONT = "Bring to front"

private val ALL_DECK_SWIPE_DIRECTIONS: Set<ParchmentCardSwipeDirection> =
    setOf(
        ParchmentCardSwipeDirection.LEFT,
        ParchmentCardSwipeDirection.RIGHT,
        ParchmentCardSwipeDirection.UP,
        ParchmentCardSwipeDirection.DOWN,
    )

private val SWIPE_ACTION_LABELS: List<Pair<ParchmentCardSwipeDirection, String>> =
    listOf(
        ParchmentCardSwipeDirection.LEFT to ACTION_DISMISS_LEFT,
        ParchmentCardSwipeDirection.RIGHT to ACTION_DISMISS_RIGHT,
        ParchmentCardSwipeDirection.UP to ACTION_DISMISS_UP,
        ParchmentCardSwipeDirection.DOWN to ACTION_DISMISS_DOWN,
    )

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
        key = if (key != null) { index -> key(items[index]) } else null,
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
        key = if (key != null) { index -> key(index, items[index]) } else null,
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
 * [ScrollPhysicsSurface] spring, supports tap-to-focus on peeking background cards, respects
 * reduced motion, and exposes TalkBack custom accessibility actions.
 *
 * @param modifier layout modifier applied to the deck container
 * @param state hoistable, saveable [ParchmentCardDeckState] controlling top card and undo stack
 * @param visibleDepth number of cards visibly stacked at rest (`>= 1`)
 * @param scaleStep per-depth scale decrement in `0f..0.5f`
 * @param offsetStep vertical peeking step in `Dp` exposed below each preceding card
 * @param fanRotationDeg alternating Z-rotation angle in degrees applied per background depth
 * @param dismissThresholdFraction normalized distance fraction in `0.1f..0.95f` required to commit
 * @param allowedDirections set of swipe directions permitted for drag gestures and dismiss commits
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
    allowedDirections: Set<ParchmentCardSwipeDirection> = ALL_DECK_SWIPE_DIRECTIONS,
    onCardDismissed: ((index: Int, key: Long, direction: ParchmentCardSwipeDirection) -> Unit)? = null,
    cardShape: Shape? = null,
    content: ParchmentCardDeckScope.() -> Unit,
) {
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()
    val reducedMotion = (coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f) == 0f
    val latestContent = rememberUpdatedState(content)
    val latestOnDismissed = rememberUpdatedState(onCardDismissed)
    val providerState =
        remember(latestContent) {
            derivedStateOf { ParchmentCardDeckScope().apply(latestContent.value).build() }
        }
    val handles = remember { DeckRuntimeHandles(DeckBoundsHolder(), DeckSettleHandle()) }
    handles.ObserveLifecycle(state)

    val provider = providerState.value
    val top = state.topIndex.coerceAtMost(provider.itemCount)
    val visibleCount = computeDeckVisibleCount(top, provider.itemCount, visibleDepth)
    val offsetStepPx = with(density) { offsetStep.toPx() }
    val visualConfig =
        DeckVisualConfig(visibleDepth, scaleStep, offsetStepPx, fanRotationDeg, dismissThresholdFraction, cardShape)
    val runtime =
        DeckGestureRuntime(
            allowedDirections,
            { latestOnDismissed.value },
            coroutineScope,
            density.density * DEFAULT_SNAP_DENSITY_DPI,
            reducedMotion,
            handles,
        )
    val hostView = LocalView.current
    val topSlot = if (visibleCount > 0) DeckCardSlotInfo(top, provider.idAt(top), 0, visibleCount) else null
    val deckModifier =
        modifier
            .onFocusChanged { focusState ->
                val focused = focusState.isFocused || focusState.hasFocus
                if (focused) {
                    handles.hasDeckFocus = true
                } else if (!handles.pendingFocusRestore) {
                    handles.hasDeckFocus = false
                }
            }.onKeyEvent { event -> runtime.handleKeyEvent(event, state, topSlot, visibleCount, hostView) }
            .focusRequester(handles.deckFocusRequester)
            .focusGroup()
            .focusable(enabled = visibleCount > 0 || state.canUndo)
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
        with(DeckLayoutMath) { measureDeck(measurables, constraints, visualConfig, handles.bounds) }
    }
    SideEffect { state.syncItemCount(provider.itemCount) }
}

/**
 * Binary-compatibility overload forwarding precompiled callers to [LazyParchmentCardDeck] with
 * `cardShape = null`.
 *
 * @param modifier layout modifier applied to the deck container
 * @param state hoistable, saveable [ParchmentCardDeckState] controlling top card and undo stack
 * @param visibleDepth number of cards visibly stacked at rest (`>= 1`)
 * @param scaleStep per-depth scale decrement in `0f..0.5f`
 * @param offsetStep vertical peeking step in `Dp` exposed below each preceding card
 * @param fanRotationDeg alternating Z-rotation angle in degrees applied per background depth
 * @param dismissThresholdFraction normalized distance fraction in `0.1f..0.95f` required to commit
 * @param allowedDirections set of swipe directions permitted for drag gestures and dismiss commits
 * @param onCardDismissed optional callback invoked after a card commits a dismiss gesture
 * @param content DSL block declaring lazily composed deck cards
 */
@Deprecated(
    message = "Binary compatibility overload for callers compiled before cardShape was added.",
    level = DeprecationLevel.HIDDEN,
)
@Composable
public fun LazyParchmentCardDeck(
    modifier: Modifier = Modifier,
    state: ParchmentCardDeckState = rememberParchmentCardDeckState(),
    visibleDepth: Int = DEFAULT_CARD_DECK_VISIBLE_DEPTH,
    scaleStep: Float = DEFAULT_CARD_DECK_SCALE_STEP,
    offsetStep: Dp = DEFAULT_CARD_DECK_OFFSET_STEP_DP.dp,
    fanRotationDeg: Float = DEFAULT_CARD_DECK_FAN_ROTATION_DEG,
    dismissThresholdFraction: Float = DEFAULT_DECK_DISMISS_THRESHOLD_FRACTION,
    allowedDirections: Set<ParchmentCardSwipeDirection> = ALL_DECK_SWIPE_DIRECTIONS,
    onCardDismissed: ((index: Int, key: Long, direction: ParchmentCardSwipeDirection) -> Unit)? = null,
    content: ParchmentCardDeckScope.() -> Unit,
) {
    LazyParchmentCardDeck(
        modifier = modifier,
        state = state,
        visibleDepth = visibleDepth,
        scaleStep = scaleStep,
        offsetStep = offsetStep,
        fanRotationDeg = fanRotationDeg,
        dismissThresholdFraction = dismissThresholdFraction,
        allowedDirections = allowedDirections,
        onCardDismissed = onCardDismissed,
        cardShape = null,
        content = content,
    )
}

@Composable
private fun DeckCardSlot(
    slot: DeckCardSlotInfo,
    provider: PatternItemProvider,
    state: ParchmentCardDeckState,
    visualConfig: DeckVisualConfig,
    runtime: DeckGestureRuntime,
) {
    val layerPaint = remember(visualConfig.cardShape == null) { if (visualConfig.cardShape == null) Paint() else null }
    val zOrder = (slot.visibleCount - slot.depth).toFloat()
    if (slot.depth == 0) {
        DisposableEffect(runtime.handles) {
            runtime.handles.topCardAttached = true
            onDispose { runtime.handles.topCardAttached = false }
        }
    }
    val positionedModifier =
        if (slot.depth == 0) {
            Modifier
                .zIndex(zOrder)
                .focusRequester(runtime.handles.topCardFocusRequester)
                .focusGroup()
                .deckCardGesture(slot, state, visualConfig, runtime)
                .deckCardLayer(slot, state, visualConfig, runtime.reducedMotion, layerPaint)
        } else {
            Modifier
                .zIndex(zOrder)
                .focusProperties {
                    canFocus = false
                    onEnter = { cancelFocusChange() }
                }.focusGroup()
                .offset {
                    val shiftY =
                        DeckLayoutMath.computeBackgroundOffsetYPx(
                            slotDepth = slot.depth,
                            state = state,
                            config = visualConfig,
                            bounds = runtime.handles.bounds,
                        )
                    IntOffset(x = 0, y = shiftY.roundToInt())
                }.deckCardLayer(slot, state, visualConfig, runtime.reducedMotion, layerPaint)
                .deckCardGesture(slot, state, visualConfig, runtime)
        }
    val slotModifier =
        positionedModifier.semantics {
            val actions =
                buildDeckAccessibilityActions(
                    slot = slot,
                    state = state,
                    allowedDirections = runtime.allowedDirections,
                    onDismissed = runtime.onDismissedProvider(),
                )
            if (actions.isNotEmpty()) {
                customActions = actions
            }
        }
    Box(modifier = slotModifier, propagateMinConstraints = true) {
        provider.Item(slot.cardIndex, slot.cardKey)
    }
}

private fun Modifier.deckCardGesture(
    slot: DeckCardSlotInfo,
    state: ParchmentCardDeckState,
    config: DeckVisualConfig,
    runtime: DeckGestureRuntime,
): Modifier =
    when {
        slot.depth == 0 && runtime.allowedDirections.isEmpty() -> this
        slot.depth == 0 ->
            pointerInput(
                slot.cardIndex,
                slot.cardKey,
                state,
                runtime.allowedDirections,
                config.dismissThresholdFraction,
                runtime.reducedMotion,
                runtime.densityDpi,
            ) {
                awaitEachGesture {
                    with(DeckGestureSupport) {
                        trackTopCardDrag(slot, state, config, runtime)
                    }
                }
            }
        slot.depth < config.visibleDepth ->
            pointerInput(slot.cardIndex, state) {
                awaitEachGesture {
                    with(DeckGestureSupport) {
                        trackBackgroundCardTap(slot.cardIndex, state)
                    }
                }
            }
        else -> this
    }

private fun Modifier.deckCardLayer(
    slot: DeckCardSlotInfo,
    state: ParchmentCardDeckState,
    config: DeckVisualConfig,
    reducedMotion: Boolean,
    layerPaint: Paint?,
): Modifier =
    this
        .graphicsLayer {
            val dragFraction = maxOf(abs(state.swipeProgressX), abs(state.swipeProgressY)).coerceIn(0f, 1f)
            val cardShape = config.cardShape
            if (cardShape != null) {
                shape = cardShape
                clip = true
            }
            if (slot.depth == 0) {
                translationX = if (reducedMotion) 0f else state.dragOffsetX
                translationY = if (reducedMotion) 0f else state.dragOffsetY
                rotationZ = if (reducedMotion) 0f else state.swipeProgressX * DECK_DRAG_TORQUE_DEG
                scaleX = 1f
                scaleY = 1f
                alpha = 1f
                shadowElevation = 0f
            } else {
                val effectiveDepth = DeckLayoutMath.computeEffectiveDepth(slot.depth, state, config.visibleDepth)
                val scale = DeckLayoutMath.computeBackgroundScale(effectiveDepth, config.scaleStep)
                scaleX = scale
                scaleY = scale
                translationX = 0f
                translationY = 0f
                val fanSign = if ((slot.cardIndex and 1) == 0) 1f else -1f
                rotationZ = if (reducedMotion) 0f else fanSign * effectiveDepth * config.fanRotationDeg
                alpha = if (slot.depth < config.visibleDepth) 1f else dragFraction
                shadowElevation = 0f
            }
        }.drawWithContent {
            val dim = DeckLayoutMath.computeBackgroundDimAlpha(slot.depth, state, config.visibleDepth)
            with(DeckLayoutMath) {
                drawDeckCardDim(dim, config.cardShape, layerPaint)
            }
        }

internal fun computeDeckVisibleCount(
    topIndex: Int,
    itemCount: Int,
    visibleDepth: Int,
): Int {
    val remaining = (itemCount - topIndex).coerceAtLeast(0)
    return minOf(visibleDepth + 1, remaining)
}

internal fun resolveDeckExitTarget(
    direction: ParchmentCardSwipeDirection,
    currentX: Float,
    currentY: Float,
    deckWidthPx: Float,
    deckHeightPx: Float,
): Pair<Float, Float> =
    when (direction) {
        ParchmentCardSwipeDirection.LEFT -> (-deckWidthPx * DECK_EXIT_DISTANCE_MULTIPLIER) to currentY
        ParchmentCardSwipeDirection.RIGHT -> (deckWidthPx * DECK_EXIT_DISTANCE_MULTIPLIER) to currentY
        ParchmentCardSwipeDirection.UP -> currentX to (-deckHeightPx * DECK_EXIT_DISTANCE_MULTIPLIER)
        ParchmentCardSwipeDirection.DOWN -> currentX to (deckHeightPx * DECK_EXIT_DISTANCE_MULTIPLIER)
    }

internal fun buildDeckAccessibilityActions(
    slot: DeckCardSlotInfo,
    state: ParchmentCardDeckState,
    allowedDirections: Set<ParchmentCardSwipeDirection>,
    onDismissed: ((Int, Long, ParchmentCardSwipeDirection) -> Unit)?,
): List<CustomAccessibilityAction> {
    if (slot.depth > 0) {
        return listOf(
            CustomAccessibilityAction(ACTION_BRING_TO_FRONT) {
                state.bringToFront(slot.cardIndex)
                true
            },
        )
    }
    val actions = ArrayList<CustomAccessibilityAction>(DECK_MAX_CUSTOM_ACTIONS)
    for (entry in SWIPE_ACTION_LABELS) {
        val dir = entry.first
        if (dir in allowedDirections) {
            actions +=
                CustomAccessibilityAction(entry.second) {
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
    if (state.canUndo) {
        actions += CustomAccessibilityAction(ACTION_UNDO) { state.undo() }
    }
    return actions
}

internal object DeckLayoutMath {
    fun MeasureScope.measureDeck(
        measurables: List<Measurable>,
        constraints: Constraints,
        config: DeckVisualConfig,
        bounds: DeckBoundsHolder,
    ): MeasureResult {
        val visibleDepth = config.visibleDepth
        val offsetStepPx = config.offsetStepPx
        val desiredHeadroomPx = (offsetStepPx * (visibleDepth - 1)).roundToInt().coerceAtLeast(0)
        val headroomPx = computeHeadroomPx(constraints, desiredHeadroomPx)
        val effectiveOffsetStepPx =
            if (visibleDepth > 1 && desiredHeadroomPx > headroomPx) {
                headroomPx.toFloat() / (visibleDepth - 1).toFloat()
            } else {
                offsetStepPx
            }
        val cardConstraints = buildCardConstraints(constraints, headroomPx)
        val placeables = ArrayList<Placeable>(measurables.size)
        var maxCardWidth = 0
        var maxCardHeight = 0
        for (i in measurables.indices) {
            val child = measurables[i].measure(cardConstraints)
            placeables += child
            if (child.width > maxCardWidth) maxCardWidth = child.width
            if (child.height > maxCardHeight) maxCardHeight = child.height
        }
        val deckWidth = constraints.constrainWidth(maxCardWidth)
        val deckHeight = constraints.constrainHeight(if (placeables.isEmpty()) 0 else maxCardHeight + headroomPx)
        bounds.update(deckWidth, deckHeight, maxCardHeight, effectiveOffsetStepPx)
        return layout(deckWidth, deckHeight) {
            for (i in placeables.indices) {
                placeables[i].placeRelative(0, 0)
            }
        }
    }

    fun computeHeadroomPx(
        constraints: Constraints,
        desiredHeadroomPx: Int,
    ): Int {
        val clampedDesired = desiredHeadroomPx.coerceAtLeast(0)
        return when {
            !constraints.hasBoundedHeight -> clampedDesired
            constraints.maxHeight <= 1 -> 0
            else -> minOf(clampedDesired, constraints.maxHeight / DECK_MAX_HEADROOM_DIVISOR)
        }
    }

    fun buildCardConstraints(
        constraints: Constraints,
        headroomPx: Int,
    ): Constraints {
        val cardMinHeight = (constraints.minHeight - headroomPx).coerceAtLeast(0)
        val cardMaxHeight =
            if (constraints.hasBoundedHeight) {
                (constraints.maxHeight - headroomPx).coerceAtLeast(cardMinHeight)
            } else {
                Constraints.Infinity
            }
        return constraints.copy(minHeight = cardMinHeight, maxHeight = cardMaxHeight)
    }

    fun computeEffectiveDepth(
        slotDepth: Int,
        state: ParchmentCardDeckState,
        visibleDepth: Int,
    ): Float {
        val dragFraction = maxOf(abs(state.swipeProgressX), abs(state.swipeProgressY)).coerceIn(0f, 1f)
        val raw = (slotDepth.toFloat() - dragFraction).coerceAtLeast(0f)
        return raw.coerceAtMost((visibleDepth - 1).coerceAtLeast(0).toFloat())
    }

    fun computeBackgroundScale(
        effectiveDepth: Float,
        scaleStep: Float,
    ): Float = (1f - effectiveDepth * scaleStep).coerceAtLeast(MIN_CARD_DECK_SCALE)

    fun computeBackgroundOffsetYPx(
        slotDepth: Int,
        state: ParchmentCardDeckState,
        config: DeckVisualConfig,
        bounds: DeckBoundsHolder,
    ): Float {
        val effectiveDepth = computeEffectiveDepth(slotDepth, state, config.visibleDepth)
        val scale = computeBackgroundScale(effectiveDepth, config.scaleStep)
        val scaleShrinkHalfPx = bounds.cardHeightPx * (1f - scale) * DECK_HALF_SCALE_FACTOR
        return effectiveDepth * bounds.effectiveOffsetStepPx + scaleShrinkHalfPx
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

    fun ContentDrawScope.drawDeckCardDim(
        dim: Float,
        cardShape: Shape?,
        layerPaint: Paint?,
    ) {
        if (dim <= 0f || size.width <= 0f || size.height <= 0f) {
            drawContent()
        } else if (cardShape != null || layerPaint == null) {
            drawContent()
            drawRect(color = Color.Black, alpha = dim, blendMode = BlendMode.SrcOver)
        } else {
            drawIntoCanvas { canvas ->
                val bounds = Rect(0f, 0f, size.width, size.height)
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

internal object DeckGestureSupport {
    fun isAllowedInitialDrag(
        deltaX: Float,
        deltaY: Float,
        allowedDirections: Set<ParchmentCardSwipeDirection>,
    ): Boolean {
        if (allowedDirections.isEmpty()) return false
        val ax = abs(deltaX)
        val ay = abs(deltaY)
        return if (ax == 0f && ay == 0f) {
            false
        } else {
            val dominant =
                if (ax >= ay) {
                    if (deltaX >= 0f) ParchmentCardSwipeDirection.RIGHT else ParchmentCardSwipeDirection.LEFT
                } else {
                    if (deltaY >= 0f) ParchmentCardSwipeDirection.DOWN else ParchmentCardSwipeDirection.UP
                }
            dominant in allowedDirections
        }
    }

    fun clampDragOffset(
        offsetX: Float,
        offsetY: Float,
        allowedDirections: Set<ParchmentCardSwipeDirection>,
    ): Pair<Float, Float> {
        val allowLeft = ParchmentCardSwipeDirection.LEFT in allowedDirections
        val allowRight = ParchmentCardSwipeDirection.RIGHT in allowedDirections
        val allowUp = ParchmentCardSwipeDirection.UP in allowedDirections
        val allowDown = ParchmentCardSwipeDirection.DOWN in allowedDirections
        val clampedX =
            when {
                !allowLeft && !allowRight -> 0f
                !allowLeft -> offsetX.coerceAtLeast(0f)
                !allowRight -> offsetX.coerceAtMost(0f)
                else -> offsetX
            }
        val clampedY =
            when {
                !allowUp && !allowDown -> 0f
                !allowUp -> offsetY.coerceAtLeast(0f)
                !allowDown -> offsetY.coerceAtMost(0f)
                else -> offsetY
            }
        return clampedX to clampedY
    }

    suspend fun AwaitPointerEventScope.trackTopCardDrag(
        slot: DeckCardSlotInfo,
        state: ParchmentCardDeckState,
        config: DeckVisualConfig,
        runtime: DeckGestureRuntime,
    ) {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
        if (down.isConsumed || currentEvent.changes.size > 1) return
        val allowed = runtime.allowedDirections
        val firstMove = awaitAllowedDragStart(down, viewConfiguration.touchSlop, allowed) ?: return
        val tracker = VelocityTracker()
        runtime.handles.settle.cancel()
        tracker.addPosition(down.uptimeMillis, down.position)
        tracker.addPosition(firstMove.uptimeMillis, firstMove.position)
        val initialDelta = firstMove.position - down.position
        firstMove.consume()
        applyClampedDelta(state, initialDelta.x, initialDelta.y, allowed, runtime.handles.bounds)
        val session = DeckDragSession(down.id, tracker, slot, config.dismissThresholdFraction)
        continueDragLoop(session, state, runtime)
    }

    suspend fun AwaitPointerEventScope.trackBackgroundCardTap(
        cardIndex: Int,
        state: ParchmentCardDeckState,
    ) {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (down.isConsumed || currentEvent.changes.size > 1) return
        val finalUp = awaitBackgroundTapUp(down, viewConfiguration.touchSlop)
        if (finalUp != null && isInsideBounds(finalUp.position, size.width, size.height)) {
            finalUp.consume()
            state.bringToFront(cardIndex)
        }
    }

    private suspend fun AwaitPointerEventScope.awaitBackgroundTapUp(
        down: PointerInputChange,
        slop: Float,
    ): PointerInputChange? {
        var upChange: PointerInputChange? = null
        var valid = true
        while (valid && upChange == null) {
            val event = awaitPointerEvent(pass = PointerEventPass.Initial)
            val change = event.changes.firstOrNull { it.id == down.id }
            val multiTouch = event.changes.size > 1
            val invalidChange = change == null || change.isConsumed
            val movedPastSlop = change != null && (change.position - down.position).getDistance() > slop
            when {
                multiTouch || invalidChange || movedPastSlop -> valid = false
                !change.pressed -> upChange = change
            }
        }
        return if (valid) upChange else null
    }

    private fun isInsideBounds(
        position: Offset,
        width: Int,
        height: Int,
    ): Boolean = position.x in 0f..width.toFloat() && position.y in 0f..height.toFloat()

    private suspend fun AwaitPointerEventScope.awaitAllowedDragStart(
        down: PointerInputChange,
        touchSlop: Float,
        allowedDirections: Set<ParchmentCardSwipeDirection>,
    ): PointerInputChange? {
        var locked: PointerInputChange? = null
        var tracking = true
        while (tracking && locked == null) {
            val event = awaitPointerEvent(pass = PointerEventPass.Main)
            val change = event.changes.firstOrNull { it.id == down.id }
            val pointerLost = change == null || change.isConsumed || !change.pressed
            val aborted = pointerLost || event.changes.size > 1
            val delta = if (change == null) Offset.Zero else change.position - down.position
            val pastSlop = !aborted && delta.getDistance() > touchSlop
            when {
                aborted -> tracking = false
                pastSlop && isAllowedInitialDrag(delta.x, delta.y, allowedDirections) -> locked = change
                pastSlop -> tracking = false
            }
        }
        return locked
    }

    private suspend fun AwaitPointerEventScope.continueDragLoop(
        session: DeckDragSession,
        state: ParchmentCardDeckState,
        runtime: DeckGestureRuntime,
    ) {
        val allowed = runtime.allowedDirections
        var active = true
        while (active) {
            val event = awaitPointerEvent(pass = PointerEventPass.Main)
            val change = event.changes.firstOrNull { it.id == session.pointerId }
            when {
                change == null || change.isConsumed -> {
                    active = false
                    if (state.topIndex == session.slot.cardIndex) {
                        runtime.handleDragCancel(session.slot, state)
                    }
                }
                !change.pressed -> {
                    active = false
                    finishDragRelease(session, state, runtime)
                }
                else -> {
                    val delta = change.positionChange()
                    change.consume()
                    session.tracker.addPosition(change.uptimeMillis, change.position)
                    applyClampedDelta(state, delta.x, delta.y, allowed, runtime.handles.bounds)
                }
            }
        }
    }

    private fun finishDragRelease(
        session: DeckDragSession,
        state: ParchmentCardDeckState,
        runtime: DeckGestureRuntime,
    ) {
        if (state.topIndex != session.slot.cardIndex) return
        val allowed = runtime.allowedDirections
        val allowHorizontal =
            ParchmentCardSwipeDirection.LEFT in allowed || ParchmentCardSwipeDirection.RIGHT in allowed
        val allowVertical =
            ParchmentCardSwipeDirection.UP in allowed || ParchmentCardSwipeDirection.DOWN in allowed
        val velocity = session.tracker.calculateVelocity()
        val vx = if (allowHorizontal) velocity.x else 0f
        val vy = if (allowVertical) velocity.y else 0f
        runtime.handleDragRelease(session.slot, state, session.dismissThresholdFraction, vx, vy)
    }

    private fun applyClampedDelta(
        state: ParchmentCardDeckState,
        deltaX: Float,
        deltaY: Float,
        allowed: Set<ParchmentCardSwipeDirection>,
        bounds: DeckBoundsHolder,
    ) {
        val (nextX, nextY) = clampDragOffset(state.dragOffsetX + deltaX, state.dragOffsetY + deltaY, allowed)
        state.updateDrag(
            offsetX = nextX,
            offsetY = nextY,
            deckWidthPx = bounds.widthPx,
            deckHeightPx = bounds.heightPx,
        )
    }
}

internal object DeckSpringDriver {
    suspend fun driveDeckSpring2D(
        state: ParchmentCardDeckState,
        expectedTopIndex: Int,
        motion: DeckSpringMotion,
        bounds: DeckBoundsHolder,
        densityDpi: Float,
    ): Boolean {
        val motionScale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        val hasClock = coroutineContext[MonotonicFrameClock] != null
        return when {
            state.topIndex != expectedTopIndex -> false
            motionScale == 0f || !hasClock -> {
                state.updateDrag(motion.targetX, motion.targetY, bounds.widthPx, bounds.heightPx)
                state.topIndex == expectedTopIndex
            }
            else -> stepDeckSpringFrames(state, expectedTopIndex, motion, bounds, densityDpi)
        }
    }

    private suspend fun stepDeckSpringFrames(
        state: ParchmentCardDeckState,
        expectedTopIndex: Int,
        motion: DeckSpringMotion,
        bounds: DeckBoundsHolder,
        densityDpi: Float,
    ): Boolean {
        val physicsX = ScrollPhysicsSurface()
        val physicsY = ScrollPhysicsSurface()
        var started = false
        var running = true
        var completed = true
        var expectedX = motion.startX
        var expectedY = motion.startY
        while (running) {
            val frameNanos = withFrameNanos { it }
            val dragChanged = state.dragOffsetX != expectedX || state.dragOffsetY != expectedY
            if (state.topIndex != expectedTopIndex || dragChanged) {
                completed = false
                running = false
            } else {
                if (!started) {
                    startSprings(physicsX, physicsY, motion, densityDpi, frameNanos)
                    started = true
                }
                val activeX = physicsX.step(frameNanos)
                val activeY = physicsY.step(frameNanos)
                val nextX = physicsX.currentOffset().toFloat()
                val nextY = physicsY.currentOffset().toFloat()
                state.updateDrag(nextX, nextY, bounds.widthPx, bounds.heightPx)
                expectedX = state.dragOffsetX
                expectedY = state.dragOffsetY
                val inactive = !activeX && !activeY
                val finished = physicsX.isFinished() && physicsY.isFinished()
                if (inactive || finished) running = false
            }
        }
        return completed && state.topIndex == expectedTopIndex
    }

    private fun startSprings(
        physicsX: ScrollPhysicsSurface,
        physicsY: ScrollPhysicsSurface,
        motion: DeckSpringMotion,
        densityDpi: Float,
        frameNanos: Long,
    ) {
        val deltaX = (motion.targetX - motion.startX).toDouble()
        val deltaY = (motion.targetY - motion.startY).toDouble()
        val omegaX = physicsX.chooseSnapOmega(deltaX, motion.velocityX.toDouble(), densityDpi)
        val omegaY = physicsY.chooseSnapOmega(deltaY, motion.velocityY.toDouble(), densityDpi)
        val leadAllowed = frameNanos > Long.MIN_VALUE + DECK_INITIAL_FRAME_LEAD_NANOS
        val startNanos = if (leadAllowed) frameNanos - DECK_INITIAL_FRAME_LEAD_NANOS else frameNanos
        physicsX.startCriticalSpring(
            motion.startX.toDouble(),
            motion.targetX.toDouble(),
            motion.velocityX.toDouble(),
            omegaX,
            startNanos,
        )
        physicsY.startCriticalSpring(
            motion.startY.toDouble(),
            motion.targetY.toDouble(),
            motion.velocityY.toDouble(),
            omegaY,
            startNanos,
        )
    }
}

private class DeckDragSession(
    val pointerId: PointerId,
    val tracker: VelocityTracker,
    val slot: DeckCardSlotInfo,
    val dismissThresholdFraction: Float,
)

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
    fun update(
        width: Int,
        height: Int,
        cardHeight: Int,
        offsetStepPx: Float,
    ) {
        widthPx = width.toFloat().coerceAtLeast(1f)
        heightPx = height.toFloat().coerceAtLeast(1f)
        cardHeightPx = cardHeight.toFloat().coerceAtLeast(1f)
        effectiveOffsetStepPx = offsetStepPx.coerceAtLeast(0f)
    }
}

internal class DeckSettleHandle {
    private var activeJob: Job? = null

    fun launch(
        scope: CoroutineScope,
        block: suspend () -> Unit,
    ) {
        activeJob?.cancel()
        activeJob = scope.launch { block() }
    }

    fun cancel() {
        activeJob?.cancel()
        activeJob = null
    }
}

internal class DeckRuntimeHandles(
    @JvmField val bounds: DeckBoundsHolder,
    @JvmField val settle: DeckSettleHandle,
) {
    @JvmField val topCardFocusRequester: FocusRequester = FocusRequester()

    @JvmField val deckFocusRequester: FocusRequester = FocusRequester()

    @JvmField var topCardAttached: Boolean = false

    @JvmField var deckAttached: Boolean = false

    @JvmField var hasDeckFocus: Boolean = false

    @JvmField var pendingFocusRestore: Boolean = false

    @Composable
    fun ObserveLifecycle(state: ParchmentCardDeckState) {
        var lastTopIndex by remember(state) { mutableIntStateOf(state.topIndex) }
        DisposableEffect(settle) {
            deckAttached = true
            onDispose {
                deckAttached = false
                hasDeckFocus = false
                settle.cancel()
            }
        }
        LaunchedEffect(state.topIndex, state.dismissedCount) {
            settle.cancel()
            val topChanged = state.topIndex != lastTopIndex
            lastTopIndex = state.topIndex
            if (topChanged && (pendingFocusRestore || hasDeckFocus)) {
                pendingFocusRestore = false
                withFrameNanos { }
                val restoredToTop = topCardAttached && topCardFocusRequester.requestFocus()
                if (!restoredToTop && deckAttached) {
                    hasDeckFocus = deckFocusRequester.requestFocus()
                }
            }
        }
    }
}

internal class DeckGestureRuntime(
    @JvmField val allowedDirections: Set<ParchmentCardSwipeDirection>,
    @JvmField val onDismissedProvider: () -> ((Int, Long, ParchmentCardSwipeDirection) -> Unit)?,
    @JvmField val coroutineScope: CoroutineScope,
    @JvmField val densityDpi: Float,
    @JvmField val reducedMotion: Boolean,
    @JvmField val handles: DeckRuntimeHandles,
) {
    fun handleKeyEvent(
        event: KeyEvent,
        state: ParchmentCardDeckState,
        topSlot: DeckCardSlotInfo?,
        visibleCount: Int,
        hostView: View,
    ): Boolean {
        if (event.type != KeyEventType.KeyDown) return false
        val key = event.key
        val dir = resolveDeckDirection(key)
        return when {
            dir != null -> handleDismissKey(event, key, dir, topSlot, state, visibleCount, hostView)
            isDeckUndoKey(key) && state.canUndo -> {
                handles.pendingFocusRestore = true
                if (hostView.isSoundEffectsEnabled) hostView.playSoundEffect(SoundEffectConstants.CLICK)
                state.undo()
            }
            else -> false
        }
    }

    private fun resolveDeckDirection(key: Key): ParchmentCardSwipeDirection? =
        when (key) {
            Key.DirectionLeft -> ParchmentCardSwipeDirection.LEFT
            Key.DirectionRight -> ParchmentCardSwipeDirection.RIGHT
            Key.DirectionUp -> ParchmentCardSwipeDirection.UP
            Key.DirectionDown -> ParchmentCardSwipeDirection.DOWN
            else -> null
        }

    private fun isDeckUndoKey(key: Key): Boolean =
        when (key) {
            Key.ButtonB,
            Key.Delete,
            Key.Backspace,
            Key.ButtonL1,
            -> true
            else -> false
        }

    @Suppress("LongParameterList")
    private fun handleDismissKey(
        event: KeyEvent,
        key: Key,
        direction: ParchmentCardSwipeDirection,
        slot: DeckCardSlotInfo?,
        state: ParchmentCardDeckState,
        visibleCount: Int,
        hostView: View,
    ): Boolean {
        val allowed = visibleCount > 0 && slot != null && direction in allowedDirections
        return when {
            !allowed -> false
            event.nativeKeyEvent.repeatCount > 0 -> true
            else -> {
                handles.pendingFocusRestore = true
                val sound =
                    when (key) {
                        Key.DirectionLeft -> SoundEffectConstants.NAVIGATION_LEFT
                        Key.DirectionRight -> SoundEffectConstants.NAVIGATION_RIGHT
                        Key.DirectionUp -> SoundEffectConstants.NAVIGATION_UP
                        else -> SoundEffectConstants.NAVIGATION_DOWN
                    }
                if (hostView.isSoundEffectsEnabled) hostView.playSoundEffect(sound)
                commitDismiss(slot, state, direction, 0f, 0f)
                true
            }
        }
    }

    fun handleDragCancel(
        slot: DeckCardSlotInfo,
        state: ParchmentCardDeckState,
    ) {
        if (state.topIndex != slot.cardIndex) return
        if (reducedMotion) {
            state.clearDrag()
            return
        }
        handles.settle.launch(coroutineScope) {
            val motion = DeckSpringMotion(state.dragOffsetX, state.dragOffsetY, 0f, 0f, 0f, 0f)
            val completed =
                DeckSpringDriver.driveDeckSpring2D(state, slot.cardIndex, motion, handles.bounds, densityDpi)
            if (completed && state.topIndex == slot.cardIndex) {
                state.clearDrag()
            }
        }
    }

    fun handleDragRelease(
        slot: DeckCardSlotInfo,
        state: ParchmentCardDeckState,
        dismissThresholdFraction: Float,
        velocityX: Float,
        velocityY: Float,
    ) {
        if (state.topIndex != slot.cardIndex) return
        val bounds = handles.bounds
        val sample =
            DeckReleaseSample(
                state.dragOffsetX,
                state.dragOffsetY,
                velocityX,
                velocityY,
                bounds.widthPx,
                bounds.heightPx,
            )
        val commitDir = resolveDeckCommitDirection(sample, dismissThresholdFraction, allowedDirections)
        if (commitDir != null) {
            commitDismiss(slot, state, commitDir, velocityX, velocityY)
        } else if (reducedMotion) {
            state.clearDrag()
        } else {
            handles.settle.launch(coroutineScope) {
                val motion = DeckSpringMotion(state.dragOffsetX, state.dragOffsetY, 0f, 0f, velocityX, velocityY)
                val completed = DeckSpringDriver.driveDeckSpring2D(state, slot.cardIndex, motion, bounds, densityDpi)
                if (completed && state.topIndex == slot.cardIndex) {
                    state.clearDrag()
                }
            }
        }
    }

    fun commitDismiss(
        slot: DeckCardSlotInfo,
        state: ParchmentCardDeckState,
        direction: ParchmentCardSwipeDirection,
        velocityX: Float,
        velocityY: Float,
    ) {
        val expectedCardIndex = slot.cardIndex
        if (state.topIndex != expectedCardIndex) return
        if (reducedMotion) {
            state.dismiss(direction)
            onDismissedProvider()?.invoke(slot.cardIndex, slot.cardKey, direction)
            return
        }
        val bounds = handles.bounds
        val target =
            resolveDeckExitTarget(direction, state.dragOffsetX, state.dragOffsetY, bounds.widthPx, bounds.heightPx)
        val motion =
            DeckSpringMotion(state.dragOffsetX, state.dragOffsetY, target.first, target.second, velocityX, velocityY)
        handles.settle.launch(coroutineScope) {
            val completed = DeckSpringDriver.driveDeckSpring2D(state, expectedCardIndex, motion, bounds, densityDpi)
            if (completed && state.topIndex == expectedCardIndex) {
                state.dismiss(direction)
                onDismissedProvider()?.invoke(slot.cardIndex, slot.cardKey, direction)
            }
        }
    }
}

internal class DeckSpringMotion(
    @JvmField val startX: Float,
    @JvmField val startY: Float,
    @JvmField val targetX: Float,
    @JvmField val targetY: Float,
    @JvmField val velocityX: Float,
    @JvmField val velocityY: Float,
)
