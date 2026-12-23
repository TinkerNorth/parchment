// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview

import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import androidx.compose.foundation.focusable
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import mobi.parchment.compose.LazyMosaic
import mobi.parchment.compose.ShelfConsumerActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val TARGET = 4_294_967_339L
private val original = listOf(10L, 20L, TARGET, 40L, 50L)
private val reordered = listOf(50L, TARGET, 20L, 10L, 40L)

@RunWith(AndroidJUnit4::class)
class MosaicMutationTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun movingTheVisibleIdAcrossGroupsKeepsFocusAndTheSignedEdge() {
        activity.scenario.onActivity { screen ->
            val feed = Feed(screen)
            assertTrue(feed.focus.requestFocus())
            feed.expect(TARGET, index = 2, focused = true)
            feed.submit(listOf(90L) + original)
            feed.expect(TARGET, index = 3, focused = true)
            feed.submit(reordered)
            feed.expect(TARGET, index = 1, focused = true)
        }
    }

    @Test
    fun deletingTheAnchorKeepsItsOrdinalOrClampsToTheNewTail() {
        activity.scenario.onActivity { screen ->
            val feed = Feed(screen)
            feed.submit(original - TARGET)
            feed.expect(40L, index = 2)
            feed.submit(listOf(10L, 20L))
            feed.expect(20L, index = 1)
        }
    }

    @Test
    fun loadingDefersRestorationAndConfirmedEmptyClearsIt() {
        activity.scenario.onActivity { screen ->
            val feed = Feed(screen)
            feed.submit(null)
            assertTrue(feed.visible.isEmpty())
            feed.resize(120)
            feed.submit(null)
            feed.submit(reordered)
            feed.expect(TARGET, index = 1)
            feed.submit(emptyList())
            assertTrue(feed.visible.isEmpty())
            feed.submit(original)
            feed.expect(10L, index = 0, edge = 0f)
        }
    }

    @Test
    fun confirmedEmptyBetweenAttachmentsCancelsTheOldAnchor() {
        activity.scenario.onActivity { screen ->
            val feed = Feed(screen)
            screen.setContentView(View(screen))
            feed.submit(emptyList())
            feed.submit(reordered)
            feed.attach()
            feed.expect(50L, index = 0, edge = 0f)
        }
    }

    @Test
    fun loadingBetweenAttachmentsKeepsTheClippedAnchor() {
        activity.scenario.onActivity { screen ->
            val feed = Feed(screen)
            screen.setContentView(View(screen))
            feed.submit(null)
            feed.submit(reordered)
            feed.attach()
            feed.expect(TARGET, index = 1)
        }
    }

    @Test
    fun resizingTheTilesPreservesTheClippedId() {
        activity.scenario.onActivity { screen ->
            val feed = Feed(screen)
            feed.resize(120)
            feed.expect(TARGET, index = 2)
        }
    }

    @Test
    fun zeroHeightKeepsTheClippedIdThroughAMove() {
        activity.scenario.onActivity { screen ->
            val feed = Feed(screen)
            feed.resize(96, 0)
            assertTrue(feed.visible.isEmpty())
            feed.submit(reordered)
            feed.resize(96)
            feed.expect(TARGET, index = 1)
        }
    }

    @Test
    fun zeroWidthDefersPlacementUntilTheNewWidthIsKnown() {
        activity.scenario.onActivity { screen ->
            val feed = Feed(screen)
            feed.resize(0)
            assertTrue(feed.visible.isEmpty())
            feed.submit(null)
            feed.submit(reordered)
            feed.resize(120)
            feed.expect(TARGET, index = 1)
            feed.resize(0)
            feed.submit(emptyList())
            feed.submit(original)
            feed.resize(96)
            feed.expect(10L, index = 0, edge = 0f)
        }
    }
}

private class Feed(
    private val screen: ShelfConsumerActivity,
) {
    val focus = FocusRequester()
    private val pattern = MosaicPattern(true, listOf(GridPatternItemDefinition(0, 0, 1, 1)))
    private val layout = LazyMosaic(pattern, 3, 1f)
    private val host = ComposeView(screen)
    private val window = VerticalMosaic(layout, Rows(original))
    val visible: List<SemanticsNode>
        get() = placed((host.getChildAt(0) as RootForTest).semanticsOwner.rootSemanticsNode)

    init {
        host.setContent { window.Content() }
        attach()
        window.jump(2, -13)
        expect(TARGET, index = 2)
    }

    fun attach() {
        screen.setContentView(host, ViewGroup.LayoutParams(96, 48))
        resize(96)
        val root = host.getChildAt(0) as RootForTest
        root.measureAndLayoutForTest()
    }

    fun submit(order: List<Long>?) {
        window.submit(order?.let(::Rows))
    }

    fun resize(
        width: Int,
        height: Int = 48,
    ) {
        val widthSpec = MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY)
        host.measure(widthSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
        host.layout(0, 0, width, height)
    }

    fun expect(
        id: Long,
        index: Int,
        edge: Float = -13f,
        focused: Boolean = false,
    ) {
        assertEquals(listOf("$id@$index"), visible.map { it.config[SemanticsProperties.TestTag] })
        val tile = visible.single()
        assertEquals(edge, tile.positionInRoot.y, 0f)
        if (focused) assertTrue(tile.config[SemanticsProperties.Focused])
    }

    private fun placed(node: SemanticsNode): List<SemanticsNode> =
        if (node.config.getOrNull(SemanticsProperties.TestTag) != null && node.layoutInfo.isPlaced) {
            listOf(node)
        } else {
            node.children.flatMap(::placed)
        }

    private inner class Rows(
        private val order: List<Long>,
    ) : KeyedMosaicItems {
        override val itemCount = order.size
        private val positions = order.withIndex().associate { it.value to it.index }

        override fun positionForStableId(id: Long) = positions[id] ?: -1

        override fun idAt(position: Int) = order[position]

        @Composable
        override fun Item(
            index: Int,
            key: Any,
        ) {
            val label = Modifier.testTag("$key@$index")
            val tile = if (key == TARGET) label.focusRequester(focus).focusable() else label
            Layout(modifier = tile) { _, bounds -> layout(bounds.minWidth, bounds.minHeight) {} }
        }
    }
}
