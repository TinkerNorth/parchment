// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.focus

import mobi.parchment.compose.lazy.ListItemProvider

/** Compares measured lists only. Pins can belong to restoration or prefetch instead of focus. */
internal class AccordionFocusHandoff {
    private var previous: ListItemProvider? = null

    fun prepare(
        current: ListItemProvider,
        memory: ParchmentFocusMemory,
    ) {
        val old = previous
        if (old === current) return
        val sections = current.sections
        previous = if (sections == null) null else current
        val pending = memory.pendingHeader
        if (pending != null && !sections.isCollapsed(pending)) memory.pendingHeader = null
        val focused = memory.focusedKey
        if (old == null || focused !is Long || current.positionForStableId(focused) >= 0) return
        val priorIndex = old.positionForStableId(focused)
        for ((key, range) in checkNotNull(old.sections)) {
            if (range != null && priorIndex in range && sections.isCollapsed(key)) {
                memory.pendingHeader = key
                break
            }
        }
    }

    private fun Map<Long, IntRange?>?.isCollapsed(key: Long): Boolean = this != null && key in this && get(key) == null

    fun pinHeader(
        pins: IntArray,
        pending: Long?,
    ): IntArray {
        if (pending == null) return pins
        val header = previous?.positionForStableId(pending) ?: -1
        return if (header >= 0 && header !in pins) pins + header else pins
    }
}
