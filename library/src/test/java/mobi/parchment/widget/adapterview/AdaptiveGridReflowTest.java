// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.os.Parcel;
import android.os.Parcelable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridview.GridView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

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
            final Row row = recycled == null ? new Row(parent) : (Row) recycled;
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
