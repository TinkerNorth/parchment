// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.viewhost

import android.content.Context
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListAdapter
import android.widget.TextView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.core.graphics.ColorUtils
import mobi.parchment.compose.ParallaxLayers
import mobi.parchment.showcase.R
import mobi.parchment.showcase.data.CoastalArtworkCache
import mobi.parchment.showcase.data.CoastalPlateList
import mobi.parchment.showcase.data.CoastalPlateSpec
import mobi.parchment.showcase.data.CoastalPlates
import mobi.parchment.showcase.data.TravelNote
import mobi.parchment.showcase.data.TravelNoteList
import mobi.parchment.showcase.data.travelFarFramingFor
import mobi.parchment.showcase.ui.kit.LocalCoastalArtworkCache
import mobi.parchment.showcase.ui.kit.SHOWCASE_GAP_MD_DP
import mobi.parchment.showcase.ui.kit.SHOWCASE_GAP_SM_DP
import mobi.parchment.showcase.ui.theme.ATLAS_NOTE_CORNER_DP
import mobi.parchment.showcase.ui.theme.ATLAS_NOTE_MARGIN_DP
import mobi.parchment.showcase.ui.theme.ATLAS_NOTE_MAX_OBS_W_DP
import mobi.parchment.showcase.ui.theme.ATLAS_NOTE_PAD_BOTTOM_DP
import mobi.parchment.showcase.ui.theme.ATLAS_NOTE_PAD_END_DP
import mobi.parchment.showcase.ui.theme.ATLAS_NOTE_PAD_START_DP
import mobi.parchment.showcase.ui.theme.ATLAS_NOTE_PAD_TOP_DP
import mobi.parchment.showcase.ui.theme.LEGEND_PAD_H_DP
import mobi.parchment.showcase.ui.theme.LEGEND_PAD_V_DP
import mobi.parchment.widget.adapterview.ParallaxOptions
import mobi.parchment.widget.adapterview.RowLifecycle
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider

private const val NOTE_BORDER_ALPHA = 56
private const val NOTE_MAX_LINES = 4
private const val ATLAS_STATION_SP: Float = 11f
private const val ATLAS_STATION_TRACKING: Float = 0.12f
private const val ATLAS_PLACE_SP: Float = 21f
private const val ATLAS_OBS_SP: Float = 14f

private const val LEGEND_FONT_SP: Float = 11f

private class TravelBackdropRow(
    context: Context,
    cache: CoastalArtworkCache?,
) : FrameLayout(context),
    RowLifecycle {
    constructor(context: Context) : this(context, null)

    val image = createCoastalPlateImageView(context, cache)

    override fun onRowUnbound() = image.onRowUnbound()

    override fun onRowReleased() = image.onRowReleased()
}

private class AtlasBackdropViewHolder(
    val root: FrameLayout,
    private val imageView: CoastalPlateImage,
    private val legendView: TextView,
) {
    fun bind(
        plate: CoastalPlateSpec,
        index: Int,
        fixedHeightPx: Int,
    ) {
        val framing = travelFarFramingFor(index)
        imageView.bindArtwork(plate.artworkRes, framing)
        val legend = formatPlateLegend(plate)
        legendView.text = legend
        root.contentDescription = legend
        val params = root.layoutParams
        if (params == null || params.height != fixedHeightPx) {
            root.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, fixedHeightPx)
        }
    }

    private fun formatPlateLegend(plate: CoastalPlateSpec): String = "PLATE ${plate.indexLabel} · ${plate.title}"

    companion object {
        fun create(
            context: Context,
            cache: CoastalArtworkCache?,
        ): AtlasBackdropViewHolder {
            val root = TravelBackdropRow(context, cache)
            val imageView = root.image
            val legendPadH = coastalDpToPx(context, LEGEND_PAD_H_DP)
            val legendPadV = coastalDpToPx(context, LEGEND_PAD_V_DP)
            val legendView =
                TextView(context).apply {
                    typeface = Typeface.MONOSPACE
                    setTextColor(context.getColor(R.color.coastal_atlas_paper))
                    textSize = LEGEND_FONT_SP
                    setPadding(legendPadH, legendPadV, legendPadH, legendPadV)
                    background =
                        createCoastalRoundedBackground(
                            context = context,
                            fillColor = context.getColor(R.color.coastal_atlas_legend),
                            strokeColor = context.getColor(R.color.coastal_atlas_legend),
                            cornerDp = SHOWCASE_GAP_SM_DP,
                        )
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }
            val legendParams =
                FrameLayout
                    .LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply {
                        gravity = Gravity.TOP or Gravity.START
                        val margin = coastalDpToPx(context, SHOWCASE_GAP_MD_DP)
                        setMargins(margin, margin, margin, margin)
                    }
            root.addView(
                imageView.view,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
            )
            root.addView(legendView, legendParams)
            val holder = AtlasBackdropViewHolder(root, imageView, legendView)
            root.tag = holder
            return holder
        }
    }
}

