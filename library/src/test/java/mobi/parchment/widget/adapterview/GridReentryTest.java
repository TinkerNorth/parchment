// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static android.view.View.LAYOUT_DIRECTION_LTR;
import static android.view.View.LAYOUT_DIRECTION_RTL;
import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.content.pm.ApplicationInfo;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridview.GridView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class GridReentryTest {
    private final Activity mActivity = Robolectric.buildActivity(Activity.class).setup().get();
    private final Cards mOriginal = new Cards(6);
    private GridView<Cards> mGrid;

    @Before
    public void mount() {
        mActivity.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        mGrid =
                View.inflate(mActivity, R.layout.settle_grid_start_within_content, null)
                        .findViewById(R.id.settle_grid);
        mGrid.setLayoutDirection(LAYOUT_DIRECTION_RTL);
        mGrid.setFixedLaneCount(2);
        mGrid.setAdapter(mOriginal);
        mActivity.setContentView(mGrid);
    }

    @Test
    public void shrinkingDuringTheSecondBindAlsoUnbindsTheFirstMember() {
        final List<Card> stale = mOriginal.mBinds;
        mOriginal.mSecondBind =
                () -> {
                    mOriginal.mBinds = new ArrayList<>();
                    mOriginal.mCount = 1;
                    mOriginal.notifyDataSetChanged();
                };
        layout();
        assertThat(stale).hasSize(2);
        assertThat(stale.get(1).mMeasures).isZero();
        assertRetired(stale, 0);
        assertCurrent(mOriginal, 125);
    }

    @Test
    public void replacingDuringTheSecondBindNeverRetriesThatPositionOnTheShortAdapter() {
        final Cards next = new Cards(1);
        mOriginal.mSecondBind = () -> mGrid.setAdapter(next);
        layout();
        assertThat(mOriginal.mBinds).hasSize(2);
        assertRetired(mOriginal.mBinds, 0);
        assertCurrent(next, 125);
    }

    @Test
    public void replacingDuringTheSecondAttachedMeasureRemovesBothSpanningMembers() {
        mGrid.setFixedLaneCount(3);
        mGrid.setSpanSizeLookup((position, lanes) -> position % 2 + 1);
        final Cards next = new Cards(3);
        mOriginal.mSecondMeasure = () -> mGrid.setAdapter(next);
        layout();
        assertThat(mOriginal.mBinds).hasSize(2);
        for (final Card card : mOriginal.mBinds) {
            assertThat(card.mAttaches).isOne();
            assertThat(card.mMeasures).isOne();
        }
        assertRetired(mOriginal.mBinds, 0);
        assertCurrent(next, 80, 170, 80);
        assertThat(next.mBinds.get(2).getTop()).isEqualTo(130);
    }

    @Test
    public void changingDirectionDuringTheSecondBindNeverPlacesAnUnmeasuredFirstCard() {
        mOriginal.mSecondBind = () -> mGrid.setLayoutDirection(LAYOUT_DIRECTION_LTR);
        layout();
        mGrid.requestLayout();
        layout();
        assertThat(mGrid.getChildCount()).isEqualTo(4);
        for (int position = 0; position < 4; position++) {
            final View child = mGrid.sceneLayout().getViewForPosition(position);
            assertThat(child.getTop()).isEqualTo(position / 2 * 106);
            assertThat(child.getHeight()).isEqualTo(96);
            assertThat(child.getLayoutDirection()).isEqualTo(LAYOUT_DIRECTION_LTR);
        }
        for (final Card card : mOriginal.mBinds) assertThat(card.mEmptyLayouts).isZero();
    }

    @Test
    public void replacingDuringSelectionStopsBeforePlacingTheStaleCard() {
        final Cards next = new Cards(1);
        mOriginal.mSecondSelection = () -> mGrid.setAdapter(next);
        layout();
        assertThat(mOriginal.mBinds).hasSize(2);
        assertRetired(mOriginal.mBinds.subList(0, 1), 1);
        assertRetired(mOriginal.mBinds.subList(1, 2), 0);
        assertCurrent(next, 125);
    }

    @Test
    public void replacingDuringRetainedRtlMeasurementStopsBeforeTheThirdMember() {
        mGrid.setFixedLaneCount(3);
        mGrid.setLayoutDirection(LAYOUT_DIRECTION_LTR);
        layout();
        assertThat(mOriginal.mBinds).hasSize(6);
        final Cards next = new Cards(1);
        mOriginal.mSecondMeasure = () -> mGrid.setAdapter(next);
        mGrid.setLayoutDirection(LAYOUT_DIRECTION_RTL);
        layout();
        assertThat(mOriginal.mBinds.get(1).mMeasures).isEqualTo(2);
        assertThat(mOriginal.mBinds.get(2).mMeasures).isOne();
        assertRetired(mOriginal.mBinds, 1);
        assertCurrent(next, 80);
    }

    private void layout() {
        mGrid.measure(
                View.MeasureSpec.makeMeasureSpec(260, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(180, View.MeasureSpec.EXACTLY));
        mGrid.layout(0, 0, 260, 180);
    }

    private void assertRetired(final List<Card> stale, final int previousLayouts) {
        final AdapterViewManager recycler = mGrid.sceneLayout().getAdapterViewManager();
        for (final Card card : stale) {
            assertThat(card.getParent()).isNull();
            assertThat(card.isAttachedToWindow()).isFalse();
            assertThat(recycler.isAttached(card)).isFalse();
            assertThat(recycler.isInViewport(card)).isFalse();
            assertThat(card.mDetaches).isEqualTo(card.mAttaches);
            assertThat(card.mLayouts).isEqualTo(previousLayouts);
            assertThat(card.mUnbinds).isOne();
        }
        // A data refresh can keep an unbound card in typed scrap until the pool is cleared.
        recycler.clearRecycledViews();
        for (final Card card : stale) assertThat(card.mReleases).isOne();
    }

    private void assertCurrent(final Cards current, final int... widths) {
        assertThat(mGrid.getAdapter()).isSameAs(current);
        mGrid.requestLayout();
        layout();
        assertThat(current.mBinds).hasSize(widths.length);
        assertThat(mGrid.getChildCount()).isEqualTo(widths.length);
        final AdapterViewManager recycler = mGrid.sceneLayout().getAdapterViewManager();
        assertThat(recycler.viewportCount()).isEqualTo(widths.length);
        for (int position = 0; position < widths.length; position++) {
            final Card card = current.mBinds.get(position);
            assertThat(mGrid.sceneLayout().getViewForPosition(position)).isSameAs(card);
            assertThat(mGrid.getPositionForView(card)).isEqualTo(position);
            assertThat(card.getParent()).isSameAs(mGrid);
            assertThat(card.isAttachedToWindow()).isTrue();
            assertThat(card.mAttaches).isOne();
            assertThat(card.mMeasures).isOne();
            assertThat(card.getLayoutDirection()).isEqualTo(LAYOUT_DIRECTION_RTL);
            assertThat(card.getWidth()).isEqualTo(widths[position]);
            assertThat(card.getHeight()).isEqualTo(120);
        }
    }

    private static final class Cards extends BaseAdapter {
        private int mCount;
        private List<Card> mBinds = new ArrayList<>();
        private Runnable mSecondBind;
        private Runnable mSecondMeasure;
        private Runnable mSecondSelection;

        Cards(final int count) {
            mCount = count;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Integer getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            assertThat(position).isBetween(0, mCount - 1);
            final Card card = new Card(parent, position == 1 ? this : null);
            mBinds.add(card);
            if (position == 1 && mSecondBind != null) mSecondBind.run();
            return card;
        }
    }

    private static final class Card extends View implements RowLifecycle {
        private final Cards mSecond;
        private int mAttaches;
        private int mDetaches;
        private int mMeasures;
        private int mLayouts;
        private int mEmptyLayouts;
        private int mUnbinds;
        private int mReleases;

        Card(final ViewGroup parent, final Cards second) {
            super(parent.getContext());
            mSecond = second;
            setLayoutParams(new ViewGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        }

        @Override
        protected void onMeasure(final int width, final int height) {
            mMeasures++;
            final int desired = getLayoutDirection() == LAYOUT_DIRECTION_RTL ? 120 : 96;
            setMeasuredDimension(MeasureSpec.getSize(width), resolveSize(desired, height));
            if (mSecond != null && mSecond.mSecondMeasure != null) {
                assertThat(isAttachedToWindow()).isTrue();
                assertThat(getLayoutDirection()).isEqualTo(LAYOUT_DIRECTION_RTL);
                mSecond.mSecondMeasure.run();
            }
        }

        @Override
        public void setSelected(final boolean selected) {
            super.setSelected(selected);
            if (mSecond != null && mSecond.mSecondSelection != null && getParent() != null) {
                mSecond.mSecondSelection.run();
            }
        }

        @Override
        protected void onLayout(
                final boolean changed,
                final int left,
                final int top,
                final int right,
                final int bottom) {
            mLayouts++;
            if (getMeasuredHeight() == 0) mEmptyLayouts++;
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            mAttaches++;
        }

        @Override
        protected void onDetachedFromWindow() {
            mDetaches++;
            super.onDetachedFromWindow();
        }

        @Override
        public void onRowUnbound() {
            assertThat(getParent()).isNull();
            mUnbinds++;
        }

        @Override
        public void onRowReleased() {
            assertThat(getParent()).isNull();
            mReleases++;
        }
    }
}
