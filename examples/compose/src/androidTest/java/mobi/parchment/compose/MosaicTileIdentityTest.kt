// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.view.ViewGroup
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import mobi.parchment.widget.adapterview.gridpatternview.MosaicPattern
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private const val EDITED_ID = 40
private const val LOCAL_EDIT = 940
private const val SAVED_DRAFT = 740
private val original = listOf(10, 20, 30, EDITED_ID, 50, 60, 70)

@RunWith(AndroidJUnit4::class)
class MosaicTileIdentityTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    private val layout = LazyMosaic(MosaicPattern(true, mosaicPlacements(true)), 3, 1.5f)
    private val current = mutableStateOf(Frame(original))
    private lateinit var draft: MutableState<Pair<Int, Int>?>

    @Test
    fun reorderingSiblingsKeepsLocalStateAndComposition() {
        val first = edit()
        val moved = show(listOf(10, 20, EDITED_ID, 30, 50, 60, 70))
        assertSame(first.token, moved.token)
        assertEquals(LOCAL_EDIT, moved.local.intValue)
    }

    @Test
    fun crossingGroupsRecreatesTheTileButKeepsItsScreenDraft() {
        val first = edit()
        val inserted = show(listOf(90) + original)
        assertRecreated(first, inserted)
        val removed = show(original)
        assertRecreated(inserted, removed)
        val reordered = show(listOf(10, 20, 30, 50, EDITED_ID, 60, 70))
        assertRecreated(removed, reordered)
    }

    private fun edit(): TileState {
        activity.scenario.onActivity(::install)
        val first = current.value.await()
        assertEquals(EDITED_ID, first.local.intValue)
        first.local.intValue = LOCAL_EDIT
        draft.value = EDITED_ID to SAVED_DRAFT
        return first
    }

    private fun show(ids: List<Int>): TileState {
        val next = Frame(ids)
        current.value = next
        val tile = next.await()
        assertEquals(SAVED_DRAFT, tile.displayed)
        return tile
    }

    private fun assertRecreated(
        before: TileState,
        after: TileState,
    ) {
        assertNotSame(before.token, after.token)
        assertEquals(EDITED_ID, after.local.intValue)
    }

    private fun install(screen: ShelfConsumerActivity) {
        val host = ComposeView(screen)
        host.setContent {
            val editor = rememberSaveable { mutableStateOf<Pair<Int, Int>?>(null) }
            SideEffect { draft = editor }
            val frame = current.value
            LazyColumn {
                keyedMosaicGroups(layout, frame.ids) { id ->
                    Tile(frame, id, editor.value)
                }
            }
        }
        screen.setContentView(host, ViewGroup.LayoutParams(107, 420))
    }

    @Composable
    private fun Tile(
        frame: Frame,
        id: Int,
        draft: Pair<Int, Int>?,
    ) {
        val token = remember { Any() }
        val local = rememberSaveable { mutableIntStateOf(id) }
        val displayed = if (draft?.first == id) draft.second else id
        SideEffect { frame.observe(id, TileState(token, local, displayed)) }
        val label = Modifier.semantics { contentDescription = displayed.toString() }
        Layout(modifier = label) { _, constraints -> layout(constraints.minWidth, constraints.minHeight) {} }
    }

    private class Frame(
        val ids: List<Int>,
    ) {
        private val ready = CountDownLatch(ids.size)
        private val seen = mutableMapOf<Int, TileState>()

        fun observe(
            id: Int,
            state: TileState,
        ) {
            if (id !in seen) {
                seen[id] = state
                ready.countDown()
            }
        }

        fun await(): TileState {
            assertTrue("All tiles committed in $ids", ready.await(8, TimeUnit.SECONDS))
            for ((id, tile) in seen) {
                if (id != EDITED_ID) {
                    assertEquals(id, tile.displayed)
                    assertEquals(id, tile.local.intValue)
                }
            }
            return seen.getValue(EDITED_ID)
        }
    }

    private class TileState(
        val token: Any,
        val local: MutableIntState,
        val displayed: Int,
    )
}
