// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import mobi.parchment.widget.adapterview.IncrementalAdapter
import mobi.parchment.widget.adapterview.MaskedCarouselView
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView
import mobi.parchment.widget.adapterview.gridview.GridView
import mobi.parchment.widget.adapterview.justifiedgridview.JustifiedGridView
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35, 36])
internal class ComposeHostMaterial3NestedScrollTest {
    @Test
    fun allNewlyWiredHostsSupportNestedScrollModesAndCleanlyReleaseConnections() {
        val adapter = NestedScrollTestAdapter(24)
        for ((label, content) in buildNewlyWiredHostSpecs(adapter)) {
            verifyHostNestedScrollLifecycle(label, content)
        }
    }

    private fun buildNewlyWiredHostSpecs(
        adapter: NestedScrollTestAdapter,
    ): List<Pair<String, @Composable (ParchmentNestedScroll) -> Unit>> {
        val patternLayout =
            mobi.parchment.widget.adapterview.gridpatternview.SectionLayout.mosaic(
                GridPatternGroupDefinition(
                    true,
                    listOf(
                        GridPatternItemDefinition(0, 0, 1, 1),
                        GridPatternItemDefinition(1, 0, 1, 1),
                    ),
                ),
            )
        return listOf(
            "grid" to { mode ->
                val controller = rememberParchmentGridController()
                ParchmentGrid(1L, adapter, 2, controller, Modifier.fillMaxSize(), nestedScroll = mode)
            },
            "pattern" to { mode ->
                val controller = rememberParchmentPatternGridController()
                ParchmentPatternGrid(
                    2L,
                    adapter,
                    patternLayout,
                    controller,
                    Modifier.fillMaxSize(),
                    nestedScroll = mode,
                )
            },
            "masonry" to { mode ->
                val controller = rememberParchmentMasonryGridController()
                ParchmentMasonryGrid(3L, adapter, 2, controller, Modifier.fillMaxSize(), nestedScroll = mode)
            },
            "justified-px" to { mode ->
                val controller = rememberParchmentJustifiedGridController()
                ParchmentJustifiedGrid(4L, adapter, 120, controller, Modifier.fillMaxSize(), nestedScroll = mode)
            },
            "justified-dp" to { mode ->
                val controller = rememberParchmentJustifiedGridController()
                ParchmentJustifiedGrid(
                    5L,
                    adapter,
                    120.dp,
                    controller,
                    Modifier.fillMaxSize(),
                    nestedScroll = mode,
                )
            },
            "carousel" to { mode ->
                val controller = rememberParchmentCarouselController()
                ParchmentCarousel(
                    6L,
                    adapter,
                    CarouselStyle(MaskedCarouselView.Preset.MULTI_BROWSE, 180),
                    controller,
                    Modifier.fillMaxSize(),
                    nestedScroll = mode,
                )
            },
        )
    }

