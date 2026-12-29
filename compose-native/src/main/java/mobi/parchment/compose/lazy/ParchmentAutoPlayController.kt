// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.KeyInputModifierNode
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private const val DEFAULT_AUTO_PLAY_INTERVAL_MS = 4_000L
private const val DEFAULT_AUTO_PLAY_RESUME_DELAY_MS = 1_500L
private const val NANOS_PER_MILLI = 1_000_000L
private const val FLAG_ENABLED = 1 shl 0
private const val FLAG_USER_PAUSED = 1 shl 1
internal const val FLAG_DRAG_PAUSED: Int = 1 shl 2
internal const val FLAG_EXT_FOCUS: Int = 1 shl 3
internal const val FLAG_SRC_FOCUS: Int = 1 shl 4
internal const val FLAG_FOCUS_COOLDOWN: Int = 1 shl 5
private const val FLAG_REDUCED_MOTION = 1 shl 6
internal const val FLAG_SPOKEN_A11Y: Int = 1 shl 7
internal const val FLAG_LIFECYCLE_ACTIVE: Int = 1 shl 8
private const val FLAG_STOPPED_END = 1 shl 9
private const val MASK_FOCUS_HELD = FLAG_EXT_FOCUS or FLAG_SRC_FOCUS
private const val MASK_FOCUS_PAUSED = MASK_FOCUS_HELD or FLAG_FOCUS_COOLDOWN
private const val MASK_ANY_PAUSE =
    FLAG_USER_PAUSED or FLAG_DRAG_PAUSED or MASK_FOCUS_PAUSED or FLAG_REDUCED_MOTION or FLAG_SPOKEN_A11Y or
        FLAG_STOPPED_END
private const val MASK_REQUIRED_ACTIVE = FLAG_ENABLED or FLAG_LIFECYCLE_ACTIVE

/**
 * Looping policy applied by [ParchmentAutoPlayController] when advancing past the last item.
 */
public enum class ParchmentAutoPlayLoopMode {
    /** Wraps from the final item back to index `0`. */
    WRAP,

    /** Reverses direction at both ends (`0 -> N-1 -> 0`). */
    PING_PONG,

    /** Stops auto-play upon reaching the final item. */
    STOP,
}

internal class AutoPlayStepResult(
    @JvmField val nextIndex: Int,
    @JvmField val nextDirection: Int,
    @JvmField val reachedStop: Boolean,
)

/**
 * Lifecycle-, drag-, and reduced-motion-aware auto-play controller for [LazyParchmentCarousel],
 * [LazyParchmentPager], and other [ParchmentState]-backed layouts.
 *
 * Exposes a frame-driven [progress] in `[0f, 1f]` backed by `mutableFloatStateOf` so draw-phase
 * progress indicators such as [ParchmentPageIndicator] (`SEGMENTED_BAR`) animate without
 * recomposing the carousel.
 *
 * @param state scroll state driven by this controller
 * @param intervalMillis positive duration in milliseconds between automatic page advances
 * @param enabled whether automatic advancement is initially enabled
 * @param loopMode boundary looping policy ([ParchmentAutoPlayLoopMode])
 * @param resumeDelayMillis nonnegative delay in milliseconds before resuming after a user drag ends
 */
