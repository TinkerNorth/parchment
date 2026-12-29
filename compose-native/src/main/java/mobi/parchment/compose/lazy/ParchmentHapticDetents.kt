// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.SoundEffectConstants
import android.view.View
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import mobi.parchment.widget.adapterview.HapticDetentConfig
import mobi.parchment.widget.adapterview.HapticDetentType
import kotlin.math.abs

private const val HASH_MULTIPLIER = 31
private const val MIN_VELOCITY_DT_NANOS = 1_000_000L
private const val NANOS_PER_SECOND = 1_000_000_000f
private const val HALF = 0.5f

/**
 * Immutable configuration for velocity-aware, cooldown-throttled haptic detents in native
 * Parchment Compose layouts.
 *
 * @property enabled Master switch enabling or disabling all tactile detents.
 * @property minIntervalMillis Minimum cooldown interval in milliseconds between consecutive detents.
 * @property maxVelocityPxPerSec Maximum scroll or scrub speed in pixels per second above which
 * tick detents (`SNAP_TICK` and `SCRUB_TICK`) are suppressed to prevent buzz during fast flings.
 * @property snapTickEnabled Whether boundary-crossing [HapticDetentType.SNAP_TICK] detents are enabled.
 * @property scrubTickEnabled Whether scrubber [HapticDetentType.SCRUB_TICK] detents are enabled.
 * @property gestureDetentsEnabled Whether drag and swipe gesture detents are enabled.
 * @property soundFallbackEnabled Whether audible [SoundEffectConstants] cues play on devices
 * without a vibrator (such as Android TV) or whenever [View.performHapticFeedback] returns `false`.
 */
