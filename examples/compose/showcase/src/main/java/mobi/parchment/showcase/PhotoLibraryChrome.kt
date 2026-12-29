// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import mobi.parchment.compose.CarouselStyle
import mobi.parchment.compose.ParchmentCarousel
import mobi.parchment.compose.ParchmentCarouselController
import mobi.parchment.compose.ParchmentItemCallbacks
import mobi.parchment.compose.lazy.ParchmentBackReturnState
import mobi.parchment.compose.lazy.ParchmentCarouselPreset
import mobi.parchment.compose.lazy.ParchmentIndicatorStyle
import mobi.parchment.compose.lazy.ParchmentMorphMode
import mobi.parchment.compose.lazy.maskClipFade
import mobi.parchment.compose.lazy.parchmentBackReturnTransition
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.CarouselIndicatorView
import mobi.parchment.widget.adapterview.MaskedCarouselView
import mobi.parchment.widget.adapterview.ScrollCompletion
import mobi.parchment.widget.adapterview.ScrollState

internal const val PHOTO_CAROUSEL_CARD_DP: Int = 224
internal const val PHOTO_CAROUSEL_HEIGHT_DP: Int = 248
internal const val PHOTO_CORNER_DP: Int = 16
internal const val PHOTO_CAROUSEL_PARALLAX: Float = 0.5f

private const val PHOTO_SELECTED_BORDER_DP: Int = 2
private const val PHOTO_ACCENT_BAR_HEIGHT_DP: Int = 3
private const val PHOTO_SCRIM_TOP_DP: Int = 32
private const val PHOTO_CAROUSEL_SCRIM_TOP_DP: Int = 44
private const val PHOTO_MAX_CAPTION_LINES: Int = 2
private const val PHOTO_DETAIL_SHEET_MAX_FRACTION: Float = 0.48f
private const val PHOTO_DETAIL_CLOSE_PAD_DP: Int = 12
private const val VIEW_INDICATOR_HEIGHT_DP: Int = 12
private const val VIEW_AUTOPLAY_INTERVAL_MS: Long = 4_000L
private const val VIEW_AUTOPLAY_RESUME_DELAY_MS: Long = 1_500L
private const val VIEW_AUTOPLAY_POLL_MS: Long = 100L
private const val NANOS_PER_MILLI: Long = 1_000_000L
private const val CENTERED_VISIBLE_SPAN: Int = 2
private const val HALF_DIVISOR: Int = 2
private const val MAX_PAGE_OFFSET_FRACTION: Float = 0.999f

internal enum class PhotoToolbarAction {
    PREPEND,
    DROP_SELECTED,
    OPEN_DETAIL,
    BACK_CANCEL,
    BACK_COMMIT,
    ZOOM_IN,
    ZOOM_OUT,
    LASSO_DEMO,
}

internal enum class PhotoCarouselPreset(
    val preset: MaskedCarouselView.Preset,
    val nativePreset: ParchmentCarouselPreset,
    val label: String,
) {
    CENTERED_HERO(MaskedCarouselView.Preset.CENTERED_HERO, ParchmentCarouselPreset.CENTERED_HERO, "Centered Hero"),
    HERO(MaskedCarouselView.Preset.HERO, ParchmentCarouselPreset.HERO, "Hero"),
    MULTI_BROWSE(MaskedCarouselView.Preset.MULTI_BROWSE, ParchmentCarouselPreset.MULTI_BROWSE, "Multi-Browse"),
    UNCONTAINED(MaskedCarouselView.Preset.UNCONTAINED, ParchmentCarouselPreset.UNCONTAINED, "Uncontained"),
    FULL_SCREEN(MaskedCarouselView.Preset.FULL_SCREEN, ParchmentCarouselPreset.FULL_SCREEN, "Full Screen"),
    ;

    val code: String
        get() = preset.name.lowercase()

    val testTag: String
        get() = "g2:preset_$code"

    fun next(): PhotoCarouselPreset =
        when (this) {
            HERO -> MULTI_BROWSE
            MULTI_BROWSE -> CENTERED_HERO
            CENTERED_HERO -> UNCONTAINED
            UNCONTAINED -> FULL_SCREEN
            FULL_SCREEN -> HERO
        }

    fun previous(): PhotoCarouselPreset =
        when (this) {
            HERO -> FULL_SCREEN
            MULTI_BROWSE -> HERO
            CENTERED_HERO -> MULTI_BROWSE
            UNCONTAINED -> CENTERED_HERO
            FULL_SCREEN -> UNCONTAINED
        }

    companion object {
        fun fromCode(raw: String?): PhotoCarouselPreset {
            val trimmed = raw?.trim()
            if (trimmed.isNullOrEmpty()) return CENTERED_HERO
            val normalized = trimmed.lowercase().replace("-", "_").replace(" ", "_")
            return when (normalized) {
                "hero" -> HERO
                "multi_browse", "multibrowse" -> MULTI_BROWSE
                "centered_hero", "centeredhero" -> CENTERED_HERO
                "uncontained" -> UNCONTAINED
                "full_screen", "fullscreen" -> FULL_SCREEN
                else ->
                    entries.firstOrNull { it.code == normalized || it.name.equals(trimmed, ignoreCase = true) }
                        ?: CENTERED_HERO
            }
        }
    }
}

