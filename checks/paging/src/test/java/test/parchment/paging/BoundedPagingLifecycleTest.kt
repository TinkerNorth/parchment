// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.paging

import android.widget.AdapterView
import androidx.core.view.isNotEmpty
import androidx.paging.LoadState
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingSource
import androidx.paging.PagingSource.LoadParams
import androidx.paging.PagingSource.LoadResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35, 36], qualifiers = "w360dp-h800dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
internal class BoundedPagingLifecycleTest {
    private val host = PagingHostHarness()

    @After
    fun tearDown() {
        host.close()
    }

    @Test
    fun boundedMaxSizeWithPlaceholdersEvictsAndReloadsBothDirectionsWhileKeepingAnchor() {
        val pager =
            sequentialPager(
                totalCount = 24,
                pageSize = 4,
                enablePlaceholders = true,
                maxSize = 12,
            )
        host.collect(pager, placeholdersEnabled = true)
        host.await("initial bounded page") { host.adapter.count == 24 && host.visibleItemKeys().first() == 0L }
        assertFalse(host.adapter.hasStableIds())
        assertEquals(AdapterView.INVALID_ROW_ID, host.adapter.getItemId(20))
        host.adapter.recorder.clear()

        for (target in listOf(4, 8, 12, 16)) {
            host.list.scrollToPositionWithOffset(target, 0)
            host.await("scrolled forward to $target") { host.visibleItemKeys().first() == target.toLong() }
        }
        assertNull("Leading page evicted to placeholder", host.adapter.presenter.peek(0))
        assertEquals(16L, host.visibleItemKeys().first())
        assertTrue(
            host.adapter.recorder.events
                .none { it == AdapterEvent.DataSetChanged },
        )

        host.list.setSelection(17)
        host.layoutList()
        assertEquals(17L, host.list.selectedItemId)

        for (target in listOf(12, 8, 4, 0)) {
            host.list.scrollToPositionWithOffset(target, 0)
            host.await("scrolled back to $target") { host.visibleItemKeys().first() == target.toLong() }
        }
        assertEquals(0L, host.adapter.presenter.peek(0))
        assertNull("Trailing page evicted to placeholder", host.adapter.presenter.peek(20))
        assertTrue(
            host.adapter.recorder.events
                .none { it == AdapterEvent.DataSetChanged },
        )
    }

    @Test
    fun boundedMaxSizeWithoutPlaceholdersEvictsAndReloadsBothDirections() {
        val pager =
            sequentialPager(
                totalCount = 24,
                pageSize = 4,
                enablePlaceholders = false,
                maxSize = 12,
            )
        host.collect(pager, placeholdersEnabled = false)
        host.await("initial unpadded page") { host.adapter.count >= 4 }
        assertTrue(host.adapter.hasStableIds())
        host.adapter.recorder.clear()

        var step = 0
        while (step < 12 && (host.adapter.snapshotItems().lastOrNull() ?: 0L) < 19L) {
            host.list.scrollByPixels(HARNESS_ROW_HEIGHT * 3)
            host.await("forward scroll $step") { host.list.isNotEmpty() }
            step++
        }
        assertTrue("Loaded through item 19", (host.adapter.snapshotItems().lastOrNull() ?: -1L) >= 19L)
        assertTrue("Bounded size enforced", host.adapter.count <= 12)
        assertTrue(
            "DropPrepend emitted range remove",
            host.adapter.recorder.events
                .any { it is AdapterEvent.Removed && it.start == 0 },
        )
        assertTrue(
            host.adapter.recorder.events
                .none { it == AdapterEvent.DataSetChanged },
        )

        val anchorBeforePrepend = host.visibleItemKeys().first()
        host.adapter.recorder.clear()
        host.list.scrollToPositionWithOffset(0, 0)
        host.await("reloaded earlier page") {
            host.adapter.recorder.events
                .any { it is AdapterEvent.Inserted }
        }
        assertTrue(
            "Head prepend emitted range insert",
            host.adapter.recorder.events
                .any { it is AdapterEvent.Inserted },
        )
        assertTrue("Bounded size maintained after prepend", host.adapter.count <= 12)
        assertTrue(anchorBeforePrepend != null)
        assertTrue(
            host.adapter.recorder.events
                .none { it == AdapterEvent.DataSetChanged },
        )
    }