@Stable
public class ParchmentAutoPlayController(
    private val state: ParchmentState,
    intervalMillis: Long = DEFAULT_AUTO_PLAY_INTERVAL_MS,
    enabled: Boolean = true,
    loopMode: ParchmentAutoPlayLoopMode = ParchmentAutoPlayLoopMode.WRAP,
    resumeDelayMillis: Long = DEFAULT_AUTO_PLAY_RESUME_DELAY_MS,
) {
    init {
        require(intervalMillis > 0L) { "intervalMillis must be positive." }
        require(resumeDelayMillis >= 0L) { "resumeDelayMillis must be nonnegative." }
    }

    private val progressState = mutableFloatStateOf(0f)
    private var intervalMillisState: Long by mutableLongStateOf(intervalMillis)
    private var resumeDelayMillisState: Long by mutableLongStateOf(resumeDelayMillis)
    private var loopModeState: ParchmentAutoPlayLoopMode by mutableStateOf(loopMode)
    private val flagsState = mutableIntStateOf(FLAG_LIFECYCLE_ACTIVE or if (enabled) FLAG_ENABLED else 0)
    private val programmaticDepthState = mutableIntStateOf(0)
    private val advanceEpochState = mutableIntStateOf(0)
    private val keyEpochState = mutableIntStateOf(0)

    private var direction: Int = 1
    private var boundScope: CoroutineScope? = null
    private var advanceJob: Job? = null

    /** Current normalized auto-play interval progress in `[0f, 1f]`. */
    public val progress: Float
        get() = progressState.floatValue

    /** Active duration in milliseconds between automatic page advances. */
    public val intervalMillis: Long
        get() = intervalMillisState

    /** Nonnegative cooldown in milliseconds waited after a user drag before resuming auto-play. */
    public val resumeDelayMillis: Long
        get() = resumeDelayMillisState

    /** Active boundary looping mode applied when advancing past the terminal item. */
    public val loopMode: ParchmentAutoPlayLoopMode
        get() = loopModeState

    internal val advanceEpoch: Int
        get() = advanceEpochState.intValue

    internal val keyInteractionEpoch: Int
        get() = keyEpochState.intValue

    internal val isFocusHeld: Boolean
        get() = (flagsState.intValue and MASK_FOCUS_HELD) != 0 || state.hasFocusedDescendant

    internal val isFocusPaused: Boolean
        get() = (flagsState.intValue and MASK_FOCUS_PAUSED) != 0 || state.hasFocusedDescendant

    /**
     * `true` whenever auto-play is paused by explicit [pause], [enabled] being `false`, active
     * user scroll/drag, Compose focus inside the host, D-pad interaction or resume cooldown,
     * TalkBack spoken accessibility / touch exploration, background lifecycle state, reduced
     * motion (`MotionDurationScale == 0f`), or reaching the end under
     * [ParchmentAutoPlayLoopMode.STOP].
     */
    public val isPaused: Boolean
        get() {
            val f = flagsState.intValue
            return (f and MASK_REQUIRED_ACTIVE) != MASK_REQUIRED_ACTIVE ||
                (f and MASK_ANY_PAUSE) != 0 ||
                state.hasFocusedDescendant
        }

    internal val isDragPaused: Boolean
        get() = (flagsState.intValue and FLAG_DRAG_PAUSED) != 0

    internal val isAdvancingProgrammatically: Boolean
        get() = programmaticDepthState.intValue > 0

    /** Pauses automatic advancement until [resume] or [togglePaused] is called. */
    public fun pause() {
        setFlag(FLAG_USER_PAUSED, active = true, cancelJob = true)
    }

    /** Resumes automatic advancement when permitted by lifecycle, drag, and reduced-motion state. */
    public fun resume() {
        flagsState.intValue = flagsState.intValue and (FLAG_USER_PAUSED or FLAG_STOPPED_END).inv()
    }

    /** Toggles manual pause state between paused and active. */
    public fun togglePaused() {
        if ((flagsState.intValue and (FLAG_USER_PAUSED or FLAG_STOPPED_END)) != 0) {
            resume()
        } else {
            pause()
        }
    }

    /** Immediately resets interval [progress] and advances to the next page per [loopMode]. */
    public fun advanceNow() {
        val step = resolveNextAutoPlayStep(state, loopModeState, direction)
        if (step == null) {
            progressState.floatValue = 0f
            return
        }
        direction = step.nextDirection
        advanceEpochState.intValue++
        if (step.reachedStop) {
            setFlag(FLAG_STOPPED_END, active = true, cancelJob = false)
            progressState.floatValue = 1f
        } else {
            setFlag(FLAG_STOPPED_END, active = false, cancelJob = false)
            progressState.floatValue = 0f
            advanceJob?.cancel()
            advanceJob =
                boundScope?.launch {
                    programmaticDepthState.intValue++
                    try {
                        state.animateScrollToItem(step.nextIndex)
                    } finally {
                        programmaticDepthState.intValue = (programmaticDepthState.intValue - 1).coerceAtLeast(0)
                    }
                }
        }
    }

    internal fun syncConfig(
        intervalMillis: Long,
        enabled: Boolean,
        loopMode: ParchmentAutoPlayLoopMode,
        resumeDelayMillis: Long,
        reducedMotion: Boolean,
    ) {
        require(intervalMillis > 0L) { "intervalMillis must be positive." }
        require(resumeDelayMillis >= 0L) { "resumeDelayMillis must be nonnegative." }
        intervalMillisState = intervalMillis
        if (loopModeState != loopMode) {
            loopModeState = loopMode
            setFlag(FLAG_STOPPED_END, active = false, cancelJob = false)
            if (loopMode != ParchmentAutoPlayLoopMode.PING_PONG) {
                direction = 1
            }
        }
        resumeDelayMillisState = resumeDelayMillis
        var next = flagsState.intValue
        next = if (enabled) next or FLAG_ENABLED else next and FLAG_ENABLED.inv()
        next = if (reducedMotion) next or FLAG_REDUCED_MOTION else next and FLAG_REDUCED_MOTION.inv()
        flagsState.intValue = next
    }

    internal fun setFlag(
        mask: Int,
        active: Boolean,
        cancelJob: Boolean,
        resetProgress: Boolean = false,
    ) {
        if (resetProgress && active) progressState.floatValue = 0f
        val current = flagsState.intValue
        flagsState.intValue = if (active) current or mask else current and mask.inv()
        if (cancelJob) {
            advanceJob?.cancel()
            advanceJob = null
        }
    }

    internal fun notifyKeyInteraction() {
        keyEpochState.intValue++
        setFlag(FLAG_FOCUS_COOLDOWN, active = true, cancelJob = true, resetProgress = true)
    }

    internal fun bindScope(scope: CoroutineScope?) {
        boundScope = scope
        if (scope == null) {
            advanceJob?.cancel()
            advanceJob = null
        }
    }

    internal suspend fun runAutoPlayLoop() {
        advanceJob?.join()
        while (!isPaused) {
            val count = state.currentItemCount()
            if (count <= 1) {
                progressState.floatValue = 0f
                snapshotFlow { state.currentItemCount() }.first { it > 1 }
            }
            val completed =
                tickAutoPlayInterval(
                    intervalMillis = intervalMillisState,
                    isPaused = { isPaused },
                    onProgress = { fraction -> progressState.floatValue = fraction.coerceIn(0f, 1f) },
                )
            if (completed && !isPaused) {
                val advanced = advanceSingleStep()
                if (!advanced) break
            }
        }
    }

    internal suspend fun advanceSingleStep(): Boolean {
        val step = resolveNextAutoPlayStep(state, loopModeState, direction)
        if (step == null) {
            progressState.floatValue = 0f
            return false
        }
        direction = step.nextDirection
        return if (step.reachedStop) {
            setFlag(FLAG_STOPPED_END, active = true, cancelJob = false)
            progressState.floatValue = 1f
            false
        } else {
            progressState.floatValue = 0f
            programmaticDepthState.intValue++
            try {
                state.animateScrollToItem(step.nextIndex)
            } finally {
                programmaticDepthState.intValue = (programmaticDepthState.intValue - 1).coerceAtLeast(0)
            }
            true
        }
    }
}

