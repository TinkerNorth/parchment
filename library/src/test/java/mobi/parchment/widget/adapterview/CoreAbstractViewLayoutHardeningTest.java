// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.os.Build;
import android.os.CancellationSignal;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.ScrollCaptureSession;
import android.view.Surface;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.Adapter;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayoutLookup;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = Build.VERSION_CODES.VANILLA_ICE_CREAM, qualifiers = "mdpi")
public final class CoreAbstractViewLayoutHardeningTest {

    private static final int VIEWPORT_W = 300;
    private static final int VIEWPORT_H = 300;
    private static final long FRAME_60HZ_NANOS = 16_666_667L;

    private Activity mActivity;
    private BoundCacheHost mRoot;

    @Before
    public void setUp() {
        mActivity =
                Robolectric.buildActivity(Activity.class)
                        .setup()
                        .visible()
                        .windowFocusChanged(true)
                        .get();
        mRoot = new BoundCacheHost(mActivity);
        mActivity.setContentView(mRoot);
        Settings.Global.putFloat(
                mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        shadowOf(Looper.getMainLooper()).idle();
    }

    @After
    public void tearDown() {
        Settings.Global.putFloat(
                mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        shadowOf(Looper.getMainLooper()).idle();
    }

    @Test
    public void circularAppendCellsWithZeroAndNegativeStepTerminatesWithoutInfiniteLoop() {
        final ConfigurableListView zeroStepList =
                ConfigurableListView.create(
                        mActivity, new ListConfig(true, false, SnapPosition.onScreen, 0, true));
        zeroStepList.setAdapter(new FixedExtentAdapter(mActivity, 4, VIEWPORT_W, 0));
        mount(zeroStepList, VIEWPORT_W, VIEWPORT_H);

        // Moving far past the leading edge causes appendCells() to recycle cells with size+spacing
        // == 0. Before P0-2, circular incrementCellPosition looped forever.
        host(zeroStepList).scrollForInput(-500);
        assertThat(zeroStepList.getChildCount()).isLessThanOrEqualTo(4);

        final ConfigurableListView negativeStepList =
                ConfigurableListView.create(
                        mActivity, new ListConfig(true, false, SnapPosition.onScreen, -15, true));
        negativeStepList.setAdapter(new FixedExtentAdapter(mActivity, 4, VIEWPORT_W, 10));
        mount(negativeStepList, VIEWPORT_W, VIEWPORT_H);

        host(negativeStepList).scrollForInput(-500);
        assertThat(negativeStepList.getChildCount()).isLessThanOrEqualTo(4);
    }

    @Test
    public void circularPrependCellsWithZeroAndNegativeStepTerminatesWithoutInfiniteLoop() {
        final ConfigurableListView zeroStepList =
                ConfigurableListView.create(
                        mActivity, new ListConfig(true, false, SnapPosition.onScreen, 0, true));
        zeroStepList.setAdapter(new FixedExtentAdapter(mActivity, 4, VIEWPORT_W, 0));
        mount(zeroStepList, VIEWPORT_W, VIEWPORT_H);

        // Moving far past the trailing edge triggers prependCells() recycling with size+spacing <=
        // 0.
        host(zeroStepList).scrollForInput(600);
        assertThat(zeroStepList.getChildCount()).isLessThanOrEqualTo(4);

        final ConfigurableListView negativeStepList =
                ConfigurableListView.create(
                        mActivity, new ListConfig(true, false, SnapPosition.onScreen, -15, true));
        negativeStepList.setAdapter(new FixedExtentAdapter(mActivity, 4, VIEWPORT_W, 10));
        mount(negativeStepList, VIEWPORT_W, VIEWPORT_H);

        host(negativeStepList).scrollForInput(600);
        assertThat(negativeStepList.getChildCount()).isLessThanOrEqualTo(4);
    }

    @Test
    public void circularMixedZeroAndPositiveCellsStillAdvanceIntoViewport() {
        final ConfigurableListView list =
                ConfigurableListView.create(
                        mActivity, new ListConfig(true, false, SnapPosition.onScreen, 0, true));
        list.setAdapter(new AlternatingExtentAdapter(mActivity, 6, VIEWPORT_W, 0, 100));
        mount(list, VIEWPORT_W, VIEWPORT_H);
        assertThat(list.getChildCount()).isGreaterThan(0);

        host(list).scrollForInput(-450);
        assertThat(list.getChildCount()).isGreaterThan(0);

        host(list).scrollForInput(450);
        assertThat(list.getChildCount()).isGreaterThan(0);
    }

    @Test
    public void projectedSnapAndMagneticSnapGuardZeroAndNegativeStepsSafely() {
        final ConfigurableListView zeroStepList =
                ConfigurableListView.create(
                        mActivity, new ListConfig(false, true, SnapPosition.start, 0, true));
        zeroStepList.setAdapter(new FixedExtentAdapter(mActivity, 10, VIEWPORT_W, 0));
        mount(zeroStepList, VIEWPORT_W, VIEWPORT_H);

        final LayoutManager<?> zeroLayout = layout(zeroStepList.mLayout);
        assertThat(zeroLayout.getFlingSnapAdjustment(zeroStepList, 500)).isEqualTo(-500);
        assertThat(zeroLayout.getFlingSnapAdjustment(zeroStepList, -500)).isEqualTo(500);
        assertThat(zeroLayout.mSnap.projectedScrollItem(zeroStepList, 500)).isEqualTo(0);
        final int zeroNegativeProjected = zeroLayout.mSnap.projectedScrollItem(zeroStepList, -500);
        assertThat(zeroNegativeProjected).isBetween(0, 9);
        assertThat(zeroLayout.getMagneticSnapAdjustment(zeroStepList, 500, 100f)).isEqualTo(-500);
        assertThat(zeroLayout.getMagneticSnapAdjustment(zeroStepList, -500, -100f)).isEqualTo(500);

        final ConfigurableListView negativeStepList =
                ConfigurableListView.create(
                        mActivity, new ListConfig(false, true, SnapPosition.start, -20, true));
        negativeStepList.setAdapter(new FixedExtentAdapter(mActivity, 10, VIEWPORT_W, 10));
        mount(negativeStepList, VIEWPORT_W, VIEWPORT_H);

        final LayoutManager<?> negativeLayout = layout(negativeStepList.mLayout);
        final int firstDrawnPos =
                negativeStepList.getPositionForView(negativeStepList.getChildAt(0));
        assertThat(negativeLayout.getFlingSnapAdjustment(negativeStepList, 500)).isEqualTo(-500);
        assertThat(negativeLayout.mSnap.projectedScrollItem(negativeStepList, 500))
                .isEqualTo(firstDrawnPos);
        assertThat(negativeLayout.mSnap.projectedScrollItem(negativeStepList, -500))
                .isBetween(0, 9);
    }

    @Test
    public void projectedSnapAndMagneticSnapUse64BitArithmeticWithoutOverflowOnHugeDisplacements() {
        final ConfigurableListView list =
                ConfigurableListView.create(
                        mActivity, new ListConfig(true, true, SnapPosition.center, 0, true));
        final LayoutManager<?> lm = layout(list.mLayout);
        lm.mSnap.alignCircularItems();
        list.setAdapter(new FixedExtentAdapter(mActivity, 1_000_000, VIEWPORT_W, 300));
        // Viewport height 200, single 300px cell centered at [-50, 250].
        mount(list, VIEWPORT_W, 200);

        // Shift +50 so the single drawn cell sits at [0, 300] (center 150, viewport center 100),
        // making firstDistance = -50. displacement = Integer.MAX_VALUE causes
        // (displacement - firstDistance) = 2_147_483_697L and target = 2_147_483_650L to both
        // overflow 32-bit int!
        host(list).scrollForInput(50);
        assertThat(list.getChildCount()).isEqualTo(1);
        assertThat(list.getChildAt(0).getTop()).isEqualTo(0);

        final int posFlingAdj = lm.getFlingSnapAdjustment(list, Integer.MAX_VALUE);
        assertThat(posFlingAdj).isEqualTo(3);
        final int posMagAdj = lm.getMagneticSnapAdjustment(list, Integer.MAX_VALUE, 100f);
        assertThat(posMagAdj).isEqualTo(3);

        // Shift -99 so cell sits at [-99, 201] (center 51, viewport center 100, no trailing cell
        // appended because mNextCellOffset=201 > 200), making lastDistance = +49.
        // displacement = Integer.MIN_VALUE causes (lastDistance - displacement) = 2_147_483_697L
        // and target = -2_147_483_651L to both overflow 32-bit int!
        host(list).scrollForInput(-99);
        assertThat(list.getChildCount()).isEqualTo(1);
        assertThat(list.getChildAt(0).getTop()).isEqualTo(-99);

        final int negFlingAdj = lm.getFlingSnapAdjustment(list, Integer.MIN_VALUE);
        assertThat(negFlingAdj).isEqualTo(-3);
        final int negMagAdj = lm.getMagneticSnapAdjustment(list, Integer.MIN_VALUE, -100f);
        assertThat(negMagAdj).isEqualTo(-3);
    }

    @Test
    public void paddedCollectionScrollBarOffsetClampsAtZeroRelativeToStartPadding() {
        final ConfigurableListView list =
                ConfigurableListView.create(
                        mActivity, new ListConfig(false, false, SnapPosition.onScreen, 0, true));
        list.setPadding(0, 48, 0, 24);
        list.setAdapter(new FixedExtentAdapter(mActivity, 20, VIEWPORT_W, 100));
        mount(list, VIEWPORT_W, VIEWPORT_H);

        assertThat(list.mLayout.getScrollBarOffset()).isEqualTo(0f);
        assertThat(host(list).computeVerticalScrollOffset()).isEqualTo(0);

        host(list).scrollForInput(-30);
        assertThat(list.mLayout.getScrollBarOffset()).isEqualTo(30f);
        assertThat(host(list).computeVerticalScrollOffset()).isEqualTo(30);

        // Short content centered on screen has mOffset > startPadding and must still clamp >= 0.
        final ConfigurableListView shortList =
                ConfigurableListView.create(
                        mActivity, new ListConfig(false, false, SnapPosition.onScreen, 0, true));
        shortList.setAdapter(new FixedExtentAdapter(mActivity, 1, VIEWPORT_W, 80));
        mount(shortList, VIEWPORT_W, VIEWPORT_H);
        assertThat(shortList.mLayout.getScrollBarOffset()).isEqualTo(0f);
        assertThat(host(shortList).computeVerticalScrollOffset()).isEqualTo(0);
    }

    @Test
    public void computeScrollBarsAreAxisGatedForVerticalAndHorizontalCollections() {
        final ConfigurableListView verticalList =
                ConfigurableListView.create(
                        mActivity, new ListConfig(false, false, SnapPosition.onScreen, 0, true));
        verticalList.setAdapter(new FixedExtentAdapter(mActivity, 20, VIEWPORT_W, 100));
        mount(verticalList, VIEWPORT_W, VIEWPORT_H);
        host(verticalList).scrollForInput(-150);

        assertThat(host(verticalList).computeVerticalScrollRange()).isGreaterThan(0);
        assertThat(host(verticalList).computeVerticalScrollExtent()).isGreaterThan(0);
        assertThat(host(verticalList).computeVerticalScrollOffset()).isGreaterThan(0);
        assertThat(host(verticalList).computeHorizontalScrollRange()).isEqualTo(0);
        assertThat(host(verticalList).computeHorizontalScrollExtent()).isEqualTo(0);
        assertThat(host(verticalList).computeHorizontalScrollOffset()).isEqualTo(0);

        final ConfigurableListView horizontalList =
                ConfigurableListView.create(
                        mActivity, new ListConfig(false, false, SnapPosition.onScreen, 0, false));
        horizontalList.setAdapter(new FixedExtentAdapter(mActivity, 20, 100, VIEWPORT_H));
        mount(horizontalList, VIEWPORT_W, VIEWPORT_H);
        host(horizontalList).scrollForInput(-150);

        assertThat(host(horizontalList).computeHorizontalScrollRange()).isGreaterThan(0);
        assertThat(host(horizontalList).computeHorizontalScrollExtent()).isGreaterThan(0);
        assertThat(host(horizontalList).computeHorizontalScrollOffset()).isGreaterThan(0);
        assertThat(host(horizontalList).computeVerticalScrollRange()).isEqualTo(0);
        assertThat(host(horizontalList).computeVerticalScrollExtent()).isEqualTo(0);
        assertThat(host(horizontalList).computeVerticalScrollOffset()).isEqualTo(0);
    }

    @Test
    public void itemMotionPolicyUpdatesOnScrollForInputAndPlaceScene() {
        final ConfigurableListView list =
                ConfigurableListView.create(
                        mActivity, new ListConfig(false, false, SnapPosition.onScreen, 0, true));
        list.setAdapter(new FixedExtentAdapter(mActivity, 20, VIEWPORT_W, 100));
        mount(list, VIEWPORT_W, VIEWPORT_H);

        final RecordingMotionPolicy policy = new RecordingMotionPolicy();
        list.setItemMotionPolicy(policy);
        final ItemMotionPose initialPose = policy.mLastPoseByPosition.get(1);
        assertThat(initialPose).isNotNull();
        final float initialCenterDist = initialPose.getCenterDistancePx();

        policy.mApplyCount = 0;
        list.scrollByPixels(60);
        assertThat(policy.mApplyCount).isGreaterThan(0);
        final ItemMotionPose scrolledPose = policy.mLastPoseByPosition.get(1);
        assertThat(scrolledPose).isNotNull();
        assertThat(scrolledPose.getCenterDistancePx()).isLessThan(initialCenterDist);

        // Passive parallax placement via placeScene() must also drive ItemMotionPolicy.
        final ConfigurableListView passiveList =
                ConfigurableListView.create(
                        mActivity, new ListConfig(false, false, SnapPosition.onScreen, 0, true));
        passiveList.setAdapter(new FixedExtentAdapter(mActivity, 10, VIEWPORT_W, 100));
        mount(passiveList, VIEWPORT_W, VIEWPORT_H);
        host(passiveList).setSceneHost(null, true);
        final RecordingMotionPolicy passivePolicy = new RecordingMotionPolicy();
        passiveList.setItemMotionPolicy(passivePolicy);

        passivePolicy.mApplyCount = 0;
        host(passiveList).placeScene(0L, 0L, false, false, 0);
        assertThat(passivePolicy.mApplyCount).isGreaterThan(0);
        final float firstSceneCenter =
                passivePolicy.mLastPoseByPosition.get(0).getCenterDistancePx();

        passivePolicy.mApplyCount = 0;
        host(passiveList).placeScene(0L, -40L, false, false, 0);
        assertThat(passivePolicy.mApplyCount).isGreaterThan(0);
        assertThat(passivePolicy.mLastPoseByPosition.get(0).getCenterDistancePx())
                .isLessThan(firstSceneCenter);
    }

    @Test
    public void itemMotionPolicyUsesCachedPreferenceWithoutPerFrameSettingsIpc() {
        final CountingResolverContext countingContext = new CountingResolverContext(mActivity);
        final ConfigurableListView list =
                ConfigurableListView.create(
                        countingContext,
                        new ListConfig(false, false, SnapPosition.onScreen, 0, true));
        list.setAdapter(new FixedExtentAdapter(countingContext, 20, VIEWPORT_W, 100));
        mount(list, VIEWPORT_W, VIEWPORT_H);

        final RecordingMotionPolicy policy = new RecordingMotionPolicy();
        list.setItemMotionPolicy(policy);
        assertThat(policy.mLastPose.isReducedMotion()).isFalse();

        // After policy installation + observer registration, scrolling frames must NEVER query
        // Context.getContentResolver() / Settings.Global IPC per frame!
        final int baselineResolverCalls = countingContext.mContentResolverCalls;
        for (int frame = 0; frame < 10; frame++) {
            host(list).scrollForInput(-20);
        }
        assertThat(countingContext.mContentResolverCalls).isEqualTo(baselineResolverCalls);
        assertThat(policy.mLastPose.isReducedMotion()).isFalse();

        // Flipping system reduced motion updates via observer / refreshItemMotion() cleanly.
        Settings.Global.putFloat(
                mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 0f);
        shadowOf(Looper.getMainLooper()).idle();
        list.refreshItemMotion();
        assertThat(policy.mLastPose.isReducedMotion()).isTrue();
    }

    @Test
    public void itemMotionPolicyDeliversTrueSignedVelocityForFlingAndDrag() {
        final ConfigurableListView list =
                ConfigurableListView.create(
                        mActivity, new ListConfig(false, false, SnapPosition.onScreen, 0, true));
        list.setAdapter(new FixedExtentAdapter(mActivity, 40, VIEWPORT_W, 100));
        mount(list, VIEWPORT_W, VIEWPORT_H);
        list.scrollByPixels(1000);

        final RecordingMotionPolicy policy = new RecordingMotionPolicy();
        list.setItemMotionPolicy(policy);

        // Negative velocity fling (scrolling down toward higher adapter positions).
        list.mTouchListener.fling(0f, -2400f, false);
        final long negFrameNanos = list.mTouchListener.nowNanos() + FRAME_60HZ_NANOS;
        host(list)
                .mVsyncScheduler
                .dispatchFrameForTest(negFrameNanos, negFrameNanos, negFrameNanos + 8_000_000L);
        assertThat(policy.mLastPose.getScrollVelocityPxPerSecond()).isLessThan(0f);

        // Positive velocity fling (scrolling up toward lower adapter positions).
        list.mTouchListener.fling(0f, 2400f, false);
        final long posFrameNanos = list.mTouchListener.nowNanos() + FRAME_60HZ_NANOS;
        host(list)
                .mVsyncScheduler
                .dispatchFrameForTest(posFrameNanos, posFrameNanos, posFrameNanos + 8_000_000L);
        assertThat(policy.mLastPose.getScrollVelocityPxPerSecond()).isGreaterThan(0f);

        // Active touch drag (State.scrolling) reads signed velocity from ScrollTrajectoryPredictor.
        list.mTouchListener.onAnimationStopped();
        final ScrollTrajectoryPredictor predictor = host(list).mTrajectoryPredictor;
        predictor.reset();
        final long t0 = 1_000_000_000L;
        predictor.observeDrag(-20, t0);
        predictor.observeDrag(-30, t0 + FRAME_60HZ_NANOS);
        list.mTouchListener.accumulateDrag(0f, 10f);
        list.refreshItemMotion();
        assertThat(policy.mLastPose.getScrollVelocityPxPerSecond()).isLessThan(0f);

        predictor.reset();
        predictor.observeDrag(20, t0);
        predictor.observeDrag(30, t0 + FRAME_60HZ_NANOS);
        list.refreshItemMotion();
        assertThat(policy.mLastPose.getScrollVelocityPxPerSecond()).isGreaterThan(0f);
    }

    @Test
    public void itemMotionPolicySkipsPinnedStickyHeadingAndResetsStaleTransformOnPin() {
        final StickyCardsAdapter album = new StickyCardsAdapter(20, 0L, true);
        final GridPatternView<Adapter> grid = mountStickyGrid(album);

        final RecordingMotionPolicy policy = new RecordingMotionPolicy();
        grid.setItemMotionPolicy(policy);

        // Scroll past the section header so it pins at the viewport start edge.
        host(grid).scrollForInput(-120);
        final View pinned = host(grid).sceneLayout().getPinnedHeading();
        assertThat(pinned).isNotNull();
        assertThat(pinned.getAlpha()).isEqualTo(1f);
        assertThat(pinned.getRotationY()).isEqualTo(0f);

        // Further scrolling while pinned must skip the pinned heading completely while continuing
        // to transform non-pinned siblings.
        policy.mAppliedViews.clear();
        host(grid).scrollForInput(-40);
        assertThat(host(grid).sceneLayout().getPinnedHeading()).isSameAs(pinned);
        assertThat(policy.mAppliedViews).doesNotContain(pinned);
        assertThat(policy.mAppliedViews).isNotEmpty();
        assertThat(pinned.getAlpha()).isEqualTo(1f);
        assertThat(pinned.getRotationY()).isEqualTo(0f);
    }

    @Test
    public void itemMotionPolicySkipsViewsAnimatingInItemTransitionsAndReappliesOnEnd() {
        final ConfigurableListView list =
                ConfigurableListView.create(
                        mActivity, new ListConfig(false, false, SnapPosition.onScreen, 0, true));
        final IncrementalExtentAdapter adapter =
                new IncrementalExtentAdapter(mActivity, 20, VIEWPORT_W, 80);
        list.setAdapter(adapter);
        mount(list, VIEWPORT_W, VIEWPORT_H);
        list.setItemAnimationsEnabled(true);

        final RecordingMotionPolicy policy = new RecordingMotionPolicy();
        list.setItemMotionPolicy(policy);

        final View movedChild = list.getChildAt(1);
        assertThat(movedChild).isNotNull();

        // Insert a new item at position 1 (inside the visible window) so movedChild shifts from
        // top=80 to top=160 and starts an ItemTransitions animation.
        policy.mAppliedViews.clear();
        adapter.insertAt(1, 1);
        layoutView(list, VIEWPORT_W, VIEWPORT_H);

        // While animating in ItemTransitions, applyItemMotionPolicyIfNeeded() must skip movedChild
        // so it does not fight ItemTransitions over translationY/alpha.
        assertThat(policy.mAppliedViews).doesNotContain(movedChild);
        assertThat(movedChild.getTranslationY()).isNotEqualTo(0f);

        policy.mAppliedViews.clear();
        list.refreshItemMotion();
        assertThat(policy.mAppliedViews).doesNotContain(movedChild);

        // Once the 200ms ItemTransitions ValueAnimator finishes, ItemMotionPolicy re-applies.
        policy.mAppliedViews.clear();
        shadowOf(Looper.getMainLooper()).idleFor(350, TimeUnit.MILLISECONDS);
        assertThat(movedChild.getTranslationY()).isEqualTo(0f);
        assertThat(policy.mAppliedViews).contains(movedChild);
    }

    @Test
    public void dispatchTouchEventResetsFrameRateControllerWhenDisabledDuringActionDown() {
        final ConfigurableListView list =
                ConfigurableListView.create(
                        mActivity, new ListConfig(false, false, SnapPosition.onScreen, 0, true));
        list.setAdapter(new FixedExtentAdapter(mActivity, 10, VIEWPORT_W, 100));
        mount(list, VIEWPORT_W, VIEWPORT_H);

        final RecordingArrTarget arrTarget = new RecordingArrTarget();
        final FrameRateController controller = new FrameRateController(arrTarget);
        host(list).mFramePipeline.mTelemetry.installFrameRateControllerForTest(controller);

        final View firstChild = list.getChildAt(0);
        assertThat(firstChild).isNotNull();
        firstChild.setOnTouchListener((v, event) -> {
            list.setEnabled(false);
            return true;
        });

        final long now = SystemClock.uptimeMillis();
        final MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 50f, 50f, 0);
        try {
            list.dispatchTouchEvent(down);
        } finally {
            down.recycle();
        }

        assertThat(arrTarget.mFrameRates).contains(FrameRateController.FRAME_RATE_CATEGORY_HIGH);
        assertThat(Float.isNaN(controller.lastRequestedFrameRate())).isTrue();
        assertThat(controller.lastVotedVelocity()).isEqualTo(0f);
    }

    @Test
    public void offerPrefetchEvictionFinalizesDetachedDonorAndAbortsWhenDetachInvalidates() {
        // Case A: normal prefetch eviction calls finalizeDetached() before unbind().
        final ConfigurableListView listA =
                ConfigurableListView.create(
                        mActivity, new ListConfig(false, false, SnapPosition.onScreen, 0, true));
        final List<String> eventsA = new ArrayList<>();
        final LifecycleTestAdapter adapterA =
                new LifecycleTestAdapter(mActivity, 10, VIEWPORT_W, 100, eventsA, null);
        listA.setAdapter(adapterA);
        listA.setItemViewCacheSize(1);
        listA.setItemPrefetchCount(1);
        mount(listA, VIEWPORT_W, VIEWPORT_H);

        final View donorA = listA.getChildAt(0);
        assertThat(donorA).isNotNull();
        assertThat(donorA.isAttachedToWindow()).isTrue();
        layout(listA.mLayout).mCells.remove(0);
        host(listA).mDetachedHost.detachViewForLayout(donorA, RemovalReason.SCROLL_OFF);
        listA.mRecycler.clearInViewport(donorA);
        listA.mRecycler.recycleDetached(donorA);
        assertThat(listA.mRecycler.boundCount()).isEqualTo(1);

        final int wSpec = View.MeasureSpec.makeMeasureSpec(VIEWPORT_W, View.MeasureSpec.EXACTLY);
        final int hSpec = View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY);
        final long deadlineA = listA.mRecycler.nanoTime() + 1_000_000_000L;
        final boolean prefetchedA = listA.mRecycler.prefetch(listA, 5, wSpec, hSpec, deadlineA);
        assertThat(prefetchedA).isTrue();
        assertThat(donorA.isAttachedToWindow()).isFalse();
        assertThat(eventsA).containsExactly("detached", "unbound");

        // Case B: detach listener invalidates the adapter mid-eviction -> offerPrefetchEviction
        // re-checks canPrefetch(generation), aborts cleanly, and never leaks donor into scrap.
        final ConfigurableListView listB =
                ConfigurableListView.create(
                        mActivity, new ListConfig(false, false, SnapPosition.onScreen, 0, true));
        final List<String> eventsB = new ArrayList<>();
        final AtomicReference<LifecycleTestAdapter> adapterRef = new AtomicReference<>();
        final LifecycleTestAdapter adapterB =
                new LifecycleTestAdapter(
                        mActivity,
                        10,
                        VIEWPORT_W,
                        100,
                        eventsB,
                        () -> adapterRef.get().notifyDataSetChanged());
        adapterRef.set(adapterB);
        listB.setAdapter(adapterB);
        listB.setItemViewCacheSize(1);
        listB.setItemPrefetchCount(1);
        mount(listB, VIEWPORT_W, VIEWPORT_H);

        final View donorB = listB.getChildAt(0);
        assertThat(donorB).isNotNull();
        layout(listB.mLayout).mCells.remove(0);
        host(listB).mDetachedHost.detachViewForLayout(donorB, RemovalReason.SCROLL_OFF);
        listB.mRecycler.clearInViewport(donorB);
        listB.mRecycler.recycleDetached(donorB);

        final long deadlineB = listB.mRecycler.nanoTime() + 1_000_000_000L;
        final boolean prefetchedB = listB.mRecycler.prefetch(listB, 5, wSpec, hSpec, deadlineB);
        assertThat(prefetchedB).isFalse();
        assertThat(donorB.isAttachedToWindow()).isFalse();
        assertThat(eventsB).containsExactly("detached", "unbound");
        assertThat(listB.mRecycler.boundCount()).isEqualTo(0);
    }

