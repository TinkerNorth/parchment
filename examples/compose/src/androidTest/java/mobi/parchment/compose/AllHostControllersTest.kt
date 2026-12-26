// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.core.view.isNotEmpty
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.library.R
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.MaskedCarouselView.Preset
import mobi.parchment.widget.adapterview.ParallaxOptions
import mobi.parchment.widget.adapterview.ParallaxView
import mobi.parchment.widget.adapterview.ScrollCompletion.Outcome
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.SnapAlignment
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout
import mobi.parchment.widget.adapterview.gridview.GridSpanSizeLookup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class AllHostControllersTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    private val art = CollectionRows(4_294_967_300L)
    private val rows = CollectionRows(1_000L)
    private val photos = Photos(rows)
    private val mosaic =
        SectionLayout.mosaic(
            GridPatternGroupDefinition(
                true,
                listOf(
                    GridPatternItemDefinition(0, 0, 1, 1),
                    GridPatternItemDefinition(0, 1, 1, 1),
                ),
            ),
        )

    @Test
    fun detachedTypedControllersReportSafeDefaultsAndValidateArguments() {
        val store = ShelfStateStore()
        val shelf = ParchmentShelfController(store)
        val grid = ParchmentGridController(store)
        val pattern = ParchmentPatternGridController(store)
        val masonry = ParchmentMasonryGridController(store)
        val justified = ParchmentJustifiedGridController(store)
        val carousel = ParchmentCarouselController(store)
        val parallax = ParchmentParallaxController(store)

        assertFalse(shelf.isAttached)
        assertEquals(0, grid.resolvedLaneCount)
        assertEquals(0, masonry.laneCount)
        assertEquals(0, justified.targetRowHeightPx)
        assertFalse(carousel.isHardwareShaderMaskingActive)
        assertFalse(parallax.isHardwareBackgroundPlaneActive)

        grid.setMinLaneSize(80)
        grid.setSpanSizeLookup(null)
        grid.setSnapAlignment(SnapAlignment(0.0, 0.0))
        pattern.setSnapAlignment(SnapAlignment(0.0, 0.0))

        runBlocking {
            assertNull(grid.smoothScrollToItemId(1_000L, SnapAlignment(0.0, 0.0)))
            assertNull(pattern.smoothScrollToItemId(1_000L, SnapAlignment(0.0, 0.0)))
            assertNull(parallax.smoothScrollToPosition(2))
        }

        var invalidMinLane: IllegalArgumentException? = null
        try {
            grid.setMinLaneSize(0)
        } catch (expected: IllegalArgumentException) {
            invalidMinLane = expected
        }
        assertNotNull(invalidMinLane)
    }

    @Test
    fun shelfControllerDrivesHorizontalShelfAndCallbacks() {
        var controller: ParchmentShelfController? = null
        val clicked = mutableListOf<Long>()
        mountContent {
            val remembered = rememberParchmentShelfController()
            controller = remembered
            ParchmentShelf(
                shelfId = 1L,
                adapter = rows,
                controller = remembered,
                callbacks = ParchmentItemCallbacks(onItemClick = { _, id -> clicked.add(id) }),
            )
        }
        val active = requireNotNull(controller)
        val view = awaitViewById<AbstractAdapterView<*, *>>(R.id.compose_shelf)
        assertTrue(active.isAttached)

        activity.scenario.onActivity {
            assertTrue(view.performItemClick(view.getChildAt(0), 0, rows.getItemId(0)))
            active.scrollToPosition(8)
        }
        assertEquals(listOf(rows.getItemId(0)), clicked)
        assertTrue(awaitPredicate(view) { active.firstVisiblePosition >= 8 })
    }

    @Test
    fun gridControllerDrivesAdaptiveLanesSpansSnapAndStableIdSeek() {
        var controller: ParchmentGridController? = null
        mountContent {
            val remembered = rememberParchmentGridController()
            controller = remembered
            ParchmentGrid(2L, rows, 2, remembered)
        }
        val active = requireNotNull(controller)
        val view = awaitViewById<AbstractAdapterView<*, *>>(R.id.parchment_compose_grid)
        assertEquals(2, active.resolvedLaneCount)

        activity.scenario.onActivity {
            active.setSpanSizeLookup(FixedSpanLookup(2))
            active.setMinLaneSize(60)
            active.setSnapAlignment(SnapAlignment(0.0, 0.0))
        }
        assertTrue(awaitPredicate(view) { active.resolvedLaneCount == 4 })
        val outcome = runBlocking { active.smoothScrollToItemId(rows.getItemId(10), SnapAlignment(0.0, 0.0)) }
        assertEquals(Outcome.COMPLETED, outcome)
    }

    @Test
    fun patternGridControllerDrivesSnapAlignmentAndStableIdSeek() {
        var controller: ParchmentPatternGridController? = null
        mountContent {
            val remembered = rememberParchmentPatternGridController()
            controller = remembered
            ParchmentPatternGrid(3L, rows, mosaic, remembered)
        }
        val active = requireNotNull(controller)
        val view = awaitViewById<AbstractAdapterView<*, *>>(R.id.parchment_compose_pattern_grid)
        assertTrue(active.isAttached)

        activity.scenario.onActivity { active.setSnapAlignment(SnapAlignment(0.0, 0.0)) }
        val outcome = runBlocking { active.smoothScrollToItemId(rows.getItemId(8), SnapAlignment(0.0, 0.0)) }
        assertEquals(Outcome.COMPLETED, outcome)
        assertTrue(awaitPredicate(view) { active.firstVisiblePosition <= 8 && active.lastVisiblePosition >= 8 })
    }

    @Test
    fun masonryJustifiedAndCarouselControllersReportTypedStateAndDriveScroll() {
        var masonry: ParchmentMasonryGridController? = null
        mountContent {
            val remembered = rememberParchmentMasonryGridController()
            masonry = remembered
            ParchmentMasonryGrid(4L, photos, 3, remembered)
        }
        val masonryController = requireNotNull(masonry)
        val masonryView = awaitFirstAdapterView()
        assertEquals(3, masonryController.laneCount)
        activity.scenario.onActivity { assertTrue(masonryController.scrollByPixels(40) > 0) }
        assertTrue(awaitPredicate(masonryView) { masonryController.scrollOffsetPx > 0L })

        var justified: ParchmentJustifiedGridController? = null
        mountContent {
            val remembered = rememberParchmentJustifiedGridController()
            justified = remembered
            ParchmentJustifiedGrid(5L, photos, 84, remembered)
        }
        val justifiedController = requireNotNull(justified)
        val justifiedView = awaitFirstAdapterView()
        assertEquals(84, justifiedController.targetRowHeightPx)
        activity.scenario.onActivity { assertTrue(justifiedController.scrollByPixels(32) > 0) }
        assertTrue(awaitPredicate(justifiedView) { justifiedController.scrollOffsetPx > 0L })

        var carousel: ParchmentCarouselController? = null
        mountContent {
            val remembered = rememberParchmentCarouselController()
            carousel = remembered
            val style = CarouselStyle(Preset.MULTI_BROWSE, 72, 6f, hardwareShaderMasking = false)
            ParchmentCarousel(6L, photos, style, remembered)
        }
        val carouselController = requireNotNull(carousel)
        val carouselView = awaitFirstAdapterView()
        assertFalse(carouselController.isHardwareShaderMaskingActive)
        assertTrue(awaitPredicate(carouselView) { carouselController.itemCount == photos.count })
    }

    @Test
    fun parallaxControllerDrivesForegroundOnlyAndKeepsBackgroundPassive() {
        val controller = ParchmentParallaxController(ShelfStateStore())
        val mounted = mutableStateOf(MountFrame(attached = true))
        val clicked = mutableListOf<Long>()
        val layers = ParallaxLayers(art, rows, ParallaxOptions.DEFAULT, motionEnabled = false)

        activity.scenario.onActivity { screen ->
            val host = ComposeView(screen)
            host.setContent {
                val frame = mounted.value
                if (frame.attached) {
                    ParchmentParallax(
                        pairId = 7L,
                        layers = layers,
                        controller = controller,
                        callbacks =
                            ParchmentItemCallbacks(
                                onItemClick = { _, id -> clicked.add(id) },
                                multiSelectEnabled = true,
                            ),
                    )
                }
                SideEffect(frame.committed::countDown)
            }
            screen.setContentView(host, ViewGroup.LayoutParams(240, 320))
        }
        assertTrue(mounted.value.committed.await(8, TimeUnit.SECONDS))

        val stage = awaitViewById<ParallaxView>(R.id.parchment_compose_pair)
        val front = stage.findViewById<AbstractAdapterView<*, *>>(R.id.parchment_compose_foreground)
        val back = stage.findViewById<AbstractAdapterView<*, *>>(R.id.parchment_compose_background)
        assertTrue(awaitPredicate(front) { front.isNotEmpty() && back.isNotEmpty() })

        activity.scenario.onActivity {
            assertTrue(controller.isAttached)
            assertFalse(controller.isHardwareBackgroundPlaneActive)
            assertTrue(front.isMultiSelectEnabled)
            assertFalse(back.isMultiSelectEnabled)
            assertNull(back.onItemClickListener)
            controller.setItemChecked(1, true)
            assertEquals(listOf(rows.getItemId(1)), controller.checkedItemIds)
            assertTrue(front.performItemClick(front.getChildAt(0), 0, rows.getItemId(0)))
            controller.scrollToPosition(8)
        }
        assertEquals(listOf(rows.getItemId(0)), clicked)
        assertTrue(awaitPredicate(front) { controller.firstVisiblePosition >= 8 })

        val detached = MountFrame(attached = false)
        mounted.value = detached
        assertTrue(detached.committed.await(8, TimeUnit.SECONDS))
        activity.scenario.onActivity {
            assertFalse(controller.isAttached)
            assertTrue(controller.checkedItemIds.isEmpty())
            assertFalse(front.isMultiSelectEnabled)
            assertNull(front.adapter)
            assertNull(back.adapter)
        }
    }

    @Test
    fun parallaxControllerDoubleAttachThrowsIllegalStateException() {
        val controller = ParchmentParallaxController(ShelfStateStore())
        val layers = ParallaxLayers(art, rows, ParallaxOptions.DEFAULT, motionEnabled = false)
        var failure: IllegalStateException? = null
        activity.scenario.onActivity { screen ->
            val host = ComposeView(screen)
            host.setContent {
                Column {
                    ParchmentParallax(8L, layers, controller, Modifier.size(120.dp))
                    ParchmentParallax(9L, layers, controller, Modifier.size(120.dp))
                }
            }
            try {
                screen.setContentView(host, ViewGroup.LayoutParams(240, 320))
            } catch (expected: IllegalStateException) {
                failure = expected
            } finally {
                screen.setContentView(View(screen))
            }
        }
        assertNotNull(failure)
    }

    private fun mountContent(content: @Composable () -> Unit) {
        val committed = CountDownLatch(1)
        activity.scenario.onActivity { screen ->
            val host = ComposeView(screen)
            host.setContent {
                content()
                SideEffect(committed::countDown)
            }
            screen.setContentView(host, ViewGroup.LayoutParams(240, 320))
        }
        assertTrue("Host committed", committed.await(8, TimeUnit.SECONDS))
    }

    private fun <T : View> awaitViewById(viewId: Int): T {
        val ready = CountDownLatch(1)
        var found: T? = null
        activity.scenario.onActivity { screen ->
            val root = screen.findViewById<ViewGroup>(android.R.id.content)
            val watcher =
                object : ViewTreeObserver.OnPreDrawListener {
                    override fun onPreDraw(): Boolean {
                        val candidate = screen.findViewById<T>(viewId)
                        if (candidate != null && isReady(candidate)) {
                            root.viewTreeObserver.removeOnPreDrawListener(this)
                            found = candidate
                            ready.countDown()
                        } else {
                            root.postInvalidateOnAnimation()
                        }
                        return true
                    }
                }
            root.viewTreeObserver.addOnPreDrawListener(watcher)
            root.invalidate()
        }
        assertTrue("View $viewId ready", ready.await(8, TimeUnit.SECONDS))
        return requireNotNull(found)
    }

    private fun awaitFirstAdapterView(): AbstractAdapterView<*, *> {
        val ready = CountDownLatch(1)
        var found: AbstractAdapterView<*, *>? = null
        activity.scenario.onActivity { screen ->
            val root = screen.findViewById<ViewGroup>(android.R.id.content)
            val watcher =
                object : ViewTreeObserver.OnPreDrawListener {
                    override fun onPreDraw(): Boolean {
                        val candidate = findAdapterView(root)
                        if (candidate != null && candidate.isNotEmpty() && !candidate.isLayoutRequested) {
                            root.viewTreeObserver.removeOnPreDrawListener(this)
                            found = candidate
                            ready.countDown()
                        } else {
                            root.postInvalidateOnAnimation()
                        }
                        return true
                    }
                }
            root.viewTreeObserver.addOnPreDrawListener(watcher)
            root.invalidate()
        }
        assertTrue("AdapterView ready", ready.await(8, TimeUnit.SECONDS))
        return requireNotNull(found)
    }

    private fun awaitPredicate(
        view: View,
        predicate: () -> Boolean,
    ): Boolean {
        val matched = CountDownLatch(1)
        activity.scenario.onActivity {
            if (predicate() && !view.isLayoutRequested) {
                matched.countDown()
                return@onActivity
            }
            val watcher =
                object : ViewTreeObserver.OnPreDrawListener {
                    override fun onPreDraw(): Boolean {
                        if (predicate() && !view.isLayoutRequested) {
                            view.viewTreeObserver.removeOnPreDrawListener(this)
                            matched.countDown()
                        } else {
                            view.postInvalidateOnAnimation()
                        }
                        return true
                    }
                }
            view.viewTreeObserver.addOnPreDrawListener(watcher)
            view.invalidate()
        }
        return matched.await(8, TimeUnit.SECONDS)
    }

    private fun isReady(view: View): Boolean =
        when (view) {
            is ParallaxView -> {
                val front = view.findViewById<AbstractAdapterView<*, *>>(R.id.parchment_compose_foreground)
                val back = view.findViewById<AbstractAdapterView<*, *>>(R.id.parchment_compose_background)
                !view.isLayoutRequested && front.isNotEmpty() && back.isNotEmpty()
            }
            is ViewGroup -> !view.isLayoutRequested && view.isNotEmpty()
            else -> !view.isLayoutRequested
        }

    private fun findAdapterView(root: ViewGroup): AbstractAdapterView<*, *>? {
        val queue = ArrayDeque<ViewGroup>()
        queue.addLast(root)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            for (index in 0 until current.childCount) {
                val child = current.getChildAt(index)
                if (child is AbstractAdapterView<*, *>) return child
                if (child is ViewGroup) queue.addLast(child)
            }
        }
        return null
    }

    private class FixedSpanLookup(
        private val span: Int,
    ) : GridSpanSizeLookup {
        override fun getSpanSize(
            position: Int,
            laneCount: Int,
        ): Int = minOf(span, laneCount)
    }

    private class MountFrame(
        val attached: Boolean,
    ) {
        val committed = CountDownLatch(1)
    }
}