    private fun verifyHostNestedScrollLifecycle(
        label: String,
        content: @Composable (ParchmentNestedScroll) -> Unit,
    ) {
        val activityController = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val composeView = ComposeView(activityController.get())
        val mode = mutableStateOf(ParchmentNestedScroll.NONE)
        val recorder = RecordingM3NestedScrollConnection()
        try {
            activityController.get().setContentView(composeView)
            composeView.setContent {
                Box(Modifier.fillMaxSize().nestedScroll(recorder)) {
                    content(mode.value)
                }
            }
            measureAndLayout(composeView, 360, 480)
            assertNull(
                "$label must not wrap with ParchmentNestedScrollHost in NONE mode",
                findNestedHost(composeView),
            )

            mode.value = ParchmentNestedScroll.DRAG
            measureAndLayout(composeView, 360, 480)
            val dragHost = findNestedHost(composeView)
            assertNotNull("$label must mount ParchmentNestedScrollHost in DRAG mode", dragHost)
            assertEquals(
                if (label == "carousel") View.SCROLL_AXIS_HORIZONTAL else View.SCROLL_AXIS_VERTICAL,
                requireNotNull(dragHost).currentScrollAxis,
            )

            mode.value = ParchmentNestedScroll.DRAG_AND_FLING
            measureAndLayout(composeView, 360, 480)
            val flingHost = findNestedHost(composeView)
            assertNotNull("$label must keep ParchmentNestedScrollHost in DRAG_AND_FLING mode", flingHost)

            val child = requireNotNull(flingHost).childView
            val expectedType =
                when (label) {
                    "grid" -> child is GridView<*>
                    "pattern" -> child is GridPatternView<*>
                    "masonry" -> child is MasonryGridView<*>
                    "justified-px", "justified-dp" -> child is JustifiedGridView<*>
                    "carousel" -> child is MaskedCarouselView<*>
                    else -> false
                }
            assertTrue("Unexpected child view for $label: ${child.javaClass.simpleName}", expectedType)

            mode.value = ParchmentNestedScroll.NONE
            measureAndLayout(composeView, 360, 480)
            assertNull(
                "$label must release ParchmentNestedScrollHost when returning to NONE",
                findNestedHost(composeView),
            )
        } finally {
            composeView.disposeComposition()
            activityController.close()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun carouselNestedScrollHostDynamicallySyncsAxisAcrossOrientationFlips() {
        val activityController = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val composeView = ComposeView(activityController.get())
        val controller = ParchmentCarouselController(ShelfStateStore())
        val adapter = NestedScrollTestAdapter(16)
        val isVertical = mutableStateOf(false)
        val recorder = RecordingM3NestedScrollConnection()
        try {
            activityController.get().setContentView(composeView)
            composeView.setContent {
                Box(Modifier.fillMaxSize().nestedScroll(recorder)) {
                    ParchmentCarousel(
                        carouselId = 11L,
                        adapter = adapter,
                        style =
                            CarouselStyle(
                                preset = MaskedCarouselView.Preset.MULTI_BROWSE,
                                preferredCardWidthPx = 180,
                                isVertical = isVertical.value,
                            ),
                        controller = controller,
                        modifier = Modifier.fillMaxSize(),
                        nestedScroll = ParchmentNestedScroll.DRAG_AND_FLING,
                    )
                }
            }
            measureAndLayout(composeView, 360, 480)
            val host = requireNotNull(findNestedHost(composeView))
            assertEquals(View.SCROLL_AXIS_HORIZONTAL, host.currentScrollAxis)

            // Flip carousel orientation to vertical without recreating the host.
            isVertical.value = true
            measureAndLayout(composeView, 360, 480)
            assertEquals(View.SCROLL_AXIS_VERTICAL, host.currentScrollAxis)

            // Flip back to horizontal and verify dynamic axis sync again.
            isVertical.value = false
            measureAndLayout(composeView, 360, 480)
            assertEquals(View.SCROLL_AXIS_HORIZONTAL, host.currentScrollAxis)
        } finally {
            composeView.disposeComposition()
            activityController.close()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun nestedTouchConnectionReportsExactParentConsumptionForEdgeEffectAndPullToRefresh() {
        val activityController = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val composeView = ComposeView(activityController.get())
        val controller = ParchmentListController(ShelfStateStore())
        val adapter = NestedScrollTestAdapter(30)
        val parentPostScrollRatio = mutableStateOf(0f)
        val connection =
            object : NestedScrollConnection {
                var preScrollCalls = 0
                var postScrollCalls = 0
                var totalPostAvailableY = 0f

                override fun onPreScroll(
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    preScrollCalls++
                    return Offset.Zero
                }

                override fun onPostScroll(
                    consumed: Offset,
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    postScrollCalls++
                    totalPostAvailableY += available.y
                    val ratio = parentPostScrollRatio.value
                    return Offset(0f, available.y * ratio)
                }
            }
        try {
            activityController.get().setContentView(composeView)
            composeView.setContent {
                Box(Modifier.fillMaxSize().nestedScroll(connection)) {
                    ParchmentList(
                        listId = 21L,
                        adapter = adapter,
                        controller = controller,
                        modifier = Modifier.fillMaxSize(),
                        nestedScroll = ParchmentNestedScroll.DRAG,
                    )
                }
            }
            measureAndLayout(composeView, 360, 480)
            val host = requireNotNull(findNestedHost(composeView))

            // Case 1: Compose parent consumes 0px on post-scroll (e.g., at top edge with collapsed bar).
            assertTrue(host.onStartNestedScroll(host.childView, host.childView, View.SCROLL_AXIS_VERTICAL))
            val zeroConsumed = IntArray(2) { -1 }
            assertTrue(host.touchConnection.dispatchNestedTouchScroll(0, 0, 0, -40, null, zeroConsumed))
            assertEquals("Parent consumed 0px X", 0, zeroConsumed[0])
            assertEquals("Parent consumed 0px Y so EdgeEffect can pull", 0, zeroConsumed[1])
            assertTrue(connection.postScrollCalls > 0)
            host.onStopNestedScroll(host.childView)

            // Case 2: Compose parent (PullToRefreshBox) consumes 100% of unconsumed downward overscroll.
            parentPostScrollRatio.value = 1f
            assertTrue(host.onStartNestedScroll(host.childView, host.childView, View.SCROLL_AXIS_VERTICAL))
            val fullConsumed = IntArray(2)
            assertTrue(host.touchConnection.dispatchNestedTouchScroll(0, 0, 0, -40, null, fullConsumed))
            assertEquals("PullToRefresh parent consumption must be reported back to NestedDrag", -40, fullConsumed[1])
            host.onStopNestedScroll(host.childView)

            // Case 3: End-to-end touch drag at top boundary forwards through NestedTouchConnection.
            val beforePostCalls = connection.postScrollCalls
            parentPostScrollRatio.value = 0f
            dispatchVerticalDrag(host, startY = 120f, endY = 280f)
            assertTrue("Real touch drag must invoke Compose onPreScroll", connection.preScrollCalls > 0)
            assertTrue(
                "Real boundary touch drag must invoke Compose onPostScroll",
                connection.postScrollCalls > beforePostCalls,
            )
            assertTrue(
                "Downward boundary drag must surface positive Compose post-scroll overscroll",
                connection.totalPostAvailableY > 0f,
            )
        } finally {
            composeView.disposeComposition()
            activityController.close()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun material3TopAppBarCollapseAndDeferredPostFlingSettleCleanlyOnGridHost() {
        val activityController = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val composeView = ComposeView(activityController.get())
        val controller = ParchmentGridController(ShelfStateStore())
        val adapter = NestedScrollTestAdapter(60)
        val topAppBar = CollapsingTopAppBarConnection(maxCollapsePx = 80f)
        try {
            activityController.get().setContentView(composeView)
            composeView.setContent {
                Box(Modifier.fillMaxSize().nestedScroll(topAppBar)) {
                    ParchmentGrid(
                        gridId = 31L,
                        adapter = adapter,
                        columns = 2,
                        controller = controller,
                        modifier = Modifier.fillMaxSize(),
                        nestedScroll = ParchmentNestedScroll.DRAG_AND_FLING,
                    )
                }
            }
            measureAndLayout(composeView, 360, 480)
            val host = requireNotNull(findNestedHost(composeView))

            // Fast upward fling collapses the TopAppBar via onPreScroll and triggers deferred onPostFling.
            dispatchVerticalDrag(host, startY = 360f, endY = 100f, stepMillis = 8L)
            shadowOf(Looper.getMainLooper()).idleFor(3L, TimeUnit.SECONDS)

            assertTrue(
                "TopAppBar must receive collapse pre-scroll delta (collapsed=${topAppBar.collapsedPx})",
                topAppBar.collapsedPx > 0f,
            )
            assertTrue(
                "Grid must continue scrolling after TopAppBar collapses " +
                    "(firstPos=${controller.firstVisiblePosition}, edge=${controller.firstVisibleEdgePx})",
                controller.firstVisiblePosition > 0 || controller.firstVisibleEdgePx < 0,
            )
            assertTrue(
                "DRAG_AND_FLING must deliver onPreFling/onPostFling to M3 TopAppBar connection",
                topAppBar.preFlingCount > 0 || topAppBar.postFlingCount > 0,
            )
        } finally {
            composeView.disposeComposition()
            activityController.close()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun dispatchVerticalDrag(
        target: View,
        startY: Float,
        endY: Float,
        steps: Int = 8,
        stepMillis: Long = 16L,
    ) {
        val downTime = SystemClock.uptimeMillis()
        var eventTime = downTime
        val down = MotionEvent.obtain(downTime, eventTime, MotionEvent.ACTION_DOWN, 180f, startY, 0)
        target.dispatchTouchEvent(down)
        down.recycle()

        for (step in 1..steps) {
            eventTime += stepMillis
            val fraction = step.toFloat() / steps.toFloat()
            val y = startY + (endY - startY) * fraction
            val move = MotionEvent.obtain(downTime, eventTime, MotionEvent.ACTION_MOVE, 180f, y, 0)
            target.dispatchTouchEvent(move)
            move.recycle()
            shadowOf(Looper.getMainLooper()).idle()
        }

        eventTime += stepMillis
        val up = MotionEvent.obtain(downTime, eventTime, MotionEvent.ACTION_UP, 180f, endY, 0)
        target.dispatchTouchEvent(up)
        up.recycle()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun measureAndLayout(
        view: View,
        width: Int,
        height: Int,
    ) {
        val wSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY)
        val hSpec = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
        view.measure(wSpec, hSpec)
        view.layout(0, 0, width, height)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun findNestedHost(root: View): ParchmentNestedScrollHost<*>? {
        if (root is ParchmentNestedScrollHost<*>) return root
        var found: ParchmentNestedScrollHost<*>? = null
        if (root is ViewGroup) {
            var index = 0
            while (index < root.childCount && found == null) {
                found = findNestedHost(root.getChildAt(index))
                index++
            }
        }
        return found
    }
}

private class RecordingM3NestedScrollConnection : NestedScrollConnection

private class CollapsingTopAppBarConnection(
    private val maxCollapsePx: Float,
) : NestedScrollConnection {
    var collapsedPx: Float = 0f
        private set
    var preFlingCount: Int = 0
        private set
    var postFlingCount: Int = 0
        private set

    override fun onPreScroll(
        available: Offset,
        source: NestedScrollSource,
    ): Offset {
        if (available.y >= 0f) return Offset.Zero
        val remainingCollapse = (maxCollapsePx - collapsedPx).coerceAtLeast(0f)
        val take = minOf(remainingCollapse, abs(available.y))
        collapsedPx += take
        return Offset(0f, -take)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        preFlingCount++
        return Velocity.Zero
    }

    override suspend fun onPostFling(
        consumed: Velocity,
        available: Velocity,
    ): Velocity {
        postFlingCount++
        return Velocity.Zero
    }
}

private class NestedScrollTestAdapter(
    private val count: Int,
) : IncrementalAdapter() {
    override fun getCount(): Int = count

    override fun hasStableIds(): Boolean = true

    override fun getItem(position: Int): Long = 1_000L + position

    override fun getItemId(position: Int): Long = 1_000L + position

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View = convertView ?: View(parent.context).apply { layoutParams = ViewGroup.LayoutParams(180, 120) }
}
