// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.upgrade

import android.content.Context
import android.view.View
import android.view.ViewGroup
import mobi.parchment.widget.adapterview.StagedAdapter
import mobi.parchment.widget.adapterview.TypedViewFactory
import java.util.concurrent.Callable
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

private const val ATTACHED_POSITION = 1
private const val STANDALONE_POSITION = 2
private const val PREPARATION_TIMEOUT_SECONDS = 5L

private abstract class ProbeInputs : StagedAdapter {
    override fun supportsAsyncPreparation(): Boolean = true

    override fun bindView(
        position: Int,
        view: View,
        parent: ViewGroup,
    ) {
        view.tag = position
    }
}

private class AttachedInputs : ProbeInputs() {
    override fun createView(
        context: Context,
        parent: ViewGroup,
        viewType: Int,
    ): View = View(parent.context)

    override fun prepareItem(position: Int): Any = position.toString()

    override fun bindView(
        position: Int,
        view: View,
        parent: ViewGroup,
        prepared: Any,
    ) {
        view.tag = prepared
    }
}

private class StandaloneInputs : ProbeInputs() {
    override fun createView(
        context: Context,
        parent: ViewGroup?,
        viewType: Int,
    ): View = View(context)

    override fun prepareItem(position: Int): Any? = null

    override fun bindView(
        position: Int,
        view: View,
        parent: ViewGroup,
        prepared: Any?,
    ) {
        view.tag = prepared
    }
}

private class PreparePayload(
    private val mAttached: StagedAdapter,
    private val mStandalone: StagedAdapter,
) : Callable<Any> {
    override fun call(): Any {
        check(mStandalone.prepareItem(STANDALONE_POSITION) == null)
        return mAttached.prepareItem(ATTACHED_POSITION)
    }
}

internal fun verifyStagedInputs(parent: ViewGroup) {
    val attached: StagedAdapter = AttachedInputs()
    val standalone: StagedAdapter = StandaloneInputs()
    check(attached.supportsAsyncPreparation())
    check(standalone.supportsAsyncPreparation())
    val preparation = FutureTask(PreparePayload(attached, standalone))
    Thread(preparation).start()
    val prepared = preparation.get(PREPARATION_TIMEOUT_SECONDS, TimeUnit.SECONDS)

    val row = attached.createView(parent.context, parent, 0)
    attached.bindView(ATTACHED_POSITION, row, parent, prepared)
    check(row.tag === prepared)

    val factory: TypedViewFactory = standalone
    val pooled = factory.createView(parent.context, null, 0)
    standalone.bindView(STANDALONE_POSITION, pooled, parent)
    check(pooled.tag == STANDALONE_POSITION)
    standalone.bindView(STANDALONE_POSITION, pooled, parent, null)
    check(pooled.tag == null)
}
