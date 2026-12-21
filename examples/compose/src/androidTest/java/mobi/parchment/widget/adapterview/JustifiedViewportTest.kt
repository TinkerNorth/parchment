// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class JustifiedViewportTest {
    @Test
    fun onePixelFromEachRowKeepsFullPhotoSizesAndTheGapEmpty() {
        val viewport = JustifiedViewport(315, 100, 5, Album(5))
        val expected =
            listOf(
                VisiblePhoto(0, 0, -101, 102, 102),
                VisiblePhoto(1, 107, -101, 101, 102),
                VisiblePhoto(2, 213, -101, 102, 102),
                VisiblePhoto(3, 0, 6, 100, 100),
                VisiblePhoto(4, 105, 6, 100, 100),
            )
        assertEquals(expected, viewport.visible(101, 7))
        assertTrue(viewport.visible(102, 5).isEmpty())
        assertEquals(0L, viewport.constrain(-1, 32))
        assertEquals(175L, viewport.constrain(Long.MAX_VALUE, 32))
        assertEquals(0L, viewport.constrain(32, 250))
    }

    @Test
    fun coldJumpReadsOnlyTheNeededPrefixAndWarmReturnReusesIt() {
        val album = Album(100_003)
        val viewport = JustifiedViewport(300, 100, 0, album)
        assertEquals(0, album.reads)
        val offset = viewport.offsetFor(15_001, -7, 51)
        assertEquals(500_007L, offset)
        assertEquals(listOf(15_000, 15_001, 15_002), viewport.visible(offset, 51).map { it.position })
        val coldReads = album.reads
        assertTrue("Prefix and lookahead read $coldReads ratios", coldReads in 15_003..15_067)
        assertEquals(3L, viewport.offsetFor(1, -3, 51))
        assertEquals(-3, viewport.visible(3, 51).first().top)
        assertEquals(coldReads, album.reads)
    }

    @Test
    fun anAppendCanMoveAnEarlierPhotoToTheRowContainingTheAnchor() {
        val initial = Album(4, 1.2f, 1.2f, 1.4f, 1.4f)
        val viewport = JustifiedViewport(60, 20, 0, initial)
        assertEquals(18L, viewport.offsetFor(3, -2, 10))
        assertEquals(3, viewport.visible(18, 10).single().position)
        viewport.append(Album(5, 1.2f, 1.2f, 1.4f, 1.4f, 5f))
        val moved = viewport.offsetFor(3, -2, 10)
        assertEquals(27L, moved)
        val photos = viewport.visible(moved, 10)
        assertEquals(listOf(2, 3), photos.map { it.position })
        assertEquals(-2, photos.last().top)
        assertThrows(IllegalArgumentException::class.java) { viewport.append(initial) }
    }

    @Test
    fun emptyOrCollapsedViewportsReadNoMetadata() {
        val album = Album(3)
        val hidden = JustifiedViewport(0, 100, 5, album)
        assertTrue(hidden.visible(10, 12).isEmpty())
        assertEquals(0L, hidden.constrain(10, 12))
        val viewport = JustifiedViewport(320, 100, 5, album)
        assertTrue(viewport.visible(10, 0).isEmpty())
        assertEquals(0L, viewport.constrain(10, 0))
        assertEquals(0, album.reads)
        val empty = JustifiedViewport(320, 100, 5, Album(0))
        assertTrue(empty.visible(0, 10).isEmpty())
        assertEquals(0L, empty.constrain(10, 10))
        assertThrows(IllegalArgumentException::class.java) { JustifiedViewport(30, 12, 0, Album(-1)) }
    }

    private class Album(
        override val itemCount: Int,
        private vararg val ratios: Float,
    ) : JustifiedPhotos {
        var reads = 0

        override fun getItemAspectRatio(position: Int): Float {
            reads++
            return if (ratios.isEmpty()) 1f else ratios[position]
        }
    }
}
