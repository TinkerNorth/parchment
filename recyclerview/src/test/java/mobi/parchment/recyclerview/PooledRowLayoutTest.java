// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview;

import static org.assertj.core.api.Assertions.assertThat;

import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import androidx.customview.poolingcontainer.PoolingContainer;
import androidx.customview.poolingcontainer.PoolingContainerListener;
import androidx.test.core.app.ApplicationProvider;
import mobi.parchment.widget.adapterview.AdapterViewManager;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class PooledRowLayoutTest {
    private final AdapterViewManager mRecycler = new AdapterViewManager();
    private final FrameLayout mParent =
            new FrameLayout(ApplicationProvider.getApplicationContext());
    private final Rows mRows = new Rows();

    @Test
    public void poolingAwareDescendantsRecognizeTheRowAsTheirContainer() {
        mRecycler.setAdapter(mRows);
        mRecycler.getView(mParent, 0, 0, 0);
        assertThat(PoolingContainer.isWithinPoolingContainer(mRows.mContent)).isTrue();
    }

    @Test
    public void aPooledSubtreeSurvivesTypedReuseAndReleasesOnceWhenTheHostClearsIt() {
        mRecycler.setAdapter(mRows);
        final View row = mRecycler.getView(mParent, 0, 0, 0);
        mRecycler.recycle(row);
        assertThat(mRows.mListener.mReleases).isZero();
        assertThat(mRecycler.getView(mParent, 1, 0, 0)).isSameAs(row);
        mRecycler.recycle(row);
        assertThat(mRows.mListener.mReleases).isZero();
        mRecycler.clearRecycledViews();
        mRecycler.setAdapter(null);
        assertThat(mRows.mListener.mReleases).isOne();
    }

    @Test
    public void aChildRemovedDuringRebindingReceivesReleaseBeforeTheRemainingTree() {
        mRecycler.setAdapter(mRows);
        final PooledRowLayout row = (PooledRowLayout) mRecycler.getView(mParent, 0, 0, 0);
        final View removed = row.getChildAt(0);
        row.removeView(removed);
        assertThat(mRows.mListener.mReleases).isOne();
        mRecycler.setAdapter(null);
        assertThat(mRows.mListener.mReleases).isOne();
    }

    @Test
    public void theApplicationCanObserveAndThenUnregisterChildHierarchyChanges() {
        final PooledRowLayout row = new PooledRowLayout(mParent.getContext());
        final HierarchyListener listener = new HierarchyListener();
        row.setOnHierarchyChangeListener(listener);
        final View child = new View(mParent.getContext());
        final Listener releases = new Listener();
        PoolingContainer.addPoolingContainerListener(child, releases);
        row.addView(child);
        row.removeView(child);
        row.setOnHierarchyChangeListener(null);
        row.addView(child);
        row.removeView(child);
        assertThat(releases.mReleases).isEqualTo(2);
        assertThat(listener.mAdds).isOne();
        assertThat(listener.mRemoves).isOne();
    }

    private static final class HierarchyListener implements ViewGroup.OnHierarchyChangeListener {
        private int mAdds;
        private int mRemoves;

        @Override
        public void onChildViewAdded(final View parent, final View child) {
            mAdds++;
        }

        @Override
        public void onChildViewRemoved(final View parent, final View child) {
            mRemoves++;
        }
    }

    private static final class Listener implements PoolingContainerListener {
        private int mReleases;

        @Override
        public void onRelease() {
            mReleases++;
        }
    }

    private static final class Rows extends BaseAdapter {
        private final Listener mListener = new Listener();
        private View mContent;

        @Override
        public int getCount() {
            return 2;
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
        public View getView(final int position, final View convert, final ViewGroup parent) {
            if (convert != null) return convert;
            final PooledRowLayout row = new PooledRowLayout(parent.getContext());
            final FrameLayout wrapper = new FrameLayout(parent.getContext());
            mContent = new View(parent.getContext());
            PoolingContainer.addPoolingContainerListener(mContent, mListener);
            wrapper.addView(mContent);
            row.addView(wrapper);
            return row;
        }
    }
}
