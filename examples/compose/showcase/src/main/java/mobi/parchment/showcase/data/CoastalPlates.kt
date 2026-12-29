// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.data

import mobi.parchment.showcase.R
import mobi.parchment.showcase.domain.CoastFraming
import mobi.parchment.showcase.domain.CoastalPlateMeta

private const val ATLAS_LIGHT_WIDTH: Int = 480
private const val ATLAS_ARCH_WIDTH: Int = 510
private const val ATLAS_SPRUCE_WIDTH: Int = 470
private const val ATLAS_WHARF_WIDTH: Int = 570
private const val ATLAS_STACKS_WIDTH: Int = 482
private const val ATLAS_STANDARD_HEIGHT: Int = 724
private const val ATLAS_POOL_WIDTH: Int = 724
private const val ATLAS_POOL_HEIGHT: Int = 2172

private const val ATLAS_PRINT_ID_BASE: Long = 4800L
private const val DOUBLE_DIGIT_THRESHOLD: Int = 10

private val signalPointMeta: CoastalPlateMeta =
    CoastalPlateMeta(
        resId = R.drawable.atlas_light,
        widthPx = ATLAS_LIGHT_WIDTH,
        heightPx = ATLAS_STANDARD_HEIGHT,
        title = "Signal Point",
        caption = "A light above the breakers.",
    )

private val fogArchMeta: CoastalPlateMeta =
    CoastalPlateMeta(
        resId = R.drawable.atlas_arch,
        widthPx = ATLAS_ARCH_WIDTH,
        heightPx = ATLAS_STANDARD_HEIGHT,
        title = "Fog Arch",
        caption = "Mist slips beneath a bridge of stone.",
    )

private val spruceReachMeta: CoastalPlateMeta =
    CoastalPlateMeta(
        resId = R.drawable.atlas_spruce,
        widthPx = ATLAS_SPRUCE_WIDTH,
        heightPx = ATLAS_STANDARD_HEIGHT,
        title = "Spruce Reach",
        caption = "Spruce roots hold the headland.",
    )

private val redWharfMeta: CoastalPlateMeta =
    CoastalPlateMeta(
        resId = R.drawable.atlas_wharf,
        widthPx = ATLAS_WHARF_WIDTH,
        heightPx = ATLAS_STANDARD_HEIGHT,
        title = "Red Wharf",
        caption = "A skiff waits for the turn of the tide.",
    )

private val needleSoundMeta: CoastalPlateMeta =
    CoastalPlateMeta(
        resId = R.drawable.atlas_stacks,
        widthPx = ATLAS_STACKS_WIDTH,
        heightPx = ATLAS_STANDARD_HEIGHT,
        title = "Needle Sound",
        caption = "Gulls wheel above a row of sea stacks.",
    )

private val tidePoolMeta: CoastalPlateMeta =
    CoastalPlateMeta(
        resId = R.drawable.atlas_pool,
        widthPx = ATLAS_POOL_WIDTH,
        heightPx = ATLAS_POOL_HEIGHT,
        title = "The tide pool",
        caption = "Sea stars shelter beneath the kelp.",
    )

private val allCoastalPlateMetas: List<CoastalPlateMeta> =
    listOf(
        signalPointMeta,
        fogArchMeta,
        spruceReachMeta,
        redWharfMeta,
        needleSoundMeta,
        tidePoolMeta,
    )

internal object CoastalPlates {
    val SignalPoint: CoastalPlateMeta
        get() = signalPointMeta

    val FogArch: CoastalPlateMeta
        get() = fogArchMeta

    val SpruceReach: CoastalPlateMeta
        get() = spruceReachMeta

    val RedWharf: CoastalPlateMeta
        get() = redWharfMeta

    val NeedleSound: CoastalPlateMeta
        get() = needleSoundMeta

    val TidePool: CoastalPlateMeta
        get() = tidePoolMeta

    val AllMeta: List<CoastalPlateMeta>
        get() = allCoastalPlateMetas

    fun metaFor(resId: Int): CoastalPlateMeta =
        when (resId) {
            R.drawable.atlas_light -> signalPointMeta
            R.drawable.atlas_arch -> fogArchMeta
            R.drawable.atlas_spruce -> spruceReachMeta
            R.drawable.atlas_wharf -> redWharfMeta
            R.drawable.atlas_stacks -> needleSoundMeta
            R.drawable.atlas_pool -> tidePoolMeta
            else -> signalPointMeta
        }

    fun allAtlasPrints(): CoastalPlateList =
        CoastalPlateList(
            allCoastalPlateMetas.mapIndexed { idx, meta ->
                val ordinal = idx + 1
                val indexLabel = if (ordinal < DOUBLE_DIGIT_THRESHOLD) "0$ordinal" else "$ordinal"
                CoastalPlateSpec(
                    id = ATLAS_PRINT_ID_BASE + idx,
                    title = meta.title,
                    note = meta.caption,
                    indexLabel = indexLabel,
                    artworkRes = meta.resId,
                    framing = CoastFraming.Center,
                    aspectRatio = meta.aspectRatio,
                )
            },
        )
}
