// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.paging

import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.compositionContext
import androidx.compose.ui.unit.dp
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingDataEvent
import androidx.paging.PagingDataPresenter
import androidx.paging.PagingSource.LoadParams
import androidx.paging.PagingSource.LoadResult
import androidx.paging.insertSeparators
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import mobi.parchment.compose.lazy.LazyParchmentGrid
import mobi.parchment.compose.lazy.LazyParchmentJustifiedGrid
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.LazyParchmentMasonryGrid
import mobi.parchment.compose.lazy.LazyParchmentPattern
import mobi.parchment.compose.lazy.LazyParchmentShelf
import mobi.parchment.compose.lazy.ParchmentGridCells
import mobi.parchment.compose.lazy.ParchmentPattern
import mobi.parchment.compose.lazy.ParchmentPrependAnchorPolicy
import mobi.parchment.compose.lazy.ParchmentPrependEvent
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.parchmentStableKey
import mobi.parchment.widget.adapterview.ItemAspectRatios
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext
import androidx.paging.map as mapPagingData

private const val COMPOSE_VIEWPORT_W = 360
private const val COMPOSE_VIEWPORT_H = 480
private const val FOOTER_KEY = -9_999L
private const val HEADER_KEY = -1_000L

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35, 36], qualifiers = "w360dp-h800dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
internal class ComposeNativeLazyPagingItemsTest {
    @Test
    fun lazyParchmentListAppendWithLoadStateFooterPreservesExtentAndScrollOffset() {
        val allowAppend = CompletableDeferred<Unit>()
        val pager = createAppendPager(allowAppend)
        val state = ParchmentState()
        val presenter = ComposePagingStatePresenter<Long>()

        withComposePagingHost { host ->
            host.collect(presenter, pager.flow)
            host.setContent {
                val rowH = with(LocalDensity.current) { 180.toDp() }
                val footerH = with(LocalDensity.current) { 64.toDp() }
                LazyParchmentList(
                    state = state,
                    modifier = Modifier.fillMaxSize(),
                    overscrollEffect = null,
                ) {
                    items(
                        count = presenter.itemCount,
                        key = { idx -> presenter.peek(idx) ?: parchmentStableKey("ph:$idx") },
                    ) { idx ->
                        presenter[idx]
                        Box(Modifier.fillMaxWidth().height(rowH))
                    }
                    item(key = FOOTER_KEY) { Box(Modifier.fillMaxWidth().height(footerH)) }
                }
            }
            host.await("initial 10 items + footer") {
                presenter.size == 10 && state.layoutInfo.totalItemsCount == 11
            }

            // Scroll through all 10 variable-height (180px) items so their exact extents are recorded.
            repeat(6) {
                state.dispatchRawDelta(180f)
                host.stepFrames(2)
            }
            val offsetBeforeAppend = state.scrollOffsetPixels
            val visibleBeforeAppend = state.layoutInfo.visibleItemsInfo
            val firstKeyBeforeAppend = visibleBeforeAppend.first().key
            assertTrue("Expected scrolled offset > 500px, got $offsetBeforeAppend", offsetBeforeAppend > 500L)

            // Trigger Paging 3 APPEND before the trailing LoadState footer.
            allowAppend.complete(Unit)
            presenter[9]
            host.await(
                {
                    "appended 20 items + footer (presenter=${presenter.size}, " +
                        "total=${state.layoutInfo.totalItemsCount})"
                },
            ) {
                presenter.size == 20 && state.layoutInfo.totalItemsCount == 21
            }

            assertEquals(
                "Appending before LoadState footer must preserve measured extents without scrollOffset jump",
                offsetBeforeAppend,
                state.scrollOffsetPixels,
            )
            val visibleAfterAppend = state.layoutInfo.visibleItemsInfo
            assertEquals(firstKeyBeforeAppend, visibleAfterAppend.first().key)
        }
    }

