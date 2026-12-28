// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.os.SystemClock
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

private const val HASH_MULTIPLIER = 31
private const val HALF = 0.5f
private const val MILLIS_PER_SECOND = 1_000f
private const val MIN_VELOCITY_DT_MILLIS = 8L
private const val MIN_SETTLE_RECHECK_MILLIS = 80L
private const val MAX_UPCOMING_LOOKAHEAD = 64
private const val DEFAULT_PLAYBACK_MIN_VISIBLE_FRACTION = 0.6f
private const val DEFAULT_PLAYBACK_TARGET_FOCUS_FRACTION = 0.5f
private const val DEFAULT_PLAYBACK_MAX_VELOCITY_PX_PER_SEC = 1_500f
private const val DEFAULT_PLAYBACK_DWELL_MILLIS = 150L
private const val DEFAULT_PLAYBACK_HYSTERESIS_FRACTION = 0.15f

/**
 * Immutable scoring, velocity, dwell, and hysteresis configuration for
 * [ParchmentPlaybackFocusState].
 *
 * @property minVisibleFraction minimum visible fraction in `(0f, 1f]` required for playback
 *   eligibility
 * @property targetFocusFraction normalized focal line along the main viewport axis in `[0f, 1f]`
 *   (`0.5f` for center, `0.33f` for upper-third feeds)
 * @property maxScrollVelocityPxPerSec maximum scroll speed in pixels per second above which active
 *   playback is suppressed to avoid decoder thrashing during fast flings
 * @property dwellMillis nonnegative stabilization delay in milliseconds before committing a focus
 *   handoff to a new candidate
 * @property hysteresisFraction normalized distance advantage in `[0f, 1f]` a challenger must beat
 *   the currently active item by before taking focus
 */
@Immutable
public class ParchmentPlaybackFocusConfig(
    public val minVisibleFraction: Float = DEFAULT_PLAYBACK_MIN_VISIBLE_FRACTION,
    public val targetFocusFraction: Float = DEFAULT_PLAYBACK_TARGET_FOCUS_FRACTION,
    public val maxScrollVelocityPxPerSec: Float = DEFAULT_PLAYBACK_MAX_VELOCITY_PX_PER_SEC,
    public val dwellMillis: Long = DEFAULT_PLAYBACK_DWELL_MILLIS,
    public val hysteresisFraction: Float = DEFAULT_PLAYBACK_HYSTERESIS_FRACTION,
) {
    init {
        require(minVisibleFraction.isFinite() && minVisibleFraction > 0f && minVisibleFraction <= 1f) {
            "minVisibleFraction must be finite and within (0f, 1f]."
        }
        require(targetFocusFraction.isFinite() && targetFocusFraction in 0f..1f) {
            "targetFocusFraction must be finite and within 0f..1f."
        }
        require(maxScrollVelocityPxPerSec.isFinite() && maxScrollVelocityPxPerSec > 0f) {
            "maxScrollVelocityPxPerSec must be finite and positive."
        }
        require(dwellMillis >= 0L) { "dwellMillis must be nonnegative." }
        require(hysteresisFraction.isFinite() && hysteresisFraction in 0f..1f) {
            "hysteresisFraction must be finite and within 0f..1f."
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentPlaybackFocusConfig) return false
        val fractionsMatch =
            minVisibleFraction == other.minVisibleFraction &&
                targetFocusFraction == other.targetFocusFraction &&
                hysteresisFraction == other.hysteresisFraction
        return fractionsMatch &&
            maxScrollVelocityPxPerSec == other.maxScrollVelocityPxPerSec &&
            dwellMillis == other.dwellMillis
    }

    override fun hashCode(): Int {
        var result = minVisibleFraction.hashCode()
        result = HASH_MULTIPLIER * result + targetFocusFraction.hashCode()
        result = HASH_MULTIPLIER * result + maxScrollVelocityPxPerSec.hashCode()
        result = HASH_MULTIPLIER * result + dwellMillis.hashCode()
        result = HASH_MULTIPLIER * result + hysteresisFraction.hashCode()
        return result
    }

    override fun toString(): String =
        "ParchmentPlaybackFocusConfig(minVisibleFraction=$minVisibleFraction, " +
            "targetFocusFraction=$targetFocusFraction, " +
            "maxScrollVelocityPxPerSec=$maxScrollVelocityPxPerSec, " +
            "dwellMillis=$dwellMillis, hysteresisFraction=$hysteresisFraction)"

    public companion object {
        /** Default autoplay focus configuration (`60%` visible, centered, `1500 px/s`, `150 ms`, `15%` hysteresis). */
        public val Default: ParchmentPlaybackFocusConfig = ParchmentPlaybackFocusConfig()
    }
}

