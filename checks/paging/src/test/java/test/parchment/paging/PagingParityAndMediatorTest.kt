// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.paging

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Adapter
import android.widget.AdapterView
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.core.database.sqlite.transaction
import androidx.paging.ExperimentalPagingApi
import androidx.paging.LoadState
import androidx.paging.LoadType
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingDataEvent
import androidx.paging.PagingDataPresenter
import androidx.paging.PagingSource
import androidx.paging.PagingState
import androidx.paging.RemoteMediator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import mobi.parchment.compose.library.R
import mobi.parchment.widget.adapterview.IncrementalAdapter
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35, 36])
public class PagingParityAndMediatorTest {
    @Test
    public fun sideBySideParityMatchesReferencePresenterAcrossAppendPrependDropAndRefresh() {
        for (placeholders in listOf(true, false)) {
            verifySideBySideParity(placeholders)
        }
    }

    @Test
    public fun appendFailureLeavesLoadedItemsVisibleAndRetryRecoversWithoutResettingScroll() {
        val source = FlakyAppendSource(pageSize = 4, failPage = 2)
        val adapter = ParityPagedAdapter(placeholdersEnabled = false)
        val harness = PagingListHarness(adapter)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val job =
            scope.launch {
                val config =
                    PagingConfig(pageSize = 4, initialLoadSize = 4, prefetchDistance = 1, enablePlaceholders = false)
                Pager(config = config, pagingSourceFactory = { source }).flow.collectLatest { data ->
                    adapter.presenter.collectFrom(data)
                }
            }
        try {
            drainUntil { adapter.count >= 4 }
            // Load page 1 (items 4..7) and scroll to item 3 at signed negative edge -15.
            assertEquals(3L, adapter.presenter[3])
            drainUntil { adapter.count == 8 }
            harness.list.scrollToPositionWithOffset(3, -15)
            harness.layout()
            assertEquals(3, harness.list.viewportState.firstVisiblePosition)
            assertEquals(-15, harness.list.viewportState.firstVisibleEdgePixels)

            // Touch item 7 to trigger page 2 -> append fails while refresh stays healthy & items remain visible.
            assertEquals(7L, adapter.presenter[7])
            drainUntil {
                adapter.presenter.loadStateFlow.value
                    ?.append is LoadState.Error
            }
            val failedStates = checkNotNull(adapter.presenter.loadStateFlow.value)
            assertFalse("Refresh must not fail on append error", failedStates.refresh is LoadState.Error)
            assertTrue(failedStates.append is LoadState.Error)
            assertEquals(8, adapter.count)
            assertEquals(1, source.page0Loads)
            assertEquals(3, harness.list.viewportState.firstVisiblePosition)
            assertEquals(-15, harness.list.viewportState.firstVisibleEdgePixels)

            // Recover append via retry() without re-fetching page 0 or losing scroll anchor.
            source.allowPage2 = true
            adapter.presenter.retry()
            drainUntil { adapter.count == 12 }
            assertEquals(1, source.page0Loads)
            assertEquals(3, harness.list.viewportState.firstVisiblePosition)
            assertEquals(-15, harness.list.viewportState.firstVisibleEdgePixels)
        } finally {
            job.cancel()
            scope.cancel()
            harness.close()
        }
    }

