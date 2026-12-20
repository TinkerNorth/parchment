// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.os.Parcel;
import android.os.Parcelable;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridview.GridView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
public final class AdaptiveGridReflowTest {
    private static final int LANE = 48;
    private static final int CARD = 40;
    private static final int WIDTH = 192;
    private static final int ROW_COUNT = 100;
    private static final int BUTTON = 0x0280abcd;
    private final Rows mRows = new Rows();
    private FrameLayout mRoot;
    private GridView<Rows> mGrid;

    @Before
    public void attach() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        mRoot = new FrameLayout(activity);
        activity.setContentView(mRoot);
        createGrid();
        mGrid.setAdapter(mRows);
        resize(2);
        host().scrollForInput(-4 * CARD - 11);
        assertThat(mGrid.getFirstVisiblePosition()).isEqualTo(8);
        assertThat(row(8).getLeft()).isEqualTo(-11);
    }

    @Test
    public void resizingAcrossAThresholdKeepsTheLeadingItemInItsNewBandAtItsPriorOffset() {
        resize(3);
        assertThat(mGrid.getFirstVisiblePosition()).isEqualTo(6);
        assertThat(row(8).getLeft()).isEqualTo(-11);
        assertThat(row(8).getTop()).isGreaterThan(row(6).getTop());
    }

    @Test
    public void resizingKeepsAVisibleFocusedControlInItsNewBandAndPreservesSeparateSelection() {
        mGrid.setSelection(10);
        final View button = row(14).findViewById(BUTTON);
        assertThat(button.requestFocus()).isTrue();
        final int originalLeft = row(14).getLeft();
        resize(3);
        assertThat(row(14).getLeft()).isEqualTo(originalLeft);
        assertThat(row(14).findFocus()).isSameAs(row(14).findViewById(BUTTON));
        assertThat(mGrid.getSelectedItemPosition()).isEqualTo(10);
        assertThat(row(12).getLeft()).isEqualTo(originalLeft);
    }

    @Test
    public void parcelledPositionalAnchorSurvivesEmptyLayoutResaveAndALaterDifferentLaneCount() {
        final Parcelable original = parcelled(host().onSaveInstanceState());
        mRoot.removeView(mGrid);
        createGrid();
        host().onRestoreInstanceState(original);
        resize(3);
        final Parcelable pending = parcelled(host().onSaveInstanceState());
        mRoot.removeView(mGrid);
        createGrid();
        host().onRestoreInstanceState(pending);
        mGrid.setAdapter(mRows);
        resize(3);
        assertThat(mGrid.getFirstVisiblePosition()).isEqualTo(6);
        assertThat(row(8).getLeft()).isEqualTo(-11);
    }

    @Test
    public void regroupingReusesTheSameBindingAndReleasesTransientRowsOnce() {
        final Row survivor = (Row) row(8);
        final Row outgoing = (Row) row(10);
        final int previousUnbinds = outgoing.mUnbinds;
        final int survivorBinds = survivor.mBinds;
        outgoing.setHasTransientState(true);
        resize(3);
        assertThat(row(8)).isSameAs(survivor);
        assertThat(survivor.mBinds).isEqualTo(survivorBinds);
        assertThat(row(10)).isNotSameAs(outgoing);
        assertThat(outgoing.mUnbinds).isEqualTo(previousUnbinds + 1);
        assertThat(outgoing.mReleases).isEqualTo(1);
    }

    @Test
    public void replacingTheAdapterDuringRowReleaseLeavesOnlyTheReplacementBindings() {
        final Rows replacement = new Rows();
        replacement.mCount = 5;
        final Row outgoing = (Row) row(10);
        outgoing.mOnUnbind = new ReplaceRows(mGrid, replacement);
        outgoing.setHasTransientState(true);
        resize(3);
        assertThat(mGrid.getAdapter()).isSameAs(replacement);
        assertThat(mGrid.getChildCount()).isEqualTo(replacement.getCount());
        for (int index = 0; index < replacement.getCount(); index++) {
            assertThat(row(index)).isNotNull();
            assertThat(row(index).getTag()).isSameAs(replacement);
        }
        assertThat(outgoing.mReleases).isEqualTo(1);
    }

    private static final class ReplaceRows implements Runnable {
        private final GridView<Rows> mView;
        private final Rows mReplacement;

        ReplaceRows(final GridView<Rows> view, final Rows replacement) {
            mView = view;
            mReplacement = replacement;
        }

        @Override
        public void run() {
            mView.setAdapter(mReplacement);
        }
    }

    @Test
    public void changedBandKeysInvalidateSceneMappingsEvenWhenTheSceneCountStaysEqual() {
        mRows.mCount = 4;
        mRows.mStable = true;
        mRows.notifyDataSetChanged();
        resize(2);
        final SceneGeometry<?> geometry = host().sceneLayout().sceneGeometry();
        final long initialGeneration = geometry.generation();
        assertThat(geometry.count()).isEqualTo(2);
        assertThat(geometry.key(1)).isEqualTo(2L);
        resize(3);
        assertThat(geometry.count()).isEqualTo(2);
        assertThat(geometry.key(1)).isEqualTo(3L);
        assertThat(geometry.generation()).isNotEqualTo(initialGeneration);
    }

    @Test
    public void stableRestoreFindsTheFocusedItemAfterInsertionAndDifferentLaneCount() {
        mRows.mStable = true;
        mGrid.setAdapter(mRows);
        resize(2);
        final int focused = mGrid.getFirstVisiblePosition() + 4;
        final int selected = focused + 1;
        final int offset = row(focused).getLeft();
        mGrid.setSelection(selected);
        assertThat(row(focused).findViewById(BUTTON).requestFocus()).isTrue();
        final Parcelable state = parcelled(host().onSaveInstanceState());
        mRoot.removeView(mGrid);
        createGrid();
        host().onRestoreInstanceState(state);
        resize(3);
        mRows.mIdShift = 10;
        mGrid.setAdapter(mRows);
        resize(3);
        final View restored = row(focused + mRows.mIdShift);
        assertThat(restored.getLeft()).isEqualTo(offset);
        assertThat(restored.findFocus()).isSameAs(restored.findViewById(BUTTON));
        assertThat(mGrid.getSelectedItemPosition()).isEqualTo(selected + mRows.mIdShift);
    }

    @Test
    public void partialCircularBandAtTheSeamKeepsItsOffsetAndItsNextOccurrence() {
        mRoot.removeView(mGrid);
        createGrid(R.layout.adaptive_grid_circular);
        mRows.mCount = 17;
        mGrid.setAdapter(mRows);
        resize(2);
        for (int band = 0; band < 8; band++) host().scrollForInput(-CARD);
        host().scrollForInput(-9);
        assertThat(mGrid.getFirstVisiblePosition()).isEqualTo(16);
        assertThat(row(16).getLeft()).isEqualTo(-9);
        assertThat(row(0).getLeft()).isEqualTo(CARD - 9);
        resize(3);
        assertThat(mGrid.getFirstVisiblePosition()).isEqualTo(15);
        assertThat(row(16).getLeft()).isEqualTo(-9);
        assertThat(row(0).getLeft()).isEqualTo(CARD - 9);
    }

    @Test
    public void aClippedFocusedCardInTheLastBandLeavesTheLeadingReaderAnchorInPlace() {
        final View shortCard = row(19);
        shortCard.setLayoutParams(new ViewGroup.LayoutParams(4, LANE));
        resize(2);
        assertThat(shortCard.getLeft()).isGreaterThan(WIDTH);
        assertThat(shortCard.findViewById(BUTTON).requestFocus()).isTrue();
        resize(3);
        assertThat(row(8).getLeft()).isEqualTo(-11);
        assertThat(mGrid.getFirstVisiblePosition()).isEqualTo(6);
    }

    @Test
    public void theFirstVisibleCardInAnUnevenLeadingBandAnchorsItsNewBand() {
        final View shortCard = row(8);
        shortCard.setLayoutParams(new ViewGroup.LayoutParams(4, LANE));
        resize(2);
        host().scrollForInput(-19);
        assertThat(shortCard.getRight()).isLessThanOrEqualTo(0);
        assertThat(row(9).getLeft()).isEqualTo(-30);
        assertThat(row(9).getRight()).isGreaterThan(0);
        mRoot.setFocusableInTouchMode(true);
        assertThat(mRoot.requestFocus()).isTrue();
        resize(3);
        assertThat(row(9).getLeft()).isEqualTo(-30);
        assertThat(mGrid.getFirstVisiblePosition()).isEqualTo(9);
    }

    @Test
    public void regroupingBeforeARequestedSelectionIsDrawnRevealsTheSelectedItem() {
        mRoot.removeView(mGrid);
        createGrid(R.layout.adaptive_grid_circular);
        mRows.mCount = 160;
        mGrid.setAdapter(mRows);
        resize(2);
        mGrid.setSelection(61);
        resize(4);
        assertThat(mGrid.getSelectedItemPosition()).isEqualTo(61);
        assertThat(row(61)).isNotNull();
        assertThat(row(61).getLeft()).isEqualTo(row(60).getLeft());
    }

    @Test
    public void narrowingThenWideningReflow_retainsExcessBoundViewsInBoundCache() {
        mGrid.setItemViewCacheSize(2);
        mGrid.setItemPrefetchEnabled(false);

        // Widen to 3 lanes, then narrow to 2 lanes: excess valid views from mUpdateScrap must be
        // retained in mBound up to capacity (2) rather than unbound into mScrap.
        resize(3);
        resize(2);
        final AdapterViewManager recycler = host().sceneLayout().getAdapterViewManager();
        assertThat(recycler.boundCount()).isEqualTo(2);

        final int createsBeforeWiden = mRows.mCreates;
        final int bindsBeforeWiden = mRows.mBinds;
        resize(3);
        assertThat(mRows.mCreates).isEqualTo(createsBeforeWiden);
        assertThat(mRows.mBinds - bindsBeforeWiden).isLessThanOrEqualTo(4);
    }

    @Test
    public void warmJumpAfterGridReflow_preservesPreExistingScrapDonorsWithoutExtraCreates() {
        mGrid.setItemViewCacheSize(2);
        mGrid.setItemPrefetchEnabled(false);

        // Widen to 3 lanes then narrow to 2 lanes so mScrap accumulates reusable donors.
        resize(3);
        resize(2);
        final int createsBeforeJump = mRows.mCreates;

        // Re-anchor via setSelection, then widen back to 3 lanes: pre-existing scrap donors must
        // survive finishJump() so zero new views are created.
        mGrid.setSelection(8);
        resize(2);
        resize(3);
        assertThat(mRows.mCreates).isEqualTo(createsBeforeJump);
    }

    @Test
    public void contiguousJump_cachesAdjacentOutgoingViewsForImmediateReflowOrScrollBack() {
        mRoot.removeView(mGrid);
        createGrid();
        mGrid.setItemViewCacheSize(2);
        mGrid.setItemPrefetchEnabled(false);
        mGrid.setAdapter(mRows);
        resize(2);

        final int lastDrawn = mGrid.getLastVisiblePosition();
        final int adjacentTarget = lastDrawn + 1;
        mGrid.scrollToPositionWithOffset(adjacentTarget, 0);
        resize(2);

        final AdapterViewManager recycler = host().sceneLayout().getAdapterViewManager();
        final List<Integer> cachedPositions = boundPositions(recycler);
        assertThat(cachedPositions).containsExactlyInAnyOrder(lastDrawn, lastDrawn - 1);

        // Disjoint jump must not bypass donor budgets or create extra views beyond window+cache.
        final int createsBeforeDisjoint = mRows.mCreates;
        mGrid.scrollToPositionWithOffset(60, 0);
        resize(2);
        assertThat(mRows.mCreates).isEqualTo(createsBeforeDisjoint);
    }

    @Test
    public void idleGridReflow_skipsSyntheticActionCancelAndChoreographerPostChurn() {
        final List<Integer> touchActions = new ArrayList<>();
        final int[] postOnAnimationCalls = {0};
        final GridView<Rows> probe =
                new GridView<Rows>(mRoot.getContext()) {
                    @Override
                    public boolean onTouchEvent(final MotionEvent event) {
                        touchActions.add(event.getActionMasked());
                        return super.onTouchEvent(event);
                    }

                    @Override
                    public void postOnAnimation(final Runnable action) {
                        postOnAnimationCalls[0]++;
                        super.postOnAnimation(action);
                    }
                };
        probe.setMinLaneSize(LANE);
        probe.setItemViewCacheSize(2);
        probe.setItemPrefetchEnabled(false);
        probe.setAdapter(mRows);
        mRoot.addView(probe, new FrameLayout.LayoutParams(WIDTH, LANE * 2));
        probe.measure(exact(WIDTH), exact(LANE * 2));
        probe.layout(0, 0, WIDTH, LANE * 2);
        touchActions.clear();
        postOnAnimationCalls[0] = 0;

        // Measure-only reflow while idle must neither synthesize ACTION_CANCEL nor post a
        // Choreographer postOnAnimation callback before onLayout() drains detached views.
        probe.measure(exact(WIDTH), exact(LANE * 3));
        assertThat(touchActions).doesNotContain(MotionEvent.ACTION_CANCEL);
        assertThat(postOnAnimationCalls[0]).isZero();

        probe.layout(0, 0, WIDTH, LANE * 3);
        final List<?> pendingDetached = ReflectionHelpers.getField(probe, "mDetachedViews");
        assertThat(pendingDetached).isEmpty();
        mRoot.removeView(probe);
    }

    @Test
    public void
            cancelForGridReflow_interruptingSettlingFlingWithoutActiveGesture_runsIdleCleanupWithoutActionCancel() {
        final List<Integer> touchActions = new ArrayList<>();
        final GridView<Rows> probe =
                new GridView<Rows>(mRoot.getContext()) {
                    @Override
                    public boolean onTouchEvent(final MotionEvent event) {
                        touchActions.add(event.getActionMasked());
                        return super.onTouchEvent(event);
                    }
                };
        probe.setMinLaneSize(LANE);
        probe.setItemViewCacheSize(2);
        probe.setItemPrefetchEnabled(true);
        probe.setAdapter(mRows);
        mRoot.addView(probe, new FrameLayout.LayoutParams(WIDTH, LANE * 2));
        probe.measure(exact(WIDTH), exact(LANE * 2));
        probe.layout(0, 0, WIDTH, LANE * 2);

        final AbstractAdapterView<?, ?> probeHost = probe;
        final AdapterViewInitializer<?> initializer =
                ReflectionHelpers.getField(probeHost, "mAdapterViewInitializer");
        final ChildTouchGestureListener gestureListener = initializer.getChildTouchListener();
        final MotionEvent down = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 40f, 80f, 0);
        final MotionEvent move = MotionEvent.obtain(0L, 16L, MotionEvent.ACTION_MOVE, 40f, 10f, 0);
        try {
            gestureListener.onDown(down);
            gestureListener.onFling(down, move, 0f, -4000f);
            gestureListener.onUp();
        } finally {
            down.recycle();
            move.recycle();
        }
        assertThat(probeHost.currentScrollState()).isEqualTo(ScrollState.settling);
        assertThat(gestureListener.isAFingerDown()).isFalse();

        final LayoutManager<?> layout = probeHost.sceneLayout();
        layout.setSettlingLandingZone(20, 28);
        layout.setPlannedCandidates(probeHost.trajectoryPredictor());
        touchActions.clear();

        // Interrupt settling fling via cancelForGridReflow() while no finger is down: must skip
        // synthetic ACTION_CANCEL while still executing full post-motion idle cleanup.
        probeHost.cancelForGridReflow();

        assertThat(touchActions).doesNotContain(MotionEvent.ACTION_CANCEL);
        assertThat(probeHost.currentScrollState()).isEqualTo(ScrollState.idle);
        assertThat((Boolean) ReflectionHelpers.getField(probeHost, "mAnimationFrameRequested"))
                .isFalse();
        assertThat((Boolean) ReflectionHelpers.getField(probeHost, "mWasMovingForWorkloadHint"))
                .isFalse();
        assertThat((Integer) ReflectionHelpers.getField(layout, "mSettlingLandingFirst"))
                .isEqualTo(LayoutManager.INVALID_POSITION);
        final Object planned = ReflectionHelpers.getField(layout, "mPlannedPredictor");
        assertThat(planned).isNull();
        mRoot.removeView(probe);
    }

    private static List<Integer> boundPositions(final AdapterViewManager recycler) {
        final List<?> bound = ReflectionHelpers.getField(recycler, "mBound");
        final List<Integer> positions = new ArrayList<>(bound.size());
        for (final Object entry : bound) {
            positions.add(ReflectionHelpers.getField(entry, "mPosition"));
        }
        return positions;
    }

    private void createGrid() {
        createGrid(R.layout.surface_grid_view);
    }

    private void createGrid(final int layout) {
        final View inflated = View.inflate(mRoot.getContext(), layout, null);
        mGrid = inflated.findViewById(R.id.surface_grid_view);
        mGrid.setMinLaneSize(LANE);
        mGrid.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        mRoot.addView(mGrid, new FrameLayout.LayoutParams(WIDTH, LANE * 2));
    }

    private void resize(final int lanes) {
        mGrid.measure(exact(WIDTH), exact(LANE * lanes));
        mGrid.layout(0, 0, WIDTH, LANE * lanes);
    }

    private static int exact(final int size) {
        return View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY);
    }

    private AbstractAdapterView<?, ?> host() {
        return mGrid;
    }

    private View row(final int position) {
        return host().sceneLayout().getViewForPosition(position);
    }

    private static Parcelable parcelled(final Parcelable state) {
        final Parcel parcel = Parcel.obtain();
        try {
            parcel.writeParcelable(state, 0);
            parcel.setDataPosition(0);
            return parcel.readParcelable(
                    AdaptiveGridReflowTest.class.getClassLoader(), Parcelable.class);
        } finally {
            parcel.recycle();
        }
    }

    private static final class Rows extends BaseAdapter {
        private int mCount = ROW_COUNT;
        private boolean mStable;
        private int mIdShift;
        private int mCreates;
        private int mBinds;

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
            return position - mIdShift;
        }

        @Override
        public boolean hasStableIds() {
            return mStable;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final Row row;
            if (recycled == null) {
                mCreates++;
                row = new Row(parent);
            } else {
                row = (Row) recycled;
            }
            mBinds++;
            row.mBinds++;
            row.setTag(this);
            return row;
        }
    }

    private static final class Row extends FrameLayout implements RowLifecycle {
        private int mBinds;
        private int mUnbinds;
        private int mReleases;
        private Runnable mOnUnbind;

        Row(final ViewGroup parent) {
            super(parent.getContext());
            setLayoutParams(new ViewGroup.LayoutParams(CARD, LANE));
            final View button = new View(parent.getContext());
            button.setId(BUTTON);
            button.setFocusableInTouchMode(true);
            addView(button);
        }

        @Override
        public void onRowUnbound() {
            mUnbinds++;
            final Runnable callback = mOnUnbind;
            mOnUnbind = null;
            if (callback != null) callback.run();
        }

        @Override
        public void onRowReleased() {
            mReleases++;
        }
    }
}
