// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import android.graphics.Rect
import android.view.View
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import mobi.parchment.showcase.data.CoastalPlates
import mobi.parchment.showcase.domain.CoastFraming
import mobi.parchment.showcase.domain.CoastalPlateMeta
import mobi.parchment.showcase.domain.computeCoastalCropRect
import mobi.parchment.showcase.domain.computeInSampleSize
import mobi.parchment.showcase.ui.shell.ShowcaseAppRoot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.ceil

@RunWith(AndroidJUnit4::class)
class ShowcaseEditorialParityTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val ui = ShowcaseUiDriver(instrumentation)
    private val gestures = ShowcaseGestureDriver(ui, instrumentation)

    @Test
    fun coldLaunchLandsOnCoastalHomeAndNavigatesAllStages() {
        ui.launchShowcase().use {
            ui.awaitStatus("home:header", "Parchment")
            ui.awaitStatus("home:hero_atlas", "Tidal atlas")
            assertNotNull(ui.awaitNode("home:spotlight_gallery"))
            assertNotNull(ui.awaitNode("home:spotlight_spatial"))

            navigateHomeToStageAndBack("home:hero_atlas", "g4:status", "g4:native")
            navigateHomeToStageAndBack("home:spotlight_gallery", "g2:status", "g2:native")
            navigateHomeToStageAndBack("home:spotlight_spatial", "g6:status", "g6:native")
            navigateHomeToStageAndBack("home:topic_g1", "g1:status", "g1:native")
            navigateHomeToStageAndBack("home:topic_g3", "g3:status", "g3:native")
            navigateHomeToStageAndBack("home:topic_g5", "g5:status", "g5:native")
            navigateHomeToStageAndBack("home:topic_custom", "custom:status", "custom:native")
        }
    }

    @Test
    fun g6AccordionFoldNativeAndViewHostAndInteractivePin() {
        ui.launchShowcase(screen = "g6", engine = "native").use {
            ui.clickTag("spatial_mode_accordion")
            ui.openControls()
            ui.awaitStatus("g6:status", "g6:native mode=accordion circular=false")
            ui.awaitStatus("g6:status", "pinned=0")
            ui.closeControls()

            ui.awaitStatus("spatial_card_star_6001", "★ Pin")
            ui.clickTag("spatial_card_star_6001")
            ui.awaitStatus("spatial_card_star_6001", "★ Pinned")
            ui.openControls()
            ui.awaitStatus("g6:status", "action=pin:6001")
            ui.awaitStatus("g6:status", "pinned=1")

            ui.clickTag("engine:view")
            ui.awaitStatus("g6:status", "g6:view mode=accordion")
            ui.awaitStatus("g6:status", "pinned=1")
            ui.closeControls()

            ui.clickByContentDescription("Pinned Signal Point")
            ui.openControls()
            ui.awaitStatus("g6:status", "g6:view mode=accordion")
            ui.awaitStatus("g6:status", "pinned=0")
            ui.closeControls()

            ui.clickByContentDescription("Pin Signal Point")
            ui.openControls()
            ui.awaitStatus("g6:status", "pinned=1")
        }
    }

    @Test
    fun g2CarouselVerticalAndCircularToggleNativeAndView() {
        ui.launchShowcase(screen = "g2", engine = "native").use {
            ui.clickTag("g2:mode_carousel")
            ui.openControls()
            ui.awaitStatus("g2:status", "g2:native mode=carousel")
            ui.clickTag("g2:carousel_vertical")
            ui.awaitStatus("g2:status", "vertical=true")
            ui.clickTag("g2:carousel_circular")
            ui.awaitStatus("g2:status", "circular=true")

            ui.clickTag("engine:view")
            ui.awaitStatus("g2:status", "g2:view mode=carousel")
            ui.awaitStatus("g2:status", "vertical=true")
            ui.awaitStatus("g2:status", "circular=true")
            ui.clickTag("g2:carousel_vertical")
            ui.awaitStatus("g2:status", "vertical=false")
            ui.clickTag("g2:carousel_vertical")
            ui.awaitStatus("g2:status", "vertical=true")
            ui.clickTag("g2:carousel_circular")
            ui.awaitStatus("g2:status", "circular=false")
            ui.clickTag("g2:carousel_circular")
            ui.awaitStatus("g2:status", "circular=true")
        }
    }

    @Test
    fun g7CustomStudioLiveLayoutAndAxisSwitching() {
        ui.launchShowcase(screen = "custom", engine = "native").use {
            assertNotNull(ui.awaitNode("custom:stage"))
            ui.openControls()
            val initial = ui.awaitStatus("custom:status", "custom:native layout=list")
            ui.clickTag("custom:layout_grid")
            ui.awaitStatus("custom:status", "layout=grid")
            ui.clickTag("custom:layout_pattern")
            ui.awaitStatus("custom:status", "layout=pattern")
            ui.clickTag("custom:layout_carousel")
            ui.awaitStatus("custom:status", "layout=carousel")
            ui.clickTag("custom:layout_list")
            ui.awaitStatus("custom:status", "layout=list")

            ui.clickTag("custom:axis_toggle")
            ui.awaitStatus("custom:status", "axis=horizontal")
            ui.clickTag("custom:circular_toggle")
            ui.awaitStatus("custom:status", "circular=true")
            ui.clickTag("custom:snap_toggle")
            ui.awaitStatus("custom:status", "snap=center")
            ui.clickTag("custom:snap_toggle")
            ui.awaitStatus("custom:status", "snap=none")
            ui.clickTag("custom:spacing_toggle")
            ui.awaitStatusMatching("custom:status", "spacing changed from initial") { value ->
                value != initial && value.contains("spacing=")
            }

            ui.clickTag("engine:view")
            ui.awaitStatus("custom:status", "custom:view")
            ui.clickTag("engine:foundation")
            ui.awaitStatus("custom:status", "custom:foundation")
            ui.clickTag("engine:native")
            ui.awaitStatus("custom:status", "custom:native")
            ui.closeControls()
            val stageRect = Rect().also(ui.awaitNode("custom:stage")::getBoundsInScreen)
            assertTrue(
                "Expected positive custom:stage bounds, got $stageRect",
                stageRect.width() > 0 && stageRect.height() > 0,
            )
        }
    }

    @Test
    fun rtlLayoutDirectionPreservesHomeAndStageNavigation() {
        ui.launchShowcase().use { scenario ->
            scenario.onActivity { activity ->
                activity.window.decorView.layoutDirection = View.LAYOUT_DIRECTION_RTL
                val composeView = activity.findViewById<ComposeView>(R.id.showcase_compose_root)
                composeView.layoutDirection = View.LAYOUT_DIRECTION_RTL
                val cache = activity.artworkCache
                composeView.setContent {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                        ShowcaseAppRoot(artworkCache = cache)
                    }
                }
            }
            ui.waitForIdle()

            val headerRect = awaitPositiveBounds("home:header")
            val pillRect = awaitPositiveBounds("home:engine_pill")
            assertFalse("RTL home:header and home:engine_pill overlapped", Rect.intersects(headerRect, pillRect))
            assertTrue(
                "Expected home:header right of home:engine_pill in RTL: header=$headerRect pill=$pillRect",
                headerRect.centerX() > pillRect.centerX(),
            )
            assertPositiveBounds("home:hero_atlas")

            verifyRtlStageChrome("home:hero_atlas")
            verifyRtlStageChrome("home:spotlight_gallery")
            verifyRtlStageChrome("home:spotlight_spatial")
        }
    }

    @Test
    fun doubleFontScalePreservesLegibilityAnd48dpTouchTargets() {
        ui.launchShowcase().use { scenario ->
            var densityValue = 1f
            scenario.onActivity { activity ->
                densityValue = activity.resources.displayMetrics.density
                val composeView = activity.findViewById<ComposeView>(R.id.showcase_compose_root)
                val cache = activity.artworkCache
                composeView.setContent {
                    CompositionLocalProvider(LocalDensity provides Density(densityValue, DOUBLE_FONT_SCALE)) {
                        ShowcaseAppRoot(artworkCache = cache)
                    }
                }
            }
            ui.waitForIdle()

            ui.awaitStatus("home:header", "Parchment")
            assertPositiveBounds("home:hero_atlas")
            val galleryRect = awaitPositiveBounds("home:spotlight_gallery")
            gestures.ensureTagVisible("home:spotlight_spatial")
            val spatialRect = awaitPositiveBounds("home:spotlight_spatial")
            assertFalse(
                "Spotlights overlapped at 2.0x fontScale: gallery=$galleryRect spatial=$spatialRect",
                Rect.intersects(galleryRect, spatialRect),
            )

            ui.clickTag("home:spotlight_spatial")
            val backRect = awaitPositiveBounds("stage:back")
            val controlsRect = awaitPositiveBounds("stage:controls_toggle")
            assertFalse("Top bar buttons overlapped at 2.0x fontScale", Rect.intersects(backRect, controlsRect))
            val minTouchPx = (MIN_TOUCH_TARGET_DP * densityValue).toInt() - TOUCH_TOLERANCE_PX
            assertTrue("stage:back touch width < 48dp: $backRect (min=$minTouchPx)", backRect.width() >= minTouchPx)
            assertTrue("stage:back touch height < 48dp: $backRect (min=$minTouchPx)", backRect.height() >= minTouchPx)
            assertTrue(
                "stage:controls_toggle touch width < 48dp: $controlsRect (min=$minTouchPx)",
                controlsRect.width() >= minTouchPx,
            )
            assertTrue(
                "stage:controls_toggle touch height < 48dp: $controlsRect (min=$minTouchPx)",
                controlsRect.height() >= minTouchPx,
            )

            ui.openControls()
            ui.awaitStatus("g6:status", "g6:native")
            ui.clickTag("engine:view")
            ui.awaitStatus("g6:status", "g6:view")
            ui.closeControls()
            ui.clickTag("stage:back")
            ui.awaitTagGone("stage:back")
            assertPositiveBounds("home:spotlight_spatial")
        }
    }

    @Test
    fun coastFramingCropAndSampleSizeMathParity() {
        val expectedSizes =
            listOf(
                480 to 724,
                510 to 724,
                470 to 724,
                570 to 724,
                482 to 724,
                724 to 2172,
            )
        assertEquals(expectedSizes.size, CoastalPlates.AllMeta.size)
        val viewports = listOf(120 to 120, 360 to 184, 540 to 720, 1080 to 1920)
        val framings =
            buildList {
                add(CoastFraming.Center)
                add(CoastFraming.Top)
                addAll(CoastFraming.Standard)
                for (sceneCloseups in CoastFraming.Closeups) {
                    addAll(sceneCloseups)
                }
            }

        for ((index, meta) in CoastalPlates.AllMeta.withIndex()) {
            assertEquals("Plate $index width mismatch", expectedSizes[index].first, meta.widthPx)
            assertEquals("Plate $index height mismatch", expectedSizes[index].second, meta.heightPx)
            for ((dstW, dstH) in viewports) {
                for (framing in framings) {
                    assertPlateCropAndSampleParity(meta, dstW, dstH, framing)
                }
            }
        }
    }

    private fun assertPlateCropAndSampleParity(
        meta: CoastalPlateMeta,
        dstW: Int,
        dstH: Int,
        framing: CoastFraming,
    ) {
        val sample = computeInSampleSize(meta.widthPx, meta.heightPx, framing, dstW, dstH)
        val reqW = ceil((dstW * framing.zoom).toDouble()).toInt().coerceAtLeast(1)
        val reqH = ceil((dstH * framing.zoom).toDouble()).toInt().coerceAtLeast(1)
        val fit = minOf(meta.widthPx / reqW, meta.heightPx / reqH)
        val expectedSample = maxOf(1, Integer.highestOneBit(fit))
        assertEquals("Sample mismatch for ${meta.title} $dstW x $dstH $framing", expectedSample, sample)
        assertTrue("Sample must be power of two: $sample", sample >= 1 && (sample and (sample - 1)) == 0)

        val crop =
            computeCoastalCropRect(
                srcWidth = meta.widthPx.toFloat(),
                srcHeight = meta.heightPx.toFloat(),
                dstWidth = dstW.toFloat(),
                dstHeight = dstH.toFloat(),
                framing = framing,
            )
        val expectedCover = maxOf(dstW.toFloat() / meta.widthPx, dstH.toFloat() / meta.heightPx)
        val expectedScale = expectedCover * framing.zoom
        val expectedOffsetX = (dstW - meta.widthPx * expectedScale) * framing.across
        val expectedOffsetY = (dstH - meta.heightPx * expectedScale) * framing.down
        assertEquals(expectedScale, crop.scale, FLOAT_TOLERANCE)
        assertEquals(expectedOffsetX, crop.offsetX, FLOAT_TOLERANCE)
        assertEquals(expectedOffsetY, crop.offsetY, FLOAT_TOLERANCE)
        assertTrue("Crop left out of bounds: $crop", crop.srcLeft >= -FLOAT_TOLERANCE)
        assertTrue("Crop top out of bounds: $crop", crop.srcTop >= -FLOAT_TOLERANCE)
        assertTrue("Crop right out of bounds: $crop", crop.srcLeft + crop.srcWidth <= meta.widthPx + FLOAT_TOLERANCE)
        assertTrue("Crop bottom out of bounds: $crop", crop.srcTop + crop.srcHeight <= meta.heightPx + FLOAT_TOLERANCE)
    }

    @Test
    fun controlsSheetDismissesOnBackAndPreservesStateOnRecreate() {
        ui.launchShowcase(screen = "g4", engine = "native").use { scenario ->
            ui.openControls()
            ui.awaitStatus("g4:status", "g4:native")
            ui.clickTag("engine:view")
            ui.awaitStatus("g4:status", "g4:view")
            ui.clickTag("showcase:fold_toggle")
            ui.awaitStatus("showcase:fold_toggle", "Fold: Book")

            scenario.recreate()
            assertNotNull(ui.awaitNode("stage:controls_close"))
            ui.awaitStatus("g4:status", "g4:view")
            ui.awaitStatus("showcase:fold_toggle", "Fold: Book")

            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            ui.waitForIdle()
            ui.awaitTagGone("stage:controls_close")
            assertNotNull(ui.awaitNode("stage:controls_toggle"))

            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            ui.waitForIdle()
            ui.awaitStatus("home:header", "Parchment")
        }
    }

    private fun navigateHomeToStageAndBack(
        homeTag: String,
        statusTag: String,
        expectedPrefix: String,
    ) {
        gestures.ensureTagVisible(homeTag)
        ui.clickTag(homeTag)
        ui.openControls()
        ui.awaitStatus(statusTag, expectedPrefix)
        ui.closeControls()
        ui.clickTag("stage:back")
        ui.awaitTagGone("stage:back")
        assertPositiveBounds(homeTag)
    }

    private fun verifyRtlStageChrome(homeTag: String) {
        gestures.ensureTagVisible(homeTag)
        ui.clickTag(homeTag)
        val backRect = awaitPositiveBounds("stage:back")
        val controlsRect = awaitPositiveBounds("stage:controls_toggle")
        assertFalse("RTL top bar buttons overlapped on $homeTag", Rect.intersects(backRect, controlsRect))
        assertTrue(
            "Expected stage:back right of stage:controls_toggle in RTL on $homeTag: back=$backRect ctrl=$controlsRect",
            backRect.centerX() > controlsRect.centerX(),
        )
        ui.clickTag("stage:back")
        ui.awaitTagGone("stage:back")
        assertPositiveBounds(homeTag)
    }

    private fun awaitPositiveBounds(tag: String): Rect {
        val node = ui.awaitNode(tag)
        val rect = Rect().also(node::getBoundsInScreen)
        assertTrue("Expected positive bounds for '$tag', got $rect", rect.width() > 0 && rect.height() > 0)
        return rect
    }

    private fun assertPositiveBounds(tag: String) {
        val rect = awaitPositiveBounds(tag)
        assertTrue("Expected non-empty rect for '$tag'", !rect.isEmpty)
    }

    @Test
    fun g2PhotosViewHostCarouselIndicatorAutoPlayAndG5MediaViewMetrics() {
        ui.launchShowcase(screen = "g2", engine = "view").use {
            ui.openControls()
            ui.awaitStatus("g2:status", "g2:view mode=grid count=18")
            ui.closeControls()
            ui.clickTag("g2:mode_carousel")
            val idleIndicator = ui.awaitNodeDescription("g2:carousel_indicator", "of 18")
            assertTrue(
                "Expected View carousel page indicator semantics, got '$idleIndicator'",
                idleIndicator.startsWith("Page "),
            )
            ui.openControls()
            ui.awaitStatusMatching("g2:status", "g2:view mode=carousel autoplay=false") { value ->
                value.contains("g2:view mode=carousel") && value.contains("autoplay=false")
            }
            ui.clickTag("g2:carousel_autoplay")
            ui.awaitStatusMatching("g2:status", "g2:view mode=carousel autoplay=true") { value ->
                value.contains("g2:view mode=carousel") && value.contains("autoplay=true")
            }
            ui.closeControls()
            val activeIndicator = ui.awaitNodeDescription("g2:carousel_indicator", "of 18")
            assertTrue(
                "Expected View autoplay indicator semantics, got '$activeIndicator'",
                activeIndicator.startsWith("Page "),
            )
            ui.openControls()
            ui.clickTag("g2:carousel_autoplay")
            ui.awaitStatus("g2:status", "autoplay=false")
            ui.clickTag("g2:lasso_demo")
            ui.awaitStatus("g2:status", "selCount=3")
        }
        ui.launchShowcase(screen = "g5", engine = "view").use {
            ui.openControls()
            val status =
                ui.awaitStatusMatching("g5:status", "g5:view with positive focus and imp") { value ->
                    val focusMatch = FOCUS_KEY_PATTERN.find(value)
                    val focus = focusMatch?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                    val impMatch = IMPRESSION_COUNT_PATTERN.find(value)
                    val imp = impMatch?.groupValues?.get(1)?.toIntOrNull() ?: 0
                    value.contains("g5:view") && focus > 0L && imp > 0
                }
            assertTrue("Expected positive View media focus and impressions in '$status'", status.contains("g5:view"))
        }
    }

    @Test
    fun g4TravelTouchScrollSyncAndTabletopFold() {
        ui.launchShowcase(screen = "g4", engine = "native").use {
            ui.openControls()
            ui.awaitStatus("g4:status", "g4:native note=0 ch=0 phase=intro owner=init")
            ui.awaitStatus("showcase:fold_toggle", "Fold: Flat")
            ui.clickTag("showcase:fold_toggle")
            ui.awaitStatus("showcase:fold_toggle", "Fold: Book")
            ui.clickTag("showcase:fold_toggle")
            ui.awaitStatus("showcase:fold_toggle", "Fold: Tabletop")
            ui.awaitStatus("g4:status", "g4:native note=0 ch=0 phase=intro")

            ui.clickTag("showcase:fold_toggle")
            ui.awaitStatus("showcase:fold_toggle", "Fold: Flat")
            ui.awaitStatus("g4:status", "g4:native note=0 ch=0 phase=intro owner=init")
            ui.closeControls()

            gestures.swipeTravelStageUpward()
            ui.openControls()
            ui.awaitStatusMatching("g4:status", "g4:native scroll sync updated") { value ->
                value.contains("g4:native") && (value.contains("owner=scroll") || !value.contains("note=0"))
            }
        }
    }

    private companion object {
        const val DOUBLE_FONT_SCALE: Float = 2.0f
        const val MIN_TOUCH_TARGET_DP: Int = 48
        const val TOUCH_TOLERANCE_PX: Int = 2
        const val FLOAT_TOLERANCE: Float = 1e-3f
        val FOCUS_KEY_PATTERN = Regex("focus=(\\d+)")
        val IMPRESSION_COUNT_PATTERN = Regex("imp=(\\d+)")
    }
}
