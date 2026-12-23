// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview

import android.graphics.Rect
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mobi.parchment.compose.ShelfConsumerActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.roundToInt

private const val MINIMUM = 67
private const val GAP = 4
internal const val TWO_LANE_WIDTH = 2 * MINIMUM + GAP
private const val HEIGHT = 151
private const val BASE = 4_294_967_296L
private val order = List(200) { BASE + it }

@RunWith(AndroidJUnit4::class)
class AdaptiveMasonryTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun onlyStableLongKeysResolveAgainstTheCurrentSnapshot() {
        val first = MasonryAlbum(listOf(BASE, 0L, Long.MAX_VALUE), FocusRequester())
        val edited = MasonryAlbum(listOf(Long.MAX_VALUE, BASE), FocusRequester())
        assertEquals(BASE, first.getKey(0))
        assertEquals(1, first.getIndex(0L))
        assertEquals(-1, first.getIndex(0))
        assertEquals(1, edited.getIndex(first.getKey(0)))
        assertEquals(0, edited.getIndex(Long.MAX_VALUE))
        assertEquals(-1, edited.getIndex(0L))
    }

    @Test
    fun measuredPhotosMatchStaggeredGridAcrossTheLaneThresholdAndAfterScrolling() {
        activity.scenario.onActivity { screen ->
            for (width in listOf(208, 209, 211)) {
                for (direction in LayoutDirection.entries) {
                    val standard = MasonryFrames(screen, width, direction)
                    val expected = standard.capture(standard = true)
                    val masonry = MasonryFrames(screen, width, direction)
                    val actual = masonry.capture(standard = false)
                    assertEquals("width=$width direction=$direction", expected, actual)
                    for (frame in actual) {
                        val first = frame.getValue(BASE)
                        if (direction == LayoutDirection.Rtl) {
                            assertEquals(width, first.right)
                        } else {
                            assertEquals(0, first.left)
                        }
                    }
                    assertEquals(if (width < 209) 2 else 3, actual.first().values.count { it.top == 0 })
                    assertEquals(-17, actual.last().getValue(BASE).top)
                }
            }
        }
    }

    @Test
    fun accessibilityRangeUpdatesOnReplacementAndEmptyContent() {
        activity.scenario.onActivity { screen ->
            val frames = MasonryFrames(screen, MINIMUM, LayoutDirection.Rtl)
            frames.attach(standard = false)
            val config = frames.window
            assertTrue(config[SemanticsProperties.IsTraversalGroup])
            val viewport = mutableListOf<Float>()
            assertTrue(checkNotNull(config[SemanticsActions.GetScrollViewportLength].action)(viewport))
            assertEquals(listOf(HEIGHT.toFloat()), viewport)
            val range = config[SemanticsProperties.VerticalScrollAxisRange]
            assertEquals(0f, range.value(), 0f)
            assertTrue(range.value() < range.maxValue())
            frames.grid.jump(0, -17)
            assertEquals(17f, range.value(), 0f)
            frames.grid.submit(MasonryAlbum(order.take(1), frames.start), 1)
            assertEquals(0f, range.value(), 0f)
            assertEquals(0f, range.maxValue(), 0f)
            frames.grid.submit(MasonryAlbum(emptyList(), frames.start), 0)
            assertEquals(0f, range.maxValue(), 0f)
            frames.grid.submit(MasonryAlbum(order, frames.start), 0)
            assertTrue(range.value() < range.maxValue())
        }
    }

    @Test
    fun accessibilityDoesNotPackTheAlbumOrLoseTheLastPixelBeyondFloatPrecision() {
        activity.scenario.onActivity { screen ->
            val frames = MasonryFrames(screen, MINIMUM, LayoutDirection.Ltr, fixedRatio = MINIMUM / 131072f)
            frames.attach(standard = false)
            val range = frames.window[SemanticsProperties.VerticalScrollAxisRange]
            assertTrue(range.maxValue() > range.value())
            assertEquals(setOf(0), frames.photos.requested)
            frames.grid.jump(order.lastIndex, -131072)
            val end = frames.grid.scroll.offset
            assertTrue(end > (1L shl 24))
            assertEquals(end.toFloat(), range.value(), 0f)
            assertEquals(range.value(), range.maxValue(), 0f)
            frames.grid.scroll.jump(end - 1)
            assertEquals(end - 1, frames.grid.scroll.offset)
            assertTrue(range.value() < range.maxValue())
            frames.grid.scroll.jump(end)
            assertEquals(range.value(), range.maxValue(), 0f)
        }
    }

    @Test
    fun focusDescendsTheShortLaneInBothGrids() {
        activity.scenario.onActivity { screen ->
            for (standard in listOf(true, false)) {
                val frames = MasonryFrames(screen, 211, LayoutDirection.Ltr)
                frames.attach(standard)
                assertTrue(frames.start.requestFocus())
                assertEquals(BASE + 1, frames.focused)
                for (key in listOf(BASE + 3, BASE + 5)) {
                    assertTrue(frames.manager.moveFocus(FocusDirection.Down))
                    assertEquals(key, frames.focused)
                }
            }
        }
    }

    @Test
    fun zeroWidthDefersRestorationButConfirmedEmptyWhileDetachedDropsTheAnchor() {
        activity.scenario.onActivity { screen ->
            val frames = MasonryFrames(screen, 211, LayoutDirection.Ltr)
            frames.attach(standard = false)
            frames.grid.jump(0, -17)
            frames.resize(0)
            frames.resize(211)
            assertEquals(-17, frames.bounds.getValue(BASE).top)
            screen.setContentView(View(screen))
            frames.grid.submit(MasonryAlbum(emptyList(), frames.start), 0)
            frames.grid.submit(MasonryAlbum(order, frames.start), 0)
            frames.attach(standard = false)
            assertEquals(0, frames.bounds.getValue(BASE).top)
        }
    }

    @Test
    fun prependAndResizeKeepTheClippedPhotoAndTheMovedFocusTarget() {
        activity.scenario.onActivity { screen ->
            val frames = MasonryFrames(screen, 211, LayoutDirection.Ltr)
            frames.attach(standard = false)
            frames.grid.jump(0, -17)
            assertTrue(frames.start.requestFocus())
            val prefix = listOf(BASE + 200, BASE + 206, BASE + 212)
            frames.grid.submit(MasonryAlbum(prefix + order, frames.start), 0)
            assertEquals(BASE + 1, frames.focused)
            assertEquals(Rect(144, -17, 211, 117), frames.bounds.getValue(BASE))
            frames.resize(208)
            assertEquals(BASE + 1, frames.focused)
            assertEquals(Rect(106, -17, 208, 187), frames.bounds.getValue(BASE))
            assertEquals(Rect(0, -17, 102, 85), frames.bounds.getValue(BASE + 212))
            frames.grid.submit(MasonryAlbum(order, frames.start), 0)
            assertEquals(Rect(106, -17, 208, 85), frames.bounds.getValue(BASE + 2))
        }
    }
}

