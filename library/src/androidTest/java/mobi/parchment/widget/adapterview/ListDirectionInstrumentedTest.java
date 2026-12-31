// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import androidx.test.annotation.UiThreadTest;
import androidx.test.core.app.ActivityScenario.ActivityAction;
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
public final class ListDirectionInstrumentedTest implements ActivityAction<HarnessActivity> {
    private static final int LTR = View.LAYOUT_DIRECTION_LTR;
    private static final int RTL = View.LAYOUT_DIRECTION_RTL;
    private static final int LTR_EXTENT = 96;
    private static final int RTL_EXTENT = 120;
    private static final int VIEWPORT = 180;
    private static final int BREADTH = 240;
    private static final int CLIP = 9;
    private static final int START_PADDING = 7;
    private static final int END_PADDING = 19;
    private static final int BUTTON = 32;
    private static final int NARROW_BUTTON = 13;
    private static final int OVERRIDE = 1;
    private static final int TARGET = 24;
    private static final int COUNT = 64;
    private static final int CACHE = 8;

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mRule =
            new ActivityScenarioRule<>(HarnessActivity.class);

    private HarnessActivity mActivity;

    @Before
    public void findActivity() {
        mRule.getScenario().onActivity(this);
    }

    @Override
    public void perform(final HarnessActivity activity) {
        mActivity = activity;
    }

    @Test
    @UiThreadTest
    public void verticalRtlMeasuresTheTallerRowOnceBeforePlacingItsLtrNeighbor() {
        checkRows(true, RTL, LTR);
    }

    @Test
    @UiThreadTest
    public void horizontalRtlMeasuresTheWiderRowOnceAndKeepsPhysicalOrder() {
        checkRows(false, RTL, LTR);
    }

    @Test
    @UiThreadTest
    public void verticalLtrKeepsTheExplicitRtlRowAndReusesBothMeasurements() {
        checkRows(true, LTR, RTL);
    }

    @Test
    @UiThreadTest
    public void horizontalLtrKeepsTheExplicitRtlRowAndReusesBothMeasurements() {
        checkRows(false, LTR, RTL);
    }

    private void checkRows(final boolean vertical, final int direction, final int opposite) {
        final ListView<Rows> list = mount(vertical, direction);
        final Row first = row(list, 0);
        final Row second = row(list, OVERRIDE);
        final int step = direction == RTL ? RTL_EXTENT : LTR_EXTENT;
        assertEquals(2, list.getChildCount());
        assertRow(first, direction, 0);
        assertRow(second, opposite, step);

        assertEquals(CLIP, list.scrollByPixels(CLIP));
        assertRow(first, direction, -CLIP);
        assertRow(second, opposite, step - CLIP);
        assertEquals(-CLIP, list.scrollByPixels(-CLIP));
        assertSame(first, row(list, 0));
        assertSame(second, row(list, OVERRIDE));
        assertRow(first, direction, 0);
        assertRow(second, opposite, step);
        assertEquals(2, list.getAdapter().mBinds);
        assertEquals(1, first.mMeasures);
        assertEquals(1, second.mMeasures);
    }

    @Test
    @UiThreadTest
    public void scrollingANewRowIntoViewKeepsTheCommittedPixelOffset() {
        final ListView<Rows> list = mount(true, RTL);
        final int edge = RTL_EXTENT + LTR_EXTENT;
        final int delta = edge - VIEWPORT + CLIP;
        assertNull(list.sceneLayout().getViewForPosition(2));
        assertEquals(delta, list.scrollByPixels(delta));
        final Row incoming = row(list, 2);
        assertRow(incoming, RTL, edge - delta);
        assertEquals(1, incoming.mMeasures);
        assertEquals(delta, list.getScrollOffsetPixels());
        assertEquals(-delta, list.scrollByPixels(-delta));
        assertEquals(0, list.getScrollOffsetPixels());
        assertEquals(3, list.getAdapter().mBinds);
    }

    @Test
    @UiThreadTest
    public void clippedTargetCanChooseItsOwnDirectionOnAttachment() {
        final ListView<Rows> list = mount(true, RTL);
        list.getAdapter().mDirectionOnAttach = LTR;
        list.scrollToPositionWithOffset(TARGET, -CLIP);
        layout(list);
        final Row target = row(list, TARGET);
        assertRow(target, LTR, -CLIP);
        assertRow(row(list, TARGET + 1), RTL, LTR_EXTENT - CLIP);
        assertEquals(1, list.getAdapter().mTargetBinds);
    }

