// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Adapter
import android.widget.AdapterView
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import mobi.parchment.compose.internal.HostFocusCoordinator
import mobi.parchment.widget.adapterview.Orientation
import mobi.parchment.widget.adapterview.SnapPosition
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
internal class HostFocusCoordinatorTest {
    @Test
    fun applyPendingFocusAbortsImmediatelyWhenAdapterShrinksOutOfRange() {
        withAttachedList(count = 20, focusable = true, focusableInTouchMode = true) { _, list, adapter ->
            val coordinator = HostFocusCoordinator()
            coordinator.attach(list, onItemFocused = null)

            var scheduled = 0
            assertTrue(coordinator.focusPosition(list, 15) { scheduled++ })
            assertTrue(coordinator.hasPendingFocus)
            assertEquals(1, scheduled)

            // Shrink adapter below pending position 15 before pre-draw completes.
            adapter.updateItems(nextCount = 5)
            scheduled = 0
            coordinator.applyPendingFocus(list) { scheduled++ }

            assertFalse("Pending focus must clear immediately on adapter shrink", coordinator.hasPendingFocus)
            assertEquals("Out-of-range pending focus must not spin additional pre-draw frames", 0, scheduled)
            assertEquals(AdapterView.INVALID_POSITION, coordinator.focusedPosition)
            coordinator.detach(list)
        }
    }

    @Test
    fun applyPendingFocusAbortsImmediatelyWhenAdapterBecomesNull() {
        withAttachedList(count = 20, focusable = true, focusableInTouchMode = true) { _, list, _ ->
            val coordinator = HostFocusCoordinator()
            coordinator.attach(list, onItemFocused = null)

            assertTrue(coordinator.focusPosition(list, 14) {})
            assertTrue(coordinator.hasPendingFocus)

            list.adapter = null
            var scheduled = 0
            coordinator.applyPendingFocus(list) { scheduled++ }

            assertFalse(coordinator.hasPendingFocus)
            assertEquals(0, scheduled)
            coordinator.detach(list)
        }
    }

    @Test
    fun applyPendingFocusRetriesWhileLayingOutAndFocusesOnceChildAppears() {
        withAttachedList(count = 20, focusable = true, focusableInTouchMode = true) { _, list, _ ->
            val events = mutableListOf<Pair<Int, Long>>()
            val coordinator = HostFocusCoordinator()
            coordinator.attach(list) { position, id -> events.add(position to id) }

            var scheduled = 0
            assertTrue(coordinator.focusPosition(list, 15) { scheduled++ })
            assertTrue(coordinator.hasPendingFocus)
            assertEquals(1, scheduled)

            // Before layout materializes child 15, applyPendingFocus retries cleanly.
            coordinator.applyPendingFocus(list) { scheduled++ }
            assertTrue("Pending focus must retry while target position is still in bounds", coordinator.hasPendingFocus)
            assertEquals(2, scheduled)

            // After layout places child 15, applyPendingFocus grants focus and notifies once.
            layoutAndPump(list)
            coordinator.applyPendingFocus(list) { scheduled++ }
            assertFalse(coordinator.hasPendingFocus)
            assertEquals(15, coordinator.focusedPosition)
            assertEquals(listOf(15 to 1_015L), events)
            coordinator.detach(list)
        }
    }

    @Test
    fun applyPendingFocusStopsAfterMaxAttemptsAndAttemptsFinalFocusWhenChildPresent() {
        withAttachedList(count = 20, focusable = true, focusableInTouchMode = true) { _, list, _ ->
            val coordinator = HostFocusCoordinator()
            coordinator.attach(list, onItemFocused = null)

            // Case 1: Child never laid out across 16 retries; 17th call clears without rescheduling.
            assertTrue(coordinator.focusPosition(list, 18) {})
            var scheduled = 0
            repeat(16) {
                coordinator.applyPendingFocus(list) { scheduled++ }
                assertTrue(coordinator.hasPendingFocus)
            }
            assertEquals(16, scheduled)
            coordinator.applyPendingFocus(list) { scheduled++ }
            assertFalse(coordinator.hasPendingFocus)
            assertEquals(16, scheduled)

            // Case 2: Child is present, but view keeps layout requested until attempts exhaust.
            list.requestLayout()
            assertTrue(coordinator.focusPosition(list, 0) {})
            repeat(16) {
                list.requestLayout()
                coordinator.applyPendingFocus(list) {}
            }
            assertTrue(coordinator.hasPendingFocus)
            list.requestLayout()
            coordinator.applyPendingFocus(list) {}
            assertFalse(coordinator.hasPendingFocus)
            assertEquals(0, coordinator.focusedPosition)
            coordinator.detach(list)
        }
    }

