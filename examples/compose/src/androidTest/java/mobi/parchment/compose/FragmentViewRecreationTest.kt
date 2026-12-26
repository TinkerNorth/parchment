// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.Context
import android.database.DataSetObserver
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.widget.Adapter
import android.widget.BaseAdapter
import android.widget.FrameLayout
import androidx.core.view.isNotEmpty
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModel
import androidx.lifecycle.repeatOnLifecycle
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.AdapterViewInitializer
import mobi.parchment.widget.adapterview.AdapterViewManager
import mobi.parchment.widget.adapterview.LayoutManagerAttributes
import mobi.parchment.widget.adapterview.OnViewportChangedListener
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.SnapPosition
import mobi.parchment.widget.adapterview.ViewportState
import mobi.parchment.widget.adapterview.listview.ListLayoutManager
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

@RunWith(AndroidJUnit4::class)
class FragmentViewRecreationTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun retainingOwnerAcrossViewDestructionAndRecreationKeepsOneListenerPerActiveView() =
        runOnScreen { screen, container ->
            val owner = RetainedCollectionOwner()
            val adapter1 = CountingAdapter(80)
            val view1 = RecreatedListView(screen)
            val viewLifecycle1 = ViewTreeLifecycleOwner()

            owner.attachView(container, view1, adapter1, viewLifecycle1)
            awaitCondition { view1.isLaidOut && view1.isNotEmpty() && view1.activeListeners == 1 }
            assertEquals(1, adapter1.observerCount)

            view1.scrollToPositionWithOffset(12, -18)
            awaitCondition { view1.viewportState.firstVisiblePosition == 12 }
            val savedPosition = view1.viewportState.firstVisiblePosition
            val savedEdge = view1.viewportState.firstVisibleEdgePixels

            // Navigate away / destroy view while retained owner stays alive.
            owner.destroyView(container, view1, viewLifecycle1)
            assertEquals(0, view1.activeListeners)
            assertEquals(0, adapter1.observerCount)
            assertNull(view1.adapter)
            assertNull(owner.attachedViewId)

            val beforeRetiredScroll = owner.observed.size
            assertEquals(0, view1.scrollByPixels(40))
            awaitFrame()
            assertEquals(beforeRetiredScroll, owner.observed.size)

            // Navigate back / recreate fresh View + Adapter on the same retained owner.
            val adapter2 = CountingAdapter(80)
            val view2 = RecreatedListView(screen)
            val viewLifecycle2 = ViewTreeLifecycleOwner()
            owner.attachView(container, view2, adapter2, viewLifecycle2)
            awaitCondition { view2.isLaidOut && view2.isNotEmpty() && view2.activeListeners == 1 }

            assertEquals(System.identityHashCode(view2), owner.attachedViewId)
            assertEquals(0, view1.activeListeners)
            assertEquals(1, view2.activeListeners)
            assertEquals(1, adapter2.observerCount)
            assertEquals(savedPosition, view2.viewportState.firstVisiblePosition)
            assertEquals(savedEdge, view2.viewportState.firstVisibleEdgePixels)

            // Final owner destruction clears active view, listener, and adapter observers.
            owner.destroyView(container, view2, viewLifecycle2)
            owner.clearOwner()
            assertEquals(0, view2.activeListeners)
            assertEquals(0, adapter2.observerCount)
            assertNull(owner.attachedViewId)
        }

    @Test
    fun multipleBackStackViewRecyclesNeverAccumulateListeners() =
        runOnScreen { screen, container ->
            val owner = RetainedCollectionOwner()
            val retiredViews = mutableListOf<RecreatedListView>()
            val retiredAdapters = mutableListOf<CountingAdapter>()

            repeat(5) { cycle ->
                val adapter = CountingAdapter(60)
                val view = RecreatedListView(screen)
                val lifecycle = ViewTreeLifecycleOwner()
                owner.attachView(container, view, adapter, lifecycle)
                awaitCondition { view.isLaidOut && view.isNotEmpty() && view.activeListeners == 1 }
                assertEquals(1, view.activeListeners)
                assertEquals(1, adapter.observerCount)
                for (old in retiredViews) assertEquals("Retired view $cycle", 0, old.activeListeners)
                for (oldAdapter in retiredAdapters) assertEquals(0, oldAdapter.observerCount)

                view.scrollToPositionWithOffset(cycle * 4 + 2, -10)
                awaitCondition { view.viewportState.firstVisiblePosition == cycle * 4 + 2 }
                owner.destroyView(container, view, lifecycle)
                retiredViews += view
                retiredAdapters += adapter
            }

            owner.clearOwner()
            assertTrue(retiredViews.all { it.activeListeners == 0 && it.adapter == null })
            assertTrue(retiredAdapters.all { it.observerCount == 0 })
        }

    private fun runOnScreen(block: suspend (ShelfConsumerActivity, FrameLayout) -> Unit) {
        val screen =
            runBlocking {
                suspendCoroutine<ShelfConsumerActivity> { activity.scenario.onActivity(it::resume) }
            }
        runBlocking(Dispatchers.Main) {
            val container = FrameLayout(screen)
            screen.setContentView(container, ViewGroup.LayoutParams(480, 320))
            awaitCondition { container.isLaidOut }
            block(screen, container)
        }
    }

    private suspend fun awaitCondition(predicate: () -> Boolean) {
        withTimeout(8_000) {
            while (!predicate()) awaitFrame()
        }
    }
}

