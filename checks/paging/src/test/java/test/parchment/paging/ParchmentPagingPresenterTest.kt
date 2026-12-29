// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.paging

import android.widget.AdapterView
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingSource.LoadParams
import androidx.paging.PagingSource.LoadResult
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35, 36], qualifiers = "w360dp-h800dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
internal class ParchmentPagingPresenterTest {
    private val host = PagingHostHarness()

    @After
    fun tearDown() {
        host.close()
    }

    @Test
    fun appendWithoutPlaceholdersEmitsRangeInsertAndUpdatesList() {
        val allowAppend = CompletableDeferred<Unit>()
        val pager =
            Pager(
                PagingConfig(pageSize = 4, initialLoadSize = 4, prefetchDistance = 1, enablePlaceholders = false),
            ) {
                ScriptedPagingSource { params ->
                    when (params) {
                        is LoadParams.Refresh -> sequentialPage(0, 4, totalCount = 8, enablePlaceholders = false)
                        is LoadParams.Append -> {
                            allowAppend.await()
                            sequentialPage(params.key, 4, totalCount = 8, enablePlaceholders = false)
                        }
                        is LoadParams.Prepend -> LoadResult.Page(emptyList(), null, null)
                    }
                }
            }
        host.collect(pager)
        host.await("initial page") { host.adapter.count == 4 }
        assertEquals(listOf(AdapterEvent.DataSetChanged), host.adapter.recorder.events)
        host.adapter.recorder.clear()

        allowAppend.complete(Unit)
        host.adapter.presenter[3]
        host.await("appended page") { host.adapter.count == 8 }
        assertEquals(listOf(AdapterEvent.Inserted(4, 4)), host.adapter.recorder.events)
        assertEquals(List<Long?>(8) { it.toLong() }, host.adapter.snapshotItems())
    }

    @Test
    fun appendWithPlaceholdersHandlesExactFillTailGrowAndTailShrink() {
        verifyAppendPlaceholderShape(
            initialAfter = 3,
            appended = listOf(3L, 4L, 5L),
            finalAfter = 0,
            expectedEvents = listOf(AdapterEvent.Changed(3, 3)),
            expectedSnapshot = listOf(0L, 1L, 2L, 3L, 4L, 5L),
        )
        verifyAppendPlaceholderShape(
            initialAfter = 2,
            appended = listOf(3L, 4L, 5L, 6L),
            finalAfter = 1,
            expectedEvents = listOf(AdapterEvent.Inserted(5, 3), AdapterEvent.Changed(3, 2)),
            expectedSnapshot = listOf(0L, 1L, 2L, 3L, 4L, 5L, 6L, null),
        )
        verifyAppendPlaceholderShape(
            initialAfter = 5,
            appended = listOf(3L, 4L),
            finalAfter = 0,
            expectedEvents = listOf(AdapterEvent.Removed(5, 3), AdapterEvent.Changed(3, 2)),
            expectedSnapshot = listOf(0L, 1L, 2L, 3L, 4L),
        )
    }

    @Test
    fun prependWithPlaceholdersFillsInPlaceAndHandlesHeadGrowAndShrink() {
        verifyPrependPlaceholderShape(
            initialBefore = 3,
            prepended = listOf(0L, 1L, 2L),
            finalBefore = 0,
            expectedEvents = listOf(AdapterEvent.Changed(0, 3)),
            expectedSnapshot = listOf(0L, 1L, 2L, 3L, 4L, 5L),
        )
        verifyPrependPlaceholderShape(
            initialBefore = 2,
            prepended = listOf(1L, 2L, 3L, 4L),
            finalBefore = 1,
            expectedEvents = listOf(AdapterEvent.Inserted(0, 3), AdapterEvent.Changed(3, 2)),
            expectedSnapshot = listOf(null, 1L, 2L, 3L, 4L, 5L, 6L, 7L),
        )
        verifyPrependPlaceholderShape(
            initialBefore = 5,
            prepended = listOf(3L, 4L),
            finalBefore = 0,
            expectedEvents = listOf(AdapterEvent.Removed(0, 3), AdapterEvent.Changed(0, 2)),
            expectedSnapshot = listOf(3L, 4L, 5L, 6L, 7L),
        )
    }

