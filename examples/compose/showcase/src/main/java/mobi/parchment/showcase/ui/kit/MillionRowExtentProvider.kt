// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.kit

import androidx.compose.runtime.Immutable
import mobi.parchment.compose.lazy.ParchmentItemExtentProvider

@Immutable
internal class MillionRowExtentProvider(
    private val rowHeightPx: Int,
) : ParchmentItemExtentProvider {
    override fun getItemExtent(
        position: Int,
        vertical: Boolean,
    ): Int = rowHeightPx

    override fun getItemExtentPrefix(
        count: Int,
        vertical: Boolean,
    ): Long = count.toLong() * rowHeightPx.toLong()
}
