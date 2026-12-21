// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview

import android.graphics.Rect
import android.view.View.MeasureSpec
import android.view.ViewGroup
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ComposeViewContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.ShelfConsumerActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private val photoToken = SemanticsPropertyKey<Any>("PhotoToken")

@RunWith(AndroidJUnit4::class)
class LazyJustifiedGridTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun photosKeepTheirFullSizeAcrossAnEmptyGapAndClampAtTheTail() {
        activity.scenario.onActivity { screen ->
            val scene = PhotoScene(screen, PhotoItems(5), 100, 5)
            scene.resize(315, 5)
            scene.move(101f)
            assertEquals(setOf(0, 1, 2), scene.photos.keys)
            assertEquals(Rect(107, -101, 208, 1), scene.bounds(1))
            val clipped = scene.photos.getValue(1)
            assertEquals(1f, clipped.boundsInRoot.height, 0f)
            scene.move(1f)
            assertTrue(scene.photos.isEmpty())
            scene.move(5f)
            assertEquals(setOf(3, 4), scene.photos.keys)
            assertEquals(Rect(105, 0, 205, 100), scene.bounds(4))
            scene.move(1_000f, 95f)
            assertEquals(Rect(0, -95, 100, 5), scene.bounds(3))
            assertFalse(scene.grid.scroll.canScrollForward)
            scene.move(-1_000f, -202f)
            assertFalse(scene.grid.scroll.canScrollBackward)
        }
    }

    @Test
    fun rtlMirrorsUnequalPhotosAndAlignsTheUnderfilledRowToTheRight() {
        activity.scenario.onActivity { screen ->
            val items = PhotoItems(3, 0.5f, 2f, 2f)
            val scene = PhotoScene(screen, items, 108, 0, LayoutDirection.Rtl)
            scene.resize(270, 216)
            assertEquals(Rect(216, 0, 270, 108), scene.bounds(0))
            assertEquals(Rect(0, 0, 216, 108), scene.bounds(1))
            assertEquals(Rect(54, 108, 270, 216), scene.bounds(2))
        }
    }

    @Test
    fun crossingOnePixelAddsOnlyTheNextIntersectingRow() {
        activity.scenario.onActivity { screen ->
            val items = PhotoItems(100_003)
            val scene = PhotoScene(screen, items, 100, 0)
            scene.resize(300, 100)
            assertEquals(setOf(0, 1, 2), items.measured)
            assertEquals(items.measured, items.composed)
            scene.move(0.25f)
            scene.move(0.75f)
            assertEquals((0..5).toSet(), scene.photos.keys)
            assertEquals((0..5).toSet(), items.measured)
            assertEquals(items.measured, items.composed)
            assertEquals(Rect(200, 99, 300, 199), scene.bounds(5))
            assertTrue(scene.grid.scroll.canScrollForward)
        }
    }

    @Test
    fun unboundedDimensionsAndMutatedSnapshotsFailBeforeComposition() {
        activity.scenario.onActivity { screen ->
            val bounded = MeasureSpec.makeMeasureSpec(300, MeasureSpec.EXACTLY)
            val unbounded = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            val items = PhotoItems(5)
            screen.reject(LazyJustifiedGrid(items, 100, 0), bounded, unbounded)
            screen.reject(LazyJustifiedGrid(items, 100, 0), unbounded, bounded)
            val stale = LazyJustifiedGrid(items, 100, 0)
            items.itemCount++
            screen.reject(stale, bounded, bounded)
            assertTrue(items.composed.isEmpty())
        }
    }

    private fun ShelfConsumerActivity.reject(
        grid: LazyJustifiedGrid,
        width: Int,
        height: Int,
    ) {
        val host = ComposeView(this)
        host.setContent { grid.Content() }
        host.createComposition(ComposeViewContext(findViewById(android.R.id.content)))
        try {
            assertThrows(IllegalArgumentException::class.java) { host.measure(width, height) }
        } finally {
            host.disposeComposition()
        }
    }

    @Test
    fun resizingWithinAGapKeepsTheNearestRowsSignedEdge() {
        activity.scenario.onActivity { screen ->
            val scene = PhotoScene(screen, PhotoItems(5), 100, 5)
            scene.resize(315, 1)
            scene.move(106f)
            assertTrue(scene.photos.isEmpty())
            scene.resize(205, 1)
            assertTrue(scene.photos.isEmpty())
            scene.move(1f)
            assertEquals(setOf(2, 3), scene.photos.keys)
            assertEquals(0, scene.bounds(3).top)
        }
    }

    @Test
    fun aColdJumpMeasuresOnlyTheSelectedRowAndWidthChangesKeepItsClippedPhoto() {
        activity.scenario.onActivity { screen ->
            val items = PhotoItems(100_003)
            val scene = PhotoScene(screen, items, 100, 0)
            scene.resize(300, 51)
            items.measured.clear()
            items.composed.clear()
            scene.grid.jump(15_001, -7)
            assertEquals(setOf(15_000, 15_001, 15_002), items.measured)
            assertEquals(items.measured, items.composed)
            assertEquals(Rect(100, -7, 200, 93), scene.bounds(15_001))
            val token = scene.token(15_000)
            scene.resize(200, 51)
            assertEquals(setOf(15_000, 15_001), scene.photos.keys)
            assertEquals(Rect(0, -7, 100, 93), scene.bounds(15_000))
            assertSame(token, scene.token(15_000))
            scene.resize(0, 51)
            assertTrue(scene.photos.isEmpty())
            scene.resize(300, 51)
            assertEquals(Rect(0, -7, 100, 93), scene.bounds(15_000))
        }
    }

    @Test
    fun appendingAPanoramaMovesThePreviousRowButKeepsTheClippedPhoto() {
        activity.scenario.onActivity { screen ->
            val initial = PhotoItems(4, 1.2f, 1.2f, 1.4f, 1.4f)
            val scene = PhotoScene(screen, initial, 20, 0)
            scene.resize(60, 10)
            scene.grid.jump(3, -2)
            assertEquals(setOf(3), scene.photos.keys)
            assertEquals(-2, scene.bounds(3).top)
            val token = scene.token(3)
            val expanded = PhotoItems(5, 1.2f, 1.2f, 1.4f, 1.4f, 5f)
            scene.grid.append(expanded)
            assertEquals(setOf(2, 3), scene.photos.keys)
            assertEquals(-2, scene.bounds(3).top)
            assertSame(token, scene.token(3))
            scene.move(-100f, -27f)
            scene.move(100f, 48f)
            assertEquals(setOf(4), scene.photos.keys)
            assertEquals(Rect(0, -2, 60, 10), scene.bounds(4))
            assertTrue(4 in expanded.composed)
            assertFalse(4 in initial.composed)
        }
    }

    @Test
    fun emptyAndCollapsedGridsComposeNothingAndConsumeNoScroll() {
        activity.scenario.onActivity { screen ->
            val items = PhotoItems(5)
            val scene = PhotoScene(screen, items, 100, 5)
            scene.resize(0, 100)
            scene.move(5f, 0f)
            scene.resize(300, 0)
            scene.move(5f, 0f)
            assertTrue(items.composed.isEmpty())
            val empty = PhotoScene(screen, PhotoItems(0), 100, 5)
            empty.resize(300, 100)
            assertTrue(empty.photos.isEmpty())
            empty.move(5f, 0f)
        }
    }
}

