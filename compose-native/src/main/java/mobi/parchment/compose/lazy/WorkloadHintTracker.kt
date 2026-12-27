// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import mobi.parchment.widget.adapterview.WorkloadHintSink
import kotlin.math.abs

internal const val DEFAULT_FLING_VELOCITY_THRESHOLD_PX_PER_SEC: Float = 1_500f
internal const val IDLE_DWELL_MS: Long = 100L
internal const val COOLDOWN_MS: Long = 250L
internal const val MIN_VELOCITY_WINDOW_NANOS: Long = 16_000_000L
private const val NANOS_PER_MS: Long = 1_000_000L
private const val NANOS_PER_SECOND: Double = 1_000_000_000.0

internal class WorkloadHintTracker(
    private val sink: WorkloadHintSink,
    private val flingVelocityThresholdPxPerSec: Float = DEFAULT_FLING_VELOCITY_THRESHOLD_PX_PER_SEC,
    private val clockMs: () -> Long = { System.nanoTime() / NANOS_PER_MS },
) {
    private var lastIdleStartMs: Long = clockMs() - IDLE_DWELL_MS
    private var lastHintMs: Long = 0L
    private var hasEmittedHint: Boolean = false
    private var hintCount: Int = 0
    private var isIdle: Boolean = true
    private var hasVelocityAnchor: Boolean = false
    private var windowStartNanos: Long = 0L
    private var windowStartOffsetPx: Long = 0L

    fun onIdle() {
        hasVelocityAnchor = false
        if (!isIdle) {
            isIdle = true
            lastIdleStartMs = clockMs()
        }
    }

    fun recordTouchDown() {
        val now = clockMs()
        val dwelled = isIdle && (now - lastIdleStartMs >= IDLE_DWELL_MS)
        isIdle = false
        if (dwelled) {
            trySendHint(now, WorkloadHintSink.Reason.TOUCH_DOWN)
        }
    }

    fun onTouchDown(): Boolean {
        val before = hintCount
        recordTouchDown()
        return hintCount != before
    }

    fun recordScrollVelocity(absVelocityPxPerSec: Float) {
        isIdle = false
        if (absVelocityPxPerSec >= flingVelocityThresholdPxPerSec) {
            trySendHint(clockMs(), WorkloadHintSink.Reason.FLING_START)
        }
    }

    fun onScrollVelocity(absVelocityPxPerSec: Float): Boolean {
        val before = hintCount
        recordScrollVelocity(absVelocityPxPerSec)
        return hintCount != before
    }

    fun recordScrollSample(
        offsetPx: Long,
        nowNanos: Long,
    ) {
        isIdle = false
        val elapsedNanos = nowNanos - windowStartNanos
        if (!hasVelocityAnchor || elapsedNanos < 0L) {
            hasVelocityAnchor = true
            windowStartNanos = nowNanos
            windowStartOffsetPx = offsetPx
        } else if (elapsedNanos >= MIN_VELOCITY_WINDOW_NANOS) {
            val deltaPx = offsetPx - windowStartOffsetPx
            windowStartNanos = nowNanos
            windowStartOffsetPx = offsetPx
            if (deltaPx != 0L) {
                val velocity = (abs(deltaPx).toDouble() * NANOS_PER_SECOND / elapsedNanos.toDouble()).toFloat()
                recordScrollVelocity(velocity)
            }
        }
    }

    fun onScrollSample(
        offsetPx: Long,
        nowNanos: Long,
    ): Boolean {
        val before = hintCount
        recordScrollSample(offsetPx, nowNanos)
        return hintCount != before
    }

    fun recordProgrammaticJump(deltaPixels: Long) {
        hasVelocityAnchor = false
        if (deltaPixels != 0L) {
            val now = clockMs()
            isIdle = false
            trySendHint(now, WorkloadHintSink.Reason.PROGRAMMATIC_JUMP)
            onIdle()
        }
    }

    fun onProgrammaticJump(deltaPixels: Long): Boolean {
        val before = hintCount
        recordProgrammaticJump(deltaPixels)
        return hintCount != before
    }

    private fun trySendHint(
        nowMs: Long,
        reason: WorkloadHintSink.Reason,
    ) {
        if (!hasEmittedHint || (nowMs - lastHintMs >= COOLDOWN_MS)) {
            hasEmittedHint = true
            lastHintMs = nowMs
            hintCount++
            sink.notifyWorkloadIncrease(true, true, reason)
        }
    }
}