    @OptIn(ExperimentalPagingApi::class)
    @Test
    public fun sqliteRemoteMediatorCachesOfflineServesCachedAndRecoversOnReconnect() {
        val context = RuntimeEnvironment.getApplication()
        val dbName = "e05_mediator_${System.nanoTime()}.db"
        deleteDb(context, dbName)
        val db = FeedCacheDb(context, dbName)
        val remote = FakeRemoteFeed(pageSize = 4, totalPages = 3)
        val adapter = FeedRecordAdapter()
        val harness = PagingListHarness(adapter)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val mediator = FeedRemoteMediator(db, remote)
        val job =
            scope.launch {
                val config =
                    PagingConfig(pageSize = 4, initialLoadSize = 4, prefetchDistance = 1, enablePlaceholders = false)
                Pager(
                    config = config,
                    remoteMediator = mediator,
                    pagingSourceFactory = { db.pagingSource() },
                ).flow.collectLatest { data -> adapter.presenter.collectFrom(data) }
            }
        try {
            drainUntil { adapter.count >= 4 }
            assertEquals("v1-0", adapter.presenter.peek(0)?.label)

            // Go offline and refresh: mediator surfaces error while SQLite cache stays visible.
            remote.online = false
            adapter.presenter.refresh()
            drainUntil {
                adapter.presenter.loadStateFlow.value
                    ?.mediator
                    ?.refresh is LoadState.Error
            }
            assertTrue("Cached SQLite rows must stay visible offline", adapter.count >= 4)
            assertEquals("v1-0", adapter.presenter.peek(0)?.label)

            // Reconnect with revision v2 and retry: SQLite cache refreshes cleanly.
            remote.online = true
            remote.revision = "v2"
            adapter.presenter.retry()
            drainUntil { adapter.presenter.peek(0)?.label == "v2-0" }
            assertFalse(
                adapter.presenter.loadStateFlow.value
                    ?.mediator
                    ?.refresh is LoadState.Error,
            )
        } finally {
            job.cancel()
            scope.cancel()
            harness.close()
            db.close()
            deleteDb(context, dbName)
        }
    }

    @OptIn(ExperimentalPagingApi::class)
    @Test
    public fun processLossClosesDbAndPresenterThenReopensAndRestoresSavedScrollAnchor() {
        val context = RuntimeEnvironment.getApplication()
        val dbName = "e05_process_loss_${System.nanoTime()}.db"
        deleteDb(context, dbName)
        val savedBundle = runSessionAndSaveAnchor(context, dbName)

        // Session 2: fresh SQLite handle, offline remote, fresh presenter + ListView restored from saved Bundle.
        val reopenedDb = FeedCacheDb(context, dbName)
        val reopenedRemote = FakeRemoteFeed(pageSize = 6, totalPages = 4).apply { online = false }
        val restoredAdapter = FeedRecordAdapter()
        val restoredStore = ShelfStateStore().apply { restoreState(savedBundle) }
        val harness = PagingListHarness(restoredAdapter)
        restoredStore.bind(77L, harness.list, restoredAdapter)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val job =
            scope.launch {
                Pager(
                    config =
                        PagingConfig(
                            pageSize = 6,
                            initialLoadSize = 12,
                            prefetchDistance = 1,
                            enablePlaceholders = false,
                        ),
                    remoteMediator = FeedRemoteMediator(reopenedDb, reopenedRemote, skipInitialRefresh = true),
                    pagingSourceFactory = { reopenedDb.pagingSource() },
                ).flow.collectLatest { data -> restoredAdapter.presenter.collectFrom(data) }
            }
        try {
            drainUntil { restoredAdapter.count == 12 }
            harness.layout()
            assertEquals(5, harness.list.viewportState.firstVisiblePosition)
            assertEquals(5L, restoredAdapter.getItemId(5))
            assertEquals(-22, harness.list.viewportState.firstVisibleEdgePixels)
            assertTrue("Offline restore must not hit remote", reopenedRemote.fetchedPages.isEmpty())
            assertEquals(2, reopenedDb.readNextPage())

            // Reconnect after process death and trigger APPEND: must fetch persisted page 2, NOT re-fetch page 0.
            reopenedRemote.online = true
            assertEquals(11L, restoredAdapter.presenter[11]?.id)
            drainUntil { reopenedDb.readNextPage() == 3 }
            // After SQLite invalidation reloads the initial 12-item window, scrolling near the tail loads page 2.
            harness.list.scrollToPositionWithOffset(10, 0)
            harness.layout()
            drainUntil { restoredAdapter.count == 18 }
            assertEquals(listOf(2), reopenedRemote.fetchedPages.toList())
            assertEquals(12L, restoredAdapter.presenter.peek(12)?.id)
            assertEquals("v1-12", restoredAdapter.presenter.peek(12)?.label)
            assertEquals(17L, restoredAdapter.presenter.peek(17)?.id)
            assertEquals(3, reopenedDb.readNextPage())
        } finally {
            job.cancel()
            scope.cancel()
            harness.close()
            reopenedDb.close()
            deleteDb(context, dbName)
        }
    }

