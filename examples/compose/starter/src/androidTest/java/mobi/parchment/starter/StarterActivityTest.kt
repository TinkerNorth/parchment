// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.starter

import android.graphics.Rect
import android.os.SystemClock
import android.util.TypedValue
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewTreeObserver
import android.widget.AdapterView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.test.core.app.ActivityScenario.ActivityAction
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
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
import mobi.parchment.compose.library.R as Host

@RunWith(AndroidJUnit4::class)
class StarterActivityTest {
    @get:Rule val activity = ActivityScenarioRule(StarterActivity::class.java)

    @Test fun recreationKeepsTheSelectedPrintAndLeadingEdge() {
        val reading = selectPrint()
        activity.scenario.recreate()
        val restored = awaitFrame()
        activity.scenario.onActivity(reading::verifyRecreated)
        reading.verifyRestored(restored)
    }

    @Test fun prependingShiftsBothPositionsAndSurvivesRecreation() {
        val edited = prependWhileReading()
        activity.scenario.recreate()
        val restored = editedFrame()
        activity.scenario.onActivity(edited::verifyReleased)
        activity.scenario.onActivity(restored::scrollToStart)
        assertEquals(Card(0, 0L, "Print 00"), awaitFrame().leading)
    }

    @Test fun hidingKeepsTheAdapterAndRecreationWhileHiddenKeepsTheReading() {
        val edited = prependWhileReading()
        hideShelf(edited)
        press("Show shelf")
        val shown = editedFrame()
        assertSame(edited.adapter, shown.adapter)

        hideShelf(shown)
        activity.scenario.recreate()
        awaitHidden("Show shelf")
        press("Show shelf")
        editedFrame()
    }

    @Test fun removingTheShelfDiscardsTheEditAndReadingPosition() {
        val edited = prependWhileReading()
        hideShelf(edited)
        press("Remove shelf")
        awaitHidden("New shelf")
        press("New shelf")
        val fresh = initialFrame()
        assertNotSame(edited.adapter, fresh.adapter)
        fresh.verifyPanel()
    }

    @Test fun removingIgnoresAQueuedShowAndStaysRemovedThroughRecreation() {
        val edited = prependWhileReading()
        hideShelf(edited)
        activity.scenario.onActivity(::removeAndTryToShow)
        awaitHidden("New shelf")
        activity.scenario.recreate()
        awaitHidden("New shelf")
        press("New shelf")
        initialFrame().verifyPanel()
    }

    private fun removeAndTryToShow(screen: StarterActivity) {
        val panel = screen.window.decorView
        val show = requireNotNull(panel.labelled("Show shelf"))
        Press("Remove shelf").perform(screen)
        show.performClick()
    }

    @Test fun releasingAddAfterHidingDoesNotRemoveTheShelf() {
        val reading = selectPrint()
        val add = hold("Add print", "Remove shelf")
        hideShelf(reading)
        activity.scenario.onActivity(add::release)
        awaitHidden("Show shelf")

        tap("Show shelf")
        val shown = awaitFrame()
        assertSame(reading.adapter, shown.adapter)
        reading.verifyRestored(shown)
        shown.verifyPanel()
        tap("Add print")
        editedFrame()
    }

    @Test fun releasingShowAfterRemovalDoesNotStartANewShelf() {
        val edited = prependWhileReading()
        hideShelf(edited)
        val show = hold("Show shelf", "New shelf")
        tap("Remove shelf")
        awaitHidden("New shelf")
        activity.scenario.onActivity(show::release)
        awaitHidden("New shelf")

        tap("New shelf")
        val fresh = initialFrame()
        assertNotSame(edited.adapter, fresh.adapter)
        fresh.verifyPanel()
    }

