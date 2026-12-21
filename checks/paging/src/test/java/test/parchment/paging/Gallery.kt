// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.paging

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.paging.CombinedLoadStates
import androidx.paging.LoadState
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingSource
import androidx.paging.PagingState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.collectLatest
import mobi.parchment.compose.ParchmentList
import mobi.parchment.compose.rememberShelfStateStore
import java.util.concurrent.atomic.AtomicInteger

internal class Gallery(
    startAtEnd: Boolean = false,
) {
    val rows = PhotoRows()
    val started = CompletableDeferred<Unit>()
    val allowFailure = CompletableDeferred<Unit>()
    val prepending = CompletableDeferred<Unit>()
    val allowPrepend = CompletableDeferred<Unit>()
    val blocked = CompletableDeferred<Unit>()
    val cancelled = CompletableDeferred<Unit>()
    val generations = AtomicInteger()
    var rendered: Action? = null
    val pager =
        Pager(
            PagingConfig(pageSize = 3, initialLoadSize = 3, prefetchDistance = 1, enablePlaceholders = true),
            initialKey = if (startAtEnd) 3 else 0,
            pagingSourceFactory = ::source,
        )

    private fun source(): PagingSource<Int, Long> = PhotoSource(this, generations.incrementAndGet())
}

private class PhotoSource(
    private val gallery: Gallery,
    private val generation: Int,
) : PagingSource<Int, Long>() {
    private var failRefresh = true
    private var failBoundary = true

    override fun getRefreshKey(state: PagingState<Int, Long>): Int? = null

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, Long> =
        when {
            generation > 2 -> waitForRemoval()
            params is LoadParams.Refresh && failRefresh -> {
                failRefresh = false
                gallery.started.complete(Unit)
                gallery.allowFailure.await()
                LoadResult.Error(IllegalStateException("Refresh failed"))
            }
            params !is LoadParams.Refresh && failBoundary -> {
                failBoundary = false
                LoadResult.Error(IllegalStateException("Boundary load failed"))
            }
            params is LoadParams.Prepend -> {
                gallery.prepending.complete(Unit)
                gallery.allowPrepend.await()
                page(params.key)
            }
            else -> page(params.key ?: 0)
        }

    private fun page(start: Int): LoadResult.Page<Int, Long> {
        val keys = if (generation == 1) listOf(0L, 1L, 2L, 3L, 4L, 5L) else listOf(3L, 1L, 2L, 99L, 4L, 5L)
        val end = if (generation == 1 && start == 0) 3 else keys.size
        return LoadResult.Page(
            data = keys.subList(start, end),
            prevKey = if (start == 0) null else 0,
            nextKey = end.takeIf { it < keys.size },
            itemsBefore = start,
            itemsAfter = keys.size - end,
        )
    }

    private suspend fun waitForRemoval(): Nothing {
        gallery.blocked.complete(Unit)
        try {
            awaitCancellation()
        } finally {
            gallery.cancelled.complete(Unit)
        }
    }
}

internal enum class Action(
    val label: String,
) {
    LOADING("Loading"),
    RETRY_REFRESH("Retry refresh"),
    RETRY_PREPEND("Retry prepend"),
    RETRY_APPEND("Retry append"),
    REFRESH("Refresh"),
}

private fun action(state: CombinedLoadStates?): Action =
    when {
        state == null || state.refresh is LoadState.Loading -> Action.LOADING
        state.refresh is LoadState.Error -> Action.RETRY_REFRESH
        state.prepend is LoadState.Error -> Action.RETRY_PREPEND
        state.append is LoadState.Error -> Action.RETRY_APPEND
        state.prepend is LoadState.Loading || state.append is LoadState.Loading -> Action.LOADING
        else -> Action.REFRESH
    }

@Composable
internal fun GalleryScreen(gallery: Gallery) {
    val pages = gallery.rows.pages
    val states by pages.loadStateFlow.collectAsState()
    val action = action(states)
    SideEffect { gallery.rendered = action }
    LaunchedEffect(gallery) { gallery.pager.flow.collectLatest(pages::collectFrom) }
    Column {
        BasicText(
            text = action.label,
            modifier =
                Modifier.fillMaxWidth().height(48.dp).clickable(enabled = action != Action.LOADING) {
                    if (action == Action.REFRESH) pages.refresh() else pages.retry()
                },
        )
        ParchmentList(1L, gallery.rows, rememberShelfStateStore(), Modifier.fillMaxWidth().height(300.dp))
    }
}
