// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.social

import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.ParchmentItemCallbacks
import mobi.parchment.compose.ParchmentShelf
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.LazyParchmentShelf
import mobi.parchment.compose.lazy.ParchmentItemExtentProvider
import mobi.parchment.compose.lazy.ParchmentItemGestureCallbacks
import mobi.parchment.compose.lazy.ParchmentItemGestureConfig
import mobi.parchment.compose.lazy.ParchmentPivotBringIntoViewSpec
import mobi.parchment.compose.lazy.ParchmentPrefetchConfig
import mobi.parchment.compose.lazy.ParchmentPrependAnchorPolicy
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentWorkingRangeObserver
import mobi.parchment.compose.lazy.parchmentFrameRate
import mobi.parchment.compose.lazy.parchmentImageParallax
import mobi.parchment.compose.lazy.parchmentItemGestures
import mobi.parchment.compose.lazy.rememberParchmentItemGestureState
import mobi.parchment.compose.rememberParchmentShelfController
import mobi.parchment.showcase.data.CoastalArtworkCache
import mobi.parchment.showcase.data.CoastalDatasetStyle
import mobi.parchment.showcase.data.DEFAULT_SOCIAL_ROW_HEIGHT_DP
import mobi.parchment.showcase.data.SocialShelfList
import mobi.parchment.showcase.data.SocialShelfSection
import mobi.parchment.showcase.data.ViewRowSpec
import mobi.parchment.showcase.data.ViewRowSpecList
import mobi.parchment.showcase.data.incrementShelfReactions
import mobi.parchment.showcase.data.reorderShelves
import mobi.parchment.showcase.ui.kit.LocalCoastalArtworkCache
import mobi.parchment.showcase.ui.kit.LocalShowcaseTvConfig
import mobi.parchment.showcase.ui.theme.LocalCoastalTokens
import mobi.parchment.showcase.ui.viewhost.ShowcaseViewAdapter
import mobi.parchment.showcase.ui.viewhost.ViewRowLayout

private const val CARD_ID_STRIDE: Long = 100L
private const val VIEW_CARD_INSET_H_DP: Int = 4
private const val SOCIAL_PREFETCH_LOOKAHEAD: Int = 3
private const val SOCIAL_PREWARM_CARDS_PER_SHELF: Int = 4
private const val SOCIAL_TV_SHELF_PIVOT_FRACTION: Float = 0.14f
private const val SOCIAL_SHELF_CONTENT_TYPE: String = "social_shelf"
private const val SOCIAL_CARD_CONTENT_TYPE: String = "social_card"

@Composable
internal fun NativeSocialFeed(
    uiState: SocialFeedUiState,
    listState: ParchmentState,
) {
    val tokens = LocalCoastalTokens.current
    val density = LocalDensity.current
    val shelves = uiState.shelves
    val gestureState = rememberParchmentItemGestureState(listState)
    val gestureConfig = remember { ParchmentItemGestureConfig(dragEnabled = true) }
    val gestureCallbacks =
        remember(uiState) {
            ParchmentItemGestureCallbacks(
                onMove = { from, to -> uiState.shelves = reorderShelves(uiState.shelves, from, to) },
            )
        }
    val cardWidthPx = with(density) { SOCIAL_CARD_WIDTH_DP.dp.roundToPx().coerceAtLeast(1) }
    val cardExtentProvider = remember(cardWidthPx) { FixedCardExtentProvider(cardWidthPx) }

    SocialFeedParts.PrefetchEffect(listState = listState, shelves = shelves)

    LazyParchmentList(
        modifier = Modifier.fillMaxSize().parchmentFrameRate(listState),
        state = listState,
        contentPadding = PaddingValues(horizontal = tokens.spacing.lg, vertical = tokens.spacing.md),
        spacing = tokens.spacing.md,
        prependAnchorPolicy = ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR,
    ) {
        items(
            count = shelves.size,
            key = { shelves[it].id },
            contentType = { SOCIAL_SHELF_CONTENT_TYPE },
        ) { index ->
            val section = shelves[index]
            val cardHeightDp = resolveSocialCardHeightDp(section, density.fontScale)
            val shelfState =
                remember(section.id, uiState.resetEpoch) {
                    uiState.shelfStates.nativeRow(section.id)
                }
            SocialSection(
                uiState,
                index,
                section,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .animateItem()
                        .parchmentItemGestures(section.id, index, gestureState, gestureConfig, gestureCallbacks),
            ) { onReact ->
                SocialFeedParts.NativeShelfRail(
                    section = section,
                    shelfState = shelfState,
                    cardHeightDp = cardHeightDp,
                    extentProvider = cardExtentProvider,
                    onReactCard = onReact,
                )
            }
        }
    }
}

