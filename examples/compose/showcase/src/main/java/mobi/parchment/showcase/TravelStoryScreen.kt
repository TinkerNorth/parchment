// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.TextView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import mobi.parchment.compose.ParallaxLayers
import mobi.parchment.compose.ParchmentParallax
import mobi.parchment.compose.ParchmentParallaxController
import mobi.parchment.compose.lazy.LazyParchmentShelf
import mobi.parchment.compose.lazy.LocalParchmentHingeBounds
import mobi.parchment.compose.lazy.ParchmentHingeBounds
import mobi.parchment.compose.lazy.ParchmentParallaxStage
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.rememberParchmentState
import mobi.parchment.compose.rememberParchmentParallaxController
import mobi.parchment.widget.adapterview.ScrollState
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider
import kotlin.math.roundToInt

private const val FILMSTRIP_HEIGHT_DP: Int = 56
private const val FILMSTRIP_BASE_PAD_DP: Int = 12
private const val FILMSTRIP_TEXT_LINES_DP: Int = 44
private const val FILMSTRIP_CHIP_W_DP: Int = 116
private const val FILMSTRIP_TITLE_SP: Int = 12
private const val TRAVEL_VIEW_PAIR_ID: Long = 440L
private const val TRAVEL_FG_ROW_DP: Int = 128
private const val TRAVEL_BG_ROW_DP: Int = 440
private const val TRAVEL_FG_SPACING_DP: Int = 24
private const val TRAVEL_CARD_INSET_H_DP: Int = 16
private const val TRAVEL_CARD_INSET_V_DP: Int = 12
private const val TRAVEL_CARD_PAD_H_DP: Int = 12
private const val TRAVEL_CARD_PAD_V_DP: Int = 10
private const val TRAVEL_CARD_ALPHA: Float = 0.88f
private const val RIDGE_ALPHA: Float = 0.78f
private const val RIDGE_BACK_ALPHA: Float = 0.46f
private const val RIDGE_BAND_TOP_FRACTION: Float = 0.44f
private const val RIDGE_PEAK_A_X: Float = 0.22f
private const val RIDGE_PEAK_A_Y: Float = 0.30f
private const val RIDGE_VALLEY_X: Float = 0.48f
private const val RIDGE_VALLEY_Y: Float = 0.48f
private const val RIDGE_PEAK_B_X: Float = 0.78f
private const val RIDGE_PEAK_B_Y: Float = 0.24f
private const val RIDGE_EDGE_Y: Float = 0.50f
private const val RIDGE_BACK_PEAK_X: Float = 0.60f
private const val RIDGE_BACK_PEAK_Y: Float = 0.20f
private const val SUN_RADIUS_FRACTION: Float = 0.11f
private const val SUN_CENTER_X_FRACTION: Float = 0.80f
private const val SUN_CENTER_Y_FRACTION: Float = 0.20f
private const val SUN_ALPHA: Float = 0.35f
private const val VIEW_FG_TRANSLUCENT_SURFACE: Long = 0xE0FFFFFF
private const val VIEW_RIDGE_ALPHA_MASK: Long = 0xC7000000
private const val VIEW_RGB_MASK: Long = 0x00FFFFFF
private const val VIEW_TEXT_SP: Float = 13f
private const val VIEW_BG_TEXT_SP: Float = 12f
private const val SKY_DAWN_TOP: Long = 0xFFB8D4EC
private const val SKY_DAWN_BOTTOM: Long = 0xFFEAF3FA
private const val SKY_GLACIER_TOP: Long = 0xFFAECFE9
private const val SKY_GLACIER_BOTTOM: Long = 0xFFDCEBF7
private const val SKY_DUSK_TOP: Long = 0xFFE4C5B0
private const val SKY_DUSK_BOTTOM: Long = 0xFFF6E7D8
private const val SUN_DAWN_TINT: Long = 0xFFFFF4D2
private const val SUN_GLACIER_TINT: Long = 0xFFFFFFFF
private const val SUN_DUSK_TINT: Long = 0xFFFFD1A6
private const val RIDGE_PINE_TINT: Long = 0xFF2F5E52
private const val RIDGE_ALPINE_TINT: Long = 0xFF33506E
private const val RIDGE_COAST_TINT: Long = 0xFF7A4B3C
private const val TRAVEL_BG_FAR_BASE: Long = 9100L
private const val TRAVEL_BG_MID_BASE: Long = 9200L
private const val TRAVEL_BG_ID_BASE: Long = 4900L
private const val TRAVEL_CHAPTER_COUNT: Int = 3

