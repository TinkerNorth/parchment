// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.os.SystemClock
import androidx.collection.MutableLongObjectMap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalInspectionMode
import mobi.parchment.compose.lazy.internal.core.DwellEffect
import mobi.parchment.compose.lazy.internal.core.DwellLayouts
import mobi.parchment.compose.lazy.internal.core.DwellSample
import mobi.parchment.compose.lazy.internal.core.NO_DEADLINE
import mobi.parchment.compose.lazy.internal.core.numericHash

private const val HASH_MULTIPLIER = 31
private const val DEFAULT_VIEWABILITY_MIN_FRACTION = 0.5f
private const val DEFAULT_VIEWABILITY_DWELL_MILLIS = 500L
private const val MIN_COMPACT_KEYS = 4
private const val MAX_LINEAR_KEYS = 32
private const val KEY_BITS = 5
private const val KEY_MASK = (1L shl KEY_BITS) - 1
private const val KEYS_PER_WORD = Long.SIZE_BITS / KEY_BITS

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
        result = HASH_MULTIPLIER * result + visibleFraction.numericHash()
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
    @JvmField var enteredAtMillis: Long,
    @JvmField var lastFraction: Float,
    @JvmField var impressionCommitted: Boolean = false,
    @JvmField var seenInPass: Boolean = true,
)

/** A pair of longs holds up to 24 five-bit offsets in the active map's iteration order. */
private class PackedKeys(
    private val origin: Long,
    active: MutableLongObjectMap<TrackedViewabilityEntry>,
) : VisibleKeys() {
    private val first: Long
    private val second: Long
    private val membership: Int

    init {
        var low = 0L
        var high = 0L
        var bits = 0
        var index = 0
        active.forEachKey { key ->
            val offset = key - origin
            bits = bits or (1 shl offset.toInt())
            if (index < KEYS_PER_WORD) {
                low = low or (offset shl (index * KEY_BITS))
            } else {
                high = high or (offset shl ((index - KEYS_PER_WORD) * KEY_BITS))
            }
            index++
        }
        first = low
        second = high
        membership = bits
    }

    override val size: Int
        get() = membership.countOneBits()

    override fun keyAt(index: Int): Long {
        val inFirstWord = index < KEYS_PER_WORD
        val word = if (inFirstWord) first else second
        val slot = if (inFirstWord) index else index - KEYS_PER_WORD
        val shift = slot * KEY_BITS
        return origin + ((word ushr shift) and KEY_MASK)
    }

    override fun hasKey(element: Long): Boolean {
        val offset = element - origin
        return offset in 0L..KEY_MASK && membership and (1 shl offset.toInt()) != 0
    }
}

private fun visibleKeys(active: MutableLongObjectMap<TrackedViewabilityEntry>): Set<Long> {
    var anchor = 0L
    var fits = active.size >= MIN_COMPACT_KEYS
    var first = true
    var lowest = 0
    var highest = 0
    active.forEachKey { key ->
        if (first) {
            first = false
            anchor = key
        }
        // Only use a difference that round-trips exactly, including across the Long boundary.
        val offset = key - anchor
        if (offset != offset.toByte().toLong()) fits = false
        lowest = minOf(lowest, offset.toInt())
        highest = maxOf(highest, offset.toInt())
    }
    return if (fits && active.size <= KEYS_PER_WORD * 2 && highest - lowest <= KEY_MASK) {
        PackedKeys(anchor + lowest, active)
    } else {
        ArrayKeys(anchor, fits, active)
    }
}

private class ArrayKeys(
    private val origin: Long,
    fits: Boolean,
    active: MutableLongObjectMap<TrackedViewabilityEntry>,
) : VisibleKeys() {
    private val offsets: ByteArray?
    private val keys: LongArray?

    init {
        var index = 0
        if (fits) {
            keys = null
            offsets = ByteArray(active.size)
            active.forEachKey { offsets[index++] = (it - origin).toByte() }
        } else {
            offsets = null
            keys = LongArray(active.size)
            active.forEachKey { keys[index++] = it }
        }
    }

    override val size: Int
        get() = offsets?.size ?: checkNotNull(keys).size

    override fun keyAt(index: Int): Long = if (offsets == null) checkNotNull(keys)[index] else origin + offsets[index]

    override fun hasKey(element: Long): Boolean {
        if (offsets == null) return element in checkNotNull(keys)
        val offset = element - origin
        return offset == offset.toByte().toLong() && offset.toByte() in offsets
    }
}

private abstract class VisibleKeys : AbstractSet<Long>() {
    protected abstract fun keyAt(index: Int): Long

    protected abstract fun hasKey(element: Long): Boolean

    override fun iterator(): Iterator<Long> =
        object : LongIterator() {
            private var index = 0

            override fun hasNext(): Boolean = index < size

            override fun nextLong(): Long {
                if (!hasNext()) throw NoSuchElementException()
                return keyAt(index++)
            }
        }