@Immutable
internal data class PhotoCarouselConfig(
    val preset: PhotoCarouselPreset = PhotoCarouselPreset.CENTERED_HERO,
    val autoPlayEnabled: Boolean = false,
    val vertical: Boolean = false,
    val circular: Boolean = false,
    val indicatorStyle: ParchmentIndicatorStyle = ParchmentIndicatorStyle.SCROLLING_DOTS,
) {
    fun toggleAutoPlay(): PhotoCarouselConfig {
        val nextAutoPlay = !autoPlayEnabled
        val nextIndicator =
            if (nextAutoPlay) {
                ParchmentIndicatorStyle.SEGMENTED_BAR
            } else {
                ParchmentIndicatorStyle.SCROLLING_DOTS
            }
        return copy(autoPlayEnabled = nextAutoPlay, indicatorStyle = nextIndicator)
    }

    fun cycleIndicatorStyle(): PhotoCarouselConfig {
        val nextIndicator =
            when (indicatorStyle) {
                ParchmentIndicatorStyle.WORM -> ParchmentIndicatorStyle.EXPANDING_PILL
                ParchmentIndicatorStyle.EXPANDING_PILL -> ParchmentIndicatorStyle.SCROLLING_DOTS
                ParchmentIndicatorStyle.SCROLLING_DOTS -> ParchmentIndicatorStyle.SEGMENTED_BAR
                ParchmentIndicatorStyle.SEGMENTED_BAR -> ParchmentIndicatorStyle.WORM
            }
        return copy(indicatorStyle = nextIndicator)
    }
}

@Immutable
internal data class PhotoControlsState(
    val mode: ParchmentMorphMode,
    val carousel: PhotoCarouselConfig,
    val lassoActive: Boolean,
    val detailOpen: Boolean = false,
)

@Immutable
private data class ViewCarouselPageState(
    val activePage: Int,
    val offsetFraction: Float,
)

@Immutable
private data class ViewIndicatorRenderState(
    val activeArgb: Int,
    val inactiveArgb: Int,
    val viewStyle: CarouselIndicatorView.Style,
    val pageCount: Int,
    val activePage: Int,
    val offsetFraction: Float,
    val circular: Boolean,
    val autoPlayEnabled: Boolean,
    val description: String,
)

@Stable
private class IndicatorViewHolder {
    var view: CarouselIndicatorView? = null
}

@Composable
internal fun PhotoModeSelectorBar(
    activeMode: ParchmentMorphMode,
    onModeChange: (ParchmentMorphMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalCoastalTokens.current
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = tokens.spacing.lg, vertical = tokens.spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoastalChip("Pattern", selected = activeMode == ParchmentMorphMode.GRID, tag = "g2:mode_pattern") {
            onModeChange(ParchmentMorphMode.GRID)
        }
        CoastalChip("Masonry", selected = activeMode == ParchmentMorphMode.MASONRY, tag = "g2:mode_masonry") {
            onModeChange(ParchmentMorphMode.MASONRY)
        }
        CoastalChip("Justified", selected = activeMode == ParchmentMorphMode.JUSTIFIED, tag = "g2:mode_justified") {
            onModeChange(ParchmentMorphMode.JUSTIFIED)
        }
        CoastalChip("Carousel", selected = activeMode == ParchmentMorphMode.CAROUSEL, tag = "g2:mode_carousel") {
            onModeChange(ParchmentMorphMode.CAROUSEL)
        }
    }
}

