// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class PressedStateLifecycleTest {
    private static final int VIEWPORT_SIZE = 300;
    private static final int ROW_HEIGHT = 100;
    private static final int ITEM_COUNT = 20;
    private static final long TIMER_MARGIN_MS = 10L;
    private static final long ID_BASE = 2_000L;

    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mActivity =
                Robolectric.buildActivity(Activity.class)
                        .setup()
                        .visible()
                        .windowFocusChanged(true)
                        .get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
    }

    @Test
    public void rapidSecondTapOnDifferentRow_keepsSecondRowTrackedAndPressedUntilSecondTimer() {
        final RowsAdapter adapter = new RowsAdapter(ITEM_COUNT, VIEWPORT_SIZE, ROW_HEIGHT);
        final ListView<RowsAdapter> listView = mountListView(adapter);
        final View row0 = viewAtPosition(listView, 0);
        final View row1 = viewAtPosition(listView, 1);
        final View row2 = viewAtPosition(listView, 2);
        final long duration = ViewConfiguration.getPressedStateDuration();
        final long halfDuration = Math.max(1L, duration / 2L);

        listView.onClick(row0);
        assertThat(row0.isPressed()).isTrue();

        advanceMillis(halfDuration);
        listView.onClick(row1);
        assertThat(row0.isPressed()).isFalse();
        assertThat(row1.isPressed()).isTrue();

        advanceMillis(duration - halfDuration + TIMER_MARGIN_MS);
        assertThat(row1.isPressed()).isTrue();

        listView.onClick(row2);
        assertThat(row1.isPressed()).isFalse();
        assertThat(row2.isPressed()).isTrue();

        advanceMillis(duration + TIMER_MARGIN_MS);
        assertThat(row2.isPressed()).isFalse();
    }

    @Test
    public void rapidSecondTapOnSameRow_resetsPressedTimerAndDoesNotUnpressEarly() {
        final RowsAdapter adapter = new RowsAdapter(ITEM_COUNT, VIEWPORT_SIZE, ROW_HEIGHT);
        final ListView<RowsAdapter> listView = mountListView(adapter);
        final View row0 = viewAtPosition(listView, 0);
        final long duration = ViewConfiguration.getPressedStateDuration();
        final long halfDuration = Math.max(1L, duration / 2L);

        listView.onClick(row0);
        assertThat(row0.isPressed()).isTrue();

        advanceMillis(halfDuration);
        listView.onClick(row0);
        assertThat(row0.isPressed()).isTrue();

        advanceMillis(duration - halfDuration + TIMER_MARGIN_MS);
        assertThat(row0.isPressed()).isTrue();

        advanceMillis(halfDuration + TIMER_MARGIN_MS);
        assertThat(row0.isPressed()).isFalse();
    }

    @Test
    public void recyclingPressedRowBeforeTimerFires_clearsPressedImmediatelyAndCancelsCallback() {
        final RowsAdapter adapter = new RowsAdapter(ITEM_COUNT, VIEWPORT_SIZE, ROW_HEIGHT);
        final ListView<RowsAdapter> listView = mountListView(adapter);
        final View row0 = viewAtPosition(listView, 0);
        final long duration = ViewConfiguration.getPressedStateDuration();

        listView.onClick(row0);
        assertThat(row0.isPressed()).isTrue();

        listView.scrollByPixels(ROW_HEIGHT * 4);
        assertThat(row0.isPressed()).isFalse();

        row0.setPressed(true);
        advanceMillis(duration + TIMER_MARGIN_MS);
        assertThat(row0.isPressed()).isTrue();
    }

    @Test
    public void normalDetachFromWindow_clearsPressedStateAndRemovesPendingCallback() {
        final RowsAdapter adapter = new RowsAdapter(ITEM_COUNT, VIEWPORT_SIZE, ROW_HEIGHT);
        final ListView<RowsAdapter> listView = mountListView(adapter);
        final View row0 = viewAtPosition(listView, 0);
        final long duration = ViewConfiguration.getPressedStateDuration();

        listView.onClick(row0);
        assertThat(row0.isPressed()).isTrue();

        mRoot.removeView(listView);
        assertThat(row0.isPressed()).isFalse();

        row0.setPressed(true);
        advanceMillis(duration + TIMER_MARGIN_MS);
        assertThat(row0.isPressed()).isTrue();
    }

    @Test
    public void parentBoundCacheDetach_clearsPressedStateAndCancelsCallbackBeforePreserving() {
        final FrameLayout container = new FrameLayout(mActivity);
        final RowsAdapter adapter = new RowsAdapter(ITEM_COUNT, VIEWPORT_SIZE, ROW_HEIGHT);
        final ListView<RowsAdapter> listView = inflateListView();
        container.addView(listView, VIEWPORT_SIZE, VIEWPORT_SIZE);
        mRoot.addView(container, VIEWPORT_SIZE, VIEWPORT_SIZE);
        listView.setAdapter(adapter);
        measureAndLayout(container, VIEWPORT_SIZE, VIEWPORT_SIZE);
        advanceMillis(32L);

        final View row0 = viewAtPosition(listView, 0);
        final long duration = ViewConfiguration.getPressedStateDuration();
        listView.onClick(row0);
        assertThat(row0.isPressed()).isTrue();

        ParentBoundCachePreserver.enterParentBoundCache(container);
        mRoot.removeView(container);

        final AbstractAdapterView<?, ?> host = listView;
        assertThat(host.mBoundCachePreserver.isPreserved()).isTrue();
        assertThat(row0.isPressed()).isFalse();

        row0.setPressed(true);
        advanceMillis(duration + TIMER_MARGIN_MS);
        assertThat(row0.isPressed()).isTrue();
    }

    @Test
    public void adapterSwapNullAdapterAndGridPatternClear_clearPressedStateAndCancelCallback() {
        final RowsAdapter firstAdapter = new RowsAdapter(ITEM_COUNT, VIEWPORT_SIZE, ROW_HEIGHT);
        final ListView<RowsAdapter> listView = mountListView(firstAdapter);
        final long duration = ViewConfiguration.getPressedStateDuration();

        final View firstRow = viewAtPosition(listView, 0);
        listView.onClick(firstRow);
        assertThat(firstRow.isPressed()).isTrue();

        final RowsAdapter replacementAdapter =
                new RowsAdapter(ITEM_COUNT, VIEWPORT_SIZE, ROW_HEIGHT);
        listView.setAdapter(replacementAdapter);
        assertThat(firstRow.isPressed()).isFalse();
        firstRow.setPressed(true);
        advanceMillis(duration + TIMER_MARGIN_MS);
        assertThat(firstRow.isPressed()).isTrue();

        measureAndLayout(listView, VIEWPORT_SIZE, VIEWPORT_SIZE);
        final View replacedRow = viewAtPosition(listView, 0);
        listView.onClick(replacedRow);
        assertThat(replacedRow.isPressed()).isTrue();

        listView.setAdapter(null);
        assertThat(replacedRow.isPressed()).isFalse();
        replacedRow.setPressed(true);
        advanceMillis(duration + TIMER_MARGIN_MS);
        assertThat(replacedRow.isPressed()).isTrue();

        final GridPatternView<RowsAdapter> patternView = mountGridPatternView();
        final View tile0 = viewAtPosition(patternView, 0);
        patternView.onClick(tile0);
        assertThat(tile0.isPressed()).isTrue();

        patternView.clear();
        assertThat(tile0.isPressed()).isFalse();
        tile0.setPressed(true);
        advanceMillis(duration + TIMER_MARGIN_MS);
        assertThat(tile0.isPressed()).isTrue();
    }

    @Test
    public void reentrantSetPressedFalseListener_preservesNewlyPressedRowAndExpiresItCleanly() {
        final RowsAdapter adapter = new RowsAdapter(ITEM_COUNT, VIEWPORT_SIZE, ROW_HEIGHT);
        final ListView<RowsAdapter> listView = mountListView(adapter);
        final PressableRow row0 = (PressableRow) viewAtPosition(listView, 0);
        final PressableRow row1 = (PressableRow) viewAtPosition(listView, 1);
        final PressableRow row2 = (PressableRow) viewAtPosition(listView, 2);
        final long duration = ViewConfiguration.getPressedStateDuration();

        listView.onClick(row0);
        assertThat(row0.isPressed()).isTrue();

        final ReentrantClickOnUnpress reentrant =
                new ReentrantClickOnUnpress(listView.sceneLayout(), row1, 1, adapter.getItemId(1));
        row0.setOnUnpressAction(reentrant);

        advanceMillis(duration + TIMER_MARGIN_MS);
        assertThat(reentrant.mInvocations).isEqualTo(1);
        assertThat(row0.isPressed()).isFalse();
        assertThat(row1.isPressed()).isTrue();

        listView.onClick(row2);
        assertThat(row1.isPressed()).isFalse();
        assertThat(row2.isPressed()).isTrue();

        advanceMillis(duration + TIMER_MARGIN_MS);
        assertThat(row2.isPressed()).isFalse();
    }

    @Test
    public void onItemClickWithNullView_clearsPreviousPressedRowWithoutThrowing() {
        final RowsAdapter adapter = new RowsAdapter(ITEM_COUNT, VIEWPORT_SIZE, ROW_HEIGHT);
        final ListView<RowsAdapter> listView = mountListView(adapter);
        final View row0 = viewAtPosition(listView, 0);
        final long duration = ViewConfiguration.getPressedStateDuration();

        listView.onClick(row0);
        assertThat(row0.isPressed()).isTrue();

        listView.sceneLayout().onItemClick(null, 0, 0L);
        assertThat(row0.isPressed()).isFalse();

        row0.setPressed(true);
        advanceMillis(duration + TIMER_MARGIN_MS);
        assertThat(row0.isPressed()).isTrue();
    }

    @SuppressWarnings("unchecked") // Test helper inflating typed Parchment ListView layout.
    private ListView<RowsAdapter> inflateListView() {
        final View inflated =
                mActivity
                        .getLayoutInflater()
                        .inflate(R.layout.surface_vertical_list_view, mRoot, false);
        return (ListView<RowsAdapter>) inflated.findViewById(R.id.surface_vertical_list_view);
    }

    private ListView<RowsAdapter> mountListView(final RowsAdapter adapter) {
        mRoot.removeAllViews();
        final ListView<RowsAdapter> listView = inflateListView();
        mRoot.addView(listView, VIEWPORT_SIZE, VIEWPORT_SIZE);
        listView.setAdapter(adapter);
        measureAndLayout(listView, VIEWPORT_SIZE, VIEWPORT_SIZE);
        advanceMillis(32L);
        return listView;
    }

    @SuppressWarnings("unchecked") // Test helper inflating typed Parchment GridPatternView layout.
    private GridPatternView<RowsAdapter> mountGridPatternView() {
        mRoot.removeAllViews();
        final View inflated =
                mActivity
                        .getLayoutInflater()
                        .inflate(R.layout.surface_grid_pattern_view, mRoot, false);
        final GridPatternView<RowsAdapter> patternView =
                (GridPatternView<RowsAdapter>)
                        inflated.findViewById(R.id.surface_grid_pattern_view);
        final List<GridPatternItemDefinition> group = new ArrayList<>();
        group.add(new GridPatternItemDefinition(0, 0, 1, 1));
        group.add(new GridPatternItemDefinition(1, 0, 1, 1));
        patternView.addGridPatternGroupDefinition(group);
        mRoot.addView(patternView, VIEWPORT_SIZE, 200);
        patternView.setAdapter(new RowsAdapter(ITEM_COUNT, 100, 100));
        measureAndLayout(patternView, VIEWPORT_SIZE, 200);
        advanceMillis(32L);
        return patternView;
    }

    private static void measureAndLayout(final View view, final int width, final int height) {
        final int widthSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY);
        final int heightSpec = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY);
        view.measure(widthSpec, heightSpec);
        view.layout(0, 0, width, height);
    }

    private static View viewAtPosition(final AbstractAdapterView<?, ?> view, final int position) {
        final int count = view.getChildCount();
        for (int index = 0; index < count; index++) {
            final View child = view.getChildAt(index);
            if (view.getPositionForView(child) == position) {
                return child;
            }
        }
        return null;
    }

    private static void advanceMillis(final long millis) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis));
    }

    private static final class ReentrantClickOnUnpress implements Runnable {
        private final LayoutManager<?> mLayoutManager;
        private final View mTargetView;
        private final int mPosition;
        private final long mItemId;
        private int mInvocations;

        private ReentrantClickOnUnpress(
                final LayoutManager<?> layoutManager,
                final View targetView,
                final int position,
                final long itemId) {
            mLayoutManager = layoutManager;
            mTargetView = targetView;
            mPosition = position;
            mItemId = itemId;
        }

        @Override
        public void run() {
            mInvocations++;
            mLayoutManager.onItemClick(mTargetView, mPosition, mItemId);
        }
    }

    private static final class PressableRow extends View {
        private Runnable mOnUnpressAction;

        private PressableRow(final Context context) {
            super(context);
        }

        private void setOnUnpressAction(final Runnable action) {
            mOnUnpressAction = action;
        }

        @Override
        public void setPressed(final boolean pressed) {
            final boolean wasPressed = isPressed();
            super.setPressed(pressed);
            if (wasPressed && !pressed && mOnUnpressAction != null) {
                final Runnable action = mOnUnpressAction;
                mOnUnpressAction = null;
                action.run();
            }
        }
    }

    private static final class RowsAdapter extends BaseAdapter {
        private final int mCount;
        private final int mWidth;
        private final int mHeight;

        private RowsAdapter(final int count, final int width, final int height) {
            mCount = count;
            mWidth = width;
            mHeight = height;
        }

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
            return ID_BASE + position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final PressableRow row =
                    convertView instanceof PressableRow
                            ? (PressableRow) convertView
                            : new PressableRow(parent.getContext());
            row.setLayoutParams(new ViewGroup.LayoutParams(mWidth, mHeight));
            return row;
        }
    }
}
