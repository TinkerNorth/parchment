// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.LazyParchmentShelf
import mobi.parchment.compose.lazy.parchmentFrameRate
import mobi.parchment.compose.lazy.rememberParchmentState
import mobi.parchment.showcase.data.HomeTopicList
import mobi.parchment.showcase.domain.ShowcaseEngine
import mobi.parchment.showcase.domain.ShowcaseScreen
import mobi.parchment.showcase.ui.theme.LocalCoastalTokens
import mobi.parchment.showcase.ui.theme.LocalCoastalTypography

private const val HOME_TV_HERO_WEIGHT: Float = 1.35f
private const val HOME_TV_TOPIC_SHELF_HEIGHT_DP: Int = 112
private const val HOME_TV_TOPIC_CARD_WIDTH_DP: Int = 232

@Composable
internal fun CoastalTvWidescreenHome(
    engine: ShowcaseEngine,
    topics: HomeTopicList,
    heroFocusRequester: FocusRequester,
    onHeroAttachChanged: (Boolean) -> Unit,
    onOpenScreen: (ShowcaseScreen) -> Unit,
    onCycleEngine: () -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current
    val shelfState = rememberParchmentState()

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.md),
    ) {
        CoastalHomeHeader(engine, onCycleEngine)
        Row(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.md),
        ) {
            HomeHeroSlot(
                requester = heroFocusRequester,
                onAttachChanged = onHeroAttachChanged,
                modifier = Modifier.weight(HOME_TV_HERO_WEIGHT).fillMaxHeight(),
                onClick = { onOpenScreen(ShowcaseScreen.G4_TRAVEL) },
            )
            TvSpotlightColumn(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                onOpenGallery = { onOpenScreen(ShowcaseScreen.G2_PHOTOS) },
                onOpenSpatial = { onOpenScreen(ShowcaseScreen.SPATIAL_GALLERY) },
            )
        }
        BasicText(
            text = "EXPLORE BY FEATURE",
            style = typography.eyebrow,
            modifier = Modifier.fillMaxWidth().semantics { heading() },
        )
        LazyParchmentShelf(
            modifier = Modifier.fillMaxWidth().height(HOME_TV_TOPIC_SHELF_HEIGHT_DP.dp).parchmentFrameRate(shelfState),
            state = shelfState,
            spacing = tokens.spacing.md,
        ) {
            items(count = topics.size, key = { HOME_KEY_TOPIC_BASE + topics[it].screen.ordinal }) { index ->
                val topic = topics[index]
                HomeTopicCard(
                    topic = topic,
                    modifier = Modifier.width(HOME_TV_TOPIC_CARD_WIDTH_DP.dp).fillMaxHeight(),
                    onClick = { onOpenScreen(topic.screen) },
                )
            }
        }
    }
}

@Composable
private fun TvSpotlightColumn(
    modifier: Modifier,
    onOpenGallery: () -> Unit,
    onOpenSpatial: () -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(tokens.spacing.md)) {
        HomeSpotlightCard(
            title = "Coastal Gallery",
            artworkRes = tokens.atlasPrints.arch,
            tag = "home:spotlight_gallery",
            modifier = Modifier.weight(1f).fillMaxWidth(),
            onClick = onOpenGallery,
        )
        HomeSpotlightCard(
            title = "Spatial 3D Folio",
            artworkRes = tokens.atlasPrints.wharf,
            tag = "home:spotlight_spatial",
            modifier = Modifier.weight(1f).fillMaxWidth(),
            onClick = onOpenSpatial,
        )
    }
}
