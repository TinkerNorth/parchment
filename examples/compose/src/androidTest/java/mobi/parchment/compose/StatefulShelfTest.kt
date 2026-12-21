// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewTreeObserver
import android.widget.Adapter
import androidx.core.view.ViewConfigurationCompat
import androidx.test.core.app.ActivityScenario.ActivityAction
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import mobi.parchment.compose.library.R
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class StatefulShelfTest {
    @get:Rule val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test fun switchedAndRecreatedShelvesRetainTheirOwnSelectionAndPixel() {
        val initial = awaitFrame(1000L, null)
        activity.scenario.onActivity(::selectPrint)
        val reading = awaitFrame(1000L, 1018L)
        assertEquals(1017L, reading.leadingId)
        assertEquals(-24, reading.left)

        activity.scenario.onActivity(ShelfConsumerActivity::selectSecondShelf)
        val second = awaitFrame(2000L, null)
        assertSame(initial.host, second.host)
        activity.scenario.onActivity(::selectDifferentPrint)
        val secondReading = awaitFrame(2000L, 2027L)
        assertEquals(2026L, secondReading.leadingId)
        assertEquals(-41, secondReading.left)

        activity.scenario.onActivity(ShelfConsumerActivity::selectFirstShelf)
        val restored = awaitFrame(1000L, 1018L)
        assertSame(reading.host, restored.host)
        assertEquals(reading.leadingId, restored.leadingId)
        assertEquals(reading.left, restored.left)

        activity.scenario.recreate()
        val recreated = awaitFrame(1000L, 1018L)
        assertNotSame(reading.host, recreated.host)
        assertEquals(reading.leadingId, recreated.leadingId)
        assertEquals(reading.left, recreated.left)

        activity.scenario.onActivity(ShelfConsumerActivity::selectSecondShelf)
        val secondRestored = awaitFrame(2000L, 2027L)
        assertEquals(secondReading.leadingId, secondRestored.leadingId)
        assertEquals(secondReading.left, secondRestored.left)
    }

    @Test fun removingTheShelfReleasesTheAdapterAndRestoresItsHistoryOnReturn() {
        val first = awaitFrame(1000L, null)
        activity.scenario.onActivity(::selectPrint)
        val reading = awaitFrame(1000L, 1018L)
        val removal = Removal(first.host)
        activity.scenario.onActivity(removal)
        assertTrue("Compose detached the removed Android view", removal.detached.await(8, TimeUnit.SECONDS))
        activity.scenario.onActivity(removal::verifyReleasedAndShowShelf)
        val returned = awaitFrame(1000L, 1018L)
        assertNotSame(first.host, returned.host)
        assertEquals(reading.leadingId, returned.leadingId)
        assertEquals(reading.left, returned.left)
    }

    @Test fun deactivatedShelfReusesTheViewAndRestoresItsReadingPosition() {
        val reading = deactivateWhileReading()
        activity.scenario.onActivity(ShelfConsumerActivity::activateShelf)
        val resumed = awaitFrame(1000L, 1018L)
        assertSame(reading.host, resumed.host)
        assertEquals(reading.leadingId, resumed.leadingId)
        assertEquals(reading.left, resumed.left)
    }

    @Test fun releasingADeactivatedShelfNeedsNoInterveningBind() {
        val reading = deactivateWhileReading()
        val removal = Removal(reading.host)
        activity.scenario.onActivity(removal::discard)
        assertTrue("Compose removed the inactive shelf", removal.hidden.await(8, TimeUnit.SECONDS))
        activity.scenario.onActivity(removal::verifyReleasedAndShowShelf)
        val returned = awaitFrame(1000L, 1018L)
        assertNotSame(reading.host, returned.host)
        assertEquals(reading.leadingId, returned.leadingId)
        assertEquals(reading.left, returned.left)
    }

    private fun deactivateWhileReading(): Reading {
        val first = awaitFrame(1000L, null)
        activity.scenario.onActivity(::selectPrint)
        val reading = awaitFrame(1000L, 1018L)
        val removal = Removal(first.host, ShelfConsumerActivity::deactivateShelf)
        activity.scenario.onActivity(removal)
        assertTrue("Compose detached the inactive shelf", removal.detached.await(8, TimeUnit.SECONDS))
        activity.scenario.onActivity(removal::verifyReset)
        return reading
    }

    private class Removal(
        private val shelf: ListView<Adapter>,
        private val remove: (ShelfConsumerActivity) -> Unit = ShelfConsumerActivity::hideShelf,
    ) : ActivityAction<ShelfConsumerActivity>,
        View.OnAttachStateChangeListener {
        val detached = CountDownLatch(1)
        lateinit var hidden: CountDownLatch

        override fun perform(activity: ShelfConsumerActivity) {
            shelf.addOnAttachStateChangeListener(this)
            remove(activity)
        }

        override fun onViewAttachedToWindow(view: View) = Unit

        override fun onViewDetachedFromWindow(view: View) {
            view.removeOnAttachStateChangeListener(this)
            detached.countDown()
        }

        fun verifyReset(activity: ShelfConsumerActivity) {
            assertNull(activity.findViewById<View>(R.id.compose_shelf))
            assertNull(shelf.adapter)
        }

        fun discard(activity: ShelfConsumerActivity) {
            hidden = activity.hidden
            activity.hideShelf()
        }

        fun verifyReleasedAndShowShelf(activity: ShelfConsumerActivity) {
            assertNull(shelf.adapter)
            activity.activateShelf()
            activity.showShelf()
        }
    }

    private fun selectPrint(screen: ShelfConsumerActivity) = readCard(screen, 18, 24)

    private fun selectDifferentPrint(screen: ShelfConsumerActivity) = readCard(screen, 27, 41)

    private fun readCard(
        screen: ShelfConsumerActivity,
        position: Int,
        inset: Int,
    ) {
        val shelf = screen.shelf()
        val distance = (position - 1) * shelf.getChildAt(0).width + inset
        val factor =
            ViewConfigurationCompat.getScaledHorizontalScrollFactor(
                ViewConfiguration.get(screen),
                screen,
            )
        val properties = MotionEvent.PointerProperties()
        properties.id = 0
        properties.toolType = MotionEvent.TOOL_TYPE_MOUSE
        val coords = MotionEvent.PointerCoords()
        coords.setAxisValue(MotionEvent.AXIS_HSCROLL, (distance + 0.5f) / factor)
        val time = SystemClock.uptimeMillis()
        val event =
            MotionEvent.obtain(
                time,
                time,
                MotionEvent.ACTION_SCROLL,
                1,
                arrayOf(properties),
                arrayOf(coords),
                0,
                0,
                1f,
                1f,
                1,
                0,
                InputDevice.SOURCE_MOUSE,
                0,
            )
        try {
            assertTrue(shelf.dispatchGenericMotionEvent(event))
            shelf.setSelection(position)
        } finally {
            event.recycle()
        }
    }

    private fun awaitFrame(
        firstId: Long,
        selection: Long?,
    ): Reading {
        val frame = Frame(firstId, selection)
        activity.scenario.onActivity(frame)
        val placed = frame.drawn.await(8, TimeUnit.SECONDS)
        assertTrue("Expected shelf $firstId selection $selection. Last pre-draw ${frame.observed}", placed)
        return requireNotNull(frame.reading)
    }

    private data class Reading(
        val host: ListView<Adapter>,
        val leadingId: Long,
        val left: Int,
    )

    private class Frame(
        private val firstId: Long,
        private val selection: Long?,
    ) : ActivityAction<ShelfConsumerActivity>,
        ViewTreeObserver.OnPreDrawListener {
        val drawn = CountDownLatch(1)
        var reading: Reading? = null

        @Volatile var observed: String = "none"
        private lateinit var root: View

        override fun perform(activity: ShelfConsumerActivity) {
            root = activity.window.decorView
            root.viewTreeObserver.addOnPreDrawListener(this)
            root.invalidate()
        }

        override fun onPreDraw(): Boolean {
            val shelf = root.findViewById<ListView<Adapter>>(R.id.compose_shelf) ?: return true
            val shelfId = shelf.adapter?.getItemId(0)
            val selectedId = shelf.selectedItemId
            observed = "shelf=$shelfId selected=$selectedId " +
                "children=${shelf.childCount} size=${shelf.width}x${shelf.height}"
            val expectedShelf = shelfId == firstId
            val expectedSelection = selection == null || selectedId == selection
            if (expectedShelf && expectedSelection) recordFirstVisibleCard(shelf)
            return true
        }

        private fun recordFirstVisibleCard(shelf: ListView<Adapter>) {
            for (index in 0 until shelf.childCount) {
                val card = shelf.getChildAt(index)
                if (card.right > 0 && card.left < shelf.width) {
                    val position = shelf.getPositionForView(card)
                    reading = Reading(shelf, shelf.getItemIdAtPosition(position), card.left)
                    root.viewTreeObserver.removeOnPreDrawListener(this)
                    drawn.countDown()
                    return
                }
            }
        }
    }
}