    @Test
    public void pinnedHeadingZAndTransformedTilesUnregisterOnBoundCacheDetachAndResumeOnReattach() {
        final StickyCardsAdapter album = new StickyCardsAdapter(20, 0L, true);
        final GridPatternView<Adapter> grid = mountStickyGrid(album);

        // Keep child at position 1 alive via TransformedTiles when it scrolls off the top.
        final View transformedTile = findChildAtPosition(grid, 1);
        assertThat(transformedTile).isNotNull();
        transformedTile.setTranslationY(260f);

        host(grid).scrollForInput(-200);
        final View pinnedHeading = host(grid).sceneLayout().getPinnedHeading();
        assertThat(pinnedHeading).isNotNull();
        assertThat(transformedTile.getParent()).isSameAs(grid);

        final View overlappingCard = findVisibleBodyChildOverlapping(grid, pinnedHeading);
        assertThat(overlappingCard).isNotNull();

        final ViewTreeObserver windowVto = mRoot.getViewTreeObserver();
        // Enter parent BoundViewCache so onDetachedFromWindow preserves children without destroy().
        ParentBoundCachePreserver.enterParentBoundCache(grid);
        mRoot.removeView(grid);
        assertThat(host(grid).mBoundCachePreserver.isPreserved()).isTrue();
        assertThat(grid.isAttachedToWindow()).isFalse();

        // While detached, window VTO pre-draw ticks must NOT touch PinnedHeadingZ or
        // TransformedTiles!
        final float elevationWhileDetached = pinnedHeading.getElevation();
        overlappingCard.setElevation(25f);
        transformedTile.setTranslationY(0f);
        assertThat(grid.isLayoutRequested()).isFalse();

        windowVto.dispatchOnPreDraw();
        assertThat(pinnedHeading.getElevation()).isEqualTo(elevationWhileDetached);
        assertThat(grid.isLayoutRequested()).isFalse();

        // Reattach to window via addViewInLayout(..., preventRequestLayout = true) just as a
        // parent AbstractAdapterView reattaches a BoundViewCache child: PinnedHeadingZ immediately
        // re-registers and lifts over the elevated sibling, and TransformedTiles resumes watching
        // on the live window ViewTreeObserver.
        transformedTile.setTranslationY(260f);
        mRoot.reattachWithoutRequestLayout(grid);
        assertThat(pinnedHeading.getZ()).isGreaterThan(overlappingCard.getZ());

        overlappingCard.setElevation(40f);
        mRoot.getViewTreeObserver().dispatchOnPreDraw();
        assertThat(pinnedHeading.getZ()).isGreaterThan(overlappingCard.getZ());

        layoutView(grid, 200, 200);
        assertThat(grid.isLayoutRequested()).isFalse();
        assertThat(transformedTile.getParent()).isSameAs(grid);

        transformedTile.setTranslationY(0f);
        mRoot.getViewTreeObserver().dispatchOnPreDraw();
        assertThat(grid.isLayoutRequested()).isTrue();
    }

