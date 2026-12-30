// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.AdapterView;
import android.widget.FrameLayout;
import androidx.annotation.NonNull;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import mobi.parchment.engine.ExtentSumEngine;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ListView;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryItemAspectRatios;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "mdpi")
public final class PinchPrependPlaybackFocusTest {

    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mActivity = Robolectric.buildActivity(Activity.class).setup().get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
        Settings.Global.putFloat(
                mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
    }

    @After
    public void tearDown() {
        Settings.Global.putFloat(
                mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
    }

    // -------------------------------------------------------------------------
    // 1. ExtentSumEngine prependRun / splicePrepend / SparseDeltaIndex shiftPositions
    // -------------------------------------------------------------------------

    @Test
    public void extentSumEngineOneMillionRowPrependAndSpliceMaintainInvariants() {
        final ExtentSumEngine tree = new ExtentSumEngine();
        assertThat(tree.prependRun(0, 50L)).isTrue();
        assertThat(tree.prependRun(-1, 50L)).isFalse();
        assertThat(tree.prependRun(5, 0L)).isFalse();

        final int sections = 50;
        final int rowsPerSection = 20_000;
        long expectedTotal = 0L;
        for (int section = 0; section < sections; section++) {
            final long step = 40L + (section % 5) * 20L;
            assertThat(tree.appendRun(rowsPerSection, step)).isTrue();
            expectedTotal += (long) rowsPerSection * step;
        }
        assertThat(tree.rowCount()).isEqualTo(1_000_000);
        assertThat(tree.checkInvariants()).isTrue();

        // Coalescing prepend matching leftmost step (40L).
        assertThat(tree.prependRun(100_000, 40L)).isTrue();
        expectedTotal += 100_000L * 40L;
        assertThat(tree.rowCount()).isEqualTo(1_100_000);
        assertThat(tree.runCount()).isEqualTo(sections);
        assertThat(tree.totalExtent()).isEqualTo(expectedTotal);
        assertThat(tree.estimatedBytes()).isLessThan(15L * 1024L);
        assertThat(tree.checkInvariants()).isTrue();

        // Distinct-step prepend via splicePrepend.
        final ExtentSumEngine prefix = new ExtentSumEngine();
        assertThat(prefix.appendRun(25_000, 95L)).isTrue();
        assertThat(prefix.appendRun(25_000, 40L)).isTrue();
        assertThat(tree.splicePrepend(prefix)).isTrue();
        expectedTotal += 25_000L * 95L + 25_000L * 40L;
        assertThat(tree.rowCount()).isEqualTo(1_150_000);
        assertThat(tree.runCount()).isEqualTo(sections + 1);
        assertThat(tree.totalExtent()).isEqualTo(expectedTotal);
        assertThat(tree.start(0)).isZero();
        assertThat(tree.start(25_000)).isEqualTo(25_000L * 95L);
        assertThat(tree.find(25_000L * 95L)).isEqualTo(24_999);
        assertThat(tree.find(25_000L * 95L + 1L)).isEqualTo(25_000);
        assertThat(tree.checkInvariants()).isTrue();
    }

    @Test
    public void sparseDeltaIndexShiftPositionsShiftsKeysAndGuardsOverflow() {
        final ExtentSumEngine.SparseDeltaIndex deltas = new ExtentSumEngine.SparseDeltaIndex();
        for (int index = 0; index < 80; index++) {
            assertThat(deltas.addDelta(index * 50, index + 1L)).isTrue();
        }
        assertThat(deltas.checkInvariants()).isTrue();

        deltas.shiftPositions(200);
        assertThat(deltas.entryCount()).isEqualTo(80);
        assertThat(deltas.deltaAt(0)).isZero();
        assertThat(deltas.deltaAt(200)).isEqualTo(1L);
        assertThat(deltas.deltaAt(79 * 50 + 200)).isEqualTo(80L);
        assertThat(deltas.prefixSum(200)).isZero();
        assertThat(deltas.prefixSum(201)).isEqualTo(1L);
        assertThat(deltas.checkInvariants()).isTrue();

        // Overflow boundary entry is dropped safely while lower entries remain intact.
        assertThat(deltas.addDelta(Integer.MAX_VALUE - 3, 99L)).isTrue();
        deltas.shiftPositions(10);
        assertThat(deltas.entryCount()).isEqualTo(80);
        assertThat(deltas.deltaAt(210)).isEqualTo(1L);
        assertThat(deltas.checkInvariants()).isTrue();
    }

    // -------------------------------------------------------------------------
    // 2. GridPinchZoomController on GridView & MasonryGridView
    // -------------------------------------------------------------------------

    @Test
    public void gridPinchZoomControllerValidatesAndNormalizesTiers() {
        final GridView<StableBoxAdapter> grid = mountGridView(3, 300, 400, 30, 100);
        assertThatThrownBy(() -> GridPinchZoomController.attach(grid, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> GridPinchZoomController.attach(grid, new int[] {2}, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> GridPinchZoomController.attach(grid, new int[] {0, 2, 3}, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> GridPinchZoomController.attach(grid, new int[] {3, -1, 4}, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> GridPinchZoomController.attach(grid, new int[] {2, 2}, null))
                .isInstanceOf(IllegalArgumentException.class);

        final GridPinchZoomController controller =
                GridPinchZoomController.attach(grid, new int[] {5, 2, 3, 2, 1, 4}, null);
        try {
            assertThat(controller.getCurrentColumnCount()).isEqualTo(3);
            assertThat(controller.getCurrentTierIndex()).isEqualTo(2);
            assertThat(controller.getZoomProgress()).isEqualTo(2f);
            assertThat(controller.isPinching()).isFalse();
        } finally {
            controller.close();
        }
    }

    @Test
    public void gridReflowDuringPinchAllowsFurtherTierChangesBeforePointerUp() {
        checkContinuousReflow(mountGridView(4, 300, 400, 60, 100));
    }

    @Test
    public void masonryReflowDuringPinchAllowsFurtherTierChangesBeforePointerUp() {
        checkContinuousReflow(mountMasonryView(4, 300, 400, 60));
    }

    private static void checkContinuousReflow(final AbstractAdapterView<?, ?> host) {
        final TierInterrupt listener = new TierInterrupt(host, TierInterrupt.LAYOUT);
        try (final GridPinchZoomController pinch =
                GridPinchZoomController.attach(host, new int[] {1, 2, 3, 4}, listener)) {
            pinch.setOnPinchProgressListener(listener);
            dispatchPinchGesture(host, 150f, 200f, 120f, 360f);
            assertThat(listener.mTierChanges).isGreaterThanOrEqualTo(2);
            assertThat(listener.mRestartedAfterCancellation).isFalse();
            assertThat(pinch.isPinching()).isFalse();
            assertThat(pinch.getCurrentColumnCount()).isLessThanOrEqualTo(2);
        }
    }

    @Test
    public void stoppingScrollFromTierCallbackDoesNotPublishAnotherActivePinch() {
        final GridView<StableBoxAdapter> grid = mountGridView(4, 300, 400, 60, 100);
        checkCancelledPinch(grid, TierInterrupt.STOP);
    }

    @Test
    public void losingWindowFocusInTierCallbackCancelsPinch() {
        checkCancelledPinch(mountGridView(4, 300, 400, 60, 100), TierInterrupt.LOSE_FOCUS);
    }

    private static void checkCancelledPinch(
            final AbstractAdapterView<?, ?> grid, final int action) {
        final TierInterrupt listener = new TierInterrupt(grid, action);
        try (final GridPinchZoomController pinch =
                GridPinchZoomController.attach(grid, new int[] {1, 2, 3, 4}, listener)) {
            pinch.setOnPinchProgressListener(listener);
            dispatchPinchGesture(grid, 150f, 200f, 120f, 360f);
            assertThat(listener.mTierChanges).isEqualTo(1);
            assertThat(listener.mRestartedAfterCancellation).isFalse();
            assertThat(pinch.isPinching()).isFalse();
            assertThat(grid.getScaleX()).isEqualTo(1f);
            assertThat(grid.getScaleY()).isEqualTo(1f);
        }
    }

    private static final class TierInterrupt
            implements GridPinchZoomController.OnColumnTierChangedListener,
                    GridPinchZoomController.OnPinchProgressListener {
        private final AbstractAdapterView<?, ?> mHost;
        static final int LAYOUT = 0;
        static final int STOP = 1;
        static final int LOSE_FOCUS = 2;
        private final int mAction;
        int mTierChanges;
        boolean mRestartedAfterCancellation;

        TierInterrupt(final AbstractAdapterView<?, ?> host, final int action) {
            mHost = host;
            mAction = action;
        }

        @Override
        public void onColumnTierChanged(
                final int columns, final int tier, final long id, final int position) {
            mTierChanges++;
            if (mAction == STOP) mHost.stopScroll();
            else if (mAction == LOSE_FOCUS) mHost.onWindowFocusChanged(false);
            else layoutView(mHost, 300, 400);
        }

        @Override
        public void onPinchProgress(
                final float progress, final float scale, final boolean pinching) {
            if (pinching && !mHost.getPinchZoomController().isPinching())
                mRestartedAfterCancellation = true;
        }
    }

    @Test
    public void restoreStateReleasesParentInterceptionOnlyForOwnedPinches() {
        final InterceptParent parent = new InterceptParent(mActivity);
        mActivity.setContentView(parent);
        mRoot = parent;
        final GridView<StableBoxAdapter> grid = mountGridView(4, 300, 400, 60, 100);
        try (final GridPinchZoomController pinch =
                GridPinchZoomController.attach(grid, new int[] {1, 2, 3, 4}, null)) {
            final long downTime = SystemClock.uptimeMillis();
            ParchmentViewTestFixtures.dispatchTouch(
                    grid, downTime, downTime, MotionEvent.ACTION_DOWN, 30f, 200f);
            final MotionEvent second =
                    obtainTwoPointerEvent(
                            downTime,
                            downTime + 10L,
                            MotionEvent.ACTION_POINTER_DOWN
                                    | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                            30f,
                            200f,
                            270f,
                            200f);
            try {
                grid.dispatchTouchEvent(second);
            } finally {
                second.recycle();
            }
            assertThat(parent.mDisallowed).isTrue();
            pinch.restoreState(pinch.saveState());
            assertThat(parent.mDisallowed).isFalse();
            parent.requestDisallowInterceptTouchEvent(true);
            pinch.cancelActiveInteraction();
            assertThat(parent.mDisallowed).isTrue();
        }
    }

    private static final class InterceptParent extends FrameLayout {
        boolean mDisallowed;

        InterceptParent(final Context context) {
            super(context);
        }

        @Override
        public void requestDisallowInterceptTouchEvent(final boolean disallowIntercept) {
            mDisallowed = disallowIntercept;
            super.requestDisallowInterceptTouchEvent(disallowIntercept);
        }
    }

    @Test
    public void gridPinchZoomControllerPinchMorphsGridViewAndLocksFocalItem() {
        final GridView<StableBoxAdapter> grid = mountGridView(3, 300, 400, 60, 100);
        grid.scrollByPixels(400);
        layoutView(grid, 300, 400);

        final View centerChild = findChildAt(grid, 150f, 200f);
        assertThat(centerChild).isNotNull();
        final int expectedFocalPos = grid.getPositionForView(centerChild);
        final long expectedFocalId = grid.getAdapter().getItemId(expectedFocalPos);
        final int expectedFocalTop = centerChild.getTop();

        final List<TierEvent> tierEvents = new ArrayList<>();
        final List<ProgressEvent> progressEvents = new ArrayList<>();
        final GridPinchZoomController controller =
                GridPinchZoomController.attach(
                        grid,
                        new int[] {1, 2, 3, 4, 5},
                        (cols, tier, id, pos) ->
                                tierEvents.add(new TierEvent(cols, tier, id, pos)));
        controller.setOnPinchProgressListener((progress, scale, pinching) ->
                progressEvents.add(new ProgressEvent(progress, scale, pinching)));

        try {
            // Spread two fingers around (150, 200) -> zooms IN to fewer, larger columns (3 -> 2).
            dispatchPinchGesture(grid, 150f, 200f, 120f, 220f);
            assertThat(tierEvents).isNotEmpty();
            final TierEvent lastIn = tierEvents.get(tierEvents.size() - 1);
            assertThat(lastIn.mColumnCount).isLessThan(3);
            assertThat(lastIn.mFocalPosition).isEqualTo(expectedFocalPos);
            assertThat(lastIn.mFocalStableId).isEqualTo(expectedFocalId);
            assertThat(progressEvents).anyMatch(event -> event.mPinching);

            layoutView(grid, 300, 400);
            assertThat(grid.getResolvedLaneCount()).isEqualTo(controller.getCurrentColumnCount());
            final View reanchored = findChildForPosition(grid, expectedFocalPos);
            assertThat(reanchored).isNotNull();
            assertThat(reanchored.getTop()).isEqualTo(expectedFocalTop);

            // Settle completes cleanly back to scale 1f.
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300));
            assertThat(controller.isPinching()).isFalse();
            assertThat(grid.getScaleX()).isEqualTo(1f);
            assertThat(grid.getScaleY()).isEqualTo(1f);

            // Pinch two fingers together -> zooms OUT to more, smaller columns.
            final int colsBeforeZoomOut = controller.getCurrentColumnCount();
            dispatchPinchGesture(grid, 150f, 200f, 240f, 120f);
            assertThat(controller.getCurrentColumnCount()).isGreaterThan(colsBeforeZoomOut);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300));
            assertThat(grid.getScaleX()).isEqualTo(1f);
            assertThat(grid.getScaleY()).isEqualTo(1f);
        } finally {
            controller.close();
        }
    }

    @Test
    public void gridPinchZoomControllerControlsAndFocalAnchorWorkOnMasonryGridView() {
        final MasonryGridView<MasonryPhotoAdapter> masonry = mountMasonryView(3, 300, 400, 60);
        masonry.scrollByPixels(350);
        layoutView(masonry, 300, 400);

        final View centerChild = findChildAt(masonry, 150f, 200f);
        assertThat(centerChild).isNotNull();
        final int focalPos = masonry.getPositionForView(centerChild);
        final int focalTop = centerChild.getTop();
        final long focalId = masonry.getAdapter().getItemId(focalPos);

        final List<TierEvent> events = new ArrayList<>();
        final GridPinchZoomController controller =
                GridPinchZoomController.attach(
                        masonry,
                        new int[] {1, 2, 3, 4},
                        (cols, tier, id, pos) -> events.add(new TierEvent(cols, tier, id, pos)));
        try {
            assertThat(controller.getCurrentColumnCount()).isEqualTo(3);
            assertThat(controller.zoomIn()).isTrue();
            assertThat(controller.getCurrentColumnCount()).isEqualTo(2);
            assertThat(controller.getCurrentTierIndex()).isEqualTo(1);
            assertThat(masonry.getLaneCount()).isEqualTo(2);
            assertThat(events).hasSize(1);
            assertThat(events.get(0).mFocalPosition).isEqualTo(focalPos);
            assertThat(events.get(0).mFocalStableId).isEqualTo(focalId);

            layoutView(masonry, 300, 400);
            final View anchored = findChildForPosition(masonry, focalPos);
            assertThat(anchored).isNotNull();
            assertThat(anchored.getTop()).isEqualTo(focalTop);

            assertThat(controller.zoomIn()).isTrue();
            assertThat(controller.getCurrentColumnCount()).isEqualTo(1);
            assertThat(controller.zoomIn()).isFalse();

            assertThat(controller.setColumnCount(4)).isTrue();
            assertThat(controller.getCurrentColumnCount()).isEqualTo(4);
            assertThat(masonry.getLaneCount()).isEqualTo(4);
            assertThat(controller.zoomOut()).isFalse();
            assertThat(controller.setColumnCount(99)).isFalse();
            assertThat(controller.setColumnCount(4)).isFalse();

            // Two-finger spread gesture on MasonryGridView also morphs columns cleanly.
            layoutView(masonry, 300, 400);
            dispatchPinchGesture(masonry, 150f, 200f, 120f, 220f);
            assertThat(controller.getCurrentColumnCount()).isLessThan(4);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300));
            assertThat(masonry.getScaleX()).isEqualTo(1f);
            assertThat(masonry.getScaleY()).isEqualTo(1f);
        } finally {
            controller.close();
        }
    }

    @Test
    public void gridPinchZoomControllerRespectsReducedMotionAndDoesNotStealOneFingerTouch() {
        Settings.Global.putFloat(
                mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 0f);
        final GridView<StableBoxAdapter> grid = mountGridView(3, 300, 400, 40, 100);
        final AtomicBoolean userTouchCalled = new AtomicBoolean(false);
        grid.setOnTouchListener((v, event) -> {
            userTouchCalled.set(true);
            return false;
        });

        final List<Float> observedScales = new ArrayList<>();
        final GridPinchZoomController controller =
                GridPinchZoomController.attach(grid, new int[] {1, 2, 3, 4}, null);
        controller.setOnPinchProgressListener(
                (progress, scale, pinching) -> observedScales.add(scale));

        try {
            // 1-finger touch still flows to user OnTouchListener and collection scroll.
            final long t0 = SystemClock.uptimeMillis();
            final MotionEvent down =
                    MotionEvent.obtain(t0, t0, MotionEvent.ACTION_DOWN, 150f, 300f, 0);
            final MotionEvent move =
                    MotionEvent.obtain(t0, t0 + 16, MotionEvent.ACTION_MOVE, 150f, 180f, 0);
            final MotionEvent up =
                    MotionEvent.obtain(t0, t0 + 32, MotionEvent.ACTION_UP, 150f, 180f, 0);
            grid.dispatchTouchEvent(down);
            grid.dispatchTouchEvent(move);
            grid.dispatchTouchEvent(up);
            down.recycle();
            move.recycle();
            up.recycle();
            assertThat(userTouchCalled.get()).isTrue();
            assertThat(controller.isPinching()).isFalse();

            // 2-finger pinch switches tier cleanly under reduced motion with scale locked at 1f.
            dispatchPinchGesture(grid, 150f, 200f, 120f, 220f);
            assertThat(controller.getCurrentColumnCount()).isLessThan(3);
            assertThat(observedScales).isNotEmpty().containsOnly(1f);
            assertThat(grid.getScaleX()).isEqualTo(1f);
            assertThat(grid.getScaleY()).isEqualTo(1f);
        } finally {
            controller.close();
        }
    }

    @Test
    public void gridPinchZoomControllerAccessibilityActionsChainAndRestoreOnClose() {
        final GridView<StableBoxAdapter> grid = mountGridView(2, 300, 400, 20, 100);
        final AtomicBoolean originalInitCalled = new AtomicBoolean(false);
        final AtomicBoolean originalActionCalled = new AtomicBoolean(false);
        final int customActionId = View.generateViewId();
        final View.AccessibilityDelegate existingDelegate =
                new View.AccessibilityDelegate() {
                    @Override
                    public void onInitializeAccessibilityNodeInfo(
                            final View host, final AccessibilityNodeInfo info) {
                        super.onInitializeAccessibilityNodeInfo(host, info);
                        originalInitCalled.set(true);
                        info.addAction(
                                new AccessibilityNodeInfo.AccessibilityAction(
                                        customActionId, "Custom"));
                    }

                    @Override
                    public boolean performAccessibilityAction(
                            final View host, final int action, final android.os.Bundle args) {
                        if (action == customActionId) {
                            originalActionCalled.set(true);
                            return true;
                        }
                        return super.performAccessibilityAction(host, action, args);
                    }
                };
        grid.setAccessibilityDelegate(existingDelegate);

        final GridPinchZoomController controller =
                GridPinchZoomController.attach(grid, new int[] {1, 2, 3}, null);
        controller.installAccessibilityActions();
        controller.installAccessibilityActions(); // Idempotent.

        final AccessibilityNodeInfo info = grid.createAccessibilityNodeInfo();
        assertThat(originalInitCalled.get()).isTrue();
        assertThat(hasAction(info, controller.getZoomInActionId())).isTrue();
        assertThat(hasAction(info, controller.getZoomOutActionId())).isTrue();
        assertThat(hasAction(info, customActionId)).isTrue();

        assertThat(grid.performAccessibilityAction(customActionId, null)).isTrue();
        assertThat(originalActionCalled.get()).isTrue();

        assertThat(grid.performAccessibilityAction(controller.getZoomInActionId(), null)).isTrue();
        assertThat(controller.getCurrentColumnCount()).isEqualTo(1);
        final AccessibilityNodeInfo minInfo = grid.createAccessibilityNodeInfo();
        assertThat(hasAction(minInfo, controller.getZoomInActionId())).isFalse();
        assertThat(hasAction(minInfo, controller.getZoomOutActionId())).isTrue();

        assertThat(grid.performAccessibilityAction(controller.getZoomOutActionId(), null)).isTrue();
        assertThat(controller.getCurrentColumnCount()).isEqualTo(2);

        controller.close();
        controller.close(); // Idempotent.
        assertThat(grid.getAccessibilityDelegate()).isSameAs(existingDelegate);
        assertThat(controller.zoomIn()).isFalse();
        assertThat(controller.zoomOut()).isFalse();
        assertThat(controller.setColumnCount(3)).isFalse();
    }

    // -------------------------------------------------------------------------
    // 3. PrependAnchorPolicy & OnPrependAnchorListener (List, Grid, Masonry)
    // -------------------------------------------------------------------------

    @Test
    public void prependAnchorPolicyMaintainViewportAnchorZeroDriftEvenAtTopOnListView() {
        final ListView<StableBoxAdapter> list = mountStartListView(200, 300, 20, 100);
        assertThat(list.getPrependAnchorPolicy()).isEqualTo(PrependAnchorPolicy.DEFAULT);

        final List<PrependEvent> events = new ArrayList<>();
        list.setPrependAnchorPolicy(PrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR);
        list.setOnPrependAnchorListener(
                (count, firstPos) -> events.add(new PrependEvent(count, firstPos)));
        assertThat(list.getPrependAnchorPolicy())
                .isEqualTo(PrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR);

        // At very top (pos 0, top == 0): prepend 5 via notifyDataSetChanged -> 0px drift!
        final StableBoxAdapter adapter = list.getAdapter();
        final long oldTopId = adapter.getItemId(0);
        assertThat(findChildForPosition(list, 0).getTop()).isZero();

        adapter.prepend(5);
        adapter.notifyDataSetChanged();
        layoutView(list, 200, 300);

        assertThat(events).containsExactly(new PrependEvent(5, 0));
        assertThat(adapter.getItemId(5)).isEqualTo(oldTopId);
        final View anchoredTop = findChildForPosition(list, 5);
        assertThat(anchoredTop).isNotNull();
        assertThat(anchoredTop.getTop()).isZero();

        // Scroll down to a fractional item offset and prepend via notifyItemRangeInserted!
        list.scrollByPixels(235);
        layoutView(list, 200, 300);
        final int beforePos = list.getFirstVisiblePosition();
        final View beforeView = findChildForPosition(list, beforePos);
        assertThat(beforeView).isNotNull();
        final int beforeTop = beforeView.getTop();
        final long beforeId = adapter.getItemId(beforePos);

        adapter.prepend(4);
        adapter.notifyItemRangeInserted(0, 4);
        layoutView(list, 200, 300);

        assertThat(events).containsExactly(new PrependEvent(5, 0), new PrependEvent(4, 0));
        final int afterPos = beforePos + 4;
        assertThat(adapter.getItemId(afterPos)).isEqualTo(beforeId);
        final View afterView = findChildForPosition(list, afterPos);
        assertThat(afterView).isNotNull();
        assertThat(afterView.getTop()).isEqualTo(beforeTop);
    }

    @Test
    public void prependAnchorPolicyPinTopIfAtTopRevealsAtTopAndFreezesWhenScrolledDown() {
        final ListView<StableBoxAdapter> list = mountStartListView(200, 300, 20, 100);
        final List<PrependEvent> events = new ArrayList<>();
        list.setPrependAnchorPolicy(PrependAnchorPolicy.PIN_TOP_IF_AT_TOP);
        list.setOnPrependAnchorListener(
                (count, firstPos) -> events.add(new PrependEvent(count, firstPos)));

        final StableBoxAdapter adapter = list.getAdapter();
        // 1) At very top: notifyDataSetChanged stays pinned at index 0 showing new item 0.
        final long firstPrependedId = adapter.peekNextPrependId(5);
        adapter.prepend(5);
        adapter.notifyDataSetChanged();
        layoutView(list, 200, 300);

        assertThat(list.getFirstVisiblePosition()).isZero();
        assertThat(adapter.getItemId(0)).isEqualTo(firstPrependedId);
        assertThat(findChildForPosition(list, 0).getTop()).isZero();
        assertThat(events).isEmpty();

        // 2) Still at very top: notifyItemRangeInserted(0, 3) also stays pinned at index 0.
        final long secondPrependedId = adapter.peekNextPrependId(3);
        adapter.prepend(3);
        adapter.notifyItemRangeInserted(0, 3);
        layoutView(list, 200, 300);

        assertThat(list.getFirstVisiblePosition()).isZero();
        assertThat(adapter.getItemId(0)).isEqualTo(secondPrependedId);
        assertThat(findChildForPosition(list, 0).getTop()).isZero();
        assertThat(events).isEmpty();

        // 3) Scrolled down by 40px (item 0 partially scrolled past start padding): holds 0px drift!
        list.scrollByPixels(40);
        layoutView(list, 200, 300);
        assertThat(findChildForPosition(list, 0).getTop()).isEqualTo(-40);
        final long scrolledId = adapter.getItemId(0);

        adapter.prepend(5);
        adapter.notifyDataSetChanged();
        layoutView(list, 200, 300);

        assertThat(events).containsExactly(new PrependEvent(5, 0));
        assertThat(adapter.getItemId(5)).isEqualTo(scrolledId);
        final View frozen = findChildForPosition(list, 5);
        assertThat(frozen).isNotNull();
        assertThat(frozen.getTop()).isEqualTo(-40);
    }

    @Test
    public void prependAnchorPolicyWorksWithZeroDriftOnGridViewAndMasonryGridView() {
        // GridView (3 columns)
        final GridView<StableBoxAdapter> grid = mountGridView(3, 300, 300, 30, 100);
        final List<PrependEvent> gridEvents = new ArrayList<>();
        grid.setPrependAnchorPolicy(PrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR);
        grid.setOnPrependAnchorListener(
                (count, firstPos) -> gridEvents.add(new PrependEvent(count, firstPos)));

        grid.scrollByPixels(135);
        layoutView(grid, 300, 300);
        final int gridPosBefore = grid.getFirstVisiblePosition();
        final int gridTopBefore = findChildForPosition(grid, gridPosBefore).getTop();
        final long gridIdBefore = grid.getAdapter().getItemId(gridPosBefore);

        grid.getAdapter().prepend(6);
        grid.getAdapter().notifyDataSetChanged();
        layoutView(grid, 300, 300);

        assertThat(gridEvents).containsExactly(new PrependEvent(6, 0));
        assertThat(grid.getAdapter().getItemId(gridPosBefore + 6)).isEqualTo(gridIdBefore);
        assertThat(findChildForPosition(grid, gridPosBefore + 6).getTop()).isEqualTo(gridTopBefore);

        // GridView PIN_TOP_IF_AT_TOP at top reveals index 0
        final GridView<StableBoxAdapter> gridPin = mountGridView(3, 300, 300, 30, 100);
        gridPin.scrollToPositionWithOffset(0, 0);
        layoutView(gridPin, 300, 300);
        final List<PrependEvent> gridPinEvents = new ArrayList<>();
        gridPin.setPrependAnchorPolicy(PrependAnchorPolicy.PIN_TOP_IF_AT_TOP);
        gridPin.setOnPrependAnchorListener(
                (count, firstPos) -> gridPinEvents.add(new PrependEvent(count, firstPos)));

        final long expectedNewGridId = gridPin.getAdapter().peekNextPrependId(3);
        gridPin.getAdapter().prepend(3);
        gridPin.getAdapter().notifyDataSetChanged();
        layoutView(gridPin, 300, 300);
        assertThat(gridPin.getFirstVisiblePosition()).isZero();
        assertThat(gridPin.getAdapter().getItemId(0)).isEqualTo(expectedNewGridId);
        assertThat(gridPinEvents).isEmpty();

        // MasonryGridView (2 columns)
        final MasonryGridView<MasonryPhotoAdapter> masonry = mountMasonryView(2, 200, 300, 40);
        final List<PrependEvent> masonryEvents = new ArrayList<>();
        masonry.setPrependAnchorPolicy(PrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR);
        masonry.setOnPrependAnchorListener(
                (count, firstPos) -> masonryEvents.add(new PrependEvent(count, firstPos)));

        // At top under MAINTAIN_VIEWPORT_ANCHOR
        final long masonryTopId = masonry.getAdapter().getItemId(0);
        final int masonryTopEdge = findChildForPosition(masonry, 0).getTop();
        masonry.getAdapter().prepend(4);
        masonry.getAdapter().notifyDataSetChanged();
        layoutView(masonry, 200, 300);
        assertThat(masonryEvents).containsExactly(new PrependEvent(4, 0));
        assertThat(masonry.getAdapter().getItemId(4)).isEqualTo(masonryTopId);
        assertThat(findChildForPosition(masonry, 4).getTop()).isEqualTo(masonryTopEdge);

        // Scrolled down under PIN_TOP_IF_AT_TOP
        masonry.setPrependAnchorPolicy(PrependAnchorPolicy.PIN_TOP_IF_AT_TOP);
        masonry.scrollByPixels(145);
        layoutView(masonry, 200, 300);
        final int masonryScrolledPos = masonry.getFirstVisiblePosition();
        final int masonryScrolledTop = findChildForPosition(masonry, masonryScrolledPos).getTop();
        final long masonryScrolledId = masonry.getAdapter().getItemId(masonryScrolledPos);

        masonry.getAdapter().prepend(3);
        masonry.getAdapter().notifyItemRangeInserted(0, 3);
        layoutView(masonry, 200, 300);
        assertThat(masonryEvents).containsExactly(new PrependEvent(4, 0), new PrependEvent(3, 0));
        assertThat(masonry.getAdapter().getItemId(masonryScrolledPos + 3))
                .isEqualTo(masonryScrolledId);
        assertThat(findChildForPosition(masonry, masonryScrolledPos + 3).getTop())
                .isEqualTo(masonryScrolledTop);

        // At very top under PIN_TOP_IF_AT_TOP reveals new item 0
        masonry.scrollToPositionWithOffset(0, 0);
        layoutView(masonry, 200, 300);
        final long expectedNewMasonryId = masonry.getAdapter().peekNextPrependId(2);
        masonry.getAdapter().prepend(2);
        masonry.getAdapter().notifyDataSetChanged();
        layoutView(masonry, 200, 300);
        assertThat(masonry.getFirstVisiblePosition()).isZero();
        assertThat(masonry.getAdapter().getItemId(0)).isEqualTo(expectedNewMasonryId);
        assertThat(findChildForPosition(masonry, 0).getTop()).isZero();
    }

    @Test
    @SuppressWarnings("unchecked")
    public void listViewItemExtentProviderPreservesMeasuredExtentsAcrossPrepend() {
        final ListView<ExtentBoxAdapter> list =
                (ListView<ExtentBoxAdapter>)
                        mActivity
                                .getLayoutInflater()
                                .inflate(R.layout.settle_list_start, mRoot, false);
        final ExtentBoxAdapter adapter = new ExtentBoxAdapter(mActivity, 40, 100);
        list.setAdapter(adapter);
        mRoot.addView(list, new FrameLayout.LayoutParams(200, 300));
        layoutView(list, 200, 300);
        makeWindowVisible(list);

        list.setPrependAnchorPolicy(PrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR);
        list.scrollByPixels(500);
        layoutView(list, 200, 300);
        final int posBefore = list.getFirstVisiblePosition();
        final int topBefore = findChildForPosition(list, posBefore).getTop();
        final long idBefore = adapter.getItemId(posBefore);

        // Prepend 10 items with different actual height (120px vs estimated 100px).
        adapter.prependWithActualHeight(10, 120);
        adapter.notifyItemRangeInserted(0, 10);
        layoutView(list, 200, 300);

        final View anchored = findChildForPosition(list, posBefore + 10);
        assertThat(anchored).isNotNull();
        assertThat(adapter.getItemId(posBefore + 10)).isEqualTo(idBefore);
        assertThat(anchored.getTop()).isEqualTo(topBefore);

        // Scroll upward into newly prepended items and verify upward heal reaches item 0 cleanly.
        for (int step = 0; step < 15; step++) {
            list.scrollByPixels(-150);
            layoutView(list, 200, 300);
        }
        assertThat(list.getFirstVisiblePosition()).isZero();
        assertThat(findChildForPosition(list, 0).getTop()).isZero();
        assertThat(findChildForPosition(list, 0).getHeight()).isEqualTo(120);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void listViewPrefixExtentProviderShiftsSparseDeltasAndDefaultPolicySkipsListener() {
        final ListView<PrefixExtentBoxAdapter> list =
                (ListView<PrefixExtentBoxAdapter>)
                        mActivity
                                .getLayoutInflater()
                                .inflate(R.layout.settle_list_start, mRoot, false);
        final PrefixExtentBoxAdapter adapter = new PrefixExtentBoxAdapter(mActivity, 40, 100);
        list.setAdapter(adapter);
        mRoot.addView(list, new FrameLayout.LayoutParams(200, 300));
        layoutView(list, 200, 300);
        makeWindowVisible(list);

        // Under DEFAULT policy, OnPrependAnchorListener is not invoked.
        final List<PrependEvent> events = new ArrayList<>();
        list.setOnPrependAnchorListener(
                (count, firstPos) -> events.add(new PrependEvent(count, firstPos)));
        adapter.prependWithActualHeight(2, 100);
        adapter.notifyItemRangeInserted(0, 2);
        layoutView(list, 200, 300);
        assertThat(events).isEmpty();

        // Scroll down and patch a row with an actual height different from prefix estimate.
        list.setPrependAnchorPolicy(PrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR);
        adapter.setActualHeight(10, 130);
        list.scrollByPixels(1000);
        layoutView(list, 200, 300);
        final int posBefore = list.getFirstVisiblePosition();
        final int topBefore = findChildForPosition(list, posBefore).getTop();
        final long idBefore = adapter.getItemId(posBefore);

        adapter.prependWithActualHeight(6, 110);
        adapter.notifyItemRangeInserted(0, 6);
        layoutView(list, 200, 300);

        assertThat(events).containsExactly(new PrependEvent(6, 0));
        assertThat(adapter.getItemId(posBefore + 6)).isEqualTo(idBefore);
        final View anchored = findChildForPosition(list, posBefore + 6);
        assertThat(anchored).isNotNull();
        assertThat(anchored.getTop()).isEqualTo(topBefore);
    }

    // -------------------------------------------------------------------------
    // 4. ActivePlaybackFocusController & PlaybackFocusConfig
    // -------------------------------------------------------------------------

    @Test
    public void playbackFocusConfigDefaultsAndValidation() {
        final PlaybackFocusConfig defaults = PlaybackFocusConfig.defaults();
        assertThat(defaults.getMinVisibleFraction()).isEqualTo(0.6f);
        assertThat(defaults.getTargetFocusFraction()).isEqualTo(0.5f);
        assertThat(defaults.getMaxScrollVelocityPxPerSec()).isEqualTo(1500f);
        assertThat(defaults.getDwellMillis()).isEqualTo(150L);
        assertThat(defaults.getHysteresisFraction()).isEqualTo(0.15f);

        final PlaybackFocusConfig copy = new PlaybackFocusConfig.Builder(defaults).build();
        assertThat(copy).isEqualTo(defaults);
        assertThat(copy.hashCode()).isEqualTo(defaults.hashCode());

        assertThatThrownBy(() -> new PlaybackFocusConfig.Builder().minVisibleFraction(0f))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PlaybackFocusConfig.Builder().minVisibleFraction(1.1f))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PlaybackFocusConfig.Builder().targetFocusFraction(-0.1f))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PlaybackFocusConfig.Builder().targetFocusFraction(1.1f))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PlaybackFocusConfig.Builder().maxScrollVelocityPxPerSec(-1f))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PlaybackFocusConfig.Builder().dwellMillis(-1L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PlaybackFocusConfig.Builder().hysteresisFraction(-0.05f))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PlaybackFocusConfig.Builder().hysteresisFraction(1.05f))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void copyingPlaybackSettingsPreservesCustomThresholdsAndFocusPreference() {
        final PlaybackFocusConfig feed =
                new PlaybackFocusConfig.Builder()
                        .minVisibleFraction(0.75f)
                        .targetFocusFraction(0.25f)
                        .maxScrollVelocityPxPerSec(800f)
                        .dwellMillis(300L)
                        .hysteresisFraction(0.1f)
                        .preferFocusedItem(false)
                        .build();
        final PlaybackFocusConfig.Builder copy = new PlaybackFocusConfig.Builder(feed);

        assertThat(copy.build()).isEqualTo(feed);
        final PlaybackFocusConfig tv = copy.preferFocusedItem(true).build();
        assertThat(tv.isPreferFocusedItem()).isTrue();
        assertThat(feed.isPreferFocusedItem()).isFalse();
    }

    @Test
    public void activePlaybackFocusSelectsClosestToTargetLineWithHysteresis() {
        final ListView<StableBoxAdapter> list = mountStartListView(200, 300, 20, 100);
        final List<PlaybackEvent> events = new ArrayList<>();
        final PlaybackFocusConfig config =
                new PlaybackFocusConfig.Builder()
                        .minVisibleFraction(0.6f)
                        .targetFocusFraction(0.5f)
                        .maxScrollVelocityPxPerSec(100_000f)
                        .dwellMillis(0L)
                        .hysteresisFraction(0.15f)
                        .build();

        final ActivePlaybackFocusController controller =
                list.observePlaybackFocus(
                        config,
                        (activePos, activeId, nextPos, nextId, tooFast) ->
                                events.add(
                                        new PlaybackEvent(
                                                activePos, activeId, nextPos, nextId, tooFast)));
        try {
            controller.evaluateNow();
            // Items 0 [0..100], 1 [100..200], 2 [200..300] -> item 1 is dead center at 150px.
            assertThat(controller.getActivePosition()).isEqualTo(1);
            assertThat(controller.getActiveStableId()).isEqualTo(list.getAdapter().getItemId(1));
            assertThat(controller.getNextCandidatePosition()).isEqualTo(2);
            assertThat(controller.getNextCandidateStableId())
                    .isEqualTo(list.getAdapter().getItemId(2));
            assertThat(controller.isScrollingTooFast()).isFalse();

            // Scroll down 60px: item 1 [40..140] (dist 0.20), item 2 [140..240] (dist 0.133).
            // Gap 0.067 < hysteresis 0.15 -> item 1 stays active (no flip-flop).
            list.scrollByPixels(60);
            controller.evaluateNow();
            assertThat(controller.getActivePosition()).isEqualTo(1);

            // Scroll down 30px more (total 90px): item 1 [10..110] (dist 0.30),
            // item 2 [110..210] (dist 0.033). Gap 0.267 > 0.15 -> item 2 takes focus!
            list.scrollByPixels(30);
            controller.evaluateNow();
            assertThat(controller.getActivePosition()).isEqualTo(2);
            assertThat(controller.getNextCandidatePosition()).isEqualTo(3);
        } finally {
            controller.close();
        }

        // Verify targetFocusFraction = 0f picks leading item and 1f picks trailing item.
        list.scrollToPositionWithOffset(0, 0);
        layoutView(list, 200, 300);
        final ActivePlaybackFocusController leadingController =
                list.observePlaybackFocus(
                        new PlaybackFocusConfig.Builder()
                                .targetFocusFraction(0f)
                                .dwellMillis(0L)
                                .build(),
                        (a, b, c, d, e) -> {});
        try {
            leadingController.evaluateNow();
            assertThat(leadingController.getActivePosition()).isZero();
        } finally {
            leadingController.close();
        }

        final ActivePlaybackFocusController trailingController =
                list.observePlaybackFocus(
                        new PlaybackFocusConfig.Builder()
                                .targetFocusFraction(1f)
                                .dwellMillis(0L)
                                .build(),
                        (a, b, c, d, e) -> {});
        try {
            trailingController.evaluateNow();
            assertThat(trailingController.getActivePosition()).isEqualTo(2);
        } finally {
            trailingController.close();
        }
    }

    @Test
    public void activePlaybackFocusRespectsEligibilityAndDirectionAwareNextCandidate() {
        final ListView<StableBoxAdapter> list = mountStartListView(200, 300, 20, 100);
        final PlaybackFocusConfig config =
                new PlaybackFocusConfig.Builder()
                        .minVisibleFraction(0.6f)
                        .targetFocusFraction(0.5f)
                        .maxScrollVelocityPxPerSec(100_000f)
                        .dwellMillis(0L)
                        .hysteresisFraction(0f)
                        .build();

        // Only even positions are eligible videos.
        final ActivePlaybackFocusController controller =
                list.observePlaybackFocus(
                        config, (position, stableId) -> position % 2 == 0, (a, b, c, d, e) -> {});
        try {
            controller.evaluateNow();
            // Item 1 (center) is ineligible; item 0 and item 2 tie -> deterministic position 0.
            assertThat(controller.getActivePosition()).isZero();
            // Default stationary direction is +1 -> skips ineligible 1 and pre-buffers 2!
            assertThat(controller.getNextCandidatePosition()).isEqualTo(2);
            assertThat(controller.getNextCandidateStableId())
                    .isEqualTo(list.getAdapter().getItemId(2));

            // Scroll forward so item 4 is centered -> active 4, next candidate 6 (+1 direction).
            list.scrollByPixels(300);
            controller.evaluateNow();
            assertThat(controller.getActivePosition()).isEqualTo(4);
            assertThat(controller.getNextCandidatePosition()).isEqualTo(6);

            // Scroll slightly backward (-10px) -> item 4 remains active, next candidate flips to 2!
            list.scrollByPixels(-10);
            controller.evaluateNow();
            assertThat(controller.getActivePosition()).isEqualTo(4);
            assertThat(controller.getNextCandidatePosition()).isEqualTo(2);
            assertThat(controller.getNextCandidateStableId())
                    .isEqualTo(list.getAdapter().getItemId(2));
        } finally {
            controller.close();
        }
    }

    @Test
    public void activePlaybackFocusEnforcesVelocitySuppressionAndDwellTimer() {
        final ListView<StableBoxAdapter> list = mountStartListView(200, 300, 20, 100);
        final List<PlaybackEvent> events = new ArrayList<>();
        final PlaybackFocusConfig config =
                new PlaybackFocusConfig.Builder()
                        .minVisibleFraction(0.6f)
                        .targetFocusFraction(0.5f)
                        .maxScrollVelocityPxPerSec(1000f)
                        .dwellMillis(150L)
                        .hysteresisFraction(0f)
                        .build();

        final ActivePlaybackFocusController controller =
                list.observePlaybackFocus(
                        config,
                        (activePos, activeId, nextPos, nextId, tooFast) ->
                                events.add(
                                        new PlaybackEvent(
                                                activePos, activeId, nextPos, nextId, tooFast)));
        try {
            // Initial dwell: not active until 150ms passes.
            controller.evaluateNow();
            assertThat(controller.getActivePosition()).isEqualTo(AdapterView.INVALID_POSITION);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(149));
            assertThat(controller.getActivePosition()).isEqualTo(AdapterView.INVALID_POSITION);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1));
            assertThat(controller.getActivePosition()).isEqualTo(1);
            assertThat(controller.isScrollingTooFast()).isFalse();

            // Fast scroll while item 1 remains visible (80px in 16ms = 5,000 px/s > 1000 px/s):
            // suppresses switching to item 2 and keeps visible item 1 active.
            list.scrollByPixels(80);
            assertThat(controller.isScrollingTooFast()).isTrue();
            assertThat(controller.getActivePosition()).isEqualTo(1);
            assertThat(events.get(events.size() - 1).mScrollingTooFast).isTrue();

            // Scrolling another 120px pushes item 1 completely off-screen -> pauses while tooFast!
            list.scrollByPixels(120);
            assertThat(controller.isScrollingTooFast()).isTrue();
            assertThat(controller.getActivePosition()).isEqualTo(AdapterView.INVALID_POSITION);
            assertThat(controller.getActiveStableId()).isEqualTo(AdapterView.INVALID_ROW_ID);

            // After 100ms velocity idle window, suppression clears and 150ms dwell begins for 3.
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
            assertThat(controller.isScrollingTooFast()).isFalse();
            assertThat(controller.getActivePosition()).isEqualTo(AdapterView.INVALID_POSITION);

            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(149));
            assertThat(controller.getActivePosition()).isEqualTo(AdapterView.INVALID_POSITION);

            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1));
            assertThat(controller.getActivePosition()).isEqualTo(3);
            assertThat(controller.getNextCandidatePosition()).isEqualTo(4);
            assertThat(controller.isScrollingTooFast()).isFalse();
        } finally {
            controller.close();
        }
    }

    @Test
    public void activePlaybackFocusPausesOnInvisibilityDetachAndIdempotentClose() {
        final ListView<StableBoxAdapter> list = mountStartListView(200, 300, 20, 100);
        final List<PlaybackEvent> events = new ArrayList<>();
        final AtomicInteger callbackCount = new AtomicInteger();
        final PlaybackFocusConfig config =
                new PlaybackFocusConfig.Builder().dwellMillis(0L).build();

        final ActivePlaybackFocusController controller =
                list.observePlaybackFocus(
                        config,
                        (activePos, activeId, nextPos, nextId, tooFast) -> {
                            callbackCount.incrementAndGet();
                            events.add(
                                    new PlaybackEvent(
                                            activePos, activeId, nextPos, nextId, tooFast));
                        });

        controller.evaluateNow();
        assertThat(controller.getActivePosition()).isEqualTo(1);

        // Invisibility pauses playback immediately.
        list.setVisibility(View.INVISIBLE);
        controller.evaluateNow();
        assertThat(controller.getActivePosition()).isEqualTo(AdapterView.INVALID_POSITION);
        assertThat(controller.getActiveStableId()).isEqualTo(AdapterView.INVALID_ROW_ID);

        // Restoring visibility resumes playback.
        list.setVisibility(View.VISIBLE);
        controller.evaluateNow();
        assertThat(controller.getActivePosition()).isEqualTo(1);

        // Detaching from window pauses playback immediately.
        mRoot.removeView(list);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(controller.getActivePosition()).isEqualTo(AdapterView.INVALID_POSITION);
        assertThat(controller.getActiveStableId()).isEqualTo(AdapterView.INVALID_ROW_ID);

        // Reattaching resumes playback.
        mRoot.addView(list, new FrameLayout.LayoutParams(200, 300));
        layoutView(list, 200, 300);
        makeWindowVisible(list);
        controller.evaluateNow();
        assertThat(controller.getActivePosition()).isEqualTo(1);

        // close() pauses once and subsequent close() / evaluateNow() emit nothing further.
        controller.close();
        assertThat(controller.getActivePosition()).isEqualTo(AdapterView.INVALID_POSITION);
        assertThat(controller.getActiveStableId()).isEqualTo(AdapterView.INVALID_ROW_ID);
        assertThat(controller.getNextCandidatePosition()).isEqualTo(AdapterView.INVALID_POSITION);
        assertThat(controller.getNextCandidateStableId()).isEqualTo(AdapterView.INVALID_ROW_ID);
        assertThat(controller.isScrollingTooFast()).isFalse();
        assertThat(events.get(events.size() - 1).mActivePosition)
                .isEqualTo(AdapterView.INVALID_POSITION);

        final int countAfterClose = callbackCount.get();
        controller.close();
        controller.evaluateNow();
        list.scrollByPixels(50);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(callbackCount.get()).isEqualTo(countAfterClose);
    }

    @Test
    public void activePlaybackFocusClearsStaleStableIdWhenDatasetReplacedDuringFastScroll() {
        final ListView<StableBoxAdapter> list = mountStartListView(200, 300, 20, 100);
        final PlaybackFocusConfig config =
                new PlaybackFocusConfig.Builder()
                        .minVisibleFraction(0.6f)
                        .targetFocusFraction(0.5f)
                        .maxScrollVelocityPxPerSec(1000f)
                        .dwellMillis(0L)
                        .hysteresisFraction(0f)
                        .build();

        final ActivePlaybackFocusController controller =
                list.observePlaybackFocus(config, (a, b, c, d, e) -> {});
        try {
            controller.evaluateNow();
            assertThat(controller.getActivePosition()).isEqualTo(1);
            assertThat(controller.getActiveStableId()).isEqualTo(1001L);

            // Trigger velocity suppression, then immediately replace all stable IDs in-place.
            list.scrollByPixels(200);
            assertThat(controller.isScrollingTooFast()).isTrue();
            final StableBoxAdapter adapter = list.getAdapter();
            adapter.replaceAll(9000L, 20);
            adapter.notifyDataSetChanged();
            layoutView(list, 200, 300);
            controller.evaluateNow();

            // Must NOT report the removed 1001L stable ID as active while tooFast.
            assertThat(controller.isScrollingTooFast()).isTrue();
            assertThat(controller.getActivePosition()).isEqualTo(AdapterView.INVALID_POSITION);
            assertThat(controller.getActiveStableId()).isEqualTo(AdapterView.INVALID_ROW_ID);

            // Once velocity suppression expires, a valid new item becomes active.
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
            assertThat(controller.isScrollingTooFast()).isFalse();
            assertThat(controller.getActivePosition()).isNotEqualTo(AdapterView.INVALID_POSITION);
            assertThat(controller.getActiveStableId())
                    .isEqualTo(adapter.getItemId(controller.getActivePosition()));
        } finally {
            controller.close();
        }
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    private ListView<StableBoxAdapter> mountStartListView(
            final int width, final int height, final int count, final int itemHeight) {
        final ListView<StableBoxAdapter> list =
                (ListView<StableBoxAdapter>)
                        mActivity
                                .getLayoutInflater()
                                .inflate(R.layout.settle_list_start, mRoot, false);
        final StableBoxAdapter adapter = new StableBoxAdapter(mActivity, count, itemHeight);
        list.setAdapter(adapter);
        mRoot.addView(list, new FrameLayout.LayoutParams(width, height));
        layoutView(list, width, height);
        makeWindowVisible(list);
        return list;
    }

    private GridView<StableBoxAdapter> mountGridView(
            final int lanes,
            final int width,
            final int height,
            final int count,
            final int itemHeight) {
        final GridView<StableBoxAdapter> grid = new GridView<>(mActivity);
        grid.setSnapAlignment(new SnapAlignment(0, 0));
        grid.setFixedLaneCount(lanes);
        final StableBoxAdapter adapter = new StableBoxAdapter(mActivity, count, itemHeight);
        grid.setAdapter(adapter);
        mRoot.addView(grid, new FrameLayout.LayoutParams(width, height));
        layoutView(grid, width, height);
        makeWindowVisible(grid);
        return grid;
    }

    private MasonryGridView<MasonryPhotoAdapter> mountMasonryView(
            final int lanes, final int width, final int height, final int count) {
        final MasonryGridView<MasonryPhotoAdapter> masonry = new MasonryGridView<>(mActivity);
        masonry.setFixedLaneCount(lanes);
        final MasonryPhotoAdapter adapter = new MasonryPhotoAdapter(mActivity, count);
        masonry.setAdapter(adapter);
        mRoot.addView(masonry, new FrameLayout.LayoutParams(width, height));
        layoutView(masonry, width, height);
        makeWindowVisible(masonry);
        return masonry;
    }

    private static void layoutView(final View view, final int width, final int height) {
        view.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static void makeWindowVisible(final View view) {
        final Object attachInfo = ReflectionHelpers.getField(view, "mAttachInfo");
        if (attachInfo != null) {
            ReflectionHelpers.setField(attachInfo, "mWindowVisibility", View.VISIBLE);
        }
    }

    private static View findChildAt(
            final AbstractAdapterView<?, ?> host, final float x, final float y) {
        for (int index = 0; index < host.getChildCount(); index++) {
            final View child = host.getChildAt(index);
            if (x >= child.getLeft()
                    && x <= child.getRight()
                    && y >= child.getTop()
                    && y <= child.getBottom()) {
                return child;
            }
        }
        return null;
    }

    private static View findChildForPosition(
            final AbstractAdapterView<?, ?> host, final int position) {
        for (int index = 0; index < host.getChildCount(); index++) {
            final View child = host.getChildAt(index);
            if (host.getPositionForView(child) == position) {
                return child;
            }
        }
        return null;
    }

    private static boolean hasAction(final AccessibilityNodeInfo info, final int actionId) {
        for (final AccessibilityNodeInfo.AccessibilityAction action : info.getActionList()) {
            if (action.getId() == actionId) {
                return true;
            }
        }
        return false;
    }

    private static void dispatchPinchGesture(
            final View target,
            final float focusX,
            final float focusY,
            final float startHalfSpan,
            final float endHalfSpan) {
        final long downTime = SystemClock.uptimeMillis();
        final MotionEvent down =
                MotionEvent.obtain(
                        downTime,
                        downTime,
                        MotionEvent.ACTION_DOWN,
                        focusX - startHalfSpan,
                        focusY,
                        0);
        target.dispatchTouchEvent(down);
        down.recycle();

        final MotionEvent pointerDown =
                obtainTwoPointerEvent(
                        downTime,
                        downTime + 10L,
                        MotionEvent.ACTION_POINTER_DOWN
                                | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                        focusX - startHalfSpan,
                        focusY,
                        focusX + startHalfSpan,
                        focusY);
        target.dispatchTouchEvent(pointerDown);
        pointerDown.recycle();

        final int steps = 8;
        for (int step = 1; step <= steps; step++) {
            final float fraction = (float) step / (float) steps;
            final float halfSpan = startHalfSpan + (endHalfSpan - startHalfSpan) * fraction;
            final MotionEvent move =
                    obtainTwoPointerEvent(
                            downTime,
                            downTime + 10L + step * 16L,
                            MotionEvent.ACTION_MOVE,
                            focusX - halfSpan,
                            focusY,
                            focusX + halfSpan,
                            focusY);
            target.dispatchTouchEvent(move);
            move.recycle();
        }

        final MotionEvent pointerUp =
                obtainTwoPointerEvent(
                        downTime,
                        downTime + 160L,
                        MotionEvent.ACTION_POINTER_UP
                                | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                        focusX - endHalfSpan,
                        focusY,
                        focusX + endHalfSpan,
                        focusY);
        target.dispatchTouchEvent(pointerUp);
        pointerUp.recycle();

        final MotionEvent up =
                MotionEvent.obtain(
                        downTime,
                        downTime + 170L,
                        MotionEvent.ACTION_UP,
                        focusX - endHalfSpan,
                        focusY,
                        0);
        target.dispatchTouchEvent(up);
        up.recycle();
    }

    private static MotionEvent obtainTwoPointerEvent(
            final long downTime,
            final long eventTime,
            final int action,
            final float x0,
            final float y0,
            final float x1,
            final float y1) {
        final MotionEvent.PointerProperties[] props =
                new MotionEvent.PointerProperties[] {
                    new MotionEvent.PointerProperties(), new MotionEvent.PointerProperties()
                };
        props[0].id = 0;
        props[0].toolType = MotionEvent.TOOL_TYPE_FINGER;
        props[1].id = 1;
        props[1].toolType = MotionEvent.TOOL_TYPE_FINGER;

        final MotionEvent.PointerCoords[] coords =
                new MotionEvent.PointerCoords[] {
                    new MotionEvent.PointerCoords(), new MotionEvent.PointerCoords()
                };
        coords[0].x = x0;
        coords[0].y = y0;
        coords[0].pressure = 1f;
        coords[0].size = 1f;
        coords[1].x = x1;
        coords[1].y = y1;
        coords[1].pressure = 1f;
        coords[1].size = 1f;

        return MotionEvent.obtain(
                downTime, eventTime, action, 2, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0);
    }

    private static final class StableBoxAdapter extends IncrementalAdapter {
        private final Context mContext;
        private final int mItemHeight;
        private final List<Long> mIds = new ArrayList<>();
        private long mNextPrependId = -1L;

        StableBoxAdapter(final Context context, final int initialCount, final int itemHeight) {
            mContext = context;
            mItemHeight = itemHeight;
            for (int index = 0; index < initialCount; index++) {
                mIds.add(1000L + index);
            }
        }

        long peekNextPrependId(final int count) {
            return mNextPrependId - (count - 1L);
        }

        void prepend(final int count) {
            final List<Long> added = new ArrayList<>(count);
            for (int index = count - 1; index >= 0; index--) {
                added.add(mNextPrependId - index);
            }
            mNextPrependId -= count;
            mIds.addAll(0, added);
        }

        void replaceAll(final long baseId, final int count) {
            mIds.clear();
            for (int index = 0; index < count; index++) {
                mIds.add(baseId + index);
            }
        }

        @Override
        public int getCount() {
            return mIds.size();
        }

        @Override
        public Object getItem(final int position) {
            return mIds.get(position);
        }

        @Override
        public long getItemId(final int position) {
            return mIds.get(position);
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View view = convertView != null ? convertView : new View(mContext);
            view.setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, mItemHeight));
            return view;
        }
    }

    private static final class MasonryPhotoAdapter extends IncrementalAdapter
            implements MasonryItemAspectRatios {
        private final Context mContext;
        private final List<Long> mIds = new ArrayList<>();
        private long mNextPrependId = -1L;

        MasonryPhotoAdapter(final Context context, final int initialCount) {
            mContext = context;
            for (int index = 0; index < initialCount; index++) {
                mIds.add(2000L + index);
            }
        }

        long peekNextPrependId(final int count) {
            return mNextPrependId - (count - 1L);
        }

        void prepend(final int count) {
            final List<Long> added = new ArrayList<>(count);
            for (int index = count - 1; index >= 0; index--) {
                added.add(mNextPrependId - index);
            }
            mNextPrependId -= count;
            mIds.addAll(0, added);
        }

        @Override
        public int getCount() {
            return mIds.size();
        }

        @Override
        public Object getItem(final int position) {
            return mIds.get(position);
        }

        @Override
        public long getItemId(final int position) {
            return mIds.get(position);
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public float getItemAspectRatio(final int position) {
            return (position % 3 == 0) ? 0.8f : 1.0f;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            return convertView != null ? convertView : new View(mContext);
        }
    }

    private static final class ExtentBoxAdapter extends IncrementalAdapter
            implements ItemExtentProvider {
        private final Context mContext;
        private final int mEstimatedHeight;
        private final List<Long> mIds = new ArrayList<>();
        private final List<Integer> mActualHeights = new ArrayList<>();
        private long mNextPrependId = -1L;

        ExtentBoxAdapter(final Context context, final int initialCount, final int height) {
            mContext = context;
            mEstimatedHeight = height;
            for (int index = 0; index < initialCount; index++) {
                mIds.add(3000L + index);
                mActualHeights.add(height);
            }
        }

        void prependWithActualHeight(final int count, final int actualHeight) {
            final List<Long> addedIds = new ArrayList<>(count);
            final List<Integer> addedHeights = new ArrayList<>(count);
            for (int index = count - 1; index >= 0; index--) {
                addedIds.add(mNextPrependId - index);
                addedHeights.add(actualHeight);
            }
            mNextPrependId -= count;
            mIds.addAll(0, addedIds);
            mActualHeights.addAll(0, addedHeights);
        }

        @Override
        public int getCount() {
            return mIds.size();
        }

        @Override
        public Object getItem(final int position) {
            return mIds.get(position);
        }

        @Override
        public long getItemId(final int position) {
            return mIds.get(position);
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public int getItemExtent(
                final int position, final ViewGroup parent, final boolean vertical) {
            return mEstimatedHeight;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View view = convertView != null ? convertView : new View(mContext);
            view.setLayoutParams(
                    new ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, mActualHeights.get(position)));
            return view;
        }
    }

    private static final class PrefixExtentBoxAdapter extends IncrementalAdapter
            implements ItemExtentProvider {
        private final Context mContext;
        private final int mEstimatedHeight;
        private final List<Long> mIds = new ArrayList<>();
        private final List<Integer> mActualHeights = new ArrayList<>();
        private long mNextPrependId = -1L;

        PrefixExtentBoxAdapter(final Context context, final int initialCount, final int height) {
            mContext = context;
            mEstimatedHeight = height;
            for (int index = 0; index < initialCount; index++) {
                mIds.add(4000L + index);
                mActualHeights.add(height);
            }
        }

        void setActualHeight(final int position, final int height) {
            mActualHeights.set(position, height);
        }

        void prependWithActualHeight(final int count, final int actualHeight) {
            final List<Long> addedIds = new ArrayList<>(count);
            final List<Integer> addedHeights = new ArrayList<>(count);
            for (int index = count - 1; index >= 0; index--) {
                addedIds.add(mNextPrependId - index);
                addedHeights.add(actualHeight);
            }
            mNextPrependId -= count;
            mIds.addAll(0, addedIds);
            mActualHeights.addAll(0, addedHeights);
        }

        @Override
        public int getCount() {
            return mIds.size();
        }

        @Override
        public Object getItem(final int position) {
            return mIds.get(position);
        }

        @Override
        public long getItemId(final int position) {
            return mIds.get(position);
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public int getItemExtent(
                final int position, final ViewGroup parent, final boolean vertical) {
            return mEstimatedHeight;
        }

        @Override
        public long getItemExtentPrefix(
                final int position, final ViewGroup parent, final boolean vertical) {
            return (long) position * mEstimatedHeight;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View view = convertView != null ? convertView : new View(mContext);
            view.setLayoutParams(
                    new ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, mActualHeights.get(position)));
            return view;
        }
    }

    private static final class TierEvent {
        final int mColumnCount;
        final int mTierIndex;
        final long mFocalStableId;
        final int mFocalPosition;

        TierEvent(
                final int columnCount,
                final int tierIndex,
                final long focalStableId,
                final int focalPosition) {
            mColumnCount = columnCount;
            mTierIndex = tierIndex;
            mFocalStableId = focalStableId;
            mFocalPosition = focalPosition;
        }
    }

    private static final class ProgressEvent {
        final float mZoomProgress;
        final float mVisualScale;
        final boolean mPinching;

        ProgressEvent(final float zoomProgress, final float visualScale, final boolean pinching) {
            mZoomProgress = zoomProgress;
            mVisualScale = visualScale;
            mPinching = pinching;
        }
    }

    private static final class PrependEvent {
        final int mCount;
        final int mFirstPos;

        PrependEvent(final int count, final int firstPos) {
            mCount = count;
            mFirstPos = firstPos;
        }

        @Override
        public boolean equals(final Object other) {
            if (!(other instanceof PrependEvent)) {
                return false;
            }
            final PrependEvent that = (PrependEvent) other;
            return mCount == that.mCount && mFirstPos == that.mFirstPos;
        }

        @Override
        public int hashCode() {
            return 31 * mCount + mFirstPos;
        }

        @NonNull
        @Override
        public String toString() {
            return "PrependEvent{count=" + mCount + ", firstPos=" + mFirstPos + '}';
        }
    }

    private static final class PlaybackEvent {
        final int mActivePosition;
        final long mActiveStableId;
        final int mNextCandidatePosition;
        final long mNextCandidateStableId;
        final boolean mScrollingTooFast;

        PlaybackEvent(
                final int activePosition,
                final long activeStableId,
                final int nextCandidatePosition,
                final long nextCandidateStableId,
                final boolean scrollingTooFast) {
            mActivePosition = activePosition;
            mActiveStableId = activeStableId;
            mNextCandidatePosition = nextCandidatePosition;
            mNextCandidateStableId = nextCandidateStableId;
            mScrollingTooFast = scrollingTooFast;
        }
    }
}
