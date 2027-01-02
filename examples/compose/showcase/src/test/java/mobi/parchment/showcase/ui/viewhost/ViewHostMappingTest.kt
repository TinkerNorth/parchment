// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.viewhost

import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.ParchmentIndicatorStyle
import mobi.parchment.showcase.domain.CustomStudioConfig
import mobi.parchment.showcase.domain.CustomStudioLayout
import mobi.parchment.showcase.domain.CustomStudioOrientation
import mobi.parchment.showcase.domain.CustomStudioSnap
import mobi.parchment.showcase.domain.SpatialGalleryMode
import mobi.parchment.showcase.ui.kit.STUDIO_CAROUSEL_PARALLAX
import mobi.parchment.showcase.ui.kit.StudioPresentation
import mobi.parchment.widget.adapterview.CarouselIndicatorView
import mobi.parchment.widget.adapterview.MaskedCarouselView
import mobi.parchment.widget.adapterview.SnapAlignment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

internal class ViewHostMappingTest {
    @Test
    fun resolveViewMotionPolicyReturnsPolicyForEverySpatialMode() {
        val policies = SpatialGalleryMode.entries.map { resolveViewMotionPolicy(it) }
        assertEquals(SpatialGalleryMode.entries.size, policies.size)
        policies.forEach { assertNotNull(it) }
    }

    @Test
    fun toViewIndicatorStyleMapsEveryIndicatorVariant() {
        assertEquals(CarouselIndicatorView.Style.WORM, toViewIndicatorStyle(ParchmentIndicatorStyle.WORM))
        assertEquals(
            CarouselIndicatorView.Style.EXPANDING_PILL,
            toViewIndicatorStyle(ParchmentIndicatorStyle.EXPANDING_PILL),
        )
        assertEquals(
            CarouselIndicatorView.Style.SCROLLING_DOTS,
            toViewIndicatorStyle(ParchmentIndicatorStyle.SCROLLING_DOTS),
        )
        assertEquals(
            CarouselIndicatorView.Style.SEGMENTED_BAR,
            toViewIndicatorStyle(ParchmentIndicatorStyle.SEGMENTED_BAR),
        )
    }

    @Test
    fun studioSnapAlignmentAndCarouselStyleMapAllStudioConfigurations() {
        assertEquals(SnapAlignment.START, studioSnapAlignment(CustomStudioSnap.START))
        assertEquals(SnapAlignment.CENTER, studioSnapAlignment(CustomStudioSnap.CENTER))
        assertEquals(SnapAlignment.END, studioSnapAlignment(CustomStudioSnap.END))
        assertNull(studioSnapAlignment(CustomStudioSnap.NONE))

        val density = Density(2f)
        val pagerConfig =
            StudioPresentation(
                CustomStudioConfig(
                    layout = CustomStudioLayout.PAGER,
                    orientation = CustomStudioOrientation.VERTICAL,
                    snap = CustomStudioSnap.NONE,
                    circular = true,
                    reducedMotion = true,
                ),
            )
        val pagerStyle = studioCarouselStyle(pagerConfig, 12.dp, density)
        assertEquals(MaskedCarouselView.Preset.FULL_SCREEN, pagerStyle.preset)
        assertTrue(pagerStyle.isVertical)
        assertTrue(pagerStyle.isCircular)
        assertEquals(0f, pagerStyle.itemMaskParallaxFactor)
        assertTrue(pagerStyle.focalSnap)

        val carouselConfig =
            StudioPresentation(
                CustomStudioConfig(
                    layout = CustomStudioLayout.CAROUSEL,
                    orientation = CustomStudioOrientation.HORIZONTAL,
                    snap = CustomStudioSnap.NONE,
                    circular = false,
                    reducedMotion = false,
                ),
            )
        val carouselStyle = studioCarouselStyle(carouselConfig, 16.dp, density)
        assertEquals(MaskedCarouselView.Preset.CENTERED_HERO, carouselStyle.preset)
        assertFalse(carouselStyle.isVertical)
        assertFalse(carouselStyle.isCircular)
        assertEquals(STUDIO_CAROUSEL_PARALLAX, carouselStyle.itemMaskParallaxFactor)
        assertFalse(carouselStyle.focalSnap)

        val snappedCarousel =
            studioCarouselStyle(
                StudioPresentation(
                    CustomStudioConfig(
                        layout = CustomStudioLayout.CAROUSEL,
                        snap = CustomStudioSnap.CENTER,
                    ),
                ),
                16.dp,
                density,
            )
        assertTrue(snappedCarousel.focalSnap)
    }

    @Test
    fun photoPatternsBuildNonEmptyNativeAndViewMosaicDefinitions() {
        assertNotNull(buildPhotoPattern())
        assertNotNull(buildPhotoViewLayout())
    }
}