private fun resolveNextAutoPlayStep(
    state: ParchmentState,
    loopMode: ParchmentAutoPlayLoopMode,
    direction: Int,
): AutoPlayStepResult? {
    val rawCount = state.currentItemCount()
    val reachableCount = resolveAutoPlayReachableCount(state, rawCount)
    if (reachableCount <= 1) return null
    val current = resolveActiveAutoPlayIndex(state).coerceIn(0, reachableCount - 1)
    val step = computeNextAutoPlayStep(current, reachableCount, loopMode, direction)
    val resolver = state.targetResolver
    val max = state.scrollEngine.maximum
    val clampedForward =
        !step.reachedStop &&
            step.nextIndex > current &&
            resolver != null &&
            max > 0L &&
            state.scrollOffsetPixels >= max &&
            resolver.scrollOffsetForItem(step.nextIndex, 0)?.coerceIn(0L, max) == state.scrollOffsetPixels
    return if (clampedForward) {
        computeNextAutoPlayStep(current, current + 1, loopMode, direction)
    } else {
        step
    }
}

/**
 * Remembers a lifecycle-, drag-, and reduced-motion-safe [ParchmentAutoPlayController] bound to
 * [state].
 *
 * Automatically pauses during active user drag gestures (waiting [resumeDelayMillis] after release),
 * when the host lifecycle leaves `STARTED`, or when `MotionDurationScale == 0f` (reduced motion).
 *
 * @param state hoistable [ParchmentState] to advance automatically
 * @param intervalMillis positive duration in milliseconds between page advances
 * @param enabled whether auto-play is enabled
 * @param loopMode boundary looping policy ([ParchmentAutoPlayLoopMode])
 * @param resumeDelayMillis nonnegative delay in milliseconds after user drag ends before resuming
 * @return remembered [ParchmentAutoPlayController]
 */
