// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.motion

import android.os.Bundle
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.BackReturnShapeCache
import mobi.parchment.compose.lazy.ParchmentAxisConfig
import mobi.parchment.compose.lazy.ParchmentBackReturnState
import mobi.parchment.compose.lazy.ParchmentDepthBackdrop
import mobi.parchment.compose.lazy.ParchmentDepthLayer
import mobi.parchment.compose.lazy.ParchmentDepthLayerList
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentParallaxLayer
import mobi.parchment.compose.lazy.ParchmentParallaxLayerList
import mobi.parchment.compose.lazy.ParchmentParallaxStage
import mobi.parchment.compose.lazy.ParchmentSceneList
import mobi.parchment.compose.lazy.ParchmentSceneSpec
import mobi.parchment.compose.lazy.ParchmentSelectionState
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.computeBackReturnGeometry
import mobi.parchment.compose.lazy.computeImageParallaxOffsetPx
import mobi.parchment.compose.lazy.computeImageParallaxScale
import mobi.parchment.compose.lazy.parchmentBackReturnTransition
import mobi.parchment.compose.lazy.parchmentImageParallax
import mobi.parchment.compose.lazy.rememberParchmentSelectionState
import mobi.parchment.compose.lazy.testing.withComposeNativeHost
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
public class ParallaxBackdropAndBackReturnBranchTest {
    @After
    public fun drainMainLooper() {
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun assertThrowsIllegalArgument(block: () -> Unit) {
        val error = runCatching(block).exceptionOrNull()
        assertTrue("Expected IllegalArgumentException but got $error", error is IllegalArgumentException)
    }

    @Test
    public fun multiLayerParallaxStageMountsScrollsAndHonorsReducedMotion() {
        val fgScenes =
            ParchmentSceneList.of(
                ParchmentSceneSpec(1L, 120.dp),
                ParchmentSceneSpec(2L, 120.dp),
                ParchmentSceneSpec(3L, 120.dp),
            )
        val bgScenes =
            ParchmentSceneList.of(
                ParchmentSceneSpec(10L, 160.dp),
                ParchmentSceneSpec(20L, 160.dp),
                ParchmentSceneSpec(30L, 160.dp),
            )
        val renderedFg = HashSet<Long>()
        val renderedBg = HashSet<Long>()
        val layers =
            ParchmentParallaxLayerList.of(
                ParchmentParallaxLayer(layerId = 1, depthFactor = 0f, scenes = bgScenes) { id ->
                    renderedBg.add(id)
                    Box(Modifier.fillMaxSize())
                },
                ParchmentParallaxLayer(layerId = 2, depthFactor = 0.5f, scenes = bgScenes, spacing = 8.dp) { id ->
                    renderedBg.add(id)
                    Box(Modifier.fillMaxSize())
                },
            )
        val state = ParchmentState()

        withComposeNativeHost(
            width = 300,
            height = 240,
            content = {
                ParchmentParallaxStage(
                    foregroundScenes = fgScenes,
                    backgroundLayers = layers,
                    modifier = Modifier.fillMaxSize(),
                    state = state,
                    foregroundSpacing = 4.dp,
                    contentPadding = PaddingValues(top = 8.dp, bottom = 8.dp),
                ) { sceneId ->
                    renderedFg.add(sceneId)
                    Box(Modifier.fillMaxSize())
                }
            },
        ) { host ->
            assertTrue(renderedFg.isNotEmpty())
            assertTrue(renderedBg.isNotEmpty())
            val consumed = state.dispatchRawDelta(60f)
            host.stepFrames(2)
            assertTrue(
                "offset=${state.scrollOffsetPixels} consumed=$consumed max=${state.scrollEngine.maximum} " +
                    "host=${state.scrollEngine.host} vp=${state.layoutInfo.viewportSize}",
                state.scrollOffsetPixels > 0L,
            )
        }

        // Reduced motion (MotionDurationScale == 0f) + zero-spacing default path.
        verifyReducedMotionParallaxStage(fgScenes, layers)
    }

    private fun verifyReducedMotionParallaxStage(
        fgScenes: ParchmentSceneList,
        layers: ParchmentParallaxLayerList,
    ) {
        val reducedState = ParchmentState()
        withComposeNativeHost(
            width = 300,
            height = 240,
            motionScaleFactor = 0f,
            content = {
                ParchmentParallaxStage(
                    foregroundScenes = fgScenes,
                    backgroundLayers = layers,
                    modifier = Modifier.fillMaxSize(),
                    state = reducedState,
                ) { _ ->
                    Box(Modifier.fillMaxSize())
                }
            },
        ) { host ->
            reducedState.dispatchRawDelta(40f)
            host.stepFrames(2)
            assertTrue(reducedState.layoutInfo.visibleItemsInfo.isNotEmpty())
        }
    }

    @Test
    public fun imageParallaxNodeCoversVerticalHorizontalOffscreenUpdatesAndReducedMotion() {
        // Pure math validation branches.
        assertThrowsIllegalArgument { computeImageParallaxOffsetPx(10f, Float.NaN, 24f) }
        assertThrowsIllegalArgument { computeImageParallaxOffsetPx(10f, 0.8f, -1f) }
        assertThrowsIllegalArgument { computeImageParallaxOffsetPx(10f, 0.8f, Float.POSITIVE_INFINITY) }
        assertEquals(0f, computeImageParallaxOffsetPx(50f, 0.8f, 0f), 0f)
        assertEquals(0f, computeImageParallaxOffsetPx(50f, 0.8f, 24f, reducedMotion = true), 0f)
        assertThrowsIllegalArgument { computeImageParallaxScale(100, -1f) }
        assertThrowsIllegalArgument { computeImageParallaxScale(100, Float.NaN) }
        assertEquals(1f, computeImageParallaxScale(0, 24f), 0f)
        assertEquals(1f, computeImageParallaxScale(100, 0f), 0f)
        assertEquals(1f, computeImageParallaxScale(100, 24f, reducedMotion = true), 0f)
        assertThrowsIllegalArgument { Modifier.parchmentImageParallax(ParchmentState(), 0, speed = Float.NaN) }
        assertThrowsIllegalArgument { Modifier.parchmentImageParallax(ParchmentState(), 0, maxTravelPx = -1f) }
    }

    @Test
    public fun imageParallaxNodeCoversOrientationsOffscreenUpdatesAndReducedMotion() {
        val stateA =
            makeParallaxState(
                ParchmentItemInfo(0, 1L, IntOffset(0, 10), IntSize(200, 100)),
                IntSize(200, 300),
                androidx.compose.foundation.gestures.Orientation.Vertical,
            )
        val stateB =
            makeParallaxState(
                ParchmentItemInfo(1, 2L, IntOffset(20, 0), IntSize(120, 200)),
                IntSize(300, 200),
                androidx.compose.foundation.gestures.Orientation.Horizontal,
            )

        var activeState by mutableStateOf(stateA)
        var activeIndex by mutableIntStateOf(0)
        var activeSpeed by mutableFloatStateOf(0.8f)
        var activeTravel by mutableFloatStateOf(32f)

        withComposeNativeHost(
            width = 200,
            height = 200,
            content = {
                val w = with(LocalDensity.current) { 120.toDp() }
                val h = with(LocalDensity.current) { 100.toDp() }
                Box(
                    modifier =
                        Modifier
                            .size(w, h)
                            .parchmentImageParallax(activeState, activeIndex, activeSpeed, activeTravel),
                )
            },
        ) { host ->
            // Vertical visible item -> draw & placement.
            host.drawFrame()
            // Offscreen index -> item == null branch.
            activeIndex = 99
            host.stepFrames(2)
            // Switch to horizontal state & visible index 1 -> horizontal translationX branch.
            activeState = stateB
            activeIndex = 1
            host.stepFrames(2)
            // Speed & travel updates + no-op identical update.
            activeSpeed = 0.6f
            host.stepFrames(1)
            activeTravel = 16f
            host.stepFrames(1)
            host.drawFrame()
        }

        withComposeNativeHost(
            width = 200,
            height = 200,
            motionScaleFactor = 0f,
            content = {
                Box(Modifier.fillMaxSize().parchmentImageParallax(stateA, 0, 0.8f, 32f))
            },
        ) { host ->
            host.drawFrame()
        }
    }

    private fun makeParallaxState(
        item: ParchmentItemInfo,
        viewport: IntSize,
        orientation: androidx.compose.foundation.gestures.Orientation,
    ): ParchmentState =
        ParchmentState().apply {
            applyMeasureResult(
                ParchmentLayoutInfo(
                    visibleItemsInfo = listOf(item),
                    viewportStartOffset = 0L,
                    viewportEndOffset = 300L,
                    totalItemsCount = 3,
                    viewportSize = viewport,
                    axisConfig = ParchmentAxisConfig(orientation, false),
                ),
                firstIndex = item.index,
                firstOffset = 0,
                nextAnchor = null,
            )
        }

    @Test
    public fun depthBackdropRendersVerticalHorizontalRtlReverseAndReducedMotion() {
        val state = ParchmentState()
        state.scrollEngine.updateBounds(1000L)
        state.scrollEngine.jumpTo(200L)
        val layers = ParchmentDepthLayerList.of(ParchmentDepthLayer(0.25f), ParchmentDepthLayer(0.5f, 120f))

        var orientation by mutableStateOf(androidx.compose.foundation.gestures.Orientation.Vertical)
        var layoutDir by mutableStateOf(LayoutDirection.Ltr)
        val renderedLayers = AtomicInteger(0)

        withComposeNativeHost(
            width = 200,
            height = 200,
            content = {
                CompositionLocalProvider(LocalLayoutDirection provides layoutDir) {
                    ParchmentDepthBackdrop(
                        state = state,
                        layers = layers,
                        modifier = Modifier.fillMaxSize(),
                        orientation = orientation,
                    ) { _ ->
                        renderedLayers.incrementAndGet()
                        Box(Modifier.fillMaxSize())
                    }
                }
            },
        ) { host ->
            assertTrue(renderedLayers.get() >= 2)
            orientation = androidx.compose.foundation.gestures.Orientation.Horizontal
            layoutDir = LayoutDirection.Rtl
            host.stepFrames(2)
            state.scrollEngine.jumpTo(350L)
            host.drawFrame()
        }

        withComposeNativeHost(
            width = 200,
            height = 200,
            motionScaleFactor = 0f,
            content = {
                ParchmentDepthBackdrop(
                    state = state,
                    layers = layers,
                    modifier = Modifier.fillMaxSize(),
                ) { _ ->
                    Box(Modifier.fillMaxSize())
                }
            },
        ) { host ->
            host.drawFrame()
        }
    }

    @Test
    public fun backReturnNodeAndSelectionStateCoverUpdateBranchesAndRememberSaveable() {
        assertThrowsIllegalArgument {
            Modifier.parchmentBackReturnTransition(ParchmentBackReturnState(), maxCornerRadius = (-1).dp)
        }

        val cache = BackReturnShapeCache()
        assertNull(cache.shapeFor(0f))
        assertNull(cache.shapeFor(Float.NaN))
        val shapeA = cache.shapeFor(12f)
        assertNotNull(shapeA)
        assertEquals(shapeA, cache.shapeFor(12.1f))
        assertNotNull(cache.shapeFor(24f))

        // computeBackReturnGeometry: zero progress, reducedMotion, null targetRect, zero sourceSize.
        assertEquals(1f, computeBackReturnGeometry(0f, IntSize(100, 100), null, 24f).scaleX, 0f)
        assertEquals(1f, computeBackReturnGeometry(0.5f, IntSize(100, 100), null, 24f, reducedMotion = true).alpha, 0f)
        assertEquals(0f, computeBackReturnGeometry(1f, IntSize(100, 100), null, 24f, reducedMotion = true).alpha, 0f)
        assertTrue(computeBackReturnGeometry(0.5f, IntSize(0, 100), Rect(0f, 0f, 50f, 50f), 24f).scaleX < 1f)
        assertTrue(computeBackReturnGeometry(0.5f, IntSize(100, 0), Rect(0f, 0f, 50f, 50f), 24f).scaleX < 1f)

        var backState by mutableStateOf(ParchmentBackReturnState())
        var targetRect by mutableStateOf<Rect?>(Rect(10f, 10f, 90f, 90f))
        var maxCorner by mutableStateOf(20.dp)
        lateinit var rememberedSelection: ParchmentSelectionState

        withComposeNativeHost(
            width = 200,
            height = 200,
            content = {
                rememberedSelection = rememberParchmentSelectionState(maxSavedKeys = 2)
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .parchmentBackReturnTransition(
                                backState = backState,
                                targetRect = targetRect,
                                maxCornerRadius = maxCorner,
                            ),
                )
            },
        ) { host ->
            backState.updateProgress(0.5f)
            host.stepFrames(2)
            targetRect = null
            host.stepFrames(2)
            maxCorner = 0.dp
            host.stepFrames(2)
            backState = ParchmentBackReturnState().apply { updateProgress(0.25f) }
            host.stepFrames(2)
        }

        // Reduced motion BackReturnNode path.
        val reducedBack = ParchmentBackReturnState().apply { updateProgress(1f) }
        withComposeNativeHost(
            width = 200,
            height = 200,
            motionScaleFactor = 0f,
            content = {
                Box(Modifier.fillMaxSize().parchmentBackReturnTransition(reducedBack))
            },
        ) { host ->
            host.drawFrame()
        }

        // ParchmentSelectionState branches: invalid maxSavedKeys, idempotent setSelected, clear empty/non-empty, Saver.
        verifySelectionStateBranches(rememberedSelection)
    }

