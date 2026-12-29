// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.Intent
import android.os.Bundle
import android.os.Parcel
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.allViews
import androidx.core.view.isNotEmpty
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.SAVED_STATE_REGISTRY_OWNER_KEY
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.VIEW_MODEL_STORE_OWNER_KEY
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.enableSavedStateHandles
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.MutableCreationExtras
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.listview.ListView
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

@RunWith(AndroidJUnit4::class)
class MultiTabStateRestorationTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun multiTabSaveableStateHolderPreservesIndependentShelfPositionsAcrossTabSwitches() =
        onMainScreen { screen ->
            val currentTab = mutableStateOf("home")
            val adapters =
                mapOf(
                    "home" to TabRows(40),
                    "explore" to TabRows(40),
                    "library" to TabRows(40),
                )
            val host = ComposeView(screen)
            host.setContent {
                val holder = rememberSaveableStateHolder()
                val tab = currentTab.value
                holder.SaveableStateProvider(tab) {
                    val store = rememberShelfStateStore()
                    val id = tab.hashCode().toLong()
                    ParchmentList(id, adapters.getValue(tab), store, Modifier.fillMaxSize())
                }
            }
            screen.setContentView(host, ViewGroup.LayoutParams(360, 360))

            // Scroll each tab to a distinct clipped position.
            scrollActiveList(host, position = 8, edge = -15)
            currentTab.value = "explore"
            awaitReadyList(host, expectedPos = 0)
            scrollActiveList(host, position = 14, edge = -22)
            currentTab.value = "library"
            awaitReadyList(host, expectedPos = 0)
            scrollActiveList(host, position = 6, edge = -9)

            // Revisit all three tabs and confirm independent restoration.
            currentTab.value = "home"
            val home = awaitReadyList(host, expectedPos = 8)
            assertEquals(-15, home.viewportState.firstVisibleEdgePixels)

            currentTab.value = "explore"
            val explore = awaitReadyList(host, expectedPos = 14)
            assertEquals(-22, explore.viewportState.firstVisibleEdgePixels)

            currentTab.value = "library"
            val library = awaitReadyList(host, expectedPos = 6)
            assertEquals(-9, library.viewportState.firstVisibleEdgePixels)
        }

    @Test
    fun multiTabBackStackAndSavedStateHandleSurviveSimulatedProcessDeathParcelRoundTrip() =
        onMainScreen { screen ->
            val owner1 = ProcessDeathOwner().apply { attachAndRestore(null) }
            val vm1 = owner1.multiTabViewModel()
            val adapterA = TabRows(40)
            val adapterB = TabRows(40)

            val host1 = ComposeView(screen)
            host1.setContent {
                val tab = vm1.activeTab.value
                val adapter = if (tab == "tab_a") adapterA else adapterB
                ParchmentList(vm1.shelfKey(tab), adapter, vm1.storeFor(tab), Modifier.fillMaxSize())
            }
            screen.setContentView(host1, ViewGroup.LayoutParams(360, 360))

            vm1.pushRoute("tab_a", "detail_a")
            scrollActiveList(host1, position = 10, edge = -21)

            vm1.selectTab("tab_b")
            awaitReadyList(host1, expectedPos = 0)
            vm1.pushRoute("tab_b", "collection_b")
            scrollActiveList(host1, position = 7, edge = -14)

            // Marshal SavedStateRegistry through a real Parcel to simulate full process death.
            val savedBytes = marshalBundle(owner1.performSave())
            owner1.clear()
            val restoredState = unmarshalBundle(savedBytes, screen.classLoader)
            val owner2 = ProcessDeathOwner().apply { attachAndRestore(restoredState) }
            val vm2 = owner2.multiTabViewModel()

            assertEquals("tab_b", vm2.activeTab.value)
            assertEquals(listOf("feed_a", "detail_a"), vm2.backStack("tab_a"))
            assertEquals(listOf("catalog_b", "collection_b"), vm2.backStack("tab_b"))

            val host2 = ComposeView(screen)
            host2.setContent {
                val tab = vm2.activeTab.value
                val adapter = if (tab == "tab_a") adapterA else adapterB
                ParchmentList(vm2.shelfKey(tab), adapter, vm2.storeFor(tab), Modifier.fillMaxSize())
            }
            screen.setContentView(host2, ViewGroup.LayoutParams(360, 360))

            val restoredB = awaitReadyList(host2, expectedPos = 7)
            assertEquals(-14, restoredB.viewportState.firstVisibleEdgePixels)

            vm2.selectTab("tab_a")
            val restoredA = awaitReadyList(host2, expectedPos = 10)
            assertEquals(-21, restoredA.viewportState.firstVisibleEdgePixels)
            owner2.clear()
        }

    @Test
    fun activityScenarioRecreationPreservesGallerySceneAndLayout() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = Intent(context, GalleryActivity::class.java).putExtra("scene", "masonry-views")
        ActivityScenario.launch<GalleryActivity>(intent).use { scenario ->
            val beforeOffset =
                runBlocking(Dispatchers.Main) {
                    val screen = suspendCoroutine<GalleryActivity> { scenario.onActivity(it::resume) }
                    val content = screen.findViewById<ComposeView>(mobi.parchment.compose.test.R.id.gallery_content)
                    awaitCondition {
                        val grid = content.allViews.filterIsInstance<MasonryGridView<*>>().singleOrNull()
                        grid != null && grid.isLaidOut && grid.isNotEmpty()
                    }
                    val grid = content.allViews.filterIsInstance<MasonryGridView<*>>().single()
                    assertEquals(120, grid.scrollByPixels(120))
                    grid.scrollOffsetPixels
                }
            assertEquals(120L, beforeOffset)
            scenario.recreate()
            runBlocking(Dispatchers.Main) {
                val screen = suspendCoroutine<GalleryActivity> { scenario.onActivity(it::resume) }
                val content = screen.findViewById<ComposeView>(mobi.parchment.compose.test.R.id.gallery_content)
                awaitCondition {
                    val grid = content.allViews.filterIsInstance<MasonryGridView<*>>().singleOrNull()
                    grid != null && grid.isLaidOut && grid.isNotEmpty()
                }
                val recreated = content.allViews.filterIsInstance<MasonryGridView<*>>().single()
                assertEquals(48, recreated.adapter.count)
                assertEquals(120L, recreated.scrollOffsetPixels)
            }
        }
    }

    private fun onMainScreen(block: suspend (ShelfConsumerActivity) -> Unit) {
        val screen =
            runBlocking {
                suspendCoroutine<ShelfConsumerActivity> { activity.scenario.onActivity(it::resume) }
            }
        runBlocking(Dispatchers.Main) { block(screen) }
    }

    private suspend fun scrollActiveList(
        host: ComposeView,
        position: Int,
        edge: Int,
    ) {
        val list = awaitReadyList(host, expectedPos = null)
        list.scrollToPositionWithOffset(position, edge)
        awaitCondition {
            list.viewportState.firstVisiblePosition == position &&
                list.viewportState.firstVisibleEdgePixels == edge
        }
    }

    private suspend fun awaitReadyList(
        host: ComposeView,
        expectedPos: Int?,
    ): ListView<*> {
        awaitCondition {
            val list = host.allViews.filterIsInstance<ListView<*>>().singleOrNull()
            val ready = list != null && list.isLaidOut && !list.isLayoutRequested && list.isNotEmpty()
            ready && (expectedPos == null || list.viewportState.firstVisiblePosition == expectedPos)
        }
        return host.allViews.filterIsInstance<ListView<*>>().single()
    }

    private suspend fun awaitCondition(predicate: () -> Boolean) {
        withTimeout(8_000) {
            while (!predicate()) awaitFrame()
        }
    }
}