@Composable
public fun rememberParchmentAutoPlayController(
    state: ParchmentState,
    intervalMillis: Long = DEFAULT_AUTO_PLAY_INTERVAL_MS,
    enabled: Boolean = true,
    loopMode: ParchmentAutoPlayLoopMode = ParchmentAutoPlayLoopMode.WRAP,
    resumeDelayMillis: Long = DEFAULT_AUTO_PLAY_RESUME_DELAY_MS,
): ParchmentAutoPlayController {
    require(intervalMillis > 0L) { "intervalMillis must be positive." }
    require(resumeDelayMillis >= 0L) { "resumeDelayMillis must be nonnegative." }

    val coroutineScope = rememberCoroutineScope()
    val isInspection = LocalInspectionMode.current
    val motionScale = coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
    val reducedMotion = isInspection || motionScale == 0f
    val controller =
        remember(state) {
            ParchmentAutoPlayController(
                state = state,
                intervalMillis = intervalMillis,
                enabled = enabled,
                loopMode = loopMode,
                resumeDelayMillis = resumeDelayMillis,
            )
        }
    SideEffect {
        controller.syncConfig(intervalMillis, enabled, loopMode, resumeDelayMillis, reducedMotion)
    }
    AutoPlayEffects(state, controller, coroutineScope, isInspection)
    return controller
}

@Composable
private fun AutoPlayEffects(
    state: ParchmentState,
    controller: ParchmentAutoPlayController,
    coroutineScope: CoroutineScope,
    isInspection: Boolean,
) {
    val isDragged by state.interactionSource.collectIsDraggedAsState()
    val isSourceFocused by state.interactionSource.collectIsFocusedAsState()
    val userScrolling = isDragged || (state.isScrollInProgress && !controller.isAdvancingProgrammatically)
    SideEffect {
        controller.setFlag(FLAG_SRC_FOCUS, active = isSourceFocused, cancelJob = isSourceFocused, resetProgress = true)
    }
    DisposableEffect(controller, coroutineScope) {
        controller.bindScope(coroutineScope)
        onDispose { controller.bindScope(null) }
    }
    if (!isInspection) {
        val lifecycleOwner = LocalLifecycleOwner.current
        val context = LocalContext.current
        DisposableEffect(lifecycleOwner, context, controller) {
            val lifecycle = lifecycleOwner.lifecycle
            val syncLifecycle = {
                val active = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
                controller.setFlag(FLAG_LIFECYCLE_ACTIVE, active = active, cancelJob = !active)
            }
            syncLifecycle()
            val observer = LifecycleEventObserver { _, _ -> syncLifecycle() }
            lifecycle.addObserver(observer)
            val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
            val syncA11y = {
                val active = isSpokenAccessibilityActive(am)
                controller.setFlag(FLAG_SPOKEN_A11Y, active = active, cancelJob = active)
            }
            syncA11y()
            val touchListener =
                AccessibilityManager.TouchExplorationStateChangeListener { _ -> syncA11y() }
            val stateListener =
                AccessibilityManager.AccessibilityStateChangeListener { _ -> syncA11y() }
            am?.addTouchExplorationStateChangeListener(touchListener)
            am?.addAccessibilityStateChangeListener(stateListener)
            onDispose {
                lifecycle.removeObserver(observer)
                am?.removeTouchExplorationStateChangeListener(touchListener)
                am?.removeAccessibilityStateChangeListener(stateListener)
                controller.setFlag(FLAG_SPOKEN_A11Y, active = false, cancelJob = false)
            }
        }
    }
    AutoPlayInteractionEffects(state, controller, userScrolling)
    LaunchedEffect(
        controller,
        controller.isPaused,
        controller.intervalMillis,
        controller.loopMode,
        controller.advanceEpoch,
    ) {
        if (!controller.isPaused) {
            controller.runAutoPlayLoop()
        }
    }
}

