// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.coroutines

import android.app.Activity
import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Adapter
import android.widget.AdapterView
import android.widget.FrameLayout
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mobi.parchment.widget.adapterview.ActivePlaybackFocusController
import mobi.parchment.widget.adapterview.IncrementalAdapter
import mobi.parchment.widget.adapterview.OnActivePlaybackItemListener
import mobi.parchment.widget.adapterview.PlaybackEligibilityPredicate
import mobi.parchment.widget.adapterview.PlaybackFocusConfig
import mobi.parchment.widget.adapterview.SnapAlignment
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
import org.robolectric.util.ReflectionHelpers
import java.util.concurrent.Executors

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
internal class PlaybackFocusFlowTest {
    private lateinit var controller: ActivityController<Activity>
    private lateinit var host: TrackedPlaybackList
    private val scope = CoroutineScope(Dispatchers.Main.immediate)
    private val worker = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(Activity::class.java).setup().visible()
        val activity = controller.get()
        host = TrackedPlaybackList(activity)
        host.setSnapAlignment(SnapAlignment.START)
        host.adapter = PlaybackRows(20)
        val root = FrameLayout(activity)
        activity.setContentView(root)
        root.addView(host, 240, 240)
        layoutHost()
        val attachInfo = ReflectionHelpers.getField<Any?>(host, "mAttachInfo")
        if (attachInfo != null) {
            ReflectionHelpers.setField(attachInfo, "mWindowVisibility", View.VISIBLE)
        }
    }

    @After
    fun tearDown() {
        scope.cancel()
        drain()
        worker.close()
        controller.close()
    }

    @Test
    fun activePlaybackFocusEmitsUpdatesRespectsEligibilityAndClosesOnCancel() {
        val config =
            PlaybackFocusConfig
                .Builder()
                .dwellMillis(0L)
                .minVisibleFraction(0.5f)
                .maxScrollVelocityPxPerSec(1_000_000f)
                .build()
        val oddOnly = PlaybackEligibilityPredicate { position, _ -> position % 2 == 1 }
        val states = mutableListOf<PlaybackFocusState>()
        val job =
            scope.launch {
                host.activePlaybackFocus(config = config, eligibility = oddOnly).collect(states::add)
            }
        drain()
        assertEquals(1, host.controllers.size)
        host.controllers.single().evaluateNow()
        drain()
        assertTrue(states.isNotEmpty())
        val initial = states.last()
        assertTrue(initial.hasActiveItem)
        assertEquals(1, initial.activePosition)
        assertEquals(101L, initial.activeStableId)
        assertEquals(3, initial.nextCandidatePosition)
        assertEquals(103L, initial.nextCandidateStableId)
        assertFalse(initial.isScrollingTooFast)

        assertTrue(host.scrollByPixels(240) > 0)
        layoutHost()
        host.controllers.single().evaluateNow()
        drain()
        assertTrue(states.last().activePosition > initial.activePosition)
        assertEquals(1, states.last().activePosition % 2)

        job.cancel()
        drain()
        assertEquals(AdapterView.INVALID_POSITION, host.controllers.single().activePosition)

        val countAfterCancel = states.size
        assertTrue(host.scrollByPixels(120) > 0)
        layoutHost()
        assertEquals(countAfterCancel, states.size)
    }

    @Test
    fun activePlaybackFocusConflatesSlowCollectorToLatestState() {
        val config =
            PlaybackFocusConfig
                .Builder()
                .dwellMillis(0L)
                .maxScrollVelocityPxPerSec(1_000_000f)
                .build()
        val gate = CompletableDeferred<Unit>()
        val seen = mutableListOf<PlaybackFocusState>()
        val job =
            scope.launch {
                host.activePlaybackFocus(config = config).collect { state ->
                    seen += state
                    gate.await()
                }
            }
        drain()
        host.controllers.single().evaluateNow()
        drain()
        assertEquals(1, seen.size)

        assertTrue(host.scrollByPixels(120) > 0)
        layoutHost()
        host.controllers.single().evaluateNow()
        assertTrue(host.scrollByPixels(120) > 0)
        layoutHost()
        host.controllers.single().evaluateNow()
        drain()
        assertEquals(1, seen.size)

        assertTrue(gate.complete(Unit))
        drain()
        assertEquals(2, seen.size)
        assertTrue(seen.last().activePosition > seen.first().activePosition)
        job.cancel()
        drain()
    }

    @Test
    fun playbackFocusStateEmptyDefaultsMatchInvalidConstants() {
        assertFalse(PlaybackFocusState.EMPTY.hasActiveItem)
        assertEquals(AdapterView.INVALID_POSITION, PlaybackFocusState.EMPTY.activePosition)
        assertEquals(AdapterView.INVALID_ROW_ID, PlaybackFocusState.EMPTY.activeStableId)
        assertEquals(AdapterView.INVALID_POSITION, PlaybackFocusState.EMPTY.nextCandidatePosition)
        assertEquals(AdapterView.INVALID_ROW_ID, PlaybackFocusState.EMPTY.nextCandidateStableId)
        assertFalse(PlaybackFocusState.EMPTY.isScrollingTooFast)

        val stateA = PlaybackFocusState(1, 101L, 2, 102L, false)
        val stateB = PlaybackFocusState(1, 101L, 2, 102L, false)
        val stateC = PlaybackFocusState(1, 101L, 2, 102L, true)
        assertEquals(stateA, stateB)
        assertEquals(stateA.hashCode(), stateB.hashCode())
        assertNotEquals(stateA, stateC)
        assertTrue(stateA.toString().contains("activePosition=1"))
        assertFalse(
            "PlaybackFocusState must not expose Kotlin data-class copy()",
            PlaybackFocusState::class.java.declaredMethods.any { it.name == "copy" },
        )
    }

    @Test
    fun offMainCancellationBeforeDispatchNeverSubscribes() {
        val job =
            runBlocking(worker) {
                val started =
                    scope.launch(worker, start = CoroutineStart.UNDISPATCHED) {
                        host.activePlaybackFocus().collect {}
                    }
                started.cancel()
                started
            }
        drain()
        runBlocking(worker) { withTimeout(5_000L) { job.join() } }
        assertTrue(host.controllers.isEmpty())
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

private class TrackedPlaybackList(
    context: Context,
) : ListView<Adapter>(context) {
    val controllers = mutableListOf<ActivePlaybackFocusController>()

    override fun observePlaybackFocus(
        config: PlaybackFocusConfig,
        eligibility: PlaybackEligibilityPredicate?,
        listener: OnActivePlaybackItemListener,
    ): ActivePlaybackFocusController {
        val controller = super.observePlaybackFocus(config, eligibility, listener)
        controllers += controller
        return controller
    }
}

private class PlaybackRows(
    private val count: Int,
) : IncrementalAdapter() {
    override fun getCount(): Int = count

    override fun hasStableIds(): Boolean = true

    override fun getItem(position: Int): Long = 100L + position

    override fun getItemId(position: Int): Long = 100L + position

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View = convertView ?: View(parent.context).apply { layoutParams = ViewGroup.LayoutParams(240, 60) }
}
