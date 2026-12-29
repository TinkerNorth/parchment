// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.os.SystemClock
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import mobi.parchment.compose.lazy.internal.core.Disposal

private const val HASH_MULTIPLIER = 31
private const val DEFAULT_VIEWABILITY_MIN_FRACTION = 0.5f
private const val DEFAULT_VIEWABILITY_DWELL_MILLIS = 500L

/**
 * Lifecycle stage reported by [ParchmentViewabilityEvent].
 */
@Immutable
public enum class ParchmentViewabilityEventType {
    /** Item became visible at or above [ParchmentViewabilityConfig.minVisibleFraction]. */
    ENTERED,

    /**
     * Item remained continuously visible at or above [ParchmentViewabilityConfig.minVisibleFraction]
     * for at least [ParchmentViewabilityConfig.impressionDwellMillis].
     */
    IMPRESSION_COMMITTED,

    /**
     * Previously visible item fell below [ParchmentViewabilityConfig.minVisibleFraction], left the
     * viewport, or the tracker was disposed.
     */
    EXITED,
}

/**
 * Immutable viewability lifecycle transition emitted by [ParchmentViewabilityTracker].
 *
 * @property type lifecycle transition kind ([ParchmentViewabilityEventType])
 * @property index nonnegative item index at the time of the transition
 * @property key stable 64-bit item key
 * @property visibleFraction visible area fraction in `[0f, 1f]` at the time of the transition
 * @property dwellMillis nonnegative continuous dwell duration in milliseconds
 */
@Immutable
public class ParchmentViewabilityEvent(
    public val type: ParchmentViewabilityEventType,
    public val index: Int,
    public val key: Long,
    public val visibleFraction: Float,
    public val dwellMillis: Long,
) {
    init {
        require(index >= 0) { "index must be nonnegative." }
        require(visibleFraction.isFinite() && visibleFraction in 0f..1f) {
            "visibleFraction must be finite and within 0f..1f."
        }
        require(dwellMillis >= 0L) { "dwellMillis must be nonnegative." }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentViewabilityEvent) return false
        return type == other.type &&
            index == other.index &&
            key == other.key &&
            visibleFraction == other.visibleFraction &&
            dwellMillis == other.dwellMillis
    }

    override fun hashCode(): Int {
        var result = type.hashCode()
        result = HASH_MULTIPLIER * result + index
        result = HASH_MULTIPLIER * result + key.hashCode()
        result = HASH_MULTIPLIER * result + visibleFraction.hashCode()
        result = HASH_MULTIPLIER * result + dwellMillis.hashCode()
        return result
    }

    override fun toString(): String =
        "ParchmentViewabilityEvent(type=$type, index=$index, key=$key, " +
            "visibleFraction=$visibleFraction, dwellMillis=$dwellMillis)"
}

/**
 * Immutable threshold configuration governing [ParchmentViewabilityTracker].
 *
 * @property minVisibleFraction minimum visible item fraction in `(0f, 1f]` required to count as
 *   viewable
 * @property impressionDwellMillis nonnegative continuous dwell time in milliseconds before
 *   emitting [ParchmentViewabilityEventType.IMPRESSION_COMMITTED]
 */
@Immutable
public class ParchmentViewabilityConfig(
    public val minVisibleFraction: Float = DEFAULT_VIEWABILITY_MIN_FRACTION,
    public val impressionDwellMillis: Long = DEFAULT_VIEWABILITY_DWELL_MILLIS,
) {
    init {
        require(minVisibleFraction.isFinite() && minVisibleFraction > 0f && minVisibleFraction <= 1f) {
            "minVisibleFraction must be finite and within (0f, 1f]."
        }
        require(impressionDwellMillis >= 0L) { "impressionDwellMillis must be nonnegative." }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentViewabilityConfig) return false
        return minVisibleFraction == other.minVisibleFraction &&
            impressionDwellMillis == other.impressionDwellMillis
    }

    override fun hashCode(): Int {
        var result = minVisibleFraction.hashCode()
        result = HASH_MULTIPLIER * result + impressionDwellMillis.hashCode()
        return result
    }

    override fun toString(): String =
        "ParchmentViewabilityConfig(minVisibleFraction=$minVisibleFraction, " +
            "impressionDwellMillis=$impressionDwellMillis)"

    public companion object {
        /** Default viewability thresholds (`50%` visible for `500 ms`). */
        public val Default: ParchmentViewabilityConfig = ParchmentViewabilityConfig()
    }
}

private class TrackedViewabilityEntry(
    @JvmField var index: Int,
    @JvmField val enteredAtMillis: Long,
    @JvmField var lastFraction: Float,
    @JvmField var impressionCommitted: Boolean = false,
    @JvmField var seenInPass: Boolean = true,
)

/**
 * Stateful viewability and impression tracker observing [ParchmentLayoutInfo] snapshots without
 * triggering item recompositions during scroll.
 *
 * @param config visibility fraction and dwell thresholds ([ParchmentViewabilityConfig])
 */
