// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.runtime.Stable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

private const val VIEW_INITIAL_PEEK_SAMPLE: Int = 16
private const val VIEW_SCRIM_TOP_HEX: Long = 0x00060A12L
private const val VIEW_SCRIM_MID_HEX: Long = 0xC3060A12L
private const val VIEW_SCRIM_BOTTOM_HEX: Long = 0xF0060A12L
private const val VIEW_CARD_PAD_H_DP: Int = 12
private const val VIEW_CARD_PAD_TOP_DP: Int = 28
private const val VIEW_CARD_PAD_BOTTOM_DP: Int = 10
private const val VIEW_BADGE_PAD_H_DP: Int = 8
private const val VIEW_BADGE_PAD_V_DP: Int = 3
private const val VIEW_BADGE_CORNER_DP: Int = 8
private const val VIEW_BADGE_SP: Float = 11f
private const val VIEW_TITLE_SP: Float = 15f
private const val VIEW_SUBTITLE_SP: Float = 13f
private const val VIEW_SELECTED_STROKE_DP: Int = 2
private const val VIEW_MAX_TITLE_LINES: Int = 2

private val viewUiScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

@Stable
private object FallbackArtworkCacheHolder {
    @Volatile
    private var cached: CoastalArtworkCache? = null

    fun getOrCreate(context: Context): CoastalArtworkCache {
        val current = cached
        if (current != null) return current
        return synchronized(this) {
            cached ?: CoastalArtworkCache(context.applicationContext).also { cached = it }
        }
    }
}

@Stable
private class RoundedRectOutlineProvider(
    private val radiusPx: Float,
) : ViewOutlineProvider() {
    override fun getOutline(
        view: View,
        outline: Outline,
    ) {
        outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
    }
}

@Stable
internal class CoastalPlateImageView(
    context: Context,
    attrs: AttributeSet?,
    private val cache: CoastalArtworkCache,
) : View(context, attrs) {
    constructor(context: Context) : this(context, null, resolveSharedArtworkCache(context))

    constructor(context: Context, attrs: AttributeSet?) : this(context, attrs, resolveSharedArtworkCache(context))

    constructor(context: Context, cache: CoastalArtworkCache) : this(context, null, cache)

    private val bitmapPaint: Paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val placeholderPaint: Paint = Paint()
    private val cropMatrix: Matrix = Matrix()

    private var boundResId: Int = 0
    private var boundFraming: CoastFraming = CoastFraming.Center
    private var currentBitmap: Bitmap? = null
    private var requestedSample: Int = 0
    private var bindGeneration: Int = 0
    private var activeJob: Job? = null

    fun bindArtwork(
        resId: Int,
        framing: CoastFraming = CoastFraming.Center,
    ) {
        if (boundResId == resId && boundFraming == framing && currentBitmap != null) {
            return
        }
        bindGeneration++
        activeJob?.cancel()
        activeJob = null
        boundResId = resId
        boundFraming = framing
        requestedSample = 0
        val syncHit = if (resId != 0) cache.peek(resId, VIEW_INITIAL_PEEK_SAMPLE) else null
        currentBitmap = syncHit?.bitmap
        updateCropMatrix()
        invalidate()
        requestDecodeIfReady(width, height)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val targetW = if (width > 0) width else measuredWidth
        val targetH = if (height > 0) height else measuredHeight
        requestDecodeIfReady(targetW, targetH)
    }

    override fun onSizeChanged(
        w: Int,
        h: Int,
        oldw: Int,
        oldh: Int,
    ) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (h > 0) {
            placeholderPaint.shader =
                LinearGradient(
                    0f,
                    0f,
                    0f,
                    h.toFloat(),
                    COASTAL_OUTLINE_HEX.toInt(),
                    COASTAL_ATLAS_INK_HEX.toInt(),
                    Shader.TileMode.CLAMP,
                )
        }
        updateCropMatrix()
        requestDecodeIfReady(w, h)
    }

    override fun onDetachedFromWindow() {
        bindGeneration++
        activeJob?.cancel()
        activeJob = null
        requestedSample = 0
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

    private fun requestDecodeIfReady(
        targetWidth: Int,
        targetHeight: Int,
    ) {
        val ready = boundResId != 0 && isAttachedToWindow
        val hasSize = targetWidth > 0 && targetHeight > 0
        if (!ready || !hasSize) {
            return
        }
        val meta = CoastalPlates.metaFor(boundResId)
        val density = context.resources.displayMetrics.density
        val cappedW = capDecodeExtentForDensity(targetWidth, density)
        val cappedH = capDecodeExtentForDensity(targetHeight, density)
        val sample = computeInSampleSize(meta.widthPx, meta.heightPx, boundFraming, cappedW, cappedH)
        val syncHit = cache.peek(boundResId, sample)
        if (syncHit != null) {
            currentBitmap = syncHit.bitmap
            requestedSample = sample
            updateCropMatrix()
            invalidate()
        } else if (requestedSample !in 1..sample || activeJob?.isActive != true) {
            requestedSample = sample
            val generation = bindGeneration
            val resId = boundResId
            activeJob?.cancel()
            activeJob =
                viewUiScope.launch {
                    val decoded = cache.load(resId, sample)
                    if (generation == bindGeneration && isAttachedToWindow && decoded != null) {
                        currentBitmap = decoded.bitmap
                        updateCropMatrix()
                        invalidate()
                    }
                }
        }
    }

    private fun updateCropMatrix() {
        val bitmap = currentBitmap
        if (bitmap == null || width <= 0 || height <= 0) {
            cropMatrix.reset()
            return
        }
        val geometry =
            computeCoastalCropRect(
                srcWidth = bitmap.width.toFloat(),
                srcHeight = bitmap.height.toFloat(),
                dstWidth = width.toFloat(),
                dstHeight = height.toFloat(),
                framing = boundFraming,
            )
        cropMatrix.setScale(geometry.scale, geometry.scale)
        val translated = cropMatrix.postTranslate(geometry.offsetX, geometry.offsetY)
        if (!translated) {
            cropMatrix.setTranslate(geometry.offsetX, geometry.offsetY)
        }
    }
}

