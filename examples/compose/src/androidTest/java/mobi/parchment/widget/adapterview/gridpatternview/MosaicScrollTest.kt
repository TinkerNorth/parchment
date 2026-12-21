// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview

import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.layout.LazyLayoutItemProvider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.LazyMosaic
import mobi.parchment.compose.ShelfConsumerActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MosaicScrollTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun scrollThroughAnEmptyRowClampsAtThePartialTailAndAfterResize() {
        activity.scenario.onActivity { screen ->
            val scene = Scene(screen, 3)
            // The three tiles occupy [0,96), [198,294) and [297,393).
            scene.move(96f)
            assertTrue(scene.edges.isEmpty())
            scene.move(55f)
            assertEquals(mapOf(1 to 47f), scene.edges)
            scene.move(250f, 194f)
            assertEquals(mapOf(2 to -48f), scene.edges)
            scene.move(1f, 0f)
            assertFalse(scene.mosaic.scroll.canScrollForward)
            scene.resize(120)
            assertEquals(mapOf(1 to -75f, 2 to 24f), scene.edges)
            scene.move(-300f, -273f)
            assertEquals(mapOf(0 to 0f), scene.edges)
            assertFalse(scene.mosaic.scroll.canScrollBackward)
        }
    }

    @Test
    fun fractionalDeltasAccumulateAndOnlyTheRemainderAtTheEdgeIsConsumed() {
        activity.scenario.onActivity { screen ->
            val scene = Scene(screen, 1)
            scene.move(0.25f)
            scene.move(0.75f)
            assertEquals(mapOf(0 to -1f), scene.edges)
            scene.move(46.75f)
            scene.move(1f, 0.25f)
            scene.move(-0.25f)
            scene.move(-100f, -47.75f)
            scene.move(0.25f)
            scene.mosaic.jump(0, 0)
            scene.move(-1f, 0f)
        }
    }

    @Test
    fun aSinglePixelStillMovesAtAnOffsetBeyondIntRange() {
        activity.scenario.onActivity { screen ->
            val scene = Scene(screen, 200_000_008)
            scene.mosaic.jump(160_000_001, -7)
            assertEquals(mapOf(160_000_001 to -7f), scene.edges)
            scene.move(1f)
            assertEquals(mapOf(160_000_001 to -8f), scene.edges)
            scene.move(-1f)
            assertEquals(mapOf(160_000_001 to -7f), scene.edges)
        }
    }

    @Test
    fun aCollapsedWindowPausesScrollingWithoutLosingFractionalTravel() {
        activity.scenario.onActivity { screen ->
            val scene = Scene(screen, 3)
            scene.move(9.25f)
            scene.resize(0)
            assertTrue(scene.edges.isEmpty())
            scene.move(16f, 0f)
            scene.move(-16f, 0f)
            assertFalse(scene.mosaic.scroll.canScrollForward)
            assertFalse(scene.mosaic.scroll.canScrollBackward)
            scene.resize(48)
            assertTrue(scene.mosaic.scroll.canScrollForward)
            assertTrue(scene.mosaic.scroll.canScrollBackward)
            scene.move(0.25f)
            assertEquals(mapOf(0 to -10f), scene.edges)
        }
    }

    @Test
    fun emptyShortAndDetachedWindowsConsumeNoDistance() {
        activity.scenario.onActivity { screen ->
            for (count in 0..1) {
                val scene = Scene(screen, count)
                scene.resize(140)
                scene.move(16f, 0f)
                scene.move(-16f, 0f)
                assertFalse(scene.mosaic.scroll.canScrollForward)
                assertFalse(scene.mosaic.scroll.canScrollBackward)
            }
            val detached = Scene(screen, 10)
            assertTrue(detached.mosaic.scroll.canScrollForward)
            screen.setContentView(View(screen))
            detached.move(50f, 0f)
            assertFalse(detached.mosaic.scroll.canScrollForward)
        }
    }
}

private class Scene(
    screen: ShelfConsumerActivity,
    override val itemCount: Int,
) : LazyLayoutItemProvider {
    private val host = ComposeView(screen)
    private val tiles = listOf(GridPatternItemDefinition(0, 0, 1, 1), GridPatternItemDefinition(2, 0, 1, 1))
    val edges: Map<Int, Float>
        get() {
            val root = host.getChildAt(0) as RootForTest
            return buildMap { collect(root.semanticsOwner.rootSemanticsNode, this) }
        }
    val mosaic = VerticalMosaic(LazyMosaic(MosaicPattern(true, tiles), 3, 1f), this)

    init {
        host.setContent { mosaic.Content() }
        screen.setContentView(host, ViewGroup.LayoutParams(96, 48))
        resize(48)
    }

    fun resize(height: Int) {
        val width = MeasureSpec.makeMeasureSpec(96, MeasureSpec.EXACTLY)
        host.measure(width, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
        host.layout(0, 0, 96, height)
    }

    fun move(
        delta: Float,
        expected: Float = delta,
    ) {
        assertEquals("Requested $delta", expected, runBlocking { mosaic.scroll.scrollBy(delta) }, 0f)
    }

    private fun collect(
        node: SemanticsNode,
        result: MutableMap<Int, Float>,
    ) {
        val tag = node.config.getOrNull(SemanticsProperties.TestTag)
        if (tag != null && node.layoutInfo.isPlaced) result[tag.toInt()] = node.positionInRoot.y
        for (child in node.children) collect(child, result)
    }

    @Composable
    override fun Item(
        index: Int,
        key: Any,
    ) {
        Layout(modifier = Modifier.testTag(index.toString())) { _, bounds ->
            layout(bounds.minWidth, bounds.minHeight) {}
        }
    }
}