@Stable
public class ParchmentViewabilityTracker(
    private val config: ParchmentViewabilityConfig = ParchmentViewabilityConfig.Default,
) {
    private val active = LinkedHashMap<Long, TrackedViewabilityEntry>()
    private var visibleKeysState: Set<Long> by mutableStateOf(emptySet())
    private var committedCountState: Int by mutableIntStateOf(0)

    /** Snapshot-backed immutable set of stable item keys currently meeting viewability thresholds. */
    public val visibleKeys: Set<Long>
        get() = visibleKeysState

    /** Snapshot-backed total count of [ParchmentViewabilityEventType.IMPRESSION_COMMITTED] events emitted. */
    public val committedImpressionCount: Int
        get() = committedCountState

    internal fun evaluateLayoutInfo(
        info: ParchmentLayoutInfo,
        nowMillis: Long,
        onEvent: (ParchmentViewabilityEvent) -> Unit,
    ): Long? {
        for (entry in active.values) {
            entry.seenInPass = false
            entry.lastFraction = 0f
        }
        val visible = info.visibleItemsInfo
        for (i in visible.indices) {
            val item = visible[i]
            val fraction = computeItemVisibleFraction(info, item)
            processVisibleItem(item, fraction, nowMillis, onEvent)
        }
        flushUnseenExits(nowMillis, onEvent)
        syncVisibleKeys()
        return nextDwellWakeupDelay(nowMillis)
    }

    internal fun evaluateDwell(
        nowMillis: Long,
        onEvent: (ParchmentViewabilityEvent) -> Unit,
    ): Long? {
        for ((key, entry) in active) {
            if (entry.impressionCommitted) continue
            val dwell = (nowMillis - entry.enteredAtMillis).coerceAtLeast(0L)
            if (dwell >= config.impressionDwellMillis) {
                entry.impressionCommitted = true
                committedCountState++
                onEvent(
                    ParchmentViewabilityEvent(
                        type = ParchmentViewabilityEventType.IMPRESSION_COMMITTED,
                        index = entry.index,
                        key = key,
                        visibleFraction = entry.lastFraction,
                        dwellMillis = dwell,
                    ),
                )
            }
        }
        return nextDwellWakeupDelay(nowMillis)
    }

    internal fun flushExits(
        nowMillis: Long,
        onEvent: (ParchmentViewabilityEvent) -> Unit,
    ) {
        if (active.isEmpty()) return
        for ((key, entry) in active) {
            val dwell = (nowMillis - entry.enteredAtMillis).coerceAtLeast(0L)
            onEvent(
                ParchmentViewabilityEvent(
                    type = ParchmentViewabilityEventType.EXITED,
                    index = entry.index,
                    key = key,
                    visibleFraction = 0f,
                    dwellMillis = dwell,
                ),
            )
        }
        active.clear()
        if (visibleKeysState.isNotEmpty()) {
            visibleKeysState = emptySet()
        }
    }

    private fun processVisibleItem(
        item: ParchmentItemInfo,
        fraction: Float,
        nowMillis: Long,
        onEvent: (ParchmentViewabilityEvent) -> Unit,
    ) {
        val existing = active[item.key]
        if (fraction < config.minVisibleFraction) {
            if (existing != null) {
                existing.index = item.index
                existing.lastFraction = fraction
            }
            return
        }
        if (existing == null) {
            val created = TrackedViewabilityEntry(item.index, nowMillis, fraction)
            active[item.key] = created
            onEvent(
                ParchmentViewabilityEvent(
                    type = ParchmentViewabilityEventType.ENTERED,
                    index = item.index,
                    key = item.key,
                    visibleFraction = fraction,
                    dwellMillis = 0L,
                ),
            )
            if (config.impressionDwellMillis == 0L) {
                created.impressionCommitted = true
                committedCountState++
                onEvent(
                    ParchmentViewabilityEvent(
                        type = ParchmentViewabilityEventType.IMPRESSION_COMMITTED,
                        index = item.index,
                        key = item.key,
                        visibleFraction = fraction,
                        dwellMillis = 0L,
                    ),
                )
            }
        } else {
            existing.seenInPass = true
            existing.index = item.index
            existing.lastFraction = fraction
            val dwell = (nowMillis - existing.enteredAtMillis).coerceAtLeast(0L)
            if (!existing.impressionCommitted && dwell >= config.impressionDwellMillis) {
                existing.impressionCommitted = true
                committedCountState++
                onEvent(
                    ParchmentViewabilityEvent(
                        type = ParchmentViewabilityEventType.IMPRESSION_COMMITTED,
                        index = item.index,
                        key = item.key,
                        visibleFraction = fraction,
                        dwellMillis = dwell,
                    ),
                )
            }
        }
    }

    private fun flushUnseenExits(
        nowMillis: Long,
        onEvent: (ParchmentViewabilityEvent) -> Unit,
    ) {
        val iterator = active.entries.iterator()
        while (iterator.hasNext()) {
            val mapEntry = iterator.next()
            val entry = mapEntry.value
            if (!entry.seenInPass) {
                val key = mapEntry.key
                iterator.remove()
                val dwell = (nowMillis - entry.enteredAtMillis).coerceAtLeast(0L)
                onEvent(
                    ParchmentViewabilityEvent(
                        type = ParchmentViewabilityEventType.EXITED,
                        index = entry.index,
                        key = key,
                        visibleFraction = entry.lastFraction,
                        dwellMillis = dwell,
                    ),
                )
            }
        }
    }

    private fun nextDwellWakeupDelay(nowMillis: Long): Long? {
        var soonest = Long.MAX_VALUE
        for (entry in active.values) {
            if (!entry.impressionCommitted) {
                val remaining = (entry.enteredAtMillis + config.impressionDwellMillis - nowMillis).coerceAtLeast(1L)
                if (remaining < soonest) soonest = remaining
            }
        }
        return if (soonest == Long.MAX_VALUE) null else soonest
    }

    private fun syncVisibleKeys() {
        val current = visibleKeysState
        val changed = current.size != active.size || !current.containsAll(active.keys)
        if (changed) {
            visibleKeysState = active.keys.toSet()
        }
    }
}

