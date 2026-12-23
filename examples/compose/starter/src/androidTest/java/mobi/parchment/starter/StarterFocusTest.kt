// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.starter

import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewTreeObserver
import android.widget.TextView
import androidx.core.view.isEmpty
import androidx.test.core.app.ActivityScenario.ActivityAction
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import mobi.parchment.compose.library.R as Host

@RunWith(AndroidJUnit4::class)
class StarterFocusTest {
    @get:Rule val activity = ActivityScenarioRule(StarterActivity::class.java)
    private val input = InstrumentationRegistry.getInstrumentation()

    @Test fun shiftTabReturnsToHideShelfAfterScrollingRight() {
        selectSixthPrint()
        val path = mutableListOf<String>()
        while (path.size < 6) {
            val focus = shiftTab()
            path.add(focus.label)
            if (focus.inPanel) break
        }
        assertEquals("Shift+Tab followed $path", "Hide shelf", path.last())
    }

    @Test fun tabReturnsToThePanelAfterScrollingRight() {
        selectSixthPrint()
        val path = mutableListOf<String>()
        while (path.size <= 40 - 6) {
            input.sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
            val focus = awaitFrame()
            path.add(focus.label)
            if (focus.inPanel) return
        }
        throw AssertionError("Tab stayed on the shelf: $path")
    }

    @Test fun shiftTabKeepsEachFocusedPrintFullyVisible() {
        selectSixthPrint()
        for (step in 1..6) {
            val focus = shiftTab()
            if (focus.inPanel) {
                assertTrue("Expected to reach the preceding print", step > 1)
                return
            }
            assertEquals("Print 0${6 - step}", focus.label)
            assertEquals(focus.label, focus.width, focus.visibleWidth)
        }
    }

    private fun selectSixthPrint() {
        awaitFrame()
        activity.scenario.onActivity(::focusFirstPrint)
        for (position in 2..6) {
            input.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
            assertEquals("Print 0$position", awaitFrame().label)
        }
    }

    private fun focusFirstPrint(screen: StarterActivity) {
        val shelf = screen.findViewById<ListView<*>>(Host.id.compose_shelf)
        assertTrue(shelf.getChildAt(0).requestFocusFromTouch())
    }

    private fun shiftTab(): Focus {
        val now = SystemClock.uptimeMillis()
        val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB, 0, KeyEvent.META_SHIFT_ON)
        input.sendKeySync(down)
        input.sendKeySync(KeyEvent.changeAction(down, KeyEvent.ACTION_UP))
        return awaitFrame()
    }

    private fun awaitFrame(): Focus {
        val frame = Frame()
        activity.scenario.onActivity(frame)
        assertTrue("Expected the shelf in a focused window", frame.drawn.await(8, TimeUnit.SECONDS))
        return frame.focus
    }

    private data class Focus(
        val label: String,
        val inPanel: Boolean,
        val width: Int,
        val visibleWidth: Int,
    )

    private class Frame :
        ActivityAction<StarterActivity>,
        ViewTreeObserver.OnPreDrawListener {
        val drawn = CountDownLatch(1)
        lateinit var focus: Focus
        private lateinit var root: View

        override fun perform(activity: StarterActivity) {
            root = activity.window.decorView
            root.viewTreeObserver.addOnPreDrawListener(this)
            root.invalidate()
        }

        override fun onPreDraw(): Boolean {
            if (!root.hasWindowFocus() || !ready()) {
                root.postInvalidateOnAnimation()
                return true
            }
            val target = root.findFocus()
            val label = (target as? TextView)?.text?.toString() ?: target?.javaClass?.simpleName.orEmpty()
            val inPanel = root.findViewById<View>(R.id.print_panel).hasFocus()
            val bounds = Rect()
            val visible = if (target?.getLocalVisibleRect(bounds) == true) bounds.width() else 0
            focus = Focus(label, inPanel, target?.width ?: 0, visible)
            root.viewTreeObserver.removeOnPreDrawListener(this)
            drawn.countDown()
            return true
        }

        private fun ready(): Boolean {
            val shelf = root.findViewById<ListView<*>>(Host.id.compose_shelf) ?: return false
            return !shelf.isLayoutRequested && !shelf.isEmpty()
        }
    }
}
