// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.focus

import mobi.parchment.compose.lazy.ListItemProvider

/** Compare against the last measured list. Restoration and prefetch pins do not imply focus. */
internal class AccordionFocusHandoff {
    private var previous: ListItemProvider? = null

    fun prepare(
        current: ListItemProvider,
        memory: ParchmentFocusMemory,
    ) {
        val pending = memory.pendingHeader
        if (pending != null && !current.sections.isCollapsed(pending)) memory.pendingHeader = null
        captureCollapse(current, memory)
        previous = if (current.sections == null) null else current
    }

    // A slot can reset or detach during recomposition before the next measure. Keep the
    // measured provider until prepare so a later change can still cancel an unplaced handoff.
    fun captureCollapse(
        current: ListItemProvider,
        memory: ParchmentFocusMemory,
    ) {
        val old = previous
        if (old == null || old === current) return
        val sections = current.sections
        val focused = memory.focusedKey
        if (focused !is Long || current.positionForStableId(focused) >= 0) return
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
