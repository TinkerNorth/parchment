// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview;

import static mobi.parchment.recyclerview.PatternLayoutTestFixture.Captions;
import static mobi.parchment.recyclerview.PatternLayoutTestFixture.GridLookup;
import static mobi.parchment.recyclerview.PatternLayoutTestFixture.Holder;
import static mobi.parchment.recyclerview.PatternLayoutTestFixture.ItemState;
import static mobi.parchment.recyclerview.PatternLayoutTestFixture.RecordingLookup;
import static mobi.parchment.recyclerview.PatternLayoutTestFixture.Registry;
import static mobi.parchment.recyclerview.PatternLayoutTestFixture.Rows;
import static mobi.parchment.recyclerview.PatternLayoutTestFixture.StableRows;
import static mobi.parchment.recyclerview.PatternLayoutTestFixture.manager;
import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.RecyclerView;
import java.util.concurrent.TimeUnit;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayoutLookup;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowLooper;

@RunWith(RobolectricTestRunner.class)
public final class PatternLayoutManagerSectionsTest {
    private final PatternLayoutTestFixture mF = new PatternLayoutTestFixture();

    @Test
    public void concatSectionsKeepLocalTypesAndBindingsWhenAnInsertShiftsTheirTiles() {
        mF.mRows.mCount = 1;
        final Captions captions = new Captions();
        mF.mLayout = manager(false);
        mF.mount(false, new ConcatAdapter(mF.mRows, captions));
        mF.assertCaption(1, 0);
        mF.assertBounds(1, 5, 55, 53, 103);
        mF.assertCaption(2, 1);

        mF.mRows.mCount++;
        mF.mRows.notifyItemInserted(1);
        mF.layout(false);
        assertThat(mF.mView.findViewHolderForAdapterPosition(1)).isInstanceOf(Holder.class);
        mF.assertCaption(2, 0);
        mF.assertBounds(2, 57, 3, 261, 103);

        mF.mView.scrollBy(5000, 0);
        mF.mView.scrollBy(-5000, 0);
        mF.mRows.mCount--;
        mF.mRows.notifyItemRemoved(1);
        mF.layout(false);
        assertThat(mF.mView.findViewHolderForAdapterPosition(0)).isInstanceOf(Holder.class);
        mF.assertCaption(1, 0);
        mF.assertBounds(1, 5, 55, 53, 103);
        mF.assertCaption(2, 1);
    }

    @Test
    public void sectionRowsGridAndFallbackOwnTheHolderBoundsAndAccessibilityLines() {
        mF.mRows.mCount = 1;
        final Captions captions = new Captions();
        final Rows mosaic = new Rows();
        mosaic.mCount = 3;
        final ConcatAdapter collection = new ConcatAdapter(mF.mRows, captions, mosaic);
        mF.mLayout = manager(true);
        final RecordingLookup lookup = new RecordingLookup(null);
        lookup.mLayouts.put(mF.mRows, SectionLayout.rows());
        lookup.mLayouts.put(captions, SectionLayout.grid(2));
        mF.mLayout.setSectionLayoutLookup(lookup);
        mF.mount(true, collection);
        mF.assertBounds(0, 5, 3, 105, 103);
        mF.assertBounds(1, 5, 107, 53, 155);
        mF.assertBounds(2, 57, 107, 105, 155);
        mF.assertCaption(1, 0);
        assertThat(mF.mLayout.getRowCountForAccessibility(null, new ItemState(12))).isEqualTo(8);
        final int resolved = lookup.mCalls.size();
        mF.mView.scrollBy(0, 45);
        mF.mView.scrollBy(0, -45);
        assertThat(lookup.mCalls).hasSize(resolved);
        assertThat(lookup.mCalls).contains(mF.mRows, captions, mosaic);
        mF.mLayout.scrollToPosition(9);
        mF.layout(true);
        assertThat(mF.mLayout.findViewByPosition(9).getWidth()).isEqualTo(48);

        mF.mLayout.setPatternChapterStarts(1);
        mF.mLayout.setSectionLayoutLookup(null);
        mF.mView.scrollToPosition(0);
        mF.layout(true);
        mF.assertBounds(0, 5, 3, 53, 51);
        mF.assertBounds(1, 5, 55, 53, 103);
    }

    @Test
    public void replacingTheLookupInsideItsFirstCallUsesTheReplacementForThisLayout() {
        verifyChangedLookup(new GridLookup(2));
        mF.assertBounds(0, 5, 3, 53, 51);
        mF.assertBounds(1, 57, 3, 105, 51);
    }

    @Test
    public void clearingTheLookupInsideItsFirstCallResumesTheManualChapterStarts() {
        verifyChangedLookup(null);
        mF.assertBounds(0, 5, 3, 53, 51);
        mF.assertBounds(1, 5, 55, 53, 103);
    }