private data class TravelScrollSample(
    val isUserGesture: Boolean,
    val isSettled: Boolean,
    val index: Int,
)

private data class ChapterBackdropPalette(
    val title: String,
    val skyTop: Long,
    val skyBottom: Long,
    val sunTint: Long,
    val ridgeTint: Long,
)

@Stable
private data class TravelStageStates(
    val stageState: ParchmentState,
    val stripState: ParchmentState,
    val viewController: ParchmentParallaxController,
    val foundationState: LazyListState,
)

@Stable
private class TravelStoryUiState {
    var activeNoteIndex: Int by mutableIntStateOf(0)
    var syncOwner: String by mutableStateOf("init")
    var motionEnabled: Boolean by mutableStateOf(true)
    var programmaticCount: Int by mutableIntStateOf(0)
    var stageTopYPx: Int by mutableIntStateOf(0)

    fun statusText(
        engine: ShowcaseEngine,
        notes: List<TravelNote>,
    ): String {
        val activeNote = notes[activeNoteIndex.coerceIn(notes.indices)]
        return "g4:${engine.code} note=$activeNoteIndex ch=${activeNote.chapterIndex} " +
            "phase=${activeNote.phase} owner=$syncOwner motion=$motionEnabled"
    }

    fun onUserScrolled(
        index: Int,
        stripState: ParchmentState,
        scope: CoroutineScope,
    ) {
        if (index != activeNoteIndex || syncOwner != "scroll") {
            activeNoteIndex = index
            syncOwner = "scroll"
            scope.launch { stripState.scrollToItem(index) }
        }
    }

    fun jumpTo(
        target: Int,
        owner: String,
        engine: ShowcaseEngine,
        states: TravelStageStates,
        scope: CoroutineScope,
    ) {
        activeNoteIndex = target
        syncOwner = owner
        programmaticCount++
        scope.launch {
            try {
                if (owner != "strip") states.stripState.scrollToItem(target)
                when (engine) {
                    ShowcaseEngine.FOUNDATION -> states.foundationState.scrollToItem(target)
                    ShowcaseEngine.PARCHMENT_VIEW -> states.viewController.scrollToPosition(target)
                    ShowcaseEngine.PARCHMENT_NATIVE -> states.stageState.scrollToItem(target)
                }
                withFrameNanos { }
            } finally {
                programmaticCount = (programmaticCount - 1).coerceAtLeast(0)
            }
        }
    }
}

@Composable
internal fun TravelStoryScreen(
    engine: ShowcaseEngine,
    loadState: FeedLoadState,
    onLoadStateChange: (FeedLoadState) -> Unit,
) {
    val notes = remember { buildTravelNotes() }
    val uiState = remember { TravelStoryUiState() }
    val states =
        TravelStageStates(
            stageState = rememberParchmentState(),
            stripState = rememberParchmentState(),
            viewController = rememberParchmentParallaxController(),
            foundationState = rememberLazyListState(),
        )
    val scope = rememberCoroutineScope()

    TravelScrollSyncEffect(engine, notes.size, states, { uiState.programmaticCount > 0 }) { idx ->
        uiState.onUserScrolled(idx, states.stripState, scope)
    }

    val jumpToNote: (Int, String) -> Unit = { target, owner ->
        uiState.jumpTo(target.coerceIn(notes.indices), owner, engine, states, scope)
    }
    val screenHinge = LocalParchmentHingeBounds.current
    val stageHinge =
        remember(screenHinge, uiState.stageTopYPx) {
            TravelScrollSync.toStageHinge(screenHinge, uiState.stageTopYPx)
        }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp)) {
        ShowcaseStatusBar(status = uiState.statusText(engine, notes), tag = "g4:status")
        TravelToolbar(
            motionEnabled = uiState.motionEnabled,
            onJumpStart = { jumpToNote(0, "toolbar") },
            onJumpMid = { jumpToNote(notes.size / 2, "toolbar") },
            onJumpEnd = { jumpToNote(notes.lastIndex, "toolbar") },
            onReverseStep = { jumpToNote((uiState.activeNoteIndex - 1).coerceAtLeast(0), "reverse") },
            onToggleMotion = { uiState.motionEnabled = !uiState.motionEnabled },
        )
        TravelFilmstripShelf(notes, uiState.activeNoteIndex, states.stripState) { idx -> jumpToNote(idx, "strip") }
        Box(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .onGloballyPositioned { uiState.stageTopYPx = it.positionInParent().y.roundToInt() },
        ) {
            CompositionLocalProvider(LocalParchmentHingeBounds provides stageHinge) {
                TravelStageBody(engine, loadState, notes, uiState.motionEnabled, states) {
                    onLoadStateChange(FeedLoadState.READY)
                }
            }
        }
    }
}

