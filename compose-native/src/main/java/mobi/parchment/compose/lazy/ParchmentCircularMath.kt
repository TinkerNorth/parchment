// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

private const val CIRCULAR_EPOCH_CYCLES = 2048L
private const val HALF_DIVISOR = 2L

internal fun circularVirtualMaxScroll(periodLength: Long): Long =
    if (periodLength <= 0L) {
        0L
    } else {
        periodLength * CIRCULAR_EPOCH_CYCLES
    }

internal fun circularCenterOffset(periodLength: Long): Long =
    if (periodLength <= 0L) 0L else periodLength * (CIRCULAR_EPOCH_CYCLES / HALF_DIVISOR)

internal fun wrapCircularPosition(
    rawOffset: Long,
    periodLength: Long,
): Long {
    if (periodLength <= 0L) return 0L
    return Math.floorMod(rawOffset, periodLength)
}

internal fun nearestCircularOffset(
    currentOffset: Long,
    periodLength: Long,
    targetInPeriod: Long,
    maxScroll: Long,
): Long {
    if (periodLength <= 0L) return 0L
    val normalizedTarget = Math.floorMod(targetInPeriod, periodLength)
    val currentCycle = Math.floorDiv(currentOffset, periodLength)
    val base = currentCycle * periodLength + normalizedTarget
    val candidates = longArrayOf(base - periodLength, base, base + periodLength)
    var best = base
    var bestDist = Long.MAX_VALUE
    for (candidate in candidates) {
        if (candidate !in 0L..maxScroll) continue
        val dist = kotlin.math.abs(candidate - currentOffset)
        if (dist < bestDist) {
            bestDist = dist
            best = candidate
        }
    }
    return best.coerceIn(0L, maxScroll)
}
