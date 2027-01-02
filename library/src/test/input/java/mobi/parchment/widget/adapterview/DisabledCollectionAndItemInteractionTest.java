// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.justifiedgridview.JustifiedGridView;
import mobi.parchment.widget.adapterview.listview.ListView;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class DisabledCollectionAndItemInteractionTest {
    private static final int VIEWPORT_SIZE = 300;
    private static final int HORIZONTAL_VIEWPORT_WIDTH = 320;
    private static final int HORIZONTAL_VIEWPORT_HEIGHT = 200;
    private static final int VERTICAL_ITEM_HEIGHT = 100;
    private static final int SNAPPING_ITEM_HEIGHT = 60;
    private static final int GRID_ITEM_SIZE = 100;
    private static final int ITEM_COUNT = 20;
    private static final int DRAG_STEPS = 4;
    private static final float DRAG_STEP_PX = 25f;
    private static final float FLING_STEP_PX = 45f;
    private static final long DRAG_STEP_INTERVAL_MS = 25L;
    private static final long FLING_STEP_INTERVAL_MS = 8L;
    private static final long TAP_UP_DELAY_MS = 16L;
    private static final long SHOW_PRESS_MARGIN_MS = 20L;
    private static final long LONG_PRESS_MARGIN_MS = 100L;
    private static final long SETTLE_ADVANCE_MS = 400L;
    private static final long ID_BASE = 1_000L;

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
    public void disabledListView_blocksTouchDragAndFling_andReEnablingRestoresThem() {
        final RowsAdapter adapter =
                new RowsAdapter(ITEM_COUNT, VIEWPORT_SIZE, VERTICAL_ITEM_HEIGHT);
        final ListView<RowsAdapter> listView =
                mountInflated(
                        R.layout.surface_vertical_list_view, adapter, VIEWPORT_SIZE, VIEWPORT_SIZE);
        final int initialScroll = scrollOffsetVertical(listView);

        listView.setEnabled(false);

        final boolean dragHandledWhileDisabled =
                dragVertical(listView, 150f, 220f, DRAG_STEP_PX, DRAG_STEP_INTERVAL_MS);
        assertThat(dragHandledWhileDisabled).isFalse();
        assertThat(scrollOffsetVertical(listView)).isEqualTo(initialScroll);
        assertThat(listView.getScrollItemState().getScrollState()).isEqualTo(ScrollState.idle);

        final boolean flingHandledWhileDisabled =
                flingVertical(listView, 150f, 240f, FLING_STEP_PX, FLING_STEP_INTERVAL_MS);
        advanceMillis(SETTLE_ADVANCE_MS);
        assertThat(flingHandledWhileDisabled).isFalse();
        assertThat(scrollOffsetVertical(listView)).isEqualTo(initialScroll);
        assertThat(listView.getScrollItemState().getScrollState()).isEqualTo(ScrollState.idle);

        listView.setEnabled(true);

        final boolean dragHandledAfterReEnable =
                dragVertical(listView, 150f, 220f, DRAG_STEP_PX, DRAG_STEP_INTERVAL_MS);
        final int scrollAfterDrag = scrollOffsetVertical(listView);
        assertThat(dragHandledAfterReEnable).isTrue();
        assertThat(scrollAfterDrag).isGreaterThan(initialScroll);

        final boolean flingHandledAfterReEnable =
                flingVertical(listView, 150f, 240f, FLING_STEP_PX, FLING_STEP_INTERVAL_MS);
        assertThat(flingHandledAfterReEnable).isTrue();
        final ScrollState stateAfterRelease = listView.getScrollItemState().getScrollState();
        advanceMillis(SETTLE_ADVANCE_MS);
        final int scrollAfterFling = scrollOffsetVertical(listView);
        assertThat(stateAfterRelease).isEqualTo(ScrollState.settling);
        assertThat(scrollAfterFling).isGreaterThan(scrollAfterDrag);
    }

    @Test
    public void
            disabledListView_blocksPressItemClickItemLongClickAndCheckedToggle_andReEnablingRestoresThem() {
        final RowsAdapter adapter =
                new RowsAdapter(ITEM_COUNT, VIEWPORT_SIZE, VERTICAL_ITEM_HEIGHT);
        final ListView<RowsAdapter> listView =
                mountInflated(
                        R.layout.surface_vertical_list_view, adapter, VIEWPORT_SIZE, VIEWPORT_SIZE);
        final RecordingCallbacks callbacks = installCallbacks(listView);
        listView.setMultiSelectEnabled(true);
        final View firstRow = viewAtPosition(listView, 0);
        final long firstId = adapter.getItemId(0);

        listView.setEnabled(false);

        final boolean pressHandled = holdUntilShowPressAndCancel(listView, firstRow);
        assertThat(pressHandled).isFalse();
        assertThat(firstRow.isPressed()).isFalse();

        final boolean tapHandled = tapView(listView, firstRow);
        assertThat(tapHandled).isFalse();
        assertThat(callbacks.mClickedPositions).isEmpty();
        assertThat(listView.getCheckedItemIds()).isEmpty();
        assertThat(firstRow.isActivated()).isFalse();
        assertThat(callbacks.mCheckedCounts).isEmpty();

        final boolean longPressHandled = longPressView(listView, firstRow);
        assertThat(longPressHandled).isFalse();
        assertThat(callbacks.mLongClickedPositions).isEmpty();

        listView.onClick(firstRow);
        assertThat(listView.onLongClick(firstRow)).isFalse();
        assertThat(listView.performItemClick(firstRow, 0, firstId)).isFalse();
        assertThat(dispatchDirectTouchAndInterceptDown(listView, firstRow)).isFalse();
        assertThat(callbacks.mClickedPositions).isEmpty();
        assertThat(callbacks.mLongClickedPositions).isEmpty();
        assertThat(listView.getCheckedItemIds()).isEmpty();

        listView.setEnabled(true);

        final boolean pressedAfterReEnable = holdUntilShowPressAndRecordPressed(listView, firstRow);
        assertThat(pressedAfterReEnable).isTrue();

        final boolean tapAfterReEnable = tapView(listView, firstRow);
        assertThat(tapAfterReEnable).isTrue();
        assertThat(callbacks.mClickedPositions).containsExactly(0);
        assertThat(listView.getCheckedItemIds()).containsExactly(firstId);
        assertThat(firstRow.isActivated()).isTrue();
        assertThat(callbacks.mCheckedCounts).containsExactly(1);

        final boolean longPressAfterReEnable = longPressView(listView, firstRow);
        assertThat(longPressAfterReEnable).isTrue();
        assertThat(callbacks.mLongClickedPositions).containsExactly(0);
    }

    @Test
    public void disablingListViewMidGesture_clearsPressedStateAndBlocksStaleRelease() {
        final RowsAdapter adapter =
                new RowsAdapter(ITEM_COUNT, VIEWPORT_SIZE, VERTICAL_ITEM_HEIGHT);
        final ListView<RowsAdapter> listView =
                mountInflated(
                        R.layout.surface_vertical_list_view, adapter, VIEWPORT_SIZE, VIEWPORT_SIZE);
        final RecordingCallbacks callbacks = installCallbacks(listView);
        listView.setMultiSelectEnabled(true);
        final View firstRow = viewAtPosition(listView, 0);
        final float centerX = centerX(firstRow);
        final float centerY = centerY(firstRow);

        final long firstDown = SystemClock.uptimeMillis();
        sendTouch(listView, firstDown, firstDown, MotionEvent.ACTION_DOWN, centerX, centerY);
        advanceMillis(ViewConfiguration.getTapTimeout() + SHOW_PRESS_MARGIN_MS);
        assertThat(firstRow.isPressed()).isTrue();

        listView.setEnabled(false);
        assertThat(firstRow.isPressed()).isFalse();

        final boolean upWhileDisabled =
                sendTouch(
                        listView,
                        firstDown,
                        SystemClock.uptimeMillis(),
                        MotionEvent.ACTION_UP,
                        centerX,
                        centerY);
        assertThat(upWhileDisabled).isFalse();
        assertThat(callbacks.mClickedPositions).isEmpty();
        assertThat(listView.getCheckedItemIds()).isEmpty();

        listView.setEnabled(true);
        final long secondDown = SystemClock.uptimeMillis();
        sendTouch(listView, secondDown, secondDown, MotionEvent.ACTION_DOWN, centerX, centerY);
        advanceMillis(ViewConfiguration.getTapTimeout() + SHOW_PRESS_MARGIN_MS);
        assertThat(firstRow.isPressed()).isTrue();

        listView.setEnabled(false);
        assertThat(firstRow.isPressed()).isFalse();
        listView.setEnabled(true);
        sendTouch(
                listView,
                secondDown,
                SystemClock.uptimeMillis(),
                MotionEvent.ACTION_UP,
                centerX,
                centerY);
        assertThat(callbacks.mClickedPositions).isEmpty();
        assertThat(listView.getCheckedItemIds()).isEmpty();

        tapView(listView, firstRow);
        assertThat(callbacks.mClickedPositions).containsExactly(0);
        assertThat(listView.getCheckedItemIds()).containsExactly(adapter.getItemId(0));
    }

    @Test
    public void
            disabledListAdapterItem_blocksPressClickLongClickAndCheckedToggle_whileEnabledSiblingsAndScrollWork() {
        final RowsAdapter adapter =
                new RowsAdapter(ITEM_COUNT, VIEWPORT_SIZE, VERTICAL_ITEM_HEIGHT);
        adapter.disablePosition(1);
        final ListView<RowsAdapter> listView =
                mountInflated(
                        R.layout.surface_vertical_list_view, adapter, VIEWPORT_SIZE, VIEWPORT_SIZE);
        final RecordingCallbacks callbacks = installCallbacks(listView);
        listView.setMultiSelectEnabled(true);

        final View enabledRow = viewAtPosition(listView, 0);
        final View disabledRow = viewAtPosition(listView, 1);

        final boolean disabledPressed = holdUntilShowPressAndRecordPressed(listView, disabledRow);
        assertThat(disabledPressed).isFalse();
        assertThat(disabledRow.isPressed()).isFalse();

        tapView(listView, disabledRow);
        longPressView(listView, disabledRow);
        listView.onClick(disabledRow);
        assertThat(listView.onLongClick(disabledRow)).isFalse();
        assertThat(listView.performItemClick(disabledRow, 1, adapter.getItemId(1))).isFalse();
        assertThat(callbacks.mClickedPositions).isEmpty();
        assertThat(callbacks.mLongClickedPositions).isEmpty();
        assertThat(listView.getCheckedItemIds()).isEmpty();
        assertThat(disabledRow.isActivated()).isFalse();

        final boolean enabledPressed = holdUntilShowPressAndRecordPressed(listView, enabledRow);
        assertThat(enabledPressed).isTrue();
        tapView(listView, enabledRow);
        longPressView(listView, enabledRow);
        assertThat(callbacks.mClickedPositions).containsExactly(0);
        assertThat(callbacks.mLongClickedPositions).containsExactly(0);
        assertThat(listView.getCheckedItemIds()).containsExactly(adapter.getItemId(0));
        assertThat(enabledRow.isActivated()).isTrue();

        final int scrollBeforeDrag = scrollOffsetVertical(listView);
        dragVertical(
                listView,
                centerX(disabledRow),
                centerY(disabledRow),
                DRAG_STEP_PX,
                DRAG_STEP_INTERVAL_MS);
        assertThat(scrollOffsetVertical(listView)).isGreaterThan(scrollBeforeDrag);
    }

    @Test
    public void disabledListAdapterItem_withDefaultAreAllItemsEnabledTrue_stillBlocksInteraction() {
        final RowsAdapter adapter =
                new RowsAdapter(ITEM_COUNT, VIEWPORT_SIZE, VERTICAL_ITEM_HEIGHT);
        adapter.disablePosition(1);
        adapter.forceAreAllItemsEnabledTrue();
        assertThat(adapter.areAllItemsEnabled()).isTrue();
        assertThat(adapter.isEnabled(1)).isFalse();
        final ListView<RowsAdapter> listView =
                mountInflated(
                        R.layout.surface_vertical_list_view, adapter, VIEWPORT_SIZE, VIEWPORT_SIZE);
        final RecordingCallbacks callbacks = installCallbacks(listView);
        final View disabledRow = viewAtPosition(listView, 1);

        assertThat(holdUntilShowPressAndRecordPressed(listView, disabledRow)).isFalse();
        tapView(listView, disabledRow);
        longPressView(listView, disabledRow);
        assertThat(callbacks.mClickedPositions).isEmpty();
        assertThat(callbacks.mLongClickedPositions).isEmpty();
    }

    @Test
    public void disabledListAdapterItem_inSnappingList_doesNotSnapOrClickWhenTapped() {
        final RowsAdapter adapter =
                new RowsAdapter(ITEM_COUNT, VIEWPORT_SIZE, SNAPPING_ITEM_HEIGHT);
        adapter.disablePosition(1);
        final ListView<RowsAdapter> listView =
                mountInflated(R.layout.settle_list_center, adapter, VIEWPORT_SIZE, VIEWPORT_SIZE);
        final RecordingCallbacks callbacks = installCallbacks(listView);

        final View disabledRow = viewAtPosition(listView, 1);
        final View enabledRow = viewAtPosition(listView, 2);
        assertThat(disabledRow).isNotNull();
        assertThat(enabledRow).isNotNull();
        final int initialScroll = scrollOffsetVertical(listView);

        tapView(listView, disabledRow);
        advanceMillis(SETTLE_ADVANCE_MS);
        assertThat(callbacks.mClickedPositions).isEmpty();
        assertThat(scrollOffsetVertical(listView)).isEqualTo(initialScroll);

        tapView(listView, enabledRow);
        advanceMillis(SETTLE_ADVANCE_MS);
        assertThat(callbacks.mClickedPositions).containsExactly(2);
        assertThat(scrollOffsetVertical(listView)).isGreaterThan(initialScroll);
    }

    @Test
    public void
            disabledRowView_blocksPressClickLongClickAndCheckedToggle_whileEnabledRowsAndScrollWork() {
        final RowsAdapter adapter =
                new RowsAdapter(ITEM_COUNT, VIEWPORT_SIZE, VERTICAL_ITEM_HEIGHT);
        adapter.disableRowView(1);
        final ListView<RowsAdapter> listView =
                mountInflated(
                        R.layout.surface_vertical_list_view, adapter, VIEWPORT_SIZE, VIEWPORT_SIZE);
        final RecordingCallbacks callbacks = installCallbacks(listView);
        listView.setMultiSelectEnabled(true);

        final View enabledRow = viewAtPosition(listView, 0);
        final View disabledRow = viewAtPosition(listView, 1);
        assertThat(adapter.isEnabled(1)).isTrue();
        assertThat(disabledRow.isEnabled()).isFalse();

        final boolean disabledPressed = holdUntilShowPressAndRecordPressed(listView, disabledRow);
        assertThat(disabledPressed).isFalse();
        assertThat(disabledRow.isPressed()).isFalse();

        tapView(listView, disabledRow);
        longPressView(listView, disabledRow);
        listView.onClick(disabledRow);
        assertThat(listView.onLongClick(disabledRow)).isFalse();
        assertThat(listView.performItemClick(disabledRow, 1, adapter.getItemId(1))).isFalse();
        assertThat(callbacks.mClickedPositions).isEmpty();
        assertThat(callbacks.mLongClickedPositions).isEmpty();
        assertThat(listView.getCheckedItemIds()).isEmpty();
        assertThat(disabledRow.isActivated()).isFalse();

        final boolean enabledPressed = holdUntilShowPressAndRecordPressed(listView, enabledRow);
        assertThat(enabledPressed).isTrue();
        tapView(listView, enabledRow);
        longPressView(listView, enabledRow);
        assertThat(callbacks.mClickedPositions).containsExactly(0);
        assertThat(callbacks.mLongClickedPositions).containsExactly(0);
        assertThat(listView.getCheckedItemIds()).containsExactly(adapter.getItemId(0));

        final int scrollBeforeDrag = scrollOffsetVertical(listView);
        dragVertical(
                listView,
                centerX(disabledRow),
                centerY(disabledRow),
                DRAG_STEP_PX,
                DRAG_STEP_INTERVAL_MS);
        assertThat(scrollOffsetVertical(listView)).isGreaterThan(scrollBeforeDrag);
    }

    @Test
    public void disablingAdapterItemOrRowViewMidPress_clearsPressedStateAndBlocksTapAndLongPress() {
        final RowsAdapter adapter =
                new RowsAdapter(ITEM_COUNT, VIEWPORT_SIZE, VERTICAL_ITEM_HEIGHT);
        final ListView<RowsAdapter> listView =
                mountInflated(
                        R.layout.surface_vertical_list_view, adapter, VIEWPORT_SIZE, VIEWPORT_SIZE);
        final RecordingCallbacks callbacks = installCallbacks(listView);
        listView.setMultiSelectEnabled(true);

        final View firstRow = viewAtPosition(listView, 0);
        final float firstX = centerX(firstRow);
        final float firstY = centerY(firstRow);
        final long tapDown = SystemClock.uptimeMillis();
        sendTouch(listView, tapDown, tapDown, MotionEvent.ACTION_DOWN, firstX, firstY);
        advanceMillis(ViewConfiguration.getTapTimeout() + SHOW_PRESS_MARGIN_MS);
        assertThat(firstRow.isPressed()).isTrue();

        adapter.disablePosition(0);
        sendTouch(
                listView,
                tapDown,
                SystemClock.uptimeMillis(),
                MotionEvent.ACTION_UP,
                firstX,
                firstY);
        assertThat(firstRow.isPressed()).isFalse();
        assertThat(callbacks.mClickedPositions).isEmpty();
        assertThat(listView.getCheckedItemIds()).isEmpty();

        final View secondRow = viewAtPosition(listView, 1);
        final float secondX = centerX(secondRow);
        final float secondY = centerY(secondRow);
        final long longPressDown = SystemClock.uptimeMillis();
        sendTouch(
                listView, longPressDown, longPressDown, MotionEvent.ACTION_DOWN, secondX, secondY);
        advanceMillis(ViewConfiguration.getTapTimeout() + SHOW_PRESS_MARGIN_MS);
        assertThat(secondRow.isPressed()).isTrue();

        secondRow.setEnabled(false);
        advanceMillis(ViewConfiguration.getLongPressTimeout() + LONG_PRESS_MARGIN_MS);
        sendTouch(
                listView,
                longPressDown,
                SystemClock.uptimeMillis(),
                MotionEvent.ACTION_UP,
                secondX,
                secondY);
        assertThat(secondRow.isPressed()).isFalse();
        assertThat(callbacks.mLongClickedPositions).isEmpty();
    }

    @Test
    public void gridView_honorsDisabledHostDisabledAdapterItemAndDisabledRowView() {
        final RowsAdapter adapter = new RowsAdapter(ITEM_COUNT, GRID_ITEM_SIZE, GRID_ITEM_SIZE);
        adapter.disablePosition(1);
        adapter.disableRowView(2);
        final GridView<RowsAdapter> gridView =
                mountInflated(
                        R.layout.surface_grid_view,
                        adapter,
                        HORIZONTAL_VIEWPORT_WIDTH,
                        HORIZONTAL_VIEWPORT_HEIGHT);
        verifyHorizontalCollectionBehavior(gridView, adapter, false);
    }

    @Test
    public void gridPatternView_honorsDisabledHostDisabledAdapterItemAndDisabledRowView() {
        final RowsAdapter adapter = new RowsAdapter(ITEM_COUNT, GRID_ITEM_SIZE, GRID_ITEM_SIZE);
        adapter.disablePosition(1);
        adapter.disableRowView(2);
        final GridPatternView<RowsAdapter> patternView =
                inflateView(R.layout.surface_grid_pattern_view);
        final List<GridPatternItemDefinition> group = new ArrayList<>();
        group.add(new GridPatternItemDefinition(0, 0, 1, 1));
        group.add(new GridPatternItemDefinition(1, 0, 1, 1));
        patternView.addGridPatternGroupDefinition(group);
        attachAndLayout(
                patternView, adapter, HORIZONTAL_VIEWPORT_WIDTH, HORIZONTAL_VIEWPORT_HEIGHT);
        verifyHorizontalCollectionBehavior(patternView, adapter, false);
    }

    @Test
    public void
            spatialLayoutViews_masonryAndJustified_honorDisabledHostDisabledAdapterItemAndDisabledRowView() {
        final RowsAdapter masonryAdapter =
                new RowsAdapter(ITEM_COUNT, GRID_ITEM_SIZE, GRID_ITEM_SIZE);
        masonryAdapter.disablePosition(1);
        masonryAdapter.disableRowView(2);
        final MasonryGridView<RowsAdapter> masonry = new MasonryGridView<>(mActivity);
        attachAndLayout(masonry, masonryAdapter, VIEWPORT_SIZE, VIEWPORT_SIZE);
        verifyVerticalCollectionBehavior(masonry, masonryAdapter);

        final RowsAdapter justifiedAdapter =
                new RowsAdapter(ITEM_COUNT, GRID_ITEM_SIZE, GRID_ITEM_SIZE);
        justifiedAdapter.disablePosition(1);
        justifiedAdapter.disableRowView(2);
        final JustifiedGridView<RowsAdapter> justified = inflateView(R.layout.justified_grid);
        justified.setTargetRowHeight(GRID_ITEM_SIZE);
        attachAndLayout(justified, justifiedAdapter, VIEWPORT_SIZE, VIEWPORT_SIZE);
        verifyVerticalCollectionBehavior(justified, justifiedAdapter);
    }

    @Test
    public void maskedCarouselView_honorsDisabledHostDisabledAdapterItemAndDisabledContentView() {
        final RowsAdapter adapter = new RowsAdapter(ITEM_COUNT, GRID_ITEM_SIZE, GRID_ITEM_SIZE);
        adapter.disablePosition(1);
        adapter.disableRowView(2);
        final MaskedCarouselView<RowsAdapter> carousel =
                mountInflated(
                        R.layout.masked_carousel_multi,
                        adapter,
                        HORIZONTAL_VIEWPORT_WIDTH,
                        HORIZONTAL_VIEWPORT_HEIGHT);
        verifyHorizontalCollectionBehavior(carousel, adapter, true);
    }

    private void verifyVerticalCollectionBehavior(
            final AbstractAdapterView<RowsAdapter, ?> view, final RowsAdapter adapter) {
        final RecordingCallbacks callbacks = installCallbacks(view);
        final View enabledRow = viewAtPosition(view, 0);
        final View disabledAdapterRow = viewAtPosition(view, 1);
        final View disabledViewRow = viewAtPosition(view, 2);
        assertThat(enabledRow).isNotNull();
        assertThat(disabledAdapterRow).isNotNull();
        assertThat(disabledViewRow).isNotNull();

        assertThat(holdUntilShowPressAndRecordPressed(view, disabledAdapterRow)).isFalse();
        tapView(view, disabledAdapterRow);
        longPressView(view, disabledAdapterRow);

        assertThat(holdUntilShowPressAndRecordPressed(view, disabledViewRow)).isFalse();
        tapView(view, disabledViewRow);
        longPressView(view, disabledViewRow);
        assertThat(callbacks.mClickedPositions).isEmpty();
        assertThat(callbacks.mLongClickedPositions).isEmpty();

        tapView(view, enabledRow);
        longPressView(view, enabledRow);
        assertThat(callbacks.mClickedPositions).containsExactly(0);
        assertThat(callbacks.mLongClickedPositions).containsExactly(0);

        final int scrollBeforeDisabledDrag = scrollOffsetVertical(view);
        dragVertical(
                view,
                centerX(disabledAdapterRow),
                centerY(disabledAdapterRow),
                DRAG_STEP_PX,
                DRAG_STEP_INTERVAL_MS);
        final int scrollAfterEnabledDrag = scrollOffsetVertical(view);
        assertThat(scrollAfterEnabledDrag).isGreaterThan(scrollBeforeDisabledDrag);

        view.setEnabled(false);
        final View visibleEnabledRow = viewAtPosition(view, view.getFirstVisiblePosition());
        assertThat(visibleEnabledRow).isNotNull();
        final boolean dragWhileDisabled =
                dragVertical(view, 150f, 220f, DRAG_STEP_PX, DRAG_STEP_INTERVAL_MS);
        assertThat(dragWhileDisabled).isFalse();
        assertThat(scrollOffsetVertical(view)).isEqualTo(scrollAfterEnabledDrag);
        tapView(view, visibleEnabledRow);
        longPressView(view, visibleEnabledRow);
        assertThat(callbacks.mClickedPositions).containsExactly(0);
        assertThat(callbacks.mLongClickedPositions).containsExactly(0);

        view.setEnabled(true);
        final int targetPosition = view.getPositionForView(visibleEnabledRow);
        if (!adapter.isEnabled(targetPosition) || !visibleEnabledRow.isEnabled()) {
            final View fallback = firstEnabledVisibleChild(view, adapter);
            assertThat(fallback).isNotNull();
            final int fallbackPosition = view.getPositionForView(fallback);
            tapView(view, fallback);
            assertThat(callbacks.mClickedPositions).containsExactly(0, fallbackPosition);
        } else {
            tapView(view, visibleEnabledRow);
            assertThat(callbacks.mClickedPositions).containsExactly(0, targetPosition);
        }
    }

    private void verifyHorizontalCollectionBehavior(
            final AbstractAdapterView<RowsAdapter, ?> view,
            final RowsAdapter adapter,
            final boolean verifyWrappedContentView) {
        final RecordingCallbacks callbacks = installCallbacks(view);
        final View enabledChild = viewAtPosition(view, 0);
        final View disabledAdapterChild = viewAtPosition(view, 1);
        final View disabledViewChild = viewAtPosition(view, 2);
        assertThat(enabledChild).isNotNull();
        assertThat(disabledAdapterChild).isNotNull();
        assertThat(disabledViewChild).isNotNull();

        if (verifyWrappedContentView) {
            final View content = CarouselWindow.contentOf(disabledViewChild);
            assertThat(disabledViewChild.isEnabled()).isTrue();
            assertThat(content).isNotSameAs(disabledViewChild);
            assertThat(content.isEnabled()).isFalse();
        }

        assertThat(holdUntilShowPressAndRecordPressed(view, disabledAdapterChild)).isFalse();
        tapView(view, disabledAdapterChild);
        longPressView(view, disabledAdapterChild);

        assertThat(holdUntilShowPressAndRecordPressed(view, disabledViewChild)).isFalse();
        tapView(view, disabledViewChild);
        longPressView(view, disabledViewChild);
        assertThat(view.performItemClick(disabledViewChild, 2, adapter.getItemId(2))).isFalse();
        assertThat(callbacks.mClickedPositions).isEmpty();
        assertThat(callbacks.mLongClickedPositions).isEmpty();

        tapView(view, enabledChild);
        longPressView(view, enabledChild);
        assertThat(callbacks.mClickedPositions).containsExactly(0);
        assertThat(callbacks.mLongClickedPositions).containsExactly(0);

        final int scrollBeforeDrag = scrollOffsetHorizontal(view);
        dragHorizontal(
                view,
                centerX(disabledAdapterChild),
                centerY(disabledAdapterChild),
                DRAG_STEP_PX,
                DRAG_STEP_INTERVAL_MS);
        final int scrollAfterDrag = scrollOffsetHorizontal(view);
        assertThat(scrollAfterDrag).isGreaterThan(scrollBeforeDrag);

        view.setEnabled(false);
        final View enabledVisible = firstEnabledVisibleChild(view, adapter);
        assertThat(enabledVisible).isNotNull();
        final boolean dragWhileDisabled =
                dragHorizontal(view, 220f, 100f, DRAG_STEP_PX, DRAG_STEP_INTERVAL_MS);
        assertThat(dragWhileDisabled).isFalse();
        assertThat(scrollOffsetHorizontal(view)).isEqualTo(scrollAfterDrag);
        tapView(view, enabledVisible);
        longPressView(view, enabledVisible);
        assertThat(callbacks.mClickedPositions).containsExactly(0);
        assertThat(callbacks.mLongClickedPositions).containsExactly(0);

        view.setEnabled(true);
        final int enabledPosition = view.getPositionForView(enabledVisible);
        tapView(view, enabledVisible);
        assertThat(callbacks.mClickedPositions).containsExactly(0, enabledPosition);
    }

    @SuppressWarnings("unchecked") // Test helper inflating typed Parchment collection layouts.
    private <V extends AbstractAdapterView<RowsAdapter, ?>> V inflateView(final int layoutResId) {
        final View inflated = mActivity.getLayoutInflater().inflate(layoutResId, mRoot, false);
        return (V) inflated.findViewById(inflated.getId());
    }

    private <V extends AbstractAdapterView<RowsAdapter, ?>> V mountInflated(
            final int layoutResId, final RowsAdapter adapter, final int width, final int height) {
        final V view = inflateView(layoutResId);
        attachAndLayout(view, adapter, width, height);
        return view;
    }

    private void attachAndLayout(
            final AbstractAdapterView<RowsAdapter, ?> view,
            final RowsAdapter adapter,
            final int width,
            final int height) {
        mRoot.removeAllViews();
        mRoot.addView(view, width, height);
        view.setAdapter(adapter);
        final int widthSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY);
        final int heightSpec = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY);
        view.measure(widthSpec, heightSpec);
        view.layout(0, 0, width, height);
        advanceMillis(32L);
    }

    private static RecordingCallbacks installCallbacks(final AbstractAdapterView<?, ?> view) {
        final RecordingCallbacks callbacks = new RecordingCallbacks();
        view.setOnItemClickListener(callbacks);
        view.setOnItemLongClickListener(callbacks);
        view.setOnCheckedItemsChangedListener(callbacks);
        return callbacks;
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

    private static View firstEnabledVisibleChild(
            final AbstractAdapterView<RowsAdapter, ?> view, final RowsAdapter adapter) {
        final int count = view.getChildCount();
        for (int index = 0; index < count; index++) {
            final View child = view.getChildAt(index);
            final int position = view.getPositionForView(child);
            final View content = CarouselWindow.contentOf(child);
            if (position >= 0
                    && adapter.isEnabled(position)
                    && child.isEnabled()
                    && (content == null || content.isEnabled())) {
                return child;
            }
        }
        return null;
    }

    private static float centerX(final View child) {
        return child.getLeft() + child.getWidth() / 2f;
    }

    private static float centerY(final View child) {
        return child.getTop() + child.getHeight() / 2f;
    }

    private static boolean holdUntilShowPressAndCancel(final View host, final View target) {
        final float x = centerX(target);
        final float y = centerY(target);
        final long downTime = SystemClock.uptimeMillis();
        final boolean handled = sendTouch(host, downTime, downTime, MotionEvent.ACTION_DOWN, x, y);
        advanceMillis(ViewConfiguration.getTapTimeout() + SHOW_PRESS_MARGIN_MS);
        sendTouch(host, downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, x, y);
        return handled;
    }

    private static boolean holdUntilShowPressAndRecordPressed(final View host, final View target) {
        final float x = centerX(target);
        final float y = centerY(target);
        final long downTime = SystemClock.uptimeMillis();
        sendTouch(host, downTime, downTime, MotionEvent.ACTION_DOWN, x, y);
        advanceMillis(ViewConfiguration.getTapTimeout() + SHOW_PRESS_MARGIN_MS);
        final boolean pressed = target.isPressed();
        sendTouch(host, downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, x, y);
        return pressed;
    }

    private static boolean tapView(final View host, final View target) {
        final float x = centerX(target);
        final float y = centerY(target);
        final long downTime = SystemClock.uptimeMillis();
        final boolean downHandled =
                sendTouch(host, downTime, downTime, MotionEvent.ACTION_DOWN, x, y);
        advanceMillis(TAP_UP_DELAY_MS);
        final boolean upHandled =
                sendTouch(host, downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y);
        return downHandled || upHandled;
    }

    private static boolean longPressView(final View host, final View target) {
        final float x = centerX(target);
        final float y = centerY(target);
        final long downTime = SystemClock.uptimeMillis();
        final boolean downHandled =
                sendTouch(host, downTime, downTime, MotionEvent.ACTION_DOWN, x, y);
        final long holdDuration =
                ViewConfiguration.getTapTimeout()
                        + ViewConfiguration.getLongPressTimeout()
                        + LONG_PRESS_MARGIN_MS;
        advanceMillis(holdDuration);
        final boolean upHandled =
                sendTouch(host, downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y);
        return downHandled || upHandled;
    }

    private static boolean dispatchDirectTouchAndInterceptDown(
            final AbstractAdapterView<?, ?> host, final View target) {
        final long now = SystemClock.uptimeMillis();
        final MotionEvent down =
                MotionEvent.obtain(
                        now, now, MotionEvent.ACTION_DOWN, centerX(target), centerY(target), 0);
        try {
            final boolean intercept = host.onInterceptTouchEvent(down);
            final boolean touch = host.onTouchEvent(down);
            return intercept || touch;
        } finally {
            down.recycle();
        }
    }

    private static boolean dragVertical(
            final View host,
            final float startX,
            final float startY,
            final float stepPx,
            final long stepIntervalMs) {
        final long downTime = SystemClock.uptimeMillis();
        boolean handled =
                sendTouch(host, downTime, downTime, MotionEvent.ACTION_DOWN, startX, startY);
        float currentY = startY;
        for (int step = 1; step <= DRAG_STEPS; step++) {
            advanceMillis(stepIntervalMs);
            currentY -= stepPx;
            handled |=
                    sendTouch(
                            host,
                            downTime,
                            SystemClock.uptimeMillis(),
                            MotionEvent.ACTION_MOVE,
                            startX,
                            currentY);
        }
        advanceMillis(stepIntervalMs);
        handled |=
                sendTouch(
                        host,
                        downTime,
                        SystemClock.uptimeMillis(),
                        MotionEvent.ACTION_CANCEL,
                        startX,
                        currentY);
        return handled;
    }

    private static boolean flingVertical(
            final View host,
            final float startX,
            final float startY,
            final float stepPx,
            final long stepIntervalMs) {
        final long downTime = SystemClock.uptimeMillis();
        boolean handled =
                sendTouch(host, downTime, downTime, MotionEvent.ACTION_DOWN, startX, startY);
        float currentY = startY;
        for (int step = 1; step <= DRAG_STEPS; step++) {
            advanceMillis(stepIntervalMs);
            currentY -= stepPx;
            handled |=
                    sendTouch(
                            host,
                            downTime,
                            SystemClock.uptimeMillis(),
                            MotionEvent.ACTION_MOVE,
                            startX,
                            currentY);
        }
        advanceMillis(stepIntervalMs);
        handled |=
                sendTouch(
                        host,
                        downTime,
                        SystemClock.uptimeMillis(),
                        MotionEvent.ACTION_UP,
                        startX,
                        currentY);
        return handled;
    }

    private static boolean dragHorizontal(
            final View host,
            final float startX,
            final float startY,
            final float stepPx,
            final long stepIntervalMs) {
        final long downTime = SystemClock.uptimeMillis();
        boolean handled =
                sendTouch(host, downTime, downTime, MotionEvent.ACTION_DOWN, startX, startY);
        float currentX = startX;
        for (int step = 1; step <= DRAG_STEPS; step++) {
            advanceMillis(stepIntervalMs);
            currentX -= stepPx;
            handled |=
                    sendTouch(
                            host,
                            downTime,
                            SystemClock.uptimeMillis(),
                            MotionEvent.ACTION_MOVE,
                            currentX,
                            startY);
        }
        advanceMillis(stepIntervalMs);
        handled |=
                sendTouch(
                        host,
                        downTime,
                        SystemClock.uptimeMillis(),
                        MotionEvent.ACTION_CANCEL,
                        currentX,
                        startY);
        return handled;
    }

    private static boolean sendTouch(
            final View host,
            final long downTime,
            final long eventTime,
            final int action,
            final float x,
            final float y) {
        final MotionEvent event = MotionEvent.obtain(downTime, eventTime, action, x, y, 0);
        try {
            return host.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    private static int scrollOffsetVertical(final AbstractAdapterView<?, ?> view) {
        final long exact = view.sceneLayout().exactScrollOffset();
        if (exact != AbstractAdapterView.UNKNOWN_SCROLL_OFFSET) {
            return (int) exact;
        }
        final View firstChild = view.getChildAt(0);
        final int firstPosition = view.getPositionForView(firstChild);
        return firstPosition * firstChild.getHeight() - firstChild.getTop();
    }

    private static int scrollOffsetHorizontal(final AbstractAdapterView<?, ?> view) {
        final long exact = view.sceneLayout().exactScrollOffset();
        if (exact != AbstractAdapterView.UNKNOWN_SCROLL_OFFSET) {
            return (int) exact;
        }
        final View firstChild = view.getChildAt(0);
        final int firstPosition = view.getPositionForView(firstChild);
        return firstPosition * firstChild.getWidth() - firstChild.getLeft();
    }

    private static void advanceMillis(final long millis) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis));
    }

    private static final class RecordingCallbacks
            implements AdapterView.OnItemClickListener,
                    AdapterView.OnItemLongClickListener,
                    AbstractAdapterView.OnCheckedItemsChangedListener {
        private final List<Integer> mClickedPositions = new ArrayList<>();
        private final List<Integer> mLongClickedPositions = new ArrayList<>();
        private final List<Integer> mCheckedCounts = new ArrayList<>();

        @Override
        public void onItemClick(
                final AdapterView<?> parent, final View view, final int position, final long id) {
            mClickedPositions.add(position);
        }

        @Override
        public boolean onItemLongClick(
                final AdapterView<?> parent, final View view, final int position, final long id) {
            mLongClickedPositions.add(position);
            return true;
        }

        @Override
        public void onCheckedItemsChanged(final AbstractAdapterView<?, ?> host) {
            mCheckedCounts.add(host.getCheckedItemIds().length);
        }
    }

    private static final class RowsAdapter extends BaseAdapter implements ItemAspectRatios {
        private final int mCount;
        private final int mWidth;
        private final int mHeight;
        private final Set<Integer> mDisabledPositions = new HashSet<>();
        private final Set<Integer> mDisabledRowViews = new HashSet<>();
        private boolean mForceAreAllItemsEnabledTrue;

        private RowsAdapter(final int count, final int width, final int height) {
            mCount = count;
            mWidth = width;
            mHeight = height;
        }

        private void disablePosition(final int position) {
            mDisabledPositions.add(position);
        }

        private void disableRowView(final int position) {
            mDisabledRowViews.add(position);
        }

        private void forceAreAllItemsEnabledTrue() {
            mForceAreAllItemsEnabledTrue = true;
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
        public boolean areAllItemsEnabled() {
            return mForceAreAllItemsEnabledTrue || mDisabledPositions.isEmpty();
        }

        @Override
        public boolean isEnabled(final int position) {
            return !mDisabledPositions.contains(position);
        }

        @Override
        public float getItemAspectRatio(final int position) {
            return 1f;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final Context context = parent.getContext();
            final View row = convertView != null ? convertView : new View(context);
            row.setLayoutParams(new ViewGroup.LayoutParams(mWidth, mHeight));
            row.setEnabled(!mDisabledRowViews.contains(position));
            return row;
        }
    }
}
