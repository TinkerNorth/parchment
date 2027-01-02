// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.motion

import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import mobi.parchment.compose.lazy.LazyParchmentCarousel
import mobi.parchment.compose.lazy.LazyParchmentPager
import mobi.parchment.compose.lazy.ListItemProvider
import mobi.parchment.compose.lazy.ParchmentCarouselOptions
import mobi.parchment.compose.lazy.ParchmentCarouselPreset
import mobi.parchment.compose.lazy.ParchmentItemAnimationSpec
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.PatternItemProvider
import mobi.parchment.compose.lazy.internal.core.AnimationFrameContext
import mobi.parchment.compose.lazy.internal.core.ParchmentItemAnimator
import mobi.parchment.compose.lazy.internal.core.VisibleItemAnimationInput
import mobi.parchment.compose.lazy.internal.layout.GridLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.GridLayoutController
import mobi.parchment.compose.lazy.internal.layout.GridLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.ListLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.ListLayoutController
import mobi.parchment.compose.lazy.internal.layout.ListLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.SpatialGridConfig
import mobi.parchment.compose.lazy.internal.layout.SpatialGridController
import mobi.parchment.compose.lazy.internal.layout.SpatialGridFlags
import mobi.parchment.compose.lazy.internal.layout.StickyPinTracker
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.testing.FakeMeasurable
import mobi.parchment.compose.lazy.testing.FakeMeasureScope
import mobi.parchment.compose.lazy.testing.FakePlaceable
import mobi.parchment.compose.lazy.testing.FakeRemeasurement
import mobi.parchment.compose.lazy.testing.fakeLazyLayoutMeasureScope
import mobi.parchment.compose.lazy.testing.withComposeNativeHost
import mobi.parchment.widget.adapterview.ItemAspectRatios
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.CoroutineContext

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class ItemAnimatorAndEmptyLifecycleTest {
    @Test
    public fun itemAnimatorAppliesInitialOffsetAndAlphaSynchronouslyOnFrameOneWithoutFlash() {
        val frameClock = BroadcastFrameClock()
        val dispatcher = MainLooperTestDispatcher()
        val scope = CoroutineScope(SupervisorJob() + dispatcher + frameClock)
        try {
            val animator = ParchmentItemAnimator(scope, graphicsContext = null)
            val spec = ParchmentItemAnimationSpec(tween(160), tween(160), tween(160))

            animator.prepareFrame(
                entries = listOf(animEntry(10L, 0, spec), animEntry(20L, 100, spec)),
                frame = animFrame(setOf(10L, 20L)),
            )

            // Frame 2: prepend 99L at y=0, shift 10L -> y=100, 20L -> y=200.
            // Check IMMEDIATELY BEFORE draining the main looper (same frame placement!).
            val activeKeys = setOf(99L, 10L, 20L)
            animator.prepareFrame(
                entries = listOf(animEntry(99L, 0, spec), animEntry(10L, 100, spec), animEntry(20L, 200, spec)),
                frame = animFrame(activeKeys),
            )
            assertEquals(
                "New item must start at alpha=0f on frame 1 (no flash)",
                0f,
                animator.placementFor(99L, IntOffset(0, 0)).alpha,
                1e-5f,
            )
            assertEquals(
                "Moved item must start at old offset y=0 on frame 1 (no teleport)",
                IntOffset(0, 0),
                animator.placementFor(10L, IntOffset(0, 100)).offset,
            )

            // Advance 1 animation frame so placementJob holds Animatable mutex, then reorder again immediately!
            shadowOf(Looper.getMainLooper()).idle()
            frameClock.sendFrame(16_000_000L)
            shadowOf(Looper.getMainLooper()).idle()

            animator.prepareFrame(
                entries = listOf(animEntry(99L, 0, spec), animEntry(20L, 100, spec), animEntry(10L, 200, spec)),
                frame = animFrame(activeKeys),
            )
            val reorderedOffset = animator.placementFor(10L, IntOffset(0, 200)).offset
            assertTrue(
                "Mid-flight second reorder must not teleport to y=200 on frame 1, got $reorderedOffset",
                reorderedOffset.y < 150,
            )
            animator.releaseAll()
        } finally {
            scope.cancel()
        }
    }

    @Test
    public fun lazyParchmentPagerObservesFrameRevisionAndInvalidatesOnDisappearingFadeOut() {
        verifyDrawDisappearingSubscribesToFrameRevision()
        val pagerState = ParchmentState()
        val pageKeys = mutableStateListOf(1L, 2L)
        val bitmap = createBitmap(360, 300)
        val drawCanvas = Canvas(bitmap)

        withComposeNativeHost(
            width = 360,
            height = 300,
            content = {
                LazyParchmentPager(
                    modifier = Modifier.fillMaxSize(),
                    state = pagerState,
                    overscrollEffect = null,
                ) {
                    items(pageKeys.size, key = { pageKeys[it] }) { _ ->
                        Box(
                            Modifier
                                .fillMaxSize()
                                .animateItem(fadeInSpec = null, placementSpec = null, fadeOutSpec = tween(160)),
                        )
                    }
                }
            },
        ) { host ->
            val drawReads = LinkedHashSet<Any>()
            Snapshot.observe(readObserver = { drawReads += it }) {
                host.view.draw(drawCanvas)
            }
            assertTrue("LazyParchmentPager draw must subscribe to snapshot state", drawReads.isNotEmpty())

            val drawInvalidations = AtomicInteger(0)
            val handle =
                Snapshot.registerApplyObserver { changed, _ ->
                    if (changed.any { it in drawReads }) {
                        val next = drawInvalidations.incrementAndGet()
                        check(next > 0)
                    }
                }
            try {
                pageKeys.removeAt(0)
                host.stepFrames(1)
                drawReads.clear()
                Snapshot.observe(readObserver = { drawReads += it }) {
                    host.view.draw(drawCanvas)
                }
                drawInvalidations.set(0)
                repeat(6) {
                    host.stepFrames(1)
                    host.view.draw(drawCanvas)
                }
                val observed = drawInvalidations.get()
                assertTrue("Expected >= 3 draw invalidations during fade-out, got $observed", observed >= 3)
            } finally {
                handle.dispose()
                bitmap.recycle()
            }
        }
    }

    @Test
    public fun transitionToEmptyCleansUpAnimatorPrefetcherAndStickyTrackerAcrossListGridMasonry() {
        verifyListEmptyCleanup()
        verifyGridEmptyCleanup()
        verifyMasonryEmptyCleanup()
    }

    @Test
    public fun circularCarouselAndPagerResetCircularInitializedOnEmptyAndSingleItemAndWrapBackward() {
        verifyCircularCarouselEmptyAndSingleRepopulate()
        verifyCircularPagerEmptyAndSingleRepopulate()
    }

    private fun animEntry(
        key: Long,
        y: Int,
        spec: ParchmentItemAnimationSpec,
    ): VisibleItemAnimationInput = VisibleItemAnimationInput(key, IntOffset(0, y), IntSize(200, 100), spec)

    private fun animFrame(keys: Set<Long>): AnimationFrameContext =
        AnimationFrameContext(0L, IntOffset.Zero, animationsDisabled = false) { it in keys }

    private fun verifyDrawDisappearingSubscribesToFrameRevision() {
        val unitScope = CoroutineScope(SupervisorJob() + MainLooperTestDispatcher())
        try {
            val unitAnimator = ParchmentItemAnimator(unitScope, graphicsContext = null)
            val reads = LinkedHashSet<Any>()
            val recorder = MinimalContentDrawScope()
            Snapshot.observe(readObserver = { assertTrue(reads.add(it)) }) {
                recorder.runDraw { unitAnimator.drawDisappearing(this) }
            }
            assertTrue("drawDisappearing must read frameRevision snapshot state", reads.isNotEmpty())
        } finally {
            unitScope.cancel()
        }
    }

    private fun verifyListEmptyCleanup() {
        val state = ParchmentState()
        val tracker = StickyPinTracker()
        val animSpec = ParchmentItemAnimationSpec(tween(120), tween(120), tween(120))
        val populated =
            ListItemProvider.collect(tracker) {
                stickyHeader(key = 1L) {}
                items(20, key = { (it + 2).toLong() }) {}
            }
        val empty = ListItemProvider.collect(tracker) {}
        val providerState = mutableStateOf(populated)
        val scope = CoroutineScope(SupervisorJob() + MainLooperTestDispatcher())
        val controller = ListLayoutController(state, providerState, tracker, scope, graphicsContext = null)
        try {
            state.scrollEngine.onRemeasurementAvailable(FakeRemeasurement())
            state.attach(controller, controller)
            controller.sync(
                ListLayoutConfig(
                    orientation = Orientation.Vertical,
                    spacingPx = 0,
                    extentProvider = null,
                    followTailPx = 0,
                    contentPadding = PaddingValues(0.dp),
                    flags = ListLayoutFlags(reverseLayout = false, circular = false),
                ),
                clip = false,
                inspection = false,
                disableAnimations = false,
            )
            val measureScope = lifecycleMeasureScope(100, animSpec)

            with(controller) { measureScope.measure(Constraints.fixed(300, 300)) }.placeChildren()
            assertTrue(state.scrollEngine.consume(150f) > 0f)
            with(controller) { measureScope.measure(Constraints.fixed(300, 300)) }.placeChildren()
            assertEquals("Sticky header must be pinned before clearing", 0, tracker.pinnedParentIndex)
            assertTrue(
                "Prefetcher must hold active handles before clearing",
                controller.prefetcher.activeHandleCount > 0,
            )

            providerState.value = empty
            with(controller) { measureScope.measure(Constraints.fixed(300, 300)) }.placeChildren()
            assertEquals("Sticky parent header must clear on empty", -1, tracker.pinnedParentIndex)
            assertEquals("Sticky child header must clear on empty", -1, tracker.pinnedChildIndex)
            assertEquals("Prefetcher must cancel all handles on empty", 0, controller.prefetcher.activeHandleCount)
            assertNotNull("Animator prepareFrame must run on empty", controller.animator.lastRemovedStartOffset)
        } finally {
            controller.dispose()
            state.detach(controller)
            scope.cancel()
        }
    }

    private fun verifyGridEmptyCleanup() {
        val state = ParchmentState()
        val animSpec = ParchmentItemAnimationSpec(tween(120), tween(120), tween(120))
        val providerState = mutableStateOf(PatternItemProvider.collect { items(20, key = { it.toLong() + 1L }) {} })
        val scope = CoroutineScope(SupervisorJob() + MainLooperTestDispatcher())
        val controller = GridLayoutController(state, providerState, scope, graphicsContext = null)
        try {
            state.scrollEngine.onRemeasurementAvailable(FakeRemeasurement())
            state.attach(controller, controller)
            controller.sync(GridLayoutConfig(2, 0, 0, 0, null, PaddingValues(0.dp)), GridLayoutFlags())
            val measureScope = lifecycleMeasureScope(100, animSpec)

            with(controller) { measureScope.measure(Constraints.fixed(300, 300)) }.placeChildren()
            assertTrue(state.scrollEngine.consume(120f) > 0f)
            with(controller) { measureScope.measure(Constraints.fixed(300, 300)) }.placeChildren()
            assertTrue(
                "Grid prefetcher must hold active handles before clearing",
                controller.prefetcher.activeHandleCount > 0,
            )

            providerState.value = PatternItemProvider.collect {}
            with(controller) { measureScope.measure(Constraints.fixed(300, 300)) }.placeChildren()
            assertEquals("Grid prefetcher must cancel all handles on empty", 0, controller.prefetcher.activeHandleCount)
            assertNotNull("Grid animator prepareFrame must run on empty", controller.animator.lastRemovedStartOffset)
        } finally {
            controller.dispose()
            state.detach(controller)
            scope.cancel()
        }
    }

    private fun verifyMasonryEmptyCleanup() {
        val state = ParchmentState()
        val animSpec = ParchmentItemAnimationSpec(tween(120), tween(120), tween(120))
        val providerState = mutableStateOf(PatternItemProvider.collect { items(20, key = { it.toLong() + 1L }) {} })
        val scope = CoroutineScope(SupervisorJob() + MainLooperTestDispatcher())
        val controller = SpatialGridController(state, providerState, scope, graphicsContext = null)
        try {
            state.scrollEngine.onRemeasurementAvailable(FakeRemeasurement())
            state.attach(controller, controller)
            val config = SpatialGridConfig(true, ItemAspectRatios { 1f }, 2, 0, 0, 0)
            controller.sync(config, SpatialGridFlags(PaddingValues(0.dp), false, false, false, false))
            val measureScope = lifecycleMeasureScope(100, animSpec)

            with(controller) { measureScope.measure(Constraints.fixed(300, 300)) }.placeChildren()
            assertTrue(state.scrollEngine.consume(120f) > 0f)
            with(controller) { measureScope.measure(Constraints.fixed(300, 300)) }.placeChildren()
            assertTrue(
                "Masonry prefetcher must hold active handles before clearing",
                controller.prefetcher.activeHandleCount > 0,
            )

            providerState.value = PatternItemProvider.collect {}
            with(controller) { measureScope.measure(Constraints.fixed(300, 300)) }.placeChildren()
            assertEquals(
                "Masonry prefetcher must cancel all handles on empty",
                0,
                controller.prefetcher.activeHandleCount,
            )
            assertNotNull("Masonry animator prepareFrame must run on empty", controller.animator.lastRemovedStartOffset)
        } finally {
            controller.dispose()
            state.detach(controller)
            scope.cancel()
        }
    }

    private fun verifyCircularCarouselEmptyAndSingleRepopulate() {
        val state = ParchmentState()
        var count by mutableIntStateOf(5)
        var keyBase by mutableIntStateOf(1)

        withComposeNativeHost(
            width = 400,
            height = 240,
            content = {
                LazyParchmentCarousel(
                    modifier = Modifier.fillMaxSize(),
                    preset = ParchmentCarouselPreset.HERO,
                    state = state,
                    overscrollEffect = null,
                    options = ParchmentCarouselOptions(circular = true),
                ) {
                    items(count, key = { (keyBase + it).toLong() }) {
                        Box(Modifier.fillMaxSize())
                    }
                }
            },
        ) { host ->
            assertTrue(state.canScrollBackward)
            assertTrue(state.scrollOffsetPixels > 0L)

            // Transition 5 -> 0 -> 5
            count = 0
            host.stepFrames(2)
            assertEquals(0L, state.scrollOffsetPixels)
            assertFalse(state.canScrollBackward)

            count = 5
            host.stepFrames(2)
            assertTrue("Circular carousel must re-center after empty->repopulate", state.canScrollBackward)
            assertTrue(state.scrollOffsetPixels > 0L)
            val backDelta = state.dispatchRawDelta(-120f)
            assertEquals(-120f, backDelta, 0.5f)
            host.stepFrames(2)
            val wrappedIndices = state.layoutInfo.visibleItemsInfo.map { it.index }
            assertTrue(
                "Backward scroll after empty->repopulate must wrap to index 4, got $wrappedIndices",
                4 in wrappedIndices,
            )

            // Transition 5 -> 1 -> 5 with distinct keys
            count = 1
            keyBase = 100
            host.stepFrames(2)
            assertEquals(0L, state.scrollOffsetPixels)

            count = 5
            keyBase = 200
            host.stepFrames(2)
            assertTrue("Circular carousel must re-center after 1->5 repopulate", state.canScrollBackward)
            assertEquals(-120f, state.dispatchRawDelta(-120f), 0.5f)
            host.stepFrames(2)
            assertTrue(4 in state.layoutInfo.visibleItemsInfo.map { it.index })
        }
    }

    private fun verifyCircularPagerEmptyAndSingleRepopulate() {
        val state = ParchmentState()
        var count by mutableIntStateOf(5)
        var keyBase by mutableIntStateOf(1)

        withComposeNativeHost(
            width = 360,
            height = 300,
            content = {
                LazyParchmentPager(
                    modifier = Modifier.fillMaxSize(),
                    state = state,
                    circular = true,
                    overscrollEffect = null,
                ) {
                    items(count, key = { (keyBase + it).toLong() }) {
                        Box(Modifier.fillMaxSize())
                    }
                }
            },
        ) { host ->
            assertTrue(state.canScrollBackward)
            assertTrue(state.scrollOffsetPixels > 0L)

            // Transition 5 -> 0 -> 5
            count = 0
            host.stepFrames(2)
            assertEquals(0L, state.scrollOffsetPixels)
            assertFalse(state.canScrollBackward)

            count = 5
            host.stepFrames(2)
            assertTrue("Circular pager must re-center after empty->repopulate", state.canScrollBackward)
            assertTrue(state.scrollOffsetPixels > 0L)
            assertEquals(-150f, state.dispatchRawDelta(-150f), 0.5f)
            host.stepFrames(2)
            val wrappedPages = state.layoutInfo.visibleItemsInfo.map { it.index }
            assertTrue(
                "Backward scroll after empty->repopulate must wrap to page 4, got $wrappedPages",
                4 in wrappedPages,
            )

            // Transition 5 -> 1 -> 5 with distinct keys
            count = 1
            keyBase = 100
            host.stepFrames(2)
            assertEquals(0L, state.scrollOffsetPixels)

            count = 5
            keyBase = 200
            host.stepFrames(2)
            assertTrue("Circular pager must re-center after 1->5 repopulate", state.canScrollBackward)
            assertEquals(-150f, state.dispatchRawDelta(-150f), 0.5f)
            host.stepFrames(2)
            assertTrue(4 in state.layoutInfo.visibleItemsInfo.map { it.index })
        }
    }
}