private class PlaybackCandidate(
    val index: Int,
    val key: Long,
    val visibleFraction: Float,
    val normalizedDistance: Float,
)

private class PlaybackScanResult(
    val bestEligible: PlaybackCandidate?,
    val activeEligible: PlaybackCandidate?,
    val closestPlayable: PlaybackCandidate?,
)

/**
 * Snapshot-backed autoplay focus coordinator selecting a single active playable item and predicting
 * the upcoming playable item in the current scroll direction for pre-buffering.
 *
 * Cards observing `derivedStateOf { focusState.isActive(itemKey) }` only recompose the outgoing
 * and incoming cards on focus handoff.
 *
 * @param config scoring, velocity, dwell, and hysteresis settings ([ParchmentPlaybackFocusConfig])
 */
@Stable
public class ParchmentPlaybackFocusState(
    private val config: ParchmentPlaybackFocusConfig = ParchmentPlaybackFocusConfig.Default,
) {
    private var activePlaybackKeyState: Long? by mutableStateOf(null)
    private var activePlaybackIndexState: Int by mutableIntStateOf(-1)
    private var upcomingPlaybackKeyState: Long? by mutableStateOf(null)
    private var upcomingPlaybackIndexState: Int by mutableIntStateOf(-1)
    private var isScrollingTooFastState: Boolean by mutableStateOf(false)

    private var pendingCandidateKey: Long? = null
    private var pendingSinceMillis: Long = 0L
    private var layoutDirection: LayoutDirection = LayoutDirection.Ltr
    private var snapshot: ParchmentSnapshot? = null

    internal fun syncContext(
        layoutDirection: LayoutDirection,
        snapshot: ParchmentSnapshot?,
    ) {
        this.layoutDirection = layoutDirection
        this.snapshot = snapshot
    }

    /** Stable key of the currently focused autoplay item, or `null` when playback is idle. */
    public val activePlaybackKey: Long?
        get() = activePlaybackKeyState

    /** Index of the currently focused autoplay item, or `-1` when playback is idle. */
    public val activePlaybackIndex: Int
        get() = activePlaybackIndexState

    /** Stable key of the next playable item in the scroll travel direction, or `null` if none. */
    public val upcomingPlaybackKey: Long?
        get() = upcomingPlaybackKeyState

    /** Index of the next playable item in the scroll travel direction, or `-1` if none. */
    public val upcomingPlaybackIndex: Int
        get() = upcomingPlaybackIndexState

    /** `true` when scroll velocity exceeds [ParchmentPlaybackFocusConfig.maxScrollVelocityPxPerSec]. */
    public val isScrollingTooFast: Boolean
        get() = isScrollingTooFastState

    /**
     * Returns `true` when [key] is the currently active autoplay item.
     *
     * @param key stable 64-bit item key to test
     * @return `true` if [key] matches [activePlaybackKey]
     */
    public fun isActive(key: Long): Boolean = activePlaybackKeyState == key

    /** Clears active, upcoming, and pending focus immediately (for example on lifecycle pause). */
    internal fun clearFocus() {
        setActive(null, -1)
        setUpcoming(null, -1)
        isScrollingTooFastState = false
        pendingCandidateKey = null
        pendingSinceMillis = 0L
    }

    internal fun evaluate(
        info: ParchmentLayoutInfo,
        scrollVelocityPxPerSec: Float,
        scrollDirection: Int,
        nowMillis: Long,
        isPlayable: (index: Int, key: Long) -> Boolean,
    ): Long? {
        val safeVelocity = if (scrollVelocityPxPerSec.isFinite()) abs(scrollVelocityPxPerSec) else 0f
        val tooFast = safeVelocity > config.maxScrollVelocityPxPerSec
        isScrollingTooFastState = tooFast
        val viewportMain =
            if (info.orientation == Orientation.Vertical) info.viewportSize.height else info.viewportSize.width
        if (viewportMain <= 0 || info.visibleItemsInfo.isEmpty()) {
            setActive(null, -1)
            setUpcoming(null, -1)
            pendingCandidateKey = null
            return null
        }
        val scan = scanPlayableCandidates(info, viewportMain, isPlayable)
        val nextDelay =
            if (tooFast) {
                setActive(null, -1)
                pendingCandidateKey = null
                null
            } else {
                val desired = selectDesiredCandidate(scan)
                applyDwellTransition(desired, scan.activeEligible != null, nowMillis)
            }
        val anchorIndex =
            when {
                activePlaybackIndexState >= 0 -> activePlaybackIndexState
                scan.bestEligible != null -> scan.bestEligible.index
                scan.closestPlayable != null -> scan.closestPlayable.index
                else -> -1
            }
        updateUpcoming(info, anchorIndex, scrollDirection, isPlayable)
        return nextDelay
    }

    private fun scanPlayableCandidates(
        info: ParchmentLayoutInfo,
        viewportMain: Int,
        isPlayable: (index: Int, key: Long) -> Boolean,
    ): PlaybackScanResult {
        val vertical = info.orientation == Orientation.Vertical
        val mirrored = isEffectiveReverseScrolling(info.orientation, info.reverseLayout, layoutDirection)
        val effectiveFraction = if (mirrored) 1f - config.targetFocusFraction else config.targetFocusFraction
        val focusPoint = viewportMain.toFloat() * effectiveFraction
        val currentActiveKey = activePlaybackKeyState
        var bestEligible: PlaybackCandidate? = null
        var activeEligible: PlaybackCandidate? = null
        var closestPlayable: PlaybackCandidate? = null
        val visible = info.visibleItemsInfo
        for (i in visible.indices) {
            val item = visible[i]
            if (!isPlayable(item.index, item.key)) continue
            val fraction = computeItemVisibleFraction(info, item)
            val start = if (vertical) item.offset.y else item.offset.x
            val extent = if (vertical) item.size.height else item.size.width
            val center = start.toFloat() + extent.toFloat() * HALF
            val dist = abs(center - focusPoint) / viewportMain.toFloat()
            val candidate = PlaybackCandidate(item.index, item.key, fraction, dist)
            if (isBetterCandidate(candidate, closestPlayable)) {
                closestPlayable = candidate
            }
            if (fraction >= config.minVisibleFraction) {
                if (item.key == currentActiveKey) activeEligible = candidate
                if (isBetterCandidate(candidate, bestEligible)) bestEligible = candidate
            }
        }
        return PlaybackScanResult(bestEligible, activeEligible, closestPlayable)
    }

    private fun selectDesiredCandidate(scan: PlaybackScanResult): PlaybackCandidate? {
        val best = scan.bestEligible
        val current = scan.activeEligible
        return when {
            best == null -> null
            current == null || best.key == current.key -> best
            current.normalizedDistance - best.normalizedDistance > config.hysteresisFraction -> best
            else -> current
        }
    }

    private fun applyDwellTransition(
        desired: PlaybackCandidate?,
        currentActiveEligible: Boolean,
        nowMillis: Long,
    ): Long? {
        if (desired == null) {
            setActive(null, -1)
            pendingCandidateKey = null
            return null
        }
        return when {
            desired.key == activePlaybackKeyState -> {
                activePlaybackIndexState = desired.index
                pendingCandidateKey = null
                null
            }
            config.dwellMillis == 0L -> {
                setActive(desired.key, desired.index)
                pendingCandidateKey = null
                null
            }
            pendingCandidateKey != desired.key -> {
                if (!currentActiveEligible) setActive(null, -1)
                pendingCandidateKey = desired.key
                pendingSinceMillis = nowMillis
                config.dwellMillis
            }
            else -> {
                if (!currentActiveEligible) setActive(null, -1)
                val elapsed = (nowMillis - pendingSinceMillis).coerceAtLeast(0L)
                if (elapsed >= config.dwellMillis) {
                    setActive(desired.key, desired.index)
                    pendingCandidateKey = null
                    null
                } else {
                    (config.dwellMillis - elapsed).coerceAtLeast(1L)
                }
            }
        }
    }

    private fun updateUpcoming(
        info: ParchmentLayoutInfo,
        anchorIndex: Int,
        scrollDirection: Int,
        isPlayable: (index: Int, key: Long) -> Boolean,
    ) {
        if (anchorIndex < 0) {
            setUpcoming(null, -1)
            return
        }
        val forward = scrollDirection >= 0
        var chosen: ParchmentItemInfo? = null
        val visible = info.visibleItemsInfo
        for (i in visible.indices) {
            val item = visible[i]
            val matchesDirection = if (forward) item.index > anchorIndex else item.index < anchorIndex
            val closer =
                chosen == null ||
                    if (forward) item.index < chosen.index else item.index > chosen.index
            if (matchesDirection && closer && isPlayable(item.index, item.key)) {
                chosen = item
            }
        }
        if (chosen != null) {
            setUpcoming(chosen.key, chosen.index)
        } else {
            val foundIndex = scanOffscreenUpcomingIndex(info, anchorIndex, forward, snapshot, isPlayable)
            val snap = snapshot
            val foundKey =
                if (foundIndex >= 0 && snap != null && snap.itemCount == info.totalItemsCount) {
                    snap.idAt(foundIndex)
                } else {
                    null
                }
            setUpcoming(foundKey, foundIndex)
        }
    }

    private fun setActive(
        key: Long?,
        index: Int,
    ) {
        if (activePlaybackKeyState != key) activePlaybackKeyState = key
        if (activePlaybackIndexState != index) activePlaybackIndexState = index
    }

    private fun setUpcoming(
        key: Long?,
        index: Int,
    ) {
        if (upcomingPlaybackKeyState != key) upcomingPlaybackKeyState = key
        if (upcomingPlaybackIndexState != index) upcomingPlaybackIndexState = index
    }
}

