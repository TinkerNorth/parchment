// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.interaction.collectIsDraggedAsState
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
import androidx.compose.ui.MotionDurationScale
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
    val nextIndex: Int,
    val nextDirection: Int,
    val reachedStop: Boolean,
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
    private var enabledState: Boolean by mutableStateOf(enabled)
    private var userPaused: Boolean by mutableStateOf(false)
    private var dragPaused: Boolean by mutableStateOf(false)
    private var reducedMotionPaused: Boolean by mutableStateOf(false)
    private val touchExplorationState = mutableStateOf(false)
    private var lifecycleActive: Boolean by mutableStateOf(true)
    private var stoppedAtEnd: Boolean by mutableStateOf(false)
    private val programmaticDepthState = mutableIntStateOf(0)
    internal var advanceEpoch: Int by mutableIntStateOf(0)
        private set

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

    private val isBlockedByEnvironment: Boolean
        get() = !enabledState || reducedMotionPaused || touchExplorationPaused || !lifecycleActive

    private val isBlockedByInteraction: Boolean
        get() = userPaused || dragPaused || stoppedAtEnd

    /**
     * `true` whenever auto-play is paused by explicit [pause], [enabled] being `false`, active
     * user scroll/drag or resume cooldown, TalkBack touch exploration, background lifecycle state,
     * reduced motion (`MotionDurationScale == 0f`), or reaching the end under
     * [ParchmentAutoPlayLoopMode.STOP].
     */
    public val isPaused: Boolean
        get() = isBlockedByEnvironment || isBlockedByInteraction

    internal val isDragPaused: Boolean
        get() = dragPaused

    internal val isAdvancingProgrammatically: Boolean
        get() = programmaticDepthState.intValue > 0

    /** Pauses automatic advancement until [resume] or [togglePaused] is called. */
    public fun pause() {
        userPaused = true
        advanceJob?.cancel()
        advanceJob = null
    }

    /** Resumes automatic advancement when permitted by lifecycle, drag, and reduced-motion state. */
    public fun resume() {
        userPaused = false
        stoppedAtEnd = false
    }

    /** Toggles manual pause state between paused and active. */
    public fun togglePaused() {
        if (userPaused || stoppedAtEnd) {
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
        advanceEpoch++
        if (step.reachedStop) {
            stoppedAtEnd = true
            progressState.floatValue = 1f
        } else {
            stoppedAtEnd = false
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
        enabledState = enabled
        if (loopModeState != loopMode) {
            loopModeState = loopMode
            stoppedAtEnd = false
            if (loopMode != ParchmentAutoPlayLoopMode.PING_PONG) {
                direction = 1
            }
        }
        resumeDelayMillisState = resumeDelayMillis
        reducedMotionPaused = reducedMotion
    }

    internal fun setDragPaused(paused: Boolean) {
        dragPaused = paused
        if (paused) {
            progressState.floatValue = 0f
            advanceJob?.cancel()
            advanceJob = null
        }
    }

    internal var touchExplorationPaused: Boolean
        get() = touchExplorationState.value
        set(paused) {
            touchExplorationState.value = paused
            if (paused) {
                advanceJob?.cancel()
                advanceJob = null
            }
        }

    internal fun setLifecycleActive(active: Boolean) {
        lifecycleActive = active
        if (!active) {
            advanceJob?.cancel()
            advanceJob = null
        }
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
            stoppedAtEnd = true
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
    val userScrolling = isDragged || (state.isScrollInProgress && !controller.isAdvancingProgrammatically)

    DisposableEffect(controller, coroutineScope) {
        controller.bindScope(coroutineScope)
        onDispose { controller.bindScope(null) }
    }

    if (!isInspection) {
        val lifecycleOwner = LocalLifecycleOwner.current
        val context = LocalContext.current
        DisposableEffect(lifecycleOwner, context, controller) {
            val lifecycle = lifecycleOwner.lifecycle
            controller.setLifecycleActive(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
            val observer =
                LifecycleEventObserver { _, _ ->
                    controller.setLifecycleActive(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
                }
            lifecycle.addObserver(observer)
            val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
            controller.touchExplorationPaused = am?.isTouchExplorationEnabled == true
            val a11yListener =
                am?.let { manager ->
                    AccessibilityManager
                        .TouchExplorationStateChangeListener { enabled ->
                            controller.touchExplorationPaused = enabled
                        }.also(manager::addTouchExplorationStateChangeListener)
                }
            onDispose {
                lifecycle.removeObserver(observer)
                if (am != null && a11yListener != null) {
                    am.removeTouchExplorationStateChangeListener(a11yListener)
                }
                controller.touchExplorationPaused = false
            }
        }
    }

    LaunchedEffect(controller, userScrolling) {
        if (userScrolling) {
            controller.setDragPaused(true)
        } else if (controller.isDragPaused) {
            val waitMs = controller.resumeDelayMillis
            if (waitMs > 0L) {
                delay(waitMs)
            }
            controller.setDragPaused(false)
        }
    }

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
