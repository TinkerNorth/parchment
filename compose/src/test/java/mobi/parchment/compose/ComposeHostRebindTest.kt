// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.database.DataSetObserver
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Adapter
import android.widget.BaseAdapter
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.ReusableContentHost
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.allViews
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35, 36])
internal class ComposeHostRebindTest {
    @Test
    fun storeHostSwitchesObserversWhenAdaptersCompareEqual() {
        replaceEqualRows(null)
    }

    @Test
    fun directHostSwitchesObserversWhenAdaptersCompareEqual() {
        replaceEqualRows(ParchmentNestedScroll.NONE)
    }

    @Test
    fun nestedHostSwitchesObserversWhenAdaptersCompareEqual() {
        replaceEqualRows(ParchmentNestedScroll.DRAG_AND_FLING)
    }

    private fun replaceEqualRows(mode: ParchmentNestedScroll?) {
        withComposition { root ->
            val first = Rows(100L)
            val second = Rows(200L)
            assertEquals(first, second)
            val rows = mutableStateOf(first, referentialEqualityPolicy())
            val store = ShelfStateStore()
            val controller = ParchmentListController(store)
            root.setContent {
                if (mode == null) {
                    ParchmentList(1L, rows.value, store, Modifier.fillMaxSize())
                } else {
                    ParchmentList(1L, rows.value, controller, Modifier.fillMaxSize(), nestedScroll = mode)
                }
            }
            render(root)
            val list = root.allViews.filterIsInstance<ListView<*>>().single()
            assertSame(first, list.adapter)
            assertEquals(1, first.observers)

            rows.value = second
            render(root)
            assertSame(second, list.adapter)
            assertEquals(0, first.observers)
            assertEquals(1, second.observers)
            second.size = 12
            second.notifyDataSetChanged()
            render(root)
            assertEquals(12, list.count)
            assertEquals(200L, list.getChildAt(0).tag)

            root.disposeComposition()
            assertEquals(0, second.observers)
        }
    }

    @Test
    fun disablingSelectionDispatchesToIncomingCallbackAndAdditiveListener() {
        verifySelectionChange(null)
    }

    @Test
    fun switchingToPositionalRowsDispatchesToIncomingCallbackBeforeBinding() {
        verifySelectionChange(Rows(200L, stable = false), ParchmentNestedScroll.DRAG_AND_FLING)
    }

    @Test
    fun replacingStableRowsDispatchesToIncomingCallbackDuringBinding() {
        verifySelectionChange(BridgeTestAdapter(6))
    }

    @Test
    fun parallaxDispatchesToIncomingForegroundCallbackDuringBinding() {
        verifySelectionChange(BridgeTestAdapter(6), controller = ParchmentParallaxController(ShelfStateStore()))
    }

    private fun verifySelectionChange(
        replacement: Adapter?,
        mode: ParchmentNestedScroll = ParchmentNestedScroll.NONE,
        controller: ParchmentHostController = ParchmentListController(ShelfStateStore()),
    ) {
        withComposition { root ->
            val background = BridgeTestAdapter(3)
            val first = Rows(300L)
            val firstLayers = ParallaxLayers(background, first)
            val nextLayers = ParallaxLayers(background, replacement ?: first)
            val before = SelectionLog()
            val after = SelectionLog()
            val old = before.callbacks(enabled = true)
            val next = after.callbacks(enabled = replacement?.hasStableIds() == true)
            val switch = mutableStateOf(false)
            root.setContent {
                val rows = if (switch.value) replacement ?: first else first
                val callbacks = if (switch.value) next else old
                if (controller is ParchmentParallaxController) {
                    val layers = if (switch.value) nextLayers else firstLayers
                    ParchmentParallax(1L, layers, controller, Modifier.fillMaxSize(), callbacks)
                } else {
                    ParchmentList(
                        1L,
                        rows,
                        controller as ParchmentListController,
                        Modifier.fillMaxSize(),
                        callbacks,
                        mode,
                    )
                }
            }
            render(root)
            val host = requireNotNull(controller.attachedView)
            val additive = SelectionLog()
            host.addOnCheckedItemsChangedListener(additive)
            controller.setItemChecked(1, true)
            assertEquals(listOf(301L), controller.checkedItemIds)

            switch.value = true
            render(root)
            assertSame(host, controller.attachedView)
            assertSame(replacement ?: first, host.adapter)
            assertEquals(next.multiSelectEnabled, host.isMultiSelectEnabled)
            assertTrue(controller.checkedItemIds.isEmpty())
            assertEquals(listOf(listOf(301L)), before.events)
            assertEquals(listOf(emptyList<Long>()), after.events)
            assertEquals(before.events + after.events, additive.events)
            host.removeOnCheckedItemsChangedListener(additive)
        }
    }