internal class MasonryFrames(
    private val screen: ShelfConsumerActivity,
    private val width: Int,
    private val direction: LayoutDirection,
    fixedRatio: Float? = null,
) {
    private val host = ComposeView(screen)
    val start = FocusRequester()
    val photos = MasonryAlbum(order, start, fixedRatio)
    private val reference = LazyStaggeredGridState()
    val grid = AdaptiveMasonry(MINIMUM, GAP, photos)
    lateinit var manager: FocusManager

    private class Capture {
        val bounds = mutableMapOf<Long, Rect>()
        var focused: Long? = null
    }

    val window: SemanticsConfiguration
        get() {
            val owner = (host.getChildAt(0) as RootForTest).semanticsOwner
            return owner.rootSemanticsNode.children
                .single()
                .config
        }
    val focused: Long? get() = snapshot().focused
    val bounds: Map<Long, Rect> get() = snapshot().bounds

    private fun snapshot(): Capture {
        val root = host.getChildAt(0) as RootForTest
        // A scroll within the same set of photos can defer placement until snapshot changes apply.
        Snapshot.sendApplyNotifications()
        root.measureAndLayoutForTest()
        val result = Capture()
        collect(root.semanticsOwner.rootSemanticsNode, result)
        return result
    }

    private fun collect(
        node: SemanticsNode,
        result: Capture,
    ) {
        val key = node.config.getOrNull(SemanticsProperties.TestTag)?.toLong()
        if (key != null && node.layoutInfo.isPlaced) {
            val left = node.positionInRoot.x.roundToInt()
            val top = node.positionInRoot.y.roundToInt()
            if (top < host.height && top + node.size.height > 0) {
                val box = Rect(left, top, left + node.size.width, top + node.size.height)
                check(result.bounds.put(key, box) == null) { "Duplicate visible photo $key" }
            }
            if (node.config.getOrNull(SemanticsProperties.Focused) == true) result.focused = key
        }
        for (child in node.children) collect(child, result)
    }

    fun capture(standard: Boolean): List<Map<Long, Rect>> {
        val scroll = if (standard) reference else grid.scroll.state
        attach(standard)
        val initial = bounds
        assertEquals(initial.keys.sorted(), photos.measured.sorted())
        assertEquals(17f, runBlocking { withTimeout(2000) { scroll.scrollBy(17f) } }, 0f)
        val moved = bounds
        assertEquals((initial.keys + moved.keys).sorted(), photos.measured.sorted())
        return listOf(initial, moved)
    }

    fun attach(
        standard: Boolean,
        modifier: Modifier = Modifier,
    ) {
        host.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                manager = LocalFocusManager.current
                if (standard) Standard() else grid.Content(modifier)
            }
        }
        screen.setContentView(host, ViewGroup.LayoutParams(width, HEIGHT))
        resize(width)
    }

    fun resize(
        breadth: Int,
        height: Int = HEIGHT,
    ) {
        val exactWidth = MeasureSpec.makeMeasureSpec(breadth, MeasureSpec.EXACTLY)
        host.measure(exactWidth, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
        host.layout(0, 0, breadth, height)
    }

    @Composable
    private fun Standard() {
        val density = LocalDensity.current
        val minimum = with(density) { MINIMUM.toDp() }
        val gap = with(density) { GAP.toDp() }
        LazyVerticalStaggeredGrid(
            columns = StaggeredGridCells.Adaptive(minimum),
            state = reference,
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalItemSpacing = gap,
        ) {
            items(photos.itemCount, key = photos::idAt) { index ->
                photos.Item(index, photos.idAt(index))
            }
        }
    }
}

