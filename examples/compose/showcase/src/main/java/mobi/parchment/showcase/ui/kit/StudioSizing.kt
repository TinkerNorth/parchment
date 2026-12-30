// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.kit

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal const val STUDIO_LIST_CARD_HEIGHT_DP: Int = 164
internal const val STUDIO_SHELF_CARD_WIDTH_DP: Int = 220
internal const val STUDIO_SHELF_CARD_HEIGHT_DP: Int = 240
internal const val STUDIO_GRID_CARD_HEIGHT_DP: Int = 148
internal const val STUDIO_JUSTIFIED_ROW_DP: Int = 132
internal const val STUDIO_CAROUSEL_CARD_DP: Int = 228
internal const val STUDIO_CAROUSEL_HEIGHT_DP: Int = 256
internal const val STUDIO_CAROUSEL_PARALLAX: Float = 0.5f

@Composable
internal fun studioCardHeight(baseDp: Int): Dp {
    val density = LocalDensity.current
    return with(density) { baseDp.dp + (STUDIO_CAPTION_DP.dp * (fontScale - 1f)).coerceAtLeast(0.dp) }
}

private const val STUDIO_CAPTION_DP = 64
