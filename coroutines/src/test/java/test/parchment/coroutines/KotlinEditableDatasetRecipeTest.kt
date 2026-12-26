// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.coroutines

import android.app.Activity
import android.content.Context
import android.database.DataSetObserver
import android.os.Looper
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import mobi.parchment.coroutines.viewportStates
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.AdapterViewInitializer
import mobi.parchment.widget.adapterview.AdapterViewManager
import mobi.parchment.widget.adapterview.AsyncListAdapter
import mobi.parchment.widget.adapterview.IncrementalAdapter
import mobi.parchment.widget.adapterview.LayoutManagerAttributes
import mobi.parchment.widget.adapterview.OnViewportChangedListener
import mobi.parchment.widget.adapterview.SectionAdapter
import mobi.parchment.widget.adapterview.SnapPosition
import mobi.parchment.widget.adapterview.ViewportState
import mobi.parchment.widget.adapterview.listview.ListLayoutManager
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35, 36])
@LooperMode(LooperMode.Mode.PAUSED)
internal class KotlinEditableDatasetRecipeTest {
    private lateinit var controller: ActivityController<Activity>
    private lateinit var list: ListView<IncrementalAdapter>
    private lateinit var worker: QueueExecutor
    private val scope = CoroutineScope(Dispatchers.Main.immediate)

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        worker = QueueExecutor()
        list = VerticalRecipeList(activity)
        val root = FrameLayout(activity)
        activity.setContentView(root)
        root.addView(list, HOST_WIDTH, HOST_HEIGHT)
        measureAndLayout()
        assertTrue(list.viewportState.isVertical)
    }

    @After
    fun tearDown() {
        scope.cancel()
        controller.close()
    }

    @Test
    fun partialPayloadBindsInPlaceWhileNullPayloadTriggersFullRebind() {
        val adapter = EditableKotlinAdapter(worker)
        list.adapter = adapter
        commit(
            adapter,
            KotlinRow(100L, "Alpha", 1),
            KotlinRow(101L, "Beta", 2),
            KotlinRow(102L, "Gamma", 3),
        )

        val row0 = list.getChildAt(0)
        val row1 = list.getChildAt(1)
        val row2 = list.getChildAt(2)
        adapter.resetCounters()

        commit(
            adapter,
            KotlinRow(100L, "Alpha", 9),
            KotlinRow(101L, "Beta", 2),
            KotlinRow(102L, "Gamma", 3),
        )

        assertSame(row0, list.getChildAt(0))
        assertSame(row1, list.getChildAt(1))
        assertSame(row2, list.getChildAt(2))
        assertEquals(listOf(100L), adapter.partialBindIds)
        assertTrue(adapter.fullBindIds.isEmpty())
        assertEquals("Alpha #9", row0.tag)

        adapter.resetCounters()
        commit(
            adapter,
            KotlinRow(100L, "Alpha", 9),
            KotlinRow(101L, "Beta Renamed", 2),
            KotlinRow(102L, "Gamma", 3),
        )

        assertTrue(adapter.partialBindIds.isEmpty())
        assertEquals(listOf(101L), adapter.fullBindIds)
        assertEquals("Beta Renamed #2", list.getChildAt(1).tag)
    }

    @Test
    fun multiSelectionSurvivesInsertAndMoveAndPrunesRemovedIds() {
        val adapter = EditableKotlinAdapter(worker)
        list.adapter = adapter
        commit(
            adapter,
            KotlinRow(100L, "A", 0),
            KotlinRow(101L, "B", 0),
            KotlinRow(102L, "C", 0),
            KotlinRow(103L, "D", 0),
        )

        val notifications = AtomicInteger(0)
        list.isMultiSelectEnabled = true
        list.setOnCheckedItemsChangedListener { notifications.incrementAndGet() }
        list.setItemChecked(1, true)
        list.setItemChecked(3, true)
        assertArrayEquals(longArrayOf(101L, 103L), list.checkedItemIds.sortedArray())
        val beforeEdits = notifications.get()

        commit(
            adapter,
            KotlinRow(98L, "Pre1", 0),
            KotlinRow(99L, "Pre2", 0),
            KotlinRow(100L, "A", 0),
            KotlinRow(101L, "B", 0),
            KotlinRow(102L, "C", 0),
            KotlinRow(103L, "D", 0),
        )
        assertTrue(list.isItemChecked(3))
        assertTrue(list.isItemChecked(5))
        assertArrayEquals(longArrayOf(101L, 103L), list.checkedItemIds.sortedArray())

        commit(
            adapter,
            KotlinRow(103L, "D", 0),
            KotlinRow(98L, "Pre1", 0),
            KotlinRow(99L, "Pre2", 0),
            KotlinRow(100L, "A", 0),
            KotlinRow(101L, "B", 0),
            KotlinRow(102L, "C", 0),
        )
        assertTrue(list.isItemChecked(0))
        assertTrue(list.isItemChecked(4))
        assertArrayEquals(longArrayOf(101L, 103L), list.checkedItemIds.sortedArray())

        commit(
            adapter,
            KotlinRow(103L, "D", 0),
            KotlinRow(98L, "Pre1", 0),
            KotlinRow(99L, "Pre2", 0),
            KotlinRow(100L, "A", 0),
            KotlinRow(102L, "C", 0),
        )
        assertTrue(list.isItemChecked(0))
        assertArrayEquals(longArrayOf(103L), list.checkedItemIds)
        assertTrue(notifications.get() > beforeEdits)
    }

    @Test
    fun prependingItemsPreservesClippedSignedViewportEdgeOffset() {
        val adapter = EditableKotlinAdapter(worker)
        list.adapter = adapter
        val initial = List(12) { index -> KotlinRow(100L + index, "Row $index", 0) }
        commitList(adapter, initial)

        list.scrollToPositionWithOffset(4, -27)
        measureAndLayout()
        assertEquals(4, list.viewportState.firstVisiblePosition)
        assertEquals(-27, list.viewportState.firstVisibleEdgePixels)
        assertEquals(-27, list.getChildAt(0).top)

        val prepended =
            listOf(
                KotlinRow(97L, "New -3", 0),
                KotlinRow(98L, "New -2", 0),
                KotlinRow(99L, "New -1", 0),
            ) + initial
        commitList(adapter, prepended)

        assertEquals(7, adapter.positionForStableId(104L))
        assertEquals(7, list.viewportState.firstVisiblePosition)
        assertEquals(-27, list.viewportState.firstVisibleEdgePixels)
        assertEquals(-27, list.getChildAt(0).top)
    }

    @Test
    fun listenerRemovalFlowCancellationAndDetachCleanUpObservers() {
        val adapter = EditableKotlinAdapter(worker)
        list.adapter = adapter
        commitList(adapter, List(6) { index -> KotlinRow(1L + index, "Item $index", 0) })
        assertEquals(1, adapter.observerCount)

        val flowStates = mutableListOf<ViewportState>()
        val job = scope.launch { list.viewportStates().collect(flowStates::add) }
        val listenerStates = mutableListOf<ViewportState>()
        val viewportListener = OnViewportChangedListener { _, state -> listenerStates += state }
        val checkedEvents = AtomicInteger(0)
        val checkedListener = AbstractAdapterView.OnCheckedItemsChangedListener { checkedEvents.incrementAndGet() }

        list.addOnViewportChangedListener(viewportListener)
        list.isMultiSelectEnabled = true
        list.setOnCheckedItemsChangedListener(checkedListener)
        assertEquals(20, list.scrollByPixels(20))
        measureAndLayout()
        list.setItemChecked(0, true)
        assertTrue(flowStates.isNotEmpty())
        assertTrue(listenerStates.isNotEmpty())
        assertEquals(1, checkedEvents.get())

        val flowCount = flowStates.size
        val listenerCount = listenerStates.size
        job.cancel()
        list.removeOnViewportChangedListener(viewportListener)
        list.setOnCheckedItemsChangedListener(null)

        assertEquals(20, list.scrollByPixels(20))
        measureAndLayout()
        list.setItemChecked(1, true)
        assertEquals(flowCount, flowStates.size)
        assertEquals(listenerCount, listenerStates.size)
        assertEquals(1, checkedEvents.get())

        list.adapter = null
        assertEquals(0, adapter.observerCount)
    }

    @Test
    fun sectionedHeadersAndEditableAsyncBodyCoordinatePayloadsSelectionAndAnchors() {
        val pinnedHeader = HeaderAdapter(1_000L, "Pinned")
        val body1 = EditableKotlinAdapter(worker)
        val archiveHeader = HeaderAdapter(2_000L, "Archive")
        val body2 = EditableKotlinAdapter(worker)

        val sections =
            SectionAdapter(4, SectionAdapter.StableIdMode.SHARED, SectionAdapter.ViewTypeMode.ISOLATED).apply {
                insertSection(0, pinnedHeader)
                insertSection(1, body1)
                insertSection(2, archiveHeader)
                insertSection(3, body2)
            }
        list.adapter = sections
        commitList(body1, List(3) { index -> KotlinRow(10L + index, "Pin ${index + 1}", index + 1) })
        commitList(body2, List(6) { index -> KotlinRow(20L + index, "Arc ${index + 1}", index + 1) })

        assertEquals(11, sections.count)
        assertNotEquals(sections.getItemViewType(0), sections.getItemViewType(1))
        assertEquals(4, sections.positionForStableId(2_000L))
        assertEquals(6, sections.positionForStableId(21L))

        pinnedHeader.bindCount = 0
        body1.resetCounters()
        commit(
            body1,
            KotlinRow(10L, "Pin 1", 1),
            KotlinRow(11L, "Pin 2", 42),
            KotlinRow(12L, "Pin 3", 3),
        )
        assertEquals(listOf(11L), body1.partialBindIds)
        assertTrue(body1.fullBindIds.isEmpty())
        assertEquals(0, pinnedHeader.bindCount)

        list.isMultiSelectEnabled = true
        list.setItemChecked(6, true)
        list.scrollToPositionWithOffset(5, -19)
        measureAndLayout()

        commit(
            body1,
            KotlinRow(9L, "Pin 0", 0),
            KotlinRow(10L, "Pin 1", 1),
            KotlinRow(11L, "Pin 2", 42),
            KotlinRow(12L, "Pin 3", 3),
        )
        assertEquals(5, sections.positionForStableId(2_000L))
        assertEquals(6, sections.positionForStableId(20L))
        assertEquals(7, sections.positionForStableId(21L))
        assertTrue(list.isItemChecked(7))
        assertArrayEquals(longArrayOf(21L), list.checkedItemIds)
        assertEquals(6, list.viewportState.firstVisiblePosition)
        assertEquals(-19, list.viewportState.firstVisibleEdgePixels)
    }

    private fun commit(
        adapter: EditableKotlinAdapter,
        vararg rows: KotlinRow,
    ) = commitList(adapter, rows.toList())

    private fun commitList(
        adapter: EditableKotlinAdapter,
        rows: List<KotlinRow>,
    ) {
        adapter.submitList(rows)
        worker.drain()
        shadowOf(Looper.getMainLooper()).idle()
        measureAndLayout()
    }

    private fun measureAndLayout() {
        val widthSpec = View.MeasureSpec.makeMeasureSpec(HOST_WIDTH, View.MeasureSpec.EXACTLY)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(HOST_HEIGHT, View.MeasureSpec.EXACTLY)
        list.measure(widthSpec, heightSpec)
        list.layout(0, 0, HOST_WIDTH, HOST_HEIGHT)
        shadowOf(Looper.getMainLooper()).idle()
    }
}

