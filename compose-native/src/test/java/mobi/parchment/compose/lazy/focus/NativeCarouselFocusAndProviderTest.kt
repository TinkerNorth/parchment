// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.focus

import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import mobi.parchment.compose.lazy.LazyParchmentCarousel
import mobi.parchment.compose.lazy.ParchmentAxisConfig
import mobi.parchment.compose.lazy.ParchmentCarouselOptions
import mobi.parchment.compose.lazy.ParchmentCarouselPreset
import mobi.parchment.compose.lazy.ParchmentItemAnimationSpec
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentSpatialMotionPolicy
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.PatternItemProvider
import mobi.parchment.compose.lazy.extractZIndexProvider
import mobi.parchment.compose.lazy.internal.core.LayoutPlacementCore
import mobi.parchment.compose.lazy.internal.layout.CarouselLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.CarouselLayoutController
import mobi.parchment.compose.lazy.internal.layout.MaskedCarouselItemProvider
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.motion.dispatchRobolectricTap
import mobi.parchment.compose.lazy.motion.dispatchRobolectricTwoFingerTap
import mobi.parchment.compose.lazy.parchmentSpatialMotion
import mobi.parchment.compose.lazy.testing.FakeMeasurable
import mobi.parchment.compose.lazy.testing.FakeMeasureScope
import mobi.parchment.compose.lazy.testing.FakePlaceable
import mobi.parchment.compose.lazy.testing.FakeRemeasurement
import mobi.parchment.compose.lazy.testing.fakeLazyLayoutMeasureScope
import mobi.parchment.compose.lazy.testing.withComposeNativeHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class NativeCarouselFocusAndProviderTest {
    @Test
    public fun carouselChildButtonInNonFocalCardReceivesClicksWhileEmptySurfaceStillFocuses() {
        val carouselState = ParchmentState()
        val buttonClicks = IntArray(6)

        withComposeNativeHost(width = 420, height = 240, content = {
            val density = LocalDensity.current
            val preferredWidth = with(density) { 220.toDp() }
            val topHalfHeight = with(density) { 100.toDp() }
            LazyParchmentCarousel(
                modifier = Modifier.fillMaxSize(),
                preset = ParchmentCarouselPreset.CENTERED_HERO,
                preferredCardWidth = preferredWidth,
                state = carouselState,
                overscrollEffect = null,
                options = ParchmentCarouselOptions(tapToFocus = true, itemMaskParallaxFactor = 0f),
            ) {
                items(6, key = { it.toLong() + 1L }) { index ->
                    Column(Modifier.fillMaxSize()) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(topHalfHeight)
                                .clickable { buttonClicks[index]++ },
                        )
                        Box(Modifier.fillMaxWidth().weight(1f))
                    }
                }
            }
        }) { host ->
            val visible = carouselState.layoutInfo.visibleItemsInfo
            assertTrue("Expected focal + cropped preview cards", visible.size >= 2)
            val maxExtent = visible.maxOf { it.size.width }
            val preview = visible.first { it.index > 0 && it.size.width < maxExtent }
            val previewCenterX = preview.offset.x + preview.size.width * 0.5f

            // 1. Tap the child button in the top half of the cropped non-focal preview card.
            dispatchRobolectricTap(host.view, x = previewCenterX, y = 50f)
            host.stepFrames(count = 6)
            assertEquals("Child button inside non-focal card must receive click", 1, buttonClicks[preview.index])
            assertEquals("carouselTapToFocus must not steal child button click", 0L, carouselState.scrollOffsetPixels)

            // 2. Multi-touch tap on empty bottom half must NOT trigger tap-to-focus.
            dispatchRobolectricTwoFingerTap(
                host.view,
                first = Offset(previewCenterX, 180f),
                second = Offset(100f, 180f),
            )
            host.stepFrames(count = 6)
            assertEquals("Multi-touch must not trigger tap-to-focus", 0L, carouselState.scrollOffsetPixels)

            // 3. Single tap on empty bottom half outside the button MUST focus the card.
            dispatchRobolectricTap(host.view, x = previewCenterX, y = 180f)
            host.stepFrames(count = 45)
            assertEquals("Empty-surface tap must not re-click button", 1, buttonClicks[preview.index])
            assertTrue(
                "Tapping empty surface of non-focal card must focus it, offset=${carouselState.scrollOffsetPixels}",
                carouselState.scrollOffsetPixels > 0L,
            )
        }
    }

    @Test
    public fun circularCarouselBackwardFocusSearchAtIndexZeroWrapsToLastItem() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            verifyCarouselBeyondBoundsBackwardSearch(scope, circular = true)
            verifyCarouselBeyondBoundsBackwardSearch(scope, circular = false)
        } finally {
            scope.cancel()
        }
    }

    @Test
    public fun maskedCarouselItemProviderForwardsParchmentZIndexProviderAlongsideAnimateItem() {
        val state = ParchmentState()
        val info =
            ParchmentLayoutInfo(
                visibleItemsInfo =
                    listOf(
                        ParchmentItemInfo(0, 10L, IntOffset(0, 0), IntSize(200, 200)),
                        ParchmentItemInfo(1, 11L, IntOffset(200, 0), IntSize(200, 200)),
                    ),
                viewportStartOffset = 0L,
                viewportEndOffset = 400L,
                totalItemsCount = 2,
                viewportSize = IntSize(400, 200),
                axisConfig = ParchmentAxisConfig(Orientation.Horizontal),
            )
        state.applyMeasureResult(info, firstIndex = 0, firstOffset = 0, nextAnchor = null)

        val zPolicy =
            ParchmentSpatialMotionPolicy { pose ->
                zIndex = if (pose.itemIndex == 1) 7.5f else 1.25f
            }
        val animSpec = tween<Float>(durationMillis = 120)
        val patternProvider =
            PatternItemProvider.collect {
                items(2, key = { 10L + it.toLong() }) { index ->
                    Box(
                        Modifier
                            .fillMaxSize()
                            .animateItem(fadeInSpec = animSpec, placementSpec = null, fadeOutSpec = null)
                            .parchmentSpatialMotion(state, index, zPolicy),
                    )
                }
            }
        val carouselProvider = MaskedCarouselItemProvider(patternProvider, RectangleShape)
        var capturedParentData: Any? = null
        var capturedResolvedZ = 0f
        var capturedAnimSpec: ParchmentItemAnimationSpec? = null

        withComposeNativeHost(width = 200, height = 200, content = {
            Layout(content = { carouselProvider.Item(index = 1, key = 11L) }) { measurables, constraints ->
                val primary = measurables[0].measure(constraints)
                capturedParentData = primary.parentData
                capturedResolvedZ = LayoutPlacementCore.resolvePlacedZIndex(primary)
                capturedAnimSpec = carouselProvider.animationSpecAt(1)
                layout(primary.width, primary.height) { primary.place(0, 0) }
            }
        }) {
            val provider = extractZIndexProvider(capturedParentData)
            assertNotNull("MaskedCarouselItemProvider must forward ParchmentZIndexProvider", provider)
            assertEquals(7.5f, capturedResolvedZ, 1e-4f)
            assertEquals(7.5f, requireNotNull(provider).resolveZIndex(), 1e-4f)
            assertNotNull("animateItem spec must still be extracted", capturedAnimSpec)
            assertEquals(animSpec, requireNotNull(capturedAnimSpec).fadeInSpec)
        }
    }

    private fun verifyCarouselBeyondBoundsBackwardSearch(
        scope: CoroutineScope,
        circular: Boolean,
    ) {
        val state = ParchmentState()
        val controller = createTestCarouselController(state, scope, circular)
        val composedIndices = ArrayList<Int>()
        val measureScope =
            fakeLazyLayoutMeasureScope(FakeMeasureScope(parentWidth = 400)) { idx ->
                composedIndices += idx
                listOf(
                    FakeMeasurable(width = 180, height = 200) { constraints ->
                        val width = if (constraints.hasBoundedWidth) constraints.minWidth else 180
                        val height = if (constraints.hasBoundedHeight) constraints.maxHeight else 200
                        FakePlaceable(width, height)
                    },
                )
            }
        val remeasurement =
            FakeRemeasurement {
                val result = with(controller) { measureScope.measure(Constraints.fixed(400, 200)) }
                result.placeChildren()
            }
        state.scrollEngine.onRemeasurementAvailable(remeasurement)
        state.attach(controller, controller)
        try {
            remeasurement.forceRemeasure()
            assertEquals(circular, controller.isCircular)
            assertEquals(
                0,
                state.layoutInfo.visibleItemsInfo
                    .first()
                    .index,
            )
            val initialOffset = state.scrollOffsetPixels
            composedIndices.clear()

            var moved = false
            val result =
                controller.searchBeyondBounds(
                    forward = false,
                    focusedBounds = { if (moved) Rect(0f, 0f, 50f, 50f) else Rect(10f, 0f, 60f, 50f) },
                ) {
                    moved = true
                    "wrapped-focus"
                }
            if (circular) {
                assertEquals("wrapped-focus", result)
                assertTrue("Expected index 4 composed during backward wrap, got $composedIndices", 4 in composedIndices)
                assertEquals(
                    "searchBeyondBounds must defer scrolling to BringIntoView instead of synchronous jumpTo",
                    initialOffset,
                    state.scrollOffsetPixels,
                )
            } else {
                assertNull("Finite carousel must not wrap backward past index 0", result)
                assertEquals(initialOffset, state.scrollOffsetPixels)
            }
        } finally {
            controller.dispose()
            state.detach(controller)
        }
    }

    private fun createTestCarouselController(
        state: ParchmentState,
        scope: CoroutineScope,
        circular: Boolean,
    ): CarouselLayoutController {
        val options = ParchmentCarouselOptions(circular = circular)
        val provider =
            mutableStateOf(
                MaskedCarouselItemProvider(
                    PatternItemProvider.collect { items(5, key = { it.toLong() + 10L }) {} },
                    RectangleShape,
                    options,
                ),
            )
        val controller = CarouselLayoutController(state, provider, scope, graphicsContext = null)
        val config =
            CarouselLayoutConfig(
                preset = ParchmentCarouselPreset.HERO,
                preferredWidthPx = 180,
                previewPx = 48,
                spacingPx = 8,
                isInspection = false,
            ).withOptions(options)
        controller.sync(config)
        return controller
    }
}