    @Test
    fun refreshAppendAndPrependErrorsRecoverCleanlyViaRetry() {
        val pager = errorOncePager()
        host.collect(pager, placeholdersEnabled = true)
        host.await("refresh error") {
            host.adapter.presenter.loadStateFlow.value
                ?.refresh is LoadState.Error
        }
        assertEquals(0, host.adapter.count)

        host.adapter.presenter.retry()
        host.await("middle page loaded and prepend error observed") {
            host.adapter.count == 12 &&
                host.adapter.presenter.peek(4) == 4L &&
                host.adapter.presenter.loadStateFlow.value
                    ?.prepend is LoadState.Error
        }
        host.adapter.presenter.retry()
        host.await("prepend recovered") { host.adapter.presenter.peek(0) == 0L }

        host.list.scrollToPositionWithOffset(7, 0)
        host.await("append error") {
            host.adapter.presenter.loadStateFlow.value
                ?.append is LoadState.Error
        }
        host.adapter.presenter.retry()
        host.await("append recovered") { host.adapter.presenter.peek(11) == 11L }
        assertEquals(List<Long?>(12) { it.toLong() }, host.adapter.snapshotItems())
    }

    private fun errorOncePager(): Pager<Int, Long> {
        val failRefresh = AtomicBoolean(true)
        val failAppend = AtomicBoolean(true)
        val failPrepend = AtomicBoolean(true)
        return Pager(
            PagingConfig(pageSize = 4, initialLoadSize = 4, prefetchDistance = 1, enablePlaceholders = true),
            initialKey = 4,
        ) {
            ScriptedPagingSource { params ->
                when (params) {
                    is LoadParams.Refresh ->
                        if (failRefresh.compareAndSet(true, false)) {
                            LoadResult.Error(IllegalStateException("refresh boom"))
                        } else {
                            sequentialPage(4, 4, totalCount = 12, enablePlaceholders = true)
                        }
                    is LoadParams.Append ->
                        if (failAppend.compareAndSet(true, false)) {
                            LoadResult.Error(IllegalStateException("append boom"))
                        } else {
                            sequentialPage(params.key, 4, totalCount = 12, enablePlaceholders = true)
                        }
                    is LoadParams.Prepend ->
                        if (failPrepend.compareAndSet(true, false)) {
                            LoadResult.Error(IllegalStateException("prepend boom"))
                        } else {
                            sequentialPage(params.key, 4, totalCount = 12, enablePlaceholders = true)
                        }
                }
            }
        }
    }

    @Test
    fun rapidInvalidationSupersedesOlderGenerationAndCancellationCleansUp() {
        val generation = AtomicInteger(0)
        val gen1Cancelled = CompletableDeferred<Unit>()
        val gen3Blocked = CompletableDeferred<Unit>()
        val gen3Cancelled = CompletableDeferred<Unit>()
        val sources = mutableListOf<PagingSource<Int, Long>>()

        val pager =
            Pager(PagingConfig(pageSize = 4, initialLoadSize = 4, enablePlaceholders = false)) {
                val current = generation.incrementAndGet()
                ScriptedPagingSource {
                    when (current) {
                        1 -> {
                            try {
                                awaitCancellation()
                            } finally {
                                gen1Cancelled.complete(Unit)
                            }
                        }
                        2 -> LoadResult.Page(listOf(200L, 201L, 202L, 203L), prevKey = null, nextKey = null)
                        else -> {
                            gen3Blocked.complete(Unit)
                            try {
                                awaitCancellation()
                            } finally {
                                gen3Cancelled.complete(Unit)
                            }
                        }
                    }
                }.also { sources.add(it) }
            }

        host.collect(pager)
        host.await("gen 1 started") { sources.size == 1 }
        sources[0].invalidate()
        host.await("gen 2 won and gen 1 cancelled") {
            gen1Cancelled.isCompleted && host.adapter.snapshotItems() == listOf<Long?>(200L, 201L, 202L, 203L)
        }

        host.adapter.presenter.refresh()
        host.await("gen 3 blocked") { gen3Blocked.isCompleted }
        host.cancelCollection()
        host.await("gen 3 cancelled on collection teardown") { gen3Cancelled.isCompleted }
    }
}
