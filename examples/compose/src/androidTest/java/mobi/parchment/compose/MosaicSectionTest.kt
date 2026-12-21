// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.view.ViewGroup
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mobi.parchment.widget.adapterview.gridpatternview.MosaicPattern
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private const val WIDTH = 107
private const val HEADING = 17
private const val SHARED_ID = 10
private val firstSection = listOf(SHARED_ID, 20, 30)
private val secondSection = firstSection + 40

@RunWith(AndroidJUnit4::class)
class MosaicSectionTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    private val layout = LazyMosaic(MosaicPattern(true, mosaicPlacements(true)), 3, 1.5f)
    private val state = LazyListState()
    private val current = mutableStateOf(Frame(firstSection, secondSection))

    @Test
    fun eachSectionRestartsAfterAPartialGroupAndPushesOffThePreviousHeading() {
        val initial = install(220)
        assertEquals(Offset(72f, 69f), initial.getValue("A").origin)
        assertEquals(Offset(72f, 187f), initial.getValue("B").origin)
        assertEquals(4, state.layoutInfo.totalItemsCount)
        runBlocking(Dispatchers.Main) {
            withTimeout(8_000) {
                assertEquals(50f, state.scrollBy(50f), 0f)
                assertHeadings(0, 68)
                assertEquals(60f, state.scrollBy(60f), 0f)
                assertHeadings(-9, 8)
                assertEquals(8f, state.scrollBy(8f), 0f)
                assertHeadings(null, 0)
            }
        }
    }

    @Test
    fun addingAndRemovingAnEarlierGroupKeepsTheOtherSectionsEditedTile() {
        val initial = install(560)
        val edited = initial.getValue("B").draft
        edited.intValue = 910
        val inserted = show(Frame(firstSection + listOf(40, 50), listOf(20, SHARED_ID, 30, 40)))
        assertEquals(5, state.layoutInfo.totalItemsCount)
        assertEquals(Offset(0f, 340f), inserted.getValue("B").origin)
        val removed = show(Frame(firstSection, secondSection))
        assertEquals(4, state.layoutInfo.totalItemsCount)
        assertEquals(Offset(72f, 187f), removed.getValue("B").origin)
        for (tiles in listOf(inserted, removed)) {
            assertSame(edited, tiles.getValue("B").draft)
            assertEquals(910, tiles.getValue("B").draft.intValue)
            assertSame(initial.getValue("A").draft, tiles.getValue("A").draft)
            assertEquals(SHARED_ID, tiles.getValue("A").draft.intValue)
        }
    }

    private fun install(height: Int): Map<String, Tile> {
        activity.scenario.onActivity { screen ->
            val host = ComposeView(screen)
            host.setContent {
                val frame = current.value
                LazyColumn(state = state) {
                    section("A", frame.first, frame)
                    section("B", frame.second, frame)
                }
            }
            screen.setContentView(host, ViewGroup.LayoutParams(WIDTH, height))
        }
        return current.value.await()
    }

    private fun LazyListScope.section(
        name: String,
        ids: List<Int>,
        frame: Frame,
    ) {
        stickyHeader(key = name) {
            val label =
                Modifier.semantics {
                    heading()
                    contentDescription = name
                }
            Layout(modifier = label) { _, _ -> layout(WIDTH, HEADING) {} }
        }
        keyedMosaicGroups(layout, ids, groupKey = { group -> "$name/$group" }) { id ->
            Card(name, id, frame)
        }
    }

    @Composable
    private fun Card(
        name: String,
        id: Int,
        frame: Frame,
    ) {
        val draft = rememberSaveable { mutableIntStateOf(id) }
        val record =
            Modifier.onPlaced {
                if (id == SHARED_ID) frame.record(name, Tile(it.positionInRoot(), draft))
            }
        Layout(modifier = record) { _, bounds -> layout(bounds.minWidth, bounds.minHeight) {} }
    }

    private fun show(frame: Frame): Map<String, Tile> {
        current.value = frame
        return frame.await()
    }

    private fun assertHeadings(
        first: Int?,
        second: Int,
    ) {
        val offsets = state.layoutInfo.visibleItemsInfo.associate { it.key to it.offset }
        assertEquals(first, offsets["A"])
        assertEquals(second, offsets["B"])
    }

    private class Tile(
        val origin: Offset,
        val draft: MutableIntState,
    )

    private class Frame(
        val first: List<Int>,
        val second: List<Int>,
    ) {
        private val tiles = mutableMapOf<String, Tile>()
        private val ready = CountDownLatch(2)

        fun record(
            name: String,
            tile: Tile,
        ) {
            if (name !in tiles) {
                tiles[name] = tile
                ready.countDown()
            }
        }

        fun await(): Map<String, Tile> {
            assertTrue("Both sections placed", ready.await(8, TimeUnit.SECONDS))
            return tiles
        }
    }
}
