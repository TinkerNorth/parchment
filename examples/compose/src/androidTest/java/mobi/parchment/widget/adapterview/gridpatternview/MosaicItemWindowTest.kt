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
import mobi.parchment.compose.ShelfConsumerActivity
import mobi.parchment.compose.mosaicPlacements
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
private const val SPACING = 3
private const val TAIL = 100_000
private val initialIds = listOf(10, 20, 30, SELECTED, 50, 60, 70)

@RunWith(AndroidJUnit4::class)
class MosaicItemWindowTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    private val pattern = MosaicPattern(true, mosaicPlacements(true))
    private val current = mutableStateOf(Window(pattern, initialIds, 0))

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
        assertEquals((40_993..41_000).toSet(), show(initialIds, 40_000).keys)
        assertEquals((80_993..81_000).toSet(), show(initialIds, 80_000).keys)
        assertEquals((100_993..100_999).toSet(), show(initialIds, 100_000).keys)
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
        start: Int,
    ): Map<Int, Tile> {
        val next = Window(pattern, ids, start)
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
        screen.setContentView(host, ViewGroup.LayoutParams(107, 413))
    }
}

private class Tile(
    val token: Any,
    val draft: MutableIntState,
    val origin: Offset,
)

private class Window(
    private val pattern: MosaicPattern,
    private val ids: List<Int>,
    first: Int,
) : LazyLayoutItemProvider,
    LazyLayoutMeasurePolicy {
    override val itemCount = TAIL + ids.size
    private val visible = first until minOf(first + 2 * pattern.capacity, itemCount)
    private val ready = CountDownLatch(visible.count())
    private val seen = mutableMapOf<Int, Tile>()
    private var reads = 0

    private fun idAt(index: Int): Int {
        reads++
        return if (index < ids.size) ids[index] else 1000 + index - ids.size
    }

    override fun getKey(index: Int): Any = idAt(index)

    override fun getIndex(key: Any): Int = visible.firstOrNull { getKey(it) == key } ?: -1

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
                if (index in visible && id !in seen) {
                    seen[id] = Tile(token, draft, it.positionInRoot())
                    ready.countDown()
                }
            }
        Layout(modifier = record) { _, constraints -> layout(constraints.minWidth, constraints.minHeight) {} }
    }

    override fun LazyLayoutMeasureScope.measure(constraints: Constraints): MeasureResult {
        val capacity = pattern.capacity
        val geometry = pattern.geometry(constraints.maxWidth, SPACING, 1.5f, capacity)
        val stride = geometry.tile(capacity - 1).mOccupiedHeight + SPACING
        val children =
            visible.map { index ->
                val tile = geometry.tile(index % capacity)
                compose(index).single().measure(Constraints.fixed(tile.mWidth, tile.mHeight))
            }
        return layout(constraints.maxWidth, constraints.maxHeight) {
            children.forEachIndexed { index, child ->
                val tile = geometry.tile(index % capacity)
                child.place(tile.mLeft, tile.mTop + index / capacity * stride)
            }
        }
    }

    fun await(): Map<Int, Tile> {
        assertTrue("Window $visible committed", ready.await(8, TimeUnit.SECONDS))
        assertTrue("Looked up $reads IDs", reads <= 256)
        for ((id, tile) in seen) {
            if (id != SELECTED) assertEquals(id, tile.draft.intValue)
        }
        return seen
    }
}
