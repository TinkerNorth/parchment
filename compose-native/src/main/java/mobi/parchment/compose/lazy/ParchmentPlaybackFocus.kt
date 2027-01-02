// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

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
import androidx.compose.runtime.snapshots.SnapshotStateObserver
import androidx.compose.runtime.snapshots.StateObject
import androidx.compose.runtime.snapshots.StateRecord
import androidx.compose.runtime.snapshots.readable
import androidx.compose.runtime.snapshots.withCurrent
import androidx.compose.runtime.snapshots.writable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CancellationException
import mobi.parchment.compose.lazy.internal.core.DwellEffect
import mobi.parchment.compose.lazy.internal.core.DwellRegistration
import mobi.parchment.compose.lazy.internal.core.DwellSample
import mobi.parchment.compose.lazy.internal.core.NO_DEADLINE
import mobi.parchment.compose.lazy.internal.core.PlaybackFocusReducer
import mobi.parchment.compose.lazy.internal.core.numericHash
import kotlin.math.abs

private const val HASH_MULTIPLIER = 31
private const val MILLIS_PER_SECOND = 1_000f
private const val MIN_VELOCITY_DT_MILLIS = 8L
private const val MIN_SETTLE_RECHECK_MILLIS = 80L
private const val MAX_UPCOMING_LOOKAHEAD = 64
private const val DEFAULT_PLAYBACK_MIN_VISIBLE_FRACTION = 0.6f
private const val DEFAULT_PLAYBACK_TARGET_FOCUS_FRACTION = 0.5f
private const val DEFAULT_PLAYBACK_MAX_VELOCITY_PX_PER_SEC = 1_500f
private const val DEFAULT_PLAYBACK_DWELL_MILLIS = 150L
private const val DEFAULT_PLAYBACK_HYSTERESIS_FRACTION = 0.15f

private val ALWAYS_PLAYABLE = ParchmentPlaybackEligibility { _, _ -> true }
private val INVALIDATE_REGISTRATION: (DwellRegistration) -> Unit = { it.invalidate() }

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
        result = HASH_MULTIPLIER * result + targetFocusFraction.numericHash()
        result = HASH_MULTIPLIER * result + maxScrollVelocityPxPerSec.hashCode()
        result = HASH_MULTIPLIER * result + dwellMillis.hashCode()
        result = HASH_MULTIPLIER * result + hysteresisFraction.numericHash()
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

/** Playback filter with primitive arguments for item scans and offscreen lookahead. */
@Stable
public fun interface ParchmentPlaybackEligibility {
    /**
     * Tests one candidate without initiating playback.
     *
     * @param index zero-based item index
     * @param key stable item key, or -1 for offscreen lookup without a matching snapshot
     * @return whether this item can be played
     */
    public operator fun invoke(
        index: Int,
        key: Long,
    ): Boolean
}

private class PlaybackSlotRecord(
    @JvmField var index: Int,
    @JvmField var key: Long,
    @JvmField var hasKey: Boolean,
) : StateRecord() {
    override fun assign(value: StateRecord) {
        val other = value as PlaybackSlotRecord
        index = other.index
        key = other.key
        hasKey = other.hasKey
    }

    override fun create(): StateRecord = PlaybackSlotRecord(index, key, hasKey)
}

private class PlaybackSlotState : StateObject {
    private var next = PlaybackSlotRecord(-1, 0L, false)

    override val firstStateRecord: StateRecord
        get() = next

    override fun prependStateRecord(value: StateRecord) {
        next = value as PlaybackSlotRecord
    }

    fun read(): PlaybackSlotRecord = next.readable(this)

