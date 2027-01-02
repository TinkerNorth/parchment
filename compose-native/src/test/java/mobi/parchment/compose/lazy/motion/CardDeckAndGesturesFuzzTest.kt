// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.motion

import mobi.parchment.compose.lazy.ParchmentCardDeckState
import mobi.parchment.compose.lazy.ParchmentCardSwipeDirection
import mobi.parchment.compose.lazy.computeDeckVisibleCount
import mobi.parchment.compose.lazy.testing.DeterministicComposeFuzzHarness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

internal class CardDeckAndGesturesFuzzTest {
    @Test
    fun randomDeckChangesMatchIndependentUndoModelAndKeepProgressFinite() {
        DeterministicComposeFuzzHarness.runCorpus("CardDeckAndGesturesFuzzTest", 12_000) { session, steps ->
            val deck = ParchmentCardDeckState()
            val history = mutableListOf<Int>()
            var top = 0
            var count = 200
            deck.syncItemCount(count)
            repeat(steps) { step ->
                val operation = session.nextInt(14)
                val index = session.nextInt(250)
                session.recordOp(step, "operation=$operation index=$index count=$count top=$top")
                when (operation) {
                    0 -> {
                        count = index
                        deck.syncItemCount(count)
                        top = minOf(top, count)
                        history.removeAll { it >= count }
                    }
                    1 -> {
                        deck.bringToFront(index)
                        top = minOf(index, maxOf(0, count - 1))
                    }
                    2 -> {
                        deck.reset(index)
                        top = minOf(index, count)
                        history.clear()
                    }
                    3 -> {
                        assertEquals(history.isNotEmpty(), deck.undo())
                        if (history.isNotEmpty()) top = history.removeAt(history.lastIndex)
                    }
                    4 -> {
                        deck.updateDrag(Float.NaN, Float.POSITIVE_INFINITY, Float.NaN, -1f)
                        assertEquals(0f, deck.dragOffsetX, 0f)
                        assertEquals(0f, deck.dragOffsetY, 0f)
                    }
                    5 -> deck.updateDrag(session.nextFloatSigned(500f), session.nextFloatSigned(500f), 100f, 200f)
                    6 -> deck.cancelActiveInteraction()
                    else -> {
                        deck.dismiss(ParchmentCardSwipeDirection.entries[session.nextInt(4)])
                        if (top < count) {
                            history.remove(top)
                            history.add(top++)
                            if (history.size > 64) history.removeAt(0)
                        }
                    }
                }
                assertEquals(top, deck.topIndex)
                assertEquals(history.size, deck.dismissedCount)
                assertEquals(history.isNotEmpty(), deck.canUndo)
                assertTrue(deck.swipeProgressX in -1f..1f)
                assertTrue(deck.swipeProgressY in -1f..1f)
            }
        }
    }

    @Test
    fun unattachedDeckAtMaximumIndexDoesNotWrapAround() {
        val deck = ParchmentCardDeckState(Int.MAX_VALUE)
        deck.dismiss(ParchmentCardSwipeDirection.LEFT)
        assertEquals(Int.MAX_VALUE, deck.topIndex)
        assertEquals(0, deck.dismissedCount)
        assertEquals(3, computeDeckVisibleCount(0, 3, Int.MAX_VALUE))
    }
}
