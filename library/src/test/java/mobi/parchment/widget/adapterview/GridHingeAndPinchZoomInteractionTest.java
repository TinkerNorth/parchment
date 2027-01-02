// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.LibraryInteractionTestSupport.dispatchTouch;
import static mobi.parchment.widget.adapterview.LibraryInteractionTestSupport.obtainTwoPointerEvent;
import static mobi.parchment.widget.adapterview.LibraryInteractionTestSupport.relayout;
import static org.assertj.core.api.Assertions.assertThat;

import android.animation.ValueAnimator;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Parcelable;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import androidx.annotation.NonNull;
import mobi.parchment.widget.adapterview.LibraryInteractionTestSupport.FixedRowsAdapter;
import mobi.parchment.widget.adapterview.gridview.GridSpanSizeLookup;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.foldable.FoldHingeBounds;
import mobi.parchment.widget.foldable.HingeSpanPolicy;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "mdpi")
public final class GridHingeAndPinchZoomInteractionTest {

    private final LibraryInteractionTestSupport mHost = new LibraryInteractionTestSupport();

    @Before
    public void setUp() {
        mHost.setUp();
    }

    @Test
    public void gridViewEnforcesHingeSpanPolicyAndAccountsForHingeInAdaptiveAndWrapContent() {
        final GridView<FixedRowsAdapter> grid = new GridView<>(mHost.mActivity);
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
        mHost.mRoot.addView(grid, new FrameLayout.LayoutParams(1000, 400));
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

        // Adaptive lane count subtracts separating vertical hinge width.
        final GridView<FixedRowsAdapter> adaptive = new GridView<>(mHost.mActivity);
        adaptive.setMinLaneSize(150);
        adaptive.setAdapter(new FixedRowsAdapter(12, 80, true));
        // 600px without hinge -> 4 lanes; with 40px separating hinge [280,320] -> 560/150 = 3
        // lanes!
        adaptive.setFoldHingeBounds(new FoldHingeBounds(new Rect(280, 0, 320, 400), true, true));
        mHost.mRoot.addView(adaptive, new FrameLayout.LayoutParams(600, 400));
        relayout(adaptive, 600, 400);
        assertThat(adaptive.getResolvedLaneCount()).isEqualTo(3);

        // WRAP_CONTENT (AT_MOST) accounts for hinge gap so right-pane children aren't clipped.
        final GridView<FixedRowsAdapter> wrapped = new GridView<>(mHost.mActivity);
        wrapped.setFixedLaneCount(4);
        wrapped.setAdapter(new FixedRowsAdapter(4, 80, true));
        wrapped.setFoldHingeBounds(new FoldHingeBounds(new Rect(480, 0, 520, 400), true, true));
        mHost.mRoot.addView(
                wrapped,
                new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
        wrapped.measure(
                View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY));
        assertThat(wrapped.getMeasuredWidth()).isEqualTo(1000);
    }

    @Test
    public void gridPinchZoomControllerAvoidsSnapFightRespectsDisallowInterceptAndSavesState() {
        final GridView<FixedRowsAdapter> grid = new GridView<>(mHost.mActivity);
        final AbstractAdapterView<?, ?> gridHost = grid;
        grid.setFixedLaneCount(3);
        grid.setSnapAlignment(SnapAlignment.CENTER);
        grid.setMagneticSnapPolicy(new MagneticSnapPolicy(120, 2000f));
        grid.setAdapter(new FixedRowsAdapter(60, 100, true));
        mHost.mRoot.addView(grid, new FrameLayout.LayoutParams(300, 400));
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
        final ValueAnimator settleAnimator =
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
        final GridView<FixedRowsAdapter> nonStable = new GridView<>(mHost.mActivity);
        nonStable.setFixedLaneCount(3);
        nonStable.setAdapter(new FixedRowsAdapter(40, 100, false));
        mHost.mRoot.addView(nonStable, new FrameLayout.LayoutParams(300, 400));
        relayout(nonStable, 300, 400);
        nonStable.scrollToPositionWithOffset(12, 0);
        relayout(nonStable, 300, 400);
        final Parcelable state = ((AbstractAdapterView<?, ?>) nonStable).onSaveInstanceState();
        assertThat(state).isInstanceOf(StableLayoutManagerState.class);

        replacement.close();
    }
}