    @Test
    fun lazyParchmentListPrependWithLeadingHeaderAndSeparatorMergeHonorsAnchorPolicy() {
        val allowPrepend = CompletableDeferred<Unit>()
        val separatedFlow = createSeparatedPrependFlow(allowPrepend)
        val state = ParchmentState()
        val presenter = ComposePagingStatePresenter<FeedRow>()
        val prependEvents = ArrayList<ParchmentPrependEvent>()

        withComposePagingHost { host ->
            host.collect(presenter, separatedFlow)
            host.setContent {
                val rowH = with(LocalDensity.current) { 100.toDp() }
                LazyParchmentList(
                    state = state,
                    modifier = Modifier.fillMaxSize(),
                    prependAnchorPolicy = ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR,
                    onPrepend = { prependEvents.add(it) },
                    overscrollEffect = null,
                ) {
                    item(key = HEADER_KEY) { Box(Modifier.fillMaxWidth().height(rowH)) }
                    items(
                        count = presenter.itemCount,
                        key = { idx ->
                            val entry = presenter.peek(idx)
                            if (entry != null) parchmentStableKey(entry.stableToken) else parchmentStableKey("ph:$idx")
                        },
                    ) { idx ->
                        presenter[idx]
                        Box(Modifier.fillMaxWidth().height(rowH))
                    }
                }
            }
            host.await("initial header + separated rows") {
                presenter.size >= 6 && state.layoutInfo.totalItemsCount == presenter.size + 1
            }

            // Scroll past static header so an actual item sits at the viewport leading edge.
            state.dispatchRawDelta(150f)
            host.stepFrames(2)
            val visibleBeforePrepend = state.layoutInfo.visibleItemsInfo
            val anchorKeyBefore = visibleBeforePrepend.first().key
            val countBefore = presenter.size

            allowPrepend.complete(Unit)
            presenter[0]
            host.await("prepended items with merged separator") {
                presenter.size > countBefore && state.layoutInfo.totalItemsCount == presenter.size + 1
            }

            val visibleAfterPrepend = state.layoutInfo.visibleItemsInfo
            assertEquals(
                "Anchor key must remain locked on screen across prepend",
                anchorKeyBefore,
                visibleAfterPrepend.first().key,
            )
            assertTrue("Expected onPrepend callback", prependEvents.isNotEmpty())
            assertEquals(1, prependEvents.first().firstNewItemIndex)
            assertTrue("Scroll offset must shift down to keep anchor steady", state.scrollOffsetPixels > 150L)
        }
    }

    @Test
    fun lazyParchmentListWithPlaceholdersAndMaxSizeEvictionHandlesFullPagingLifecycle() {
        val pager =
            sequentialPager(
                totalCount = 24,
                pageSize = 4,
                enablePlaceholders = true,
                maxSize = 12,
            )
        val state = ParchmentState()
        val presenter = ComposePagingStatePresenter<Long>()

        withComposePagingHost { host ->
            host.collect(presenter, pager.flow)
            host.setContent {
                val rowH = with(LocalDensity.current) { 80.toDp() }
                LazyParchmentList(
                    state = state,
                    modifier = Modifier.fillMaxSize(),
                    overscrollEffect = null,
                ) {
                    items(
                        count = presenter.itemCount,
                        key = { idx ->
                            val item = presenter.peek(idx)
                            if (item != null) parchmentStableKey(item) else parchmentStableKey("placeholder:$idx")
                        },
                    ) { idx ->
                        presenter[idx]
                        Box(Modifier.fillMaxWidth().height(rowH))
                    }
                }
            }
            host.await("placeholder initial snapshot") {
                presenter.size == 24 && presenter.peek(0) == 0L && state.layoutInfo.totalItemsCount == 24
            }

            // Jump forward to trigger multiple appends + DropPrepend eviction under maxSize = 12.
            for (target in intArrayOf(6, 12, 16)) {
                host.runMain { state.scrollToItem(target) }
                host.await("loaded page around $target") {
                    presenter.peek(target) == target.toLong()
                }
            }
            assertEquals("Expected leading page evicted to placeholder", null, presenter.peek(0))
            assertEquals(16L, presenter.peek(16))

            // Refresh resets cleanly back to start.
            presenter.refresh()
            host.await("refresh completed") { presenter.size == 24 && state.layoutInfo.visibleItemsInfo.isNotEmpty() }
        }
    }

    @Test
    fun gridAndShelfSupportPagingAppendAndPrependAnchorPolicy() {
        verifyHostPagingAppendAndPrepend("grid") { state, presenter, onPrepend ->
            val cellH = with(LocalDensity.current) { 100.toDp() }
            LazyParchmentGrid(
                columns = ParchmentGridCells.Fixed(2),
                state = state,
                modifier = Modifier.fillMaxSize(),
                prependAnchorPolicy = ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR,
                onPrepend = onPrepend,
                overscrollEffect = null,
            ) {
                items(count = presenter.itemCount, key = { presenter.peek(it) ?: parchmentStableKey("g:$it") }) { idx ->
                    presenter[idx]
                    Box(Modifier.fillMaxWidth().height(cellH))
                }
                item(key = FOOTER_KEY) { Box(Modifier.fillMaxWidth().height(cellH)) }
            }
        }

        verifyHostPagingAppendAndPrepend("shelf") { state, presenter, onPrepend ->
            val cardW = with(LocalDensity.current) { 120.toDp() }
            LazyParchmentShelf(
                state = state,
                modifier = Modifier.fillMaxSize(),
                prependAnchorPolicy = ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR,
                onPrepend = onPrepend,
                overscrollEffect = null,
            ) {
                items(count = presenter.itemCount, key = { presenter.peek(it) ?: parchmentStableKey("s:$it") }) { idx ->
                    presenter[idx]
                    Box(Modifier.width(cardW).fillMaxHeight())
                }
                item(key = FOOTER_KEY) { Box(Modifier.width(cardW).fillMaxHeight()) }
            }
        }
    }