/**
 * Remembers a lifecycle-aware [ParchmentPlaybackFocusState] bound to [state] that tracks scroll
 * velocity, focus hysteresis, dwell stabilization, and upcoming playable prediction without
 * recomposing unaffected feed items.
 *
 * Automatically clears active playback when the host lifecycle leaves `STARTED` (skipped during
 * IDE inspection mode).
 *
 * @param state [ParchmentState] whose [ParchmentState.layoutInfo] and scroll state are observed
 * @param config scoring, velocity, dwell, and hysteresis settings ([ParchmentPlaybackFocusConfig])
 * @param isPlayable predicate returning `true` for items eligible for autoplay focus
 * @return remembered [ParchmentPlaybackFocusState]
 */
@Composable
public fun rememberParchmentPlaybackFocusState(
    state: ParchmentState,
    config: ParchmentPlaybackFocusConfig = ParchmentPlaybackFocusConfig.Default,
    isPlayable: (index: Int, key: Long) -> Boolean = { _, _ -> true },
): ParchmentPlaybackFocusState {
    val focusState = remember(state, config) { ParchmentPlaybackFocusState(config) }
    val latestIsPlayable by rememberUpdatedState(isPlayable)
    val isInspection = LocalInspectionMode.current
    if (!isInspection) {
        PlaybackFocusEffects(state, focusState, config) { index, key -> latestIsPlayable(index, key) }
    }
    return focusState
}

