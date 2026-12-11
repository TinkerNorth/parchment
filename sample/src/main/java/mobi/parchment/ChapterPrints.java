// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.content.res.Resources;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.Button;
import android.widget.TextView;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.IncrementalAdapter;
import mobi.parchment.widget.adapterview.SnapAlignment;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;

final class ChapterPrints extends IncrementalAdapter
        implements View.OnClickListener, ViewTreeObserver.OnGlobalLayoutListener {
    private static final int[] AUTUMN = {3, 9, 15, 4};
    private static final int[] WINTER = {2, 8, 14, 16};
    private static final int EXTRA_PRINT = 1;
    private final CoastAdapter mPrints;
    private final GridPatternView<?> mGrid;
    private boolean mExtra;
    private DemoStatus mStatus;

    ChapterPrints(final CoastAdapter prints, final GridPatternView<?> grid, final boolean extra) {
        mPrints = prints;
        mGrid = grid;
        mExtra = extra;
        mGrid.setPatternChapterStarts(winterStart());
    }

    void returnToWinterOpening() {
        mGrid.smoothScrollToItemId(mPrints.getItemId(WINTER[0]), new SnapAlignment(.25, 0, 0));
    }

    boolean hasExtraPrint() {
        return mExtra;
    }

    private int winterStart() {
        return AUTUMN.length + (mExtra ? 1 : 0);
    }

    void bindEditor(final Button button, final DemoStatus status) {
        mStatus = status;
        button.setOnClickListener(this);
        showAction(button);
        button.setVisibility(View.VISIBLE);
    }

    @Override
    public void onClick(final View view) {
        mExtra = !mExtra;
        final int winter = winterStart();
        mGrid.setPatternChapterStarts(winter);
        if (mExtra) notifyItemRangeInserted(AUTUMN.length, 1);
        else notifyItemRangeRemoved(AUTUMN.length, 1);
        showAction((Button) view);
        mStatus.refreshAfterEdit(getCount(), mGrid.getSelectedItemPosition());
        final ViewTreeObserver observer = mGrid.getViewTreeObserver();
        observer.removeOnGlobalLayoutListener(this);
        observer.addOnGlobalLayoutListener(this);
    }

    @Override
    public void onGlobalLayout() {
        mGrid.getViewTreeObserver().removeOnGlobalLayoutListener(this);
        mGrid.smoothScrollToPosition(winterStart());
    }

    private void showAction(final Button button) {
        button.setText(mExtra ? R.string.chapter_remove_print : R.string.chapter_add_print);
    }

    private int printAt(final int position) {
        if (position < AUTUMN.length) return AUTUMN[position];
        final int winter = winterStart();
        if (position < winter) return EXTRA_PRINT;
        return WINTER[position - winter];
    }

    @Override
    public int getCount() {
        return winterStart() + WINTER.length;
    }

    @Override
    public boolean hasStableIds() {
        return true;
    }

    @Override
    public long getItemId(final int position) {
        return mPrints.getItemId(printAt(position));
    }

    @Override
    public String getItem(final int position) {
        return mPrints.getItem(printAt(position));
    }

    @Override
    public View getView(final int position, final View recycled, final ViewGroup parent) {
        final View card = mPrints.getView(printAt(position), recycled, parent);
        final Resources resources = parent.getResources();
        final int section =
                position < winterStart() ? R.string.chapter_autumn : R.string.chapter_winter;
        final String chapter = resources.getString(section);
        final int number = position < winterStart() ? position + 1 : position - winterStart() + 1;
        final TextView badge = card.findViewById(R.id.demo_index);
        badge.setText(resources.getString(R.string.chapter_print_badge, chapter, number));
        card.setContentDescription(
                resources.getString(
                        R.string.chapter_print_description, chapter, number, getItem(position)));
        return card;
    }
}
