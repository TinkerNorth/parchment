// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview

import android.view.View.MeasureSpec
import android.view.ViewGroup
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.ShelfConsumerActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PairedStageTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun onlyIntersectingChildrenAppearAndOnlyTextIsExposed() {
        activity.scenario.onActivity { screen ->
            val book = BookScreen(screen, 10_000)
            assertEquals(setOf("text0", "art0"), book.placed.keys)
            assertEquals(setOf("text0"), book.labels())
            book.move(1f)
            assertEquals(setOf("text0", "art0", "art1"), book.placed.keys)
            assertEquals(-0.96f, book.top("art0"), 0.001f)
            assertEquals(95.04f, book.top("art1"), 0.001f)
            assertEquals(-1f, book.top("text0"), 0f)
            book.move(24f)
            assertEquals(setOf("text0", "text1"), book.labels())
            assertEquals(75f, book.top("text1"), 0f)
            assertEquals(72f, book.top("art1"), 0f)
        }
    }

    @Test
    fun reducedMotionCutsAtTheMidpointAndTheForegroundOwnsBothEnds() {
        activity.scenario.onActivity { screen ->
            val book = BookScreen(screen, 2, reduced = true)
            book.move(-1f, 0f)
            book.move(49f)
            assertFalse("art1" in book.placed)
            assertEquals(0f, book.top("art0"), 0f)
            book.move(1f)
            assertEquals(0f, book.top("art1"), 0f)
            book.move(200f, 50f)
            assertEquals(setOf("text1"), book.labels())
            assertFalse(book.stage.scroll.canScrollForward)
            book.move(-200f, -100f)
            assertEquals(0f, book.top("text0"), 0f)
            assertFalse(book.stage.scroll.canScrollBackward)
        }
    }

    @Test
    fun independentlyInsertedScenesKeepTheReadingEdgeAndUseTheirMappedArtwork() {
        activity.scenario.onActivity { screen ->
            val book = BookScreen(screen, 4)
            book.move(117f)
            assertEquals(-17f, book.top("text1"), 0f)
            book.replace(listOf(10, 0, 1, 2, 3), listOf(0, 1, 2, 3))
            assertEquals(setOf("text1", "text2"), book.labels())
            assertEquals(-17f, book.top("text1"), 0f)
            assertEquals(-16.32f, book.top("art1"), 0.001f)
            book.replace(listOf(10, 0, 1, 2, 3), listOf(88, 0, 1, 2, 3))
            assertEquals(-17f, book.top("text1"), 0f)
            assertEquals(-16.32f, book.top("art1"), 0.001f)
            book.replace(listOf(10, 0, 1, 2, 3), listOf(88, 0, 2, 3))
            assertEquals(setOf("text1", "text2"), book.labels())
            assertFalse(book.placed.getValue("art1").isAttached)
            assertFalse(book.placed.getValue("art2").isAttached)
        }
    }

    @Test
    fun deletingTheReaderFallsBackToItsOrdinalAndClearingDropsTheOffset() {
        activity.scenario.onActivity { screen ->
            val book = BookScreen(screen, 4)
            book.move(112f)
            book.replace(listOf(0, 2, 3), listOf(0, 2, 3))
            assertEquals(setOf("text2", "text3"), book.labels())
            assertEquals(-12f, book.top("text2"), 0f)
            book.replace(listOf(3), listOf(3))
            assertEquals(0f, book.top("text3"), 0f)
            assertFalse(book.stage.scroll.canScrollForward)
            book.replace(emptyList(), emptyList())
            assertEquals(emptySet<String>(), book.labels())
            book.replace(listOf(5, 6), listOf(5, 6))
            assertEquals(setOf("text5"), book.labels())
            assertEquals(0f, book.top("art5"), 0f)
        }
    }

    @Test
    fun aCollapsedReaderConsumesNothingAndAdaptsToItsNextMeasurement() {
        activity.scenario.onActivity { screen ->
            val book = BookScreen(screen, 2)
            book.resize(0)
            book.move(1f, 0f)
            book.resize(116)
            book.move(200f, 80f)
            assertEquals(20f, book.top("text1"), 0f)
            assertFalse(book.stage.scroll.canScrollForward)
        }
    }

    @Test
    fun anEmptyBackgroundLeavesTheReaderInteractive() {
        activity.scenario.onActivity { screen ->
            val book = BookScreen(screen, 3, artwork = 0)
            book.move(200f)
            assertEquals(setOf("text2"), book.labels())
            assertEquals(setOf("text0", "text2"), book.placed.keys)
        }
    }
}

private class BookScreen(
    screen: ShelfConsumerActivity,
    count: Int,
    artwork: Int = count,
    reduced: Boolean = false,
) {
    val placed = mutableMapOf<String, LayoutCoordinates>()
    private val host = ComposeView(screen)
    private val pages = SceneStrip(96, 4, List(count) { SceneCell(it.toLong(), 96) })
    private val images = SceneStrip(96, 0, List(artwork) { SceneCell(it.toLong(), 96) })
    val stage = PairedStage(PairedScenes(pages, images))

    init {
        host.setContent {
            stage.Content(
                reducedMotion = reduced,
                artwork = { Cell("art$it") },
                text = { Cell("text$it") },
            )
        }
        screen.setContentView(host, ViewGroup.LayoutParams(96, 96))
        resize(96)
    }

    fun replace(
        text: List<Long>,
        art: List<Long>,
    ) {
        val front = SceneStrip(96, 4, text.map { SceneCell(it, 96) })
        val back = SceneStrip(96, 0, art.map { SceneCell(it, 96) })
        val map = ParallaxSceneMap(text.toLongArray(), text.toLongArray())
        stage.submit(PairedScenes(front, back, ParallaxOptions.Builder().sceneMap(map).build()))
    }

    fun resize(height: Int) {
        val width = MeasureSpec.makeMeasureSpec(96, MeasureSpec.EXACTLY)
        host.measure(width, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
        host.layout(0, 0, 96, height)
    }

    @Composable
    private fun Cell(tag: String) {
        Box(Modifier.testTag(tag).onPlaced { placed[tag] = it })
    }

    fun top(tag: String): Float = placed.getValue(tag).positionInRoot().y

    fun move(
        delta: Float,
        expected: Float = delta,
    ) {
        assertEquals(expected, runBlocking { stage.scroll.scrollBy(delta) }, 0f)
    }

    fun labels(): Set<String> {
        val root = host.getChildAt(0) as RootForTest
        return buildSet { collect(root.semanticsOwner.rootSemanticsNode, this) }
    }

    private fun collect(
        node: SemanticsNode,
        result: MutableSet<String>,
    ) {
        val tag = node.config.getOrNull(SemanticsProperties.TestTag)
        if (tag != null && node.layoutInfo.isPlaced) result += tag
        for (child in node.children) collect(child, result)
    }
}
