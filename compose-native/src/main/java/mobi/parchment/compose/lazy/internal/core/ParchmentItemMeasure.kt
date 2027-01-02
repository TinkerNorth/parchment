// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.core

import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.unit.Constraints
import mobi.parchment.compose.lazy.ParchmentItemAnimationSpec
import mobi.parchment.compose.lazy.ParchmentZIndexProvider
import mobi.parchment.compose.lazy.extractItemAnimationSpec
import mobi.parchment.compose.lazy.extractZIndexProvider

/** Overlay multiple roots at the physical origin, preserving the lazy parent's animation and z order. */
internal class ParchmentItemMeasure :
    MeasurePolicy,
    ParchmentZIndexProvider {
    var animationSpec: ParchmentItemAnimationSpec? = null
        private set
    var empty = false
        private set
    private var zIndex: ParchmentZIndexProvider? = null

    override fun resolveZIndex(): Float = zIndex?.resolveZIndex() ?: 0f

    override fun MeasureScope.measure(
        measurables: List<Measurable>,
        constraints: Constraints,
    ): MeasureResult {
        val count = measurables.size
        empty = count == 0
        if (count == 1) {
            val child = measurables[0].measure(constraints)
            val data = child.parentData
            if (data != null) {
                animationSpec = extractItemAnimationSpec(data)
                zIndex = extractZIndexProvider(data)
            } else {
                animationSpec = null
                zIndex = null
            }
            return layout(child.width, child.height) { child.place(0, 0) }
        }
        val content =
            if (empty) {
                LayoutPlacementCore.EmptyMeasuredContent
            } else {
                LayoutPlacementCore.measureMultiple(measurables, constraints)
            }
        animationSpec = content.animationSpec
        zIndex = extractZIndexProvider(content.primary?.parentData)
        val width = maxOf(content.width, constraints.minWidth)
        val height = maxOf(content.height, constraints.minHeight)
        return layout(width, height) {
            content.primary?.place(0, 0)
            val extras = content.extras ?: return@layout
            for (i in extras.indices) extras[i].place(0, 0)
        }
    }
}
