// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.data

internal fun moveShelfToTop(
    shelves: SocialShelfList,
    targetId: Long,
): SocialShelfList {
    val target = shelves.items.firstOrNull { it.id == targetId } ?: return shelves
    return SocialShelfList(listOf(target) + shelves.items.filterNot { it.id == targetId })
}

internal fun incrementTopReactions(shelves: SocialShelfList): SocialShelfList {
    if (shelves.isEmpty()) return shelves
    val head = shelves.items.first()
    return SocialShelfList(listOf(head.copy(reactions = head.reactions + 1)) + shelves.items.drop(1))
}

internal fun incrementShelfReactions(
    shelves: SocialShelfList,
    targetId: Long,
): SocialShelfList =
    SocialShelfList(
        shelves.items.map { section ->
            if (section.id == targetId) section.copy(reactions = section.reactions + 1) else section
        },
    )

internal fun reorderShelves(
    shelves: SocialShelfList,
    from: Int,
    to: Int,
): SocialShelfList {
    if (from !in shelves.items.indices || to !in shelves.items.indices || from == to) return shelves
    val mutable = shelves.items.toMutableList()
    val item = mutable.removeAt(from)
    mutable.add(to, item)
    return SocialShelfList(mutable)
}
