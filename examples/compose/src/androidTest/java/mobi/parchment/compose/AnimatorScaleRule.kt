// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.ContentResolver
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.Settings
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement
import kotlin.math.abs

/**
 * Shared JUnit [TestRule] enforcing an explicit [Settings.Global.ANIMATOR_DURATION_SCALE] while an
 * instrumented test runs (preventing CI `disable-animations: true` from silently skipping
 * animation-gated assertions) and restoring the prior value unconditionally in `finally`.
 */
class AnimatorScaleRule(
    private val targetScale: Float = 1f,
    private val timeoutMs: Long = ComposeAccessibilitySyncRule.DEFAULT_TIMEOUT_MS,
) : TestRule {
    init {
        require(!targetScale.isNaN() && targetScale >= 0f) {
            "targetScale must be non-negative: $targetScale"
        }
        require(timeoutMs > 0L) { "timeoutMs must be positive: $timeoutMs" }
    }

    override fun apply(
        base: Statement,
        description: Description,
    ): Statement =
        object : Statement() {
            override fun evaluate() {
                val instrumentation = InstrumentationRegistry.getInstrumentation()
                val resolver = instrumentation.targetContext.contentResolver
                val originalRaw =
                    Settings.Global
                        .getString(resolver, Settings.Global.ANIMATOR_DURATION_SCALE)
                        ?.takeIf { it.isNotEmpty() }
                        ?: "1"
                val originalNumeric = originalRaw.toFloatOrNull() ?: 1f
                var primaryFailure: Throwable? = null
                try {
                    writeScale(formatScale(targetScale))
                    ComposeAccessibilitySyncRule.awaitAnimatorDurationScale(resolver, targetScale, timeoutMs)
                    base.evaluate()
                } catch (thrown: Throwable) {
                    primaryFailure = thrown
                    throw thrown
                } finally {
                    restoreScale(resolver, originalRaw, originalNumeric, timeoutMs, primaryFailure)
                }
            }
        }

    companion object {
        private const val SCALE_EPSILON = 0.001f
        private const val NUDGE_SCALE_DEFAULT = 1.5f
        private const val NUDGE_SCALE_FALLBACK = 1f
        private const val SETTLE_WINDOW_MS = 1_000L

        /**
         * Synchronizes Compose's process-cached `WindowRecomposer` `MotionDurationScale` flow once
         * a `ComposeView` is attached to an active window.
         *
         * Compose caches `WindowRecomposer_androidKt.animationScale` per `applicationContext` with
         * `SharingStarted.WhileSubscribed()`. When [AnimatorScaleRule] updates
         * `animator_duration_scale` before `ActivityScenario.launch`, zero subscribers are active
         * so the cached flow's `ContentObserver` is unregistered and retains the prior scale until
         * a settings write fires while subscribed. Pulsing a distinct non-zero scale and restoring
         * [expectedScale] while attached refreshes the observer without disabling animators.
         */
        suspend fun syncComposeMotionScale(
            resolver: ContentResolver,
            expectedScale: Float,
            currentScale: () -> Float,
            awaitComposition: suspend () -> Unit,
            timeoutMs: Long = ComposeAccessibilitySyncRule.DEFAULT_TIMEOUT_MS,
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
                writeScale(formatScale(nudgeScale))
                ComposeAccessibilitySyncRule.awaitAnimatorDurationScale(resolver, nudgeScale, timeoutMs)
                writeScale(formatScale(expectedScale))
                ComposeAccessibilitySyncRule.awaitAnimatorDurationScale(resolver, expectedScale, timeoutMs)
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

        private fun restoreScale(
            resolver: ContentResolver,
            originalRaw: String,
            originalNumeric: Float,
            timeoutMs: Long,
            primaryFailure: Throwable?,
        ) {
            if (primaryFailure == null) {
                writeScale(originalRaw)
                ComposeAccessibilitySyncRule.awaitAnimatorDurationScale(resolver, originalNumeric, timeoutMs)
                return
            }
            try {
                writeScale(originalRaw)
                ComposeAccessibilitySyncRule.awaitAnimatorDurationScale(resolver, originalNumeric, timeoutMs)
            } catch (restoreFailure: Throwable) {
                primaryFailure.addSuppressed(restoreFailure)
            }
        }

        private fun formatScale(scale: Float): String =
            when (scale) {
                0f -> "0"
                1f -> "1"
                else -> scale.toString()
            }

        private fun writeScale(value: String) {
            val descriptor =
                InstrumentationRegistry
                    .getInstrumentation()
                    .uiAutomation
                    .executeShellCommand("settings put global animator_duration_scale $value")
            ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { stream ->
                assertNotNull(stream.readBytes())
            }
        }
    }
}
