// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.ComposeView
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
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import mobi.parchment.compose.library.R as Host

private const val FOCUS_SHELF_ID = 1L
private const val FOCUS_PRINT_COUNT = 40
private const val PANEL_PADDING_DP = 16
private const val SHELF_HEIGHT_DP = 128
private const val CARD_MIN_WIDTH_DP = 136
private const val CARD_PADDING_DP = 14
private const val FOCUS_TIMEOUT_SECONDS = 8L
private const val FIRST_CONTROL_LABEL = "Add print"
private const val PRECEDING_CONTROL_LABEL = "Hide shelf"

@RunWith(AndroidJUnit4::class)
class ShelfKeyboardExitTest {
    @get:Rule val activity = ActivityScenarioRule(ShelfFocusPanelActivity::class.java)
    private val input = InstrumentationRegistry.getInstrumentation()

    @Test fun shiftTabReturnsToPrecedingControlAfterScrollingRight() {
        selectSixthPrint()
        val path = mutableListOf<String>()
        while (path.size <= 6) {
            val focus = shiftTab()
            path.add(focus.label)
            if (focus.inPanel) break
        }
        assertEquals("Shift+Tab followed $path", PRECEDING_CONTROL_LABEL, path.last())
    }

    @Test fun tabReturnsToPanelAfterScrollingRight() {
        selectSixthPrint()
        val path = mutableListOf<String>()
        while (path.size <= FOCUS_PRINT_COUNT - 6) {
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

    private fun focusFirstPrint(screen: ShelfFocusPanelActivity) {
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
        assertTrue(
            "Expected the shelf in a focused window",
            frame.drawn.await(FOCUS_TIMEOUT_SECONDS, TimeUnit.SECONDS),
        )
        return frame.focus
    }

    private data class Focus(
        val label: String,
        val inPanel: Boolean,
        val width: Int,
        val visibleWidth: Int,
    )

    private class Frame :
        ActivityAction<ShelfFocusPanelActivity>,
        ViewTreeObserver.OnPreDrawListener {
        val drawn = CountDownLatch(1)
        lateinit var focus: Focus
        private lateinit var screen: ShelfFocusPanelActivity
        private lateinit var root: View

        override fun perform(activity: ShelfFocusPanelActivity) {
            screen = activity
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
            val inPanel = screen.panel.hasFocus()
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

class ShelfFocusPanelActivity : ComponentActivity() {
    lateinit var panel: ScrollView
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val density = resources.displayMetrics.density
        val root =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                fitsSystemWindows = true
            }
        val controls =
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                val padding = (PANEL_PADDING_DP * density).toInt()
                setPadding(padding, padding, padding, padding)
                addView(actionButton(FIRST_CONTROL_LABEL))
                addView(actionButton(PRECEDING_CONTROL_LABEL))
            }
        panel =
            ScrollView(this).apply {
                isFocusable = false
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
                addView(
                    controls,
                    ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ),
                )
            }
        val shelfHost =
            ComposeView(this).apply {
                layoutParams =
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        (SHELF_HEIGHT_DP * density).toInt(),
                    )
                setContent { FocusShelf() }
            }
        root.addView(panel)
        root.addView(shelfHost)
        setContentView(
            root,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
    }

    private fun actionButton(label: String): Button =
        Button(this).apply {
            text = String.format(Locale.getDefault(), "%s", label)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

    @Composable
    private fun FocusShelf() {
        val state = rememberShelfStateStore()
        val adapter = remember { FocusPrintAdapter(resources.displayMetrics.density) }
        ParchmentShelf(shelfId = FOCUS_SHELF_ID, adapter = adapter, state = state)
    }
}

private class FocusPrintAdapter(
    density: Float,
) : BaseAdapter() {
    private val cardMinWidthPx = (CARD_MIN_WIDTH_DP * density).toInt()
    private val cardPaddingPx = (CARD_PADDING_DP * density).toInt()

    override fun getCount(): Int = FOCUS_PRINT_COUNT

    override fun hasStableIds(): Boolean = true

    override fun getItem(position: Int): Long = (position + 1).toLong()

    override fun getItemId(position: Int): Long = (position + 1).toLong()

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View {
        val card =
            convertView as? TextView
                ?: TextView(parent.context).apply {
                    layoutParams =
                        ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                    minWidth = cardMinWidthPx
                    gravity = Gravity.CENTER
                    isFocusable = true
                    maxLines = 2
                    setPadding(cardPaddingPx, cardPaddingPx, cardPaddingPx, cardPaddingPx)
                }
        card.text = String.format(Locale.getDefault(), "Print %02d", position + 1)
        return card
    }
}
