// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.viewhost

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import mobi.parchment.showcase.R
import mobi.parchment.showcase.data.CoastalArtworkCache
import mobi.parchment.showcase.data.ViewRowSpec
import mobi.parchment.showcase.data.ViewRowSpecList
import mobi.parchment.widget.adapterview.RowLifecycle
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
internal class CoastalPlateRowTest {
    @Test
    fun fullBleedWrapperForwardsBindingLossAndReleaseToCard() {
        verifyRowLifetime(fullBleed = true)
    }

    @Test
    fun thumbnailRowLosesArtworkOnUnbindAndRelease() {
        verifyRowLifetime(fullBleed = false)
    }

    @Test
    fun detachDropsPixelsButKeepsTheBindingForReattachment() {
        Robolectric.buildActivity(Activity::class.java).setup().use { controller ->
            val activity = controller.get()
            val cache = CoastalArtworkCache(activity, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined)
            val bitmap = warm(cache)
            val binding = createCoastalPlateImageView(activity, cache)
            val image = binding.view
            val parent = FrameLayout(activity)
            activity.setContentView(parent)
            parent.addView(image)
            image.layout(0, 0, 128, 128)
            binding.bindArtwork(R.drawable.atlas_light)
            assertSame(bitmap, drawnBitmap(image))
            parent.removeView(image)
            assertNull(drawnBitmap(image))
            parent.addView(image)
            assertSame(bitmap, drawnBitmap(image))
            cache.close()
        }
    }

    @Test
    fun unhostedRowsStayPlaceholdersUntilTheyAttachToAWindowProvidingArtwork() {
        Robolectric.buildActivity(Activity::class.java).setup().use { controller ->
            val activity = controller.get()
            val spec = ViewRowSpec(1L, "Light", artworkRes = R.drawable.atlas_light, fullBleedArtwork = true)
            val parent = FrameLayout(activity)
            val row = ShowcaseViewAdapter(ViewRowSpecList(listOf(spec))).getView(0, null, parent)
            parent.addView(row)
            val image = requireNotNull(findImage(row))
            image.layout(0, 0, 128, 128)
            assertNull(drawnBitmap(image))
            activity.setContentView(parent)
            assertNull(drawnBitmap(image))
            parent.removeView(row)
            val cache = CoastalArtworkCache(activity, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined)
            activity.window.decorView.setTag(R.id.showcase_artwork_cache, cache)
            parent.addView(row)
            assertNotNull(drawnBitmap(image))
            cache.close()
        }
    }

    @Test
    fun windowTrimDropsVisiblePixelsAndResumeReloadsTheCurrentBinding() {
        Robolectric.buildActivity(Activity::class.java).setup().use { controller ->
            val activity = controller.get()
            val cache = CoastalArtworkCache(activity, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined)
            activity.window.decorView.setTag(R.id.showcase_artwork_cache, cache)
            val binding = createCoastalPlateImageView(activity)
            val image = binding.view
            activity.setContentView(image)
            image.layout(0, 0, 128, 128)
            binding.bindArtwork(R.drawable.atlas_light)
            val original = requireNotNull(drawnBitmap(image))
            cache.onTrimMemory(20)
            assertNull(drawnBitmap(image))
            assertFalse(original.isRecycled)
            binding.bindArtwork(R.drawable.atlas_arch)
            assertNull(drawnBitmap(image))
            cache.resume()
            assertSame(requireNotNull(cache.peek(R.drawable.atlas_arch, 4)), drawnBitmap(image))
            binding.onRowUnbound()
            cache.clear()
            assertNull(drawnBitmap(image))
            cache.close()
        }
    }