    @Test
    fun focusPositionHandlesInvalidTargetsImmediateFocusAndNonFocusableChildren() {
        withAttachedList(
            count = 10,
            focusable = true,
            focusableInTouchMode = true,
            immediateScroll = true,
        ) { activity, list, _ ->
            val events = mutableListOf<Pair<Int, Long>>()
            val coordinator = HostFocusCoordinator()
            val other = ListView<Adapter>(activity, Orientation.vertical, SnapPosition.onScreen)

            // Detached / wrong view / out-of-bounds reject and clear pending state.
            assertFalse(coordinator.focusPosition(null, 0) {})
            coordinator.attach(list) { pos, id -> events.add(pos to id) }
            assertFalse(coordinator.focusPosition(other, 0) {})
            assertFalse(coordinator.focusPosition(list, -1) {})
            assertFalse(coordinator.focusPosition(list, 10) {})

            // Immediate focus on already-drawn visible child 1 when layout is not requested.
            assertTrue(coordinator.focusPosition(list, 1) {})
            assertFalse(coordinator.hasPendingFocus)
            assertEquals(1, coordinator.focusedPosition)
            assertEquals(listOf(1 to 1_001L), events)

            // Focusing the same position & same ID again does not double-fire callback.
            assertTrue(coordinator.focusPosition(list, 1) {})
            assertEquals(1, events.size)

            // Detached-from-window host fails fast and clears any pending request.
            val parent = list.parent as ViewGroup
            parent.removeView(list)
            assertFalse(coordinator.focusPosition(list, 0) {})
            coordinator.detach(list)
        }
    }

    @Test
    fun touchModeFocusFallsBackToRequestFocusFromTouchAndHandlesNonFocusableItems() {
        withAttachedList(
            count = 6,
            focusable = true,
            focusableInTouchMode = false,
            immediateScroll = true,
        ) { _, list, _ ->
            val attachInfo = requireNotNull(ReflectionHelpers.getField<Any?>(list, "mAttachInfo"))
            ReflectionHelpers.setField(attachInfo, "mInTouchMode", true)
            val coordinator = HostFocusCoordinator()
            coordinator.attach(list, onItemFocused = null)
            assertTrue(list.isInTouchMode)
            // Focusable but not focusableInTouchMode exercises requestFocusFromTouch fallback.
            assertTrue(coordinator.focusPosition(list, 0) {})
            assertFalse(coordinator.hasPendingFocus)
            assertEquals(0, coordinator.focusedPosition)
            coordinator.detach(list)
        }

        withAttachedList(
            count = 6,
            focusable = false,
            focusableInTouchMode = false,
            immediateScroll = true,
        ) { _, list, _ ->
            val attachInfo = requireNotNull(ReflectionHelpers.getField<Any?>(list, "mAttachInfo"))
            ReflectionHelpers.setField(attachInfo, "mInTouchMode", true)
            val coordinator = HostFocusCoordinator()
            coordinator.attach(list, onItemFocused = null)
            assertFalse(coordinator.focusPosition(list, 0) {})
            assertEquals(AdapterView.INVALID_POSITION, coordinator.focusedPosition)
            coordinator.detach(list)
        }
    }

