// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.Intent
import android.graphics.Color
import android.provider.Settings
import android.widget.CheckBox
import android.widget.RadioGroup
import android.widget.Spinner
import androidx.compose.ui.platform.ComposeView
import androidx.core.graphics.get
import androidx.core.net.toUri
import androidx.core.view.allViews
import androidx.core.view.drawToBitmap
import androidx.core.view.isNotEmpty
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mobi.parchment.compose.test.R
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView
import mobi.parchment.widget.adapterview.justifiedgridview.JustifiedGridView
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class GalleryLaunchTest {
    @Test
    fun bothLaunchFormsOpenTheSameMasonryPrintsInEachRenderer() {
        val views = open(gallery().putExtra("scene", "masonry-views"), R.id.gallery_views)
        val compose = open(gallery().putExtra("scene", "masonry-compose"), R.id.gallery_compose)
        assertEquals(views.copy(renderer = R.id.gallery_compose), compose)
        assertEquals(views, open(link("masonry-views"), R.id.gallery_views))
        assertEquals(compose, open(link("masonry-compose"), R.id.gallery_compose))
    }

    @Test
    fun recreationKeepsTheLatestSelection() {
        ActivityScenario.launch<GalleryActivity>(link("masonry-compose")).use { activity ->
            val initial = activity.masonry(R.id.gallery_compose)
            activity.recreate()
            assertEquals(initial, activity.masonry(R.id.gallery_compose))
            activity.onActivity(::chooseViews)
            val changed = activity.masonry(R.id.gallery_views)
            activity.recreate()
            assertEquals(changed, activity.masonry(R.id.gallery_views))
        }
    }

    @Test
    fun recreationKeepsTheEditedLayoutAndAlbumAfterAnExtraLaunch() {
        val request = gallery().putExtra("scene", "masonry-views")
        ActivityScenario.launch<GalleryActivity>(request).use { activity ->
            activity.masonry(R.id.gallery_views)
            activity.onActivity { screen ->
                screen.findViewById<Spinner>(R.id.gallery_picker).setSelection(GalleryLayout.JUSTIFIED.ordinal)
                screen.findViewById<CheckBox>(R.id.gallery_sample).performClick()
            }
            activity.assertShortRows()
            activity.recreate()
            activity.assertShortRows()
        }
    }

    private fun ActivityScenario<GalleryActivity>.assertShortRows() {
        val host = content(GalleryLayout.JUSTIFIED, R.id.gallery_views, sample = true)
        runBlocking(Dispatchers.Main) {
            val rows = host.allViews.filterIsInstance<JustifiedGridView<*>>()
            host.awaitPhotoLayout(compose = false) {
                val grid = rows.singleOrNull()
                grid != null && grid.isShown && grid.isNotEmpty() && !grid.isLayoutRequested
            }
            assertEquals(5, rows.single().adapter.count)
        }
    }

    @Test
    fun missingInvalidAndConflictingSelectionsKeepTheOriginalPatternGrid() {
        val requests =
            listOf(
                gallery(),
                gallery().putExtra("scene", "masonry"),
                gallery().putExtra("scene", 4),
                link("masonry-compose?extra"),
                link("masonry-compose").setData("parchment://other/masonry-compose".toUri()),
                link("masonry-compose").setAction(Intent.ACTION_SEND),
                link("masonry-compose").putExtra("scene", "masonry-views"),
                link("masonry-compose").putExtra("scene", "masonry-compose"),
                link("unknown").putExtra("scene", "masonry-views"),
            )
        for (request in requests) {
            ActivityScenario.launch<GalleryActivity>(request).use { activity ->
                val host = activity.content(GalleryLayout.PATTERN, R.id.gallery_views)
                runBlocking(Dispatchers.Main) {
                    val pattern = host.allViews.filterIsInstance<GridPatternView<*>>().single()
                    assertEquals(48, pattern.adapter.count)
                }
            }
        }
    }

    private fun gallery(): Intent {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        return Intent(context, GalleryActivity::class.java)
    }

    private fun link(scene: String): Intent =
        gallery()
            .setAction(Intent.ACTION_VIEW)
            .setData("parchment://gallery/$scene".toUri())

    private fun chooseViews(screen: GalleryActivity) {
        screen.findViewById<RadioGroup>(R.id.gallery_renderer).check(R.id.gallery_views)
    }

    private fun open(
        request: Intent,
        renderer: Int,
    ): Frame = ActivityScenario.launch<GalleryActivity>(request).use { it.masonry(renderer) }

    private fun ActivityScenario<GalleryActivity>.masonry(renderer: Int): Frame {
        val host = content(GalleryLayout.MASONRY, renderer)
        return runBlocking(Dispatchers.Main) {
            val image = host.drawToBitmap()
            val views = host.allViews.filterIsInstance<AbstractAdapterView<*, *>>()
            val prints =
                if (renderer == R.id.gallery_views) {
                    galleryViews(host, views.single() as MasonryGridView<*>)
                } else {
                    assertTrue(views.none())
                    galleryCompose(host)
                }
            val cover = prints.getValue(0L)
            assertEquals(0, cover.artwork.top)
            assertEquals(0, cover.artwork.left)
            val inset = (4 * host.resources.displayMetrics.density).roundToInt()
            val x = cover.artwork.center.x
            val fill = Color.BLACK or 0x235D62
            assertTrue(cover.label, cover.clip.bottom > inset)
            assertNotEquals(cover.label, fill, image[x, inset - 1])
            assertEquals(cover.label, fill, image[x, inset])
            val scale = Settings.Global.getString(host.context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE)
            Frame(renderer, scale, prints)
        }
    }

    private fun ActivityScenario<GalleryActivity>.content(
        layout: GalleryLayout,
        renderer: Int,
        sample: Boolean = false,
    ): ComposeView {
        val screen = runBlocking { suspendCoroutine<GalleryActivity> { onActivity(it::resume) } }
        return runBlocking(Dispatchers.Main) {
            val host = screen.findViewById<ComposeView>(R.id.gallery_content)
            withTimeout(8_000) {
                do {
                    awaitFrame()
                } while (!host.isLaidOut || host.isLayoutRequested)
            }
            assertEquals(layout.ordinal, screen.findViewById<Spinner>(R.id.gallery_picker).selectedItemPosition)
            assertEquals(renderer, screen.findViewById<RadioGroup>(R.id.gallery_renderer).checkedRadioButtonId)
            assertEquals(sample, screen.findViewById<CheckBox>(R.id.gallery_sample).isChecked)
            host
        }
    }

    private data class Frame(
        val renderer: Int,
        val animatorScale: String?,
        val prints: Map<Long, GalleryPrint>,
    )
}