private class MainLooperTestDispatcher : CoroutineDispatcher() {
    private val handler = Handler(Looper.getMainLooper())

    override fun dispatch(
        context: CoroutineContext,
        block: Runnable,
    ) {
        handler.post(block)
    }
}

private fun lifecycleMeasureScope(
    itemHeightPx: Int,
    parentData: Any?,
) = fakeLazyLayoutMeasureScope(FakeMeasureScope(parentWidth = 300)) {
    listOf(
        FakeMeasurable(width = 100, height = itemHeightPx, parentData = parentData) { constraints ->
            val width = if (constraints.hasBoundedWidth) constraints.maxWidth else 100
            val height = if (constraints.hasFixedHeight) constraints.maxHeight else itemHeightPx
            FakePlaceable(width, height, parentData)
        },
    )
}

private class MinimalContentDrawScope(
    private val delegate: CanvasDrawScope = CanvasDrawScope(),
    private val canvas: androidx.compose.ui.graphics.Canvas =
        androidx.compose.ui.graphics
            .Canvas(Canvas()),
) : ContentDrawScope,
    DrawScope by delegate {
    override fun drawContent() = Unit

    fun runDraw(block: ContentDrawScope.() -> Unit) {
        delegate.draw(Density(1f), LayoutDirection.Ltr, canvas, Size(100f, 100f)) {
            this@MinimalContentDrawScope.block()
        }
    }
}