    @Test
    public void flingLayerCacheDetachUnconditionallyFlushesDeferredDiscards() {
        // Case A: detach() while mInDispatchDraw == true with a host removes posted callback and
        // immediately flushes mDeferredDiscards.
        final FakeLayerFactory factoryA = new FakeLayerFactory();
        final RecordingFlingHost host = new RecordingFlingHost();
        final FlingLayerCache cacheA = new FlingLayerCache(mActivity, factoryA, host);
        cacheA.updateMotionState(
                AdapterAnimator.State.flinging,
                2000f,
                1f,
                ThermalGovernor.Tier.NOMINAL,
                false,
                false,
                false);
        final View rowA = makeMeasuredView(120, 80);
        cacheA.onChildAttached(rowA);

        cacheA.beginDispatchDraw();
        assertThat(cacheA.drawChildCached(new FakeHardwareCanvas(), rowA, 0f, 0f, true)).isTrue();
        assertThat(cacheA.onDescendantInvalidated(rowA)).isTrue();
        assertThat(cacheA.pendingDeferredDiscardCount()).isEqualTo(1);
        assertThat(host.mPostedActions).hasSize(1);
        assertThat(factoryA.mHandles.get(0).mDiscardCount).isEqualTo(0);

        cacheA.detach();
        assertThat(host.mPostedActions).isEmpty();
        assertThat(cacheA.pendingDeferredDiscardCount()).isEqualTo(0);
        assertThat(factoryA.mHandles.get(0).mDiscardCount).isEqualTo(1);

        // Case B: detach() while mInDispatchDraw == true with mHost == null still flushes.
        final FakeLayerFactory factoryB = new FakeLayerFactory();
        final FlingLayerCache cacheB = new FlingLayerCache(mActivity, factoryB, null);
        cacheB.updateMotionState(
                AdapterAnimator.State.flinging,
                2000f,
                1f,
                ThermalGovernor.Tier.NOMINAL,
                false,
                false,
                false);
        final View rowB = makeMeasuredView(120, 80);
        cacheB.onChildAttached(rowB);

        cacheB.beginDispatchDraw();
        assertThat(cacheB.drawChildCached(new FakeHardwareCanvas(), rowB, 0f, 0f, true)).isTrue();
        assertThat(cacheB.onDescendantInvalidated(rowB)).isTrue();
        assertThat(cacheB.pendingDeferredDiscardCount()).isEqualTo(1);
        assertThat(factoryB.mHandles.get(0).mDiscardCount).isEqualTo(0);

        cacheB.detach();
        assertThat(cacheB.pendingDeferredDiscardCount()).isEqualTo(0);
        assertThat(factoryB.mHandles.get(0).mDiscardCount).isEqualTo(1);
    }

