// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.focus

import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.LazyParchmentPager
import mobi.parchment.compose.lazy.ParchmentAccordionState
import mobi.parchment.compose.lazy.ParchmentKeySet
import mobi.parchment.compose.lazy.ParchmentParallaxStage
import mobi.parchment.compose.lazy.ParchmentPivotBringIntoViewSpec
import mobi.parchment.compose.lazy.ParchmentSceneList
import mobi.parchment.compose.lazy.ParchmentSceneSpec
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.expandableSection
import mobi.parchment.compose.lazy.internal.focus.ViewportInsetBringIntoViewSpec
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.testing.withComposeNativeHost
import mobi.parchment.widget.adapterview.ParallaxOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class NativeTvFocusHardeningTest {
    @Test
    public fun pivotBringIntoViewSpecComputesAlignmentClampingInsetsAndValidation() {
        val defaultSpec = ParchmentPivotBringIntoViewSpec()
        assertEquals(0.3f, defaultSpec.pivotFraction, 0.0001f)
        assertEquals(0f, defaultSpec.itemFraction, 0.0001f)
        assertEquals(200f, defaultSpec.calculateScrollDistance(500f, 100f, 1000f), 0.01f)
        assertEquals(-250f, defaultSpec.calculateScrollDistance(50f, 100f, 1000f), 0.01f)
        val nearEndSpec = ParchmentPivotBringIntoViewSpec(pivotFraction = 0.95f)
        assertEquals(100f, nearEndSpec.calculateScrollDistance(900f, 200f, 1000f), 0.01f)
        assertEquals(100f, defaultSpec.calculateScrollDistance(400f, 1200f, 1000f), 0.01f)
        val tallCentered = ParchmentPivotBringIntoViewSpec(pivotFraction = 0.3f, itemFraction = 0.5f)
        assertEquals(400f, tallCentered.calculateScrollDistance(400f, 1200f, 1000f), 0.01f)

        var inset = 100f
        val centeredSpec = ParchmentPivotBringIntoViewSpec(0.5f, 0.5f) { inset }
        assertEquals(200f, centeredSpec.calculateScrollDistance(700f, 100f, 1000f), 0.01f)
        inset = 200f
        assertEquals(150f, centeredSpec.calculateScrollDistance(700f, 100f, 1000f), 0.01f)

        assertEquals(0f, defaultSpec.calculateScrollDistance(Float.NaN, 100f, 1000f), 0.001f)
        assertEquals(0f, defaultSpec.calculateScrollDistance(100f, Float.POSITIVE_INFINITY, 1000f), 0.001f)
        assertEquals(0f, defaultSpec.calculateScrollDistance(100f, 100f, 0f), 0.001f)

        val insetFn: () -> Float = { 0f }
        val a = ParchmentPivotBringIntoViewSpec(0.3f, 0.5f, insetFn)
        val b = ParchmentPivotBringIntoViewSpec(0.3f, 0.5f, insetFn)
        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
        assertNotEquals(a, ParchmentPivotBringIntoViewSpec(0.4f, 0.5f, insetFn))
        assertTrue(a.toString().contains("0.3"))

        assertInvalidPivot { ParchmentPivotBringIntoViewSpec(pivotFraction = -0.1f) }
        assertInvalidPivot { ParchmentPivotBringIntoViewSpec(pivotFraction = 1.1f) }
        assertInvalidPivot { ParchmentPivotBringIntoViewSpec(pivotFraction = Float.NaN) }
        assertInvalidPivot { ParchmentPivotBringIntoViewSpec(itemFraction = -0.01f) }
        assertInvalidPivot { ParchmentPivotBringIntoViewSpec(itemFraction = 1.01f) }
    }

    @Test
    public fun stickyInsetBringIntoViewSpecShiftsViewportBelowPinnedHeaders() {
        var inset = 0f
        val defaultSpec = object : BringIntoViewSpec {}
        val state = ParchmentState()
        val defaultWrapped = ViewportInsetBringIntoViewSpec(defaultSpec, state) { inset }
        assertEquals(0f, defaultWrapped.calculateScrollDistance(40f, 80f, 500f), 0.01f)
        inset = 120f
        assertEquals(-80f, defaultWrapped.calculateScrollDistance(40f, 80f, 500f), 0.01f)
        inset = Float.NaN
        assertEquals(0f, defaultWrapped.calculateScrollDistance(40f, 80f, 500f), 0.01f)

        inset = 100f
        val pivot = ParchmentPivotBringIntoViewSpec(0.3f, 0f)
        val pivotWrapped = ViewportInsetBringIntoViewSpec(pivot, state) { inset }
        assertEquals(80f, pivotWrapped.calculateScrollDistance(300f, 80f, 500f), 0.01f)
    }

    @Test
    public fun listPinningKeepsFocusedItemComposedOffscreenAndAlignsToPivot() {
        val state = ParchmentState()
        val firstReq = FocusRequester()
        var focusManager: FocusManager? = null
        val composed = HashSet<Int>()
        var focused = -1
        val tops = HashMap<Int, Float>()

        withComposeNativeHost(400, 500, content = {
            focusManager = LocalFocusManager.current
            TvPivotListHarness(state, firstReq, composed, tops) { focused = it }
        }) { host ->
            assertTrue(firstReq.requestFocus())
            host.stepFrames(2)
            assertEquals(0, focused)
            assertTrue(0 in composed)
            assertTrue(state.pinnedItems.isNotEmpty())

            state.scrollEngine.jumpTo(1_200L)
            host.stepFrames(3)
            assertTrue("Focused item 0 must stay composed off-screen", 0 in composed)
            assertTrue(state.layoutInfo.visibleItemsInfo.none { it.index == 0 })

            state.scrollEngine.jumpTo(0L)
            host.stepFrames(3)
            assertTrue(firstReq.requestFocus())
            host.stepFrames(2)
            repeat(8) {
                assertTrue(checkNotNull(focusManager).moveFocus(FocusDirection.Down))
                host.stepFrames(12)
            }
            assertEquals(8, focused)
            val top8 = checkNotNull(tops[8])
            assertTrue("Expected item 8 near 150px pivot, got $top8", abs(top8 - 150f) <= 12f)
        }
    }

    @Test
    public fun beyondBoundsFocusSkipsNonFocusableHeadersInListPagerAndParallax() {
        verifyListMultiStepBeyondBounds()
        verifyPagerPinningAndMultiStepBeyondBounds()
        verifyParallaxPinningAndMultiStepBeyondBounds()
    }

    @Test
    public fun stickyHeaderOcclusionFixKeepsDpadUpFocusedItemBelowPinnedHeaders() {
        val state = ParchmentState()
        val targetReq = FocusRequester()
        var fm: FocusManager? = null
        val itemTops = HashMap<Int, Float>()
        var focusedIdx = -1

        withComposeNativeHost(320, 400, content = {
            fm = LocalFocusManager.current
            TvStickyListHarness(state, targetReq, itemTops) { focusedIdx = it }
        }) { host ->
            state.scrollEngine.jumpTo(360L)
            host.stepFrames(3)
            assertTrue(targetReq.requestFocus())
            host.stepFrames(3)
            assertEquals(4, focusedIdx)

            repeat(3) {
                assertTrue(checkNotNull(fm).moveFocus(FocusDirection.Up))
                host.stepFrames(15)
                val top = checkNotNull(itemTops[focusedIdx])
                assertTrue("Focused item $focusedIdx top ($top) occluded behind 120px headers", top >= 118f)
            }
            assertEquals(1, focusedIdx)
        }
    }

    @Test
    public fun expandableSectionCollapseTransfersFocusToSectionHeaderOnlyWhenChildFocused() {
        val state = ParchmentState()
        val accordion = ParchmentAccordionState(initialExpandedKeys = ParchmentKeySet(10L, 20L))
        val childReq = FocusRequester()
        var focusedLabel = ""

        withComposeNativeHost(320, 480, content = {
            TvAccordionHarness(state, accordion, childReq) { focusedLabel = it }
        }) { host ->
            assertTrue(childReq.requestFocus())
            host.stepFrames(2)
            assertEquals("child-10-0", focusedLabel)

            accordion.collapse(20L)
            host.stepFrames(4)
            assertEquals("child-10-0", focusedLabel)

            accordion.collapse(10L)
            host.stepFrames(5)
            assertEquals("header-10", focusedLabel)
        }
    }
}

