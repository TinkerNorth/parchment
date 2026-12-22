// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package probe.nativeview

import kotlinx.coroutines.flow.Flow
import mobi.parchment.coroutines.awaitSmoothScrollToPosition
import mobi.parchment.coroutines.viewportStates
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.ScrollCompletion.Outcome
import mobi.parchment.widget.adapterview.ViewportState

fun observe(view: AbstractAdapterView<*, *>): Flow<ViewportState> = view.viewportStates()

suspend fun seek(
    view: AbstractAdapterView<*, *>,
    position: Int,
): Outcome? = view.awaitSmoothScrollToPosition(position = position)
