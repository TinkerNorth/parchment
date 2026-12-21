// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.Adapter
import androidx.core.view.allViews
import androidx.core.view.children
import androidx.core.view.isEmpty
import androidx.test.core.app.ActivityScenario
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.masonrygridview.MasonryItemAspectRatios
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

internal class Photos(
    val records: CollectionRows,
    private val total: Int = records.count,
) : Adapter by records,
    MasonryItemAspectRatios {
    override fun getCount(): Int = total

    override fun getItemAspectRatio(position: Int): Float =
        when (position % 4) {
            0 -> 0.5f
            1, 2 -> 2f
            else -> 1f
        }
}

internal class GalleryFrame(
    val photos: Photos,
    val size: Int,
) : ViewTreeObserver.OnPreDrawListener {
    val committed = CountDownLatch(1)
    private val drawn = CountDownLatch(1)
    lateinit var gallery: AbstractAdapterView<*, *>
    val bounds = mutableMapOf<Int, Rect>()
    val columns = mutableMapOf<Int, Int>()
    var columnCount = 0

    fun await(activity: ActivityScenario<ShelfConsumerActivity>): GalleryFrame {
        assertTrue("Gallery committed", committed.await(8, TimeUnit.SECONDS))
        activity.onActivity(::observe)
        assertTrue("Gallery drew", drawn.await(8, TimeUnit.SECONDS))
        activity.onActivity(::capture)
        return this
    }

    private fun observe(screen: ShelfConsumerActivity) {
        gallery = find(screen)
        gallery.viewTreeObserver.addOnPreDrawListener(this)
        gallery.invalidate()
    }

    override fun onPreDraw(): Boolean {
        if (gallery.isLayoutRequested || gallery.isEmpty()) {
            gallery.postInvalidateOnAnimation()
            return true
        }
        gallery.viewTreeObserver.removeOnPreDrawListener(this)
        drawn.countDown()
        return true
    }

    private fun capture(screen: ShelfConsumerActivity) {
        assertSame(gallery, find(screen))
        assertSame(photos, gallery.adapter)
        columnCount = requireNotNull(gallery.createAccessibilityNodeInfo().collectionInfo).columnCount
        for (tile in gallery.children) {
            val position = gallery.getPositionForView(tile)
            val box = Rect(tile.left, tile.top, tile.right, tile.bottom)
            assertNull(bounds.put(position, box))
            columns[position] = requireNotNull(tile.createAccessibilityNodeInfo().collectionItemInfo).columnIndex
        }
    }

    fun scroll(screen: ShelfConsumerActivity) {
        assertSame(gallery, find(screen))
        assertEquals(17, gallery.scrollByPixels(17))
    }

    fun remove(screen: ShelfConsumerActivity) {
        screen.setContentView(View(screen))
        assertNull(gallery.adapter)
        assertEquals(0, photos.records.observers)
    }

    private fun find(screen: ShelfConsumerActivity): AbstractAdapterView<*, *> =
        screen
            .findViewById<ViewGroup>(android.R.id.content)
            .allViews
            .filterIsInstance<AbstractAdapterView<*, *>>()
            .single()
}
