// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.widget.Adapter
import android.widget.BaseAdapter
import androidx.core.view.isNotEmpty
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.repeatOnLifecycle
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.AdapterViewInitializer
import mobi.parchment.widget.adapterview.AdapterViewManager
import mobi.parchment.widget.adapterview.LayoutManagerAttributes
import mobi.parchment.widget.adapterview.OnViewportChangedListener
import mobi.parchment.widget.adapterview.SnapPosition
import mobi.parchment.widget.adapterview.ViewportState
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider
import mobi.parchment.widget.adapterview.listview.ListLayoutManager
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

@RunWith(AndroidJUnit4::class)
class LifecycleCollectionOwnerTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun hiddenMotionWhileStoppedIsSuppressedAndRestartRecoversCurrentViewport() =
        runOnMain { host ->
            val owner = ManualLifecycleOwner()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            val observed = mutableListOf<ViewportState>()
            val job = scope.collectWhileStarted(owner, host, observed)

            owner.moveTo(Lifecycle.State.STARTED)
            awaitCondition { host.activeListeners == 1 && observed.isNotEmpty() }

            // Stop lifecycle: listener unregisters and hidden motion delivers zero callbacks.
            owner.moveTo(Lifecycle.State.CREATED)
            awaitCondition { host.activeListeners == 0 }
            val countAtStop = observed.size

            assertEquals(120, host.scrollByPixels(120))
            awaitFrame()
            assertEquals(countAtStop, observed.size)
            assertEquals(0, host.activeListeners)

            // Restart lifecycle: listener re-attaches and immediately recovers scrolled viewport.
            owner.moveTo(Lifecycle.State.STARTED)
            awaitCondition { host.activeListeners == 1 && observed.size > countAtStop }
            assertEquals(host.viewportState, observed.last())
            assertTrue(observed.last().scrollOffsetPixels >= 120L)

            owner.moveTo(Lifecycle.State.DESTROYED)
            job.join()
            assertEquals(0, host.activeListeners)
            scope.cancel()
        }

    @Test
    fun destroyedBeforeStartNeverRegistersListenerOrEmits() =
        runOnMain { host ->
            val owner = ManualLifecycleOwner()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            val observed = mutableListOf<ViewportState>()
            val job = scope.collectWhileStarted(owner, host, observed)

            owner.moveTo(Lifecycle.State.CREATED)
            awaitFrame()
            owner.moveTo(Lifecycle.State.DESTROYED)
            job.join()

            assertEquals(0, host.totalAdds)
            assertEquals(0, host.activeListeners)
            assertTrue(observed.isEmpty())
            scope.cancel()
        }

    @Test
    fun queuedDeliveryAfterStopIsSuppressed() =
        runOnMain { host ->
            val owner = ManualLifecycleOwner()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            val observed = mutableListOf<ViewportState>()
            val job = scope.collectWhileStarted(owner, host, observed)

            owner.moveTo(Lifecycle.State.STARTED)
            awaitCondition { host.activeListeners == 1 && observed.isNotEmpty() }

            // Scroll and immediately stop before the next frame drains queued callbacks.
            assertEquals(160, host.scrollByPixels(160))
            val beforeStop = observed.size
            owner.moveTo(Lifecycle.State.CREATED)
            awaitFrame()
            awaitFrame()

            assertEquals(0, host.activeListeners)
            assertEquals(beforeStop, observed.size)

            owner.moveTo(Lifecycle.State.DESTROYED)
            job.join()
            scope.cancel()
        }

    @Test
    fun cancelAndJoinHandoffBetweenSequentialOwnersLeavesSingleListener() =
        runOnMain { host ->
            val owner1 = ManualLifecycleOwner()
            val owner2 = ManualLifecycleOwner()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            val firstObserved = mutableListOf<ViewportState>()
            val secondObserved = mutableListOf<ViewportState>()

            val firstJob = scope.collectWhileStarted(owner1, host, firstObserved)
            owner1.moveTo(Lifecycle.State.STARTED)
            awaitCondition({ "owner1 active=${host.activeListeners} obs=${firstObserved.size}" }) {
                host.activeListeners == 1 && firstObserved.isNotEmpty()
            }

            firstJob.cancelAndJoin()
            assertEquals(0, host.activeListeners)
            val frozenFirst = firstObserved.size

            val secondJob = scope.collectWhileStarted(owner2, host, secondObserved)
            owner2.moveTo(Lifecycle.State.STARTED)
            awaitCondition({ "owner2 active=${host.activeListeners} obs=${secondObserved.size}" }) {
                host.activeListeners == 1 && secondObserved.isNotEmpty()
            }

            assertEquals(140, host.scrollByPixels(140))
            awaitCondition({
                "scroll host=${host.viewportState.scrollOffsetPixels}/${host.viewportState.firstVisiblePosition} " +
                    "last=${secondObserved.lastOrNull()?.scrollOffsetPixels} size=${secondObserved.size}"
            }) {
                secondObserved.last().scrollOffsetPixels >= 140L
            }
            assertEquals(frozenFirst, firstObserved.size)
            assertEquals(1, host.activeListeners)

            secondJob.cancelAndJoin()
            assertEquals(0, host.activeListeners)
            owner1.moveTo(Lifecycle.State.DESTROYED)
            owner2.moveTo(Lifecycle.State.DESTROYED)
            scope.cancel()
        }

    private fun runOnMain(block: suspend (TrackedViewportList) -> Unit) {
        val screen =
            runBlocking {
                suspendCoroutine<ShelfConsumerActivity> { activity.scenario.onActivity(it::resume) }
            }
        runBlocking(Dispatchers.Main) {
            val host = TrackedViewportList(screen)
            host.adapter = LifecycleRows(60)
            screen.setContentView(host, ViewGroup.LayoutParams(480, 320))
            awaitCondition { host.isLaidOut && !host.isLayoutRequested && host.isNotEmpty() }
            block(host)
        }
    }

    private fun CoroutineScope.collectWhileStarted(
        owner: LifecycleOwner,
        host: AbstractAdapterView<*, *>,
        out: MutableList<ViewportState>,
    ): Job =
        launch {
            owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                host.viewportFlow().collect(out::add)
            }
        }

    private fun AbstractAdapterView<*, *>.viewportFlow(): Flow<ViewportState> =
        callbackFlow {
            val listener = OnViewportChangedListener { _, state -> trySend(state) }
            addOnViewportChangedListener(listener)
            trySend(viewportState)
            awaitClose { removeOnViewportChangedListener(listener) }
        }.conflate()

    private suspend fun awaitCondition(
        description: () -> String = { "condition" },
        predicate: () -> Boolean,
    ) {
        val met =
            withTimeoutOrNull(8_000) {
                while (!predicate()) awaitFrame()
                true
            }
        assertTrue("Timed out waiting for ${description()}", met == true)
    }
}