internal class MasonryAlbum(
    private val keys: List<Long>,
    private val start: FocusRequester,
    private val fixedRatio: Float? = null,
) : MasonryItems {
    private val positions = keys.withIndex().associate { it.value to it.index }
    val measured = mutableListOf<Long>()
    val requested = mutableSetOf<Int>()

    override val itemCount = keys.size

    override fun idAt(position: Int): Long = keys[position]

    override fun positionForStableId(id: Long): Int = positions[id] ?: -1

    override fun getItemAspectRatio(position: Int): Float {
        requested += position
        return fixedRatio ?: when ((keys[position] - BASE).toInt() % 6) {
            0, 4 -> 0.5f
            1, 3 -> 2f
            else -> 1f
        }
    }

    @Composable
    override fun Item(
        index: Int,
        key: Any,
    ) {
        val tagged = Modifier.testTag(key.toString())
        val target = if (key == BASE + 1) tagged.focusRequester(start) else tagged
        Layout(modifier = target.focusable()) { _, limits ->
            measured += key as Long
            val width = limits.maxWidth
            val height = (width / getItemAspectRatio(index).toDouble()).roundToInt()
            check(height in limits.minHeight..limits.maxHeight) { "Measured height $height outside $limits" }
            layout(width, height) {}
        }
    }
}