    @Test
    @UiThreadTest
    public void explicitRtlChosenDuringAttachmentSurvivesALaterHostFlip() {
        final ListView<Rows> list = mount(true, RTL);
        list.getAdapter().mDirectionOnAttach = RTL;
        list.scrollToPositionWithOffset(TARGET, -CLIP);
        layout(list);
        final Row target = row(list, TARGET);
        assertRow(target, RTL, -CLIP);
        list.setLayoutDirection(LTR);
        layout(list);
        assertSame(target, row(list, TARGET));
        assertRow(target, RTL, -CLIP);
        assertRow(row(list, TARGET + 1), LTR, RTL_EXTENT - CLIP);
        assertEquals(1, list.getAdapter().mTargetBinds);
    }

    @Test
    @UiThreadTest
    public void logicalDirectionChangesKeepTheFocusedButtonAndSignedRowInset() {
        final ListView<Rows> list = inflate(R.layout.instrumented_orientation_horizontal);
        list.setUseLogicalDirection(true);
        mount(list, LTR, VIEWPORT, OVERRIDE);
        final Row first = row(list, 0);
        final Row second = row(list, OVERRIDE);
        list.setSelection(OVERRIDE);
        final View button = first.getChildAt(0);
        button.setFocusableInTouchMode(true);
        assertTrue(button.requestFocus());
        layout(list);
        assertEquals(CLIP, list.scrollByPixels(CLIP));
        assertRow(first, LTR, -CLIP);
        final int measures = first.mMeasures;
        final int binds = list.getAdapter().mBinds;

        list.setLayoutDirection(RTL);
        layout(list);
        assertSame(button, list.findFocus());
        assertEquals(0, list.getPositionForView(button));
        assertSame(second, list.getSelectedView());
        assertRow(first, RTL, VIEWPORT + CLIP - RTL_EXTENT);
        assertEquals(-CLIP, list.getScrollOffsetPixels());
        assertEquals(measures + 1, first.mMeasures);

        list.setLayoutDirection(LTR);
        layout(list);
        assertSame(button, list.findFocus());
        assertSame(second, list.getSelectedView());
        assertRow(first, LTR, -CLIP);
        assertEquals(CLIP, list.getScrollOffsetPixels());
        assertEquals(measures + 2, first.mMeasures);
        assertEquals(binds, list.getAdapter().mBinds);
    }

    @Test
    @UiThreadTest
    public void cachedVerticalRowReturnsTallerInRtlWithoutRebinding() {
        checkReturn(true, LTR, RTL, Resize.NONE, CLIP);
    }

    @Test
    @UiThreadTest
    public void cachedHorizontalRowReturnsNarrowerInLtrWithoutRebinding() {
        checkReturn(false, RTL, LTR, Resize.NONE, CLIP);
    }

    @Test
    @UiThreadTest
    public void cachedHorizontalRowRemeasuresButtonResizedOnReturnToLtr() {
        checkReturn(false, RTL, LTR, Resize.ON_ATTACH, CLIP);
    }

    @Test
    @UiThreadTest
    public void clippedReturnResizesButtonWhenInheritedDirectionResolves() {
        checkReturn(false, RTL, LTR, Resize.ON_DIRECTION, CLIP);
    }

    @Test
    @UiThreadTest
    public void unclippedVerticalReturnToRtlMeasuresOnlyOnce() {
        checkReturn(true, LTR, RTL, Resize.NONE, 0);
    }

    @Test
    @UiThreadTest
    public void unclippedHorizontalReturnToLtrMeasuresOnlyOnce() {
        checkReturn(false, RTL, LTR, Resize.NONE, 0);
    }

    private enum Resize {
        NONE,
        ON_ATTACH,
        ON_DIRECTION
    }

