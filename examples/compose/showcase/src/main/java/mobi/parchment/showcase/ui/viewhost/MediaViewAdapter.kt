// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.viewhost

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.Adapter
import android.widget.BaseAdapter
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.ParchmentHostPrefetchConfig
import mobi.parchment.compose.ParchmentItemCallbacks
import mobi.parchment.compose.ParchmentList
import mobi.parchment.compose.rememberParchmentListController
import mobi.parchment.showcase.R
import mobi.parchment.showcase.data.CoastalArtworkCache
import mobi.parchment.showcase.data.MediaClip
import mobi.parchment.showcase.data.MediaClipList
import mobi.parchment.showcase.data.ViewRowSpec
import mobi.parchment.showcase.domain.stages.MediaFocusSnapshot
import mobi.parchment.showcase.ui.kit.LocalCoastalArtworkCache
import mobi.parchment.showcase.ui.kit.MediaRowBadgeKind
import mobi.parchment.showcase.ui.kit.MediaScrollEffect
import mobi.parchment.showcase.ui.kit.MediaSession
import mobi.parchment.showcase.ui.kit.mediaBadge
import mobi.parchment.widget.adapterview.ScrollState
import java.util.WeakHashMap

private const val MEDIA_VIEW_ID = 550L
private const val VIEW_PREFETCH_COUNT = 2
private const val ROW_INSET_DP = 3
private const val ROW_CONTENT_DP = 64
private const val ROW_PADDING_DP = 28

@Composable
internal fun MediaViewCatalog(
    clips: MediaClipList,
    session: MediaSession,
) {
    val cache = LocalCoastalArtworkCache.current
    val controller = rememberParchmentListController()
    val rowHeight =
        with(LocalDensity.current) {
            (ROW_PADDING_DP.dp + ROW_CONTENT_DP.dp * fontScale.coerceAtLeast(1f)).roundToPx()
        }
    val adapter = remember(clips, cache, rowHeight) { createMediaViewAdapter(clips, cache, rowHeight) }
    val callbacks =
        remember(session) {
            ParchmentItemCallbacks(
                onItemClick = { _, id -> session.select(id) },
                onItemFocused = { _, id -> session.focused(id) },
            )
        }
    val status = MediaRowStatus(session.state.selectedClipId, session.state.playbackPaused, session.focus)
    SideEffect { adapter.updateStatus(status) }
    MediaScrollEffect(session) { controller.scrollState != ScrollState.idle }
    DisposableEffect(controller, session, clips) {
        controller.prefetchConfig = ParchmentHostPrefetchConfig(itemPrefetchCount = VIEW_PREFETCH_COUNT)
        val tracking =
            controller.observePlaybackFocus(
                eligibility = { index, _ -> clips.items.getOrNull(index)?.isVideo == true },
            ) { active, activeId, next, nextId, fast ->
                val activeKey = if (active >= 0) activeId else 0L
                val nextKey = if (next >= 0) nextId else 0L
                session.playbackFocus(MediaFocusSnapshot(activeKey, nextKey, fast))
            }
        onDispose { tracking.close() }
    }
    LaunchedEffect(controller, session, clips) {
        snapshotFlow { controller.firstVisiblePosition..controller.lastVisiblePosition }
            .collect { visible -> session.visibleRange(clips, visible) }
    }
    ParchmentList(MEDIA_VIEW_ID, adapter, controller, Modifier.fillMaxSize(), callbacks)
}

internal data class MediaRowStatus(
    val selected: Long,
    val paused: Boolean,
    val activeKey: Long,
    val upcomingKey: Long,
) {
    // Scroll speed affects the poster, but never changes a row's badge or selection.
    constructor(
        selected: Long,
        paused: Boolean,
        focus: MediaFocusSnapshot,
    ) : this(selected, paused, focus.activeKey, focus.upcomingKey)
}

internal interface MediaCatalogAdapter : Adapter {
    fun updateStatus(next: MediaRowStatus)
}

internal fun createMediaViewAdapter(
    clips: MediaClipList,
    cache: CoastalArtworkCache?,
    rowHeight: Int,
): MediaCatalogAdapter = MediaViewAdapter(clips, cache, rowHeight)

private class MediaViewAdapter(
    private val clips: MediaClipList,
    private val cache: CoastalArtworkCache?,
    private val rowHeight: Int,
) : BaseAdapter(),
    MediaCatalogAdapter {
    private val bindings = WeakHashMap<CoastalRowViewHolder, MediaClip>()
    private var status = MediaRowStatus(selected = 0L, paused = false, activeKey = 0L, upcomingKey = 0L)

    override fun getCount(): Int = clips.size

    override fun getItem(position: Int): MediaClip = clips[position]

    override fun getItemId(position: Int): Long = clips[position].id

    override fun hasStableIds(): Boolean = true

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View {
        val context = parent.context
        val holder =
            (convertView?.tag as? CoastalRowViewHolder)
                ?: CoastalRowViewHolder.create(context, cache)
        val clip = clips[position]
        bindings[holder] = clip
        val spec = mediaSpec(context, clip, status)
        holder.bind(spec, ROW_INSET_DP, ROW_INSET_DP, ViewGroup.LayoutParams.MATCH_PARENT, rowHeight)
        return holder.root
    }

    override fun updateStatus(next: MediaRowStatus) {
        if (status == next) return
        val previous = status
        status = next
        for ((holder, clip) in bindings) {
            val selectedChanged = (clip.id == previous.selected) != (clip.id == next.selected)
            val badgeChanged = previous.badge(clip) != next.badge(clip)
            if ((selectedChanged || badgeChanged) && holder.root.contentDescription != null) {
                holder.bindStatus(mediaSpec(holder.root.context, clip, next), ROW_INSET_DP, ROW_INSET_DP)
            }
        }
    }
}

private fun MediaRowStatus.badge(clip: MediaClip): MediaRowBadgeKind = mediaBadge(clip, activeKey, upcomingKey, paused)

private fun mediaSpec(
    context: Context,
    clip: MediaClip,
    status: MediaRowStatus,
): ViewRowSpec {
    val kind = status.badge(clip)
    val fill =
        when (kind) {
            MediaRowBadgeKind.PLAYING -> R.color.coastal_accent
            MediaRowBadgeKind.STILL -> R.color.coastal_canvas
            else -> R.color.coastal_raised
        }
    val ink =
        when (kind) {
            MediaRowBadgeKind.PLAYING -> R.color.coastal_canvas
            MediaRowBadgeKind.NEXT -> R.color.coastal_gold
            MediaRowBadgeKind.READY -> R.color.coastal_accent
            else -> R.color.coastal_muted
        }
    val border =
        when (kind) {
            MediaRowBadgeKind.PLAYING -> R.color.coastal_accent
            MediaRowBadgeKind.NEXT -> R.color.coastal_gold
            else -> R.color.coastal_outline
        }
    return ViewRowSpec(
        id = clip.id,
        label = clip.title,
        tint = clip.tint,
        selected = clip.id == status.selected,
        subtitle = if (clip.isVideo) "${clip.durationMs}ms · ${clip.subtitle}" else "Still · ${clip.subtitle}",
        artworkRes = clip.artworkRes,
        framing = clip.framing,
        badge = kind.name,
        badgeFillHex = context.getColor(fill).toLong(),
        badgeInkHex = context.getColor(ink).toLong(),
        badgeBorderHex = context.getColor(border).toLong(),
    )
}
