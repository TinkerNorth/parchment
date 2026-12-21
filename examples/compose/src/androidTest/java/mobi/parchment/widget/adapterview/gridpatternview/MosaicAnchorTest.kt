// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview

import android.view.ViewGroup
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.ComposeView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import mobi.parchment.compose.MosaicAnchor
import mobi.parchment.compose.MosaicSnapshot
import mobi.parchment.compose.ShelfConsumerActivity
import mobi.parchment.compose.mosaicPlacements
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

private const val ANCHOR_ID = 4_294_967_339L
private const val VIEWPORT = 57

@RunWith(AndroidJUnit4::class)
class MosaicAnchorTest {
    private val captured = MosaicAnchor(ANCHOR_ID, 3, -24)
    private var seed = captured
    private lateinit var restored: MosaicAnchor

    @Test
    fun recreationKeepsTheLongIdAndClippedEdgeWhileDataLoads() {
        ActivityScenario.launch(ShelfConsumerActivity::class.java).use { activity ->
            activity.onActivity(::attach)
            assertEquals(captured, restored)
            seed = MosaicAnchor(1L, 0, 0)
            activity.recreate()
            activity.onActivity(::attach)
            assertNotSame(captured, restored)
            assertEquals(captured, restored)
            assertNull(restored.positionIn(null))
            val moved = Rows(100_012, 100_003)
            assertEquals(5_200_180L, offset(restored, moved, vertical = true))
            assertEquals(1, moved.lookups)
        }
    }

    @Test
    fun movingAcrossChaptersKeepsTheSignedLogicalEdgeOnBothAxes() {
        val moved = Rows(9, 0)
        val leading = captured.copy(edgeFromPadding = 56)
        for (vertical in listOf(true, false)) {
            assertEquals(76L, offset(captured, moved, vertical))
            assertEquals(100L, offset(leading, Rows(9, 3), vertical))
            assertEquals(0L, offset(leading, Rows(9, 1), vertical))
            assertEquals(356L, offset(captured, Rows(9, 7), vertical))
        }
    }

    @Test
    fun confirmedRemovalKeepsTheOrdinalOrClampsToTheNewTail() {
        assertEquals(3, captured.positionIn(Rows(9)))
        assertEquals(1, captured.positionIn(Rows(2)))
        assertEquals(-1, captured.positionIn(Rows(0)))
    }

    @Test
    fun invalidOrStalePositionsCannotSilentlyRetargetTheAnchor() {
        assertThrows(IllegalArgumentException::class.java) { MosaicAnchor(ANCHOR_ID, -1, 0) }
        val invalid = listOf(Rows(-1), Rows(9, -2), Rows(9, 9), Rows(9, 4, actual = 7))
        for (rows in invalid) {
            assertThrows(IllegalArgumentException::class.java) { captured.positionIn(rows) }
        }
    }

    private fun attach(screen: ShelfConsumerActivity) {
        val host = ComposeView(screen)
        host.id = android.R.id.custom
        host.setContent {
            val anchor = rememberSaveable(saver = MosaicAnchor) { seed }
            SideEffect { restored = anchor }
        }
        screen.findViewById<ViewGroup>(android.R.id.content).addView(host, 1, 1)
    }

    private fun offset(
        anchor: MosaicAnchor,
        rows: Rows,
        vertical: Boolean,
    ): Long {
        val definition = GridPatternGroupDefinition(vertical, mosaicPlacements(vertical))
        val template = PatternChapterIndex.Template(vertical, listOf(definition))
        val chapters = PatternChapterIndex(template, intArrayOf(3), rows.itemCount)
        val pixels = chapters.measure(107, 3, 1.5f)
        val position = checkNotNull(anchor.positionIn(rows))
        return pixels.scrollForTile(position, anchor.edgeFromPadding, VIEWPORT)
    }

    private class Rows(
        override val itemCount: Int,
        private val result: Int = -1,
        private val actual: Int = result,
    ) : MosaicSnapshot {
        var lookups = 0
            private set

        override fun positionForStableId(id: Long): Int {
            lookups++
            assertEquals(ANCHOR_ID, id)
            return result
        }

        override fun idAt(position: Int): Long = if (position == actual) ANCHOR_ID else position.toLong()
    }
}
