// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.Context
import android.os.Bundle
import android.os.Parcel
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.widget.Adapter
import android.widget.BaseAdapter
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.core.view.allViews
import androidx.core.view.isNotEmpty
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mobi.parchment.widget.adapterview.AdapterViewInitializer
import mobi.parchment.widget.adapterview.AdapterViewManager
import mobi.parchment.widget.adapterview.LayoutManagerAttributes
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.SnapPosition
import mobi.parchment.widget.adapterview.listview.ListLayoutManager
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

@RunWith(AndroidJUnit4::class)
class BoundedSavedStateAndEvictionTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun parcelRoundTripPreservesIdentitySignedNegativeEdgeAndExtremeKeysAfterPrepend() =
        onMainScreen { screen ->
            val extremeIds =
                listOf(
                    Long.MIN_VALUE,
                    -1_000_000L,
                    -1L,
                    0L,
                    1L,
                    Long.MAX_VALUE,
                    42L,
                    43L,
                    44L,
                    45L,
                    46L,
                    47L,
                )
            val originalStore = ShelfStateStore()
            val owner1 = ManualSavedStateOwner()
            owner1.attachAndRestore(null)
            owner1.savedStateRegistry.registerSavedStateProvider(PROVIDER_KEY) { originalStore.saveState() }

            val list1 = VerticalOnScreenList(screen)
            originalStore.bind(7L, list1, KeyedRows(extremeIds))
            screen.setContentView(list1, ViewGroup.LayoutParams(320, 240))
            awaitCondition { list1.isLaidOut && list1.isNotEmpty() }

            list1.scrollToPositionWithOffset(5, -37)
            awaitCondition {
                list1.viewportState.firstVisiblePosition == 5 &&
                    list1.viewportState.firstVisibleEdgePixels == -37
            }

            val rawBundle = Bundle()
            owner1.performSave(rawBundle)
            val unmarshalled = parcelRoundTrip(rawBundle, screen.classLoader)

            val owner2 = ManualSavedStateOwner()
            owner2.attachAndRestore(unmarshalled)
            val restoredBundle = checkNotNull(owner2.savedStateRegistry.consumeRestoredStateForKey(PROVIDER_KEY))
            val restoredStore = ShelfStateStore()
            restoredStore.restoreState(restoredBundle)

            // Prepend 4 new items ahead of Long.MAX_VALUE (originally index 5 -> now index 9).
            val prependedIds = listOf(-99L, -98L, -97L, -96L) + extremeIds
            val list2 = VerticalOnScreenList(screen)
            restoredStore.bind(7L, list2, KeyedRows(prependedIds))
            screen.setContentView(list2, ViewGroup.LayoutParams(320, 240))
            awaitCondition { list2.isLaidOut && list2.isNotEmpty() && list2.viewportState.firstVisiblePosition == 9 }

            assertEquals(Long.MAX_VALUE, list2.adapter.getItemId(list2.viewportState.firstVisiblePosition))
            assertEquals(-37, list2.viewportState.firstVisibleEdgePixels)
        }

    @Test
    fun savedStateRegistryHandlesDuplicateKeyStaleUnregisterRestoreOnceAndPostStopSave() =
        onMainScreen { screen ->
            val owner = ManualSavedStateOwner()
            owner.attachAndRestore(null)
            val store = ShelfStateStore()
            val providerCalls = AtomicInteger(0)
            val provider =
                SavedStateRegistry.SavedStateProvider {
                    providerCalls.incrementAndGet()
                    store.saveState()
                }
            owner.savedStateRegistry.registerSavedStateProvider(PROVIDER_KEY, provider)

            // Duplicate-key failure control.
            assertThrows(IllegalArgumentException::class.java) {
                owner.savedStateRegistry.registerSavedStateProvider(PROVIDER_KEY) { Bundle() }
            }

            // Stale unregister prevents further save callbacks.
            owner.savedStateRegistry.unregisterSavedStateProvider(PROVIDER_KEY)
            val emptySave = Bundle()
            owner.performSave(emptySave)
            assertEquals(0, providerCalls.get())

            // Re-register, attach shelf, move to CREATED (post-stop), and save.
            owner.savedStateRegistry.registerSavedStateProvider(PROVIDER_KEY, provider)
            val list = VerticalOnScreenList(screen)
            store.bind(11L, list, KeyedRows((0L until 20L).toList()))
            screen.setContentView(list, ViewGroup.LayoutParams(320, 240))
            awaitCondition { list.isLaidOut && list.isNotEmpty() }
            list.scrollToPositionWithOffset(6, -15)
            awaitCondition { list.viewportState.firstVisiblePosition == 6 }

            owner.moveTo(Lifecycle.State.STARTED)
            owner.moveTo(Lifecycle.State.CREATED)
            val postStop = Bundle()
            owner.performSave(postStop)
            assertEquals(1, providerCalls.get())

            // Restore-once semantics via consumeRestoredStateForKey.
            val restoredOwner = ManualSavedStateOwner()
            restoredOwner.attachAndRestore(parcelRoundTrip(postStop, screen.classLoader))
            assertNotNull(restoredOwner.savedStateRegistry.consumeRestoredStateForKey(PROVIDER_KEY))
            assertNull(restoredOwner.savedStateRegistry.consumeRestoredStateForKey(PROVIDER_KEY))
        }

    @Test
    fun boundedFourEntryLruStoreEvictsOldestKeyUnlikeUnboundedControl() =
        onMainScreen { screen ->
            val bounded = BoundedLruShelfStore(capacity = 4)
            val unbounded = ShelfStateStore()
            val list = VerticalOnScreenList(screen)
            val adapter = KeyedRows((0L until 25L).toList())
            screen.setContentView(list, ViewGroup.LayoutParams(320, 240))

            for (key in listOf(1L, 2L, 3L, 4L, 1L, 5L)) {
                bounded.bind(key, list, adapter)
                awaitCondition { list.isLaidOut && list.isNotEmpty() }
                list.scrollToPositionWithOffset(key.toInt() + 2, -12)
                awaitCondition { list.viewportState.firstVisiblePosition == key.toInt() + 2 }
                unbounded.bind(key, list, adapter)
                list.scrollToPositionWithOffset(key.toInt() + 2, -12)
                awaitCondition { list.viewportState.firstVisiblePosition == key.toInt() + 2 }
            }

            // Key 2L was least-recently used (1L was refreshed before 5L) and must be evicted.
            assertEquals(listOf(3L, 4L, 1L, 5L), bounded.retainedKeys())
            val boundedSize = parcelByteSize(bounded.saveState())
            val unboundedSize = parcelByteSize(unbounded.saveState())
            assertTrue(
                "Bounded parcel ($boundedSize) must be smaller than unbounded ($unboundedSize)",
                boundedSize < unboundedSize,
            )

            // Rebinding evicted key 2L starts at 0 while retained key 1L keeps its saved position.
            bounded.bind(2L, list, adapter)
            awaitCondition { list.viewportState.firstVisiblePosition == 0 }
            bounded.bind(1L, list, adapter)
            awaitCondition { list.viewportState.firstVisiblePosition == 3 }
        }

    @Test
    fun screenLevelEvictionHandlesFiniteKeysForgetReorderDelayedArrivalDuplicatesAndEmpty() =
        onMainScreen { screen ->
            val keys = mutableStateOf(listOf(10L, 20L, 30L))
            val adapters =
                mutableMapOf(
                    10L to KeyedRows((0L until 24L).toList()),
                    20L to KeyedRows((0L until 24L).toList()),
                    30L to KeyedRows((0L until 24L).toList()),
                    40L to KeyedRows(emptyList()),
                )
            var activeStore: ShelfStateStore? = null
            val host = ComposeView(screen)
            host.setContent {
                val store = rememberShelfStateStore()
                activeStore = store
                Column(Modifier.fillMaxSize()) {
                    for (id in keys.value) {
                        ParchmentShelf(
                            shelfId = id,
                            adapter = adapters.getValue(id),
                            state = store,
                            modifier = Modifier.fillMaxWidth().height(80.dp),
                        )
                    }
                }
            }
            screen.setContentView(host, ViewGroup.LayoutParams(360, 480))
            awaitCondition { host.shelves().size == 3 && host.shelves().all { it.isLaidOut && it.isNotEmpty() } }

            // Duplicate active IDs guard rejects duplicates explicitly.
            assertThrows(IllegalArgumentException::class.java) {
                requireUniqueShelfIds(listOf(10L, 20L, 10L))
            }

            host.shelves()[0].scrollToPositionWithOffset(4, -10)
            host.shelves()[1].scrollToPositionWithOffset(6, -12)
            host.shelves()[2].scrollToPositionWithOffset(8, -14)
            awaitCondition { host.shelves()[2].viewportState.firstVisiblePosition == 8 }

            // Remove 20L and evict via forget, while reordering [10L, 30L] -> [30L, 10L].
            val store = checkNotNull(activeStore)
            val next = requireUniqueShelfIds(listOf(30L, 10L))
            evictMissingKeys(store, previous = keys.value, current = next)
            keys.value = next
            awaitCondition {
                val s = host.shelves()
                s.size == 2 &&
                    s[0].viewportState.firstVisiblePosition == 8 &&
                    s[1].viewportState.firstVisiblePosition == 4
            }

            // Re-add forgotten 20L + delayed-arrival empty shelf 40L -> 20L starts at 0, 40L loads later.
            keys.value = listOf(30L, 20L, 40L)
            awaitCondition { host.shelves().size == 3 && host.shelves()[1].viewportState.firstVisiblePosition == 0 }
            assertEquals(0, host.shelves()[2].adapter.count)
            adapters[40L] = KeyedRows((0L until 16L).toList())
            keys.value = listOf(30L, 40L)
            awaitCondition { host.shelves().size == 2 && host.shelves()[1].isNotEmpty() }

            // Genuinely empty screen result clears shelves cleanly.
            evictMissingKeys(store, previous = keys.value, current = emptyList())
            keys.value = emptyList()
            awaitCondition { host.shelves().isEmpty() }
        }

    private fun onMainScreen(block: suspend (ShelfConsumerActivity) -> Unit) {
        val screen =
            runBlocking {
                suspendCoroutine<ShelfConsumerActivity> { activity.scenario.onActivity(it::resume) }
            }
        runBlocking(Dispatchers.Main) { block(screen) }
    }

    private fun ComposeView.shelves(): List<ListView<*>> = allViews.filterIsInstance<ListView<*>>().toList()

    private suspend fun awaitCondition(predicate: () -> Boolean) {
        withTimeout(8_000) {
            while (!predicate()) awaitFrame()
        }
    }

    private companion object {
        const val PROVIDER_KEY = "parchment_shelves"
    }
}

