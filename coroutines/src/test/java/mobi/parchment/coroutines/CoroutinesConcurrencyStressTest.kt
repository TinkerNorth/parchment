// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.coroutines

import android.app.Activity
import android.content.Context
import android.database.DataSetObserver
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Adapter
import android.widget.FrameLayout
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mobi.parchment.widget.adapterview.AsyncListAdapter
import mobi.parchment.widget.adapterview.IncrementalAdapter
import mobi.parchment.widget.adapterview.OnViewportChangedListener
import mobi.parchment.widget.adapterview.OnWorkingRangeListener
import mobi.parchment.widget.adapterview.ScrollCompletion.Outcome
import mobi.parchment.widget.adapterview.SnapAlignment
import mobi.parchment.widget.adapterview.WorkingRangeSpec
import mobi.parchment.widget.adapterview.WorkingRangeSubscription
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.LockSupport

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35, 36], qualifiers = "w360dp-h800dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
internal class CoroutinesConcurrencyStressTest {
    private lateinit var controller: ActivityController<Activity>
    private lateinit var root: FrameLayout
    private lateinit var host: StressTrackedListView
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val defaultScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        root = FrameLayout(activity)
        host = StressTrackedListView(activity)
        host.workingRangeSpec =
            WorkingRangeSpec
                .Builder()
                .preloadLeadingScreens(1.5f)
                .displayLeadingScreens(0.5f)
                .trailingScreens(0.5f)
                .build()
        host.adapter = StressStableRows(80, idBase = 1_000L)
        activity.setContentView(root)
        root.addView(host, 320, 320)
        layoutHost()
    }

    @After
    fun tearDown() {
        mainScope.cancel()
        defaultScope.cancel()
        shadowOf(Looper.getMainLooper()).idle()
        controller.close()
    }

    @Test
    fun smoothScrollAwaitRacesMutationsInvalidIndicesAndDetachAcross220Iterations() {
        val validOutcomes = setOf(Outcome.COMPLETED, Outcome.INTERRUPTED, Outcome.TARGET_REMOVED, Outcome.REPLACED)
        val nonCancelled = ArrayList<Deferred<Outcome?>>()
        val cancelled = ArrayList<Deferred<Outcome?>>()

        for (iteration in 0 until 220) {
            val runnerScope = if (iteration % 2 == 0) defaultScope else mainScope
            val deferred = launchScrollAttempt(runnerScope, iteration)
            mutateHostForScrollIteration(iteration)

            if (iteration % 9 == 0) {
                deferred.cancel(CancellationException("stress cancel $iteration"))
                val added = cancelled.add(deferred)
                check(added)
            } else {
                val added = nonCancelled.add(deferred)
                check(added)
            }

            if (iteration % 20 == 19) {
                shadowOf(Looper.getMainLooper()).idleFor(100L, TimeUnit.MILLISECONDS)
            }
        }

        if (host.parent == null) {
            root.addView(host, 320, 320)
            layoutHost()
        }

        drainUntil(advanceAnimations = true) {
            nonCancelled.all { it.isCompleted } && cancelled.all { it.isCompleted }
        }

        for (deferred in nonCancelled) {
            assertFalse("Non-cancelled request must not be cancelled", deferred.isCancelled)
            val outcome = runBlocking { deferred.await() }
            assertTrue("Unexpected scroll outcome: $outcome", outcome == null || outcome in validOutcomes)
        }
        assertTrue(cancelled.all { it.isCompleted })
        assertEquals(0, host.activeViewportListeners)
        assertEquals(0, host.openWorkingRangeCount())
        assertEquals(0, host.activeCheckedListeners)
        assertNull(host.installedCheckedListener)
    }

    @Test
    fun submitListAndAwaitSupersedingBurstsAcross220IterationsResolveWithoutHanging() {
        val adapter = StressAsyncAdapter(Dispatchers.Default.asDiffExecutor())

        // Part A: 40 rapid superseding bursts x 5 submissions (= 200 calls) on Main.immediate with Default diffing.
        for (burst in 0 until 40) {
            val burstJobs = ArrayList<Deferred<Boolean>>(5)
            val baseId = burst * 10L
            val finalSnapshot = listOf(StressItem(baseId + 1L, "b$burst-final"), StressItem(baseId + 2L, "tail"))
            for (step in 0 until 5) {
                val payload =
                    if (step == 4) {
                        finalSnapshot
                    } else {
                        listOf(StressItem(baseId + step.toLong(), "b$burst-s$step"))
                    }
                val added = burstJobs.add(mainScope.async { adapter.submitListAndAwait(payload) })
                check(added)
            }
            drainUntil { burstJobs.all { it.isCompleted } }
            for (step in 0 until 4) {
                val committed = runBlocking { burstJobs[step].await() }
                assertFalse("Burst $burst step $step must resolve false when superseded", committed)
            }
            assertTrue("Burst $burst final submission must commit true", runBlocking { burstJobs[4].await() })
            assertEquals(finalSnapshot.size, adapter.count)
            assertEquals(finalSnapshot[0], adapter.getItem(0))
            assertEquals(finalSnapshot[1], adapter.getItem(1))
            assertEquals(0, adapter.observerCount)
        }

        // Part B: 40 concurrent multi-threaded submissions on Dispatchers.Default with interleaved cancels.
        val concurrentJobs = ArrayList<Deferred<Boolean>>(40)
        val cancelledJobs = ArrayList<Deferred<Boolean>>(10)
        for (idx in 0 until 40) {
            val items = listOf(StressItem(10_000L + idx.toLong(), "concurrent-$idx"))
            val job = defaultScope.async { adapter.submitListAndAwait(items) }
            if (idx % 5 == 0) {
                job.cancel(CancellationException("cancel concurrent $idx"))
                val added = cancelledJobs.add(job)
                check(added)
            } else {
                val added = concurrentJobs.add(job)
                check(added)
            }
        }
        drainUntil { concurrentJobs.all { it.isCompleted } && cancelledJobs.all { it.isCompleted } }
        assertEquals(0, adapter.observerCount)

        // Settling final commit verifies adapter remains completely healthy and matches exact snapshot.
        val settled = listOf(StressItem(99_001L, "settled-A"), StressItem(99_002L, "settled-B"))
        val settleJob = defaultScope.async { adapter.submitListAndAwait(settled) }
        drainUntil { settleJob.isCompleted }
        assertTrue(runBlocking { settleJob.await() })
        assertEquals(2, adapter.count)
        assertEquals(settled[0], adapter.getItem(0))
        assertEquals(settled[1], adapter.getItem(1))
        assertEquals(0, adapter.observerCount)
    }

    @Test
    fun flowCollectorsConcurrentChurnAcross220IterationsLeakZeroListeners() {
        val counters = ChurnCounters()
        val activeJobs = ArrayList<Job>()
        val allLaunchedJobs = ArrayList<Job>(220)

        host.isMultiSelectEnabled = true
        for (iteration in 0 until 220) {
            val runner = if (iteration % 2 == 0) defaultScope else mainScope
            val job = launchChurnCollector(runner, iteration, counters)
            val trackedAll = allLaunchedJobs.add(job)
            check(trackedAll)

            if (iteration % 13 == 0) {
                job.cancel()
            } else {
                val added = activeJobs.add(job)
                check(added)
            }

            mutateHostForFlowIteration(iteration)
            if (activeJobs.size >= 8) {
                shadowOf(Looper.getMainLooper()).idle()
                val victim = activeJobs.removeAt(0)
                victim.cancel()
                shadowOf(Looper.getMainLooper()).idle()
            }
        }

        drainUntil { counters.allKindsObserved() }
        for (job in activeJobs) {
            job.cancel()
        }
        drainUntil { allLaunchedJobs.all { it.isCompleted } }

        assertNull("Unexpected collector failure: ${counters.firstError}", counters.firstError)
        assertTrue(counters.allKindsObserved())
        assertEquals("Zero leaked viewport listeners", 0, host.activeViewportListeners)
        assertEquals("Zero leaked working-range subscriptions", 0, host.openWorkingRangeCount())
        assertEquals("Zero leaked additive checked listeners", 0, host.activeCheckedListeners)
        assertNull("Primary checked listener must remain untouched", host.installedCheckedListener)
    }

    @Test
    fun multiCollectorWavesOnCheckedHubAndFlowsCleanUpCompletelyAfterEveryWave() {
        val failure = AtomicReference<Throwable?>(null)
        host.isMultiSelectEnabled = true

        for (wave in 0 until 30) {
            val waveJobs = ArrayList<Job>(8)
            val waveReceived = AtomicInteger(0)
            for (slot in 0 until 8) {
                val job =
                    defaultScope.launch(start = CoroutineStart.DEFAULT) {
                        collectWaveSlot(slot, waveReceived, failure)
                    }
                val added = waveJobs.add(job)
                check(added)
            }

            drainUntil { waveReceived.get() >= 4 }
            host.setItemChecked(wave % 12, wave % 2 == 0)
            if (wave % 5 == 0) {
                host.clearChoices()
            }
            if (wave % 6 == 0) {
                root.removeView(host)
                shadowOf(Looper.getMainLooper()).idle()
                root.addView(host, 320, 320)
                layoutHost()
            }
            shadowOf(Looper.getMainLooper()).idle()

            for (job in waveJobs) {
                job.cancel()
            }
            drainUntil { waveJobs.all { it.isCompleted } }

            assertNull("Unexpected error in wave $wave: ${failure.get()}", failure.get())
            assertEquals("Leaked viewport listener after wave $wave", 0, host.activeViewportListeners)
            assertEquals("Leaked working-range subscription after wave $wave", 0, host.openWorkingRangeCount())
            assertEquals("Leaked additive checked listener after wave $wave", 0, host.activeCheckedListeners)
            assertNull("Primary checked listener disturbed in wave $wave", host.installedCheckedListener)
        }
    }

    private fun launchScrollAttempt(
        runnerScope: CoroutineScope,
        iteration: Int,
    ): Deferred<Outcome?> =
        when (iteration % 6) {
            0 -> runnerScope.async { host.awaitSmoothScrollToPosition(iteration % 70) }
            1 -> {
                val targetId = 1_000L + (iteration % 70)
                runnerScope.async { host.awaitSmoothScrollToItemId(targetId, SnapAlignment.CENTER) }
            }
            2 -> runnerScope.async { host.awaitSmoothScrollToPosition(-1) }
            3 -> runnerScope.async { host.awaitSmoothScrollToPosition(99_999) }
            4 -> runnerScope.async { host.awaitSmoothScrollToItemId(-999L) }
            else -> runnerScope.async { host.awaitSmoothScrollToPosition(65) }
        }

    private fun mutateHostForScrollIteration(iteration: Int) {
        when (iteration % 11) {
            2 -> {
                host.adapter = StressStableRows(5, idBase = 2_000L)
                layoutHost()
            }
            5 -> {
                host.adapter = StressStableRows(80, idBase = 1_000L)
                layoutHost()
            }
            7 -> {
                root.removeView(host)
                shadowOf(Looper.getMainLooper()).idle()
            }
            8 -> {
                if (host.parent == null) {
                    root.addView(host, 320, 320)
                }
                layoutHost()
            }
        }
    }

    private fun mutateHostForFlowIteration(iteration: Int) {
        if (iteration % 7 == 0) {
            val scrolled = host.scrollByPixels(if (iteration % 14 == 0) 60 else -30)
            check(scrolled >= Int.MIN_VALUE)
            host.setItemChecked(iteration % 10, iteration % 2 == 0)
            layoutHost()
        }
        if (iteration % 29 == 0) {
            root.removeView(host)
            shadowOf(Looper.getMainLooper()).idle()
            root.addView(host, 320, 320)
            layoutHost()
        }
    }

    private fun launchChurnCollector(
        runner: CoroutineScope,
        iteration: Int,
        counters: ChurnCounters,
    ): Job =
        runner.launch {
            try {
                when (iteration % 4) {
                    0 -> host.viewportStates().collect { counters.recordViewport() }
                    1 -> host.workingRangeSnapshots().collect { counters.recordRangeSnapshot() }
                    2 -> host.workingRangeEvents().collect { counters.recordRangeEvent() }
                    else -> host.checkedItemIds().collect { counters.recordChecked() }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                counters.recordFailure(error)
            }
        }

    private suspend fun collectWaveSlot(
        slot: Int,
        received: AtomicInteger,
        failure: AtomicReference<Throwable?>,
    ) {
        try {
            when (slot % 4) {
                0 -> host.checkedItemIds().collect { check(received.incrementAndGet() > 0) }
                1 -> host.viewportStates().collect { check(received.incrementAndGet() > 0) }
                2 -> host.workingRangeSnapshots().collect { check(received.incrementAndGet() > 0) }
                else -> host.workingRangeEvents().collect { check(received.incrementAndGet() > 0) }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            val recorded = failure.compareAndSet(null, error)
            check(recorded || failure.get() != null)
        }
    }

    private fun layoutHost() {
        val exact = View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY)
        host.measure(exact, exact)
        host.layout(0, 0, 320, 320)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun drainUntil(
        advanceAnimations: Boolean = false,
        timeoutMillis: Long = 10_000L,
        condition: () -> Boolean,
    ) {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis)
        val mainLooper = shadowOf(Looper.getMainLooper())
        while (!condition()) {
            if (advanceAnimations) {
                mainLooper.idleFor(50L, TimeUnit.MILLISECONDS)
            } else {
                mainLooper.idle()
            }
            if (condition()) return
            assertTrue("Timed out waiting for concurrent coroutines to finish", System.nanoTime() < deadline)
            LockSupport.parkNanos(1_000_000L)
        }
        mainLooper.idle()
    }
}