    private void checkReturn(
            final boolean vertical,
            final int from,
            final int to,
            final Resize resize,
            final int clip) {
        final ListView<Rows> list = mount(vertical, from);
        final Row first = cacheFirstRow(list, from, to);
        final int admissions = first.mFirstAttaches;
        final int binds = list.getAdapter().mBinds;
        final int measures = first.mMeasures;
        final int probes = first.mFirstProbes;
        final View button = first.getChildAt(1);
        assertEquals(BUTTON, button.getWidth());
        final int buttonWidth = resize == Resize.NONE ? BUTTON : NARROW_BUTTON;
        first.mResize = resize;
        list.scrollToPositionWithOffset(0, -clip);
        layout(list);
        assertSame(first, row(list, 0));
        assertRow(first, to, -clip);
        assertEquals(admissions + 1, first.mFirstAttaches);
        assertEquals(clip, list.getScrollOffsetPixels());
        assertEquals(binds, list.getAdapter().mBinds);
        assertEquals(buttonWidth, button.getMeasuredWidth());
        assertEquals(buttonWidth, button.getWidth());
        // Only clipped rows need a detached size check. A mounted measure resolves the new
        // inherited direction and honors any requests from the row or its descendants.
        final int detached = first.mFirstProbes - probes;
        assertEquals(clip == 0 ? 0 : 1, detached);
        assertEquals(1, first.mMeasures - measures - detached);

        // A host layout after the return must reuse the result, even for a resized child.
        final int settled = first.mMeasures;
        list.requestLayout();
        layout(list);
        assertSame(first, row(list, 0));
        assertEquals(settled, first.mMeasures);
        assertEquals(admissions + 1, first.mFirstAttaches);
        assertEquals(buttonWidth, button.getWidth());
    }

    @Test
    @UiThreadTest
    public void cachedHorizontalRowThatShrinksPastTheClipNeverAttaches() {
        final ListView<Rows> list = mount(false, RTL);
        final Row first = cacheFirstRow(list, RTL, LTR);
        final int admissions = first.mFirstAttaches;
        final int probes = first.mFirstProbes;
        // The previous 120 px width crossed this edge, but the new 96 px width does not.
        final int clip = 100;
        list.scrollToPositionWithOffset(0, -clip);
        layout(list);
        assertNull(list.sceneLayout().getViewForPosition(0));
        assertRow(row(list, 1), LTR, LTR_EXTENT - clip);
        // The same object can be recycled for another position in this pass.
        assertEquals(admissions, first.mFirstAttaches);
        assertEquals(probes + 1, first.mFirstProbes);
    }

    @Test
    @UiThreadTest
    public void cachedRowThatShrinksOnAttachmentMovesItsNeighborIntoPlace() {
        final ListView<Rows> list = mount(false, RTL);
        final Row first = cacheFirstRow(list, RTL, LTR);
        final int admissions = first.mFirstAttaches;
        final int probes = first.mFirstProbes;
        first.mWrapButtons = true;
        first.mResize = Resize.ON_ATTACH;
        // The detached row reaches 10 px into the viewport. On attachment it loses 19 px.
        final int clip = 86;
        list.scrollToPositionWithOffset(0, -clip);
        layout(list);
        assertEquals(probes + 1, first.mFirstProbes);
        assertEquals(admissions + 1, first.mFirstAttaches);
        assertNull(list.sceneLayout().getViewForPosition(0));
        assertRow(row(list, 1), LTR, LTR_EXTENT - BUTTON + NARROW_BUTTON - clip);
    }

    private static Row cacheFirstRow(final ListView<Rows> list, final int from, final int to) {
        list.setItemViewCacheSize(CACHE);
        final Row first = row(list, 0);
        assertRow(first, from, 0);
        list.scrollToPositionWithOffset(TARGET, -CLIP);
        layout(list);
        assertNull(first.getParent());
        assertSame(first, list.sceneLayout().getAdapterViewManager().peekBoundView(0));
        final Row target = row(list, TARGET);
        assertRow(target, from, -CLIP);

        list.setLayoutDirection(to);
        layout(list);
        assertSame(target, row(list, TARGET));
        assertRow(target, to, -CLIP);
        assertSame(first, list.sceneLayout().getAdapterViewManager().peekBoundView(0));
        return first;
    }

