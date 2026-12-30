// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.travel

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.ParchmentParallaxLayer
import mobi.parchment.compose.lazy.ParchmentParallaxLayerList
import mobi.parchment.compose.lazy.ParchmentSceneList
import mobi.parchment.compose.lazy.ParchmentSceneSpec
import mobi.parchment.showcase.data.CoastalDatasetStyle
import mobi.parchment.showcase.data.CoastalPlates
import mobi.parchment.showcase.data.TravelNoteList
import mobi.parchment.showcase.data.travelFarFramingFor
import mobi.parchment.showcase.domain.CoastFraming
import mobi.parchment.showcase.ui.kit.CoastalArtworkCanvas
import mobi.parchment.showcase.ui.kit.SHOWCASE_BORDER_DP
import mobi.parchment.showcase.ui.theme.LEGEND_PAD_H_DP
import mobi.parchment.showcase.ui.theme.LEGEND_PAD_V_DP
import mobi.parchment.showcase.ui.theme.LocalCoastalShapes
import mobi.parchment.showcase.ui.theme.LocalCoastalTokens
import mobi.parchment.showcase.ui.theme.LocalCoastalTypography
import mobi.parchment.widget.adapterview.ParallaxOptions
import mobi.parchment.widget.adapterview.ParallaxSceneMap

private const val MID_CARD_WIDTH_FRACTION: Float = 0.56f
private const val MID_CARD_HEIGHT_FRACTION: Float = 0.42f
private const val MID_CARD_ALPHA: Float = 0.86f
private const val MID_CARD_TOP_EVEN_DP: Int = 52
private const val MID_CARD_TOP_ODD_DP: Int = 76
private const val MID_CARD_END_EVEN_DP: Int = 16
private const val MID_CARD_END_ODD_DP: Int = 28

@Immutable
internal object TravelBackdropChrome {
    fun buildForegroundScenes(
        notes: TravelNoteList,
        height: Dp,
    ): ParchmentSceneList = ParchmentSceneList(notes.items.map { ParchmentSceneSpec(it.id, height) })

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
                framing = travelFarFramingFor(idx),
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
