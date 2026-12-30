// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.kit

import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.dp
import mobi.parchment.showcase.domain.CustomStudioConfig
import mobi.parchment.showcase.domain.CustomStudioLayout
import mobi.parchment.showcase.domain.CustomStudioOrientation
import mobi.parchment.showcase.domain.stages.adjacentLayout

/** Shared display values for the controls and all three renderers of the active layout. */
@Immutable
internal class StudioPresentation(
    private val config: CustomStudioConfig,
) {
    val layout = config.layout
    val orientation = config.orientation
    val horizontal = orientation == CustomStudioOrientation.HORIZONTAL
    val snap = config.snap
    val columns = config.columns
    val spacingDp = config.spacingDp
    val spacing = spacingDp.dp
    val insetDp = spacingDp / 2
    val circular = config.circular
    val reverseLayout = config.reverseLayout
    val showDividers = config.showDividers
    val reducedMotion = config.reducedMotion
    val carouselParallax = if (reducedMotion) 0f else STUDIO_CAROUSEL_PARALLAX

    fun nextLayout(forward: Boolean): CustomStudioLayout = config.adjacentLayout(forward).layout
}
