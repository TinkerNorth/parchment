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
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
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
 * @property preferFocusedItem whether a visible playable item holding Compose focus (such as
 *   Android TV D-pad focus reported via [Modifier.parchmentPlaybackFocusTarget] or
 *   [ParchmentPlaybackFocusState.reportFocusedItem]) takes priority over viewport-center distance
 */
@Immutable
public class ParchmentPlaybackFocusConfig(
    public val minVisibleFraction: Float = DEFAULT_PLAYBACK_MIN_VISIBLE_FRACTION,
    public val targetFocusFraction: Float = DEFAULT_PLAYBACK_TARGET_FOCUS_FRACTION,
    public val maxScrollVelocityPxPerSec: Float = DEFAULT_PLAYBACK_MAX_VELOCITY_PX_PER_SEC,
    public val dwellMillis: Long = DEFAULT_PLAYBACK_DWELL_MILLIS,
    public val hysteresisFraction: Float = DEFAULT_PLAYBACK_HYSTERESIS_FRACTION,
    public val preferFocusedItem: Boolean = true,
) {
    /**
     * Binary-compatibility constructor for callers compiled before [preferFocusedItem] was added.
     *
     * @param minVisibleFraction minimum visible fraction in `(0f, 1f]`
     * @param targetFocusFraction normalized focal line along the main viewport axis in `[0f, 1f]`
     * @param maxScrollVelocityPxPerSec maximum scroll speed in pixels per second
     * @param dwellMillis nonnegative stabilization delay in milliseconds
     * @param hysteresisFraction normalized distance advantage in `[0f, 1f]`
     */
    @Deprecated(
        message = "Binary compatibility constructor for callers compiled before preferFocusedItem was added.",
        level = DeprecationLevel.HIDDEN,
    )
    public constructor(
        minVisibleFraction: Float = DEFAULT_PLAYBACK_MIN_VISIBLE_FRACTION,
        targetFocusFraction: Float = DEFAULT_PLAYBACK_TARGET_FOCUS_FRACTION,
        maxScrollVelocityPxPerSec: Float = DEFAULT_PLAYBACK_MAX_VELOCITY_PX_PER_SEC,
        dwellMillis: Long = DEFAULT_PLAYBACK_DWELL_MILLIS,
        hysteresisFraction: Float = DEFAULT_PLAYBACK_HYSTERESIS_FRACTION,
    ) : this(
        minVisibleFraction = minVisibleFraction,
        targetFocusFraction = targetFocusFraction,
        maxScrollVelocityPxPerSec = maxScrollVelocityPxPerSec,
        dwellMillis = dwellMillis,
        hysteresisFraction = hysteresisFraction,
        preferFocusedItem = true,
    )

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
            dwellMillis == other.dwellMillis &&
            preferFocusedItem == other.preferFocusedItem
    }

    override fun hashCode(): Int {
        var result = minVisibleFraction.hashCode()
        result = HASH_MULTIPLIER * result + targetFocusFraction.hashCode()
        result = HASH_MULTIPLIER * result + maxScrollVelocityPxPerSec.hashCode()
        result = HASH_MULTIPLIER * result + dwellMillis.hashCode()
        result = HASH_MULTIPLIER * result + hysteresisFraction.hashCode()
        return HASH_MULTIPLIER * result + preferFocusedItem.hashCode()
    }

    override fun toString(): String =
        "ParchmentPlaybackFocusConfig(minVisibleFraction=$minVisibleFraction, " +
            "targetFocusFraction=$targetFocusFraction, " +
            "maxScrollVelocityPxPerSec=$maxScrollVelocityPxPerSec, " +
            "dwellMillis=$dwellMillis, hysteresisFraction=$hysteresisFraction, " +
            "preferFocusedItem=$preferFocusedItem)"

    public companion object {
        /** Default autoplay focus configuration (`60%` visible, centered, `1500 px/s`, `150 ms`, `15%` hysteresis). */
        public val Default: ParchmentPlaybackFocusConfig = ParchmentPlaybackFocusConfig()
    }
}

private class PlaybackCandidate(
    @JvmField val index: Int,
    @JvmField val key: Long,
    @JvmField val visibleFraction: Float,
    @JvmField val normalizedDistance: Float,
)

