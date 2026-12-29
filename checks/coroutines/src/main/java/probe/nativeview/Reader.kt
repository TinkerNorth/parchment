// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package probe.nativeview

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import mobi.parchment.coroutines.WorkingRangeEvent
import mobi.parchment.coroutines.asDiffExecutor
import mobi.parchment.coroutines.awaitSmoothScrollToItemId
import mobi.parchment.coroutines.awaitSmoothScrollToPosition
import mobi.parchment.coroutines.checkedItemIds
import mobi.parchment.coroutines.submitListAndAwait
import mobi.parchment.coroutines.viewportStates
import mobi.parchment.coroutines.workingRangeEvents
import mobi.parchment.coroutines.workingRangeSnapshots
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.AsyncListAdapter
import mobi.parchment.widget.adapterview.ScrollCompletion.Outcome
import mobi.parchment.widget.adapterview.SnapAlignment
import mobi.parchment.widget.adapterview.ViewportState
import mobi.parchment.widget.adapterview.WorkingRangeSnapshot
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView
import mobi.parchment.widget.adapterview.gridview.GridView
import mobi.parchment.widget.adapterview.listview.ListView
import java.util.concurrent.Executor

fun observe(view: AbstractAdapterView<*, *>): Flow<ViewportState> = view.viewportStates()

fun observeChecked(view: AbstractAdapterView<*, *>): Flow<List<Long>> = view.checkedItemIds()

fun observeWorkingRange(view: AbstractAdapterView<*, *>): Flow<WorkingRangeSnapshot> = view.workingRangeSnapshots()

fun observeWorkingRangeEvents(view: AbstractAdapterView<*, *>): Flow<WorkingRangeEvent> = view.workingRangeEvents()

fun diffExecutor(dispatcher: CoroutineDispatcher): Executor = dispatcher.asDiffExecutor()

suspend fun <T> submit(
    adapter: AsyncListAdapter<T>,
    items: List<T>?,
): Boolean = adapter.submitListAndAwait(items)

suspend fun seek(
    view: AbstractAdapterView<*, *>,
    position: Int,
): Outcome? = view.awaitSmoothScrollToPosition(position = position)

suspend fun seekListItem(
    view: ListView<*>,
    itemId: Long,
    alignment: SnapAlignment? = null,
): Outcome? = view.awaitSmoothScrollToItemId(itemId = itemId, alignment = alignment)

suspend fun seekGridItem(
    view: GridView<*>,
    itemId: Long,
    alignment: SnapAlignment? = null,
): Outcome? = view.awaitSmoothScrollToItemId(itemId = itemId, alignment = alignment)

suspend fun seekPatternItem(
    view: GridPatternView<*>,
    itemId: Long,
    alignment: SnapAlignment? = null,
): Outcome? = view.awaitSmoothScrollToItemId(itemId = itemId, alignment = alignment)
