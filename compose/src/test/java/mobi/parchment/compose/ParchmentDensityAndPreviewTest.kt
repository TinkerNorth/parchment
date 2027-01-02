// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import mobi.parchment.widget.adapterview.MaskedCarouselView
import mobi.parchment.widget.adapterview.ShelfStateStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class ParchmentDensityAndPreviewTest {
    @Test
    fun rememberCarouselStyleCoversDefaultsExplicitArgsUnchangedSkipAndAllMutations() {
        withComposeActivity { _, composeView ->
            val state = CarouselStyleState()
            var defaultStyle: CarouselStyle? = null
            var explicitStyle: CarouselStyle? = null

            composeView.setContent {
                check(state.tick.intValue >= 0)
                CompositionLocalProvider(LocalDensity provides Density(state.densityScale.floatValue)) {
                    defaultStyle = rememberCarouselStyle(state.preset.value, state.width.value)
                    explicitStyle =
                        rememberCarouselStyle(
                            preset = state.preset.value,
                            preferredCardWidth = state.width.value,
                            cornerRadius = state.radius.value,
                            hardwareShaderMasking = state.shader.value,
                            isVertical = state.vertical.value,
                            isCircular = state.circular.value,
                            itemMaskParallaxFactor = state.parallax.floatValue,
                            tapToFocus = state.tap.value,
                            focalSnap = state.snap.value,
                        )
                }
            }
            layoutAndPump(composeView)
            val initialDefault = requireNotNull(defaultStyle)
            val initialExplicit = requireNotNull(explicitStyle)
            assertEquals(200, initialDefault.preferredCardWidthPx)
            assertEquals(16f, initialExplicit.cornerRadiusPx, 0.001f)

            state.tick.intValue = 1
            layoutAndPump(composeView)
            assertSame(initialDefault, defaultStyle)
            assertSame(initialExplicit, explicitStyle)

            var previous = initialExplicit
            for (mutate in state.mutations()) {
                mutate()
                layoutAndPump(composeView)
                val updated = requireNotNull(explicitStyle)
                assertNotSame(previous, updated)
                previous = updated
            }
            assertEquals(360, previous.preferredCardWidthPx)
            assertEquals(42f, previous.cornerRadiusPx, 0.001f)
            assertTrue(previous.isVertical && previous.isCircular && previous.tapToFocus && previous.focalSnap)
        }
    }

    private class CarouselStyleState {
        val tick = mutableIntStateOf(0)
        val densityScale = mutableFloatStateOf(2f)
        val preset = mutableStateOf(MaskedCarouselView.Preset.HERO)
        val width = mutableStateOf(100.dp)
        val radius = mutableStateOf(8.dp)
        val shader = mutableStateOf(true)
        val vertical = mutableStateOf(false)
        val circular = mutableStateOf(false)
        val parallax = mutableFloatStateOf(0.5f)
        val tap = mutableStateOf(false)
        val snap = mutableStateOf(false)

        fun mutations(): List<() -> Unit> =
            listOf(
                { densityScale.floatValue = 3f },
                { preset.value = MaskedCarouselView.Preset.MULTI_BROWSE },
                { width.value = 120.dp },
                { radius.value = 14.dp },
                { shader.value = false },
                { vertical.value = true },
                { circular.value = true },
                { parallax.floatValue = 0.25f },
                { tap.value = true },
                { snap.value = true },
            )
    }

    @Test
    fun justifiedGridDpOverloadsSupportStateControllerDefaultsRecompositionAndValidation() {
        withComposeActivity { _, composeView ->
            val adapter = MutableBridgeAdapter(12)
            val state = ShelfStateStore()
            val defaultController = ParchmentJustifiedGridController(ShelfStateStore())
            val explicitController = ParchmentJustifiedGridController(ShelfStateStore())
            val rowHeight = mutableStateOf(0.2.dp)
            val useExplicit = mutableStateOf(false)
            val useStateOverload = mutableStateOf(true)
            val tick = mutableIntStateOf(0)

            composeView.setContent {
                check(tick.intValue >= 0)
                CompositionLocalProvider(LocalDensity provides Density(1f)) {
                    if (useStateOverload.value) {
                        if (useExplicit.value) {
                            ParchmentJustifiedGrid(1L, adapter, rowHeight.value, state, Modifier.fillMaxSize())
                        } else {
                            ParchmentJustifiedGrid(1L, adapter, rowHeight.value, state)
                        }
                    } else if (useExplicit.value) {
                        ParchmentJustifiedGrid(
                            gridId = 2L,
                            adapter = adapter,
                            targetRowHeight = rowHeight.value,
                            controller = explicitController,
                            modifier = Modifier.fillMaxSize(),
                            callbacks = ParchmentItemCallbacks(onItemClick = { _, _ -> }),
                            nestedScroll = ParchmentNestedScroll.DRAG,
                        )
                    } else {
                        ParchmentJustifiedGrid(2L, adapter, rowHeight.value, defaultController)
                    }
                }
            }
            layoutAndPump(composeView)
            tick.intValue = 1
            layoutAndPump(composeView)

            useExplicit.value = true
            rowHeight.value = 110.dp
            layoutAndPump(composeView)

            useStateOverload.value = false
            useExplicit.value = false
            layoutAndPump(composeView)
            assertTrue(defaultController.isAttached)
            assertEquals(110, defaultController.targetRowHeightPx)

            useExplicit.value = true
            rowHeight.value = 140.dp
            layoutAndPump(composeView)
            assertTrue(explicitController.isAttached)
            assertEquals(140, explicitController.targetRowHeightPx)
        }
    }

    @Test
    fun justifiedGridDpRejectsNonPositiveAndNonFiniteHeights() {
        for (invalid in listOf(0.dp, (-12).dp, Float.NaN.dp, Float.POSITIVE_INFINITY.dp)) {
            assertInvalidJustifiedDp(invalid)
        }
    }

    @Test
    fun rememberShelfStateStoreValidatesLimitAndRoundTripsThroughSaveableRegistry() {
        assertComposableThrowsIllegalArgument {
            assertNotNull(rememberShelfStateStore(0))
        }
        withComposeActivity { _, composeView ->
            val registry1 = SaveableStateRegistry(restoredValues = null) { true }
            val maxEntries = mutableIntStateOf(ShelfStateStore.DEFAULT_MAX_SAVED_ENTRIES)
            val tick = mutableIntStateOf(0)
            var captured: ShelfStateStore? = null

            mountSaveableShelf(composeView, registry1, { tick.intValue }, { maxEntries.intValue }) { captured = it }
            val defaultStore = requireNotNull(captured)
            tick.intValue = 1
            layoutAndPump(composeView)
            assertSame(defaultStore, captured)

            // Switch to custom maxSavedEntries = 2, save state, and restore in a fresh composition/registry.
            maxEntries.intValue = 2
            layoutAndPump(composeView)
            val customStore = requireNotNull(captured)
            assertNotSame(defaultStore, customStore)
            val savedMap = registry1.performSave()
            assertFalse(savedMap.isEmpty())

            val registry2 = SaveableStateRegistry(restoredValues = savedMap) { true }
            var restoredStore: ShelfStateStore? = null
            composeView.disposeComposition()
            mountSaveableShelf(composeView, registry2, { 0 }, { 2 }) { restoredStore = it }
            assertNotNull(restoredStore)
            assertNotSame(customStore, restoredStore)
            composeView.disposeComposition()
            composeView.setContent {
                assertNotNull(rememberShelfStateStore())
            }
            layoutAndPump(composeView)
        }
    }

    private fun mountSaveableShelf(
        composeView: androidx.compose.ui.platform.ComposeView,
        registry: SaveableStateRegistry,
        readTick: () -> Int,
        readMaxEntries: () -> Int,
        onStore: (ShelfStateStore) -> Unit,
    ) {
        composeView.setContent {
            check(readTick() >= 0)
            CompositionLocalProvider(LocalSaveableStateRegistry provides registry) {
                onStore(rememberShelfStateStore(readMaxEntries()))
            }
        }
        layoutAndPump(composeView)
    }

    @Test
    fun inspectionModeRendersPreviewPlaceholderForFixedAndMinBoundConstraints() {
        withComposeActivity { _, composeView ->
            val adapter = MutableBridgeAdapter(4)
            val layers = ParallaxLayers(adapter, adapter)
            val state = ShelfStateStore()
            val listController = ParchmentListController(state)
            val parallaxController = ParchmentParallaxController(state)
            val tick = mutableIntStateOf(0)

            composeView.setContent {
                check(tick.intValue >= 0)
                CompositionLocalProvider(LocalInspectionMode provides true) {
                    Box(Modifier.wrapContentSize()) {
                        ParchmentList(1L, adapter, state, Modifier.size(120.dp, 80.dp))
                        ParchmentList(2L, adapter, listController, Modifier.sizeIn(minWidth = 30.dp, minHeight = 20.dp))
                        ParchmentParallax(3L, layers, state, Modifier.size(100.dp, 60.dp))
                        ParchmentParallax(4L, layers, parallaxController)
                    }
                }
            }
            layoutAndPump(composeView)
            tick.intValue = 1
            layoutAndPump(composeView)
            assertFalse(listController.isAttached)
            assertFalse(parallaxController.isAttached)
        }
    }

    private fun assertInvalidJustifiedDp(invalidHeight: Dp) {
        val adapter = MutableBridgeAdapter(2)
        val state = ShelfStateStore()
        assertComposableThrowsIllegalArgument {
            ParchmentJustifiedGrid(1L, adapter, invalidHeight, state)
        }
    }
}