private class PlaybackScanResult(
    @JvmField val bestEligible: PlaybackCandidate?,
    @JvmField val activeEligible: PlaybackCandidate?,
    @JvmField val closestPlayable: PlaybackCandidate?,
    @JvmField val focusedPlayable: PlaybackCandidate?,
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
    private var focusedItemIndex: Int = -1
    private var focusedItemKey: Long? = null
    private var focusTravelDirection: Int = 0
    internal var focusRevision: Int by mutableIntStateOf(0)
        private set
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

    /**
     * Reports that the item at [index] with stable [key] currently holds Compose focus (for
     * example via Android TV D-pad or keyboard traversal).
     *
     * When [ParchmentPlaybackFocusConfig.preferFocusedItem] is `true`, a visible playable focused
     * item takes playback priority (still respecting [ParchmentPlaybackFocusConfig.dwellMillis] to
     * avoid decoder thrashing during rapid D-pad holds) and updates [upcomingPlaybackKey] in the
     * D-pad travel direction. Passing a negative [index] or `null` [key] clears the focused target.
     *
     * @param index zero-based item index, or negative to clear focus
     * @param key stable 64-bit item key, or `null` to clear focus
     */
    public fun reportFocusedItem(
        index: Int,
        key: Long?,
    ) {
        if (index < 0 || key == null) {
            if (focusedItemKey != null || focusedItemIndex >= 0) {
                focusedItemIndex = -1
                focusedItemKey = null
                focusRevision++
            }
            return
        }
        val previousIndex = focusedItemIndex
        if (previousIndex >= 0 && index != previousIndex) {
            focusTravelDirection = if (index > previousIndex) 1 else -1
        }
        if (focusedItemIndex != index || focusedItemKey != key) {
            focusedItemIndex = index
            focusedItemKey = key
            focusRevision++
        }
    }

    /**
     * Clears the reported Compose focus target if it currently matches [key].
     *
     * Safe to invoke from outgoing items during focus transitions because a newer focus target
     * with a different key is left untouched.
     *
     * @param key stable 64-bit key of the item losing focus
     */
    public fun clearFocusedItem(key: Long) {
        if (focusedItemKey == key) {
            focusedItemKey = null
            focusedItemIndex = -1
            focusRevision++
        }
    }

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
        val preferredFocusKey = if (config.preferFocusedItem) focusedItemKey else null
        val scan =
            scanPlayableCandidates(
                info = info,
                config = config,
                layoutDirection = layoutDirection,
                currentActiveKey = activePlaybackKeyState,
                preferredFocusKey = preferredFocusKey,
                isPlayable = isPlayable,
            )
        val focused = scan.focusedPlayable
        val nextDelay =
            if (tooFast) {
                setActive(null, -1)
                pendingCandidateKey = null
                null
            } else {
                val desired = focused ?: selectDesiredPlaybackCandidate(scan, config.hysteresisFraction)
                applyDwellTransition(desired, scan.activeEligible != null, nowMillis)
            }
        val anchorIndex =
            scan.focusedPlayable?.index
                ?: activePlaybackIndexState.takeIf { it >= 0 }
                ?: scan.bestEligible?.index
                ?: scan.closestPlayable?.index
                ?: -1
        val effectiveDirection =
            if (focused != null && focusTravelDirection != 0) focusTravelDirection else scrollDirection
        updateUpcoming(info, anchorIndex, effectiveDirection, isPlayable)
        return nextDelay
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

    @JvmField var lastDirection: Int = 1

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
    snapshotFlow {
        val scrollingBit = if (state.isScrollInProgress) 1 else 0
        state.layoutInfo to (scrollingBit or (focusState.focusRevision shl 1))
    }.collect { (info, packed) ->
        val scrolling = (packed and 1) != 0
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

/**
 * Reports Compose focus changes on this playable item to [focusState] without recomposing the
 * item, enabling Android TV D-pad focus-driven video/audio playback with dwell stabilization and
 * directional pre-buffering.
 *
 * @param focusState hoisted [ParchmentPlaybackFocusState] coordinating active playback
 * @param index zero-based item index within the layout
 * @param key stable 64-bit item key
 * @return modified [Modifier] attaching the playback focus target observer node
 */
public fun Modifier.parchmentPlaybackFocusTarget(
    focusState: ParchmentPlaybackFocusState,
    index: Int,
    key: Long,
): Modifier {
    require(index >= 0) { "index must be nonnegative." }
    return this.then(PlaybackFocusTargetElement(focusState, index, key))
}

private class PlaybackFocusTargetElement(
    private val focusState: ParchmentPlaybackFocusState,
    private val index: Int,
    private val key: Long,
) : ModifierNodeElement<PlaybackFocusTargetNode>() {
    override fun create(): PlaybackFocusTargetNode = PlaybackFocusTargetNode(focusState, index, key)

    override fun update(node: PlaybackFocusTargetNode) {
        node.updateTarget(focusState, index, key)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "parchmentPlaybackFocusTarget"
        properties["index"] = index
        properties["key"] = key
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        return other is PlaybackFocusTargetElement &&
            focusState === other.focusState &&
            index == other.index &&
            key == other.key
    }

    override fun hashCode(): Int {
        var result = focusState.hashCode()
        result = HASH_MULTIPLIER * result + index
        return HASH_MULTIPLIER * result + key.hashCode()
    }
}

private class PlaybackFocusTargetNode(
    private var playbackFocusState: ParchmentPlaybackFocusState,
    private var index: Int,
    private var key: Long,
) : Modifier.Node(),
    FocusEventModifierNode {
    private var isFocused: Boolean = false

    fun updateTarget(
        nextState: ParchmentPlaybackFocusState,
        nextIndex: Int,
        nextKey: Long,
    ) {
        val stateOrKeyChanged = playbackFocusState !== nextState || key != nextKey
        val indexChanged = index != nextIndex
        if (isFocused && stateOrKeyChanged) {
            playbackFocusState.clearFocusedItem(key)
        }
        playbackFocusState = nextState
        index = nextIndex
        key = nextKey
        if (isFocused && (stateOrKeyChanged || indexChanged)) {
            playbackFocusState.reportFocusedItem(index, key)
        }
    }

    override fun onFocusEvent(focusState: FocusState) {
        val focused = focusState.isFocused || focusState.hasFocus
        if (focused) {
            isFocused = true
            playbackFocusState.reportFocusedItem(index, key)
        } else if (isFocused) {
            isFocused = false
            playbackFocusState.clearFocusedItem(key)
        }
    }

    override fun onDetach() {
        if (isFocused) {
            isFocused = false
            playbackFocusState.clearFocusedItem(key)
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

@Suppress("LongParameterList")
private fun scanPlayableCandidates(
    info: ParchmentLayoutInfo,
    config: ParchmentPlaybackFocusConfig,
    layoutDirection: LayoutDirection,
    currentActiveKey: Long?,
    preferredFocusKey: Long?,
    isPlayable: (index: Int, key: Long) -> Boolean,
): PlaybackScanResult {
    val vertical = info.orientation == Orientation.Vertical
    val viewportMain = if (vertical) info.viewportSize.height else info.viewportSize.width
    val mirrored = isEffectiveReverseScrolling(info.orientation, info.reverseLayout, layoutDirection)
    val effectiveFraction = if (mirrored) 1f - config.targetFocusFraction else config.targetFocusFraction
    val focusPoint = viewportMain.toFloat() * effectiveFraction
    var bestEligible: PlaybackCandidate? = null
    var activeEligible: PlaybackCandidate? = null
    var closestPlayable: PlaybackCandidate? = null
    var focusedPlayable: PlaybackCandidate? = null
    val visible = info.visibleItemsInfo
    for (i in visible.indices) {
        val item = visible[i]
        if (!isPlayable(item.index, item.key)) continue
        val fraction = computeItemVisibleFraction(info, item)
        val start = if (vertical) item.offset.y else item.offset.x
        val extent = if (vertical) item.size.height else item.size.width
        val dist = abs(start.toFloat() + extent.toFloat() * HALF - focusPoint) / viewportMain.toFloat()
        val candidate = PlaybackCandidate(item.index, item.key, fraction, dist)
        if (isBetterPlaybackCandidate(candidate, closestPlayable)) closestPlayable = candidate
        if (item.key == preferredFocusKey && fraction > 0f) {
            focusedPlayable = candidate
        }
        if (fraction >= config.minVisibleFraction) {
            if (item.key == currentActiveKey) activeEligible = candidate
            if (isBetterPlaybackCandidate(candidate, bestEligible)) bestEligible = candidate
        }
    }
    return PlaybackScanResult(bestEligible, activeEligible, closestPlayable, focusedPlayable)
}

private fun selectDesiredPlaybackCandidate(
    scan: PlaybackScanResult,
    hysteresisFraction: Float,
): PlaybackCandidate? {
    val best = scan.bestEligible
    val current = scan.activeEligible
    return when {
        best == null -> null
        current == null || best.key == current.key -> best
        current.normalizedDistance - best.normalizedDistance > hysteresisFraction -> best
        else -> current
    }
}

private fun isBetterPlaybackCandidate(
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
