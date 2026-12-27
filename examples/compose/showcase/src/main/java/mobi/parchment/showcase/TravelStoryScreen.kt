// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import mobi.parchment.compose.ParallaxLayers
import mobi.parchment.compose.ParchmentParallax
import mobi.parchment.compose.ParchmentParallaxController
import mobi.parchment.compose.lazy.LazyParchmentShelf
import mobi.parchment.compose.lazy.ParchmentParallaxStage
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.rememberParchmentState
import mobi.parchment.compose.rememberParchmentParallaxController
import mobi.parchment.widget.adapterview.ParallaxOptions

private const val FILMSTRIP_HEIGHT_DP: Int = 56
private const val FILMSTRIP_CHIP_W_DP: Int = 104
private const val TRAVEL_VIEW_PAIR_ID: Long = 440L
private const val TRAVEL_FG_ROW_DP: Int = 104
private const val TRAVEL_BG_ROW_DP: Int = 180
private const val SKY_TINT: Long = 0xFFD9E6F2
private const val RIDGE_TINT: Long = 0xFFC5D6CF
private const val TRAVEL_BG_ID_BASE: Long = 4900L
private const val TRAVEL_CHAPTER_COUNT: Int = 3

@Composable
internal fun TravelStoryScreen(
    engine: ShowcaseEngine,
    loadState: FeedLoadState,
    onLoadStateChange: (FeedLoadState) -> Unit,
) {
    val notes = remember { buildTravelNotes() }
    var activeNoteIndex by remember { mutableIntStateOf(0) }
    var syncOwner by remember { mutableStateOf("init") }
    var motionEnabled by remember { mutableStateOf(true) }
    val stageState = rememberParchmentState()
    val stripState = rememberParchmentState()
    val viewParallaxController = rememberParchmentParallaxController()
    val foundationState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    val activeNote = notes[activeNoteIndex.coerceIn(notes.indices)]
    val status =
        "g4:${engine.code} note=$activeNoteIndex ch=${activeNote.chapterIndex} " +
            "phase=${activeNote.phase} owner=$syncOwner motion=$motionEnabled"

    val jumpToNote: (Int, String) -> Unit = { target, owner ->
        val clamped = target.coerceIn(notes.indices)
        activeNoteIndex = clamped
        syncOwner = owner
        scope.launch {
            if (owner != "strip") stripState.scrollToItem(clamped)
            when (engine) {
                ShowcaseEngine.FOUNDATION -> foundationState.scrollToItem(clamped)
                ShowcaseEngine.PARCHMENT_VIEW -> viewParallaxController.scrollToPosition(clamped)
                ShowcaseEngine.PARCHMENT_NATIVE -> stageState.scrollToItem(clamped)
            }
        }
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp)) {
        ShowcaseStatusBar(status = status, tag = "g4:status")
        TravelToolbar(
            motionEnabled = motionEnabled,
            onJumpStart = { jumpToNote(0, "toolbar") },
            onJumpMid = { jumpToNote(notes.size / 2, "toolbar") },
            onJumpEnd = { jumpToNote(notes.lastIndex, "toolbar") },
            onReverseStep = { jumpToNote((activeNoteIndex - 1).coerceAtLeast(0), "reverse") },
            onToggleMotion = { motionEnabled = !motionEnabled },
        )
        TravelFilmstripShelf(notes, activeNoteIndex, stripState) { idx -> jumpToNote(idx, "strip") }
        TravelStageBody(
            engine,
            loadState,
            notes,
            motionEnabled,
            stageState,
            viewParallaxController,
            foundationState,
        ) { onLoadStateChange(FeedLoadState.READY) }
    }
}

