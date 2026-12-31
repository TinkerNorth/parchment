// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.home

import android.view.View.MeasureSpec
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import mobi.parchment.showcase.ui.shell.ShowcaseAppRoot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class HomeSpotlightPlacementTest {
    @Test
    fun belowTheBreakpointTheCardsStack() = assertStacked(339, 1f)

    @Test
    fun atTheBreakpointTheCardsShareARow() = assertRow(LayoutDirection.Ltr)

    @Test
    fun atTheBreakpointRtlPlacesTheGalleryOnTheRight() = assertRow(LayoutDirection.Rtl)

    @Test
    fun largeTextStacksTheCardsEvenAtTheBreakpoint() = assertStacked(340, 1.75f)

    private fun assertStacked(
        width: Int,
        fontScale: Float,
    ) {
        val (gallery, spatial) = firstPlacement(width, fontScale = fontScale)
        assertEquals(20f, gallery.left, 0f)
        assertEquals(width - 20f, gallery.right, 0f)
        assertEquals(gallery.left, spatial.left, 0f)
        assertEquals(gallery.right, spatial.right, 0f)
        assertTrue(gallery.bottom < spatial.top)
    }

    private fun assertRow(direction: LayoutDirection) {
        val (gallery, spatial) = firstPlacement(340, direction)
        val (left, right) = if (direction == LayoutDirection.Ltr) gallery to spatial else spatial to gallery
        assertEquals(20f, left.left, 0f)
        assertEquals(320f, right.right, 0f)
        assertEquals(left.top, right.top, 0f)
        assertEquals(left.width, right.width, 0f)
        assertTrue(left.right < right.left)
    }

    private fun firstPlacement(
        width: Int,
        direction: LayoutDirection = LayoutDirection.Ltr,
        fontScale: Float = 1f,
    ): Pair<Rect, Rect> =
        Robolectric.buildActivity(ComponentActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            val home = ComposeView(activity)
            activity.setContentView(home)
            home.setContent {
                CompositionLocalProvider(
                    LocalDensity provides Density(1f, fontScale),
                    LocalLayoutDirection provides direction,
                ) {
                    ShowcaseAppRoot()
                }
            }

            // A later frame can correct the width. Inspect the first placement before advancing the looper.
            fun exact(px: Int) = MeasureSpec.makeMeasureSpec(px, MeasureSpec.EXACTLY)
            home.measure(exact(width), exact(1300))
            home.layout(0, 0, width, 1300)
            val owner = (home.getChildAt(0) as RootForTest).semanticsOwner
            val nodes = owner.getAllSemanticsNodes(mergingEnabled = false)

            fun bounds(tag: String): Rect {
                val node = nodes.single { it.config.getOrNull(SemanticsProperties.TestTag) == tag }
                return node.boundsInRoot.also { assertTrue("$tag has empty bounds $it", !it.isEmpty) }
            }
            bounds("home:spotlight_gallery") to bounds("home:spotlight_spatial")
        }
}
