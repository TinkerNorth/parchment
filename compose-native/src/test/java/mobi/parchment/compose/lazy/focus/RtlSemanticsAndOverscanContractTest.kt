// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.focus

import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import mobi.parchment.compose.lazy.ListItemProvider
import mobi.parchment.compose.lazy.ParchmentAxisConfig
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentPageIndicator
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.PatternItemProvider
import mobi.parchment.compose.lazy.internal.core.ParchmentSemantics
import mobi.parchment.compose.lazy.internal.focus.FocusNav
import mobi.parchment.compose.lazy.internal.layout.ListLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.ListLayoutController
import mobi.parchment.compose.lazy.internal.layout.ListLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.PagerLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.PagerLayoutController
import mobi.parchment.compose.lazy.internal.layout.StickyPinTracker
import mobi.parchment.compose.lazy.internal.motion.ParallaxPlaneStrip
import mobi.parchment.compose.lazy.internal.motion.ParallaxSceneEntry
import mobi.parchment.compose.lazy.internal.motion.ParallaxStageResolver
import mobi.parchment.compose.lazy.isItemCompletelyVisible
import mobi.parchment.compose.lazy.isItemVisibleInViewport
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.testing.FakeMeasurable
import mobi.parchment.compose.lazy.testing.FakeMeasureScope
import mobi.parchment.compose.lazy.testing.FakePlaceable
import mobi.parchment.compose.lazy.testing.FakeRemeasurement
import mobi.parchment.compose.lazy.testing.fakeLazyLayoutMeasureScope
import mobi.parchment.compose.lazy.testing.withComposeNativeHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class RtlSemanticsAndOverscanContractTest {
    @Test
    public fun pageIndicatorSemanticsUsesLocalLayoutDirectionInRtl() {
        val state = ParchmentState()
        // Horizontal RTL page 1 (second page) of 5: item 1 sits at x=100..400 (right-aligned in 400px viewport).
        val rtlInfo =
            ParchmentLayoutInfo(
                visibleItemsInfo =
                    listOf(
                        ParchmentItemInfo(1, 1L, IntOffset(100, 0), IntSize(300, 200)),
                        ParchmentItemInfo(2, 2L, IntOffset(-200, 0), IntSize(300, 200)),
                    ),
                viewportStartOffset = 300L,
                viewportEndOffset = 700L,
                totalItemsCount = 5,
                viewportSize = IntSize(400, 200),
                axisConfig = ParchmentAxisConfig(Orientation.Horizontal, reverseLayout = false),
            )
        state.applyMeasureResult(rtlInfo, firstIndex = 1, firstOffset = 0, nextAnchor = null)

        withComposeNativeHost(
            width = 400,
            height = 100,
            content = {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    ParchmentPageIndicator(
                        state = state,
                        modifier = Modifier.testTag("rtl-indicator"),
                    )
                }
            },
        ) { host ->
            val node = findSemanticsByTag(host.view, "rtl-indicator")
            val desc = node.config[SemanticsProperties.ContentDescription].single()
            assertEquals("Page 2 of 5", desc)
        }
    }

    @Test
    public fun semanticsElementInvalidatesOnDynamicConfigChangesAndParallaxForegroundIsReactive() {
        val state = ParchmentState()
        val surface = MutableTestSemanticsSurface(state)
        val orientationState = mutableStateOf(Orientation.Vertical)
        val reverseState = mutableStateOf(false)

        withComposeNativeHost(
            width = 300,
            height = 300,
            content = {
                surface.orientation = orientationState.value
                surface.reverseLayout = reverseState.value
                Box(with(FocusNav) { Modifier.fillMaxSize().testTag("sem-box").applySemantics(surface) })
            },
        ) { host ->
            val before = findSemanticsByTag(host.view, "sem-box")
            assertTrue(before.config.contains(SemanticsProperties.VerticalScrollAxisRange))
            assertFalse(before.config.contains(SemanticsProperties.HorizontalScrollAxisRange))
            assertFalse(before.config[SemanticsProperties.VerticalScrollAxisRange].reverseScrolling)

            orientationState.value = Orientation.Horizontal
            reverseState.value = true
            host.stepFrames(2)
            val after = findSemanticsByTag(host.view, "sem-box")
            assertTrue(after.config.contains(SemanticsProperties.HorizontalScrollAxisRange))
            assertFalse(after.config.contains(SemanticsProperties.VerticalScrollAxisRange))
            assertTrue(after.config[SemanticsProperties.HorizontalScrollAxisRange].reverseScrolling)
        }

        // ParallaxStageResolver.foreground is snapshot-backed so rowCount updates reactively.
        val resolver = ParallaxStageResolver(ParchmentState())
        val observedReads = ArrayList<Any>()
        val snapshot = Snapshot.takeSnapshot(readObserver = { observedReads.add(it) })
        val observedRows =
            try {
                snapshot.enter { resolver.lineCount }
            } finally {
                snapshot.dispose()
            }
        assertEquals(0, observedRows)
        assertTrue("Expected snapshot read on ParallaxStageResolver.foreground", observedReads.isNotEmpty())

        val strip =
            ParallaxPlaneStrip(
                viewportPx = 400,
                gapPx = 0,
                scenes = listOf(ParallaxSceneEntry(1L, 300), ParallaxSceneEntry(2L, 300)),
            )
        resolver.update(strip, 400)
        assertEquals(2, resolver.lineCount)
    }

    @Test
    public fun segmentedSnapshotPrefersExplicitKeysAndAvoidsUnkeyedStickyFooterCollisionAtZero() {
        val tracker = StickyPinTracker()
        val provider =
            ListItemProvider.collect(tracker) {
                stickyHeader { _ -> }
                items(count = 5, key = { it.toLong() }) { _ -> }
                sectionFooter {}
            }
        assertEquals(7, provider.itemCount)
        // Must NOT throw "Duplicate stable key 0" and must resolve key 0L to explicit keyed item at index 1.
        assertEquals(1, provider.positionForStableId(0L))
        assertEquals(2, provider.positionForStableId(1L))
        assertEquals(5, provider.positionForStableId(4L))
        // Unkeyed footer at ordinal 6 resolves cleanly via ordinal fallback when no explicit key == 6L.
        assertEquals(6, provider.positionForStableId(6L))

        // Unkeyed footer at ordinal 2 coexisting with keyed item having id == 2L resolves to keyed item.
        val footerCollision =
            ListItemProvider.collect(tracker) {
                items(count = 2, key = { (it + 1).toLong() }) { _ -> }
                sectionFooter {}
            }
        assertEquals(1, footerCollision.positionForStableId(2L))
    }

    @Test
    public fun listCandidateOverscanExcludesPreViewportItemsFromFirstVisibleAndAnchor() {
        val listState = ParchmentState()
        listState.candidateOverscanPx = 200
        val listScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val stickyTracker = StickyPinTracker()
        val listProvider =
            mutableStateOf(
                ListItemProvider.collect(stickyTracker) { items(20, key = { it.toLong() }) {} },
            )
        val listController = ListLayoutController(listState, listProvider, stickyTracker, listScope, null)
        listState.scrollEngine.onRemeasurementAvailable(FakeRemeasurement())
        listState.attach(listController, listController)
        try {
            val config =
                ListLayoutConfig(
                    orientation = Orientation.Vertical,
                    spacingPx = 0,
                    extentProvider = null,
                    followTailPx = 0,
                    contentPadding = PaddingValues(),
                    flags = ListLayoutFlags(reverseLayout = false),
                )
            listController.sync(config, clip = false, inspection = true, disableAnimations = true)
            val mScope = fixedExtentMeasureScope(100)
            with(listController) { mScope.measure(Constraints.fixed(300, 300)) }.placeChildren()
            listState.scrollEngine.jumpTo(500L)
            with(listController) { mScope.measure(Constraints.fixed(300, 300)) }.placeChildren()

            assertTrue(
                "Overscan should still admit pre-viewport item 3 in visibleItemsInfo",
                listState.layoutInfo.visibleItemsInfo.any { it.index == 3 },
            )
            assertEquals(5, listState.firstVisibleItemIndex)
            assertEquals(0, listState.firstVisibleItemScrollOffset)
            assertEquals(5, listState.anchor?.position)
            assertEquals(0, listState.anchor?.edgeFromPadding)
        } finally {
            listController.dispose()
            listState.detach(listController)
            listScope.cancel()
        }
    }

    @Test
    public fun pagerCandidateOverscanExcludesPreViewportItemsFromFirstVisibleAndAnchor() {
        val pagerState = ParchmentState()
        pagerState.candidateOverscanPx = 400
        val pagerScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val pagerProvider = mutableStateOf(PatternItemProvider.collect { items(5, key = { it.toLong() + 10L }) {} })
        val pagerController = PagerLayoutController(pagerState, pagerProvider, pagerScope, null)
        pagerState.scrollEngine.onRemeasurementAvailable(FakeRemeasurement())
        pagerState.attach(pagerController, pagerController)
        try {
            pagerController.sync(PagerLayoutConfig(Orientation.Horizontal, false, 0, PaddingValues(), false), true)
            val mScope = fixedExtentMeasureScope(400)
            with(pagerController) { mScope.measure(Constraints.fixed(400, 300)) }.placeChildren()
            pagerState.scrollEngine.jumpTo(800L)
            with(pagerController) { mScope.measure(Constraints.fixed(400, 300)) }.placeChildren()

            assertEquals(listOf(1, 2, 3), pagerState.layoutInfo.visibleItemsInfo.map { it.index })
            assertEquals(2, pagerState.firstVisibleItemIndex)
            assertEquals(0, pagerState.firstVisibleItemScrollOffset)
            assertEquals(2, pagerState.anchor?.position)
        } finally {
            pagerController.dispose()
            pagerState.detach(pagerController)
            pagerScope.cancel()
        }
    }

    @Test
    public fun scrollOutcomeMirrorsContentPaddingUnderReverseLayoutAndHorizontalRtl() {
        val reversedState = ParchmentState()
        reversedState.applyMeasureResult(
            ParchmentLayoutInfo(
                visibleItemsInfo =
                    listOf(
                        // Physical content window for reverseLayout (before=80 bottom, after=20 top) is y=[20..320].
                        ParchmentItemInfo(0, 1L, IntOffset(0, 220), IntSize(300, 100)),
                        ParchmentItemInfo(1, 2L, IntOffset(0, 330), IntSize(300, 60)),
                    ),
                viewportStartOffset = 0L,
                viewportEndOffset = 400L,
                totalItemsCount = 2,
                viewportSize = IntSize(300, 400),
                axisConfig = ParchmentAxisConfig(Orientation.Vertical, true, beforeContentPadding = 80, 20),
            ),
            firstIndex = 0,
            firstOffset = 0,
            nextAnchor = null,
        )
        assertTrue(reversedState.isItemCompletelyVisible(1L))
        assertFalse(reversedState.isItemVisibleInViewport(2L))

        val rtlState = createHorizontalRtlState()
        assertTrue(rtlState.isItemCompletelyVisible(10L))
        assertFalse(rtlState.isItemVisibleInViewport(20L))
    }
}