@Composable
private fun TravelFilmstripShelf(
    notes: List<TravelNote>,
    activeNoteIndex: Int,
    stripState: ParchmentState,
    onSelect: (Int) -> Unit,
) {
    LazyParchmentShelf(
        modifier = Modifier.fillMaxWidth().height(FILMSTRIP_HEIGHT_DP.dp),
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
    stageState: ParchmentState,
    viewParallaxController: ParchmentParallaxController,
    foundationState: LazyListState,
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
            NativeTravelParallax(notes, motionEnabled, stageState)
        }
        engine == ShowcaseEngine.PARCHMENT_VIEW -> {
            ViewTravelParallax(notes, motionEnabled, viewParallaxController)
        }
        else -> {
            FoundationTravelParallax(notes, foundationState)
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
                farContent = { sceneId -> TravelBackdropCard("Sky Layer #$sceneId", SKY_TINT) },
                midContent = { sceneId -> TravelBackdropCard("Ridge Layer #$sceneId", RIDGE_TINT) },
                motionEnabled = motionEnabled,
            )
        }
    val options =
        remember(motionEnabled) {
            if (motionEnabled) {
                ParallaxOptions.DEFAULT
            } else {
                ParallaxOptions.Builder().presentation(ParallaxOptions.Presentation.ONE_SCENE).build()
            }
        }
    val byId = remember(notes) { notes.associateBy { it.id } }

    ParchmentParallaxStage(
        foregroundScenes = fgScenes,
        backgroundLayers = bgLayers,
        modifier = Modifier.fillMaxSize(),
        state = stageState,
        options = options,
        foregroundSpacing = SHOWCASE_GAP_SM_DP.dp,
    ) { sceneId ->
        val note = byId[sceneId]
        if (note != null) {
            TravelNoteCard(note)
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
    val fgPx = with(density) { TRAVEL_FG_ROW_DP.dp.roundToPx() }
    val bgPx = with(density) { TRAVEL_BG_ROW_DP.dp.roundToPx() }
    val layers =
        remember(notes, motionEnabled, fgPx, bgPx) {
            val fgSpecs = notes.map { ViewRowSpec(it.id, "[${it.phase}] ${it.caption}", 1f, COLOR_SURFACE) }
            val bgSpecs =
                List(TRAVEL_CHAPTER_COUNT) { idx ->
                    ViewRowSpec(TRAVEL_BG_ID_BASE + idx, "Backdrop Chapter ${idx + 1}", 1f, SKY_TINT)
                }
            ParallaxLayers(
                background = ShowcaseViewAdapter(bgSpecs, fixedHeightPx = bgPx),
                foreground = ShowcaseViewAdapter(fgSpecs, fixedHeightPx = fgPx),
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
        TravelBackdropCard("Static Backdrop Plane", SKY_TINT)
        LazyColumn(
            state = foundationState,
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp),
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
    Column(
        modifier =
            Modifier
                .width(FILMSTRIP_CHIP_W_DP.dp)
                .height(FILMSTRIP_HEIGHT_DP.dp)
                .clip(shape)
                .background(bg)
                .border(SHOWCASE_BORDER_DP.dp, border, shape)
                .clickable(onClick = onClick)
                .padding(SHOWCASE_GAP_XS_DP.dp),
    ) {
        BasicText(text = "Ch${note.chapterIndex + 1} • ${note.phase}", style = ShowcaseTitleStyle)
        BasicText(text = "#${note.id}", style = ShowcaseMutedStyle)
    }
}

@Composable
private fun TravelNoteCard(note: TravelNote) {
    val shape = RoundedCornerShape(SHOWCASE_CORNER_DP.dp)
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(Color(COLOR_SURFACE))
                .border(SHOWCASE_BORDER_DP.dp, Color(COLOR_BORDER), shape)
                .padding(SHOWCASE_GAP_SM_DP.dp),
        verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
    ) {
        BasicText(text = "Chapter ${note.chapterIndex + 1} [${note.phase}]", style = ShowcaseTitleStyle)
        BasicText(text = note.caption, style = ShowcaseBodyStyle)
    }
}

@Composable
private fun TravelBackdropCard(
    label: String,
    tint: Long,
) {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(Color(tint))
                .padding(SHOWCASE_GAP_SM_DP.dp),
    ) {
        BasicText(text = label, style = ShowcaseMutedStyle)
    }
}
