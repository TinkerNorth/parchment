// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview

import android.os.SystemClock
import android.view.KeyEvent
import android.view.View.MeasureSpec
import android.view.ViewGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mobi.parchment.compose.CarouselStyle
import mobi.parchment.compose.ShelfConsumerActivity
import mobi.parchment.widget.adapterview.MaskedCarouselView.Preset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

private const val FOCUS_SIZE = 96
private val focusHero = CarouselStyle(Preset.HERO, 72)
private val focusBrowse = CarouselStyle(Preset.MULTI_BROWSE, 25)

@RunWith(AndroidJUnit4::class)
class CarouselFocusTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun arrowsOpenThePreviewAndReturnToAnAbsentCard() {
        activity.scenario.onActivity { screen ->
            for (direction in LayoutDirection.entries) {
                val strip = FocusStrip(screen, direction)
                strip.focus("0")
                strip.expectHero(0)
                strip.expectPreview(1, 32)
                for (index in 1..4) {
                    strip.arrow(forward = true)
                    strip.expectHero(index)
                }
                strip.expectPreview(3, 32)
                for (index in 3 downTo 0) {
                    strip.arrow(forward = false)
                    strip.expectHero(index)
                }
            }
        }
    }

    @Test
    fun reversingFromTheSecondCardFindsTheUnplacedFirstCard() {
        activity.scenario.onActivity { screen ->
            for (direction in LayoutDirection.entries) {
                val strip = FocusStrip(screen, direction, initial = 64L)
                strip.focus("1")
                strip.expectHero(1)
                strip.arrow(forward = false)
                strip.expectHero(0)
            }
        }
    }

    @Test
    fun shiftTabReachesThePreviousUnplacedCardInAlbumOrder() {
        activity.scenario.onActivity { screen ->
            for (direction in LayoutDirection.entries) {
                val strip = FocusStrip(screen, direction, initial = 64L)
                strip.focus("1")
                strip.tab(backward = true)
                strip.expectHero(0)
            }
        }
    }

    @Test
    fun focusOpensMaskedArtworkAlreadyInsideTheViewport() {
        activity.scenario.onActivity { screen ->
            for (direction in LayoutDirection.entries) {
                val strip = FocusStrip(screen, direction, initial = 32L)
                strip.expectPreview(1, 48)
                strip.focus("1")
                strip.expectHero(1)
            }
        }
    }

    @Test
    fun theHostFocusPivotCannotMaskAnOpenedCard() {
        val screen =
            runBlocking {
                suspendCoroutine<ShelfConsumerActivity> { activity.scenario.onActivity(it::resume) }
            }
        runBlocking(Dispatchers.Main) {
            for (direction in LayoutDirection.entries) {
                val strip = FocusStrip(screen, direction, policy = TvPivot)
                strip.focus("0")
                strip.arrow(forward = true)
                withTimeout(8_000) {
                    do {
                        awaitFrame()
                    } while (strip.carousel.scroll.state.isScrollInProgress)
                }
                strip.expectHero(1)
            }
        }
    }

    @Test
    fun freeMovementKeepsItsOffsetWhileACardRetainsFocus() {
        activity.scenario.onActivity { screen ->
            for (direction in LayoutDirection.entries) {
                val strip = FocusStrip(screen, direction)
                strip.focus("0")
                val movement = strip.carousel.scroll.state
                assertEquals(32f, runBlocking { movement.scrollBy(32f) }, 0f)
                strip.expectFocus("0")
                strip.expectPreview(0, 32)
                assertEquals(32L, strip.carousel.scroll.offset)
            }
        }
    }

    @Test
    fun reversingFromTheLastCardAlsoWorksWithoutSpaceForAPreview() {
        activity.scenario.onActivity { screen ->
            for (direction in LayoutDirection.entries) {
                val strip = FocusStrip(screen, direction, initial = 256L)
                strip.resize(2)
                strip.focus("4")
                strip.expectOpen(4, 2)
                strip.arrow(forward = false)
                strip.expectOpen(3, 2)
                assertEquals(6L, strip.carousel.scroll.offset)
            }
        }
    }

    @Test
    fun multiBrowseMovesOnlyWhenFocusReachesThePreview() {
        activity.scenario.onActivity { screen ->
            for (direction in LayoutDirection.entries) {
                val strip = FocusStrip(screen, direction, style = focusBrowse)
                strip.focus("0")
                strip.arrow(forward = true)
                strip.expectOpen(1, 36)
                assertEquals(0L, strip.carousel.scroll.offset)
                strip.expectPreview(2, 24)
                strip.arrow(forward = true)
                strip.expectOpen(2, 36)
            }
        }
    }

    @Test
    fun resizingKeepsTheFocusedCardFullyExposed() {
        activity.scenario.onActivity { screen ->
            for (direction in LayoutDirection.entries) {
                val strip = FocusStrip(screen, direction, initial = 64L)
                strip.focus("1")
                strip.resize(72)
                strip.expectOpen(1, 48)
                assertEquals(48L, strip.carousel.scroll.offset)
                strip.resize(FOCUS_SIZE)
                strip.expectHero(1)
            }
        }
    }

    @Test
    fun aSearchResultAloneCannotMoveTheFocusedCard() {
        activity.scenario.onActivity { screen ->
            val strip = FocusStrip(screen, LayoutDirection.Ltr, initial = 64L)
            strip.focus("1")
            for (result in listOf(true, false)) {
                val returned =
                    strip.carousel.search(forward = false) {
                        strip.expectCards(0, 1, 2)
                        result
                    }
                assertEquals(result, returned)
                strip.expectHero(1)
            }
        }
    }

    @Test
    fun jumpDuringASearchPlacesTheNewlyVisibleCardOnlyOnce() {
        activity.scenario.onActivity { screen ->
            val strip = FocusStrip(screen, LayoutDirection.Ltr, initial = 64L)
            strip.focus("1")
            strip.carousel.search(forward = false) {
                strip.carousel.jump(0)
                strip.expectCards(0, 1)
            }
            strip.expectCards(0, 1)
            assertEquals(0L, strip.carousel.scroll.offset)
        }
    }

    @Test
    fun searchRevealsTheCardThatActuallyReceivedFocus() {
        activity.scenario.onActivity { screen ->
            val strip = FocusStrip(screen, LayoutDirection.Ltr, initial = 64L)
            strip.focus("1")
            strip.carousel.search(forward = false) { strip.focus("2") }
            strip.expectHero(2)
        }
    }

    @Test
    fun temporaryCardCannotFollowTheCarouselToAnotherHost() {
        activity.scenario.onActivity { screen ->
            val strip = FocusStrip(screen, LayoutDirection.Rtl, initial = 64L)
            strip.focus("1")
            strip.carousel.search(forward = false) { strip.mount() }
            strip.expectCards(1, 2)
            strip.focus("1")
            strip.arrow(forward = false)
            strip.expectHero(0)
        }
    }

    @Test
    fun failedSearchRemovesTheTemporaryCardAndAllowsAnotherAttempt() {
        activity.scenario.onActivity { screen ->
            val strip = FocusStrip(screen, LayoutDirection.Rtl, initial = 64L)
            strip.focus("1")
            val failure = IllegalStateException("Interrupted search")
            val caught =
                assertThrows(IllegalStateException::class.java) {
                    strip.carousel.search<Unit>(forward = false) {
                        strip.expectCards(0, 1, 2)
                        throw failure
                    }
                }
            assertSame(failure, caught)
            strip.expectHero(1)
            strip.arrow(forward = false)
            strip.expectHero(0)
        }
    }

    @Test
    fun tabAndShiftTabLeaveTheStripAtAlbumBoundaries() {
        activity.scenario.onActivity { screen ->
            for (direction in LayoutDirection.entries) {
                for (count in listOf(1, 5)) {
                    val strip = FocusStrip(screen, direction, count = count)
                    strip.focus("0")
                    strip.tab(backward = true)
                    strip.expectFocus("before")
                    strip.carousel.jump(count - 1)
                    strip.focus((count - 1).toString())
                    strip.tab()
                    strip.expectFocus("after")
                }
            }
        }
    }

    @Test
    fun replacingTheFocusedAlbumReleasesTheOldHostAndAllowsEntry() {
        activity.scenario.onActivity { screen ->
            val old = FocusStrip(screen, LayoutDirection.Ltr, initial = 256L)
            old.focus("4")
            assertTrue(old.carousel.scroll.state.canScrollBackward)
            val replacement = FocusStrip(screen, LayoutDirection.Ltr, count = 1)
            assertFalse(old.carousel.scroll.state.canScrollBackward)
            replacement.focus("before")
            replacement.tab()
            replacement.expectOpen(0, FOCUS_SIZE)
            replacement.tab()
            replacement.expectFocus("after")
        }
    }
}

