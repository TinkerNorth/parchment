// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;
import android.widget.Adapter;
import mobi.parchment.widget.adapterview.SharedTestAdapters.FixedRows;
import mobi.parchment.widget.adapterview.SharedTestViews.FakeThermalSource;
import mobi.parchment.widget.adapterview.SharedTestViews.VerticalListView;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "mdpi")
public final class ParallaxPassivePrefetchTest extends WorkingRangePrefetchTestSupport {

    @Test
    public void
            parallaxView_passiveBackgroundPrefetch_optInPrePreparesNextSceneWithZeroHandoffCost() {
        final ParallaxView stage = new ParallaxView(mActivity);
        stage.setOptions(ONE_SCENE_START);
        final VerticalListView<Adapter> background = new VerticalListView<Adapter>(mActivity);
        final VerticalListView<Adapter> foreground = new VerticalListView<Adapter>(mActivity);

        final TrackingStagedAdapter bgAdapter =
                new TrackingStagedAdapter(10, VIEWPORT, VIEWPORT, false);
        final FixedRows fgAdapter = FixedRows.stable(10, VIEWPORT, VIEWPORT);
        background.setItemPrefetchEnabled(true);
        background.setItemViewCacheSize(4);
        background.setAdapter(bgAdapter);
        foreground.setAdapter(fgAdapter);

        stage.addView(background);
        stage.addView(foreground);
        mountAndLayout(stage, VIEWPORT, VIEWPORT);
        assertThat(background.sceneLayout().mPassive.drawnScene(0)).isNotNull();
        assertThat(background.sceneLayout().mPassive.drawnScene(1)).isNull();

        final RecordingRangeListener bgRangeListener = new RecordingRangeListener();
        final WorkingRangeSubscription bgSub = background.observeWorkingRange(bgRangeListener);
        bgAdapter.resetCounters();

        // Drag foreground forward within scene 0 (approaching handoff to scene 1, before scene 1
        // enters the passive background).
        dragVertical(foreground, -80);
        assertThat(background.sceneLayout().mPassive.drawnScene(0)).isNotNull();
        assertThat(background.sceneLayout().mPassive.drawnScene(1)).isNull();

        // Run post-traversal ReadyHosts prefetch on background.
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(bgAdapter.mBoundPositions).contains(1);
        assertThat(bgRangeListener.mLastSnapshot).isNotNull();
        assertThat(bgRangeListener.mLastSnapshot.getDisplayFirst()).isEqualTo(1);

        // Reset counters and cross the handoff boundary onto scene 1 -> 0 creates, 0 binds!
        bgAdapter.resetCounters();
        dragVertical(foreground, -140);
        assertThat(background.sceneLayout().mPassive.drawnScene(1)).isNotNull();
        assertThat(bgAdapter.mCreateCalls).isZero();
        assertThat(bgAdapter.mBindCalls).isZero();

        bgSub.close();
        mRoot.removeView(stage);
    }

