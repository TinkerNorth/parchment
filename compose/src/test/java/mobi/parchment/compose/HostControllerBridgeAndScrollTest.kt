// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Adapter
import android.widget.AdapterView
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import mobi.parchment.widget.adapterview.ItemMotionPolicy
import mobi.parchment.widget.adapterview.ItemMotionPose
import mobi.parchment.widget.adapterview.OnActivePlaybackItemListener
import mobi.parchment.widget.adapterview.Orientation
import mobi.parchment.widget.adapterview.PlaybackFocusConfig
import mobi.parchment.widget.adapterview.PrependAnchorPolicy
import mobi.parchment.widget.adapterview.ScrollCompletion.Outcome
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.SnapAlignment
import mobi.parchment.widget.adapterview.SnapPosition
import mobi.parchment.widget.adapterview.WorkingRangeSpec
import mobi.parchment.widget.adapterview.listview.ListView
import mobi.parchment.widget.foldable.FoldHingeBounds
import mobi.parchment.widget.haptics.HapticDetentConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class HostControllerBridgeAndScrollTest {
    @Test
    fun awaitScrollCoversDetachedRejectedCompletedReplacedInterruptedAndCancelled() {
        withAttachedHost(count = 30) { _, container, list, controller ->
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            try {
                // Already-visible position 0 completes cleanly.
                val reached = scope.async(start = CoroutineStart.UNDISPATCHED) { controller.smoothScrollToPosition(0) }
                pumpUntilCompleted(reached)
                assertTrue("Expected smoothScrollToPosition(0) to complete", reached.isCompleted)
                assertEquals(Outcome.COMPLETED, runBlocking { reached.await() })

                // Starting a second smooth scroll replaces the first receipt.
                val first = scope.async(start = CoroutineStart.UNDISPATCHED) { controller.smoothScrollToPosition(20) }
                val second = scope.async(start = CoroutineStart.UNDISPATCHED) { controller.smoothScrollToPosition(24) }
                pumpUntilCompleted(first)
                assertTrue("Expected replaced scroll to complete", first.isCompleted)
                assertEquals(Outcome.REPLACED, runBlocking { first.await() })

                // Cancelling an in-flight wait clears activeScrollReceipt cleanly.
                second.cancel()
                shadowOf(Looper.getMainLooper()).idle()

                // Detaching while a scroll receipt is active posts Outcome.INTERRUPTED on mainHandler.
                val interrupted =
                    scope.async(start = CoroutineStart.UNDISPATCHED) { controller.smoothScrollToPosition(25) }
                controller.bridge.detach(list)
                pumpUntilCompleted(interrupted)
                assertTrue("Expected detach to interrupt active scroll", interrupted.isCompleted)
                assertEquals(Outcome.INTERRUPTED, runBlocking { interrupted.await() })

                // Re-attach on an empty adapter: submit returns false and awaitScroll returns null.
                val savedAdapter = list.adapter
                list.adapter = MutableBridgeAdapter(0)
                layoutAndPump(list)
                controller.bridge.attach(list)
                val rejected =
                    scope.async(start = CoroutineStart.UNDISPATCHED) { controller.smoothScrollToPosition(0) }
                pumpUntilCompleted(rejected)
                assertTrue(rejected.isCompleted)
                assertNull(runBlocking { rejected.await() })
                list.adapter = savedAdapter

                // Detach view from window while controller stays attached: awaitScroll returns null.
                container.removeView(list)
                val unattached =
                    scope.async(start = CoroutineStart.UNDISPATCHED) { controller.smoothScrollToPosition(0) }
                pumpUntilCompleted(unattached)
                assertTrue(unattached.isCompleted)
                assertNull(runBlocking { unattached.await() })
                container.addView(list, ViewGroup.LayoutParams(360, 480))
            } finally {
                scope.cancel()
            }
        }
    }

    @Test
    fun bridgeAttachDetachRollbackPrefetchAndClickLongClickListenersWorkCleanly() {
        withAttachedHost(count = 12) { activity, container, list, controller ->
            val other = ListView<Adapter>(activity, Orientation.vertical, SnapPosition.onScreen)

            // Idempotent attach to same view; attaching second view throws; detaching wrong view no-ops.
            controller.bridge.attach(list)
            assertNotNull(assertThrows(IllegalStateException::class.java) { controller.bridge.attach(other) })
            controller.bridge.detach(other)
            assertTrue(controller.isAttached)

            // Update prefetch config across non-null -> same -> Disabled -> non-null -> null.
            val spec = WorkingRangeSpec.Builder().preloadLeadingScreens(1.5f).build()
            val cfg = ParchmentHostPrefetchConfig(itemPrefetchCount = 1, workingRangeSpec = spec)
            controller.prefetchConfig = cfg
            controller.prefetchConfig = cfg
            assertEquals(spec, list.workingRangeSpec)
            controller.prefetchConfig = ParchmentHostPrefetchConfig.Disabled
            assertEquals(WorkingRangeSpec.DEFAULT, list.workingRangeSpec)
            controller.prefetchConfig = cfg
            controller.prefetchConfig = null
            assertEquals(WorkingRangeSpec.DEFAULT, list.workingRangeSpec)

            // Install click + long-click returning true, then returning false, then remove listeners.
            val clicks = mutableListOf<Pair<Int, Long>>()
            val longClicks = mutableListOf<Pair<Int, Long>>()
            var consumeLongClick = true
            val withListeners =
                ParchmentItemCallbacks(
                    onItemClick = { p, id -> clicks.add(p to id) },
                    onItemLongClick = { p, id ->
                        longClicks.add(p to id)
                        consumeLongClick
                    },
                )
            controller.bridge.updateCallbacks(withListeners)
            val child0 = list.getChildAt(0)
            assertTrue(list.performItemClick(child0, 0, 1_000L))
            val longListener = requireNotNull(list.onItemLongClickListener)
            assertTrue(longListener.onItemLongClick(list, child0, 0, 1_000L))
            consumeLongClick = false
            assertFalse(longListener.onItemLongClick(list, child0, 0, 1_000L))
            assertFalse(longListener.onItemLongClick(other, child0, 0, 1_000L))
            requireNotNull(list.onItemClickListener).onItemClick(other, child0, 0, 1_000L)
            assertEquals(listOf(0 to 1_000L), clicks)
            assertEquals(listOf(0 to 1_000L, 0 to 1_000L), longClicks)

            // Removing callbacks clears listeners; updating while detached no-ops.
            controller.bridge.updateCallbacks(ParchmentItemCallbacks.None)
            assertNull(list.onItemClickListener)
            assertNull(list.onItemLongClickListener)

            // Detaching from window and re-attaching drives BridgeViewObserver window callbacks.
            container.removeView(list)
            container.addView(list, ViewGroup.LayoutParams(360, 480))
            layoutAndPump(list)

            // Failed attach rolls back cleanly when multiSelectEnabled is requested on non-stable adapter.
            controller.bridge.detach(list)
            controller.bridge.updateCallbacks(withListeners)
            other.adapter = MutableBridgeAdapter(4, stableIds = false)
            assertNotNull(
                assertThrows(IllegalArgumentException::class.java) {
                    controller.bridge.attach(other, ParchmentItemCallbacks(multiSelectEnabled = true))
                },
            )
            assertFalse(controller.isAttached)
        }
    }

    @Test
    fun attachedHostControllerAppliesAllSettersAndImperativeCommands() {
        withAttachedHost(count = 20, focusable = true, focusableInTouchMode = true) { _, _, list, controller ->
            val applied = mutableListOf<View>()
            val policy =
                object : ItemMotionPolicy {
                    override fun apply(
                        itemView: View,
                        pose: ItemMotionPose,
                    ) {
                        applied.add(itemView)
                    }

                    override fun reset(itemView: View) = Unit
                }

            // Attached setters & refreshItemMotion.
            controller.itemMotionPolicy = policy
            controller.refreshItemMotion()
            assertTrue(applied.isNotEmpty())
            controller.hapticDetentConfig = HapticDetentConfig.defaults()
            controller.prependAnchorPolicy = PrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR
            controller.foldHingeBounds = FoldHingeBounds(Rect(0, 200, 360, 220), false, false)
            list.requestLayout()
            controller.foldHingeBounds = FoldHingeBounds(Rect(0, 210, 360, 230), false, false)
            controller.focusAlignment = SnapAlignment.CENTER
            layoutAndPump(list)

            // Imperative scrolling, selection, and multi-select commands while attached.
            controller.bridge.updateCallbacks(ParchmentItemCallbacks(multiSelectEnabled = true))
            controller.setItemChecked(1, true)
            assertTrue(controller.isItemChecked(1))
            assertFalse(controller.isItemChecked(2))
            controller.restoreCheckedItemIds(longArrayOf(1_002L, 1_003L))
            assertEquals(listOf(1_002L, 1_003L), controller.checkedItemIds)
            controller.clearChoices()
            assertTrue(controller.checkedItemIds.isEmpty())

            controller.selectPosition(2)
            controller.scrollToPosition(5)
            layoutAndPump(list)
            controller.scrollToPositionWithOffset(3, -12)
            layoutAndPump(list)
            assertTrue(controller.scrollByPixels(40) >= 0)
            controller.stopScroll()

            // Pending focus schedules post-layout sync via HostControllerBridge and viewport/layout observers.
            assertTrue(controller.focusPosition(15))
            assertTrue(list.scrollByPixels(10) >= 0)
            assertTrue(controller.focusPosition(15))
            layoutAndPump(list)
            assertEquals(15, controller.focusedPosition)

            // Detached refreshItemMotion safely no-ops.
            controller.bridge.detach(list)
            controller.refreshItemMotion()
        }
    }

    @Test
    fun playbackFocusHandleExposesActiveCandidateVelocityAndClosedGuards() {
        withAttachedHost(count = 12) { _, _, list, controller ->
            val attachInfo = requireNotNull(ReflectionHelpers.getField<Any?>(list, "mAttachInfo"))
            ReflectionHelpers.setField(attachInfo, "mWindowVisibility", View.VISIBLE)

            val seen = CompletableDeferred<Int>()
            val handle =
                controller.observePlaybackFocus(
                    config = PlaybackFocusConfig.Builder().dwellMillis(0L).build(),
                    listener =
                        OnActivePlaybackItemListener { activePos, _, _, _, _ ->
                            if (activePos >= 0) {
                                val unused = seen.complete(activePos)
                                check(unused || seen.isCompleted)
                            }
                        },
                )
            handle.evaluateNow()
            assertTrue(handle.activePosition >= 0)
            assertEquals(1_000L + handle.activePosition, handle.activeStableId)
            assertTrue(handle.nextCandidatePosition >= AdapterView.INVALID_POSITION)
            val nextId = handle.nextCandidateStableId
            assertTrue(nextId == AdapterView.INVALID_ROW_ID || nextId >= 1_000L)
            assertFalse(handle.isScrollingTooFast)

            // After close, all getters fall back to sentinels and evaluateNow / attachToHost no-op.
            handle.close()
            assertTrue(handle.isClosed)
            assertEquals(AdapterView.INVALID_POSITION, handle.activePosition)
            assertEquals(AdapterView.INVALID_ROW_ID, handle.activeStableId)
            assertEquals(AdapterView.INVALID_POSITION, handle.nextCandidatePosition)
            assertEquals(AdapterView.INVALID_ROW_ID, handle.nextCandidateStableId)
            assertFalse(handle.isScrollingTooFast)
            handle.evaluateNow()
            handle.attachToHost(list)
            assertEquals(AdapterView.INVALID_POSITION, handle.activePosition)
            assertSame(list, controller.attachedView)
        }
    }

    private fun withAttachedHost(
        count: Int,
        focusable: Boolean = false,
        focusableInTouchMode: Boolean = false,
        block: (ComponentActivity, FrameLayout, ListView<Adapter>, ParchmentListController) -> Unit,
    ) {
        val activityController = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = activityController.get()
        val container = FrameLayout(activity)
        val adapter =
            MutableBridgeAdapter(
                initialCount = count,
                itemWidth = 360,
                itemHeight = 120,
                itemsFocusable = focusable,
                itemsFocusableInTouchMode = focusableInTouchMode,
            )
        val list = ListView<Adapter>(activity, Orientation.vertical, SnapPosition.onScreen)
        val controller = ParchmentListController(ShelfStateStore())
        try {
            list.adapter = adapter
            container.addView(list, ViewGroup.LayoutParams(360, 480))
            activity.setContentView(container)
            layoutAndPump(list, 360, 480)
            controller.bridge.attach(list)
            block(activity, container, list, controller)
        } finally {
            controller.bridge.detach(list)
            list.adapter = null
            activityController.close()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }
}
