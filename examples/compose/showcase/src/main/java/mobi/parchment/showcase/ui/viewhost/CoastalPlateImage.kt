// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.viewhost

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.view.View
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import mobi.parchment.showcase.R
import mobi.parchment.showcase.data.CoastalArtworkCache
import mobi.parchment.showcase.data.CoastalPlates
import mobi.parchment.showcase.domain.CoastFraming
import mobi.parchment.showcase.domain.computeCoastalCropRect
import mobi.parchment.showcase.domain.sampleFor
import mobi.parchment.widget.adapterview.RowLifecycle

internal interface CoastalPlateImage : RowLifecycle {
    val view: View

    fun bindArtwork(
        resId: Int,
        framing: CoastFraming = CoastFraming.Center,
    )
}

internal fun createCoastalPlateImageView(
    context: Context,
    cache: CoastalArtworkCache? = null,
): CoastalPlateImage = CoastalPlateImageView(context, cache)

private class CoastalPlateImageView(
    context: Context,
    private val cache: CoastalArtworkCache?,
) : View(context),
    CoastalPlateImage {
    constructor(context: Context) : this(context, null)

    override val view: View
        get() = this

    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val placeholderPaint = Paint()
    private val cropMatrix = Matrix()
    private var boundResId = 0
    private var boundFraming = CoastFraming.Center
    private var currentBitmap: Bitmap? = null
    private var requestedSample = 0
    private var window: ArtworkWindow? = null

    override fun bindArtwork(
        resId: Int,
        framing: CoastFraming,
    ) {
        if (boundResId == resId && boundFraming == framing && currentBitmap != null) return
        clearPixels()
        boundResId = resId
        boundFraming = framing
        requestDecodeIfReady(width, height)
    }

    override fun onRowUnbound() = bindArtwork(0)

    override fun onRowReleased() = onRowUnbound()

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val source = cache ?: resolveSharedArtworkCache(this) ?: return
        val attached = ArtworkWindow(source)
        window = attached
        attached.scope.launch {
            source.cacheEpoch.collect {
                clearPixels()
                requestDecodeIfReady(width, height)
            }
        }
    }

    override fun onSizeChanged(
        w: Int,
        h: Int,
        oldw: Int,
        oldh: Int,
    ) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) {
            clearPixels()
            return
        }
        placeholderPaint.shader =
            LinearGradient(
                0f,
                0f,
                0f,
                h.toFloat(),
                context.getColor(R.color.coastal_outline),
                context.getColor(R.color.coastal_atlas_ink),
                Shader.TileMode.CLAMP,
            )
        updateCropMatrix()
        requestDecodeIfReady(w, h)
    }

    override fun onDetachedFromWindow() {
        window?.scope?.cancel()
        window = null
        clearPixels()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val bitmap = currentBitmap
        val hasSize = width > 0 && height > 0
        if (bitmap != null && !bitmap.isRecycled && hasSize) {
            canvas.drawBitmap(bitmap, cropMatrix, bitmapPaint)
        } else {
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), placeholderPaint)
        }
    }

    private fun clearPixels() {
        window?.activeJob?.cancel()
        window?.activeJob = null
        currentBitmap = null
        requestedSample = 0
        cropMatrix.reset()
        invalidate()
    }

    private fun requestDecodeIfReady(
        targetWidth: Int,
        targetHeight: Int,
    ) {
        val attached = window
        val resId = boundResId
        val hasSize = targetWidth > 0 && targetHeight > 0
        if (attached == null || resId == 0 || !hasSize) return
        val meta = CoastalPlates.metaFor(resId)
        val sample = meta.sampleFor(boundFraming, targetWidth, targetHeight, resources.displayMetrics.density)
        if (requestedSample in 1..sample && (currentBitmap != null || attached.activeJob?.isActive == true)) return
        requestedSample = sample
        val epoch = attached.cache.cacheEpoch.value
        attached.activeJob?.cancel()
        attached.activeJob =
            attached.scope.launch {
                val decoded = attached.cache.load(resId, sample)
                if (decoded != null && epoch == attached.cache.cacheEpoch.value && resId == boundResId) {
                    currentBitmap = decoded
                    updateCropMatrix()
                    invalidate()
                }
            }
    }

    private fun updateCropMatrix() {
        val bitmap = currentBitmap ?: return
        val geometry =
            computeCoastalCropRect(
                srcWidth = bitmap.width.toFloat(),
                srcHeight = bitmap.height.toFloat(),
                dstWidth = width.toFloat(),
                dstHeight = height.toFloat(),
                framing = boundFraming,
            )
        cropMatrix.setScale(geometry.scale, geometry.scale)
        check(cropMatrix.postTranslate(geometry.offsetX, geometry.offsetY))
    }
}

private class ArtworkWindow(
    val cache: CoastalArtworkCache,
) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    var activeJob: Job? = null
}

internal fun resolveSharedArtworkCache(view: View): CoastalArtworkCache? =
    view.rootView.getTag(R.id.showcase_artwork_cache) as? CoastalArtworkCache