    @OptIn(ExperimentalPagingApi::class)
    private fun runSessionAndSaveAnchor(
        context: Context,
        dbName: String,
    ): Bundle {
        val db = FeedCacheDb(context, dbName)
        val remote = FakeRemoteFeed(pageSize = 6, totalPages = 4)
        val adapter = FeedRecordAdapter()
        val store = ShelfStateStore()
        val harness = PagingListHarness(adapter)
        store.bind(77L, harness.list, adapter)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val job =
            scope.launch {
                Pager(
                    config =
                        PagingConfig(
                            pageSize = 6,
                            initialLoadSize = 6,
                            prefetchDistance = 1,
                            enablePlaceholders = false,
                        ),
                    remoteMediator = FeedRemoteMediator(db, remote),
                    pagingSourceFactory = { db.pagingSource() },
                ).flow.collectLatest { data -> adapter.presenter.collectFrom(data) }
            }
        return try {
            drainUntil { adapter.count >= 6 }
            assertEquals(5L, adapter.presenter[5]?.id)
            drainUntil { adapter.count == 12 }
            harness.layout()
            harness.list.scrollToPositionWithOffset(5, -22)
            harness.layout()
            assertEquals(5, harness.list.viewportState.firstVisiblePosition)
            assertEquals(-22, harness.list.viewportState.firstVisibleEdgePixels)
            assertEquals(listOf(0, 1), remote.fetchedPages.toList())
            assertEquals(2, db.readNextPage())
            store.saveState()
        } finally {
            job.cancel()
            scope.cancel()
            harness.close()
            db.close()
        }
    }

    private fun verifySideBySideParity(placeholders: Boolean) {
        val config =
            PagingConfig(
                pageSize = 3,
                initialLoadSize = 3,
                prefetchDistance = 1,
                enablePlaceholders = placeholders,
                maxSize = 9,
            )
        val adapter = ParityPagedAdapter(placeholdersEnabled = placeholders, triggerLoadOnBind = false)
        val reference = ReferencePagingPresenter<Long>()
        val harness = PagingListHarness(adapter)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val pagerA = Pager(config, initialKey = 3) { DeterministicPageSource(totalItems = 18, pageSize = 3) }.flow
        val pagerB = Pager(config, initialKey = 3) { DeterministicPageSource(totalItems = 18, pageSize = 3) }.flow
        val jobA = scope.launch { pagerA.collectLatest { adapter.presenter.collectFrom(it) } }
        val jobB = scope.launch { pagerB.collectLatest { reference.collectFrom(it) } }
        try {
            drainUntil { adapter.count > 0 && reference.size == adapter.count }
            harness.layout()
            assertParity(adapter, reference, placeholders)

            // Trigger prepend from initialKey = 3 -> page 2.
            val firstLoaded = adapter.snapshotItems().indexOfFirst { it != null }
            assertTrue(firstLoaded >= 0)
            touchBoth(adapter, reference, firstLoaded)
            drainUntil { adapter.loadedCount() >= 6 && reference.loadedCount() >= 6 }
            harness.layout()
            assertParity(adapter, reference, placeholders)

            // Trigger successive appends to fill maxSize and trigger DropPrepend.
            repeat(3) {
                val lastLoaded = adapter.snapshotItems().indexOfLast { it != null }
                touchBoth(adapter, reference, lastLoaded)
                drainUntil { adapter.snapshotItems() == reference.snapshotItems() }
                harness.layout()
                assertParity(adapter, reference, placeholders)
            }

            // Trigger prepends back toward head to exercise DropAppend.
            repeat(3) {
                val headLoaded = adapter.snapshotItems().indexOfFirst { it != null }
                touchBoth(adapter, reference, headLoaded)
                drainUntil { adapter.snapshotItems() == reference.snapshotItems() }
                harness.layout()
                assertParity(adapter, reference, placeholders)
            }

            // Refresh both and confirm parity resets identically.
            adapter.presenter.refresh()
            reference.refresh()
            drainUntil { adapter.snapshotItems() == reference.snapshotItems() && adapter.loadedCount() == 3 }
            harness.layout()
            assertParity(adapter, reference, placeholders)
            assertTrue("Expected Refresh event", reference.seenEvents.contains("Refresh"))
            assertTrue("Expected Prepend event", reference.seenEvents.contains("Prepend"))
            assertTrue("Expected Append event", reference.seenEvents.contains("Append"))
            assertTrue("Expected DropPrepend event", reference.seenEvents.contains("DropPrepend"))
            assertTrue("Expected DropAppend event", reference.seenEvents.contains("DropAppend"))
        } finally {
            jobA.cancel()
            jobB.cancel()
            scope.cancel()
            harness.close()
        }
    }