@Immutable
@Suppress("LongParameterList")
public class ParchmentHapticDetentConfig(
    public val enabled: Boolean = true,
    public val minIntervalMillis: Long = HapticDetentConfig.DEFAULT_MIN_INTERVAL_MS,
    public val maxVelocityPxPerSec: Float = HapticDetentConfig.DEFAULT_MAX_VELOCITY_PX_PER_SEC,
    public val snapTickEnabled: Boolean = true,
    public val scrubTickEnabled: Boolean = true,
    public val gestureDetentsEnabled: Boolean = true,
    public val soundFallbackEnabled: Boolean = false,
) {
    /**
     * Binary-compatibility constructor for callers compiled before [soundFallbackEnabled] was
     * added.
     *
     * @param enabled Master switch enabling or disabling all tactile detents.
     * @param minIntervalMillis Minimum cooldown interval in milliseconds.
     * @param maxVelocityPxPerSec Maximum scroll or scrub speed in pixels per second.
     * @param snapTickEnabled Whether boundary-crossing [HapticDetentType.SNAP_TICK] detents are enabled.
     * @param scrubTickEnabled Whether scrubber [HapticDetentType.SCRUB_TICK] detents are enabled.
     * @param gestureDetentsEnabled Whether drag and swipe gesture detents are enabled.
     */
    @Deprecated(
        message = "Binary compatibility constructor for callers compiled before soundFallbackEnabled was added.",
        level = DeprecationLevel.HIDDEN,
    )
    public constructor(
        enabled: Boolean = true,
        minIntervalMillis: Long = HapticDetentConfig.DEFAULT_MIN_INTERVAL_MS,
        maxVelocityPxPerSec: Float = HapticDetentConfig.DEFAULT_MAX_VELOCITY_PX_PER_SEC,
        snapTickEnabled: Boolean = true,
        scrubTickEnabled: Boolean = true,
        gestureDetentsEnabled: Boolean = true,
    ) : this(
        enabled = enabled,
        minIntervalMillis = minIntervalMillis,
        maxVelocityPxPerSec = maxVelocityPxPerSec,
        snapTickEnabled = snapTickEnabled,
        scrubTickEnabled = scrubTickEnabled,
        gestureDetentsEnabled = gestureDetentsEnabled,
        soundFallbackEnabled = false,
    )

    init {
        require(minIntervalMillis >= 0L) { "minIntervalMillis must be nonnegative." }
        require(maxVelocityPxPerSec.isFinite() && maxVelocityPxPerSec >= 0f) {
            "maxVelocityPxPerSec must be finite and nonnegative."
        }
    }

    /**
     * Converts this Compose configuration into an equivalent core [HapticDetentConfig].
     *
     * @return Immutable core [HapticDetentConfig] matching all property values.
     */
    public fun toLibraryConfig(): HapticDetentConfig =
        HapticDetentConfig
            .Builder()
            .setEnabled(enabled)
            .setMinIntervalMs(minIntervalMillis)
            .setMaxVelocityPxPerSec(maxVelocityPxPerSec)
            .setSnapTickEnabled(snapTickEnabled)
            .setScrubTickEnabled(scrubTickEnabled)
            .setGestureDetentsEnabled(gestureDetentsEnabled)
            .build()

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentHapticDetentConfig) return false
        val flagsMatch =
            enabled == other.enabled &&
                snapTickEnabled == other.snapTickEnabled &&
                scrubTickEnabled == other.scrubTickEnabled &&
                gestureDetentsEnabled == other.gestureDetentsEnabled &&
                soundFallbackEnabled == other.soundFallbackEnabled
        return flagsMatch &&
            minIntervalMillis == other.minIntervalMillis &&
            maxVelocityPxPerSec == other.maxVelocityPxPerSec
    }

    override fun hashCode(): Int {
        var result = enabled.hashCode()
        result = HASH_MULTIPLIER * result + minIntervalMillis.hashCode()
        result = HASH_MULTIPLIER * result + maxVelocityPxPerSec.hashCode()
        result = HASH_MULTIPLIER * result + snapTickEnabled.hashCode()
        result = HASH_MULTIPLIER * result + scrubTickEnabled.hashCode()
        result = HASH_MULTIPLIER * result + gestureDetentsEnabled.hashCode()
        return HASH_MULTIPLIER * result + soundFallbackEnabled.hashCode()
    }

    override fun toString(): String =
        "ParchmentHapticDetentConfig(enabled=$enabled, minIntervalMillis=$minIntervalMillis, " +
            "maxVelocityPxPerSec=$maxVelocityPxPerSec, snapTickEnabled=$snapTickEnabled, " +
            "scrubTickEnabled=$scrubTickEnabled, gestureDetentsEnabled=$gestureDetentsEnabled, " +
            "soundFallbackEnabled=$soundFallbackEnabled)"

    public companion object {
        /** Default enabled haptic detent configuration. */
        public val Default: ParchmentHapticDetentConfig = ParchmentHapticDetentConfig()

        /** Disabled haptic detent configuration suppressing all tactile cues. */
        public val Disabled: ParchmentHapticDetentConfig = ParchmentHapticDetentConfig(enabled = false)
    }
}

/**
 * Velocity-aware, cooldown-throttled haptic detent controller wrapping core [HapticDetentController].
 *
 * @property config Immutable [ParchmentHapticDetentConfig] governing velocity and cooldown gates.
 */
