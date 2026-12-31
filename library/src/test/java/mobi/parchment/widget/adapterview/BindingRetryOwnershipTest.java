// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import android.app.Activity;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.util.function.Consumer;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class BindingRetryOwnershipTest {
    private final FrameLayout mParent =
            new FrameLayout(Robolectric.buildActivity(Activity.class).setup().get());
    private final AdapterViewManager mManager = new AdapterViewManager();
    private final Rows mFirst = new Rows(100);
    private final Rows mNext = new Rows(200);

    @Test
    public void removingTheAdapterDuringTheRetryCountLeavesNoAttachedRow() {
        checkMissingRow(null);
    }

    @Test
    public void anEmptyFinalAdapterOverridesTheIntermediateCount() {
        checkMissingRow(
                new Rows(300) {
                    @Override
                    public int getCount() {
                        return 0;
                    }
                });
    }

    private void checkMissingRow(final Rows last) {
        final Rows intermediate =
                new Rows(200) {
                    @Override
                    public int getCount() {
                        mManager.setAdapter(last);
                        return 2;
                    }
                };
        mManager.setAdapter(mFirst);
        mFirst.mOnId = () -> mManager.setAdapter(intermediate);
        assertThatThrownBy(() -> obtain(1))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("removed position 1");
        assertThat(mManager.attachedCountForTest()).isZero();
        assertRetired(mFirst, 1);
        assertThat(intermediate.mBinds).isZero();
        if (last != null) assertThat(last.mBinds).isZero();
    }

    @Test
    public void releaseCanRebindTheSameViewToAnotherPositionBeforeTheRetry() {
        mManager.setAdapter(mFirst);
        mFirst.mOnMeasure = () -> mManager.setAdapter(mNext);
        mFirst.mOnRelease =
                row -> {
                    mNext.mReuse = row;
                    assertThat(obtain(1)).isSameAs(row);
                };

        final View result = obtain(0);
        assertRetired(mFirst, 1);
        assertThat(result).isNotSameAs(mFirst.mLast);
        assertThat(mManager.attachedCountForTest()).isEqualTo(2);
        assertBinding(result, 0);
        assertBinding(mFirst.mLast, 1);
        mManager.setAdapter(null);
        assertRetired(mNext, 2);
    }

    @Test
    public void theRetryCanReturnTheSameViewWithANewStableId() {
        mManager.setAdapter(mFirst);
        mFirst.mOnId = () -> mManager.setAdapter(mNext);
        mFirst.mOnRelease = row -> mNext.mReuse = row;

        final View result = obtain(1);
        assertRetired(mFirst, 1);
        assertThat(result).isSameAs(mFirst.mLast);
        assertThat(mManager.attachedCountForTest()).isOne();
        assertBinding(result, 1);
        mManager.setAdapter(null);
        assertRetired(mNext, 1);
    }

    private View obtain(final int position) {
        return mManager.getView(mParent, position, 0, 0);
    }

    private void assertBinding(final View row, final int position) {
        assertThat(row.getTag()).isSameAs(mNext);
        assertThat(mManager.boundPosition(row)).isEqualTo(position);
        assertThat(mManager.recordedId(row)).isEqualTo(mNext.getItemId(position));
    }

    private static void assertRetired(final Rows rows, final int count) {
        assertThat(rows.mBinds).isEqualTo(count);
        assertThat(rows.mUnbinds).isEqualTo(count);
        assertThat(rows.mReleases).isEqualTo(count);
    }

    private static class Rows extends BaseAdapter {
        private final long mBase;
        private Runnable mOnId;
        private Runnable mOnMeasure;
        private Consumer<Card> mOnRelease;
        private Card mReuse;
        private Card mLast;
        private int mBinds;
        private int mUnbinds;
        private int mReleases;

        Rows(final long base) {
            mBase = base;
        }

        @Override
        public int getCount() {
            return 2;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public long getItemId(final int position) {
            if (mOnId != null) {
                final Runnable action = mOnId;
                mOnId = null;
                action.run();
            }
            return mBase + position;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            mBinds++;
            mLast = mReuse == null ? new Card(parent.getContext()) : mReuse;
            mReuse = null;
            mLast.setTag(this);
            mLast.forceLayout();
            return mLast;
        }
    }

    private static final class Card extends View implements RowLifecycle {
        private boolean mMeasuring;

        Card(final Context context) {
            super(context);
            setLayoutParams(new ViewGroup.LayoutParams(64, 64));
        }

        @Override
        protected void onMeasure(final int width, final int height) {
            final Rows rows = (Rows) getTag();
            mMeasuring = true;
            try {
                if (rows.mOnMeasure != null) rows.mOnMeasure.run();
                super.onMeasure(width, height);
            } finally {
                mMeasuring = false;
            }
        }

        @Override
        public void onRowUnbound() {
            assertThat(mMeasuring).isFalse();
            ((Rows) getTag()).mUnbinds++;
        }

        @Override
        public void onRowReleased() {
            assertThat(mMeasuring).isFalse();
            final Rows rows = (Rows) getTag();
            rows.mReleases++;
            if (rows.mOnRelease != null) rows.mOnRelease.accept(this);
        }
    }
}
