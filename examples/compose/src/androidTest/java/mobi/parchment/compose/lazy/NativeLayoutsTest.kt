// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.view.View.MeasureSpec
import android.view.ViewGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.ShelfConsumerActivity
import mobi.parchment.widget.adapterview.ItemAspectRatios
import mobi.parchment.widget.adapterview.MaskedCarouselView
import mobi.parchment.widget.adapterview.gridview.GridSpanSizeLookup
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeLayoutsTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun lazyParchmentListSupportsExtentProviderStickyHeadersAndFollowTail() {
        activity.scenario.onActivity { screen ->
            val state = ParchmentState()
            var count by mutableIntStateOf(20)
            val latestPinProgress = FloatArray(1) { -1f }
            val provider =
                object : ItemExtentProvider {
                    override fun getItemExtent(
                        position: Int,
                        viewport: ViewGroup?,
                        vertical: Boolean,
                    ): Int = 60

                    override fun getItemExtentPrefix(
                        exclusiveEnd: Int,
                        viewport: ViewGroup?,
                        vertical: Boolean,
                    ): Long = exclusiveEnd.toLong() * 60L
                }
            val view =
                mountCompose(screen, 240, 300) {
                    LazyParchmentList(
                        state = state,
                        extentProvider = provider,
                        followTailThreshold = 40.dp,
                        modifier = Modifier.fillMaxSize(),
                        overscrollEffect = null,
                    ) {
                        stickyHeader(key = 10_000L) { headerState ->
                            latestPinProgress[0] = headerState.pinProgress
                            Box(Modifier.fillMaxWidth().height(60.dp))
                        }
                        items(count, key = { it.toLong() + 1L }) { index ->
                            Box(Modifier.fillMaxWidth().height(60.dp).semantics { contentDescription = "Row $index" })
                        }
                    }
                }
            assertTrue(state.layoutInfo.visibleItemsInfo.isNotEmpty())
            runBlocking { state.scrollToItem(count) }
            relayout(view, 240, 300)
            assertTrue(latestPinProgress[0] in 0f..1f)
            val tailOffset = state.scrollOffsetPixels

            // Appending rows while near tail advances scroll to the new bottom.
            count = 25
            Snapshot.sendApplyNotifications()
            relayout(view, 240, 300)
            assertTrue(state.scrollOffsetPixels >= tailOffset)
        }
    }

    @Test
    fun lazyParchmentShelfRendersHorizontalLtrAndRtl() {
        activity.scenario.onActivity { screen ->
            val ltr = ParchmentState()
            mountCompose(screen, 300, 120) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    LazyParchmentShelf(state = ltr, modifier = Modifier.fillMaxSize(), overscrollEffect = null) {
                        items(10, key = { it.toLong() }) { Box(Modifier.width(80.dp).height(120.dp)) }
                    }
                }
            }
            val ltrFirst = ltr.layoutInfo.visibleItemsInfo.first()
            assertEquals(0, ltrFirst.offset.x)

            val rtl = ParchmentState()
            mountCompose(screen, 300, 120) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    LazyParchmentShelf(state = rtl, modifier = Modifier.fillMaxSize(), overscrollEffect = null) {
                        items(10, key = { it.toLong() }) { Box(Modifier.width(80.dp).height(120.dp)) }
                    }
                }
            }
            val rtlFirst = rtl.layoutInfo.visibleItemsInfo.first()
            assertEquals(300 - rtlFirst.size.width, rtlFirst.offset.x)
        }
    }

    @Test
    fun lazyParchmentGridSupportsAdaptiveColumnsVariableSpansAndAnchorPreservation() {
        activity.scenario.onActivity { screen ->
            val state = ParchmentState()
            val spans = GridSpanSizeLookup { pos, lanes -> if (pos == 0) lanes else 1 }
            val view =
                mountCompose(screen, 240, 320) {
                    LazyParchmentGrid(
                        columns = ParchmentGridCells.Adaptive(100.dp),
                        spanSizeLookup = spans,
                        verticalSpacing = 4.dp,
                        horizontalSpacing = 4.dp,
                        state = state,
                        modifier = Modifier.fillMaxSize(),
                        overscrollEffect = null,
                    ) {
                        items(30, key = { it.toLong() + 100L }) {
                            Box(Modifier.fillMaxWidth().height(80.dp))
                        }
                    }
                }
            val firstTile = state.layoutInfo.visibleItemsInfo.first()
            assertEquals(240, firstTile.size.width)

            runBlocking { state.scrollToItem(10) }
            relayout(view, 240, 320)
            val anchored = state.layoutInfo.visibleItemsInfo.first()
            val anchoredKey = anchored.key
            relayout(view, 480, 320)
            assertTrue(state.layoutInfo.visibleItemsInfo.any { it.key == anchoredKey })
        }
    }

    @Test
    fun masonryAndJustifiedGridsPreserveAnchorAcrossResizeAndAppend() {
        var justifiedStateHolder: ParchmentState? = null
        activity.scenario.onActivity { screen ->
            val ratios = ItemAspectRatios { pos -> if (pos % 3 == 0) 1.5f else 0.8f }
            val masonryState = ParchmentState()
            val masonryView =
                mountCompose(screen, 300, 400) {
                    LazyParchmentMasonryGrid(
                        columns = ParchmentGridCells.Adaptive(100.dp),
                        aspectRatios = ratios,
                        state = masonryState,
                        modifier = Modifier.fillMaxSize(),
                        overscrollEffect = null,
                    ) {
                        items(40, key = { it.toLong() + 1_000L }) { Box(Modifier.fillMaxSize()) }
                    }
                }
            runBlocking { masonryState.scrollToItem(12) }
            relayout(masonryView, 300, 400)
            val masonryAnchored = masonryState.layoutInfo.visibleItemsInfo.first()
            val masonryKey = masonryAnchored.key
            relayout(masonryView, 450, 400)
            relayout(masonryView, 300, 400)
            assertTrue(masonryState.layoutInfo.visibleItemsInfo.any { it.key == masonryKey })

            val justifiedState = ParchmentState()
            var count by mutableIntStateOf(16)
            mountCompose(screen, 320, 400) {
                LazyParchmentJustifiedGrid(
                    targetRowHeight = 100.dp,
                    aspectRatios = ratios,
                    spacing = 4.dp,
                    state = justifiedState,
                    modifier = Modifier.fillMaxSize(),
                    overscrollEffect = null,
                ) {
                    items(count, key = { it.toLong() + 2_000L }) { Box(Modifier.fillMaxSize()) }
                }
            }
            assertTrue(justifiedState.layoutInfo.visibleItemsInfo.isNotEmpty())
            count = 32
            Snapshot.sendApplyNotifications()
            justifiedStateHolder = justifiedState
        }
        runBlocking(Dispatchers.Main) {
            awaitFrame()
            awaitFrame()
        }
        activity.scenario.onActivity {
            assertEquals(32, checkNotNull(justifiedStateHolder).layoutInfo.totalItemsCount)
        }
    }

    @Test
    fun carouselAndParallaxStageRenderAndClampUnderInspectionMode() {
        activity.scenario.onActivity { screen ->
            val carouselState = ParchmentState()
            mountUnboundedPreview(screen) {
                LazyParchmentCarousel(
                    preset = MaskedCarouselView.Preset.MULTI_BROWSE,
                    preferredCardWidth = 140.dp,
                    cornerRadius = 12.dp,
                    spacing = 8.dp,
                    state = carouselState,
                    overscrollEffect = null,
                ) {
                    items(6, key = { it.toLong() }) { Box(Modifier.fillMaxSize()) }
                }
            }
            assertTrue(carouselState.layoutInfo.visibleItemsInfo.isNotEmpty())

            val parallaxState = ParchmentState()
            val scenes = ParchmentSceneList.of(ParchmentSceneSpec(1L, 300.dp), ParchmentSceneSpec(2L, 300.dp))
            mountUnboundedPreview(screen) {
                ParchmentParallaxStage(
                    foregroundScenes = scenes,
                    backgroundScenes = scenes,
                    state = parallaxState,
                    overscrollEffect = null,
                    backgroundContent = { Box(Modifier.fillMaxSize()) },
                    foregroundContent = { Box(Modifier.fillMaxSize()) },
                )
            }
            assertTrue(parallaxState.layoutInfo.visibleItemsInfo.isNotEmpty())

            val listHost =
                mountUnboundedPreview(screen) {
                    LazyParchmentList(contentPadding = PaddingValues(8.dp), overscrollEffect = null) {
                        items(4, key = { it.toLong() }) { Box(Modifier.size(40.dp)) }
                    }
                }
            assertTrue(listHost.measuredHeight > 0)
        }
    }

    private fun mountUnboundedPreview(
        screen: ShelfConsumerActivity,
        content: @Composable () -> Unit,
    ): ComposeView {
        val host = ComposeView(screen)
        host.setContent { CompositionLocalProvider(LocalInspectionMode provides true, content = content) }
        screen.setContentView(host)
        host.measure(
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
        )
        host.layout(0, 0, host.measuredWidth, host.measuredHeight)
        return host
    }

    private fun mountCompose(
        screen: ShelfConsumerActivity,
        width: Int,
        height: Int,
        content: @Composable () -> Unit,
    ): ComposeView {
        val view = ComposeView(screen)
        view.setContent(content)
        screen.setContentView(view, ViewGroup.LayoutParams(width, height))
        relayout(view, width, height)
        return view
    }

    private fun relayout(
        view: ComposeView,
        width: Int,
        height: Int,
    ) {
        view.measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, width, height)
    }
}
