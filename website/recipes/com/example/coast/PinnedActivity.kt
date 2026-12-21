// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.widget.Adapter
import android.widget.ArrayAdapter
import android.widget.TextView
import mobi.parchment.widget.adapterview.SectionAdapter
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayoutLookup

class PinnedActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContentView(R.layout.motion_pinned)
        val prints = findViewById<GridPatternView<SectionAdapter>>(R.id.prints)
        val headerHeight = measureHeadingHeight(prints, "East coast")
        prints.setSectionLayoutLookup(Headings(headerHeight))

        val sections =
            SectionAdapter(
                2,
                SectionAdapter.StableIdMode.NONE,
                SectionAdapter.ViewTypeMode.SHARED,
            )
        sections.insertSection(
            0,
            chapter("East coast", arrayOf("Cove", "Fog Arch", "Haven", "Moss Bay", "Ledge", "Pier")),
        )
        sections.insertSection(
            1,
            chapter("West coast", arrayOf("Inlet", "Shoal", "Estuary", "Point", "Kelp", "Sound")),
        )
        prints.adapter = sections
    }

    private fun measureHeadingHeight(
        prints: GridPatternView<SectionAdapter>,
        sample: String,
    ): Int {
        val header = layoutInflater.inflate(R.layout.motion_heading, prints, false) as TextView
        header.text = sample
        val horizontalPadding = prints.paddingLeft + prints.paddingRight
        val viewportWidth = (resources.displayMetrics.widthPixels - horizontalPadding).coerceAtLeast(0)
        val widthSpec = View.MeasureSpec.makeMeasureSpec(viewportWidth, View.MeasureSpec.EXACTLY)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        header.measure(widthSpec, heightSpec)
        return header.measuredHeight
    }

    private fun chapter(
        title: String,
        tiles: Array<String>,
    ): SectionAdapter {
        val section =
            SectionAdapter(
                2,
                SectionAdapter.StableIdMode.NONE,
                SectionAdapter.ViewTypeMode.ISOLATED,
            )
        section.insertSection(0, ArrayAdapter(this, R.layout.motion_heading, arrayOf(title)))
        section.insertSection(1, ArrayAdapter(this, R.layout.motion_tile, tiles))
        return section
    }

    private class Headings(
        private val height: Int,
    ) : SectionLayoutLookup<Adapter> {
        override fun layoutFor(child: Adapter): SectionLayout = SectionLayout.grid(2).withPinnedHeader(height)
    }
}