@Composable
private fun TravelScrollSyncEffect(
    engine: ShowcaseEngine,
    noteCount: Int,
    states: TravelStageStates,
    isProgrammaticScroll: () -> Boolean,
    onScrollNoteChanged: (Int) -> Unit,
) {
    val latestProgrammatic by rememberUpdatedState(isProgrammaticScroll)
    val latestOnChanged by rememberUpdatedState(onScrollNoteChanged)

    LaunchedEffect(engine, noteCount, states) {
        if (noteCount > 0) {
            var userScrollActive = false
            val maxIndex = noteCount - 1
            snapshotFlow { TravelScrollSync.sample(engine, maxIndex, states) }.collect { sample ->
                when {
                    latestProgrammatic() -> userScrollActive = false
                    sample.isUserGesture -> {
                        userScrollActive = true
                        if (sample.index >= 0) latestOnChanged(sample.index)
                    }
                    userScrollActive -> {
                        if (sample.index >= 0) latestOnChanged(sample.index)
                        if (sample.isSettled) userScrollActive = false
                    }
                }
            }
        }
    }
}

@Composable
private fun TravelFilmstripShelf(
    notes: List<TravelNote>,
    activeNoteIndex: Int,
    stripState: ParchmentState,
    onSelect: (Int) -> Unit,
) {
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val shelfHeightDp =
        maxOf(
            FILMSTRIP_HEIGHT_DP.toFloat(),
            FILMSTRIP_BASE_PAD_DP + FILMSTRIP_TEXT_LINES_DP * fontScale,
        ).dp
    LazyParchmentShelf(
        modifier = Modifier.fillMaxWidth().height(shelfHeightDp),
        state = stripState,
        spacing = SHOWCASE_GAP_XS_DP.dp,
    ) {
        items(count = notes.size, key = { notes[it].id }) { idx ->
            TravelFilmstripTile(notes[idx], idx == activeNoteIndex) { onSelect(idx) }
        }
    }
}

@Composable
private fun TravelToolbar(
    motionEnabled: Boolean,
    onJumpStart: () -> Unit,
    onJumpMid: () -> Unit,
    onJumpEnd: () -> Unit,
    onReverseStep: () -> Unit,
    onToggleMotion: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
    ) {
        ShowcaseChip("Start", tag = "g4:start", onClick = onJumpStart)
        ShowcaseChip("Mid", tag = "g4:mid", onClick = onJumpMid)
        ShowcaseChip("End", tag = "g4:end", onClick = onJumpEnd)
        ShowcaseChip("Reverse", tag = "g4:reverse", onClick = onReverseStep)
        ShowcaseChip("Motion", selected = motionEnabled, tag = "g4:motion", onClick = onToggleMotion)
    }
}

@Composable
private fun TravelStageBody(
    engine: ShowcaseEngine,
    loadState: FeedLoadState,
    notes: List<TravelNote>,
    motionEnabled: Boolean,
    states: TravelStageStates,
    onRestore: () -> Unit,
) {
    when {
        loadState == FeedLoadState.ERROR -> {
            ShowcaseErrorPanel(message = "Travel story stills unavailable.", onRetry = onRestore)
        }
        loadState == FeedLoadState.EMPTY -> {
            ShowcaseEmptyPanel(message = "No travel chapters loaded.", onRestore = onRestore)
        }
        engine == ShowcaseEngine.PARCHMENT_NATIVE -> {
            NativeTravelParallax(notes, motionEnabled, states.stageState)
        }
        engine == ShowcaseEngine.PARCHMENT_VIEW -> {
            ViewTravelParallax(notes, motionEnabled, states.viewController)
        }
        else -> {
            FoundationTravelParallax(notes, states.foundationState)
        }
    }
}

