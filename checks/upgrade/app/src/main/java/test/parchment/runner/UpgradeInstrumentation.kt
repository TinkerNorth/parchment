// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.runner

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.app.Instrumentation
import android.app.UiAutomation
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityManager
import test.parchment.upgrade.UpgradeActivity

private const val RECREATION_TIMEOUT_MS = 15_000L
private const val READY_TIMEOUT_MS = 10_000L
private const val SETTLE_TIMEOUT_MS = 1_000L
private const val POLL_INTERVAL_MS = 25L
private const val REFRESH_INTERVAL_MS = 500L

class UpgradeInstrumentation : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    // The host needs the original failure, including linkage errors from a frozen client.
    @Suppress("TooGenericExceptionCaught")
    override fun onStart() {
        val result = Bundle()
        var automation: UiAutomation? = null
        var serviceInfo: AccessibilityServiceInfo? = null
        var originalFlags = 0
        var passed = false
        try {
            val activeAutomation = checkNotNull(uiAutomation) { "UiAutomation unavailable" }
            val activeInfo =
                checkNotNull(activeAutomation.serviceInfo) {
                    "UiAutomation service info unavailable"
                }
            automation = activeAutomation
            serviceInfo = activeInfo
            originalFlags = activeInfo.flags
            ensureTouchExplorationEnabled(activeAutomation, activeInfo, targetContext)

            val intent = Intent(targetContext, UpgradeActivity::class.java)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val screen = startActivitySync(intent) as UpgradeActivity
            awaitReady(WindowReady(screen), "initial window layout")
            ensureTouchExplorationEnabled(activeAutomation, activeInfo, screen)
            val application =
                checkNotNull(screen.application) { "UpgradeActivity application unavailable" }
            val tracker = RecreationTracker(screen, UpgradeActivity::class.java)
            val prepare = Prepare(screen)
            application.registerActivityLifecycleCallbacks(tracker)
            val next =
                try {
                    runOnMainSync(prepare)
                    prepare.throwFailure()
                    tracker.await(RECREATION_TIMEOUT_MS)
                } finally {
                    application.unregisterActivityLifecycleCallbacks(tracker)
                }
            check(next !== screen) { "Recreated UpgradeActivity must be a distinct instance" }
            awaitReady(WindowReady(next), "recreated window layout")
            val verify = Verify(next, prepare.anchor)
            runOnMainSync(verify)
            verify.throwFailure()
            awaitReady(AsyncReady(next), "asynchronous client verification")
            val finishAsync = FinishAsync(next)
            runOnMainSync(finishAsync)
            finishAsync.throwFailure()
            result.putString("upgrade", "passed")
            passed = true
        } catch (error: Throwable) {
            result.putString("failure", Log.getStackTraceString(error))
        } finally {
            val activeAutomation = automation
            val activeInfo = serviceInfo
            if (activeAutomation != null && activeInfo != null) {
                try {
                    restoreTouchExploration(activeAutomation, activeInfo, originalFlags)
                } catch (_: Throwable) {
                }
            }
        }
        finish(if (passed) Activity.RESULT_OK else Activity.RESULT_CANCELED, result)
    }

    private fun restoreTouchExploration(
        automation: UiAutomation,
        info: AccessibilityServiceInfo,
        originalFlags: Int,
    ) {
        info.flags = originalFlags
        automation.setServiceInfo(info)
        val touchExploration = AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE
        if (originalFlags and touchExploration != 0) return
        val manager = targetContext.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        val settleDeadline = SystemClock.uptimeMillis() + SETTLE_TIMEOUT_MS
        while (manager.isTouchExplorationEnabled && SystemClock.uptimeMillis() < settleDeadline) {
            SystemClock.sleep(POLL_INTERVAL_MS)
        }
    }

    private fun awaitReady(
        probe: Readiness,
        description: String,
    ) {
        val deadline = SystemClock.uptimeMillis() + READY_TIMEOUT_MS
        do {
            runOnMainSync(probe)
            probe.throwFailure()
            if (probe.ready) return
            SystemClock.sleep(POLL_INTERVAL_MS)
        } while (SystemClock.uptimeMillis() < deadline)
        error("Timed out waiting for $description")
    }

    private fun ensureTouchExplorationEnabled(
        automation: UiAutomation,
        info: AccessibilityServiceInfo,
        context: Context,
    ) {
        val manager = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        val requiredFlags =
            info.flags or AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE
        info.flags = requiredFlags
        automation.setServiceInfo(info)
        val deadline = SystemClock.uptimeMillis() + READY_TIMEOUT_MS
        var nextRefresh = SystemClock.uptimeMillis() + REFRESH_INTERVAL_MS
        while (SystemClock.uptimeMillis() < deadline) {
            if (manager.isEnabled && manager.isTouchExplorationEnabled) {
                waitForIdleSync()
                if (manager.isEnabled && manager.isTouchExplorationEnabled) {
                    return
                }
            }
            val now = SystemClock.uptimeMillis()
            if (now >= nextRefresh) {
                info.flags = requiredFlags
                automation.setServiceInfo(info)
                nextRefresh = now + REFRESH_INTERVAL_MS
            }
            SystemClock.sleep(POLL_INTERVAL_MS)
        }
        check(manager.isEnabled && manager.isTouchExplorationEnabled) {
            "UiAutomation failed to enable touch exploration " +
                "(enabled=${manager.isEnabled}, touchExploration=${manager.isTouchExplorationEnabled})"
        }
    }

    private abstract class Probe : Runnable {
        private var mFailure: Throwable? = null

        // Relay assertion and linkage errors to the instrumentation thread via throwFailure().
        @Suppress("TooGenericExceptionCaught")
        final override fun run() {
            try {
                exercise()
            } catch (error: Throwable) {
                mFailure = error
            }
        }

        fun throwFailure() {
            val failure = mFailure
            if (failure != null) throw failure
        }

        abstract fun exercise()
    }

    private class Prepare(
        private val mScreen: UpgradeActivity,
    ) : Probe() {
        var anchor = -1
            private set

        override fun exercise() {
            anchor = mScreen.prepare()
            mScreen.recreate()
        }
    }

    private class Verify(
        private val mScreen: UpgradeActivity,
        private val mAnchor: Int,
    ) : Probe() {
        override fun exercise() {
            mScreen.verifyRestoration(mAnchor)
            verifyGpuDispatch()
        }
    }

    private abstract class Readiness : Probe() {
        var ready = false
            private set

        final override fun exercise() {
            ready = isReady()
        }

        abstract fun isReady(): Boolean
    }

    // An idle queue can precede the first traversal, particularly just after AVD boot.
    // Never rerun prepare() or verifyRestoration(): those probes mutate the frozen client.
    private class WindowReady(
        private val mScreen: UpgradeActivity,
    ) : Readiness() {
        override fun isReady(): Boolean {
            val decor = mScreen.window.decorView
            return decor.isAttachedToWindow && decor.isLaidOut && decor.width > 0 && decor.height > 0
        }
    }

    private class AsyncReady(
        private val mScreen: UpgradeActivity,
    ) : Readiness() {
        override fun isReady(): Boolean = mScreen.isAsyncVerificationReady()
    }

    private class FinishAsync(
        private val mScreen: UpgradeActivity,
    ) : Probe() {
        override fun exercise() {
            try {
                mScreen.finishAsyncVerification()
            } finally {
                mScreen.finish()
            }
        }
    }
}
