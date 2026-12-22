// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import androidx.core.view.children
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.CarouselStyle
import mobi.parchment.compose.CollectionRows
import mobi.parchment.compose.Photos
import mobi.parchment.compose.ShelfConsumerActivity
import mobi.parchment.widget.adapterview.MaskedCarouselView.Preset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val WIDTH = 96
private const val HEIGHT = 80
private val hero = CarouselStyle(Preset.HERO, 72)
private val browse = CarouselStyle(Preset.MULTI_BROWSE, 25)

@RunWith(AndroidJUnit4::class)
class NativeCarouselTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun scrollToIndexRevealsTheLastCardAndReturnsInBothDirections() {
        activity.scenario.onActivity { screen ->
            for (direction in LayoutDirection.entries) {
                Strip(screen, hero, direction).compareDestinations(256)
                Strip(screen, browse, direction).compareDestinations(108)
            }
        }
    }

    @Test
    fun invalidIndicesLeaveAPartlyOpenedPreviewInPlace() {
        activity.scenario.onActivity { screen ->
            val strip = Strip(screen, hero)
            val expected = strip.view(17)
            strip.compose(0)
            val action = strip.scrollToIndex
            val range = strip.window[SemanticsProperties.HorizontalScrollAxisRange]
            assertEquals(
                17f,
                runBlocking {
                    strip.carousel.scroll.state
                        .scrollBy(17f)
                },
                0f,
            )
            for (index in listOf(-1, 5, Int.MAX_VALUE)) {
                assertFalse(action(index))
                assertEquals(17f, range.value(), 0f)
                assertEquals(expected, strip.visible())
            }
        }
    }

    @Test
    fun emptyAndSingleCardCollectionsHaveNoScrollDistance() {
        activity.scenario.onActivity { screen ->
            val empty = Strip(screen, hero, count = 0)
            assertTrue(empty.compose(0).isEmpty())
            empty.assertRange(0, 0)
            assertFalse(empty.scrollToIndex(0))
            val single = Strip(screen, browse, count = 1)
            val first = single.compose(0)
            single.assertRange(0, 0)
            assertTrue(single.scrollToIndex(0))
            assertFalse(single.scrollToIndex(1))
            assertEquals(first, single.visible())
        }
    }

    @Test
    fun resizingUpdatesTheRangeAndRejectsRequestsWhileCollapsedOrDisposed() {
        activity.scenario.onActivity { screen ->
            val strip = Strip(screen, hero)
            strip.compose(256)
            val action = strip.scrollToIndex
            strip.assertRange(256, 256)
            strip.resize(72, HEIGHT)
            strip.assertRange(192, 192, width = 72)
            strip.resize(0, HEIGHT)
            assertFalse(action(4))
            strip.resize(WIDTH, 0)
            assertFalse(action(4))
            strip.resize(WIDTH, HEIGHT)
            assertTrue(action(4))
            strip.assertRange(256, 256)
            screen.setContentView(View(screen))
            assertFalse(action(0))
        }
    }

    @Test
    fun retainedSemanticsFollowResizeButCannotScrollAnotherHost() {
        activity.scenario.onActivity { screen ->
            val strip = Strip(screen, hero)
            strip.compose(0)
            val original = strip.window
            val stale = strip.scrollToIndex
            strip.assertRange(0, 256, source = original)
            strip.resize(72, HEIGHT)
            strip.assertRange(0, 192, width = 72, source = original)
            screen.setContentView(View(screen))
            strip.remount()
            assertTrue(strip.scrollToIndex(4))
            assertFalse(stale(0))
            strip.assertRange(256, 256)
        }
    }

    @Test
    fun indexNavigationComposesOnlyTheFirstAndLastWindowsOfAHugeAlbum() {
        activity.scenario.onActivity { screen ->
            val strip = Strip(screen, hero, count = Int.MAX_VALUE)
            val last = Int.MAX_VALUE - 1
            assertEquals(setOf(0, 1), strip.compose(0).keys)
            assertEquals(Int.MAX_VALUE, strip.window[SemanticsProperties.CollectionInfo].columnCount)
            assertTrue(strip.scrollToIndex(last))
            assertEquals(setOf(last - 1, last), strip.visible().keys)
            assertEquals(setOf(0, 1, last - 1, last), strip.composed)
            assertEquals(last * 64L, strip.carousel.scroll.offset)
            val range = strip.window[SemanticsProperties.HorizontalScrollAxisRange]
            assertEquals(range.maxValue(), range.value(), 0f)
            assertEquals(
                -1f,
                runBlocking {
                    strip.carousel.scroll.state
                        .scrollBy(-1f)
                },
                0f,
            )
            assertTrue(range.value() < range.maxValue())
            assertTrue(strip.scrollToIndex(last - 1))
            assertTrue(range.value() < range.maxValue())
            assertTrue(strip.scrollToIndex(last))
            assertEquals(range.maxValue(), range.value(), 0f)
        }
    }

    @Test
    fun focalAndPhysicalEdgeJumpsMatchFiniteViewPlacement() {
        activity.scenario.onActivity { screen ->
            for (style in listOf(hero, browse)) {
                for (direction in LayoutDirection.entries) {
                    val strip = Strip(screen, style, direction)
                    val expected = strip.view(0, edge = 21)
                    strip.compose(0)
                    strip.carousel.jump(2, 21)
                    assertEquals(expected, strip.visible())
                    assertEquals(21, strip.visible().getValue(2).left)
                    strip.carousel.jump(2)
                    assertEquals(2, strip.visible().keys.min())
                }
            }
        }
    }

    @Test
    fun aFreeDragCrossesTheStepAndStopsAtTheFiniteTail() {
        activity.scenario.onActivity { screen ->
            val strip = Strip(screen, hero)
            strip.compose(0)
            val state = strip.carousel.scroll.state
            runBlocking {
                assertEquals(63f, state.scrollBy(63f), 0f)
                assertEquals(Card(1, 65, 1, 64), strip.visible().getValue(1))
                assertEquals(1f, state.scrollBy(1f), 0f)
                assertEquals(Card(0, 64, 0, 64), strip.visible().getValue(1))
                assertEquals(1f, state.scrollBy(1f), 0f)
                assertEquals(Card(0, 63, 0, 64), strip.visible().getValue(1))
                assertEquals(191f, state.scrollBy(500f), 0f)
                assertEquals(Card(32, 96, 32, 64), strip.visible().getValue(4))
                assertEquals(0f, state.scrollBy(1f), 0f)
                assertEquals(-256f, state.scrollBy(-500f), 0f)
                assertEquals(0f, state.scrollBy(-1f), 0f)
            }
        }
    }

    @Test
    fun zeroMotionScaleOpensThePreviewWithoutRunningTheTween() {
        activity.scenario.onActivity { screen ->
            val strip = Strip(screen, hero)
            strip.compose(0)
            val clock = LimitedClock()
            runBlocking(clock + NoMotion) {
                val state = strip.carousel.scroll.state
                assertEquals(32f, state.animateScrollBy(32f, tween(500)), 0f)
                assertEquals(Card(32, 80, 24, 64), strip.visible().getValue(1))
                assertEquals(32f, state.scrollBy(32f), 0f)
                assertEquals(Card(0, 64, 0, 64), strip.visible().getValue(1))
            }
        }
    }

    @Test
    fun draggingTowardLaterCardsOpensThePreviewInBothDirections() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        for (direction in LayoutDirection.entries) {
            lateinit var strip: Strip
            activity.scenario.onActivity { screen ->
                strip = Strip(screen, hero, direction)
                assertEquals(32, strip.compose(0).getValue(1).exposed)
            }
            instrumentation.waitForIdleSync()
            activity.scenario.onActivity { strip.drag() }
            instrumentation.waitForIdleSync()
            activity.scenario.onActivity {
                val opened = strip.visible().getValue(1).exposed
                assertTrue("Preview after a $direction drag was $opened px", opened > 32)
            }
        }
    }

    @Test
    fun heroOpensTheSameFullWidthSourceAtItsCenter() {
        activity.scenario.onActivity { screen ->
            val strip = Strip(screen, hero)
            assertEquals(Card(64, 96, 48, 64), strip.compare(0).getValue(1))
            assertEquals(Card(32, 80, 24, 64), strip.compare(32).getValue(1))
            assertEquals(Card(0, 64, 0, 64), strip.compare(64).getValue(1))
            assertEquals(Card(32, 96, 32, 64), strip.compare(256).getValue(4))
        }
    }

    @Test
    fun bothPresetsMatchTheViewInEitherDirection() {
        activity.scenario.onActivity { screen ->
            for (style in listOf(hero, browse)) {
                for (direction in LayoutDirection.entries) {
                    val strip = Strip(screen, style, direction)
                    for (distance in listOf(0, 1, 19, 63, 100, 300)) strip.compare(distance)
                }
            }
        }
    }

    @Test
    fun emptySingleAndDeepWindowsOnlyPlaceExposedCards() {
        activity.scenario.onActivity { screen ->
            assertTrue(Strip(screen, hero, count = 0).compose(0).isEmpty())
            val single = Strip(screen, browse, count = 1)
            assertEquals(mapOf(0 to Card(0, 96, 0, 96)), single.compare(0))
            val end = Strip(screen, hero, count = Int.MAX_VALUE).compose(Long.MAX_VALUE)
            assertEquals(setOf(Int.MAX_VALUE - 2, Int.MAX_VALUE - 1), end.keys)
            assertEquals(Card(32, 96, 32, 64), end.getValue(Int.MAX_VALUE - 1))
        }
    }

    @Test
    fun oddCropRoundsTowardTheCenterAndLeavesTheRestingGapClear() {
        activity.scenario.onActivity { screen ->
            val strip = Strip(screen, hero, spacing = 3)
            val windows = strip.compose(0)
            assertEquals(Card(0, 61, 0, 61), windows.getValue(0))
            assertEquals(Card(64, 96, 50, 61), windows.getValue(1))
            assertEquals(android.graphics.Color.TRANSPARENT, strip.pixels()[62, 40])
        }
    }

    @Test
    fun roundedPreviewClipsItsOwnCornersAndKeepsTheMiddle() {
        activity.scenario.onActivity { screen ->
            val square = Strip(screen, hero).pixels()
            val round = Strip(screen, hero.copy(cornerRadiusPx = 24f)).pixels()
            assertEquals(android.graphics.Color.RED, square[64, 0])
            assertEquals(android.graphics.Color.TRANSPARENT, round[64, 0])
            assertEquals(android.graphics.Color.RED, round[64, 40])
            assertEquals(android.graphics.Color.RED, round[80, 3])
        }
    }
}

