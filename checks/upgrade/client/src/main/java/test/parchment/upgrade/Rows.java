// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.upgrade;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;
import java.util.ArrayList;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.OnScrollListener;
import mobi.parchment.widget.adapterview.ScrollState;

final class Rows extends BaseAdapter implements OnScrollListener {
    private static final int ROW_COUNT = 120;
    private static final int MATCH_PARENT = ViewGroup.LayoutParams.MATCH_PARENT;

    private final int mWidth;
    private final int mHeight;
    private final boolean mStableIds;
    private final ArrayList<Long> mIds;
    private long mNextId;
    private boolean mScrolled;
    private boolean mSettlingSeen;
    private ScrollState mScrollState;

    Rows(final int height) {
        this(MATCH_PARENT, height, true, ROW_COUNT);
    }

    Rows(final int height, final boolean stableIds) {
        this(MATCH_PARENT, height, stableIds, ROW_COUNT);
    }

    Rows(final int width, final int height, final boolean stableIds) {
        this(width, height, stableIds, ROW_COUNT);
    }

    Rows(final int width, final int height, final boolean stableIds, final int count) {
        mWidth = width;
        mHeight = height;
        mStableIds = stableIds;
        mIds = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            final long id = index;
            mIds.add(id);
        }
        mNextId = count;
        mScrollState = ScrollState.idle;
    }

    @Override
    public int getCount() {
        return mIds.size();
    }

    @Override
    public Long getItem(final int position) {
        return mIds.get(position);
    }

    @Override
    public boolean hasStableIds() {
        return mStableIds;
    }

    @Override
    public long getItemId(final int position) {
        final Long id = mIds.get(position);
        return id;
    }

    @Override
    public View getView(final int position, final View recycled, final ViewGroup parent) {
        final TextView row = obtainRow(recycled, parent);
        final ViewGroup.LayoutParams params = new ViewGroup.LayoutParams(mWidth, mHeight);
        row.setLayoutParams(params);
        final long id = getItemId(position);
        final String label = Long.toString(id);
        row.setText(label);
        return row;
    }

    private static TextView obtainRow(final View recycled, final ViewGroup parent) {
        if (recycled != null) {
            return (TextView) recycled;
        }
        final Context context = parent.getContext();
        return new TextView(context);
    }

    @Override
    public void onScrolled(final AbstractAdapterView<?, ?> view, final int displacement) {
        if (displacement == 0) {
            return;
        }
        mScrolled = true;
    }

    @Override
    public void onScrollStateChanged(
            final AbstractAdapterView<?, ?> view, final ScrollState scrollState) {
        mScrollState = scrollState;
        if (scrollState == ScrollState.settling) {
            mSettlingSeen = true;
        }
    }

    void prependItems(final int count) {
        for (int index = 0; index < count; index++) {
            final long nextId = mNextId;
            mNextId += 1L;
            mIds.add(0, nextId);
        }
        notifyDataSetChanged();
    }

    void removeRange(final int start, final int count) {
        final int end = start + count;
        for (int index = end - 1; index >= start; index--) {
            if (index >= 0 && index < mIds.size()) {
                mIds.remove(index);
            }
        }
        notifyDataSetChanged();
    }

    void invalidateAll() {
        mIds.clear();
        notifyDataSetInvalidated();
    }

    boolean scrolled() {
        return mScrolled;
    }

    boolean sawSettling() {
        return mSettlingSeen;
    }

    ScrollState scrollState() {
        return mScrollState;
    }
}
