// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark.compose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GestureTest {
    @Test
    fun partialPeelsBrakeToAvoidVelocityDismissAndCommittedPeelsClearThreshold() {
        for (gesture in Peel.entries) {
            var previous = 0f
            for (step in 1..gesture.frames) {
                val next = gesture.progress(step)
                assertTrue(next in previous..gesture.distance)
                previous = next
            }
            assertEquals(gesture.distance, previous, 0f)
        }
        assertEquals(18, Peel.PARTIAL.frames)
        assertEquals(20, Peel.COMMIT.frames)
        assertEquals(0.25f, Peel.PARTIAL.distance, 0f)
        assertEquals(0.55f, Peel.COMMIT.distance, 0f)
        assertTrue(Peel.PARTIAL.progress(17) > 0.249f)
    }

    @Test
    fun repeatedVisitsAreEntriesAndOnlyExtraCommitsToMountedItemsAreRecompositions() {
        val counts = CompositionCounts()
        val a = counts.item()
        a.commit()
        a.commit()
        counts.start()
        a.commit()
        val b = counts.item()
        b.commit()
        b.commit()
        counts.item().commit()
        assertEquals(2, counts.recompositions)
        assertEquals(2, counts.entries)
    }
}