    @Test
    fun globalFocusWindowAttachmentAndIdChangesSyncFocusedPositionCleanly() {
        withAttachedList(count = 8, focusable = true, focusableInTouchMode = true) { activity, list, adapter ->
            val events = mutableListOf<Pair<Int, Long>>()
            val coordinator = HostFocusCoordinator()
            val other = ListView<Adapter>(activity, Orientation.vertical, SnapPosition.onScreen)
            val outsideView = View(activity)

            // Global focus while detached is a safe no-op.
            coordinator.onGlobalFocusChanged(null, outsideView)
            coordinator.attach(list) { pos, id -> events.add(pos to id) }

            // Re-attaching window on wrong view no-ops; on attached view syncs cleanly.
            coordinator.onWindowAttachmentChanged(other, attached = true)
            coordinator.syncFocusState(other)
            coordinator.onWindowAttachmentChanged(list, attached = true)
            coordinator.syncFocusState(list)

            // Valid child focus triggers callback.
            val child0 = list.getChildAt(0)
            coordinator.onGlobalFocusChanged(null, child0)
            assertEquals(0, coordinator.focusedPosition)
            assertEquals(listOf(0 to 1_000L), events)

            // Same position with new stable item ID triggers callback again.
            adapter.updateItems(nextCount = 8, nextIdBase = 2_000L)
            layoutAndPump(list)
            coordinator.onGlobalFocusChanged(child0, list.getChildAt(0))
            assertEquals(listOf(0 to 1_000L, 0 to 2_000L), events)

            // Non-item focus targets (null, host itself, unrelated view) reset focusedPosition.
            coordinator.onGlobalFocusChanged(list.getChildAt(0), list)
            assertEquals(AdapterView.INVALID_POSITION, coordinator.focusedPosition)
            coordinator.onGlobalFocusChanged(list, null)
            assertEquals(AdapterView.INVALID_POSITION, coordinator.focusedPosition)
            coordinator.onGlobalFocusChanged(null, outsideView)
            assertEquals(AdapterView.INVALID_POSITION, coordinator.focusedPosition)

            // Null callback updates cleanly and window detach clears pending + focused state.
            coordinator.updateCallback(null)
            coordinator.onGlobalFocusChanged(null, list.getChildAt(0))
            assertEquals(0, coordinator.focusedPosition)
            assertTrue(coordinator.focusPosition(list, 7) {})
            coordinator.onWindowAttachmentChanged(list, attached = false)
            assertFalse(coordinator.hasPendingFocus)
            assertEquals(AdapterView.INVALID_POSITION, coordinator.focusedPosition)

            // applyPendingFocus with mismatched view clears pending cleanly.
            coordinator.onWindowAttachmentChanged(list, attached = true)
            assertTrue(coordinator.focusPosition(list, 7) {})
            coordinator.applyPendingFocus(other) {}
            assertFalse(coordinator.hasPendingFocus)

            // Null adapter resolves INVALID_POSITION without throwing.
            list.adapter = null
            coordinator.onGlobalFocusChanged(null, outsideView)
            assertEquals(AdapterView.INVALID_POSITION, coordinator.focusedPosition)
            coordinator.detach(list)
        }
    }

    private fun withAttachedList(
        count: Int,
        focusable: Boolean,
        focusableInTouchMode: Boolean,
        immediateScroll: Boolean = false,
        block: (ComponentActivity, ListView<Adapter>, MutableBridgeAdapter) -> Unit,
    ) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        val container = FrameLayout(activity)
        val adapter =
            MutableBridgeAdapter(
                initialCount = count,
                itemWidth = 360,
                itemHeight = 120,
                itemsFocusable = focusable,
                itemsFocusableInTouchMode = focusableInTouchMode,
            )
        val list =
            if (immediateScroll) {
                object : ListView<Adapter>(activity, Orientation.vertical, SnapPosition.onScreen) {
                    override fun scrollToPosition(position: Int) = Unit
                }
            } else {
                ListView<Adapter>(activity, Orientation.vertical, SnapPosition.onScreen)
            }
        try {
            list.adapter = adapter
            container.addView(list, ViewGroup.LayoutParams(360, 480))
            activity.setContentView(container)
            layoutAndPump(list, 360, 480)
            block(activity, list, adapter)
        } finally {
            list.adapter = null
            controller.close()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }
}
