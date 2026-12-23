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
class MasonryViewportTest {
    @Test
    fun aTallLaneCrossesTwoStartsAtTheLeadingEdge() {
        val photos = Album(100_000, listOf(0.5f, 2f, 1f, 2f, 0.5f))
        val window = MasonryViewport(211, 67, 4, photos)
        val expected =
            listOf(
                MasonryTile(0, 0, 0, -70, 68, 136),
                MasonryTile(3, 1, 72, -32, 68, 34),
                MasonryTile(4, 2, 144, 1, 67, 134),
                MasonryTile(5, 1, 72, 6, 68, 68),
            )
        assertEquals(expected, window.visible(70, 8))
        assertEquals(expected.first(), window.leadingTile(70, 8))
        assertEquals(6, photos.reads)
        assertEquals(70L, window.offsetFor(4, 1, 8))
        assertEquals(expected, window.visible(70, 8))
        assertEquals(6, photos.reads)
    }

    @Test
    fun onePixelAddsALaneAndRemaindersStartAtTheLeadingEdge() {
        val photos = Album(3)

        fun widths(width: Int) = MasonryViewport(width, 67, 4, photos).visible(0, 1).map { it.width }
        assertEquals(emptyList<Int>(), widths(0))
        assertEquals(listOf(1), widths(1))
        assertEquals(listOf(102, 102), widths(208))
        assertEquals(listOf(67, 67, 67), widths(209))
        assertEquals(listOf(68, 67, 67), widths(210))
        assertEquals(listOf(68, 68, 67), widths(211))
    }

    @Test
    fun jumpingBeyondIntRangeKeepsOnePixelAndClampsAtTheLastPhoto() {
        val photos = Album(18_002, defaultRatio = 1f / 1024)
        val window = MasonryViewport(120, 120, 0, photos)
        val offset = window.offsetFor(18_000, -17, 48)
        assertEquals(2_211_840_017L, offset)
        assertEquals(18_001, photos.reads)
        assertEquals(-18, window.visible(offset + 1, 48).single().top)
        assertEquals(-18, window.leadingTile(offset + 1, 48)?.top)
        val tail = window.constrain(Long.MAX_VALUE, 48)
        assertEquals(18_002L * 122_880 - 48, tail)
        assertEquals(18_001, window.visible(tail, 48).single().position)
    }

    @Test
    fun replacingTheSuffixKeepsThePrefixAndForgetsTheRemovedTail() {
        val initial = Album(6)
        val window = MasonryViewport(66, 32, 2, initial)
        assertEquals(6, window.visible(0, 400).size)
        val next = Album(7, listOf(1f, 1f, 0.5f))
        window.replace(next, 2)
        val rebuilt = MasonryViewport(66, 32, 2, Album(7, listOf(1f, 1f, 0.5f)))
        assertEquals(rebuilt.visible(0, 400), window.visible(0, 400))
        assertEquals(5, next.reads)
        assertEquals(6, initial.reads)
        val shorter = Album(2)
        window.replace(shorter, 2)
        assertEquals(0L, window.constrain(80, 40))
        assertEquals(listOf(0, 1), window.visible(0, 400).map { it.position })
        assertEquals(0, shorter.reads)
    }

    @Test
    fun emptyGapsAndInvalidRequestsNeverPackUnavailablePositions() {
        val photos = Album(3)
        val window = MasonryViewport(64, 64, 4, photos)
        assertThrows(IllegalArgumentException::class.java) { MasonryViewport(64, 0, 4, photos) }
        assertThrows(IllegalArgumentException::class.java) { MasonryViewport(64, 64, -1, photos) }
        assertThrows(IllegalArgumentException::class.java) { window.offsetFor(3, 0, 10) }
        assertThrows(IllegalArgumentException::class.java) { window.replace(Album(1), 2) }
        assertTrue(window.visible(0, 0).isEmpty())
        assertEquals(0, photos.reads)
        assertTrue(window.visible(64, 4).isEmpty())
        assertEquals(0, window.leadingTile(65, 1)?.position)
        assertEquals(1, window.leadingTile(67, 1)?.position)
        assertEquals(0L, window.constrain(-4, 30))
        window.replace(Album(0), 0)
        assertTrue(window.visible(0, 100).isEmpty())
        assertEquals(null, window.leadingTile(0, 100))
        assertEquals(0L, window.constrain(100, 10))
    }

    private class Album(
        override val itemCount: Int,
        private val ratios: List<Float> = emptyList(),
        private val defaultRatio: Float = 1f,
    ) : MasonryPhotos {
        var reads = 0
            private set

        override fun getItemAspectRatio(position: Int): Float {
            require(position in 0 until itemCount)
            reads++
            return ratios.getOrElse(position) { defaultRatio }
        }
    }
}
