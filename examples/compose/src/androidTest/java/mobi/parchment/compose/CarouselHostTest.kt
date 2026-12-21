// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.graphics.Rect
import android.view.ViewGroup
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import mobi.parchment.widget.adapterview.MaskedCarouselView
import mobi.parchment.widget.adapterview.MaskedCarouselView.Preset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CarouselHostTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    private val photos = Photos(CollectionRows(4_294_967_300L))
    private val hero = CarouselStyle(Preset.HERO, 72)
    private val browse = CarouselStyle(Preset.MULTI_BROWSE, 25, 7f, hardwareShaderMasking = false)
    private val model = mutableStateOf(Page(photos, hero))

    @Test
    fun invalidDimensionsAreRejectedBeforeChangingTheView() {
        for (width in listOf(-1, 0)) {
            assertThrows(IllegalArgumentException::class.java) { hero.copy(preferredCardWidthPx = width) }
        }
        for (radius in listOf(-1f, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) {
            assertThrows(IllegalArgumentException::class.java) { browse.copy(cornerRadiusPx = radius) }
        }
    }

    @Test
    fun aHeroAndItsPreviewBecomeTwoFullCardsAndASmallerPreview() {
        activity.scenario.onActivity(::install)
        val first = model.value.frame.await(activity.scenario)
        assertEquals(Rect(0, 0, 64, 80), first.bounds[0])
        assertEquals(Rect(64, 0, 96, 80), first.bounds[1])
        val multiple = draw(photos, browse)
        assertSame(first.gallery, multiple.gallery)
        assertEquals(Rect(0, 0, 36, 80), multiple.bounds[0])
        assertEquals(Rect(36, 0, 72, 80), multiple.bounds[1])
        assertEquals(Rect(72, 0, 96, 80), multiple.bounds[2])
        assertEquals(2, multiple.columns[2])
        activity.scenario.onActivity(model.value::verifyMask)
        val restored = draw(photos, hero)
        assertEquals(first.bounds, restored.bounds)
        activity.scenario.onActivity(model.value::verifyMask)
    }

    @Test
    fun aSingleCardUsesTheWholeStripAndRemovalDropsTheObserver() {
        activity.scenario.onActivity(::install)
        val initial = model.value.frame.await(activity.scenario)
        val single = draw(Photos(CollectionRows(1000L), 1), browse)
        assertSame(initial.gallery, single.gallery)
        assertEquals(mapOf(0 to Rect(0, 0, 96, 80)), single.bounds)
        assertEquals(0, photos.records.observers)
        activity.scenario.onActivity(single::remove)
    }

    private fun install(screen: ShelfConsumerActivity) {
        val host = ComposeView(screen)
        host.setContent {
            val page = model.value
            ParchmentCarousel(6L, page.frame.photos, page.style, rememberShelfStateStore())
            SideEffect(page.frame.committed::countDown)
        }
        screen.setContentView(host, ViewGroup.LayoutParams(96, 80))
    }

    private fun draw(
        cards: Photos,
        style: CarouselStyle,
    ): GalleryFrame {
        val page = Page(cards, style)
        model.value = page
        return page.frame.await(activity.scenario)
    }

    private class Page(
        cards: Photos,
        val style: CarouselStyle,
    ) {
        val frame = GalleryFrame(cards, style.preferredCardWidthPx)

        fun verifyMask(screen: ShelfConsumerActivity) {
            val carousel = frame.gallery as MaskedCarouselView<*>
            assertSame(screen.window.decorView, carousel.rootView)
            assertEquals(style.preset, carousel.preset)
            assertEquals(style.preferredCardWidthPx, carousel.preferredCardWidth)
            assertEquals(style.cornerRadiusPx, carousel.cardCornerRadius, 0f)
            assertEquals(style.hardwareShaderMasking, carousel.isHardwareShaderMaskingEnabled)
            if (!style.hardwareShaderMasking) assertFalse(carousel.isHardwareShaderMaskingActive)
            assertTrue(carousel.childCount >= 2)
        }
    }
}
