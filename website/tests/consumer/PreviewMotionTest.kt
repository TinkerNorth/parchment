// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EdgeEffect
import android.widget.TextView
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.CollectionEdgeEffectFactory
import mobi.parchment.widget.adapterview.MaskedCarouselView
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView
import mobi.parchment.widget.adapterview.gridview.GridView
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
class PreviewMotionTest {
    @Test
    fun stretchGridFillsVerticalLanesAndActivatesTopEdgeEffect() {
        for (activity in listOf(StretchActivity::class.java, StretchJavaActivity::class.java)) {
            render(activity) { screen ->
                val grid = screen.findViewById<GridView<*>>(R.id.prints)
                assertEquals(View.OVER_SCROLL_ALWAYS, grid.overScrollMode)

                val cove = findLabel(grid, "Cove")
                val fogArch = findLabel(grid, "Fog Arch")
                val haven = findLabel(grid, "Haven")
                assertNotNull(cove)
                assertNotNull(fogArch)
                assertNotNull(haven)

                // 360dp viewport with 2 columns and 8dp gap => each lane is 176dp wide, tile height is 120dp.
                assertEquals(0, cove!!.top)
                assertEquals(0, fogArch!!.top)
                assertEquals(176, cove.width)
                assertEquals(176, fogArch.width)
                assertEquals(cove.right + 8, fogArch.left)
                assertEquals(grid.width, fogArch.right)
                assertEquals(120, cove.height)
                assertEquals(cove.bottom + 8, haven!!.top)

                // Install a spy factory to prove the top EdgeEffect receives pull + release at the finite edge.
                val factory = SpyEdgeEffectFactory()
                grid.setEdgeEffectFactory(factory)
                drag(grid, dx = 0f, dy = 120f, steps = 8, durationMs = 400L)
                assertEquals(0, findLabel(grid, "Cove")!!.top)
                val topEdge = factory.edgeFor(Gravity.TOP)
                assertNotNull("${activity.simpleName}: top EdgeEffect must be requested on downward pull", topEdge)
                assertTrue(
                    "${activity.simpleName}: top EdgeEffect must record positive pull (pulls=${topEdge!!.pullCount}, distance=${topEdge.totalPull})",
                    topEdge.pullCount > 0 && topEdge.totalPull > 0f,
                )
                assertTrue(
                    "${activity.simpleName}: top EdgeEffect must release on touch up (releases=${topEdge.releaseCount})",
                    topEdge.releaseCount > 0,
                )

                // Scrolling forward moves through the finite 2-column grid.
                val moved = grid.scrollByPixels(150)
                assertTrue("${activity.simpleName}: grid must scroll vertically", moved > 0)
                assertTrue(findLabel(grid, "Haven")!!.top < 128)
            }
        }
    }

    @Test
    fun carouselClipsPreviewWithoutReflowAndExpandsItIntoHeroOnScroll() {
        for (activity in listOf(CarouselActivity::class.java, CarouselJavaActivity::class.java)) {
            render(activity) { screen ->
                val gallery = screen.findViewById<MaskedCarouselView<*>>(R.id.prints)
                assertEquals(MaskedCarouselView.Preset.HERO, gallery.preset)
                assertTrue(gallery.childCount >= 2)

                val initialHero = gallery.getChildAt(0)
                val initialPreview = gallery.getChildAt(1)
                val heroWidth = initialHero.width
                val previewWidth = initialPreview.width
                assertTrue(
                    "${activity.simpleName}: preview ($previewWidth) must be masked narrower than hero ($heroWidth)",
                    previewWidth < heroWidth,
                )

                // Verify the inner TextView inside the masked preview CarouselWindow retains full hero width (no reflow).
                val innerPreview = findInnerTextView(initialPreview, "Fog Arch")
                assertNotNull("${activity.simpleName}: inner Fog Arch TextView must exist inside preview window", innerPreview)
                assertEquals(
                    "${activity.simpleName}: masked preview inner TextView must retain full hero width",
                    heroWidth,
                    innerPreview!!.width,
                )
                assertEquals(
                    "${activity.simpleName}: masked preview inner TextView measuredWidth must retain full hero width",
                    heroWidth,
                    innerPreview.measuredWidth,
                )

                // Scroll Fog Arch (adapter position 1) into the hero slot.
                val moved = gallery.scrollByPixels(heroWidth + 8)
                assertTrue("${activity.simpleName}: carousel must scroll horizontally", moved > 0)

                val expandedChild = findChildContainingText(gallery, "Fog Arch")
                assertNotNull("${activity.simpleName}: Fog Arch must remain attached after scroll", expandedChild)
                assertTrue(
                    "${activity.simpleName}: Fog Arch width (${expandedChild!!.width}) must expand beyond initial preview ($previewWidth)",
                    expandedChild.width > previewWidth,
                )
                assertEquals(
                    "${activity.simpleName}: Fog Arch must reach full hero width",
                    heroWidth,
                    expandedChild.width,
                )
            }
        }
    }