private object TvPivot : BringIntoViewSpec {
    override fun calculateScrollDistance(
        offset: Float,
        size: Float,
        containerSize: Float,
    ): Float = offset - minOf(containerSize * 0.3f, containerSize - size)
}

private class FocusStrip(
    private val screen: ShelfConsumerActivity,
    private val direction: LayoutDirection,
    style: CarouselStyle = focusHero,
    count: Int = 5,
    initial: Long = 0L,
    private val policy: BringIntoViewSpec? = null,
) {
    private lateinit var host: ComposeView
    val carousel =
        NativeCarousel(count, style, initial, 0) { index ->
            Box(Modifier.fillMaxSize().testTag(index.toString()).focusable())
        }

    init {
        mount()
    }

    fun mount() {
        host = ComposeView(screen)
        host.setContent {
            CompositionLocalProvider(
                LocalLayoutDirection provides direction,
                LocalBringIntoViewSpec provides (policy ?: LocalBringIntoViewSpec.current),
            ) {
                Column(Modifier.fillMaxSize()) {
                    Control("before")
                    carousel.Content(Modifier.weight(1f))
                    Control("after")
                }
            }
        }
        screen.setContentView(host, ViewGroup.LayoutParams(FOCUS_SIZE, FOCUS_SIZE))
        resize(FOCUS_SIZE)
    }

    @Composable
    private fun Control(label: String) {
        val height = with(LocalDensity.current) { 8.toDp() }
        Box(
            Modifier
                .fillMaxWidth()
                .height(height)
                .testTag(label)
                .focusable(),
        )
    }

    fun resize(width: Int) {
        val exact = MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY)
        host.measure(exact, MeasureSpec.makeMeasureSpec(FOCUS_SIZE, MeasureSpec.EXACTLY))
        host.layout(0, 0, width, FOCUS_SIZE)
    }

    private fun targets(): List<SemanticsNode> {
        val root = host.getChildAt(0) as RootForTest
        Snapshot.sendApplyNotifications()
        root.measureAndLayoutForTest()
        return placed(root.semanticsOwner.rootSemanticsNode)
    }

    private fun placed(node: SemanticsNode): List<SemanticsNode> =
        when {
            !node.layoutInfo.isPlaced -> emptyList()
            node.config.getOrNull(SemanticsProperties.TestTag) != null -> listOf(node)
            else -> node.children.flatMap(::placed)
        }

    private fun target(label: String) = targets().single { it.config[SemanticsProperties.TestTag] == label }

    fun focus(label: String) {
        val request = checkNotNull(target(label).config[SemanticsActions.RequestFocus].action)
        assertTrue("Request ${direction.name} focus on $label", request())
        expectFocus(label)
    }

    fun expectFocus(label: String) {
        val focused = targets().filter { it.config.getOrNull(SemanticsProperties.Focused) == true }
        assertEquals("$direction focus", listOf(label), focused.map { it.config[SemanticsProperties.TestTag] })
    }

    fun expectPreview(
        index: Int,
        exposed: Int,
    ) {
        val card = target(index.toString())
        assertTrue(card.size.width > exposed)
        assertEquals(exposed.toFloat(), card.boundsInRoot.width, 0f)
    }

    fun expectOpen(
        index: Int,
        width: Int,
    ) {
        expectFocus(index.toString())
        val card = target(index.toString())
        assertEquals(width, card.size.width)
        assertEquals("$direction exposed card $index", width.toFloat(), card.boundsInRoot.width, 0f)
        assertEquals(card.positionInRoot.x, card.boundsInRoot.left, 0f)
    }

    fun expectCards(vararg expected: Int) {
        val indices = targets().mapNotNull { it.config[SemanticsProperties.TestTag].toIntOrNull() }
        assertEquals(expected.toList(), indices.sorted())
    }

    fun expectHero(index: Int) {
        expectOpen(index, 64)
        assertEquals(index * 64L, carousel.scroll.offset)
        val first = minOf(index, 3)
        expectCards(first, first + 1)
        val left = if ((index == 4) == (direction == LayoutDirection.Ltr)) 32f else 0f
        assertEquals(left, target(index.toString()).boundsInRoot.left, 0f)
    }

    fun arrow(forward: Boolean) {
        val right = forward == (direction == LayoutDirection.Ltr)
        press(if (right) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT)
    }

    fun tab(backward: Boolean = false) {
        press(KeyEvent.KEYCODE_TAB, if (backward) KeyEvent.META_SHIFT_ON else 0)
    }

    private fun press(
        key: Int,
        meta: Int = 0,
    ) {
        val time = SystemClock.uptimeMillis()
        val down = KeyEvent(time, time, KeyEvent.ACTION_DOWN, key, 0, meta)
        val handled = host.dispatchKeyEvent(down)
        host.dispatchKeyEvent(KeyEvent.changeAction(down, KeyEvent.ACTION_UP))
        assertTrue("$direction ${KeyEvent.keyCodeToString(key)} meta=$meta", handled)
    }
}
