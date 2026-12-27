// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.listview

internal class ExtentRunParams(
    val provider: ItemExtentProvider?,
    val vertical: Boolean,
    val defaultExtentPx: Int,
    val spacingPx: Int,
)

internal fun appendExtentRuns(
    target: ExtentSumTree,
    startIndex: Int,
    endExclusive: Int,
    params: ExtentRunParams,
) {
    val span = endExclusive - startIndex
    if (span <= 0) return
    val provider = params.provider
    if (provider == null) {
        val appended = target.appendRun(span, params.defaultExtentPx.toLong() + params.spacingPx.toLong())
        check(appended) { "Failed to append uniform extent run." }
        return
    }
    var runStep = -1L
    var runLen = 0
    for (index in startIndex until endExclusive) {
        val raw = provider.getItemExtent(index, null, params.vertical)
        val extent = if (raw > 0) raw else params.defaultExtentPx
        val step = extent.toLong() + params.spacingPx.toLong()
        if (step == runStep) {
            runLen++
        } else {
            if (runLen > 0) {
                val flushed = target.appendRun(runLen, runStep)
                check(flushed) { "Failed to append extent run." }
            }
            runStep = step
            runLen = 1
        }
    }
    if (runLen > 0) {
        val flushed = target.appendRun(runLen, runStep)
        check(flushed) { "Failed to append final extent run." }
    }
}

internal fun findIndexInPrefix(
    count: Int,
    minimumNextStart: Long,
    startOf: (Int) -> Long,
): Int {
    var low = 0
    var high = count - 1
    while (low < high) {
        val mid = (low + high) ushr 1
        if (startOf(mid + 1) < minimumNextStart) {
            low = mid + 1
        } else {
            high = mid
        }
    }
    return low
}

internal fun canUsePrefixMode(
    itemCount: Int,
    provider: ItemExtentProvider?,
    vertical: Boolean,
): Boolean {
    if (itemCount <= 0 || provider == null) return false
    val total = provider.getItemExtentPrefix(itemCount, null, vertical)
    val start = provider.getItemExtentPrefix(0, null, vertical)
    val maxAllowed = itemCount.toLong() * Int.MAX_VALUE.toLong()
    return start == 0L && total >= itemCount.toLong() && total <= maxAllowed
}