    fun update(
        index: Int,
        key: Long,
        hasKey: Boolean,
    ) {
        val unchanged =
            next.withCurrent(this) { current ->
                current.index == index &&
                    current.hasKey == hasKey &&
                    (!hasKey || current.key == key)
            }
        if (unchanged) return
        next.writable(this) {
            this.index = index
            this.key = if (hasKey) key else 0L
            this.hasKey = hasKey
        }
    }
}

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
    private val reducer = PlaybackFocusReducer(config)
    private val activeSlot = PlaybackSlotState()
    private val upcomingSlot = PlaybackSlotState()
    private var isScrollingTooFastState: Boolean by mutableStateOf(false)
    private val focusRevisionMutable = mutableIntStateOf(0)

    @get:JvmSynthetic
    internal val focusRevisionState: State<Int>
        get() = focusRevisionMutable

    internal var focusRevision: Int by focusRevisionMutable
        private set
    private var layoutDirection: LayoutDirection = LayoutDirection.Ltr
    private var snapshot: ParchmentSnapshot? = null
    private var snapshotOwner: ParchmentState? = null
    internal var readOffscreenSnapshot: Boolean = false
        private set

    internal fun syncContext(
        layoutDirection: LayoutDirection,
        snapshot: ParchmentSnapshot?,
    ) {
        this.layoutDirection = layoutDirection
        this.snapshot = snapshot
        this.snapshotOwner = null
    }

    internal fun syncLazyContext(
        layoutDirection: LayoutDirection,
        owner: ParchmentState,
    ) {
        this.layoutDirection = layoutDirection
        this.snapshot = null
        this.snapshotOwner = owner
    }

    /** Stable key of the currently focused autoplay item, or `null` when playback is idle. */
    public val activePlaybackKey: Long?
        get() = activeSlot.read().let { if (it.hasKey) it.key else null }

    /** Index of the currently focused autoplay item, or `-1` when playback is idle. */
    public val activePlaybackIndex: Int
        get() = activeSlot.read().index

    /** Stable key of the next playable item in the scroll travel direction, or `null` if none. */
    public val upcomingPlaybackKey: Long?
        get() = upcomingSlot.read().let { if (it.hasKey) it.key else null }

    /** Index of the next playable item in the scroll travel direction, or `-1` if none. */
    public val upcomingPlaybackIndex: Int
        get() = upcomingSlot.read().index

    /** `true` when scroll velocity exceeds [ParchmentPlaybackFocusConfig.maxScrollVelocityPxPerSec]. */
    public val isScrollingTooFast: Boolean
        get() = isScrollingTooFastState

    /**
     * Returns `true` when [key] is the currently active autoplay item.
     *
     * @param key stable 64-bit item key to test
     * @return `true` if [key] matches [activePlaybackKey]
     */
    public fun isActive(key: Long): Boolean = activeSlot.read().let { it.hasKey && it.key == key }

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
        val changed =
            if (index < 0 || key == null) reducer.clearReportedFocus() else reducer.reportFocus(index, key)
        if (changed) focusRevision++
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
        if (reducer.clearReportedFocus(key)) focusRevision++
    }

    internal fun clearFocus() {
        reducer.clear()
        activeSlot.update(-1, 0L, hasKey = false)
        upcomingSlot.update(-1, 0L, hasKey = false)
        isScrollingTooFastState = false
        snapshot = null
        snapshotOwner = null
        readOffscreenSnapshot = false
    }

    internal fun evaluate(
        info: ParchmentLayoutInfo,
        scrollVelocityPxPerSec: Float,
        scrollDirection: Int,
        nowMillis: Long,
        isPlayable: ParchmentPlaybackEligibility,
    ): Long {
        readOffscreenSnapshot = false
        val safeVelocity = if (scrollVelocityPxPerSec.isFinite()) abs(scrollVelocityPxPerSec) else 0f
        val tooFast = safeVelocity > config.maxScrollVelocityPxPerSec
        isScrollingTooFastState = tooFast
        val nextDelay = reducer.evaluate(info, layoutDirection, tooFast, nowMillis, isPlayable)
        val active = reducer.active
        if (active != null) {
            activeSlot.update(active.index, active.key, hasKey = true)
        } else {
            activeSlot.update(-1, 0L, hasKey = false)
        }
        updateUpcoming(info, reducer.anchorIndex(), reducer.direction(scrollDirection), isPlayable)
        return nextDelay
    }

    private fun updateUpcoming(
        info: ParchmentLayoutInfo,
        anchorIndex: Int,
        scrollDirection: Int,
        isPlayable: ParchmentPlaybackEligibility,
    ) {
        if (anchorIndex < 0) {
            upcomingSlot.update(-1, 0L, hasKey = false)
            return
        }
        val forward = scrollDirection >= 0
        val chosen = findVisibleUpcoming(info.visibleItemsInfo, anchorIndex, forward, isPlayable)
        if (chosen != null) {
            upcomingSlot.update(chosen.index, chosen.key, hasKey = true)
            return
        }
        val snap =
            snapshot
                ?: snapshotOwner?.let { owner ->
                    readOffscreenSnapshot = true
                    resolvePlaybackSnapshot(owner)
                }
        val index = scanOffscreenUpcomingIndex(info, anchorIndex, forward, snap, isPlayable)
        val hasKey = index >= 0 && snap != null && snap.itemCount == info.totalItemsCount
        upcomingSlot.update(index, if (hasKey) snap.idAt(index) else 0L, hasKey)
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
    isPlayable: ParchmentPlaybackEligibility = ALWAYS_PLAYABLE,
): ParchmentPlaybackFocusState {
    val focusState = remember(state, config) { ParchmentPlaybackFocusState(config) }
    if (!LocalInspectionMode.current) {
        val latestIsPlayable = rememberUpdatedState(isPlayable)
        val direction = LocalLayoutDirection.current
        val sample =
            remember(focusState, direction) {
                PlaybackSample(state, focusState, direction, latestIsPlayable, config.dwellMillis)
            }
        DwellEffect(state = state, sample = sample)
    }
    return focusState
}

