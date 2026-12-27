// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.paging

import android.os.Looper
import android.view.View
import android.widget.AdapterView
import androidx.core.view.isNotEmpty
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource.LoadParams
import androidx.paging.PagingSource.LoadResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import mobi.parchment.widget.adapterview.ActivePlaybackFocusController
import mobi.parchment.widget.adapterview.OnActivePlaybackItemListener
import mobi.parchment.widget.adapterview.OnPrependAnchorListener
import mobi.parchment.widget.adapterview.PlaybackEligibilityPredicate
import mobi.parchment.widget.adapterview.PlaybackFocusConfig
import mobi.parchment.widget.adapterview.PrependAnchorPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.util.ReflectionHelpers
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35, 36], qualifiers = "w360dp-h800dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
internal class PagingAnchorAndPlaybackIntegrationTest {
    private val host = PagingHostHarness()

    @After
    fun tearDown() {
        host.close()
    }

    @Test
    fun maintainViewportAnchorHoldsFirstItemAtZeroEdgeAcrossPagingPrepend() {
        val allowPrepend = CompletableDeferred<Unit>()
        val prependedCounts = mutableListOf<Pair<Int, Int>>()
        host.list.prependAnchorPolicy = PrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR
        host.list.setOnPrependAnchorListener(
            OnPrependAnchorListener { prependedCount, firstNewItemPosition ->
                prependedCounts.add(prependedCount to firstNewItemPosition)
            },
        )
        val pager =
            Pager(
                PagingConfig(pageSize = 6, initialLoadSize = 6, prefetchDistance = 1, enablePlaceholders = false),
                initialKey = 6,
            ) {
                ScriptedPagingSource { params ->
                    when (params) {
                        is LoadParams.Refresh ->
                            LoadResult.Page(
                                data = listOf(6L, 7L, 8L, 9L, 10L, 11L),
                                prevKey = 0,
                                nextKey = null,
                            )
                        is LoadParams.Prepend -> {
                            allowPrepend.await()
                            LoadResult.Page(
                                data = listOf(0L, 1L, 2L, 3L, 4L, 5L),
                                prevKey = null,
                                nextKey = 6,
                            )
                        }
                        is LoadParams.Append -> LoadResult.Page(emptyList(), null, null)
                    }
                }
            }
        host.collect(pager)
        host.await("initial page loaded") { host.adapter.count == 6 }
        host.layoutList()

        val initialState = host.list.viewportState
        assertEquals(0, initialState.firstVisiblePosition)
        assertEquals(0, initialState.firstVisibleEdgePixels)
        assertEquals(6L, host.visibleItemKeys().first())
        host.adapter.recorder.clear()

        allowPrepend.complete(Unit)
        val touched = host.adapter.presenter[0]
        assertEquals(6L, touched)
        host.await("prepended page applied") { host.adapter.count == 12 }

        assertEquals(listOf(AdapterEvent.Inserted(0, 6)), host.adapter.recorder.events)
        val afterState = host.list.viewportState
        assertEquals(6, afterState.firstVisiblePosition)
        assertEquals(0, afterState.firstVisibleEdgePixels)
        assertEquals(6L, host.visibleItemKeys().first())
        assertEquals(listOf(6 to 0), prependedCounts)
    }

