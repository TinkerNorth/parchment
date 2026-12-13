// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.Adapter;
import android.widget.ArrayAdapter;
import android.widget.TextView;
import mobi.parchment.widget.adapterview.SectionAdapter;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayoutLookup;

public final class PinnedJavaActivity extends Activity {
    private static final int COLUMN_COUNT = 2;
    private static final int VIEW_TYPE_CAPACITY = 2;
    private static final String EAST_TITLE = "East coast";
    private static final String WEST_TITLE = "West coast";
    private static final String[] EAST_TILES =
            new String[] {"Cove", "Fog Arch", "Haven", "Moss Bay", "Ledge", "Pier"};
    private static final String[] WEST_TILES =
            new String[] {"Inlet", "Shoal", "Estuary", "Point", "Kelp", "Sound"};

    @Override
    protected void onCreate(final Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.motion_pinned);
        final GridPatternView<SectionAdapter> prints = findViewById(R.id.prints);
        final int headerHeight = measureHeadingHeight(prints, EAST_TITLE);
        final SectionLayoutLookup<Adapter> lookup = new Headings(headerHeight);
        prints.setSectionLayoutLookup(lookup);

        final SectionAdapter sections =
                new SectionAdapter(
                        VIEW_TYPE_CAPACITY,
                        SectionAdapter.StableIdMode.NONE,
                        SectionAdapter.ViewTypeMode.SHARED);
        final SectionAdapter eastChapter = createChapter(EAST_TITLE, EAST_TILES);
        final SectionAdapter westChapter = createChapter(WEST_TITLE, WEST_TILES);
        sections.insertSection(0, eastChapter);
        sections.insertSection(1, westChapter);
        prints.setAdapter(sections);
    }

    private int measureHeadingHeight(
            final GridPatternView<SectionAdapter> prints, final String sample) {
        final TextView header =
                (TextView) getLayoutInflater().inflate(R.layout.motion_heading, prints, false);
        header.setText(sample);
        final int horizontalPadding = prints.getPaddingLeft() + prints.getPaddingRight();
        final int displayWidth = getResources().getDisplayMetrics().widthPixels;
        final int contentWidth = displayWidth - horizontalPadding;
        final int viewportWidth = Math.max(0, contentWidth);
        final int widthSpec =
                View.MeasureSpec.makeMeasureSpec(viewportWidth, View.MeasureSpec.EXACTLY);
        final int heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        header.measure(widthSpec, heightSpec);
        return header.getMeasuredHeight();
    }

    private SectionAdapter createChapter(final String title, final String[] tiles) {
        final SectionAdapter section =
                new SectionAdapter(
                        VIEW_TYPE_CAPACITY,
                        SectionAdapter.StableIdMode.NONE,
                        SectionAdapter.ViewTypeMode.ISOLATED);
        final String[] heading = new String[] {title};
        final ArrayAdapter<String> headingAdapter =
                new ArrayAdapter<>(this, R.layout.motion_heading, heading);
        final ArrayAdapter<String> tileAdapter =
                new ArrayAdapter<>(this, R.layout.motion_tile, tiles);
        section.insertSection(0, headingAdapter);
        section.insertSection(1, tileAdapter);
        return section;
    }

    private static final class Headings implements SectionLayoutLookup<Adapter> {
        private final int mHeight;

        Headings(final int height) {
            mHeight = height;
        }

        @Override
        public SectionLayout layoutFor(final Adapter child) {
            return SectionLayout.grid(COLUMN_COUNT).withPinnedHeader(mHeight);
        }
    }
}
