// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.StateObject
import androidx.compose.runtime.snapshots.StateRecord
import androidx.compose.runtime.snapshots.readable
import androidx.compose.runtime.snapshots.withCurrent
import androidx.compose.runtime.snapshots.writable
import androidx.compose.ui.platform.LocalInspectionMode
import mobi.parchment.compose.lazy.internal.core.DwellEffect
import mobi.parchment.compose.lazy.internal.core.DwellRegistration
import mobi.parchment.compose.lazy.internal.core.DwellSample
import mobi.parchment.compose.lazy.internal.core.NO_DEADLINE
import mobi.parchment.compose.lazy.internal.core.numericHash

private const val HASH_MULTIPLIER = 31
private const val DEFAULT_VIEWABILITY_MIN_FRACTION = 0.5f
private const val DEFAULT_VIEWABILITY_DWELL_MILLIS = 500L
private const val INITIAL_ACTIVE_CAPACITY = 32
private const val MAX_LINEAR_KEYS = 32
private const val KEY_BITS = 5
private const val KEY_MASK = (1L shl KEY_BITS) - 1
private const val KEYS_PER_WORD = Long.SIZE_BITS / KEY_BITS
private const val FLAG_SEEN = 1
private const val FLAG_COMMITTED = 2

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

/** A pair of longs holds up to 24 five-bit offsets in the active array's order. */
private class PackedKeys(
    private val origin: Long,
    private val first: Long,
    private val second: Long,
    private val membership: Int,
) : VisibleKeys() {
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
        return offset in 0L..KEY_MASK && (membership and (1 shl offset.toInt())) != 0
    }
}

