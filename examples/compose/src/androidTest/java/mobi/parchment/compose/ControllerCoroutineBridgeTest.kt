// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mobi.parchment.widget.adapterview.ScrollCompletion.Outcome
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.ViewportState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

@RunWith(AndroidJUnit4::class)
class ControllerCoroutineBridgeTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun detachedControllerRejectsSmoothScrollImmediatelyWithoutDeferredReplay() =
        onMainScreen { screen ->
            val controller = ParchmentListController(ShelfStateStore())
            assertFalse(controller.isAttached)
            assertNull(controller.smoothScrollToPosition(15))
            assertNull(controller.smoothScrollToItemId(15L))

            // Attaching later must NOT replay the earlier rejected detached requests.
            val adapter = BridgeRows(60)
            val host = ComposeView(screen)
            host.setContent { ParchmentList(1L, adapter, controller, Modifier.fillMaxSize()) }
            screen.setContentView(host, ViewGroup.LayoutParams(360, 320))
            awaitCondition { controller.isAttached && controller.itemCount == 60 }
            repeat(3) { awaitFrame() }
            assertEquals(0, controller.firstVisiblePosition)
        }

    @Test
    fun releaseDuringMotionAndReplacementDeliverCleanTerminalOutcomes() =
        onMainScreen { screen ->
            val mounted = mutableStateOf(true)
            val controller = ParchmentListController(ShelfStateStore())
            val adapter = BridgeRows(80)
            val host = ComposeView(screen)
            host.setContent {
                if (mounted.value) {
                    ParchmentList(2L, adapter, controller, Modifier.fillMaxSize())
                }
            }
            screen.setContentView(host, ViewGroup.LayoutParams(360, 320))
            awaitCondition { controller.isAttached && controller.itemCount == 80 }

            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            try {
                // Replacement: second smoothScrollToPosition replaces first cleanly.
                val first = scope.async { controller.smoothScrollToPosition(50) }
                val second = scope.async { controller.smoothScrollToPosition(20) }
                val firstOutcome = withTimeout(8_000) { first.await() }
                val secondOutcome = withTimeout(8_000) { second.await() }
                assertEquals(Outcome.REPLACED, firstOutcome)
                assertEquals(Outcome.COMPLETED, secondOutcome)

                // Release during motion: unmounting host while smooth scroll is in flight interrupts cleanly.
                val interrupted = scope.async { controller.smoothScrollToPosition(70) }
                mounted.value = false
                val releaseOutcome = withTimeout(8_000) { interrupted.await() }
                assertEquals(Outcome.INTERRUPTED, releaseOutcome)
                assertFalse(controller.isAttached)
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun rotationHostSwapHasNoStaleHostOrDoubleSubmitAndBridgesViewportFlow() =
        onMainScreen { screen ->
            val controller = ParchmentListController(ShelfStateStore())
            val adapter = BridgeRows(80)
            val host1 = ComposeView(screen)
            host1.setContent { ParchmentList(3L, adapter, controller, Modifier.fillMaxSize()) }
            screen.setContentView(host1, ViewGroup.LayoutParams(360, 320))
            awaitCondition { controller.isAttached && controller.itemCount == 80 }

            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            val snapshots = mutableListOf<ViewportState>()
            val observer = scope.launch { snapshotFlow { controller.viewport }.collect(snapshots::add) }
            try {
                // Start motion on host1, then tear down host1 and mount fresh host2 simulating rotation.
                val stale = scope.async { controller.smoothScrollToPosition(60) }
                screen.setContentView(View(screen))
                host1.disposeComposition()
                assertFalse(controller.isAttached)
                val staleOutcome = withTimeout(8_000) { stale.await() }
                assertEquals(Outcome.INTERRUPTED, staleOutcome)
                assertFalse(controller.isAttached)

                val host2 = ComposeView(screen)
                host2.setContent { ParchmentList(3L, adapter, controller, Modifier.fillMaxSize()) }
                screen.setContentView(host2, ViewGroup.LayoutParams(360, 320))
                awaitCondition { controller.isAttached && controller.itemCount == 80 }

                val freshOutcome = withTimeout(8_000) { controller.smoothScrollToItemId(18L) }
                assertEquals(Outcome.COMPLETED, freshOutcome)
                awaitCondition { snapshots.any { it.firstVisiblePosition > 0 } }
                assertTrue(controller.firstVisiblePosition > 0)
            } finally {
                observer.cancel()
                scope.cancel()
            }
        }

    private fun onMainScreen(block: suspend (ShelfConsumerActivity) -> Unit) {
        val screen =
            runBlocking {
                suspendCoroutine<ShelfConsumerActivity> { activity.scenario.onActivity(it::resume) }
            }
        runBlocking(Dispatchers.Main) { block(screen) }
    }

    private suspend fun awaitCondition(predicate: () -> Boolean) {
        withTimeout(8_000) {
            while (!predicate()) awaitFrame()
        }
    }
}

private class BridgeRows(
    private val count: Int,
) : BaseAdapter() {
    override fun getCount(): Int = count

    override fun hasStableIds(): Boolean = true

    override fun getItem(position: Int): Long = position.toLong()

    override fun getItemId(position: Int): Long = position.toLong()

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View = convertView ?: View(parent.context).apply { layoutParams = ViewGroup.LayoutParams(360, 80) }
}
