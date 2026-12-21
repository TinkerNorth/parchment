// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview

import android.view.ViewGroup
import androidx.compose.foundation.lazy.layout.LazyLayout
import androidx.compose.foundation.lazy.layout.LazyLayoutItemProvider
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasurePolicy
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.Constraints
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import mobi.parchment.compose.MosaicAnchor
import mobi.parchment.compose.ShelfConsumerActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private const val SELECTED = 40
private const val DRAFT = 940
private const val HEIGHT = 413
private const val TAIL = 100_000
private val initialIds = listOf(10, 20, 30, SELECTED, 50, 60, 70)

@RunWith(AndroidJUnit4::class)
class MosaicItemWindowTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    private val current = mutableStateOf(Window(initialIds, 0))

    @Test
    fun firstVisibleItemInAdapterOrderKeepsItsClippedEdgeAfterInsertion() {
        activity.scenario.onActivity(::install)
        current.value.await()
        val clipped = show(initialIds, 180)
        val anchor = checkNotNull(current.value.anchor)
        assertEquals(MosaicAnchor(SELECTED.toLong(), 3, -24), anchor)
        assertEquals(Offset(0f, -24f), clipped.getValue(SELECTED).origin)
        assertEquals(setOf(SELECTED, 50, 60, 70, 1000, 1001, 1002, 1003, 1004), clipped.keys)
        val moved = listOf(90) + initialIds
        val position = moved.indexOfFirst { it.toLong() == anchor.itemId }
        assertEquals(4, position)
        val viewport = MosaicViewport(true, TAIL + moved.size)
        val offset = viewport.pixels.scrollForTile(position, anchor.edgeFromPadding, HEIGHT)
        assertEquals(284L, offset)
        val after = show(moved, offset)
        assertEquals(Offset(72f, -24f), after.getValue(SELECTED).origin)
        assertEquals(anchor.copy(position = 4), current.value.anchor)
    }

    @Test
    fun visibleTileKeepsLocalStateAndIdentityAcrossGroups() {
        val first = edit()
        val orders =
            listOf(
                listOf(90) + initialIds,
                initialIds,
                listOf(10, 20, 30, 50, SELECTED, 60, 70),
            )
        for (order in orders) {
            val now = show(order, 0).getValue(SELECTED)
            val expected = if (order == initialIds) Offset(0f, 156f) else Offset(72f, 260f)
            assertEquals(expected, now.origin)
            assertSame(first.token, now.token)
            assertEquals(DRAFT, now.draft.intValue)
        }
    }

    @Test
    fun distantWindowsEvictTheCompositionAndRestoreOnlySaveableState() {
        val first = edit()
        assertEquals((40_993..41_000).toSet(), show(initialIds, 2_080_000).keys)
        assertEquals((80_993..81_000).toSet(), show(initialIds, 4_160_000).keys)
        assertEquals((100_993..100_999).toSet(), show(initialIds, 5_200_000).keys)
        val now = show(initialIds, 0).getValue(SELECTED)
        assertNotSame(first.token, now.token)
        assertEquals(DRAFT, now.draft.intValue)
    }

    private fun edit(): Tile {
        activity.scenario.onActivity(::install)
        val first = current.value.await().getValue(SELECTED)
        assertEquals(Offset(0f, 156f), first.origin)
        assertEquals(SELECTED, first.draft.intValue)
        first.draft.intValue = DRAFT
        return first
    }

    private fun show(
        ids: List<Int>,
        offset: Long,
    ): Map<Int, Tile> {
        val next = Window(ids, offset)
        current.value = next
        return next.await()
    }

    private fun install(screen: ShelfConsumerActivity) {
        val host = ComposeView(screen)
        host.setContent {
            val window = current.value
            LazyLayout(
                itemProvider = { window },
                modifier = Modifier.clipToBounds(),
                measurePolicy = window,
            )
        }
        screen.setContentView(host, ViewGroup.LayoutParams(TEST_BREADTH, HEIGHT))
    }
}

private class Tile(
    val token: Any,
    val draft: MutableIntState,
    val origin: Offset,
)

private class Window(
    private val ids: List<Int>,
    offset: Long,
) : LazyLayoutItemProvider,
    LazyLayoutMeasurePolicy {
    override val itemCount = TAIL + ids.size
    private val visible = MosaicViewport(true, itemCount).visible(offset, HEIGHT)
    private val ready = CountDownLatch(visible.size)
    private val seen = mutableMapOf<Int, Tile>()
    private var reads = 0
    val anchor = visible.firstAnchor { idAt(it).toLong() }

    private fun idAt(index: Int): Int {
        reads++
        return if (index < ids.size) ids[index] else 1000 + index - ids.size
    }

    override fun getKey(index: Int): Any = idAt(index)

    override fun getIndex(key: Any): Int = visible.firstOrNull { getKey(it.position) == key }?.position ?: -1

    @Composable
    override fun Item(
        index: Int,
        key: Any,
    ) {
        val id = idAt(index)
        val token = remember { Any() }
        val draft = rememberSaveable { mutableIntStateOf(id) }
        val record =
            Modifier.onPlaced {
                if (visible.any { slot -> slot.position == index } && id !in seen) {
                    seen[id] = Tile(token, draft, it.positionInRoot())
                    ready.countDown()
                }
            }
        Layout(modifier = record) { _, constraints -> layout(constraints.minWidth, constraints.minHeight) {} }
    }

    override fun LazyLayoutMeasureScope.measure(constraints: Constraints) = measureTiles(visible, constraints)

    fun await(): Map<Int, Tile> {
        assertTrue("Window $visible committed", ready.await(8, TimeUnit.SECONDS))
        assertTrue("Looked up $reads IDs", reads <= 256)
        for ((id, tile) in seen) {
            if (id != SELECTED) assertEquals(id, tile.draft.intValue)
        }
        return seen
    }
}

internal fun LazyLayoutMeasureScope.measureTiles(
    visible: List<VisibleTile>,
    constraints: Constraints,
): MeasureResult {
    val children =
        visible.map { slot ->
            val tile = slot.tile
            compose(slot.position).single().measure(Constraints.fixed(tile.mWidth, tile.mHeight))
        }
    return layout(constraints.maxWidth, constraints.maxHeight) {
        children.forEachIndexed { index, child ->
            val slot = visible[index]
            child.place(slot.tile.mLeft, slot.edge)
        }
    }
}
