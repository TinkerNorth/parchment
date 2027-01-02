// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.internal

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.unit.Constraints

@Composable
internal fun ParchmentPreviewPlaceholder(modifier: Modifier = Modifier) {
    Layout(
        modifier = modifier,
        measurePolicy = PreviewMeasurePolicy,
    )
}

private object PreviewMeasurePolicy : MeasurePolicy {
    override fun MeasureScope.measure(
        measurables: List<Measurable>,
        constraints: Constraints,
    ): MeasureResult {
        val width = if (constraints.hasFixedWidth) constraints.maxWidth else constraints.minWidth
        val height = if (constraints.hasFixedHeight) constraints.maxHeight else constraints.minHeight
        return layout(width, height) {}
    }
}