    @Test
    fun masonryJustifiedAndPatternSupportPagingAppendAndPrependAnchorPolicy() {
        val ratios = ItemAspectRatios { pos -> if (pos % 2 == 0) 1.0f else 1.5f }
        verifyHostPagingAppendAndPrepend("masonry") { state, presenter, onPrepend ->
            LazyParchmentMasonryGrid(
                columns = ParchmentGridCells.Fixed(2),
                aspectRatios = ratios,
                state = state,
                modifier = Modifier.fillMaxSize(),
                prependAnchorPolicy = ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR,
                onPrepend = onPrepend,
                overscrollEffect = null,
            ) {
                items(count = presenter.itemCount, key = { presenter.peek(it) ?: parchmentStableKey("m:$it") }) { idx ->
                    presenter[idx]
                    Box(Modifier.fillMaxSize())
                }
                item(key = FOOTER_KEY) { Box(Modifier.fillMaxSize()) }
            }
        }

        verifyHostPagingAppendAndPrepend("justified") { state, presenter, onPrepend ->
            LazyParchmentJustifiedGrid(
                targetRowHeight = 120.dp,
                aspectRatios = ratios,
                state = state,
                modifier = Modifier.fillMaxSize(),
                prependAnchorPolicy = ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR,
                onPrepend = onPrepend,
                overscrollEffect = null,
            ) {
                items(count = presenter.itemCount, key = { presenter.peek(it) ?: parchmentStableKey("j:$it") }) { idx ->
                    presenter[idx]
                    Box(Modifier.fillMaxSize())
                }
                item(key = FOOTER_KEY) { Box(Modifier.fillMaxSize()) }
            }
        }

        val pattern = ParchmentPattern.vertical(listOf(GridPatternItemDefinition(0, 0, 1, 1)))
        verifyHostPagingAppendAndPrepend("pattern") { state, presenter, onPrepend ->
            LazyParchmentPattern(
                pattern = pattern,
                state = state,
                modifier = Modifier.fillMaxSize(),
                prependAnchorPolicy = ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR,
                onPrepend = onPrepend,
                overscrollEffect = null,
            ) {
                items(count = presenter.itemCount, key = { presenter.peek(it) ?: parchmentStableKey("p:$it") }) { idx ->
                    presenter[idx]
                    Box(Modifier.fillMaxSize())
                }
                item(key = FOOTER_KEY) { Box(Modifier.fillMaxSize()) }
            }
        }
    }

    @Test
    fun rotationGuardPreventsFalsePrependOnReorderedSnapshot() {
        val state = ParchmentState()
        val events = ArrayList<ParchmentPrependEvent>()
        var ids by mutableStateOf(listOf(1L, 2L, 3L, 4L))

        withComposePagingHost { host ->
            host.setContent {
                val current = ids
                val rowH = with(LocalDensity.current) { 100.toDp() }
                LazyParchmentList(
                    state = state,
                    modifier = Modifier.fillMaxSize(),
                    prependAnchorPolicy = ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR,
                    onPrepend = { events.add(it) },
                    overscrollEffect = null,
                ) {
                    items(count = current.size, key = { current[it] }) {
                        Box(Modifier.fillMaxWidth().height(rowH))
                    }
                }
            }
            host.stepFrames(2)
            assertEquals(4, state.layoutInfo.totalItemsCount)

            // Rotate [1, 2, 3, 4] -> [4, 3, 1, 2]: must NOT fire onPrepend!
            ids = listOf(4L, 3L, 1L, 2L)
            host.stepFrames(3)
            assertTrue("Rotation must not fire onPrepend, got $events", events.isEmpty())
        }
    }