@Composable
private fun PlaybackFocusEffects(
    state: ParchmentState,
    focusState: ParchmentPlaybackFocusState,
    config: ParchmentPlaybackFocusConfig,
    isPlayable: (index: Int, key: Long) -> Boolean,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val layoutDirection = LocalLayoutDirection.current
    var lifecycleStarted by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }

    DisposableEffect(lifecycleOwner, focusState) {
        val lifecycle = lifecycleOwner.lifecycle
        lifecycleStarted = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        if (!lifecycleStarted) {
            focusState.clearFocus()
        }
        val observer =
            LifecycleEventObserver { _, _ ->
                val started = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
                lifecycleStarted = started
                if (!started) {
                    focusState.clearFocus()
                }
            }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            focusState.clearFocus()
        }
    }

    LaunchedEffect(state, focusState, config, lifecycleStarted, layoutDirection) {
        if (!lifecycleStarted) {
            focusState.clearFocus()
            return@LaunchedEffect
        }
        runPlaybackFocusCollection(state, focusState, config, layoutDirection, isPlayable)
    }
}

internal class VelocitySampleTracker {
    private var lastOffset: Long? = null
    private var lastTimeMillis: Long = 0L
    private var lastVelocity: Float = 0f
    var lastDirection: Int = 1
        private set