private class AtlasNoteViewHolder(
    val root: FrameLayout,
    private val stationView: TextView,
    private val placeView: TextView,
    private val observationView: TextView,
) {
    fun bind(
        note: TravelNote,
        fixedHeightPx: Int,
    ) {
        val station = resolveStation(note)
        val place = resolvePlace(note)
        stationView.text = station
        placeView.text = place
        observationView.text = note.caption
        root.contentDescription = "$station. $place. ${note.caption}"
        resetCoastalViewFocusVisual(root)
        val params = root.layoutParams
        if (params == null || params.height != fixedHeightPx) {
            root.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, fixedHeightPx)
        }
    }

    private fun resolveStation(note: TravelNote): String {
        val fallback = "FIELD NOTE  /  0${note.chapterIndex + 1}"
        return note.stationCode.ifEmpty { fallback }
    }

    private fun resolvePlace(note: TravelNote): String = note.place.ifEmpty { "Chapter ${note.chapterIndex + 1}" }

    companion object {
        fun create(context: Context): AtlasNoteViewHolder {
            val root = FrameLayout(context)
            installCoastalViewTvFocus(root, ATLAS_NOTE_CORNER_DP)
            val card = createNoteCardContainer(context)
            val stationView = createStationView(context)
            val placeView = createPlaceView(context)
            val observationView = createObservationView(context)
            val wrap =
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            card.addView(stationView, wrap)
            card.addView(
                placeView,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
            card.addView(
                observationView,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
            val cardParams =
                FrameLayout
                    .LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply {
                        gravity = Gravity.BOTTOM or Gravity.START
                        val margin = coastalDpToPx(context, ATLAS_NOTE_MARGIN_DP)
                        setMargins(margin, margin, margin, margin)
                    }
            root.addView(card, cardParams)
            val holder = AtlasNoteViewHolder(root, stationView, placeView, observationView)
            root.tag = holder
            return holder
        }

        private fun createNoteCardContainer(context: Context): LinearLayout =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background =
                    createCoastalRoundedBackground(
                        context = context,
                        fillColor = context.getColor(R.color.coastal_atlas_paper),
                        strokeColor =
                            ColorUtils.setAlphaComponent(
                                context.getColor(R.color.coastal_atlas_ink),
                                NOTE_BORDER_ALPHA,
                            ),
                        cornerDp = ATLAS_NOTE_CORNER_DP,
                    )
                setPadding(
                    coastalDpToPx(context, ATLAS_NOTE_PAD_START_DP),
                    coastalDpToPx(context, ATLAS_NOTE_PAD_TOP_DP),
                    coastalDpToPx(context, ATLAS_NOTE_PAD_END_DP),
                    coastalDpToPx(context, ATLAS_NOTE_PAD_BOTTOM_DP),
                )
            }

        private fun createStationView(context: Context): TextView =
            TextView(context).apply {
                typeface = Typeface.MONOSPACE
                setTextColor(context.getColor(R.color.coastal_atlas_red))
                textSize = ATLAS_STATION_SP
                letterSpacing = ATLAS_STATION_TRACKING
                maxLines = 1
            }

        private fun createPlaceView(context: Context): TextView =
            TextView(context).apply {
                typeface = Typeface.MONOSPACE
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(context.getColor(R.color.coastal_atlas_ink))
                textSize = ATLAS_PLACE_SP
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }

        private fun createObservationView(context: Context): TextView =
            TextView(context).apply {
                setTextColor(context.getColor(R.color.coastal_atlas_ink))
                textSize = ATLAS_OBS_SP
                maxWidth = coastalDpToPx(context, ATLAS_NOTE_MAX_OBS_W_DP)
                maxLines = NOTE_MAX_LINES
                ellipsize = TextUtils.TruncateAt.END
            }
    }
}