    private fun touchBoth(
        adapter: ParityPagedAdapter,
        reference: ReferencePagingPresenter<Long>,
        index: Int,
    ) {
        val a = adapter.presenter[index]
        val b = reference[index]
        assertEquals(b, a)
    }

    private fun assertParity(
        adapter: ParityPagedAdapter,
        reference: ReferencePagingPresenter<Long>,
        placeholders: Boolean,
    ) {
        assertEquals(reference.size, adapter.count)
        val actual = adapter.snapshotItems()
        val expected = reference.snapshotItems()
        assertEquals(expected, actual)
        assertEquals(!placeholders, adapter.hasStableIds())
        for (index in actual.indices) {
            if (actual[index] == null) {
                assertEquals(
                    "Unloaded placeholder slot $index must never invent a stable ID",
                    AdapterView.INVALID_ROW_ID,
                    adapter.getItemId(index),
                )
                assertFalse("Placeholder slot $index must be disabled", adapter.isEnabled(index))
            } else {
                assertEquals(actual[index], adapter.getItemId(index))
                assertTrue("Loaded slot $index must be enabled", adapter.isEnabled(index))
            }
        }
    }

    private fun drainUntil(predicate: () -> Boolean) {
        val looper = shadowOf(Looper.getMainLooper())
        repeat(80) {
            looper.idleFor(25L, TimeUnit.MILLISECONDS)
            if (predicate()) return
        }
        assertTrue("Condition did not settle within drain budget", predicate())
    }
}

private class ParityPagedAdapter(
    private val placeholdersEnabled: Boolean,
    private val triggerLoadOnBind: Boolean = true,
) : IncrementalAdapter() {
    val presenter = ParchmentPagingPresenter<Long>(this)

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
        val item = if (triggerLoadOnBind) presenter[position] else presenter.peek(position)
        row.bind(item)
        return row
    }

    fun snapshotItems(): List<Long?> = List(count) { index -> presenter.peek(index) }

    fun loadedCount(): Int = snapshotItems().count { it != null }
}

private class ReferencePagingPresenter<T : Any> : PagingDataPresenter<T>() {
    val seenEvents = mutableSetOf<String>()

    override suspend fun presentPagingDataEvent(event: PagingDataEvent<T>) {
        seenEvents += event::class.simpleName.orEmpty()
    }

    fun snapshotItems(): List<T?> = List(size) { index -> peek(index) }

    fun loadedCount(): Int = snapshotItems().count { it != null }
}

private class DeterministicPageSource(
    private val totalItems: Int,
    private val pageSize: Int,
) : PagingSource<Int, Long>() {
    override fun getRefreshKey(state: PagingState<Int, Long>): Int? = null

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, Long> {
        val page = params.key ?: 0
        val start = page * pageSize
        if (start >= totalItems) return LoadResult.Page(emptyList(), prevKey = null, nextKey = null)
        val end = minOf(start + pageSize, totalItems)
        val items = (start until end).map { it.toLong() }
        val prevKey = if (page > 0) page - 1 else null
        val nextKey = if (end < totalItems) page + 1 else null
        return LoadResult.Page(
            data = items,
            prevKey = prevKey,
            nextKey = nextKey,
            itemsBefore = start,
            itemsAfter = totalItems - end,
        )
    }
}

private class FlakyAppendSource(
    private val pageSize: Int,
    private val failPage: Int,
) : PagingSource<Int, Long>() {
    var page0Loads = 0
        private set
    var allowPage2 = false

    override fun getRefreshKey(state: PagingState<Int, Long>): Int? = null

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, Long> {
        val page = params.key ?: 0
        if (page == 0) page0Loads++
        if (page == failPage && !allowPage2) return LoadResult.Error(IOException("Transient append failure"))
        val start = page * pageSize
        val items = (start until start + pageSize).map { it.toLong() }
        return LoadResult.Page(
            data = items,
            prevKey = if (page > 0) page - 1 else null,
            nextKey = if (page < 3) page + 1 else null,
        )
    }
}

