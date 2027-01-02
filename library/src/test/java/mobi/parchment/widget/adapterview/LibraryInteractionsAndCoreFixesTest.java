// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Looper;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.FrameLayout;
import androidx.annotation.NonNull;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.AsyncListAdapter.SubmitOutcome;
import mobi.parchment.widget.adapterview.SectionAdapter.CollapseMode;
import mobi.parchment.widget.adapterview.gridview.GridSpanSizeLookup;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import mobi.parchment.widget.foldable.FoldHingeBounds;
import mobi.parchment.widget.foldable.HingeSpanPolicy;
import mobi.parchment.widget.haptics.HapticDetentConfig;
import mobi.parchment.widget.haptics.HapticDetentController;
import mobi.parchment.widget.haptics.HapticDetentType;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "mdpi")
public final class LibraryInteractionsAndCoreFixesTest {

    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mActivity = Robolectric.buildActivity(Activity.class).setup().get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
    }

    // -------------------------------------------------------------------------
    // 1. AsyncListAdapter: Difference metadata + generation-aware SubmitOutcome
    // -------------------------------------------------------------------------

    @Test
    public void asyncListAdapterComputesExactDifferenceMetadataForPrependMidInsertAppendAndPatch() {
        final ManualExecutor worker = new ManualExecutor();
        final TestAsyncAdapter adapter = new TestAsyncAdapter(worker);
        final RecordingUpdateObserver observer = new RecordingUpdateObserver();
        adapter.registerDataSetObserver(observer);

        // Initial load: [] -> [10, 11, 12]
        adapter.submitList(Arrays.asList(row(10, "a"), row(11, "b"), row(12, "c")));
        worker.runNext();
        idleMain();
        assertThat(observer.mLastUpdate.prependedCount()).isEqualTo(3);
        assertThat(observer.mLastUpdate.changedStart()).isZero();
        assertThat(observer.mLastUpdate.changedEnd()).isEqualTo(3);

        // Pure top prepend: [10, 11, 12] -> [8, 9, 10, 11, 12]
        adapter.submitList(
                Arrays.asList(row(8, "x"), row(9, "y"), row(10, "a"), row(11, "b"), row(12, "c")));
        worker.runNext();
        idleMain();
        assertThat(observer.mLastUpdate.prependedCount()).isEqualTo(2);
        assertThat(observer.mLastUpdate.changedStart()).isZero();
        assertThat(observer.mLastUpdate.changedEnd()).isEqualTo(5);

        // Bottom append: [8, 9, 10, 11, 12] -> [8, 9, 10, 11, 12, 13, 14]
        adapter.submitList(
                Arrays.asList(
                        row(8, "x"),
                        row(9, "y"),
                        row(10, "a"),
                        row(11, "b"),
                        row(12, "c"),
                        row(13, "d"),
                        row(14, "e")));
        worker.runNext();
        idleMain();
        assertThat(observer.mLastUpdate.prependedCount()).isZero();
        assertThat(observer.mLastUpdate.changedStart()).isEqualTo(5);
        assertThat(observer.mLastUpdate.changedEnd()).isEqualTo(7);

        // Mid insert at index 2: [8, 9, 99, 10, 11, 12, 13, 14]
        adapter.submitList(
                Arrays.asList(
                        row(8, "x"),
                        row(9, "y"),
                        row(99, "mid"),
                        row(10, "a"),
                        row(11, "b"),
                        row(12, "c"),
                        row(13, "d"),
                        row(14, "e")));
        worker.runNext();
        idleMain();
        assertThat(observer.mLastUpdate.prependedCount()).isZero();
        assertThat(observer.mLastUpdate.changedStart()).isEqualTo(2);
        assertThat(observer.mLastUpdate.changedEnd()).isEqualTo(8);

        // Single content-only patch at index 3
        adapter.submitList(
                Arrays.asList(
                        row(8, "x"),
                        row(9, "y"),
                        row(99, "mid"),
                        row(10, "a-edited"),
                        row(11, "b"),
                        row(12, "c"),
                        row(13, "d"),
                        row(14, "e")));
        worker.runNext();
        idleMain();
        assertThat(observer.mLastUpdate.changesStructure()).isFalse();
        assertThat(observer.mLastUpdate.prependedCount()).isZero();
        assertThat(observer.mLastUpdate.changedStart()).isEqualTo(3);
        assertThat(observer.mLastUpdate.changedEnd()).isEqualTo(4);
        assertThat(observer.mLastUpdate.payloadAt(3)).isEqualTo("a->a-edited");
    }

    @Test
    public void asyncListAdapterListenerAlwaysResolvesOnEmptyIdenticalSupersedeRevertAndReject() {
        final ManualExecutor worker = new ManualExecutor();
        final TestAsyncAdapter adapter = new TestAsyncAdapter(worker);
        final List<SubmitOutcome> outcomes = new ArrayList<>();

        // 1. Immediate empty-to-empty no-op and null list commit immediately without worker task.
        adapter.submitList(Collections.emptyList(), outcomes::add);
        adapter.submitList(null, outcomes::add);
        assertThat(outcomes).containsExactly(SubmitOutcome.COMMITTED, SubmitOutcome.COMMITTED);
        assertThat(worker.mQueue).isEmpty();

        // 2. Normal commit followed by identical-content commit (empty diff).
        outcomes.clear();
        final List<Row> base = Arrays.asList(row(1, "one"), row(2, "two"));
        adapter.submitList(base, outcomes::add);
        worker.runNext();
        idleMain();
        assertThat(outcomes).containsExactly(SubmitOutcome.COMMITTED);

        adapter.submitList(Arrays.asList(row(1, "one"), row(2, "two")), outcomes::add);
        worker.runNext();
        idleMain();
        assertThat(outcomes).containsExactly(SubmitOutcome.COMMITTED, SubmitOutcome.COMMITTED);

        // 3. Raw submitList reverting to currently published list still supersedes in-flight
        // listener!
        final List<SubmitOutcome> supersededOutcomes = new ArrayList<>();
        adapter.submitList(Arrays.asList(row(3, "three")), supersededOutcomes::add);
        adapter.submitList(Arrays.asList(row(1, "one"), row(2, "two")));
        assertThat(supersededOutcomes).containsExactly(SubmitOutcome.SUPERSEDED);
        worker.runAll();
        idleMain();
        assertThat(adapter.getCount()).isEqualTo(2);
        assertThat(adapter.getItem(0).mId).isEqualTo(1L);

        // 4. Duplicate stable IDs notify REJECTED before throwing IllegalArgumentException on main.
        final List<SubmitOutcome> dupOutcomes = new ArrayList<>();
        adapter.submitList(Arrays.asList(row(5, "first"), row(5, "dup")), dupOutcomes::add);
        worker.runNext();
        assertThatThrownBy(LibraryInteractionsAndCoreFixesTest::idleMain)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("5");
        assertThat(dupOutcomes).containsExactly(SubmitOutcome.REJECTED);
        assertThat(adapter.getCount()).isEqualTo(2);

        // 5. Worker RejectedExecutionException notifies REJECTED and rolls back cleanly.
        final List<SubmitOutcome> rejectedOutcomes = new ArrayList<>();
        worker.mReject = true;
        assertThatThrownBy(() ->
                        adapter.submitList(Arrays.asList(row(9, "fail")), rejectedOutcomes::add))
                .isInstanceOf(RejectedExecutionException.class);
        assertThat(rejectedOutcomes).containsExactly(SubmitOutcome.REJECTED);
        worker.mReject = false;

        // Adapter remains usable after rejection.
        final List<SubmitOutcome> recovery = new ArrayList<>();
        adapter.submitList(Arrays.asList(row(9, "ok")), recovery::add);
        worker.runNext();
        idleMain();
        assertThat(recovery).containsExactly(SubmitOutcome.COMMITTED);
        assertThat(adapter.getItem(0).mId).isEqualTo(9L);
    }

    // -------------------------------------------------------------------------
    // 2. HingeSpanPolicy in GridView + Adaptive & WRAP_CONTENT hinge math
    // -------------------------------------------------------------------------

    @Test
    public void gridViewEnforcesHingeSpanPolicyAndAccountsForHingeInAdaptiveAndWrapContent() {
        final GridView<FixedRowsAdapter> grid = new GridView<>(mActivity);
        grid.setFixedLaneCount(4);
        grid.setAdapter(new FixedRowsAdapter(10, 80, true));
        grid.setFoldHingeBounds(new FoldHingeBounds(new Rect(480, 0, 520, 400), true, true));
        grid.setSpanSizeLookup(
                new GridSpanSizeLookup() {
                    @Override
                    public int getSpanSize(final int position, final int laneCount) {
                        if (position <= 2) return laneCount;
                        return position == 4 ? 2 : 1;
                    }

                    @NonNull
                    @Override
                    public HingeSpanPolicy getHingeSpanPolicy(
                            final int position, final int laneCount) {
                        if (position == 0) return HingeSpanPolicy.SPAN_ACROSS;
                        if (position == 1 || position == 3 || position == 4) {
                            return HingeSpanPolicy.LEFT_PANE_ONLY;
                        }
                        if (position == 2) return HingeSpanPolicy.RIGHT_PANE_ONLY;
                        return HingeSpanPolicy.SPAN_ACROSS;
                    }
                });
        mRoot.addView(grid, new FrameLayout.LayoutParams(1000, 400));
        relayout(grid, 1000, 400);

        final View bannerAcross = grid.sceneLayout().getViewForPosition(0);
        final View leftBanner = grid.sceneLayout().getViewForPosition(1);
        final View rightBanner = grid.sceneLayout().getViewForPosition(2);
        final View leftSingle = grid.sceneLayout().getViewForPosition(3);
        final View leftDouble = grid.sceneLayout().getViewForPosition(4);

        assertThat(bannerAcross.getLeft()).isZero();
        assertThat(bannerAcross.getRight()).isEqualTo(1000);

        assertThat(leftBanner.getLeft()).isZero();
        assertThat(leftBanner.getRight()).isEqualTo(480);

        assertThat(rightBanner.getLeft()).isEqualTo(520);
        assertThat(rightBanner.getRight()).isEqualTo(1000);
        assertThat(rightBanner.getTop()).isEqualTo(leftBanner.getTop());

        // pos 3 is 1 lane in left pane; pos 4 is 2 lanes LEFT_PANE_ONLY so it wraps rather than
        // straddling [480..520]!
        assertThat(leftSingle.getLeft()).isZero();
        assertThat(leftSingle.getRight()).isEqualTo(240);
        assertThat(leftDouble.getLeft()).isZero();
        assertThat(leftDouble.getRight()).isEqualTo(480);
        assertThat(leftDouble.getTop()).isGreaterThan(leftSingle.getTop());

        // P2-5: Adaptive lane count subtracts separating vertical hinge width.
        final GridView<FixedRowsAdapter> adaptive = new GridView<>(mActivity);
        adaptive.setMinLaneSize(150);
        adaptive.setAdapter(new FixedRowsAdapter(12, 80, true));
        // 600px without hinge -> 4 lanes; with 40px separating hinge [280,320] -> 560/150 = 3
        // lanes!
        adaptive.setFoldHingeBounds(new FoldHingeBounds(new Rect(280, 0, 320, 400), true, true));
        mRoot.addView(adaptive, new FrameLayout.LayoutParams(600, 400));
        relayout(adaptive, 600, 400);
        assertThat(adaptive.getResolvedLaneCount()).isEqualTo(3);

        // P2-5: WRAP_CONTENT (AT_MOST) accounts for hinge gap so right-pane children aren't
        // clipped.
        final GridView<FixedRowsAdapter> wrapped = new GridView<>(mActivity);
        wrapped.setFixedLaneCount(4);
        wrapped.setAdapter(new FixedRowsAdapter(4, 80, true));
        wrapped.setFoldHingeBounds(new FoldHingeBounds(new Rect(480, 0, 520, 400), true, true));
        mRoot.addView(
                wrapped,
                new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
        wrapped.measure(
                View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY));
        assertThat(wrapped.getMeasuredWidth()).isEqualTo(1000);
    }

    // -------------------------------------------------------------------------
    // 3. GridPinchZoomController fixes
    // -------------------------------------------------------------------------

    @Test
    public void gridPinchZoomControllerAvoidsSnapFightRespectsDisallowInterceptAndSavesState() {
        final GridView<FixedRowsAdapter> grid = new GridView<>(mActivity);
        final AbstractAdapterView<?, ?> gridHost = grid;
        grid.setFixedLaneCount(3);
        grid.setSnapAlignment(SnapAlignment.CENTER);
        grid.setMagneticSnapPolicy(new MagneticSnapPolicy(120, 2000f));
        grid.setAdapter(new FixedRowsAdapter(60, 100, true));
        mRoot.addView(grid, new FrameLayout.LayoutParams(300, 400));
        relayout(grid, 300, 400);

        // Drag off-center slightly with 1 finger, then drop 2nd finger for pinch takeover:
        // must cancel collection touch WITHOUT launching a snap animation!
        final GridPinchZoomController controller =
                GridPinchZoomController.attach(grid, new int[] {1, 2, 3, 4}, null);
        final long t0 = SystemClock.uptimeMillis();
        dispatchTouch(grid, t0, MotionEvent.ACTION_DOWN, 150f, 200f);
        dispatchTouch(grid, t0 + 16, MotionEvent.ACTION_MOVE, 150f, 160f);
        final MotionEvent ptrDown =
                obtainTwoPointerEvent(
                        t0,
                        t0 + 32,
                        MotionEvent.ACTION_POINTER_DOWN
                                | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                        100f,
                        160f,
                        200f,
                        160f);
        grid.dispatchTouchEvent(ptrDown);
        ptrDown.recycle();
        assertThat(gridHost.currentScrollState()).isEqualTo(ScrollState.idle);

        final MotionEvent cancel =
                MotionEvent.obtain(t0, t0 + 48, MotionEvent.ACTION_CANCEL, 0, 0, 0);
        grid.dispatchTouchEvent(cancel);
        cancel.recycle();

        // Respects requestDisallowInterceptTouchEvent(true) from child.
        final long t1 = t0 + 200;
        dispatchTouch(grid, t1, MotionEvent.ACTION_DOWN, 150f, 200f);
        grid.requestDisallowInterceptTouchEvent(true);
        final MotionEvent blockedPtrDown =
                obtainTwoPointerEvent(
                        t1,
                        t1 + 16,
                        MotionEvent.ACTION_POINTER_DOWN
                                | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                        100f,
                        200f,
                        200f,
                        200f);
        grid.dispatchTouchEvent(blockedPtrDown);
        blockedPtrDown.recycle();
        assertThat(controller.isPinching()).isFalse();
        dispatchTouch(grid, t1 + 32, MotionEvent.ACTION_UP, 150f, 200f);

        // Mid-settle pinch #2 and single-finger ACTION_DOWN settle cancel.
        // Use spans exceeding ScaleGestureDetector's minimum span threshold (~170px on mdpi).
        final long t2 = t1 + 200;
        dispatchTouch(grid, t2, MotionEvent.ACTION_DOWN, 30f, 200f);
        final MotionEvent pDown =
                obtainTwoPointerEvent(
                        t2,
                        t2 + 16,
                        MotionEvent.ACTION_POINTER_DOWN
                                | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                        30f,
                        200f,
                        270f,
                        200f);
        grid.dispatchTouchEvent(pDown);
        pDown.recycle();
        for (int s = 1; s <= 6; s++) {
            final float half = 120f + s * 6f; // 240px -> 312px (~1.18x after slop, stays in tier)
            final MotionEvent mv =
                    obtainTwoPointerEvent(
                            t2,
                            t2 + 16 + s * 16L,
                            MotionEvent.ACTION_MOVE,
                            150f - half,
                            200f,
                            150f + half,
                            200f);
            grid.dispatchTouchEvent(mv);
            mv.recycle();
        }
        assertThat(controller.isPinching()).isTrue();
        final float preSettleScale = grid.getScaleX();
        assertThat(preSettleScale).isGreaterThan(1.02f);
        // Lift pointer 1 only -> triggers settle animator while scale != 1f.
        final MotionEvent pUp =
                obtainTwoPointerEvent(
                        t2,
                        t2 + 120,
                        MotionEvent.ACTION_POINTER_UP
                                | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                        150f - 156f,
                        200f,
                        150f + 156f,
                        200f);
        grid.dispatchTouchEvent(pUp);
        pUp.recycle();
        // Advance settle animator halfway to simulate mid-settle interruption.
        final android.animation.ValueAnimator settleAnimator =
                ReflectionHelpers.getField(controller, "mSettleAnimator");
        assertThat(settleAnimator.isStarted()).isTrue();
        settleAnimator.setCurrentFraction(0.5f);
        final float midSettleScale = grid.getScaleX();
        assertThat(midSettleScale).isBetween(1.01f, preSettleScale);

        // Resume pinch #2 mid-settle without ACTION_DOWN -> no scale jump back to 1f!
        final MotionEvent pDown2 =
                obtainTwoPointerEvent(
                        t2,
                        t2 + 140,
                        MotionEvent.ACTION_POINTER_DOWN
                                | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                        30f,
                        200f,
                        270f,
                        200f);
        grid.dispatchTouchEvent(pDown2);
        pDown2.recycle();
        final MotionEvent tinySpread =
                obtainTwoPointerEvent(t2, t2 + 156, MotionEvent.ACTION_MOVE, 20f, 200f, 280f, 200f);
        grid.dispatchTouchEvent(tinySpread);
        tinySpread.recycle();
        final MotionEvent tinySpread2 =
                obtainTwoPointerEvent(t2, t2 + 172, MotionEvent.ACTION_MOVE, 18f, 200f, 282f, 200f);
        grid.dispatchTouchEvent(tinySpread2);
        tinySpread2.recycle();
        assertThat(grid.getScaleX()).isGreaterThanOrEqualTo(midSettleScale - 0.02f);

        // Lift both fingers to start settle again, then single-finger ACTION_DOWN cancels settle
        // cleanly back to 1f.
        dispatchTouch(grid, t2 + 188, MotionEvent.ACTION_UP, 18f, 200f);
        assertThat(settleAnimator.isStarted()).isTrue();
        settleAnimator.setCurrentFraction(0.4f);
        assertThat(grid.getScaleX()).isGreaterThan(1.01f);
        dispatchTouch(grid, t2 + 200, MotionEvent.ACTION_DOWN, 150f, 200f);
        assertThat(settleAnimator.isRunning()).isFalse();
        assertThat(settleAnimator.isStarted()).isFalse();
        assertThat(grid.getScaleX()).isEqualTo(1f);
        assertThat(grid.getScaleY()).isEqualTo(1f);
        dispatchTouch(grid, t2 + 216, MotionEvent.ACTION_UP, 150f, 200f);

        // External host lane count change resyncs in zoomIn() / zoomOut().
        grid.setFixedLaneCount(4);
        relayout(grid, 300, 400);
        assertThat(controller.zoomIn()).isTrue();
        assertThat(controller.getCurrentColumnCount()).isEqualTo(3);

        // saveState() / restoreState() round-trip + re-attach closes previous controller cleanly.
        controller.setColumnCount(2);
        relayout(grid, 300, 400);
        final Bundle saved = controller.saveState();
        final GridPinchZoomController replacement =
                GridPinchZoomController.attach(grid, new int[] {1, 2, 3, 4}, null);
        // Previous controller is closed by re-attach!
        assertThat(controller.zoomIn()).isFalse();
        assertThat(gridHost.mPinchZoomController).isSameAs(replacement);

        grid.setFixedLaneCount(4);
        relayout(grid, 300, 400);
        replacement.restoreState(null); // no-op
        replacement.restoreState(saved);
        assertThat(replacement.getCurrentColumnCount()).isEqualTo(2);
        relayout(grid, 300, 400);
        assertThat(grid.getResolvedLaneCount()).isEqualTo(2);

        // GridLayoutManager.savesItemPositionAnchor() preserves item anchor after fixed lane change
        // even without stable IDs.
        final GridView<FixedRowsAdapter> nonStable = new GridView<>(mActivity);
        nonStable.setFixedLaneCount(3);
        nonStable.setAdapter(new FixedRowsAdapter(40, 100, false));
        mRoot.addView(nonStable, new FrameLayout.LayoutParams(300, 400));
        relayout(nonStable, 300, 400);
        nonStable.scrollToPositionWithOffset(12, 0);
        relayout(nonStable, 300, 400);
        final Parcelable state = ((AbstractAdapterView<?, ?>) nonStable).onSaveInstanceState();
        assertThat(state).isInstanceOf(StableLayoutManagerState.class);

        replacement.close();
    }

    // -------------------------------------------------------------------------
    // 4. ItemExtentIndex generation refresh, isTopPrependUpdate, SectionAdapter,
    //    retainDrawnWindow, & negative restoreViewportStart
    // -------------------------------------------------------------------------

    @Test
    public void itemExtentIndexRefreshesGenerationOnPrependSoSplicedTreeIsNotDiscarded() {
        final VersionedExtentAdapter adapter = new VersionedExtentAdapter(mActivity, 40, 100);
        final ListView<VersionedExtentAdapter> list = new ListView<>(mActivity);
        list.setAdapter(adapter);
        mRoot.addView(list, new FrameLayout.LayoutParams(200, 300));
        relayout(list, 200, 300);

        // Materialize scalar extent tree by scrolling mid-list.
        list.scrollByPixels(1000);
        relayout(list, 200, 300);
        final int queriesBeforePrepend = adapter.mExtentQueries;
        assertThat(queriesBeforePrepend).isGreaterThanOrEqualTo(10);

        // Prepend 5 items AND bump provider generation!
        adapter.prepend(5);
        adapter.notifyItemRangeInserted(0, 5);
        final int queriesRightAfterSplice = adapter.mExtentQueries;
        assertThat(queriesRightAfterSplice - queriesBeforePrepend).isEqualTo(5);

        list.scrollByPixels(100);
        relayout(list, 200, 300);
        assertThat(adapter.mExtentQueries - queriesRightAfterSplice).isLessThanOrEqualTo(3);
    }

    @Test
    public void isTopPrependUpdateRejectsMoveAndRemoveAndRetainDrawnWindowSyncsObservers() {
        final MutableRowsAdapter adapter = new MutableRowsAdapter(30, 100);
        final ListView<MutableRowsAdapter> list = new ListView<>(mActivity);
        list.setSnapAlignment(SnapAlignment.START);
        list.setAdapter(adapter);
        mRoot.addView(list, new FrameLayout.LayoutParams(200, 300));
        relayout(list, 200, 300);

        final List<Integer> prepends = new ArrayList<>();
        list.setPrependAnchorPolicy(PrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR);
        list.setOnPrependAnchorListener((count, first) -> prepends.add(count));

        list.scrollByPixels(1000);
        relayout(list, 200, 300);
        final int visibleBefore = list.getFirstVisiblePosition();
        assertThat(visibleBefore).isEqualTo(10);

        // 1. Move(5 -> 0) and Remove(0, 2) must NOT misfire OnPrependAnchorListener!
        final Long moved = adapter.mIds.remove(5);
        adapter.mIds.add(0, moved);
        adapter.notifyItemRangeMoved(5, 0, 1);
        relayout(list, 200, 300);
        assertThat(prepends).isEmpty();

        adapter.mIds.remove(0);
        adapter.mIds.remove(0);
        adapter.notifyItemRangeRemoved(0, 2);
        relayout(list, 200, 300);
        assertThat(prepends).isEmpty();

        // 2. True prepend while scrolled down takes retainDrawnWindow fast path (no relayout)
        // and immediately syncs ScrollItemState, ViewportObservers, WorkingRangeTracker, and
        // OnScrollListener.onScrollItemsChanged!
        final List<Integer> viewportFirsts = new ArrayList<>();
        list.addOnViewportChangedListener(
                (v, state) -> viewportFirsts.add(state.getFirstVisiblePosition()));
        final List<Integer> workingVisibleFirsts = new ArrayList<>();
        final WorkingRangeSubscription sub =
                list.observeWorkingRange(
                        new OnWorkingRangeListener() {
                            @Override
                            public void onWorkingRangeChanged(
                                    final View view, final WorkingRangeSnapshot snapshot) {
                                workingVisibleFirsts.add(snapshot.getVisibleFirst());
                            }
                        });
        final List<Integer> scrollItemsCurrent = new ArrayList<>();
        list.addOnScrollListener(
                new OnScrollListener() {
                    @Override
                    public void onScrollItemsChanged(
                            final AbstractAdapterView<?, ?> view, final ScrollItemState state) {
                        scrollItemsCurrent.add(state.getCurrentPosition());
                    }

                    @Override
                    public void onScrolled(
                            final AbstractAdapterView<?, ?> view, final int displacement) {}

                    @Override
                    public void onScrollStateChanged(
                            final AbstractAdapterView<?, ?> view, final ScrollState scrollState) {}
                });

        final int beforePos = list.getFirstVisiblePosition();
        viewportFirsts.clear();
        workingVisibleFirsts.clear();
        scrollItemsCurrent.clear();

        adapter.prepend(4);
        adapter.notifyItemRangeInserted(0, 4);

        // No relayout called yet — retainDrawnWindow synced everything immediately!
        assertThat(prepends).containsExactly(4);
        assertThat(list.getScrollItemState().getCurrentPosition()).isEqualTo(beforePos + 4);
        assertThat(workingVisibleFirsts).contains(beforePos + 4);
        assertThat(scrollItemsCurrent).contains(beforePos + 4);
        idleMain(); // ViewportObservers delivers posted snapshot on main looper
        assertThat(viewportFirsts).contains(beforePos + 4);
        sub.close();
    }

    @Test
    public void
            sectionAdapterPreservesSectionZeroPrependAndCollapsedHeaderPayloadOnStructuralDiff() {
        final ManualExecutor worker = new ManualExecutor();
        final TestAsyncAdapter sec0 = new TestAsyncAdapter(worker);
        final TestAsyncAdapter sec1 = new TestAsyncAdapter(worker);
        sec0.submitList(Arrays.asList(row(1, "h0"), row(2, "b0")));
        sec1.submitList(Arrays.asList(row(10, "h1"), row(11, "b1")));
        worker.runAll();
        idleMain();

        final SectionAdapter sections =
                new SectionAdapter(
                        8,
                        SectionAdapter.StableIdMode.ISOLATED,
                        SectionAdapter.ViewTypeMode.ISOLATED);
        sections.insertSection(0, sec0, 1);
        sections.insertSection(1, sec1, 2);

        final RecordingUpdateObserver observer = new RecordingUpdateObserver();
        sections.registerDataSetObserver(observer);

        // Section 0 pure prepend propagates prependedCount == 2!
        sec0.submitList(Arrays.asList(row(100, "p0"), row(101, "p1"), row(1, "h0"), row(2, "b0")));
        worker.runAll();
        idleMain();
        assertThat(observer.mLastUpdate.prependedCount()).isEqualTo(2);

        // Section 1 prepend has mStart > 0 so prependedCount == 0!
        sec1.submitList(Arrays.asList(row(200, "p2"), row(10, "h1"), row(11, "b1")));
        worker.runAll();
        idleMain();
        assertThat(observer.mLastUpdate.prependedCount()).isZero();

        // Collapse section 1 with KEEP_FIRST_ROW_HEADER: combined structural + header payload diff!
        sections.setSectionCollapseMode(2, CollapseMode.KEEP_FIRST_ROW_HEADER);
        sections.setSectionExpanded(2, false);
        observer.mLastUpdate = null;

        // Change row 0 content ("p2" -> "p2-count-4") AND append row 12 (structural + payload).
        sec1.submitList(
                Arrays.asList(row(200, "p2-count-4"), row(10, "h1"), row(11, "b1"), row(12, "b2")));
        worker.runAll();
        idleMain();
        assertThat(observer.mLastUpdate).isNotNull();
        assertThat(observer.mLastUpdate.changesStructure()).isFalse();
        assertThat(observer.mLastUpdate.payloadAt(4)).isEqualTo("p2->p2-count-4");
    }

    @Test
    public void negativeStartCellPositionInRestoredStateClampsCleanlyWithoutCrashing() {
        final ListView<FixedRowsAdapter> list = new ListView<>(mActivity);
        list.setAdapter(new FixedRowsAdapter(10, 100, true));
        mRoot.addView(list, new FrameLayout.LayoutParams(200, 300));
        relayout(list, 200, 300);

        final LayoutManagerState<?> tampered =
                new LayoutManagerState<>(View.BaseSavedState.EMPTY_STATE, 0, -5);
        ((AbstractAdapterView<?, ?>) list).onRestoreInstanceState(tampered);
        relayout(list, 200, 300);
        assertThat(list.getFirstVisiblePosition()).isZero();
    }

    // -------------------------------------------------------------------------
    // 5. ActivePlaybackFocusController: RTL, reverseLayout, circular wrap, onPreDraw cache
    // -------------------------------------------------------------------------

    @Test
    public void activePlaybackFocusHandlesReverseLayoutRtlCircularWrapAndIdlePreDrawShortCircuit() {
        // 1. Reverse vertical layout: advancing toward higher adapter indices moves physically DOWN
        // (displacement > 0), so nextCandidate must point to active + 1!
        @SuppressWarnings("unchecked")
        final ListView<FixedRowsAdapter> reversed =
                (ListView<FixedRowsAdapter>)
                        mActivity
                                .getLayoutInflater()
                                .inflate(R.layout.surface_vertical_padded_list_view, mRoot, false);
        reversed.setPadding(0, 0, 0, 0);
        reversed.setAdapter(new FixedRowsAdapter(20, 100, true));
        reversed.setReverseLayout(true);
        mRoot.addView(reversed, new FrameLayout.LayoutParams(200, 300));
        relayout(reversed, 200, 300);
        makeWindowVisible(reversed);

        final PlaybackFocusConfig cfg =
                new PlaybackFocusConfig.Builder()
                        .dwellMillis(0L)
                        .maxScrollVelocityPxPerSec(100_000f)
                        .hysteresisFraction(0f)
                        .build();
        final ActivePlaybackFocusController revCtrl =
                reversed.observePlaybackFocus(cfg, (a, b, c, d, e) -> {});
        try {
            revCtrl.evaluateNow();
            assertThat(revCtrl.getActivePosition()).isEqualTo(1);

            // In reverseLayout, scrolling UP (negative scrollByPixels -> positive displacement)
            // advances toward higher adapter positions!
            reversed.scrollByPixels(-300);
            revCtrl.evaluateNow();
            assertThat(revCtrl.getActivePosition()).isEqualTo(4);
            assertThat(revCtrl.getNextCandidatePosition()).isEqualTo(5);

            // Idle onPreDraw short-circuits without re-evaluating!
            final int evalsBefore = revCtrl.mEvaluationCount;
            reversed.getViewTreeObserver().dispatchOnPreDraw();
            reversed.getViewTreeObserver().dispatchOnPreDraw();
            assertThat(revCtrl.mEvaluationCount).isEqualTo(evalsBefore);

            // Visibility change invalidates pre-draw cache and triggers evaluation.
            reversed.setVisibility(View.INVISIBLE);
            reversed.getViewTreeObserver().dispatchOnPreDraw();
            assertThat(revCtrl.mEvaluationCount).isGreaterThan(evalsBefore);
            assertThat(revCtrl.getActivePosition()).isEqualTo(AdapterView.INVALID_POSITION);
        } finally {
            revCtrl.close();
        }

        // 2. Horizontal RTL with logical direction: advancing toward higher indices moves LEFT.
        mActivity.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        @SuppressWarnings("unchecked")
        final ListView<FixedRowsAdapter> rtl =
                (ListView<FixedRowsAdapter>)
                        mActivity
                                .getLayoutInflater()
                                .inflate(R.layout.surface_list_view, mRoot, false);
        rtl.setAdapter(
                new FixedRowsAdapter(20, 100, true, 100, ViewGroup.LayoutParams.MATCH_PARENT));
        rtl.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        rtl.setUseLogicalDirection(true);
        mRoot.addView(rtl, new FrameLayout.LayoutParams(300, 120));
        relayout(rtl, 300, 120);
        makeWindowVisible(rtl);

        final ActivePlaybackFocusController rtlCtrl =
                rtl.observePlaybackFocus(cfg, (a, b, c, d, e) -> {});
        try {
            rtlCtrl.evaluateNow();
            rtl.scrollByPixels(-300);
            rtlCtrl.evaluateNow();
            assertThat(rtlCtrl.getActivePosition()).isEqualTo(4);
            assertThat(rtlCtrl.getNextCandidatePosition()).isEqualTo(5);
        } finally {
            rtlCtrl.close();
        }

        // 3. Circular list wraps nextCandidatePosition modulo itemCount across seam!
        @SuppressWarnings("unchecked")
        final ListView<FixedRowsAdapter> circular =
                (ListView<FixedRowsAdapter>)
                        mActivity
                                .getLayoutInflater()
                                .inflate(R.layout.settle_list_circular, mRoot, false);
        circular.setAdapter(new FixedRowsAdapter(5, 100, true));
        mRoot.addView(circular, new FrameLayout.LayoutParams(200, 300));
        relayout(circular, 200, 300);
        makeWindowVisible(circular);

        final ActivePlaybackFocusController circCtrl =
                circular.observePlaybackFocus(cfg, (a, b, c, d, e) -> {});
        try {
            // Scroll forward until item 4 (last item) is centered -> nextCandidate wraps to 0!
            circular.scrollToPositionWithOffset(3, 0);
            relayout(circular, 200, 300);
            circCtrl.evaluateNow();
            assertThat(circCtrl.getActivePosition()).isEqualTo(4);
            assertThat(circCtrl.getNextCandidatePosition()).isZero();

            // Scroll backward so item 0 is centered with direction -1 -> nextCandidate wraps to 4!
            circular.scrollToPositionWithOffset(4, 0);
            relayout(circular, 200, 300);
            circular.scrollByPixels(-10);
            circCtrl.evaluateNow();
            assertThat(circCtrl.getActivePosition()).isZero();
            assertThat(circCtrl.getNextCandidatePosition()).isEqualTo(4);
        } finally {
            circCtrl.close();
        }
    }

    // -------------------------------------------------------------------------
    // 6. Haptics: idle non-buzz, first-frame velocity estimate, host haptic flag
    // -------------------------------------------------------------------------

    @Test
    public void hapticsSuppressIdleProgrammaticJumpFirstFrameFastStepAndDisabledHostFlag() {
        final HapticRecordingListView list = new HapticRecordingListView(mActivity);
        final MutableRowsAdapter adapter = new MutableRowsAdapter(30, 100);
        list.setAdapter(adapter);
        mRoot.addView(list, new FrameLayout.LayoutParams(200, 300));
        relayout(list, 200, 300);

        list.setHapticDetentConfig(
                new HapticDetentConfig.Builder()
                        .setMinIntervalMs(0L)
                        .setMaxVelocityPxPerSec(2000f)
                        .build());

        // Programmatic scrollToPosition at idle (displacement == 0) must NOT buzz!
        list.scrollToPosition(10);
        relayout(list, 200, 300);
        assertThat(list.mHaptics).isEmpty();

        // Background prepend must NOT buzz!
        adapter.prepend(5);
        adapter.notifyItemRangeInserted(0, 5);
        relayout(list, 200, 300);
        assertThat(list.mHaptics).isEmpty();

        // First-frame fast step (120px in 16.67ms = ~7200 px/s > 2000 px/s) is velocity-suppressed!
        list.scrollByPixels(120);
        assertThat(list.mHaptics).isEmpty();

        // Slow step (20px in 16.67ms = ~1200 px/s <= 2000 px/s) crossing boundary DOES trigger!
        list.scrollByPixels(20);
        list.scrollByPixels(20);
        list.scrollByPixels(20);
        list.scrollByPixels(20);
        list.scrollByPixels(20);
        assertThat(list.mHaptics).isNotEmpty();

        // Host View with setHapticFeedbackEnabled(false) suppresses HapticDetentController!
        final HapticDetentController ctrl =
                new HapticDetentController(
                        new HapticDetentConfig.Builder().setMinIntervalMs(100L).build());
        list.mHaptics.clear();
        list.setHapticFeedbackEnabled(false);
        assertThat(ctrl.trigger(list, HapticDetentType.CONFIRM, 0f)).isFalse();
        assertThat(list.mHaptics).isEmpty();
        // Cooldown was NOT consumed while disabled, so re-enabling fires immediately!
        list.setHapticFeedbackEnabled(true);
        assertThat(ctrl.trigger(list, HapticDetentType.CONFIRM, 0f)).isTrue();
        assertThat(list.mHaptics).hasSize(1);
    }

    // -------------------------------------------------------------------------
    // 7. DragRangeSelectController cancel rollback, ghost IDs, multi-pointer,
    //    CheckedIds parcel cap, & multi-listener CheckedItems
    // -------------------------------------------------------------------------

    @Test
    public void dragRangeSelectControllerHandlesCancelRollbackDeletedIdsAndMultiPointer() {
        final ListView<MutableRowsAdapter> list = new ListView<>(mActivity);
        list.setSnapAlignment(SnapAlignment.START);
        final MutableRowsAdapter adapter = new MutableRowsAdapter(10, 100);
        adapter.mDisabledPositions.add(8);
        list.setAdapter(adapter);
        list.setMultiSelectEnabled(true);
        mRoot.addView(list, new FrameLayout.LayoutParams(200, 500));
        relayout(list, 200, 500);

        list.setItemChecked(0, true); // id = 1000

        final DragRangeSelectController lasso = DragRangeSelectController.attach(list, null);

        // Disabled anchor is rejected.
        lasso.startSelection(8);
        assertThat(lasso.isActive()).isFalse();

        // Cancel rolls back to pre-lasso snapshot!
        lasso.startSelection(2);
        lasso.updateSelection(4);
        assertThat(list.isItemChecked(2)).isTrue();
        assertThat(list.isItemChecked(3)).isTrue();
        assertThat(list.isItemChecked(4)).isTrue();
        lasso.cancelSelection();
        assertThat(lasso.isActive()).isFalse();
        assertThat(list.getCheckedItemIds()).containsExactly(1000L);

        // Mid-lasso deletion of pre-checked item 0 (id=1000) NEVER resurrects ghost ID 1000,
        // and anchor (id=1002) tracks its shifted index (2 -> 1)!
        lasso.startSelection(2); // anchor id=1002
        adapter.mIds.remove(0); // deletes id=1000!
        adapter.notifyItemRangeRemoved(0, 1);
        relayout(list, 200, 500);

        lasso.updateSelection(2); // range is [shifted anchor 1 (id=1002) .. 2 (id=1003)]
        assertThat(lasso.getAnchorPosition()).isEqualTo(1);
        assertThat(list.getCheckedItemIds()).containsExactly(1002L, 1003L);

        // Cancelling also filters out deleted id=1000!
        lasso.cancelSelection();
        assertThat(list.getCheckedItemIds()).isEmpty();

        // Multi-pointer: secondary ACTION_POINTER_DOWN is ignored without aborting active lasso!
        final long t = SystemClock.uptimeMillis();
        dispatchTouch(list, t, MotionEvent.ACTION_DOWN, 100f, 50f);
        assertThat(lasso.onItemLongClick(0)).isTrue();
        assertThat(lasso.isActive()).isTrue();
        final MotionEvent secondDown =
                obtainTwoPointerEvent(
                        t,
                        t + 16,
                        MotionEvent.ACTION_POINTER_DOWN
                                | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                        100f,
                        50f,
                        150f,
                        250f);
        list.dispatchTouchEvent(secondDown);
        secondDown.recycle();
        assertThat(lasso.isActive()).isTrue();

        // Move primary pointer (id=0) to row 2 (y=250) while secondary pointer stays down.
        final MotionEvent moveBoth =
                obtainTwoPointerEvent(t, t + 32, MotionEvent.ACTION_MOVE, 100f, 250f, 150f, 50f);
        list.dispatchTouchEvent(moveBoth);
        moveBoth.recycle();
        assertThat(lasso.isActive()).isTrue();
        assertThat(lasso.getCurrentPosition()).isEqualTo(2);

        // Lift secondary pointer (id=1) -> lasso stays active!
        final MotionEvent secondUp =
                obtainTwoPointerEvent(
                        t,
                        t + 48,
                        MotionEvent.ACTION_POINTER_UP
                                | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                        100f,
                        250f,
                        150f,
                        50f);
        list.dispatchTouchEvent(secondUp);
        secondUp.recycle();
        assertThat(lasso.isActive()).isTrue();

        // ACTION_CANCEL aborts & restores empty pre-lasso snapshot!
        dispatchTouch(list, t + 64, MotionEvent.ACTION_CANCEL, 100f, 250f);
        assertThat(lasso.isActive()).isFalse();
        assertThat(list.getCheckedItemIds()).isEmpty();

        // Re-attaching a new controller closes the old one cleanly.
        final DragRangeSelectController replacement = DragRangeSelectController.attach(list, null);
        lasso.startSelection(0);
        assertThat(lasso.isActive()).isFalse();
        replacement.close();
    }

    @Test
    public void checkedIdsReadFromCapsOversizedFlatArrayAndMultiCheckedListenersCoexist() {
        // Oversized flat array in parcel returns EXTERNAL and leaves trailing sentinel intact.
        final Parcel parcel = Parcel.obtain();
        try {
            parcel.writeLongArray(new long[1_000_001]);
            parcel.writeInt(4242);
            parcel.setDataPosition(0);
            final CheckedIds restored = CheckedIds.readFrom(parcel);
            assertThat(restored).isSameAs(CheckedIds.EXTERNAL);
            assertThat(restored.ids()).isNull();
            assertThat(parcel.readInt()).isEqualTo(4242);
        } finally {
            parcel.recycle();
        }

        // Additive checked-items listeners coexist with primary listener without clobbering.
        final ListView<FixedRowsAdapter> list = new ListView<>(mActivity);
        list.setAdapter(new FixedRowsAdapter(10, 100, true));
        list.setMultiSelectEnabled(true);
        mRoot.addView(list, new FrameLayout.LayoutParams(200, 300));
        relayout(list, 200, 300);

        final AtomicInteger primaryCount = new AtomicInteger();
        final AtomicInteger additiveA = new AtomicInteger();
        final AtomicInteger additiveB = new AtomicInteger();
        final AbstractAdapterView.OnCheckedItemsChangedListener listenerA =
                host -> additiveA.incrementAndGet();
        final AbstractAdapterView.OnCheckedItemsChangedListener listenerB =
                host -> additiveB.incrementAndGet();

        list.setOnCheckedItemsChangedListener(host -> primaryCount.incrementAndGet());
        list.addOnCheckedItemsChangedListener(listenerA);
        list.addOnCheckedItemsChangedListener(listenerA); // deduplicated
        list.addOnCheckedItemsChangedListener(listenerB);

        list.setItemChecked(0, true);
        assertThat(primaryCount.get()).isEqualTo(1);
        assertThat(additiveA.get()).isEqualTo(1);
        assertThat(additiveB.get()).isEqualTo(1);

        // Clearing primary preserves additive listeners.
        list.setOnCheckedItemsChangedListener(null);
        list.setItemChecked(1, true);
        assertThat(primaryCount.get()).isEqualTo(1);
        assertThat(additiveA.get()).isEqualTo(2);
        assertThat(additiveB.get()).isEqualTo(2);

        list.removeOnCheckedItemsChangedListener(listenerA);
        list.setItemChecked(2, true);
        assertThat(additiveA.get()).isEqualTo(2);
        assertThat(additiveB.get()).isEqualTo(3);
    }

    // -------------------------------------------------------------------------
    // 8. CollapsingChromeTracker: RTL, reverseLayout, post-snap smoothness, scrollToPosition(0)
    // -------------------------------------------------------------------------

    @Test
    public void collapsingChromeTrackerHandlesReverseLayoutRtlPostSnapSmoothnessAndScrollToTop() {
        // 1. Reverse vertical layout collapses 0 -> 1 and hides chrome when scrolling toward higher
        // indices.
        @SuppressWarnings("unchecked")
        final ListView<FixedRowsAdapter> reversed =
                (ListView<FixedRowsAdapter>)
                        mActivity
                                .getLayoutInflater()
                                .inflate(R.layout.surface_vertical_padded_list_view, mRoot, false);
        reversed.setPadding(0, 0, 0, 0);
        reversed.setAdapter(new FixedRowsAdapter(20, 100, true));
        reversed.setReverseLayout(true);
        mRoot.addView(reversed, new FrameLayout.LayoutParams(200, 300));
        relayout(reversed, 200, 300);

        final CollapsingChromeTracker revTracker =
                CollapsingChromeTracker.attach(reversed, 200f, 50f, 40f, null);
        try {
            assertThat(revTracker.getCollapseProgress()).isZero();
            assertThat(revTracker.isChromeVisible()).isTrue();
            reversed.scrollByPixels(-100); // forward in reverseLayout
            assertThat(revTracker.getCollapseProgress()).isCloseTo(0.5f, within(1e-4f));
            assertThat(revTracker.isChromeVisible()).isFalse();

            // Programmatic scrollToPosition(0) resyncs via onScrollItemsChanged!
            reversed.scrollToPosition(0);
            relayout(reversed, 200, 300);
            assertThat(revTracker.getCollapseProgress()).isZero();
            assertThat(revTracker.isChromeVisible()).isTrue();
        } finally {
            revTracker.close();
        }

        // 2. Horizontal RTL with logical direction.
        mActivity.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        @SuppressWarnings("unchecked")
        final ListView<FixedRowsAdapter> rtl =
                (ListView<FixedRowsAdapter>)
                        mActivity
                                .getLayoutInflater()
                                .inflate(R.layout.surface_list_view, mRoot, false);
        rtl.setAdapter(
                new FixedRowsAdapter(20, 100, true, 100, ViewGroup.LayoutParams.MATCH_PARENT));
        rtl.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        rtl.setUseLogicalDirection(true);
        mRoot.addView(rtl, new FrameLayout.LayoutParams(300, 120));
        relayout(rtl, 300, 120);

        final CollapsingChromeTracker rtlTracker =
                CollapsingChromeTracker.attach(rtl, 200f, 50f, 40f, null);
        try {
            rtl.scrollByPixels(-100);
            assertThat(rtlTracker.getCollapseProgress()).isCloseTo(0.5f, within(1e-4f));
            assertThat(rtlTracker.isChromeVisible()).isFalse();
        } finally {
            rtlTracker.close();
        }

        // 3. Post-snap 1px scroll moves smoothly from 0f and 1f without teleporting.
        final ListView<FixedRowsAdapter> list = new ListView<>(mActivity);
        list.setSnapAlignment(SnapAlignment.START);
        list.setAdapter(new FixedRowsAdapter(20, 100, true));
        mRoot.addView(list, new FrameLayout.LayoutParams(200, 300));
        relayout(list, 200, 300);
        final CollapsingChromeTracker tracker =
                CollapsingChromeTracker.attach(list, 200f, 50f, 40f, null);
        try {
            tracker.setSnapHeaderToNearestEdge(true);
            list.scrollByPixels(70); // 0.35
            tracker.handleScrollStateChanged(ScrollState.dragging);
            tracker.handleScrollStateChanged(ScrollState.idle);
            assertThat(tracker.getCollapseProgress()).isZero();

            // 1px scroll down moves smoothly to 0.005 (NOT 0.355!).
            list.scrollByPixels(1);
            assertThat(tracker.getCollapseProgress()).isCloseTo(0.005f, within(1e-4f));

            // Snap to 1f at effective 120px, then 1px up moves smoothly to 0.995 (NOT 0.595!).
            list.scrollByPixels(119); // effective = 120 -> 0.60
            tracker.handleScrollStateChanged(ScrollState.dragging);
            tracker.handleScrollStateChanged(ScrollState.idle);
            assertThat(tracker.getCollapseProgress()).isEqualTo(1f);
            list.scrollByPixels(-1);
            assertThat(tracker.getCollapseProgress()).isCloseTo(0.995f, within(1e-4f));
        } finally {
            tracker.close();
        }
    }

    // -------------------------------------------------------------------------
    // 9. Core engine hygiene: circular prefetch pruning, AdapterAnimator overflow/livelock,
    //    ScrollAnimator.getRemainingDistance, ItemGestures dynamic orientation
    // -------------------------------------------------------------------------

    @Test
    public void circularWorkingRangePruningPreservesWrappedSeamPrefetchJobs() {
        final WorkingRangeTracker tracker = new WorkingRangeTracker();
        // Item count 20, circular visible [18..1] (wrapped!), forward preload [2..4], landing
        // [19..2]
        tracker.update(mRoot, ThermalGovernor.Tier.NOMINAL, 18, 1, 20, 300, 100, 1, 19, 2, true);
        assertThat(tracker.containsAnyWorkingPosition(0)).isTrue();
        assertThat(tracker.containsAnyWorkingPosition(1)).isTrue();
        assertThat(tracker.containsAnyWorkingPosition(2)).isTrue();
        assertThat(tracker.containsAnyWorkingPosition(18)).isTrue();
        assertThat(tracker.containsAnyWorkingPosition(19)).isTrue();
        assertThat(tracker.containsAnyWorkingPosition(10)).isFalse();

        // Verify ItemPreparations.cancelOutside(tracker, ...) keeps wrapped seam jobs and cancels
        // far jobs!
        final ManualExecutor prepExec = new ManualExecutor();
        final SimpleContentAdapter contentAdapter = new SimpleContentAdapter(20, prepExec);
        final ItemPreparations<?, ?> preps = ItemPreparations.forAdapter(contentAdapter);
        assertThat(preps).isNotNull();
        preps.setCapacity(8);
        preps.readyForView(0, 100, 100); // wrapped visible seam
        preps.readyForView(19, 100, 100); // primary visible seam
        preps.readyForView(10, 100, 100); // outside working range
        preps.cancelOutside(tracker, -1, -1, 19, 2);
        assertThat(preps.hasPendingOrReady(0)).isTrue();
        assertThat(preps.hasPendingOrReady(19)).isTrue();
        assertThat(preps.hasPendingOrReady(10)).isFalse();
    }

    @Test
    public void scrollAnimatorRemainingDistanceAndAdapterAnimatorSnapLivelockAreGuarded() {
        final ScrollAnimator scrollAnimator = new ScrollAnimator(mActivity, true);
        scrollAnimator.setFinalOffset(Integer.MAX_VALUE);
        // Simulate negative current offset -> difference exceeds Integer.MAX_VALUE, saturates
        // safely!
        scrollAnimator.snapTo(-100);
        scrollAnimator.computeScrollOffset(scrollAnimator.nowNanos() + 1_000_000_000L);
        scrollAnimator.setFinalOffset(Integer.MAX_VALUE);
        assertThat(scrollAnimator.getRemainingDistance()).isEqualTo(Integer.MAX_VALUE);

        // AdapterAnimator prevents recursive snap livelock when previousState == State.snapingTo
        // and saturates finalOffset + adjustment without 32-bit wraparound.
        final FrameLayout host = new FrameLayout(mActivity);
        final AtomicInteger snapCalls = new AtomicInteger();
        final LayoutManagerAttributes attrs =
                new LayoutManagerAttributes(
                        false, true, false, 0, SnapPosition.center, false, 0, false, false, false);
        final ListLayoutManager layout =
                new ListLayoutManager(host, null, new AdapterViewManager(), attrs);
        final LayoutManagerBridge bridge =
                new LayoutManagerBridge(layout) {
                    @Override
                    public int snapTo(final ViewGroup viewGroup) {
                        snapCalls.incrementAndGet();
                        return 10; // Always returns non-zero even after snap!
                    }

                    @Override
                    public int getFlingSnapAdjustment(
                            final ViewGroup viewGroup, final int finalOffset) {
                        return Integer.MAX_VALUE;
                    }
                };
        final AdapterAnimator animator =
                new AdapterAnimator(
                        host,
                        () -> {},
                        false,
                        true,
                        bridge,
                        ViewConfiguration.get(mActivity),
                        new ScrollListenerDispatcher());

        // 1. Zero-progress snap terminates immediately without re-snapping.
        animator.accumulateDrag(0f, 40f);
        animator.onUp();
        assertThat(animator.getState()).isEqualTo(AdapterAnimator.State.snapingTo);
        assertThat(snapCalls.get()).isEqualTo(1);
        animator.scrollAnimator().forceFinished(true);
        animator.onFrameLaidOut();
        assertThat(animator.getState()).isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(snapCalls.get()).isEqualTo(1);

        // 2. Non-zero-progress snap permits one corrective re-snap (e.g. mid-snap resize)
        // and then stops cleanly even if snapTo keeps returning non-zero.
        snapCalls.set(0);
        animator.accumulateDrag(0f, 40f);
        animator.onUp();
        assertThat(animator.getState()).isEqualTo(AdapterAnimator.State.snapingTo);
        assertThat(snapCalls.get()).isEqualTo(1);
        final long end1 =
                animator.scrollAnimator().nowNanos()
                        + animator.scrollAnimator()
                                .remainingDurationNanos(animator.scrollAnimator().nowNanos())
                        + 1_000_000_000L;
        animator.computeScrollOffset(end1);
        animator.onFrameLaidOut();
        assertThat(animator.getState()).isEqualTo(AdapterAnimator.State.snapingTo);
        assertThat(snapCalls.get()).isEqualTo(2);
        final long end2 =
                animator.scrollAnimator().nowNanos()
                        + animator.scrollAnimator()
                                .remainingDurationNanos(animator.scrollAnimator().nowNanos())
                        + 1_000_000_000L;
        animator.computeScrollOffset(end2);
        animator.onFrameLaidOut();
        assertThat(animator.getState()).isEqualTo(AdapterAnimator.State.notMoving);
        assertThat(snapCalls.get()).isEqualTo(2);

        // Overflowing fling + adjustment saturates to Integer.MAX_VALUE rather than wrapping
        // negative.
        animator.fling(0f, 5000f, false);
        assertThat(animator.scrollAnimator().getFinalOffset()).isEqualTo(Integer.MAX_VALUE);
    }

    @Test
    public void itemGesturesFollowsDynamicOrientationChanges() {
        final ListView<FixedRowsAdapter> list = new ListView<>(mActivity);
        list.setSnapAlignment(SnapAlignment.START);
        list.setAdapter(new FixedRowsAdapter(10, 100, true));
        mRoot.addView(list, new FrameLayout.LayoutParams(300, 300));
        relayout(list, 300, 300);

        final List<Integer> swipeDirs = new ArrayList<>();
        final ItemGestures gestures =
                new ItemGestures(
                        list,
                        new OnItemGestureListener() {
                            @Override
                            public boolean canDrag(final int position) {
                                return false;
                            }

                            @Override
                            public boolean onMove(final int fromPosition, final int toPosition) {
                                return false;
                            }

                            @Override
                            public boolean canSwipe(final int position, final int direction) {
                                return true;
                            }

                            @Override
                            public boolean onSwipe(final int position, final int direction) {
                                swipeDirs.add(direction);
                                return true;
                            }
                        },
                        list.sceneLayout());

        // Start vertical -> horizontal swipe reports FOCUS_RIGHT.
        assertThat(list.sceneLayout().isVerticalScroll()).isTrue();
        final long t0 = SystemClock.uptimeMillis();
        sendSwipe(gestures, t0, 20f, 50f, 240f, 50f);
        assertThat(swipeDirs).containsExactly(View.FOCUS_RIGHT);

        // Flip layout orientation to horizontal dynamically -> vertical swipe reports FOCUS_DOWN!
        list.sceneLayout().getScrollDirectionManager().setVerticalScroll(false);
        assertThat(list.sceneLayout().isVerticalScroll()).isFalse();
        sendSwipe(gestures, t0 + 200, 50f, 20f, 50f, 240f);
        assertThat(swipeDirs).containsExactly(View.FOCUS_RIGHT, View.FOCUS_DOWN);
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static void sendSwipe(
            final ItemGestures gestures,
            final long t0,
            final float startX,
            final float startY,
            final float endX,
            final float endY) {
        final MotionEvent down =
                MotionEvent.obtain(t0, t0, MotionEvent.ACTION_DOWN, startX, startY, 0);
        final MotionEvent mid =
                MotionEvent.obtain(
                        t0,
                        t0 + 16,
                        MotionEvent.ACTION_MOVE,
                        (startX + endX) * 0.5f,
                        (startY + endY) * 0.5f,
                        0);
        final MotionEvent end =
                MotionEvent.obtain(t0, t0 + 32, MotionEvent.ACTION_MOVE, endX, endY, 0);
        final MotionEvent up =
                MotionEvent.obtain(t0, t0 + 48, MotionEvent.ACTION_UP, endX, endY, 0);
        try {
            gestures.touch(down);
            gestures.touch(mid);
            gestures.touch(end);
            gestures.touch(up);
        } finally {
            down.recycle();
            mid.recycle();
            end.recycle();
            up.recycle();
        }
    }

    private static Row row(final long id, final String label) {
        return new Row(id, label);
    }

    private static void idleMain() {
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static void relayout(final View view, final int width, final int height) {
        view.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
        idleMain();
    }

    private static void makeWindowVisible(final View view) {
        final Object attachInfo = ReflectionHelpers.getField(view, "mAttachInfo");
        if (attachInfo != null) {
            ReflectionHelpers.setField(attachInfo, "mWindowVisibility", View.VISIBLE);
        }
    }

    private static void dispatchTouch(
            final View target, final long timeMs, final int action, final float x, final float y) {
        final MotionEvent event = MotionEvent.obtain(timeMs, timeMs, action, x, y, 0);
        try {
            target.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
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

    private static final class Row {
        final long mId;
        final String mLabel;

        Row(final long id, final String label) {
            mId = id;
            mLabel = label;
        }
    }

    private static final class ManualExecutor implements Executor {
        final List<Runnable> mQueue = new ArrayList<>();
        boolean mReject;

        @Override
        public void execute(final Runnable command) {
            if (mReject) throw new RejectedExecutionException("rejected");
            mQueue.add(command);
        }

        void runNext() {
            mQueue.remove(0).run();
        }

        void runAll() {
            while (!mQueue.isEmpty()) {
                mQueue.remove(0).run();
            }
        }
    }

    private static final class TestAsyncAdapter extends AsyncListAdapter<Row> {
        TestAsyncAdapter(final Executor worker) {
            super(worker);
        }

        @Override
        protected long getStableId(final Row item) {
            return item.mId;
        }

        @Override
        protected boolean areContentsTheSame(final Row previous, final Row next) {
            return previous.mLabel.equals(next.mLabel);
        }

        @Override
        protected Object getChangePayload(final Row previous, final Row next) {
            return previous.mLabel + "->" + next.mLabel;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View view = convertView != null ? convertView : new View(parent.getContext());
            view.setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 80));
            return view;
        }
    }

    private static final class RecordingUpdateObserver extends ItemUpdateObserver {
        AdapterUpdate mLastUpdate;

        @Override
        void onItemsUpdated(final AdapterUpdate update) {
            mLastUpdate = update;
        }
    }

    private static final class FixedRowsAdapter extends IncrementalAdapter
            implements FixedItemExtentProvider {
        private final int mCount;
        private final int mExtent;
        private final boolean mStableIds;
        private final int mWidthParam;
        private final int mHeightParam;

        FixedRowsAdapter(final int count, final int extent, final boolean stableIds) {
            this(count, extent, stableIds, ViewGroup.LayoutParams.MATCH_PARENT, extent);
        }

        FixedRowsAdapter(
                final int count,
                final int extent,
                final boolean stableIds,
                final int widthParam,
                final int heightParam) {
            mCount = count;
            mExtent = extent;
            mStableIds = stableIds;
            mWidthParam = widthParam;
            mHeightParam = heightParam;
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
            return position + 1000L;
        }

        @Override
        public boolean hasStableIds() {
            return mStableIds;
        }

        @Override
        public int getFixedItemExtent(final ViewGroup viewport, final boolean vertical) {
            return mExtent;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View view = convertView != null ? convertView : new View(parent.getContext());
            view.setLayoutParams(new ViewGroup.LayoutParams(mWidthParam, mHeightParam));
            if (mHeightParam > 0) view.setMinimumHeight(mHeightParam);
            if (mWidthParam > 0) view.setMinimumWidth(mWidthParam);
            return view;
        }
    }

    private static final class MutableRowsAdapter extends IncrementalAdapter
            implements FixedItemExtentProvider {
        final List<Long> mIds = new ArrayList<>();
        final List<Integer> mDisabledPositions = new ArrayList<>();
        private final int mExtent;
        private long mNextPrependId = -1L;

        MutableRowsAdapter(final int count, final int extent) {
            mExtent = extent;
            for (int i = 0; i < count; i++) {
                mIds.add(1000L + i);
            }
        }

        void prepend(final int count) {
            final List<Long> added = new ArrayList<>(count);
            for (int i = count - 1; i >= 0; i--) {
                added.add(mNextPrependId - i);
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
        public boolean areAllItemsEnabled() {
            return mDisabledPositions.isEmpty();
        }

        @Override
        public boolean isEnabled(final int position) {
            return !mDisabledPositions.contains(position);
        }

        @Override
        public int getFixedItemExtent(final ViewGroup viewport, final boolean vertical) {
            return mExtent;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View view = convertView != null ? convertView : new View(parent.getContext());
            view.setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, mExtent));
            return view;
        }
    }

    private static final class VersionedExtentAdapter extends IncrementalAdapter
            implements ItemExtentProvider {
        private final Context mContext;
        private final int mExtent;
        private final List<Long> mIds = new ArrayList<>();
        private long mGeneration = 1L;
        private long mNextPrependId = -1L;
        int mExtentQueries;

        VersionedExtentAdapter(final Context context, final int count, final int extent) {
            mContext = context;
            mExtent = extent;
            for (int i = 0; i < count; i++) {
                mIds.add(5000L + i);
            }
        }

        void prepend(final int count) {
            final List<Long> added = new ArrayList<>(count);
            for (int i = count - 1; i >= 0; i--) {
                added.add(mNextPrependId - i);
            }
            mNextPrependId -= count;
            mIds.addAll(0, added);
            mGeneration++;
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
        public long getItemExtentGeneration(final ViewGroup parent, final boolean vertical) {
            return mGeneration;
        }

        @Override
        public int getItemExtent(
                final int position, final ViewGroup parent, final boolean vertical) {
            mExtentQueries++;
            return mExtent;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View view = convertView != null ? convertView : new View(mContext);
            view.setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, mExtent));
            return view;
        }
    }

    private static final class HapticRecordingListView extends ListView<MutableRowsAdapter> {
        final List<Integer> mHaptics = new ArrayList<>();

        HapticRecordingListView(final Context context) {
            super(context);
        }

        @Override
        public boolean performHapticFeedback(final int feedbackConstant) {
            mHaptics.add(feedbackConstant);
            return true;
        }
    }

    private static final class SimpleContentAdapter extends IncrementalAdapter
            implements ItemContentAdapter<Integer, String> {
        private final int mCount;
        private final Executor mExecutor;

        SimpleContentAdapter(final int count, final Executor executor) {
            mCount = count;
            mExecutor = executor;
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
            return position;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            return convertView != null ? convertView : new View(parent.getContext());
        }

        @Override
        public Integer getItemPreparationKey(
                final int position, final int width, final int height) {
            return position;
        }

        @Override
        public Executor getItemPreparationExecutor() {
            return mExecutor;
        }

        @Override
        public String prepareItemContent(final Integer key, final CancellationSignal cancellation) {
            return "item-" + key;
        }

        @Override
        public View bindPreparedItem(
                final int position,
                final View convertView,
                final ViewGroup parent,
                final String content) {
            final View view = convertView != null ? convertView : new View(parent.getContext());
            view.setTag(content);
            return view;
        }
    }
}