@Composable
internal fun rememberTravelLayers(
    notes: TravelNoteList,
    options: ParallaxOptions,
    motionEnabled: Boolean,
    foregroundHeight: Dp,
    backgroundHeight: Dp,
): ParallaxLayers {
    val density = LocalDensity.current
    val cache = LocalCoastalArtworkCache.current
    val foregroundPx = with(density) { foregroundHeight.roundToPx().coerceAtLeast(1) }
    val backgroundPx = with(density) { backgroundHeight.roundToPx().coerceAtLeast(1) }
    return remember(notes, options, motionEnabled, foregroundPx, backgroundPx, cache) {
        ParallaxLayers(
            background = createTravelBackdropAdapter(CoastalPlates.allAtlasPrints(), cache, backgroundPx),
            foreground = createTravelNoteAdapter(notes, foregroundPx),
            options = options,
            motionEnabled = motionEnabled,
        )
    }
}

internal fun createTravelBackdropAdapter(
    plates: CoastalPlateList,
    artworkCache: CoastalArtworkCache?,
    fixedHeightPx: Int,
): ListAdapter = TravelBackdropViewAdapter(plates, artworkCache, fixedHeightPx)

internal fun createTravelNoteAdapter(
    notes: TravelNoteList,
    fixedHeightPx: Int,
): ListAdapter = TravelNoteViewAdapter(notes, fixedHeightPx)

private class TravelBackdropViewAdapter(
    private val plates: CoastalPlateList,
    private val artworkCache: CoastalArtworkCache?,
    private val fixedHeightPx: Int,
) : BaseAdapter(),
    ItemExtentProvider {
    override fun getCount(): Int = plates.size

    override fun getItem(position: Int): Any = plates[position]

    override fun getItemId(position: Int): Long = plates[position].id

    override fun hasStableIds(): Boolean = true

    override fun getItemExtent(
        position: Int,
        viewport: ViewGroup?,
        vertical: Boolean,
    ): Int = fixedHeightPx

    override fun getItemExtentPrefix(
        exclusiveEnd: Int,
        viewport: ViewGroup?,
        vertical: Boolean,
    ): Long = exclusiveEnd.toLong() * fixedHeightPx.toLong()

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View {
        val context = parent.context
        val holder =
            (convertView?.tag as? AtlasBackdropViewHolder)
                ?: AtlasBackdropViewHolder.create(context, artworkCache)
        holder.bind(plates[position], position, fixedHeightPx)
        return holder.root
    }
}

private class TravelNoteViewAdapter(
    private val notes: TravelNoteList,
    private val fixedHeightPx: Int,
) : BaseAdapter(),
    ItemExtentProvider {
    override fun getCount(): Int = notes.size

    override fun getItem(position: Int): Any = notes[position]

    override fun getItemId(position: Int): Long = notes[position].id

    override fun hasStableIds(): Boolean = true

    override fun getItemExtent(
        position: Int,
        viewport: ViewGroup?,
        vertical: Boolean,
    ): Int = fixedHeightPx

    override fun getItemExtentPrefix(
        exclusiveEnd: Int,
        viewport: ViewGroup?,
        vertical: Boolean,
    ): Long = exclusiveEnd.toLong() * fixedHeightPx.toLong()

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View {
        val holder =
            (convertView?.tag as? AtlasNoteViewHolder)
                ?: AtlasNoteViewHolder.create(parent.context)
        holder.bind(notes[position], fixedHeightPx)
        return holder.root
    }
}
