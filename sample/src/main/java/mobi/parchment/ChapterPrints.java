// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.content.res.Resources;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.Button;
import android.widget.TextView;
import java.util.Arrays;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.IncrementalAdapter;
import mobi.parchment.widget.adapterview.OnScrollListener;
import mobi.parchment.widget.adapterview.ScrollItemState;
import mobi.parchment.widget.adapterview.ScrollState;
import mobi.parchment.widget.adapterview.SectionScrubber;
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
    private ChapterNavigation mNavigation;

    void bindScrubber(final SectionScrubber control) {
        mNavigation = new ChapterNavigation(mGrid, control);
        mNavigation.update(winterStart());
    }

    private static final class ChapterNavigation
            implements SectionScrubber.OnSectionScrubListener, OnScrollListener {
        private static final long AUTUMN_KEY = 9;
        private static final long WINTER_KEY = 12;
        private final GridPatternView<?> mGrid;
        private final SectionScrubber mScrubber;

        ChapterNavigation(final GridPatternView<?> grid, final SectionScrubber scrubber) {
            mGrid = grid;
            mScrubber = scrubber;
            mScrubber.setOnSectionScrubListener(this);
            mGrid.setOnScrollListener(this);
        }

        void update(final int winterStart) {
            final Resources resources = mGrid.getResources();
            mScrubber.setSections(
                    Arrays.asList(
                            new SectionScrubber.Section(
                                    AUTUMN_KEY, resources.getString(R.string.chapter_autumn), 0),
                            new SectionScrubber.Section(
                                    WINTER_KEY,
                                    resources.getString(R.string.chapter_winter),
                                    winterStart)));
        }

        @Override
        public void onScrubTo(final SectionScrubber.Section section) {
            mGrid.scrollToPositionWithOffset(section.getFirstPosition(), 0);
        }

        @Override
        public void onScrollItemsChanged(
                final AbstractAdapterView<?, ?> view, final ScrollItemState state) {
            mScrubber.showPosition(view.getFirstVisiblePosition());
        }

        @Override
        public void onScrolled(final AbstractAdapterView<?, ?> view, final int displacement) {
            mScrubber.showPosition(view.getFirstVisiblePosition());
        }

        @Override
        public void onScrollStateChanged(
                final AbstractAdapterView<?, ?> view, final ScrollState state) {}
    }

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
        if (mNavigation != null) mNavigation.update(winter);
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
