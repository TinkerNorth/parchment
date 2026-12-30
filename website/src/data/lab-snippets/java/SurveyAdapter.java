// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.labs;

import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;

import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ListView;

public final class SurveyAdapter extends BaseAdapter implements FixedItemExtentProvider {
    private final int rowHeightPx;

    public SurveyAdapter(int rowHeightPx) {
        this.rowHeightPx = rowHeightPx;
    }

    @Override
    public int getCount() {
        return 1_000_000;
    }

    @Override
    public Integer getItem(int position) {
        return position;
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public int getFixedItemExtent(ViewGroup viewport, boolean vertical) {
        return vertical ? rowHeightPx : 0;
    }

    @Override
    public View getView(int position, View recycled, ViewGroup parent) {
        TextView row = recycled == null ? new TextView(parent.getContext()) : (TextView) recycled;
        row.setHeight(rowHeightPx);
        row.setText(Integer.toString(position));
        return row;
    }

    public void jump(ListView<SurveyAdapter> feed) {
        feed.setAdapter(this);
        feed.scrollToPosition(749_999);
    }
}
