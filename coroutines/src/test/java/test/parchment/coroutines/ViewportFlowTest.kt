// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.coroutines

import android.app.Activity
import android.content.Context
import android.os.Looper
import android.view.View
import android.widget.Adapter
import android.widget.ArrayAdapter
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mobi.parchment.coroutines.viewportStates
import mobi.parchment.widget.adapterview.OnViewportChangedListener
import mobi.parchment.widget.adapterview.ViewportState
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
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
import java.util.concurrent.Executors

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
internal class ViewportFlowTest {
    private lateinit var controller: ActivityController<Activity>
    private lateinit var host: ObservedList
    private val worker = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val scope = CoroutineScope(Dispatchers.Main.immediate)

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        host = ObservedList(activity)
        host.adapter = ArrayAdapter(activity, android.R.layout.simple_list_item_1, List(80) { it.toString() })
        activity.setContentView(host)
        drain()
        assertEquals(80, host.viewportState.itemCount)
    }

    @After
    fun tearDown() {
        scope.cancel()
        drain()
        worker.close()
        controller.close()
    }

    private fun drain() {
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun move(distance: Int) {
        assertEquals(distance, host.scrollByPixels(distance))
    }

    @Test
    fun coldIndependentRegistrationsLeaveOtherListenersAlone() {
        val stream = host.viewportStates()
        assertEquals(0, host.added.size)
        val ordinary = OrdinaryReader()
        host.addOnViewportChangedListener(ordinary)
        val first = mutableListOf<ViewportState>()
        val second = mutableListOf<ViewportState>()
        val one = scope.launch { stream.collect { first.add(it) } }
        val two = scope.launch { stream.collect { second.add(it) } }
        drain()
        assertEquals(3, host.added.size)
        assertNotSame(host.added[1], host.added[2])
        val initial = host.viewportState
        assertEquals(listOf(initial), first)
        assertEquals(first, second)
        assertEquals(first, ordinary.states)

        one.cancel()
        drain()
        assertSame(host.added[1], host.removed.single())
        move(12)
        move(13)
        drain()
        val latest = host.viewportState
        assertNotEquals(initial, latest)
        assertEquals(listOf(initial), first)
        assertEquals(listOf(initial, latest), second)
        assertEquals(second, ordinary.states)

        two.cancel()
        drain()
        assertEquals(2, host.removed.size)
        assertSame(host.added[2], host.removed.last())
        move(12)
        drain()
        assertEquals(2, second.size)
        assertEquals(3, ordinary.states.size)
        host.removeOnViewportChangedListener(ordinary)
    }

    @Test
    fun firstDisposesAndFreshCollectionStartsAtCurrentPosition() {
        val stream = host.viewportStates()
        val received = mutableListOf<ViewportState>()
        repeat(2) {
            val job = scope.launch { received.add(stream.first()) }
            drain()
            assertTrue(job.isCompleted)
            assertEquals(host.viewportState, received.last())
            assertSame(host.added.last(), host.removed.last())
            move(30)
            drain()
        }
        assertEquals(2, host.added.size)
        assertEquals(2, host.removed.size)
        assertNotEquals(received.first(), received.last())
    }

    @Test
    fun cancellationBeforeQueuedInitialDeliveryRemovesTheListener() {
        val states = mutableListOf<ViewportState>()
        val job = scope.launch { host.viewportStates().collect { states.add(it) } }
        assertEquals(1, host.added.size)
        job.cancel()
        drain()
        assertTrue(states.isEmpty())
        assertSame(host.added.single(), host.removed.single())
        assertTrue(job.isCompleted)
    }

    private fun subscribeOnWorker(
        seen: MutableList<ViewportState>,
        cancelBeforeDispatch: Boolean,
    ): Job =
        runBlocking(worker) {
            assertNotSame(Looper.getMainLooper(), Looper.myLooper())
            val stream = host.viewportStates()
            val job =
                scope.launch(worker, start = CoroutineStart.UNDISPATCHED) {
                    stream.collect {
                        assertNotSame(Looper.getMainLooper(), Looper.myLooper())
                        seen.add(it)
                    }
                }
            if (cancelBeforeDispatch) job.cancel()
            job
        }

    @Test
    fun offMainCancellationBeforeMainDispatchDoesNotRegister() {
        val states = mutableListOf<ViewportState>()
        val job = subscribeOnWorker(states, cancelBeforeDispatch = true)
        assertTrue(host.added.isEmpty())
        drain()
        runBlocking(worker) { withTimeout(5_000L) { job.join() } }
        assertTrue(host.added.isEmpty())
        assertTrue(host.removed.isEmpty())
        assertTrue(states.isEmpty())
    }

    @Test
    fun offMainCollectorCannotCompleteBeforeMainThreadRemoval() {
        val states = mutableListOf<ViewportState>()
        val job = subscribeOnWorker(states, cancelBeforeDispatch = false)
        assertTrue(host.added.isEmpty())
        drain()
        runBlocking(worker) {
            assertEquals(1, states.size)
            job.cancel()
        }
        assertTrue(host.removed.isEmpty())
        assertFalse(job.isCompleted)
        drain()
        runBlocking(worker) { withTimeout(5_000L) { job.join() } }
        assertSame(host.added.single(), host.removed.single())
        assertTrue(job.isCompleted)
        move(20)
        drain()
        assertEquals(1, states.size)
    }

    @Test
    fun slowCollectorReceivesLatestSnapshotOnly() {
        val first = host.viewportState
        val observations = pauseAcrossMoves(10, 15)
        assertNotEquals(first, host.viewportState)
        assertEquals(listOf(first, host.viewportState), observations)
    }

    @Test
    fun returningToTheLastConsumedStateDoesNotEmitItTwice() {
        val first = host.viewportState
        val observations = pauseAcrossMoves(10, -10)
        assertEquals(first, host.viewportState)
        assertEquals(listOf(first), observations)
    }

    private fun pauseAcrossMoves(
        a: Int,
        b: Int,
    ): List<ViewportState> {
        val resume = CompletableDeferred<Unit>()
        val states = mutableListOf<ViewportState>()
        val job =
            scope.launch {
                host.viewportStates().collect {
                    states.add(it)
                    resume.await()
                }
            }
        drain()
        move(a)
        drain()
        assertNotEquals(states.single(), host.viewportState)
        move(b)
        drain()
        assertEquals(1, states.size)
        resume.complete(Unit)
        drain()
        job.cancel()
        drain()
        assertSame(host.added.single(), host.removed.single())
        return states
    }
}

private class ObservedList(
    context: Context,
) : ListView<Adapter>(context) {
    val added = mutableListOf<OnViewportChangedListener>()
    val removed = mutableListOf<OnViewportChangedListener>()

    override fun addOnViewportChangedListener(listener: OnViewportChangedListener) {
        assertSame(Looper.getMainLooper(), Looper.myLooper())
        added.add(listener)
        super.addOnViewportChangedListener(listener)
    }

    override fun removeOnViewportChangedListener(listener: OnViewportChangedListener) {
        assertSame(Looper.getMainLooper(), Looper.myLooper())
        removed.add(listener)
        super.removeOnViewportChangedListener(listener)
    }
}

private class OrdinaryReader : OnViewportChangedListener {
    val states = mutableListOf<ViewportState>()

    override fun onViewportChanged(
        host: View,
        state: ViewportState,
    ) {
        states.add(state)
    }
}
