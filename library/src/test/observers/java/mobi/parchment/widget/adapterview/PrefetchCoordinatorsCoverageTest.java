// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class PrefetchCoordinatorsCoverageTest {

    private ActivityController<Activity> mActivityController;
    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mActivityController = Robolectric.buildActivity(Activity.class).setup();
        mActivity = mActivityController.get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
    }

    @After
    public void tearDown() {
        ParchmentViewTestFixtures.closeActivity(mActivityController);
    }

    private static final class CircularVerticalList extends ListView<BaseAdapter> {
        CircularVerticalList(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributes) {
            final AdapterViewManager recycler = new AdapterViewManager();
            final LayoutManagerAttributes layoutAttributes =
                    new LayoutManagerAttributes(
                            true,
                            false,
                            false,
                            0,
                            SnapPosition.onScreen,
                            false,
                            0,
                            false,
                            false,
                            true);
            final ListLayoutManager layout =
                    new ListLayoutManager(this, this, recycler, layoutAttributes);
            return createAdapterViewInitializer(context, false, recycler, layout, true, null, 0);
        }
    }

    private AbstractAdapterView<?, ?> mountVertical(
            final int count,
            final int itemHeight,
            final boolean stableIds,
            final boolean circular) {
        final SharedTestAdapters.FixedRows rows =
                stableIds
                        ? SharedTestAdapters.FixedRows.stable(count, 200, itemHeight)
                        : new SharedTestAdapters.FixedRows(count, 200, itemHeight);
        final ListView<BaseAdapter> view =
                circular
                        ? new CircularVerticalList(mActivity)
                        : new SharedTestViews.VerticalListView<BaseAdapter>(mActivity);
        view.setItemViewCacheSize(4);
        view.setItemPrefetchCount(2);
        view.setAdapter(rows);
        ParchmentViewTestFixtures.mountAndLayout(mRoot, view, 200, 300);
        return view;
    }

    @Test
    public void passiveParallaxPrefetcherCoversMotionTravelDragSettlingAndIsolatedImminence() {
        final AbstractAdapterView<?, ?> fg = mountVertical(40, 100, true, false);
        final SharedTestViews.VerticalListView<BaseAdapter> bg =
                new SharedTestViews.VerticalListView<>(mActivity);
        bg.setItemViewCacheSize(6);
        bg.setItemPrefetchCount(2);
        bg.setAdapter(SharedTestAdapters.FixedRows.stable(20, 200, 300));
        mRoot.addView(bg, new FrameLayout.LayoutParams(200, 300));
        ParchmentViewTestFixtures.layoutExactly(bg, 200, 300);

        final AbstractAdapterView<?, ?> bgBase = bg;
        bgBase.mPassive = true;

        final PassiveParallaxPrefetcher prefetcher = new PassiveParallaxPrefetcher();
        prefetcher.clearBackgroundMotion(null, ThermalGovernor.Tier.NOMINAL);
        prefetcher.clearBackgroundMotion(bgBase, ThermalGovernor.Tier.NOMINAL);

        final ParallaxProjection.ViewPlane backPlane =
                bgBase.sceneLayout().mPassive.sceneGeometry();
        // Exercise backgroundTravelPx for same scene, forward, backward, and wrap=true/false!
        prefetcher.reportBackgroundMotion(
                bgBase, backPlane, 0, false, 0.0, 1_000_000L, ThermalGovernor.Tier.NOMINAL);
        prefetcher.reportBackgroundMotion(
                bgBase, backPlane, 0, false, -30.0, 17_000_000L, ThermalGovernor.Tier.NOMINAL);
        prefetcher.reportBackgroundMotion(
                bgBase, backPlane, 1, false, -10.0, 33_000_000L, ThermalGovernor.Tier.NOMINAL);
        prefetcher.reportBackgroundMotion(
                bgBase, backPlane, 0, false, -5.0, 33_000_000L, ThermalGovernor.Tier.NOMINAL);
        prefetcher.reportBackgroundMotion(
                bgBase, backPlane, 0, true, -20.0, 50_000_000L, ThermalGovernor.Tier.NOMINAL);
        prefetcher.reportBackgroundMotion(
                bgBase, backPlane, 2, true, -50.0, 66_000_000L, ThermalGovernor.Tier.NOMINAL);
        prefetcher.reportBackgroundMotion(
                bgBase, backPlane, 0, true, -280.0, 82_000_000L, ThermalGovernor.Tier.NOMINAL);

        final List<WorkingRangeSnapshot> snapshots = new ArrayList<>();
        final WorkingRangeSubscription sub =
                bgBase.observeWorkingRange((view, snapshot) -> snapshots.add(snapshot));

        final ParallaxProjection projection = new ParallaxProjection();
        final ParallaxProjection.ViewPlane fgPlane = fg.sceneLayout().mPassive.sceneGeometry();
        projection.resolve(
                fgPlane, 0, 0L, SnapPosition.start, backPlane, ParallaxOptions.DEFAULT, false);

        // Guard paths: null foreground, reducedMotion=true, SEVERE tier, idle state.
        prefetcher.drivePassiveBackgroundPrefetch(
                null, 0, bgBase, backPlane, projection, false, ThermalGovernor.Tier.NOMINAL);
        prefetcher.drivePassiveBackgroundPrefetch(
                fg, 0, bgBase, backPlane, projection, true, ThermalGovernor.Tier.NOMINAL);
        prefetcher.drivePassiveBackgroundPrefetch(
                fg, 0, bgBase, backPlane, projection, false, ThermalGovernor.Tier.SEVERE);
        prefetcher.drivePassiveBackgroundPrefetch(
                fg, 0, bgBase, backPlane, projection, false, ThermalGovernor.Tier.NOMINAL);

        // Dragging state with trajectory prediction (normal & isolated projection).
        final ChildTouchGestureListener fgCtl = fg.mAdapterViewInitializer.getChildTouchListener();
        fgCtl.setState(AdapterAnimator.State.scrolling);
        fg.mTrajectoryPredictor.reset();
        fg.mTrajectoryPredictor.observeDrag(-60, 10_000_000L);
        fg.mTrajectoryPredictor.observeDrag(-80, 26_000_000L);
        prefetcher.drivePassiveBackgroundPrefetch(
                fg, 0, bgBase, backPlane, projection, false, ThermalGovernor.Tier.NOMINAL);
        assertTrue(bgBase.sceneLayout().mPrefetch.hasPassivePrefetchScenes());

        projection.mIsolated = true;
        prefetcher.drivePassiveBackgroundPrefetch(
                fg, 0, bgBase, backPlane, projection, false, ThermalGovernor.Tier.NOMINAL);
        projection.mIsolated = false;

        // Settling state with real fling animator (both fast fling -> prioritizeLanding and slow
        // fling).
        fgCtl.fling(0f, -5000f, false);
        prefetcher.drivePassiveBackgroundPrefetch(
                fg, 0, bgBase, backPlane, projection, false, ThermalGovernor.Tier.NOMINAL);

        fgCtl.fling(0f, -400f, false);
        prefetcher.drivePassiveBackgroundPrefetch(
                fg, 0, bgBase, backPlane, projection, false, ThermalGovernor.Tier.MODERATE);
        fgCtl.setState(AdapterAnimator.State.notMoving);

        assertFalse(snapshots.isEmpty());
        sub.close();
    }

    @Test
    public void layoutPrefetchCoordinatorCoversMediaForecastPixelRangesPlannedAndPassiveScenes() {
        final AbstractAdapterView<?, ?> view = mountVertical(40, 100, true, false);
        final LayoutManager<?> lm = view.sceneLayout();
        final LayoutPrefetchCoordinator<?> coord = lm.mPrefetch;

        // collectUpcomingMedia: forward, backward, direction=0, and non-stable-ids rejection.
        final List<Integer> offered = new ArrayList<>();
        final MediaForecastSubscription sink =
                view.observeUpcomingMedia(
                        new OnUpcomingMediaListener() {
                            @Override
                            public void onMediaRequested(final MediaTarget target) {
                                offered.add(target.getPosition());
                            }

                            @Override
                            public void onMediaCancelled(final MediaTarget target) {}
                        });
        assertTrue(coord.collectUpcomingMedia(0, view.getAdapter(), sink));
        assertTrue(coord.collectUpcomingMedia(1, view.getAdapter(), sink));
        assertTrue(coord.collectUpcomingMedia(-1, view.getAdapter(), sink));
        sink.close();

        final SharedTestAdapters.FixedRows unstable =
                new SharedTestAdapters.FixedRows(10, 200, 100);
        assertFalse(coord.collectUpcomingMedia(1, unstable, sink));

        // resolvePixelRange & resolveCellIntervalToPositions edge cases.
        final int[] range = new int[2];
        assertFalse(coord.resolvePixelRange(500L, 100L, range));
        assertTrue(coord.resolvePixelRange(0L, 300L, range));
        assertEquals(0, range[0]);
        assertTrue(coord.resolveCellIntervalToPositions(-5L, -1L, 40, 40, range));
        assertEquals(0, range[0]);
        assertTrue(coord.resolveCellIntervalToPositions(50L, 60L, 40, 40, range));
        assertEquals(39, range[1]);
        assertFalse(coord.resolveCellIntervalToPositions(0L, 1L, 0, 40, range));

        // Settling landing zone set/invalid/clear.
        coord.clearSettlingLandingZone();
        coord.setSettlingLandingZone(10, 12);
        assertEquals(10, coord.settlingLandingFirst());
        assertEquals(12, coord.settlingLandingLast());
        coord.setSettlingLandingZone(5, 2);
        assertEquals(LayoutManager.INVALID_POSITION, coord.settlingLandingFirst());
        coord.setSettlingLandingZone(8, 11);
        coord.clearSettlingLandingZone();
        assertEquals(LayoutManager.INVALID_POSITION, coord.settlingLandingLast());

        // Planned trajectory prefetch with landing + display + worker-only candidates.
        final ScrollTrajectoryPredictor predictor = view.mTrajectoryPredictor;
        predictor.beginPlan();
        predictor.offerCandidate(
                6,
                10_000_000L,
                200_000_000L,
                1_000_000L,
                1_000_000L,
                16_000_000L,
                1000.0,
                300,
                100_000_000L,
                true,
                false,
                false);
        predictor.offerCandidate(
                7,
                20_000_000L,
                250_000_000L,
                1_000_000L,
                1_000_000L,
                16_000_000L,
                1000.0,
                300,
                100_000_000L,
                false,
                true,
                false);
        predictor.offerCandidate(
                8,
                30_000_000L,
                300_000_000L,
                1_000_000L,
                1_000_000L,
                16_000_000L,
                1000.0,
                300,
                100_000_000L,
                false,
                false,
                true);
        coord.setSettlingLandingZone(6, 7);
        coord.setPlannedCandidates(predictor);
        assertTrue(coord.shouldSchedulePrefetch(-10));
        final long deadline = ScrollAnimator.defaultNowNanos() + 50_000_000L;
        coord.prefetchAdjacent(-10, deadline);
        assertTrue(view.mAdapterViewInitializer.getAdapterViewManager().hasBoundCached(6));
        coord.clearPlannedCandidates();

        // Passive scenes scheduling, eviction protection, and draining.
        view.setSceneHost(null, true);
        coord.setPassivePrefetchScenes(null, 0, 0);
        assertFalse(coord.hasPassivePrefetchScenes());
        assertFalse(coord.isInPassivePrefetchScenes(5));
        assertFalse(coord.shouldSchedulePrefetch(-10));

        final int[] scenes = new int[] {10, 11, 12, 13, 14, 15, 16, 17, 18};
        coord.setPassivePrefetchScenes(scenes, scenes.length, 2);
        assertTrue(coord.hasPassivePrefetchScenes());
        assertTrue(coord.isInPassivePrefetchScenes(10));
        assertFalse(coord.isInPassivePrefetchScenes(-1));
        assertTrue(coord.shouldSchedulePrefetch(-10));
        coord.prefetchAdjacent(-10, ScrollAnimator.defaultNowNanos() + 50_000_000L);
        assertTrue(view.mAdapterViewInitializer.getAdapterViewManager().hasBoundCached(10));

        view.setItemViewCacheSize(2);
        coord.setPassivePrefetchScenes(new int[] {15, 16}, 2, 0);
        coord.prefetchAdjacent(-10, ScrollAnimator.defaultNowNanos() + 50_000_000L);
        coord.clearPassivePrefetchScenes();
        coord.prefetchAdjacent(-10, ScrollAnimator.defaultNowNanos() + 50_000_000L);
        view.setSceneHost(null, false);

        // Circular resolvePixelRange wrap coverage.
        final AbstractAdapterView<?, ?> circular = mountVertical(12, 100, true, true);
        final int[] circRange = new int[2];
        assertTrue(circular.sceneLayout().mPrefetch.resolvePixelRange(-250L, -50L, circRange));
        assertTrue(circRange[0] >= 0 && circRange[0] < 12);
    }

    @Test
    public void collectionPrefetchCoordinatorCoversWorkingRangeSpecSettlingPlanAndThermalTiers() {
        final AbstractAdapterView<?, ?> view = mountVertical(40, 100, true, false);
        final CollectionPrefetchCoordinator coord = view.mPrefetchCoordinator;

        assertThrows(NullPointerException.class, () -> coord.setWorkingRangeSpec(null));
        assertThrows(IllegalArgumentException.class, () -> coord.setItemPrefetchCount(-1));
        assertThrows(IllegalArgumentException.class, () -> coord.setItemPrefetchCount(3));

        // Throwing listener during observeWorkingRange auto-closes subscription.
        assertThrows(
                IllegalStateException.class,
                () ->
                        coord.observeWorkingRange((v, snap) -> {
                            throw new IllegalStateException("initial boom");
                        }));
        assertFalse(coord.hasSubscribers());

        final AtomicInteger updates = new AtomicInteger();
        final WorkingRangeSubscription sub =
                coord.observeWorkingRange((v, snap) -> updates.incrementAndGet());
        assertTrue(updates.get() >= 1);

        final WorkingRangeSpec customSpec =
                new WorkingRangeSpec.Builder()
                        .displayLeadingScreens(2f)
                        .preloadLeadingScreens(4f)
                        .trailingScreens(1f)
                        .maxConcurrentPreparations(6)
                        .displayListWarmupEnabled(true)
                        .build();
        coord.setWorkingRangeSpec(customSpec);
        assertEquals(customSpec, coord.getWorkingRangeSpec());
        coord.drainWorkingRangeSpecUpdatesAfterLayout();

        coord.scheduleForRepeatingInput(0, ThermalGovernor.Tier.NOMINAL);
        coord.scheduleForRepeatingInput(-20, ThermalGovernor.Tier.SEVERE);
        coord.scheduleForRepeatingInput(-20, ThermalGovernor.Tier.NOMINAL);

        final LayoutManager<?> lm = view.sceneLayout();
        final ChildTouchGestureListener ctl = view.mAdapterViewInitializer.getChildTouchListener();
        ctl.setState(AdapterAnimator.State.scrolling);
        view.mTrajectoryPredictor.observeDrag(-50, 1_000_000L);
        view.mTrajectoryPredictor.observeDrag(-60, 17_000_000L);
        coord.refreshWorkingRangeNow(ThermalGovernor.Tier.NOMINAL);
        coord.updatePredictiveStateAndPrefetch(
                lm,
                ctl,
                ScrollState.dragging,
                -60,
                -60,
                17_000_000L,
                17_000_000L,
                33_000_000L,
                true,
                ThermalGovernor.Tier.NOMINAL);
        coord.updatePredictiveStateAndPrefetch(
                lm,
                ctl,
                ScrollState.dragging,
                -60,
                -60,
                17_000_000L,
                17_000_000L,
                33_000_000L,
                true,
                ThermalGovernor.Tier.SEVERE);

        // Forward fling settling -> plans landing + display + preload candidates!
        ctl.fling(0f, -6000f, false);
        final long now = view.mFramePipeline.currentPhysicsTimeNanos();
        coord.refreshWorkingRangeNow(ThermalGovernor.Tier.NOMINAL);
        coord.updatePredictiveStateAndPrefetch(
                lm,
                ctl,
                ScrollState.settling,
                -40,
                -40,
                now,
                now,
                now + 16_000_000L,
                true,
                ThermalGovernor.Tier.NOMINAL);
        assertNotNull(lm.mPrefetch.plannedPredictorForTest());

        // Scroll mid-list and fling backward -> plans backward landing/display/preload!
        ctl.setState(AdapterAnimator.State.notMoving);
        view.scrollForInput(-1500);
        ParchmentViewTestFixtures.layoutExactly(view, 200, 300);
        ctl.fling(0f, 6000f, false);
        final long nowBack = view.mFramePipeline.currentPhysicsTimeNanos();
        coord.updatePredictiveStateAndPrefetch(
                lm,
                ctl,
                ScrollState.settling,
                40,
                40,
                nowBack,
                nowBack,
                nowBack + 16_000_000L,
                false,
                ThermalGovernor.Tier.MODERATE);
        ctl.setState(AdapterAnimator.State.notMoving);

        // Passive working range dispatch across NOMINAL, MODERATE, SEVERE, and backward trailing.
        view.mPassive = true;
        coord.dispatchPassiveWorkingRange(
                ThermalGovernor.Tier.NOMINAL, 1, new int[] {18, 19, -1, 99}, 4, 20);
        coord.dispatchPassiveWorkingRange(
                ThermalGovernor.Tier.MODERATE, -1, new int[] {12, 11, 10}, 3, 9);
        coord.dispatchPassiveWorkingRange(ThermalGovernor.Tier.SEVERE, 1, new int[] {18}, 1, 20);
        coord.schedulePassiveScenePrefetch(
                new int[] {18, 19},
                2,
                1,
                1,
                nowBack,
                nowBack + 16_000_000L,
                ThermalGovernor.Tier.NOMINAL);
        coord.schedulePassiveScenePrefetch(
                new int[] {18},
                1,
                1,
                1,
                nowBack,
                nowBack + 16_000_000L,
                ThermalGovernor.Tier.SEVERE);
        view.mPassive = false;

        // Idle + SEVERE thermal clamp + recovery.
        coord.applyEffectivePrefetchCount(ThermalGovernor.Tier.SEVERE, false);
        assertEquals(0, coord.effectivePrefetchCount());
        coord.applyEffectivePrefetchCount(ThermalGovernor.Tier.NOMINAL, false);
        assertEquals(2, coord.effectivePrefetchCount());
        coord.updatePredictiveStateAndPrefetch(
                lm,
                ctl,
                ScrollState.idle,
                0,
                0,
                nowBack,
                nowBack,
                nowBack + 16_000_000L,
                false,
                ThermalGovernor.Tier.NOMINAL);
        sub.close();
    }
}
