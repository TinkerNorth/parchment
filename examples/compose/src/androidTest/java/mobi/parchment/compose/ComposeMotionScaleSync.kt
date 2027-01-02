// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.os.SystemClock
import mobi.parchment.testing.rules.AnimatorScaleRule
import org.junit.Assert.assertEquals
import kotlin.math.abs

/**
 * Synchronizes Compose's process-cached `WindowRecomposer` `MotionDurationScale` flow once a
 * `ComposeView` is attached to an active window.
 *
 * Compose caches `WindowRecomposer_androidKt.animationScale` per `applicationContext` with
 * `SharingStarted.WhileSubscribed()`. When [AnimatorScaleRule] updates `animator_duration_scale`
 * before `ActivityScenario.launch`, zero subscribers are active so the cached flow's
 * `ContentObserver` is unregistered and retains the prior scale until a settings write fires while
 * subscribed. Pulsing a distinct non-zero scale and restoring [expectedScale] while attached
 * refreshes the observer without disabling animators.
 */
internal object ComposeMotionScaleSync {
    private const val SCALE_EPSILON = 0.001f
    private const val NUDGE_SCALE_DEFAULT = 1.5f
    private const val NUDGE_SCALE_FALLBACK = 1f
    private const val SETTLE_WINDOW_MS = 1_000L

    suspend fun syncComposeMotionScale(
        expectedScale: Float,
        currentScale: () -> Float,
        awaitComposition: suspend () -> Unit,
        timeoutMs: Long = AnimatorScaleRule.DEFAULT_TIMEOUT_MS,
    ) {
        awaitComposition()
        awaitComposition()
        if (abs(currentScale() - expectedScale) <= SCALE_EPSILON) return
        val nudgeScale =
            if (abs(expectedScale - NUDGE_SCALE_DEFAULT) > SCALE_EPSILON) {
                NUDGE_SCALE_DEFAULT
            } else {
                NUDGE_SCALE_FALLBACK
            }
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (abs(currentScale() - expectedScale) > SCALE_EPSILON && SystemClock.uptimeMillis() < deadline) {
            AnimatorScaleRule.setAndAwaitScale(nudgeScale, timeoutMs)
            AnimatorScaleRule.setAndAwaitScale(expectedScale, timeoutMs)
            val settleDeadline = minOf(deadline, SystemClock.uptimeMillis() + SETTLE_WINDOW_MS)
            while (
                abs(currentScale() - expectedScale) > SCALE_EPSILON &&
                SystemClock.uptimeMillis() < settleDeadline
            ) {
                awaitComposition()
            }
        }
        assertEquals(
            "Timed out synchronizing Compose MotionDurationScale to $expectedScale",
            expectedScale,
            currentScale(),
            SCALE_EPSILON,
        )
    }
}
