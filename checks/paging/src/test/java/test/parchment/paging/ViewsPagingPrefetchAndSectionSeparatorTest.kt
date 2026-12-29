// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.paging

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingDataEvent
import androidx.paging.PagingSource.LoadParams
import androidx.paging.PagingSource.LoadResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import mobi.parchment.widget.adapterview.OnPrependAnchorListener
import mobi.parchment.widget.adapterview.OnWorkingRangeListener
import mobi.parchment.widget.adapterview.PrependAnchorPolicy
import mobi.parchment.widget.adapterview.SectionAdapter
import mobi.parchment.widget.adapterview.WorkingRangeSnapshot
import mobi.parchment.widget.adapterview.WorkingRangeTier
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35, 36], qualifiers = "w360dp-h800dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
internal class ViewsPagingPrefetchAndSectionSeparatorTest {
    private val host = PagingHostHarness()

    @After
    fun tearDown() {
        host.close()
    }

    @Test
    fun enabledItemPrefetchAndWorkingRangeTrackerStaySynchronizedAcrossPagingAppend() {
        val allowAppend = CompletableDeferred<Unit>()
        val pager =
            Pager(
                PagingConfig(pageSize = 6, initialLoadSize = 6, prefetchDistance = 2, enablePlaceholders = false),
            ) {
                ScriptedPagingSource { params ->
                    when (params) {
                        is LoadParams.Refresh -> sequentialPage(0, 6, totalCount = 18, enablePlaceholders = false)
                        is LoadParams.Append -> {
                            allowAppend.await()
                            sequentialPage(params.key, 6, totalCount = 18, enablePlaceholders = false)
                        }
                        is LoadParams.Prepend -> LoadResult.Page(emptyList(), null, null)
                    }
                }
            }
        host.list.setItemPrefetchEnabled(true)
        val entered = ArrayList<Int>()
        val subscription =
            host.list.observeWorkingRange(
                object : OnWorkingRangeListener {
                    override fun onWorkingRangeChanged(
                        view: View,
                        snapshot: WorkingRangeSnapshot,
                    ) = Unit

                    override fun onItemEnteredRange(
                        position: Int,
                        tier: WorkingRangeTier,
                    ) {
                        entered.add(position)
                    }
                },
            )
        subscription.use {
            host.collect(pager)
            host.await("initial page with prefetch") { host.adapter.count == 6 }
            assertTrue(
                "Expected visible keys to include 0..3 with prefetch enabled, got ${host.visibleItemKeys()}",
                host.visibleItemKeys().containsAll(listOf(0L, 1L, 2L, 3L)),
            )

            allowAppend.complete(Unit)
            // Scroll forward naturally so viewport + working range enter the end of page 0 and trigger append.
            host.list.scrollToPositionWithOffset(2, 0)
            host.layoutList()
            host.await("appended page via natural scroll") { host.adapter.count >= 12 }
            assertTrue("Expected WorkingRangeTracker to observe entered positions", entered.isNotEmpty())
            assertEquals(host.adapter.presenter.size, host.adapter.count)
        }
    }

    @Test
    fun sectionAdapterWithStaticHeaderSectionAndPagedBodyStaysSynchronizedAcrossAppendPrependAndRefresh() {
        val allowAppend = CompletableDeferred<Unit>()
        val allowPrepend = CompletableDeferred<Unit>()
        val pager =
            Pager(
                PagingConfig(pageSize = 4, initialLoadSize = 4, prefetchDistance = 1, enablePlaceholders = false),
                initialKey = 4,
            ) {
                ScriptedPagingSource { params ->
                    when (params) {
                        is LoadParams.Refresh ->
                            LoadResult.Page(listOf(4L, 5L, 6L, 7L), prevKey = 0, nextKey = 8)
                        is LoadParams.Append -> {
                            allowAppend.await()
                            LoadResult.Page(listOf(8L, 9L, 10L, 11L), prevKey = 4, nextKey = null)
                        }
                        is LoadParams.Prepend -> {
                            allowPrepend.await()
                            LoadResult.Page(listOf(0L, 1L, 2L, 3L), prevKey = null, nextKey = 4)
                        }
                    }
                }
            }

        val headerAdapter = StaticHeaderSectionAdapter(listOf(1_000L))
        val sectioned = SectionAdapter(2, SectionAdapter.StableIdMode.ISOLATED, SectionAdapter.ViewTypeMode.ISOLATED)
        sectioned.insertSection(0, headerAdapter, 1)
        sectioned.insertSection(1, host.adapter, 2)
        host.list.adapter = sectioned
        host.layoutList()

        host.collect(pager)
        host.await("initial sectioned page") { host.adapter.count == 4 && sectioned.count == 5 }
        assertEquals(1_000L, (host.list.getChildAt(0) as PagedRowView).itemKey)
        assertEquals(4L, (host.list.getChildAt(1) as PagedRowView).itemKey)

        allowAppend.complete(Unit)
        host.adapter.presenter[3]
        host.await("sectioned append") { host.adapter.count == 8 && sectioned.count == 9 }

        allowPrepend.complete(Unit)
        host.adapter.presenter[0]
        host.await("sectioned prepend") { host.adapter.count == 12 && sectioned.count == 13 }
        assertEquals(1_000L, (host.list.getChildAt(0) as PagedRowView).itemKey)
        assertEquals(host.adapter.presenter.size + 1, sectioned.count)
    }

