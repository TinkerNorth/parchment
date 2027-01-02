// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.view.ViewGroup
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import mobi.parchment.widget.adapterview.MaskedCarouselView
import mobi.parchment.widget.adapterview.ParallaxView
import mobi.parchment.widget.adapterview.ScrollCompletion.Outcome
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.SnapAlignment
import mobi.parchment.widget.adapterview.gridview.GridSpanSizeLookup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class CollectionHostsAndControllersTest {
    @Test
    fun stateOnlyHostsRenderRecomposeAndValidateArgumentsAcrossAllCollectionTypes() {
        withComposeActivity { _, composeView ->
            val adapter = MutableBridgeAdapter(8)
            val bgA = MutableBridgeAdapter(4)
            val bgB = MutableBridgeAdapter(4)
            val state = ShelfStateStore()
            val stage = mutableIntStateOf(0)
            val tick = mutableIntStateOf(0)
            val explicitMod = mutableStateOf(false)
            val layout = mutableStateOf(sampleMosaicLayout(2))
            val layers = mutableStateOf(ParallaxLayers(bgA, adapter))
            val hosts = buildStateOnlyHosts(adapter, state, { layout.value }, { layers.value })

            composeView.setContent {
                check(tick.intValue >= 0)
                hosts[stage.intValue](explicitMod.value)
            }
            for (index in hosts.indices) {
                stage.intValue = index
                explicitMod.value = false
                layoutAndPump(composeView)
                tick.intValue++
                layoutAndPump(composeView)
                explicitMod.value = true
                if (index == 5) layout.value = sampleMosaicLayout(3)
                if (index == 7) layers.value = ParallaxLayers(bgB, adapter)
                layoutAndPump(composeView)
            }
        }
    }

    private fun buildStateOnlyHosts(
        adapter: MutableBridgeAdapter,
        state: ShelfStateStore,
        layout: () -> mobi.parchment.widget.adapterview.gridpatternview.SectionLayout,
        layers: () -> ParallaxLayers,
    ): List<@Composable (Boolean) -> Unit> {
        val style = CarouselStyle(MaskedCarouselView.Preset.HERO, 180)
        val mod = Modifier.fillMaxSize()
        return listOf(
            { exp -> if (exp) ParchmentShelf(1L, adapter, state, mod) else ParchmentShelf(1L, adapter, state) },
            { exp -> if (exp) ParchmentList(2L, adapter, state, mod) else ParchmentList(2L, adapter, state) },
            { exp -> if (exp) ParchmentGrid(3L, adapter, 2, state, mod) else ParchmentGrid(3L, adapter, 2, state) },
            { exp ->
                if (exp) {
                    ParchmentMasonryGrid(4L, adapter, 2, state, mod)
                } else {
                    ParchmentMasonryGrid(4L, adapter, 2, state)
                }
            },
            { exp ->
                if (exp) {
                    ParchmentJustifiedGrid(5L, adapter, 100, state, mod)
                } else {
                    ParchmentJustifiedGrid(5L, adapter, 100, state)
                }
            },
            { exp ->
                if (exp) {
                    ParchmentPatternGrid(6L, adapter, layout(), state, mod)
                } else {
                    ParchmentPatternGrid(6L, adapter, layout(), state)
                }
            },
            { exp ->
                if (exp) {
                    ParchmentCarousel(7L, adapter, style, state, mod)
                } else {
                    ParchmentCarousel(7L, adapter, style, state)
                }
            },
            { exp ->
                if (exp) {
                    ParchmentParallax(8L, layers(), state, mod)
                } else {
                    ParchmentParallax(8L, layers(), state)
                }
            },
        )
    }

    @Test
    fun gridMasonryAndJustifiedRejectNonPositiveParametersForBothOverloads() {
        val adapter = MutableBridgeAdapter(4)
        val state = ShelfStateStore()
        val gridController = ParchmentGridController(state)
        val masonryController = ParchmentMasonryGridController(state)
        val justifiedController = ParchmentJustifiedGridController(state)
        assertComposeThrows { ParchmentGrid(1L, adapter, 0, state) }
        assertComposeThrows { ParchmentGrid(1L, adapter, 0, gridController) }
        assertComposeThrows { ParchmentMasonryGrid(2L, adapter, 0, state) }
        assertComposeThrows { ParchmentMasonryGrid(2L, adapter, 0, masonryController) }
        assertComposeThrows { ParchmentJustifiedGrid(3L, adapter, 0, state) }
        assertComposeThrows { ParchmentJustifiedGrid(3L, adapter, 0, justifiedController) }
    }

    @Test
    fun shelfControllerAppliesSettingsReattachesAndSmoothScrollsByItemId() {
        withComposeActivity { _, composeView ->
            val adapter = MutableBridgeAdapter(16, itemWidth = 120, itemHeight = 120)
            val explicit = mutableStateOf(false)
            val mounted = mutableStateOf(true)
            val tick = mutableIntStateOf(0)
            lateinit var shelfController: ParchmentShelfController
            lateinit var explicitShelfController: ParchmentShelfController

            composeView.setContent {
                check(tick.intValue >= 0)
                shelfController = rememberParchmentShelfController()
                explicitShelfController = rememberParchmentShelfController()
                if (mounted.value) {
                    if (explicit.value) {
                        ParchmentShelf(
                            1L,
                            adapter,
                            explicitShelfController,
                            Modifier.fillMaxSize(),
                            ParchmentItemCallbacks.None,
                            ParchmentNestedScroll.DRAG,
                        )
                    } else {
                        ParchmentShelf(1L, adapter, shelfController)
                    }
                }
            }
            layoutAndPump(composeView)
            assertTrue(shelfController.isAttached)
            shelfController.followTailThresholdPx = 24
            shelfController.snapAlignment = SnapAlignment.CENTER
            shelfController.useLogicalDirection = true
            verifySmoothScrollToItemId { id, align -> shelfController.smoothScrollToItemId(id, align) }

            tick.intValue++
            remountHost(mounted, composeView)
            assertTrue(shelfController.isAttached)
            shelfController.followTailThresholdPx = null

            explicit.value = true
            layoutAndPump(composeView)
            assertTrue(explicitShelfController.isAttached)
            assertFalse(shelfController.isAttached)
        }
    }

    @Test
    fun listControllerAppliesSettingsReattachesAndSmoothScrollsByItemId() {
        withComposeActivity { _, composeView ->
            val adapter = MutableBridgeAdapter(16, itemWidth = 120, itemHeight = 120)
            val mounted = mutableStateOf(true)
            lateinit var listController: ParchmentListController

            composeView.setContent {
                listController = rememberParchmentListController()
                if (mounted.value) {
                    ParchmentList(2L, adapter, listController)
                }
            }
            layoutAndPump(composeView)
            assertTrue(listController.isAttached)
            listController.followTailThresholdPx = 16
            listController.snapAlignment = SnapAlignment.START
            listController.useLogicalDirection = true
            verifySmoothScrollToItemId { id, align -> listController.smoothScrollToItemId(id, align) }
            remountHost(mounted, composeView)
            assertTrue(listController.isAttached)
            listController.followTailThresholdPx = null
        }
    }

    private fun remountHost(
        mounted: androidx.compose.runtime.MutableState<Boolean>,
        composeView: androidx.compose.ui.platform.ComposeView,
    ) {
        mounted.value = false
        layoutAndPump(composeView)
        mounted.value = true
        layoutAndPump(composeView)
    }

    @Test
    fun gridPatternCarouselMasonryAndJustifiedControllersExerciseAttachedStateAndScrolls() {
        withComposeActivity { _, composeView ->
            val adapter = MutableBridgeAdapter(16, itemWidth = 120, itemHeight = 120)
            val store = ShelfStateStore()
            val columns = mutableIntStateOf(2)
            val layout = mutableStateOf(sampleMosaicLayout(2))
            val stage = mutableIntStateOf(0)
            val tick = mutableIntStateOf(0)
            val grid = ParchmentGridController(store).apply { minLaneSizePx = 140 }
            val pattern = ParchmentPatternGridController(store)
            val carousel = ParchmentCarouselController(store)
            val masonry = ParchmentMasonryGridController(store)
            val justified = ParchmentJustifiedGridController(store)

            composeView.setContent {
                check(tick.intValue >= 0)
                when (stage.intValue) {
                    0 -> ParchmentGrid(1L, adapter, columns.intValue, grid)
                    1 -> ParchmentPatternGrid(2L, adapter, layout.value, pattern)
                    2 -> ParchmentCarousel(3L, adapter, CarouselStyle(MaskedCarouselView.Preset.HERO, 180), carousel)
                    3 -> ParchmentMasonryGrid(4L, adapter, 2, masonry)
                    else -> ParchmentJustifiedGrid(5L, adapter, 100, justified)
                }
            }
            layoutAndPump(composeView)
            assertTrue(grid.resolvedLaneCount >= 1)
            grid.minLaneSizePx = 120
            grid.spanSizeLookup = GridSpanSizeLookup { _, _ -> 1 }
            grid.snapAlignment = SnapAlignment.CENTER
            grid.useLogicalDirection = true
            verifySmoothScrollToItemId { id, align -> grid.smoothScrollToItemId(id, align) }
            grid.minLaneSizePx = null
            grid.minLaneSizePx = 100
            columns.intValue = 3
            layoutAndPump(composeView)
            assertNull(grid.minLaneSizePx)
            tick.intValue++
            layoutAndPump(composeView)

            stage.intValue = 1
            layoutAndPump(composeView)
            pattern.snapAlignment = SnapAlignment.START
            pattern.useLogicalDirection = true
            verifySmoothScrollToItemId { id, align -> pattern.smoothScrollToItemId(id, align) }
            layout.value = sampleMosaicLayout(3)
            layoutAndPump(composeView)

            stage.intValue = 2
            layoutAndPump(composeView)
            assertTrue(carousel.focalOffsetForPosition(0) >= 0L)
            assertTrue(carousel.currentFocalPosition >= -1)
            assertFalse(carousel.isHardwareShaderMaskingActive)

            stage.intValue = 3
            layoutAndPump(composeView)
            assertEquals(2, masonry.laneCount)

            stage.intValue = 4
            layoutAndPump(composeView)
            assertEquals(100, justified.targetRowHeightPx)
        }
    }

    @Test
    fun parallaxControllerCoversAttachedSettingsScrollStageGuardsAndRememberHelpers() {
        withComposeActivity { activity, composeView ->
            val bg = MutableBridgeAdapter(6)
            val fg = MutableBridgeAdapter(16)
            val layers = mutableStateOf(ParallaxLayers(bg, fg))
            val callbacks = mutableStateOf(ParchmentItemCallbacks.None)
            val mounted = mutableStateOf(true)
            val tick = mutableIntStateOf(0)
            lateinit var parallax: ParchmentParallaxController

            composeView.setContent {
                check(tick.intValue >= 0)
                parallax = rememberParchmentParallaxController()
                if (mounted.value) {
                    ParchmentParallax(1L, layers.value, parallax, callbacks = callbacks.value)
                }
            }
            layoutAndPump(composeView)
            assertTrue(parallax.isAttached)
            assertFalse(parallax.isHardwareBackgroundPlaneActive)
            parallax.snapAlignment = SnapAlignment.CENTER
            parallax.useLogicalDirection = true
            verifySmoothScrollToItemId { id, align -> parallax.smoothScrollToItemId(id, align) }

            // Recompose callbacks-only (needsBind == false) and layers-change (same stage rebind).
            callbacks.value = ParchmentItemCallbacks(onItemClick = { _, _ -> })
            layoutAndPump(composeView)
            layers.value = ParallaxLayers(bg, fg, motionEnabled = false)
            layoutAndPump(composeView)

            // Exercise attachStage / detachStage / syncStageState / scheduleStagePostLayoutSync guards.
            val stage = requireNotNull(parallax.attachedView).parent as ParallaxView
            val otherStage = ParallaxView(activity)
            parallax.attachStage(stage, ParchmentItemCallbacks.None)
            assertNotNull(
                assertThrows(IllegalStateException::class.java) {
                    parallax.attachStage(otherStage, ParchmentItemCallbacks.None)
                },
            )
            parallax.syncStageState(otherStage)
            parallax.scheduleStagePostLayoutSync(otherStage)
            parallax.scheduleStagePostLayoutSync(stage)
            parallax.scheduleStagePostLayoutSync(stage)
            parallax.detachStage(otherStage)
            assertTrue(parallax.isAttached)

            // Window detach & reattach exercises ParallaxStageObserver attach/detach/layout callbacks.
            val parent = stage.parent as ViewGroup
            parent.removeView(stage)
            parent.addView(stage)
            layoutAndPump(composeView)
            mounted.value = false
            layoutAndPump(composeView)
            assertFalse(parallax.isAttached)
        }
    }

    @Test
    fun parallaxAttachStageRollsBackOnNonStableMultiSelectFailure() {
        val controller = ParchmentParallaxController(ShelfStateStore())
        val layers = ParallaxLayers(MutableBridgeAdapter(3), MutableBridgeAdapter(4, stableIds = false))
        assertComposableThrowsIllegalArgument {
            ParchmentParallax(
                pairId = 10L,
                layers = layers,
                controller = controller,
                modifier = Modifier.fillMaxSize(),
                callbacks = ParchmentItemCallbacks(multiSelectEnabled = true),
            )
        }
        assertFalse(controller.isAttached)
    }

    @Test
    fun rememberControllerStateOverloadsBindSuppliedShelfStateStore() {
        withComposeActivity { _, composeView ->
            val shared = ShelfStateStore()
            composeView.setContent {
                assertSame(shared, rememberParchmentShelfController(shared).state)
                assertSame(shared, rememberParchmentListController(shared).state)
                assertSame(shared, rememberParchmentGridController(shared).state)
                assertSame(shared, rememberParchmentPatternGridController(shared).state)
                assertSame(shared, rememberParchmentMasonryGridController(shared).state)
                assertSame(shared, rememberParchmentJustifiedGridController(shared).state)
                assertSame(shared, rememberParchmentCarouselController(shared).state)
                assertSame(shared, rememberParchmentParallaxController(shared).state)
            }
            layoutAndPump(composeView)
        }
    }

    private fun verifySmoothScrollToItemId(scroll: suspend (Long, SnapAlignment?) -> Outcome?) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        try {
            val rejected = scope.async(start = CoroutineStart.UNDISPATCHED) { scroll(999_999L, null) }
            pumpUntilCompleted(rejected)
            assertTrue(rejected.isCompleted)
            assertNull(runBlocking { rejected.await() })

            val reached = scope.async(start = CoroutineStart.UNDISPATCHED) { scroll(1_000L, SnapAlignment.START) }
            pumpUntilCompleted(reached)
            assertTrue("Expected smoothScrollToItemId to complete", reached.isCompleted)
            assertEquals(Outcome.COMPLETED, runBlocking { reached.await() })
        } finally {
            scope.cancel()
        }
    }

    private fun assertComposeThrows(content: @Composable () -> Unit) {
        assertComposableThrowsIllegalArgument(content)
    }
}