    @Test
    public void
            parallaxView_passiveBackgroundPrefetch_disabledByDefaultAndSuspendedUnderSevereThermal() {
        // Part A: Disabled by default -> 0 speculative background creates/binds.
        final ParallaxView defaultStage = new ParallaxView(mActivity);
        defaultStage.setOptions(ONE_SCENE_START);
        final VerticalListView<Adapter> defaultBg = new VerticalListView<Adapter>(mActivity);
        final VerticalListView<Adapter> defaultFg = new VerticalListView<Adapter>(mActivity);
        final TrackingStagedAdapter defaultBgAdapter =
                new TrackingStagedAdapter(10, VIEWPORT, VIEWPORT, false);
        defaultBg.setAdapter(defaultBgAdapter);
        defaultFg.setAdapter(FixedRows.stable(10, VIEWPORT, VIEWPORT));
        defaultStage.addView(defaultBg);
        defaultStage.addView(defaultFg);
        mountAndLayout(defaultStage, VIEWPORT, VIEWPORT);
        defaultBgAdapter.resetCounters();

        dragVertical(defaultFg, -80);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(defaultBg.sceneLayout().mPassive.drawnScene(1)).isNull();
        assertThat(defaultBgAdapter.mCreateCalls).isZero();
        assertThat(defaultBgAdapter.mBindCalls).isZero();
        mRoot.removeView(defaultStage);

        // Part B: Opted-in background under SEVERE thermal pressure -> 0 speculative binds & empty
        // speculative working range.
        final FakeThermalSource severeSource = new FakeThermalSource();
        severeSource.mStatus = ThermalGovernor.STATUS_SEVERE;
        final ThermalGovernor fgGovernor = new ThermalGovernor(severeSource);
        fgGovernor.update(1L);
        final ThermalGovernor bgGovernor = new ThermalGovernor(severeSource);
        bgGovernor.update(1L);

        final ParallaxView severeStage = new ParallaxView(mActivity);
        severeStage.setOptions(ONE_SCENE_START);
        final VerticalListView<Adapter> severeBg = new VerticalListView<Adapter>(mActivity);
        final VerticalListView<Adapter> severeFg = new VerticalListView<Adapter>(mActivity);
        host(severeFg).mFramePipeline.mTelemetry.installThermalGovernorForTest(fgGovernor);
        host(severeBg).mFramePipeline.mTelemetry.installThermalGovernorForTest(bgGovernor);
        severeBg.setItemPrefetchEnabled(true);
        severeBg.setItemViewCacheSize(4);

        final TrackingStagedAdapter severeBgAdapter =
                new TrackingStagedAdapter(10, VIEWPORT, VIEWPORT, false);
        severeBg.setAdapter(severeBgAdapter);
        severeFg.setAdapter(FixedRows.stable(10, VIEWPORT, VIEWPORT));
        severeStage.addView(severeBg);
        severeStage.addView(severeFg);
        mountAndLayout(severeStage, VIEWPORT, VIEWPORT);

        final RecordingRangeListener severeRangeListener = new RecordingRangeListener();
        final WorkingRangeSubscription severeSub =
                severeBg.observeWorkingRange(severeRangeListener);
        severeBgAdapter.resetCounters();

        dragVertical(severeFg, -80);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(severeBg.sceneLayout().mPassive.drawnScene(1)).isNull();
        assertThat(severeBgAdapter.mCreateCalls).isZero();
        assertThat(severeBgAdapter.mBindCalls).isZero();
        assertThat(severeRangeListener.mLastSnapshot).isNotNull();
        assertThat(severeRangeListener.mLastSnapshot.getDisplayFirst())
                .isEqualTo(WorkingRangeSnapshot.EMPTY_POSITION);
        assertThat(severeRangeListener.mLastSnapshot.getPreloadFirst())
                .isEqualTo(WorkingRangeSnapshot.EMPTY_POSITION);
        assertThat(severeRangeListener.mLastSnapshot.getLandingFirst())
                .isEqualTo(WorkingRangeSnapshot.EMPTY_POSITION);

        severeSub.close();
        mRoot.removeView(severeStage);
    }

