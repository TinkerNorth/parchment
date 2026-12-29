// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.kit

import androidx.compose.runtime.Immutable
import mobi.parchment.compose.lazy.ParchmentMorphMode
import mobi.parchment.showcase.domain.FeedLoadState
import mobi.parchment.showcase.domain.ShowcaseEngine
import mobi.parchment.showcase.domain.ShowcaseFoldPosture
import mobi.parchment.showcase.domain.ShowcaseScreen
import mobi.parchment.showcase.domain.SpatialGalleryMode
import mobi.parchment.showcase.domain.stages.PhotoCarouselPreset

internal fun parsePhotoMorphMode(raw: String?): ParchmentMorphMode =
    when (raw?.trim()?.lowercase()) {
        "masonry" -> ParchmentMorphMode.MASONRY
        "justified" -> ParchmentMorphMode.JUSTIFIED
        "carousel" -> ParchmentMorphMode.CAROUSEL
        else -> ParchmentMorphMode.GRID
    }

@Immutable
internal data class ShowcaseLaunchConfig(
    val spatialMode: SpatialGalleryMode = SpatialGalleryMode.COVER_FLOW_3D,
    val photoMode: ParchmentMorphMode = ParchmentMorphMode.GRID,
    val carouselPreset: PhotoCarouselPreset = PhotoCarouselPreset.CENTERED_HERO,
    val carouselVertical: Boolean = false,
    val carouselCircular: Boolean = false,
    val carouselAutoPlay: Boolean = false,
    val stageOnly: Boolean = false,
)

@Immutable
internal data class ShowcaseStageChromeState(
    val screen: ShowcaseScreen,
    val engine: ShowcaseEngine,
    val loadState: FeedLoadState,
    val foldPosture: ShowcaseFoldPosture,
    val controlsOpen: Boolean,
    val stageOnly: Boolean = false,
)

@Immutable
internal data class ShowcaseStageChromeCallbacks(
    val onBackToHome: () -> Unit,
    val onSelectEngine: (ShowcaseEngine) -> Unit,
    val onCycleFold: () -> Unit,
    val onSelectLoadState: (FeedLoadState) -> Unit,
    val onToggleControls: (Boolean) -> Unit,
)
