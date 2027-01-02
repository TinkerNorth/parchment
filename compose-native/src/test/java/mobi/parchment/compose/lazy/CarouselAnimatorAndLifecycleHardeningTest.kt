// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.app.Activity
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import mobi.parchment.compose.lazy.internal.core.AnimationFrameContext
import mobi.parchment.compose.lazy.internal.core.LayoutPlacementCore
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
import mobi.parchment.compose.lazy.internal.layout.resolveTapToFocusIndex
import mobi.parchment.widget.adapterview.ItemAspectRatios
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.CoroutineContext

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class CarouselAnimatorAndLifecycleHardeningTest {
    @Test
    public fun uncontainedCarouselPreservesFullCardWidthOneToOneMotionAndAccuratePose() {
        val state = ParchmentState()
        val cardRootX = HashMap<Int, Float>()
        val latestInfos = HashMap<Int, ParchmentCarouselItemInfo>()

        withMountedLifecycleHost(width = 400, height = 240, content = {
            val density = LocalDensity.current
            val preferredWidth = with(density) { 180.toDp() }
            val spacing = with(density) { 8.toDp() }
            LazyParchmentCarousel(
                modifier = Modifier.fillMaxSize(),
                preset = ParchmentCarouselPreset.UNCONTAINED,
                preferredCardWidth = preferredWidth,
                state = state,
                spacing = spacing,
                overscrollEffect = null,
                options = ParchmentCarouselOptions(tapToFocus = true, itemMaskParallaxFactor = 0.5f),
            ) {
                items(6, key = { it.toLong() + 1L }) { index ->
                    val itemInfoState = LocalParchmentCarouselItemInfo.current
                    Box(
                        Modifier
                            .fillMaxSize()
                            .onGloballyPositioned { coords ->
                                cardRootX[index] = coords.positionInRoot().x
                                latestInfos[index] = itemInfoState.value
                            },
                    )
                }
            }
        }) { host ->
            val beforeCard0X = requireNotNull(cardRootX[0])
            assertEquals(0f, beforeCard0X, 0.5f)
            val initialVisible = state.layoutInfo.visibleItemsInfo
            assertEquals(3, initialVisible.size)
            assertEquals("Partially peeking card 2 must stay full width 180", 180, initialVisible[2].size.width)
            assertEquals(376, initialVisible[2].offset.x)

            val consumed = state.dispatchRawDelta(50f)
            assertEquals(50f, consumed, 0.5f)
            host.stepFrames(2)

            val visible = state.layoutInfo.visibleItemsInfo
            assertTrue(visible.all { it.size.width == 180 })
            assertEquals(-50, visible[0].offset.x)
            assertEquals(138, visible[1].offset.x)
            assertEquals(326, visible[2].offset.x)
            assertEquals(
                "Inner card artwork must move 1:1 with scroll (no half-speed drift)",
                -50f,
                requireNotNull(cardRootX[0]),
                0.5f,
            )

            val pose0 = requireNotNull(ParchmentMotionPose.compute(state.layoutInfo, itemIndex = 0))
            assertEquals(-160f, pose0.centerDistancePx, 0.5f)
            assertEquals(130f / 180f, pose0.visibleFraction, 1e-3f)
            assertEquals(130, requireNotNull(latestInfos[0]).exposedExtentPx)
            assertEquals(180, requireNotNull(latestInfos[0]).fullExtentPx)
            assertEquals(2, resolveTapToFocusIndex(state.layoutInfo, Offset(360f, 120f), fullExtentPx = 180))
            assertEquals(-1, resolveTapToFocusIndex(state.layoutInfo, Offset(200f, 120f), fullExtentPx = 180))
        }
    }

    @Test
    public fun fullScreenCarouselPreservesFullCardWidthOneToOneMotionAndAccuratePose() {
        val state = ParchmentState()
        val cardRootX = HashMap<Int, Float>()

        withMountedLifecycleHost(width = 400, height = 240, content = {
            LazyParchmentCarousel(
                modifier = Modifier.fillMaxSize(),
                preset = ParchmentCarouselPreset.FULL_SCREEN,
                state = state,
                overscrollEffect = null,
                options = ParchmentCarouselOptions(itemMaskParallaxFactor = 0.5f),
            ) {
                items(4, key = { it.toLong() + 1L }) { index ->
                    Box(
                        Modifier
                            .fillMaxSize()
                            .onGloballyPositioned { coords -> cardRootX[index] = coords.positionInRoot().x },
                    )
                }
            }
        }) { host ->
            val consumed = state.dispatchRawDelta(150f)
            assertEquals(150f, consumed, 0.5f)
            host.stepFrames(2)

            val visible = state.layoutInfo.visibleItemsInfo
            assertEquals(2, visible.size)
            assertEquals(-150, visible[0].offset.x)
            assertEquals(400, visible[0].size.width)
            assertEquals(250, visible[1].offset.x)
            assertEquals(400, visible[1].size.width)
            assertEquals(-150f, requireNotNull(cardRootX[0]), 0.5f)
            assertEquals(250f, requireNotNull(cardRootX[1]), 0.5f)

            val pose0 = requireNotNull(ParchmentMotionPose.compute(state.layoutInfo, itemIndex = 0))
            val pose1 = requireNotNull(ParchmentMotionPose.compute(state.layoutInfo, itemIndex = 1))
            assertEquals(-150f, pose0.centerDistancePx, 0.5f)
            assertEquals(250f, pose1.centerDistancePx, 0.5f)
        }
    }

    @Test
    public fun combinedAnimateItemAndSpatialMotionInGridAndPatternPreservesSpecAndZIndex() {
        val animSpec = ParchmentItemAnimationSpec(tween(150), tween(150), tween(150))
        val zProvider = ParchmentZIndexProvider { 6.5f }
        val compositeOrderA = ParchmentCompositeParentData(animSpec, zProvider)
        val compositeOrderB = ParchmentZIndexParentData(zProvider, animSpec)

        val singleA =
            LayoutPlacementCore.measureItemSafely(
                stubMeasureScope(listOf(ParentDataTestMeasurable(compositeOrderA))),
                0,
                Constraints.fixed(100, 100),
            )
        assertSame(animSpec, singleA.animationSpec)
        assertEquals(6.5f, LayoutPlacementCore.resolvePlacedZIndex(requireNotNull(singleA.primary)), 1e-4f)

        val singleB =
            LayoutPlacementCore.measureItemSafely(
                stubMeasureScope(listOf(ParentDataTestMeasurable(compositeOrderB))),
                0,
                Constraints.fixed(100, 100),
            )
        assertSame(animSpec, singleB.animationSpec)
        assertEquals(6.5f, LayoutPlacementCore.resolvePlacedZIndex(requireNotNull(singleB.primary)), 1e-4f)

        val multi =
            LayoutPlacementCore.measureItemSafely(
                stubMeasureScope(listOf(ParentDataTestMeasurable(null), ParentDataTestMeasurable(compositeOrderB))),
                0,
                Constraints.fixed(100, 100),
            )
        assertSame(animSpec, multi.animationSpec)

        // Mounted LazyParchmentGrid and LazyParchmentPattern with animateItem().parchmentSpatialMotion(...)
        verifyMountedGridCombinedAnimateAndSpatialMotion()
        verifyMountedPatternCombinedAnimateAndSpatialMotion()
    }

    private fun stubMeasureScope(measurables: List<Measurable>): LazyLayoutMeasureScope =
        Proxy.newProxyInstance(
            LazyLayoutMeasureScope::class.java.classLoader,
            arrayOf(LazyLayoutMeasureScope::class.java),
        ) { _, method, _ ->
            if (method.name == "compose") measurables else error("Unexpected call: ${method.name}")
        } as LazyLayoutMeasureScope

    @Test
    public fun itemAnimatorAppliesInitialOffsetAndAlphaSynchronouslyOnFrameOneWithoutFlash() {
        val frameClock = BroadcastFrameClock()
        val dispatcher = LifecycleMainLooperDispatcher()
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

    private fun animEntry(
        key: Long,
        y: Int,
        spec: ParchmentItemAnimationSpec,
    ): VisibleItemAnimationInput = VisibleItemAnimationInput(key, IntOffset(0, y), IntSize(200, 100), spec)

    private fun animFrame(keys: Set<Long>): AnimationFrameContext =
        AnimationFrameContext(0L, IntOffset.Zero, animationsDisabled = false) { it in keys }

    @Test
    public fun lazyParchmentPagerObservesFrameRevisionAndInvalidatesOnDisappearingFadeOut() {
        verifyDrawDisappearingSubscribesToFrameRevision()
        val pagerState = ParchmentState()
        val pageKeys = mutableStateListOf(1L, 2L)
        val bitmap = createBitmap(360, 300)
        val drawCanvas = Canvas(bitmap)

        withMountedLifecycleHost(width = 360, height = 300, content = {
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
        }) { host ->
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
                val observedInvalidations = drawInvalidations.get()
                assertTrue(
                    "Pager disappearing fade-out must invalidate draw across frames, got $observedInvalidations",
                    observedInvalidations >= 3,
                )
            } finally {
                handle.dispose()
                bitmap.recycle()
            }
        }
    }

    private fun verifyDrawDisappearingSubscribesToFrameRevision() {
        val unitScope = CoroutineScope(SupervisorJob() + LifecycleMainLooperDispatcher())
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

    private fun verifyMountedGridCombinedAnimateAndSpatialMotion() {
        val gridState = ParchmentState()
        val items = mutableStateListOf(1L, 2L, 3L, 4L)
        val yByKey = HashMap<Long, Float>()
        val zPolicy = ParchmentSpatialMotionPolicy { pose -> zIndex = 10f - pose.itemIndex.toFloat() }

        withMountedLifecycleHost(width = 360, height = 400, content = {
            val density = LocalDensity.current
            val rowHeight = with(density) { 100.toDp() }
            LazyParchmentGrid(
                columns = ParchmentGridCells.Fixed(2),
                modifier = Modifier.fillMaxSize(),
                state = gridState,
                overscrollEffect = null,
            ) {
                items(items.size, key = { items[it] }) { index ->
                    val key = items[index]
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(rowHeight)
                            .animateItem(fadeInSpec = tween(200), placementSpec = tween(200), fadeOutSpec = null)
                            .parchmentSpatialMotion(gridState, index, zPolicy)
                            .onGloballyPositioned { coords -> yByKey[key] = coords.positionInRoot().y },
                    )
                }
            }
        }) { host ->
            assertEquals(0f, requireNotNull(yByKey[1L]), 0.5f)
            // Prepend 2 new keys -> key 1L moves from row 0 (y=0) to row 1 (y=100).
            items.add(0, 98L)
            items.add(0, 99L)
            host.stepFrames(1)
            val frame1Y = requireNotNull(yByKey[1L])
            assertTrue(
                "Grid item with animateItem().parchmentSpatialMotion() must animate from y=0, got $frame1Y",
                frame1Y < 50f,
            )
        }
    }

    private fun verifyMountedPatternCombinedAnimateAndSpatialMotion() {
        val patternState = ParchmentState()
        val items = mutableStateListOf(1L, 2L, 3L, 4L)
        val yByKey = HashMap<Long, Float>()
        val pattern =
            ParchmentPattern.vertical(
                listOf(
                    GridPatternItemDefinition(0, 0, 1, 1),
                    GridPatternItemDefinition(0, 1, 1, 1),
                ),
            )
        val zPolicy = ParchmentSpatialMotionPolicy { pose -> zIndex = 8f - pose.itemIndex.toFloat() }

        withMountedLifecycleHost(width = 360, height = 400, content = {
            LazyParchmentPattern(
                pattern = pattern,
                modifier = Modifier.fillMaxSize(),
                state = patternState,
                overscrollEffect = null,
            ) {
                items(items.size, key = { items[it] }) { index ->
                    val key = items[index]
                    Box(
                        Modifier
                            .fillMaxSize()
                            .animateItem(fadeInSpec = tween(200), placementSpec = tween(200), fadeOutSpec = null)
                            .parchmentSpatialMotion(patternState, index, zPolicy)
                            .onGloballyPositioned { coords -> yByKey[key] = coords.positionInRoot().y },
                    )
                }
            }
        }) { host ->
            assertEquals(0f, requireNotNull(yByKey[1L]), 0.5f)
            items.add(0, 98L)
            items.add(0, 99L)
            host.stepFrames(1)
            val frame1Y = requireNotNull(yByKey[1L])
            assertTrue(
                "Pattern item with animateItem().parchmentSpatialMotion() must animate from y=0, got $frame1Y",
                frame1Y < 90f,
            )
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
        val scope = CoroutineScope(SupervisorJob() + LifecycleMainLooperDispatcher())
        val controller = ListLayoutController(state, providerState, tracker, scope, graphicsContext = null)
        try {
            state.scrollEngine.onRemeasurementAvailable(LifecycleNoopRemeasurement)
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
            val measureScope = createLifecycleMeasureScope(100, animSpec)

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
        val scope = CoroutineScope(SupervisorJob() + LifecycleMainLooperDispatcher())
        val controller = GridLayoutController(state, providerState, scope, graphicsContext = null)
        try {
            state.scrollEngine.onRemeasurementAvailable(LifecycleNoopRemeasurement)
            state.attach(controller, controller)
            controller.sync(GridLayoutConfig(2, 0, 0, 0, null, PaddingValues(0.dp)), GridLayoutFlags())
            val measureScope = createLifecycleMeasureScope(100, animSpec)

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
        val scope = CoroutineScope(SupervisorJob() + LifecycleMainLooperDispatcher())
        val controller = SpatialGridController(state, providerState, scope, graphicsContext = null)
        try {
            state.scrollEngine.onRemeasurementAvailable(LifecycleNoopRemeasurement)
            state.attach(controller, controller)
            val config = SpatialGridConfig(true, ItemAspectRatios { 1f }, 2, 0, 0, 0)
            controller.sync(config, SpatialGridFlags(PaddingValues(0.dp), false, false, false, false))
            val measureScope = createLifecycleMeasureScope(100, animSpec)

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

        withMountedLifecycleHost(width = 400, height = 240, content = {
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
        }) { host ->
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

        withMountedLifecycleHost(width = 360, height = 300, content = {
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
        }) { host ->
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

private class MountedLifecycleHost(
    val view: ComposeView,
    private val width: Int,
    private val height: Int,
    private val frameClock: BroadcastFrameClock,
) {
    private var frameTimeNanos: Long = 0L

    fun stepFrames(frameCount: Int) {
        repeat(frameCount) {
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idle()
            frameTimeNanos += 16_000_000L
            frameClock.sendFrame(frameTimeNanos)
            shadowOf(Looper.getMainLooper()).idle()
            layoutLifecycleHostView(view, width, height)
        }
    }
}

private class LifecycleMainLooperDispatcher : CoroutineDispatcher() {
    private val handler = Handler(Looper.getMainLooper())

    override fun dispatch(
        context: CoroutineContext,
        block: Runnable,
    ) {
        handler.post(block)
    }
}

private fun withMountedLifecycleHost(
    width: Int,
    height: Int,
    content: @Composable () -> Unit,
    block: (MountedLifecycleHost) -> Unit,
) {
    val activityController = Robolectric.buildActivity(Activity::class.java).setup()
    val composeView = ComposeView(activityController.get())
    val owner = LifecycleTestOwner()
    val frameClock = BroadcastFrameClock()
    val durationScale =
        object : MotionDurationScale {
            override val scaleFactor: Float = 1f
        }
    val hostContext = LifecycleMainLooperDispatcher() + frameClock + durationScale
    val recomposer = Recomposer(hostContext)
    val recomposeScope = CoroutineScope(SupervisorJob() + hostContext)
    val recomposeJob = recomposeScope.launch { recomposer.runRecomposeAndApplyChanges() }
    try {
        val decor = activityController.get().window.decorView
        decor.setViewTreeLifecycleOwner(owner)
        decor.setViewTreeSavedStateRegistryOwner(owner)
        composeView.setParentCompositionContext(recomposer)
        activityController.get().setContentView(composeView, ViewGroup.LayoutParams(width, height))
        composeView.setContent(content)
        val host = MountedLifecycleHost(composeView, width, height, frameClock)
        layoutLifecycleHostView(composeView, width, height)
        host.stepFrames(frameCount = 2)
        block(host)
    } finally {
        composeView.disposeComposition()
        recomposer.cancel()
        recomposeJob.cancel()
        recomposeScope.cancel()
        owner.destroy()
        activityController.close()
        shadowOf(Looper.getMainLooper()).idle()
    }
}

private fun layoutLifecycleHostView(
    view: View,
    width: Int,
    height: Int,
) {
    view.forceLayout()
    val wSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY)
    val hSpec = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
    view.measure(wSpec, hSpec)
    view.layout(0, 0, width, height)
    view.draw(Canvas())
    shadowOf(Looper.getMainLooper()).idle()
}

private class LifecycleTestOwner :
    LifecycleOwner,
    SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle
        get() = registry

    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateController.savedStateRegistry

    init {
        savedStateController.performAttach()
        savedStateController.performRestore(null)
        registry.currentState = Lifecycle.State.RESUMED
    }

    fun destroy() {
        registry.currentState = Lifecycle.State.DESTROYED
    }
}

private class ParentDataTestMeasurable(
    override val parentData: Any?,
    private val fixedHeight: Int = 100,
) : Measurable {
    override fun measure(constraints: Constraints): Placeable {
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else 100
        val height = if (constraints.hasFixedHeight) constraints.maxHeight else fixedHeight
        return ParentDataTestPlaceable(width, height, parentData)
    }

    override fun minIntrinsicWidth(height: Int): Int = 100

    override fun maxIntrinsicWidth(height: Int): Int = 100

    override fun minIntrinsicHeight(width: Int): Int = fixedHeight

    override fun maxIntrinsicHeight(width: Int): Int = fixedHeight
}

private class ParentDataTestPlaceable(
    width: Int,
    height: Int,
    override val parentData: Any?,
) : Placeable() {
    init {
        measurementConstraints = Constraints.fixed(width, height)
        measuredSize = IntSize(width, height)
    }

    override fun get(alignmentLine: AlignmentLine): Int = AlignmentLine.Unspecified

    override fun placeAt(
        position: IntOffset,
        zIndex: Float,
        layerBlock: (androidx.compose.ui.graphics.GraphicsLayerScope.() -> Unit)?,
    ) = Unit
}

private object LifecycleNoopRemeasurement : Remeasurement {
    override fun forceRemeasure() = Unit
}

private fun createLifecycleMeasureScope(
    itemHeightPx: Int,
    parentData: Any?,
): androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope {
    val delegate = LifecycleProxyMeasureScope()
    return java.lang.reflect.Proxy.newProxyInstance(
        androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope::class.java.classLoader,
        arrayOf(androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope::class.java),
    ) { _, method, args ->
        val safeArgs = args ?: emptyArray()
        if (method.name == "compose" && safeArgs.size == 1 && safeArgs[0] is Int) {
            listOf(ParentDataTestMeasurable(parentData, itemHeightPx))
        } else {
            val target = delegate.javaClass.getMethod(method.name, *method.parameterTypes)
            target.invoke(delegate, *safeArgs)
        }
    } as androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
}

private class LifecycleProxyPlacementScope : Placeable.PlacementScope() {
    override val parentWidth: Int = 300
    override val parentLayoutDirection: LayoutDirection = LayoutDirection.Ltr
}

private class LifecycleProxyMeasureScope : androidx.compose.ui.layout.MeasureScope {
    override val density: Float = 1f
    override val fontScale: Float = 1f
    override val layoutDirection: LayoutDirection = LayoutDirection.Ltr

    override fun layout(
        width: Int,
        height: Int,
        alignmentLines: Map<AlignmentLine, Int>,
        rulers: (androidx.compose.ui.layout.RulerScope.() -> Unit)?,
        placementBlock: Placeable.PlacementScope.() -> Unit,
    ): androidx.compose.ui.layout.MeasureResult =
        object : androidx.compose.ui.layout.MeasureResult {
            override val width: Int = width
            override val height: Int = height
            override val alignmentLines: Map<AlignmentLine, Int> = alignmentLines

            override fun placeChildren() {
                LifecycleProxyPlacementScope().placementBlock()
            }
        }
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
