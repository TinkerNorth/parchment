// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.viewhost

import mobi.parchment.compose.lazy.ParchmentPattern
import mobi.parchment.compose.lazy.parchmentPattern
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout

private const val PHOTO_GRID_HERO_SPAN: Int = 2
private const val PHOTO_GRID_COL_TWO: Int = 2

internal fun buildPhotoPattern(): ParchmentPattern =
    parchmentPattern {
        group(
            GridPatternItemDefinition(0, 0, PHOTO_GRID_HERO_SPAN, PHOTO_GRID_HERO_SPAN),
            GridPatternItemDefinition(0, PHOTO_GRID_COL_TWO, 1, 1),
            GridPatternItemDefinition(1, PHOTO_GRID_COL_TWO, 1, 1),
        )
    }

internal fun buildPhotoViewLayout(): SectionLayout {
    val tiles =
        listOf(
            GridPatternItemDefinition(0, 0, PHOTO_GRID_HERO_SPAN, PHOTO_GRID_HERO_SPAN),
            GridPatternItemDefinition(0, PHOTO_GRID_COL_TWO, 1, 1),
            GridPatternItemDefinition(1, PHOTO_GRID_COL_TWO, 1, 1),
        )
    return SectionLayout.mosaic(GridPatternGroupDefinition(true, tiles))
}