private class MutableTestSemanticsSurface(
    override val scrollHostState: ParchmentState,
) : ParchmentSemantics {
    override var orientation: Orientation = Orientation.Vertical
    override var reverseLayout: Boolean = false
    override val lineCount: Int = 10
    override val breadthUnits: Int = 1
    override val viewportExtent: Int = 300
    override val scrollOffset: Long = 0L
    override val maxScrollOffset: Long = 1_000L

    override fun indexForKey(key: Any): Int = -1

    override fun scrollToIndex(position: Int): Boolean = false
}

private fun fixedExtentMeasureScope(itemExtent: Int) =
    fakeLazyLayoutMeasureScope(FakeMeasureScope(parentWidth = 400)) {
        listOf(
            FakeMeasurable(width = itemExtent, height = itemExtent) { constraints ->
                val w = if (constraints.hasFixedWidth) constraints.maxWidth else itemExtent
                val h = if (constraints.hasFixedHeight) constraints.maxHeight else itemExtent
                FakePlaceable(w.coerceAtLeast(1), h.coerceAtLeast(1))
            },
        )
    }

private fun createHorizontalRtlState(): ParchmentState =
    ParchmentState().apply {
        scrollEngine.layoutDirection = LayoutDirection.Rtl
        applyMeasureResult(
            ParchmentLayoutInfo(
                visibleItemsInfo =
                    listOf(
                        // Horizontal RTL (before=80 right, after=20 left) physical content window is x=[20..320].
                        ParchmentItemInfo(0, 10L, IntOffset(220, 0), IntSize(100, 200)),
                        ParchmentItemInfo(1, 20L, IntOffset(330, 0), IntSize(60, 200)),
                    ),
                viewportStartOffset = 0L,
                viewportEndOffset = 400L,
                totalItemsCount = 2,
                viewportSize = IntSize(400, 200),
                axisConfig = ParchmentAxisConfig(Orientation.Horizontal, false, beforeContentPadding = 80, 20),
            ),
            firstIndex = 0,
            firstOffset = 0,
            nextAnchor = null,
        )
    }

private fun findSemanticsByTag(
    view: View,
    tag: String,
): SemanticsNode {
    val root = findRootForTest(view).semanticsOwner.unmergedRootSemanticsNode
    return findTagRecursive(root, tag) ?: error("Semantics node with tag '$tag' not found")
}

private fun findRootForTest(view: View): RootForTest {
    if (view is RootForTest) return view
    if (view is ViewGroup) {
        for (i in 0 until view.childCount) {
            val found = runCatching { findRootForTest(view.getChildAt(i)) }.getOrNull()
            if (found != null) return found
        }
    }
    error("No RootForTest found")
}

private fun findTagRecursive(
    node: SemanticsNode,
    tag: String,
): SemanticsNode? {
    var found: SemanticsNode? =
        if (node.config.contains(SemanticsProperties.TestTag) && node.config[SemanticsProperties.TestTag] == tag) {
            node
        } else {
            null
        }
    for (child in node.children) {
        if (found != null) break
        found = findTagRecursive(child, tag)
    }
    return found
}
