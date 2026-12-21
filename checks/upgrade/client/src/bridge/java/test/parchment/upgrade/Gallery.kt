// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.upgrade

import android.app.Activity
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager
import mobi.parchment.widget.adapterview.gridpatternview.PatternSnapHelper

private class Holder(
    val label: TextView,
) : RecyclerView.ViewHolder(label)

private class Prints : RecyclerView.Adapter<Holder>() {
    override fun getItemCount() = 30

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int,
    ) = Holder(TextView(parent.context))

    override fun onBindViewHolder(
        holder: Holder,
        position: Int,
    ) {
        holder.label.text = position.toString()
    }
}

internal fun verifySurface(activity: Activity) {
    val gallery = RecyclerView(activity)
    val tiles =
        listOf(
            GridPatternItemDefinition(0, 0, 1, 2),
            GridPatternItemDefinition(1, 0, 1, 1),
            GridPatternItemDefinition(1, 1, 1, 1),
        )
    val pattern = GridPatternGroupDefinition(true, tiles)
    gallery.layoutManager = PatternLayoutManager(RecyclerView.VERTICAL, 0, 1f, listOf(pattern))
    gallery.adapter = Prints()
    activity.setContentView(gallery)
    val snap = PatternSnapHelper()
    snap.attachToRecyclerView(gallery)
    size(gallery)
    check(gallery.onFlingListener === snap)
    val hero = checkNotNull(gallery.findViewHolderForAdapterPosition(0)).itemView
    val next = checkNotNull(gallery.findViewHolderForAdapterPosition(1)).itemView
    check(hero.width == 2 * next.width && hero.bottom == next.top)
    snap.attachToRecyclerView(null)
    check(gallery.onFlingListener == null)
    BridgeContractProbe.verifyBridgeContracts(activity)
}