private class PhotoScene(
    screen: ShelfConsumerActivity,
    items: PhotoItems,
    target: Int,
    gap: Int,
    direction: LayoutDirection = LayoutDirection.Ltr,
) {
    val grid = LazyJustifiedGrid(items, target, gap)
    private val host = ComposeView(screen)
    val photos: Map<Int, SemanticsNode>
        get() {
            val root = host.getChildAt(0) as RootForTest
            return buildMap { collect(root.semanticsOwner.rootSemanticsNode, this) }
        }

    init {
        host.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) { grid.Content() }
        }
        screen.setContentView(host, ViewGroup.LayoutParams(0, 0))
    }

    fun resize(
        width: Int,
        height: Int,
    ) {
        val widthSpec = MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY)
        host.measure(widthSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
        host.layout(0, 0, width, height)
    }

    fun bounds(position: Int): Rect {
        val photo = photos.getValue(position)
        val origin = photo.positionInRoot
        val left = origin.x.toInt()
        val top = origin.y.toInt()
        return Rect(left, top, left + photo.size.width, top + photo.size.height)
    }

    fun token(position: Int): Any {
        val photo = photos.getValue(position)
        return photo.config[photoToken]
    }

    fun move(
        delta: Float,
        expected: Float = delta,
    ) {
        assertEquals(expected, runBlocking { grid.scroll.scrollBy(delta) }, 0f)
    }

    private fun collect(
        node: SemanticsNode,
        result: MutableMap<Int, SemanticsNode>,
    ) {
        val tag = node.config.getOrNull(SemanticsProperties.TestTag)
        if (tag != null && node.layoutInfo.isPlaced) result[tag.toInt()] = node
        for (child in node.children) collect(child, result)
    }
}

private class PhotoItems(
    override var itemCount: Int,
    private vararg val ratios: Float,
) : JustifiedItems {
    val measured = mutableSetOf<Int>()
    val composed = mutableSetOf<Int>()

    override fun idAt(position: Int): Long = 4_294_967_300L + position

    override fun positionForStableId(id: Long): Int {
        val position = id - idAt(0)
        return if (position in 0L until itemCount.toLong()) position.toInt() else -1
    }

    override fun getItemAspectRatio(position: Int): Float = if (ratios.isEmpty()) 1f else ratios[position]

    @Composable
    override fun Item(
        index: Int,
        key: Any,
    ) {
        val token = remember { Any() }
        SideEffect {
            assertEquals(idAt(index), key)
            composed += index
        }
        val tag = Modifier.testTag(index.toString()).semantics { this[photoToken] = token }
        Layout(modifier = tag) { _, bounds ->
            measured += index
            layout(bounds.minWidth, bounds.minHeight) {}
        }
    }
}
