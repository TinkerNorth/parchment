// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.viewhost

import android.content.Context
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Adapter
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.height
import androidx.compose.ui.unit.IntSize
import mobi.parchment.showcase.R
import mobi.parchment.showcase.data.CoastalArtworkCache
import mobi.parchment.showcase.data.PinnedIdSet
import mobi.parchment.showcase.data.SpatialArtifact
import mobi.parchment.showcase.data.SpatialArtifactList
import mobi.parchment.showcase.data.ViewRowSpec
import mobi.parchment.showcase.ui.kit.SHOWCASE_CARD_CORNER_DP
import mobi.parchment.widget.adapterview.RowLifecycle
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider

private const val PIN_CORNER_DP = 20
private const val PIN_SIZE_DP = 48
private const val PIN_PADDING_DP = 10
private const val PIN_TEXT_SP = 11f

internal interface SpatialCardAdapter : Adapter {
    fun updateArtifacts(nextArtifacts: SpatialArtifactList)

    fun updatePinnedState(
        host: ViewGroup,
        nextPinnedIds: PinnedIdSet,
    )
}

internal fun createSpatialAdapter(
    initialArtifacts: SpatialArtifactList,
    artworkCache: CoastalArtworkCache?,
    size: IntSize,
    initialPinnedIds: PinnedIdSet,
    onTogglePin: (Long) -> Unit,
): SpatialCardAdapter =
    SpatialCardViewAdapter(
        initialArtifacts,
        artworkCache,
        size.width,
        size.height,
        initialPinnedIds,
        onTogglePin,
    )

private class SpatialCardViewAdapter(
    initialArtifacts: SpatialArtifactList,
    private val artworkCache: CoastalArtworkCache?,
    private val fixedWidthPx: Int,
    private val fixedHeightPx: Int,
    initialPinnedIds: PinnedIdSet,
    private val onTogglePin: (Long) -> Unit,
) : BaseAdapter(),
    SpatialCardAdapter,
    FixedItemExtentProvider,
    ItemExtentProvider {
    private var rows = initialArtifacts
    private var pinnedIds = initialPinnedIds

    override fun updateArtifacts(nextArtifacts: SpatialArtifactList) {
        if (rows == nextArtifacts) return
        rows = nextArtifacts
        notifyDataSetChanged()
    }

    override fun getCount(): Int = rows.size

    override fun getItem(position: Int): Any = rows[position]

    override fun getItemId(position: Int): Long = rows[position].id

    override fun hasStableIds(): Boolean = true

    override fun getFixedItemExtent(
        viewport: ViewGroup?,
        vertical: Boolean,
    ): Int = if (vertical) fixedHeightPx else fixedWidthPx

    override fun getItemExtent(
        position: Int,
        viewport: ViewGroup?,
        vertical: Boolean,
    ): Int = if (vertical) fixedHeightPx else fixedWidthPx

    override fun getItemExtentPrefix(
        exclusiveEnd: Int,
        viewport: ViewGroup?,
        vertical: Boolean,
    ): Long {
        val extent = if (vertical) fixedHeightPx else fixedWidthPx
        return if (extent > 0) exclusiveEnd.toLong() * extent.toLong() else -1L
    }

    override fun updatePinnedState(
        host: ViewGroup,
        nextPinnedIds: PinnedIdSet,
    ) {
        if (pinnedIds == nextPinnedIds) return
        pinnedIds = nextPinnedIds
        for (index in 0 until host.childCount) {
            (host.getChildAt(index) as? SpatialCardRow)?.updatePin(pinnedIds)
        }
    }

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View {
        val row = (convertView as? SpatialCardRow) ?: SpatialCardRow(parent.context, artworkCache, onTogglePin)
        row.bind(rows[position], pinnedIds, fixedWidthPx, fixedHeightPx)
        return row
    }
}

private class SpatialCardRow(
    context: Context,
    artworkCache: CoastalArtworkCache?,
    private val onTogglePin: (Long) -> Unit,
) : FrameLayout(context),
    RowLifecycle {
    constructor(context: Context) : this(context, null, {})

    private val card = createCoastalPlateCardView(context, artworkCache)
    private val pin = createPin(context)
    private var artifact: SpatialArtifact? = null

    init {
        applyCoastalRoundedOutline(this, SHOWCASE_CARD_CORNER_DP)
        installCoastalViewTvFocus(this, SHOWCASE_CARD_CORNER_DP) { view ->
            view.showcaseAudio()?.playNavigation(view.rootView)
        }
        addView(card.view, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(pin, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END))
        pin.isSoundEffectsEnabled = false
        pin.setOnClickListener { view ->
            val item = artifact
            if (item != null) {
                view.showcaseAudio()?.playClick(view.rootView)
                onTogglePin(item.id)
            }
        }
        setOnClickListener { pin.performClick() }
        isSoundEffectsEnabled = false
    }

    fun bind(
        item: SpatialArtifact,
        pinned: PinnedIdSet,
        widthPx: Int,
        heightPx: Int,
    ) {
        artifact = item
        val width = if (widthPx > 0) widthPx else ViewGroup.LayoutParams.MATCH_PARENT
        if (layoutParams?.width != width || layoutParams?.height != heightPx) {
            layoutParams = ViewGroup.LayoutParams(width, heightPx)
        }
        val spec =
            ViewRowSpec(
                id = item.id,
                label = item.title,
                subtitle = item.subtitle,
                artworkRes = item.artworkRes,
                framing = item.framing,
                tint = item.tint,
            )
        val showBadge = context.resources.configuration.fontScale <= 1f
        card.bind(spec, if (showBadge) item.badge else "")
        contentDescription = "${item.badge} ${item.title}. ${item.subtitle}"
        pin.tag = "spatial_card_star_${item.id}"
        updatePin(pinned)
        resetCoastalViewFocusVisual(this)
    }

    fun updatePin(pinned: PinnedIdSet) {
        val item = artifact ?: return
        val active = item.id in pinned
        val label = if (active) "★ Pinned" else "★ Pin"
        pin.text = label
        pin.contentDescription = if (active) "Pinned ${item.title}" else "Pin ${item.title}"
        val accent = item.accent.toInt()
        val fill = if (active) accent else context.getColor(R.color.coastal_atlas_legend)
        pin.background = createCoastalRoundedBackground(context, fill, accent, PIN_CORNER_DP)
        pin.setTextColor(context.getColor(if (active) R.color.coastal_canvas else R.color.coastal_text))
    }

    override fun onRowUnbound() {
        clearBinding()
        card.onRowUnbound()
    }

    override fun onRowReleased() {
        clearBinding()
        card.onRowReleased()
    }

    private fun clearBinding() {
        artifact = null
        contentDescription = null
        pin.tag = null
        pin.contentDescription = null
    }
}

private fun createPin(context: Context): Button =
    Button(context).apply {
        isAllCaps = false
        typeface = Typeface.MONOSPACE
        textSize = PIN_TEXT_SP
        gravity = Gravity.CENTER
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        minWidth = coastalDpToPx(context, PIN_SIZE_DP)
        minHeight = minWidth
        minimumWidth = minWidth
        minimumHeight = minHeight
        val pad = coastalDpToPx(context, PIN_PADDING_DP)
        setPadding(pad, 0, pad, 0)
    }