@Stable
public class ParchmentHapticDetentController(
    public val config: ParchmentHapticDetentConfig = ParchmentHapticDetentConfig.Default,
) {
    private var hasTriggered: Boolean = false
    private var lastTriggerMs: Long = 0L
    private var cachedVibratorContext: Context? = null
    private var cachedHasVibrator: Boolean = false
    internal var emittedCount: Int = 0
        private set

    /**
     * Attempts to emit a haptic detent of [type] on [view] at instantaneous [velocityPxPerSec],
     * falling back to [SoundEffectConstants] when [ParchmentHapticDetentConfig.soundFallbackEnabled]
     * is `true` and the device lacks a vibrator or [View.performHapticFeedback] returns `false`.
     *
     * @param view Android [View] host on which to dispatch platform haptic or sound feedback.
     * @param type Semantic [HapticDetentType] category to emit.
     * @param velocityPxPerSec Instantaneous scroll or scrub velocity in pixels per second.
     * @return `true` if all enabled, velocity, and cooldown gates passed and feedback fired.
     */
    public fun trigger(
        view: View,
        type: HapticDetentType,
        velocityPxPerSec: Float = 0f,
    ): Boolean {
        val nowMs = SystemClock.uptimeMillis()
        if (!passesGates(type, velocityPxPerSec, nowMs)) return false
        val hasVibrator = resolveHasVibrator(view.context)
        val hapticFired =
            hasVibrator &&
                view.isHapticFeedbackEnabled &&
                view.performHapticFeedback(resolveHapticFeedbackConstant(type))
        val fired =
            if (hapticFired) {
                true
            } else if (config.soundFallbackEnabled && view.isSoundEffectsEnabled) {
                view.playSoundEffect(resolveFallbackSoundEffect(type))
                true
            } else {
                false
            }
        if (fired) {
            hasTriggered = true
            lastTriggerMs = nowMs
            emittedCount++
        }
        return fired
    }

    internal fun hasActiveOutput(context: Context): Boolean = config.soundFallbackEnabled || resolveHasVibrator(context)

    internal fun resolveHasVibrator(context: Context): Boolean {
        val appContext = context.applicationContext ?: context
        if (cachedVibratorContext === appContext) return cachedHasVibrator
        val available = queryDeviceHasVibrator(appContext)
        cachedVibratorContext = appContext
        cachedHasVibrator = available
        return available
    }

    internal fun dispatch(
        view: View?,
        type: HapticDetentType,
        velocityPxPerSec: Float = 0f,
    ) {
        if (view != null && trigger(view, type, velocityPxPerSec)) {
            check(emittedCount > 0)
        }
    }

    /** Resets cooldown tracking so the next eligible detent may fire immediately. */
    public fun reset() {
        hasTriggered = false
        lastTriggerMs = 0L
    }

    private fun passesGates(
        type: HapticDetentType,
        velocityPxPerSec: Float,
        nowMs: Long,
    ): Boolean {
        val categoryEnabled =
            if (type == HapticDetentType.SNAP_TICK) {
                config.snapTickEnabled
            } else if (type == HapticDetentType.SCRUB_TICK) {
                config.scrubTickEnabled
            } else {
                config.gestureDetentsEnabled
            }
        val velocityGated = type == HapticDetentType.SNAP_TICK || type == HapticDetentType.SCRUB_TICK
        val velocityAllowed =
            !velocityGated || (velocityPxPerSec.isFinite() && abs(velocityPxPerSec) <= config.maxVelocityPxPerSec)
        val cooldownAllowed =
            !hasTriggered || nowMs < lastTriggerMs || (nowMs - lastTriggerMs) >= config.minIntervalMillis
        return config.enabled && categoryEnabled && velocityAllowed && cooldownAllowed
    }
}

internal fun queryDeviceHasVibrator(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val manager = context.getSystemService(VibratorManager::class.java)
        manager?.defaultVibrator?.hasVibrator() == true
    } else {
        @Suppress("DEPRECATION")
        val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        vibrator?.hasVibrator() == true
    }

internal fun resolveFallbackSoundEffect(type: HapticDetentType): Int =
    if (type == HapticDetentType.SNAP_TICK || type == HapticDetentType.SCRUB_TICK) {
        SoundEffectConstants.NAVIGATION_DOWN
    } else if (type == HapticDetentType.REJECT) {
        SoundEffectConstants.NAVIGATION_UP
    } else {
        SoundEffectConstants.CLICK
    }

