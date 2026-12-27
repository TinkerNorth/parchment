// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.coroutines

import android.database.DataSetObserver
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mobi.parchment.widget.adapterview.AsyncListAdapter
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import kotlin.coroutines.CoroutineContext

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@LooperMode(LooperMode.Mode.PAUSED)
internal class AsyncListAdapterAwaitTest {
    private val scope = CoroutineScope(Dispatchers.Main.immediate)
    private val worker = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

    @After
    fun tearDown() {
        scope.cancel()
        worker.close()
    }

    @Test
    fun submitListAndAwaitCommitsNormallyAndHandlesNoOpSnapshotsWithoutHanging() {
        val executor = QueuedDiffExecutor()
        val adapter = DiffTestAdapter(executor)

        val emptyNoOp = scope.async { adapter.submitListAndAwait(emptyList()) }
        assertTrue(emptyNoOp.isCompleted)
        assertTrue(runBlocking(worker) { withTimeout(5_000L) { emptyNoOp.await() } })
        assertEquals(0, adapter.observerCount)

        val firstItems = listOf(DiffRow(1L, "A"), DiffRow(2L, "B"))
        val first = scope.async { adapter.submitListAndAwait(firstItems) }
        assertFalse(first.isCompleted)
        executor.drain()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(runBlocking(worker) { withTimeout(5_000L) { first.await() } })
        assertEquals(2, adapter.count)
        assertEquals(DiffRow(2L, "B"), adapter.getItem(1))
        assertEquals(0, adapter.observerCount)

        val identicalNoOp = scope.async { adapter.submitListAndAwait(listOf(DiffRow(1L, "A"), DiffRow(2L, "B"))) }
        assertTrue(identicalNoOp.isCompleted)
        assertTrue(runBlocking(worker) { withTimeout(5_000L) { identicalNoOp.await() } })
        assertEquals(0, adapter.observerCount)
    }

    @Test
    fun supersedingSubmitListAndAwaitResolvesEarlierCallerWithFalseImmediately() {
        val executor = QueuedDiffExecutor()
        val adapter = DiffTestAdapter(executor)

        val first = scope.async { adapter.submitListAndAwait(listOf(DiffRow(1L, "v1"))) }
        assertFalse(first.isCompleted)
        assertEquals(1, adapter.observerCount)

        val second = scope.async { adapter.submitListAndAwait(listOf(DiffRow(1L, "v2"), DiffRow(2L, "new"))) }
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(runBlocking(worker) { withTimeout(5_000L) { first.await() } })
        assertFalse(second.isCompleted)
        assertEquals(1, adapter.observerCount)

        executor.drain()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(runBlocking(worker) { withTimeout(5_000L) { second.await() } })
        assertEquals(2, adapter.count)
        assertEquals("v2", adapter.getItem(0).label)
        assertEquals(0, adapter.observerCount)
    }

    @Test
    fun rawSubmitListSupersedingAwaiterResolvesWaiterWithFalse() {
        val executor = QueuedDiffExecutor()
        val adapter = DiffTestAdapter(executor)

        val awaited = scope.async { adapter.submitListAndAwait(listOf(DiffRow(1L, "first"))) }
        adapter.submitList(listOf(DiffRow(2L, "raw-winner")))
        executor.drain()
        shadowOf(Looper.getMainLooper()).idle()

        assertFalse(runBlocking(worker) { withTimeout(5_000L) { awaited.await() } })
        assertEquals(1, adapter.count)
        assertEquals(2L, adapter.getItem(0).id)
        assertEquals(0, adapter.observerCount)
    }

    @Test
    fun cancellingWaiterCleansUpObserverAndOffMainCancellationSkipsSubmit() {
        val executor = QueuedDiffExecutor()
        val adapter = DiffTestAdapter(executor)

        val inFlight = scope.async { adapter.submitListAndAwait(listOf(DiffRow(1L, "pending"))) }
        assertEquals(1, adapter.observerCount)
        inFlight.cancel()
        assertEquals(0, adapter.observerCount)

        val cancelledBeforeMain =
            runBlocking(worker) {
                val job =
                    scope.async(worker, start = CoroutineStart.UNDISPATCHED) {
                        adapter.submitListAndAwait(listOf(DiffRow(2L, "never")))
                    }
                job.cancel()
                job
            }
        shadowOf(Looper.getMainLooper()).idle()
        runBlocking(worker) { withTimeout(5_000L) { cancelledBeforeMain.join() } }
        assertTrue(cancelledBeforeMain.isCancelled)
        assertEquals(0, adapter.observerCount)
    }

    @Test
    fun asDiffExecutorDispatchesAsyncListAdapterDiffOntoCoroutineDispatcher() {
        val dispatcher = RecordingQueueDispatcher()
        val adapter = DiffTestAdapter(dispatcher.asDiffExecutor())

        val commit = scope.async { adapter.submitListAndAwait(listOf(DiffRow(7L, "dispatched"))) }
        assertEquals(1, dispatcher.dispatchedCount)
        assertFalse(commit.isCompleted)

        dispatcher.drain()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(runBlocking(worker) { withTimeout(5_000L) { commit.await() } })
        assertEquals(listOf(DiffRow(7L, "dispatched")), listOf(adapter.getItem(0)))
    }
}

private data class DiffRow(
    val id: Long,
    val label: String,
)

private class QueuedDiffExecutor : Executor {
    private val tasks = ArrayDeque<Runnable>()

    override fun execute(command: Runnable) {
        tasks.addLast(command)
    }

    fun drain() {
        while (tasks.isNotEmpty()) {
            tasks.removeFirst().run()
        }
    }
}

private class RecordingQueueDispatcher : CoroutineDispatcher() {
    private val tasks = ArrayDeque<Runnable>()
    var dispatchedCount = 0
        private set

    override fun dispatch(
        context: CoroutineContext,
        block: Runnable,
    ) {
        dispatchedCount++
        tasks.addLast(block)
    }

    fun drain() {
        while (tasks.isNotEmpty()) {
            tasks.removeFirst().run()
        }
    }
}

private class DiffTestAdapter(
    worker: Executor,
) : AsyncListAdapter<DiffRow>(worker) {
    var observerCount = 0
        private set

    override fun registerDataSetObserver(observer: DataSetObserver) {
        super.registerDataSetObserver(observer)
        observerCount++
    }

    override fun unregisterDataSetObserver(observer: DataSetObserver) {
        super.unregisterDataSetObserver(observer)
        observerCount--
    }

    override fun getStableId(item: DiffRow): Long = item.id

    override fun areContentsTheSame(
        previous: DiffRow,
        next: DiffRow,
    ): Boolean = previous == next

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View = convertView ?: View(parent.context)
}