private object NoMotion : MotionDurationScale {
    override val scaleFactor = 0f
}

private class LimitedClock : MonotonicFrameClock {
    private var frames = 0

    override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
        check(++frames <= 2) { "A zero-duration animation kept asking for frames" }
        return onFrame(frames * 16_000_000L)
    }
}

private data class Card(
    val left: Int,
    val right: Int,
    val source: Int,
    val width: Int,
) {
    val exposed get() = right - left
}

private class Strip(
    private val screen: ShelfConsumerActivity,
    private val style: CarouselStyle,
    private val direction: LayoutDirection = LayoutDirection.Ltr,
    private val count: Int = 5,
    private val spacing: Int = 0,
) {
    private val rtl = direction == LayoutDirection.Rtl
    private lateinit var host: ComposeView
    lateinit var carousel: NativeCarousel
        private set

    val composed = mutableSetOf<Int>()
    val window: SemanticsConfiguration
        get() {
            val owner = (host.getChildAt(0) as RootForTest).semanticsOwner
            return owner.rootSemanticsNode.children
                .single()
                .config
        }
    val scrollToIndex get() = checkNotNull(window[SemanticsActions.ScrollToIndex].action)

    fun compareDestinations(maximum: Int) {
        val first = view(0)
        val last = view(maximum)
        assertEquals(first, compose(0))
        val info = window[SemanticsProperties.CollectionInfo]
        assertEquals(1, info.rowCount)
        assertEquals(count, info.columnCount)
        assertTrue(window[SemanticsProperties.IsTraversalGroup])
        assertTrue(window[SemanticsActions.ScrollBy].action != null)
        val action = scrollToIndex
        assertRange(0, maximum)
        assertTrue(action(count - 1))
        assertRange(maximum, maximum)
        assertEquals(last, visible())
        val card = last.getValue(count - 1)
        assertEquals(card.width, card.exposed)
        assertTrue(action(0))
        assertRange(0, maximum)
        assertEquals(first, visible())
    }

    fun assertRange(
        offset: Int,
        maximum: Int,
        width: Int = WIDTH,
        source: SemanticsConfiguration = window,
    ) {
        val range = source[SemanticsProperties.HorizontalScrollAxisRange]
        assertFalse(range.reverseScrolling)
        assertEquals(offset.toFloat(), range.value(), 0f)
        assertEquals(maximum.toFloat(), range.maxValue(), 0f)
        val viewport = mutableListOf<Float>()
        assertTrue(checkNotNull(source[SemanticsActions.GetScrollViewportLength].action)(viewport))
        assertEquals(listOf(width.toFloat()), viewport)
    }

    fun resize(
        width: Int,
        height: Int,
    ) {
        val widthSpec = MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY)
        host.measure(widthSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
        host.layout(0, 0, width, height)
    }

    fun compare(distance: Int): Map<Int, Card> {
        val expected = view(distance)
        val actual = compose(distance.toLong())
        assertEquals("$style $direction at $distance", expected, actual)
        return actual
    }

    fun view(
        distance: Int,
        edge: Int? = null,
    ): Map<Int, Card> {
        val carousel = MaskedCarouselView<Photos>(screen)
        carousel.layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        carousel.preset = style.preset
        carousel.preferredCardWidth = style.preferredCardWidthPx
        carousel.adapter = Photos(CollectionRows(1L), count)
        if (edge != null) carousel.scrollToPositionWithOffset(2, edge)
        mount(carousel)
        carousel.scrollByPixels(if (rtl) -distance else distance)
        return carousel.children.associate { tile ->
            val source = CarouselWindow.contentOf(tile)
            carousel.getPositionForView(tile) to Card(tile.left, tile.right, tile.left + source.left, source.width)
        }
    }

    fun compose(distance: Long): Map<Int, Card> {
        draw(distance)
        return visible()
    }

    fun drag() {
        val start = SystemClock.uptimeMillis()

        fun send(
            action: Int,
            time: Long,
            x: Float,
        ) {
            val pointer = MotionEvent.obtain(start, start + time, action, if (rtl) WIDTH - x else x, 40f, 0)
            try {
                host.dispatchTouchEvent(pointer)
            } finally {
                pointer.recycle()
            }
        }
        send(MotionEvent.ACTION_DOWN, 0, 84f)
        send(MotionEvent.ACTION_MOVE, 16, 48f)
        send(MotionEvent.ACTION_MOVE, 32, 30f)
        send(MotionEvent.ACTION_CANCEL, 48, 30f)
    }

    fun visible(): Map<Int, Card> {
        val root = host.getChildAt(0) as RootForTest
        val nodes = cards(root.semanticsOwner.rootSemanticsNode)
        return nodes.associate { tile ->
            val bounds = tile.boundsInRoot
            val card = Card(bounds.left.toInt(), bounds.right.toInt(), tile.positionInRoot.x.toInt(), tile.size.width)
            tile.config[SemanticsProperties.TestTag].toInt() to card
        }
    }

    private fun cards(node: SemanticsNode): List<SemanticsNode> =
        when {
            !node.layoutInfo.isPlaced -> emptyList()
            node.config.getOrNull(SemanticsProperties.TestTag) != null -> listOf(node)
            else -> node.children.flatMap(::cards)
        }

    fun pixels(): Bitmap {
        val bitmap = createBitmap(WIDTH, HEIGHT)
        draw(0)
        host.draw(Canvas(bitmap))
        return bitmap
    }

    private fun draw(distance: Long) {
        carousel = NativeCarousel(count, style, distance, spacing) { Artwork(it) }
        remount()
    }

    fun remount() {
        host = ComposeView(screen)
        host.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                carousel.Content()
            }
        }
        mount(host)
    }

    @Composable
    private fun Artwork(index: Int) {
        SideEffect { composed += index }
        Box(Modifier.fillMaxSize().background(Color.Red).testTag(index.toString()))
    }

    private fun mount(view: View) {
        screen.setContentView(view, ViewGroup.LayoutParams(WIDTH, HEIGHT))
        val width = MeasureSpec.makeMeasureSpec(WIDTH, MeasureSpec.EXACTLY)
        view.measure(width, MeasureSpec.makeMeasureSpec(HEIGHT, MeasureSpec.EXACTLY))
        view.layout(0, 0, WIDTH, HEIGHT)
    }
}
