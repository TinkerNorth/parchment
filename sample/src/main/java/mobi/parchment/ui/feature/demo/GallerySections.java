// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.demo;

import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.BaseAdapter;
import android.widget.Button;
import java.util.Arrays;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.CoastAdapter;
import mobi.parchment.widget.adapterview.SectionAdapter;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayoutLookup;

public final class GallerySections implements SectionLayoutLookup<Adapter>, View.OnClickListener {
    private static final int OPENING = 0;
    private static final int CONTACT_SHEET = 1;
    private static final int HIGHLIGHTS = 2;
    private final GridPatternView<?> mGallery;
    private final Button mSwitch;
    private final SectionAdapter mSections;
    private boolean mUniformGrid;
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

    public GallerySections(
            final CoastAdapter prints,
            final GridPatternView<?> gallery,
            final Button action,
            final boolean uniformGrid) {
        mGallery = gallery;
        mSwitch = action;
        mUniformGrid = uniformGrid;
        mSections =
                new SectionAdapter(
                        1, SectionAdapter.StableIdMode.SHARED, SectionAdapter.ViewTypeMode.SHARED);
        mSections.insertSection(0, new PrintRange(prints, 0, 1), OPENING);
        mSections.insertSection(1, new PrintRange(prints, 1, 4), CONTACT_SHEET);
        mSections.insertSection(2, new PrintRange(prints, 4, prints.getCount()), HIGHLIGHTS);
        mSwitch.setOnClickListener(this);
        mSwitch.setVisibility(View.VISIBLE);
        applyMode();
    }

    public SectionAdapter adapter() {
        return mSections;
    }

    public boolean usesContactSheet() {
        return mUniformGrid;
    }

    @Override
    public void onClick(final View button) {
        mUniformGrid = !mUniformGrid;
        applyMode();
    }

    private void applyMode() {
        mGallery.setSectionLayoutLookup(mUniformGrid ? UniformGrid.INSTANCE : this);
        mSwitch.setText(
                mUniformGrid ? R.string.gallery_use_chapters : R.string.gallery_use_contact_sheet);
    }

    private enum UniformGrid implements SectionLayoutLookup<Adapter> {
        INSTANCE;

        private final SectionLayout mGrid = SectionLayout.grid(4);

        @Override
        public SectionLayout layoutFor(final Adapter section) {
            return mGrid;
        }
    }

    @Override
    public SectionLayout layoutFor(final Adapter child) {
        final int key = mSections.getSectionKey(child);
        if (key == CONTACT_SHEET) return mPairs;
        if (key == HIGHLIGHTS) return mMosaic;
        return mOpening;
    }

    public static final class PrintRange extends BaseAdapter {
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
