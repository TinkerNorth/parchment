// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.coroutines

import android.app.Activity
import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Adapter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mobi.parchment.coroutines.awaitSmoothScrollToPosition
import mobi.parchment.widget.adapterview.IncrementalAdapter
import mobi.parchment.widget.adapterview.ScrollCompletion
import mobi.parchment.widget.adapterview.ScrollCompletion.Outcome
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
internal class ScrollAwaitTest {
    private lateinit var controller: ActivityController<Activity>
    private lateinit var host: SeekList
    private val rows = SeekRows(100)
    private val scope = CoroutineScope(Dispatchers.Main.immediate)
    private val worker = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        host = SeekList(activity)
        host.adapter = rows
        activity.setContentView(host)
        shadowOf(Looper.getMainLooper()).idle()
    }

    @After
    fun tearDown() {
        scope.cancel()
        worker.close()
        controller.close()
    }

    private fun finish() {
        shadowOf(Looper.getMainLooper()).idleFor(4L, TimeUnit.SECONDS)
    }

    private fun seek() = scope.async { host.awaitSmoothScrollToPosition(70) }

    private fun Deferred<Outcome?>.result(): Outcome? = runBlocking(worker) { withTimeout(5_000L) { await() } }

    @Test
    fun emptyAdapterRejectsImmediatelyWithoutWaitingForACallback() {
        host.adapter = SeekRows(0)
        finish()
        val request = seek()
        assertTrue(request.isCompleted)
        assertNull(request.result())
        finish()
        assertTrue(host.outcomes.isEmpty())
    }

    @Test
    fun acceptedRequestReportsInterruption() {
        val request = seek()
        host.stopScroll()
        finish()
        assertEquals(Outcome.INTERRUPTED, request.result())
    }

    @Test
    fun acceptedRequestReportsTargetRemoval() {
        val request = seek()
        rows.remove(70)
        finish()
        assertEquals(Outcome.TARGET_REMOVED, request.result())
    }

    @Test
    fun nativeReplacementDeliversOneOutcomeForEachRequest() {
        val request = seek()
        assertTrue(host.smoothScrollToPosition(40, null))
        finish()
        assertEquals(Outcome.REPLACED, request.result())
        assertEquals(listOf(Outcome.REPLACED, Outcome.COMPLETED), host.outcomes)
    }

    @Test
    fun cancellingTheWaitBeforeQueuedReplacementDeliveryLeavesTheSuccessorRunning() {
        val request = seek()
        assertTrue(host.smoothScrollToPosition(40, null))
        assertTrue(host.outcomes.isEmpty())
        runBlocking(worker) { request.cancel() }
        finish()
        assertTrue(request.isCancelled)
        assertEquals(listOf(Outcome.REPLACED, Outcome.COMPLETED), host.outcomes)
    }

    @Test
    fun cancellationEndsTheWaitBeforeNativeMotionCompletes() {
        val request = seek()
        assertFalse(request.isCompleted)
        request.cancel()
        assertTrue(request.isCompleted)
        assertTrue(host.outcomes.isEmpty())
        finish()
        assertTrue(request.isCancelled)
        assertEquals(listOf(Outcome.COMPLETED), host.outcomes)
    }

    private fun seekFromWorker(cancelBeforeDispatch: Boolean): Deferred<Outcome?> =
        runBlocking(worker) {
            val request =
                scope.async(worker, start = CoroutineStart.UNDISPATCHED) {
                    host.awaitSmoothScrollToPosition(70)
                }
            if (cancelBeforeDispatch) request.cancel()
            request
        }

    @Test
    fun workerRequestIsSubmittedOnMainAndReceivesCompletion() {
        val request = seekFromWorker(cancelBeforeDispatch = false)
        assertEquals(0, host.requests)
        finish()
        assertEquals(Outcome.COMPLETED, request.result())
        assertEquals(1, host.requests)
    }

    @Test
    fun workerCancellationBeforeMainDispatchSubmitsNothing() {
        val request = seekFromWorker(cancelBeforeDispatch = true)
        finish()
        runBlocking(worker) { withTimeout(5_000L) { request.join() } }
        assertTrue(request.isCancelled)
        assertEquals(0, host.requests)
    }
}

private class SeekList(
    context: Context,
) : ListView<Adapter>(context) {
    val outcomes = mutableListOf<Outcome>()
    var requests = 0
        private set

    override fun smoothScrollToPosition(
        position: Int,
        completion: ScrollCompletion?,
    ): Boolean {
        assertSame(Looper.getMainLooper(), Looper.myLooper())
        requests++
        return super.smoothScrollToPosition(position, Receipt(outcomes, completion))
    }
}

private class Receipt(
    private val outcomes: MutableList<Outcome>,
    private val completion: ScrollCompletion?,
) : ScrollCompletion {
    override fun onFinished(outcome: Outcome) {
        outcomes.add(outcome)
        completion?.onFinished(outcome)
    }
}

private class SeekRows(
    size: Int,
) : IncrementalAdapter() {
    private val ids = MutableList(size) { it.toLong() }

    fun remove(position: Int) {
        ids.removeAt(position)
        notifyItemRangeRemoved(position, 1)
    }

    override fun getCount(): Int = ids.size

    override fun getItem(position: Int): Long = ids[position]

    override fun getItemId(position: Int): Long = ids[position]

    override fun getView(
        position: Int,
        convert: View?,
        parent: ViewGroup,
    ): View = convert ?: View(parent.context).apply { layoutParams = ViewGroup.LayoutParams(100, 100) }
}
