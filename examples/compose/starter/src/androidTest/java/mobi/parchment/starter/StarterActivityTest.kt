// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.starter

import android.view.View
import android.view.ViewTreeObserver
import android.widget.AdapterView
import android.widget.TextView
import androidx.test.core.app.ActivityScenario.ActivityAction
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import mobi.parchment.compose.library.R
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class StarterActivityTest {
    @get:Rule val activity = ActivityScenarioRule(StarterActivity::class.java)

    @Test fun recreationKeepsTheSelectedPrintAndLeadingEdge() {
        val initial = awaitFrame()
        assertEquals(Card(0, 1L, "Print 01"), initial.leading)
        assertEquals(0, initial.left)
        assertEquals(Card(AdapterView.INVALID_POSITION, AdapterView.INVALID_ROW_ID, null), initial.selected)

        activity.scenario.onActivity(initial::selectPrint)
        val reading = awaitFrame()
        assertEquals(Card(17, 18L, "Print 18"), reading.leading)
        assertEquals(-24, reading.left)
        assertEquals(Card(18, 19L, "Print 19"), reading.selected)

        activity.scenario.recreate()
        val restored = awaitFrame()
        activity.scenario.onActivity(reading::verifyReleased)
        assertEquals(reading.leading, restored.leading)
        assertEquals(reading.left, restored.left)
        assertEquals(reading.selected, restored.selected)
    }

    private fun awaitFrame(): Reading {
        val frame = Frame()
        activity.scenario.onActivity(frame)
        assertTrue("A print was visible at pre-draw", frame.drawn.await(8, TimeUnit.SECONDS))
        return frame.reading
    }

    private data class Card(
        val position: Int,
        val id: Long,
        val label: String?,
    )

    private class Reading(
        private val host: ListView<*>,
        val leading: Card,
        val left: Int,
        val selected: Card,
    ) {
        fun selectPrint(screen: StarterActivity) {
            assertSame(host, screen.findViewById<View>(R.id.compose_shelf))
            assertEquals(40, host.count)
            assertTrue(host.adapter.hasStableIds())
            val width = host.getChildAt(0).width
            val distance = 17 * width + 24
            assertEquals(distance, host.scrollByPixels(distance))
            host.setSelection(18)
        }

        fun verifyReleased(screen: StarterActivity) {
            assertNotSame(host, screen.findViewById<View>(R.id.compose_shelf))
            assertFalse(host.isAttachedToWindow)
            assertNull(host.adapter)
        }
    }

    private class Frame :
        ActivityAction<StarterActivity>,
        ViewTreeObserver.OnPreDrawListener {
        val drawn = CountDownLatch(1)
        lateinit var reading: Reading
        private lateinit var root: View

        override fun perform(activity: StarterActivity) {
            root = activity.window.decorView
            root.viewTreeObserver.addOnPreDrawListener(this)
            root.invalidate()
        }

        override fun onPreDraw(): Boolean {
            val shelf = root.findViewById<ListView<*>>(R.id.compose_shelf)
            if (shelf == null || !shelf.isShown || shelf.isLayoutRequested) return true
            for (index in 0 until shelf.childCount) {
                val card = shelf.getChildAt(index)
                if (card.right > 0 && card.left < shelf.width) {
                    record(shelf, card)
                    break
                }
            }
            return true
        }

        private fun record(
            shelf: ListView<*>,
            card: View,
        ) {
            val position = shelf.getPositionForView(card)
            val label = (card as? TextView)?.text?.toString()
            val leading = Card(position, shelf.getItemIdAtPosition(position), label)
            val selection = (shelf.selectedView as? TextView)?.text?.toString()
            val selected = Card(shelf.selectedItemPosition, shelf.selectedItemId, selection)
            reading = Reading(shelf, leading, card.left, selected)
            root.viewTreeObserver.removeOnPreDrawListener(this)
            drawn.countDown()
        }
    }
}
