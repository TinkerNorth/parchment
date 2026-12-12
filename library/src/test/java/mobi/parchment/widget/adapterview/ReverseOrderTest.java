// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import java.util.Arrays;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class ReverseOrderTest {
    private final Activity mActivity = Robolectric.buildActivity(Activity.class).setup().get();
    private final FrameLayout mParent = new FrameLayout(mActivity);
    private final Cards mCards = new Cards();

    @Test
    public void eachCombinationChoosesItsOwnInitialRealItemAndPaddedEdge() {
        for (final boolean reverse : new boolean[] {false, true}) {
            for (final boolean end : new boolean[] {false, true}) {
                final ListView<BaseAdapter> view = list(reverse, end);
                final View anchored = row(view, end ? 39 : 0);
                if (reverse != end) assertThat(anchored.getBottom()).isEqualTo(272);
                else assertThat(anchored.getTop()).isEqualTo(12);
                final View next = row(view, end ? 38 : 1);
                assertThat(next.getTop() - anchored.getTop()).isEqualTo(reverse == end ? 80 : -80);
                assertThat(view.getSelectedItemPosition()).isEqualTo(-1);
            }
        }
    }

    @Test
    public void endAnchoringKeepsShortContentAgainstTheRequestedEdge() {
        mCards.mCount = 2;
        final ListView<BaseAdapter> ordinary = list(false, true);
        assertThat(row(ordinary, 1).getBottom()).isEqualTo(272);
        assertThat(row(ordinary, 0).getTop()).isEqualTo(112);
        final ListView<BaseAdapter> reversed = list(true, true);
        assertThat(row(reversed, 1).getTop()).isEqualTo(12);
        assertThat(row(reversed, 0).getBottom()).isEqualTo(172);
    }

    @Test
    public void restoringBeforeTheFirstRowsArriveKeepsTheConfiguredEndAnchor() {
        mCards.mCount = 0;
        final AbstractAdapterView<?, ?> empty = list(false, true);
        final android.os.Parcelable saved = empty.onSaveInstanceState();
        final AbstractAdapterView<?, ?> restored = list(false, true);
        restored.onRestoreInstanceState(saved);
        mCards.mCount = 20;
        mCards.notifyDataSetChanged();
        layout(restored);
        final View last = row(restored, 19);
        assertThat(last).isNotNull();
        assertThat(last.getBottom()).isEqualTo(272);
    }

    @Test
    public void viewportReportsThePhysicalEdgeAndSignedTravelInReverseOrder() {
        final ListView<BaseAdapter> view = list(true, false);
        final AbstractAdapterView<?, ?> host = view;
        final ViewportState initial = host.getViewportState();
        assertThat(initial.getFirstVisiblePosition()).isZero();
        assertThat(initial.getFirstVisibleEdgePixels()).isEqualTo(180);
        assertThat(host.scrollForInput(40)).isEqualTo(40);
        final ViewportState moved = host.getViewportState();
        assertThat(moved.getFirstVisibleEdgePixels())
                .isEqualTo(row(view, 0).getTop() - view.getPaddingTop());
        assertThat(moved.getScrollOffsetPixels()).isEqualTo(-40);
        assertThat(initial.getScrollOffsetPixels()).isZero();
    }

    @Test
    public void physicalMovementFocusAndAccessibilityReachIncreasingAndDecreasingPositions() {
        final ListView<BaseAdapter> view = list(true, false);
        final AbstractAdapterView<?, ?> host = view;
        assertThat(view.canScrollVertically(-1)).isTrue();
        assertThat(view.canScrollVertically(1)).isFalse();
        assertThat(host.scrollForInput(40)).isEqualTo(40);
        assertThat(row(view, 1).getBottom()).isEqualTo(232);
        assertThat(row(view, 1).requestFocusFromTouch()).isTrue();
        assertThat(key(view, KeyEvent.KEYCODE_DPAD_UP)).isTrue();
        assertThat(view.getPositionForView(view.findFocus())).isEqualTo(2);
        assertThat(key(view, KeyEvent.KEYCODE_DPAD_DOWN)).isTrue();
        assertThat(view.getPositionForView(view.findFocus())).isEqualTo(1);
        assertThat(
                        view.performAccessibilityAction(
                                AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null))
                .isTrue();
        assertThat(view.getFirstVisiblePosition()).isGreaterThan(0);
        assertThat(
                        view.performAccessibilityAction(
                                AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, null))
                .isTrue();
        assertThat(row(view, 1)).isNotNull();
    }

    @Test
    public void aSparsePatternKeepsItsRealPartialTailAndPhysicalItemBounds() {
        mCards.mCount = 9;
        final GridPatternView<BaseAdapter> view = new GridPatternView<>(mActivity);
        view.addGridPatternGroupDefinition(
                Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 1, 1),
                        new GridPatternItemDefinition(1, 1, 1, 1)));
        view.setReverseLayout(true);
        view.setStackFromEnd(true);
        attach(view);
        assertThat(row(view, 8)).isNotNull();
        assertThat(view.getPositionForView(row(view, 8))).isEqualTo(8);
        assertThat(row(view, 9)).isNull();
        view.scrollToPosition(2);
        layout(view);
        assertThat(row(view, 2).getBottom()).isEqualTo(272);
    }

    @Test
    public void reverseGridKeepsLanesInAdapterOrderAcrossPartialTailAndScrolling() {
        mCards.mCount = 9;
        final mobi.parchment.widget.adapterview.gridview.GridView<BaseAdapter> grid =
                mActivity
                        .getLayoutInflater()
                        .inflate(mobi.parchment.test.R.layout.surface_grid_view, mParent, false)
                        .findViewById(mobi.parchment.test.R.id.surface_grid_view);
        grid.setReverseLayout(true);
        grid.setStackFromEnd(true);
        attach(grid);
        assertThat(row(grid, 8).getLeft()).isZero();
        assertThat(row(grid, 6).getLeft()).isEqualTo(row(grid, 7).getLeft());
        assertThat(row(grid, 7).getTop()).isGreaterThan(row(grid, 6).getTop());
        grid.scrollToPosition(0);
        layout(grid);
        assertThat(row(grid, 0).getRight()).isEqualTo(300);
    }

    @Test
    public void reverseHistoryKeepsTheStableItemAndPartialOffsetThroughRecreation() {
        final ListView<BaseAdapter> previous = list(true, true);
        previous.scrollToPosition(15);
        layout(previous);
        final AbstractAdapterView<?, ?> view = previous;
        view.scrollForInput(23);
        final int top = row(previous, 15).getTop();
        previous.setSelection(15);
        layout(previous);
        final int savedTop = row(previous, 15).getTop();
        final android.os.Parcelable saved = view.onSaveInstanceState();
        final ListView<BaseAdapter> restored = list(true, true);
        final AbstractAdapterView<?, ?> newHost = restored;
        newHost.onRestoreInstanceState(saved);
        layout(restored);
        assertThat(row(restored, 15).getTop()).isEqualTo(savedTop);
        assertThat(restored.getSelectedItemId()).isEqualTo(515);
        assertThat(top).isNotEqualTo(12);
    }

    @Test
    public void reverseLayoutKeepsThePhysicalCustomReadingLine() {
        final ListView<BaseAdapter> list = list(true, false);
        list.setSnapAlignment(new SnapAlignment(.25, .5, 7));
        list.setSelection(17);
        layout(list);
        assertThat(row(list, 17).getTop()).isEqualTo(12 + 65 - 40 + 7);
    }

    @SuppressWarnings("unchecked") // The XML creates a ListView whose adapter is set here.
    private ListView<BaseAdapter> list(final boolean reverse, final boolean end) {
        final ListView<BaseAdapter> list =
                (ListView<BaseAdapter>)
                        mActivity
                                .getLayoutInflater()
                                .inflate(
                                        mobi.parchment.test.R.layout
                                                .surface_vertical_padded_list_view,
                                        mParent,
                                        false);
        list.setReverseLayout(reverse);
        list.setStackFromEnd(end);
        attach(list);
        return list;
    }

    private void attach(final AbstractAdapterView<BaseAdapter, ?> view) {
        mActivity.setContentView(mParent);
        mParent.removeAllViews();
        mParent.addView(view, new FrameLayout.LayoutParams(300, 300));
        view.setPadding(0, 12, 0, 28);
        view.setAdapter(mCards);
        layout(view);
    }

    private static boolean key(final View view, final int key) {
        return view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key));
    }

    private static View row(final AbstractAdapterView<?, ?> view, final int position) {
        return view.sceneLayout().getViewForPosition(position);
    }

    private static void layout(final View view) {
        final int spec = View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY);
        view.forceLayout();
        view.measure(spec, spec);
        view.layout(0, 0, 300, 300);
    }

    private static final class Cards extends BaseAdapter {
        private int mCount = 40;

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return 500 + position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            if (recycled != null) return recycled;
            final Button row = new Button(parent.getContext());
            row.setFocusableInTouchMode(true);
            row.setLayoutParams(new ViewGroup.LayoutParams(80, 80));
            return row;
        }
    }
}
