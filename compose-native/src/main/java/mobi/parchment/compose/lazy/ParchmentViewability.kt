// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.os.SystemClock
import androidx.collection.MutableLongObjectMap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalInspectionMode

private const val HASH_MULTIPLIER = 31
private const val DEFAULT_VIEWABILITY_MIN_FRACTION = 0.5f
private const val DEFAULT_VIEWABILITY_DWELL_MILLIS = 500L
private const val MAX_LINEAR_KEYS = 32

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

/** Owns one small window of keys in the active map's iteration order. */
private class VisibleKeys(
    active: MutableLongObjectMap<TrackedViewabilityEntry>,
) : AbstractSet<Long>() {
    private val keys = LongArray(active.size)

    init {
        var index = 0
        active.forEachKey { keys[index++] = it }
    }

    override val size: Int
        get() = keys.size

    override fun iterator(): Iterator<Long> = keys.iterator()

    override fun contains(element: Long): Boolean = element in keys

    // Compose compares successive snapshots structurally. Keep this comparison on primitive keys.
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is VisibleKeys) return super.equals(other)
        return size == other.size && other.keys.all { it in keys }
    }

    override fun hashCode(): Int = keys.sumOf { it.hashCode() }
}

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
    private val active = MutableLongObjectMap<TrackedViewabilityEntry>()
    private var activeKeysDirty = false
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
    ): Long {
        active.forEachValue { entry ->
            entry.seenInPass = false
            entry.lastFraction = 0f
        }
        val visible = info.visibleItemsInfo
        for (i in visible.indices) {
            val item = visible[i]
            val fraction = computeItemVisibleFraction(info, item)
            val existing = active[item.key]
            if (existing != null) {
                existing.index = item.index
                existing.lastFraction = fraction
                if (fraction >= config.minVisibleFraction) existing.seenInPass = true
            } else if (fraction >= config.minVisibleFraction) {
                active[item.key] = TrackedViewabilityEntry(item.index, nowMillis, fraction)
                activeKeysDirty = true
                val event = ParchmentViewabilityEventType.ENTERED
                onEvent(ParchmentViewabilityEvent(event, item.index, item.key, fraction, 0L))
            }
        }
        active.removeIf { key, entry ->
            if (!entry.seenInPass) {
                activeKeysDirty = true
                onEvent(entry.exit(key, entry.lastFraction, nowMillis))
            }
            !entry.seenInPass
        }
        if (activeKeysDirty) {
            visibleKeysState =
                when {
                    active.isEmpty() -> emptySet()
                    active.size <= MAX_LINEAR_KEYS -> VisibleKeys(active)
                    else -> buildSet(active.size) { active.forEachKey { add(it) } }
                }
            activeKeysDirty = false
        }
        return evaluateDwell(nowMillis, onEvent)
    }

    internal fun evaluateDwell(
        nowMillis: Long,
        onEvent: (ParchmentViewabilityEvent) -> Unit,
    ): Long {
        var soonest = NO_DEADLINE
        active.forEach { key, entry ->
            if (!entry.impressionCommitted) {
                val dwell = (nowMillis - entry.enteredAtMillis).coerceAtLeast(0L)
                val remaining = config.impressionDwellMillis - dwell
                if (remaining <= 0L) {
                    entry.impressionCommitted = true
                    committedCountState++
                    onEvent(
                        ParchmentViewabilityEvent(
                            ParchmentViewabilityEventType.IMPRESSION_COMMITTED,
                            entry.index,
                            key,
                            entry.lastFraction,
                            dwell,
                        ),
                    )
                } else if (soonest == NO_DEADLINE || remaining < soonest) {
                    soonest = remaining
                }
            }
        }
        return soonest
    }

    internal fun flushExits(
        nowMillis: Long,
        onEvent: (ParchmentViewabilityEvent) -> Unit,
    ) {
        if (active.isEmpty()) return
        active.forEach { key, entry -> onEvent(entry.exit(key, 0f, nowMillis)) }
        active.clear()
        visibleKeysState = emptySet()
        activeKeysDirty = false
    }

    private fun TrackedViewabilityEntry.exit(
        key: Long,
        fraction: Float,
        nowMillis: Long,
    ): ParchmentViewabilityEvent =
        ParchmentViewabilityEvent(
            ParchmentViewabilityEventType.EXITED,
            index,
            key,
            fraction,
            (nowMillis - enteredAtMillis).coerceAtLeast(0L),
        )
}

/**
 * Remembers a [ParchmentViewabilityTracker] observing applied layouts of [state] with exact dwell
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
    if (!LocalInspectionMode.current) {
        val emit: (ParchmentViewabilityEvent) -> Unit = remember(latestOnEvent) { { latestOnEvent.value(it) } }
        DwellEffect(
            state = state,
            sample = remember(tracker) { DwellSample { info, now -> tracker.evaluateLayoutInfo(info, now, emit) } },
            onStop = { tracker.flushExits(SystemClock.uptimeMillis(), emit) },
        )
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
