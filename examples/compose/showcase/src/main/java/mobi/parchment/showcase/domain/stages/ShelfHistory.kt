// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.domain.stages

/** Orders shelf IDs from least to most recently used, independently of the host's scroll states. */
internal class ShelfHistory(
    private val capacity: Int,
) {
    init {
        require(capacity > 0) { "Shelf history capacity must be positive" }
    }

    fun access(
        order: List<Long>,
        id: Long,
    ): List<Long> = forget(order, id).takeLast(capacity - 1) + id

    fun forget(
        order: List<Long>,
        id: Long,
    ): List<Long> = order.filterNot { it == id }
}
