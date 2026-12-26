// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.coroutines

import android.app.Activity
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Adapter
import android.widget.FrameLayout
import mobi.parchment.widget.adapterview.AbstractAdapterView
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
import org.junit.Assert.assertNotNull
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
import java.util.IdentityHashMap

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35, 36])
@LooperMode(LooperMode.Mode.PAUSED)
internal class WorkingRangeMediaRecipeTest {
    private lateinit var controller: ActivityController<Activity>
    private lateinit var host: ListView<Adapter>
    private lateinit var adapter: MediaRows

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        adapter = MediaRows(60)
        host = ListView(activity)
        host.workingRangeSpec =
            WorkingRangeSpec
                .Builder()
                .preloadLeadingScreens(1.5f)
                .displayLeadingScreens(0.5f)
                .trailingScreens(0.5f)
                .build()
        host.adapter = adapter
        val root = FrameLayout(activity)
        activity.setContentView(root)
        root.addView(host, 240, 240)
        measureAndLayout()
    }

    @After
    fun tearDown() {
        controller.close()
    }

    private fun measureAndLayout() {
        val exact = View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.EXACTLY)
        host.measure(exact, exact)
        host.layout(0, 0, 240, 240)
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun scrollTransitionsMatchEveryPreparedTargetWithExactIdentityCancel() {
        val engine = MediaTargetEngine()
        val coordinator = MediaWorkingRangeCoordinator(engine)
        coordinator.start(host)

        repeat(6) {
            assertTrue(host.scrollByPixels(120) > 0)
            measureAndLayout()
        }
        assertTrue(engine.prepared.isNotEmpty())
        repeat(3) {
            assertTrue(host.scrollByPixels(-120) < 0)
            measureAndLayout()
        }

        assertTrue("Expected at least one exited target cancel", engine.cancelled.isNotEmpty())
        engine.assertExactIdentityInvariants(coordinator.activeTargets())
        coordinator.stop()
        assertEquals(engine.prepared.size, engine.cancelled.size)
        assertTrue(coordinator.activeTargets().isEmpty())
    }

    @Test
    fun stopAndDestroyCloseSubscriptionAndCancelEveryOutstandingTargetExactlyOnce() {
        val engine = MediaTargetEngine()
        val coordinator = MediaWorkingRangeCoordinator(engine)
        coordinator.start(host)
        assertTrue(host.scrollByPixels(200) > 0)
        measureAndLayout()

        val outstandingBeforeStop = coordinator.activeTargets().toList()
        assertTrue(outstandingBeforeStop.isNotEmpty())
        val cancelledBeforeStop = engine.cancelled.size

        coordinator.stop()
        assertTrue(coordinator.isStopped)
        assertTrue(coordinator.activeTargets().isEmpty())
        assertEquals(cancelledBeforeStop + outstandingBeforeStop.size, engine.cancelled.size)
        for (target in outstandingBeforeStop) {
            assertEquals(1, engine.cancelCountFor(target))
        }

        // Idempotent second stop and post-stop scrolling deliver zero extra cancels or prepares.
        val preparedAfterStop = engine.prepared.size
        val cancelledAfterStop = engine.cancelled.size
        coordinator.stop()
        assertTrue(host.scrollByPixels(180) > 0)
        measureAndLayout()
        assertEquals(preparedAfterStop, engine.prepared.size)
        assertEquals(cancelledAfterStop, engine.cancelled.size)
    }

    @Test
    fun unfinishedRangeIsReleasedOnAdapterClearAndRebind() {
        val engine = MediaTargetEngine()
        val coordinator = MediaWorkingRangeCoordinator(engine)
        coordinator.start(host)
        assertTrue(host.scrollByPixels(160) > 0)
        measureAndLayout()
        assertTrue(coordinator.activeTargets().isNotEmpty())

        host.adapter = null
        measureAndLayout()
        assertTrue("Clearing adapter must release unfinished range", coordinator.activeTargets().isEmpty())
        assertEquals(engine.prepared.size, engine.cancelled.size)

        host.adapter = MediaRows(40)
        measureAndLayout()
        assertTrue("Rebinding fresh adapter starts fresh range", coordinator.activeTargets().isNotEmpty())
        coordinator.stop()
        assertEquals(engine.prepared.size, engine.cancelled.size)
    }

    @Test
    fun reentrantStopInsideEnteredCallbackCancelsCleanlyWithoutConcurrentModification() {
        val engine = MediaTargetEngine()
        val coordinator =
            MediaWorkingRangeCoordinator(engine) { self, _, _ ->
                self.stop()
            }
        coordinator.start(host)
        assertTrue(host.scrollByPixels(180) > 0)
        measureAndLayout()

        assertTrue(coordinator.isStopped)
        assertTrue(coordinator.activeTargets().isEmpty())
        assertEquals(engine.prepared.size, engine.cancelled.size)
        engine.assertExactIdentityInvariants(emptyList())
    }

    @Test
    fun throwingTargetCancellerIsolatesFailureAndStillCancelsRemainingTargets() {
        val engine = MediaTargetEngine(failOnCancelOrdinal = 0)
        val coordinator = MediaWorkingRangeCoordinator(engine)
        coordinator.start(host)
        assertTrue(host.scrollByPixels(180) > 0)
        measureAndLayout()
        assertTrue(coordinator.activeTargets().size >= 2)

        val failure = coordinator.stopCollectingFailure()
        assertNotNull("Expected first cancel failure to be surfaced", failure)
        assertTrue(coordinator.isStopped)
        assertTrue(coordinator.activeTargets().isEmpty())
        assertEquals(engine.prepared.size, engine.cancelled.size)
        engine.assertExactIdentityInvariants(emptyList())
    }

    @Test
    fun pairedPrepareAndCancelEventsAreNeverDroppedAcrossMultiStepBurst() {
        val engine = MediaTargetEngine()
        val coordinator = MediaWorkingRangeCoordinator(engine)
        coordinator.start(host)

        // Rapid multi-step jump burst: every transient enter must pair with an exact identity cancel.
        host.scrollToPositionWithOffset(10, 0)
        measureAndLayout()
        host.scrollToPositionWithOffset(25, 0)
        measureAndLayout()
        host.scrollToPositionWithOffset(40, 0)
        measureAndLayout()

        assertTrue(engine.prepared.size > coordinator.activeTargets().size)
        assertFalse(engine.cancelled.isEmpty())
        engine.assertExactIdentityInvariants(coordinator.activeTargets())
        coordinator.stop()
        assertEquals(engine.prepared.size, engine.cancelled.size)
    }
}