private fun parcelRoundTrip(
    source: Bundle,
    loader: ClassLoader?,
): Bundle {
    val parcel = Parcel.obtain()
    return try {
        parcel.writeBundle(source)
        val bytes = parcel.marshall()
        val restored = Parcel.obtain()
        try {
            restored.unmarshall(bytes, 0, bytes.size)
            restored.setDataPosition(0)
            checkNotNull(restored.readBundle(loader))
        } finally {
            restored.recycle()
        }
    } finally {
        parcel.recycle()
    }
}

private fun parcelByteSize(bundle: Bundle): Int {
    val parcel = Parcel.obtain()
    return try {
        parcel.writeBundle(bundle)
        parcel.dataSize()
    } finally {
        parcel.recycle()
    }
}

private fun requireUniqueShelfIds(ids: List<Long>): List<Long> {
    require(ids.toSet().size == ids.size) { "Duplicate active shelf IDs: $ids" }
    return ids
}

private fun evictMissingKeys(
    store: ShelfStateStore,
    previous: List<Long>,
    current: List<Long>,
) {
    val active = current.toSet()
    for (id in previous) {
        if (id !in active) store.forget(id)
    }
}

private class BoundedLruShelfStore(
    private val capacity: Int,
) {
    private val store = ShelfStateStore()
    private val order = LinkedHashSet<Long>()

    fun bind(
        key: Long,
        view: ListView<Adapter>,
        adapter: Adapter,
    ) {
        order.remove(key)
        order.add(key)
        while (order.size > capacity) {
            val oldest = order.first()
            order.remove(oldest)
            store.forget(oldest)
        }
        store.bind(key, view, adapter)
    }

    fun retainedKeys(): List<Long> = order.toList()

    fun saveState(): Bundle = store.saveState()
}

