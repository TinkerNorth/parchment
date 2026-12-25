// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview

import android.view.KeyEvent
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import androidx.compose.foundation.focusable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.layout.BeyondBoundsLayout
import androidx.compose.ui.layout.BeyondBoundsLayout.LayoutDirection.Companion.Below
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.node.findNearestBeyondBoundsLayoutAncestor
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import mobi.parchment.compose.LazyMosaic
import mobi.parchment.compose.ShelfConsumerActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MosaicSemanticsTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun sparseCollectionIncludesBlankRowsAndThePartialTail() {
        activity.scenario.onActivity { screen ->
            val scene = Gallery(screen)
            val window = scene.node.config
            val grid = window[SemanticsProperties.CollectionInfo]
            assertEquals(4, grid.rowCount)
            assertEquals(2, grid.columnCount)
            assertTrue(window[SemanticsProperties.IsTraversalGroup])
            val length = mutableListOf<Float>()
            assertTrue(checkNotNull(window[SemanticsActions.GetScrollViewportLength].action)(length))
            assertEquals(listOf(96f), length)
            assertTrue(window[SemanticsActions.ScrollBy].action != null)
            val range = window[SemanticsProperties.VerticalScrollAxisRange]
            assertEquals(0f, range.value(), 0f)
            assertEquals(288f, range.maxValue(), 0f)
            scene.mosaic.jump(2, 0)
            assertEquals(192f, range.value(), 0f)
            assertEquals(listOf("Tile 2", "Tile 3"), scene.labels)
        }
    }

    @Test
    fun keyAndIndexActionsNavigateAndRejectUnavailableTargets() {
        activity.scenario.onActivity { screen ->
            val scene = Gallery(screen)
            val window = scene.node.config
            val index = window[SemanticsProperties.IndexForKey]
            val jump = checkNotNull(window[SemanticsActions.ScrollToIndex].action)
            assertEquals(4, index(4_294_967_300L))
            assertEquals(-1, index("unknown"))
            assertFalse(jump(-1))
            assertFalse(jump(5))
            assertTrue(jump(4))
            assertEquals(listOf("Tile 4"), scene.labels)
            scene.focus("Tile 4")
            scene.mosaic.submit(null)
            Snapshot.sendApplyNotifications()
            assertFalse(jump(4))
            assertEquals(-1, index(4_294_967_300L))
            assertEquals(0f, window[SemanticsProperties.VerticalScrollAxisRange].maxValue(), 0f)
            assertEquals(0, scene.node.config[SemanticsProperties.CollectionInfo].rowCount)
            scene.mosaic.submit(scene.initial)
            Snapshot.sendApplyNotifications()
            assertEquals(4, scene.node.config[SemanticsProperties.CollectionInfo].rowCount)
            assertTrue(jump(0))
            assertEquals(listOf("Tile 0", "Tile 1"), scene.labels)
            screen.setContentView(View(screen))
            assertFalse(jump(0))
        }
    }

    @Test
    fun physicalColumnsKeepTheirLabelsAndFocusInBothDirections() {
        activity.scenario.onActivity { screen ->
            for (direction in LayoutDirection.entries) {
                val scene = Gallery(screen, direction)
                assertEquals(listOf("Tile 0", "Tile 1"), scene.labels)
                scene.focus("Tile 0")
                scene.move(FocusDirection.Right, "Tile 1")
                scene.move(FocusDirection.Left, "Tile 0")
            }
        }
    }

    @Test
    fun movingAcrossABlankRowFindsTheSameKeyOnReturnAndAfterReordering() {
        activity.scenario.onActivity { screen ->
            for (direction in LayoutDirection.entries) {
                val scene = Gallery(screen, direction)
                scene.focus("Tile 1")
                scene.move(FocusDirection.Down, "Tile 3")
                scene.move(FocusDirection.Up, "Tile 1")
                scene.mosaic.submit(Captions(listOf(2, 3, 0, 1, 4)))
                scene.expectFocus("Tile 1")
                scene.move(FocusDirection.Up, "Tile 3")
                scene.move(FocusDirection.Down, "Tile 1")
            }
        }
    }

    @Test
    fun partialLastRowAndBlockedSearchKeepFocusInTheViewport() {
        activity.scenario.onActivity { screen ->
            val scene = Gallery(screen)
            scene.focus("Tile 0")
            scene.move(FocusDirection.Down, "Tile 2")
            scene.move(FocusDirection.Down, "Tile 4")
            scene.blocked(FocusDirection.Down, "Tile 4")
            scene.move(FocusDirection.Up, "Tile 2")
            scene.move(FocusDirection.Up, "Tile 0")
            scene.blocked(FocusDirection.Up, "Tile 0")
        }
    }

    @Test
    fun unfocusableNeighborsLeaveTheCurrentKeyAndWindowUntouched() {
        activity.scenario.onActivity { screen ->
            val scene = Gallery(screen)
            scene.mosaic.submit(Captions(listOf(0, 1, 2, 3), blocked = setOf(2, 3)))
            scene.focus("Tile 1")
            scene.blocked(FocusDirection.Down, "Tile 1")
            assertEquals(listOf("Tile 0", "Tile 1"), scene.labels)
        }
    }

    @Test
    fun aTrueResultWithoutFocusDoesNotMoveTheWindow() {
        activity.scenario.onActivity { screen ->
            val scene = Gallery(screen)
            scene.focus("Tile 1")
            assertEquals(true, scene.beyond.layout(Below) { true })
            assertEquals(listOf("Tile 0", "Tile 1"), scene.labels)
            scene.expectFocus("Tile 1")
        }
    }

    @Test
    fun rejectedAndThrowingSearchesRetractTheirExtraTiles() {
        activity.scenario.onActivity { screen ->
            val scene = Gallery(screen)
            scene.focus("Tile 0")
            assertEquals(false, scene.beyond.layout(Below) { false })
            assertEquals(listOf("Tile 0", "Tile 1"), scene.labels)
            val failure = IllegalStateException("Search failed")
            val caught =
                assertThrows(IllegalStateException::class.java) {
                    scene.beyond.layout<Unit>(Below) { throw failure }
                }
            assertSame(failure, caught)
            assertEquals(listOf("Tile 0", "Tile 1"), scene.labels)
            scene.expectFocus("Tile 0")
            scene.move(FocusDirection.Down, "Tile 2")
        }
    }

    @Test
    fun onlyAnOffscreenTargetMovesTheWindowRegardlessOfResultType() {
        activity.scenario.onActivity { screen ->
            val scene = Gallery(screen)
            scene.focus("Tile 0")
            val marker = Any()
            assertSame(
                marker,
                scene.beyond.layout(Below) {
                    scene.request("Tile 1")
                    marker
                },
            )
            scene.expectFocus("Tile 1")
            assertSame(
                marker,
                scene.beyond.layout(Below) {
                    scene.request("Tile 3")
                    marker
                },
            )
            scene.expectFocus("Tile 3")
        }
    }

    @Test
    fun dpadEventsCrossTheBlankRowAndReturnToTheSameKey() {
        activity.scenario.onActivity { screen ->
            val scene = Gallery(screen)
            scene.focus("Tile 1")
            scene.press(KeyEvent.KEYCODE_DPAD_DOWN)
            scene.expectFocus("Tile 3")
            scene.press(KeyEvent.KEYCODE_DPAD_UP)
            scene.expectFocus("Tile 1")
        }
    }
}

