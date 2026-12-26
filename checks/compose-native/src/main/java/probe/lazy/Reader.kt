// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package probe.lazy

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.LazyHorizontalParchmentPattern
import mobi.parchment.compose.lazy.LazyParchmentCarousel
import mobi.parchment.compose.lazy.LazyParchmentGrid
import mobi.parchment.compose.lazy.LazyParchmentJustifiedGrid
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.LazyParchmentMasonryGrid
import mobi.parchment.compose.lazy.LazyParchmentPager
import mobi.parchment.compose.lazy.LazyParchmentPattern
import mobi.parchment.compose.lazy.LazyParchmentShelf
import mobi.parchment.compose.lazy.ParchmentCardTransformPolicy
import mobi.parchment.compose.lazy.ParchmentDepthBackdrop
import mobi.parchment.compose.lazy.ParchmentDepthLayerList
import mobi.parchment.compose.lazy.ParchmentGridCells
import mobi.parchment.compose.lazy.ParchmentMorphContainer
import mobi.parchment.compose.lazy.ParchmentMorphMode
import mobi.parchment.compose.lazy.ParchmentParallaxLayerList
import mobi.parchment.compose.lazy.ParchmentParallaxStage
import mobi.parchment.compose.lazy.ParchmentPattern
import mobi.parchment.compose.lazy.ParchmentProjectedBounds
import mobi.parchment.compose.lazy.ParchmentSceneList
import mobi.parchment.compose.lazy.ParchmentSectionList
import mobi.parchment.compose.lazy.ParchmentSectionScrubber
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentTransformResult
import mobi.parchment.compose.lazy.parchmentCardTransform
import mobi.parchment.compose.lazy.rememberParchmentState
import mobi.parchment.widget.adapterview.ItemAspectRatios
import mobi.parchment.widget.adapterview.MaskedCarouselView.Preset

private const val PROBE_OVERSCAN_PX = 120
private const val PROBE_ITEM_EXTENT_PX = 100f
private const val PROBE_VIEWPORT_EXTENT_PX = 200f

@Composable
fun PatternReader(
    pattern: ParchmentPattern,
    count: Int,
    modifier: Modifier = Modifier,
) {
    val state: ParchmentState = rememberParchmentState()
    LazyParchmentPattern(pattern = pattern, modifier = modifier, state = state) {
        items(count = count, key = { index -> index.toLong() }) {
            Box(modifier = Modifier)
        }
    }
    LazyHorizontalParchmentPattern(pattern = pattern, modifier = modifier, state = rememberParchmentState()) {
        items(count = count, key = { index -> index.toLong() }) {
            Box(modifier = Modifier)
        }
    }
}

@Composable
fun ListReader(
    count: Int,
    modifier: Modifier = Modifier,
) {
    val state = rememberParchmentState()
    LazyParchmentList(modifier = modifier, state = state) {
        items(count = count, key = { index -> index.toLong() }) {
            Box(modifier = Modifier)
        }
    }
    LazyParchmentShelf(modifier = modifier, state = rememberParchmentState()) {
        items(count = count, key = { index -> index.toLong() }) {
            Box(modifier = Modifier)
        }
    }
}

@Composable
fun GridReader(
    columns: ParchmentGridCells,
    count: Int,
    modifier: Modifier = Modifier,
) {
    LazyParchmentGrid(columns = columns, modifier = modifier, state = rememberParchmentState()) {
        items(count = count, key = { index -> index.toLong() }) {
            Box(modifier = Modifier)
        }
    }
}

@Composable
fun SpatialGridReader(
    columns: ParchmentGridCells,
    targetRowHeight: Dp,
    aspectRatios: ItemAspectRatios,
    count: Int,
    modifier: Modifier = Modifier,
) {
    LazyParchmentMasonryGrid(
        columns = columns,
        aspectRatios = aspectRatios,
        modifier = modifier,
        state = rememberParchmentState(),
    ) {
        items(count = count, key = { index -> index.toLong() }) {
            Box(modifier = Modifier)
        }
    }
    LazyParchmentJustifiedGrid(
        targetRowHeight = targetRowHeight,
        aspectRatios = aspectRatios,
        modifier = modifier,
        state = rememberParchmentState(),
    ) {
        items(count = count, key = { index -> index.toLong() }) {
            Box(modifier = Modifier)
        }
    }
}

@Composable
fun CarouselAndPagerReader(
    count: Int,
    modifier: Modifier = Modifier,
) {
    LazyParchmentCarousel(
        modifier = modifier,
        preset = Preset.MULTI_BROWSE,
        preferredCardWidth = 180.dp,
        state = rememberParchmentState(),
    ) {
        items(count = count, key = { index -> index.toLong() }) {
            Box(modifier = Modifier)
        }
    }
    LazyParchmentPager(modifier = modifier, state = rememberParchmentState()) {
        items(count = count, key = { index -> index.toLong() }) {
            Box(modifier = Modifier)
        }
    }
}

@Composable
fun ParallaxAndDepthReader(
    foreground: ParchmentSceneList,
    background: ParchmentSceneList,
    backgroundLayers: ParchmentParallaxLayerList,
    layers: ParchmentDepthLayerList,
    policy: ParchmentCardTransformPolicy,
    modifier: Modifier = Modifier,
) {
    val state = rememberParchmentState()
    ParchmentParallaxStage(
        foregroundScenes = foreground,
        backgroundScenes = background,
        modifier = modifier,
        state = state,
        backgroundContent = { _ -> Box(modifier = Modifier) },
        foregroundContent = { _ -> Box(modifier = Modifier) },
    )
    ParchmentParallaxStage(
        foregroundScenes = foreground,
        backgroundLayers = backgroundLayers,
        modifier = modifier,
        state = state,
        foregroundContent = { _ ->
            Box(
                modifier =
                    Modifier.parchmentCardTransform(
                        state = state,
                        itemIndex = 0,
                        policy = policy,
                        candidateOverscanPx = PROBE_OVERSCAN_PX,
                        cullOffscreen = true,
                    ),
            )
        },
    )
    val projected =
        ParchmentProjectedBounds.project(
            0f,
            0f,
            PROBE_ITEM_EXTENT_PX,
            PROBE_ITEM_EXTENT_PX,
            ParchmentTransformResult.Identity,
        )
    if (projected.intersectsViewport(PROBE_VIEWPORT_EXTENT_PX, PROBE_VIEWPORT_EXTENT_PX)) {
        ParchmentDepthBackdrop(state = state, layers = layers, modifier = modifier) { _ ->
            Box(modifier = Modifier)
        }
    }
}

@Composable
fun MorphAndScrubberReader(
    sections: ParchmentSectionList,
    mode: ParchmentMorphMode,
    modifier: Modifier = Modifier,
) {
    val state = rememberParchmentState()
    ParchmentMorphContainer(mode = mode, state = state, modifier = modifier) { _ ->
        Box(modifier = Modifier.animateMorphBounds())
    }
    ParchmentSectionScrubber(sections = sections, state = state, modifier = modifier)
}