    @Test
    fun publicationRowsMeasureBothLinesAtDoubleFontScale() {
        Robolectric.buildActivity(Activity::class.java).setup().use { controller ->
            val activity = controller.get()
            val config = Configuration(activity.resources.configuration).apply { fontScale = 2f }
            val context = activity.createConfigurationContext(config)
            val cache = CoastalArtworkCache(context, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined)
            val spec = ViewRowSpec(1L, "A long title for the coastal publication", subtitle = "A short subtitle")
            val parent = FrameLayout(context)
            val row = ShowcaseViewAdapter(ViewRowSpecList(listOf(spec)), cache).getView(0, null, parent)
            parent.addView(row)
            parent.measure(
                View.MeasureSpec.makeMeasureSpec(coastalDpToPx(context, 240), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(coastalDpToPx(context, 400), View.MeasureSpec.AT_MOST),
            )
            parent.layout(0, 0, parent.measuredWidth, parent.measuredHeight)
            val subtitle = requireNotNull(findText(row, spec.subtitle))
            assertTrue("Subtitle is clipped at double font scale", subtitle.height >= subtitle.lineHeight)
            cache.close()
        }
    }

    @Test
    fun updatingStatusPreservesArtworkAndAnnouncesTheNewBadge() {
        Robolectric.buildActivity(Activity::class.java).setup().use { controller ->
            val activity = controller.get()
            val cache = CoastalArtworkCache(activity, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined)
            val spec = ViewRowSpec(1L, "Light", artworkRes = R.drawable.atlas_light, subtitle = "Coast")
            val parent = FrameLayout(activity)
            activity.setContentView(parent)
            val row = ShowcaseViewAdapter(ViewRowSpecList(listOf(spec)), cache).getView(0, null, parent)
            parent.addView(row)
            val image = requireNotNull(findImage(row))
            image.layout(0, 0, 128, 128)
            val first = requireNotNull(drawnBitmap(image))
            val holder = row.tag as CoastalRowViewHolder
            holder.bindStatus(spec.copy(selected = true, badge = "Playing"), 3, 3)
            assertEquals("Light. Coast. Playing", row.contentDescription)
            assertSame(first, drawnBitmap(image))
            holder.bindStatus(spec, 3, 3)
            assertEquals("Light. Coast", row.contentDescription)
            assertSame(first, drawnBitmap(image))
            cache.close()
        }
    }

    private fun findText(
        view: View,
        label: String,
    ): TextView? =
        when (view) {
            is TextView -> view.takeIf { it.text.toString() == label }
            is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { findText(view.getChildAt(it), label) }
            else -> null
        }

    private fun verifyRowLifetime(fullBleed: Boolean) {
        Robolectric.buildActivity(Activity::class.java).setup().use { controller ->
            val activity = controller.get()
            val cache = CoastalArtworkCache(activity, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined)
            val bitmap = warm(cache)
            val spec = ViewRowSpec(1L, "Light", artworkRes = R.drawable.atlas_light, fullBleedArtwork = fullBleed)
            val adapter = ShowcaseViewAdapter(ViewRowSpecList(listOf(spec)), cache)
            val parent = FrameLayout(activity)
            activity.setContentView(parent)
            val row = adapter.getView(0, null, parent)
            parent.addView(row)
            val image = requireNotNull(findImage(row))
            image.layout(0, 0, 128, 128)
            assertNotNull(drawnBitmap(image))
            assertTrue("Adapter must return a row with lifecycle callbacks", row is RowLifecycle)
            val lifecycle = row as RowLifecycle
            lifecycle.onRowUnbound()
            assertNull(drawnBitmap(image))
            assertSame(row, adapter.getView(0, row, parent))
            assertSame(bitmap, drawnBitmap(image))
            lifecycle.onRowReleased()
            assertNull(drawnBitmap(image))
            assertFalse(bitmap.isRecycled)
            cache.close()
        }
    }

    private fun warm(cache: CoastalArtworkCache): Bitmap =
        runBlocking {
            requireNotNull(cache.load(R.drawable.atlas_light, 1))
        }

    private fun findImage(view: View): View? =
        when (view) {
            is CoastalPlateImage -> view.view
            is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { findImage(view.getChildAt(it)) }
            else -> null
        }

    private fun drawnBitmap(view: View): Bitmap? {
        val probe = DrawProbe()
        view.draw(probe)
        return probe.drawn
    }

    private class DrawProbe : Canvas() {
        var drawn: Bitmap? = null

        override fun drawBitmap(
            bitmap: Bitmap,
            matrix: Matrix,
            paint: Paint?,
        ) {
            drawn = bitmap
        }
    }
}