private fun assertInvalidPivot(block: () -> Unit) {
    try {
        block()
        fail("Expected IllegalArgumentException")
    } catch (_: IllegalArgumentException) {
        // Expected validation failure.
    }
}

@Composable
private fun TvPivotListHarness(
    state: ParchmentState,
    firstReq: FocusRequester,
    composed: MutableSet<Int>,
    tops: MutableMap<Int, Float>,
    onFocused: (Int) -> Unit,
) {
    val rowH = with(LocalDensity.current) { 100.toDp() }
    CompositionLocalProvider(LocalBringIntoViewSpec provides ParchmentPivotBringIntoViewSpec(0.3f, 0f)) {
        LazyParchmentList(state = state, modifier = Modifier.fillMaxSize()) {
            items(30, key = { it.toLong() + 1L }) { idx ->
                DisposableEffect(idx) {
                    composed.add(idx)
                    onDispose { composed.remove(idx) }
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(rowH)
                        .then(if (idx == 0) Modifier.focusRequester(firstReq) else Modifier)
                        .onGloballyPositioned { tops[idx] = it.positionInRoot().y }
                        .onFocusChanged { if (it.isFocused) onFocused(idx) }
                        .focusable(),
                )
            }
        }
    }
}

@Composable
private fun TvStickyListHarness(
    state: ParchmentState,
    targetReq: FocusRequester,
    itemTops: MutableMap<Int, Float>,
    onFocused: (Int) -> Unit,
) {
    val density = LocalDensity.current
    val headerH = with(density) { 60.toDp() }
    val rowH = with(density) { 80.toDp() }
    LazyParchmentList(state = state, modifier = Modifier.fillMaxSize()) {
        stickyHeader(key = 1_000L) { Box(Modifier.fillMaxWidth().height(headerH)) }
        nestedStickyHeader(key = 1_001L) { Box(Modifier.fillMaxWidth().height(headerH)) }
        items(12, key = { it.toLong() + 1L }) { idx ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(rowH)
                    .then(if (idx == 4) Modifier.focusRequester(targetReq) else Modifier)
                    .onGloballyPositioned { itemTops[idx] = it.positionInRoot().y }
                    .onFocusChanged { if (it.isFocused) onFocused(idx) }
                    .focusable(),
            )
        }
    }
}