    private fun verifySelectionStateBranches(rememberedSelection: ParchmentSelectionState) {
        assertThrowsIllegalArgument { ParchmentSelectionState(maxSavedKeys = 0) }
        rememberedSelection.clear() // already empty
        rememberedSelection.setSelected(1L, false) // already unselected
        rememberedSelection.setSelected(1L, true)
        rememberedSelection.setSelected(1L, true) // already selected
        rememberedSelection.setSelected(2L, true)
        rememberedSelection.setSelected(3L, true)
        rememberedSelection.selectRange(longArrayOf(1L, 2L, 3L), fromKey = 99L, toKey = 2L) // missing key -> no-op
        rememberedSelection.selectRange(longArrayOf(1L, 2L, 3L), fromKey = 3L, toKey = 1L) // reverse order

        val saverScope = SaverScope { true }
        val bundle = with(ParchmentSelectionState.Saver) { saverScope.save(rememberedSelection) }
        assertNotNull(bundle)
        val restored = ParchmentSelectionState.Saver.restore(checkNotNull(bundle))
        assertNotNull(restored)
        assertTrue(checkNotNull(restored).isRestoreRequired)
        assertEquals(listOf(1L, 2L), restored.selectedKeys)
        // Restore from empty Bundle exercises null ids fallback.
        val emptyRestored = checkNotNull(ParchmentSelectionState.Saver.restore(Bundle()))
        assertEquals(0, emptyRestored.count)
        assertFalse(emptyRestored.isRestoreRequired)
        rememberedSelection.clear()
        assertEquals(0, rememberedSelection.count)
    }
}