    @Test
    fun activePlaybackFocusSelectsSingleEligibleWinnerAcrossAppendAndRefresh() {
        val allowAppend = CompletableDeferred<Unit>()
        val pager = buildAppendRefreshPager(allowAppend)
        val focusConfig = defaultFocusConfig(hysteresisFraction = 0.1f)
        val evenOnly =
            PlaybackEligibilityPredicate { _, stableId ->
                stableId != AdapterView.INVALID_ROW_ID && stableId % 2L == 0L
            }
        val observedActiveIds = mutableListOf<Long>()
        val listener =
            OnActivePlaybackItemListener { _, activeId, _, _, _ ->
                observedActiveIds.add(activeId)
            }

        host.collect(pager)
        host.await("initial feed") { host.adapter.count == 6 }
        ensureVisibleForPlayback()

        val controller = host.list.observePlaybackFocus(focusConfig, evenOnly, listener)
        controller.use { focus ->
            focus.evaluateNow()
            assertTrue("Expected an active eligible item", focus.activePosition in 0 until 6)
            assertEquals(0L, focus.activeStableId % 2L)
            assertTrue("Expected upcoming pre-buffer candidate", focus.nextCandidatePosition > focus.activePosition)
            assertEquals(0L, focus.nextCandidateStableId % 2L)

            allowAppend.complete(Unit)
            assertEquals(5L, host.adapter.presenter[5])
            host.await("appended feed") { host.adapter.count == 12 }
            host.list.scrollToPositionWithOffset(6, 0)
            ensureVisibleForPlayback()
            focus.evaluateNow()
            assertTrue("Expected winner in appended page", focus.activePosition in 6 until 12)
            assertTrue("Expected stableId in appended page", focus.activeStableId in 6L..11L)
            assertEquals(0L, focus.activeStableId % 2L)

            host.adapter.presenter.refresh()
            host.await("refreshed generation") {
                host.adapter.count == 6 && host.adapter.presenter.peek(0) == 100L
            }
            ensureVisibleForPlayback()
            focus.evaluateNow()
            assertTrue("Expected winner in refreshed page", focus.activePosition in 0 until 6)
            assertTrue("Expected refreshed stableId", focus.activeStableId in 100L..105L)
            assertEquals(0L, focus.activeStableId % 2L)
        }

        assertEquals(AdapterView.INVALID_POSITION, controller.activePosition)
        assertEquals(AdapterView.INVALID_ROW_ID, controller.activeStableId)
        assertEquals(AdapterView.INVALID_ROW_ID, observedActiveIds.last())
    }

    @Test
    fun rapidSubmitDataPrependAndRefreshCyclesKeepAnchorAndPlaybackConsistent() {
        host.list.prependAnchorPolicy = PrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR
        ensureVisibleForPlayback()
        var callbackCount = 0
        val controller =
            host.list.observePlaybackFocus(defaultFocusConfig(hysteresisFraction = 0f)) { _, _, _, _, _ ->
                callbackCount += 1
            }

        controller.use { focus ->
            runRapidSubmitDataBursts(focus)

            val allowPrepend = CompletableDeferred<Unit>()
            host.collect(buildPrependRefreshPager(allowPrepend))
            host.await("pager gen 1 initial") {
                host.adapter.count == 4 && host.adapter.presenter.peek(0) == 1_004L
            }
            host.layoutList()
            val anchorBeforePrepend = host.visibleItemKeys().first()
            assertEquals(1_004L, anchorBeforePrepend)

            allowPrepend.complete(Unit)
            assertEquals(1_004L, host.adapter.presenter[0])
            host.await("pager gen 1 prepend") { host.adapter.count == 8 }
            assertEquals(anchorBeforePrepend, host.visibleItemKeys().first())
            focus.evaluateNow()
            assertConsistentState(focus)

            repeat(3) { cycle ->
                val expectedOffset = (cycle + 2) * 1_000L
                host.adapter.presenter.refresh()
                host.await("pager refresh cycle $cycle") {
                    val head = host.adapter.presenter.peek(0)
                    host.adapter.count >= 4 && head != null && head >= expectedOffset
                }
                ensureVisibleForPlayback()
                focus.evaluateNow()
                assertConsistentState(focus)
            }
            assertTrue("Expected playback callbacks during cycles", callbackCount > 0)
        }
    }

    private fun defaultFocusConfig(hysteresisFraction: Float): PlaybackFocusConfig =
        PlaybackFocusConfig
            .Builder()
            .minVisibleFraction(0.5f)
            .targetFocusFraction(0.5f)
            .dwellMillis(0L)
            .hysteresisFraction(hysteresisFraction)
            .build()

    private fun buildAppendRefreshPager(allowAppend: CompletableDeferred<Unit>): Pager<Int, Long> {
        val generation = AtomicInteger(0)
        return Pager(
            PagingConfig(pageSize = 6, initialLoadSize = 6, prefetchDistance = 1, enablePlaceholders = false),
        ) {
            val currentGen = generation.incrementAndGet()
            ScriptedPagingSource { params ->
                if (currentGen == 1) {
                    when (params) {
                        is LoadParams.Refresh ->
                            LoadResult.Page(
                                data = listOf(0L, 1L, 2L, 3L, 4L, 5L),
                                prevKey = null,
                                nextKey = 6,
                            )
                        is LoadParams.Append -> {
                            allowAppend.await()
                            LoadResult.Page(
                                data = listOf(6L, 7L, 8L, 9L, 10L, 11L),
                                prevKey = 0,
                                nextKey = null,
                            )
                        }
                        is LoadParams.Prepend -> LoadResult.Page(emptyList(), null, null)
                    }
                } else {
                    LoadResult.Page(
                        data = listOf(100L, 101L, 102L, 103L, 104L, 105L),
                        prevKey = null,
                        nextKey = null,
                    )
                }
            }
        }
    }