    @Test
    fun prependWithoutPlaceholdersPreservesReadingAnchorAndSelection() {
        val allowPrepend = CompletableDeferred<Unit>()
        val pager =
            Pager(
                PagingConfig(pageSize = 4, initialLoadSize = 4, prefetchDistance = 1, enablePlaceholders = false),
                initialKey = 4,
            ) {
                ScriptedPagingSource { params ->
                    when (params) {
                        is LoadParams.Refresh ->
                            LoadResult.Page(listOf(4L, 5L, 6L, 7L), prevKey = 0, nextKey = null)
                        is LoadParams.Prepend -> {
                            allowPrepend.await()
                            LoadResult.Page(listOf(0L, 1L, 2L, 3L), prevKey = null, nextKey = 4)
                        }
                        is LoadParams.Append -> LoadResult.Page(emptyList(), null, null)
                    }
                }
            }
        host.collect(pager)
        host.await("initial tail page") { host.adapter.count == 4 }
        host.list.setSelection(1)
        host.layoutList()
        val anchorIdBefore = host.visibleItemKeys().first()
        assertEquals(5L, host.list.selectedItemId)
        host.adapter.recorder.clear()

        allowPrepend.complete(Unit)
        host.adapter.presenter[0]
        host.await("prepended head page") { host.adapter.count == 8 }
        assertEquals(listOf(AdapterEvent.Inserted(0, 4)), host.adapter.recorder.events)
        assertEquals(anchorIdBefore, host.visibleItemKeys().first())
        assertEquals(5L, host.list.selectedItemId)
    }

    @Test
    fun dropPrependAndDropAppendEmitGranularUpdatesWithAndWithoutPlaceholders() {
        val withPlaceholders =
            sequentialPager(
                totalCount = 24,
                pageSize = 4,
                enablePlaceholders = true,
                maxSize = 12,
            )
        host.collect(withPlaceholders, placeholdersEnabled = true)
        host.await("placeholder initial") { host.adapter.count == 24 && host.adapter.presenter.peek(3) == 3L }
        assertFalse(host.adapter.hasStableIds())
        assertEquals(AdapterView.INVALID_ROW_ID, host.adapter.getItemId(20))
        host.adapter.recorder.clear()

        for (target in listOf(4, 8, 12)) {
            host.list.scrollToPositionWithOffset(target, 0)
            host.await("loaded page at $target") { host.visibleItemKeys().first() == target.toLong() }
        }
        assertTrue(
            "Expected in-place DropPrepend placeholder change",
            host.adapter.recorder.events
                .any { it == AdapterEvent.Changed(0, 4) },
        )
        assertEquals(null, host.adapter.presenter.peek(0))
        assertEquals(15L, host.adapter.presenter.peek(15))
        assertTrue(
            host.adapter.recorder.events
                .none { it == AdapterEvent.DataSetChanged },
        )

        host.adapter.recorder.clear()
        for (target in listOf(8, 4, 0)) {
            host.list.scrollToPositionWithOffset(target, 0)
            host.await("reloaded page at $target") { host.visibleItemKeys().first() == target.toLong() }
        }
        assertTrue(
            "Expected in-place DropAppend placeholder change",
            host.adapter.recorder.events
                .any { it is AdapterEvent.Changed && it.start >= 12 && it.count == 4 },
        )
        assertEquals(0L, host.adapter.presenter.peek(0))
        assertEquals(null, host.adapter.presenter.peek(15))
        assertTrue(
            host.adapter.recorder.events
                .none { it == AdapterEvent.DataSetChanged },
        )
    }

    @Test
    fun refreshReconcilesShrinkingGrowingAndEmptySnapshots() {
        val generation = AtomicInteger(0)
        val pager =
            Pager(PagingConfig(pageSize = 4, initialLoadSize = 4, enablePlaceholders = false)) {
                val current = generation.incrementAndGet()
                ScriptedPagingSource {
                    val data =
                        when (current) {
                            1 -> listOf(10L, 11L, 12L, 13L)
                            2 -> emptyList()
                            else -> listOf(20L, 21L)
                        }
                    LoadResult.Page(data = data, prevKey = null, nextKey = null)
                }
            }
        host.collect(pager)
        host.await("gen 1") { host.adapter.count == 4 }
        assertEquals(listOf<Long?>(10L, 11L, 12L, 13L), host.adapter.snapshotItems())

        host.adapter.recorder.clear()
        host.adapter.presenter.refresh()
        host.await("gen 2 empty") { host.adapter.count == 0 }
        assertEquals(listOf(AdapterEvent.DataSetChanged), host.adapter.recorder.events)

        host.adapter.recorder.clear()
        host.adapter.presenter.refresh()
        host.await("gen 3") { host.adapter.count == 2 }
        assertEquals(listOf(AdapterEvent.DataSetChanged), host.adapter.recorder.events)
        assertEquals(listOf<Long?>(20L, 21L), host.adapter.snapshotItems())
    }

