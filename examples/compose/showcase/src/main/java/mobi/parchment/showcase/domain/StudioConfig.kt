// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.domain

internal const val CUSTOM_STUDIO_DEFAULT_COLUMNS: Int = 2

internal data class CustomStudioConfig(
    val layout: CustomStudioLayout = CustomStudioLayout.LIST,
    val orientation: CustomStudioOrientation = CustomStudioOrientation.VERTICAL,
    val snap: CustomStudioSnap = CustomStudioSnap.CENTER,
    val columns: Int = CUSTOM_STUDIO_DEFAULT_COLUMNS,
    val spacingDp: Int = 12,
    val circular: Boolean = false,
    val reverseLayout: Boolean = false,
    val showDividers: Boolean = false,
    val reducedMotion: Boolean = false,
)
