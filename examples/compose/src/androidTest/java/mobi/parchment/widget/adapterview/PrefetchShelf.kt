// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.Adapter
import mobi.parchment.widget.adapterview.listview.ListLayoutManager
import mobi.parchment.widget.adapterview.listview.ListView

internal class PrefetchShelf(
    context: Context,
) : ListView<Adapter>(context) {
    override fun getAdapterViewInitializer(
        context: Context,
        attributes: AttributeSet?,
    ): AdapterViewInitializer<View> {
        val recycler = FrameBudgetRecycler()
        val options =
            LayoutManagerAttributes(
                false,
                false,
                false,
                0,
                SnapPosition.onScreen,
                false,
                0,
                false,
                false,
                false,
            )
        val layout = ListLayoutManager(this, this, recycler, options)
        return createAdapterViewInitializer(context, false, recycler, layout, false, null, 0)
    }

    fun prefetchWithExpiredDeadline() = sceneLayout().mPrefetch.prefetchAdjacent(-width, 0L)

    fun scheduleNextCard() = AdjacentPrefetch.create(this, sceneLayout()).schedule(-width)

    fun cachedCard(position: Int): View? = sceneLayout().adapterViewManager.peekBoundView(position)

    private class FrameBudgetRecycler : AdapterViewManager() {
        // A slow emulator may legitimately miss the frame budget before the first Compose bind.
        override fun nanoTime() = 0L
    }
}
