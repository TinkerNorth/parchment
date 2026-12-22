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
import android.view.ViewParent;
import android.widget.BaseAdapter;
import androidx.test.annotation.UiThreadTest;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class ListDirectionReentryInstrumentedTest {
    private static final int SIZE = 240;
    private static final int EXTENT = 120;
    private static final int TARGET = 24;
    private static final int RTL = View.LAYOUT_DIRECTION_RTL;

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mRule =
            new ActivityScenarioRule<>(HarnessActivity.class);

    private HarnessActivity mActivity;

    @Before
    public void findActivity() {
        mRule.getScenario().onActivity(activity -> mActivity = activity);
    }

    @Test
    @UiThreadTest
    public void aShortListCentersItsOnlyRowWithoutASwap() {
        final View root =
                mActivity
                        .getLayoutInflater()
                        .inflate(R.layout.instrumented_surface_list, mActivity.content(), false);
        final ListView<Rows> list = root.findViewById(R.id.parchment_view);
        list.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        list.setAdapter(new Rows(list, null, null, -1));
        mActivity.content().addView(list, SIZE, SIZE);
        layout(list);
        assertEquals(1, list.getChildCount());
        final View row = list.getChildAt(0);
        assertEquals(96, row.getHeight());
        assertEquals((SIZE - 96) / 2, row.getTop());
    }

    @Test
    @UiThreadTest
    public void replacingDuringWrapMeasureReleasesTheProbeAndRemeasuresTheNewRow() {
        final View root =
                mActivity
                        .getLayoutInflater()
                        .inflate(R.layout.instrumented_surface_list, mActivity.content(), false);
        final ListView<Rows> list = root.findViewById(R.id.parchment_view);
        final Rows next = new Rows(list, null, null, -1);
        final Rows old = new Rows(list, next, Phase.DETACHED_MEASURE, 0);
        list.setLayoutDirection(RTL);
        list.setAdapter(old);
        mActivity.content().addView(list, SIZE, SIZE);
        list.measure(
                View.MeasureSpec.makeMeasureSpec(SIZE, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(SIZE, View.MeasureSpec.EXACTLY));
        assertSame(next, list.getAdapter());
        assertNotNull(old.mInterrupted);
        assertEquals(0, old.mInterrupted.mAttaches);
        assertEquals(1, old.mInterrupted.mUnbinds);
        assertEquals(1, old.mInterrupted.mReleases);
        list.requestLayout();
        layout(list);
        assertEquals(1, list.getChildCount());
        assertSame(next, ((Row) list.getChildAt(0)).mRows);
        assertEquals(EXTENT, list.getChildAt(0).getHeight());
    }

    @Test
    @UiThreadTest
    public void replacingDuringJumpBindingDoesNotRetryTheOldPositionInTheShortAdapter() {
        checkReplacement(Phase.BIND, true);
    }

    @Test
    @UiThreadTest
    public void savingAPendingJumpCanReplaceTheAdapterDuringBinding() {
        checkReplacement(Phase.BIND, true, true);
    }

    @Test
    @UiThreadTest
    public void replacingDuringDetachedRtlResolutionReleasesTheProbeAfterRemoval() {
        checkReplacement(Phase.DIRECTION, true);
    }

    @Test
    @UiThreadTest
    public void replacingDuringDetachedMeasureCannotCommitTheOldJump() {
        checkReplacement(Phase.DETACHED_MEASURE, true);
    }

    @Test
    @UiThreadTest
    public void replacingDuringAttachmentLeavesNoUncommittedChild() {
        checkReplacement(Phase.ATTACH, false);
    }

    @Test
    @UiThreadTest
    public void replacingDuringFirstAttachedMeasurePreventsObsoleteLayout() {
        checkReplacement(Phase.ATTACHED_MEASURE, false);
    }

    @Test
    @UiThreadTest
    public void replacingWhenClearingSelectionRemovesTheEnteringRowBeforeRelease() {
        checkReplacement(Phase.DESELECT, false);
    }

    @Test
    @UiThreadTest
    public void replacingDuringRetainedRtlMeasureStopsTheOldWindow() {
        checkReplacement(Phase.RETAINED_MEASURE, false);
    }

    private void checkReplacement(final Phase phase, final boolean jump) {
        checkReplacement(phase, jump, false);
    }

    private void checkReplacement(final Phase phase, final boolean jump, final boolean save) {
        final int resource =
                jump
                        ? R.layout.instrumented_settle_list_center
                        : R.layout.instrumented_surface_list;
        final View root =
                mActivity.getLayoutInflater().inflate(resource, mActivity.content(), false);
        final ListView<Rows> list = root.findViewById(R.id.parchment_view);
        final Rows next = new Rows(list, null, null, -1);
        final Rows old = new Rows(list, next, phase, jump ? TARGET : 0);
        final boolean retained = phase == Phase.RETAINED_MEASURE;
        list.setLayoutDirection(retained ? View.LAYOUT_DIRECTION_LTR : RTL);
        list.setAdapter(old);
        mActivity.content().addView(list, SIZE, SIZE);
        layout(list);
        int previousLayouts = 0;
        if (retained) {
            final Row first = (Row) list.sceneLayout().getViewForPosition(0);
            assertNotNull(first);
            previousLayouts = first.mLayouts;
            assertTrue(previousLayouts > 0);
            list.setLayoutDirection(RTL);
            layout(list);
            assertSame(first, old.mInterrupted);
        } else if (jump) {
            assertNull(list.sceneLayout().getViewForPosition(TARGET));
            list.setSelection(TARGET);
            assertNull(old.mInterrupted);
            if (save) {
                assertNotNull(list.onSaveInstanceState());
            } else {
                layout(list);
            }
        }
        assertSame(next, list.getAdapter());
        final Row stale = old.mInterrupted;
        assertNotNull(stale);
        assertNull(stale.getParent());
        assertFalse(stale.isAttachedToWindow());
        final AdapterViewManager recycler = list.sceneLayout().getAdapterViewManager();
        assertFalse(recycler.isAttached(stale));
        assertFalse(recycler.isInViewport(stale));
        if (phase == Phase.DESELECT) {
            assertNull("Unbound before removal", stale.mUnbindParent);
            assertNull("Released before removal", stale.mReleaseParent);
        }

        list.requestLayout();
        layout(list);
        assertEquals(1, list.getChildCount());
        final Row current = (Row) list.getChildAt(0);
        assertSame(next, current.mRows);
        assertSame(current, list.sceneLayout().getViewForPosition(0));
        assertSame(list, current.getParent());
        assertTrue(current.isAttachedToWindow());
        assertEquals(0, list.getPositionForView(current));
        assertEquals(RTL, current.getLayoutDirection());
        assertEquals(EXTENT, current.getHeight());
        assertEquals((SIZE - EXTENT) / 2, current.getTop());

        assertEquals(previousLayouts, stale.mLayouts);
        assertEquals(jump ? 0 : 1, stale.mAttaches);
        assertEquals(stale.mAttaches, stale.mDetaches);
        assertEquals(1, stale.mUnbinds);
        assertEquals(1, stale.mReleases);
        if (jump) {
            assertSame(current, list.getSelectedView());
            assertNull("Unbind exposed the temporary parent", stale.mUnbindParent);
            assertNull("Release exposed the temporary parent", stale.mReleaseParent);
            assertEquals(phase == Phase.DETACHED_MEASURE ? 1 : 0, stale.mMeasures);
        }
    }

    private static void layout(final View view) {
        final int exact = View.MeasureSpec.makeMeasureSpec(SIZE, View.MeasureSpec.EXACTLY);
        view.measure(exact, exact);
        view.layout(0, 0, SIZE, SIZE);
    }

    private enum Phase {
        BIND,
        DIRECTION,
        DETACHED_MEASURE,
        ATTACH,
        ATTACHED_MEASURE,
        DESELECT,
        RETAINED_MEASURE
    }

    private static final class Rows extends BaseAdapter {
        private final ListView<Rows> mList;
        private final Rows mNext;
        private final Phase mPhase;
        private final int mTarget;
        private Row mInterrupted;

        Rows(final ListView<Rows> list, final Rows next, final Phase phase, final int target) {
            mList = list;
            mNext = next;
            mPhase = phase;
            mTarget = target;
        }

        @Override
        public int getCount() {
            return mNext == null ? 1 : TARGET + 2;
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
            assertSame(mList, parent);
            assertTrue("Unexpected position " + position, position >= 0 && position < getCount());
            final Row row = new Row(this, position);
            if (mPhase == Phase.DESELECT && position == mTarget) row.setSelected(true);
            row.replace(Phase.BIND);
            return row;
        }
    }

    private static final class Row extends View implements RowLifecycle {
        private final Rows mRows;
        private final int mPosition;
        private int mAttaches;
        private int mDetaches;
        private int mMeasures;
        private int mLayouts;
        private int mUnbinds;
        private int mReleases;
        private ViewParent mUnbindParent;
        private ViewParent mReleaseParent;

        Row(final Rows rows, final int position) {
            super(rows.mList.getContext());
            mRows = rows;
            mPosition = position;
            setLayoutParams(
                    new ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        private void replace(final Phase phase) {
            if (mRows == null || mRows.mPhase != phase || mRows.mTarget != mPosition) return;
            if (mRows.mInterrupted != null) return;
            mRows.mInterrupted = this;
            mRows.mList.setAdapter(mRows.mNext);
        }

        @Override
        public void onRtlPropertiesChanged(final int direction) {
            super.onRtlPropertiesChanged(direction);
            if (direction == RTL && !isAttachedToWindow()) replace(Phase.DIRECTION);
        }

        @Override
        public void setSelected(final boolean selected) {
            super.setSelected(selected);
            if (!selected && isAttachedToWindow() && getParent() == mRows.mList) {
                replace(Phase.DESELECT);
            }
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            mAttaches++;
            replace(Phase.ATTACH);
        }

        @Override
        protected void onDetachedFromWindow() {
            mDetaches++;
            super.onDetachedFromWindow();
        }

        @Override
        protected void onMeasure(final int width, final int height) {
            mMeasures++;
            if (!isAttachedToWindow()) assertNull(getParent());
            final int desired = getLayoutDirection() == RTL ? EXTENT : 96;
            setMeasuredDimension(MeasureSpec.getSize(width), resolveSize(desired, height));
            if (!isAttachedToWindow()) replace(Phase.DETACHED_MEASURE);
            else if (mLayouts == 0) replace(Phase.ATTACHED_MEASURE);
            else if (getLayoutDirection() == RTL) replace(Phase.RETAINED_MEASURE);
        }

        @Override
        protected void onLayout(
                final boolean changed,
                final int left,
                final int top,
                final int right,
                final int bottom) {
            mLayouts++;
        }

        @Override
        public void onRowUnbound() {
            mUnbindParent = getParent();
            mUnbinds++;
        }

        @Override
        public void onRowReleased() {
            mReleaseParent = getParent();
            mReleases++;
        }
    }
}
