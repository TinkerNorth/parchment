// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.observers

import android.os.Looper
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import mobi.parchment.compose.lazy.internal.core.DwellScheduler
import mobi.parchment.compose.lazy.internal.core.NO_DEADLINE
import mobi.parchment.compose.lazy.testing.minimumAllocatedBytes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class DwellSchedulerTest {
    @Test
    public fun earlierReplacementInterruptsLaterTimerAndNewDeadlinesAreRechecked() {
        val scheduler = DwellScheduler()
        val wakes = ArrayList<Long>()
        val start = SystemClock.uptimeMillis()
        val job =
            CoroutineScope(Dispatchers.Main.immediate).launch {
                scheduler.run { now ->
                    wakes.add(now - start)
                    if (wakes.size == 1) 200L else NO_DEADLINE
                }
            }
        try {
            scheduler.schedule(start, 2_000L)
            advance(100)
            scheduler.schedule(start + 100, 60L)
            advance(59)
            assertTrue(wakes.isEmpty())
            advance(1)
            assertEquals(listOf(160L), wakes)
            scheduler.schedule(start + 160, 400L)
            advance(399)
            assertEquals(listOf(160L), wakes)
            advance(1)
            assertEquals(listOf(160L, 560L), wakes)
            scheduler.schedule(start + 560, 100L)
            scheduler.schedule(start + 560, NO_DEADLINE)
            advance(200)
            assertEquals(2, wakes.size)
            scheduler.schedule(start + 760, Long.MAX_VALUE)
            advance(10)
            scheduler.schedule(start + 770, 10L)
            advance(10)
            assertEquals(listOf(160L, 560L, 780L), wakes)
            scheduler.schedule(start + 780, 10L)
        } finally {
            job.cancel()
        }
        advance(3_000)
        assertTrue(job.isCompleted)
        assertEquals(3, wakes.size)
    }

    @Test
    public fun unchangedAndPostponedDeadlinesAllocateNothing() {
        val scheduler = DwellScheduler()
        var now = 500L
        scheduler.schedule(now, 10_000L)
        val allocated =
            minimumAllocatedBytes(4096) {
                scheduler.schedule(now, 10_000L)
                now++
                scheduler.schedule(now, 10_000L)
            }
        assertEquals(0L, allocated)
    }

    private fun advance(millis: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(millis, TimeUnit.MILLISECONDS)
    }
}