@Composable
private fun TvAccordionHarness(
    state: ParchmentState,
    accordion: ParchmentAccordionState,
    childReq: FocusRequester,
    onFocused: (String) -> Unit,
) {
    val rowH = with(LocalDensity.current) { 64.toDp() }
    LazyParchmentList(state = state, modifier = Modifier.fillMaxSize()) {
        expandableSection(
            sectionKey = 10L,
            accordionState = accordion,
            header = { _, headerModifier ->
                Box(
                    headerModifier
                        .fillMaxWidth()
                        .height(rowH)
                        .onFocusChanged { if (it.isFocused) onFocused("header-10") }
                        .focusable(),
                )
            },
        ) {
            items(2, key = { 100L + it }) { idx ->
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(rowH)
                        .then(if (idx == 0) Modifier.focusRequester(childReq) else Modifier)
                        .onFocusChanged { if (it.isFocused) onFocused("child-10-$idx") }
                        .focusable(),
                )
            }
        }
        expandableSection(
            sectionKey = 20L,
            accordionState = accordion,
            header = { _, headerModifier ->
                Box(
                    headerModifier
                        .fillMaxWidth()
                        .height(rowH)
                        .onFocusChanged { if (it.isFocused) onFocused("header-20") }
                        .focusable(),
                )
            },
        ) {
            items(2, key = { 200L + it }) { idx ->
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(rowH)
                        .onFocusChanged { if (it.isFocused) onFocused("child-20-$idx") }
                        .focusable(),
                )
            }
        }
    }
}