private class ChurnCounters {
    private val viewport = AtomicInteger(0)
    private val rangeSnapshot = AtomicInteger(0)
    private val rangeEvent = AtomicInteger(0)
    private val checked = AtomicInteger(0)
    private val failure = AtomicReference<Throwable?>(null)

    val firstError: Throwable?
        get() = failure.get()

    fun recordViewport() {
        check(viewport.incrementAndGet() > 0)
    }

    fun recordRangeSnapshot() {
        check(rangeSnapshot.incrementAndGet() > 0)
    }

    fun recordRangeEvent() {
        check(rangeEvent.incrementAndGet() > 0)
    }

    fun recordChecked() {
        check(checked.incrementAndGet() > 0)
    }

    fun recordFailure(error: Throwable) {
        val recorded = failure.compareAndSet(null, error)
        check(recorded || failure.get() != null)
    }

    fun allKindsObserved(): Boolean =
        viewport.get() > 0 &&
            rangeSnapshot.get() > 0 &&
            rangeEvent.get() > 0 &&
            checked.get() > 0
}

private class StressTrackedListView(
    context: Context,
) : ListView<Adapter>(context) {
    private val viewportCount = AtomicInteger(0)
    private val checkedCount = AtomicInteger(0)
    private val subscriptions = CopyOnWriteArrayList<WorkingRangeSubscription>()

    @Volatile
    var installedCheckedListener: OnCheckedItemsChangedListener? = null
        private set

    val activeViewportListeners: Int
        get() = viewportCount.get()

    val activeCheckedListeners: Int
        get() = checkedCount.get()

    fun openWorkingRangeCount(): Int = subscriptions.count { !it.isClosed }

    override fun addOnViewportChangedListener(listener: OnViewportChangedListener?) {
        if (listener != null) {
            check(viewportCount.incrementAndGet() > 0)
        }
        super.addOnViewportChangedListener(listener)
    }

    override fun removeOnViewportChangedListener(listener: OnViewportChangedListener?) {
        if (listener != null) {
            check(viewportCount.decrementAndGet() >= 0)
        }
        super.removeOnViewportChangedListener(listener)
    }

    override fun observeWorkingRange(listener: OnWorkingRangeListener): WorkingRangeSubscription {
        val subscription = super.observeWorkingRange(listener)
        val added = subscriptions.add(subscription)
        check(added)
        return subscription
    }

    override fun setOnCheckedItemsChangedListener(listener: OnCheckedItemsChangedListener?) {
        installedCheckedListener = listener
        super.setOnCheckedItemsChangedListener(listener)
    }

    override fun addOnCheckedItemsChangedListener(listener: OnCheckedItemsChangedListener) {
        check(checkedCount.incrementAndGet() > 0)
        super.addOnCheckedItemsChangedListener(listener)
    }

    override fun removeOnCheckedItemsChangedListener(listener: OnCheckedItemsChangedListener) {
        check(checkedCount.decrementAndGet() >= 0)
        super.removeOnCheckedItemsChangedListener(listener)
    }
}

private class StressStableRows(
    private val count: Int,
    private val idBase: Long,
) : IncrementalAdapter() {
    override fun getCount(): Int = count

    override fun hasStableIds(): Boolean = true

    override fun getItem(position: Int): Long = idBase + position

    override fun getItemId(position: Int): Long = idBase + position

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View = convertView ?: View(parent.context).apply { layoutParams = ViewGroup.LayoutParams(100, 100) }
}

private data class StressItem(
    val id: Long,
    val label: String,
)

private class StressAsyncAdapter(
    worker: Executor,
) : AsyncListAdapter<StressItem>(worker) {
    private val observers = AtomicInteger(0)

    val observerCount: Int
        get() = observers.get()

    override fun registerDataSetObserver(observer: DataSetObserver) {
        super.registerDataSetObserver(observer)
        check(observers.incrementAndGet() > 0)
    }

    override fun unregisterDataSetObserver(observer: DataSetObserver) {
        super.unregisterDataSetObserver(observer)
        check(observers.decrementAndGet() >= 0)
    }

    override fun getStableId(item: StressItem): Long = item.id

    override fun areContentsTheSame(
        previous: StressItem,
        next: StressItem,
    ): Boolean = previous == next

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View = convertView ?: View(parent.context)
}
