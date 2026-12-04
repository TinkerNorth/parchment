// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.BaseAdapter;
import java.util.Arrays;
import mobi.parchment.widget.adapterview.SectionAdapter;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayoutLookup;

final class GallerySections implements SectionLayoutLookup<Adapter> {
    private final PrintRange mContactSheet;
    private final PrintRange mHighlights;
    private final SectionLayout mOpening = SectionLayout.rows();
    private final SectionLayout mPairs = SectionLayout.grid(2);
    private final SectionLayout mMosaic =
            SectionLayout.mosaic(
                    new GridPatternGroupDefinition(
                            true,
                            Arrays.asList(
                                    new GridPatternItemDefinition(0, 0, 2, 2),
                                    new GridPatternItemDefinition(0, 2, 1, 1),
                                    new GridPatternItemDefinition(1, 2, 1, 1))));

    private GallerySections(final PrintRange contactSheet, final PrintRange highlights) {
        mContactSheet = contactSheet;
        mHighlights = highlights;
    }

    static SectionAdapter attach(final CoastAdapter prints, final GridPatternView<?> gallery) {
        final PrintRange opening = new PrintRange(prints, 0, 1);
        final PrintRange contactSheet = new PrintRange(prints, 1, 4);
        final PrintRange highlights = new PrintRange(prints, 4, prints.getCount());
        final SectionAdapter sections =
                new SectionAdapter(
                        1, SectionAdapter.StableIdMode.SHARED, SectionAdapter.ViewTypeMode.SHARED);
        sections.insertSection(0, opening);
        sections.insertSection(1, contactSheet);
        sections.insertSection(2, highlights);
        gallery.setSectionLayoutLookup(new GallerySections(contactSheet, highlights));
        return sections;
    }

    @Override
    public SectionLayout layoutFor(final Adapter child) {
        if (child == mContactSheet) return mPairs;
        if (child == mHighlights) return mMosaic;
        return mOpening;
    }

    private static final class PrintRange extends BaseAdapter {
        private final CoastAdapter mPrints;
        private final int mFirst;
        private final int mCount;

        PrintRange(final CoastAdapter prints, final int first, final int end) {
            mPrints = prints;
            mFirst = first;
            mCount = end - first;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public String getItem(final int position) {
            return mPrints.getItem(mFirst + position);
        }

        @Override
        public long getItemId(final int position) {
            return mPrints.getItemId(mFirst + position);
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            return mPrints.getView(mFirst + position, recycled, parent);
        }
    }
}