    @Test fun newShelfKeepsTheFocusedActionVisibleWhenTheRowWraps() {
        initialFrame()
        press("Hide shelf")
        awaitHidden("Show shelf")
        press("Remove shelf")
        awaitHidden("New shelf")
        activity.scenario.onActivity(::compactPanel)
        awaitHidden("New shelf")
        activity.scenario.onActivity(::focusNewShelf)
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_ENTER)
        initialFrame()
        activity.scenario.onActivity(::verifyFocusedAction)
    }

    private fun compactPanel(screen: StarterActivity) {
        val density = screen.resources.displayMetrics.density
        val panel = screen.findViewById<ScrollView>(R.id.print_panel)
        val screenContent = panel.parent as LinearLayout
        screenContent.fitsSystemWindows = false
        screenContent.setPadding(0, 0, 0, 0)
        val window = screenContent.layoutParams
        window.width = (320 * density).toInt()
        window.height = (240 * density).toInt()
        screenContent.layoutParams = window
        val shelf = screen.findViewById<View>(R.id.print_shelf)
        val compact = shelf.layoutParams
        compact.height = (128 * density).toInt()
        shelf.layoutParams = compact
        screen.findViewById<TextView>(R.id.print_toggle).setTextSize(TypedValue.COMPLEX_UNIT_DIP, 28f)
        screen.findViewById<TextView>(R.id.print_hint).setTextSize(TypedValue.COMPLEX_UNIT_DIP, 30f)
        screen.findViewById<TextView>(R.id.print_title).setTextSize(TypedValue.COMPLEX_UNIT_DIP, 44f)
        screen.findViewById<TextView>(R.id.print_count).setTextSize(TypedValue.COMPLEX_UNIT_DIP, 30f)
    }

    private fun focusNewShelf(screen: StarterActivity) {
        val toggle = screen.findViewById<TextView>(R.id.print_toggle)
        assertTrue(toggle.requestFocusFromTouch())
        val panel = screen.findViewById<ScrollView>(R.id.print_panel)
        panel.scrollTo(0, panel.getChildAt(0).height)
        verifyFocusedAction(screen)
    }

    private fun verifyFocusedAction(screen: StarterActivity) {
        val toggle = screen.findViewById<TextView>(R.id.print_toggle)
        assertTrue(toggle.isFocused)
        val visible = Rect()
        val panelHeight = screen.findViewById<View>(R.id.print_panel).height
        assertTrue("Button ${toggle.height}px should fit in ${panelHeight}px", toggle.height <= panelHeight)
        assertTrue(toggle.getLocalVisibleRect(visible))
        assertEquals(toggle.text.toString(), toggle.height, visible.height())
    }

    private fun initialFrame(): Reading {
        val initial = awaitFrame()
        assertEquals(40, initial.count)
        assertEquals(Card(0, 1L, "Print 01"), initial.leading)
        assertEquals(0, initial.left)
        assertEquals(Card(AdapterView.INVALID_POSITION, AdapterView.INVALID_ROW_ID, null), initial.selected)
        return initial
    }

    private fun selectPrint(): Reading {
        val initial = initialFrame()
        activity.scenario.onActivity(initial::selectPrint)
        val reading = awaitFrame()
        assertEquals(Card(17, 18L, "Print 18"), reading.leading)
        assertEquals(-24, reading.left)
        assertEquals(Card(18, 19L, "Print 19"), reading.selected)
        return reading
    }

    private fun prependWhileReading(): Reading {
        val reading = selectPrint()
        reading.verifyPanel()
        press("Add print")
        val edited = editedFrame()
        assertSame(reading.adapter, edited.adapter)
        return edited
    }

    private fun editedFrame(): Reading {
        val edited = awaitFrame()
        assertEquals(41, edited.count)
        assertEquals(Card(18, 18L, "Print 18"), edited.leading)
        assertEquals(-24, edited.left)
        assertEquals(Card(19, 19L, "Print 19"), edited.selected)
        edited.verifyPanel()
        return edited
    }

    private fun hideShelf(reading: Reading) {
        press("Hide shelf")
        awaitHidden("Show shelf")
        activity.scenario.onActivity(reading::verifyReleased)
    }

    private fun press(label: String) {
        activity.scenario.onActivity(Press(label))
    }

    private fun tap(label: String) {
        activity.scenario.onActivity(Touch(label)::tap)
    }

    private fun hold(
        label: String,
        reboundLabel: String,
    ): Touch {
        val touch = Touch(label, reboundLabel)
        activity.scenario.onActivity(touch::hold)
        assertTrue(label, touch.ready.await(8, TimeUnit.SECONDS))
        activity.scenario.onActivity(touch::verifyPressed)
        return touch
    }

    private class Touch(
        private val label: String,
        private val reboundLabel: String = label,
    ) {
        val ready = CountDownLatch(1)
        private lateinit var button: View
        private var downTime = 0L

        fun tap(screen: StarterActivity) {
            begin(screen)
            release(screen)
        }

        fun hold(screen: StarterActivity) {
            begin(screen)
            val delay = ViewConfiguration.getTapTimeout().toLong()
            assertTrue(button.postDelayed(ready::countDown, delay))
        }

        private fun begin(screen: StarterActivity) {
            button = requireNotNull(screen.window.decorView.labelled(label))
            assertTrue(label, button.isEnabled)
            assertTrue(label, button.hasOnClickListeners())
            downTime = SystemClock.uptimeMillis()
            dispatch(MotionEvent.ACTION_DOWN)
        }

        fun verifyPressed(screen: StarterActivity) {
            assertSame(button, screen.window.decorView.labelled(label))
            assertTrue(label, button.isPressed)
        }

        fun release(screen: StarterActivity) {
            assertSame(button, screen.window.decorView.labelled(reboundLabel))
            assertTrue(reboundLabel, button.isEnabled)
            assertTrue(reboundLabel, button.hasOnClickListeners())
            dispatch(MotionEvent.ACTION_UP)
        }

        private fun dispatch(action: Int) {
            val x = button.width / 2f
            val y = button.height / 2f
            val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0)
            try {
                event.source = InputDevice.SOURCE_TOUCHSCREEN
                assertTrue(label, button.dispatchTouchEvent(event))
            } finally {
                event.recycle()
            }
        }
    }

    private class Press(
        private val label: String,
    ) : ActivityAction<StarterActivity> {
        override fun perform(activity: StarterActivity) {
            val button = requireNotNull(activity.window.decorView.labelled(label)) { "Missing button: $label" }
            assertTrue(label, button.isEnabled)
            assertTrue(label, button.isClickable)
            assertTrue(label, button.performClick())
        }
    }

    private fun awaitHidden(action: String) {
        val frame = Frame(action)
        activity.scenario.onActivity(frame)
        assertTrue("Expected $action without a shelf", frame.drawn.await(8, TimeUnit.SECONDS))
        activity.scenario.onActivity(HiddenPanel(action))
    }

    private class HiddenPanel(
        private val action: String,
    ) : ActivityAction<StarterActivity> {
        override fun perform(activity: StarterActivity) {
            val hint = activity.findViewById<TextView>(R.id.print_hint)
            val expected =
                if (action == "Show shelf") {
                    "Show the shelf to return to your place."
                } else {
                    "Start again with the original 40 prints."
                }
            assertEquals(expected, hint.text.toString())
            val count = activity.findViewById<TextView>(R.id.print_count)
            val hidden = action == "Show shelf"
            assertEquals(if (hidden) "Shelf hidden" else "Shelf removed", count.text.toString())
            assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, count.accessibilityLiveRegion)
            val edit = activity.findViewById<View>(R.id.print_edit)
            assertEquals(if (hidden) View.VISIBLE else View.GONE, edit.visibility)
            assertEquals(View.GONE, activity.findViewById<View>(R.id.print_shelf).visibility)
        }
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
        val adapter = host.adapter
        val count = host.count
        private val edit = host.rootView.findViewById<View>(R.id.print_edit)
        private val toggle = host.rootView.findViewById<View>(R.id.print_toggle)
        private val controlsBound = edit.hasOnClickListeners() && toggle.hasOnClickListeners()
        private val addEnabled = host.rootView.labelled("Add print")?.isEnabled
        private val countShown = host.rootView.labelled("$count prints") != null
        private val hint =
            host.rootView
                .findViewById<TextView>(R.id.print_hint)
                .text
                .toString()

        fun verifyPanel() {
            assertEquals("Add print enabled", count == 40, addEnabled)
            assertTrue("Expected $count prints", countShown)
            val expected =
                if (count == 40) {
                    "Swipe sideways or use the arrow keys."
                } else {
                    "Scroll back to the start to see Print 00."
                }
            assertEquals(expected, hint)
        }

        fun verifyRestored(restored: Reading) {
            assertEquals(count, restored.count)
            assertEquals(leading, restored.leading)
            assertEquals(left, restored.left)
            assertEquals(selected, restored.selected)
        }

        fun selectPrint(screen: StarterActivity) {
            assertSame(host, screen.findViewById<View>(Host.id.compose_shelf))
            assertTrue(adapter.hasStableIds())
            val width = host.getChildAt(0).width
            val distance = 17 * width + 24
            assertEquals(distance, host.scrollByPixels(distance))
            host.setSelection(18)
        }

        fun scrollToStart(screen: StarterActivity) {
            assertSame(host, screen.findViewById<View>(Host.id.compose_shelf))
            host.scrollToPosition(0)
        }

        fun verifyReleased(screen: StarterActivity) {
            assertNotSame(host, screen.findViewById<View>(Host.id.compose_shelf))
            assertFalse(host.isAttachedToWindow)
            assertNull(host.adapter)
        }

        fun verifyRecreated(screen: StarterActivity) {
            verifyReleased(screen)
            assertTrue("Both buttons had listeners before recreation", controlsBound)
            assertNotSame(edit, screen.findViewById<View>(R.id.print_edit))
            assertNotSame(toggle, screen.findViewById<View>(R.id.print_toggle))
            assertFalse(edit.hasOnClickListeners())
            assertFalse(toggle.hasOnClickListeners())
        }
    }

    private class Frame(
        private val hiddenAction: String? = null,
    ) : ActivityAction<StarterActivity>,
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
            val shelf = root.findViewById<ListView<*>>(Host.id.compose_shelf)
            if (hiddenAction != null) {
                if (shelf == null && root.labelled(hiddenAction) != null) finish()
            } else if (shelf != null && shelf.isShown && !shelf.isLayoutRequested) {
                recordVisibleCard(shelf)
            }
            return true
        }

        private fun recordVisibleCard(shelf: ListView<*>) {
            for (index in 0 until shelf.childCount) {
                val card = shelf.getChildAt(index)
                if (card.right > 0 && card.left < shelf.width) {
                    record(shelf, card)
                    break
                }
            }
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
            finish()
        }

        private fun finish() {
            root.viewTreeObserver.removeOnPreDrawListener(this)
            drawn.countDown()
        }
    }
}

private fun View.labelled(label: String): View? {
    val matches = ArrayList<View>()
    findViewsWithText(matches, label, View.FIND_VIEWS_WITH_TEXT)
    return matches.singleOrNull { it.isShown && it is TextView && it.text.toString() == label }
}