    @Test
    public void
            parallaxView_passiveWorkingRange_separatesLandingAndStopsAtCircularWrapDiscontinuity() {
        // Part A: Fast settling fling with disjoint landing scene -> landing stays in landing
        // bounds and NEVER merges with sequential DISPLAY/PRELOAD.
        final ParallaxView stage = new ParallaxView(mActivity);
        stage.setOptions(ONE_SCENE_START);
        final VerticalListView<Adapter> background = new VerticalListView<Adapter>(mActivity);
        final VerticalListView<Adapter> foreground = new VerticalListView<Adapter>(mActivity);
        background.setItemPrefetchEnabled(true);
        background.setItemViewCacheSize(4);
        background.setAdapter(FixedRows.stable(20, VIEWPORT, VIEWPORT));
        foreground.setAdapter(FixedRows.stable(20, VIEWPORT, VIEWPORT));
        stage.addView(background);
        stage.addView(foreground);
        mountAndLayout(stage, VIEWPORT, VIEWPORT);

        final RecordingRangeListener bgListener = new RecordingRangeListener();
        final WorkingRangeSubscription bgSub = background.observeWorkingRange(bgListener);

        flingVertical(foreground.mInitializer, -8000f);
        foreground.advanceSettlingFrame(16_666_667L);
        assertThat(host(foreground).currentScrollState()).isEqualTo(ScrollState.settling);

        final WorkingRangeSnapshot flingSnap = bgListener.mLastSnapshot;
        assertThat(flingSnap).isNotNull();
        assertThat(flingSnap.getLandingFirst()).isGreaterThan(flingSnap.getVisibleLast());
        if (flingSnap.getPreloadFirst() >= 0) {
            assertThat(flingSnap.getPreloadLast()).isLessThan(flingSnap.getLandingFirst());
        }
        if (flingSnap.getDisplayFirst() >= 0) {
            assertThat(flingSnap.getDisplayLast() - flingSnap.getDisplayFirst())
                    .isLessThanOrEqualTo(2);
            assertThat(flingSnap.getDisplayLast()).isLessThan(flingSnap.getLandingFirst());
        }

        foreground.stopScroll();
        bgSub.close();
        mRoot.removeView(stage);

        // Part B: Circular Seam.WRAP background -> upcoming sequential scenes [9, 0, 1] must stop
        // at wrap discontinuity so PRELOAD is [9..9] (NEVER merged into [0..9]).
        final ParallaxView wrapStage = new ParallaxView(mActivity);
        wrapStage.setOptions(
                new ParallaxOptions.Builder()
                        .alignment(ParallaxOptions.Alignment.START)
                        .presentation(ParallaxOptions.Presentation.ONE_SCENE)
                        .seam(ParallaxOptions.Seam.WRAP)
                        .build());
        final CircularVerticalListView wrapBg = new CircularVerticalListView(mActivity);
        final CircularVerticalListView wrapFg = new CircularVerticalListView(mActivity);
        wrapBg.setAdapter(FixedRows.stable(10, VIEWPORT, VIEWPORT));
        wrapFg.setAdapter(FixedRows.stable(10, VIEWPORT, VIEWPORT));
        wrapStage.addView(wrapBg);
        wrapStage.addView(wrapFg);
        mountAndLayout(wrapStage, VIEWPORT, VIEWPORT);

        final RecordingRangeListener wrapListener = new RecordingRangeListener();
        final WorkingRangeSubscription wrapSub = wrapBg.observeWorkingRange(wrapListener);

        // Position foreground at scene 8 (upcoming sequential scenes are 9, 0, 1...).
        assertThat(wrapFg.scrollByPixels(8 * VIEWPORT)).isEqualTo(8 * VIEWPORT);
        dragVertical(wrapFg, -40);
        final WorkingRangeSnapshot beforeSeam = wrapListener.mLastSnapshot;
        assertThat(beforeSeam).isNotNull();
        assertThat(beforeSeam.getPreloadFirst()).isEqualTo(9);
        assertThat(beforeSeam.getPreloadLast()).isEqualTo(9);

        // Cross onto scene 9 -> upcoming sequential scenes are [0, 1, ...] (valid contiguous wrap).
        dragVertical(wrapFg, -VIEWPORT);
        final WorkingRangeSnapshot atSeam = wrapListener.mLastSnapshot;
        assertThat(atSeam).isNotNull();
        assertThat(atSeam.getDisplayFirst()).isEqualTo(0);
        assertThat(atSeam.getPreloadFirst()).isEqualTo(0);
        assertThat(atSeam.getPreloadLast()).isLessThan(9);

        wrapSub.close();
        mRoot.removeView(wrapStage);
    }

    @Test
    public void parallaxView_multiRowOneScene_startAlignmentBackward_prefetchesUpcomingOnly() {
        final ParallaxView stage = new ParallaxView(mActivity);
        stage.setOptions(ONE_SCENE_START);
        final TrackingStagedAdapter bgAdapter =
                new TrackingStagedAdapter(20, VIEWPORT, VIEWPORT, false);
        final VerticalListView<Adapter> background = new VerticalListView<Adapter>(mActivity);
        final VerticalListView<Adapter> foreground = new VerticalListView<Adapter>(mActivity);
        background.setItemPrefetchEnabled(true);
        background.setItemViewCacheSize(6);
        background.setAdapter(bgAdapter);
        foreground.setAdapter(FixedRows.stable(20, VIEWPORT, ROW_EXTENT));
        stage.addView(background);
        stage.addView(foreground);
        mountAndLayout(stage, VIEWPORT, VIEWPORT);

        // Position foreground so rows [5, 6, 7] fill the 300px viewport -> START projects scene 5.
        assertThat(foreground.scrollByPixels(5 * ROW_EXTENT)).isEqualTo(5 * ROW_EXTENT);
        assertThat(background.sceneLayout().mPassive.drawnScene(5)).isNotNull();

        final RecordingRangeListener bgListener = new RecordingRangeListener();
        final WorkingRangeSubscription bgSub = background.observeWorkingRange(bgListener);
        bgAdapter.resetCounters();

        // Drag backward (dir = -1): scene 4 must be first in DISPLAY/PRELOAD and prefetched, while
        // trailing visible foreground rows 6 and 7 must NOT appear in DISPLAY/PRELOAD or prefetch.
        dragVerticalDirected(foreground, 20);
        final WorkingRangeSnapshot backward = bgListener.mLastSnapshot;
        assertThat(backward).isNotNull();
        assertThat(backward.getScrollDirection()).isEqualTo(-1);
        assertThat(backward.getVisibleFirst()).isEqualTo(5);
        assertThat(backward.getVisibleLast()).isEqualTo(5);
        assertThat(backward.getDisplayLast()).isEqualTo(4);
        assertThat(backward.getDisplayFirst()).isLessThanOrEqualTo(4);
        assertThat(backward.getPreloadLast()).isEqualTo(4);

        shadowOf(Looper.getMainLooper()).idle();
        assertThat(bgAdapter.mBoundPositions).contains(4);
        assertThat(bgAdapter.mBoundPositions).doesNotContain(6);
        assertThat(bgAdapter.mBoundPositions).doesNotContain(7);

        bgSub.close();
        mRoot.removeView(stage);
    }