    @Test
    public void clearingTheLookupFromAChildCountSkipsAllOldLookupsInNestedPrefetch() {
        final ClearingRows lead = new ClearingRows();
        mF.mRows.mCount = 2;
        mF.mLayout = manager(true);
        mF.mLayout.setPatternChapterStarts(1);
        final ConcatAdapter collection = new ConcatAdapter(lead, mF.mRows);
        mF.mount(true, collection);
        final RecordingLookup old = new RecordingLookup(SectionLayout.rows());
        mF.mLayout.setSectionLayoutLookup(old);
        lead.mManager = mF.mLayout;
        final Registry initial = new Registry();
        mF.mLayout.collectInitialPrefetchPositions(collection.getItemCount(), initial);
        assertThat(old.mCalls).isEmpty();
        assertThat(initial.mPositions).containsExactly(0);
        mF.layout(true);
        mF.assertBounds(1, 5, 55, 53, 103);
    }

    @Test
    public void repeatedlyReplacingTheLookupStopsAfterTwoReadsAndRetriesAtTheNextLayout() {
        mF.mRows.mCount = 2;
        final Rows tail = new Rows();
        tail.mCount = 5;
        mF.mLayout = manager(true);
        mF.mount(true, new ConcatAdapter(mF.mRows, tail));
        final ShadowLooper main = shadowOf(Looper.getMainLooper());
        main.idleFor(100, TimeUnit.MILLISECONDS);
        final RefreshingLookup lookup = new RefreshingLookup(mF.mLayout);
        mF.mLayout.setSectionLayoutLookup(lookup);
        for (int task = 0; task < 30 && lookup.mCalls == 0; task++) main.runOneTask();
        assertThat(lookup.mCalls).isEqualTo(2);
        final int width =
                mF.mView.getWidth() - mF.mView.getPaddingLeft() - mF.mView.getPaddingRight();
        assertThat(mF.mLayout.findViewByPosition(0).getWidth()).isLessThan(width);
        lookup.mChanging = false;
        main.idleFor(100, TimeUnit.MILLISECONDS);
        assertThat(mF.mLayout.findViewByPosition(0).getWidth()).isEqualTo(width);
    }

    @Test
    public void removingTheAdapterDuringNestedPrefetchRegistersNoPositions() {
        mF.mLayout = manager(true);
        mF.mount(true);
        final Registry initial = new Registry();
        mF.mLayout.setSectionLayoutLookup(new RemovingAdapter(mF.mView));
        mF.mLayout.collectInitialPrefetchPositions(mF.mRows.getItemCount(), initial);
        assertThat(mF.mView.getAdapter()).isNull();
        assertThat(initial.mPositions).isEmpty();
    }

    @Test
    public void sameSizeChildReplacementRefreshesPrefetchWithoutChangingAttachedGeometry() {
        final Rows first = new Rows();
        first.mCount = 2;
        final Rows replacement = new Rows();
        replacement.mCount = 2;
        mF.mRows.mCount = 10;
        final ConcatAdapter collection = new ConcatAdapter(first, mF.mRows);
        mF.mLayout = manager(true);
        final RecordingLookup lookup = new RecordingLookup(SectionLayout.rows());
        lookup.mLayouts.put(replacement, SectionLayout.grid(2));
        mF.mLayout.setSectionLayoutLookup(lookup);
        mF.mount(true, collection);
        mF.assertBounds(0, 5, 3, 105, 103);
        collection.removeAdapter(first);
        collection.addAdapter(0, replacement);
        final Registry adjacent = new Registry();
        mF.mLayout.collectAdjacentPrefetchPositions(0, 1, new ItemState(12), adjacent);
        assertThat(adjacent.mPositions).isEmpty();
        final Registry initial = new Registry();
        mF.mLayout.collectInitialPrefetchPositions(12, initial);
        assertThat(initial.mPositions).containsExactly(0, 1);
        assertThat(mF.mLayout.getColumnCountForAccessibility(null, new ItemState(12))).isEqualTo(1);
        mF.layout(true);
        assertThat(mF.mLayout.getColumnCountForAccessibility(null, new ItemState(12))).isEqualTo(2);
        mF.mLayout.scrollToPosition(0);
        mF.layout(true);
        mF.assertBounds(0, 5, 3, 53, 51);
        mF.assertBounds(1, 57, 3, 105, 51);
        mF.mView.setAdapter(mF.mRows);
        mF.layout(true);
        mF.assertBounds(0, 5, 3, 105, 103);
    }