private class ProcessDeathOwner :
    LifecycleOwner,
    ViewModelStoreOwner,
    SavedStateRegistryOwner {
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    override val viewModelStore: ViewModelStore = ViewModelStore()
    override val lifecycle: Lifecycle
        get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateController.savedStateRegistry

    fun attachAndRestore(savedState: Bundle?) {
        savedStateController.performAttach()
        enableSavedStateHandles()
        savedStateController.performRestore(savedState)
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
    }

    fun multiTabViewModel(): MultiTabNavigationViewModel {
        val extras =
            MutableCreationExtras().apply {
                set(SAVED_STATE_REGISTRY_OWNER_KEY, this@ProcessDeathOwner)
                set(VIEW_MODEL_STORE_OWNER_KEY, this@ProcessDeathOwner)
            }
        val factory =
            object : ViewModelProvider.Factory {
                override fun <T : ViewModel> create(
                    modelClass: Class<T>,
                    extras: CreationExtras,
                ): T {
                    check(modelClass == MultiTabNavigationViewModel::class.java)
                    return checkNotNull(modelClass.cast(MultiTabNavigationViewModel(extras.createSavedStateHandle())))
                }
            }
        return ViewModelProvider.create(viewModelStore, factory, extras)[MultiTabNavigationViewModel::class.java]
    }

    fun performSave(): Bundle = Bundle().also(savedStateController::performSave)

    fun clear() {
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        viewModelStore.clear()
    }
}

