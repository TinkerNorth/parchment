// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.viewhost

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.StateListDrawable
import android.provider.Settings
import android.view.View
import android.widget.FrameLayout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import mobi.parchment.compose.ParchmentCarouselController
import mobi.parchment.showcase.R
import mobi.parchment.showcase.data.CoastalArtworkCache
import mobi.parchment.showcase.data.CoastalPlateDecoder
import mobi.parchment.showcase.data.CoastalPlates
import mobi.parchment.showcase.data.SHOWCASE_MILLION_ROWS
import mobi.parchment.showcase.data.TravelNote
import mobi.parchment.showcase.data.TravelNoteList
import mobi.parchment.showcase.domain.CoastFraming
import mobi.parchment.showcase.domain.CoastalDecodeKey
import mobi.parchment.widget.adapterview.RowLifecycle
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class ViewHostAdaptersAndImageTest {
    @Test
    fun travelNoteAndBackdropAdaptersBindFallbacksRecycleAndReportExtents() {
        Robolectric.buildActivity(Activity::class.java).setup().use { controller ->
            val activity = controller.get()
            val parent = FrameLayout(activity)
            val notes =
                TravelNoteList(
                    listOf(
                        TravelNote(1L, 0, "Dawn", "Tide turning", place = "Signal Point", stationCode = "SP-01"),
                        TravelNote(2L, 1, "Noon", "Quiet harbor", place = "", stationCode = ""),
                    ),
                )
            val noteAdapter = createTravelNoteAdapter(notes, fixedHeightPx = 180)
            assertEquals(2, noteAdapter.count)
            assertEquals(notes[0], noteAdapter.getItem(0))
            assertEquals(1L, noteAdapter.getItemId(0))
            assertTrue(noteAdapter.hasStableIds())
            val noteExtents = noteAdapter as ItemExtentProvider
            assertEquals(180, noteExtents.getItemExtent(0, parent, true))
            assertEquals(360L, noteExtents.getItemExtentPrefix(2, parent, true))

            val firstRow = noteAdapter.getView(0, null, parent)
            assertEquals("SP-01. Signal Point. Tide turning", firstRow.contentDescription)
            assertEquals(180, firstRow.layoutParams.height)

            // Recycled view with empty station/place uses fallback strings and preserves matching height.
            val reusedRow = noteAdapter.getView(1, firstRow, parent)
            assertSame(firstRow, reusedRow)
            assertEquals("FIELD NOTE  /  02. Chapter 2. Quiet harbor", reusedRow.contentDescription)

            // Rebinding with a different fixed height updates layoutParams.
            val tallerAdapter = createTravelNoteAdapter(notes, fixedHeightPx = 240)
            val resizedRow = tallerAdapter.getView(0, reusedRow, parent)
            assertSame(reusedRow, resizedRow)
            assertEquals(240, resizedRow.layoutParams.height)

            val plates = CoastalPlates.allAtlasPrints()
            val backdropAdapter = createTravelBackdropAdapter(plates, artworkCache = null, fixedHeightPx = 320)
            assertEquals(plates.size, backdropAdapter.count)
            assertEquals(plates[0], backdropAdapter.getItem(0))
            assertEquals(plates[0].id, backdropAdapter.getItemId(0))
            assertTrue(backdropAdapter.hasStableIds())
            val backdropExtents = backdropAdapter as ItemExtentProvider
            assertEquals(320, backdropExtents.getItemExtent(0, parent, true))
            assertEquals(640L, backdropExtents.getItemExtentPrefix(2, parent, true))

            val backdrop = backdropAdapter.getView(0, null, parent)
            assertTrue(backdrop.contentDescription.toString().contains("PLATE ${plates[0].indexLabel}"))
            val recycledBackdrop = backdropAdapter.getView(1, backdrop, parent)
            assertSame(backdrop, recycledBackdrop)
            assertTrue(recycledBackdrop is RowLifecycle)
            (recycledBackdrop as RowLifecycle).onRowUnbound()
            recycledBackdrop.onRowReleased()
        }
    }

    @Test
    fun millionAdapterReportsUniformExtentsAndRecyclesRowsAcrossHeights() {
        Robolectric.buildActivity(Activity::class.java).setup().use { controller ->
            val activity = controller.get()
            val parent = FrameLayout(activity)
            val adapter = createShowcaseMillionAdapter(rowHeightPx = 96)
            assertEquals(SHOWCASE_MILLION_ROWS, adapter.count)
            assertEquals(0, adapter.getItem(0))
            assertEquals(10_000_005L, adapter.getItemId(5))
            assertTrue(adapter.hasStableIds())
            val extents = adapter as ItemExtentProvider
            assertEquals(96, extents.getItemExtent(0, parent, true))
            assertEquals(960L, extents.getItemExtentPrefix(10, parent, true))

            val row = adapter.getView(0, null, parent)
            assertEquals(96, row.layoutParams.height)
            assertNotNull(row.contentDescription)
            val reused = adapter.getView(1, row, parent)
            assertSame(row, reused)

            val taller = createShowcaseMillionAdapter(rowHeightPx = 128)
            val resized = taller.getView(2, reused, parent)
            assertSame(reused, resized)
            assertEquals(128, resized.layoutParams.height)
        }
    }

    @Test
    fun plateImageHandlesRedundantBindsZeroSizeRecycledBitmapAndStaleDecodes() {
        Robolectric.buildActivity(Activity::class.java).setup().use { controller ->
            val activity = controller.get()
            val cache = CoastalArtworkCache(activity, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined)
            val binding = createCoastalPlateImageView(activity, cache)
            val image = binding.view
            activity.setContentView(image)

            // Binding before layout (zero size) keeps placeholder until size becomes positive.
            binding.bindArtwork(R.drawable.atlas_light, CoastFraming.Center)
            assertNull(drawnBitmap(image))

            image.layout(0, 0, 128, 128)
            val loaded = requireNotNull(drawnBitmap(image))

            // Idempotent re-bind with same resource and framing keeps existing bitmap.
            binding.bindArtwork(R.drawable.atlas_light, CoastFraming.Center)
            assertSame(loaded, drawnBitmap(image))

            // Same-or-smaller size layout reuses existing sample without clearing bitmap.
            image.layout(0, 0, 96, 96)
            assertSame(loaded, drawnBitmap(image))

            // Collapsing to zero width/height clears pixels.
            image.layout(0, 0, 0, 0)
            assertNull(drawnBitmap(image))

            // Re-layout restores pixels; recycling bitmap falls back to placeholder on draw.
            image.layout(0, 0, 128, 128)
            val reloaded = requireNotNull(drawnBitmap(image))
            reloaded.recycle()
            assertNull(drawnBitmap(image))

            // Custom decoder returning null leaves placeholder without throwing.
            val nullDecoder =
                object : CoastalPlateDecoder {
                    override fun decode(key: CoastalDecodeKey): Bitmap? = null
                }
            val nullCache =
                CoastalArtworkCache(
                    appContext = activity,
                    ownerScope = CoroutineScope(Dispatchers.Unconfined),
                    dispatcher = Dispatchers.Unconfined,
                    decoder = nullDecoder,
                )
            val nullBinding = createCoastalPlateImageView(activity, nullCache)
            val nullView = nullBinding.view
            val holder = FrameLayout(activity)
            holder.addView(nullView)
            activity.setContentView(holder)
            nullView.layout(0, 0, 128, 128)
            nullBinding.bindArtwork(R.drawable.atlas_wharf)
            assertNull(drawnBitmap(nullView))
            nullBinding.bindArtwork(0)
            assertNull(drawnBitmap(nullView))
            cache.close()
            nullCache.close()
        }
    }

    @Test
    fun coastalViewFocusCoversInsetsAndAnimatorReset() {
        Robolectric.buildActivity(Activity::class.java).setup().use { controller ->
            val activity = controller.get()
            val insetView = View(activity)
            val plainView = View(activity)
            val container = FrameLayout(activity)
            container.addView(insetView)
            container.addView(plainView)
            activity.setContentView(container)

            installCoastalViewTvFocus(insetView, cornerDp = 10, insetHorizontalPx = 4, insetVerticalPx = 6)
            assertTrue(insetView.foreground is InsetDrawable)

            installCoastalViewTvFocus(plainView, cornerDp = 10)
            assertTrue(plainView.foreground is StateListDrawable)

            val listener = requireNotNull(insetView.onFocusChangeListener)
            listener.onFocusChange(insetView, true)
            assertNotNull(insetView.getTag(R.id.showcase_focus_animator))
            resetCoastalViewFocusVisual(insetView)
            assertNull(insetView.getTag(R.id.showcase_focus_animator))
            assertEquals(1f, insetView.scaleX, 0.001f)
            assertEquals(0f, insetView.translationZ, 0.001f)
        }
    }

    @Test
    @Config(sdk = [25])
    fun coastalViewFocusHonorsDisabledSystemAnimatorsOnPreOreoSdk() {
        Robolectric.buildActivity(Activity::class.java).setup().use { controller ->
            val activity = controller.get()
            Settings.Global.putFloat(activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
            val view = View(activity)
            activity.setContentView(view)
            installCoastalViewTvFocus(view, cornerDp = 8)
            val listener = requireNotNull(view.onFocusChangeListener)
            listener.onFocusChange(view, true)
            assertEquals(1f, view.scaleX, 0.001f)
            assertEquals(1f, view.scaleY, 0.001f)
            assertNull(view.getTag(R.id.showcase_focus_animator))
            assertTrue(view.translationZ > 0f)

            listener.onFocusChange(view, false)
            assertEquals(0f, view.translationZ, 0.001f)
            resetCoastalViewFocusVisual(view)
            assertEquals(1f, view.scaleX, 0.001f)
        }
    }

    @Test
    fun resolveViewCarouselPageStateReturnsZeroOffsetWhenDetachedOrSinglePage() {
        val controller = ParchmentCarouselController(ShelfStateStore())
        assertFalse(controller.isAttached)
        assertEquals(
            ViewCarouselPageState(0, 0f),
            resolveViewCarouselPageState(controller, pageCount = 0, circular = false),
        )
        assertEquals(
            ViewCarouselPageState(0, 0f),
            resolveViewCarouselPageState(controller, pageCount = 1, circular = true),
        )
        assertEquals(
            ViewCarouselPageState(0, 0f),
            resolveViewCarouselPageState(controller, pageCount = 5, circular = false),
        )
    }

    private fun drawnBitmap(view: View): android.graphics.Bitmap? {
        val probe = DrawProbe()
        view.draw(probe)
        return probe.drawn
    }

    private class DrawProbe : Canvas() {
        var drawn: android.graphics.Bitmap? = null

        override fun drawBitmap(
            bitmap: android.graphics.Bitmap,
            matrix: Matrix,
            paint: Paint?,
        ) {
            drawn = bitmap
        }
    }
}