private data class RangeKey(
    val position: Int,
    val tier: WorkingRangeTier,
)

private class MediaTarget(
    val key: RangeKey,
    val token: Int,
)

private class MediaTargetEngine(
    private val failOnCancelOrdinal: Int = -1,
) {
    val prepared = mutableListOf<MediaTarget>()
    val cancelled = mutableListOf<MediaTarget>()
    private val cancelCounts = IdentityHashMap<MediaTarget, Int>()
    private var nextToken = 0

    fun prepare(key: RangeKey): MediaTarget {
        val target = MediaTarget(key, nextToken++)
        prepared += target
        return target
    }

    fun cancel(target: MediaTarget) {
        val ordinal = cancelled.size
        cancelled += target
        cancelCounts[target] = (cancelCounts[target] ?: 0) + 1
        if (ordinal == failOnCancelOrdinal) {
            error("Simulated target cancel error at ordinal $ordinal")
        }
    }

    fun cancelCountFor(target: MediaTarget): Int = cancelCounts[target] ?: 0

    fun assertExactIdentityInvariants(active: Collection<MediaTarget>) {
        assertEquals(prepared.size, cancelled.size + active.size)
        val activeSet = IdentityHashMap<MediaTarget, Boolean>()
        for (item in active) activeSet[item] = true
        for (target in prepared) {
            val cancels = cancelCountFor(target)
            if (activeSet.containsKey(target)) {
                assertEquals("Active target must have 0 cancels", 0, cancels)
            } else {
                assertEquals("Inactive target must have exactly 1 identity cancel", 1, cancels)
            }
        }
        for (target in cancelled) {
            assertSame(target, prepared[target.token])
        }
    }
}

private class MediaWorkingRangeCoordinator(
    private val engine: MediaTargetEngine,
    private val onAfterEnter: ((MediaWorkingRangeCoordinator, Int, WorkingRangeTier) -> Unit)? = null,
) : OnWorkingRangeListener {
    private val active = LinkedHashMap<RangeKey, MediaTarget>()
    private var subscription: WorkingRangeSubscription? = null
    val isStopped: Boolean
        get() = subscription?.isClosed != false

    fun start(view: AbstractAdapterView<*, *>) {
        stop()
        subscription = view.observeWorkingRange(this)
    }

    fun activeTargets(): Collection<MediaTarget> = active.values.toList()

    fun stop() {
        val error = stopCollectingFailure()
        if (error != null) throw error
    }

    fun stopCollectingFailure(): Throwable? {
        subscription?.close()
        val remaining = active.values.toList()
        active.clear()
        var firstError: Throwable? = null
        for (target in remaining) {
            try {
                engine.cancel(target)
            } catch (error: RuntimeException) {
                if (firstError == null) firstError = error
            }
        }
        return firstError
    }

    override fun onWorkingRangeChanged(
        view: View,
        snapshot: WorkingRangeSnapshot,
    ) = Unit

    override fun onItemEnteredRange(
        position: Int,
        tier: WorkingRangeTier,
    ) {
        if (isStopped) return
        val key = RangeKey(position, tier)
        if (key in active) return
        active[key] = engine.prepare(key)
        onAfterEnter?.invoke(this, position, tier)
    }

    override fun onItemExitedRange(
        position: Int,
        tier: WorkingRangeTier,
    ) {
        val target = active.remove(RangeKey(position, tier)) ?: return
        engine.cancel(target)
    }
}

private class MediaRows(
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
