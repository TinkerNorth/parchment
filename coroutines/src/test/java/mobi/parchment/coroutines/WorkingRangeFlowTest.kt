// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.coroutines

import android.app.Activity
import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Adapter
import android.widget.FrameLayout
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mobi.parchment.widget.adapterview.IncrementalAdapter
import mobi.parchment.widget.adapterview.OnWorkingRangeListener
import mobi.parchment.widget.adapterview.WorkingRangeSnapshot
import mobi.parchment.widget.adapterview.WorkingRangeSpec
import mobi.parchment.widget.adapterview.WorkingRangeSubscription
import mobi.parchment.widget.adapterview.WorkingRangeTier
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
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
import java.io.IOException
import java.util.concurrent.Executors

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
internal class WorkingRangeFlowTest {
    private lateinit var controller: ActivityController<Activity>
    private lateinit var host: TrackedWorkingRangeList
    private val scope = CoroutineScope(Dispatchers.Main.immediate)
    private val worker = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        host = TrackedWorkingRangeList(activity)
        host.workingRangeSpec =
            WorkingRangeSpec
                .Builder()
                .preloadLeadingScreens(1.5f)
                .displayLeadingScreens(0.5f)
                .trailingScreens(0.5f)
                .build()
        host.adapter = WorkingRangeRows(60)
        val root = FrameLayout(activity)
        activity.setContentView(root)
        root.addView(host, 240, 240)
        layoutHost()
    }

    @After
    fun tearDown() {
        scope.cancel()
        drain()
        worker.close()
        controller.close()
    }

    @Test
    fun workingRangeSnapshotsEmitsUpdatesConflatesAndClosesSubscriptionOnCancel() {
        val snapshots = mutableListOf<WorkingRangeSnapshot>()
        val job = scope.launch { host.workingRangeSnapshots().collect(snapshots::add) }
        drain()
        assertEquals(1, host.subscriptions.size)
        assertFalse(host.subscriptions.single().isClosed)
        assertEquals(1, snapshots.size)

        assertTrue(host.scrollByPixels(120) > 0)
        layoutHost()
        assertTrue(snapshots.size >= 2)
        assertNotEquals(snapshots.first(), snapshots.last())

        job.cancel()
        drain()
        assertTrue(host.subscriptions.single().isClosed)

        val countAfterCancel = snapshots.size
        assertTrue(host.scrollByPixels(120) > 0)
        layoutHost()
        assertEquals(countAfterCancel, snapshots.size)
    }

    @Test
    fun workingRangeSnapshotsConflatesSlowCollectorToLatestSnapshot() {
        val gate = CompletableDeferred<Unit>()
        val seen = mutableListOf<WorkingRangeSnapshot>()
        val job =
            scope.launch {
                host.workingRangeSnapshots().collect { snapshot ->
                    seen += snapshot
                    gate.await()
                }
            }
        drain()
        assertEquals(1, seen.size)

        assertTrue(host.scrollByPixels(120) > 0)
        layoutHost()
        assertTrue(host.scrollByPixels(120) > 0)
        layoutHost()
        assertEquals(1, seen.size)

        assertTrue(gate.complete(Unit))
        drain()
        assertEquals(2, seen.size)
        job.cancel()
        drain()
        assertTrue(host.subscriptions.single().isClosed)
    }

    @Test
    fun workingRangeEventsPairsEntriesAndExitsAndClosesSubscriptionOnCancel() {
        val events = mutableListOf<WorkingRangeEvent>()
        val job = scope.launch { host.workingRangeEvents().collect(events::add) }
        drain()
        assertEquals(1, host.subscriptions.size)

        repeat(4) {
            assertTrue(host.scrollByPixels(120) > 0)
            layoutHost()
        }
        host.adapter = null
        layoutHost()

        assertBalancedTransitions(events)
        job.cancel()
        drain()
        assertTrue(host.subscriptions.single().isClosed)
    }

    @Test
    fun workingRangeEventsKeepsPendingExitsWhenAnEarlierObserverDisablesPreloadDuringExit() {
        val preloadOnly =
            host.workingRangeSpec
                .toBuilder()
                .displayLeadingScreens(0f)
                .build()
        val disabled =
            preloadOnly
                .toBuilder()
                .preloadLeadingScreens(0f)
                .trailingScreens(0f)
                .build()
        var disabledPreload = false
        val earlier =
            host.observeWorkingRange(
                object : OnWorkingRangeListener {
                    override fun onWorkingRangeChanged(
                        view: View,
                        snapshot: WorkingRangeSnapshot,
                    ) = Unit

                    override fun onItemExitedRange(
                        position: Int,
                        tier: WorkingRangeTier,
                    ) {
                        if (!disabledPreload && tier == WorkingRangeTier.DISPLAY) {
                            disabledPreload = true
                            host.workingRangeSpec = disabled
                        }
                    }
                },
            )
        val events = mutableListOf<WorkingRangeEvent>()
        val job = scope.launch { host.workingRangeEvents().collect(events::add) }
        drain()
        val initial = events.filterIsInstance<WorkingRangeEvent.ItemEntered>()
        assertTrue(initial.any { it.tier == WorkingRangeTier.DISPLAY })
        assertTrue(initial.any { it.tier == WorkingRangeTier.PRELOAD })

        // The nested update removes PRELOAD while DISPLAY exits are still in progress.
        host.workingRangeSpec = preloadOnly
        assertTrue(disabledPreload)
        drain()
        assertBalancedTransitions(events)

        job.cancel()
        drain()
        assertTrue(host.subscriptions.last().isClosed)
        assertFalse(earlier.isClosed)
        earlier.close()
    }

    @Test
    fun checkedExceptionDuringInitialSnapshotReleasesTheUnreturnedSubscription() {
        val failure = IOException("Initial snapshot failed")
        var callbacks = 0
        val thrown =
            assertThrows(IOException::class.java) {
                host.observeWorkingRange { _, _ ->
                    callbacks++
                    if (callbacks == 1) throw failure
                }
            }
        assertSame(failure, thrown)

        assertTrue(host.scrollByPixels(120) > 0)
        layoutHost()
        assertEquals(1, callbacks)
    }

    @Test
    fun checkedExceptionDuringExitLetsTheFlowRecoverOnAnIdenticalRetry() {
        val disabled =
            host.workingRangeSpec
                .toBuilder()
                .displayLeadingScreens(0f)
                .preloadLeadingScreens(0f)
                .trailingScreens(0f)
                .build()
        val failure = IOException("Exit failed")
        val earlier =
            host.observeWorkingRange(
                object : OnWorkingRangeListener {
                    override fun onWorkingRangeChanged(
                        view: View,
                        snapshot: WorkingRangeSnapshot,
                    ) = Unit

                    override fun onItemExitedRange(
                        position: Int,
                        tier: WorkingRangeTier,
                    ): Unit = throw failure
                },
            )
        val events = mutableListOf<WorkingRangeEvent>()
        val job = scope.launch { host.workingRangeEvents().collect(events::add) }
        drain()
        assertTrue(events.any { it is WorkingRangeEvent.ItemEntered })

        val thrown = assertThrows(IOException::class.java) { host.workingRangeSpec = disabled }
        assertSame(failure, thrown)
        earlier.close()
        host.workingRangeSpec = disabled
        drain()
        assertBalancedTransitions(events)
        job.cancel()
    }

    private fun assertBalancedTransitions(events: List<WorkingRangeEvent>) {
        val active = LinkedHashSet<Pair<Int, WorkingRangeTier>>()
        var snapshotCount = 0
        var enteredCount = 0
        var exitedCount = 0
        for (event in events) {
            when (event) {
                is WorkingRangeEvent.SnapshotChanged -> {
                    snapshotCount++
                }

                is WorkingRangeEvent.ItemEntered -> {
                    enteredCount++
                    assertTrue("Duplicate $event", active.add(event.position to event.tier))
                }

                is WorkingRangeEvent.ItemExited -> {
                    exitedCount++
                    assertTrue("Unmatched $event", active.remove(event.position to event.tier))
                }
            }
        }
        assertTrue(snapshotCount >= 2)
        assertTrue(enteredCount > 0)
        assertTrue("Missing exits for $active", active.isEmpty())
        assertEquals(enteredCount, exitedCount)
    }

    @Test
    fun workingRangeEventsBoundedDropOldestCapsQueuedEventsForSlowCollector() {
        val gate = CompletableDeferred<Unit>()
        val seen = mutableListOf<WorkingRangeEvent>()
        val job =
            scope.launch {
                host
                    .workingRangeEvents(capacity = 2, onBufferOverflow = BufferOverflow.DROP_OLDEST)
                    .collect { event ->
                        seen += event
                        gate.await()
                    }
            }
        drain()
        assertEquals(1, seen.size)

        // Generate many rapid working-range transitions while the collector is suspended.
        repeat(6) {
            assertTrue(host.scrollByPixels(120) > 0)
            layoutHost()
        }
        assertEquals(1, seen.size)

        assertTrue(gate.complete(Unit))
        drain()
        // 1 initial event + at most 2 buffered events retained after overflow.
        assertEquals(3, seen.size)

        job.cancel()
        drain()
        assertTrue(host.subscriptions.single().isClosed)
    }

    @Test
    fun workingRangeEventsBoundedDropLatestRetainsEarliestBufferedEvents() {
        val gate = CompletableDeferred<Unit>()
        val seen = mutableListOf<WorkingRangeEvent>()
        val job =
            scope.launch {
                host
                    .workingRangeEvents(capacity = 2, onBufferOverflow = BufferOverflow.DROP_LATEST)
                    .collect { event ->
                        seen += event
                        gate.await()
                    }
            }
        drain()
        assertEquals(1, seen.size)

        repeat(6) {
            assertTrue(host.scrollByPixels(120) > 0)
            layoutHost()
        }

        assertTrue(gate.complete(Unit))
        drain()
        assertEquals(3, seen.size)

        job.cancel()
        drain()
        assertTrue(host.subscriptions.single().isClosed)
    }

    @Test
    fun workingRangeEventsBoundedRejectsInvalidCapacityAndSuspendOverflowFailFast() {
        assertThrows(IllegalArgumentException::class.java) {
            host.workingRangeEvents(capacity = 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            host.workingRangeEvents(capacity = -4)
        }
        assertThrows(IllegalArgumentException::class.java) {
            host.workingRangeEvents(capacity = Channel.UNLIMITED)
        }
        assertThrows(IllegalArgumentException::class.java) {
            host.workingRangeEvents(capacity = Channel.CONFLATED)
        }
        assertThrows(IllegalArgumentException::class.java) {
            host.workingRangeEvents(capacity = 4, onBufferOverflow = BufferOverflow.SUSPEND)
        }

        // Default overflow policy for bounded workingRangeEvents(capacity) is DROP_OLDEST.
        val gate = CompletableDeferred<Unit>()
        val seen = mutableListOf<WorkingRangeEvent>()
        val job =
            scope.launch {
                host.workingRangeEvents(capacity = 2).collect { event ->
                    seen += event
                    gate.await()
                }
            }
        drain()
        assertEquals(1, seen.size)
        repeat(5) {
            assertTrue(host.scrollByPixels(120) > 0)
            layoutHost()
        }
        assertTrue(gate.complete(Unit))
        drain()
        assertEquals(3, seen.size)
        job.cancel()
        drain()
    }

    @Test
    fun workingRangeEventModelsProvideExplicitValueSemanticsWithoutDataClassCopy() {
        val snapshotA = WorkingRangeEvent.SnapshotChanged(WorkingRangeSnapshot.EMPTY)
        val snapshotB = WorkingRangeEvent.SnapshotChanged(WorkingRangeSnapshot.EMPTY)
        assertEquals(snapshotA, snapshotB)
        assertEquals(snapshotA.hashCode(), snapshotB.hashCode())
        assertTrue(snapshotA.toString().startsWith("SnapshotChanged("))

        val enteredA = WorkingRangeEvent.ItemEntered(3, WorkingRangeTier.PRELOAD)
        val enteredB = WorkingRangeEvent.ItemEntered(3, WorkingRangeTier.PRELOAD)
        val enteredOther = WorkingRangeEvent.ItemEntered(4, WorkingRangeTier.DISPLAY)
        assertEquals(enteredA, enteredB)
        assertEquals(enteredA.hashCode(), enteredB.hashCode())
        assertNotEquals(enteredA, enteredOther)
        assertEquals("ItemEntered(position=3, tier=PRELOAD)", enteredA.toString())

        val exitedA = WorkingRangeEvent.ItemExited(3, WorkingRangeTier.PRELOAD)
        val exitedB = WorkingRangeEvent.ItemExited(3, WorkingRangeTier.PRELOAD)
        assertEquals(exitedA, exitedB)
        assertEquals(exitedA.hashCode(), exitedB.hashCode())
        assertNotEquals(enteredA, exitedA)
        assertEquals("ItemExited(position=3, tier=PRELOAD)", exitedA.toString())

        val modelClasses =
            listOf(
                WorkingRangeEvent.SnapshotChanged::class.java,
                WorkingRangeEvent.ItemEntered::class.java,
                WorkingRangeEvent.ItemExited::class.java,
            )
        for (modelClass in modelClasses) {
            assertFalse(
                "${modelClass.simpleName} must not expose Kotlin data-class copy()",
                modelClass.declaredMethods.any { it.name == "copy" },
            )
        }
    }

    @Test
    fun offMainCancellationBeforeDispatchNeverSubscribes() {
        val job =
            runBlocking(worker) {
                val started =
                    scope.launch(worker, start = CoroutineStart.UNDISPATCHED) {
                        host.workingRangeEvents().collect {}
                    }
                started.cancel()
                started
            }
        drain()
        runBlocking(worker) { withTimeout(5_000L) { job.join() } }
        assertTrue(host.subscriptions.isEmpty())
    }

    private fun layoutHost() {
        val exact = View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.EXACTLY)
        host.measure(exact, exact)
        host.layout(0, 0, 240, 240)
        drain()
    }

    private fun drain() {
        shadowOf(Looper.getMainLooper()).idle()
    }
}

private class TrackedWorkingRangeList(
    context: Context,
) : ListView<Adapter>(context) {
    val subscriptions = mutableListOf<WorkingRangeSubscription>()

    override fun observeWorkingRange(listener: OnWorkingRangeListener): WorkingRangeSubscription {
        val subscription = super.observeWorkingRange(listener)
        subscriptions += subscription
        return subscription
    }
}

private class WorkingRangeRows(
    private val count: Int,
) : IncrementalAdapter() {
    override fun getCount(): Int = count

    override fun hasStableIds(): Boolean = true

    override fun getItem(position: Int): Long = position.toLong()

    override fun getItemId(position: Int): Long = position.toLong()

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View = convertView ?: View(parent.context).apply { layoutParams = ViewGroup.LayoutParams(60, 240) }
}
