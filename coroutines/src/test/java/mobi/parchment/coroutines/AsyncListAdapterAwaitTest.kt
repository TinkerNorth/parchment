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
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mobi.parchment.widget.adapterview.AsyncListAdapter
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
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
    fun submitListAndAwaitCommitsNormallyAndWaitsForBackgroundDiffOnIdenticalSnapshots() {
        val executor = QueuedDiffExecutor()
        val adapter = DiffTestAdapter(executor)

        val emptyNoOp = scope.async { adapter.submitListAndAwait(emptyList()) }
        assertTrue(emptyNoOp.isCompleted)
        assertTrue(runBlocking(worker) { withTimeout(5_000L) { emptyNoOp.await() } })
        assertEquals(0, executor.pendingCount)
        assertEquals(0, adapter.observerCount)

        val firstItems = listOf(DiffRow(1L, "A"), DiffRow(2L, "B"))
        val first = scope.async { adapter.submitListAndAwait(firstItems) }
        assertFalse(first.isCompleted)
        assertEquals(0, adapter.observerCount)
        executor.drain()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(runBlocking(worker) { withTimeout(5_000L) { first.await() } })
        assertEquals(2, adapter.count)
        assertEquals(DiffRow(2L, "B"), adapter.getItem(1))
        assertEquals(0, adapter.observerCount)

        // Identical non-empty snapshot must NOT return premature true before background diff finishes.
        val identicalNoOp = scope.async { adapter.submitListAndAwait(listOf(DiffRow(1L, "A"), DiffRow(2L, "B"))) }
        assertFalse(identicalNoOp.isCompleted)
        executor.drain()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(runBlocking(worker) { withTimeout(5_000L) { identicalNoOp.await() } })
        assertEquals(0, adapter.observerCount)
    }

    @Test
    fun identicalSnapshotSupersededBeforeBackgroundDiffFinishesResolvesFalse() {
        val executor = QueuedDiffExecutor()
        val adapter = DiffTestAdapter(executor)

        val initial = scope.async { adapter.submitListAndAwait(listOf(DiffRow(1L, "A"))) }
        executor.drain()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(runBlocking(worker) { withTimeout(5_000L) { initial.await() } })

        val identical = scope.async { adapter.submitListAndAwait(listOf(DiffRow(1L, "A"))) }
        assertFalse(identical.isCompleted)

        val replacement = scope.async { adapter.submitListAndAwait(listOf(DiffRow(1L, "B"))) }
        assertFalse(runBlocking(worker) { withTimeout(5_000L) { identical.await() } })
        assertFalse(replacement.isCompleted)

        executor.drain()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(runBlocking(worker) { withTimeout(5_000L) { replacement.await() } })
        assertEquals("B", adapter.getItem(0).label)
    }

    @Test
    fun equalsDisagreeingWithAreContentsTheSameNeverHangsOrReturnsPrematurely() {
        val executor = QueuedDiffExecutor()

        // Case A: equals() is false (different stamp) while areContentsTheSame() is true.
        val contentMatchesAdapter = StampIgnoringAdapter(executor)
        val firstA = scope.async { contentMatchesAdapter.submitListAndAwait(listOf(StampedRow(1L, "A", stamp = 1))) }
        executor.drain()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(runBlocking(worker) { withTimeout(5_000L) { firstA.await() } })

        val sameContentDiffStamp =
            scope.async {
                contentMatchesAdapter.submitListAndAwait(listOf(StampedRow(1L, "A", stamp = 2)))
            }
        assertFalse(sameContentDiffStamp.isCompleted)
        executor.drain()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(runBlocking(worker) { withTimeout(5_000L) { sameContentDiffStamp.await() } })
        assertEquals(2, contentMatchesAdapter.getItem(0).stamp)

        // Case B: equals() returns true (id-only equals), areContentsTheSame() returns false (label changed).
        val idOnlyEqualsAdapter = IdEqualsContentAdapter(executor)
        val firstB = scope.async { idOnlyEqualsAdapter.submitListAndAwait(listOf(IdEqualsRow(1L, "old"))) }
        executor.drain()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(runBlocking(worker) { withTimeout(5_000L) { firstB.await() } })

        val updatedLabel = scope.async { idOnlyEqualsAdapter.submitListAndAwait(listOf(IdEqualsRow(1L, "new"))) }
        assertFalse(updatedLabel.isCompleted)
        executor.drain()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(runBlocking(worker) { withTimeout(5_000L) { updatedLabel.await() } })
        assertEquals("new", idOnlyEqualsAdapter.getItem(0).label)
    }

    @Test
    fun supersedingSubmitListAndAwaitResolvesEarlierCallerWithFalseImmediately() {
        val executor = QueuedDiffExecutor()
        val adapter = DiffTestAdapter(executor)

        val first = scope.async { adapter.submitListAndAwait(listOf(DiffRow(1L, "v1"))) }
        assertFalse(first.isCompleted)
        assertEquals(0, adapter.observerCount)

        val second = scope.async { adapter.submitListAndAwait(listOf(DiffRow(1L, "v2"), DiffRow(2L, "new"))) }
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(runBlocking(worker) { withTimeout(5_000L) { first.await() } })
        assertFalse(second.isCompleted)
        assertEquals(0, adapter.observerCount)

        executor.drain()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(runBlocking(worker) { withTimeout(5_000L) { second.await() } })
        assertEquals(2, adapter.count)
        assertEquals("v2", adapter.getItem(0).label)
        assertEquals(0, adapter.observerCount)
    }

    @Test
    fun rawSubmitListSupersedingAwaiterIncludingRevertToPublishedListResolvesFalseWithoutHanging() {
        val executor = QueuedDiffExecutor()
        val adapter = DiffTestAdapter(executor)

        val initial = scope.async { adapter.submitListAndAwait(listOf(DiffRow(1L, "published"))) }
        executor.drain()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(runBlocking(worker) { withTimeout(5_000L) { initial.await() } })

        // Raw submitList reverting to the already-published snapshot must still supersede without hanging.
        val revertedAwaiter = scope.async { adapter.submitListAndAwait(listOf(DiffRow(2L, "discarded"))) }
        assertFalse(revertedAwaiter.isCompleted)
        adapter.submitList(listOf(DiffRow(1L, "published")))
        assertFalse(runBlocking(worker) { withTimeout(5_000L) { revertedAwaiter.await() } })
        executor.drain()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, adapter.count)
        assertEquals(1L, adapter.getItem(0).id)

        // Raw submitList replacing with a different snapshot also supersedes cleanly.
        val awaited = scope.async { adapter.submitListAndAwait(listOf(DiffRow(3L, "first"))) }
        adapter.submitList(listOf(DiffRow(4L, "raw-winner")))
        executor.drain()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(runBlocking(worker) { withTimeout(5_000L) { awaited.await() } })
        assertEquals(1, adapter.count)
        assertEquals(4L, adapter.getItem(0).id)
        assertEquals(0, adapter.observerCount)
    }

    @Test
    fun unrelatedNotifyDataSetChangedDoesNotCauseSpuriousFalse() {
        val executor = QueuedDiffExecutor()
        val adapter = DiffTestAdapter(executor)

        val initial = scope.async { adapter.submitListAndAwait(listOf(DiffRow(1L, "base"))) }
        executor.drain()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(runBlocking(worker) { withTimeout(5_000L) { initial.await() } })

        val pending = scope.async { adapter.submitListAndAwait(listOf(DiffRow(1L, "base"), DiffRow(2L, "next"))) }
        assertFalse(pending.isCompleted)

        adapter.notifyDataSetChanged()
        adapter.notifyDataSetInvalidated()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse("Unrelated DataSetObserver events must not resolve submitListAndAwait", pending.isCompleted)

        executor.drain()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(runBlocking(worker) { withTimeout(5_000L) { pending.await() } })
        assertEquals(2, adapter.count)
        assertEquals(2L, adapter.getItem(1).id)
    }

    @Test
    fun duplicateStableIdsAndWorkerRejectionFailCleanlyWithoutHanging() {
        val executor = QueuedDiffExecutor()
        val adapter = DiffTestAdapter(executor)
        val isolatedScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

        try {
            val duplicate =
                isolatedScope.async {
                    adapter.submitListAndAwait(listOf(DiffRow(5L, "first"), DiffRow(5L, "dup")))
                }
            executor.drain()
            var mainError: IllegalArgumentException? = null
            try {
                shadowOf(Looper.getMainLooper()).idle()
            } catch (error: IllegalArgumentException) {
                mainError = error
            }
            assertNotNull("Duplicate IDs should throw on main looper", mainError)
            assertTrue(duplicate.isCompleted)
            val duplicateFailure =
                runBlocking(worker) {
                    withTimeout(5_000L) { runCatching { duplicate.await() }.exceptionOrNull() }
                }
            assertTrue(duplicateFailure is IllegalArgumentException)

            executor.rejectNext = true
            val rejected = isolatedScope.async { adapter.submitListAndAwait(listOf(DiffRow(6L, "rejected"))) }
            assertTrue(rejected.isCompleted)
            val rejectedFailure =
                runBlocking(worker) {
                    withTimeout(5_000L) { runCatching { rejected.await() }.exceptionOrNull() }
                }
            assertTrue(rejectedFailure is RejectedExecutionException)

            // Adapter remains healthy after rejections.
            val recovered = isolatedScope.async { adapter.submitListAndAwait(listOf(DiffRow(7L, "ok"))) }
            executor.drain()
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(runBlocking(worker) { withTimeout(5_000L) { recovered.await() } })
            assertEquals(1, adapter.count)
            assertEquals(7L, adapter.getItem(0).id)
        } finally {
            isolatedScope.cancel()
        }
    }

    @Test
    fun cancellingWaiterLeavesNoStaticRetentionAndOffMainCancellationSkipsSubmit() {
        assertEquals(0, Class.forName("mobi.parchment.coroutines.AsyncListAdapterAwaitKt").declaredFields.size)

        val executor = QueuedDiffExecutor()
        val adapter = DiffTestAdapter(executor)

        val inFlight = scope.async { adapter.submitListAndAwait(listOf(DiffRow(1L, "pending"))) }
        assertEquals(0, adapter.observerCount)
        inFlight.cancel()
        executor.drain()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, adapter.count)
        assertEquals(0, adapter.observerCount)

        val pendingBefore = executor.pendingCount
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
        assertEquals(pendingBefore, executor.pendingCount)
        assertEquals(0, adapter.observerCount)
    }

    @Test
    fun submitListAndAwaitNullClearsAdapterIdenticallyToEmptyList() {
        val executor = QueuedDiffExecutor()
        val adapter = DiffTestAdapter(executor)

        val initial = scope.async { adapter.submitListAndAwait(listOf(DiffRow(1L, "A"), DiffRow(2L, "B"))) }
        executor.drain()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(runBlocking(worker) { withTimeout(5_000L) { initial.await() } })
        assertEquals(2, adapter.count)

        val cleared = scope.async { adapter.submitListAndAwait(null) }
        executor.drain()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(runBlocking(worker) { withTimeout(5_000L) { cleared.await() } })
        assertEquals(0, adapter.count)

        val emptyNullNoOp = scope.async { adapter.submitListAndAwait(null) }
        assertTrue(emptyNullNoOp.isCompleted)
        assertTrue(runBlocking(worker) { withTimeout(5_000L) { emptyNullNoOp.await() } })
        assertEquals(0, executor.pendingCount)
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

private data class StampedRow(
    val id: Long,
    val label: String,
    val stamp: Int,
)

private class IdEqualsRow(
    val id: Long,
    val label: String,
) {
    override fun equals(other: Any?): Boolean = other is IdEqualsRow && other.id == id

    override fun hashCode(): Int = id.hashCode()
}

private class QueuedDiffExecutor : Executor {
    private val tasks = ArrayDeque<Runnable>()
    var rejectNext = false

    val pendingCount: Int
        get() = tasks.size

    override fun execute(command: Runnable) {
        if (rejectNext) {
            rejectNext = false
            throw RejectedExecutionException("worker saturated")
        }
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

private class StampIgnoringAdapter(
    worker: Executor,
) : AsyncListAdapter<StampedRow>(worker) {
    override fun getStableId(item: StampedRow): Long = item.id

    override fun areContentsTheSame(
        previous: StampedRow,
        next: StampedRow,
    ): Boolean = previous.id == next.id && previous.label == next.label

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View = convertView ?: View(parent.context)
}

private class IdEqualsContentAdapter(
    worker: Executor,
) : AsyncListAdapter<IdEqualsRow>(worker) {
    override fun getStableId(item: IdEqualsRow): Long = item.id

    override fun areContentsTheSame(
        previous: IdEqualsRow,
        next: IdEqualsRow,
    ): Boolean = previous.label == next.label

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View = convertView ?: View(parent.context)
}
