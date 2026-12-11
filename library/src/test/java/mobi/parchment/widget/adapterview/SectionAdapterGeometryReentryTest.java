// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import androidx.test.core.app.ApplicationProvider;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class SectionAdapterGeometryReentryTest {
    private final FrameLayout mViewport =
            new FrameLayout(ApplicationProvider.getApplicationContext());
    private final SectionAdapter mSections = new SectionAdapter(2, false);
    private final EditingRows mRows = new EditingRows(mSections);

    @Test
    public void countAndFixedSizeCallbacksCanRemoveTheChildDuringUniformSizeDiscovery() {
        for (final Query callback : new Query[] {Query.COUNT, Query.FIXED}) {
            mSections.insertSection(0, mRows);
            mRows.mRemoveAt = callback;
            assertThat(mSections.getFixedItemExtent(mViewport, true)).isZero();
            assertThat(mSections.getSectionCount()).isZero();
        }
    }

    @Test
    public void liveLookupAndSizeCallbacksCanRemoveTheChildDuringAnItemSizeQuery() {
        for (final Query callback : new Query[] {Query.COUNT, Query.ITEM}) {
            mSections.insertSection(0, mRows);
            mRows.mRemoveAt = callback;
            assertThat(mSections.getItemExtent(0, mViewport, true)).isZero();
            assertThat(mSections.getSectionCount()).isZero();
        }
    }

    @Test
    public void generationDiscoveryStopsConsultingTheRetiredChildAfterEachCallback() {
        for (final Query callback : new Query[] {Query.COUNT, Query.GENERATION}) {
            mSections.insertSection(0, mRows);
            final long original = mSections.getItemExtentGeneration(mViewport, true);
            final int fixedBefore = mRows.mFixedReads;
            final int generationBefore = mRows.mGenerations;
            mRows.mRemoveAt = callback;
            assertThat(mSections.getItemExtentGeneration(mViewport, true)).isNotEqualTo(original);
            assertThat(mRows.mFixedReads).isEqualTo(fixedBefore);
            assertThat(mRows.mGenerations)
                    .isEqualTo(generationBefore + (callback == Query.COUNT ? 0 : 1));
            assertThat(mSections.getSectionCount()).isZero();
        }
    }

    private enum Query {
        COUNT,
        FIXED,
        ITEM,
        GENERATION
    }

    private static final class EditingRows extends BaseAdapter
            implements FixedItemExtentProvider, ItemExtentProvider {
        private final SectionAdapter mOwner;
        private Query mRemoveAt;
        private int mFixedReads;
        private int mGenerations;

        EditingRows(final SectionAdapter owner) {
            mOwner = owner;
        }

        private void onQuery(final Query query) {
            if (query != mRemoveAt) return;
            mRemoveAt = null;
            mOwner.removeSection(0);
        }

        @Override
        public int getCount() {
            onQuery(Query.COUNT);
            return 1;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public int getFixedItemExtent(final ViewGroup viewport, final boolean vertical) {
            mFixedReads++;
            onQuery(Query.FIXED);
            return 28;
        }

        @Override
        public int getItemExtent(
                final int position, final ViewGroup viewport, final boolean vertical) {
            onQuery(Query.ITEM);
            return 28;
        }

        @Override
        public long getItemExtentGeneration() {
            mGenerations++;
            onQuery(Query.GENERATION);
            return 1;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            throw new AssertionError("Metadata lookup bound a view");
        }
    }
}