private data class FeedRecord(
    val id: Long,
    val label: String,
)

private class FeedRecordAdapter : IncrementalAdapter() {
    val presenter = ParchmentPagingPresenter<FeedRecord>(this)

    override fun getCount(): Int = presenter.size

    override fun getItem(position: Int): FeedRecord? = presenter.peek(position)

    override fun getItemId(position: Int): Long = presenter.peek(position)?.id ?: AdapterView.INVALID_ROW_ID

    override fun hasStableIds(): Boolean = true

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View {
        val row = convertView as? PagedRowView ?: PagedRowView(parent.context)
        row.bind(presenter[position]?.id)
        return row
    }
}

private class FakeRemoteFeed(
    private val pageSize: Int,
    private val totalPages: Int,
) {
    var online = true
    var revision = "v1"
    val fetchedPages = CopyOnWriteArrayList<Int>()

    fun fetchPage(page: Int): List<FeedRecord> {
        if (!online) throw IOException("Offline")
        val recorded = fetchedPages.add(page)
        check(recorded)
        if (page >= totalPages) return emptyList()
        val start = page * pageSize
        return List(pageSize) { offset ->
            val id = (start + offset).toLong()
            FeedRecord(id, "$revision-$id")
        }
    }
}

private const val REMOTE_KEY_SINGLETON_ID = 1

private class FeedCacheDb(
    context: Context,
    name: String,
) : SQLiteOpenHelper(context, name, null, 1) {
    private val activeSources = CopyOnWriteArrayList<PagingSource<Int, FeedRecord>>()

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE feed_items (id INTEGER PRIMARY KEY, label TEXT NOT NULL)")
        db.execSQL("CREATE TABLE remote_keys (key_id INTEGER PRIMARY KEY, next_page INTEGER)")
    }

    override fun onUpgrade(
        db: SQLiteDatabase,
        oldVersion: Int,
        newVersion: Int,
    ) = Unit

    fun replaceAll(
        records: List<FeedRecord>,
        nextPage: Int?,
    ) {
        writableDatabase.transaction {
            val removed = delete("feed_items", null, null)
            check(removed >= 0)
            insertRecords(this, records)
            writeNextPage(this, nextPage)
        }
        invalidateSources()
    }

    fun appendAll(
        records: List<FeedRecord>,
        nextPage: Int?,
    ) {
        writableDatabase.transaction {
            insertRecords(this, records)
            writeNextPage(this, nextPage)
        }
        invalidateSources()
    }

    fun setNextPage(nextPage: Int?) {
        writableDatabase.transaction {
            writeNextPage(this, nextPage)
        }
    }

    fun readNextPage(): Int? =
        readableDatabase
            .rawQuery(
                "SELECT next_page FROM remote_keys WHERE key_id = ?",
                arrayOf(REMOTE_KEY_SINGLETON_ID.toString()),
            ).use { cursor ->
                if (!cursor.moveToFirst() || cursor.isNull(0)) null else cursor.getInt(0)
            }

    fun readPage(
        offset: Int,
        limit: Int,
    ): List<FeedRecord> {
        val rows = mutableListOf<FeedRecord>()
        readableDatabase
            .rawQuery(
                "SELECT id, label FROM feed_items ORDER BY id ASC LIMIT ? OFFSET ?",
                arrayOf(limit.toString(), offset.toString()),
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    rows += FeedRecord(cursor.getLong(0), cursor.getString(1))
                }
            }
        return rows
    }

    fun pagingSource(): PagingSource<Int, FeedRecord> {
        val source = SqliteFeedPagingSource(this)
        activeSources += source
        return source
    }

    private fun insertRecords(
        db: SQLiteDatabase,
        records: List<FeedRecord>,
    ) {
        for (record in records) {
            val values =
                ContentValues().apply {
                    put("id", record.id)
                    put("label", record.label)
                }
            val rowId = db.insertWithOnConflict("feed_items", null, values, SQLiteDatabase.CONFLICT_REPLACE)
            check(rowId >= 0L)
        }
    }

    private fun writeNextPage(
        db: SQLiteDatabase,
        nextPage: Int?,
    ) {
        val values =
            ContentValues().apply {
                put("key_id", REMOTE_KEY_SINGLETON_ID)
                if (nextPage == null) {
                    putNull("next_page")
                } else {
                    put("next_page", nextPage)
                }
            }
        val rowId = db.insertWithOnConflict("remote_keys", null, values, SQLiteDatabase.CONFLICT_REPLACE)
        check(rowId >= 0L)
    }

    private fun invalidateSources() {
        val snapshot = activeSources.toList()
        if (snapshot.isEmpty()) return
        if (activeSources.removeAll(snapshot)) {
            for (source in snapshot) source.invalidate()
        }
    }
}

