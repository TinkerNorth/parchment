// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import android.app.Activity;
import android.database.DataSetObserver;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public class ListLayoutManagerUpdatesTest {
    private static final int SIZE = 300;
    private static final int CARD = 64;
    private final Rows mRows = new Rows();
    private ListView<Rows> mList;
    private FrameLayout mContent;

    @Before
    public void attach() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        mContent = new FrameLayout(activity);
        activity.setContentView(mContent);
        final View inflated = View.inflate(activity, R.layout.surface_vertical_list_view, null);
        mList = inflated.findViewById(R.id.surface_vertical_list_view);
        mList.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        mList.setAdapter(mRows);
        mContent.addView(mList, new FrameLayout.LayoutParams(SIZE, SIZE));
        layout();
        assertThat(mList.getChildCount()).isEqualTo(5);
        mRows.mBinds.clear();
    }

    private void layout() {
        final int measure = View.MeasureSpec.makeMeasureSpec(SIZE, View.MeasureSpec.EXACTLY);
        mList.measure(measure, measure);
        mList.layout(0, 0, SIZE, SIZE);
    }

    @Test
    public void contentOnly_bindsOneOfFiveCardsWithNoLayout() {
        final View before = mList.getChildAt(2);
        mRows.notifyItemRangeChanged(2, 1, "badge");
        assertThat(mRows.mBinds).containsExactly(2);
        assertThat(before.getTag()).isEqualTo("badge");
        assertThat(mList.getChildAt(2)).isSameAs(before);
        assertThat(mList.isLayoutRequested()).isFalse();
    }

    @Test
    public void nullPayload_fullyBindsEachDrawnCardInRange() {
        mRows.notifyItemRangeChanged(3, 4, null);
        assertThat(mRows.mBinds).containsExactlyInAnyOrder(3, 4);
        assertThat(mList.isLayoutRequested()).isFalse();
    }

    @Test
    public void offscreenAndEmptyChanges_skipVisibleRows() {
        mRows.notifyItemRangeChanged(5, 2, "badge");
        mRows.notifyItemRangeChanged(0, 0, null);
        assertThat(mRows.mBinds).isEmpty();
        assertThat(mList.isLayoutRequested()).isFalse();
    }

    @Test
    public void changedSize_isMeasuredAtTheNextLayout() {
        mRows.notifyItemRangeChanged(1, 1, "grow");
        assertThat(mList.isLayoutRequested()).isTrue();
        layout();
        assertThat(mList.getChildAt(1).getHeight()).isEqualTo(2 * CARD);
        assertThat(mList.getChildAt(2).getTop()).isEqualTo(3 * CARD);
    }

    @Test
    public void differentType_rebuildsUsingACompatibleView() {
        mRows.mAlternateAt = 1;
        mRows.notifyItemRangeChanged(1, 1, "badge");
        layout();
        assertThat(mList.getChildAt(1).getId()).isEqualTo(Rows.ALTERNATE);
    }

    @Test
    public void replacedView_isAdmittedThroughNormalLayout() {
        mRows.mReplace = true;
        final View before = mList.getChildAt(2);
        mRows.notifyItemRangeChanged(2, 1, null);
        layout();
        assertThat(mList.getChildAt(2)).isNotSameAs(before);
    }

    @Test
    public void coalescedInsertMoveAndRemoval_keepAnchorSelectionAndFocusedDescendant() {
        final View focused = mList.getChildAt(2).findViewById(Rows.CHILD);
        assertThat(focused.requestFocus()).isTrue();
        mList.setSelection(2);
        layout();
        mRows.mIds.add(0, 99);
        mRows.notifyItemRangeInserted(0, 1);
        Collections.swap(mRows.mIds, 3, 4);
        mRows.notifyItemRangeMoved(3, 4, 1);
        mRows.mIds.remove(2);
        mRows.notifyItemRangeRemoved(2, 1);
        layout();

        assertThat(mList.getSelectedItemPosition()).isEqualTo(3);
        assertThat(mList.getSelectedItemId()).isEqualTo(12);
        assertThat(mList.getFirstVisiblePosition()).isEqualTo(1);
        assertThat(mList.getChildAt(0).getTop()).isZero();
        assertThat(mList.findFocus()).isSameAs(mList.getSelectedView().findViewById(Rows.CHILD));
    }

    @Test
    public void fullReorderWithStableIds_keepsTheSelectedItemAndAnchorAcrossTwoNotifications() {
        mList.setSelection(2);
        layout();
        Collections.reverse(mRows.mIds);
        mRows.notifyDataSetChanged();
        Collections.swap(mRows.mIds, 7, 2);
        mRows.notifyDataSetChanged();
        layout();

        assertThat(mList.getSelectedItemId()).isEqualTo(12);
        assertThat(mList.getSelectedItemPosition()).isEqualTo(5);
        assertThat(mList.getFirstVisiblePosition()).isEqualTo(2);
    }

    @Test
    public void removingTheSelectedItem_selectsTheFollowingItemOrTheNewLastOne() {
        mList.setSelection(2);
        layout();
        mRows.mIds.remove(2);
        mRows.notifyItemRangeRemoved(2, 1);
        assertThat(mList.getSelectedItemId()).isEqualTo(13);
        mRows.mIds.subList(1, mRows.getCount()).clear();
        mRows.notifyItemRangeRemoved(1, 6);
        assertThat(mList.getSelectedItemId()).isEqualTo(10);
    }

    @Test
    public void rangeMoveAcrossASelectionWithoutStableIds_mapsPositions() {
        mRows.mStable = false;
        mList.setSelection(2);
        layout();
        Collections.rotate(mRows.mIds.subList(1, 7), -2);
        mRows.notifyItemRangeMoved(1, 5, 2);
        assertThat(mList.getSelectedItemPosition()).isEqualTo(6);
        Collections.rotate(mRows.mIds.subList(0, 7), 2);
        mRows.notifyItemRangeMoved(5, 0, 2);
        assertThat(mList.getSelectedItemPosition()).isEqualTo(1);
    }

    @Test
    public void emptyAndRefill_updatesTheEmptyViewAndDropsSelection() {
        final View empty = new View(mList.getContext());
        mContent.addView(empty);
        mList.setEmptyView(empty);
        mList.setSelection(1);
        mRows.mIds.clear();
        mRows.notifyItemRangeRemoved(0, 8);
        assertThat(empty.getVisibility()).isEqualTo(View.VISIBLE);
        assertThat(mList.getSelectedItemPosition()).isEqualTo(-1);
        mRows.mIds.add(87);
        mRows.notifyItemRangeInserted(0, 1);
        layout();
        assertThat(empty.getVisibility()).isEqualTo(View.GONE);
        assertThat(mList.getChildCount()).isEqualTo(1);
    }

    @Test
    public void platformObservers_receiveOneChangePerEditAndUnregisterNormally() {
        final Counter counter = new Counter();
        mRows.registerDataSetObserver(counter);
        mRows.notifyItemRangeChanged(2, 1, null);
        mRows.unregisterDataSetObserver(counter);
        mRows.notifyItemRangeChanged(2, 1, null);
        assertThat(counter.mChanges).isEqualTo(1);
    }

    @Test
    public void oldAdapterNotificationsAfterReplacementLeaveTheNewViewsAlone() {
        final Rows replacement = new Rows();
        mList.setAdapter(replacement);
        layout();
        replacement.mBinds.clear();
        mRows.notifyItemRangeChanged(0, 1, "old");
        assertThat(replacement.mBinds).isEmpty();
        assertThat(mList.getChildAt(0).getTag()).isEqualTo(10);
    }

    @Test
    public void invalidRangeFailsBeforeAnObserverUsesIt() {
        assertThatIllegalArgumentException().isThrownBy(this::changePastEnd);
        assertThatIllegalArgumentException().isThrownBy(this::changeWithOverflow);
        assertThatIllegalArgumentException().isThrownBy(this::moveBeforeStart);
    }

    @Test
    public void prependAndRemoveBeforeDrawnWindow_retainEveryCardWithoutBindOrLayout() {
        mList.setSelection(2);
        layout();
        final View first = mList.getChildAt(0);
        final View last = mList.getChildAt(4);
        final int top = first.getTop();
        mRows.mBinds.clear();
        mRows.mLayoutCalls = 0;
        mRows.mIds.add(0, 98);
        mRows.notifyItemRangeInserted(0, 1);
        layout();
        assertThat(Arrays.asList(mRows.mBinds.size(), mRows.mLayoutCalls)).containsExactly(0, 0);
        assertThat(mList.getChildAt(0)).isSameAs(first);
        assertThat(mList.getChildAt(4)).isSameAs(last);
        assertThat(first.getTop()).isEqualTo(top);
        assertThat(mList.getPositionForView(first)).isEqualTo(1);
        assertThat(mList.getSelectedItemPosition()).isEqualTo(3);
        assertThat(mList.isLayoutRequested()).isFalse();
        mRows.mIds.remove(0);
        mRows.notifyItemRangeRemoved(0, 1);
        assertThat(mList.getPositionForView(first)).isZero();
        assertThat(mList.getSelectedItemPosition()).isEqualTo(2);
        assertThat(mList.getSelectedItemId()).isEqualTo(12);
        assertThat(mList.isLayoutRequested()).isFalse();
        assertThat(mRows.mBinds).isEmpty();
    }

    @Test
    public void appendPastTheWindow_reusesEveryCardWithoutBindsOrLayout() {
        final View last = mList.getChildAt(4);
        mRows.mLayoutCalls = 0;
        mRows.mIds.add(99);
        mRows.notifyItemRangeInserted(8, 1);
        layout();
        assertThat(Arrays.asList(mRows.mBinds.size(), mRows.mLayoutCalls)).containsExactly(0, 0);
        assertThat(mList.getChildAt(4)).isSameAs(last);
        assertThat(mRows.mBinds).isEmpty();
        assertThat(mList.isLayoutRequested()).isFalse();
    }

    @Test
    public void shiftedRowType_rebindsThroughTheCompatibleTypePool() {
        mRows.mAlternateAt = 1;
        mRows.notifyItemRangeChanged(1, 1, null);
        layout();
        mRows.mIds.add(0, 51);
        mRows.notifyItemRangeInserted(0, 1);
        assertThat(mList.isLayoutRequested()).isTrue();
        layout();
        assertThat(mList.getChildAt(0).getId()).isEqualTo(Rows.ALTERNATE);
    }

    @Test
    public void appendToAWindowWithRoom_admitsTheNewItem() {
        mRows.mIds.subList(2, 8).clear();
        mRows.notifyItemRangeRemoved(2, 6);
        layout();
        mRows.mIds.add(20);
        mRows.notifyItemRangeInserted(2, 1);
        layout();
        assertThat(mList.getChildCount()).isEqualTo(3);
    }

    @Test
    public void moveInsideTheWindow_changesOrderAndKeepsSelectedIdentity() {
        mList.setSelection(2);
        layout();
        Collections.swap(mRows.mIds, 2, 3);
        mRows.notifyItemRangeMoved(2, 3, 1);
        layout();
        assertThat(mList.getChildAt(2).getTag()).isEqualTo(13);
        assertThat(mList.getChildAt(3).getTag()).isEqualTo(12);
        assertThat(mList.getSelectedItemPosition()).isEqualTo(3);
    }

    private void changePastEnd() {
        mRows.notifyItemRangeChanged(8, 1, null);
    }

    private void changeWithOverflow() {
        mRows.notifyItemRangeInserted(2, Integer.MAX_VALUE);
    }

    private void moveBeforeStart() {
        mRows.notifyItemRangeMoved(-1, 2, 1);
    }

    private static final class Counter extends DataSetObserver {
        private int mChanges;

        @Override
        public void onChanged() {
            mChanges++;
        }
    }

    private static final class CountedRow extends FrameLayout {
        private final Rows mRows;

        private CountedRow(final ViewGroup parent, final Rows rows) {
            super(parent.getContext());
            mRows = rows;
        }

        @Override
        protected void onLayout(
                final boolean changed,
                final int left,
                final int top,
                final int right,
                final int bottom) {
            mRows.mLayoutCalls++;
            super.onLayout(changed, left, top, right, bottom);
        }
    }

    private static final class Rows extends IncrementalAdapter {
        private int mLayoutCalls;
        private static final int CHILD = 0x2030001;
        private static final int ORDINARY = 0x2030002;
        private static final int ALTERNATE = 0x2030003;
        private final List<Integer> mIds =
                new ArrayList<>(Arrays.asList(10, 11, 12, 13, 14, 15, 16, 17));
        private final List<Integer> mBinds = new ArrayList<>();
        private int mAlternateAt = -1;
        private boolean mReplace;
        private boolean mStable = true;

        @Override
        public int getCount() {
            return mIds.size();
        }

        @Override
        public Integer getItem(final int position) {
            return mIds.get(position);
        }

        @Override
        public long getItemId(final int position) {
            return getItem(position);
        }

        @Override
        public boolean hasStableIds() {
            return mStable;
        }

        @Override
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(final int position) {
            return position == mAlternateAt ? 1 : 0;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            mBinds.add(position);
            final int type = getItemViewType(position);
            final int expectedId = type == 0 ? ORDINARY : ALTERNATE;
            final FrameLayout row;
            if (recycled == null || mReplace) {
                row = new CountedRow(parent, this);
                row.setLayoutParams(new ViewGroup.LayoutParams(CARD, CARD));
                row.setId(expectedId);
                final View child = new View(parent.getContext());
                child.setId(CHILD);
                child.setFocusableInTouchMode(true);
                row.addView(child);
            } else {
                row = (FrameLayout) recycled;
                assertThat(row.getId()).isEqualTo(expectedId);
            }
            row.setTag(getItem(position));
            return row;
        }

        @Override
        public View getView(
                final int position, final View view, final ViewGroup parent, final Object payload) {
            if (payload == null) return getView(position, view, parent);
            mBinds.add(position);
            view.setTag(payload);
            if ("grow".equals(payload)) {
                view.setLayoutParams(new ViewGroup.LayoutParams(CARD, CARD * 2));
            }
            return view;
        }
    }
}