@Composable
private fun SocialSection(
    uiState: SocialFeedUiState,
    index: Int,
    section: SocialShelfSection,
    modifier: Modifier = Modifier,
    content: @Composable (() -> Unit) -> Unit,
) {
    val react = { uiState.shelves = incrementShelfReactions(uiState.shelves, section.id) }
    SocialSectionShell(
        section = section,
        editedDraft = uiState.editedDraft && index == 0,
        canMoveUp = index > 0,
        canMoveDown = index < uiState.shelves.size - 1,
        onMoveUp = { uiState.shelves = reorderShelves(uiState.shelves, index, index - 1) },
        onMoveDown = { uiState.shelves = reorderShelves(uiState.shelves, index, index + 1) },
        onReact = react,
        modifier = modifier.fillMaxWidth(),
    ) {
        content(react)
    }
}

@Composable
internal fun SocialColumn(
    uiState: SocialFeedUiState,
    hosts: SocialFeedHostStates,
    useView: Boolean,
) {
    val tokens = LocalCoastalTokens.current
    val density = LocalDensity.current
    LazyColumn(
        state = if (useView) hosts.viewListState else hosts.foundationListState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = tokens.spacing.lg, vertical = tokens.spacing.md),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.md),
    ) {
        itemsIndexed(
            items = uiState.shelves.items,
            key = { _, section -> section.id },
            contentType = { _, _ -> SOCIAL_SHELF_CONTENT_TYPE },
        ) { index, section ->
            val height = resolveSocialCardHeightDp(section, density.fontScale)
            SocialSection(uiState, index, section) { onReact ->
                if (!useView) {
                    val rowState =
                        remember(section.id, uiState.resetEpoch) {
                            uiState.shelfStates.foundationRow(section.id)
                        }
                    SocialFeedParts.FoundationShelfRail(section, rowState, height, onReact)
                } else {
                    ViewShelfRail(section, hosts, uiState.resetEpoch, height, onReact)
                }
            }
        }
    }
}

@Composable
private fun ViewShelfRail(
    section: SocialShelfSection,
    hosts: SocialFeedHostStates,
    resetEpoch: Int,
    height: Dp,
    onReact: () -> Unit,
) {
    val density = LocalDensity.current
    val cache = LocalCoastalArtworkCache.current
    val widthPx = with(density) { SOCIAL_CARD_WIDTH_DP.dp.roundToPx() }
    val heightPx = with(density) { height.roundToPx().coerceAtLeast(1) }
    val adapter =
        remember(section.id, section.cards, resetEpoch, widthPx, heightPx, cache) {
            SocialFeedParts.buildShelfAdapter(section, cache, widthPx, heightPx)
        }
    val callbacks = remember(onReact) { ParchmentItemCallbacks(onItemClick = { _, _ -> onReact() }) }
    ParchmentShelf(
        shelfId = section.id,
        adapter = adapter,
        controller = rememberParchmentShelfController(hosts.shelfStore),
        callbacks = callbacks,
        modifier = Modifier.fillMaxWidth().height(height),
    )
}

@Immutable
private object SocialFeedParts {
    @Composable
    fun PrefetchEffect(
        listState: ParchmentState,
        shelves: SocialShelfList,
    ) {
        val artworkCache = LocalCoastalArtworkCache.current
        val density = LocalDensity.current

        LaunchedEffect(listState, shelves, artworkCache, density) {
            val cardWidthPx = with(density) { SOCIAL_CARD_WIDTH_DP.dp.roundToPx() }
            val cardHeightPx =
                with(density) { (DEFAULT_SOCIAL_ROW_HEIGHT_DP + SOCIAL_CARD_PHOTO_EXTRA_DP).dp.roundToPx() }
            val observer =
                ParchmentWorkingRangeObserver { entered, _, _ ->
                    if (artworkCache != null) {
                        prewarmEnteredShelves(artworkCache, shelves, entered, cardWidthPx, cardHeightPx)
                    }
                }
            listState.prefetchConfig = ParchmentPrefetchConfig(SOCIAL_PREFETCH_LOOKAHEAD, observer)
        }
    }