private class SqliteFeedPagingSource(
    private val db: FeedCacheDb,
) : PagingSource<Int, FeedRecord>() {
    override fun getRefreshKey(state: PagingState<Int, FeedRecord>): Int? = null

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, FeedRecord> {
        val offset = params.key ?: 0
        val rows = db.readPage(offset, params.loadSize)
        return LoadResult.Page(
            data = rows,
            prevKey = if (offset > 0) (offset - params.loadSize).coerceAtLeast(0) else null,
            nextKey = if (rows.size == params.loadSize) offset + rows.size else null,
        )
    }
}

@OptIn(ExperimentalPagingApi::class)
private class FeedRemoteMediator(
    private val db: FeedCacheDb,
    private val remote: FakeRemoteFeed,
    private val skipInitialRefresh: Boolean = false,
) : RemoteMediator<Int, FeedRecord>() {
    override suspend fun initialize(): InitializeAction =
        if (skipInitialRefresh) InitializeAction.SKIP_INITIAL_REFRESH else InitializeAction.LAUNCH_INITIAL_REFRESH

    override suspend fun load(
        loadType: LoadType,
        state: PagingState<Int, FeedRecord>,
    ): MediatorResult =
        try {
            when (loadType) {
                LoadType.PREPEND -> MediatorResult.Success(endOfPaginationReached = true)
                LoadType.REFRESH -> {
                    val items = remote.fetchPage(0)
                    val nextPage = if (items.isEmpty()) null else 1
                    db.replaceAll(items, nextPage)
                    MediatorResult.Success(endOfPaginationReached = items.isEmpty())
                }
                LoadType.APPEND -> {
                    val pageToLoad =
                        db.readNextPage()
                            ?: return MediatorResult.Success(endOfPaginationReached = true)
                    val items = remote.fetchPage(pageToLoad)
                    if (items.isNotEmpty()) {
                        db.appendAll(items, pageToLoad + 1)
                    } else {
                        db.setNextPage(null)
                    }
                    MediatorResult.Success(endOfPaginationReached = items.isEmpty())
                }
            }
        } catch (error: IOException) {
            MediatorResult.Error(error)
        }
}

private fun deleteDb(
    context: Context,
    name: String,
) {
    val deleted = context.deleteDatabase(name)
    if (!deleted) return
}

private class PagingListHarness(
    adapter: IncrementalAdapter,
) {
    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val root = FrameLayout(controller.get())
    val list: ListView<Adapter>

    init {
        controller.get().setContentView(root)
        list =
            View
                .inflate(controller.get(), R.layout.parchment_compose_list, null)
                .findViewById(R.id.parchment_compose_list)
        list.setItemViewCacheSize(0)
        list.setItemPrefetchEnabled(false)
        list.adapter = adapter
        root.addView(list, FrameLayout.LayoutParams(HARNESS_LIST_WIDTH, HARNESS_LIST_HEIGHT))
        layout()
    }

    fun layout() {
        val widthSpec = View.MeasureSpec.makeMeasureSpec(HARNESS_LIST_WIDTH, View.MeasureSpec.EXACTLY)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(HARNESS_LIST_HEIGHT, View.MeasureSpec.EXACTLY)
        list.measure(widthSpec, heightSpec)
        list.layout(0, 0, HARNESS_LIST_WIDTH, HARNESS_LIST_HEIGHT)
    }

    fun close() {
        list.adapter = null
        controller.close()
        shadowOf(Looper.getMainLooper()).idle()
    }
}
