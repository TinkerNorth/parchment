// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.Parcelable;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryItemAspectRatios;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class MasonryLayoutManagerTest {
    private static final int GAP = 1_000_000;
    private final Photos mPhotos = new Photos();
    private FrameLayout mRoot;
    private MasonryGridView<Rows> mView;

    @Before
    public void attach() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        mRoot = new FrameLayout(activity);
        activity.setContentView(mRoot);
        create();
        mView.setAdapter(mPhotos);
    }

    private void create() {
        mView = new MasonryGridView<>(mRoot.getContext());
        mRoot.addView(mView);
        mView.setPadding(8, 6, 12, 14);
    }

    @Test
    public void inheritedDirectionDoesNotMirrorPhysicalLanesOrChangeExactSizes() {
        mRoot.getContext().getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        mView.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        resize(120, 135);
        bounds(0, 8, 6, 50, 200);
        bounds(1, 58, 6, 50, 50);
        assertThat(row(0).getLayoutDirection()).isEqualTo(View.LAYOUT_DIRECTION_RTL);
        assertThat(row(1).getLayoutDirection()).isEqualTo(View.LAYOUT_DIRECTION_RTL);
    }

    @Test
    public void customRecyclerStillObtainsEachChildInRightToLeftLayouts() {
        mRoot.getContext().getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        final CustomGrid grid = new CustomGrid(mRoot.getContext());
        mRoot.addView(grid);
        mView = grid;
        grid.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        grid.setAdapter(mPhotos);
        resize(120, 135);
        assertThat(grid.mRecycler.mObtained).isNotEmpty().containsExactlyElementsOf(mPhotos.mBinds);
    }

    @Test
    public void paddedCardsFillTheShortestLaneAndUseTheirExactMeasuredBounds() {
        resize(120, 135);
        assertThat(mView.getLaneCount()).isEqualTo(2);
        bounds(0, 8, 6, 50, 200);
        bounds(1, 58, 6, 50, 50);
        bounds(2, 58, 56, 50, 50);
        bounds(3, 58, 106, 50, 50);
        assertThat(mView.getLastVisiblePosition()).isEqualTo(3);
        assertThat(mPhotos.mBinds).containsExactly(0, 1, 2, 3);
    }

    @Test
    public void aLongCardRemainsAttachedAcrossMultipleShortRowsAndBothEdgesClamp() {
        resize(120, 120);
        final View retained = row(0);
        assertThat(host().scrollForInput(-150)).isEqualTo(-150);
        assertThat(row(0)).isSameAs(retained);
        assertThat(row(1)).isNull();
        assertThat(mView.getFirstVisiblePosition()).isZero();
        bounds(4, 58, 6, 50, 50);
        for (int i = 1; i < mView.getChildCount(); i++) {
            assertThat(mView.getPositionForView(mView.getChildAt(i)))
                    .isGreaterThan(mView.getPositionForView(mView.getChildAt(i - 1)));
        }
        host().scrollForInput(Integer.MIN_VALUE);
        assertThat(mView.getLastVisiblePosition()).isEqualTo(mPhotos.getCount() - 1);
        assertThat(mView.canScrollVertically(1)).isFalse();
        assertThat(host().scrollForInput(Integer.MAX_VALUE)).isGreaterThan(0);
        assertThat(mView.canScrollVertically(-1)).isFalse();
        bounds(0, 8, 6, 50, 200);
    }

    @Test
    public void aDirectJumpBindsOnlyTheLandingWindowAndSelectingBeforeMeasureAlsoWorks() {
        mView.setSelection(800);
        resize(120, 120);
        assertThat(mView.getSelectedItemPosition()).isEqualTo(800);
        assertThat(mView.getSelectedView()).isSameAs(row(800));
        assertThat(row(800).getTop()).isEqualTo(6);
        assertThat(mPhotos.mBinds).allMatch(new NearLanding(800));
        mPhotos.mBinds.clear();
        mView.setSelection(120);
        resize(120, 120);
        assertThat(mPhotos.mBinds).allMatch(new NearLanding(120));
        assertThat(row(120).getTop()).isEqualTo(6);
    }

    @Test
    public void stableAnchorAndSelectionFollowPrependFullRefreshAndSavedState() {
        resize(120, 120);
        mView.setSelection(30);
        resize(120, 120);
        host().scrollForInput(-13);
        final int first = mView.getFirstVisiblePosition();
        final int top = row(first).getTop();
        mPhotos.mShift += 2;
        mPhotos.notifyItemRangeInserted(0, 2);
        resize(120, 120);
        assertThat(row(first + 2).getTop()).isEqualTo(top);
        assertThat(mView.getSelectedItemPosition()).isEqualTo(32);
        mPhotos.mShift++;
        mPhotos.notifyDataSetChanged();
        resize(120, 120);
        assertThat(row(first + 3).getTop()).isEqualTo(top);
        final Parcelable state = host().onSaveInstanceState();
        mRoot.removeView(mView);
        create();
        host().onRestoreInstanceState(state);
        resize(120, 120);
        mView.setAdapter(mPhotos);
        resize(120, 120);
        assertThat(row(first + 3).getTop()).isEqualTo(top);
        assertThat(mView.getSelectedItemPosition()).isEqualTo(33);
    }

    @Test
    public void ordinaryAdaptersUseSquaresAndLaneAndWidthChangesKeepTheAnchor() {
        mView.setAdapter(new Rows());
        resize(120, 120);
        bounds(0, 8, 6, 50, 50);
        host().scrollForInput(-112);
        final int first = mView.getFirstVisiblePosition();
        final int top = row(first).getTop();
        mView.setFixedLaneCount(3);
        resize(110, 120);
        assertThat(mView.getLaneCount()).isEqualTo(3);
        assertThat(row(first).getTop()).isEqualTo(top);
        assertThat(row(first).getWidth()).isEqualTo(30);
        assertThat(row(first).getHeight()).isEqualTo(30);
    }

    @Test
    public void navigationAndAccessibilityFollowPhysicalLanes() {
        resize(120, 120);
        mView.setSelection(2);
        assertThat(
                        mView.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)))
                .isTrue();
        assertThat(mView.getSelectedItemPosition()).isZero();
        assertThat(
                        mView.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
                .isTrue();
        assertThat(mView.getSelectedItemPosition()).isEqualTo(5);
        final AccessibilityNodeInfo info = row(5).createAccessibilityNodeInfo();
        assertThat(info.getCollectionItemInfo().getColumnIndex()).isZero();
        assertThat(info.getCollectionItemInfo().getRowIndex()).isOne();
    }

    @Test
    public void focusedItemKeepsItsPixelOffsetWhenAnEarlierRatioChanges() {
        mView.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        resize(120, 220);
        mView.setSelection(40);
        resize(120, 220);
        final View focused = row(43);
        focused.setFocusableInTouchMode(true);
        assertThat(focused.requestFocus()).isTrue();
        final int top = focused.getTop();
        mPhotos.mLeadingRatio = 2f;
        mPhotos.notifyItemRangeChanged(0, 1, null);
        resize(120, 220);
        assertThat(row(43).getTop()).isEqualTo(top);
        assertThat(mView.getPositionForView(mView.findFocus())).isEqualTo(43);
        assertThat(mView.getSelectedItemPosition()).isEqualTo(40);
    }

    @Test
    public void inPlaceRatioChangeFarAboveViewportCouplesWithBoundedReadsAndPreservesAnchor() {
        final VariablePhotos photos = new VariablePhotos(5_000);
        mView.setAdapter(photos);
        mView.setFixedLaneCount(4);
        mView.setSelection(4_500);
        resize(220, 220);
        final int anchor = mView.getFirstVisiblePosition();
        final int anchorTop = row(anchor).getTop();
        final int readsBefore = photos.mRatioReads;

        photos.mRatios[7] = 0.2f;
        photos.notifyItemRangeChanged(7, 1, null);
        assertThat(photos.mRatioReads).isEqualTo(readsBefore);

        resize(220, 220);
        assertThat(photos.mRatioReads - readsBefore).isLessThan(100);
        assertThat(row(anchor).getTop()).isEqualTo(anchorTop);

        mView.setSelection(7);
        resize(220, 220);
        assertThat(row(7).getHeight()).isEqualTo(250);
    }

    @Test
    public void multipleInPlaceEditsBeforeLayoutKeepAnchorNavigationAndAccessibilityExact() {
        final VariablePhotos photos = new VariablePhotos(1_000);
        mView.setAdapter(photos);
        mView.setSelection(400);
        resize(120, 220);
        final int anchor = mView.getFirstVisiblePosition();
        final int anchorTop = row(anchor).getTop();
        final int readsBefore = photos.mRatioReads;

        // Two edits in later-then-earlier order before the next layout pass; each doubles one tile
        // from 50px to 100px so the suffix couples quickly with row count changes.
        photos.mRatios[61] = 0.5f;
        photos.notifyItemRangeChanged(61, 1, null);
        photos.mRatios[6] = 0.5f;
        photos.notifyItemRangeChanged(6, 1, null);
        assertThat(photos.mRatioReads).isEqualTo(readsBefore);

        resize(120, 220);
        assertThat(photos.mRatioReads - readsBefore).isLessThan(120);
        assertThat(row(anchor).getTop()).isEqualTo(anchorTop);

        final AccessibilityNodeInfo before = row(400).createAccessibilityNodeInfo();
        final int expectedRow = before.getCollectionItemInfo().getRowIndex();
        final int expectedColumn = before.getCollectionItemInfo().getColumnIndex();
        assertThat(
                        mView.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
                .isTrue();
        final int below = mView.getSelectedItemPosition();
        final AccessibilityNodeInfo after = row(below).createAccessibilityNodeInfo();
        assertThat(after.getCollectionItemInfo().getColumnIndex()).isEqualTo(expectedColumn);
        assertThat(after.getCollectionItemInfo().getRowIndex()).isEqualTo(expectedRow + 1);
    }

    @Test
    public void emptyAdapterAndZeroContentWidthCanBeLaidOutBeforeAPopulatedWindow() {
        mView.setAdapter(null);
        resize(120, 120);
        assertThat(mView.canScrollVertically(1)).isFalse();
        assertThat(mView.getChildCount()).isZero();
        mView.setAdapter(mPhotos);
        resize(12, 120);
        assertThat(mView.getChildCount()).isZero();
        assertThat(
                        mView.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
                .isFalse();
        resize(120, 120);
        bounds(0, 8, 6, 50, 200);
        mView.setFixedLaneCount(1);
        resize(120, 120);
        bounds(0, 8, 6, 100, 400);
    }

    @Test
    public void changingAdaptersDuringTheFirstBindDrawsOnlyTheReplacement() {
        final Rows replacement = new Rows();
        mView.setAdapter(new ReplacingRows(mView, replacement));
        resize(120, 120);
        assertThat(mView.getAdapter()).isSameAs(replacement);
        bounds(0, 8, 6, 50, 50);
        assertThat(mView.getChildCount()).isEqualTo(4);
        for (int i = 0; i < mView.getChildCount(); i++) {
            assertThat(mView.getChildAt(i).getTag()).isSameAs(replacement);
        }
    }

    @Test
    public void aSpacingGapLargerThanTheViewportCanBeScrolledInBothDirections() {
        createGap(new Rows());
        assertThat(host().scrollForInput(-75)).isEqualTo(-75);
        assertThat(mView.getChildCount()).isZero();
        assertThat(mView.canScrollVertically(1)).isTrue();
        assertThat(host().scrollForInput(75 - GAP)).isEqualTo(75 - GAP);
        assertThat(row(1).getTop()).isEqualTo(40);
        assertThat(host().scrollForInput(GAP)).isEqualTo(GAP);
        assertThat(row(0).getTop()).isZero();
    }

    @Test
    public void exactPixelsFollowASpatialViewportThroughItsEmptySpacingGap() {
        createGap(new Rows());
        assertThat(mView.scrollByPixels(75)).isEqualTo(75);
        assertThat(mView.getChildCount()).isZero();
        assertThat(mView.getScrollOffsetPixels()).isEqualTo(75);
        mView.scrollToPositionWithOffset(3, 12);
        resize(40, 50);
        assertThat(row(3).getTop()).isEqualTo(12);
        assertThat(mView.getScrollOffsetPixels()).isEqualTo(3L * (GAP + 40) - 12);
    }

    @Test
    public void aStableGapAnchorSurvivesAnInsertAFullRefreshAndSavedState() {
        final Rows rows = new Rows();
        createGap(rows);
        host().scrollForInput(-75);
        assertThat(mView.getChildCount()).isZero();
        rows.mShift++;
        rows.notifyItemRangeInserted(0, 1);
        resize(40, 50);
        rows.mShift++;
        rows.notifyDataSetChanged();
        resize(40, 50);
        final Parcelable state = host().onSaveInstanceState();
        createGap(rows);
        host().onRestoreInstanceState(state);
        resize(40, 50);
        assertThat(mView.getChildCount()).isZero();
        assertThat(host().scrollForInput(75 - GAP)).isEqualTo(75 - GAP);
        assertThat(row(3)).isNotNull();
        assertThat(row(3).getTop()).isEqualTo(40);
    }

    @Test
    public void repeatedDisjointJumpsThroughEmptyGapsPreserveLongContentCoordinates() {
        final Rows rows = new Rows();
        rows.mCount = 4000;
        createGap(rows);
        final int jump = 1000 * (40 + GAP) + 100;
        for (int i = 0; i < 3; i++) {
            assertThat(host().scrollForInput(-jump)).isEqualTo(-jump);
            assertThat(mView.getChildCount()).isZero();
        }
        assertThat(host().scrollForInput(300)).isEqualTo(300);
        assertThat(row(3000).getTop()).isZero();
    }

    private void createGap(final Rows rows) {
        mRoot.removeView(mView);
        final View inflated =
                View.inflate(
                        mRoot.getContext(), mobi.parchment.test.R.layout.masonry_large_gap, null);
        mView = inflated.findViewById(mobi.parchment.test.R.id.masonry_gap);
        mRoot.addView(mView);
        mView.setAdapter(rows);
        resize(40, 50);
    }

    @Test
    public void sequentialParallaxPlanesRejectAnOverlappingMasonryCollection() {
        mRoot.removeView(mView);
        final ParallaxView pair = new ParallaxView(mRoot.getContext());
        try {
            pair.addView(mView);
            org.junit.Assert.fail("Expected a standalone masonry collection");
        } catch (final IllegalArgumentException failure) {
            assertThat(failure).hasMessageContaining("Masonry");
        }
    }

    @Test
    public void nonpositiveLaneCountsAreRejectedBeforeChangingTheLayout() {
        try {
            mView.setFixedLaneCount(0);
            org.junit.Assert.fail("Expected a positive lane count");
        } catch (final IllegalArgumentException failure) {
            assertThat(mView.getLaneCount()).isEqualTo(2);
        }
    }

    @Test
    public void aRatioCallbackCanShrinkTheAdapterWhileIndexingASelection() {
        final ShrinkingRows rows = new ShrinkingRows();
        mView.setAdapter(rows);
        mView.setSelection(80);
        resize(120, 120);
        assertThat(mView.getCount()).isEqualTo(2);
        assertThat(mView.getChildCount()).isEqualTo(2);
        assertThat(mView.getSelectedItemPosition()).isOne();
        assertThat(rows.mBinds).containsExactly(0, 1);
    }

    @Test
    public void aRatioCallbackCanShrinkTheAdapterWhileComputingASmoothScrollDistance() {
        final ShrinkingRows rows = new ShrinkingRows();
        mView.setAdapter(rows);
        resize(120, 120);
        mView.smoothScrollToPosition(80);
        resize(120, 120);
        assertThat(mView.getCount()).isEqualTo(2);
        assertThat(mView.getChildCount()).isEqualTo(2);
    }

    private static final class ShrinkingRows extends Rows implements MasonryItemAspectRatios {
        ShrinkingRows() {
            mCount = 100;
        }

        @Override
        public float getItemAspectRatio(final int position) {
            if (position >= mCount)
                throw new IndexOutOfBoundsException("Stale position " + position);
            if (position == 25) {
                mCount = 2;
                notifyDataSetChanged();
                return Float.NaN;
            }
            return 1f;
        }
    }

    private static final class ReplacingRows extends Rows {
        private final MasonryGridView<Rows> mHost;
        private final Rows mReplacement;

        ReplacingRows(final MasonryGridView<Rows> host, final Rows replacement) {
            mHost = host;
            mReplacement = replacement;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            mHost.setAdapter(mReplacement);
            return super.getView(position, recycled, parent);
        }
    }

    private static final class NearLanding implements java.util.function.Predicate<Integer> {
        private final int mTarget;

        NearLanding(final int target) {
            mTarget = target;
        }

        @Override
        public boolean test(final Integer position) {
            return Math.abs(position - mTarget) < 6;
        }
    }

    private void bounds(final int position, final int x, final int y, final int w, final int h) {
        final View row = row(position);
        assertThat(row.getLeft()).isEqualTo(x);
        assertThat(row.getTop()).isEqualTo(y);
        assertThat(row.getWidth()).isEqualTo(w);
        assertThat(row.getHeight()).isEqualTo(h);
        assertThat(row.getMeasuredWidth()).isEqualTo(w);
        assertThat(row.getMeasuredHeight()).isEqualTo(h);
    }

    private void resize(final int width, final int height) {
        mView.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        mView.layout(0, 0, width, height);
    }

    private AbstractAdapterView<?, ?> host() {
        return mView;
    }

    private View row(final int position) {
        return host().sceneLayout().getViewForPosition(position);
    }

    private static final class CustomGrid extends MasonryGridView<Rows> {
        private CustomRecycler mRecycler;

        CustomGrid(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributes) {
            mRecycler = new CustomRecycler();
            final MasonryLayoutManager manager =
                    new MasonryLayoutManager(this, this, mRecycler, 2, 0);
            return createAdapterViewInitializer(context, false, mRecycler, manager, true, null, 0);
        }
    }

    private static final class CustomRecycler extends AdapterViewManager {
        private final List<Integer> mObtained = new ArrayList<>();

        @Override
        public View getView(
                final ViewGroup host, final int position, final int width, final int height) {
            mObtained.add(position);
            return super.getView(host, position, width, height);
        }
    }

    private static class Rows extends IncrementalAdapter {
        int mCount = 1000;
        int mShift;
        final List<Integer> mBinds = new ArrayList<>();

        @Override
        public int getCount() {
            return mCount + mShift;
        }

        @Override
        public Integer getItem(final int position) {
            return position - mShift;
        }

        @Override
        public long getItemId(final int position) {
            return position - mShift;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            mBinds.add(position);
            final View view = recycled == null ? new View(parent.getContext()) : recycled;
            view.setTag(this);
            view.setLayoutParams(new ViewGroup.LayoutParams(17, 19));
            return view;
        }
    }

    private static final class Photos extends Rows implements MasonryItemAspectRatios {
        private float mLeadingRatio = 0.25f;

        @Override
        public float getItemAspectRatio(final int position) {
            return getItemId(position) == 0 ? mLeadingRatio : 1f;
        }
    }

    private static final class VariablePhotos extends Rows implements MasonryItemAspectRatios {
        private final float[] mRatios;
        private int mRatioReads;

        private VariablePhotos(final int count) {
            mCount = count;
            mRatios = new float[count];
            Arrays.fill(mRatios, 1f);
        }

        @Override
        public float getItemAspectRatio(final int position) {
            mRatioReads++;
            return mRatios[position];
        }
    }
}