    @Composable
    fun NativeShelfRail(
        section: SocialShelfSection,
        shelfState: ParchmentState,
        cardHeightDp: Dp,
        extentProvider: ParchmentItemExtentProvider,
        onReactCard: () -> Unit,
    ) {
        val tokens = LocalCoastalTokens.current
        val tvConfig = LocalShowcaseTvConfig.current
        val density = LocalDensity.current
        val startPadDp = if (tvConfig.isTv) tokens.spacing.sm else 0.dp
        val startPadPx = with(density) { startPadDp.roundToPx() }
        val shelfBringIntoView =
            remember(startPadPx) {
                ParchmentPivotBringIntoViewSpec(
                    pivotFraction = SOCIAL_TV_SHELF_PIVOT_FRACTION,
                    leadingInsetPx = { startPadPx.toFloat() },
                )
            }
        var focusedCardIndex by remember { mutableIntStateOf(-1) }
        var focusRevealGeneration by remember { mutableIntStateOf(0) }

        LaunchedEffect(tvConfig.isTv, focusedCardIndex, focusRevealGeneration) {
            if (!tvConfig.isTv || focusedCardIndex < 0) return@LaunchedEffect
            val info = shelfState.layoutInfo
            val focusedItem = info.visibleItemsInfo.firstOrNull { it.index == focusedCardIndex }
            if (focusedItem != null && focusedItem.offset.x < startPadPx) {
                shelfState.animateScrollToItem(focusedCardIndex)
            }
        }

        val activeBringIntoView = if (tvConfig.isTv) shelfBringIntoView else LocalBringIntoViewSpec.current
        CompositionLocalProvider(LocalBringIntoViewSpec provides activeBringIntoView) {
            LazyParchmentShelf(
                modifier = Modifier.fillMaxWidth().height(cardHeightDp).parchmentFrameRate(shelfState),
                state = shelfState,
                contentPadding = PaddingValues(horizontal = startPadDp),
                spacing = tokens.spacing.sm,
                extentProvider = extentProvider,
            ) {
                items(
                    count = section.cards.size,
                    key = { section.id * CARD_ID_STRIDE + it },
                    contentType = { SOCIAL_CARD_CONTENT_TYPE },
                ) { cardIndex ->
                    SocialPhotoCard(
                        title = section.cards[cardIndex],
                        indexLabel = CoastalDatasetStyle.twoDigit(cardIndex + 1),
                        plate = resolveSocialCardPlate(section, cardIndex),
                        heightDp = cardHeightDp,
                        artworkModifier = Modifier.parchmentImageParallax(shelfState, cardIndex),
                        tag = "g1:card_${section.id}_$cardIndex",
                        onFocused = {
                            focusedCardIndex = cardIndex
                            focusRevealGeneration++
                        },
                        onClick = onReactCard,
                    )
                }
            }
        }
    }

    @Composable
    fun FoundationShelfRail(
        section: SocialShelfSection,
        rowState: LazyListState,
        cardHeightDp: Dp,
        onReactCard: () -> Unit,
    ) {
        val tokens = LocalCoastalTokens.current
        LazyRow(
            state = rowState,
            modifier = Modifier.fillMaxWidth().height(cardHeightDp),
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
        ) {
            items(
                count = section.cards.size,
                key = { section.id * CARD_ID_STRIDE + it },
                contentType = { SOCIAL_CARD_CONTENT_TYPE },
            ) { cardIndex ->
                SocialPhotoCard(
                    title = section.cards[cardIndex],
                    indexLabel = CoastalDatasetStyle.twoDigit(cardIndex + 1),
                    plate = resolveSocialCardPlate(section, cardIndex),
                    heightDp = cardHeightDp,
                    tag = "g1:card_${section.id}_$cardIndex",
                    onClick = onReactCard,
                )
            }
        }
    }

    fun buildShelfAdapter(
        section: SocialShelfSection,
        artworkCache: CoastalArtworkCache?,
        cardWidthPx: Int,
        cardHeightPx: Int,
    ): ShowcaseViewAdapter {
        val specs =
            ViewRowSpecList(
                section.cards.items.mapIndexed { idx, label ->
                    val plate = resolveSocialCardPlate(section, idx)
                    ViewRowSpec(
                        id = section.id * CARD_ID_STRIDE + idx,
                        label = label,
                        aspectRatio = plate.aspectRatio,
                        tint = CoastalDatasetStyle.tintForIndex(idx),
                        subtitle = plate.note,
                        artworkRes = plate.artworkRes,
                        framing = plate.framing,
                        fullBleedArtwork = true,
                    )
                },
            )
        return ShowcaseViewAdapter(
            rows = specs,
            artworkCache = artworkCache,
            layout =
                ViewRowLayout(
                    fixedWidthPx = cardWidthPx,
                    fixedHeightPx = cardHeightPx,
                    horizontalInsetDp = VIEW_CARD_INSET_H_DP,
                    verticalInsetDp = 0,
                ),
        )
    }

    private fun prewarmEnteredShelves(
        cache: CoastalArtworkCache,
        shelves: SocialShelfList,
        entered: IntArray,
        cardWidthPx: Int,
        cardHeightPx: Int,
    ) {
        for (index in entered) {
            if (index !in shelves.items.indices) continue
            val section = shelves[index]
            val warmCount = minOf(section.cards.size, SOCIAL_PREWARM_CARDS_PER_SHELF)
            for (cardIdx in 0 until warmCount) {
                val plate = resolveSocialCardPlate(section, cardIdx)
                cache.prewarm(plate.artworkRes, plate.framing, cardWidthPx, cardHeightPx)
            }
        }
    }
}
