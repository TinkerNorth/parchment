// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.motion

import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import mobi.parchment.compose.lazy.LazyParchmentCarousel
import mobi.parchment.compose.lazy.LazyParchmentGrid
import mobi.parchment.compose.lazy.LazyParchmentPattern
import mobi.parchment.compose.lazy.LocalParchmentCarouselItemInfo
import mobi.parchment.compose.lazy.ParchmentCarouselItemInfo
import mobi.parchment.compose.lazy.ParchmentCarouselOptions
import mobi.parchment.compose.lazy.ParchmentCarouselPreset
import mobi.parchment.compose.lazy.ParchmentCompositeParentData
import mobi.parchment.compose.lazy.ParchmentGridCells
import mobi.parchment.compose.lazy.ParchmentItemAnimationSpec
import mobi.parchment.compose.lazy.ParchmentMotionPose
import mobi.parchment.compose.lazy.ParchmentPattern
import mobi.parchment.compose.lazy.ParchmentSpatialMotionPolicy
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentZIndexParentData
import mobi.parchment.compose.lazy.ParchmentZIndexProvider
import mobi.parchment.compose.lazy.internal.core.LayoutPlacementCore
import mobi.parchment.compose.lazy.internal.layout.resolveTapToFocusIndex
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.parchmentSpatialMotion
import mobi.parchment.compose.lazy.testing.FakeMeasurable
import mobi.parchment.compose.lazy.testing.FakePlaceable
import mobi.parchment.compose.lazy.testing.fakeLazyLayoutMeasureScope
import mobi.parchment.compose.lazy.testing.withComposeNativeHost
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class CarouselMotionAndCombinedAnimationTest {
    @Test
    public fun uncontainedCarouselPreservesFullCardWidthOneToOneMotionAndAccuratePose() {
        val state = ParchmentState()
        val cardRootX = HashMap<Int, Float>()
        val latestInfos = HashMap<Int, ParchmentCarouselItemInfo>()

        withComposeNativeHost(
            width = 400,
            height = 240,
            content = {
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
            },
        ) { host ->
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
            assertEquals("Inner card artwork must move 1:1 with scroll", -50f, requireNotNull(cardRootX[0]), 0.5f)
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

        withComposeNativeHost(
            width = 400,
            height = 240,
            content = {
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
            },
        ) { host ->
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
                fakeLazyLayoutMeasureScope { listOf(parentDataMeasurable(compositeOrderA)) },
                0,
                Constraints.fixed(100, 100),
            )
        assertSame(animSpec, singleA.animationSpec)
        assertEquals(6.5f, LayoutPlacementCore.resolvePlacedZIndex(requireNotNull(singleA.primary)), 1e-4f)

        val singleB =
            LayoutPlacementCore.measureItemSafely(
                fakeLazyLayoutMeasureScope { listOf(parentDataMeasurable(compositeOrderB)) },
                0,
                Constraints.fixed(100, 100),
            )
        assertSame(animSpec, singleB.animationSpec)
        assertEquals(6.5f, LayoutPlacementCore.resolvePlacedZIndex(requireNotNull(singleB.primary)), 1e-4f)

        val multi =
            LayoutPlacementCore.measureItemSafely(
                fakeLazyLayoutMeasureScope {
                    listOf(parentDataMeasurable(null), parentDataMeasurable(compositeOrderB))
                },
                0,
                Constraints.fixed(100, 100),
            )
        assertSame(animSpec, multi.animationSpec)

        // Mounted LazyParchmentGrid and LazyParchmentPattern with animateItem().parchmentSpatialMotion(...)
        verifyMountedGridCombinedAnimateAndSpatialMotion()
        verifyMountedPatternCombinedAnimateAndSpatialMotion()
    }

    private fun verifyMountedGridCombinedAnimateAndSpatialMotion() {
        val gridState = ParchmentState()
        val items = mutableStateListOf(1L, 2L, 3L, 4L)
        val yByKey = HashMap<Long, Float>()
        val zPolicy = ParchmentSpatialMotionPolicy { pose -> zIndex = 10f - pose.itemIndex.toFloat() }

        withComposeNativeHost(
            width = 360,
            height = 400,
            content = {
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
            },
        ) { host ->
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

        withComposeNativeHost(
            width = 360,
            height = 400,
            content = {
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
            },
        ) { host ->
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
}

private fun parentDataMeasurable(
    parentData: Any?,
    fixedHeight: Int = 100,
): FakeMeasurable =
    FakeMeasurable(width = 100, height = fixedHeight, parentData = parentData) { constraints ->
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else 100
        val height = if (constraints.hasFixedHeight) constraints.maxHeight else fixedHeight
        FakePlaceable(width, height, parentData)
    }
