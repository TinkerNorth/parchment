// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.perf

import mobi.parchment.compose.lazy.testing.AllocationRunner
import mobi.parchment.compose.lazy.testing.AllocationWorkloads
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

public class AllocationWorkloadsTest {
    @Test
    public fun sameAndSlidingWindowsExerciseDifferentViewabilityEvents() {
        val counts = mutableMapOf<String, Long>()
        val runner =
            AllocationRunner { name, _, frame ->
                frame.run(0)
                counts[name] = frame.run(1)
            }
        AllocationWorkloads().run(runner)
        assertEquals(14, counts.size)
        assertEquals(13_188L, counts.getValue("compose_native.list_extent_10k_frame_lookup"))
        assertEquals(499L, counts.getValue("compose_native.viewability_12items_same_window"))
        assertEquals(496L, counts.getValue("compose_native.viewability_12items_sliding_window"))
        assertEquals(3L, counts.getValue("compose_native.prefetcher_sliding_window"))
        assertTrue(counts.getValue("compose_native.projected_bounds_12cards") in 1L..11L)
        assertTrue(counts.getValue("spatial.masonry_10k_visible_window_query") > 0)
        assertTrue(counts.getValue("spatial.justified_10k_visible_window_query") > 0)
    }
}
