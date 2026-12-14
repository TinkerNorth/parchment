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

class UpgradeInstrumentation : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        val result = Bundle()
        var automation: UiAutomation? = null
        var serviceInfo: AccessibilityServiceInfo? = null
        var originalFlags = 0
        var passed = false
        try {
            val activeAutomation = checkNotNull(uiAutomation) { "UiAutomation unavailable" }
            val activeInfo = checkNotNull(activeAutomation.serviceInfo) {
                "UiAutomation service info unavailable"
            }
            automation = activeAutomation
            serviceInfo = activeInfo
            originalFlags = activeInfo.flags
            ensureTouchExplorationEnabled(activeAutomation, activeInfo, targetContext)

            val intent = Intent(targetContext, UpgradeActivity::class.java)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val screen = startActivitySync(intent) as UpgradeActivity
            waitForIdleSync()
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
                    tracker.await(15_000L)
                } finally {
                    application.unregisterActivityLifecycleCallbacks(tracker)
                }
            check(next !== screen) { "Recreated UpgradeActivity must be a distinct instance" }
            waitForIdleSync()
            val verify = Verify(next, prepare.anchor)
            runOnMainSync(verify)
            verify.throwFailure()
            waitForAsyncReady(next)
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
                    activeInfo.flags = originalFlags
                    activeAutomation.setServiceInfo(activeInfo)
                    if (
                        (originalFlags and
                            AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE) == 0
                    ) {
                        val manager =
                            targetContext.getSystemService(Context.ACCESSIBILITY_SERVICE)
                                as AccessibilityManager
                        val settleDeadline = SystemClock.uptimeMillis() + 1_000L
                        while (
                            manager.isTouchExplorationEnabled &&
                                SystemClock.uptimeMillis() < settleDeadline
                        ) {
                            SystemClock.sleep(25L)
                        }
                    }
                } catch (_: Throwable) {
                }
            }
        }
        finish(if (passed) Activity.RESULT_OK else Activity.RESULT_CANCELED, result)
    }

    private fun waitForAsyncReady(screen: UpgradeActivity) {
        val deadline = SystemClock.uptimeMillis() + 10_000L
        while (SystemClock.uptimeMillis() < deadline) {
            val ready = AsyncReady(screen)
            runOnMainSync(ready)
            ready.throwFailure()
            if (ready.ready) {
                return
            }
            SystemClock.sleep(25L)
        }
    }

    private fun ensureTouchExplorationEnabled(
        automation: UiAutomation,
        info: AccessibilityServiceInfo,
        context: Context
    ) {
        val manager = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        val requiredFlags =
            info.flags or AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE
        info.flags = requiredFlags
        automation.setServiceInfo(info)
        val deadline = SystemClock.uptimeMillis() + 10_000L
        var nextRefresh = SystemClock.uptimeMillis() + 500L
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
                nextRefresh = now + 500L
            }
            SystemClock.sleep(25L)
        }
        check(manager.isEnabled && manager.isTouchExplorationEnabled) {
            "UiAutomation failed to enable touch exploration " +
                "(enabled=${manager.isEnabled}, touchExploration=${manager.isTouchExplorationEnabled})"
        }
    }

    private abstract class Probe : Runnable {
        private var mFailure: Throwable? = null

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

    private class Prepare(private val mScreen: UpgradeActivity) : Probe() {
        var anchor = -1
            private set

        override fun exercise() {
            anchor = mScreen.prepare()
            mScreen.recreate()
        }
    }

    private class Verify(private val mScreen: UpgradeActivity, private val mAnchor: Int) : Probe() {
        override fun exercise() {
            mScreen.verifyRestoration(mAnchor)
        }
    }

    private class AsyncReady(private val mScreen: UpgradeActivity) : Probe() {
        var ready = false
            private set

        override fun exercise() {
            ready = mScreen.isAsyncVerificationReady()
        }
    }

    private class FinishAsync(private val mScreen: UpgradeActivity) : Probe() {
        override fun exercise() {
            try {
                mScreen.finishAsyncVerification()
            } finally {
                mScreen.finish()
            }
        }
    }
}
