// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.viewhost

import android.database.DataSetObserver
import android.widget.FrameLayout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import mobi.parchment.showcase.data.CoastalArtworkCache
import mobi.parchment.showcase.data.buildMediaPage
import mobi.parchment.showcase.domain.stages.MediaFocusSnapshot
import mobi.parchment.widget.adapterview.RowLifecycle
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
@Config(sdk = [35])
internal class MediaViewAdapterTest {
    @Test
    fun playbackChangesRebindOnlyStatusAndNeverInvalidateTheCatalog() {
        val clips = buildMediaPage(0)
        val parent = FrameLayout(RuntimeEnvironment.getApplication())
        val cache = CoastalArtworkCache(parent.context, CoroutineScope(Dispatchers.Unconfined))
        val adapter = createMediaViewAdapter(clips, cache, 120)
        val observer = CountingObserver()
        adapter.registerDataSetObserver(observer)
        val row = adapter.getView(0, null, parent)
        val first = MediaRowStatus(clips[0].id, false, MediaFocusSnapshot(clips[0].id, clips[1].id))
        adapter.updateStatus(first)
        assertTrue(row.contentDescription.endsWith("PLAYING"))
        adapter.updateStatus(first.copy(paused = true))
        assertTrue(row.contentDescription.endsWith("PAUSED"))
        (row as RowLifecycle).onRowUnbound()
        adapter.updateStatus(first)
        assertNull(row.contentDescription)
        assertSame(row, adapter.getView(1, row, parent))
        assertTrue(row.contentDescription.endsWith("NEXT"))
        assertEquals(0, observer.count)
        cache.close()
    }

    private class CountingObserver : DataSetObserver() {
        var count = 0

        override fun onChanged() {
            count++
        }
    }
}