private class PlaybackSample(
    private val state: ParchmentState,
    private val focus: ParchmentPlaybackFocusState,
    private val direction: LayoutDirection,
    private val latestIsPlayable: State<ParchmentPlaybackEligibility>,
    dwellMillis: Long,
) : DwellSample(observesScroll = true, extraState = focus.focusRevisionState, invalidationState = latestIsPlayable),
    ParchmentPlaybackEligibility,
    () -> Unit {
    private val settleDelay = dwellMillis.coerceAtLeast(MIN_SETTLE_RECHECK_MILLIS)
    private val tracker = VelocitySampleTracker()
    private var observer: SnapshotStateObserver? = null
    private var needsOffscreenObserver = false
    private var registration: DwellRegistration? = null
    private var layout = ParchmentLayoutInfo.Empty
    private var velocity = 0f
    private var velocityAt = 0L
    private var now = 0L
    private var delay = NO_DEADLINE
    private var eligibility: ParchmentPlaybackEligibility = ALWAYS_PLAYABLE

    override fun attach(registration: DwellRegistration) {
        this.registration = registration
    }

    override fun stop() {
        registration = null
        needsOffscreenObserver = false
        observer?.stop()
        observer?.clear()
        observer = null
        eligibility = ALWAYS_PLAYABLE
        tracker.reset()
        focus.clearFocus()
        layout = ParchmentLayoutInfo.Empty
    }

    override fun evaluate(
        layout: ParchmentLayoutInfo,
        nowMillis: Long,
        unchangedAtDeadline: Boolean,
        invalidationOnly: Boolean,
    ): Long {
        val owner = registration ?: return NO_DEADLINE
        this.layout = layout
        now = nowMillis
        // A dwell timer can run immediately before the next frame. The previous layout
        // is still on screen, but its offset was measured earlier. Preserve that time.
        if (unchangedAtDeadline) {
            velocity = 0f
        } else if (!invalidationOnly) {
            velocity = tracker.sample(layout.viewportStartOffset, nowMillis, state.isScrollInProgress)
            velocityAt = nowMillis
        }
        val predicate = latestIsPlayable.value
        eligibility = predicate
        if (predicate === ALWAYS_PLAYABLE && !needsOffscreenObserver) {
            observer?.clear(owner)
            invoke()
            if (focus.readOffscreenSnapshot && registration != null) {
                needsOffscreenObserver = true
                observeCandidates(owner)
            }
        } else {
            observeCandidates(owner)
            if (predicate === ALWAYS_PLAYABLE && !focus.readOffscreenSnapshot) {
                needsOffscreenObserver = false
                observer?.clear(owner)
            }
        }
        return if (focus.isScrollingTooFast) (settleDelay - (nowMillis - velocityAt)).coerceAtLeast(0L) else delay
    }

    private fun observeCandidates(owner: DwellRegistration) {
        // An interrupted observeReads can leave the read set open. Each lifetime owns its observer.
        val activeObserver =
            observer ?: SnapshotStateObserver { it() }.also {
                it.start()
                observer = it
            }
        activeObserver.observeReads(owner, INVALIDATE_REGISTRATION, this)
    }

    override fun invoke() {
        focus.syncLazyContext(direction, state)
        val predicate = if (eligibility === ALWAYS_PLAYABLE) ALWAYS_PLAYABLE else this
        delay = focus.evaluate(layout, velocity, tracker.lastDirection, now, predicate)
    }

    override fun invoke(
        index: Int,
        key: Long,
    ): Boolean {
        val playable = eligibility(index, key)
        registration?.checkActive()
        if (registration == null) throw CancellationException("Playback stopped during eligibility evaluation")
        return playable
    }
}

internal class VelocitySampleTracker {
    private var lastOffset = 0L
    private var hasSample = false
    private var lastTimeMillis: Long = 0L
    private var lastVelocity: Float = 0f

    @JvmField var lastDirection: Int = 1

    fun reset() {
        hasSample = false
        lastDirection = 1
    }

    fun sample(
        currentOffset: Long,
        nowMillis: Long,
        scrolling: Boolean,
    ): Float {
        val deltaPx = if (hasSample) currentOffset - lastOffset else 0L
        if (deltaPx != 0L) {
            lastDirection = if (deltaPx > 0L) 1 else -1
        }
        val dt = nowMillis - lastTimeMillis
        return when {
            !scrolling || !hasSample || dt < 0L -> {
                hasSample = true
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

private fun resolvePlaybackSnapshot(state: ParchmentState): ParchmentSnapshot? {
    val resolver = state.targetResolver
    return resolver?.activeSnapshot ?: (resolver as? ParchmentSnapshot)
}

/**
 * Reports Compose focus changes on this playable item to [focusState] without recomposing the
 * item, enabling Android TV D-pad focus-driven video/audio playback with dwell stabilization and
 * directional pre-buffering. Place this before the focusable or clickable modifier, or on an ancestor.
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

private fun findVisibleUpcoming(
    visible: List<ParchmentItemInfo>,
    anchorIndex: Int,
    forward: Boolean,
    isPlayable: ParchmentPlaybackEligibility,
): ParchmentItemInfo? {
    var chosen: ParchmentItemInfo? = null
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
    return chosen
}

private fun scanOffscreenUpcomingIndex(
    info: ParchmentLayoutInfo,
    anchorIndex: Int,
    forward: Boolean,
    snapshot: ParchmentSnapshot?,
    isPlayable: ParchmentPlaybackEligibility,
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