    @Test
    @UiThreadTest
    public void centerJumpUsesTheInheritedHeightAndBindsTheDistantTargetOnce() {
        final ListView<Rows> list = inflate(R.layout.instrumented_settle_list_center);
        mount(list, RTL, BREADTH, 0);
        assertRow(row(list, 0), LTR, (BREADTH - LTR_EXTENT) / 2);
        assertNull(list.sceneLayout().getViewForPosition(TARGET));
        final Rows rows = list.getAdapter();
        final int binds = rows.mBinds;
        list.setSelection(TARGET);
        assertEquals(binds, rows.mBinds);
        layout(list);
        final Row target = row(list, TARGET);
        assertRow(target, RTL, (BREADTH - RTL_EXTENT) / 2);
        assertSame(target, list.getSelectedView());
        assertSame(rows.mTarget, target);
        assertEquals(1, rows.mTargetBinds);
    }

    @Test
    @UiThreadTest
    public void logicalRtlUsesTheWiderDistantRowToPlaceItsPhysicalLeftEdge() {
        final ListView<Rows> list = inflate(R.layout.instrumented_orientation_horizontal);
        list.setUseLogicalDirection(true);
        mount(list, RTL, VIEWPORT, OVERRIDE);
        assertNull(list.sceneLayout().getViewForPosition(TARGET));
        list.scrollToPositionWithOffset(TARGET, -CLIP);
        layout(list);
        final Row target = row(list, TARGET);
        assertRow(target, RTL, -CLIP);
        final Row preceding = row(list, TARGET - 1);
        assertRow(preceding, RTL, RTL_EXTENT - CLIP);
    }

    private ListView<Rows> mount(final boolean vertical, final int direction) {
        final int resource =
                vertical
                        ? R.layout.instrumented_surface_list
                        : R.layout.instrumented_orientation_horizontal;
        final ListView<Rows> list = inflate(resource);
        assertEquals(vertical, list.sceneLayout().isVerticalScroll());
        mount(list, direction, VIEWPORT, OVERRIDE);
        return list;
    }

    private ListView<Rows> inflate(final int resource) {
        final View root =
                mActivity.getLayoutInflater().inflate(resource, mActivity.content(), false);
        return root.findViewById(R.id.parchment_view);
    }

    private void mount(
            final ListView<Rows> list,
            final int direction,
            final int viewport,
            final int explicitPosition) {
        final boolean vertical = list.sceneLayout().isVerticalScroll();
        final int width = vertical ? BREADTH : viewport;
        final int height = vertical ? viewport : BREADTH;
        final int opposite = direction == RTL ? LTR : RTL;
        list.setLayoutDirection(direction);
        list.setAdapter(new Rows(vertical, explicitPosition, opposite));
        mActivity.content().addView(list, width, height);
        layout(list);
        assertTrue(list.isAttachedToWindow());
        assertEquals(direction, list.getLayoutDirection());
    }

    private static void layout(final View view) {
        final ViewGroup.LayoutParams params = view.getLayoutParams();
        final int width = View.MeasureSpec.makeMeasureSpec(params.width, View.MeasureSpec.EXACTLY);
        final int height =
                View.MeasureSpec.makeMeasureSpec(params.height, View.MeasureSpec.EXACTLY);
        view.measure(width, height);
        view.layout(0, 0, params.width, params.height);
    }

    private static Row row(final ListView<Rows> list, final int position) {
        final Row row = (Row) list.sceneLayout().getViewForPosition(position);
        assertNotNull("Missing row " + position, row);
        assertTrue(row.isAttachedToWindow());
        assertSame(list, row.getParent());
        assertEquals(position, list.getPositionForView(row));
        assertEquals(position, row.mPosition);
        return row;
    }

    private static void assertRow(final Row row, final int direction, final int start) {
        final String label = "Row " + row.mPosition;
        final boolean rtl = direction == RTL;
        final int extent = rtl ? RTL_EXTENT : LTR_EXTENT;
        final int width = row.mVertical ? BREADTH : extent;
        final int height = row.mVertical ? extent : BREADTH;
        assertEquals(label + " during measure", direction, row.mMeasuredDirection);
        assertEquals(label, direction, row.getLayoutDirection());
        assertEquals(label, width, row.getMeasuredWidth());
        assertEquals(label, height, row.getMeasuredHeight());
        assertEquals(label, width, row.getWidth());
        assertEquals(label, height, row.getHeight());
        assertEquals(label, row.mVertical ? 0 : start, row.getLeft());
        assertEquals(label, row.mVertical ? start : 0, row.getTop());
        assertEquals(label, rtl ? END_PADDING : START_PADDING, row.getPaddingLeft());
        assertEquals(label, rtl ? START_PADDING : END_PADDING, row.getPaddingRight());
        final int first = rtl ? width - START_PADDING - BUTTON : START_PADDING;
        final int second = rtl ? first - BUTTON : first + BUTTON;
        assertEquals(label, direction, row.getChildAt(0).getLayoutDirection());
        assertEquals(label, direction, row.getChildAt(1).getLayoutDirection());
        assertEquals(label, first, row.getChildAt(0).getLeft());
        assertEquals(label, second, row.getChildAt(1).getLeft());
    }

