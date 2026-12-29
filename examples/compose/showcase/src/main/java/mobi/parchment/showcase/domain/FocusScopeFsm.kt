// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.domain

/** Nesting survives interleaved disposal and entry. Only the controls owner consumes the return target. */
internal data class FocusScopeFsm(
    private val modalDepth: Int = 0,
    val returnToTrigger: Boolean = false,
) {
    val isModalActive: Boolean
        get() = modalDepth > 0

    fun pushModal(): FocusScopeFsm = copy(modalDepth = modalDepth + 1)

    fun popModal(): FocusScopeFsm = copy(modalDepth = (modalDepth - 1).coerceAtLeast(0))

    fun armControls(fromTrigger: Boolean): FocusScopeFsm = copy(returnToTrigger = fromTrigger)

    fun finishControls(): FocusScopeFsm = copy(returnToTrigger = false)
}
