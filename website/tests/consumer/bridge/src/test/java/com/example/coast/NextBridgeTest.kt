// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager
import mobi.parchment.widget.adapterview.gridpatternview.PatternSnapHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-mdpi")
class NextBridgeTest {
    @Test
    fun configureInstallsHorizontalPatternAndSnapHelper() {
        val context = RuntimeEnvironment.getApplication()
        val recyclerView = RecyclerView(context)
        NextBridgeManager.configure(recyclerView, StableTileAdapter(listOf(1L, 2L, 3L, 4L, 5L, 6L)))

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

    private class StableTileAdapter(
        private val ids: List<Long>,
    ) : RecyclerView.Adapter<TileHolder>() {
        init {
            setHasStableIds(true)
        }

        override fun getItemCount(): Int = ids.size

        override fun getItemId(position: Int): Long = ids[position]

        override fun onCreateViewHolder(
            parent: ViewGroup,
            viewType: Int,
        ): TileHolder = TileHolder(TextView(parent.context))

        override fun onBindViewHolder(
            holder: TileHolder,
            position: Int,
        ) {
            holder.label.text = "Note ${ids[position]}"
        }
    }

    private class TileHolder(
        val label: TextView,
    ) : RecyclerView.ViewHolder(label)
}