@Composable
internal fun PhotoControlsSection(
    state: PhotoControlsState,
    onCarouselChange: (PhotoCarouselConfig) -> Unit,
    onAction: (PhotoToolbarAction) -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current

    Column(verticalArrangement = Arrangement.spacedBy(tokens.spacing.md)) {
        Column(verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm)) {
            BasicText(text = "GALLERY & GRID", style = typography.eyebrow)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
            ) {
                CoastalChip("Prepend", tag = "g2:prepend") { onAction(PhotoToolbarAction.PREPEND) }
                CoastalChip("Drop Sel", tag = "g2:drop_sel") { onAction(PhotoToolbarAction.DROP_SELECTED) }
                CoastalChip("Detail", tag = "g2:detail") { onAction(PhotoToolbarAction.OPEN_DETAIL) }
                if (!state.detailOpen) {
                    CoastalChip("Back Cancel", tag = "g2:back_cancel") { onAction(PhotoToolbarAction.BACK_CANCEL) }
                    CoastalChip("Back Commit", tag = "g2:back_commit") { onAction(PhotoToolbarAction.BACK_COMMIT) }
                }
                CoastalChip("Cols -", tag = "g2:zoom_in") { onAction(PhotoToolbarAction.ZOOM_IN) }
                CoastalChip("Cols +", tag = "g2:zoom_out") { onAction(PhotoToolbarAction.ZOOM_OUT) }
                CoastalChip("Lasso 3", selected = state.lassoActive, tag = "g2:lasso_demo") {
                    onAction(PhotoToolbarAction.LASSO_DEMO)
                }
            }
        }
        if (state.mode == ParchmentMorphMode.CAROUSEL) {
            PhotoChromeParts.CarouselControls(state.carousel, onCarouselChange)
        }
    }
}

@Stable
internal class PhotoFocusRegistry {
    private val requesters: HashMap<Long, FocusRequester> = HashMap()
    private val attachCounts: HashMap<Long, Int> = HashMap()

    fun requesterFor(id: Long): FocusRequester = requesters.getOrPut(id) { FocusRequester() }

    fun setAttached(
        id: Long,
        attached: Boolean,
    ) {
        val current = attachCounts[id] ?: 0
        if (attached) {
            attachCounts[id] = current + 1
        } else if (current <= 1) {
            attachCounts.remove(id)
        } else {
            attachCounts[id] = current - 1
        }
    }

    fun tryRequestFocus(id: Long?): Boolean {
        val requester = id?.let { requesters[it] }
        val isAttached = id != null && (attachCounts[id] ?: 0) > 0
        return isAttached && requester != null && requester.requestFocus()
    }

    fun requestFocusIfAttached(id: Long?) {
        if (!tryRequestFocus(id)) return
    }
}

@Composable
internal fun PhotoCard(
    photo: PhotoEntry,
    selected: Boolean,
    modifier: Modifier,
    onSelect: (Long) -> Unit,
    captionOverlay: Boolean = false,
    focusRegistry: PhotoFocusRegistry? = null,
) {
    val tokens = LocalCoastalTokens.current
    val shapes = LocalCoastalShapes.current
    val audio = LocalShowcaseTvAudio.current
    val view = LocalView.current
    val borderColor = if (selected) tokens.colors.ink.accent else tokens.colors.surfaces.outline
    val borderWidth = if (selected) PHOTO_SELECTED_BORDER_DP.dp else SHOWCASE_BORDER_DP.dp
    val focusChromeMod =
        with(PhotoDetailParts) {
            Modifier.photoCardFocusRequester(photo.id, focusRegistry)
        }.coastalTvFocusable(
            cornerRadius = if (captionOverlay) PHOTO_CORNER_DP.dp else tokens.spacing.cardRadius,
            scaleOnFocus = !captionOverlay,
        )
    val surfaceMod =
        if (captionOverlay) {
            modifier.fillMaxWidth().then(focusChromeMod).background(tokens.colors.surfaces.surface)
        } else {
            modifier
                .fillMaxWidth()
                .then(focusChromeMod)
                .clip(shapes.card)
                .background(tokens.colors.surfaces.surface)
                .border(borderWidth, borderColor, shapes.card)
        }

    Box(
        modifier =
            surfaceMod
                .semantics { testTag = "g2:photo_${photo.id}" }
                .clickable(role = Role.Button) {
                    audio.playClick(view)
                    onSelect(photo.id)
                },
    ) {
        CoastalArtworkCanvas(photo.artworkRes, photo.framing, Modifier.matchParentSize())
        with(PhotoChromeParts) {
            if (captionOverlay) CarouselCaptionOverlay(photo, selected) else GridCaptionOverlay(photo, selected)
        }
    }
}