    private fun buildPrependRefreshPager(allowPrepend: CompletableDeferred<Unit>): Pager<Int, Long> {
        val generation = AtomicInteger(0)
        return Pager(
            PagingConfig(pageSize = 4, initialLoadSize = 4, prefetchDistance = 1, enablePlaceholders = false),
            initialKey = 4,
        ) {
            val gen = generation.incrementAndGet()
            val offset = gen * 1_000L
            ScriptedPagingSource { params ->
                when (params) {
                    is LoadParams.Refresh ->
                        LoadResult.Page(
                            data = List(4) { idx -> offset + 4L + idx },
                            prevKey = 0,
                            nextKey = null,
                        )
                    is LoadParams.Prepend -> {
                        if (gen == 1) {
                            allowPrepend.await()
                        }
                        LoadResult.Page(
                            data = List(4) { idx -> offset + idx },
                            prevKey = null,
                            nextKey = 4,
                        )
                    }
                    is LoadParams.Append -> LoadResult.Page(emptyList(), null, null)
                }
            }
        }
    }

    private fun runRapidSubmitDataBursts(focus: ActivePlaybackFocusController) {
        val snapshots =
            listOf(
                listOf(20L, 21L, 22L, 23L, 24L, 25L),
                emptyList(),
                listOf(30L, 31L, 32L, 33L, 34L, 35L, 36L, 37L),
                listOf(40L, 41L),
                listOf(50L, 51L, 52L, 53L, 54L, 55L),
            )
        for (batch in snapshots) {
            val data = if (batch.isEmpty()) PagingData.empty() else PagingData.from(batch)
            val job = host.scope.launch { host.adapter.presenter.collectFrom(data) }
            host.await("submitData batch size=${batch.size}") {
                host.adapter.snapshotItems() == batch
            }
            job.cancel()
            ensureVisibleForPlayback()
            focus.evaluateNow()
            assertConsistentState(focus)
        }
    }

    private fun assertConsistentState(focus: ActivePlaybackFocusController) {
        val count = host.adapter.count
        assertEquals(host.adapter.presenter.size, count)
        if (count == 0) {
            assertEquals(0, host.list.childCount)
            assertEquals(AdapterView.INVALID_POSITION, focus.activePosition)
            assertEquals(AdapterView.INVALID_ROW_ID, focus.activeStableId)
            return
        }
        assertTrue("Expected visible children for non-empty list", host.list.isNotEmpty())
        for (childIdx in 0 until host.list.childCount) {
            val child = host.list.getChildAt(childIdx)
            val pos = host.list.getPositionForView(child)
            assertTrue("Child position $pos out of bounds for count $count", pos in 0 until count)
        }
        if (focus.activePosition != AdapterView.INVALID_POSITION) {
            assertTrue(
                "Active playback position ${focus.activePosition} out of bounds for count $count",
                focus.activePosition in 0 until count,
            )
            assertEquals(host.adapter.getItemId(focus.activePosition), focus.activeStableId)
        }
    }

    private fun ensureVisibleForPlayback() {
        val parent = host.list.parent as? View
        if (parent != null && (parent.width == 0 || parent.height == 0)) {
            val wSpec = View.MeasureSpec.makeMeasureSpec(HARNESS_LIST_WIDTH, View.MeasureSpec.EXACTLY)
            val hSpec = View.MeasureSpec.makeMeasureSpec(HARNESS_LIST_HEIGHT, View.MeasureSpec.EXACTLY)
            parent.measure(wSpec, hSpec)
            parent.layout(0, 0, HARNESS_LIST_WIDTH, HARNESS_LIST_HEIGHT)
        }
        host.layoutList()
        val attachInfo: Any? = ReflectionHelpers.getField(host.list, "mAttachInfo")
        if (attachInfo != null) {
            ReflectionHelpers.setField(attachInfo, "mWindowVisibility", View.VISIBLE)
        }
        shadowOf(Looper.getMainLooper()).idleFor(150L, TimeUnit.MILLISECONDS)
    }
}
