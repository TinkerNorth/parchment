// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.coroutines

import android.app.Activity
import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Adapter
import android.widget.FrameLayout
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mobi.parchment.coroutines.awaitSmoothScrollToPosition
import mobi.parchment.coroutines.viewportStates
import mobi.parchment.widget.adapterview.IncrementalAdapter
import mobi.parchment.widget.adapterview.OnViewportChangedListener
import mobi.parchment.widget.adapterview.ScrollCompletion.Outcome
import mobi.parchment.widget.adapterview.ViewportState
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35, 36])
@LooperMode(LooperMode.Mode.PAUSED)
internal class CoroutineTerminalRacesTest {
    private lateinit var controller: ActivityController<Activity>
    private lateinit var root: FrameLayout
    private lateinit var host: RaceList
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        root = FrameLayout(activity)
        host = RaceList(activity)
        host.adapter = RaceRows(80)
        activity.setContentView(root)
        root.addView(host, 320, 320)
        measureAndLayout()
    }

    @After
    fun tearDown() {
        scope.cancel()
        controller.close()
    }

    private fun measureAndLayout() {
        val exact = View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY)
        host.measure(exact, exact)
        host.layout(0, 0, 320, 320)
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun throwingCollectorUnregistersListenerAndLeavesHostClean() {
        var caught: IllegalStateException? = null
        val job =
            scope.launch {
                try {
                    host.viewportStates().collect { error("collector failure") }
                } catch (error: IllegalStateException) {
                    caught = error
                }
            }
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(job.isCompleted)
        assertNotNull(caught)
        assertEquals(0, host.activeListeners)

        assertEquals(24, host.scrollByPixels(24))
        measureAndLayout()
        assertEquals(0, host.activeListeners)
    }

    @Test
    fun rapidDetachAndReattachMaintainsExactListenerCountAndResumesEmissions() {
        val states = mutableListOf<ViewportState>()
        val job = scope.launch { host.viewportStates().collect(states::add) }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, host.activeListeners)

        repeat(4) {
            root.removeView(host)
            shadowOf(Looper.getMainLooper()).idle()
            root.addView(host, 320, 320)
            measureAndLayout()
        }
        assertEquals(1, host.activeListeners)
        val beforeScroll = states.size
        assertEquals(40, host.scrollByPixels(40))
        measureAndLayout()
        assertTrue(states.size > beforeScroll)

        job.cancel()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0, host.activeListeners)
    }

    @Test
    fun pendingScrollCallbackResolvesCleanlyAfterAdapterAndViewReplacement() {
        val replaced = scope.async { host.awaitSmoothScrollToPosition(60) }
        host.adapter = RaceRows(10)
        measureAndLayout()
        shadowOf(Looper.getMainLooper()).idleFor(4L, TimeUnit.SECONDS)
        assertTrue(replaced.isCompleted)
        val outcome = runBlocking { replaced.await() }
        assertTrue(outcome == Outcome.TARGET_REMOVED || outcome == Outcome.INTERRUPTED)

        host.adapter = RaceRows(80)
        measureAndLayout()
        val detached = scope.async { host.awaitSmoothScrollToPosition(50) }
        root.removeView(host)
        shadowOf(Looper.getMainLooper()).idleFor(4L, TimeUnit.SECONDS)
        assertTrue(detached.isCompleted)
        assertEquals(Outcome.INTERRUPTED, runBlocking { detached.await() })
    }

    @Test
    fun cancellationRacingNativeCompletionLeavesNoLeakOrCrash() {
        val request = scope.async { host.awaitSmoothScrollToPosition(65) }
        assertTrue(!request.isCompleted)
        request.cancel(CancellationException("race cancel"))
        shadowOf(Looper.getMainLooper()).idleFor(4L, TimeUnit.SECONDS)
        assertTrue(request.isCancelled)
        assertEquals(0, host.activeListeners)
    }

    @Test
    fun selfCancelInsideCollectorCallbackUnregistersImmediately() {
        val states = mutableListOf<ViewportState>()
        var job: Job? = null
        job =
            scope.launch {
                host.viewportStates().collect { state ->
                    states += state
                    if (states.size == 2) job?.cancel()
                }
            }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, states.size)

        assertEquals(30, host.scrollByPixels(30))
        measureAndLayout()
        assertEquals(2, states.size)
        assertEquals(0, host.activeListeners)

        assertEquals(30, host.scrollByPixels(30))
        measureAndLayout()
        assertEquals(2, states.size)
    }

    @Test
    fun twoIndependentReadersOnSameHostIsolateCancellationAndErrors() {
        val firstStates = mutableListOf<ViewportState>()
        val secondStates = mutableListOf<ViewportState>()
        var firstError: IllegalStateException? = null
        val firstJob =
            scope.launch {
                try {
                    host.viewportStates().collect { state ->
                        firstStates += state
                        if (firstStates.size == 2) error("first failed")
                    }
                } catch (error: IllegalStateException) {
                    firstError = error
                }
            }
        val secondJob = scope.launch { host.viewportStates().collect(secondStates::add) }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(2, host.activeListeners)

        assertEquals(25, host.scrollByPixels(25))
        measureAndLayout()
        assertTrue(firstJob.isCompleted)
        assertNotNull(firstError)
        assertEquals(1, host.activeListeners)

        val beforeSecond = secondStates.size
        assertEquals(25, host.scrollByPixels(25))
        measureAndLayout()
        assertTrue(secondStates.size > beforeSecond)
        assertEquals(2, firstStates.size)

        secondJob.cancel()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0, host.activeListeners)
    }
}

private class RaceList(
    context: Context,
) : ListView<Adapter>(context) {
    var activeListeners = 0
        private set

    override fun addOnViewportChangedListener(listener: OnViewportChangedListener?) {
        if (listener != null) activeListeners++
        super.addOnViewportChangedListener(listener)
    }

    override fun removeOnViewportChangedListener(listener: OnViewportChangedListener?) {
        if (listener != null && activeListeners > 0) activeListeners--
        super.removeOnViewportChangedListener(listener)
    }
}

private class RaceRows(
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
    ): View = convertView ?: View(parent.context).apply { layoutParams = ViewGroup.LayoutParams(80, 320) }
}