    private static final class Rows extends BaseAdapter {
        private final boolean mVertical;
        private final int mExplicitPosition;
        private final int mExplicitDirection;
        private int mBinds;
        private int mTargetBinds;
        private Row mTarget;
        private int mDirectionOnAttach = View.LAYOUT_DIRECTION_INHERIT;

        Rows(final boolean vertical, final int explicitPosition, final int explicitDirection) {
            mVertical = vertical;
            mExplicitPosition = explicitPosition;
            mExplicitDirection = explicitDirection;
        }

        @Override
        public int getCount() {
            return COUNT;
        }

        @Override
        public Integer getItem(final int position) {
            return position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final Row row =
                    recycled == null ? new Row(parent.getContext(), mVertical) : (Row) recycled;
            final int direction =
                    position == mExplicitPosition
                            ? mExplicitDirection
                            : View.LAYOUT_DIRECTION_INHERIT;
            row.mPosition = position;
            row.mDirectionOnAttach =
                    position == TARGET ? mDirectionOnAttach : View.LAYOUT_DIRECTION_INHERIT;
            row.setLayoutDirection(direction);
            mBinds++;
            if (position == TARGET) {
                mTarget = row;
                mTargetBinds++;
            }
            return row;
        }
    }

    private static final class Row extends LinearLayout {
        private final boolean mVertical;
        private int mPosition;
        private int mMeasures;
        private int mFirstAttaches;
        private int mFirstProbes;
        private Resize mResize = Resize.NONE;
        private boolean mWrapButtons;
        private int mDirectionOnAttach = View.LAYOUT_DIRECTION_INHERIT;
        private int mMeasuredDirection = LAYOUT_DIRECTION_INHERIT;

        Row(final Context context, final boolean vertical) {
            super(context);
            mVertical = vertical;
            final int width = vertical ? LayoutParams.MATCH_PARENT : LayoutParams.WRAP_CONTENT;
            final int height = vertical ? LayoutParams.WRAP_CONTENT : LayoutParams.MATCH_PARENT;
            setLayoutParams(new ViewGroup.LayoutParams(width, height));
            setOrientation(HORIZONTAL);
            setPaddingRelative(START_PADDING, 0, END_PADDING, 0);
            addView(new Button(context), BUTTON, BUTTON);
            addView(new Button(context), BUTTON, BUTTON);
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (mPosition == 0) mFirstAttaches++;
            if (mResize == Resize.ON_ATTACH) resizeButton();
            if (mDirectionOnAttach != LAYOUT_DIRECTION_INHERIT)
                setLayoutDirection(mDirectionOnAttach);
        }

        @Override
        public void onRtlPropertiesChanged(final int direction) {
            super.onRtlPropertiesChanged(direction);
            if (mResize == Resize.ON_DIRECTION && direction == LTR && isAttachedToWindow()) {
                resizeButton();
            }
        }

        private void resizeButton() {
            mResize = Resize.NONE;
            final View button = getChildAt(1);
            final ViewGroup.LayoutParams params = button.getLayoutParams();
            params.width = NARROW_BUTTON;
            button.setLayoutParams(params);
        }

        @Override
        protected void onMeasure(final int width, final int height) {
            mMeasures++;
            if (mPosition == 0 && !isAttachedToWindow()) mFirstProbes++;
            mMeasuredDirection = getLayoutDirection();
            int desired = mMeasuredDirection == RTL ? RTL_EXTENT : LTR_EXTENT;
            if (mPosition == 0 && mWrapButtons) {
                desired += getChildAt(1).getLayoutParams().width - BUTTON;
            }
            final int extent = resolveSize(desired, mVertical ? height : width);
            final int exact = MeasureSpec.makeMeasureSpec(extent, MeasureSpec.EXACTLY);
            super.onMeasure(mVertical ? width : exact, mVertical ? exact : height);
        }
    }
}
