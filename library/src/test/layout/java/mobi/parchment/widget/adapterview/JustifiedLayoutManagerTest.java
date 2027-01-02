// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.content.pm.ApplicationInfo;
import android.os.Parcelable;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo.CollectionInfo;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.justifiedgridview.JustifiedGridView;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryItemAspectRatios;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class JustifiedLayoutManagerTest {
    private FrameLayout mRoot;
    private JustifiedGridView<Rows> mView;
    private Rows mRows;

    @Before
    public void attach() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        mRoot = new FrameLayout(activity);
        activity.setContentView(mRoot);
        create();
        mRows = new Rows();
        mView.setAdapter(mRows);
    }

    private void create() {
        final View inflated = View.inflate(mRoot.getContext(), R.layout.justified_grid, null);
        mView = inflated.findViewById(R.id.justified_grid);
        mRoot.addView(mView);
        mView.setPadding(8, 6, 12, 14);
    }

    @Test
    public void squareCardsFillTheFirstRowAndThePartialRowKeepsItsTargetHeight() {
        final int target = Math.round(120 * mView.getResources().getDisplayMetrics().density);
        final int width = target * 2 + 4 + 20;
        final int height = target * 2 + 4 + 20;
        assertThat(mView.getTargetRowHeight()).isEqualTo(target);
        resize(width, height);
        assertThat(mView.getChildCount()).isEqualTo(3);
        final View first = mView.getChildAt(0);
        final View second = mView.getChildAt(1);
        final View last = mView.getChildAt(2);
        assertThat(first.getLeft()).isEqualTo(8);
        assertThat(first.getTop()).isEqualTo(6);
        assertThat(second.getRight()).isEqualTo(width - 12);
        assertThat(second.getTop()).isEqualTo(first.getTop());
        assertThat(last.getTop()).isEqualTo(first.getBottom() + 4);
        assertThat(last.getMeasuredWidth()).isEqualTo(target);
        assertThat(last.getMeasuredHeight()).isEqualTo(target);
        assertThat(last.getLeft()).isEqualTo(first.getLeft());
    }

    @Test
    public void legacyAspectRatioAdaptersAndDirectJumpsBindOnlyTheLandingWindow() {
        final Photos photos = new Photos();
        photos.mCount = 1000;
        mView.setAdapter(photos);
        mView.setTargetRowHeight(50);
        mView.setSelection(900);
        resize(124, 120);
        assertThat(mView.getSelectedItemPosition()).isEqualTo(900);
        assertThat(row(900).getTop()).isEqualTo(6);
        for (final int position : photos.mBinds) {
            assertThat(position).isBetween(898, 905);
        }
        host().scrollForInput(Integer.MIN_VALUE);
        assertThat(mView.getLastVisiblePosition()).isEqualTo(999);
        assertThat(mView.canScrollVertically(1)).isFalse();
        host().scrollForInput(Integer.MAX_VALUE);
        assertThat(mView.canScrollVertically(-1)).isFalse();
        assertThat(row(0).getWidth()).isEqualTo(104);
        assertThat(row(0).getHeight()).isEqualTo(46);
    }

    @Test
    public void focusAndSelectionFollowStableIdsAcrossRatioAndRangeEditsAndSavedState() {
        final Photos photos = new Photos();
        photos.mCount = 100;
        mView.setAdapter(photos);
        mView.setTargetRowHeight(50);
        mView.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        mView.setSelection(20);
        resize(124, 220);
        final View focused = row(23);
        focused.setFocusableInTouchMode(true);
        assertThat(focused.requestFocus()).isTrue();
        final int top = focused.getTop();
        photos.mWide = false;
        photos.notifyItemRangeChanged(0, 1, null);
        resize(124, 220);
        assertThat(row(23).getTop()).isEqualTo(top);
        photos.mShift++;
        photos.notifyItemRangeInserted(0, 1);
        resize(124, 220);
        assertThat(mView.getPositionForView(mView.findFocus())).isEqualTo(24);
        assertThat(row(24).getTop()).isEqualTo(top);
        assertThat(mView.getSelectedItemPosition()).isEqualTo(21);
        final int first = mView.getFirstVisiblePosition();
        final int anchor = row(first).getTop();
        final Parcelable state = host().onSaveInstanceState();
        mRoot.removeView(mView);
        create();
        mView.setTargetRowHeight(50);
        host().onRestoreInstanceState(state);
        mView.setAdapter(photos);
        resize(124, 220);
        assertThat(mView.getSelectedItemPosition()).isEqualTo(21);
        assertThat(row(first).getTop()).isEqualTo(anchor);
    }

    @Test
    public void targetAndWidthChangesRegroupAndRetainTheVisibleAnchor() {
        mRows.mCount = 100;
        mView.setTargetRowHeight(50);
        mView.setSelection(40);
        resize(124, 120);
        host().scrollForInput(-13);
        final int top = row(40).getTop();
        mView.setTargetRowHeight(40);
        resize(148, 120);
        assertThat(row(40).getTop()).isEqualTo(top);
        assertThat(row(40).getWidth()).isEqualTo(40);
        assertThat(row(40).getHeight()).isEqualTo(40);
        assertThat(mView.getSelectedItemPosition()).isEqualTo(40);
    }

    @Test
    public void overlappingWindowsKeepExistingViewsAndRecycleThoseThatLeave() {
        mRows.mCount = 100;
        mView.setTargetRowHeight(50);
        resize(124, 120);
        final View retained = row(2);
        mRows.mBinds.clear();
        host().scrollForInput(-54);
        assertThat(row(2)).isSameAs(retained);
        assertThat(row(0)).isNull();
        assertThat(mRows.mBinds).containsExactly(4, 5);
        assertThat(mRows.mReused).isGreaterThan(0);
    }

    @Test
    public void navigationChoosesTheNearestEnabledCenterAndSkipsDisabledRows() {
        final Photos photos = new Photos();
        photos.mCount = 10;
        photos.mDisabledStart = 3;
        photos.mDisabledEnd = 5;
        mView.setAdapter(photos);
        mView.setTargetRowHeight(50);
        resize(124, 120);
        mView.setSelection(2);
        assertThat(key(KeyEvent.KEYCODE_DPAD_RIGHT)).isFalse();
        assertThat(key(KeyEvent.KEYCODE_DPAD_DOWN)).isTrue();
        assertThat(mView.getSelectedItemPosition()).isEqualTo(6);
        resize(124, 120);
        assertThat(row(6).createAccessibilityNodeInfo().getCollectionItemInfo().getColumnIndex())
                .isEqualTo(1);
        assertThat(row(6).createAccessibilityNodeInfo().getCollectionItemInfo().getRowIndex())
                .isEqualTo(3);
        assertThat(key(KeyEvent.KEYCODE_DPAD_LEFT)).isTrue();
        assertThat(mView.getSelectedItemPosition()).isEqualTo(5);
        assertThat(key(KeyEvent.KEYCODE_DPAD_UP)).isTrue();
        assertThat(mView.getSelectedItemPosition()).isEqualTo(1);
    }

    @Test
    public void shortCollectionReportsItsRowsAndWidestRow() {
        mView.setTargetRowHeight(50);
        resize(124, 220);
        final CollectionInfo collection = mView.createAccessibilityNodeInfo().getCollectionInfo();
        assertThat(collection.getRowCount()).isEqualTo(2);
        assertThat(collection.getColumnCount()).isEqualTo(2);
    }

    @Test
    public void unknownCollectionDimensionsDoNotReadRatiosBeyondTheViewport() {
        final Photos photos = new Photos();
        photos.mCount = 1_000_000;
        mView.setAdapter(photos);
        mView.setTargetRowHeight(50);
        resize(124, 120);
        final int reads = photos.mReads;
        final CollectionInfo collection = mView.createAccessibilityNodeInfo().getCollectionInfo();
        assertThat(collection.getRowCount()).isEqualTo(-1);
        assertThat(collection.getColumnCount()).isEqualTo(-1);
        assertThat(photos.mReads).isEqualTo(reads);
        assertThat(reads).isLessThan(10);
    }

    @Test
    public void rtlMirrorsTheIncompleteRowAndNavigatesInPhysicalDirections() {
        mRoot.getContext().getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        mView.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        mView.setTargetRowHeight(50);
        resize(124, 140);
        assertThat(row(0).getRight()).isEqualTo(112);
        assertThat(row(1).getLeft()).isEqualTo(8);
        assertThat(row(2).getRight()).isEqualTo(112);
        assertThat(row(0).getLayoutDirection()).isEqualTo(View.LAYOUT_DIRECTION_RTL);
        assertThat(row(2).getLayoutDirection()).isEqualTo(View.LAYOUT_DIRECTION_RTL);
        mView.setSelection(0);
        assertThat(key(KeyEvent.KEYCODE_DPAD_LEFT)).isTrue();
        assertThat(mView.getSelectedItemPosition()).isEqualTo(1);
        assertThat(key(KeyEvent.KEYCODE_DPAD_RIGHT)).isTrue();
        assertThat(mView.getSelectedItemPosition()).isZero();
    }

    @Test
    public void ratioNotificationAbandonsAnObsoleteRowBeforeBinding() {
        final ShrinkingPhotos photos = new ShrinkingPhotos();
        photos.mCount = 100;
        mView.setAdapter(photos);
        mView.setTargetRowHeight(50);
        mView.setSelection(80);
        resize(124, 120);
        assertThat(mView.getCount()).isOne();
        assertThat(mView.getSelectedItemPosition()).isZero();
        assertThat(photos.mBinds).containsExactly(0);
        assertThat(row(0).getWidth()).isEqualTo(50);
    }

    @Test
    public void invalidTargetLeavesTheCurrentSettingIntact() {
        mView.setTargetRowHeight(42);
        try {
            mView.setTargetRowHeight(0);
            org.junit.Assert.fail("Expected a positive target height");
        } catch (final IllegalArgumentException expected) {
            assertThat(mView.getTargetRowHeight()).isEqualTo(42);
        }
    }

    private boolean key(final int keyCode) {
        return mView.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, keyCode));
    }

    private AbstractAdapterView<?, ?> host() {
        return mView;
    }

    private View row(final int position) {
        return host().sceneLayout().getViewForPosition(position);
    }

    private void resize(final int width, final int height) {
        mView.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        mView.layout(0, 0, width, height);
    }

    private static class Rows extends IncrementalAdapter {
        int mCount = 3;
        int mShift;
        int mReused;
        int mDisabledStart;
        int mDisabledEnd;
        final List<Integer> mBinds = new ArrayList<>();

        @Override
        public int getCount() {
            return mCount + mShift;
        }

        @Override
        public Object getItem(final int position) {
            return getItemId(position);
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
        public boolean isEnabled(final int position) {
            return position < mDisabledStart || position >= mDisabledEnd;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            mBinds.add(position);
            if (recycled != null) mReused++;
            final View item = recycled == null ? new View(parent.getContext()) : recycled;
            item.setLayoutParams(new ViewGroup.LayoutParams(13, 17));
            return item;
        }
    }

    private static final class Photos extends Rows implements MasonryItemAspectRatios {
        int mReads;
        boolean mWide = true;

        @Override
        public float getItemAspectRatio(final int position) {
            mReads++;
            return mWide && getItemId(position) == 0 ? 2.25f : 1f;
        }
    }

    private static final class ShrinkingPhotos extends Rows implements ItemAspectRatios {
        @Override
        public float getItemAspectRatio(final int position) {
            if (position >= getCount()) throw new IndexOutOfBoundsException();
            if (position == 25) {
                mCount = 1;
                notifyDataSetChanged();
                return Float.NaN;
            }
            return 1f;
        }
    }
}