    @Test
    fun pinnedHeaderStaysAtTopDuringChapterThenPushesOffForNextChapter() {
        for (activity in listOf(PinnedActivity::class.java, PinnedJavaActivity::class.java)) {
            render(activity) { screen ->
                val gallery = screen.findViewById<GridPatternView<*>>(R.id.prints)
                assertEquals(14, gallery.count)
                assertEquals("East coast", gallery.getItemAtPosition(0))
                assertEquals("West coast", gallery.getItemAtPosition(7))

                val eastInitial = findLabel(gallery, "East coast")
                assertNotNull(eastInitial)
                assertEquals(gallery.width, eastInitial!!.width)
                assertTrue(
                    "${activity.simpleName}: heading height (${eastInitial.height}) must match motion_heading.xml",
                    eastInitial.height in 48..100,
                )
                assertEquals(0, eastInitial.top)

                // Scroll partway through East coast body tiles: heading stays pinned at top == 0.
                val coveInitialTop = findLabel(gallery, "Cove")!!.top
                gallery.scrollByPixels(140)
                val eastPinned = findLabel(gallery, "East coast")
                assertNotNull("${activity.simpleName}: East coast must stay pinned while scrolling chapter", eastPinned)
                assertEquals(0, eastPinned!!.top)
                val coveScrolled = findLabel(gallery, "Cove")
                assertTrue(
                    "${activity.simpleName}: body tiles must scroll underneath pinned heading",
                    coveScrolled == null || coveScrolled.top < coveInitialTop,
                )

                // Scroll until West coast arrives near the top and pushes East coast upward.
                var sawPushOff = false
                for (step in 0 until 20) {
                    gallery.scrollByPixels(36)
                    val east = findLabel(gallery, "East coast")
                    val west = findLabel(gallery, "West coast")
                    if (east != null && west != null && east.top < 0 && east.bottom <= west.top) {
                        sawPushOff = true
                        break
                    }
                }
                assertTrue("${activity.simpleName}: West coast must push East coast off top edge", sawPushOff)

                // Continue scrolling into West coast: West coast pins at top == 0.
                gallery.scrollByPixels(120)
                val westPinned = findLabel(gallery, "West coast")
                assertNotNull("${activity.simpleName}: West coast must become the pinned heading", westPinned)
                assertEquals(0, westPinned!!.top)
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

    private fun findChildContainingText(parent: ViewGroup, label: String): View? {
        for (i in 0 until parent.childCount) {
            val child = parent.getChildAt(i)
            if (findInnerTextView(child, label) != null) return child
        }
        return null
    }

    private fun findInnerTextView(view: View, label: String): TextView? {
        if (view is TextView && view.text.toString() == label) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                val match = findInnerTextView(view.getChildAt(i), label)
                if (match != null) return match
            }
        }
        return null
    }

    private class SpyEdgeEffect(context: Context) : EdgeEffect(context) {
        var pullCount: Int = 0
        var totalPull: Float = 0f
        var releaseCount: Int = 0

        override fun onPull(deltaDistance: Float) {
            recordPull(deltaDistance)
            super.onPull(deltaDistance)
        }

        override fun onPull(deltaDistance: Float, displacement: Float) {
            recordPull(deltaDistance)
            super.onPull(deltaDistance, displacement)
        }

        override fun onPullDistance(deltaDistance: Float, displacement: Float): Float {
            recordPull(deltaDistance)
            return super.onPullDistance(deltaDistance, displacement)
        }

        override fun onRelease() {
            releaseCount += 1
            super.onRelease()
        }

        private fun recordPull(deltaDistance: Float) {
            if (deltaDistance > 0f) {
                pullCount += 1
                totalPull += deltaDistance
            }
        }
    }

    private class SpyEdgeEffectFactory : CollectionEdgeEffectFactory {
        private val edges = mutableMapOf<Int, SpyEdgeEffect>()

        override fun createEdgeEffect(host: AbstractAdapterView<*, *>, edge: Int): EdgeEffect {
            val effect = SpyEdgeEffect(host.context)
            edges[edge] = effect
            return effect
        }

        fun edgeFor(edge: Int): SpyEdgeEffect? = edges[edge]
    }
}