    @Test
    public void collectionScrollCaptureGuardsInvalidSurfaceAndLockHardwareCanvasExceptions() {
        final ConfigurableListView list =
                ConfigurableListView.create(
                        mActivity, new ListConfig(false, false, SnapPosition.onScreen, 0, true));
        list.setAdapter(new FixedExtentAdapter(mActivity, 30, VIEWPORT_W, 100));
        mount(list, VIEWPORT_W, VIEWPORT_H);

        // 1. Surface turns invalid between initial check and draw() (during scrollForInput).
        assertScrollCaptureCompletesEmpty(list, SurfaceFailureMode.INVALID_ON_DRAW);
        // 2. lockHardwareCanvas() throws IllegalStateException.
        assertScrollCaptureCompletesEmpty(list, SurfaceFailureMode.LOCK_ILLEGAL_STATE);
        // 3. lockHardwareCanvas() throws Surface.OutOfResourcesException.
        assertScrollCaptureCompletesEmpty(list, SurfaceFailureMode.LOCK_OUT_OF_RESOURCES);
        // 4. unlockCanvasAndPost() throws IllegalStateException.
        assertScrollCaptureCompletesEmpty(list, SurfaceFailureMode.UNLOCK_ILLEGAL_STATE);
    }

    private void assertScrollCaptureCompletesEmpty(
            final ConfigurableListView list, final SurfaceFailureMode failureMode) {
        final SurfaceTexture texture = new SurfaceTexture(0);
        final FaultySurface surface = new FaultySurface(texture, failureMode);
        try {
            final ScrollCaptureSession session =
                    new ScrollCaptureSession(
                            surface, new Rect(0, 0, VIEWPORT_W, VIEWPORT_H), new Point(0, 0));
            final CollectionScrollCapture capture = new CollectionScrollCapture(list);
            final CancellationSignal signal = new CancellationSignal();
            final AtomicBoolean started = new AtomicBoolean();
            capture.onScrollCaptureStart(session, signal, () -> started.set(true));
            assertThat(started.get()).isTrue();

            final AtomicReference<Rect> result = new AtomicReference<>();
            capture.onScrollCaptureImageRequest(
                    session, signal, new Rect(0, 0, VIEWPORT_W, 100), result::set);
            assertThat(result.get()).isNotNull();
            assertThat(result.get().isEmpty()).isTrue();

            final AtomicBoolean ended = new AtomicBoolean();
            capture.onScrollCaptureEnd(() -> ended.set(true));
            assertThat(ended.get()).isTrue();
        } finally {
            surface.release();
            texture.release();
        }
    }