private val ACTIVE_HAPTIC_TABLE: IntArray =
    when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE ->
            intArrayOf(
                HapticFeedbackConstants.SEGMENT_TICK,
                HapticFeedbackConstants.SEGMENT_FREQUENT_TICK,
                HapticFeedbackConstants.GESTURE_START,
                HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE,
                HapticFeedbackConstants.CONFIRM,
                HapticFeedbackConstants.REJECT,
            )
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ->
            intArrayOf(
                HapticFeedbackConstants.CLOCK_TICK,
                HapticFeedbackConstants.CLOCK_TICK,
                HapticFeedbackConstants.GESTURE_START,
                HapticFeedbackConstants.GESTURE_START,
                HapticFeedbackConstants.CONFIRM,
                HapticFeedbackConstants.REJECT,
            )
        else ->
            intArrayOf(
                HapticFeedbackConstants.CLOCK_TICK,
                HapticFeedbackConstants.CLOCK_TICK,
                HapticFeedbackConstants.LONG_PRESS,
                HapticFeedbackConstants.VIRTUAL_KEY,
                HapticFeedbackConstants.VIRTUAL_KEY,
                HapticFeedbackConstants.VIRTUAL_KEY,
            )
    }

private fun resolveHapticFeedbackConstant(type: HapticDetentType): Int {
    val idx = type.ordinal
    return if (idx in ACTIVE_HAPTIC_TABLE.indices) {
        ACTIVE_HAPTIC_TABLE[idx]
    } else {
        HapticFeedbackConstants.VIRTUAL_KEY
    }
}

/**
 * Remembers a [ParchmentHapticDetentController] configured with [config].
 *
 * @param config Immutable [ParchmentHapticDetentConfig] controlling velocity and cooldown gating.
 * @return A remembered [ParchmentHapticDetentController] instance.
 */
@Composable
public fun rememberParchmentHapticDetentController(
    config: ParchmentHapticDetentConfig = ParchmentHapticDetentConfig.Default,
): ParchmentHapticDetentController = remember(config) { ParchmentHapticDetentController(config) }

/**
 * Observes scroll cell boundary crossings on [state] without triggering recomposition and emits
 * velocity-gated, cooldown-throttled [HapticDetentType.SNAP_TICK] detents on `LocalView`.
 *
 * @param state Hoisted [ParchmentState] driving the native Parchment lazy layout.
 * @param config Immutable [ParchmentHapticDetentConfig] controlling velocity ceiling and cooldown.
 * @return A [Modifier] attaching the zero-recomposition haptic detent observer node.
 */
public fun Modifier.parchmentHapticDetents(
    state: ParchmentState,
    config: ParchmentHapticDetentConfig = ParchmentHapticDetentConfig.Default,
): Modifier = this.then(ParchmentHapticDetentsElement(state, config))

internal fun computeBoundaryVelocityPxPerSec(
    deltaOffsetPx: Long,
    deltaNanos: Long,
): Float {
    val safeDtNanos = deltaNanos.coerceAtLeast(MIN_VELOCITY_DT_NANOS)
    val dtSec = safeDtNanos.toFloat() / NANOS_PER_SECOND
    return abs(deltaOffsetPx).toFloat() / dtSec
}

internal fun resolveHapticBoundaryIndex(
    state: ParchmentState,
    info: ParchmentLayoutInfo,
): Int {
    val leadingIndex = state.firstVisibleItemIndex
    val visible = info.visibleItemsInfo
    if (visible.isEmpty()) return leadingIndex
    val vertical = info.orientation == Orientation.Vertical
    val viewportExtent = if (vertical) info.viewportSize.height else info.viewportSize.width
    val viewportCenter = viewportExtent.toFloat() * HALF
    var bestIndex = leadingIndex
    var bestDist = Float.POSITIVE_INFINITY
    for (i in visible.indices) {
        val item = visible[i]
        val start = if (vertical) item.offset.y.toFloat() else item.offset.x.toFloat()
        val extent = if (vertical) item.size.height.toFloat() else item.size.width.toFloat()
        val dist = abs(start + extent * HALF - viewportCenter)
        if (dist < bestDist) {
            bestDist = dist
            bestIndex = item.index
        }
    }
    return bestIndex
}

