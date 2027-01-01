// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.BaseAdapter;
import androidx.test.annotation.UiThreadTest;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class PassiveListAdmissionInstrumentedTest {
    private static final int RTL = View.LAYOUT_DIRECTION_RTL;
    private static final int WIDTH = 240;
    private static final int HEIGHT = 120;
    private static final int SHORT = 96;
    private static final int LINE = HEIGHT / 2;

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mRule =
            new ActivityScenarioRule<>(HarnessActivity.class);

    private HarnessActivity mActivity;
    private AbstractAdapterView<Rows, ?> mPlane;
    private LayoutManager<?> mLayout;
    private AdapterViewManager mViews;
    private Rows mRows;

    @Before
    public void findActivity() {
        mRule.getScenario().onActivity(activity -> mActivity = activity);
    }

    @Test
    @UiThreadTest
    public void retainedRowAttachesOnceWhenItsFirstPixelEntersAndThenOnlyMoves() {
        final Row second = clippedSecondRow();
        mPlane.placeScene(0, -1, false, false, LINE);
        assertEquals(2, mPlane.getChildCount());
        assertVisible((Row) mPlane.getChildAt(0), 0, -1);
        assertVisible(second, 1, HEIGHT - 1);
        final int measures = second.mMeasures;
        final int layouts = second.mLayouts;
        mPlane.placeScene(0, -2, false, false, LINE);
        assertVisible(second, 1, HEIGHT - 2);
        mPlane.placeScene(0, -1, false, false, LINE);
        assertVisible(second, 1, HEIGHT - 1);
        assertEquals(2, mRows.mBinds);
        assertEquals(measures, second.mMeasures);
        assertEquals(layouts, second.mLayouts);
        mPlane.placeScene(0, 0, false, false, LINE);
        assertEquals(1, mPlane.getChildCount());
        assertRetired(second);
    }

    @Test
    @UiThreadTest
    public void negativeResidualAdmitsTheRetainedRowAtTheExactTrailingEdge() {
        final Row second = clippedSecondRow();
        mPlane.placeScene(0, 0, false, false, LINE, -0.4f);
        assertVisible(second, 1, HEIGHT);
        assertEquals(2, mRows.mBinds);
        mPlane.placeScene(0, 0, false, false, LINE, 0f);
        assertEquals(1, mPlane.getChildCount());
        assertRetired(second);
    }

    @Test
    @UiThreadTest
    public void remeasuringThePlaneKeepsTheLastPixelOfAnUnattachedRtlRowVisible() {
        final Row second = clippedSecondRow();
        mPlane.requestLayout();
        mPlane.measure(
                View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY));
        mPlane.layout(0, 0, WIDTH, HEIGHT);
        assertNull(second.getParent());
        assertEquals(0, second.mAttaches);

        // At -119 a 96 px LTR prediction hides the last pixel of a 120 px RTL row.
        mPlane.placeScene(1, 1 - HEIGHT, true, false, LINE);
        assertEquals(1, mPlane.getChildCount());
        assertSame(second, mPlane.getChildAt(0));
        assertSame(second, mLayout.getViewForPosition(1));
        assertEquals(2, mRows.mBinds);
        assertEquals(1, second.mAttaches);
        assertEquals(RTL, second.mMeasuredDirection);
        assertEquals(RTL, second.mPlacedDirection);
        assertEquals(1 - HEIGHT, second.getTop());
        assertEquals(1, second.getBottom());
    }

    private Row clippedSecondRow() {
        mount(Phase.NONE);
        // A stale first extent includes both positions in the window. On binding, the
        // explicit RTL first row fills the viewport and the second row just misses it.
        final SceneGeometry<?> geometry = mLayout.mPassive.sceneGeometry();
        geometry.observe(0, SHORT);
        geometry.observe(1, HEIGHT);
        mPlane.placeScene(0, 0, false, false, LINE);
        assertEquals(1, mPlane.getChildCount());
        assertVisible((Row) mPlane.getChildAt(0), 0, 0);
        final Row second = (Row) mLayout.mPassive.drawnScene(1);
        assertNotNull(second);
        assertEquals(2, mRows.mBinds);
        assertNull(second.getParent());
        assertFalse(second.isAttachedToWindow());
        assertEquals(0, second.mAdds);
        assertEquals(0, second.mAttaches);
        assertNull(mLayout.getViewForPosition(1));
        assertEquals(HEIGHT, second.getMeasuredHeight());
        return second;
    }

    @Test
    @UiThreadTest
    public void clearDuringDetachedExtentLookupStopsTheWindowBeforeBindingAgain() {
        checkClear(Phase.LOOKUP);
    }

    @Test
    @UiThreadTest
    public void clearDuringTheFirstExtentLookupStopsTheSecondProbe() {
        checkClear(Phase.LOOKUP, true);
    }

    @Test
    @UiThreadTest
    public void clearDuringBindingDoesNotAttachTheReturnedRow() {
        checkClear(Phase.BIND);
    }

    @Test
    @UiThreadTest
    public void clearDuringChildAdditionPreventsTheFirstLayout() {
        checkClear(Phase.ADD);
    }

    @Test
    @UiThreadTest
    public void clearDuringAttachedMeasurementPreventsTheFirstLayout() {
        checkClear(Phase.MEASURE);
    }

    private void checkClear(final Phase phase) {
        checkClear(phase, false);
    }

    private void checkClear(final Phase phase, final boolean strip) {
        mount(phase);
        final int generation = mLayout.bindingGeneration();
        final int clears = mLayout.passiveClearCount();
        if (strip) {
            mPlane.placeScene(0, -1, false, false, LINE);
        } else {
            mPlane.placeScene(0, 0, true, false, LINE);
        }
        final Row stale = mRows.mInterrupted;
        assertNotNull(phase.name(), stale);
        assertEquals(generation, mLayout.bindingGeneration());
        assertTrue(mLayout.passiveClearCount() > clears);
        assertEquals(1, mRows.mBinds);
        assertEquals(0, mPlane.getChildCount());
        assertEquals(0, mViews.viewportCount());
        assertNull(mLayout.mPassive.drawnScene(0));
        assertEquals(0, stale.mLayouts);
        assertEquals(phase == Phase.ADD || phase == Phase.MEASURE ? 1 : 0, stale.mAttaches);
        assertRetired(stale);

        mPlane.placeScene(0, 0, true, false, LINE);
        assertEquals(1, mPlane.getChildCount());
        assertVisible((Row) mPlane.getChildAt(0), 0, 0);
        assertRetired(stale);
    }

    private void mount(final Phase phase) {
        final View root =
                mActivity
                        .getLayoutInflater()
                        .inflate(R.layout.instrumented_surface_list, mActivity.content(), false);
        mPlane = root.findViewById(R.id.parchment_view);
        mPlane.setLayoutDirection(RTL);
        mPlane.setSceneHost(null, true);
        mRows = new Rows(mPlane, phase);
        mPlane.setAdapter(mRows);
        mPlane.setOnHierarchyChangeListener(mRows);
        mActivity.content().addView(mPlane, WIDTH, HEIGHT);
        mPlane.measure(
                View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY));
        mPlane.layout(0, 0, WIDTH, HEIGHT);
        mLayout = mPlane.sceneLayout();
        mViews = mLayout.getAdapterViewManager();
        assertTrue(mPlane.isAttachedToWindow());
        assertEquals(RTL, mPlane.getLayoutDirection());
        assertEquals(0, mRows.mBinds);
    }

    private void assertVisible(final Row row, final int position, final int top) {
        assertSame(row, mLayout.getViewForPosition(position));
        assertSame(row, mPlane.getChildAt(position));
        assertSame(mPlane, row.getParent());
        assertTrue(row.isAttachedToWindow());
        assertEquals(1, row.mAdds);
        assertEquals(1, row.mAttaches);
        assertEquals(RTL, row.mMeasuredDirection);
        assertEquals(RTL, row.mPlacedDirection);
        assertEquals(RTL, row.getLayoutDirection());
        assertEquals(WIDTH, row.getWidth());
        assertEquals(HEIGHT, row.getMeasuredHeight());
        assertEquals(top, row.getTop());
        assertEquals(top + HEIGHT, row.getBottom());
    }

    private void assertRetired(final Row row) {
        assertNull(row.getParent());
        assertFalse(row.isAttachedToWindow());
        assertFalse(mViews.isAttached(row));
        assertFalse(mViews.isInViewport(row));
        assertEquals(row.mAttaches, row.mDetaches);
        assertEquals(1, row.mUnbinds);
        assertEquals(1, row.mReleases);
    }

    private enum Phase {
        NONE,
        LOOKUP,
        BIND,
        ADD,
        MEASURE
    }

    private static final class Rows extends BaseAdapter
            implements FixedItemExtentProvider, ViewGroup.OnHierarchyChangeListener {
        private final AbstractAdapterView<?, ?> mPlane;
        private final Phase mPhase;
        private Row mInterrupted;
        private int mBinds;

        Rows(final AbstractAdapterView<?, ?> plane, final Phase phase) {
            mPlane = plane;
            mPhase = phase;
        }

        void clearOnce(final Row row, final Phase phase) {
            if (mPhase != phase || mInterrupted != null) return;
            mInterrupted = row;
            mPlane.clearScene();
        }

        @Override
        public int getFixedItemExtent(final ViewGroup viewport, final boolean vertical) {
            // Only LOOKUP should interrupt a probe. The other clears occur in reconciliation.
            return mPhase == Phase.NONE || mPhase == Phase.LOOKUP ? 0 : HEIGHT;
        }

        @Override
        public int getCount() {
            return mPhase == Phase.NONE || mPhase == Phase.LOOKUP ? 2 : 1;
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
        public int getItemViewType(final int position) {
            // Make retirement observable immediately, independently of scrap and cache limits.
            return Adapter.IGNORE_ITEM_VIEW_TYPE;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            mBinds++;
            final Row row = new Row(this);
            if (mPhase == Phase.NONE && position == 0) row.setLayoutDirection(RTL);
            clearOnce(row, Phase.BIND);
            return row;
        }

        @Override
        public void onChildViewAdded(final View parent, final View child) {
            final Row row = (Row) child;
            row.mAdds++;
            clearOnce(row, Phase.ADD);
        }

        @Override
        public void onChildViewRemoved(final View parent, final View child) {}
    }

    private static final class Row extends View implements RowLifecycle {
        private final Rows mRows;
        private int mAdds;
        private int mAttaches;
        private int mDetaches;
        private int mMeasures;
        private int mLayouts;
        private int mUnbinds;
        private int mReleases;
        private int mMeasuredDirection = LAYOUT_DIRECTION_INHERIT;
        private int mPlacedDirection = LAYOUT_DIRECTION_INHERIT;

        Row(final Rows rows) {
            super(rows.mPlane.getContext());
            mRows = rows;
            setLayoutParams(
                    new ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            mAttaches++;
            // Require a real attached measure even if the detached RTL result was reusable.
            if (mRows.mPhase == Phase.MEASURE && mRows.mInterrupted == null) {
                setLayoutDirection(LAYOUT_DIRECTION_LTR);
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            mDetaches++;
            super.onDetachedFromWindow();
        }

        @Override
        protected void onMeasure(final int width, final int height) {
            mMeasures++;
            mMeasuredDirection = getLayoutDirection();
            // Keep the fixed hint valid even when attachment switches the direction.
            final int desired =
                    mRows.mPhase == Phase.NONE && mMeasuredDirection != RTL ? SHORT : HEIGHT;
            setMeasuredDimension(MeasureSpec.getSize(width), resolveSize(desired, height));
            mRows.clearOnce(this, isAttachedToWindow() ? Phase.MEASURE : Phase.LOOKUP);
        }

        @Override
        protected void onLayout(
                final boolean changed,
                final int left,
                final int top,
                final int right,
                final int bottom) {
            mLayouts++;
            mPlacedDirection = getLayoutDirection();
        }

        @Override
        public void onRowUnbound() {
            mUnbinds++;
        }

        @Override
        public void onRowReleased() {
            mReleases++;
        }
    }
}
