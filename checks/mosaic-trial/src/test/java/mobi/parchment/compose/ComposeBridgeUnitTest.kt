// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.IncrementalAdapter
import mobi.parchment.widget.adapterview.MaskedCarouselView
import mobi.parchment.widget.adapterview.ParallaxOptions
import mobi.parchment.widget.adapterview.ScrollState
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.SnapAlignment
import mobi.parchment.widget.adapterview.ViewportState
import mobi.parchment.widget.adapterview.WorkingRangeSpec
import mobi.parchment.widget.adapterview.gridview.GridSpanSizeLookup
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
    @Test
    fun carouselStyleCoversAllFivePresetsValidationFlagsAndEquality() {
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
            )
        val fullB = fullA.copy()
        val fullC = fullA.copy(itemMaskParallaxFactor = 1f)
        assertEquals(fullA, fullB)
        assertEquals(fullA.hashCode(), fullB.hashCode())
        assertNotEquals(fullA, fullC)
        assertTrue(fullA.isCircular)
        assertTrue(fullA.tapToFocus)
        assertTrue(fullA.isVertical)
        assertEquals(1f, fullC.itemMaskParallaxFactor, 0.0001f)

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

        assertEquals(0, ParchmentPrefetchConfig.Disabled.itemPrefetchCount)
        assertEquals(WorkingRangeSpec.DEFAULT, ParchmentPrefetchConfig.Disabled.workingRangeSpec)
        val spec = WorkingRangeSpec.Builder().preloadLeadingScreens(2f).build()
        val prefetchA = ParchmentPrefetchConfig(itemPrefetchCount = 2, workingRangeSpec = spec)
        val prefetchB = ParchmentPrefetchConfig(itemPrefetchCount = 2, workingRangeSpec = spec)
        assertEquals(prefetchA, prefetchB)
        assertEquals(prefetchA.hashCode(), prefetchB.hashCode())
        assertNotEquals(prefetchA, ParchmentPrefetchConfig.Disabled)
        assertNotNull(assertThrows(IllegalArgumentException::class.java) { ParchmentPrefetchConfig(-1) })
        assertNotNull(assertThrows(IllegalArgumentException::class.java) { ParchmentPrefetchConfig(3) })

        assertEquals(ParchmentItemCallbacks.None, ParchmentItemCallbacks())
        val onClick: (Int, Long) -> Unit = { _, _ -> }
        val onLong: (Int, Long) -> Boolean = { _, _ -> true }
        val onChecked: (LongArray) -> Unit = { _ -> }
        val cbA = ParchmentItemCallbacks(onClick, onLong, multiSelectEnabled = true, onChecked)
        val cbB = ParchmentItemCallbacks(onClick, onLong, multiSelectEnabled = true, onChecked)
        assertEquals(cbA, cbB)
        assertEquals(cbA.hashCode(), cbB.hashCode())
        assertNotEquals(cbA, ParchmentItemCallbacks.None)
    }

    @Test
    fun hostControllerAndSpecializedControllersProvideSafeDetachedDefaultsAndValidation() {
        val store = ShelfStateStore()
        val host = ParchmentHostController(store)
        val shelf = ParchmentShelfController(store)
        val list = ParchmentListController(store)
        val grid = ParchmentGridController(store)
        val masonry = ParchmentMasonryGridController(store)
        val justified = ParchmentJustifiedGridController(store)
        val carousel = ParchmentCarouselController(store)
        val parallax = ParchmentParallaxController(store)
        val pattern = ParchmentPatternGridController(store)

        val allControllers = listOf(host, shelf, list, grid, masonry, justified, carousel, parallax, pattern)
        for (controller in allControllers) {
            verifyDetachedHostController(controller, store)
        }

        // ParchmentListController specific detached contracts & validation.
        list.setFollowTailThreshold(0)
        list.setFollowTailThreshold(48)
        list.clearFollowTailThreshold()
        list.setSnapAlignment(SnapAlignment.CENTER)
        list.setSnapAlignment(null)
        assertNotNull(assertThrows(IllegalArgumentException::class.java) { list.setFollowTailThreshold(-1) })
        assertNull(runBlocking(Dispatchers.Main.immediate) { list.smoothScrollToItemId(10L) })

        // ParchmentGridController specific detached contracts & validation.
        assertEquals(0, grid.resolvedLaneCount)
        grid.setMinLaneSize(120)
        grid.clearMinLaneSize()
        grid.setSpanSizeLookup(GridSpanSizeLookup { _, _ -> 1 })
        grid.setSpanSizeLookup(null)
        grid.setSnapAlignment(SnapAlignment.CENTER)
        assertNotNull(assertThrows(IllegalArgumentException::class.java) { grid.setMinLaneSize(0) })
        assertNotNull(assertThrows(IllegalArgumentException::class.java) { grid.setMinLaneSize(-16) })
        assertNull(runBlocking(Dispatchers.Main.immediate) { grid.smoothScrollToItemId(10L) })

        // Remaining specialized controller detached defaults.
        assertEquals(0, masonry.laneCount)
        assertEquals(0, justified.targetRowHeightPx)
        assertFalse(carousel.isHardwareShaderMaskingActive)
        assertFalse(parallax.isHardwareBackgroundPlaneActive)
        pattern.setSnapAlignment(SnapAlignment.CENTER)
        pattern.setSnapAlignment(null)
        assertNull(runBlocking(Dispatchers.Main.immediate) { pattern.smoothScrollToItemId(10L) })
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
            val wSpec = View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY)
            val hSpec = View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY)
            composeView.measure(wSpec, hSpec)
            composeView.layout(0, 0, 480, 320)
            shadowOf(Looper.getMainLooper()).idle()

            assertTrue("Controller must attach after composition", controller.isAttached)
            val nativeCarousel = findFirstCarouselView(composeView)
            assertNotNull("Expected MaskedCarouselView inside ComposeView", nativeCarousel)
            val carousel = requireNotNull(nativeCarousel)
            assertEquals(MaskedCarouselView.Preset.CENTERED_HERO, carousel.preset)
            assertEquals(240, carousel.preferredCardWidth)
            assertEquals(16f, carousel.cardCornerRadius, 0.001f)
            assertFalse(carousel.isHardwareShaderMaskingEnabled)
            assertTrue(carousel.isCircularScroll)
            assertEquals(0.25f, carousel.itemMaskParallaxFactor, 0.001f)
            assertTrue(carousel.isTapToFocusEnabled)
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

        val configured = ParchmentPrefetchConfig(itemPrefetchCount = 1)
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

    private fun findFirstCarouselView(root: View): MaskedCarouselView<*>? {
        var found: MaskedCarouselView<*>? = root as? MaskedCarouselView<*>
        if (found == null && root is ViewGroup) {
            for (index in 0 until root.childCount) {
                found = findFirstCarouselView(root.getChildAt(index))
                if (found != null) break
            }
        }
        return found
    }
}

private class BridgeTestAdapter(
    private val count: Int,
) : IncrementalAdapter() {
    override fun getCount(): Int = count

    override fun hasStableIds(): Boolean = true

    override fun getItem(position: Int): Long = 100L + position

    override fun getItemId(position: Int): Long = 100L + position

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View = convertView ?: View(parent.context).apply { layoutParams = ViewGroup.LayoutParams(240, 240) }
}
