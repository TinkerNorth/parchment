// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.graphics.Rect
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReusableContent
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ComposeViewContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.allViews
import androidx.core.view.isNotEmpty
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.FoldHingeBounds
import mobi.parchment.widget.adapterview.HapticDetentConfig
import mobi.parchment.widget.adapterview.IncrementalAdapter
import mobi.parchment.widget.adapterview.ItemMotionPolicy
import mobi.parchment.widget.adapterview.ItemMotionPose
import mobi.parchment.widget.adapterview.MaskedCarouselView
import mobi.parchment.widget.adapterview.ParallaxOptions
import mobi.parchment.widget.adapterview.ParallaxView
import mobi.parchment.widget.adapterview.PrependAnchorPolicy
import mobi.parchment.widget.adapterview.ScrollCompletion.Outcome
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.SnapAlignment
import mobi.parchment.widget.adapterview.WorkingRangeSpec
import mobi.parchment.widget.adapterview.gridview.GridView
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

@RunWith(AndroidJUnit4::class)
class ComposeBridgeStabilityAndModernBindingsTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun controllerPropertiesEmitSnapshotUpdatesAcrossAttachConfigAndDetach() =
        onMainScreen { screen ->
            val rows = CollectionRows(4_000L)
            val photos = Photos(rows)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            try {
                verifyGridAndPrefetchSnapshots(screen, rows, scope)
                verifyMasonryAndJustifiedSnapshots(screen, photos, scope)
                verifyCarouselAndParallaxSnapshots(screen, rows, photos, scope)
            } finally {
                scope.cancel()
                screen.setContentView(View(screen))
            }
        }

    @Test
    fun workingRangeSpecAppliesWhenItemPrefetchCountIsZeroAndResetsOnNullOrDisabled() =
        onMainScreen { screen ->
            val rows = CollectionRows(5_000L)
            val controller = ParchmentListController(ShelfStateStore())
            val host = ComposeView(screen)
            host.setContent { ParchmentList(1L, rows, controller, Modifier.fillMaxSize()) }
            screen.setContentView(host, ViewGroup.LayoutParams(240, 320))
            awaitCondition { controller.isAttached }

            val list = requireNotNull(screen.findFirstHostView<ListView<*>>())
            val customSpec = WorkingRangeSpec.Builder().preloadLeadingScreens(2.0f).build()
            controller.prefetchConfig =
                ParchmentHostPrefetchConfig(itemPrefetchCount = 0, workingRangeSpec = customSpec)
            assertEquals(customSpec, list.workingRangeSpec)

            controller.prefetchConfig = ParchmentHostPrefetchConfig.Disabled
            assertEquals(WorkingRangeSpec.DEFAULT, list.workingRangeSpec)

            controller.prefetchConfig =
                ParchmentHostPrefetchConfig(itemPrefetchCount = 0, workingRangeSpec = customSpec)
            assertEquals(customSpec, list.workingRangeSpec)

            controller.prefetchConfig = null
            assertEquals(WorkingRangeSpec.DEFAULT, list.workingRangeSpec)
            screen.setContentView(View(screen))
        }

    @Test
    fun composeRowRecreatesCompositionOnNullContextAndGuardsRemovedChild() =
        onMainScreen { screen ->
            val parent = screen.findViewById<ViewGroup>(android.R.id.content)
            val row = ParchmentComposeRow(screen)
            row.setComposeViewContext(ComposeViewContext(parent))

            var renderedKey = -1L
            row.bindContent(10L) {
                SideEffect { renderedKey = 10L }
            }
            parent.addView(row, 160, 160)
            try {
                awaitFrame()
                assertTrue(row.hasComposition)
                assertEquals(10L, renderedKey)

                row.setComposeViewContext(null)
                awaitFrame()
                assertTrue("Clearing context on attached bound row must recreate composition", row.hasComposition)
                assertEquals(10L, renderedKey)

                val child = row.getChildAt(0) as ComposeView
                row.removeView(child)
                assertFalse(row.hasComposition)

                row.setComposeViewContext(ComposeViewContext(parent))
                row.bindContent(20L) {
                    SideEffect { renderedKey = 20L }
                }
                awaitFrame()
                assertFalse("Removed composeView must not recreate composition", row.hasComposition)
                assertEquals(10L, renderedKey)
            } finally {
                parent.removeView(row)
                row.onRowReleased()
            }
        }

    @Test
    fun detachDoesNotHijackAlreadyCompletedPostedScrollOutcome() =
        onMainScreen { screen ->
            val rows = CollectionRows(6_000L)
            val controller = ParchmentListController(ShelfStateStore())
            val host = ComposeView(screen)
            host.setContent {
                ParchmentList(1L, rows, controller, Modifier.fillMaxSize())
            }
            screen.setContentView(host, ViewGroup.LayoutParams(240, 320))
            awaitCondition {
                val list = screen.findFirstHostView<ListView<*>>()
                controller.isAttached && list != null && list.isNotEmpty() && !list.isLayoutRequested
            }

            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            try {
                // Position 0 is already at rest so AdapterAnimator immediately posts Outcome.COMPLETED.
                val scroll = scope.async { controller.smoothScrollToPosition(0) }
                // Detach on the same main turn before DeliverCompletion drains from the looper.
                screen.setContentView(View(screen))
                host.disposeComposition()
                assertFalse(controller.isAttached)
                val outcome = withTimeout(8_000L) { scroll.await() }
                assertEquals(Outcome.COMPLETED, outcome)
                assertFalse(controller.isAttached)
            } finally {
                scope.cancel()
                screen.setContentView(View(screen))
            }
        }

    @Test
    fun modernHostShelfCarouselDensityAndBoundedShelfStateBindingsWorkEndToEnd() =
        onMainScreen { screen ->
            verifyHostModernFeaturePersistenceAndReset(screen)
            verifyShelfParityAndCarouselFocalFeatures(screen)
            verifyDensityCarouselStyleExtensions(screen)
            verifyBoundedShelfStateStoreRoundTrip(screen)
            screen.setContentView(View(screen))
        }

    @Test
    fun parallaxSyncsCheckedStateOnNonStableFallbackAndResetsMotionEnabled() =
        onMainScreen { screen ->
            val bg = CollectionRows(7_000L)
            val stableFg = CollectionRows(7_100L)
            val unstableFg = UnstableRows(10)
            val foreground = mutableStateOf<BaseAdapter>(stableFg)
            val motionEnabled = mutableStateOf(false)
            val callbacks = mutableStateOf(ParchmentItemCallbacks(multiSelectEnabled = true))
            val reuseKey = mutableIntStateOf(0)
            val controller = ParchmentParallaxController(ShelfStateStore())
            val host = ComposeView(screen)
            host.setContent {
                ReusableContent(reuseKey.intValue) {
                    val fg = foreground.value
                    val motion = motionEnabled.value
                    val layers =
                        remember(fg, motion) {
                            ParallaxLayers(
                                background = bg,
                                foreground = fg,
                                options = ParallaxOptions.DEFAULT,
                                motionEnabled = motion,
                            )
                        }
                    ParchmentParallax(
                        pairId = reuseKey.intValue.toLong() + 1L,
                        layers = layers,
                        controller = controller,
                        modifier = Modifier.fillMaxSize(),
                        callbacks = callbacks.value,
                    )
                }
            }
            screen.setContentView(host, ViewGroup.LayoutParams(240, 320))
            awaitCondition { controller.isAttached }

            controller.setItemChecked(1, true)
            assertEquals(listOf(stableFg.getItemId(1)), controller.checkedItemIds)

            callbacks.value = ParchmentItemCallbacks.None
            foreground.value = unstableFg
            awaitCondition { controller.checkedItemIds.isEmpty() }
            assertFalse(controller.isItemChecked(1))

            motionEnabled.value = true
            reuseKey.intValue = 1
            awaitFrame()
            assertNotNull(screen.findFirstHostView<ParallaxView>())
            screen.setContentView(View(screen))
        }

    @Test
    fun atomicAttachAndUpdateCallbacksRollbackOnMultiSelectFailure() =
        onMainScreen { screen ->
            val unstable = UnstableRows(8)
            val controller = ParchmentListController(ShelfStateStore())
            val host = ComposeView(screen)
            host.setContent {
                ParchmentList(
                    listId = 9L,
                    adapter = unstable,
                    controller = controller,
                    modifier = Modifier.fillMaxSize(),
                    callbacks = ParchmentItemCallbacks(multiSelectEnabled = true),
                )
            }
            assertThrows(IllegalArgumentException::class.java) {
                screen.setContentView(host, ViewGroup.LayoutParams(240, 320))
            }
            assertFalse("Failed attach must roll back controller state", controller.isAttached)
            host.disposeComposition()

            val bg = CollectionRows(7_200L)
            val parallaxController = ParchmentParallaxController(ShelfStateStore())
            val unstableLayers = ParallaxLayers(bg, unstable, ParallaxOptions.DEFAULT, motionEnabled = false)
            val parallaxHost = ComposeView(screen)
            parallaxHost.setContent {
                ParchmentParallax(
                    pairId = 10L,
                    layers = unstableLayers,
                    controller = parallaxController,
                    modifier = Modifier.fillMaxSize(),
                    callbacks = ParchmentItemCallbacks(multiSelectEnabled = true),
                )
            }
            assertThrows(IllegalArgumentException::class.java) {
                screen.setContentView(parallaxHost, ViewGroup.LayoutParams(240, 320))
            }
            assertFalse("Failed parallax attachStage must roll back cleanly", parallaxController.isAttached)
            parallaxHost.disposeComposition()
            screen.setContentView(View(screen))
        }

    private suspend fun verifyGridAndPrefetchSnapshots(
        screen: ShelfConsumerActivity,
        rows: CollectionRows,
        scope: CoroutineScope,
    ) {
        val gridController = ParchmentGridController(ShelfStateStore())
        val observedLanes = mutableListOf<Int>()
        val observedPrefetch = mutableListOf<ParchmentHostPrefetchConfig?>()
        val lanesJob = scope.launch { snapshotFlow { gridController.resolvedLaneCount }.collect(observedLanes::add) }
        val prefetchJob = scope.launch { snapshotFlow { gridController.prefetchConfig }.collect(observedPrefetch::add) }
        try {
            val mounted = mutableStateOf(true)
            val host = ComposeView(screen)
            host.setContent {
                if (mounted.value) {
                    ParchmentGrid(1L, rows, 2, gridController, Modifier.fillMaxSize())
                }
            }
            screen.setContentView(host, ViewGroup.LayoutParams(240, 320))
            awaitCondition { gridController.isAttached && 2 in observedLanes }

            gridController.minLaneSizePx = 60
            awaitCondition { 4 in observedLanes }

            val config = ParchmentHostPrefetchConfig(itemPrefetchCount = 1)
            gridController.prefetchConfig = config
            awaitCondition { config in observedPrefetch }

            mounted.value = false
            awaitCondition { !gridController.isAttached && observedLanes.lastOrNull() == 0 }
        } finally {
            lanesJob.cancel()
            prefetchJob.cancel()
        }
    }

    private suspend fun verifyMasonryAndJustifiedSnapshots(
        screen: ShelfConsumerActivity,
        photos: Photos,
        scope: CoroutineScope,
    ) {
        val masonryController = ParchmentMasonryGridController(ShelfStateStore())
        val masonryCols = mutableIntStateOf(2)
        val observedMasonry = mutableListOf<Int>()
        val masonryJob = scope.launch { snapshotFlow { masonryController.laneCount }.collect(observedMasonry::add) }
        try {
            val host = ComposeView(screen)
            host.setContent {
                ParchmentMasonryGrid(2L, photos, masonryCols.intValue, masonryController, Modifier.fillMaxSize())
            }
            screen.setContentView(host, ViewGroup.LayoutParams(240, 320))
            awaitCondition { 2 in observedMasonry }
            masonryCols.intValue = 3
            awaitCondition { 3 in observedMasonry }
        } finally {
            masonryJob.cancel()
        }

        val justifiedController = ParchmentJustifiedGridController(ShelfStateStore())
        val rowHeight = mutableIntStateOf(80)
        val observedHeight = mutableListOf<Int>()
        val justifiedJob =
            scope.launch { snapshotFlow { justifiedController.targetRowHeightPx }.collect(observedHeight::add) }
        try {
            val host = ComposeView(screen)
            host.setContent {
                ParchmentJustifiedGrid(3L, photos, rowHeight.intValue, justifiedController, Modifier.fillMaxSize())
            }
            screen.setContentView(host, ViewGroup.LayoutParams(240, 320))
            awaitCondition { 80 in observedHeight }
            rowHeight.intValue = 112
            awaitCondition { 112 in observedHeight }
        } finally {
            justifiedJob.cancel()
        }
    }

    private suspend fun verifyCarouselAndParallaxSnapshots(
        screen: ShelfConsumerActivity,
        rows: CollectionRows,
        photos: Photos,
        scope: CoroutineScope,
    ) {
        val carouselController = ParchmentCarouselController(ShelfStateStore())
        val observedFocal = mutableListOf<Int>()
        val focalJob =
            scope.launch { snapshotFlow { carouselController.currentFocalPosition }.collect(observedFocal::add) }
        try {
            val style = CarouselStyle(MaskedCarouselView.Preset.HERO, 120, focalSnap = true)
            val host = ComposeView(screen)
            host.setContent { ParchmentCarousel(4L, photos, style, carouselController, Modifier.fillMaxSize()) }
            screen.setContentView(host, ViewGroup.LayoutParams(360, 200))
            awaitCondition { carouselController.isAttached && 0 in observedFocal }
            assertEquals(0, carouselController.currentFocalPosition)
            assertTrue(carouselController.focalOffsetForPosition(1) >= 0)
        } finally {
            focalJob.cancel()
        }

        val parallaxController = ParchmentParallaxController(ShelfStateStore())
        val observedHw = mutableListOf<Boolean>()
        val parallaxJob =
            scope.launch {
                snapshotFlow { parallaxController.isHardwareBackgroundPlaneActive }.collect(observedHw::add)
            }
        try {
            val layers = ParallaxLayers(rows, rows, ParallaxOptions.DEFAULT, motionEnabled = false)
            val host = ComposeView(screen)
            host.setContent { ParchmentParallax(5L, layers, parallaxController, Modifier.fillMaxSize()) }
            screen.setContentView(host, ViewGroup.LayoutParams(240, 320))
            awaitCondition { parallaxController.isAttached }
            assertFalse(parallaxController.isHardwareBackgroundPlaneActive)
        } finally {
            parallaxJob.cancel()
        }
    }

    private suspend fun verifyHostModernFeaturePersistenceAndReset(screen: ShelfConsumerActivity) {
        val rows = CollectionRows(8_000L)
        val policy = RecordingMotionPolicy()
        val haptics = HapticDetentConfig.defaults()
        val hinge = FoldHingeBounds(Rect(110, 0, 130, 320), true, true)

        val configured =
            ParchmentGridController(ShelfStateStore()).apply {
                itemMotionPolicy = policy
                hapticDetentConfig = haptics
                prependAnchorPolicy = PrependAnchorPolicy.PIN_TOP_IF_AT_TOP
                foldHingeBounds = hinge
            }
        val fresh = ParchmentGridController(ShelfStateStore())
        val activeController = mutableStateOf(configured)
        val reuseKey = mutableIntStateOf(0)
        var renderedPolicy: ItemMotionPolicy? = null
        val host = ComposeView(screen)
        host.setContent {
            val currentPolicy = activeController.value.itemMotionPolicy
            SideEffect { renderedPolicy = currentPolicy }
            ReusableContent(reuseKey.intValue) {
                ParchmentGrid(
                    gridId = reuseKey.intValue.toLong() + 1L,
                    adapter = rows,
                    columns = 2,
                    controller = activeController.value,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        screen.setContentView(host, ViewGroup.LayoutParams(240, 320))
        awaitCondition { configured.isAttached && renderedPolicy === policy }

        val grid = requireNotNull(screen.findFirstHostView<GridView<*>>())
        assertSame(policy, grid.itemMotionPolicy)
        assertEquals(haptics, grid.hapticDetentConfig)
        assertEquals(PrependAnchorPolicy.PIN_TOP_IF_AT_TOP, grid.prependAnchorPolicy)
        assertEquals(hinge, grid.foldHingeBounds)
        configured.refreshItemMotion()

        val replacement = RecordingMotionPolicy()
        configured.itemMotionPolicy = replacement
        assertSame(replacement, grid.itemMotionPolicy)
        awaitCondition { renderedPolicy === replacement }

        activeController.value = fresh
        reuseKey.intValue = 1
        awaitCondition { fresh.isAttached && renderedPolicy == null }
        assertNull(grid.itemMotionPolicy)
        assertNull(grid.hapticDetentConfig)
        assertEquals(PrependAnchorPolicy.DEFAULT, grid.prependAnchorPolicy)
        assertNull(grid.foldHingeBounds)

        activeController.value = configured
        reuseKey.intValue = 2
        awaitCondition { configured.isAttached && renderedPolicy === replacement }
        assertSame(replacement, grid.itemMotionPolicy)
        assertEquals(haptics, grid.hapticDetentConfig)
        assertEquals(PrependAnchorPolicy.PIN_TOP_IF_AT_TOP, grid.prependAnchorPolicy)
        assertEquals(hinge, grid.foldHingeBounds)
    }

    private suspend fun verifyShelfParityAndCarouselFocalFeatures(screen: ShelfConsumerActivity) {
        val rows = AppendableShelfRows(12)
        val shelfController = ParchmentShelfController(ShelfStateStore())
        assertThrows(IllegalArgumentException::class.java) { shelfController.followTailThresholdPx = -1 }
        assertNull(shelfController.smoothScrollToItemId(1L))
        shelfController.followTailThresholdPx = 48
        shelfController.snapAlignment = SnapAlignment(0.0, 0.0)

        val host = ComposeView(screen)
        host.setContent { ParchmentShelf(1L, rows, shelfController, Modifier.fillMaxSize()) }
        screen.setContentView(host, ViewGroup.LayoutParams(240, 120))
        awaitCondition { shelfController.isAttached && shelfController.itemCount == 12 }

        assertEquals(Outcome.COMPLETED, shelfController.smoothScrollToItemId(rows.getItemId(6)))
        shelfController.followTailThresholdPx = null
        shelfController.snapAlignment = null

        val photos = Photos(CollectionRows(9_000L))
        val carouselController = ParchmentCarouselController(ShelfStateStore())
        assertEquals(AbstractAdapterView.INVALID_POSITION, carouselController.currentFocalPosition)
        assertEquals(0L, carouselController.focalOffsetForPosition(2))
        val focalStyle = CarouselStyle(MaskedCarouselView.Preset.HERO, 140, focalSnap = true)
        val mounted = mutableStateOf(true)
        val carouselHost = ComposeView(screen)
        carouselHost.setContent {
            if (mounted.value) {
                ParchmentCarousel(2L, photos, focalStyle, carouselController, Modifier.fillMaxSize())
            }
        }
        screen.setContentView(carouselHost, ViewGroup.LayoutParams(360, 180))
        awaitCondition { carouselController.isAttached }
        val carousel = carouselHost.allViews.filterIsInstance<MaskedCarouselView<*>>().single()
        assertTrue(carousel.isFocalSnapEnabled)
        mounted.value = false
        awaitCondition { !carouselController.isAttached }
        assertFalse(carousel.isFocalSnapEnabled)
        assertEquals(AbstractAdapterView.INVALID_POSITION, carouselController.currentFocalPosition)
    }

    private suspend fun verifyDensityCarouselStyleExtensions(screen: ShelfConsumerActivity) {
        val extended =
            Density(2f).carouselStyle(
                preset = MaskedCarouselView.Preset.CENTERED_HERO,
                preferredCardWidth = 100.dp,
                cornerRadius = 8.dp,
                hardwareShaderMasking = false,
                isVertical = true,
                isCircular = true,
                itemMaskParallaxFactor = 0.25f,
                tapToFocus = true,
                focalSnap = true,
            )
        assertEquals(200, extended.preferredCardWidthPx)
        assertEquals(16f, extended.cornerRadiusPx, 0.001f)
        assertFalse(extended.hardwareShaderMasking)
        assertTrue(extended.isVertical)
        assertTrue(extended.isCircular)
        assertEquals(0.25f, extended.itemMaskParallaxFactor, 0.001f)
        assertTrue(extended.tapToFocus)
        assertTrue(extended.focalSnap)

        var rememberedStyle: CarouselStyle? = null
        val host = ComposeView(screen)
        host.setContent {
            CompositionLocalProvider(LocalDensity provides Density(2f)) {
                rememberedStyle =
                    rememberCarouselStyle(
                        preset = MaskedCarouselView.Preset.HERO,
                        preferredCardWidth = 120.dp,
                        cornerRadius = 6.dp,
                        isCircular = true,
                        tapToFocus = true,
                        focalSnap = true,
                    )
            }
        }
        screen.setContentView(host, ViewGroup.LayoutParams(240, 240))
        awaitFrame()
        assertTrue(requireNotNull(rememberedStyle).focalSnap)
        assertTrue(requireNotNull(rememberedStyle).tapToFocus)
        assertTrue(requireNotNull(rememberedStyle).isCircular)
        host.disposeComposition()
    }

    private suspend fun verifyBoundedShelfStateStoreRoundTrip(screen: ShelfConsumerActivity) {
        var firstStore: ShelfStateStore? = null
        val registry1 = SaveableStateRegistry(restoredValues = null, canBeSaved = { it is Bundle })
        val host1 = ComposeView(screen)
        host1.setContent {
            CompositionLocalProvider(LocalSaveableStateRegistry provides registry1) {
                firstStore = rememberShelfStateStore(maxSavedEntries = 4)
            }
        }
        screen.setContentView(host1, ViewGroup.LayoutParams(240, 240))
        awaitFrame()
        assertEquals(4, requireNotNull(firstStore).maxSavedEntries)

        val saved = registry1.performSave()
        host1.disposeComposition()

        var restoredStore: ShelfStateStore? = null
        val registry2 = SaveableStateRegistry(restoredValues = saved, canBeSaved = { it is Bundle })
        val host2 = ComposeView(screen)
        host2.setContent {
            CompositionLocalProvider(LocalSaveableStateRegistry provides registry2) {
                restoredStore = rememberShelfStateStore(maxSavedEntries = 4)
            }
        }
        screen.setContentView(host2, ViewGroup.LayoutParams(240, 240))
        awaitFrame()
        assertEquals(4, requireNotNull(restoredStore).maxSavedEntries)
        host2.disposeComposition()
    }

    private fun onMainScreen(block: suspend (ShelfConsumerActivity) -> Unit) {
        val screen =
            runBlocking {
                suspendCoroutine<ShelfConsumerActivity> { activity.scenario.onActivity(it::resume) }
            }
        runBlocking(Dispatchers.Main) {
            withTimeout(12_000L) {
                block(screen)
            }
        }
    }

    private suspend fun awaitCondition(predicate: () -> Boolean) {
        withTimeout(8_000L) {
            while (!predicate()) awaitFrame()
        }
    }

    private class RecordingMotionPolicy : ItemMotionPolicy {
        override fun apply(
            itemView: View,
            pose: ItemMotionPose,
        ) {
            itemView.alpha = 1f
        }

        override fun reset(itemView: View) {
            ItemMotionPolicy.resetTransformProperties(itemView)
        }
    }

    private class UnstableRows(
        private val count: Int,
    ) : BaseAdapter() {
        override fun getCount(): Int = count

        override fun hasStableIds(): Boolean = false

        override fun getItem(position: Int): Int = position

        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(
            position: Int,
            convertView: View?,
            parent: ViewGroup,
        ): View = convertView ?: FrameLayout(parent.context).apply { layoutParams = ViewGroup.LayoutParams(240, 80) }
    }

    private class AppendableShelfRows(
        private var size: Int,
    ) : IncrementalAdapter() {
        override fun getCount(): Int = size

        override fun hasStableIds(): Boolean = true

        override fun getItem(position: Int): Long = position.toLong()

        override fun getItemId(position: Int): Long = 100L + position

        override fun getView(
            position: Int,
            convertView: View?,
            parent: ViewGroup,
        ): View = convertView ?: View(parent.context).apply { layoutParams = ViewGroup.LayoutParams(80, 120) }
    }
}
