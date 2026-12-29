// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import android.content.Context
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.ParchmentParallaxController
import mobi.parchment.compose.lazy.LazyParchmentShelf
import mobi.parchment.compose.lazy.ParchmentHingeBounds
import mobi.parchment.compose.lazy.ParchmentParallaxLayer
import mobi.parchment.compose.lazy.ParchmentParallaxLayerList
import mobi.parchment.compose.lazy.ParchmentParallaxOptions
import mobi.parchment.compose.lazy.ParchmentParallaxSceneMap
import mobi.parchment.compose.lazy.ParchmentSceneList
import mobi.parchment.compose.lazy.ParchmentSceneSpec
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.parchmentFrameRate
import mobi.parchment.widget.adapterview.ParallaxOptions
import mobi.parchment.widget.adapterview.ParallaxSceneMap
import mobi.parchment.widget.adapterview.ScrollState
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider

private const val FILMSTRIP_MIN_HEIGHT_DP: Int = 72
private const val FILMSTRIP_BASE_PAD_DP: Int = 26
private const val FILMSTRIP_TEXT_HEIGHT_DP: Int = 46
private const val FILMSTRIP_TILE_W_DP: Int = 136
private const val FILMSTRIP_ACTIVE_BORDER_DP: Int = 2
private const val FILMSTRIP_SCRIM_TOP_PAD_DP: Int = 18

private const val ATLAS_NOTE_MARGIN_DP: Int = 10
private const val ATLAS_NOTE_PAD_START_DP: Int = 12
private const val ATLAS_NOTE_PAD_END_DP: Int = 14
private const val ATLAS_NOTE_PAD_TOP_DP: Int = 7
private const val ATLAS_NOTE_PAD_BOTTOM_DP: Int = 9
private const val ATLAS_NOTE_MAX_OBS_W_DP: Int = 225
private const val ATLAS_NOTE_CORNER_DP: Int = 6
private const val ATLAS_NOTE_BORDER_ALPHA: Float = 0.22f
private const val ATLAS_NOTE_VIEW_BORDER_HEX: Long = 0x38112F38L
private const val ATLAS_STATION_SP: Float = 11f
private const val ATLAS_STATION_TRACKING: Float = 0.12f
private const val ATLAS_PLACE_SP: Float = 21f
private const val ATLAS_OBS_SP: Float = 14f

private const val MID_CARD_WIDTH_FRACTION: Float = 0.56f
private const val MID_CARD_HEIGHT_FRACTION: Float = 0.42f
private const val MID_CARD_ALPHA: Float = 0.86f
private const val MID_CARD_TOP_EVEN_DP: Int = 52
private const val MID_CARD_TOP_ODD_DP: Int = 76
private const val MID_CARD_END_EVEN_DP: Int = 16
private const val MID_CARD_END_ODD_DP: Int = 28

private const val LEGEND_PAD_H_DP: Int = 10
private const val LEGEND_PAD_V_DP: Int = 5
private const val LEGEND_FONT_SP: Float = 11f

internal const val TRAVEL_FG_SCENE_HEIGHT_DP: Int = 156
internal const val TRAVEL_BG_FAR_HEIGHT_DP: Int = 460
internal const val TRAVEL_BG_MID_HEIGHT_DP: Int = 540
internal const val TRAVEL_BG_FAR_DEPTH: Float = 0.28f
internal const val TRAVEL_BG_MID_DEPTH: Float = 0.58f
internal const val TRAVEL_BG_REDUCED_DEPTH: Float = 1f
internal const val TRAVEL_BG_FAR_ID_BASE: Long = 9100L
internal const val TRAVEL_BG_MID_ID_BASE: Long = 9200L

@Immutable
internal data class TravelScrollSample(
    val isUserGesture: Boolean,
    val isSettled: Boolean,
    val index: Int,
)

@Stable
internal data class TravelStageStates(
    val stageState: ParchmentState,
    val stripState: ParchmentState,
    val viewController: ParchmentParallaxController,
    val foundationState: LazyListState,
)

@Composable
internal fun TravelControlsSection(
    motionEnabled: Boolean,
    onJumpStart: () -> Unit,
    onJumpMid: () -> Unit,
    onJumpEnd: () -> Unit,
    onReverseStep: () -> Unit,
    onToggleMotion: () -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current
    Column(verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm)) {
        BasicText(text = "TIDAL ATLAS CONTROLS", style = typography.eyebrow)
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
        ) {
            CoastalChip("Start", tag = "g4:start", onClick = onJumpStart)
            CoastalChip("Mid", tag = "g4:mid", onClick = onJumpMid)
            CoastalChip("End", tag = "g4:end", onClick = onJumpEnd)
            CoastalChip("Reverse", tag = "g4:reverse", onClick = onReverseStep)
            CoastalChip("Motion", selected = motionEnabled, tag = "g4:motion", onClick = onToggleMotion)
        }
    }
}