    @Test
    public void
            parallaxView_multiRowOneScene_centerAndEndAlignmentForward_excludesAlreadyPassedScenes() {
        // Part A: Alignment.CENTER + ONE_SCENE scrolling forward from [5, 6, 7] (active scene 6).
        // Upcoming scenes 7 and 8 must be targeted, while already-passed scene 5 is excluded.
        final ParallaxView centerStage = new ParallaxView(mActivity);
        centerStage.setOptions(
                new ParallaxOptions.Builder()
                        .alignment(ParallaxOptions.Alignment.CENTER)
                        .presentation(ParallaxOptions.Presentation.ONE_SCENE)
                        .build());
        final TrackingStagedAdapter centerBgAdapter =
                new TrackingStagedAdapter(20, VIEWPORT, VIEWPORT, false);
        final VerticalListView<Adapter> centerBg = new VerticalListView<Adapter>(mActivity);
        final VerticalListView<Adapter> centerFg = new VerticalListView<Adapter>(mActivity);
        centerBg.setItemPrefetchEnabled(true);
        centerBg.setItemViewCacheSize(6);
        centerBg.setAdapter(centerBgAdapter);
        centerFg.setAdapter(FixedRows.stable(20, VIEWPORT, ROW_EXTENT));
        centerStage.addView(centerBg);
        centerStage.addView(centerFg);
        mountAndLayout(centerStage, VIEWPORT, VIEWPORT);

        assertThat(centerFg.scrollByPixels(5 * ROW_EXTENT)).isEqualTo(5 * ROW_EXTENT);
        assertThat(centerBg.sceneLayout().mPassive.drawnScene(6)).isNotNull();

        final RecordingRangeListener centerListener = new RecordingRangeListener();
        final WorkingRangeSubscription centerSub = centerBg.observeWorkingRange(centerListener);
        centerBgAdapter.resetCounters();

        dragVerticalDirected(centerFg, -20);
        final WorkingRangeSnapshot centerSnap = centerListener.mLastSnapshot;
        assertThat(centerSnap).isNotNull();
        assertThat(centerSnap.getScrollDirection()).isEqualTo(1);
        assertThat(centerSnap.getVisibleFirst()).isEqualTo(6);
        assertThat(centerSnap.getDisplayFirst()).isEqualTo(7);
        assertThat(centerSnap.getPreloadFirst()).isEqualTo(7);
        assertThat(centerSnap.getPreloadLast()).isGreaterThanOrEqualTo(8);

        shadowOf(Looper.getMainLooper()).idle();
        assertThat(centerBgAdapter.mBoundPositions).contains(7, 8);
        assertThat(centerBgAdapter.mBoundPositions).doesNotContain(5);

        centerSub.close();
        mRoot.removeView(centerStage);

        // Part B: Alignment.END + ONE_SCENE scrolling forward from [5, 6, 7] (active scene 7).
        // Upcoming scene 8 must be first in DISPLAY/PRELOAD and prefetched, while already-passed
        // scenes 5 and 6 are excluded.
        final ParallaxView endStage = new ParallaxView(mActivity);
        endStage.setOptions(
                new ParallaxOptions.Builder()
                        .alignment(ParallaxOptions.Alignment.END)
                        .presentation(ParallaxOptions.Presentation.ONE_SCENE)
                        .build());
        final TrackingStagedAdapter endBgAdapter =
                new TrackingStagedAdapter(20, VIEWPORT, VIEWPORT, false);
        final VerticalListView<Adapter> endBg = new VerticalListView<Adapter>(mActivity);
        final VerticalListView<Adapter> endFg = new VerticalListView<Adapter>(mActivity);
        endBg.setItemPrefetchEnabled(true);
        endBg.setItemViewCacheSize(6);
        endBg.setAdapter(endBgAdapter);
        endFg.setAdapter(FixedRows.stable(20, VIEWPORT, ROW_EXTENT));
        endStage.addView(endBg);
        endStage.addView(endFg);
        mountAndLayout(endStage, VIEWPORT, VIEWPORT);

        assertThat(endFg.scrollByPixels(5 * ROW_EXTENT)).isEqualTo(5 * ROW_EXTENT);
        assertThat(endBg.sceneLayout().mPassive.drawnScene(7)).isNotNull();

        final RecordingRangeListener endListener = new RecordingRangeListener();
        final WorkingRangeSubscription endSub = endBg.observeWorkingRange(endListener);
        endBgAdapter.resetCounters();

        dragVerticalDirected(endFg, -20);
        final WorkingRangeSnapshot endSnap = endListener.mLastSnapshot;
        assertThat(endSnap).isNotNull();
        assertThat(endSnap.getScrollDirection()).isEqualTo(1);
        assertThat(endSnap.getVisibleFirst()).isEqualTo(7);
        assertThat(endSnap.getDisplayFirst()).isEqualTo(8);
        assertThat(endSnap.getPreloadFirst()).isEqualTo(8);

        shadowOf(Looper.getMainLooper()).idle();
        assertThat(endBgAdapter.mBoundPositions).contains(8);
        assertThat(endBgAdapter.mBoundPositions).doesNotContain(5);
        assertThat(endBgAdapter.mBoundPositions).doesNotContain(6);

        endSub.close();
        mRoot.removeView(endStage);
    }