@Stable
internal class CoastalPlateCardView(
    context: Context,
    attrs: AttributeSet?,
    cache: CoastalArtworkCache,
) : FrameLayout(context, attrs) {
    constructor(context: Context) : this(context, null, resolveSharedArtworkCache(context))

    constructor(context: Context, attrs: AttributeSet?) : this(context, attrs, resolveSharedArtworkCache(context))

    constructor(context: Context, cache: CoastalArtworkCache) : this(context, null, cache)

    private val imageView: CoastalPlateImageView = CoastalPlateImageView(context, cache)
    private val badgeView: TextView = createBadgeView(context)
    private val titleView: TextView = createTitleView(context)
    private val subtitleView: TextView = createSubtitleView(context)
    private val borderOverlay: View = View(context)

    init {
        val radiusPx = coastalDpToPx(context, SHOWCASE_CARD_CORNER_DP).toFloat()
        outlineProvider = RoundedRectOutlineProvider(radiusPx)
        clipToOutline = true
        setBackgroundColor(COASTAL_SURFACE_HEX.toInt())

        val match = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        addView(imageView, match)
        addView(badgeView, createBadgeLayoutParams(context))
        addView(createCaptionOverlay(context, titleView, subtitleView), createOverlayLayoutParams())
        addView(borderOverlay, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    fun bind(
        spec: ViewRowSpec,
        badgeText: String = "",
    ) {
        if (spec.artworkRes != 0) {
            imageView.visibility = View.VISIBLE
            imageView.bindArtwork(spec.artworkRes, spec.framing)
        } else {
            imageView.visibility = View.GONE
        }
        if (badgeText.isNotEmpty()) {
            badgeView.visibility = View.VISIBLE
            badgeView.text = badgeText
        } else {
            badgeView.visibility = View.GONE
        }
        titleView.text = spec.label
        if (spec.subtitle.isNotEmpty()) {
            subtitleView.visibility = View.VISIBLE
            subtitleView.text = spec.subtitle
        } else {
            subtitleView.visibility = View.GONE
        }
        val strokeDp = if (spec.selected) VIEW_SELECTED_STROKE_DP else SHOWCASE_BORDER_DP
        val strokeColor = if (spec.selected) COASTAL_ACCENT_HEX.toInt() else COASTAL_OUTLINE_HEX.toInt()
        borderOverlay.background =
            createCoastalRoundedBackground(
                context = context,
                fillColor = 0,
                strokeColor = strokeColor,
                cornerDp = SHOWCASE_CARD_CORNER_DP,
                strokeDp = strokeDp,
            )
        contentDescription =
            if (spec.subtitle.isNotEmpty()) "${spec.label}. ${spec.subtitle}" else spec.label
    }

    companion object {
        private fun createBadgeView(context: Context): TextView {
            val padH = coastalDpToPx(context, VIEW_BADGE_PAD_H_DP)
            val padV = coastalDpToPx(context, VIEW_BADGE_PAD_V_DP)
            return TextView(context).apply {
                typeface = Typeface.MONOSPACE
                setTextColor(COASTAL_CANVAS_HEX.toInt())
                textSize = VIEW_BADGE_SP
                setPadding(padH, padV, padH, padV)
                background =
                    createCoastalRoundedBackground(
                        context = context,
                        fillColor = COASTAL_ACCENT_HEX.toInt(),
                        strokeColor = COASTAL_ACCENT_HEX.toInt(),
                        cornerDp = VIEW_BADGE_CORNER_DP,
                    )
                maxLines = 1
                visibility = View.GONE
            }
        }

        private fun createTitleView(context: Context): TextView =
            TextView(context).apply {
                setTextColor(COASTAL_TEXT_HEX.toInt())
                textSize = VIEW_TITLE_SP
                setTypeface(null, Typeface.BOLD)
                maxLines = VIEW_MAX_TITLE_LINES
                ellipsize = TextUtils.TruncateAt.END
            }

        private fun createSubtitleView(context: Context): TextView =
            TextView(context).apply {
                setTextColor(COASTAL_MUTED_HEX.toInt())
                textSize = VIEW_SUBTITLE_SP
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }

        private fun createBadgeLayoutParams(context: Context): LayoutParams =
            LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.TOP or Gravity.START
                val margin = coastalDpToPx(context, SHOWCASE_GAP_SM_DP)
                setMargins(margin, margin, margin, margin)
            }

        private fun createOverlayLayoutParams(): LayoutParams =
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.BOTTOM
            }

        private fun createCaptionOverlay(
            context: Context,
            titleView: TextView,
            subtitleView: TextView,
        ): LinearLayout =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = createCoastalScrimDrawable()
                val padH = coastalDpToPx(context, VIEW_CARD_PAD_H_DP)
                val padTop = coastalDpToPx(context, VIEW_CARD_PAD_TOP_DP)
                val padBottom = coastalDpToPx(context, VIEW_CARD_PAD_BOTTOM_DP)
                setPadding(padH, padTop, padH, padBottom)
                val rowParams =
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
                addView(titleView, rowParams)
                addView(
                    subtitleView,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ),
                )
            }
    }
}