    private fun verifyHostPagingAppendAndPrepend(
        label: String,
        hostComposable: @Composable (
            ParchmentState,
            ComposePagingStatePresenter<Long>,
            (ParchmentPrependEvent) -> Unit,
        ) -> Unit,
    ) {
        val allowPrepend = CompletableDeferred<Unit>()
        val allowAppend = CompletableDeferred<Unit>()
        val pager =
            Pager(
                PagingConfig(pageSize = 6, initialLoadSize = 6, prefetchDistance = 1, enablePlaceholders = false),
                initialKey = 6,
            ) {
                ScriptedPagingSource { params ->
                    when (params) {
                        is LoadParams.Refresh ->
                            LoadResult.Page(listOf(6L, 7L, 8L, 9L, 10L, 11L), prevKey = 0, nextKey = 12)
                        is LoadParams.Prepend -> {
                            allowPrepend.await()
                            LoadResult.Page(listOf(0L, 1L, 2L, 3L, 4L, 5L), prevKey = null, nextKey = 6)
                        }
                        is LoadParams.Append -> {
                            allowAppend.await()
                            LoadResult.Page(listOf(12L, 13L, 14L, 15L, 16L, 17L), prevKey = 6, nextKey = null)
                        }
                    }
                }
            }
        val state = ParchmentState()
        val presenter = ComposePagingStatePresenter<Long>()
        val events = ArrayList<ParchmentPrependEvent>()

        withComposePagingHost { host ->
            host.collect(presenter, pager.flow)
            host.setContent {
                hostComposable(state, presenter) { events.add(it) }
            }
            host.await("$label initial page") {
                presenter.size == 6 && state.layoutInfo.totalItemsCount == 7
            }

            // Append before trailing footer first.
            allowAppend.complete(Unit)
            presenter[5]
            host.await("$label appended page") {
                presenter.size == 12 && state.layoutInfo.totalItemsCount == 13
            }

            // Then prepend at start and verify anchor + onPrepend callback.
            val visibleBeforePrepend = state.layoutInfo.visibleItemsInfo
            val anchorKeyBeforePrepend = visibleBeforePrepend.first().key
            allowPrepend.complete(Unit)
            presenter[0]
            host.await("$label prepended page") {
                presenter.size == 18 && state.layoutInfo.totalItemsCount == 19
            }
            assertTrue("$label must invoke onPrepend on Paging 3 PREPEND", events.isNotEmpty())
            val anchoredItem =
                state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == anchorKeyBeforePrepend }
            val anchoredMainOffset = if (label == "shelf") anchoredItem?.offset?.x else anchoredItem?.offset?.y
            assertEquals(
                "$label must keep anchor key $anchorKeyBeforePrepend pinned at viewport offset 0",
                0,
                anchoredMainOffset,
            )
            assertTrue("$label must shift scroll offset > 0 to hold anchor", state.scrollOffsetPixels > 0L)
        }
    }

    private fun createAppendPager(allowAppend: CompletableDeferred<Unit>): Pager<Int, Long> =
        Pager(
            PagingConfig(pageSize = 10, initialLoadSize = 10, prefetchDistance = 2, enablePlaceholders = false),
        ) {
            ScriptedPagingSource { params ->
                when (params) {
                    is LoadParams.Refresh -> sequentialPage(0, 10, totalCount = 20, enablePlaceholders = false)
                    is LoadParams.Append -> {
                        allowAppend.await()
                        sequentialPage(params.key, 10, totalCount = 20, enablePlaceholders = false)
                    }
                    is LoadParams.Prepend -> LoadResult.Page(emptyList(), null, null)
                }
            }
        }

    private fun createSeparatedPrependFlow(allowPrepend: CompletableDeferred<Unit>): Flow<PagingData<FeedRow>> {
        val pager =
            Pager(
                PagingConfig(pageSize = 6, initialLoadSize = 6, prefetchDistance = 1, enablePlaceholders = false),
                initialKey = 6,
            ) {
                ScriptedPagingSource { params ->
                    when (params) {
                        is LoadParams.Refresh ->
                            LoadResult.Page(listOf(6L, 7L, 8L, 9L, 10L, 11L), prevKey = 0, nextKey = null)
                        is LoadParams.Prepend -> {
                            allowPrepend.await()
                            LoadResult.Page(listOf(0L, 1L, 2L, 3L, 4L, 5L), prevKey = null, nextKey = 6)
                        }
                        is LoadParams.Append -> LoadResult.Page(emptyList(), null, null)
                    }
                }
            }
        return pager.flow.map { data ->
            data
                .mapPagingData { id -> FeedRow.Item(id) as FeedRow }
                .insertSeparators { before: FeedRow?, after: FeedRow? ->
                    val afterItem = after as? FeedRow.Item ?: return@insertSeparators null
                    val beforeBucket = (before as? FeedRow.Item)?.id?.div(4L)
                    val afterBucket = afterItem.id / 4L
                    if (beforeBucket != afterBucket) FeedRow.Separator(afterBucket) else null
                }
        }
    }
}

