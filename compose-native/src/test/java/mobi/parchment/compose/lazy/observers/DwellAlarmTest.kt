// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.observers

import android.os.Looper
import android.os.SystemClock
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import mobi.parchment.compose.lazy.internal.core.DwellScheduler
import mobi.parchment.compose.lazy.internal.core.NO_DEADLINE
import mobi.parchment.compose.lazy.testing.minimumAllocatedBytes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [24, 35])
internal class DwellAlarmTest {
    private val main = shadowOf(Looper.getMainLooper())
    private val scheduler = DwellScheduler()
    private val start = SystemClock.uptimeMillis()
    private val wakes = mutableListOf<Long>()

    @Test
    fun clearingTheDeadlineRemovesThePendingAlarm() {
        val job = CoroutineScope(Dispatchers.Main.immediate).launch { scheduler.run(::record) }
        try {
            val initial = main.nextScheduledTaskTime
            scheduler.schedule(start, 100L)
            assertNotEquals(initial, main.nextScheduledTaskTime)
            scheduler.schedule(start, NO_DEADLINE)
            assertEquals(initial, main.nextScheduledTaskTime)
            scheduler.schedule(start, 30L)
            assertNotEquals(initial, main.nextScheduledTaskTime)
            job.cancel()
            assertEquals(initial, main.nextScheduledTaskTime)
            advance(101L)
            assertTrue(wakes.isEmpty())
        } finally {
            job.cancel()
        }
    }

    @Test
    fun movingTheDeadlineLaterKeepsOneAlarmAndDoesNotEvaluateUntilSettled() {
        val owner = Owner()
        val job = CoroutineScope(owner).launch { scheduler.run(::record) }
        try {
            scheduler.schedule(start, 150L)
            owner.drain()
            val first = main.nextScheduledTaskTime
            var elapsed = 0L
            val allocated =
                minimumAllocatedBytes(4096) {
                    elapsed++
                    scheduler.schedule(start + elapsed, 150L)
                }
            assertEquals(0L, allocated)
            assertEquals(first, main.nextScheduledTaskTime)
            assertEquals(first, main.lastScheduledTaskTime)
            advance(150L)
            owner.drain()
            assertTrue(wakes.isEmpty())
            advance(elapsed - 1L)
            owner.drain()
            assertTrue(wakes.isEmpty())
            advance(1L)
            owner.drain()
            assertEquals(listOf(elapsed + 150L), wakes)
        } finally {
            job.cancel()
            owner.drain()
        }
    }

    @Test
    fun reentrantReplacementAtTheSameInstantWinsOverTheWakeResult() {
        fun replace(now: Long): Long {
            record(now)
            if (wakes.size == 1) scheduler.schedule(now, 0L)
            return NO_DEADLINE
        }
        val job = CoroutineScope(Dispatchers.Main.immediate).launch { scheduler.run(::replace) }
        try {
            scheduler.schedule(start, 10L)
            advance(10L)
            assertEquals(listOf(10L, 10L), wakes)
        } finally {
            job.cancel()
        }
    }

    @Test
    fun reentrantClearWinsOverTheWakeResult() {
        fun clear(now: Long): Long {
            record(now)
            scheduler.schedule(now, NO_DEADLINE)
            return 10L
        }
        val job = CoroutineScope(Dispatchers.Main.immediate).launch { scheduler.run(::clear) }
        try {
            scheduler.schedule(start, 10L)
            advance(30L)
            assertEquals(listOf(10L), wakes)
        } finally {
            job.cancel()
        }
    }

    @Test
    fun queuedWakeRechecksPostponementOnTheOwnerAndSamplesAtDelivery() {
        val owner = Owner()
        val job = CoroutineScope(owner).launch { scheduler.run(::record) }
        try {
            scheduler.schedule(start, 10L)
            owner.drain()
            advance(10L)
            scheduler.schedule(start + 10L, 30L)
            owner.drain()
            advance(29L)
            owner.drain()
            assertTrue(wakes.isEmpty())
            advance(11L)
            assertTrue(wakes.isEmpty())
            owner.drain()
            assertEquals(listOf(50L), wakes)
        } finally {
            job.cancel()
            owner.drain()
        }
    }

    @Test
    fun cancellationDropsAnAlarmAlreadyQueuedOnTheOwner() {
        val owner = Owner()
        val job = CoroutineScope(owner).launch { scheduler.run(::record) }
        scheduler.schedule(start, 10L)
        owner.drain()
        advance(10L)
        assertTrue(owner.hasWork)
        job.cancel()
        owner.drain()
        assertTrue(job.isCompleted)
        assertTrue(wakes.isEmpty())
    }

    private fun record(now: Long): Long {
        wakes.add(now - start)
        return NO_DEADLINE
    }

    private fun advance(millis: Long) {
        main.idleFor(millis, TimeUnit.MILLISECONDS)
    }

    private class Owner : CoroutineDispatcher() {
        private val tasks = ArrayDeque<Runnable>()
        val hasWork: Boolean
            get() = tasks.isNotEmpty()

        override fun dispatch(
            context: CoroutineContext,
            block: Runnable,
        ) {
            tasks.addLast(block)
        }

        fun drain() {
            while (tasks.isNotEmpty()) tasks.removeFirst().run()
        }
    }
}
