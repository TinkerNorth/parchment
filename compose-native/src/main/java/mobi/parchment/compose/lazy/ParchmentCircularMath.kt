// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

private const val CIRCULAR_EPOCH_CYCLES = 2048L
private const val HALF_DIVISOR = 2L

internal fun circularVirtualMaxScroll(periodLength: Long): Long {
    if (periodLength <= 0L) return 0L
    val cycles = (Long.MAX_VALUE / periodLength).coerceAtMost(CIRCULAR_EPOCH_CYCLES)
    return periodLength * cycles
}

internal fun circularCenterOffset(periodLength: Long): Long {
    if (periodLength <= 0L) return 0L
    val cycles = (Long.MAX_VALUE / periodLength).coerceAtMost(CIRCULAR_EPOCH_CYCLES)
    return periodLength * (cycles / HALF_DIVISOR)
}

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
    if (periodLength <= 0L || maxScroll <= 0L) return 0L
    val normalizedTarget = Math.floorMod(targetInPeriod, periodLength)
    val currentCycle = Math.floorDiv(currentOffset, periodLength)
    val base = currentCycle * periodLength + normalizedTarget
    var best = base.coerceIn(0L, maxScroll)
    var bestDist = if (best >= currentOffset) best - currentOffset else currentOffset - best
    if (base >= periodLength) {
        val prev = base - periodLength
        if (prev in 0L..maxScroll) {
            val dist = if (prev >= currentOffset) prev - currentOffset else currentOffset - prev
            if (dist < bestDist) {
                bestDist = dist
                best = prev
            }
        }
    }
    if (base <= maxScroll - periodLength) {
        val next = base + periodLength
        if (next in 0L..maxScroll) {
            val dist = if (next >= currentOffset) next - currentOffset else currentOffset - next
            if (dist < bestDist) {
                best = next
            }
        }
    }
    return best
}
