// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.graphics.Rect
import android.view.ViewGroup
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class JustifiedHostTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    private val album = Photos(CollectionRows(4_294_967_300L), 3)
    private val model = mutableStateOf(GalleryFrame(album, 108))
    private val direction = mutableStateOf(LayoutDirection.Ltr)

    @Test
    fun changingTheTargetJoinsThePartialRowAndReversingDirectionMirrorsTheCards() {
        activity.scenario.onActivity(::install)
        val first = model.value.await(activity.scenario)
        assertEquals(Rect(0, 0, 54, 108), first.bounds[0])
        assertEquals(Rect(54, 0, 270, 108), first.bounds[1])
        assertEquals(Rect(0, 108, 216, 216), first.bounds[2])
        assertEquals(0, first.columns[2])

        val joined = draw(album, 60)
        assertSame(first.gallery, joined.gallery)
        assertEquals(Rect(0, 0, 30, 60), joined.bounds[0])
        assertEquals(Rect(30, 0, 150, 60), joined.bounds[1])
        assertEquals(Rect(150, 0, 270, 60), joined.bounds[2])
        assertEquals(2, joined.columns[2])
        direction.value = LayoutDirection.Rtl
        val mirrored = draw(album, 60)
        assertSame(first.gallery, mirrored.gallery)
        assertEquals(Rect(240, 0, 270, 60), mirrored.bounds[0])
        assertEquals(Rect(0, 0, 120, 60), mirrored.bounds[2])

        val partial = draw(album, 108)
        assertSame(first.gallery, partial.gallery)
        assertEquals(Rect(216, 0, 270, 108), partial.bounds[0])
        assertEquals(Rect(0, 0, 216, 108), partial.bounds[1])
        assertEquals(Rect(54, 108, 270, 216), partial.bounds[2])
    }

    @Test
    fun aLargerAlbumRestoresItsClippedFirstRowAfterAHeightChange() {
        activity.scenario.onActivity(::install)
        val original = model.value.await(activity.scenario)
        val photos = Photos(CollectionRows(1000L))
        val first = draw(photos, 108)
        assertSame(original.gallery, first.gallery)
        assertEquals(0, album.records.observers)
        activity.scenario.onActivity(first::scroll)
        val changed = draw(photos, 60)
        assertEquals(-17, changed.bounds.getValue(0).top)
        assertEquals(270, changed.bounds.getValue(2).right)
        activity.scenario.onActivity(changed::remove)
    }

    private fun install(screen: ShelfConsumerActivity) {
        val host = ComposeView(screen)
        host.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction.value) {
                val frame = model.value
                ParchmentJustifiedGrid(9L, frame.photos, frame.size, rememberShelfStateStore())
                SideEffect(frame.committed::countDown)
            }
        }
        screen.setContentView(host, ViewGroup.LayoutParams(270, 320))
    }

    private fun draw(
        photos: Photos,
        height: Int,
    ): GalleryFrame {
        val frame = GalleryFrame(photos, height)
        model.value = frame
        return frame.await(activity.scenario)
    }
}
