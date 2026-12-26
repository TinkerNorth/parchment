// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.ui.FrameRateCategory
import androidx.compose.ui.Modifier
import androidx.compose.ui.preferredFrameRate

/**
 * Resolves the Adaptive Refresh Rate (ARR) [FrameRateCategory] vote for [state]:
 * [FrameRateCategory.High] while [ParchmentState.isScrollInProgress] is active and [enabled] is
 * `true`, and [FrameRateCategory.Default] at rest or when disabled.
 */
public fun resolveParchmentFrameRateCategory(
    state: ParchmentState,
    enabled: Boolean = true,
): FrameRateCategory =
    if (enabled && state.isScrollInProgress) {
        FrameRateCategory.High
    } else {
        FrameRateCategory.Default
    }

/**
 * Opt-in Adaptive Refresh Rate (ARR) frame-rate voting modifier backed by Compose UI's
 * [preferredFrameRate] API. Votes [FrameRateCategory.High] only while [state] is actively
 * scrolling and returns to [FrameRateCategory.Default] at rest.
 */
public fun Modifier.parchmentFrameRate(
    state: ParchmentState,
    enabled: Boolean = true,
): Modifier {
    if (!enabled) return this
    return preferredFrameRate(resolveParchmentFrameRateCategory(state, enabled = true))
}
