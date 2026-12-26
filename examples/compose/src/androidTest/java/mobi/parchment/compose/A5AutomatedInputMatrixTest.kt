// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.Context
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.Settings
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.InputDeviceCompat
import androidx.core.view.MotionEventCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isNotEmpty
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.ItemAspectRatios
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.listview.ListView
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlin.math.roundToInt

private const val MATRIX_ITEM_COUNT = 60
private const val ROW_EXTENT_PX = 110
private const val SHELF_ITEM_WIDTH_PX = 140
private const val COMPACT_WIDTH_DP = 320
private const val MEDIUM_WIDTH_DP = 600
private const val EXPANDED_WIDTH_DP = 840
private const val VIEWPORT_HEIGHT_PX = 520
private const val VIEWPORT_WIDTH_PX = 480
private const val SHELF_HEIGHT_PX = 240
private const val ANCHOR_POSITION = 18
private const val IME_INSET_PX = 220
private const val WAIT_TIMEOUT_MS = 8_000L

@RunWith(AndroidJUnit4::class)
class A5AutomatedInputMatrixTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun keyboardNavigationCoversVerticalTabArrowsHomeEndAndPageKeys() =
        runBlocking {
            val screen = screen()
            val listView =
                withContext(Dispatchers.Main) {
                    val view = mountVerticalList(screen, 5101L)
                    assertTrue(view.getChildAt(0).requestFocus())
                    awaitFrames(2)
                    view
                }
            assertEquals(0, focusedPositionOnMain(listView))

            sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
            val afterDown = focusedPositionOnMain(listView)
            assertTrue("DPAD_DOWN advances focus beyond 0, got $afterDown", afterDown > 0)

            sendKey(KeyEvent.KEYCODE_TAB)
            val afterTab = focusedPositionOnMain(listView)
            assertTrue("TAB advances focus beyond $afterDown, got $afterTab", afterTab > afterDown)

            sendKey(KeyEvent.KEYCODE_TAB, KeyEvent.META_SHIFT_ON)
            val afterShiftTab = focusedPositionOnMain(listView)
            assertTrue("Shift+TAB moves back from $afterTab, got $afterShiftTab", afterShiftTab < afterTab)

            sendKey(KeyEvent.KEYCODE_DPAD_UP)
            val afterUp = focusedPositionOnMain(listView)
            assertTrue("DPAD_UP moves back from $afterShiftTab, got $afterUp", afterUp <= afterShiftTab)

            sendKey(KeyEvent.KEYCODE_PAGE_DOWN)
            assertTrue("PAGE_DOWN advances viewport", firstVisibleOnMain(listView) > 0)

            sendKey(KeyEvent.KEYCODE_MOVE_END)
            val afterEnd = lastVisibleOnMain(listView)
            assertTrue("MOVE_END reaches tail, got $afterEnd", afterEnd >= MATRIX_ITEM_COUNT - 2)

            sendKey(KeyEvent.KEYCODE_PAGE_UP)
            assertTrue("PAGE_UP scrolls back from tail", lastVisibleOnMain(listView) < afterEnd)

            sendKey(KeyEvent.KEYCODE_MOVE_HOME)
            assertEquals(0, firstVisibleOnMain(listView))
        }

    @Test
    fun keyboardNavigationCoversHorizontalShelfDpadArrows() =
        runBlocking {
            val screen = screen()
            val shelfView =
                withContext(Dispatchers.Main) {
                    val view = mountHorizontalShelf(screen, 5102L, LayoutDirection.Ltr)
                    assertTrue(view.getChildAt(0).requestFocus())
                    awaitFrames(2)
                    view
                }
            assertEquals(0, focusedPositionOnMain(shelfView))

            sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
            val afterRight = focusedPositionOnMain(shelfView)
            assertTrue("DPAD_RIGHT moves right, got $afterRight", afterRight > 0)

            sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
            val afterLeft = focusedPositionOnMain(shelfView)
            assertTrue("DPAD_LEFT moves left from $afterRight, got $afterLeft", afterLeft < afterRight)
        }

    @Test
    fun mouseWheelAndRotaryEncoderScrollVerticalListAndDeliverHover() =
        runBlocking {
            val screen = screen()
            withContext(Dispatchers.Main) {
                val hoverEvents = mutableListOf<Int>()
                val listView = mountVerticalList(screen, 5103L) { action -> hoverEvents.add(action) }
                val initialTop = listView.getChildAt(0).top
                val centerX = listView.width * 0.5f
                val firstChildCenterY = (listView.getChildAt(0).top + listView.getChildAt(0).bottom) * 0.5f

                dispatchHover(listView, MotionEvent.ACTION_HOVER_ENTER, centerX, firstChildCenterY)
                dispatchHover(listView, MotionEvent.ACTION_HOVER_EXIT, centerX, firstChildCenterY)
                assertTrue(
                    "Child observes hover enter, saw $hoverEvents",
                    MotionEvent.ACTION_HOVER_ENTER in hoverEvents,
                )

                val wheelHandled =
                    dispatchCenteredScroll(listView, InputDevice.SOURCE_MOUSE, MotionEvent.AXIS_VSCROLL, -3f)
                awaitFrames(3)
                assertTrue("Mouse VSCROLL handled", wheelHandled)
                assertTrue(
                    "Mouse VSCROLL scrolls list forward",
                    listView.firstVisiblePosition > 0 || listView.getChildAt(0).top < initialTop,
                )

                val posBeforeRotary = listView.firstVisiblePosition
                val topBeforeRotary = listView.getChildAt(0).top
                val rotaryHandled =
                    dispatchCenteredScroll(
                        listView,
                        InputDeviceCompat.SOURCE_ROTARY_ENCODER,
                        MotionEventCompat.AXIS_SCROLL,
                        -3f,
                    )
                awaitFrames(3)
                assertTrue("Rotary scroll handled", rotaryHandled)
                assertTrue(
                    "Rotary AXIS_SCROLL advances list",
                    listView.firstVisiblePosition > posBeforeRotary || listView.getChildAt(0).top < topBeforeRotary,
                )
            }
        }

    @Test
    fun mouseHorizontalWheelScrollsHorizontalShelf() =
        runBlocking {
            val screen = screen()
            withContext(Dispatchers.Main) {
                val shelfView = mountHorizontalShelf(screen, 5104L, LayoutDirection.Ltr)
                val initialLeft = shelfView.getChildAt(0).left
                val handled = dispatchCenteredScroll(shelfView, InputDevice.SOURCE_MOUSE, MotionEvent.AXIS_HSCROLL, 3f)
                awaitFrames(3)
                assertTrue("Mouse HSCROLL handled", handled)
                assertTrue(
                    "Mouse HSCROLL scrolls shelf",
                    shelfView.firstVisiblePosition > 0 || shelfView.getChildAt(0).left < initialLeft,
                )
            }
        }

    @Test
    fun adaptiveWidthBreakpointsPreserveAnchorAcrossCompactMediumExpanded() =
        runBlocking {
            val screen = screen()
            withContext(Dispatchers.Main) {
                val density = screen.resources.displayMetrics.density
                val columnsState = mutableIntStateOf(2)
                val container = FrameLayout(screen)
                val host = ComposeView(screen)
                val adapter = MatrixMasonryAdapter(screen, MATRIX_ITEM_COUNT)
                val store = ShelfStateStore()
                host.setContent {
                    ParchmentMasonryGrid(
                        gridId = 5105L,
                        adapter = adapter,
                        columns = columnsState.intValue,
                        state = store,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                val compactPx = (COMPACT_WIDTH_DP * density).roundToInt()
                container.addView(host, FrameLayout.LayoutParams(compactPx, VIEWPORT_HEIGHT_PX))
                screen.setContentView(container)

                val grid = awaitHostView<MasonryGridView<*>>(host)
                awaitFrames(2)
                grid.scrollToPosition(ANCHOR_POSITION)
                awaitFrames(2)
                assertTrue("Anchor visible at compact width", isPositionVisible(grid, ANCHOR_POSITION))

                val breakpoints =
                    listOf(
                        Pair(MEDIUM_WIDTH_DP, 3),
                        Pair(EXPANDED_WIDTH_DP, 4),
                        Pair(MEDIUM_WIDTH_DP, 3),
                        Pair(COMPACT_WIDTH_DP, 2),
                    )
                for ((widthDp, cols) in breakpoints) {
                    val widthPx = (widthDp * density).roundToInt()
                    columnsState.intValue = cols
                    host.layoutParams = FrameLayout.LayoutParams(widthPx, VIEWPORT_HEIGHT_PX)
                    host.requestLayout()
                    awaitFrames(4)
                    assertEquals(widthPx, grid.width)
                    assertBoundedChildren(grid, widthPx)
                    assertTrue("Anchor stays visible at ${widthDp}dp", isPositionVisible(grid, ANCHOR_POSITION))
                }
            }
        }

    @Test
    fun windowInsetsImeFontScaleRtlAndReducedMotionMatrix() =
        runBlocking {
            val screen = screen()
            withContext(Dispatchers.Main) {
                verifyImeAndFontScale(screen)
                verifyRtlAndReducedMotion(screen)
            }
        }

    private suspend fun verifyImeAndFontScale(screen: ShelfConsumerActivity) {
        val fontScaleState = mutableFloatStateOf(1f)
        val imeBottomDpState = mutableIntStateOf(0)
        val adapter = MatrixRowsAdapter(screen, MATRIX_ITEM_COUNT, vertical = true)
        val store = ShelfStateStore()
        val host = ComposeView(screen)
        host.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(baseDensity.density, fontScale = fontScaleState.floatValue),
            ) {
                Box(modifier = Modifier.fillMaxSize().padding(bottom = imeBottomDpState.intValue.dp)) {
                    ParchmentList(
                        listId = 5106L,
                        adapter = adapter,
                        state = store,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        screen.setContentView(host, ViewGroup.LayoutParams(VIEWPORT_WIDTH_PX, VIEWPORT_HEIGHT_PX))
        val listView = awaitHostView<ListView<*>>(host)
        listView.scrollToPosition(12)
        awaitFrames(2)
        val fullHeight = listView.height
        assertEquals(VIEWPORT_HEIGHT_PX, fullHeight)

        val imeInsets =
            WindowInsetsCompat
                .Builder()
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, IME_INSET_PX))
                .build()
        assertNotNull(ViewCompat.dispatchApplyWindowInsets(listView, imeInsets))
        imeBottomDpState.intValue = (IME_INSET_PX / screen.resources.displayMetrics.density).roundToInt()
        awaitFrames(4)
        assertTrue("IME shrinks viewport from $fullHeight, got ${listView.height}", listView.height < fullHeight)
        assertTrue("Anchor 12 stays visible under IME", isPositionVisible(listView, 12))

        imeBottomDpState.intValue = 0
        fontScaleState.floatValue = 2.0f
        awaitFrames(4)
        assertEquals(fullHeight, listView.height)
        assertNonOverlappingRows(listView)
    }

    private suspend fun verifyRtlAndReducedMotion(screen: ShelfConsumerActivity) {
        val directionState = mutableStateOf(LayoutDirection.Ltr)
        val shelfAdapter = MatrixRowsAdapter(screen, 16, vertical = false)
        val shelfStore = ShelfStateStore()
        val shelfHost = ComposeView(screen)
        shelfHost.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides directionState.value) {
                ParchmentShelf(
                    shelfId = 5107L,
                    adapter = shelfAdapter,
                    state = shelfStore,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        screen.setContentView(shelfHost, ViewGroup.LayoutParams(VIEWPORT_WIDTH_PX, SHELF_HEIGHT_PX))
        val shelfView = awaitHostView<ListView<*>>(shelfHost)
        shelfView.setUseLogicalDirection(true)
        awaitFrames(2)
        val ltrZero = childForPosition(shelfView, 0)!!.left
        val ltrOne = childForPosition(shelfView, 1)!!.left
        assertTrue("LTR order: $ltrZero < $ltrOne", ltrZero < ltrOne)

        directionState.value = LayoutDirection.Rtl
        awaitFrames(4)
        val rtlZero = childForPosition(shelfView, 0)!!.left
        val rtlOne = childForPosition(shelfView, 1)!!.left
        assertTrue("RTL order: $rtlZero > $rtlOne", rtlZero > rtlOne)
        assertFalse("Host remains enabled", !shelfView.isEnabled)

        val resolver = screen.contentResolver
        val originalScale = Settings.Global.getString(resolver, Settings.Global.ANIMATOR_DURATION_SCALE) ?: "1"
        try {
            setAnimatorScale("0")
            awaitFrames(2)
            assertEquals(
                0f,
                Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f),
                0.001f,
            )
            shelfView.scrollToPosition(6)
            awaitFrames(2)
            assertTrue("Shelf navigable under reduced motion", isPositionVisible(shelfView, 6))
        } finally {
            setAnimatorScale(originalScale)
        }
    }

    private suspend fun mountVerticalList(
        screen: ShelfConsumerActivity,
        listId: Long,
        onHover: ((Int) -> Unit)? = null,
    ): ListView<*> {
        val adapter = MatrixRowsAdapter(screen, MATRIX_ITEM_COUNT, vertical = true, onHover = onHover)
        val store = ShelfStateStore()
        val host = ComposeView(screen)
        var boundList: ListView<*>? = null
        host.setContent {
            ParchmentList(
                listId = listId,
                adapter = adapter,
                state = store,
                modifier =
                    Modifier
                        .fillMaxSize()
                        .onKeyEvent { event -> handlePageAndHomeEndShortcut(boundList, event) },
            )
        }
        screen.setContentView(host, ViewGroup.LayoutParams(VIEWPORT_WIDTH_PX, VIEWPORT_HEIGHT_PX))
        return awaitHostView<ListView<*>>(host).also { boundList = it }
    }

    private suspend fun mountHorizontalShelf(
        screen: ShelfConsumerActivity,
        shelfId: Long,
        direction: LayoutDirection,
    ): ListView<*> {
        val adapter = MatrixRowsAdapter(screen, 24, vertical = false)
        val store = ShelfStateStore()
        val host = ComposeView(screen)
        host.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                ParchmentShelf(
                    shelfId = shelfId,
                    adapter = adapter,
                    state = store,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        screen.setContentView(host, ViewGroup.LayoutParams(VIEWPORT_WIDTH_PX, SHELF_HEIGHT_PX))
        return awaitHostView(host)
    }

    private suspend fun screen(): ShelfConsumerActivity =
        suspendCoroutine { next ->
            activity.scenario.onActivity(next::resume)
        }

    private suspend fun awaitFrames(count: Int) {
        repeat(count) { awaitFrame() }
    }

    private suspend inline fun <reified T : AbstractAdapterView<*, *>> awaitHostView(root: View): T =
        withTimeout(WAIT_TIMEOUT_MS) {
            var ready: T? = null
            while (ready == null) {
                awaitFrame()
                val found = findDescendant(root) { view -> view is T } as? T
                if (found != null && isReadyHost(found)) {
                    ready = found
                }
            }
            ready
        }

    private fun isReadyHost(v: AbstractAdapterView<*, *>): Boolean {
        val sized = v.width > 0 && v.height > 0
        return sized && v.isNotEmpty() && v.hasWindowFocus()
    }

    private fun findDescendant(
        view: View,
        predicate: (View) -> Boolean,
    ): View? {
        var found: View? = if (predicate(view)) view else null
        if (found == null && view is ViewGroup) {
            for (index in 0 until view.childCount) {
                found = findDescendant(view.getChildAt(index), predicate)
                if (found != null) break
            }
        }
        return found
    }

    private suspend fun focusedPositionOnMain(v: AbstractAdapterView<*, *>): Int =
        withContext(Dispatchers.Main) {
            awaitFrames(2)
            v.focusedChild?.let(v::getPositionForView) ?: -1
        }

    private suspend fun firstVisibleOnMain(v: AbstractAdapterView<*, *>): Int =
        withContext(Dispatchers.Main) {
            awaitFrames(3)
            v.firstVisiblePosition
        }

    private suspend fun lastVisibleOnMain(v: AbstractAdapterView<*, *>): Int =
        withContext(Dispatchers.Main) {
            awaitFrames(3)
            v.lastVisiblePosition
        }

    private fun sendKey(
        keyCode: Int,
        metaState: Int = 0,
    ) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val now = SystemClock.uptimeMillis()
        instrumentation.sendKeySync(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, metaState))
        instrumentation.sendKeySync(KeyEvent(now, now + 16L, KeyEvent.ACTION_UP, keyCode, 0, metaState))
        instrumentation.waitForIdleSync()
    }

    private fun isPositionVisible(
        view: AbstractAdapterView<*, *>,
        position: Int,
    ): Boolean = childForPosition(view, position) != null

    private fun childForPosition(
        view: AbstractAdapterView<*, *>,
        position: Int,
    ): View? {
        for (index in 0 until view.childCount) {
            val child = view.getChildAt(index)
            if (view.getPositionForView(child) == position) return child
        }
        return null
    }

    private fun assertBoundedChildren(
        grid: MasonryGridView<*>,
        widthPx: Int,
    ) {
        assertTrue("Grid has children", grid.isNotEmpty())
        for (index in 0 until grid.childCount) {
            val child = grid.getChildAt(index)
            assertTrue("Child width positive", child.width > 0)
            assertTrue("Child right within host", child.right <= widthPx + 1)
        }
    }

    private fun assertNonOverlappingRows(listView: ListView<*>) {
        assertTrue(listView.isNotEmpty())
        var previousBottom = Int.MIN_VALUE
        for (index in 0 until listView.childCount) {
            val child = listView.getChildAt(index)
            assertTrue("Row height positive under 2x fontScale", child.height > 0)
            assertTrue("Rows do not overlap under 2x fontScale", child.top >= previousBottom)
            previousBottom = child.bottom
        }
    }

    private fun handlePageAndHomeEndShortcut(
        listView: ListView<*>?,
        event: androidx.compose.ui.input.key.KeyEvent,
    ): Boolean {
        val target =
            if (listView == null || event.type != KeyEventType.KeyDown) {
                -1
            } else {
                when (event.key) {
                    Key.PageDown -> (listView.lastVisiblePosition + 1).coerceAtMost(listView.count - 1)
                    Key.PageUp -> {
                        val page = (listView.lastVisiblePosition - listView.firstVisiblePosition).coerceAtLeast(1)
                        (listView.firstVisiblePosition - page).coerceAtLeast(0)
                    }
                    Key.MoveEnd -> listView.count - 1
                    Key.MoveHome -> 0
                    else -> -1
                }
            }
        if (target >= 0 && listView != null) {
            listView.scrollToPosition(target)
            listView.post {
                val child = childForPosition(listView, target) ?: listView.getChildAt(0)
                child?.requestFocus()
            }
        }
        return target >= 0
    }

    private fun dispatchHover(
        target: View,
        action: Int,
        x: Float,
        y: Float,
    ) {
        val now = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(now, now, action, x, y, 0)
        event.source = InputDevice.SOURCE_MOUSE
        try {
            target.dispatchGenericMotionEvent(event)
        } finally {
            event.recycle()
        }
    }

    private fun dispatchCenteredScroll(
        target: View,
        source: Int,
        axis: Int,
        value: Float,
    ): Boolean {
        val now = SystemClock.uptimeMillis()
        val props = arrayOf(MotionEvent.PointerProperties().apply { id = 0 })
        val coords =
            arrayOf(
                MotionEvent.PointerCoords().apply {
                    x = target.width * 0.5f
                    y = target.height * 0.5f
                    setAxisValue(axis, value)
                },
            )
        val event =
            MotionEvent.obtain(
                now,
                now,
                MotionEvent.ACTION_SCROLL,
                1,
                props,
                coords,
                0,
                0,
                1f,
                1f,
                0,
                0,
                source,
                0,
            )
        return try {
            target.dispatchGenericMotionEvent(event)
        } finally {
            event.recycle()
        }
    }

    private fun setAnimatorScale(value: String) {
        val descriptor =
            InstrumentationRegistry
                .getInstrumentation()
                .uiAutomation
                .executeShellCommand("settings put global animator_duration_scale $value")
        ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { stream ->
            assertNotNull(stream.readBytes())
        }
    }

    private class MatrixRowsAdapter(
        private val context: Context,
        private val count: Int,
        private val vertical: Boolean,
        private val onHover: ((Int) -> Unit)? = null,
    ) : BaseAdapter() {
        override fun getCount(): Int = count

        override fun getItem(position: Int): Any = position

        override fun getItemId(position: Int): Long = position.toLong()

        override fun hasStableIds(): Boolean = true

        override fun getView(
            position: Int,
            convertView: View?,
            parent: ViewGroup,
        ): View {
            val view =
                (convertView as? TextView)
                    ?: TextView(context).apply {
                        isFocusable = true
                        isFocusableInTouchMode = true
                        if (onHover != null) {
                            setOnHoverListener { _, event ->
                                onHover.invoke(event.actionMasked)
                                true
                            }
                        }
                    }
            view.text = String.format(Locale.getDefault(), "%d", position)
            val width = if (vertical) ViewGroup.LayoutParams.MATCH_PARENT else SHELF_ITEM_WIDTH_PX
            val height = if (vertical) ROW_EXTENT_PX else ViewGroup.LayoutParams.MATCH_PARENT
            view.layoutParams = ViewGroup.LayoutParams(width, height)
            return view
        }
    }

    private class MatrixMasonryAdapter(
        private val context: Context,
        private val count: Int,
    ) : BaseAdapter(),
        ItemAspectRatios {
        override fun getCount(): Int = count

        override fun getItem(position: Int): Any = position

        override fun getItemId(position: Int): Long = position.toLong()

        override fun hasStableIds(): Boolean = true

        override fun getItemAspectRatio(position: Int): Float = if (position % 2 == 0) 1.0f else 1.4f

        override fun getView(
            position: Int,
            convertView: View?,
            parent: ViewGroup,
        ): View {
            val view = (convertView as? TextView) ?: TextView(context)
            view.text = String.format(Locale.getDefault(), "%d", position)
            return view
        }
    }
}
