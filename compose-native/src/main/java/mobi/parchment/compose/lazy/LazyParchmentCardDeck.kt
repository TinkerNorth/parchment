// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import mobi.parchment.widget.adapterview.ScrollPhysicsSurface
import kotlin.coroutines.coroutineContext
import kotlin.math.abs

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
private const val DECK_TOP_SHADOW_ELEVATION_DP = 10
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

    /** Adds a single card with optional stable [key] and [contentType]. */
    public fun item(
        key: Long? = null,
        contentType: Any? = null,
        content: @Composable () -> Unit,
    ) {
        collector.item(key = key, contentType = contentType) { content() }
    }

    /** Adds [count] indexed cards with optional stable [key] and [contentType] providers. */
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

    /** Binds an immutable [snapshot] providing O(1) stable-ID lookup for deck cards. */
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

/** Convenience overload adding all elements of [items] to [ParchmentCardDeckScope]. */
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

/** Convenience overload adding all elements of [items] with their ordinal indices. */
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
 * `visibleDepth + 1` cards, drives zero-recomposition 2D drag peels with torque tilt and real-time
 * underlying stack reveal, settles flings and snap-backs through Parchment's critically-damped
 * [ScrollPhysicsSurface] spring, supports tap-to-focus on background cards, respects reduced
 * motion, and exposes TalkBack custom accessibility actions.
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
    val deckBounds = remember { DeckBoundsHolder() }
    val settleHandle = remember { DeckSettleHandle() }
    DisposableEffect(settleHandle) { onDispose { settleHandle.cancel() } }

    val provider = providerState.value
    state.syncItemCount(provider.itemCount)
    val top = state.topIndex
    val visibleCount = computeDeckVisibleCount(top, provider.itemCount, visibleDepth)
    val offsetStepPx = with(density) { offsetStep.toPx() }
    val topShadowPx = with(density) { DECK_TOP_SHADOW_ELEVATION_DP.dp.toPx() }
    val visualConfig =
        DeckVisualConfig(visibleDepth, scaleStep, offsetStepPx, fanRotationDeg, dismissThresholdFraction, topShadowPx)
    val runtime =
        DeckGestureRuntime(
            allowedDirections,
            { latestOnDismissed.value },
            coroutineScope,
            density.density * DEFAULT_SNAP_DENSITY_DPI,
            reducedMotion,
            DeckRuntimeHandles(deckBounds, settleHandle),
        )
    Box(modifier = modifier.onSizeChanged { deckBounds.update(it.width, it.height) }, propagateMinConstraints = true) {
        for (depth in (visibleCount - 1) downTo 0) {
            val cardIndex = top + depth
            val cardKey = provider.idAt(cardIndex)
            key(cardKey) {
                val slot = DeckCardSlotInfo(cardIndex, cardKey, depth, visibleCount)
                DeckCardSlot(slot, provider, state, visualConfig, runtime)
            }
        }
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
    val slotModifier =
        Modifier
            .zIndex((slot.visibleCount - slot.depth).toFloat())
            .deckCardGesture(slot, state, visualConfig, runtime)
            .deckCardLayer(slot, state, visualConfig, runtime.reducedMotion)
            .semantics {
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
    if (slot.depth == 0) {
        pointerInput(slot.cardIndex, slot.cardKey, runtime.allowedDirections, config.dismissThresholdFraction) {
            val tracker = VelocityTracker()
            detectDragGestures(
                onDragStart = {
                    runtime.handles.settle.cancel()
                    tracker.resetTracking()
                },
                onDragCancel = { runtime.handleDragCancel(state) },
                onDragEnd = {
                    val velocity = tracker.calculateVelocity()
                    runtime.handleDragRelease(slot, state, config.dismissThresholdFraction, velocity.x, velocity.y)
                },
                onDrag = { change, dragAmount ->
                    change.consume()
                    tracker.addPosition(change.uptimeMillis, change.position)
                    val bounds = runtime.handles.bounds
                    state.updateDrag(
                        offsetX = state.dragOffsetX + dragAmount.x,
                        offsetY = state.dragOffsetY + dragAmount.y,
                        deckWidthPx = bounds.widthPx,
                        deckHeightPx = bounds.heightPx,
                    )
                },
            )
        }
    } else {
        pointerInput(slot.cardIndex) {
            detectTapGestures(onTap = { state.bringToFront(slot.cardIndex) })
        }
    }

private fun Modifier.deckCardLayer(
    slot: DeckCardSlotInfo,
    state: ParchmentCardDeckState,
    config: DeckVisualConfig,
    reducedMotion: Boolean,
): Modifier =
    this
        .graphicsLayer {
            val dragFraction = maxOf(abs(state.swipeProgressX), abs(state.swipeProgressY)).coerceIn(0f, 1f)
            if (slot.depth == 0) {
                translationX = if (reducedMotion) 0f else state.dragOffsetX
                translationY = if (reducedMotion) 0f else state.dragOffsetY
                rotationZ = if (reducedMotion) 0f else state.swipeProgressX * DECK_DRAG_TORQUE_DEG
                scaleX = 1f
                scaleY = 1f
                alpha = 1f
                shadowElevation = config.topShadowPx
            } else {
                val effectiveDepth = (slot.depth.toFloat() - dragFraction).coerceAtLeast(0f)
                val depthLimit = config.visibleDepth.toFloat()
                val scale = (1f - effectiveDepth * config.scaleStep).coerceAtLeast(MIN_CARD_DECK_SCALE)
                scaleX = scale
                scaleY = scale
                translationX = 0f
                translationY = effectiveDepth * config.offsetStepPx
                val fanSign = if ((slot.cardIndex and 1) == 0) 1f else -1f
                rotationZ = if (reducedMotion) 0f else fanSign * effectiveDepth * config.fanRotationDeg
                alpha = if (slot.depth < config.visibleDepth) 1f else dragFraction
                shadowElevation = (config.topShadowPx * (1f - effectiveDepth / depthLimit)).coerceAtLeast(0f)
            }
        }.drawWithContent {
            drawContent()
            if (slot.depth > 0) {
                val dragFraction = maxOf(abs(state.swipeProgressX), abs(state.swipeProgressY)).coerceIn(0f, 1f)
                val effectiveDepth = (slot.depth.toFloat() - dragFraction).coerceAtLeast(0f)
                val ratio = (effectiveDepth / config.visibleDepth.toFloat()).coerceIn(0f, 1f)
                val dim = ratio * DECK_CARD_MAX_DIM_ALPHA
                if (dim > 0f) {
                    drawRect(color = Color.Black, alpha = dim)
                }
            }
        }

private suspend fun driveDeckSpring2D(
    state: ParchmentCardDeckState,
    motion: DeckSpringMotion,
    bounds: DeckBoundsHolder,
    densityDpi: Float,
) {
    val motionScale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
    val hasClock = coroutineContext[MonotonicFrameClock] != null
    if (motionScale == 0f || !hasClock) {
        state.updateDrag(motion.targetX, motion.targetY, bounds.widthPx, bounds.heightPx)
        return
    }
    val physicsX = ScrollPhysicsSurface()
    val physicsY = ScrollPhysicsSurface()
    val deltaX = (motion.targetX - motion.startX).toDouble()
    val deltaY = (motion.targetY - motion.startY).toDouble()
    val omegaX = physicsX.chooseSnapOmega(deltaX, motion.velocityX.toDouble(), densityDpi)
    val omegaY = physicsY.chooseSnapOmega(deltaY, motion.velocityY.toDouble(), densityDpi)
    var started = false
    while (!started || !physicsX.isFinished() || !physicsY.isFinished()) {
        val frameNanos = withFrameNanos { it }
        if (!started) {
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
            started = true
        }
        val activeX = physicsX.step(frameNanos)
        val activeY = physicsY.step(frameNanos)
        val nextX = physicsX.currentOffset().toFloat()
        val nextY = physicsY.currentOffset().toFloat()
        state.updateDrag(nextX, nextY, bounds.widthPx, bounds.heightPx)
        if (!activeX && !activeY) break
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
            actions.add(
                CustomAccessibilityAction(entry.second) {
                    state.dismiss(dir)
                    onDismissed?.invoke(slot.cardIndex, slot.cardKey, dir)
                    true
                },
            )
        }
    }
    if (state.canUndo) {
        actions.add(CustomAccessibilityAction(ACTION_UNDO) { state.undo() })
    }
    return actions
}

internal class DeckCardSlotInfo(
    val cardIndex: Int,
    val cardKey: Long,
    val depth: Int,
    val visibleCount: Int,
)

private class DeckVisualConfig(
    val visibleDepth: Int,
    val scaleStep: Float,
    val offsetStepPx: Float,
    val fanRotationDeg: Float,
    val dismissThresholdFraction: Float,
    val topShadowPx: Float,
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

private class DeckBoundsHolder(
    var widthPx: Float = 1f,
    var heightPx: Float = 1f,
) {
    fun update(
        width: Int,
        height: Int,
    ) {
        widthPx = width.toFloat().coerceAtLeast(1f)
        heightPx = height.toFloat().coerceAtLeast(1f)
    }
}

private class DeckSettleHandle {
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

private class DeckRuntimeHandles(
    val bounds: DeckBoundsHolder,
    val settle: DeckSettleHandle,
)

private class DeckGestureRuntime(
    val allowedDirections: Set<ParchmentCardSwipeDirection>,
    val onDismissedProvider: () -> ((Int, Long, ParchmentCardSwipeDirection) -> Unit)?,
    val coroutineScope: CoroutineScope,
    val densityDpi: Float,
    val reducedMotion: Boolean,
    val handles: DeckRuntimeHandles,
) {
    fun handleDragCancel(state: ParchmentCardDeckState) {
        if (reducedMotion) {
            state.clearDrag()
            return
        }
        handles.settle.launch(coroutineScope) {
            val motion = DeckSpringMotion(state.dragOffsetX, state.dragOffsetY, 0f, 0f, 0f, 0f)
            driveDeckSpring2D(state, motion, handles.bounds, densityDpi)
            state.clearDrag()
        }
    }

    fun handleDragRelease(
        slot: DeckCardSlotInfo,
        state: ParchmentCardDeckState,
        dismissThresholdFraction: Float,
        velocityX: Float,
        velocityY: Float,
    ) {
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
                driveDeckSpring2D(state, motion, bounds, densityDpi)
                state.clearDrag()
            }
        }
    }

    private fun commitDismiss(
        slot: DeckCardSlotInfo,
        state: ParchmentCardDeckState,
        direction: ParchmentCardSwipeDirection,
        velocityX: Float,
        velocityY: Float,
    ) {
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
            driveDeckSpring2D(state, motion, bounds, densityDpi)
            state.dismiss(direction)
            onDismissedProvider()?.invoke(slot.cardIndex, slot.cardKey, direction)
        }
    }
}

private class DeckSpringMotion(
    val startX: Float,
    val startY: Float,
    val targetX: Float,
    val targetY: Float,
    val velocityX: Float,
    val velocityY: Float,
)
