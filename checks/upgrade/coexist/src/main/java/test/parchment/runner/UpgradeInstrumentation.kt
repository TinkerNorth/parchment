// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.runner

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.View
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mobi.parchment.compose.ParchmentHostPrefetchConfig
import mobi.parchment.compose.ParchmentListController
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.coroutines.viewportStates
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.listview.ListView
import test.parchment.upgrade.R
import test.parchment.upgrade.UpgradeActivity

private const val TIMEOUT_MS = 15_000L
private const val POLL_INTERVAL_MS = 25L

private val View.hasArea: Boolean
    get() = width > 0 && height > 0

internal suspend fun UpgradeActivity.verifyCompanions() {
    // An idle main looper can precede the first traversal. Only poll the window,
    // since the frozen client's layout and restoration probes mutate its views.
    val decor = window.decorView
    withTimeout(TIMEOUT_MS) {
        while (!decor.isAttachedToWindow || !decor.isLaidOut || !decor.hasArea) {
            delay(POLL_INTERVAL_MS)
        }
    }
    verifyRotatedAnchor(0)
    val list = findViewById<ListView<*>>(R.id.foreground)
    val viewport = withTimeout(TIMEOUT_MS) { list.viewportStates().first() }
    check(viewport.itemCount == list.count)
    check(viewport.firstVisiblePosition == 0)
    check(viewport.lastVisiblePosition > viewport.firstVisiblePosition)
    val state = ParchmentState(initialFirstVisibleItemIndex = viewport.lastVisiblePosition)
    check(state.firstVisibleItemIndex == list.lastVisiblePosition)
    val controller = ParchmentListController(ShelfStateStore())
    controller.prefetchConfig = ParchmentHostPrefetchConfig(itemPrefetchCount = 1)
    check(controller.prefetchConfig?.itemPrefetchCount == 1)
    check(!controller.isAttached)
    verifyRestoration(viewport.firstVisiblePosition)
}

class UpgradeInstrumentation : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    // Return linkage failures as well as assertion failures to the host.
    @Suppress("TooGenericExceptionCaught")
    override fun onStart() {
        val result = Bundle()
        try {
            val intent = Intent(targetContext, UpgradeActivity::class.java)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val screen = startActivitySync(intent) as UpgradeActivity
            runBlocking(Dispatchers.Main.immediate) {
                try {
                    screen.verifyCompanions()
                    withTimeout(TIMEOUT_MS) {
                        while (!screen.isAsyncVerificationReady()) delay(POLL_INTERVAL_MS)
                    }
                    screen.finishAsyncVerification()
                } finally {
                    screen.finish()
                }
            }
            result.putString("upgrade", "passed")
            finish(Activity.RESULT_OK, result)
        } catch (error: Throwable) {
            result.putString("failure", Log.getStackTraceString(error))
            finish(Activity.RESULT_CANCELED, result)
        }
    }
}
