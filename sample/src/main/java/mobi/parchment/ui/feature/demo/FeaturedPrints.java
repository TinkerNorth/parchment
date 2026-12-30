// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.demo;

import android.os.Build;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.CoastAdapter;
import mobi.parchment.widget.adapterview.gridview.GridSpanSizeLookup;

public final class FeaturedPrints extends BaseAdapter implements GridSpanSizeLookup {
    private static final int HEADING = 0;
    private static final int FIRST_PRINT = 1;
    private static final int FEATURED_LANES = 2;
    private final CoastAdapter mPrints;
    private final CharSequence mHeading;

    public FeaturedPrints(final CoastAdapter prints, final CharSequence heading) {
        mPrints = prints;
        mHeading = heading;
    }

    @Override
    public int getSpanSize(final int position, final int laneCount) {
        if (position == HEADING) return laneCount;
        if (position == FIRST_PRINT) return Math.min(FEATURED_LANES, laneCount);
        return 1;
    }

    @Override
    public int getCount() {
        return FIRST_PRINT + mPrints.getCount();
    }

    @Override
    public CharSequence getItem(final int position) {
        return position == HEADING ? mHeading : mPrints.getItem(position - FIRST_PRINT);
    }

    @Override
    public boolean hasStableIds() {
        return true;
    }

    @Override
    public long getItemId(final int position) {
        return position == HEADING
                ? HEADING
                : FIRST_PRINT + mPrints.getItemId(position - FIRST_PRINT);
    }

    @Override
    public int getViewTypeCount() {
        return 2;
    }

    @Override
    public int getItemViewType(final int position) {
        return position == HEADING ? 0 : 1;
    }

    @Override
    public View getView(final int position, final View recycled, final ViewGroup parent) {
        if (position != HEADING) return mPrints.getView(position - FIRST_PRINT, recycled, parent);
        final TextView heading;
        if (recycled == null) {
            final LayoutInflater inflater = LayoutInflater.from(parent.getContext());
            heading = (TextView) inflater.inflate(R.layout.menu_heading, parent, false);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)
                heading.setAccessibilityHeading(true);
        } else {
            heading = (TextView) recycled;
        }
        heading.setText(mHeading);
        return heading;
    }
}