@Composable
internal fun PhotoDetailOverlay(
    photo: PhotoEntry,
    backState: ParchmentBackReturnState,
    showStatus: Boolean,
    statusProvider: () -> String,
    onBackCancel: () -> Unit,
    onBackCommit: () -> Unit,
    onClose: () -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val shapes = LocalCoastalShapes.current
    val focusHost = LocalShowcaseTvFocusHost.current
    val closeFocusRequester = remember { FocusRequester() }
    var closeAttached by remember { mutableStateOf(false) }

    DisposableEffect(focusHost) {
        focusHost.pushModal()
        onDispose { focusHost.popModal() }
    }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        closeFocusRequester.requestFocusIfAttached(closeAttached)
    }

    BoxWithConstraints(
        modifier =
            Modifier
                .fillMaxSize()
                .parchmentBackReturnTransition(backState)
                .background(tokens.colors.surfaces.canvas)
                .pointerInput(Unit) { detectTapGestures { } }
                .tvFocusTrapGroup()
                .semantics { testTag = "g2:detail_overlay" },
    ) {
        val maxSheetHeight = maxHeight * PHOTO_DETAIL_SHEET_MAX_FRACTION
        Column(modifier = Modifier.fillMaxSize()) {
            PhotoDetailParts.DetailArtworkPane(
                photo = photo,
                closeRequester = closeFocusRequester,
                onCloseAttachChanged = { closeAttached = it },
                onClose = onClose,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
            PhotoChromeParts.DetailAtlasSheet(
                photo = photo,
                showStatus = showStatus,
                statusProvider = statusProvider,
                onBackCancel = onBackCancel,
                onBackCommit = onBackCommit,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = maxSheetHeight)
                        .clip(shapes.sheetTop),
            )
        }
    }
}

@Composable
internal fun PhotoViewCarousel(
    carouselId: Long,
    adapter: ShowcaseViewAdapter,
    controller: ParchmentCarouselController,
    callbacks: ParchmentItemCallbacks,
    pageCount: Int,
    carousel: PhotoCarouselConfig,
) {
    val tokens = LocalCoastalTokens.current
    val density = LocalDensity.current
    val style =
        CarouselStyle(
            preset = carousel.preset.preset,
            preferredCardWidthPx = with(density) { PHOTO_CAROUSEL_CARD_DP.dp.roundToPx() },
            cornerRadiusPx = with(density) { PHOTO_CORNER_DP.dp.toPx() },
            isVertical = carousel.vertical,
            isCircular = carousel.circular,
            itemMaskParallaxFactor = PHOTO_CAROUSEL_PARALLAX,
            tapToFocus = true,
        )
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = tokens.spacing.lg),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val carouselMod =
            if (carousel.vertical) {
                Modifier.weight(1f).fillMaxWidth()
            } else {
                Modifier.fillMaxWidth().height(PHOTO_CAROUSEL_HEIGHT_DP.dp)
            }
        ParchmentCarousel(
            carouselId = carouselId,
            adapter = adapter,
            style = style,
            controller = controller,
            modifier = carouselMod,
            callbacks = callbacks,
        )
        PhotoViewCarouselIndicator(controller, pageCount, carousel)
    }
}