@Composable
private fun AutoPlayInteractionEffects(
    state: ParchmentState,
    controller: ParchmentAutoPlayController,
    userScrolling: Boolean,
) {
    LaunchedEffect(controller, userScrolling) {
        if (userScrolling) {
            controller.setFlag(FLAG_DRAG_PAUSED, active = true, cancelJob = true, resetProgress = true)
        } else if (controller.isDragPaused) {
            val waitMs = controller.resumeDelayMillis
            if (waitMs > 0L) delay(waitMs)
            controller.setFlag(FLAG_DRAG_PAUSED, active = false, cancelJob = false)
        }
    }

    val focusHeld = controller.isFocusHeld
    val keyEpoch = controller.keyInteractionEpoch + state.keyInteractionEpoch
    var seenKeyEpoch by remember(controller) { mutableIntStateOf(keyEpoch) }
    LaunchedEffect(controller, focusHeld, keyEpoch) {
        val keyTriggered = keyEpoch != seenKeyEpoch
        seenKeyEpoch = keyEpoch
        if (focusHeld) {
            controller.setFlag(FLAG_FOCUS_COOLDOWN, active = true, cancelJob = true, resetProgress = true)
        } else if (controller.isFocusPaused || keyTriggered) {
            controller.setFlag(FLAG_FOCUS_COOLDOWN, active = true, cancelJob = true, resetProgress = true)
            val waitMs = controller.resumeDelayMillis
            if (waitMs > 0L) delay(waitMs)
            controller.setFlag(FLAG_FOCUS_COOLDOWN, active = false, cancelJob = false)
        }
    }
}

/**
 * Pauses [controller] immediately whenever this modifier or any of its descendants holds Compose
 * focus, and resets [controller]'s resume cooldown timer on D-pad or keyboard navigation key
 * presses so auto-play never advances slides out from under an Android TV viewer.
 *
 * Note that native Parchment lazy hosts ([LazyParchmentCarousel], [LazyParchmentPager],
 * [LazyParchmentList], and others) already hook focus and D-pad pause automatically through their
 * shared [ParchmentState]; use this modifier when attaching external controls or custom containers
 * to the same [controller].
 *
 * @param controller auto-play controller to pause on focus and reset on D-pad interaction
 * @return modified [Modifier] attaching focus and key-interaction observers
 */
public fun Modifier.parchmentAutoPlayFocusPause(controller: ParchmentAutoPlayController): Modifier =
    this.then(AutoPlayFocusPauseElement(controller))

internal fun isSpokenAccessibilityActive(manager: AccessibilityManager?): Boolean {
    if (manager == null) return false
    val spokenFlag = AccessibilityServiceInfo.FEEDBACK_SPOKEN
    return manager.isTouchExplorationEnabled ||
        (manager.isEnabled && manager.getEnabledAccessibilityServiceList(spokenFlag).isNotEmpty())
}

private class AutoPlayFocusPauseElement(
    private val controller: ParchmentAutoPlayController,
) : ModifierNodeElement<AutoPlayFocusPauseNode>() {
    override fun create(): AutoPlayFocusPauseNode = AutoPlayFocusPauseNode(controller)

    override fun update(node: AutoPlayFocusPauseNode) {
        node.updateController(controller)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "parchmentAutoPlayFocusPause"
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        return other is AutoPlayFocusPauseElement && controller === other.controller
    }

    override fun hashCode(): Int = controller.hashCode()
}

private class AutoPlayFocusPauseNode(
    private var controller: ParchmentAutoPlayController,
) : Modifier.Node(),
    FocusEventModifierNode,
    KeyInputModifierNode {
    private var isFocused: Boolean = false

    fun updateController(next: ParchmentAutoPlayController) {
        if (controller !== next) {
            if (isFocused) {
                controller.setFlag(FLAG_EXT_FOCUS, active = false, cancelJob = false)
                next.setFlag(FLAG_EXT_FOCUS, active = true, cancelJob = true, resetProgress = true)
            }
            controller = next
        }
    }

    override fun onFocusEvent(focusState: FocusState) {
        val focused = focusState.isFocused || focusState.hasFocus
        if (isFocused != focused) {
            isFocused = focused
            controller.setFlag(FLAG_EXT_FOCUS, active = focused, cancelJob = focused, resetProgress = focused)
        }
    }

    override fun onPreKeyEvent(event: KeyEvent): Boolean {
        if (event.type == KeyEventType.KeyDown && isAutoPlayInteractionKey(event.key)) {
            controller.notifyKeyInteraction()
        }
        return false
    }

    override fun onKeyEvent(event: KeyEvent): Boolean = false

    override fun onDetach() {
        if (isFocused) {
            isFocused = false
            controller.setFlag(FLAG_EXT_FOCUS, active = false, cancelJob = false)
        }
    }
}

