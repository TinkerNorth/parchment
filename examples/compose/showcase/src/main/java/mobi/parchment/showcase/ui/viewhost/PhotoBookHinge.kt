// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.viewhost

import android.graphics.Rect
import mobi.parchment.compose.lazy.ParchmentHingeBounds
import mobi.parchment.widget.adapterview.FoldHingeBounds

internal fun photoBookHinge(bounds: ParchmentHingeBounds): FoldHingeBounds =
    FoldHingeBounds(
        Rect(bounds.leftPx, bounds.topPx, bounds.rightPx, bounds.bottomPx),
        bounds.isVerticalHinge,
        bounds.isSeparating,
    )