    private GridPatternView<Adapter> mountStickyGrid(final StickyCardsAdapter album) {
        final SectionAdapter sections = new SectionAdapter(8, true);
        sections.insertSection(0, album);
        sections.insertSection(1, new StickyCardsAdapter(20, 100L, false));

        @SuppressWarnings("unchecked")
        final GridPatternView<Adapter> grid =
                (GridPatternView<Adapter>)
                        View.inflate(mActivity, R.layout.sticky_pattern_vertical, null)
                                .findViewById(R.id.sticky_pattern);
        grid.setAdapter(sections);
        grid.setSectionLayoutLookup(new StickyLayouts(album));
        mount(grid, 200, 200);
        return grid;
    }

    private static AbstractAdapterView<?, ?> host(final AbstractAdapterView<?, ?> view) {
        return view;
    }

    private static LayoutManager<?> layout(final LayoutManager<?> manager) {
        return manager;
    }

    private void mount(final View view, final int width, final int height) {
        if (view.getParent() != null) {
            ((ViewGroup) view.getParent()).removeView(view);
        }
        mRoot.addView(view, new FrameLayout.LayoutParams(width, height));
        layoutView(view, width, height);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static void layoutView(final View view, final int width, final int height) {
        view.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
    }

    private View makeMeasuredView(final int width, final int height) {
        final View view = new View(mActivity);
        layoutView(view, width, height);
        return view;
    }

    private static View findChildAtPosition(
            final AbstractAdapterView<?, ?> host, final int position) {
        for (int index = 0; index < host.getChildCount(); index++) {
            final View child = host.getChildAt(index);
            if (host.getPositionForView(child) == position) {
                return child;
            }
        }
        return null;
    }

    private static View findVisibleBodyChildOverlapping(
            final AbstractAdapterView<?, ?> host, final View heading) {
        final Rect headingRect = new Rect();
        final Rect childRect = new Rect();
        heading.getHitRect(headingRect);
        for (int index = 0; index < host.getChildCount(); index++) {
            final View child = host.getChildAt(index);
            if (child == heading || child.getVisibility() != View.VISIBLE) continue;
            child.getHitRect(childRect);
            if (Rect.intersects(headingRect, childRect)) {
                return child;
            }
        }
        return null;
    }

    private enum SurfaceFailureMode {
        INVALID_ON_DRAW,
        LOCK_ILLEGAL_STATE,
        LOCK_OUT_OF_RESOURCES,
        UNLOCK_ILLEGAL_STATE
    }

    private static final class FaultySurface extends Surface {
        private final SurfaceFailureMode mMode;
        private int mValidChecks;
        private Bitmap mBackingBitmap;

        FaultySurface(final SurfaceTexture texture, final SurfaceFailureMode mode) {
            super(texture);
            mMode = mode;
        }

        @Override
        public boolean isValid() {
            mValidChecks++;
            if (mMode == SurfaceFailureMode.INVALID_ON_DRAW && mValidChecks >= 2) {
                return false;
            }
            return true;
        }

        @Override
        public Canvas lockHardwareCanvas() {
            if (mMode == SurfaceFailureMode.LOCK_ILLEGAL_STATE) {
                throw new IllegalStateException("Surface destroyed");
            }
            if (mMode == SurfaceFailureMode.LOCK_OUT_OF_RESOURCES) {
                throw new Surface.OutOfResourcesException("No hardware buffer");
            }
            mBackingBitmap = Bitmap.createBitmap(VIEWPORT_W, 100, Bitmap.Config.ARGB_8888);
            return new Canvas(mBackingBitmap);
        }

        @Override
        public void unlockCanvasAndPost(final Canvas canvas) {
            if (mBackingBitmap != null) {
                mBackingBitmap.recycle();
                mBackingBitmap = null;
            }
            if (mMode == SurfaceFailureMode.UNLOCK_ILLEGAL_STATE) {
                throw new IllegalStateException("Surface abandoned during post");
            }
        }
    }

    private static final class ListConfig {
        final boolean mCircular;
        final boolean mSnapToPosition;
        final SnapPosition mSnapPosition;
        final int mCellSpacing;
        final boolean mVertical;

        ListConfig(
                final boolean circular,
                final boolean snapToPosition,
                final SnapPosition snapPosition,
                final int cellSpacing,
                final boolean vertical) {
            mCircular = circular;
            mSnapToPosition = snapToPosition;
            mSnapPosition = snapPosition;
            mCellSpacing = cellSpacing;
            mVertical = vertical;
        }
    }

    private static final class ConfigurableListView extends ListView<Adapter> {
        private static ListConfig sPendingConfig;
        AdapterViewManager mRecycler;
        ListLayoutManager mLayout;
        ChildTouchGestureListener mTouchListener;

        static ConfigurableListView create(final Context context, final ListConfig config) {
            sPendingConfig = config;
            try {
                return new ConfigurableListView(context);
            } finally {
                sPendingConfig = null;
            }
        }

        private ConfigurableListView(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributes) {
            final ListConfig config =
                    sPendingConfig != null
                            ? sPendingConfig
                            : new ListConfig(false, false, SnapPosition.onScreen, 0, true);
            mRecycler = new AdapterViewManager();
            final LayoutManagerAttributes layoutAttrs =
                    new LayoutManagerAttributes(
                            config.mCircular,
                            config.mSnapToPosition,
                            false,
                            0,
                            config.mSnapPosition,
                            !config.mCircular,
                            config.mCellSpacing,
                            false,
                            false,
                            config.mVertical);
            mLayout = new ListLayoutManager(this, this, mRecycler, layoutAttrs);
            final AdapterViewInitializer<View> initializer =
                    createAdapterViewInitializer(
                            context, false, mRecycler, mLayout, config.mVertical, null, 0);
            mTouchListener = initializer.getChildTouchListener();
            return initializer;
        }
    }

    private static final class FixedExtentAdapter extends BaseAdapter {
        private final Context mContext;
        private final int mCount;
        private final int mWidth;
        private final int mHeight;

        FixedExtentAdapter(
                final Context context, final int count, final int width, final int height) {
            mContext = context;
            mCount = count;
            mWidth = width;
            mHeight = height;
        }

        @Override
        public int getCount() {
            return mCount;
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
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View view = convertView != null ? convertView : new View(mContext);
            view.setLayoutParams(new ViewGroup.LayoutParams(mWidth, mHeight));
            return view;
        }
    }

    private static final class AlternatingExtentAdapter extends BaseAdapter {
        private final Context mContext;
        private final int mCount;
        private final int mWidth;
        private final int mEvenHeight;
        private final int mOddHeight;

        AlternatingExtentAdapter(
                final Context context,
                final int count,
                final int width,
                final int evenHeight,
                final int oddHeight) {
            mContext = context;
            mCount = count;
            mWidth = width;
            mEvenHeight = evenHeight;
            mOddHeight = oddHeight;
        }

        @Override
        public int getCount() {
            return mCount;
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
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View view = convertView != null ? convertView : new View(mContext);
            final int height = (position % 2 == 0) ? mEvenHeight : mOddHeight;
            view.setLayoutParams(new ViewGroup.LayoutParams(mWidth, height));
            return view;
        }
    }

    private static final class IncrementalExtentAdapter extends IncrementalAdapter {
        private final Context mContext;
        private final int mWidth;
        private final int mHeight;
        private final List<Long> mIds = new ArrayList<>();
        private long mNextId;

        IncrementalExtentAdapter(
                final Context context, final int count, final int width, final int height) {
            mContext = context;
            mWidth = width;
            mHeight = height;
            for (int index = 0; index < count; index++) {
                mIds.add(mNextId++);
            }
        }

        void insertAt(final int position, final int count) {
            for (int index = 0; index < count; index++) {
                mIds.add(position + index, mNextId++);
            }
            notifyItemRangeInserted(position, count);
        }

        @Override
        public int getCount() {
            return mIds.size();
        }

        @Override
        public Long getItem(final int position) {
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
            view.setLayoutParams(new ViewGroup.LayoutParams(mWidth, mHeight));
            return view;
        }
    }

    private static final class LifecycleRow extends View implements RowLifecycle {
        private final List<String> mEvents;

        LifecycleRow(
                final Context context, final List<String> events, final Runnable onDetachAction) {
            super(context);
            mEvents = events;
            addOnAttachStateChangeListener(
                    new OnAttachStateChangeListener() {
                        @Override
                        public void onViewAttachedToWindow(final View v) {}

                        @Override
                        public void onViewDetachedFromWindow(final View v) {
                            if (mEvents != null) {
                                mEvents.add("detached");
                            }
                            if (onDetachAction != null) {
                                onDetachAction.run();
                            }
                        }
                    });
        }

        @Override
        public void onRowUnbound() {
            if (mEvents != null) {
                mEvents.add("unbound");
            }
        }
    }

    private static final class LifecycleTestAdapter extends BaseAdapter {
        private final Context mContext;
        private final int mCount;
        private final int mWidth;
        private final int mHeight;
        private final List<String> mEvents;
        private final Runnable mOnDetachAction;

        LifecycleTestAdapter(
                final Context context,
                final int count,
                final int width,
                final int height,
                final List<String> events,
                final Runnable onDetachAction) {
            mContext = context;
            mCount = count;
            mWidth = width;
            mHeight = height;
            mEvents = events;
            mOnDetachAction = onDetachAction;
        }

        @Override
        public int getCount() {
            return mCount;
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
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View view =
                    convertView != null
                            ? convertView
                            : new LifecycleRow(
                                    mContext,
                                    position == 0 ? mEvents : null,
                                    position == 0 ? mOnDetachAction : null);
            view.setLayoutParams(new ViewGroup.LayoutParams(mWidth, mHeight));
            return view;
        }
    }

    private static final class RecordingMotionPolicy implements ItemMotionPolicy {
        final Map<Integer, ItemMotionPose> mLastPoseByPosition = new HashMap<>();
        final Set<View> mAppliedViews = new HashSet<>();
        ItemMotionPose mLastPose;
        int mApplyCount;

        @Override
        public void apply(@NonNull final View itemView, @NonNull final ItemMotionPose pose) {
            mApplyCount++;
            mLastPose = pose;
            mLastPoseByPosition.put(pose.getPosition(), pose);
            mAppliedViews.add(itemView);
            if (pose.isReducedMotion()) {
                ItemMotionPolicy.resetTransformProperties(itemView);
                return;
            }
            itemView.setAlpha(0.6f);
            itemView.setRotationY(18f * pose.getNormalizedProgress());
        }

        @Override
        public void reset(@NonNull final View itemView) {
            ItemMotionPolicy.resetTransformProperties(itemView);
        }
    }

    private static final class StickyLayouts implements SectionLayoutLookup<Adapter> {
        private final StickyCardsAdapter mAlbum;

        StickyLayouts(final StickyCardsAdapter album) {
            mAlbum = album;
        }

        @Override
        public SectionLayout layoutFor(final Adapter child) {
            return child == mAlbum
                    ? SectionLayout.grid(2).withPinnedHeader(48)
                    : SectionLayout.rows();
        }
    }

    private static final class StickyCardsAdapter extends IncrementalAdapter {
        private final int mCount;
        private final long mOffset;
        private final boolean mHeader;

        StickyCardsAdapter(final int count, final long offset, final boolean header) {
            mCount = count;
            mOffset = offset;
            mHeader = header;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Long getItem(final int position) {
            return getItemId(position);
        }

        @Override
        public long getItemId(final int position) {
            return mOffset + position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(final int position) {
            return mHeader && position == 0 ? 1 : 0;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            if (recycled != null) return recycled;
            return new TextView(parent.getContext());
        }
    }

    private static final class RecordingArrTarget implements FrameRateController.ArrTarget {
        final List<Float> mFrameRates = new ArrayList<>();
        final List<Float> mVelocities = new ArrayList<>();

        @Override
        public void setFrameContentVelocity(final float pixelsPerSecond) {
            mVelocities.add(pixelsPerSecond);
        }

        @Override
        public void setRequestedFrameRate(final float frameRate) {
            mFrameRates.add(frameRate);
        }

        @Override
        public boolean hasArrSupport() {
            return true;
        }

        @Override
        public float suggestedFrameRate(final int category) {
            return 120f;
        }

        @Override
        public float velocityForFrameRateHz(final float targetHz, final float density) {
            return Float.POSITIVE_INFINITY;
        }
    }

    private static final class RecordingFlingHost implements FlingLayerCache.Host {
        final List<Runnable> mPostedActions = new ArrayList<>();

        @Override
        public void invalidateHost() {}

        @Override
        public void postDeferredDiscard(final Runnable action) {
            mPostedActions.add(action);
        }

        @Override
        public void removeDeferredDiscard(final Runnable action) {
            mPostedActions.remove(action);
        }
    }

    private static final class FakeLayerFactory implements FlingLayerCache.LayerFactory {
        final List<FakeLayerHandle> mHandles = new ArrayList<>();

        @Override
        public FlingLayerCache.LayerHandle create() {
            final FakeLayerHandle handle = new FakeLayerHandle();
            mHandles.add(handle);
            return handle;
        }
    }

    private static final class FakeLayerHandle implements FlingLayerCache.LayerHandle {
        private boolean mHasDisplayList;
        int mDiscardCount;

        @Override
        public void record(
                final View child, final int width, final int height, final boolean clipToBounds) {
            mHasDisplayList = true;
        }

        @Override
        public boolean draw(final Canvas canvas) {
            return mHasDisplayList;
        }

        @Override
        public boolean hasDisplayList() {
            return mHasDisplayList;
        }

        @Override
        public void discardDisplayList() {
            mHasDisplayList = false;
            mDiscardCount++;
        }
    }

    private static final class BoundCacheHost extends FrameLayout {
        BoundCacheHost(final Context context) {
            super(context);
        }

        void reattachWithoutRequestLayout(final View child) {
            addViewInLayout(child, -1, child.getLayoutParams(), true);
        }
    }

    private static final class CountingResolverContext extends ContextWrapper {
        int mContentResolverCalls;

        CountingResolverContext(final Context base) {
            super(base);
        }

        @Override
        public ContentResolver getContentResolver() {
            mContentResolverCalls++;
            return super.getContentResolver();
        }
    }

    private static final class FakeHardwareCanvas extends Canvas {
        FakeHardwareCanvas() {
            super(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888));
        }

        @Override
        public boolean isHardwareAccelerated() {
            return true;
        }
    }
}
