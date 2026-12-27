// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.accessibilityservice.AccessibilityServiceInfo
import android.animation.ValueAnimator
import android.app.UiAutomation
import android.content.ContentResolver
import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement
import kotlin.math.abs

/**
 * JUnit [TestRule] synchronizing Android accessibility and touch-exploration state with
 * [UiAutomation], providing cache-refreshed active window roots on API 34+, and unconditionally
 * restoring the original [UiAutomation] service flags in `finally`.
 */
class ComposeAccessibilitySyncRule(
    private val enableTouchExploration: Boolean = false,
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
) : TestRule {
    override fun apply(
        base: Statement,
        description: Description,
    ): Statement =
        object : Statement() {
            override fun evaluate() {
                val instrumentation = InstrumentationRegistry.getInstrumentation()
                val uiAutomation = instrumentation.uiAutomation
                val context = instrumentation.targetContext
                if (enableTouchExploration) {
                    withTouchExploration(context, timeoutMs) { base.evaluate() }
                } else {
                    val snapshot = captureFlagsSnapshot(uiAutomation, context, timeoutMs)
                    var failure: Throwable? = null
                    try {
                        base.evaluate()
                    } catch (thrown: Throwable) {
                        failure = thrown
                        throw thrown
                    } finally {
                        restoreServiceFlags(uiAutomation, context, snapshot, primaryFailure = failure)
                    }
                }
            }
        }

    /**
     * Temporarily enables [AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE], awaits
     * accessibility and touch-exploration synchronization, executes [block], and restores the
     * previous [UiAutomation] service flags in `finally`.
     */
    fun withTouchExploration(
        context: Context,
        timeoutMs: Long = this.timeoutMs,
        block: (UiAutomation) -> Unit,
    ) {
        val uiAutomation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val snapshot = captureFlagsSnapshot(uiAutomation, context, timeoutMs)
        var failure: Throwable? = null
        try {
            val info = uiAutomation.serviceInfo
            info.flags = snapshot.originalFlags or AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE
            uiAutomation.serviceInfo = info
            awaitAccessibilityEnabled(context, timeoutMs)
            awaitTouchExploration(context, expected = true, timeoutMs = timeoutMs)
            block(uiAutomation)
        } catch (thrown: Throwable) {
            failure = thrown
            throw thrown
        } finally {
            restoreServiceFlags(uiAutomation, context, snapshot, primaryFailure = failure)
        }
    }

    private class ServiceFlagsSnapshot(
        val originalFlags: Int,
        val originalTouchExploration: Boolean,
        val timeoutMs: Long,
    )

    companion object {
        const val DEFAULT_TIMEOUT_MS: Long = 8_000L
        private const val POLL_INTERVAL_MS: Long = 20L
        private const val SCALE_EPSILON: Float = 0.001f

        /** Polls until [AccessibilityManager.isEnabled] reports `true` or fails on timeout. */
        fun awaitAccessibilityEnabled(
            context: Context,
            timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        ) {
            val manager = accessibilityManager(context)
            val deadline = SystemClock.uptimeMillis() + timeoutMs
            while (!manager.isEnabled && SystemClock.uptimeMillis() < deadline) {
                SystemClock.sleep(POLL_INTERVAL_MS)
            }
            assertTrue("Timed out waiting for AccessibilityManager.isEnabled", manager.isEnabled)
        }

        /** Polls until [AccessibilityManager.isTouchExplorationEnabled] equals [expected]. */
        fun awaitTouchExploration(
            context: Context,
            expected: Boolean,
            timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        ) {
            val manager = accessibilityManager(context)
            val deadline = SystemClock.uptimeMillis() + timeoutMs
            while (manager.isTouchExplorationEnabled != expected && SystemClock.uptimeMillis() < deadline) {
                SystemClock.sleep(POLL_INTERVAL_MS)
            }
            assertEquals(
                "Timed out waiting for AccessibilityManager.isTouchExplorationEnabled == $expected",
                expected,
                manager.isTouchExplorationEnabled,
            )
        }

        /**
         * Returns a refreshed [UiAutomation.getRootInActiveWindow], clearing the accessibility
         * node cache first on API 34+ to prevent stale virtual node snapshots.
         */
        fun freshRoot(uiAutomation: UiAutomation): AccessibilityNodeInfo? {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                uiAutomation.clearCache()
            }
            val root = uiAutomation.rootInActiveWindow
            return if (root != null && root.refresh()) root else null
        }

        /**
         * Polls [Settings.Global.ANIMATOR_DURATION_SCALE] (and [ValueAnimator.areAnimatorsEnabled]
         * on API 26+) until it matches [expected] within `0.001f`, avoiding blind frame waits
         * after shell `settings put` writes.
         */
        fun awaitAnimatorDurationScale(
            resolver: ContentResolver,
            expected: Float,
            timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        ) {
            val deadline = SystemClock.uptimeMillis() + timeoutMs
            val expectEnabled = expected > 0f
            var actual = readAnimatorScale(resolver)
            while (
                (abs(actual - expected) > SCALE_EPSILON || !animatorsEnabledMatches(expectEnabled)) &&
                SystemClock.uptimeMillis() < deadline
            ) {
                SystemClock.sleep(POLL_INTERVAL_MS)
                actual = readAnimatorScale(resolver)
            }
            assertEquals(
                "Timed out waiting for animator_duration_scale == $expected",
                expected,
                actual,
                SCALE_EPSILON,
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                assertEquals(
                    "Timed out waiting for ValueAnimator.areAnimatorsEnabled() == $expectEnabled",
                    expectEnabled,
                    ValueAnimator.areAnimatorsEnabled(),
                )
            }
        }

        private fun animatorsEnabledMatches(expected: Boolean): Boolean =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ValueAnimator.areAnimatorsEnabled() == expected
            } else {
                true
            }

        private fun readAnimatorScale(resolver: ContentResolver): Float =
            Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)

        private fun accessibilityManager(context: Context): AccessibilityManager =
            checkNotNull(context.getSystemService(AccessibilityManager::class.java)) {
                "AccessibilityManager system service unavailable"
            }

        private fun isTouchExplorationEnabled(context: Context): Boolean {
            val manager = accessibilityManager(context)
            return manager.isTouchExplorationEnabled
        }

        private fun captureFlagsSnapshot(
            uiAutomation: UiAutomation,
            context: Context,
            timeoutMs: Long,
        ): ServiceFlagsSnapshot =
            ServiceFlagsSnapshot(
                originalFlags = uiAutomation.serviceInfo.flags,
                originalTouchExploration = isTouchExplorationEnabled(context),
                timeoutMs = timeoutMs,
            )

        private fun restoreServiceFlags(
            uiAutomation: UiAutomation,
            context: Context,
            snapshot: ServiceFlagsSnapshot,
            primaryFailure: Throwable?,
        ) {
            val info = uiAutomation.serviceInfo
            info.flags = snapshot.originalFlags
            uiAutomation.serviceInfo = info
            if (primaryFailure == null) {
                awaitTouchExploration(
                    context = context,
                    expected = snapshot.originalTouchExploration,
                    timeoutMs = snapshot.timeoutMs,
                )
                assertEquals(
                    "UiAutomation service flags not restored",
                    snapshot.originalFlags,
                    uiAutomation.serviceInfo.flags,
                )
            } else {
                try {
                    awaitTouchExploration(
                        context = context,
                        expected = snapshot.originalTouchExploration,
                        timeoutMs = snapshot.timeoutMs,
                    )
                } catch (restoreFailure: Throwable) {
                    primaryFailure.addSuppressed(restoreFailure)
                }
            }
        }
    }
}
