// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark.compose

internal class CompositionCounts {
    var entries = 0
        private set
    var recompositions = 0
        private set

    fun start() {
        entries = 0
        recompositions = 0
    }

    fun item(): Item = Item(this)

    class Item(
        private val counts: CompositionCounts,
    ) {
        private var mounted = false

        fun commit() {
            if (mounted) {
                counts.recompositions++
            } else {
                counts.entries++
                mounted = true
            }
        }
    }
}