    @Test
    fun dropPrependNeverTriggersFalsePositiveOnPrependAnchorListener() {
        val prepended = ArrayList<Pair<Int, Int>>()
        host.list.prependAnchorPolicy = PrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR
        host.list.setOnPrependAnchorListener(
            OnPrependAnchorListener { count, firstNewPosition ->
                prepended.add(count to firstNewPosition)
            },
        )
        val pager =
            sequentialPager(
                totalCount = 24,
                pageSize = 4,
                enablePlaceholders = true,
                maxSize = 12,
            )
        host.collect(pager, placeholdersEnabled = true)
        host.await("initial placeholder load") { host.adapter.count == 24 && host.adapter.presenter.peek(3) == 3L }
        prepended.clear()

        for (target in intArrayOf(4, 8, 12)) {
            host.list.scrollToPositionWithOffset(target, 0)
            host.await("loaded page $target") { host.visibleItemKeys().first() == target.toLong() }
        }
        assertTrue("Real DropPrepend must not trigger OnPrependAnchorListener, saw $prepended", prepended.isEmpty())

        // Verify non-placeholder DropPrepend eviction via real Pager(maxSize = 12) as well.
        val noPlaceholderPager =
            sequentialPager(
                totalCount = 24,
                pageSize = 4,
                enablePlaceholders = false,
                maxSize = 12,
            )
        host.collect(noPlaceholderPager, placeholdersEnabled = false)
        host.await("non-placeholder initial load") { host.adapter.count >= 4 && host.adapter.presenter.peek(0) == 0L }
        prepended.clear()
        for (expectedLastKey in longArrayOf(7L, 11L, 15L)) {
            val tailIndex = (host.adapter.count - 1).coerceAtLeast(0)
            host.list.scrollToPositionWithOffset(tailIndex, 0)
            host.layoutList()
            host.await("non-placeholder append to key $expectedLastKey") {
                (host.adapter.snapshotItems().lastOrNull() ?: -1L) >= expectedLastKey
            }
        }
        host.await("non-placeholder DropPrepend evicted leading page") {
            (host.adapter.presenter.peek(0) ?: 0L) > 0L
        }
        assertTrue(
            "Non-placeholder DropPrepend must not trigger OnPrependAnchorListener, saw $prepended",
            prepended.isEmpty(),
        )
    }

    @Test
    fun dropPrependPositiveDeltaNeverEmitsRangeInsertAtZero() {
        val recorder = RecordingObserver()
        val adapter = SyntheticCountAdapter(currentCount = 8)
        val presenter = SyntheticDropPresenter(adapter, recorder)
        val job =
            host.scope.launch {
                presenter.collectFrom(PagingData.from(List(8) { it.toLong() }))
            }
        host.await("synthetic presenter seeded") { presenter.size == 8 }
        recorder.clear()
        adapter.setCount(11)
        presenter.presentDropPrependCounts(
            dropCount = 2,
            newPlaceholdersBefore = 5,
            oldPlaceholdersBefore = 0,
        )
        job.cancel()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(
            "DropPrepend must never emit range insert at index 0, events=${recorder.events}",
            recorder.events.none { it is AdapterEvent.Inserted && it.start == 0 },
        )
    }
}

private class StaticHeaderSectionAdapter(
    private val headerIds: List<Long>,
) : BaseAdapter() {
    override fun getCount(): Int = headerIds.size

    override fun getItem(position: Int): Long = headerIds[position]

    override fun getItemId(position: Int): Long = headerIds[position]

    override fun hasStableIds(): Boolean = true

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View {
        val row = convertView as? PagedRowView ?: PagedRowView(parent.context)
        row.bind(headerIds[position])
        return row
    }
}

private class SyntheticCountAdapter(
    private var currentCount: Int,
) : mobi.parchment.widget.adapterview.IncrementalAdapter() {
    override fun getCount(): Int = currentCount

    override fun getItem(position: Int): Any = position

    override fun getItemId(position: Int): Long = position.toLong()

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View = convertView ?: View(parent.context)

    fun setCount(next: Int) {
        currentCount = next
    }
}

private class SyntheticDropPresenter(
    private val countAdapter: SyntheticCountAdapter,
    observer: DispatchObserver,
) : ParchmentPagingPresenter<Long>(countAdapter, observer) {
    override suspend fun presentPagingDataEvent(event: PagingDataEvent<Long>) {
        countAdapter.setCount(size)
        super.presentPagingDataEvent(event)
    }
}