private class ManualLifecycleOwner : LifecycleOwner {
    private val registry = LifecycleRegistry(this)
    override val lifecycle: Lifecycle
        get() = registry

    fun moveTo(state: Lifecycle.State) {
        registry.currentState = state
    }
}

private class TrackedViewportList(
    context: Context,
) : ListView<Adapter>(context) {
    var activeListeners = 0
        private set
    var totalAdds = 0
        private set

    override fun addOnViewportChangedListener(listener: OnViewportChangedListener?) {
        if (listener != null) {
            activeListeners++
            totalAdds++
        }
        super.addOnViewportChangedListener(listener)
    }

    override fun removeOnViewportChangedListener(listener: OnViewportChangedListener?) {
        if (listener != null && activeListeners > 0) activeListeners--
        super.removeOnViewportChangedListener(listener)
    }

    override fun getAdapterViewInitializer(
        context: Context,
        attributeSet: AttributeSet?,
    ): AdapterViewInitializer<View> {
        val attrs = LayoutManagerAttributes(false, false, false, 1, SnapPosition.onScreen, true, 0, false, false, false)
        val manager = AdapterViewManager()
        val layout = ListLayoutManager(this, this, manager, attrs)
        return createAdapterViewInitializer(context, false, manager, layout, false, null, 0)
    }
}

private class LifecycleRows(
    private val count: Int,
) : BaseAdapter(),
    FixedItemExtentProvider {
    override fun getCount(): Int = count

    override fun hasStableIds(): Boolean = true

    override fun getItem(position: Int): Long = position.toLong()

    override fun getItemId(position: Int): Long = position.toLong()

    override fun getFixedItemExtent(
        viewport: ViewGroup,
        vertical: Boolean,
    ): Int = 120

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View = convertView ?: View(parent.context).apply { layoutParams = ViewGroup.LayoutParams(120, 320) }
}
