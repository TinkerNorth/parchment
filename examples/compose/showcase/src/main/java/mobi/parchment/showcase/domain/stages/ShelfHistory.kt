// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.domain.stages

internal data class ShelfPosition<T : Any>(
    val id: Long,
    val state: T,
)

internal class ShelfHistory<T : Any> private constructor(
    private val capacity: Int,
    val entries: List<ShelfPosition<T>>,
) {
    constructor(capacity: Int) : this(capacity, emptyList())

    val latest: T
        get() = entries.last().state

    fun access(
        id: Long,
        create: () -> T,
    ): ShelfHistory<T> {
        val position = entries.firstOrNull { it.id == id } ?: ShelfPosition(id, create())
        val recent = entries.filterNot { it.id == id }.takeLast(capacity - 1)
        return ShelfHistory(capacity, recent + position)
    }

    fun forget(id: Long): ShelfHistory<T> = ShelfHistory(capacity, entries.filterNot { it.id == id })
}
