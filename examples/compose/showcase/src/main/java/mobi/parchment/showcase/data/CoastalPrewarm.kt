// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.data

import mobi.parchment.showcase.R
import mobi.parchment.showcase.domain.CoastFraming

private const val ULTRA_HD_DENSITY_THRESHOLD: Float = 3f
private const val ULTRA_HD_PREWARM_MAX_DENSITY: Float = 2.5f

private const val HOME_HERO_WIDTH_DP: Int = 360
private const val HOME_HERO_HEIGHT_DP: Int = 184
private const val HOME_SPOTLIGHT_WIDTH_DP: Int = 180
private const val HOME_SPOTLIGHT_HEIGHT_DP: Int = 116
private const val HOME_THUMB_DP: Int = 56

internal fun CoastalArtworkCache.prewarmHomePlates(density: Float) {
    val safeDensity =
        if (density >= ULTRA_HD_DENSITY_THRESHOLD) {
            ULTRA_HD_PREWARM_MAX_DENSITY
        } else {
            density.coerceAtLeast(1f)
        }
    val heroW = (HOME_HERO_WIDTH_DP * safeDensity).toInt()
    val heroH = (HOME_HERO_HEIGHT_DP * safeDensity).toInt()
    val spotW = (HOME_SPOTLIGHT_WIDTH_DP * safeDensity).toInt()
    val spotH = (HOME_SPOTLIGHT_HEIGHT_DP * safeDensity).toInt()
    val thumbPx = (HOME_THUMB_DP * safeDensity).toInt()
    prewarm(R.drawable.atlas_light, CoastFraming.Top, heroW, heroH)
    prewarm(R.drawable.atlas_arch, CoastFraming.Center, spotW, spotH)
    prewarm(R.drawable.atlas_wharf, CoastFraming.Center, spotW, spotH)
    for (meta in CoastalPlates.AllMeta) {
        prewarm(meta.resId, CoastFraming.Center, thumbPx, thumbPx)
    }
}
