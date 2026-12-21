// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.graphics.Rect
import android.view.ViewGroup
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MasonryHostTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    private val photos = Photos(CollectionRows(4_294_967_300L))
    private val model = mutableStateOf(GalleryFrame(photos, 2))

    @Test
    fun unequalPhotosUseTheShortestLaneAndKeepTheClippedEdgeOnReflow() {
        activity.scenario.onActivity(::install)
        val first = model.value.await(activity.scenario)
        assertEquals(2, first.columnCount)
        assertEquals(Rect(0, 0, 120, 240), first.bounds[0])
        assertEquals(Rect(120, 0, 240, 60), first.bounds[1])
        assertEquals(Rect(120, 60, 240, 120), first.bounds[2])
        assertEquals(1, first.columns[2])
        activity.scenario.onActivity(first::scroll)
        val changed = draw(photos, 3)
        assertSame(first.gallery, changed.gallery)
        assertEquals(3, changed.columnCount)
        assertEquals(Rect(0, -17, 80, 143), changed.bounds[0])
        assertEquals(Rect(160, -17, 240, 23), changed.bounds[2])
        assertEquals(Rect(80, 23, 160, 103), changed.bounds[3])
        assertEquals(2, changed.columns[2])
        assertEquals(1, changed.columns[3])
    }

    @Test
    fun replacingPhotosReleasesTheOldObserverAndRemovingTheGalleryReleasesTheNewOne() {
        activity.scenario.onActivity(::install)
        val first = model.value.await(activity.scenario)
        val next = draw(Photos(CollectionRows(1000L)), 2)
        assertSame(first.gallery, next.gallery)
        assertEquals(first.bounds, next.bounds)
        assertEquals(0, photos.records.observers)
        activity.scenario.onActivity(next::remove)
    }

    private fun install(screen: ShelfConsumerActivity) {
        val host = ComposeView(screen)
        host.setContent {
            val frame = model.value
            ParchmentMasonryGrid(8L, frame.photos, frame.size, rememberShelfStateStore())
            SideEffect(frame.committed::countDown)
        }
        screen.setContentView(host, ViewGroup.LayoutParams(240, 320))
    }

    private fun draw(
        items: Photos,
        columns: Int,
    ): GalleryFrame {
        val frame = GalleryFrame(items, columns)
        model.value = frame
        return frame.await(activity.scenario)
    }
}
