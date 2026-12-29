// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.runner

import android.view.View
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import test.parchment.upgrade.R
import test.parchment.upgrade.UpgradeActivity
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [24, 35, 37])
class CoexistenceTest {
    @Test
    fun frozenClientAndCompanions() {
        val controller = Robolectric.buildActivity(UpgradeActivity::class.java)
        val scope = MainScope()
        try {
            // Hold back the first window traversal while the main looper drains.
            val activity =
                controller
                    .create()
                    .start()
                    .postCreate(null)
                    .resume()
                    .get()
            val foreground = activity.findViewById<View>(R.id.foreground)
            check(!foreground.isAttachedToWindow)
            val probe = scope.async { activity.verifyCompanions() }
            ShadowLooper.idleMainLooper(1L, TimeUnit.SECONDS)
            check(probe.isActive && !foreground.isLaidOut) { "Probed the frozen client before its first window layout" }
            controller.visible().topActivityResumed(true)
            ShadowLooper.idleMainLooper(5_000L, TimeUnit.MILLISECONDS)
            check(probe.isCompleted) { "Companion probe did not complete on the main looper" }
            runBlocking { probe.await() }
            activity.finishAsyncVerification()
        } finally {
            scope.cancel()
            controller.close()
        }
    }
}