@Composable
private fun NativeTravelParallax(
    notes: List<TravelNote>,
    motionEnabled: Boolean,
    stageState: ParchmentState,
) {
    val fgScenes = remember(notes) { buildTravelForegroundScenes(notes) }
    val bgLayers =
        remember(motionEnabled) {
            buildTravelBackdropLayers(
                farContent = { sceneId -> TravelBackdropViews.SkyLayer(sceneId) },
                midContent = { sceneId -> TravelBackdropViews.RidgeLayer(sceneId) },
                motionEnabled = motionEnabled,
            )
        }
    val options = remember(notes, motionEnabled) { buildTravelParallaxOptions(notes, motionEnabled) }
    val byId = remember(notes) { notes.associateBy { it.id } }
    val hinge = LocalParchmentHingeBounds.current
    val useTabletopSplit = !hinge.isVerticalHinge && hinge.isSeparating && !hinge.isEmpty && hinge.topPx > 0

    if (useTabletopSplit) {
        ParchmentParallaxStage(
            foregroundScenes = fgScenes,
            backgroundScenes = bgLayers[0].scenes,
            modifier = Modifier.fillMaxSize(),
            state = stageState,
            options = options,
            foregroundSpacing = TRAVEL_FG_SPACING_DP.dp,
            backgroundContent = { sceneId -> TravelBackdropViews.TabletopBackdrop(sceneId) },
            foregroundContent = { sceneId ->
                val note = byId[sceneId]
                if (note != null) TravelNoteCard(note)
            },
        )
    } else {
        ParchmentParallaxStage(
            foregroundScenes = fgScenes,
            backgroundLayers = bgLayers,
            modifier = Modifier.fillMaxSize(),
            state = stageState,
            options = options,
            foregroundSpacing = TRAVEL_FG_SPACING_DP.dp,
        ) { sceneId ->
            val note = byId[sceneId]
            if (note != null) TravelNoteCard(note)
        }
    }
}

@Composable
private fun ViewTravelParallax(
    notes: List<TravelNote>,
    motionEnabled: Boolean,
    controller: ParchmentParallaxController,
) {
    val density = LocalDensity.current
    val fgPx = with(density) { TRAVEL_FG_ROW_DP.dp.roundToPx().coerceAtLeast(1) }
    val bgPx = with(density) { TRAVEL_BG_ROW_DP.dp.roundToPx().coerceAtLeast(1) }
    val options = remember(notes, motionEnabled) { buildTravelParallaxOptions(notes, motionEnabled) }
    val layers =
        remember(notes, options, motionEnabled, fgPx, bgPx) {
            val fgSpecs =
                notes.map { note ->
                    ViewRowSpec(note.id, "Ch${note.chapterIndex + 1} [${note.phase}] — ${note.caption}", 1f)
                }
            val bgSpecs =
                List(TRAVEL_CHAPTER_COUNT) { idx ->
                    val palette = TravelBackdropViews.paletteFor(idx)
                    ViewRowSpec(TRAVEL_BG_ID_BASE + idx, "Backdrop Ch${idx + 1} · ${palette.title}", 1f)
                }
            ParallaxLayers(
                background = TravelParallaxViewAdapter(bgSpecs, bgPx, isBackdrop = true),
                foreground = TravelParallaxViewAdapter(fgSpecs, fgPx, isBackdrop = false),
                options = options,
                motionEnabled = motionEnabled,
            )
        }
    ParchmentParallax(TRAVEL_VIEW_PAIR_ID, layers, controller, Modifier.fillMaxSize())
}

@Composable
private fun FoundationTravelParallax(
    notes: List<TravelNote>,
    foundationState: LazyListState,
) {
    Box(modifier = Modifier.fillMaxSize()) {
        TravelBackdropViews.TabletopBackdrop(TRAVEL_BG_FAR_BASE)
        LazyColumn(
            state = foundationState,
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(TRAVEL_FG_SPACING_DP.dp),
        ) {
            itemsIndexed(items = notes, key = { _, item -> item.id }) { _, note ->
                TravelNoteCard(note)
            }
        }
    }
}

