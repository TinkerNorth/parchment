// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.layout

import android.os.Looper
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.LazyParchmentCarousel
import mobi.parchment.compose.lazy.LazyParchmentPager
import mobi.parchment.compose.lazy.ParchmentCarouselOptions
import mobi.parchment.compose.lazy.ParchmentCarouselPreset
import mobi.parchment.compose.lazy.ParchmentIndicatorStyle
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentPageIndicator
import mobi.parchment.compose.lazy.ParchmentSectionDecoration
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.animateTapToFocus
import mobi.parchment.compose.lazy.computeTapToFocusDelta
import mobi.parchment.compose.lazy.internal.core.CarouselPageSource
import mobi.parchment.compose.lazy.internal.core.IndexedExtentSource
import mobi.parchment.compose.lazy.internal.core.ScrollTargetResolver
import mobi.parchment.compose.lazy.internal.focus.BeyondBoundsNavigator
import mobi.parchment.compose.lazy.internal.layout.CarouselEngineCache
import mobi.parchment.compose.lazy.internal.layout.CarouselLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.SectionDecorationRange
import mobi.parchment.compose.lazy.internal.layout.drawSectionDecorations
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.maskClipFade
import mobi.parchment.compose.lazy.rememberParchmentSnapFlingBehavior
import mobi.parchment.compose.lazy.testing.withComposeNativeHost
import mobi.parchment.widget.adapterview.SnapAlignment
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class CarouselPagerAndDecorationBranchTest {
    @After
    public fun drainMainLooper() {
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    public fun carouselMultiChildCardEngineCacheAndPagerCoverLayoutBranches() {
        // 1. CarouselEngineCache: cache hits/misses, needsFocalAlignment, circular wrap cases.
        val cache = CarouselEngineCache()
        val cfgCirc =
            CarouselLayoutConfig(
                ParchmentCarouselPreset.HERO,
                140,
                20,
                8,
                false,
                false,
            ).withOptions(ParchmentCarouselOptions(circular = true))
        val eng1 = cache.resolve(300, cfgCirc, 8)
        assertEquals(eng1, cache.resolve(300, cfgCirc, 8))
        // Different itemCount/spacing/preset/circular/width triggers rebuild.
        cache.resolve(320, cfgCirc, 8)
        cache.resolve(320, cfgCirc, 10)
        val engCirc = cache.resolve(300, cfgCirc, 8)
        val midOffset = engCirc.focalScroll(3)
        assertTrue(cache.resolveCircularFocalScroll(engCirc, 5, midOffset, preferredForward = true) >= midOffset)
        assertTrue(cache.resolveCircularFocalScroll(engCirc, 1, midOffset, preferredForward = true) >= midOffset)
        assertTrue(cache.resolveCircularFocalScroll(engCirc, 5, midOffset, preferredForward = false) <= midOffset)
        assertTrue(cache.resolveCircularFocalScroll(engCirc, 1, midOffset, preferredForward = false) <= midOffset)
        assertTrue(cache.resolveCircularFocalScroll(engCirc, 2, midOffset, preferredForward = null) >= 0L)
        // Edge at offset 0 with preferredForward=false falls back to nearestFocalScroll when candidate < 0.
        assertTrue(cache.resolveCircularFocalScroll(engCirc, 7, 0L, preferredForward = false) >= 0L)

        // needsFocalAlignment: fullExtent<=0, missing item, vertical & horizontal exposed vs clipped.
        val infoV =
            ParchmentLayoutInfo(
                visibleItemsInfo =
                    listOf(
                        ParchmentItemInfo(0, 1L, IntOffset(0, -40), IntSize(200, 100)),
                        ParchmentItemInfo(1, 2L, IntOffset(0, 60), IntSize(200, 100)),
                    ),
                viewportStartOffset = 0L,
                viewportEndOffset = 200L,
                totalItemsCount = 5,
                viewportSize = IntSize(200, 200),
                orientation = Orientation.Vertical,
            )
        assertEquals(false, cache.needsFocalAlignment(infoV, 0, 0))
        assertEquals(true, cache.needsFocalAlignment(infoV, 99, 100))
        assertEquals(true, cache.needsFocalAlignment(infoV, 0, 100)) // clipped at top -> exposed 60 < 100
        assertEquals(false, cache.needsFocalAlignment(infoV, 1, 100)) // fully exposed 100 >= 100
    }

    @Test
    public fun carouselMultiChildAndPagerCoverBeyondBoundsAndOrientationChanges() {
        // Mounted LazyParchmentCarousel emitting 2 sibling Boxes per slot exercises placeMultiCard & maskClipFade.
        var orientation by mutableStateOf(Orientation.Horizontal)
        val carouselState = ParchmentState()
        withComposeNativeHost(
            width = 300,
            height = 200,
            content = {
                LazyParchmentCarousel(
                    preferredCardWidth = 140.dp,
                    modifier = Modifier.fillMaxSize(),
                    state = carouselState,
                    spacing = 8.dp,
                    cornerRadius = 10.dp,
                    focalSnap = true,
                    overscrollEffect = null,
                    options = ParchmentCarouselOptions(orientation = orientation, circular = true, tapToFocus = true),
                ) {
                    items(6, key = { it.toLong() + 1L }) {
                        // Two sibling composables inside one slot exercise placeMultiCard.
                        Box(Modifier.fillMaxSize().maskClipFade())
                        Box(Modifier.size(40.dp))
                    }
                }
            },
        ) { host ->
            assertTrue(carouselState.layoutInfo.visibleItemsInfo.isNotEmpty())
            val nav = carouselState.targetResolver as? BeyondBoundsNavigator
            assertNotNull(nav)
            checkNotNull(nav).searchBeyondBounds(forward = true, focusedBounds = { null }, maxSteps = 1) { "ok" }
            checkNotNull(nav).searchBeyondBounds(forward = false, focusedBounds = { null }, maxSteps = 1) { "ok" }
            carouselState.dispatchRawDelta(120f)
            host.stepFrames(2)
            orientation = Orientation.Vertical
            host.stepFrames(2)
            host.drawFrame()
        }

        // Mounted LazyParchmentPager: orientations, circular/finite, beyond-bounds.
        mountAndSearchPager()
    }

    private fun mountAndSearchPager() {
        var pagerOrientation by mutableStateOf(Orientation.Horizontal)
        var pagerCircular by mutableStateOf(true)
        val pagerState = ParchmentState(initialFirstVisibleItemIndex = 2)
        withComposeNativeHost(
            width = 240,
            height = 200,
            content = {
                LazyParchmentPager(
                    modifier = Modifier.fillMaxSize(),
                    state = pagerState,
                    orientation = pagerOrientation,
                    circular = pagerCircular,
                    pageSpacing = 8.dp,
                    contentPadding = PaddingValues(12.dp),
                    overscrollEffect = null,
                ) {
                    items(6, key = { it.toLong() + 10L }) { Box(Modifier.fillMaxSize()) }
                }
            },
        ) { host ->
            assertTrue(pagerState.layoutInfo.visibleItemsInfo.isNotEmpty())
            val nav = pagerState.targetResolver as? BeyondBoundsNavigator
            assertNotNull(nav)
            checkNotNull(nav).searchBeyondBounds(forward = true, focusedBounds = { null }, maxSteps = 2) { "fwd" }
            checkNotNull(nav).searchBeyondBounds(forward = false, focusedBounds = { null }, maxSteps = 2) { "bwd" }

            pagerOrientation = Orientation.Vertical
            pagerCircular = false
            host.stepFrames(2)
            checkNotNull(nav).searchBeyondBounds(forward = true, focusedBounds = { null }, maxSteps = 1) { "v-fwd" }
            checkNotNull(nav).searchBeyondBounds(forward = false, focusedBounds = { null }, maxSteps = 1) { "v-bwd" }
        }
    }

    @Test
    public fun sectionDecorationsPageIndicatorAndSnapFlingHelpersCoverRemainingBranches() {
        // SectionDecorationDrawer: sorted & unsorted visible lists, bg & fg passes, vertical & horizontal.
        val bgCalls = AtomicInteger(0)
        val divCalls = AtomicInteger(0)
        val ovCalls = AtomicInteger(0)
        val decFull =
            ParchmentSectionDecoration(
                background = { _, _ -> bgCalls.incrementAndGet() },
                divider = { _, _ -> divCalls.incrementAndGet() },
                overlay = { _, _ -> ovCalls.incrementAndGet() },
            )
        val decEmpty = ParchmentSectionDecoration()
        val ranges =
            listOf(
                SectionDecorationRange(0, 1, decFull),
                SectionDecorationRange(2, 3, decEmpty),
                SectionDecorationRange(4, 5, decFull),
            )
        val sortedItems =
            listOf(
                ParchmentItemInfo(0, 1L, IntOffset(0, 0), IntSize(100, 50)),
                ParchmentItemInfo(1, 2L, IntOffset(0, 50), IntSize(100, 50)),
                ParchmentItemInfo(4, 5L, IntOffset(0, 200), IntSize(100, 50)),
            )
        val unsortedItems =
            listOf(
                ParchmentItemInfo(4, 5L, IntOffset(200, 0), IntSize(50, 100)),
                ParchmentItemInfo(0, 1L, IntOffset(0, 0), IntSize(50, 100)),
                ParchmentItemInfo(1, 2L, IntOffset(50, 0), IntSize(50, 100)),
            )
        val bmp = createBitmap(300, 300)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bmp.asImageBitmap()), Size(300f, 300f)) {
            drawSectionDecorations(ParchmentLayoutInfo.Empty, ranges, backgroundPass = true)
            val sortedInfo = ParchmentLayoutInfo(sortedItems, 0L, 300L, 6, IntSize(300, 300), Orientation.Vertical)
            drawSectionDecorations(sortedInfo, ranges, backgroundPass = true)
            drawSectionDecorations(sortedInfo, ranges, backgroundPass = false)
            val unsortedInfo =
                ParchmentLayoutInfo(unsortedItems, 0L, 300L, 6, IntSize(300, 300), Orientation.Horizontal)
            drawSectionDecorations(unsortedInfo, ranges, backgroundPass = true)
            drawSectionDecorations(unsortedInfo, ranges, backgroundPass = false)
        }
        assertTrue(bgCalls.get() >= 4)
        assertTrue(divCalls.get() >= 4)
        assertTrue(ovCalls.get() >= 4)
    }

    @Test
    public fun pageIndicatorStylesAndSnapFlingHelpersCoverRemainingBranches() {
        // ParchmentPageIndicator across all 4 styles & IndicatorMath edge cases.
        val indState = ParchmentState()
        indState.applyMeasureResult(
            ParchmentLayoutInfo(
                visibleItemsInfo =
                    listOf(
                        ParchmentItemInfo(2, 2L, IntOffset(-40, 0), IntSize(200, 100)),
                        ParchmentItemInfo(3, 3L, IntOffset(160, 0), IntSize(200, 100)),
                    ),
                viewportStartOffset = 440L,
                viewportEndOffset = 640L,
                totalItemsCount = 12,
                viewportSize = IntSize(200, 100),
                orientation = Orientation.Horizontal,
            ),
            2,
            40,
            null,
        )
        var style by mutableStateOf(ParchmentIndicatorStyle.WORM)
        val progressVal by mutableFloatStateOf(0.5f)
        withComposeNativeHost(
            width = 240,
            height = 60,
            content = {
                ParchmentPageIndicator(
                    state = indState,
                    style = style,
                    circular = true,
                    autoPlayProgress = { progressVal },
                )
            },
        ) { host ->
            for (nextStyle in ParchmentIndicatorStyle.entries) {
                style = nextStyle
                host.stepFrames(1)
                host.drawFrame()
            }
        }

        // ParchmentSnapFlingBehaviorKt: rememberParchmentSnapFlingBehavior, computeTapToFocusDelta, animateTapToFocus.
        verifyTapToFocusAndSnapFling()
    }

    private fun verifyTapToFocusAndSnapFling() {
        val snapState = ParchmentState()
        assertNull(computeTapToFocusDelta(snapState, 0, SnapAlignment.CENTER))
        val indexedResolver =
            object : ScrollTargetResolver, IndexedExtentSource {
                override val viewportExtent: Int = 200
                override val itemCount: Int = 10
                override val itemSpacingPx: Int = 0

                override fun estimatedItemExtent(index: Int): Int = 80

                override fun indexForKey(key: Any): Int = (key as? Long)?.toInt() ?: -1

                override fun scrollOffsetForItem(
                    index: Int,
                    edgeFromPadding: Int,
                ): Long = (index * 80L + edgeFromPadding).coerceIn(0L, 600L)
            }
        snapState.attach(indexedResolver, indexedResolver)
        snapState.scrollEngine.updateBounds(600L)
        // Empty layoutInfo yields null delta -> animateTapToFocus falls back to animateScrollToItem.
        val stepClock =
            object : MonotonicFrameClock {
                private var nanos = 0L

                override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
                    nanos += 16_000_000L
                    return onFrame(nanos)
                }
            }
        runBlocking(stepClock) {
            animateTapToFocus(snapState, 3, SnapAlignment.CENTER, 160f)
        }
        // Populate layoutInfo & resolve offscreen item via IndexedExtentSource (host == null -> unclamped).
        snapState.applyMeasureResult(
            ParchmentLayoutInfo(
                visibleItemsInfo = listOf(ParchmentItemInfo(0, 0L, IntOffset(0, 0), IntSize(200, 80))),
                viewportStartOffset = 0L,
                viewportEndOffset = 200L,
                totalItemsCount = 10,
                viewportSize = IntSize(200, 200),
                orientation = Orientation.Vertical,
            ),
            0,
            0,
            null,
        )
        assertNotNull(computeTapToFocusDelta(snapState, 5, SnapAlignment.CENTER))
        snapState.scrollEngine.onRemeasurementAvailable(
            object : Remeasurement {
                override fun forceRemeasure() = Unit
            },
        )
        assertNotNull(computeTapToFocusDelta(snapState, 5, SnapAlignment.CENTER))

        // CarouselPageSource offscreen delta branch (usesFocalAlignment = true -> edgeFromPadding = 0).
        verifyCarouselSnapFling(snapState, indexedResolver)
    }

    private fun verifyCarouselSnapFling(
        snapState: ParchmentState,
        indexedResolver: ScrollTargetResolver,
    ) {
        snapState.detach(indexedResolver)
        val carouselResolver =
            object : ScrollTargetResolver, CarouselPageSource {
                override val viewportExtent: Int = 200
                override val itemCount: Int = 10
                override val carouselStep: Int = 100
                override val carouselItemCount: Int = 10
                override val carouselMaxScroll: Long = 800L
                override val carouselIsCircular: Boolean = false
                override val usesFocalAlignment: Boolean = true

                override fun indexForKey(key: Any): Int = (key as? Long)?.toInt() ?: -1

                override fun scrollOffsetForItem(
                    index: Int,
                    edgeFromPadding: Int,
                ): Long = (index * 100L + edgeFromPadding).coerceIn(0L, 800L)
            }
        snapState.attach(carouselResolver, carouselResolver)
        assertNotNull(computeTapToFocusDelta(snapState, 4, SnapAlignment.CENTER))

        withComposeNativeHost(
            width = 100,
            height = 100,
            content = {
                val fling = rememberParchmentSnapFlingBehavior(snapState, SnapAlignment.CENTER, maxCellsPerFling = 2)
                assertNotNull(fling)
                Box(Modifier.fillMaxSize())
            },
        ) { _ -> }
    }
}