private class HapticScrollSample(
    val boundaryIndex: Int,
    val scrollOffsetPixels: Long,
    val isScrolling: Boolean,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        return other is HapticScrollSample &&
            boundaryIndex == other.boundaryIndex &&
            scrollOffsetPixels == other.scrollOffsetPixels &&
            isScrolling == other.isScrolling
    }

    override fun hashCode(): Int {
        var result = boundaryIndex
        result = HASH_MULTIPLIER * result + scrollOffsetPixels.hashCode()
        return HASH_MULTIPLIER * result + isScrolling.hashCode()
    }
}

private class ParchmentHapticDetentsElement(
    private val state: ParchmentState,
    private val config: ParchmentHapticDetentConfig,
) : ModifierNodeElement<ParchmentHapticDetentsNode>() {
    override fun create(): ParchmentHapticDetentsNode = ParchmentHapticDetentsNode(state, config)

    override fun update(node: ParchmentHapticDetentsNode) {
        node.updateTarget(state, config)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "parchmentHapticDetents"
        properties["enabled"] = config.enabled
        properties["minIntervalMillis"] = config.minIntervalMillis
        properties["maxVelocityPxPerSec"] = config.maxVelocityPxPerSec
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        return other is ParchmentHapticDetentsElement && state == other.state && config == other.config
    }

    override fun hashCode(): Int = HASH_MULTIPLIER * state.hashCode() + config.hashCode()
}

internal class ParchmentHapticDetentsNode(
    private var state: ParchmentState,
    private var config: ParchmentHapticDetentConfig,
) : Modifier.Node(),
    CompositionLocalConsumerModifierNode {
    private var controller: ParchmentHapticDetentController = ParchmentHapticDetentController(config)
    private var observerJob: Job? = null

    fun updateTarget(
        nextState: ParchmentState,
        nextConfig: ParchmentHapticDetentConfig,
    ) {
        val stateChanged = state !== nextState
        val configChanged = config != nextConfig
        state = nextState
        config = nextConfig
        if (configChanged) {
            controller = ParchmentHapticDetentController(nextConfig)
        }
        if ((stateChanged || configChanged) && isAttached) {
            restartObserver()
        }
    }

    override fun onAttach() {
        restartObserver()
    }

    override fun onDetach() {
        observerJob?.cancel()
        observerJob = null
        controller.reset()
    }

    val isObserving: Boolean
        get() = observerJob != null

    private fun restartObserver() {
        observerJob?.cancel()
        observerJob = null
        if (!config.enabled || !config.snapTickEnabled) return
        val hostContext = currentValueOf(LocalView).context
        if (!controller.hasActiveOutput(hostContext)) return
        val observedState = state
        val activeController = controller
        observerJob =
            coroutineScope.launch {
                var lastBoundary = -1
                var lastOffset = observedState.scrollOffsetPixels
                var lastNanos = SystemClock.elapsedRealtimeNanos()
                snapshotFlow {
                    val info = observedState.layoutInfo
                    HapticScrollSample(
                        boundaryIndex = resolveHapticBoundaryIndex(observedState, info),
                        scrollOffsetPixels = observedState.scrollOffsetPixels,
                        isScrolling = observedState.isScrollInProgress,
                    )
                }.collect { sample ->
                    val nowNanos = SystemClock.elapsedRealtimeNanos()
                    val crossed = lastBoundary >= 0 && sample.boundaryIndex != lastBoundary && sample.boundaryIndex >= 0
                    if (sample.isScrolling && crossed) {
                        val deltaOffset = sample.scrollOffsetPixels - lastOffset
                        val velocity = computeBoundaryVelocityPxPerSec(deltaOffset, nowNanos - lastNanos)
                        activeController.dispatch(currentValueOf(LocalView), HapticDetentType.SNAP_TICK, velocity)
                    }
                    lastBoundary = sample.boundaryIndex
                    lastOffset = sample.scrollOffsetPixels
                    lastNanos = nowNanos
                }
            }
    }
}