    @Test
    public void movedConcatSectionPreservesItsLocalAnchorAndPixelOffset() {
        final Rows lead = new Rows();
        lead.mCount = 6;
        final Rows album = new Rows();
        album.mCount = 20;
        final Rows tail = new Rows();
        tail.mCount = 10;
        final ConcatAdapter collection = new ConcatAdapter(lead, album, tail);
        mF.mLayout = manager(true);
        mF.mLayout.setSectionLayoutLookup(new GridLookup(2));
        mF.mount(true, collection);
        mF.mLayout.scrollToPosition(10);
        mF.layout(true);
        mF.mView.scrollBy(0, 11);
        mF.assertBounds(10, 5, -8, 53, 40);
        collection.removeAdapter(album);
        collection.addAdapter(album);
        mF.layout(true);
        mF.assertBounds(20, 5, -8, 53, 40);
        assertThat(mF.mView.findViewHolderForAdapterPosition(20).getBindingAdapter())
                .isSameAs(album);
        lead.mCount++;
        lead.notifyItemInserted(0);
        mF.layout(212, 212);
        mF.assertBounds(21, 5, -8, 103, 90);
        assertThat(mF.mView.findViewHolderForAdapterPosition(21).getBindingAdapterPosition())
                .isEqualTo(4);
    }

    @Test
    public void aFullChildRefreshRestoresItsStableIdAndReapplyingALookupReplacesItsRules() {
        final StableRows photos = new StableRows();
        final GridLookup lookup = new GridLookup(2);
        mF.mLayout = manager(true);
        mF.mLayout.setSectionLayoutLookup(lookup);
        mF.mount(true, photos);
        mF.mLayout.scrollToPosition(12);
        mF.layout(true);
        mF.mView.scrollBy(0, 11);
        mF.assertBounds(12, 5, -8, 53, 40);
        photos.mLeading = 2;
        photos.notifyDataSetChanged();
        mF.layout(true);
        mF.assertBounds(14, 5, -8, 53, 40);
        assertThat(mF.mView.findViewHolderForAdapterPosition(14).getItemId()).isEqualTo(12);
        lookup.mLanes = 1;
        photos.notifyItemChanged(14);
        final Registry registry = new Registry();
        mF.mLayout.collectInitialPrefetchPositions(photos.getItemCount(), registry);
        assertThat(registry.mPositions).containsExactly(14, 15);
        mF.layout(true);
        mF.assertBounds(14, 5, -8, 53, 40);
        mF.mLayout.setSectionLayoutLookup(lookup);
        mF.layout(true);
        mF.assertBounds(14, 5, -8, 105, 92);
    }

    private void verifyChangedLookup(final SectionLayoutLookup<RecyclerView.Adapter<?>> next) {
        mF.mRows.mCount = 2;
        final Rows tail = new Rows();
        tail.mCount = 5;
        mF.mLayout = manager(true);
        mF.mLayout.setPatternChapterStarts(1);
        final ReplacingLookup old = new ReplacingLookup(mF.mLayout, next);
        mF.mLayout.setSectionLayoutLookup(old);
        mF.mount(true, new ConcatAdapter(mF.mRows, tail));
        assertThat(old.mCalls).isEqualTo(1);
    }

    private static final class ClearingRows extends Rows {
        PatternLayoutManager mManager;

        @Override
        public int getItemCount() {
            if (mManager != null) {
                mManager.setSectionLayoutLookup(null);
                mManager = null;
            }
            return super.getItemCount();
        }
    }

    private static final class RemovingAdapter
            implements SectionLayoutLookup<RecyclerView.Adapter<?>> {
        private final RecyclerView mView;

        RemovingAdapter(final RecyclerView view) {
            mView = view;
        }

        @Override
        public SectionLayout layoutFor(final RecyclerView.Adapter<?> child) {
            mView.setAdapter(null);
            return SectionLayout.rows();
        }
    }

    private static final class RefreshingLookup
            implements SectionLayoutLookup<RecyclerView.Adapter<?>> {
        final PatternLayoutManager mManager;
        int mCalls;
        boolean mChanging = true;

        RefreshingLookup(final PatternLayoutManager manager) {
            mManager = manager;
        }

        @Override
        public SectionLayout layoutFor(final RecyclerView.Adapter<?> child) {
            mCalls++;
            if (mChanging) mManager.setSectionLayoutLookup(this);
            return SectionLayout.rows();
        }
    }

    private static final class ReplacingLookup
            implements SectionLayoutLookup<RecyclerView.Adapter<?>> {
        private final PatternLayoutManager mManager;
        private final SectionLayoutLookup<RecyclerView.Adapter<?>> mNext;
        private int mCalls;

        ReplacingLookup(
                final PatternLayoutManager manager,
                final SectionLayoutLookup<RecyclerView.Adapter<?>> next) {
            mManager = manager;
            mNext = next;
        }

        @Override
        public SectionLayout layoutFor(final RecyclerView.Adapter<?> child) {
            if (++mCalls == 1) mManager.setSectionLayoutLookup(mNext);
            return SectionLayout.rows();
        }
    }
}
