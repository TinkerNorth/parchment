// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo.CollectionInfo;
import android.widget.Adapter;
import android.widget.FrameLayout;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayoutLookup;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class SectionPatternLayoutManagerTest {
    private GridPatternView<Adapter> mGrid;
    private final Photos mLead = new Photos(1, 0);
    private final Photos mGallery = new Photos(3, 100);
    private final Photos mTail = new Photos(2, 200);
    private final Photos mEmpty = new Photos(0, 300);
    private final SectionAdapter mSections = new SectionAdapter(5, true);
    private final Layouts mLayouts = new Layouts(mLead, mGallery);

    @Before
    public void setUp() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        final View inflated = View.inflate(activity, R.layout.vertical_section_pattern, null);
        mGrid = inflated.findViewById(R.id.section_pattern);
        root.addView(mGrid);
        mGrid.add(
                Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 1, 1),
                        new GridPatternItemDefinition(1, 1, 1, 1)));
        mSections.insertSection(0, mLead);
        mSections.insertSection(1, mEmpty);
        mSections.insertSection(2, mGallery);
        mSections.insertSection(3, mTail);
        mGrid.setAdapter(mSections);
        mGrid.setSectionLayoutLookup(mLayouts);
    }

    @Test
    public void eachChildRestartsItsOwnPatternAndEmptyChildrenDoNotEnterTheLookup() {
        layout(120, 540);
        tile(0, 0, 0, 120, 120);
        tile(1, 0, 120, 60, 60);
        tile(2, 60, 120, 60, 60);
        tile(3, 0, 180, 60, 60);
        tile(4, 0, 240, 60, 60);
        tile(5, 60, 300, 60, 60);
        assertThat(mLayouts.mVisited).containsExactly(mLead, mGallery, mTail);
        final CollectionInfo collection = mGrid.createAccessibilityNodeInfo().getCollectionInfo();
        assertThat(collection.getRowCount()).isEqualTo(5);
        assertThat(collection.getColumnCount()).isEqualTo(2);
        assertThat(mSections.getSectionCount()).isEqualTo(4);
        assertThat(mSections.getSectionAdapter(1)).isSameAs(mEmpty);
    }

    @Test
    public void aRecreatedSectionKeepsItsLayoutByKeyWhenItsIndexAndChildObjectChange() {
        final SectionAdapter named =
                new SectionAdapter(
                        3, SectionAdapter.StableIdMode.SHARED, SectionAdapter.ViewTypeMode.SHARED);
        named.insertSection(0, mLead, 7);
        named.insertSection(1, mGallery, 19);
        named.insertSection(2, mEmpty);
        mGrid.setAdapter(named);
        mGrid.setSectionLayoutLookup(new KeyedLayouts(named));
        layout(120, 540);
        tile(1, 0, 120, 60, 60);
        tile(2, 60, 120, 60, 60);
        final long oldId = named.getItemId(1);
        named.removeSection(1);
        final Photos replacement = new Photos(3, 100);
        named.insertSection(0, replacement, 19);
        layout(120, 540);
        host().scrollForInput(540);
        tile(0, 0, 0, 60, 60);
        tile(1, 60, 0, 60, 60);
        tile(3, 0, 120, 120, 120);
        assertThat(named.getItemId(0)).isEqualTo(oldId);
        assertThat(named.getSectionKey(mGallery)).isEqualTo(SectionAdapter.NO_SECTION_KEY);
        assertThat(named.getSectionKey(replacement)).isEqualTo(19);
        assertThat(named.getSectionKey(mEmpty)).isEqualTo(SectionAdapter.NO_SECTION_KEY);
    }

    private static final class KeyedLayouts implements SectionLayoutLookup<Adapter> {
        private final SectionAdapter mSections;
        private final SectionLayout mRows = SectionLayout.rows();
        private final SectionLayout mPairs = SectionLayout.grid(2);

        KeyedLayouts(final SectionAdapter sections) {
            mSections = sections;
        }

        @Override
        public SectionLayout layoutFor(final Adapter child) {
            return mSections.getSectionKey(child) == 19 ? mPairs : mRows;
        }
    }

    @Test
    public void sameTotalFullRefreshMovesASectionBoundaryAndRecomputesOccupiedRows() {
        layout(120, 540);
        mLead.mCount = 2;
        mGallery.mCount = 2;
        mSections.notifyDataSetChanged();
        layout(120, 540);
        tile(1, 0, 120, 120, 120);
        tile(2, 0, 240, 60, 60);
        tile(3, 60, 240, 60, 60);
        tile(4, 0, 300, 60, 60);
    }

    @Test
    public void layoutLookupCanBeRefreshedInPlaceAndClearedToResumeManualChapterStarts() {
        mGrid.setPatternChapterStarts(1);
        layout(120, 540);
        mLayouts.mLanes = 3;
        mGrid.setSectionLayoutLookup(mLayouts);
        layout(120, 540);
        tile(3, 80, 120, 40, 40);
        mGrid.setSectionLayoutLookup(null);
        layout(120, 540);
        tile(0, 0, 0, 60, 60);
        tile(1, 0, 60, 60, 60);
        tile(2, 60, 120, 60, 60);
    }

    @Test
    public void ordinaryAdapterIsOneSectionAndReplacingItDuringLookupUsesTheNewAdapter() {
        mGrid.setAdapter(mTail);
        mGrid.setSectionLayoutLookup(new ReplacingLayouts(mGrid, mGallery));
        layout(120, 540);
        assertThat(mGrid.getAdapter()).isSameAs(mGallery);
        tile(0, 0, 0, 40, 40);
        tile(2, 80, 0, 40, 40);
    }

    @Test
    public void childRemovedByItsCountCallbackNeverReachesTheLayoutLookup() {
        mSections.removeSection(1);
        final RemovingPhoto removed = new RemovingPhoto(mSections);
        mSections.insertSection(1, removed);
        final ArmRemoval lookup = new ArmRemoval(mLead, removed);
        mGrid.setSectionLayoutLookup(lookup);
        layout(120, 540);
        assertThat(lookup.mVisited).containsExactly(mLead, mLead, mGallery, mTail);
        tile(1, 0, 120, 120, 120);
    }

    @Test
    public void sameCountRefreshDuringLookupDiscardsThePreviousLayout() {
        mGrid.setAdapter(mGallery);
        mGrid.setSectionLayoutLookup(new RefreshingLayouts(mGallery, 1));
        layout(120, 540);
        tile(1, 60, 0, 60, 60);
    }

    @Test
    public void changingTheLookupDuringResolutionStopsTheOldLookupBeforeTheNextChild() {
        final SwitchingLayouts previous = new SwitchingLayouts(mGrid, mLayouts);
        mGrid.setSectionLayoutLookup(previous);
        layout(120, 540);
        layout(120, 540);
        assertThat(previous.mVisited).containsExactly(mLead);
        assertThat(mLayouts.mVisited).containsExactly(mLead, mGallery, mTail);
        tile(2, 60, 120, 60, 60);
    }

    @Test
    public void clearingTheLookupDuringResolutionResumesManualChapters() {
        mGrid.setPatternChapterStarts(1);
        final SwitchingLayouts previous = new SwitchingLayouts(mGrid, null);
        mGrid.setSectionLayoutLookup(previous);
        layout(120, 540);
        layout(120, 540);
        assertThat(previous.mVisited).containsExactly(mLead);
        tile(2, 60, 120, 60, 60);
    }

    @Test
    public void repeatedEditsUseTheUpdatedCountUntilTheLayoutCanSettle() {
        mGrid.setAdapter(mGallery);
        final RefreshingLayouts lookup = new RefreshingLayouts(mGallery, 2);
        mGrid.setSectionLayoutLookup(lookup);
        layout(120, 540);
        assertThat(lookup.mRemaining).isZero();
        tile(4, 0, 240, 60, 60);
        layout(120, 540);
        tile(4, 0, 120, 60, 60);
    }

    @Test
    public void repeatedEditsResolveWithoutAnotherExternalLayout() {
        mGrid.setLayoutParams(new FrameLayout.LayoutParams(120, 540));
        mGrid.setAdapter(mGallery);
        final Duration settle = Duration.ofMillis(150);
        shadowOf(Looper.getMainLooper()).idleFor(settle);
        tile(2, 0, 60, 60, 60);

        final RefreshingLayouts lookup = new RefreshingLayouts(mGallery, 2);
        mGrid.setSectionLayoutLookup(lookup);
        // A forced layout here would hide a missing retry.
        shadowOf(Looper.getMainLooper()).idleFor(settle);
        assertThat(lookup.mRemaining).isZero();
        tile(4, 0, 120, 60, 60);
    }

    @Test
    public void fillingAnEmptySectionAsThePreviousOneResolvesKeepsEveryTile() {
        mGrid.setSectionLayoutLookup(new FillingEmpty(mEmpty, mLayouts));
        layout(120, 540);
        tile(0, 0, 0, 120, 120);
        tile(1, 0, 120, 120, 120);
        tile(2, 0, 240, 60, 60);
        tile(3, 60, 240, 60, 60);
        tile(4, 0, 300, 60, 60);
        tile(5, 0, 360, 60, 60);
        tile(6, 60, 420, 60, 60);
        final CollectionInfo collection = mGrid.createAccessibilityNodeInfo().getCollectionInfo();
        assertThat(collection.getRowCount()).isEqualTo(6);
    }

    @Test
    public void removingAnEmptyChildDuringLookupDoesNotChangeLaterChildren() {
        mGrid.setSectionLayoutLookup(new RemovingEmpty(mSections, mLayouts));
        layout(120, 540);
        tile(1, 0, 120, 60, 60);
        tile(4, 0, 240, 60, 60);
        assertThat(mLayouts.mVisited).containsExactly(mLead, mGallery, mTail);
    }

    @Test
    public void deepJumpAndResizeDoNotRepeatSectionLookupOrBindTheInterveningTiles() {
        mGallery.mCount = 100000;
        mSections.notifyDataSetChanged();
        layout(120, 140);
        final int calls = mLayouts.mVisited.size();
        mGallery.notifyItemRangeChanged(2, 1, null);
        mGallery.mBinds = 0;
        host().scrollForInput(-1500120);
        tile(50001, 0, 0, 60, 60);
        assertThat(mGallery.mBinds).isLessThan(10);
        layout(180, 140);
        mGrid.createAccessibilityNodeInfo();
        assertThat(mLayouts.mVisited).hasSize(calls);
    }

    @Test
    public void stableFocusedPhotoSurvivesAnEarlierSectionGrowingAndDisappearing() {
        mGrid.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        layout(120, 180);
        host().scrollForInput(-160);
        final View photo = host().sceneLayout().getViewForPosition(3);
        photo.setFocusableInTouchMode(true);
        assertThat(photo.requestFocus()).isTrue();
        final int top = photo.getTop();
        mLead.mCount++;
        mLead.notifyItemRangeInserted(1, 1);
        layout(120, 180);
        assertThat(mGrid.getPositionForView(mGrid.findFocus())).isEqualTo(4);
        assertThat(mGrid.findFocus().getTop()).isEqualTo(top);
        mSections.removeSection(0);
        layout(120, 180);
        assertThat(mGrid.getPositionForView(mGrid.findFocus())).isEqualTo(2);
        assertThat(mGrid.findFocus().getTop()).isEqualTo(top);
    }

    private void tile(
            final int position, final int x, final int y, final int width, final int height) {
        final View item = host().sceneLayout().getViewForPosition(position);
        assertThat(item).as("item %s", position).isNotNull();
        assertThat(item.getLeft()).isEqualTo(x);
        assertThat(item.getTop()).isEqualTo(y);
        assertThat(item.getWidth()).isEqualTo(width);
        assertThat(item.getHeight()).isEqualTo(height);
        assertThat(item.getMeasuredWidth()).isEqualTo(width);
        assertThat(item.getMeasuredHeight()).isEqualTo(height);
    }

    private void layout(final int width, final int height) {
        mGrid.forceLayout();
        mGrid.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        mGrid.layout(0, 0, width, height);
    }

    private AbstractAdapterView<?, ?> host() {
        return mGrid;
    }

    private static final class Layouts implements SectionLayoutLookup<Adapter> {
        final Adapter mLead;
        final Adapter mGallery;
        final List<Adapter> mVisited = new ArrayList<>();
        int mLanes = 2;

        Layouts(final Adapter lead, final Adapter gallery) {
            mLead = lead;
            mGallery = gallery;
        }

        @Override
        public SectionLayout layoutFor(final Adapter child) {
            mVisited.add(child);
            if (child == mLead) return SectionLayout.rows();
            if (child == mGallery) return SectionLayout.grid(mLanes);
            return null;
        }
    }

    private static final class FillingEmpty implements SectionLayoutLookup<Adapter> {
        private final Photos mEmpty;
        private final Layouts mLayouts;

        FillingEmpty(final Photos empty, final Layouts layouts) {
            mEmpty = empty;
            mLayouts = layouts;
        }

        @Override
        public SectionLayout layoutFor(final Adapter child) {
            if (child == mLayouts.mLead && mEmpty.mCount == 0) {
                mEmpty.mCount = 1;
                mEmpty.notifyItemRangeInserted(0, 1);
            }
            if (child == mEmpty) return SectionLayout.rows();
            return mLayouts.layoutFor(child);
        }
    }

    private static final class RemovingEmpty implements SectionLayoutLookup<Adapter> {
        private final SectionAdapter mSections;
        private final Layouts mLayouts;

        RemovingEmpty(final SectionAdapter sections, final Layouts layouts) {
            mSections = sections;
            mLayouts = layouts;
        }

        @Override
        public SectionLayout layoutFor(final Adapter child) {
            if (mSections.getSectionCount() == 4) mSections.removeSection(1);
            return mLayouts.layoutFor(child);
        }
    }

    private static final class ReplacingLayouts implements SectionLayoutLookup<Adapter> {
        final GridPatternView<Adapter> mGrid;
        final Adapter mReplacement;

        ReplacingLayouts(final GridPatternView<Adapter> grid, final Adapter replacement) {
            mGrid = grid;
            mReplacement = replacement;
        }

        @Override
        public SectionLayout layoutFor(final Adapter child) {
            if (child == mReplacement) return SectionLayout.grid(3);
            mGrid.setAdapter(mReplacement);
            return SectionLayout.rows();
        }
    }

    private static final class RemovingPhoto extends Photos {
        final SectionAdapter mParent;
        boolean mArmed;

        RemovingPhoto(final SectionAdapter parent) {
            super(1, 400);
            mParent = parent;
        }

        @Override
        public int getCount() {
            if (mArmed) {
                mArmed = false;
                mParent.removeSection(1);
            }
            return super.getCount();
        }
    }

    private static final class ArmRemoval implements SectionLayoutLookup<Adapter> {
        final Adapter mLead;
        final RemovingPhoto mRemoved;
        final List<Adapter> mVisited = new ArrayList<>();

        ArmRemoval(final Adapter lead, final RemovingPhoto removed) {
            mLead = lead;
            mRemoved = removed;
        }

        @Override
        public SectionLayout layoutFor(final Adapter child) {
            if (child == mLead) mRemoved.mArmed = true;
            mVisited.add(child);
            return SectionLayout.rows();
        }
    }

    private static final class SwitchingLayouts implements SectionLayoutLookup<Adapter> {
        final GridPatternView<Adapter> mGrid;
        final SectionLayoutLookup<Adapter> mNext;
        final List<Adapter> mVisited = new ArrayList<>();

        SwitchingLayouts(
                final GridPatternView<Adapter> grid, final SectionLayoutLookup<Adapter> next) {
            mGrid = grid;
            mNext = next;
        }

        @Override
        public SectionLayout layoutFor(final Adapter child) {
            mVisited.add(child);
            mGrid.setSectionLayoutLookup(mNext);
            return SectionLayout.rows();
        }
    }

    private static final class RefreshingLayouts implements SectionLayoutLookup<Adapter> {
        final Photos mGallery;
        final boolean mGrow;
        int mRemaining;

        RefreshingLayouts(final Photos gallery, final int refreshes) {
            mGallery = gallery;
            mRemaining = refreshes;
            mGrow = refreshes > 1;
        }

        @Override
        public SectionLayout layoutFor(final Adapter child) {
            if (mRemaining == 0) return SectionLayout.grid(2);
            mRemaining--;
            if (mGrow) mGallery.mCount++;
            mGallery.notifyDataSetChanged();
            return SectionLayout.rows();
        }
    }

    private static class Photos extends IncrementalAdapter {
        int mCount;
        final int mBase;
        int mBinds;

        Photos(final int count, final int base) {
            mCount = count;
            mBase = base;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return getItemId(position);
        }

        @Override
        public long getItemId(final int position) {
            return mBase + position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            mBinds++;
            final View view = recycled == null ? new View(parent.getContext()) : recycled;
            view.setFocusableInTouchMode(true);
            view.setLayoutParams(new ViewGroup.LayoutParams(-1, -1));
            return view;
        }
    }
}