private class ManualSavedStateOwner : SavedStateRegistryOwner {
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val controller = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle
        get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry
        get() = controller.savedStateRegistry

    fun attachAndRestore(saved: Bundle?) {
        controller.performAttach()
        controller.performRestore(saved)
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
    }

    fun moveTo(state: Lifecycle.State) {
        lifecycleRegistry.currentState = state
    }

    fun performSave(out: Bundle) {
        controller.performSave(out)
    }
}

private class VerticalOnScreenList(
    context: Context,
) : ListView<Adapter>(context) {
    override fun getAdapterViewInitializer(
        context: Context,
        attributeSet: AttributeSet?,
    ): AdapterViewInitializer<View> {
        val attrs = LayoutManagerAttributes(false, false, false, 1, SnapPosition.onScreen, true, 0, false, false, true)
        val manager = AdapterViewManager()
        val layout = ListLayoutManager(this, this, manager, attrs)
        return createAdapterViewInitializer(context, false, manager, layout, true, null, 0)
    }
}

private class KeyedRows(
    private val ids: List<Long>,
) : BaseAdapter() {
    override fun getCount(): Int = ids.size

    override fun hasStableIds(): Boolean = true

    override fun getItem(position: Int): Long = ids[position]

    override fun getItemId(position: Int): Long = ids[position]

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View = convertView ?: View(parent.context).apply { layoutParams = ViewGroup.LayoutParams(120, 60) }
}