private class MultiTabNavigationViewModel(
    private val handle: SavedStateHandle,
) : ViewModel() {
    val activeTab = mutableStateOf(handle.get<String>(KEY_ACTIVE_TAB) ?: "tab_a")
    private val stacks =
        mutableMapOf(
            "tab_a" to (handle.get<ArrayList<String>>(KEY_STACK_A) ?: arrayListOf("feed_a")),
            "tab_b" to (handle.get<ArrayList<String>>(KEY_STACK_B) ?: arrayListOf("catalog_b")),
        )
    private val stores =
        mapOf(
            "tab_a" to restoredStore(KEY_STORE_A),
            "tab_b" to restoredStore(KEY_STORE_B),
        )

    init {
        handle.setSavedStateProvider(KEY_STORE_A) { stores.getValue("tab_a").saveState() }
        handle.setSavedStateProvider(KEY_STORE_B) { stores.getValue("tab_b").saveState() }
    }

    fun selectTab(tab: String) {
        activeTab.value = tab
        handle[KEY_ACTIVE_TAB] = tab
    }

    fun pushRoute(
        tab: String,
        route: String,
    ) {
        val stack = stacks.getValue(tab)
        stack.add(route)
        handle[if (tab == "tab_a") KEY_STACK_A else KEY_STACK_B] = ArrayList(stack)
    }

    fun backStack(tab: String): List<String> = stacks.getValue(tab).toList()

    fun shelfKey(tab: String): Long = if (tab == "tab_a") 100L else 200L

    fun storeFor(tab: String): ShelfStateStore = stores.getValue(tab)

    private fun restoredStore(key: String): ShelfStateStore =
        ShelfStateStore().apply {
            handle.get<Bundle>(key)?.let(::restoreState)
        }

    private companion object {
        const val KEY_ACTIVE_TAB = "active_tab"
        const val KEY_STACK_A = "stack_a"
        const val KEY_STACK_B = "stack_b"
        const val KEY_STORE_A = "store_a"
        const val KEY_STORE_B = "store_b"
    }
}

private fun marshalBundle(bundle: Bundle): ByteArray {
    val parcel = Parcel.obtain()
    return try {
        parcel.writeBundle(bundle)
        parcel.marshall()
    } finally {
        parcel.recycle()
    }
}

private fun unmarshalBundle(
    bytes: ByteArray,
    loader: ClassLoader?,
): Bundle {
    val parcel = Parcel.obtain()
    return try {
        parcel.unmarshall(bytes, 0, bytes.size)
        parcel.setDataPosition(0)
        checkNotNull(parcel.readBundle(loader))
    } finally {
        parcel.recycle()
    }
}

private class TabRows(
    private val count: Int,
) : BaseAdapter() {
    override fun getCount(): Int = count

    override fun hasStableIds(): Boolean = true

    override fun getItem(position: Int): Long = 1_000L + position

    override fun getItemId(position: Int): Long = 1_000L + position

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View = convertView ?: View(parent.context).apply { layoutParams = ViewGroup.LayoutParams(360, 72) }
}
