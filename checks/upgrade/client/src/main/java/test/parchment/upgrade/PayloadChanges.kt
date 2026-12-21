// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.upgrade

import mobi.parchment.widget.adapterview.IncrementalAdapter

internal class PayloadChanges<P> private constructor(
    private val mNotify: (Int, Int, P) -> Unit,
) {
    fun change(
        position: Int,
        payload: P,
    ) {
        mNotify(position, 1, payload)
    }

    companion object {
        @JvmStatic
        fun forAdapter(adapter: IncrementalAdapter): PayloadChanges<Any> {
            val changes = PayloadChanges(adapter::notifyItemRangeChanged)
            return changes
        }

        @JvmStatic
        fun refresh(
            adapter: IncrementalAdapter,
            position: Int,
        ) {
            adapter.notifyItemRangeChanged(position, 1, null)
        }
    }
}
