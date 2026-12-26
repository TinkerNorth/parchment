// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.view.ViewGroup
import android.view.ViewTreeObserver
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.view.isNotEmpty
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.MaskedCarouselView.Preset
import mobi.parchment.widget.adapterview.ParallaxOptions
import mobi.parchment.widget.adapterview.ParallaxView
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class DensityAndPreviewTest {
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
    fun densityCarouselStyleConvertsDpValidatesBoundsAndRemembersIdentity() {
        val style = Density(2f).carouselStyle(Preset.HERO, 180.dp, 12.dp, hardwareShaderMasking = false)
        assertEquals(Preset.HERO, style.preset)
        assertEquals(360, style.preferredCardWidthPx)
        assertEquals(24f, style.cornerRadiusPx, 0.001f)
        assertFalse(style.hardwareShaderMasking)

        val tiny = Density(1f).carouselStyle(Preset.MULTI_BROWSE, 0.1.dp)
        assertEquals(1, tiny.preferredCardWidthPx)
        assertEquals(0f, tiny.cornerRadiusPx, 0.001f)

        assertInvalidDp { Density(2f).carouselStyle(Preset.HERO, 0.dp) }
        assertInvalidDp { Density(2f).carouselStyle(Preset.HERO, (-4).dp) }
        assertInvalidDp { Density(2f).carouselStyle(Preset.HERO, Dp.Unspecified) }
        assertInvalidDp { Density(2f).carouselStyle(Preset.HERO, Dp.Infinity) }
        assertInvalidDp { Density(2f).carouselStyle(Preset.HERO, 120.dp, (-1).dp) }
        assertInvalidDp { Density(2f).carouselStyle(Preset.HERO, 120.dp, Dp.Unspecified) }

        val tick = mutableIntStateOf(0)
        val styles = mutableListOf<CarouselStyle>()
        var committed = CountDownLatch(1)
        activity.scenario.onActivity { screen ->
            val host = ComposeView(screen)
            host.setContent {
                val generation = tick.intValue
                CompositionLocalProvider(LocalDensity provides Density(3f)) {
                    val remembered = rememberCarouselStyle(Preset.MULTI_BROWSE, 100.dp, 8.dp)
                    SideEffect {
                        styles.add(remembered)
                        if (generation >= 0) committed.countDown()
                    }
                }
            }
            screen.setContentView(host, ViewGroup.LayoutParams(240, 240))
        }
        assertTrue(committed.await(8, TimeUnit.SECONDS))
        committed = CountDownLatch(1)
        tick.intValue = 1
        assertTrue(committed.await(8, TimeUnit.SECONDS))

        assertEquals(2, styles.size)
        assertSame(styles[0], styles[1])
        assertEquals(300, styles[0].preferredCardWidthPx)
        assertEquals(24f, styles[0].cornerRadiusPx, 0.001f)
    }

    @Test
    fun justifiedGridDpOverloadConvertsTargetRowHeightWithLocalDensity() {
        val controller = ParchmentJustifiedGridController(ShelfStateStore())
        val committed = CountDownLatch(1)
        activity.scenario.onActivity { screen ->
            val host = ComposeView(screen)
            host.setContent {
                CompositionLocalProvider(LocalDensity provides Density(2f)) {
                    ParchmentJustifiedGrid(1L, photos, 40.dp, controller)
                }
                SideEffect(committed::countDown)
            }
            screen.setContentView(host, ViewGroup.LayoutParams(240, 320))
        }
        assertTrue(committed.await(8, TimeUnit.SECONDS))

        val ready = CountDownLatch(1)
        activity.scenario.onActivity { screen ->
            val root = screen.findViewById<ViewGroup>(android.R.id.content)
            val watcher =
                object : ViewTreeObserver.OnPreDrawListener {
                    override fun onPreDraw(): Boolean {
                        val found = findNativeHosts(root).firstOrNull()
                        if (found != null && found.isNotEmpty() && !found.isLayoutRequested) {
                            root.viewTreeObserver.removeOnPreDrawListener(this)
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
        assertTrue(ready.await(8, TimeUnit.SECONDS))
        assertEquals(80, controller.targetRowHeightPx)
    }

    @Test
    fun inspectionModeRendersPreviewPlaceholderWithoutInflatingAnyAndroidViewAcrossAllEightHosts() {
        val state = ShelfStateStore()
        val shelf = ParchmentShelfController(state)
        val list = ParchmentListController(state)
        val grid = ParchmentGridController(state)
        val pattern = ParchmentPatternGridController(state)
        val masonry = ParchmentMasonryGridController(state)
        val justified = ParchmentJustifiedGridController(state)
        val carousel = ParchmentCarouselController(state)
        val parallax = ParchmentParallaxController(state)
        val measuredSizes = mutableListOf<IntSize>()
        val committed = CountDownLatch(1)
        val layers = ParallaxLayers(art, rows, ParallaxOptions.DEFAULT, motionEnabled = false)

        activity.scenario.onActivity { screen ->
            val host = ComposeView(screen)
            host.setContent {
                CompositionLocalProvider(LocalInspectionMode provides true, LocalDensity provides Density(1f)) {
                    val style = rememberCarouselStyle(Preset.MULTI_BROWSE, 64.dp, 6.dp)
                    val box = Modifier.size(160.dp, 20.dp).onGloballyPositioned { measuredSizes.add(it.size) }
                    Column {
                        ParchmentShelf(1L, rows, state, box)
                        ParchmentShelf(2L, rows, shelf, box)
                        ParchmentList(3L, rows, state, box)
                        ParchmentList(4L, rows, list, box)
                        ParchmentGrid(5L, rows, 2, state, box)
                        ParchmentGrid(6L, rows, 2, grid, box)
                        ParchmentPatternGrid(7L, rows, mosaic, state, box)
                        ParchmentPatternGrid(8L, rows, mosaic, pattern, box)
                        ParchmentMasonryGrid(9L, photos, 2, state, box)
                        ParchmentMasonryGrid(10L, photos, 2, masonry, box)
                        ParchmentJustifiedGrid(11L, photos, 40.dp, state, box)
                        ParchmentJustifiedGrid(12L, photos, 40.dp, justified, box)
                        ParchmentCarousel(13L, photos, style, state, box)
                        ParchmentCarousel(14L, photos, style, carousel, box)
                        ParchmentParallax(15L, layers, state, box)
                        ParchmentParallax(16L, layers, parallax, box)
                    }
                }
                SideEffect(committed::countDown)
            }
            screen.setContentView(host, ViewGroup.LayoutParams(240, 400))
        }

        assertTrue("Inspection mode composition committed", committed.await(8, TimeUnit.SECONDS))
        val nativeCount = awaitMeasuredAndCountNativeHosts(measuredSizes, expectedCount = 16)
        assertEquals(0, nativeCount)
        assertTrue(measuredSizes.all { it.width == 160 && it.height == 20 })
        val controllers = listOf(shelf, list, grid, pattern, masonry, justified, carousel, parallax)
        assertTrue(controllers.none { it.isAttached })
    }

    private fun awaitMeasuredAndCountNativeHosts(
        measuredSizes: List<IntSize>,
        expectedCount: Int,
    ): Int {
        val laidOut = CountDownLatch(1)
        var nativeCount = -1
        activity.scenario.onActivity { screen ->
            val root = screen.findViewById<ViewGroup>(android.R.id.content)
            val watcher =
                object : ViewTreeObserver.OnPreDrawListener {
                    override fun onPreDraw(): Boolean {
                        if (measuredSizes.size >= expectedCount) {
                            root.viewTreeObserver.removeOnPreDrawListener(this)
                            nativeCount = findNativeHosts(root).size
                            laidOut.countDown()
                        } else {
                            root.postInvalidateOnAnimation()
                        }
                        return true
                    }
                }
            root.viewTreeObserver.addOnPreDrawListener(watcher)
            root.invalidate()
        }
        assertTrue("Preview placeholders laid out", laidOut.await(8, TimeUnit.SECONDS))
        return nativeCount
    }

    private fun assertInvalidDp(block: () -> Unit) {
        var failure: IllegalArgumentException? = null
        try {
            block()
        } catch (expected: IllegalArgumentException) {
            failure = expected
        }
        assertNotNull(failure)
    }

    private fun findNativeHosts(root: ViewGroup): List<ViewGroup> {
        val found = mutableListOf<ViewGroup>()
        val queue = ArrayDeque<ViewGroup>()
        queue.addLast(root)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            for (index in 0 until current.childCount) {
                val child = current.getChildAt(index)
                if (child is AbstractAdapterView<*, *> || child is ParallaxView) {
                    found.add(child)
                } else if (child is ViewGroup) {
                    queue.addLast(child)
                }
            }
        }
        return found
    }
}