    fun sample(
        currentOffset: Long,
        nowMillis: Long,
        scrolling: Boolean,
    ): Float {
        val prevOffset = lastOffset
        val deltaPx = if (prevOffset != null) currentOffset - prevOffset else 0L
        if (deltaPx != 0L) {
            lastDirection = if (deltaPx > 0L) 1 else -1
        }
        val dt = nowMillis - lastTimeMillis
        return when {
            !scrolling || prevOffset == null || dt < 0L -> {
                lastOffset = currentOffset
                lastTimeMillis = nowMillis
                lastVelocity = 0f
                0f
            }
            dt < MIN_VELOCITY_DT_MILLIS -> lastVelocity
            else -> {
                lastOffset = currentOffset
                lastTimeMillis = nowMillis
                val velocity =
                    if (deltaPx != 0L) {
                        deltaPx.toFloat() * MILLIS_PER_SECOND / dt.toFloat()
                    } else {
                        0f
                    }
                lastVelocity = velocity
                velocity
            }
        }
    }
}

private fun resolvePlaybackSnapshot(state: ParchmentState): ParchmentSnapshot? =
    when (val resolver = state.targetResolver) {
        is ListLayoutController -> resolver.currentProvider
        is GridLayoutController -> resolver.currentProvider
        is SpatialGridController -> resolver.currentProvider
        is PagerLayoutController -> resolver.currentProvider
        is PatternLayoutController -> resolver.currentProvider
        is CarouselLayoutController -> resolver.currentProvider
        is ParchmentSnapshot -> resolver
        else -> null
    }

private suspend fun runPlaybackFocusCollection(
    state: ParchmentState,
    focusState: ParchmentPlaybackFocusState,
    config: ParchmentPlaybackFocusConfig,
    layoutDirection: LayoutDirection,
    isPlayable: (index: Int, key: Long) -> Boolean,
) = coroutineScope {
    val tracker = VelocitySampleTracker()
    var wakeupJob: Job? = null
    snapshotFlow { state.layoutInfo to state.isScrollInProgress }.collect { (info, scrolling) ->
        wakeupJob?.cancel()
        val now = SystemClock.uptimeMillis()
        val velocity = tracker.sample(info.viewportStartOffset, now, scrolling)
        val direction = tracker.lastDirection
        focusState.syncContext(layoutDirection, resolvePlaybackSnapshot(state))
        val nextDelay = focusState.evaluate(info, velocity, direction, now, isPlayable)
        val scheduleDelay =
            nextDelay ?: if (focusState.isScrollingTooFast) {
                config.dwellMillis.coerceAtLeast(MIN_SETTLE_RECHECK_MILLIS)
            } else {
                null
            }
        if (scheduleDelay != null) {
            wakeupJob =
                launch {
                    runPlaybackFocusWakeup(state, focusState, scheduleDelay, direction, isPlayable)
                }
        }
    }
}

private suspend fun runPlaybackFocusWakeup(
    state: ParchmentState,
    focusState: ParchmentPlaybackFocusState,
    initialDelayMillis: Long,
    scrollDirection: Int,
    isPlayable: (index: Int, key: Long) -> Boolean,
) {
    var nextDelay: Long? = initialDelayMillis
    while (nextDelay != null) {
        delay(nextDelay)
        val now = SystemClock.uptimeMillis()
        nextDelay = focusState.evaluate(state.layoutInfo, 0f, scrollDirection, now, isPlayable)
    }
}

private fun scanOffscreenUpcomingIndex(
    info: ParchmentLayoutInfo,
    anchorIndex: Int,
    forward: Boolean,
    snapshot: ParchmentSnapshot?,
    isPlayable: (index: Int, key: Long) -> Boolean,
): Int {
    val total = info.totalItemsCount
    val hasKeys = snapshot != null && snapshot.itemCount == total
    val step = if (forward) 1 else -1
    var candidate = anchorIndex + step
    var scanned = 0
    var found = -1
    while (found < 0 && scanned < MAX_UPCOMING_LOOKAHEAD && candidate in 0 until total) {
        if (info.findVisibleItem(candidate) == null) {
            val key = if (hasKeys) snapshot.idAt(candidate) else -1L
            if (isPlayable(candidate, key)) {
                found = candidate
            }
        }
        candidate += step
        scanned++
    }
    return found
}

private fun isBetterCandidate(
    candidate: PlaybackCandidate,
    currentBest: PlaybackCandidate?,
): Boolean {
    if (currentBest == null) return true
    val closer = candidate.normalizedDistance < currentBest.normalizedDistance
    val tied = candidate.normalizedDistance == currentBest.normalizedDistance
    val moreVisible = tied && candidate.visibleFraction > currentBest.visibleFraction
    val earlierIndex =
        tied && candidate.visibleFraction == currentBest.visibleFraction && candidate.index < currentBest.index
    return closer || moreVisible || earlierIndex
}