@Composable
internal fun PhotoViewCarouselIndicator(
    controller: ParchmentCarouselController,
    pageCount: Int,
    carousel: PhotoCarouselConfig,
) {
    val tokens = LocalCoastalTokens.current
    val density = LocalDensity.current
    val isInspection = LocalInspectionMode.current
    val coroutineScope = rememberCoroutineScope()
    val reducedMotion = isInspection || coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor == 0f
    val holder = remember { IndicatorViewHolder() }
    val preferredCardWidthPx = with(density) { PHOTO_CAROUSEL_CARD_DP.dp.roundToPx().coerceAtLeast(1) }
    val pageState =
        PhotoChromeParts.resolveViewCarouselPageState(
            controller = controller,
            pageCount = pageCount,
            preset = carousel.preset,
            circular = carousel.circular,
            preferredCardWidthPx = preferredCardWidthPx,
        )
    val viewStyle = PhotoChromeParts.toViewIndicatorStyle(carousel.indicatorStyle)
    val description = if (pageCount > 0) "Page ${pageState.activePage + 1} of $pageCount" else ""
    val renderState =
        ViewIndicatorRenderState(
            activeArgb =
                tokens.colors.ink.accent
                    .toArgb(),
            inactiveArgb =
                tokens.colors.surfaces.outline
                    .toArgb(),
            viewStyle = viewStyle,
            pageCount = pageCount,
            activePage = pageState.activePage,
            offsetFraction = pageState.offsetFraction,
            circular = carousel.circular,
            autoPlayEnabled = carousel.autoPlayEnabled,
            description = description,
        )

    LaunchedEffect(controller, carousel.autoPlayEnabled, pageCount, carousel.preset, reducedMotion) {
        if (carousel.autoPlayEnabled && pageCount > 1 && !reducedMotion) {
            PhotoChromeParts.runViewCarouselAutoPlay(controller, pageCount, carousel.preset) {
                holder.view?.segmentProgress = it
            }
        } else {
            holder.view?.segmentProgress = 0f
        }
    }

    PhotoChromeParts.ViewIndicatorBox(holder = holder, state = renderState)
}

@Immutable
private object PhotoDetailParts {
    @Composable
    fun Modifier.photoCardFocusRequester(
        photoId: Long,
        focusRegistry: PhotoFocusRegistry?,
    ): Modifier {
        if (focusRegistry == null) return this
        DisposableEffect(focusRegistry, photoId) {
            focusRegistry.setAttached(photoId, true)
            onDispose { focusRegistry.setAttached(photoId, false) }
        }
        return this.focusRequester(focusRegistry.requesterFor(photoId))
    }

    @Composable
    fun DetailArtworkPane(
        photo: PhotoEntry,
        closeRequester: FocusRequester,
        onCloseAttachChanged: (Boolean) -> Unit,
        onClose: () -> Unit,
        modifier: Modifier = Modifier,
    ) {
        Box(modifier = modifier) {
            CoastalArtworkCanvas(
                resId = photo.artworkRes,
                framing = photo.framing,
                modifier = Modifier.matchParentSize(),
                contentDescription = photo.title,
            )
            DisposableEffect(Unit) {
                onCloseAttachChanged(true)
                onDispose { onCloseAttachChanged(false) }
            }
            CoastalChip(
                label = "Close",
                selected = false,
                tag = "g2:detail_close",
                modifier =
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(PHOTO_DETAIL_CLOSE_PAD_DP.dp)
                        .focusRequester(closeRequester),
                onClick = onClose,
            )
        }
    }
}

@Immutable
private object PhotoChromeParts {
    fun toViewIndicatorStyle(style: ParchmentIndicatorStyle): CarouselIndicatorView.Style =
        when (style) {
            ParchmentIndicatorStyle.WORM -> CarouselIndicatorView.Style.WORM
            ParchmentIndicatorStyle.EXPANDING_PILL -> CarouselIndicatorView.Style.EXPANDING_PILL
            ParchmentIndicatorStyle.SCROLLING_DOTS -> CarouselIndicatorView.Style.SCROLLING_DOTS
            ParchmentIndicatorStyle.SEGMENTED_BAR -> CarouselIndicatorView.Style.SEGMENTED_BAR
        }

