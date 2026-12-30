// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.paging

import android.app.Activity
import android.content.Context
import android.os.Looper
import android.view.View
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.paging.PagingData
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import mobi.parchment.coroutines.awaitSmoothScrollToPosition
import mobi.parchment.coroutines.viewportStates
import mobi.parchment.widget.adapterview.OnViewportChangedListener
import mobi.parchment.widget.adapterview.ScrollCompletion
import mobi.parchment.widget.adapterview.ScrollCompletion.Outcome
import mobi.parchment.widget.adapterview.ScrollState
import mobi.parchment.widget.adapterview.ViewportState
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35, 36], qualifiers = "w360dp-h800dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
internal class OwnerScrollTest {
    private val main = shadowOf(Looper.getMainLooper())
    private val controller = Robolectric.buildActivity(Activity::class.java).setup()
    private val list = TrackedList(controller.get())
    private val owner = ScreenOwner()
    private val commands = Channel<Int>()
    private val waits = mutableListOf<Job>()
    private val rendered = mutableListOf<Pair<Int, Outcome?>>()
    private val states = mutableListOf<ViewportState>()

    @Before
    fun setUp() {
        owner.lifecycle.currentState = Lifecycle.State.CREATED
        val rows = PagedItemAdapter()
        list.adapter = rows
        controller.get().setContentView(list)
        owner.lifecycleScope.launch { rows.presenter.collectFrom(PagingData.from(List(100) { it.toLong() })) }
        main.idle()
        assertTrue(list.isAttachedToWindow)
        assertEquals(100, rows.count)
    }

    @After
    fun tearDown() {
        owner.lifecycle.currentState = Lifecycle.State.DESTROYED
        main.idle()
        controller.close()
    }

    private fun observe(): Job =
        owner.lifecycleScope.launch {
            owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { list.viewportStates().collect(states::add) }
                for (target in commands) {
                    waits += launch { rendered += target to list.awaitSmoothScrollToPosition(target) }
                }
            }
        }

    @Test
    fun destructionBeforeFirstStartInstallsNothing() {
        val watching = observe()
        main.idle()
        owner.lifecycle.currentState = Lifecycle.State.DESTROYED
        main.idle()
        assertTrue(watching.isCompleted)
        assertTrue(states.isEmpty())
        assertEquals(0, list.registrations)
        assertEquals(0, owner.lifecycle.observerCount)
    }

    @Test
    fun stopCancelsTheWaitAndRestartReadsWhereNativeMotionFinishedWithoutReplayingTheCommand() {
        val watching = observe()
        owner.lifecycle.currentState = Lifecycle.State.STARTED
        main.idle()
        val initial = list.viewportState
        assertEquals(listOf(initial), states)
        val first = requireNotNull(list.active)
        assertTrue(commands.trySend(70).isSuccess)
        assertEquals(listOf(70), list.accepted)
        val waiting = waits.single()
        assertTrue(waiting.isActive)
        assertEquals(ScrollState.settling, list.viewportState.scrollState)

        owner.lifecycle.currentState = Lifecycle.State.CREATED
        assertTrue(waiting.isCancelled && waiting.isCompleted)
        assertNull(list.active)
        assertTrue(list.outcomes.isEmpty())
        main.idleFor(4L, TimeUnit.SECONDS)
        assertEquals(listOf(Outcome.COMPLETED), list.outcomes)
        assertTrue(rendered.isEmpty())
        assertEquals(1, first.deliveries)
        assertEquals(listOf(initial), states)
        val latest = list.viewportState
        assertNotEquals(initial, latest)
        assertTrue(70 in latest.firstVisiblePosition..latest.lastVisiblePosition)

        owner.lifecycle.currentState = Lifecycle.State.STARTED
        main.idle()
        val second = requireNotNull(list.active)
        assertNotSame(first.listener, second.listener)
        assertEquals(2, list.registrations)
        assertEquals(1, second.deliveries)
        assertEquals(listOf(initial, latest), states)
        assertEquals(listOf(70), list.accepted)
        assertTrue(commands.trySend(40).isSuccess)
        main.idleFor(4L, TimeUnit.SECONDS)
        assertEquals(listOf(70, 40), list.accepted)
        assertEquals(listOf(Outcome.COMPLETED, Outcome.COMPLETED), list.outcomes)
        assertEquals(listOf(40 to Outcome.COMPLETED), rendered)
        assertEquals(list.viewportState, states.last())
        assertTrue(40 in states.last().firstVisiblePosition..states.last().lastVisiblePosition)
        assertEquals(1, first.deliveries)

        owner.lifecycle.currentState = Lifecycle.State.DESTROYED
        main.idle()
        assertTrue(watching.isCompleted)
        assertNull(list.active)
        assertEquals(0, owner.lifecycle.observerCount)
        val deliveries = second.deliveries
        assertEquals(120, list.scrollByPixels(120))
        main.idle()
        assertEquals(deliveries, second.deliveries)
    }
}

private class ScreenOwner : LifecycleOwner {
    override val lifecycle = LifecycleRegistry(this)
}

private class TrackedList(
    context: Context,
) : ListView<PagedItemAdapter>(context) {
    var active: TrackedReader? = null
        private set
    var registrations = 0
        private set
    val accepted = mutableListOf<Int>()
    val outcomes = mutableListOf<Outcome>()

    override fun addOnViewportChangedListener(listener: OnViewportChangedListener) {
        assertSame(Looper.getMainLooper(), Looper.myLooper())
        assertNull(active)
        registrations++
        val reader = TrackedReader(listener)
        active = reader
        super.addOnViewportChangedListener(reader)
    }

    override fun removeOnViewportChangedListener(listener: OnViewportChangedListener) {
        assertSame(Looper.getMainLooper(), Looper.myLooper())
        val reader = requireNotNull(active)
        assertSame(listener, reader.listener)
        super.removeOnViewportChangedListener(reader)
        active = null
    }

    override fun smoothScrollToPosition(
        position: Int,
        completion: ScrollCompletion?,
    ): Boolean {
        assertSame(Looper.getMainLooper(), Looper.myLooper())
        if (!super.smoothScrollToPosition(position, RecordedCompletion(outcomes, completion))) return false
        accepted += position
        return true
    }
}

private class TrackedReader(
    val listener: OnViewportChangedListener,
) : OnViewportChangedListener {
    var deliveries = 0
        private set

    override fun onViewportChanged(
        host: View,
        state: ViewportState,
    ) {
        deliveries++
        listener.onViewportChanged(host, state)
    }
}

private class RecordedCompletion(
    private val outcomes: MutableList<Outcome>,
    private val completion: ScrollCompletion?,
) : ScrollCompletion {
    override fun onFinished(outcome: Outcome) {
        outcomes += outcome
        completion?.onFinished(outcome)
    }
}
