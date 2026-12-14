// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Adapter
import android.widget.BaseAdapter
import android.widget.TextView
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingSource
import androidx.paging.PagingState
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager
import mobi.parchment.widget.adapterview.gridpatternview.PatternSnapHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-mdpi")
class PreviewBridgeTest {
    @Test
    fun configureInstallsHorizontalPatternAndSnapHelper() {
        val context = RuntimeEnvironment.getApplication()
        val recyclerView = RecyclerView(context)
        BridgeFragments.configure(recyclerView, StableTileAdapter(listOf(1L, 2L, 3L, 4L, 5L, 6L)))

        assertTrue(recyclerView.layoutManager is PatternLayoutManager)
        assertTrue(recyclerView.onFlingListener is PatternSnapHelper)

        recyclerView.measure(
            View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.EXACTLY),
        )
        recyclerView.layout(0, 0, 640, 240)

        fun tile(index: Int): View =
            requireNotNull(recyclerView.layoutManager?.findViewByPosition(index)) {
                "Expected laid-out horizontal tile at position $index"
            }

        val hero = tile(0)
        val topRight = tile(1)
        val bottomRight = tile(2)
        val repeatHero = tile(3)
        assertEquals(hero.top, topRight.top)
        assertEquals(hero.bottom, bottomRight.bottom)
        assertEquals(hero.height, topRight.height + 8 + bottomRight.height)
        assertEquals(hero.right + 8, topRight.left)
        assertEquals(topRight.left, bottomRight.left)
        assertEquals(topRight.bottom + 8, bottomRight.top)
        assertEquals(hero.height, repeatHero.height)
    }

    @Test
    fun pairSynchronizesRecyclerViewForegroundWithBackgroundScenes() {
        Robolectric.buildActivity(BridgeFragments::class.java).use { controller ->
            val screen = controller.setup().get()
            val foreground = RecyclerView(screen)
            val verticalGroup = GridPatternGroupDefinition(
                true,
                listOf(GridPatternItemDefinition(0, 0, 1, 1)),
            )
            val layoutManager = PatternLayoutManager(
                RecyclerView.VERTICAL,
                0,
                1f,
                listOf(verticalGroup),
            )
            val noteIds = longArrayOf(101L, 201L, 301L)
            val matchingPrintIds = longArrayOf(14L, 14L, 27L)
            val notes = StableTileAdapter(noteIds.toList())
            val background = GridPatternView<Adapter>(screen)
            background.addGridPatternGroupDefinition(listOf(GridPatternItemDefinition(0, 0, 1, 1)))
            val prints = SceneAdapter(listOf(14L to "Headland", 27L to "Estuary"))

            val stage = screen.pair(
                foreground,
                layoutManager,
                notes,
                background,
                prints,
                noteIds,
                matchingPrintIds,
            )

            assertEquals(2, stage.childCount)
            stage.measure(
                View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
            )
            stage.layout(0, 0, 360, 360)
            stage.viewTreeObserver.dispatchOnPreDraw()

            assertEquals(1, background.childCount)
            assertEquals("Headland", (background.getChildAt(0) as TextView).text.toString())

            foreground.scrollBy(0, 720)
            stage.viewTreeObserver.dispatchOnPreDraw()

            assertEquals(1, background.childCount)
            assertEquals("Estuary", (background.getChildAt(0) as TextView).text.toString())
        }
    }

    @Test
    fun placeholderBindsLoadedPrintsAndNullPlaceholders() {
        val context = RuntimeEnvironment.getApplication()
        val firstPrint = BridgeFragments.Print()
        val secondPrint = BridgeFragments.Print()
        val adapter = RecordingPrints()
        val recyclerView = RecyclerView(context)
        val group = GridPatternGroupDefinition(true, listOf(GridPatternItemDefinition(0, 0, 1, 1)))
        recyclerView.layoutManager = PatternLayoutManager(RecyclerView.VERTICAL, 0, 0.25f, listOf(group))
        recyclerView.itemAnimator = null
        recyclerView.adapter = adapter

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val pager = Pager(
            config = PagingConfig(
                pageSize = 2,
                prefetchDistance = 1,
                enablePlaceholders = true,
                initialLoadSize = 2,
            ),
            pagingSourceFactory = { PartialPrintsSource(listOf(firstPrint, secondPrint)) },
        )

        try {
            scope.launch {
                pager.flow.collectLatest { data ->
                    adapter.submitData(data)
                }
            }

            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8)
            while (adapter.itemCount < 4 && System.nanoTime() < deadline) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                recyclerView.measure(
                    View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY),
                )
                recyclerView.layout(0, 0, 360, 600)
                if (adapter.itemCount < 4) Thread.sleep(10L)
            }
            if (adapter.itemCount != 4) {
                fail("Expected 2 loaded prints plus 2 placeholders, got itemCount=${adapter.itemCount}")
            }

            assertSame(firstPrint, adapter.peek(0))
            assertSame(secondPrint, adapter.peek(1))
            assertNull(adapter.peek(2))
            assertNull(adapter.peek(3))

            val holder = RecordingPrintHolder(TextView(context))
            adapter.onBindViewHolder(holder, 0)
            assertSame(firstPrint, holder.boundPrint)
            assertEquals(1, holder.printCalls)
            assertEquals(0, holder.placeholderCalls)

            adapter.onBindViewHolder(holder, 2)
            assertEquals(1, holder.printCalls)
            assertEquals(1, holder.placeholderCalls)
        } finally {
            scope.cancel()
        }
    }

    private class PartialPrintsSource(private val loaded: List<BridgeFragments.Print>) :
        PagingSource<Int, BridgeFragments.Print>() {
        override fun getRefreshKey(state: PagingState<Int, BridgeFragments.Print>): Int? = null

        override suspend fun load(params: LoadParams<Int>): LoadResult<Int, BridgeFragments.Print> {
            return if (params is LoadParams.Refresh) {
                LoadResult.Page(
                    data = loaded,
                    prevKey = null,
                    nextKey = 1,
                    itemsBefore = 0,
                    itemsAfter = 2,
                )
            } else {
                LoadResult.Error(IllegalStateException("Leave trailing positions as placeholders"))
            }
        }
    }

    private class RecordingPrintHolder(itemView: View) : BridgeFragments.PrintHolder(itemView) {
        var boundPrint: BridgeFragments.Print? = null
        var printCalls: Int = 0
        var placeholderCalls: Int = 0

        override fun showPlaceholder() {
            placeholderCalls += 1
        }

        override fun showPrint(print: BridgeFragments.Print) {
            boundPrint = print
            printCalls += 1
        }
    }

    private class RecordingPrints : BridgeFragments.Prints(PrintDiff()) {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): BridgeFragments.PrintHolder =
            RecordingPrintHolder(TextView(parent.context))
    }

    private class PrintDiff : DiffUtil.ItemCallback<BridgeFragments.Print>() {
        override fun areItemsTheSame(
            oldItem: BridgeFragments.Print,
            newItem: BridgeFragments.Print,
        ): Boolean = oldItem === newItem

        override fun areContentsTheSame(
            oldItem: BridgeFragments.Print,
            newItem: BridgeFragments.Print,
        ): Boolean = oldItem === newItem
    }

    private class StableTileAdapter(private val ids: List<Long>) :
        RecyclerView.Adapter<TileHolder>() {
        init {
            setHasStableIds(true)
        }

        override fun getItemCount(): Int = ids.size

        override fun getItemId(position: Int): Long = ids[position]

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): TileHolder =
            TileHolder(TextView(parent.context))

        override fun onBindViewHolder(holder: TileHolder, position: Int) {
            holder.label.text = "Note ${ids[position]}"
        }
    }

    private class TileHolder(val label: TextView) : RecyclerView.ViewHolder(label)

    private class SceneAdapter(private val scenes: List<Pair<Long, String>>) : BaseAdapter() {
        override fun getCount(): Int = scenes.size

        override fun getItem(position: Int): String = scenes[position].second

        override fun hasStableIds(): Boolean = true

        override fun getItemId(position: Int): Long = scenes[position].first

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = (convertView as? TextView) ?: TextView(parent.context)
            view.text = scenes[position].second
            return view
        }
    }
}