    @Test
    fun poolingAndDisposalReleaseCallbacksAndTheReusedViewGetsFreshListeners() {
        withComposition { root ->
            val controller = ParchmentListController(ShelfStateStore())
            val active = mutableStateOf(true)
            val rows = Rows(100L)
            val old = SelectionLog()
            val next = SelectionLog()
            val callbacks = mutableStateOf(old.callbacks(enabled = true))
            root.setContent {
                ReusableContentHost(active.value) {
                    ParchmentList(1L, rows, controller, Modifier.fillMaxSize(), callbacks.value)
                }
            }
            render(root)
            val list = requireNotNull(controller.attachedView)
            controller.setItemChecked(1, true)
            active.value = false
            render(root)
            assertReleased(controller, list)
            assertEquals(0, rows.observers)

            callbacks.value = next.callbacks(enabled = true)
            active.value = true
            render(root)
            assertSame(list, controller.attachedView)
            assertEquals(1, rows.observers)
            controller.setItemChecked(2, true)
            assertTrue(list.performItemClick(list.getChildAt(0), 0, rows.getItemId(0)))
            assertEquals(listOf(100L), next.clicks)
            assertTrue(old.clicks.isEmpty())
            root.disposeComposition()
            assertReleased(controller, list)
            assertEquals(listOf(listOf(101L)), old.events)
            assertEquals(listOf(listOf(102L)), next.events)
            assertEquals(0, rows.observers)
        }
    }

    private fun assertReleased(
        controller: ParchmentHostController,
        list: AbstractAdapterView<*, *>,
    ) {
        assertFalse(controller.isAttached)
        assertNull(list.adapter)
        assertNull(list.onItemClickListener)
        assertNull(list.onItemLongClickListener)
        assertSame(ParchmentItemCallbacks.None, controller.bridge.callbacks)
        assertNull(ReflectionHelpers.getField<Any?>(controller.bridge.focus, "onItemFocused"))
    }

    private class SelectionLog : AbstractAdapterView.OnCheckedItemsChangedListener {
        val events = mutableListOf<List<Long>>()
        val clicks = mutableListOf<Long>()
        val focused = mutableListOf<Long>()

        override fun onCheckedItemsChanged(host: AbstractAdapterView<*, *>) {
            record(host.checkedItemIds)
        }

        private fun record(ids: LongArray) {
            events.add(ids.toList())
        }

        fun callbacks(enabled: Boolean) =
            ParchmentItemCallbacks(
                multiSelectEnabled = enabled,
                onCheckedItemsChanged = ::record,
                onItemClick = { _, id -> clicks.add(id) },
                onItemLongClick = { _, _ -> true },
                onItemFocused = { _, id -> focused.add(id) },
            )
    }

    private class Rows(
        private val start: Long,
        private val stable: Boolean = true,
    ) : BaseAdapter() {
        var observers = 0
        var size = 10

        override fun registerDataSetObserver(observer: DataSetObserver) {
            super.registerDataSetObserver(observer)
            observers++
        }

        override fun unregisterDataSetObserver(observer: DataSetObserver) {
            super.unregisterDataSetObserver(observer)
            observers--
        }

        override fun equals(other: Any?): Boolean = other is Rows && other.stable == stable

        override fun hashCode(): Int = stable.hashCode()

        override fun hasStableIds(): Boolean = stable

        override fun getItem(position: Int): Long = getItemId(position)

        override fun getItemId(position: Int): Long = start + position

        override fun getCount(): Int = size

        override fun getView(
            position: Int,
            convertView: View?,
            parent: ViewGroup,
        ): View {
            val row = convertView ?: View(parent.context).apply { layoutParams = ViewGroup.LayoutParams(240, 240) }
            row.tag = getItemId(position)
            return row
        }
    }

    private fun withComposition(test: (ComposeView) -> Unit) {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val root = ComposeView(activity.get())
        try {
            activity.get().setContentView(root)
            test(root)
        } finally {
            root.disposeComposition()
            activity.close()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun render(view: ComposeView) {
        val width = View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY)
        val height = View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY)
        view.measure(width, height)
        view.layout(0, 0, 360, 480)
        repeat(3) {
            shadowOf(Looper.getMainLooper()).idleFor(20L, TimeUnit.MILLISECONDS)
            view.draw(Canvas())
        }
        shadowOf(Looper.getMainLooper()).idle()
    }
}