private const val HOST_WIDTH = 320
private const val HOST_HEIGHT = 240
private const val ROW_HEIGHT = 60
private const val BADGE_PAYLOAD = "badge"

private class VerticalRecipeList(
    context: Context,
) : ListView<IncrementalAdapter>(context) {
    override fun getAdapterViewInitializer(
        context: Context,
        attributeSet: AttributeSet?,
    ): AdapterViewInitializer<View> {
        val attrs =
            LayoutManagerAttributes(
                false,
                false,
                false,
                1,
                SnapPosition.onScreen,
                true,
                0,
                false,
                false,
                true,
            )
        val manager = AdapterViewManager()
        val layout = ListLayoutManager(this, this, manager, attrs)
        return createAdapterViewInitializer(context, false, manager, layout, true, null, 0)
    }
}

private data class KotlinRow(
    val id: Long,
    val title: String,
    val badge: Int,
)

private class QueueExecutor : Executor {
    private val tasks = ArrayDeque<Runnable>()

    override fun execute(command: Runnable) {
        tasks.addLast(command)
    }

    fun drain() {
        while (tasks.isNotEmpty()) {
            tasks.removeFirst().run()
        }
    }
}

private class EditableKotlinAdapter(
    worker: Executor,
) : AsyncListAdapter<KotlinRow>(worker) {
    val fullBindIds = mutableListOf<Long>()
    val partialBindIds = mutableListOf<Long>()
    var observerCount = 0
        private set

    fun resetCounters() {
        fullBindIds.clear()
        partialBindIds.clear()
    }

    override fun registerDataSetObserver(observer: DataSetObserver) {
        super.registerDataSetObserver(observer)
        observerCount++
    }

    override fun unregisterDataSetObserver(observer: DataSetObserver) {
        super.unregisterDataSetObserver(observer)
        observerCount--
    }

    override fun getStableId(item: KotlinRow): Long = item.id

    override fun areContentsTheSame(
        previous: KotlinRow,
        next: KotlinRow,
    ): Boolean = previous == next

    override fun getChangePayload(
        previous: KotlinRow,
        next: KotlinRow,
    ): Any? = if (previous.title == next.title) BADGE_PAYLOAD else null

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View {
        val entry = getItem(position)
        fullBindIds += entry.id
        val row = convertView ?: View(parent.context)
        row.layoutParams = ViewGroup.LayoutParams(HOST_WIDTH, ROW_HEIGHT)
        row.tag = "${entry.title} #${entry.badge}"
        return row
    }

    override fun getView(
        position: Int,
        view: View,
        parent: ViewGroup,
        payload: Any,
    ): View {
        if (payload != BADGE_PAYLOAD) {
            return getView(position, view, parent)
        }
        val entry = getItem(position)
        partialBindIds += entry.id
        view.tag = "${entry.title} #${entry.badge}"
        return view
    }
}

private class HeaderAdapter(
    private val id: Long,
    private val title: String,
) : BaseAdapter() {
    var bindCount = 0

    override fun getCount(): Int = 1

    override fun hasStableIds(): Boolean = true

    override fun getItem(position: Int): String = title

    override fun getItemId(position: Int): Long = id

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View {
        bindCount++
        val header = convertView ?: View(parent.context)
        header.layoutParams = ViewGroup.LayoutParams(HOST_WIDTH, ROW_HEIGHT)
        header.tag = title
        return header
    }
}