private class ArrayKeys(
    private val origin: Long,
    fits: Boolean,
    source: LongArray,
    count: Int,
) : VisibleKeys() {
    private val offsets: ByteArray?
    private val keys: LongArray?

    init {
        if (fits) {
            keys = null
            val bytes = ByteArray(count)
            for (i in 0 until count) bytes[i] = (source[i] - origin).toByte()
            offsets = bytes
        } else {
            offsets = null
            keys = source.copyOf(count)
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

private class VisibleKeysRecord(
    @JvmField var origin: Long,
    @JvmField var first: Long,
    @JvmField var second: Long,
    @JvmField var membership: Int,
    @JvmField var fallback: Set<Long>?,
) : StateRecord() {
    @Volatile
    @JvmField
    var cachedSet: Set<Long>? = null

    override fun assign(value: StateRecord) {
        val other = value as VisibleKeysRecord
        origin = other.origin
        first = other.first
        second = other.second
        membership = other.membership
        fallback = other.fallback
        cachedSet = other.cachedSet
    }

    override fun create(): StateRecord =
        VisibleKeysRecord(origin, first, second, membership, fallback).also {
            it.cachedSet = cachedSet
        }

    fun asSet(): Set<Long> {
        val existing = fallback ?: cachedSet
        return existing ?: PackedKeys(origin, first, second, membership).also { cachedSet = it }
    }
}

private class VisibleKeysState : StateObject {
    private var next = VisibleKeysRecord(0L, 0L, 0L, 0, emptySet())

    override val firstStateRecord: StateRecord
        get() = next

    override fun prependStateRecord(value: StateRecord) {
        next = value as VisibleKeysRecord
    }

    val value: Set<Long>
        get() = next.readable(this).asSet()

    fun update(
        keys: LongArray,
        count: Int,
    ) {
        when {
            count == 0 ->
                if (!next.withCurrent(this) { it.fallback === emptySet<Long>() }) {
                    writeFallback(emptySet())
                }
            count > MAX_LINEAR_KEYS ->
                writeFallback(buildSet(count) { for (i in 0 until count) add(keys[i]) })
            else -> updateLinear(keys, count)
        }
    }

    private fun writeFallback(set: Set<Long>) {
        next.writable(this) {
            origin = 0L
            first = 0L
            second = 0L
            membership = 0
            fallback = set
            cachedSet = null
        }
    }

    private fun updateLinear(
        keys: LongArray,
        count: Int,
    ) {
        val anchor = keys[0]
        var fits = true
        var lowest = 0
        var highest = 0
        for (i in 1 until count) {
            // Only use a difference that round-trips exactly, including across the Long boundary.
            val offset = keys[i] - anchor
            if (offset != offset.toByte().toLong()) {
                fits = false
            } else {
                val signed = offset.toInt()
                if (signed < lowest) lowest = signed
                if (signed > highest) highest = signed
            }
        }
        if (fits && count <= KEYS_PER_WORD * 2 && highest - lowest <= KEY_MASK) {
            val nextOrigin = anchor + lowest
            var low = 0L
            var high = 0L
            var bits = 0
            for (i in 0 until count) {
                val offset = keys[i] - nextOrigin
                bits = bits or (1 shl offset.toInt())
                if (i < KEYS_PER_WORD) {
                    low = low or (offset shl (i * KEY_BITS))
                } else {
                    high = high or (offset shl ((i - KEYS_PER_WORD) * KEY_BITS))
                }
            }
            next.writable(this) {
                origin = nextOrigin
                first = low
                second = high
                membership = bits
                fallback = null
                cachedSet = null
            }
        } else {
            writeFallback(ArrayKeys(anchor, fits, keys, count))
        }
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
    private var activeKeys = LongArray(INITIAL_ACTIVE_CAPACITY)
    private var activeIndices = IntArray(INITIAL_ACTIVE_CAPACITY)
    private var activeEnteredAt = LongArray(INITIAL_ACTIVE_CAPACITY)
    private var activeFractions = FloatArray(INITIAL_ACTIVE_CAPACITY)
    private var activeFlags = ByteArray(INITIAL_ACTIVE_CAPACITY)
    private var activeCount = 0

    private var activeKeysDirty = false
    private var sampling = false
    private var stoppedAt = NO_DEADLINE
    private val visibleKeysState = VisibleKeysState()
    private var committedCountState: Int by mutableIntStateOf(0)

    /** Snapshot-backed immutable set of stable item keys currently meeting viewability thresholds. */
    public val visibleKeys: Set<Long>
        get() = visibleKeysState.value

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
        val seenClearMask = FLAG_SEEN.inv()
        for (i in 0 until activeCount) {
            activeFlags[i] = (activeFlags[i].toInt() and seenClearMask).toByte()
            activeFractions[i] = 0f
        }
        val visible = info.visibleItemsInfo
        for (i in visible.indices) {
            val item = visible[i]
            val fraction = computeItemVisibleFraction(info, item)
            val slot = findSlot(item.key)
            if (slot >= 0) {
                activeIndices[slot] = item.index
                activeFractions[slot] = fraction
                if (fraction >= config.minVisibleFraction) {
                    activeFlags[slot] = (activeFlags[slot].toInt() or FLAG_SEEN).toByte()
                }
            } else if (fraction >= config.minVisibleFraction) {
                addActive(item.key, item.index, nowMillis, fraction)
                activeKeysDirty = true
                val entered = ParchmentViewabilityEventType.ENTERED
                onEvent(ParchmentViewabilityEvent(entered, item.index, item.key, fraction, 0L))
                if (stoppedAt != NO_DEADLINE) return
            }
        }
        var slot = 0
        while (slot < activeCount && stoppedAt == NO_DEADLINE) {
            if ((activeFlags[slot].toInt() and FLAG_SEEN) == 0) {
                val key = activeKeys[slot]
                val index = activeIndices[slot]
                val entered = activeEnteredAt[slot]
                val fraction = activeFractions[slot]
                removeAt(slot)
                activeKeysDirty = true
                onEvent(exitEvent(index, key, fraction, entered, nowMillis))
            } else {
                slot++
            }
        }
        if (activeKeysDirty && stoppedAt == NO_DEADLINE) {
            visibleKeysState.update(activeKeys, activeCount)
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
        for (i in 0 until activeCount) {
            val flagBits = activeFlags[i].toInt()
            if ((flagBits and FLAG_COMMITTED) != 0) continue
            val dwell = (nowMillis - activeEnteredAt[i]).coerceAtLeast(0L)
            val remaining = config.impressionDwellMillis - dwell
            if (remaining <= 0L) {
                activeFlags[i] = (flagBits or FLAG_COMMITTED).toByte()
                committedCountState++
                onEvent(
                    ParchmentViewabilityEvent(
                        ParchmentViewabilityEventType.IMPRESSION_COMMITTED,
                        activeIndices[i],
                        activeKeys[i],
                        activeFractions[i],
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
            for (i in 0 until activeCount) {
                onEvent(exitEvent(activeIndices[i], activeKeys[i], 0f, activeEnteredAt[i], stoppedAt))
            }
        } finally {
            activeCount = 0
            visibleKeysState.update(activeKeys, 0)
            activeKeysDirty = false
            stoppedAt = NO_DEADLINE
        }
    }

    private fun findSlot(key: Long): Int {
        for (i in 0 until activeCount) {
            if (activeKeys[i] == key) return i
        }
        return -1
    }

    private fun addActive(
        key: Long,
        index: Int,
        nowMillis: Long,
        fraction: Float,
    ) {
        val slot = activeCount
        if (slot == activeKeys.size) {
            val nextSize = activeKeys.size shl 1
            activeKeys = activeKeys.copyOf(nextSize)
            activeIndices = activeIndices.copyOf(nextSize)
            activeEnteredAt = activeEnteredAt.copyOf(nextSize)
            activeFractions = activeFractions.copyOf(nextSize)
            activeFlags = activeFlags.copyOf(nextSize)
        }
        activeKeys[slot] = key
        activeIndices[slot] = index
        activeEnteredAt[slot] = nowMillis
        activeFractions[slot] = fraction
        activeFlags[slot] = FLAG_SEEN.toByte()
        activeCount = slot + 1
    }

    private fun removeAt(slot: Int) {
        val last = --activeCount
        if (slot != last) {
            activeKeys[slot] = activeKeys[last]
            activeIndices[slot] = activeIndices[last]
            activeEnteredAt[slot] = activeEnteredAt[last]
            activeFractions[slot] = activeFractions[last]
            activeFlags[slot] = activeFlags[last]
        }
    }
}

private fun exitEvent(
    index: Int,
    key: Long,
    fraction: Float,
    enteredAtMillis: Long,
    nowMillis: Long,
): ParchmentViewabilityEvent =
    ParchmentViewabilityEvent(
        ParchmentViewabilityEventType.EXITED,
        index,
        key,
        fraction,
        (nowMillis - enteredAtMillis).coerceAtLeast(0L),
    )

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
        DwellEffect(state = state, sample = sample)
    }
    return tracker
}

private class ViewabilitySample(
    private val tracker: ParchmentViewabilityTracker,
    private val latestOnEvent: State<(ParchmentViewabilityEvent) -> Unit>,
) : DwellSample(observesScroll = false, extraState = null, invalidationState = null),
    (ParchmentViewabilityEvent) -> Unit {
    private var registration: DwellRegistration? = null

    override fun attach(registration: DwellRegistration) {
        this.registration = registration
    }

    override fun evaluate(
        layout: ParchmentLayoutInfo,
        nowMillis: Long,
        unchangedAtDeadline: Boolean,
        invalidationOnly: Boolean,
    ): Long = tracker.evaluateLayoutInfo(layout, nowMillis, this)

    override fun invoke(event: ParchmentViewabilityEvent) {
        latestOnEvent.value(event)
        registration?.checkActive()
    }

    override fun stop() {
        registration = null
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
