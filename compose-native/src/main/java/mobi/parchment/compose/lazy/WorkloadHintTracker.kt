// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.os.SystemClock
import mobi.parchment.widget.adapterview.WorkloadHintSink

internal const val DEFAULT_FLING_VELOCITY_THRESHOLD_PX_PER_SEC: Float = 1_500f
internal const val IDLE_DWELL_MS: Long = 100L
internal const val COOLDOWN_MS: Long = 250L

internal class WorkloadHintTracker(
    private val sink: WorkloadHintSink,
    private val flingVelocityThresholdPxPerSec: Float = DEFAULT_FLING_VELOCITY_THRESHOLD_PX_PER_SEC,
    private val clockMs: () -> Long = SystemClock::uptimeMillis,
) {
    private var lastIdleStartMs: Long = clockMs() - IDLE_DWELL_MS
    private var lastHintMs: Long = Long.MIN_VALUE / 2
    private var isIdle: Boolean = true

    fun onIdle() {
        if (!isIdle) {
            isIdle = true
            lastIdleStartMs = clockMs()
        }
    }

    fun onTouchDown(): Boolean {
        val now = clockMs()
        val dwelled = isIdle && (now - lastIdleStartMs >= IDLE_DWELL_MS)
        isIdle = false
        return if (dwelled) emit(now, WorkloadHintSink.Reason.TOUCH_DOWN) else false
    }

    fun onScrollVelocity(absVelocityPxPerSec: Float): Boolean {
        isIdle = false
        val fast = absVelocityPxPerSec >= flingVelocityThresholdPxPerSec
        return if (fast) emit(clockMs(), WorkloadHintSink.Reason.FLING_START) else false
    }

    fun onProgrammaticJump(deltaPixels: Long): Boolean {
        isIdle = false
        return if (deltaPixels != 0L) emit(clockMs(), WorkloadHintSink.Reason.PROGRAMMATIC_JUMP) else false
    }

    private fun emit(
        nowMs: Long,
        reason: WorkloadHintSink.Reason,
    ): Boolean {
        if (nowMs - lastHintMs < COOLDOWN_MS) return false
        lastHintMs = nowMs
        sink.notifyWorkloadIncrease(true, true, reason)
        return true
    }
}
