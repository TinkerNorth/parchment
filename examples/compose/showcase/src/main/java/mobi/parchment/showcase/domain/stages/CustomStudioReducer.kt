// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.domain.stages

import mobi.parchment.showcase.domain.CustomStudioConfig
import mobi.parchment.showcase.domain.CustomStudioLayout
import mobi.parchment.showcase.domain.CustomStudioOrientation
import mobi.parchment.showcase.domain.CustomStudioSnap

private const val STUDIO_SPACING_SM_DP = 8
private const val STUDIO_SPACING_LG_DP = 16
private const val STUDIO_MAX_COLUMNS = 4

internal fun initialStudioConfig(): CustomStudioConfig =
    CustomStudioConfig(
        snap = CustomStudioSnap.NONE,
        spacingDp = STUDIO_SPACING_SM_DP,
    )

internal fun CustomStudioConfig.adjacentLayout(forward: Boolean): CustomStudioConfig {
    val layouts = CustomStudioLayout.entries
    val delta = if (forward) 1 else -1
    return copy(layout = layouts[(layout.ordinal + delta).mod(layouts.size)])
}

internal fun CustomStudioConfig.toggleOrientation(): CustomStudioConfig =
    copy(
        orientation =
            if (orientation == CustomStudioOrientation.VERTICAL) {
                CustomStudioOrientation.HORIZONTAL
            } else {
                CustomStudioOrientation.VERTICAL
            },
    )

internal fun CustomStudioConfig.toggleSnap(target: CustomStudioSnap): CustomStudioConfig =
    copy(snap = if (snap == target) CustomStudioSnap.NONE else target)

internal fun CustomStudioConfig.nextColumns(): CustomStudioConfig = copy(columns = columns % STUDIO_MAX_COLUMNS + 1)

internal fun CustomStudioConfig.nextSpacing(): CustomStudioConfig =
    copy(
        spacingDp =
            when (spacingDp) {
                0 -> STUDIO_SPACING_SM_DP
                STUDIO_SPACING_SM_DP -> STUDIO_SPACING_LG_DP
                else -> 0
            },
    )