private sealed interface FeedRow {
    val stableToken: Any

    data class Item(
        val id: Long,
    ) : FeedRow {
        override val stableToken: Any
            get() = id
    }

    data class Separator(
        val bucket: Long,
    ) : FeedRow {
        override val stableToken: Any
            get() = "sep:$bucket"
    }
}

private class ComposePagingStatePresenter<T : Any> : PagingDataPresenter<T>(mainContext = Dispatchers.Main.immediate) {
    private var revision: Int by mutableIntStateOf(0)

    val itemCount: Int
        get() {
            // Mirror Jetpack Paging Compose LazyPagingItems.itemCount by reading snapshot state on every access.
            check(revision >= 0)
            return size
        }

    override suspend fun presentPagingDataEvent(event: PagingDataEvent<T>) {
        revision += 1
    }
}

private class ComposePagingHost(
    private val activityController: org.robolectric.android.controller.ActivityController<ComponentActivity>,
    private val composeView: ComposeView,
    private val frameClock: BroadcastFrameClock,
    private val scope: CoroutineScope,
    private val pagingScope: CoroutineScope,
) {
    private var frameTimeNanos: Long = 0L
    private var collectorJob: Job? = null

    fun <T : Any> collect(
        presenter: ComposePagingStatePresenter<T>,
        flow: Flow<PagingData<T>>,
    ) {
        collectorJob?.cancel()
        collectorJob = pagingScope.launch { flow.collectLatest(presenter::collectFrom) }
    }

    fun setContent(content: @Composable () -> Unit) {
        composeView.setContent(content)
        stepFrames(2)
    }

    fun runMain(block: suspend () -> Unit) {
        pagingScope.launch { block() }
        stepFrames(2)
    }

    fun stepFrames(count: Int) {
        repeat(count) {
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idle()
            frameTimeNanos += 16_000_000L
            frameClock.sendFrame(frameTimeNanos)
            shadowOf(Looper.getMainLooper()).idle()
            measureAndLayout()
        }
    }

    fun await(
        description: String,
        condition: () -> Boolean,
    ) {
        await({ description }, condition)
    }

    fun await(
        description: () -> String,
        condition: () -> Boolean,
    ) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8)
        while (System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idleFor(10L, TimeUnit.MILLISECONDS)
            stepFrames(1)
            if (condition()) return
            Thread.sleep(4L)
        }
        fail("Timed out waiting for ${description()}")
    }

    private fun measureAndLayout() {
        val wSpec = View.MeasureSpec.makeMeasureSpec(COMPOSE_VIEWPORT_W, View.MeasureSpec.EXACTLY)
        val hSpec = View.MeasureSpec.makeMeasureSpec(COMPOSE_VIEWPORT_H, View.MeasureSpec.EXACTLY)
        composeView.forceLayout()
        composeView.measure(wSpec, hSpec)
        composeView.layout(0, 0, COMPOSE_VIEWPORT_W, COMPOSE_VIEWPORT_H)
        composeView.draw(android.graphics.Canvas())
        shadowOf(Looper.getMainLooper()).idle()
    }

    fun close() {
        collectorJob?.cancel()
        pagingScope.cancel()
        composeView.disposeComposition()
        scope.cancel()
        activityController.close()
        shadowOf(Looper.getMainLooper()).idle()
    }
}

private class RobolectricMainDispatcher : CoroutineDispatcher() {
    private val handler: android.os.Handler = android.os.Handler(Looper.getMainLooper())

    override fun dispatch(
        context: CoroutineContext,
        block: Runnable,
    ) {
        handler.post(block)
    }
}

private fun withComposePagingHost(block: (ComposePagingHost) -> Unit) {
    val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    val activity = controller.get()
    val root = FrameLayout(activity)
    activity.setContentView(root)
    val frameClock = BroadcastFrameClock()
    val scope = CoroutineScope(SupervisorJob() + RobolectricMainDispatcher() + frameClock)
    val pagingScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val recomposer = Recomposer(scope.coroutineContext)
    scope.launch { recomposer.runRecomposeAndApplyChanges() }
    val composeView = ComposeView(activity)
    composeView.setParentCompositionContext(recomposer)
    composeView.compositionContext = recomposer
    root.addView(composeView, FrameLayout.LayoutParams(COMPOSE_VIEWPORT_W, COMPOSE_VIEWPORT_H))
    val host = ComposePagingHost(controller, composeView, frameClock, scope, pagingScope)
    try {
        block(host)
    } finally {
        recomposer.cancel()
        host.close()
    }
}