private class Gallery(
    screen: ShelfConsumerActivity,
    direction: LayoutDirection = LayoutDirection.Ltr,
) {
    private val host = ComposeView(screen)
    private lateinit var manager: FocusManager
    private val tiles = List(4) { GridPatternItemDefinition(it / 2 * 2, it % 2, 1, 1) }
    lateinit var beyond: BeyondBoundsLayout
        private set
    val initial = Captions(listOf(0, 1, 2, 3, 4), observer = LayoutProbe { beyond = it })
    val mosaic = VerticalMosaic(LazyMosaic(MosaicPattern(true, tiles), 0, 1f), initial)
    val node: SemanticsNode
        get() {
            val owner = (host.getChildAt(0) as RootForTest).semanticsOwner
            return owner.rootSemanticsNode.children.single()
        }
    private val placed get() = node.children.filter { it.layoutInfo.isPlaced }
    val labels get() = placed.map { it.config[SemanticsProperties.ContentDescription].single() }

    init {
        host.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                manager = LocalFocusManager.current
                mosaic.Content()
            }
        }
        screen.setContentView(host, ViewGroup.LayoutParams(192, 96))
        val width = MeasureSpec.makeMeasureSpec(192, MeasureSpec.EXACTLY)
        host.measure(width, MeasureSpec.makeMeasureSpec(96, MeasureSpec.EXACTLY))
        host.layout(0, 0, 192, 96)
    }

    fun focus(label: String) {
        request(label)
        expectFocus(label)
    }

    fun request(label: String) {
        val tile = placed[labels.indexOf(label)]
        assertTrue(checkNotNull(tile.config[SemanticsActions.RequestFocus].action)())
    }

    fun press(key: Int) {
        assertTrue(host.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key)))
        host.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
    }

    fun move(
        direction: FocusDirection,
        label: String,
    ) {
        assertTrue("Move $direction", manager.moveFocus(direction))
        expectFocus(label)
    }

    fun blocked(
        direction: FocusDirection,
        label: String,
    ) {
        assertFalse(manager.moveFocus(direction))
        expectFocus(label)
    }

    fun expectFocus(label: String) {
        val focused = placed.single { it.config[SemanticsProperties.Focused] }
        assertEquals(label, focused.config[SemanticsProperties.ContentDescription].single())
        val id = 4_294_967_296L + label.substringAfter("Tile ").toInt()
        assertEquals(id.toString(), focused.config[SemanticsProperties.TestTag])
        assertEquals(0f, focused.positionInRoot.y, 0f)
    }
}

private class Captions(
    private val order: List<Int>,
    private val blocked: Set<Int> = emptySet(),
    private val observer: Modifier = Modifier,
) : KeyedMosaicItems {
    override val itemCount = order.size

    override fun idAt(position: Int): Long = 4_294_967_296L + order[position]

    override fun positionForStableId(id: Long): Int = (0 until itemCount).firstOrNull { idAt(it) == id } ?: -1

    @Composable
    override fun Item(
        index: Int,
        key: Any,
    ) {
        val label = observer.testTag(key.toString()).semantics { contentDescription = "Tile ${order[index]}" }
        val tile = if (order[index] in blocked) label else label.focusable()
        Layout(modifier = tile) { _, bounds -> layout(bounds.minWidth, bounds.minHeight) {} }
    }
}

private data class LayoutProbe(
    val found: (BeyondBoundsLayout) -> Unit,
) : ModifierNodeElement<LayoutProbe.BoundsNode>() {
    override fun create() = BoundsNode(found)

    override fun update(node: BoundsNode) {
        node.found = found
    }

    class BoundsNode(
        var found: (BeyondBoundsLayout) -> Unit,
    ) : Modifier.Node() {
        override fun onAttach() {
            found(checkNotNull(findNearestBeyondBoundsLayoutAncestor()))
        }
    }
}