private fun verifyListMultiStepBeyondBounds() {
    val state = ParchmentState()
    val req = FocusRequester()
    var fm: FocusManager? = null
    var focused = -1
    withComposeNativeHost(300, 200, content = {
        fm = LocalFocusManager.current
        val rowH = with(LocalDensity.current) { 100.toDp() }
        LazyParchmentList(state = state, modifier = Modifier.fillMaxSize()) {
            items(10, key = { it.toLong() + 1L }) { idx ->
                val canFocus = idx == 0 || idx >= 4
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(rowH)
                        .then(if (idx == 0) Modifier.focusRequester(req) else Modifier)
                        .onFocusChanged { if (it.isFocused) focused = idx }
                        .then(if (canFocus) Modifier.focusable() else Modifier),
                )
            }
        }
    }) { host ->
        assertTrue(req.requestFocus())
        host.stepFrames(2)
        assertTrue(checkNotNull(fm).moveFocus(FocusDirection.Down))
        host.stepFrames(15)
        assertEquals(4, focused)
        assertTrue(state.scrollOffsetPixels > 0L)
    }
}

private fun verifyPagerPinningAndMultiStepBeyondBounds() {
    val state = ParchmentState()
    val req = FocusRequester()
    var fm: FocusManager? = null
    var focused = -1
    val composed = HashSet<Int>()
    withComposeNativeHost(300, 200, content = {
        fm = LocalFocusManager.current
        LazyParchmentPager(state = state, modifier = Modifier.fillMaxSize()) {
            items(6, key = { it.toLong() + 1L }) { idx ->
                DisposableEffect(idx) {
                    composed.add(idx)
                    onDispose { composed.remove(idx) }
                }
                val canFocus = idx == 0 || idx >= 3
                Box(
                    Modifier
                        .fillMaxSize()
                        .then(if (idx == 0) Modifier.focusRequester(req) else Modifier)
                        .onFocusChanged { if (it.isFocused) focused = idx }
                        .then(if (canFocus) Modifier.focusable() else Modifier),
                )
            }
        }
    }) { host ->
        assertTrue(req.requestFocus())
        host.stepFrames(2)
        state.scrollEngine.jumpTo(900L)
        host.stepFrames(2)
        assertTrue("Pinned page 0 must remain composed off-screen", 0 in composed)
        state.scrollEngine.jumpTo(0L)
        host.stepFrames(2)
        assertTrue(req.requestFocus())
        host.stepFrames(2)
        assertTrue(checkNotNull(fm).moveFocus(FocusDirection.Right))
        host.stepFrames(20)
        assertEquals(3, focused)
    }
}

private fun verifyParallaxPinningAndMultiStepBeyondBounds() {
    val state = ParchmentState()
    val req = FocusRequester()
    var fm: FocusManager? = null
    var focused = -1L
    val composed = HashSet<Long>()
    withComposeNativeHost(300, 200, content = {
        fm = LocalFocusManager.current
        val sceneH = with(LocalDensity.current) { 100.toDp() }
        val scenes = ParchmentSceneList.of(*Array(6) { ParchmentSceneSpec(it.toLong() + 1L, sceneH) })
        ParchmentParallaxStage(
            foregroundScenes = scenes,
            backgroundScenes = scenes,
            state = state,
            options = ParallaxOptions.DEFAULT,
            modifier = Modifier.fillMaxSize(),
            backgroundContent = { Box(Modifier.fillMaxSize()) },
            foregroundContent = { sceneId ->
                DisposableEffect(sceneId) {
                    composed.add(sceneId)
                    onDispose { composed.remove(sceneId) }
                }
                val canFocus = sceneId == 1L || sceneId >= 4L
                Box(
                    Modifier
                        .fillMaxSize()
                        .then(if (sceneId == 1L) Modifier.focusRequester(req) else Modifier)
                        .onFocusChanged { if (it.isFocused) focused = sceneId }
                        .then(if (canFocus) Modifier.focusable() else Modifier),
                )
            },
        )
    }) { host ->
        assertTrue(req.requestFocus())
        host.stepFrames(2)
        state.scrollEngine.jumpTo(350L)
        host.stepFrames(2)
        assertTrue("Pinned foreground scene 1 must stay composed off-screen", 1L in composed)
        state.scrollEngine.jumpTo(0L)
        host.stepFrames(2)
        assertTrue(req.requestFocus())
        host.stepFrames(2)
        assertTrue(checkNotNull(fm).moveFocus(FocusDirection.Down))
        host.stepFrames(20)
        assertEquals(4L, focused)
    }
}
