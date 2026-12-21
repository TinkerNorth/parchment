// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast

import GalleryLayout
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import installGallery
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-mdpi")
class BridgeTest {
    @Test
    fun bothInstallersRenderOneWideTileAboveAPairAndRepeatForSevenItems() {
        val inflater = LayoutInflater.from(RuntimeEnvironment.getApplication())
        for (useJava in listOf(false, true)) {
            val gallery = inflater.inflate(R.layout.gallery, null) as RecyclerView
            val snap = if (useJava) GalleryLayout.install(gallery) else installGallery(gallery)
            gallery.adapter = TileAdapter(7)
            gallery.measure(
                View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY),
            )
            gallery.layout(0, 0, 360, 1200)

            val contentWidth = 360 - gallery.paddingLeft - gallery.paddingRight
            assertEquals(328, contentWidth)

            fun tile(index: Int): View =
                requireNotNull(gallery.layoutManager?.findViewByPosition(index)) {
                    "Expected laid-out tile at adapter position $index"
                }

            assertEquals(contentWidth, tile(0).width)
            assertEquals(tile(0).bottom + 8, tile(1).top)
            assertEquals(tile(1).top, tile(2).top)
            assertEquals(tile(1).right + 8, tile(2).left)
            assertEquals(tile(1).width, tile(2).width)
            assertEquals(contentWidth, tile(1).width + 8 + tile(2).width)
            assertEquals(contentWidth, tile(3).width)
            assertEquals(contentWidth, tile(6).width)
            snap.attachToRecyclerView(null)
        }
    }

    @Test
    fun switchingInstallersReleasesTheFlingListener() {
        val inflater = LayoutInflater.from(RuntimeEnvironment.getApplication())
        val gallery = inflater.inflate(R.layout.gallery, null) as RecyclerView
        val kotlinSnap = installGallery(gallery)
        assertTrue(gallery.layoutManager is PatternLayoutManager)
        assertSame(kotlinSnap, gallery.onFlingListener)
        kotlinSnap.attachToRecyclerView(null)
        assertNull(gallery.onFlingListener)
        val javaSnap = GalleryLayout.install(gallery)
        assertTrue(gallery.layoutManager is PatternLayoutManager)
        assertSame(javaSnap, gallery.onFlingListener)
        javaSnap.attachToRecyclerView(null)
        assertNull(gallery.onFlingListener)
    }

    private class TileAdapter(
        private val count: Int,
    ) : RecyclerView.Adapter<TileHolder>() {
        override fun getItemCount(): Int = count

        override fun onCreateViewHolder(
            parent: ViewGroup,
            type: Int,
        ): TileHolder = TileHolder(TextView(parent.context))

        override fun onBindViewHolder(
            holder: TileHolder,
            position: Int,
        ) {
            holder.label.text = "Tile $position"
        }
    }

    private class TileHolder(
        val label: TextView,
    ) : RecyclerView.ViewHolder(label)
}