    override fun contains(element: Long): Boolean = hasKey(element)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is VisibleKeys) return super.equals(other)
        if (size != other.size) return false
        for (i in 0 until size) if (!hasKey(other.keyAt(i))) return false
        return true
    }

    override fun hashCode(): Int {
        var result = 0
        for (i in 0 until size) result += keyAt(i).hashCode()
        return result
    }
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

    // Only private entries may be reused. Callers can retain events and key sets indefinitely.
    private val available = arrayOfNulls<TrackedViewabilityEntry>(MAX_LINEAR_KEYS)
    private var free = 0

    private fun acquire(
        index: Int,
        nowMillis: Long,
        fraction: Float,
    ): TrackedViewabilityEntry {
        if (free == 0) return TrackedViewabilityEntry(index, nowMillis, fraction)
        val slot = --free
        val entry = checkNotNull(available[slot])
        available[slot] = null
        entry.index = index
        entry.enteredAtMillis = nowMillis
        entry.lastFraction = fraction
        entry.seenInPass = true
        entry.impressionCommitted = false
        return entry
    }

    private var activeKeysDirty = false
    private var sampling = false
    private var stoppedAt = NO_DEADLINE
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
    ): Long =
        sample(onEvent) {
            updateWindow(info, nowMillis, onEvent)
            if (stoppedAt == NO_DEADLINE) commitImpressions(nowMillis, onEvent) else NO_DEADLINE
        }

    private fun updateWindow(
        info: ParchmentLayoutInfo,
        nowMillis: Long,
        onEvent: (ParchmentViewabilityEvent) -> Unit,
    ) {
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
                active[item.key] = acquire(item.index, nowMillis, fraction)
                activeKeysDirty = true
                val event = ParchmentViewabilityEventType.ENTERED
                onEvent(ParchmentViewabilityEvent(event, item.index, item.key, fraction, 0L))
                if (stoppedAt != NO_DEADLINE) return
            }
        }
        active.removeIf { key, entry ->
            val exiting = !entry.seenInPass && stoppedAt == NO_DEADLINE
            if (exiting) {
                activeKeysDirty = true
                onEvent(entry.exit(key, entry.lastFraction, nowMillis))
                if (free < available.size) available[free++] = entry
            }
            exiting
        }
        if (activeKeysDirty && stoppedAt == NO_DEADLINE) {
            visibleKeysState =
                when {
                    active.isEmpty() -> emptySet()
                    active.size <= MAX_LINEAR_KEYS -> visibleKeys(active)
                    else -> buildSet(active.size) { active.forEachKey { add(it) } }
                }
            activeKeysDirty = false
        }
    }

    internal fun evaluateDwell(
        nowMillis: Long,
        onEvent: (ParchmentViewabilityEvent) -> Unit,
    ): Long = sample(onEvent) { commitImpressions(nowMillis, onEvent) }

    private inline fun sample(
        noinline onEvent: (ParchmentViewabilityEvent) -> Unit,
        block: () -> Long,
    ): Long {
        sampling = true
        try {
            return block()
        } finally {
            sampling = false
            if (stoppedAt != NO_DEADLINE) finishStop(onEvent)
        }
    }

    private fun commitImpressions(
        nowMillis: Long,
        onEvent: (ParchmentViewabilityEvent) -> Unit,
    ): Long {
        var soonest = NO_DEADLINE
        active.forEach { key, entry ->
            if (entry.impressionCommitted) return@forEach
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
                if (stoppedAt != NO_DEADLINE) return NO_DEADLINE
            } else if (soonest == NO_DEADLINE || remaining < soonest) {
                soonest = remaining
            }
        }
        return soonest
    }

    internal fun flushExits(
        nowMillis: Long,
        onEvent: (ParchmentViewabilityEvent) -> Unit,
    ) {
        if (stoppedAt != NO_DEADLINE) return
        stoppedAt = nowMillis
        if (!sampling) finishStop(onEvent)
    }

    private fun finishStop(onEvent: (ParchmentViewabilityEvent) -> Unit) {
        try {
            active.forEach { key, entry -> onEvent(entry.exit(key, 0f, stoppedAt)) }
        } finally {
            active.clear()
            visibleKeysState = emptySet()
            activeKeysDirty = false
            stoppedAt = NO_DEADLINE
        }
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
        val sample = remember(tracker) { ViewabilitySample(tracker, latestOnEvent) }
        DwellEffect(state, sample, onStop = sample::stop)
    }
    return tracker
}

private class ViewabilitySample(
    private val tracker: ParchmentViewabilityTracker,
    private val latestOnEvent: State<(ParchmentViewabilityEvent) -> Unit>,
) : DwellSample,
    (ParchmentViewabilityEvent) -> Unit {
    private var checkActive: (() -> Unit)? = null

    override fun attach(
        layouts: DwellLayouts,
        checkActive: () -> Unit,
    ) {
        this.checkActive = checkActive
    }

    override fun evaluate(
        layout: ParchmentLayoutInfo,
        nowMillis: Long,
    ): Long = tracker.evaluateLayoutInfo(layout, nowMillis, this)

    override fun invoke(event: ParchmentViewabilityEvent) {
        latestOnEvent.value(event)
        checkActive?.invoke()
    }

    fun stop() {
        checkActive = null
        tracker.flushExits(SystemClock.uptimeMillis(), this)
    }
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
