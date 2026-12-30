// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark.compose

private const val PARTIAL_STEPS = 18
private const val COMMIT_STEPS = 20
private const val PARTIAL_WIDTH = 0.25f
private const val COMMIT_WIDTH = 0.55f

internal enum class Peel(
    val frames: Int,
    val distance: Float,
) {
    PARTIAL(PARTIAL_STEPS, PARTIAL_WIDTH),
    COMMIT(COMMIT_STEPS, COMMIT_WIDTH),
    ;

    fun progress(step: Int): Float {
        // End at rest so release uses distance, even on a 120 Hz phone.
        val remaining = 1f - step.toFloat() / frames
        return distance * (1f - remaining * remaining * remaining)
    }
}