internal fun resolveSharedArtworkCache(context: Context): CoastalArtworkCache {
    val appContext = context.applicationContext
    return FallbackArtworkCacheHolder.getOrCreate(appContext)
}

internal fun coastalDpToPx(
    context: Context,
    dp: Int,
): Int = (dp * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)

internal fun createCoastalRoundedBackground(
    context: Context,
    fillColor: Int,
    strokeColor: Int,
    cornerDp: Int,
    strokeDp: Int = SHOWCASE_BORDER_DP,
): GradientDrawable =
    GradientDrawable().apply {
        cornerRadius = coastalDpToPx(context, cornerDp).toFloat()
        setColor(fillColor)
        setStroke(coastalDpToPx(context, strokeDp), strokeColor)
    }

internal fun createCoastalScrimDrawable(): GradientDrawable =
    GradientDrawable(
        GradientDrawable.Orientation.TOP_BOTTOM,
        intArrayOf(
            VIEW_SCRIM_TOP_HEX.toInt(),
            VIEW_SCRIM_MID_HEX.toInt(),
            VIEW_SCRIM_BOTTOM_HEX.toInt(),
        ),
    )

internal fun createCoastalPlateCardView(
    context: Context,
    cache: CoastalArtworkCache,
): CoastalPlateCardView = CoastalPlateCardView(context, cache)

internal fun applyCoastalRoundedOutline(
    view: View,
    cornerDp: Int,
) {
    view.outlineProvider = RoundedRectOutlineProvider(coastalDpToPx(view.context, cornerDp).toFloat())
    view.clipToOutline = true
}