    @Composable
    fun CarouselControls(
        carousel: PhotoCarouselConfig,
        onCarouselChange: (PhotoCarouselConfig) -> Unit,
    ) {
        val tokens = LocalCoastalTokens.current
        val typography = LocalCoastalTypography.current
        val indicatorLabel =
            when (carousel.indicatorStyle) {
                ParchmentIndicatorStyle.WORM -> "Indicator: Worm"
                ParchmentIndicatorStyle.EXPANDING_PILL -> "Indicator: Pill"
                ParchmentIndicatorStyle.SCROLLING_DOTS -> "Indicator: Dots"
                ParchmentIndicatorStyle.SEGMENTED_BAR -> "Indicator: Bars"
            }

        Column(verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm)) {
            BasicText(text = "CAROUSEL", style = typography.eyebrow)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
            ) {
                CoastalChip("Preset: ${carousel.preset.label}", selected = true, tag = "g2:carousel_preset") {
                    onCarouselChange(carousel.copy(preset = carousel.preset.next()))
                }
                for (option in PhotoCarouselPreset.entries) {
                    CoastalChip(option.label, selected = carousel.preset == option, tag = option.testTag) {
                        onCarouselChange(carousel.copy(preset = option))
                    }
                }
                CoastalChip(
                    label = if (carousel.vertical) "Axis: Vertical" else "Axis: Horizontal",
                    selected = carousel.vertical,
                    tag = "g2:carousel_vertical",
                    onClick = { onCarouselChange(carousel.copy(vertical = !carousel.vertical)) },
                )
                CoastalChip(
                    label = if (carousel.circular) "Wrap: Circular" else "Wrap: Finite",
                    selected = carousel.circular,
                    tag = "g2:carousel_circular",
                    onClick = { onCarouselChange(carousel.copy(circular = !carousel.circular)) },
                )
                CoastalChip(
                    label = if (carousel.autoPlayEnabled) "Pause" else "Auto-Play",
                    selected = carousel.autoPlayEnabled,
                    tag = "g2:carousel_autoplay",
                    onClick = { onCarouselChange(carousel.toggleAutoPlay()) },
                )
                CoastalChip(
                    label = indicatorLabel,
                    selected = carousel.indicatorStyle != ParchmentIndicatorStyle.SCROLLING_DOTS,
                    tag = "g2:carousel_indicator_style",
                    onClick = { onCarouselChange(carousel.cycleIndicatorStyle()) },
                )
            }
        }
    }

    @Composable
    fun BoxScope.GridCaptionOverlay(
        photo: PhotoEntry,
        selected: Boolean,
    ) {
        val tokens = LocalCoastalTokens.current
        val typography = LocalCoastalTypography.current

        if (selected) {
            CoastalBadgePill(
                label = "SELECTED",
                background = tokens.colors.ink.accent,
                textColor = tokens.colors.ink.onAccent,
                borderColor = tokens.colors.ink.accent,
                modifier = Modifier.align(Alignment.TopStart).padding(tokens.spacing.sm),
            )
        }
        Box(
            modifier =
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(tokens.colors.semantic.scrimBrush)
                    .padding(
                        start = tokens.spacing.sm,
                        top = PHOTO_SCRIM_TOP_DP.dp,
                        end = tokens.spacing.sm,
                        bottom = tokens.spacing.sm,
                    ),
        ) {
            BasicText(
                text = photo.title,
                style = typography.caption.copy(color = Color.White),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    @Composable
    fun ViewIndicatorBox(
        holder: IndicatorViewHolder,
        state: ViewIndicatorRenderState,
    ) {
        val tokens = LocalCoastalTokens.current
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = tokens.spacing.xs)
                    .height(VIEW_INDICATOR_HEIGHT_DP.dp),
        ) {
            AndroidView(
                factory = { context ->
                    CarouselIndicatorView(context).apply {
                        activeColor = state.activeArgb
                        inactiveColor = state.inactiveArgb
                        isCircular = state.circular
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                        holder.view = this
                    }
                },
                modifier = Modifier.fillMaxSize(),
                onRelease = { holder.view = null },
                update = { view ->
                    holder.view = view
                    view.activeColor = state.activeArgb
                    view.inactiveColor = state.inactiveArgb
                    view.style = state.viewStyle
                    view.isCircular = state.circular
                    view.setPageState(state.pageCount, state.activePage, state.offsetFraction)
                    view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    if (!state.autoPlayEnabled) view.segmentProgress = 0f
                },
            )
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .semantics {
                            testTag = "g2:carousel_indicator"
                            if (state.description.isNotEmpty()) contentDescription = state.description
                        },
            )
        }
    }

    @Composable
    fun BoxScope.CarouselCaptionOverlay(
        photo: PhotoEntry,
        selected: Boolean,
    ) {
        val tokens = LocalCoastalTokens.current
        val typography = LocalCoastalTypography.current
        if (selected) {
            CoastalBadgePill(
                label = "SELECTED",
                background = tokens.colors.ink.accent,
                textColor = tokens.colors.ink.onAccent,
                borderColor = tokens.colors.ink.accent,
                modifier = Modifier.align(Alignment.TopStart).maskClipFade().padding(tokens.spacing.md),
            )
        }
        Column(
            modifier =
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .maskClipFade()
                    .background(tokens.colors.semantic.scrimBrush)
                    .padding(
                        start = tokens.spacing.md,
                        top = PHOTO_CAROUSEL_SCRIM_TOP_DP.dp,
                        end = tokens.spacing.md,
                        bottom = tokens.spacing.md,
                    ),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
        ) {
            if (selected) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(PHOTO_ACCENT_BAR_HEIGHT_DP.dp)
                            .clip(RoundedCornerShape(PHOTO_ACCENT_BAR_HEIGHT_DP.dp))
                            .background(tokens.colors.ink.accent),
                )
            }
            BasicText(
                text = photo.title,
                style = typography.cardTitle.copy(color = Color.White),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (photo.note.isNotEmpty()) {
                BasicText(
                    text = photo.note,
                    style = typography.caption.copy(color = tokens.colors.ink.muted),
                    maxLines = PHOTO_MAX_CAPTION_LINES,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }

    @Composable
    fun DetailAtlasSheet(
        photo: PhotoEntry,
        showStatus: Boolean,
        statusProvider: () -> String,
        onBackCancel: () -> Unit,
        onBackCommit: () -> Unit,
        modifier: Modifier = Modifier,
    ) {
        val tokens = LocalCoastalTokens.current
        val typography = LocalCoastalTypography.current
        val isTv = LocalShowcaseTvConfig.current.isTv
        val observation = photo.note.ifEmpty { "Coastal study plate captured along the headland." }
        val returnHint =
            if (isTv) {
                "Press Back to return to gallery."
            } else {
                "Swipe back edge to scrub predictive return transition."
            }

        Column(
            modifier =
                modifier
                    .background(tokens.colors.atlas.paper)
                    .border(SHOWCASE_BORDER_DP.dp, tokens.colors.atlas.red, LocalCoastalShapes.current.sheetTop)
                    .verticalScroll(rememberScrollState())
                    .padding(tokens.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
        ) {
            BasicText(
                text = "COASTAL PLATE  /  #${photo.id}",
                style = typography.atlasStation,
            )
            BasicText(
                text = photo.title,
                style = typography.atlasPlace,
            )
            BasicText(
                text = observation,
                style = typography.atlasObservation,
            )
            BasicText(
                text = returnHint,
                style = typography.caption.copy(color = tokens.colors.atlas.legend),
            )
            if (showStatus) {
                CoastalTelemetryStatusLeaf(statusTag = "g2:status", statusProvider = statusProvider)
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
            ) {
                CoastalChip("Back Cancel", tag = "g2:back_cancel", onClick = onBackCancel)
                CoastalChip("Back Commit", selected = true, tag = "g2:back_commit", onClick = onBackCommit)
            }
        }
    }

    fun resolveViewCarouselPageState(
        controller: ParchmentCarouselController,
        pageCount: Int,
        preset: PhotoCarouselPreset,
        circular: Boolean,
        preferredCardWidthPx: Int,
    ): ViewCarouselPageState {
        val activePage = resolveViewCarouselPage(controller, pageCount, preset)
        val hasPages = pageCount > 1 && controller.firstVisiblePosition >= 0
        val atFiniteEnd = !circular && activePage >= pageCount - 1
        if (!hasPages || atFiniteEnd) {
            return ViewCarouselPageState(activePage, 0f)
        }
        val viewport = controller.viewport
        val mainExtent = (if (viewport.isVertical) viewport.heightPixels else viewport.widthPixels).coerceAtLeast(1)
        val stepPx =
            if (preset == PhotoCarouselPreset.FULL_SCREEN) {
                mainExtent.toFloat()
            } else {
                preferredCardWidthPx.toFloat().coerceIn(1f, mainExtent.toFloat())
            }
        val edgeScrolledPx = (-viewport.firstVisibleEdgePixels).coerceAtLeast(0)
        val fraction =
            when {
                edgeScrolledPx > 0 -> (edgeScrolledPx.toFloat() / stepPx).coerceIn(0f, MAX_PAGE_OFFSET_FRACTION)
                controller.scrollState != ScrollState.idle &&
                    viewport.scrollOffsetPixels != AbstractAdapterView.UNKNOWN_SCROLL_OFFSET -> {
                    val remainder = (viewport.scrollOffsetPixels.toDouble() % stepPx.toDouble()).toFloat()
                    val positive = if (remainder < 0f) remainder + stepPx else remainder
                    (positive / stepPx).coerceIn(0f, MAX_PAGE_OFFSET_FRACTION)
                }
                else -> 0f
            }
        return ViewCarouselPageState(activePage, fraction)
    }

    fun resolveViewCarouselPage(
        controller: ParchmentCarouselController,
        pageCount: Int,
        preset: PhotoCarouselPreset,
    ): Int =
        if (pageCount <= 1 || controller.firstVisiblePosition < 0) {
            0
        } else {
            val first = controller.firstVisiblePosition.coerceIn(0, pageCount - 1)
            val last = controller.lastVisiblePosition.coerceIn(first, pageCount - 1)
            when {
                preset != PhotoCarouselPreset.CENTERED_HERO -> first
                first == 0 && controller.scrollOffsetPx <= 0L -> 0
                last - first >= CENTERED_VISIBLE_SPAN -> (first + last) / HALF_DIVISOR
                last == pageCount - 1 && first > 0 -> last
                else -> first
            }
        }

    suspend fun runViewCarouselAutoPlay(
        controller: ParchmentCarouselController,
        pageCount: Int,
        preset: PhotoCarouselPreset,
        onProgress: (Float) -> Unit,
    ) {
        val intervalNanos = VIEW_AUTOPLAY_INTERVAL_MS * NANOS_PER_MILLI
        while (true) {
            if (controller.scrollState != ScrollState.idle) {
                onProgress(0f)
                delay(VIEW_AUTOPLAY_POLL_MS)
            } else {
                val completed =
                    tickViewAutoPlayInterval(intervalNanos, { controller.scrollState != ScrollState.idle }, onProgress)
                onProgress(0f)
                val next = (resolveViewCarouselPage(controller, pageCount, preset) + 1) % pageCount
                val interrupted =
                    completed && controller.smoothScrollToPosition(next) == ScrollCompletion.Outcome.INTERRUPTED
                if (!completed || interrupted) {
                    delay(VIEW_AUTOPLAY_RESUME_DELAY_MS)
                }
            }
        }
    }

    private suspend fun tickViewAutoPlayInterval(
        intervalNanos: Long,
        isPaused: () -> Boolean,
        onProgress: (Float) -> Unit,
    ): Boolean {
        onProgress(0f)
        var lastFrameNanos = withFrameNanos { it }
        var elapsedNanos = 0L
        while (!isPaused() && elapsedNanos < intervalNanos) {
            val frameNanos = withFrameNanos { it }
            val delta = (frameNanos - lastFrameNanos).coerceAtLeast(0L)
            lastFrameNanos = frameNanos
            elapsedNanos += delta
            onProgress((elapsedNanos.toDouble() / intervalNanos.toDouble()).toFloat().coerceIn(0f, 1f))
        }
        return !isPaused() && elapsedNanos >= intervalNanos
    }
}