@Composable
private fun TravelFilmstripTile(
    note: TravelNote,
    active: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(SHOWCASE_CORNER_DP.dp)
    val bg = if (active) Color(COLOR_ACCENT_SOFT) else Color(COLOR_SURFACE)
    val border = if (active) Color(COLOR_ACCENT) else Color(COLOR_BORDER)
    val tileTitleStyle =
        ShowcaseTitleStyle.copy(fontSize = FILMSTRIP_TITLE_SP.sp, fontWeight = FontWeight.SemiBold)
    Column(
        modifier =
            Modifier
                .width(FILMSTRIP_CHIP_W_DP.dp)
                .heightIn(min = FILMSTRIP_HEIGHT_DP.dp)
                .clip(shape)
                .background(bg)
                .border(SHOWCASE_BORDER_DP.dp, border, shape)
                .clickable(onClick = onClick)
                .padding(SHOWCASE_GAP_XS_DP.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        BasicText(
            text = "Ch${note.chapterIndex + 1} • ${note.phase}",
            style = tileTitleStyle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        BasicText(
            text = "#${note.id}",
            style = ShowcaseMutedStyle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun TravelNoteCard(note: TravelNote) {
    val shape = RoundedCornerShape(SHOWCASE_CORNER_DP.dp)
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = TRAVEL_CARD_INSET_H_DP.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(Color(COLOR_SURFACE).copy(alpha = TRAVEL_CARD_ALPHA))
                    .border(SHOWCASE_BORDER_DP.dp, Color(COLOR_BORDER), shape)
                    .padding(horizontal = TRAVEL_CARD_PAD_H_DP.dp, vertical = TRAVEL_CARD_PAD_V_DP.dp),
            verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
        ) {
            BasicText(text = "Chapter ${note.chapterIndex + 1} [${note.phase}]", style = ShowcaseTitleStyle)
            BasicText(text = note.caption, style = ShowcaseBodyStyle)
        }
    }
}

private object TravelScrollSync {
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

private object TravelBackdropViews {
    private val palettes: List<ChapterBackdropPalette> =
        listOf(
            ChapterBackdropPalette("Dawn Valley", SKY_DAWN_TOP, SKY_DAWN_BOTTOM, SUN_DAWN_TINT, RIDGE_PINE_TINT),
            ChapterBackdropPalette(
                "Glacier Tarn",
                SKY_GLACIER_TOP,
                SKY_GLACIER_BOTTOM,
                SUN_GLACIER_TINT,
                RIDGE_ALPINE_TINT,
            ),
            ChapterBackdropPalette("Coastal Dusk", SKY_DUSK_TOP, SKY_DUSK_BOTTOM, SUN_DUSK_TINT, RIDGE_COAST_TINT),
        )

    fun paletteFor(chapterIndex: Int): ChapterBackdropPalette = palettes[chapterIndex.coerceIn(0, palettes.lastIndex)]

    fun dpToPx(
        context: Context,
        dp: Int,
    ): Int = (dp * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)

    @Composable
    fun SkyLayer(sceneId: Long) {
        val chapterIdx = (sceneId - TRAVEL_BG_FAR_BASE).toInt().coerceIn(0, TRAVEL_CHAPTER_COUNT - 1)
        val palette = paletteFor(chapterIdx)
        val brush =
            remember(palette) {
                Brush.verticalGradient(listOf(Color(palette.skyTop), Color(palette.skyBottom)))
            }
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(brush)
                    .drawBehind {
                        drawCircle(
                            color = Color(palette.sunTint).copy(alpha = SUN_ALPHA),
                            radius = size.minDimension * SUN_RADIUS_FRACTION,
                            center = Offset(size.width * SUN_CENTER_X_FRACTION, size.height * SUN_CENTER_Y_FRACTION),
                        )
                    }.padding(SHOWCASE_GAP_SM_DP.dp),
            contentAlignment = Alignment.TopStart,
        ) {
            BasicText(
                text = "Sky Layer · Ch${chapterIdx + 1} ${palette.title}",
                style = ShowcaseMutedStyle.copy(color = Color(COLOR_INK)),
            )
        }
    }

    @Composable
    fun RidgeLayer(sceneId: Long) {
        val chapterIdx = (sceneId - TRAVEL_BG_MID_BASE).toInt().coerceIn(0, TRAVEL_CHAPTER_COUNT - 1)
        val palette = paletteFor(chapterIdx)
        val ridgeColor = Color(palette.ridgeTint)
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .drawBehind {
                        val width = size.width
                        val height = size.height
                        val backRidge =
                            Path().apply {
                                moveTo(0f, height * RIDGE_BAND_TOP_FRACTION)
                                lineTo(width * RIDGE_BACK_PEAK_X, height * RIDGE_BACK_PEAK_Y)
                                lineTo(width, height * RIDGE_EDGE_Y)
                                lineTo(width, height)
                                lineTo(0f, height)
                                close()
                            }
                        drawPath(backRidge, color = ridgeColor.copy(alpha = RIDGE_BACK_ALPHA))
                        val frontRidge =
                            Path().apply {
                                moveTo(0f, height * RIDGE_BAND_TOP_FRACTION)
                                lineTo(width * RIDGE_PEAK_A_X, height * RIDGE_PEAK_A_Y)
                                lineTo(width * RIDGE_VALLEY_X, height * RIDGE_VALLEY_Y)
                                lineTo(width * RIDGE_PEAK_B_X, height * RIDGE_PEAK_B_Y)
                                lineTo(width, height * RIDGE_EDGE_Y)
                                lineTo(width, height)
                                lineTo(0f, height)
                                close()
                            }
                        drawPath(frontRidge, color = ridgeColor.copy(alpha = RIDGE_ALPHA))
                    }.padding(SHOWCASE_GAP_SM_DP.dp),
            contentAlignment = Alignment.BottomEnd,
        ) {
            BasicText(
                text = "Ridge Layer · Ch${chapterIdx + 1}",
                style = ShowcaseMutedStyle.copy(color = Color(COLOR_SURFACE)),
            )
        }
    }

    @Composable
    fun TabletopBackdrop(sceneId: Long) {
        val chapterIdx = (sceneId - TRAVEL_BG_FAR_BASE).toInt().coerceIn(0, TRAVEL_CHAPTER_COUNT - 1)
        Box(modifier = Modifier.fillMaxSize()) {
            SkyLayer(TRAVEL_BG_FAR_BASE + chapterIdx)
            RidgeLayer(TRAVEL_BG_MID_BASE + chapterIdx)
        }
    }
}

private class TravelParallaxViewAdapter(
    private val rows: List<ViewRowSpec>,
    private val fixedHeightPx: Int,
    private val isBackdrop: Boolean,
) : BaseAdapter(),
    ItemExtentProvider {
    override fun getCount(): Int = rows.size

    override fun getItem(position: Int): Any = rows[position]

    override fun getItemId(position: Int): Long = rows[position].id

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
        val view =
            (convertView as? TextView)
                ?: TextView(context).apply {
                    setTextColor(COLOR_INK.toInt())
                    textSize = if (isBackdrop) VIEW_BG_TEXT_SP else VIEW_TEXT_SP
                    gravity = if (isBackdrop) Gravity.TOP or Gravity.START else Gravity.CENTER_VERTICAL
                    if (!isBackdrop) applyForegroundStyle(this, context)
                }
        val spec = rows[position]
        view.text = spec.label
        view.contentDescription = spec.label
        if (isBackdrop) {
            applyBackdropStyle(view, context, position)
        }
        val params = view.layoutParams
        if (params == null || params.height != fixedHeightPx) {
            view.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, fixedHeightPx)
        }
        return view
    }

    private fun applyForegroundStyle(
        view: TextView,
        context: Context,
    ) {
        val insetH = TravelBackdropViews.dpToPx(context, TRAVEL_CARD_INSET_H_DP)
        val insetV = TravelBackdropViews.dpToPx(context, TRAVEL_CARD_INSET_V_DP)
        val padH = TravelBackdropViews.dpToPx(context, TRAVEL_CARD_PAD_H_DP)
        val padV = TravelBackdropViews.dpToPx(context, TRAVEL_CARD_PAD_V_DP)
        val card =
            GradientDrawable().apply {
                cornerRadius = TravelBackdropViews.dpToPx(context, SHOWCASE_CORNER_DP).toFloat()
                setColor(VIEW_FG_TRANSLUCENT_SURFACE.toInt())
                setStroke(TravelBackdropViews.dpToPx(context, SHOWCASE_BORDER_DP), COLOR_BORDER.toInt())
            }
        view.background = InsetDrawable(card, insetH, insetV, insetH, insetV)
        view.setPadding(padH + insetH, padV + insetV, padH + insetH, padV + insetV)
    }

    private fun applyBackdropStyle(
        view: TextView,
        context: Context,
        position: Int,
    ) {
        val palette = TravelBackdropViews.paletteFor(position)
        val sky =
            GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(palette.skyTop.toInt(), palette.skyBottom.toInt()),
            )
        val ridgeTint = ((palette.ridgeTint and VIEW_RGB_MASK) or VIEW_RIDGE_ALPHA_MASK).toInt()
        val ridge = GradientDrawable().apply { setColor(ridgeTint) }
        val layers = LayerDrawable(arrayOf(sky, ridge))
        val ridgeTop = (fixedHeightPx * RIDGE_BAND_TOP_FRACTION).toInt().coerceAtLeast(0)
        layers.setLayerInset(1, 0, ridgeTop, 0, 0)
        view.background = layers
        val pad = TravelBackdropViews.dpToPx(context, SHOWCASE_GAP_SM_DP)
        view.setPadding(pad, pad, pad, pad)
    }
}