    @Test
    public void
            parallaxView_gridPatternForegroundWithPinnedStickyHeading_excludesStickySceneZero() {
        final ParallaxView stage = new ParallaxView(mActivity);
        stage.setOptions(ONE_SCENE_START);
        final FixedRows sectionItems = FixedRows.stable(26, VIEWPORT / 2, ROW_EXTENT);
        final SectionAdapter sections = new SectionAdapter(1, true);
        sections.insertSection(0, sectionItems);

        final GridPatternView<Adapter> foreground = new GridPatternView<>(mActivity);
        foreground.setSectionLayoutLookup(child -> SectionLayout.grid(2).withPinnedHeader(60));
        foreground.setAdapter(sections);

        final TrackingStagedAdapter bgAdapter =
                new TrackingStagedAdapter(14, VIEWPORT, VIEWPORT, false);
        final VerticalListView<Adapter> background = new VerticalListView<Adapter>(mActivity);
        background.setItemPrefetchEnabled(true);
        background.setItemViewCacheSize(6);
        background.setAdapter(bgAdapter);

        stage.addView(background);
        stage.addView(foreground);
        mountAndLayout(stage, VIEWPORT, VIEWPORT);

        // Scroll past cell 0 so the sticky heading at position 0 is pinned while in-flow cells are
        // well down the list.
        assertThat(foreground.scrollByPixels(700)).isPositive();
        assertThat(host(foreground).sceneLayout().getPinnedHeading()).isNotNull();

        final RecordingRangeListener bgListener = new RecordingRangeListener();
        final WorkingRangeSubscription bgSub = background.observeWorkingRange(bgListener);
        final int activeScene = bgListener.mLastSnapshot.getVisibleFirst();
        assertThat(activeScene).isGreaterThanOrEqualTo(3);

        // Forward drag: upcoming scenes must be strictly > activeScene (never sticky scene 0 or
        // scrolled-past scenes).
        bgAdapter.resetCounters();
        dragVerticalDirected(foreground, -20);
        final WorkingRangeSnapshot fwd = bgListener.mLastSnapshot;
        assertThat(fwd.getScrollDirection()).isEqualTo(1);
        assertThat(fwd.getDisplayFirst()).isGreaterThan(activeScene);
        assertThat(fwd.getPreloadFirst()).isGreaterThan(activeScene);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(bgAdapter.mBoundPositions).contains(activeScene + 1);
        assertThat(bgAdapter.mBoundPositions).doesNotContain(0);
        for (final int boundPos : bgAdapter.mBoundPositions) {
            assertThat(boundPos).isGreaterThan(activeScene);
        }

        // Backward drag: upcoming scenes must be strictly < activeScene and must NOT jump to
        // pinned sticky scene 0.
        bgAdapter.resetCounters();
        dragVerticalDirected(foreground, 20);
        final WorkingRangeSnapshot rev = bgListener.mLastSnapshot;
        assertThat(rev.getScrollDirection()).isEqualTo(-1);
        assertThat(rev.getDisplayLast()).isLessThan(activeScene);
        assertThat(rev.getPreloadLast()).isLessThan(activeScene);
        assertThat(rev.getDisplayFirst()).isGreaterThan(0);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(bgAdapter.mBoundPositions).contains(activeScene - 1);
        assertThat(bgAdapter.mBoundPositions).doesNotContain(0);

        bgSub.close();
        mRoot.removeView(stage);
    }
}