private class RetainedCollectionOwner : ViewModel() {
    val stateStore = ShelfStateStore()
    val observed = mutableListOf<ViewportState>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var viewJob: Job? = null
    var attachedViewId: Int? = null
        private set

    fun attachView(
        container: FrameLayout,
        view: RecreatedListView,
        adapter: CountingAdapter,
        viewLifecycle: ViewTreeLifecycleOwner,
    ) {
        attachedViewId = System.identityHashCode(view)
        stateStore.bind(SHELF_KEY, view, adapter)
        container.addView(view, ViewGroup.LayoutParams(480, 320))
        viewLifecycle.moveTo(Lifecycle.State.STARTED)
        viewJob =
            scope.launch {
                viewLifecycle.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    view.viewportFlow().collect(observed::add)
                }
            }
    }

    suspend fun destroyView(
        container: FrameLayout,
        view: RecreatedListView,
        viewLifecycle: ViewTreeLifecycleOwner,
    ) {
        viewLifecycle.moveTo(Lifecycle.State.DESTROYED)
        viewJob?.join()
        viewJob = null
        container.removeView(view)
        view.adapter = null
        if (attachedViewId == System.identityHashCode(view)) attachedViewId = null
    }

    fun clearOwner() {
        scope.cancel()
        attachedViewId = null
    }

    private fun AbstractAdapterView<*, *>.viewportFlow() =
        callbackFlow {
            val listener = OnViewportChangedListener { _, state -> trySend(state) }
            addOnViewportChangedListener(listener)
            trySend(viewportState)
            awaitClose { removeOnViewportChangedListener(listener) }
        }.conflate()

    private companion object {
        const val SHELF_KEY = 42L
    }
}

private class ViewTreeLifecycleOwner : LifecycleOwner {
    private val registry = LifecycleRegistry(this)
    override val lifecycle: Lifecycle
        get() = registry

    fun moveTo(state: Lifecycle.State) {
        registry.currentState = state
    }
}

private class RecreatedListView(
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

private class CountingAdapter(
    private val count: Int,
) : BaseAdapter() {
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

    override fun getCount(): Int = count

    override fun hasStableIds(): Boolean = true

    override fun getItem(position: Int): Long = position.toLong()

    override fun getItemId(position: Int): Long = position.toLong()

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View = convertView ?: View(parent.context).apply { layoutParams = ViewGroup.LayoutParams(120, 320) }
}
