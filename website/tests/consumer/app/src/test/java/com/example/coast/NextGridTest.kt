// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast

import android.view.View
import android.view.ViewGroup
import mobi.parchment.widget.adapterview.CarouselIndicatorView
import mobi.parchment.widget.adapterview.MaskedCarouselView
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-mdpi")
class NextGridTest {
    @Test
    fun nextSpatialAndM3CarouselRecipesConfigureAndScrollCleanly() {
        for (
        activity in listOf(
            CoverFlowActivity::class.java,
            CoverFlowJavaActivity::class.java,
            CubeActivity::class.java,
            CubeJavaActivity::class.java,
        )
        ) {
            render(activity) { screen ->
                val list = screen.findViewById<ListView<*>>(R.id.prints)
                assertNotNull(activity.simpleName, list.itemMotionPolicy)
                assertEquals(activity.simpleName, 12, list.count)
                assertTrue(activity.simpleName, list.scrollByPixels(180) > 0)
            }
        }
        for (activity in listOf(DeckActivity::class.java, DeckJavaActivity::class.java)) {
            render(activity) { screen ->
                val list = screen.findViewById<ListView<*>>(R.id.prints)
                assertNotNull(activity.simpleName, list.itemMotionPolicy)
                assertEquals(activity.simpleName, 12, list.count)
                assertNotNull(activity.simpleName, findLabel(list, "Cove"))
            }
        }
        for (activity in listOf(CarouselM3Activity::class.java, CarouselM3JavaActivity::class.java)) {
            render(activity) { screen ->
                val carousel = screen.findViewById<MaskedCarouselView<*>>(R.id.prints)
                val indicator = screen.findViewById<CarouselIndicatorView>(R.id.indicator)
                assertEquals(activity.simpleName, MaskedCarouselView.Preset.CENTERED_HERO, carousel.preset)
                assertTrue(activity.simpleName, carousel.isCircularScroll)
                assertEquals(activity.simpleName, 0.5f, carousel.itemMaskParallaxFactor, 0.001f)
                assertEquals(activity.simpleName, CarouselIndicatorView.Style.EXPANDING_PILL, indicator.style)
                assertTrue(activity.simpleName, carousel.scrollByPixels(180) > 0)
            }
        }
        for (activity in listOf(TvBrowseActivity::class.java, TvBrowseJavaActivity::class.java)) {
            render(activity) { screen ->
                val rail = screen.findViewById<ListView<*>>(R.id.prints)
                assertEquals(activity.simpleName, 8, rail.count)
                val first = checkNotNull(findLabel(rail, "Spatial 3D gallery"))
                assertTrue(activity.simpleName, first.isFocusable)
                assertTrue(activity.simpleName, first.requestFocus())
                assertTrue(activity.simpleName, rail.paddingStart > 0)
                assertTrue(activity.simpleName, rail.scrollByPixels(180) > 0)
            }
        }
    }

    @Test
    fun nextGridGuideActivitiesProduceThreeColumnsAndRepeatingMosaic() {
        for (activity in listOf(NextGridActivity::class.java, NextGridJavaActivity::class.java)) {
            Robolectric.buildActivity(activity).use { controller ->
                val screen = controller.setup().get()
                val root = screen.findViewById<ViewGroup>(R.id.places)
                root.measure(
                    View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
                )
                root.layout(0, 0, 360, 800)
                assertEquals(8, root.childCount)
                assertEquals(findLabel(root, "Arch")!!.top, findLabel(root, "Cove")!!.top)
                assertEquals(findLabel(root, "Arch")!!.left, findLabel(root, "Dock")!!.left)
                assertTrue(findLabel(root, "Gulf")!!.top > findLabel(root, "Dock")!!.bottom)
            }
        }
        for (activity in listOf(NextPatternActivity::class.java, NextPatternJavaActivity::class.java)) {
            Robolectric.buildActivity(activity).use { controller ->
                val screen = controller.setup().get()
                val root = screen.findViewById<ViewGroup>(R.id.places)
                root.measure(
                    View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
                )
                root.layout(0, 0, 360, 800)
                assertEquals(8, root.childCount)
                val arch = findLabel(root, "Arch")!!
                val bay = findLabel(root, "Bay")!!
                val fort = findLabel(root, "Fort")!!
                assertEquals(bay.width * 2 + 8, arch.width)
                assertEquals(arch.width, fort.width)
            }
        }
    }
}