internal fun computeNextAutoPlayStep(
    currentIndex: Int,
    itemCount: Int,
    loopMode: ParchmentAutoPlayLoopMode,
    direction: Int,
): AutoPlayStepResult {
    if (itemCount <= 1) return AutoPlayStepResult(nextIndex = 0, nextDirection = 1, reachedStop = true)
    val bounded = currentIndex.coerceIn(0, itemCount - 1)
    return when (loopMode) {
        ParchmentAutoPlayLoopMode.WRAP ->
            AutoPlayStepResult(nextIndex = (bounded + 1) % itemCount, nextDirection = 1, reachedStop = false)
        ParchmentAutoPlayLoopMode.PING_PONG -> {
            val dir = if (direction < 0) -1 else 1
            val candidate = bounded + dir
            when {
                candidate >= itemCount -> AutoPlayStepResult(bounded - 1, nextDirection = -1, reachedStop = false)
                candidate < 0 -> AutoPlayStepResult(bounded + 1, nextDirection = 1, reachedStop = false)
                else -> AutoPlayStepResult(candidate, nextDirection = dir, reachedStop = false)
            }
        }
        ParchmentAutoPlayLoopMode.STOP ->
            if (bounded >= itemCount - 1) {
                AutoPlayStepResult(bounded, nextDirection = 1, reachedStop = true)
            } else {
                AutoPlayStepResult(bounded + 1, nextDirection = 1, reachedStop = false)
            }
    }
}

internal fun resolveAutoPlayReachableCount(
    state: ParchmentState,
    itemCount: Int,
): Int {
    if (itemCount <= 1) return itemCount
    val surface = (state.targetResolver as? CarouselLayoutController)?.currentSurface
    return if (surface != null && surface.step > 0 && !surface.isCircular) {
        val max = surface.maxScroll
        if (max <= 0L) {
            1
        } else {
            minOf(itemCount.toLong(), (max - 1L) / surface.step.toLong() + 2L).toInt()
        }
    } else {
        itemCount
    }
}

internal fun resolveActiveAutoPlayIndex(state: ParchmentState): Int {
    val info = state.layoutInfo
    val visible = info.visibleItemsInfo
    if (visible.isEmpty()) return state.firstVisibleItemIndex.coerceAtLeast(0)
    val vertical = info.orientation == Orientation.Vertical
    val viewportMain = if (vertical) info.viewportSize.height else info.viewportSize.width
    var bestIndex = visible[0].index
    var bestOverlap = -1
    for (item in visible) {
        val start = if (vertical) item.offset.y else item.offset.x
        val extent = if (vertical) item.size.height else item.size.width
        val overlap =
            if (viewportMain > 0) {
                (minOf(start + extent, viewportMain) - maxOf(start, 0)).coerceAtLeast(0)
            } else {
                extent
            }
        if (overlap > bestOverlap) {
            bestOverlap = overlap
            bestIndex = item.index
        }
    }
    return bestIndex
}

private suspend fun tickAutoPlayInterval(
    intervalMillis: Long,
    isPaused: () -> Boolean,
    onProgress: (Float) -> Unit,
): Boolean {
    val intervalNanos = intervalMillis.coerceAtMost(Long.MAX_VALUE / NANOS_PER_MILLI) * NANOS_PER_MILLI
    if (intervalNanos <= 0L) return true
    onProgress(0f)
    var lastFrameNanos = withFrameNanos { it }
    var elapsedNanos = 0L
    while (!isPaused() && elapsedNanos < intervalNanos) {
        val frameNanos = withFrameNanos { it }
        val delta = (frameNanos - lastFrameNanos).coerceAtLeast(0L)
        lastFrameNanos = frameNanos
        elapsedNanos += delta
        val fraction = (elapsedNanos.toDouble() / intervalNanos.toDouble()).toFloat().coerceIn(0f, 1f)
        onProgress(fraction)
    }
    return !isPaused() && elapsedNanos >= intervalNanos
}