@Composable
internal fun TravelFilmstripShelf(
    notes: TravelNoteList,
    activeIndexProvider: () -> Int,
    stripState: ParchmentState,
    onSelect: (Int) -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val shelfHeightDp =
        maxOf(
            FILMSTRIP_MIN_HEIGHT_DP.toFloat(),
            FILMSTRIP_BASE_PAD_DP + FILMSTRIP_TEXT_HEIGHT_DP * fontScale,
        ).dp
    LazyParchmentShelf(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(shelfHeightDp)
                .background(tokens.colors.surfaces.canvas)
                .parchmentFrameRate(stripState),
        state = stripState,
        contentPadding = PaddingValues(horizontal = tokens.spacing.md, vertical = tokens.spacing.xs),
        spacing = tokens.spacing.sm,
    ) {
        items(count = notes.size, key = { notes[it].id }) { idx ->
            TravelFilmstripTile(
                note = notes[idx],
                index = idx,
                activeIndexProvider = activeIndexProvider,
                onClick = { onSelect(idx) },
            )
        }
    }
}

@Composable
private fun TravelFilmstripTile(
    note: TravelNote,
    index: Int,
    activeIndexProvider: () -> Int,
    onClick: () -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current
    val shapes = LocalCoastalShapes.current
    val audio = LocalShowcaseTvAudio.current
    val view = LocalView.current
    val active by remember(activeIndexProvider, index) { derivedStateOf { activeIndexProvider() == index } }
    val borderColor = if (active) tokens.colors.ink.accent else tokens.colors.surfaces.outline
    val borderWidth = if (active) FILMSTRIP_ACTIVE_BORDER_DP.dp else SHOWCASE_BORDER_DP.dp

    Box(
        modifier =
            Modifier
                .width(FILMSTRIP_TILE_W_DP.dp)
                .fillMaxHeight()
                .coastalTvFocusable(cornerRadius = tokens.spacing.sm)
                .clip(shapes.thumbnail)
                .background(tokens.colors.surfaces.surface)
                .border(borderWidth, borderColor, shapes.thumbnail)
                .semantics(mergeDescendants = true) { selected = active }
                .clickable(role = Role.Button) {
                    audio.playClick(view)
                    onClick()
                },
    ) {
        CoastalArtworkCanvas(
            resId = note.artworkRes,
            framing = note.framing,
            modifier = Modifier.matchParentSize(),
        )
        Column(
            modifier =
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(tokens.colors.semantic.scrimBrush)
                    .padding(
                        start = tokens.spacing.sm,
                        top = FILMSTRIP_SCRIM_TOP_PAD_DP.dp,
                        end = tokens.spacing.sm,
                        bottom = tokens.spacing.xs,
                    ),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            BasicText(
                text = note.place.ifEmpty { "Chapter ${note.chapterIndex + 1}" },
                style = typography.caption.copy(color = Color.White),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            BasicText(
                text = "Ch${note.chapterIndex + 1} · ${note.phase}",
                style = typography.monoBadge.copy(color = tokens.colors.ink.gold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun TravelAtlasNoteCard(
    note: TravelNote,
    onFocused: (() -> Unit)? = null,
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current
    val shapes = LocalCoastalShapes.current
    val stationText = note.stationCode.ifEmpty { "FIELD NOTE  /  0${note.chapterIndex + 1}" }
    val placeText = note.place.ifEmpty { "Chapter ${note.chapterIndex + 1}" }

    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(ATLAS_NOTE_MARGIN_DP.dp),
        contentAlignment = Alignment.BottomStart,
    ) {
        Column(
            modifier =
                Modifier
                    .coastalTvFocusable(
                        cornerRadius = ATLAS_NOTE_CORNER_DP.dp,
                        makeFocusable = true,
                        onFocused = onFocused,
                    ).clip(shapes.atlasNote)
                    .background(tokens.colors.atlas.paper)
                    .border(
                        SHOWCASE_BORDER_DP.dp,
                        tokens.colors.atlas.ink
                            .copy(alpha = ATLAS_NOTE_BORDER_ALPHA),
                        shapes.atlasNote,
                    ).semantics(mergeDescendants = true) { testTag = "g4:note_${note.id}" }
                    .padding(
                        start = ATLAS_NOTE_PAD_START_DP.dp,
                        end = ATLAS_NOTE_PAD_END_DP.dp,
                        top = ATLAS_NOTE_PAD_TOP_DP.dp,
                        bottom = ATLAS_NOTE_PAD_BOTTOM_DP.dp,
                    ),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            BasicText(
                text = stationText,
                style = typography.atlasStation,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            BasicText(
                text = placeText,
                style = typography.atlasPlace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            BasicText(
                text = note.caption,
                style = typography.atlasObservation,
                modifier = Modifier.widthIn(max = ATLAS_NOTE_MAX_OBS_W_DP.dp),
            )
        }
    }
}

@Immutable
internal object TravelBackdropChrome {
    fun buildForegroundScenes(notes: TravelNoteList): ParchmentSceneList =
        ParchmentSceneList(notes.items.map { ParchmentSceneSpec(it.id, TRAVEL_FG_SCENE_HEIGHT_DP.dp) })

    fun buildSceneOptions(
        notes: TravelNoteList,
        motionEnabled: Boolean,
    ): ParallaxOptions {
        val sceneCount = CoastalPlates.AllMeta.size.coerceAtLeast(1)
        val targets = IntArray(notes.size) { index -> index.mod(sceneCount) }
        val presentation =
            if (motionEnabled) {
                ParallaxOptions.Presentation.STRIP
            } else {
                ParallaxOptions.Presentation.ONE_SCENE
            }
        return ParallaxOptions
            .Builder()
            .presentation(presentation)
            .sceneMap(ParallaxSceneMap.byPosition(targets))
            .build()
    }

    fun buildNativeSceneOptions(
        notes: TravelNoteList,
        motionEnabled: Boolean,
    ): ParchmentParallaxOptions {
        val sceneCount = CoastalPlates.AllMeta.size.coerceAtLeast(1)
        val targets = IntArray(notes.size) { index -> index.mod(sceneCount) }
        val presentation =
            if (motionEnabled) {
                ParchmentParallaxOptions.Presentation.STRIP
            } else {
                ParchmentParallaxOptions.Presentation.ONE_SCENE
            }
        return ParchmentParallaxOptions(
            presentation = presentation,
            sceneMap = ParchmentParallaxSceneMap.byPosition(targets),
        )
    }

    fun buildBackdropLayers(
        motionEnabled: Boolean,
        farContent: @Composable (Long) -> Unit,
        midContent: @Composable (Long) -> Unit,
    ): ParchmentParallaxLayerList {
        val sceneCount = CoastalPlates.AllMeta.size
        val farScenes =
            ParchmentSceneList(
                List(sceneCount) { idx ->
                    ParchmentSceneSpec(TRAVEL_BG_FAR_ID_BASE + idx, TRAVEL_BG_FAR_HEIGHT_DP.dp)
                },
            )
        val midScenes =
            ParchmentSceneList(
                List(sceneCount) { idx ->
                    ParchmentSceneSpec(TRAVEL_BG_MID_ID_BASE + idx, TRAVEL_BG_MID_HEIGHT_DP.dp)
                },
            )
        val farDepth = if (motionEnabled) TRAVEL_BG_FAR_DEPTH else TRAVEL_BG_REDUCED_DEPTH
        val midDepth = if (motionEnabled) TRAVEL_BG_MID_DEPTH else TRAVEL_BG_REDUCED_DEPTH
        return ParchmentParallaxLayerList.of(
            ParchmentParallaxLayer(
                layerId = 1,
                depthFactor = farDepth,
                scenes = farScenes,
                content = farContent,
            ),
            ParchmentParallaxLayer(
                layerId = 2,
                depthFactor = midDepth,
                scenes = midScenes,
                content = midContent,
            ),
        )
    }

    fun farFramingFor(index: Int): CoastFraming =
        if (index == 0 || index == CoastalPlates.AllMeta.lastIndex) {
            CoastFraming.Top
        } else {
            CoastFraming.StandardPrimary
        }

    @Composable
    fun FarCoastalLayer(sceneId: Long) {
        val allMeta = CoastalPlates.AllMeta
        val idx = (sceneId - TRAVEL_BG_FAR_ID_BASE).toInt().coerceIn(0, allMeta.lastIndex)
        val meta = allMeta[idx]
        val tokens = LocalCoastalTokens.current
        val typography = LocalCoastalTypography.current
        val shapes = LocalCoastalShapes.current
        val plateCode = CoastalDatasetStyle.twoDigit(idx + 1)

        Box(modifier = Modifier.fillMaxSize()) {
            CoastalArtworkCanvas(
                resId = meta.resId,
                framing = farFramingFor(idx),
                modifier = Modifier.matchParentSize(),
            )
            Box(
                modifier =
                    Modifier
                        .align(Alignment.TopStart)
                        .padding(tokens.spacing.md)
                        .clip(shapes.badge)
                        .background(tokens.colors.atlas.legend)
                        .padding(horizontal = LEGEND_PAD_H_DP.dp, vertical = LEGEND_PAD_V_DP.dp),
            ) {
                BasicText(
                    text = "PLATE $plateCode · ${meta.title}",
                    style = typography.monoBadge.copy(color = tokens.colors.atlas.paper),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }

    @Composable
    fun MidCoastalDetailLayer(sceneId: Long) {
        val allMeta = CoastalPlates.AllMeta
        val idx = (sceneId - TRAVEL_BG_MID_ID_BASE).toInt().coerceIn(0, allMeta.lastIndex)
        val meta = allMeta[idx]
        val tokens = LocalCoastalTokens.current
        val typography = LocalCoastalTypography.current
        val shapes = LocalCoastalShapes.current
        val isEven = idx % 2 == 0
        val topPad = if (isEven) MID_CARD_TOP_EVEN_DP.dp else MID_CARD_TOP_ODD_DP.dp
        val endPad = if (isEven) MID_CARD_END_EVEN_DP.dp else MID_CARD_END_ODD_DP.dp
        val detailFraming = if (isEven) CoastFraming.StandardUpper else CoastFraming.StandardLower
        val detailCode = CoastalDatasetStyle.twoDigit(idx + 1)

        Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier =
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = topPad, end = endPad)
                        .fillMaxWidth(MID_CARD_WIDTH_FRACTION)
                        .fillMaxHeight(MID_CARD_HEIGHT_FRACTION)
                        .graphicsLayer { alpha = MID_CARD_ALPHA }
                        .clip(shapes.card)
                        .background(tokens.colors.surfaces.surface)
                        .border(SHOWCASE_BORDER_DP.dp, tokens.colors.surfaces.outline, shapes.card),
            ) {
                CoastalArtworkCanvas(
                    resId = meta.resId,
                    framing = detailFraming,
                    modifier = Modifier.matchParentSize(),
                )
                Box(
                    modifier =
                        Modifier
                            .align(Alignment.BottomEnd)
                            .fillMaxWidth()
                            .background(tokens.colors.semantic.scrimBrush)
                            .padding(horizontal = tokens.spacing.sm, vertical = tokens.spacing.xs),
                ) {
                    BasicText(
                        text = "DETAIL $detailCode · ${meta.title}",
                        style = typography.monoBadge.copy(color = tokens.colors.ink.gold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Immutable
internal object TravelScrollSync {
    fun toStageHinge(
        screenHinge: ParchmentHingeBounds,
        stageTopYPx: Int,
    ): ParchmentHingeBounds {
        val isTabletop = !screenHinge.isVerticalHinge && screenHinge.isSeparating && !screenHinge.isEmpty
        return if (!isTabletop) {
            screenHinge
        } else {
            val localTop = (screenHinge.topPx - stageTopYPx).coerceAtLeast(0)
            val localBottom = (screenHinge.bottomPx - stageTopYPx).coerceAtLeast(localTop)
            ParchmentHingeBounds(
                leftPx = screenHinge.leftPx,
                topPx = localTop,
                rightPx = screenHinge.rightPx,
                bottomPx = localBottom,
                isVerticalHinge = false,
                isSeparating = true,
            )
        }
    }

    fun sample(
        engine: ShowcaseEngine,
        maxIndex: Int,
        states: TravelStageStates,
    ): TravelScrollSample =
        when (engine) {
            ShowcaseEngine.PARCHMENT_NATIVE -> sampleNative(states.stageState, maxIndex)
            ShowcaseEngine.PARCHMENT_VIEW -> sampleView(states.viewController, maxIndex)
            ShowcaseEngine.FOUNDATION -> sampleFoundation(states.foundationState, maxIndex)
        }

    private fun sampleNative(
        state: ParchmentState,
        maxIndex: Int,
    ): TravelScrollSample {
        val index =
            when {
                !state.canScrollForward && state.scrollOffsetPixels > 0L -> maxIndex
                state.scrollOffsetPixels <= 0L -> 0
                else -> state.firstVisibleItemIndex.coerceIn(0, maxIndex)
            }
        return TravelScrollSample(
            isUserGesture = state.isScrollInProgress,
            isSettled = !state.isScrollInProgress,
            index = index,
        )
    }

    private fun sampleView(
        controller: ParchmentParallaxController,
        maxIndex: Int,
    ): TravelScrollSample {
        val first = controller.firstVisiblePosition
        val last = controller.lastVisiblePosition
        val index =
            when {
                first < 0 -> -1
                last >= maxIndex && first > 0 -> maxIndex
                else -> first.coerceIn(0, maxIndex)
            }
        return TravelScrollSample(
            isUserGesture = controller.scrollState == ScrollState.dragging,
            isSettled = controller.scrollState == ScrollState.idle,
            index = index,
        )
    }

    private fun sampleFoundation(
        state: LazyListState,
        maxIndex: Int,
    ): TravelScrollSample {
        val atBottom = !state.canScrollForward && state.canScrollBackward
        val atTop = state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0
        val index =
            when {
                atBottom -> maxIndex
                atTop -> 0
                else -> state.firstVisibleItemIndex.coerceIn(0, maxIndex)
            }
        return TravelScrollSample(
            isUserGesture = state.isScrollInProgress,
            isSettled = !state.isScrollInProgress,
            index = index,
        )
    }
}

@Stable
private class AtlasBackdropViewHolder(
    val root: FrameLayout,
    private val imageView: CoastalPlateImageView,
    private val legendView: TextView,
) {
    fun bind(
        plate: CoastalPlateSpec,
        index: Int,
        fixedHeightPx: Int,
    ) {
        val framing = TravelBackdropChrome.farFramingFor(index)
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
            cache: CoastalArtworkCache,
        ): AtlasBackdropViewHolder {
            val root = FrameLayout(context)
            val imageView = CoastalPlateImageView(context, cache)
            val legendPadH = coastalDpToPx(context, LEGEND_PAD_H_DP)
            val legendPadV = coastalDpToPx(context, LEGEND_PAD_V_DP)
            val legendView =
                TextView(context).apply {
                    typeface = Typeface.MONOSPACE
                    setTextColor(COASTAL_ATLAS_PAPER_HEX.toInt())
                    textSize = LEGEND_FONT_SP
                    setPadding(legendPadH, legendPadV, legendPadH, legendPadV)
                    background =
                        createCoastalRoundedBackground(
                            context = context,
                            fillColor = COASTAL_ATLAS_LEGEND_HEX.toInt(),
                            strokeColor = COASTAL_ATLAS_LEGEND_HEX.toInt(),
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
                imageView,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
            )
            root.addView(legendView, legendParams)
            val holder = AtlasBackdropViewHolder(root, imageView, legendView)
            root.tag = holder
            return holder
        }
    }
}

@Stable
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
                        fillColor = COASTAL_ATLAS_PAPER_HEX.toInt(),
                        strokeColor = ATLAS_NOTE_VIEW_BORDER_HEX.toInt(),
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
                setTextColor(COASTAL_ATLAS_RED_HEX.toInt())
                textSize = ATLAS_STATION_SP
                letterSpacing = ATLAS_STATION_TRACKING
                maxLines = 1
            }

        private fun createPlaceView(context: Context): TextView =
            TextView(context).apply {
                typeface = Typeface.MONOSPACE
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(COASTAL_ATLAS_INK_HEX.toInt())
                textSize = ATLAS_PLACE_SP
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }

        private fun createObservationView(context: Context): TextView =
            TextView(context).apply {
                setTextColor(COASTAL_ATLAS_INK_HEX.toInt())
                textSize = ATLAS_OBS_SP
                maxWidth = coastalDpToPx(context, ATLAS_NOTE_MAX_OBS_W_DP)
            }
    }
}

@Stable
internal class TravelBackdropViewAdapter(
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
        val cache = artworkCache ?: resolveSharedArtworkCache(context)
        val holder =
            (convertView?.tag as? AtlasBackdropViewHolder)
                ?: AtlasBackdropViewHolder.create(context, cache)
        holder.bind(plates[position], position, fixedHeightPx)
        return holder.root
    }
}

@Stable
internal class TravelNoteViewAdapter(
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