/**
 * Remembers a [ParchmentViewabilityTracker] observing [state] via `snapshotFlow` with exact dwell
 * wakeups and disposal exit flushing, incurring zero item recompositions during scroll.
 *
 * @param state [ParchmentState] whose [ParchmentState.layoutInfo] snapshots are observed
 * @param config visibility fraction and dwell thresholds ([ParchmentViewabilityConfig])
 * @param onEvent callback receiving [ParchmentViewabilityEvent] transitions
 * @return remembered [ParchmentViewabilityTracker]
 */
@Composable
public fun rememberParchmentViewabilityTracker(
    state: ParchmentState,
    config: ParchmentViewabilityConfig = ParchmentViewabilityConfig.Default,
    onEvent: (ParchmentViewabilityEvent) -> Unit,
): ParchmentViewabilityTracker {
    val tracker = remember(state, config) { ParchmentViewabilityTracker(config) }
    val latestOnEvent = rememberUpdatedState(onEvent)
    val isInspection = LocalInspectionMode.current

    if (!isInspection) {
        val lifecycleOwner = LocalLifecycleOwner.current
        val lifecycleStarted =
            remember(lifecycleOwner) {
                mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
            }
        val emit: (ParchmentViewabilityEvent) -> Unit = remember(latestOnEvent) { { latestOnEvent.value(it) } }

        LaunchedEffect(state, tracker, lifecycleStarted.value) {
            if (!lifecycleStarted.value) return@LaunchedEffect
            var dwellJob: Job? = null
            try {
                snapshotFlow { state.layoutInfo }.collect { info ->
                    dwellJob?.cancel()
                    val now = SystemClock.uptimeMillis()
                    val nextDelay = tracker.evaluateLayoutInfo(info, now, emit)
                    if (nextDelay != null) {
                        dwellJob = launch { runViewabilityDwellWakeups(tracker, nextDelay, emit) }
                    }
                }
            } finally {
                dwellJob?.cancel()
            }
        }

        DisposableEffect(state, lifecycleOwner, tracker) {
            val lifecycle = lifecycleOwner.lifecycle
            val started = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            lifecycleStarted.value = started
            if (!started) tracker.flushExits(SystemClock.uptimeMillis(), emit)
            val observer =
                LifecycleEventObserver { _, _ ->
                    val nextStarted = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
                    lifecycleStarted.value = nextStarted
                    if (!nextStarted) tracker.flushExits(SystemClock.uptimeMillis(), emit)
                }
            lifecycle.addObserver(observer)
            Disposal {
                lifecycle.removeObserver(observer)
                tracker.flushExits(SystemClock.uptimeMillis(), emit)
            }
        }
    }
    return tracker
}

internal fun computeItemVisibleFraction(
    info: ParchmentLayoutInfo,
    item: ParchmentItemInfo,
): Float {
    val viewportW = info.viewportSize.width
    val viewportH = info.viewportSize.height
    val itemW = item.size.width
    val itemH = item.size.height
    val validViewport = viewportW > 0 && viewportH > 0
    val validItem = itemW > 0 && itemH > 0
    if (!validViewport || !validItem) return 0f
    val visibleW = (minOf(item.offset.x + itemW, viewportW) - maxOf(item.offset.x, 0)).coerceAtLeast(0)
    val visibleH = (minOf(item.offset.y + itemH, viewportH) - maxOf(item.offset.y, 0)).coerceAtLeast(0)
    val visibleArea = visibleW.toLong() * visibleH.toLong()
    val totalArea = itemW.toLong() * itemH.toLong()
    return (visibleArea.toFloat() / totalArea.toFloat()).coerceIn(0f, 1f)
}

private suspend fun runViewabilityDwellWakeups(
    tracker: ParchmentViewabilityTracker,
    initialDelayMillis: Long,
    onEvent: (ParchmentViewabilityEvent) -> Unit,
) {
    var nextDelay: Long? = initialDelayMillis
    while (nextDelay != null) {
        delay(nextDelay)
        nextDelay = tracker.evaluateDwell(SystemClock.uptimeMillis(), onEvent)
    }
}
