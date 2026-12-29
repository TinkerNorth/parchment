// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.paging

import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Adapter
import android.widget.AdapterView
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingSource
import androidx.paging.PagingState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import mobi.parchment.compose.library.R
import mobi.parchment.widget.adapterview.IncrementalAdapter
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.TimeUnit

internal const val HARNESS_ROW_HEIGHT = 60
internal const val HARNESS_LIST_WIDTH = 300
internal const val HARNESS_LIST_HEIGHT = 240

internal sealed interface AdapterEvent {
    data object DataSetChanged : AdapterEvent

    data class Changed(
        val start: Int,
        val count: Int,
    ) : AdapterEvent

    data class Inserted(
        val start: Int,
        val count: Int,
    ) : AdapterEvent

    data class Removed(
        val start: Int,
        val count: Int,
    ) : AdapterEvent
}

internal class RecordingObserver : ParchmentPagingPresenter.DispatchObserver {
    val events = mutableListOf<AdapterEvent>()

    fun clear() {
        events.clear()
    }

    override fun onDataSetChanged() {
        events.add(AdapterEvent.DataSetChanged)
    }

    override fun onRangeChanged(
        start: Int,
        count: Int,
    ) {
        events.add(AdapterEvent.Changed(start, count))
    }

    override fun onRangeInserted(
        start: Int,
        count: Int,
    ) {
        events.add(AdapterEvent.Inserted(start, count))
    }

    override fun onRangeRemoved(
        start: Int,
        count: Int,
    ) {
        events.add(AdapterEvent.Removed(start, count))
    }
}

internal class PagedItemAdapter(
    var placeholdersEnabled: Boolean = false,
    val recorder: RecordingObserver = RecordingObserver(),
) : IncrementalAdapter() {
    val presenter = ParchmentPagingPresenter<Long>(this, recorder)

    override fun getCount(): Int = presenter.size

    override fun getItem(position: Int): Long? = presenter.peek(position)

    override fun getItemId(position: Int): Long = presenter.peek(position) ?: AdapterView.INVALID_ROW_ID

    override fun hasStableIds(): Boolean = !placeholdersEnabled

    override fun areAllItemsEnabled(): Boolean = !placeholdersEnabled

    override fun isEnabled(position: Int): Boolean = presenter.peek(position) != null

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View {
        val row = convertView as? PagedRowView ?: PagedRowView(parent.context)
        val item = presenter[position]
        row.bind(item)
        return row
    }

    fun snapshotItems(): List<Long?> = List(count) { index -> presenter.peek(index) }
}

internal class PagedRowView(
    context: Context,
) : TextView(context) {
    var itemKey: Long? = null
        private set

    init {
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, HARNESS_ROW_HEIGHT)
    }

    fun bind(key: Long?) {
        itemKey = key
        text = if (key == null) "Placeholder" else "Item $key"
        isEnabled = key != null
    }
}

internal class PagingHostHarness(
    placeholdersEnabled: Boolean = false,
) {
    private val activityController = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val root = FrameLayout(activityController.get())
    val adapter = PagedItemAdapter(placeholdersEnabled = placeholdersEnabled)
    val list: ListView<Adapter>
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var collectorJob: Job? = null

    init {
        activityController.get().setContentView(root)
        list =
            View.inflate(activityController.get(), R.layout.parchment_compose_list, null).findViewById(
                R.id.parchment_compose_list,
            )
        list.setItemViewCacheSize(0)
        list.setItemPrefetchEnabled(false)
        list.adapter = adapter
        root.addView(list, FrameLayout.LayoutParams(HARNESS_LIST_WIDTH, HARNESS_LIST_HEIGHT))
        layoutList()
    }

    fun collect(
        pager: Pager<Int, Long>,
        placeholdersEnabled: Boolean = adapter.placeholdersEnabled,
    ) {
        adapter.placeholdersEnabled = placeholdersEnabled
        collectorJob?.cancel()
        collectorJob = scope.launch { pager.flow.collectLatest(adapter.presenter::collectFrom) }
    }

    fun cancelCollection() {
        collectorJob?.cancel()
        collectorJob = null
    }

    fun layoutList() {
        val widthSpec = View.MeasureSpec.makeMeasureSpec(HARNESS_LIST_WIDTH, View.MeasureSpec.EXACTLY)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(HARNESS_LIST_HEIGHT, View.MeasureSpec.EXACTLY)
        list.measure(widthSpec, heightSpec)
        list.layout(0, 0, HARNESS_LIST_WIDTH, HARNESS_LIST_HEIGHT)
    }

    fun await(
        description: String,
        condition: () -> Boolean,
    ) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8)
        while (System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idleFor(10L, TimeUnit.MILLISECONDS)
            layoutList()
            if (condition()) {
                assertEquals(adapter.presenter.size, adapter.count)
                return
            }
            Thread.sleep(4L)
        }
        fail(
            "Timed out waiting for $description. count=${adapter.count}, " +
                "events=${adapter.recorder.events}, states=${adapter.presenter.loadStateFlow.value}",
        )
    }

    fun visibleItemKeys(): List<Long?> {
        val count = list.childCount
        return List(count) { index -> (list.getChildAt(index) as PagedRowView).itemKey }
    }

    fun close() {
        cancelCollection()
        scope.cancel()
        list.adapter = null
        activityController.close()
        shadowOf(Looper.getMainLooper()).idle()
    }
}

internal class ScriptedPagingSource(
    private val loader: suspend (LoadParams<Int>) -> LoadResult<Int, Long>,
) : PagingSource<Int, Long>() {
    override fun getRefreshKey(state: PagingState<Int, Long>): Int? = null

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, Long> = loader(params)
}

internal fun sequentialPage(
    start: Int,
    pageSize: Int,
    totalCount: Int,
    idOffset: Long = 0L,
    enablePlaceholders: Boolean = true,
): PagingSource.LoadResult.Page<Int, Long> {
    val clampedStart = start.coerceIn(0, totalCount)
    val end = minOf(totalCount, clampedStart + pageSize)
    val data = List(end - clampedStart) { offset -> idOffset + clampedStart + offset }
    val prevKey = if (clampedStart > 0) maxOf(0, clampedStart - pageSize) else null
    val nextKey = if (end < totalCount) end else null
    return PagingSource.LoadResult.Page(
        data = data,
        prevKey = prevKey,
        nextKey = nextKey,
        itemsBefore = if (enablePlaceholders) clampedStart else PagingSource.LoadResult.Page.COUNT_UNDEFINED,
        itemsAfter = if (enablePlaceholders) totalCount - end else PagingSource.LoadResult.Page.COUNT_UNDEFINED,
    )
}

internal fun sequentialPager(
    totalCount: Int,
    pageSize: Int,
    enablePlaceholders: Boolean,
    maxSize: Int = PagingConfig.MAX_SIZE_UNBOUNDED,
): Pager<Int, Long> =
    Pager(
        config =
            PagingConfig(
                pageSize = pageSize,
                initialLoadSize = pageSize,
                prefetchDistance = 1,
                enablePlaceholders = enablePlaceholders,
                maxSize = maxSize,
            ),
        initialKey = 0,
        pagingSourceFactory = {
            ScriptedPagingSource { params ->
                val start = params.key ?: 0
                sequentialPage(start, params.loadSize, totalCount, enablePlaceholders = enablePlaceholders)
            }
        },
    )
