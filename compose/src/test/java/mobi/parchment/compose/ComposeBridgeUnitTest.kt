// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.graphics.Rect
import android.os.Looper
import android.util.SparseArray
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.core.util.size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.IncrementalAdapter
import mobi.parchment.widget.adapterview.MaskedCarouselView
import mobi.parchment.widget.adapterview.OnActivePlaybackItemListener
import mobi.parchment.widget.adapterview.ParallaxOptions
import mobi.parchment.widget.adapterview.PlaybackFocusConfig
import mobi.parchment.widget.adapterview.PrependAnchorPolicy
import mobi.parchment.widget.adapterview.ScrollState
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.SnapAlignment
import mobi.parchment.widget.adapterview.ViewportState
import mobi.parchment.widget.adapterview.WorkingRangeSpec
import mobi.parchment.widget.adapterview.gridview.GridSpanSizeLookup
import mobi.parchment.widget.adapterview.listview.ListView
import mobi.parchment.widget.foldable.FoldHingeBounds
import mobi.parchment.widget.haptics.HapticDetentConfig
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35, 36])
internal class ComposeBridgeUnitTest {
    @After
    fun drainMainLooper() {
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun carouselStyleCoversAllFivePresetsValidationFlagsAndNonDataValueSemantics() {
        val presets = MaskedCarouselView.Preset.entries
        assertEquals(5, presets.size)
        for (preset in presets) {
            val style = CarouselStyle(preset = preset, preferredCardWidthPx = 220)
            assertEquals(preset, style.preset)
            assertEquals(220, style.preferredCardWidthPx)
            assertEquals(0f, style.cornerRadiusPx, 0.0001f)
            assertTrue(style.hardwareShaderMasking)
            assertFalse(style.isVertical)
            assertFalse(style.isCircular)
            assertEquals(0.5f, style.itemMaskParallaxFactor, 0.0001f)
            assertFalse(style.tapToFocus)
            assertFalse(style.focalSnap)
        }

        val fullA =
            CarouselStyle(
                preset = MaskedCarouselView.Preset.CENTERED_HERO,
                preferredCardWidthPx = 280,
                cornerRadiusPx = 20f,
                hardwareShaderMasking = false,
                isVertical = true,
                isCircular = true,
                itemMaskParallaxFactor = 0f,
                tapToFocus = true,
                focalSnap = true,
            )
        val fullB = fullA.copy()
        val fullC = fullA.copy(itemMaskParallaxFactor = 1f)
        assertEquals(fullA, fullB)
        assertEquals(fullA.hashCode(), fullB.hashCode())
        assertNotEquals(fullA, fullC)
        assertTrue(fullA.toString().startsWith("CarouselStyle("))
        assertFalse(
            "CarouselStyle must be a non-data class without component1()",
            CarouselStyle::class.java.declaredMethods.any { it.name == "component1" },
        )
        assertTrue(fullA.isCircular)
        assertTrue(fullA.tapToFocus)
        assertTrue(fullA.focalSnap)
        assertTrue(fullA.isVertical)
        assertEquals(1f, fullC.itemMaskParallaxFactor, 0.0001f)
        verifyInvalidCarouselStyles()
    }

    private fun verifyInvalidCarouselStyles() {
        assertInvalidCarouselStyle { CarouselStyle(MaskedCarouselView.Preset.HERO, preferredCardWidthPx = 0) }
        assertInvalidCarouselStyle { CarouselStyle(MaskedCarouselView.Preset.HERO, preferredCardWidthPx = -10) }
        assertInvalidCarouselStyle { CarouselStyle(MaskedCarouselView.Preset.HERO, 200, cornerRadiusPx = -1f) }
        assertInvalidCarouselStyle { CarouselStyle(MaskedCarouselView.Preset.HERO, 200, cornerRadiusPx = Float.NaN) }
        assertInvalidCarouselStyle {
            CarouselStyle(MaskedCarouselView.Preset.HERO, 200, cornerRadiusPx = Float.POSITIVE_INFINITY)
        }
        assertInvalidCarouselStyle {
            CarouselStyle(MaskedCarouselView.Preset.HERO, 200, itemMaskParallaxFactor = -0.01f)
        }
        assertInvalidCarouselStyle {
            CarouselStyle(MaskedCarouselView.Preset.HERO, 200, itemMaskParallaxFactor = 1.01f)
        }
        assertInvalidCarouselStyle {
            CarouselStyle(MaskedCarouselView.Preset.HERO, 200, itemMaskParallaxFactor = Float.NaN)
        }
        assertInvalidCarouselStyle {
            CarouselStyle(MaskedCarouselView.Preset.HERO, 200, itemMaskParallaxFactor = Float.POSITIVE_INFINITY)
        }
    }

    @Test
    fun parallaxLayersComparesAdaptersByReferenceIdentityAndOptionsByValue() {
        val bgA = BridgeTestAdapter(4)
        val bgB = BridgeTestAdapter(4)
        val fgA = BridgeTestAdapter(8)
        val fgB = BridgeTestAdapter(8)

        val base = ParallaxLayers(background = bgA, foreground = fgA)
        assertSame(bgA, base.background)
        assertSame(fgA, base.foreground)
        assertEquals(ParallaxOptions.DEFAULT, base.options)
        assertTrue(base.motionEnabled)
        assertFalse(base.hardwareBackgroundPlane)
        assertTrue(base.toString().startsWith("ParallaxLayers("))

        val sameRefs = ParallaxLayers(bgA, fgA, ParallaxOptions.DEFAULT, motionEnabled = true, false)
        assertEquals(base, sameRefs)
        assertEquals(base.hashCode(), sameRefs.hashCode())

        assertNotEquals(base, ParallaxLayers(bgB, fgA))
        assertNotEquals(base, ParallaxLayers(bgA, fgB))
        assertNotEquals(base, ParallaxLayers(bgA, fgA, motionEnabled = false))
        assertNotEquals(base, ParallaxLayers(bgA, fgA, hardwareBackgroundPlane = true))
        val smooth = ParallaxOptions.Builder().curve(ParallaxOptions.Curve.SMOOTHSTEP).build()
        assertNotEquals(base, ParallaxLayers(bgA, fgA, options = smooth))
    }

    @Test
    fun nestedScrollPrefetchConfigAndItemCallbacksContractsHold() {
        assertEquals(
            listOf(ParchmentNestedScroll.NONE, ParchmentNestedScroll.DRAG, ParchmentNestedScroll.DRAG_AND_FLING),
            ParchmentNestedScroll.entries,
        )
        assertEquals(ParchmentNestedScroll.DRAG_AND_FLING, ParchmentNestedScroll.valueOf("DRAG_AND_FLING"))

        assertEquals(0, ParchmentHostPrefetchConfig.Disabled.itemPrefetchCount)
        assertEquals(WorkingRangeSpec.DEFAULT, ParchmentHostPrefetchConfig.Disabled.workingRangeSpec)
        val spec = WorkingRangeSpec.Builder().preloadLeadingScreens(2f).build()
        val prefetchA = ParchmentHostPrefetchConfig(itemPrefetchCount = 2, workingRangeSpec = spec)
        val prefetchB = ParchmentHostPrefetchConfig(itemPrefetchCount = 2, workingRangeSpec = spec)
        assertEquals(prefetchA, prefetchB)
        assertEquals(prefetchA.hashCode(), prefetchB.hashCode())
        assertTrue(prefetchA.toString().startsWith("ParchmentHostPrefetchConfig("))
        assertNotEquals(prefetchA, ParchmentHostPrefetchConfig.Disabled)
        assertNotNull(assertThrows(IllegalArgumentException::class.java) { ParchmentHostPrefetchConfig(-1) })
        assertNotNull(assertThrows(IllegalArgumentException::class.java) { ParchmentHostPrefetchConfig(3) })

        assertEquals(ParchmentItemCallbacks.None, ParchmentItemCallbacks())
        val onClick: (Int, Long) -> Unit = { _, _ -> }
        val onLong: (Int, Long) -> Boolean = { _, _ -> true }
        val onChecked: (LongArray) -> Unit = { _ -> }
        val cbA = ParchmentItemCallbacks(onClick, onLong, multiSelectEnabled = true, onChecked)
        val cbB = ParchmentItemCallbacks(onClick, onLong, multiSelectEnabled = true, onChecked)
        assertEquals(cbA, cbB)
        assertEquals(cbA.hashCode(), cbB.hashCode())
        assertTrue(cbA.toString().startsWith("ParchmentItemCallbacks("))
        assertNotEquals(cbA, ParchmentItemCallbacks.None)
    }

    @Test
    fun specializedHostControllersProvideSafeDetachedDefaultsPropertiesAndValidation() {
        val store = ShelfStateStore()
        val shelf = ParchmentShelfController(store)
        val list = ParchmentListController(store)
        val grid = ParchmentGridController(store)
        val masonry = ParchmentMasonryGridController(store)
        val justified = ParchmentJustifiedGridController(store)
        val carousel = ParchmentCarouselController(store)
        val parallax = ParchmentParallaxController(store)
        val pattern = ParchmentPatternGridController(store)

        val allControllers: List<ParchmentHostController> =
            listOf(shelf, list, grid, masonry, justified, carousel, parallax, pattern)
        for (controller in allControllers) {
            verifyDetachedHostController(controller, store)
        }
        verifyDetachedListAndGridControllers(list, grid)

        // Remaining specialized controller detached defaults.
        assertEquals(0, masonry.laneCount)
        assertEquals(0, justified.targetRowHeightPx)
        assertFalse(carousel.isHardwareShaderMaskingActive)
        assertEquals(0L, carousel.focalOffsetForPosition(0))
        assertFalse(parallax.isHardwareBackgroundPlaneActive)
        parallax.snapAlignment = SnapAlignment.START
        assertEquals(SnapAlignment.START, parallax.snapAlignment)
        parallax.useLogicalDirection = true
        assertTrue(parallax.useLogicalDirection)
        assertNull(runBlocking(Dispatchers.Main.immediate) { parallax.smoothScrollToItemId(10L) })
        pattern.snapAlignment = SnapAlignment.CENTER
        assertEquals(SnapAlignment.CENTER, pattern.snapAlignment)
        pattern.snapAlignment = null
        assertNull(pattern.snapAlignment)
        pattern.useLogicalDirection = true
        assertTrue(pattern.useLogicalDirection)
        assertNull(runBlocking(Dispatchers.Main.immediate) { pattern.smoothScrollToItemId(10L) })
    }

    private fun verifyDetachedListAndGridControllers(
        list: ParchmentListController,
        grid: ParchmentGridController,
    ) {
        list.followTailThresholdPx = 0
        assertEquals(0, list.followTailThresholdPx)
        list.followTailThresholdPx = 48
        assertEquals(48, list.followTailThresholdPx)
        list.followTailThresholdPx = null
        assertNull(list.followTailThresholdPx)
        list.snapAlignment = SnapAlignment.CENTER
        assertEquals(SnapAlignment.CENTER, list.snapAlignment)
        list.snapAlignment = null
        assertNull(list.snapAlignment)
        list.useLogicalDirection = true
        assertTrue(list.useLogicalDirection)
        list.useLogicalDirection = false
        assertFalse(list.useLogicalDirection)
        assertNotNull(assertThrows(IllegalArgumentException::class.java) { list.followTailThresholdPx = -1 })
        assertNull(runBlocking(Dispatchers.Main.immediate) { list.smoothScrollToItemId(10L) })

        assertEquals(0, grid.resolvedLaneCount)
        grid.minLaneSizePx = 120
        assertEquals(120, grid.minLaneSizePx)
        grid.minLaneSizePx = null
        assertNull(grid.minLaneSizePx)
        val lookup = GridSpanSizeLookup { _, _ -> 1 }
        grid.spanSizeLookup = lookup
        assertSame(lookup, grid.spanSizeLookup)
        grid.spanSizeLookup = null
        assertNull(grid.spanSizeLookup)
        grid.snapAlignment = SnapAlignment.CENTER
        assertEquals(SnapAlignment.CENTER, grid.snapAlignment)
        grid.useLogicalDirection = true
        assertTrue(grid.useLogicalDirection)
        assertNotNull(assertThrows(IllegalArgumentException::class.java) { grid.minLaneSizePx = 0 })
        assertNotNull(assertThrows(IllegalArgumentException::class.java) { grid.minLaneSizePx = -16 })
        assertNull(runBlocking(Dispatchers.Main.immediate) { grid.smoothScrollToItemId(10L) })
    }

    @Test
    fun playbackFocusHandleSupportsDetachedRegistrationAutoRebindingAndClose() {
        val activityController = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val composeView = ComposeView(activityController.get())
        val controller = ParchmentListController(ShelfStateStore())
        val adapter = BridgeTestAdapter(10)
        val visible = mutableStateOf(true)
        val handle =
            controller.observePlaybackFocus(
                config = PlaybackFocusConfig.Builder().dwellMillis(0L).build(),
                listener = OnActivePlaybackItemListener { _, _, _, _, _ -> },
            )
        try {
            assertFalse(handle.isClosed)
            assertEquals(AbstractAdapterView.INVALID_POSITION, handle.activePosition)
            assertEquals(AbstractAdapterView.INVALID_ROW_ID, handle.activeStableId)
            handle.evaluateNow()

            activityController.get().setContentView(composeView)
            composeView.setContent {
                if (visible.value) {
                    ParchmentList(
                        listId = 7L,
                        adapter = adapter,
                        controller = controller,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            measureAndLayout(composeView, 360, 480)
            assertTrue(controller.isAttached)
            assertNotNull(findFirstView(composeView, ListView::class.java))
            assertEquals(View.NO_ID, requireNotNull(findFirstView(composeView, ListView::class.java)).id)
            assertFalse(requireNotNull(findFirstView(composeView, ListView::class.java)).isSaveEnabled)

            handle.evaluateNow()
            assertFalse(handle.isClosed)

            // Detach and reattach host; handle remains open and rebinds cleanly.
            visible.value = false
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse(controller.isAttached)
            assertEquals(AbstractAdapterView.INVALID_POSITION, handle.activePosition)

            visible.value = true
            measureAndLayout(composeView, 360, 480)
            assertTrue(controller.isAttached)
            handle.evaluateNow()
            assertFalse(handle.isClosed)

            handle.close()
            assertTrue(handle.isClosed)
            assertEquals(AbstractAdapterView.INVALID_POSITION, handle.activePosition)
            handle.close()
        } finally {
            handle.close()
            composeView.disposeComposition()
            activityController.close()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun composeRowUsesNoStaticIdsAndOptsOutOfHierarchyStateSaving() {
        val activityController = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val row = ParchmentComposeRow(activityController.get())
            assertEquals(View.NO_ID, row.id)
            assertFalse(row.isSaveEnabled)
            assertEquals(1, row.childCount)
            val inner = row.getChildAt(0)
            assertEquals(View.NO_ID, inner.id)
            assertFalse(inner.isSaveEnabled)

            val saved = SparseArray<android.os.Parcelable>()
            row.saveHierarchyState(saved)
            assertEquals(0, saved.size)
            row.restoreHierarchyState(saved)
        } finally {
            activityController.close()
        }
    }

    @Test
    fun attachedComposeCarouselAppliesFullStyleAndResetsCleanlyOnDispose() {
        val activityController = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val composeView = ComposeView(activityController.get())
        val controller = ParchmentCarouselController(ShelfStateStore())
        val adapter = BridgeTestAdapter(6)
        val style =
            CarouselStyle(
                preset = MaskedCarouselView.Preset.CENTERED_HERO,
                preferredCardWidthPx = 240,
                cornerRadiusPx = 16f,
                hardwareShaderMasking = false,
                isVertical = false,
                isCircular = true,
                itemMaskParallaxFactor = 0.25f,
                tapToFocus = true,
                focalSnap = true,
            )
        val visible = mutableStateOf(true)
        try {
            activityController.get().setContentView(composeView)
            composeView.setContent {
                if (visible.value) {
                    ParchmentCarousel(
                        carouselId = 42L,
                        adapter = adapter,
                        style = style,
                        controller = controller,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            measureAndLayout(composeView, 480, 320)

            assertTrue("Controller must attach after composition", controller.isAttached)
            val nativeCarousel = findFirstView(composeView, MaskedCarouselView::class.java)
            assertNotNull("Expected MaskedCarouselView inside ComposeView", nativeCarousel)
            val carousel = requireNotNull(nativeCarousel)
            assertEquals(View.NO_ID, carousel.id)
            assertFalse(carousel.isSaveEnabled)
            assertEquals(MaskedCarouselView.Preset.CENTERED_HERO, carousel.preset)
            assertEquals(240, carousel.preferredCardWidth)
            assertEquals(16f, carousel.cardCornerRadius, 0.001f)
            assertFalse(carousel.isHardwareShaderMaskingEnabled)
            assertTrue(carousel.isCircularScroll)
            assertEquals(0.25f, carousel.itemMaskParallaxFactor, 0.001f)
            assertTrue(carousel.isTapToFocusEnabled)
            assertTrue(carousel.isFocalSnapEnabled)
            assertEquals(6, controller.itemCount)

            visible.value = false
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse("Controller must detach cleanly when leaving composition", controller.isAttached)
            assertEquals(ViewportState.EMPTY, controller.viewport)
            assertEquals(0, controller.itemCount)
        } finally {
            composeView.disposeComposition()
            activityController.close()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun verifyDetachedHostController(
        controller: ParchmentHostController,
        expectedStore: ShelfStateStore,
    ) {
        assertSame(expectedStore, controller.state)
        assertFalse(controller.isAttached)
        assertEquals(ViewportState.EMPTY, controller.viewport)
        assertEquals(-1, controller.firstVisiblePosition)
        assertEquals(-1, controller.lastVisiblePosition)
        assertEquals(0, controller.firstVisibleEdgePx)
        assertEquals(AbstractAdapterView.UNKNOWN_SCROLL_OFFSET, controller.scrollOffsetPx)
        assertEquals(0, controller.itemCount)
        assertEquals(ScrollState.idle, controller.scrollState)
        assertTrue(controller.checkedItemIds.isEmpty())
        assertFalse(controller.isCheckedItemRestoreRequired)
        assertNull(controller.prefetchConfig)
        assertNull(controller.itemMotionPolicy)
        assertNull(controller.hapticDetentConfig)
        assertEquals(PrependAnchorPolicy.DEFAULT, controller.prependAnchorPolicy)
        assertNull(controller.foldHingeBounds)
        assertNull(controller.focusAlignment)

        // Property round-trips while detached.
        val haptic = HapticDetentConfig.defaults()
        controller.hapticDetentConfig = haptic
        assertEquals(haptic, controller.hapticDetentConfig)
        controller.hapticDetentConfig = null
        assertNull(controller.hapticDetentConfig)

        controller.prependAnchorPolicy = PrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR
        assertEquals(PrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR, controller.prependAnchorPolicy)
        controller.prependAnchorPolicy = PrependAnchorPolicy.DEFAULT

        val hinge = FoldHingeBounds(Rect(100, 0, 120, 480), true, false)
        controller.foldHingeBounds = hinge
        assertEquals(hinge, controller.foldHingeBounds)
        controller.foldHingeBounds = null

        controller.focusAlignment = SnapAlignment.CENTER
        assertEquals(SnapAlignment.CENTER, controller.focusAlignment)
        controller.focusAlignment = null

        // Imperative operations safely no-op while detached.
        controller.scrollToPosition(12)
        controller.scrollToPositionWithOffset(5, -24)
        assertEquals(0, controller.scrollByPixels(120))
        controller.stopScroll()
        controller.selectPosition(3)
        assertFalse(controller.isItemChecked(0))
        controller.setItemChecked(0, true)
        controller.restoreCheckedItemIds(longArrayOf(1L, 2L))
        controller.clearChoices()

        val configured = ParchmentHostPrefetchConfig(itemPrefetchCount = 1)
        controller.prefetchConfig = configured
        assertEquals(configured, controller.prefetchConfig)
        controller.prefetchConfig = null
        assertNull(controller.prefetchConfig)

        val detachedScroll = runBlocking(Dispatchers.Main.immediate) { controller.smoothScrollToPosition(4) }
        assertNull(detachedScroll)
    }

    private fun assertInvalidCarouselStyle(block: () -> CarouselStyle) {
        val error =
            assertThrows(IllegalArgumentException::class.java) {
                val style = block()
                assertNotNull(style)
            }
        assertNotNull(error)
    }

    private fun measureAndLayout(
        view: View,
        width: Int,
        height: Int,
    ) {
        val wSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY)
        val hSpec = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
        view.measure(wSpec, hSpec)
        view.layout(0, 0, width, height)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun <T : View> findFirstView(
        root: View,
        type: Class<T>,
    ): T? {
        if (type.isInstance(root)) return type.cast(root)
        var found: T? = null
        if (root is ViewGroup) {
            var index = 0
            while (index < root.childCount && found == null) {
                found = findFirstView(root.getChildAt(index), type)
                index++
            }
        }
        return found
    }
}

internal class BridgeTestAdapter(
    private val count: Int,
    private val stableIds: Boolean = true,
) : IncrementalAdapter() {
    override fun getCount(): Int = count

    override fun hasStableIds(): Boolean = stableIds

    override fun getItem(position: Int): Long = 100L + position

    override fun getItemId(position: Int): Long = 100L + position

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View = convertView ?: View(parent.context).apply { layoutParams = ViewGroup.LayoutParams(240, 240) }
}
