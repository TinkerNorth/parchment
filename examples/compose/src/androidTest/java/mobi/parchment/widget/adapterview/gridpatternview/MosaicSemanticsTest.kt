// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview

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
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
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
            scene.mosaic.submit(scene)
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
}

private class Gallery(
    screen: ShelfConsumerActivity,
    direction: LayoutDirection = LayoutDirection.Ltr,
) : KeyedMosaicItems {
    private val host = ComposeView(screen)
    private lateinit var manager: FocusManager
    private val tiles = List(4) { GridPatternItemDefinition(it / 2 * 2, it % 2, 1, 1) }
    override val itemCount = 5
    val mosaic = VerticalMosaic(LazyMosaic(MosaicPattern(true, tiles), 0, 1f), this)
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
        val tile = placed[labels.indexOf(label)]
        assertTrue(checkNotNull(tile.config[SemanticsActions.RequestFocus].action)())
        assertTrue(placed[labels.indexOf(label)].config[SemanticsProperties.Focused])
    }

    fun move(
        direction: FocusDirection,
        label: String,
    ) {
        assertTrue("Move $direction", manager.moveFocus(direction))
        assertTrue(placed[labels.indexOf(label)].config[SemanticsProperties.Focused])
    }

    override fun idAt(position: Int): Long = 4_294_967_296L + position

    override fun positionForStableId(id: Long): Int = (0 until itemCount).firstOrNull { idAt(it) == id } ?: -1

    @Composable
    override fun Item(
        index: Int,
        key: Any,
    ) {
        val label = Modifier.semantics { contentDescription = "Tile $index" }
        Layout(modifier = label.focusable()) { _, bounds -> layout(bounds.minWidth, bounds.minHeight) {} }
    }
}