    private fun verifyAppendPlaceholderShape(
        initialAfter: Int,
        appended: List<Long>,
        finalAfter: Int,
        expectedEvents: List<AdapterEvent>,
        expectedSnapshot: List<Long?>,
    ) {
        val allowAppend = CompletableDeferred<Unit>()
        val pager =
            Pager(
                PagingConfig(pageSize = 3, initialLoadSize = 3, prefetchDistance = 1, enablePlaceholders = true),
            ) {
                ScriptedPagingSource { params ->
                    when (params) {
                        is LoadParams.Refresh ->
                            LoadResult.Page(
                                data = listOf(0L, 1L, 2L),
                                prevKey = null,
                                nextKey = 3,
                                itemsBefore = 0,
                                itemsAfter = initialAfter,
                            )
                        is LoadParams.Append -> {
                            allowAppend.await()
                            LoadResult.Page(
                                data = appended,
                                prevKey = 0,
                                nextKey = null,
                                itemsBefore = 3,
                                itemsAfter = finalAfter,
                            )
                        }
                        is LoadParams.Prepend -> LoadResult.Page(emptyList(), null, null)
                    }
                }
            }
        host.collect(pager, placeholdersEnabled = true)
        host.await("initial append setup") { host.adapter.count == 3 + initialAfter }
        assertFalse(host.adapter.hasStableIds())
        assertEquals(AdapterView.INVALID_ROW_ID, host.adapter.getItemId(3))
        host.adapter.recorder.clear()
        allowAppend.complete(Unit)
        host.adapter.presenter[2]
        host.await("append completed") { host.adapter.snapshotItems() == expectedSnapshot }
        assertEquals(expectedEvents, host.adapter.recorder.events)
    }

    private fun verifyPrependPlaceholderShape(
        initialBefore: Int,
        prepended: List<Long>,
        finalBefore: Int,
        expectedEvents: List<AdapterEvent>,
        expectedSnapshot: List<Long?>,
    ) {
        val allowPrepend = CompletableDeferred<Unit>()
        val tail = if (initialBefore == 3) listOf(3L, 4L, 5L) else listOf(5L, 6L, 7L)
        val pager =
            Pager(
                PagingConfig(pageSize = 3, initialLoadSize = 3, prefetchDistance = 1, enablePlaceholders = true),
                initialKey = initialBefore,
            ) {
                ScriptedPagingSource { params ->
                    when (params) {
                        is LoadParams.Refresh ->
                            LoadResult.Page(
                                data = tail,
                                prevKey = 0,
                                nextKey = null,
                                itemsBefore = initialBefore,
                                itemsAfter = 0,
                            )
                        is LoadParams.Prepend -> {
                            allowPrepend.await()
                            LoadResult.Page(
                                data = prepended,
                                prevKey = null,
                                nextKey = initialBefore,
                                itemsBefore = finalBefore,
                                itemsAfter = tail.size,
                            )
                        }
                        is LoadParams.Append -> LoadResult.Page(emptyList(), null, null)
                    }
                }
            }
        host.collect(pager, placeholdersEnabled = true)
        host.await("initial prepend setup") { host.adapter.count == initialBefore + tail.size }
        assertFalse(host.adapter.hasStableIds())
        assertEquals(AdapterView.INVALID_ROW_ID, host.adapter.getItemId(0))
        host.adapter.recorder.clear()
        allowPrepend.complete(Unit)
        host.adapter.presenter[initialBefore]
        host.await("prepend completed") { host.adapter.snapshotItems() == expectedSnapshot }
        assertEquals(expectedEvents, host.adapter.recorder.events)
    }
}
