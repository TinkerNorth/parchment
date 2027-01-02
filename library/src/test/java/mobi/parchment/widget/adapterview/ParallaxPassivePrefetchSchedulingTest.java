// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;
import android.widget.Adapter;
import mobi.parchment.widget.adapterview.SharedTestAdapters.FixedRows;
import mobi.parchment.widget.adapterview.SharedTestViews.VerticalListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "mdpi")
public final class ParallaxPassivePrefetchSchedulingTest extends WorkingRangePrefetchTestSupport {

    @Test
    public void parallaxViewPredictsTheNextCutWhileTheCurrentSceneIsStillPanning() {
        final ParallaxView stage = new ParallaxView(mActivity);
        stage.setOptions(ONE_SCENE_START);
        final VerticalListView<Adapter> foreground = new VerticalListView<Adapter>(mActivity);
        final VerticalListView<Adapter> background = new VerticalListView<Adapter>(mActivity);
        final TrackingStagedAdapter rows = new TrackingStagedAdapter(3, VIEWPORT, VIEWPORT, false);
        background.setItemViewCacheSize(2);
        background.setItemPrefetchEnabled(true);
        background.setItemPrefetchCount(1);
        background.setAdapter(rows);
        foreground.setAdapter(FixedRows.stable(3, VIEWPORT, 2 * VIEWPORT));
        stage.addView(background);
        stage.addView(foreground);
        mountAndLayout(stage, VIEWPORT, VIEWPORT);
        assertThat(foreground.sceneLayout().mPassive.sceneGeometry().extent(1))
                .isEqualTo(2 * VIEWPORT);
        rows.resetCounters();
        dragVerticalDirected(foreground, -260);
        assertThat(foreground.getChildAt(0).getTop()).isBetween(-299, -225);
        assertThat(background.sceneLayout().mPassive.drawnScene(0)).isNotNull();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(rows.mBoundPositions).containsExactly(1);
        rows.resetCounters();
        assertThat(foreground.scrollByPixels(220)).isEqualTo(220);
        assertThat(background.sceneLayout().mPassive.drawnScene(1)).isNotNull();
        assertThat(rows.mBindCalls).isZero();
        mRoot.removeView(stage);
    }

    @Test
    public void parallaxView_slowDragAndReversal_capsPassivePrefetchAndPreservesReversalCache() {
        // 1) STRIP presentation with default cache size 2 and prefetchCount 1.
        final ParallaxView stripStage = new ParallaxView(mActivity);
        stripStage.setOptions(
                new ParallaxOptions.Builder()
                        .alignment(ParallaxOptions.Alignment.START)
                        .presentation(ParallaxOptions.Presentation.STRIP)
                        .build());
        final TrackingStagedAdapter stripBgAdapter =
                new TrackingStagedAdapter(20, VIEWPORT, 96, false);
        final VerticalListView<Adapter> stripBg = new VerticalListView<Adapter>(mActivity);
        final VerticalListView<Adapter> stripFg = new VerticalListView<Adapter>(mActivity);
        stripBg.setItemViewCacheSize(2);
        stripBg.setItemPrefetchEnabled(true);
        stripBg.setItemPrefetchCount(1);
        stripBg.setAdapter(stripBgAdapter);
        stripFg.setAdapter(FixedRows.stable(40, VIEWPORT, ROW_EXTENT));
        stripStage.addView(stripBg);
        stripStage.addView(stripFg);
        mountAndLayout(stripStage, VIEWPORT, VIEWPORT);

        stripBgAdapter.resetCounters();
        for (int step = 0; step < 12; step++) {
            dragVerticalDirected(stripFg, -8);
            shadowOf(Looper.getMainLooper()).idle();
        }
        final int fwdBinds = stripBgAdapter.mBindCalls;
        for (int step = 0; step < 12; step++) {
            dragVerticalDirected(stripFg, 8);
            shadowOf(Looper.getMainLooper()).idle();
        }
        // Slow 96px forward + 96px reverse must not thrash or evict the trailing reversal scene.
        assertThat(fwdBinds).isLessThanOrEqualTo(2);
        assertThat(stripBgAdapter.mBindCalls - fwdBinds).isLessThanOrEqualTo(1);
        mRoot.removeView(stripStage);

        // 2) ONE_SCENE presentation with default cache size 2 and prefetchCount 1.
        final ParallaxView oneStage = new ParallaxView(mActivity);
        oneStage.setOptions(ONE_SCENE_START);
        final TrackingStagedAdapter oneBgAdapter =
                new TrackingStagedAdapter(20, VIEWPORT, VIEWPORT, false);
        final VerticalListView<Adapter> oneBg = new VerticalListView<Adapter>(mActivity);
        final VerticalListView<Adapter> oneFg = new VerticalListView<Adapter>(mActivity);
        oneBg.setItemViewCacheSize(2);
        oneBg.setItemPrefetchEnabled(true);
        oneBg.setItemPrefetchCount(1);
        oneBg.setAdapter(oneBgAdapter);
        oneFg.setAdapter(FixedRows.stable(40, VIEWPORT, ROW_EXTENT));
        oneStage.addView(oneBg);
        oneStage.addView(oneFg);
        mountAndLayout(oneStage, VIEWPORT, VIEWPORT);

        // Move past scene 0 into scene 1 so scene 0 rests in bg mBound.
        assertThat(oneFg.scrollByPixels(ROW_EXTENT)).isEqualTo(ROW_EXTENT);
        shadowOf(Looper.getMainLooper()).idle();
        oneBgAdapter.resetCounters();

        // Small non-imminent forward drag (8px) must not eagerly bind distant scenes or evict 0.
        dragVerticalDirected(oneFg, -8);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(oneBgAdapter.mBoundPositions).isEmpty();

        // Reverse back into scene 0 -> zero binds (preserved in mBound).
        assertThat(oneFg.scrollByPixels(-ROW_EXTENT)).isEqualTo(-ROW_EXTENT);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(oneBgAdapter.mBoundPositions).isEmpty();
        mRoot.removeView(oneStage);
    }

    @Test
    public void
            parallaxView_settlingPassivePrefetch_alreadyCachedUpcomingScenesNotEvictedByFurtherScene() {
        final ParallaxView stage = new ParallaxView(mActivity);
        stage.setOptions(ONE_SCENE_START);
        final TrackingStagedAdapter bgAdapter =
                new TrackingStagedAdapter(20, VIEWPORT, VIEWPORT, false);
        final VerticalListView<Adapter> bg = new VerticalListView<Adapter>(mActivity);
        final VerticalListView<Adapter> fg = new VerticalListView<Adapter>(mActivity);
        bg.setItemViewCacheSize(2);
        bg.setItemPrefetchEnabled(true);
        bg.setItemPrefetchCount(1);
        bg.setAdapter(bgAdapter);
        fg.setAdapter(FixedRows.stable(20, VIEWPORT, VIEWPORT));
        stage.addView(bg);
        stage.addView(fg);
        mountAndLayout(stage, VIEWPORT, VIEWPORT);

        final LayoutManager<?> bgLayout = host(bg).sceneLayout();
        final AdapterViewManager bgRecycler = bgLayout.getAdapterViewManager();
        // Pre-populate mBound (capacity 2) with already-cached upcoming scenes 2 and 3.
        assertThat(bgRecycler.prefetch(bg, 2, 0, 0, Long.MAX_VALUE)).isTrue();
        assertThat(bgRecycler.prefetch(bg, 3, 0, 0, Long.MAX_VALUE)).isTrue();
        bgAdapter.resetCounters();

        // Settling passive prefetch announces [2, 3, 4] as imminent; considering scene 4 must NOT
        // evict already-cached earlier upcoming scene 2 or 3.
        bgLayout.mPrefetch.setPassivePrefetchScenes(new int[] {2, 3, 4}, 3, 3);
        bgLayout.mPrefetch.prefetchAdjacent(0, Long.MAX_VALUE);

        assertThat(bgRecycler.hasBoundCached(2)).isTrue();
        assertThat(bgRecycler.hasBoundCached(3)).isTrue();
        assertThat(bgRecycler.hasBoundCached(4)).isFalse();
        assertThat(bgAdapter.mBoundPositions).isEmpty();
        mRoot.removeView(stage);
    }

    @Test
    public void parallaxView_pendingPassivePreparedJob_drainsWhenDragSlowsWithoutLooping() {
        final Clock clock = new Clock();
        final ParallaxView stage = new ParallaxView(mActivity);
        stage.setOptions(ONE_SCENE_START);
        final TimedListView bg = new TimedListView(mActivity, clock);
        final VerticalListView<Adapter> fg = new VerticalListView<Adapter>(mActivity);
        final TimedStagedAdapter bgAdapter =
                new TimedStagedAdapter(
                        20, VIEWPORT, VIEWPORT, clock, 1_000_000L, 1_000_000L, 1_000_000L);
        bg.setItemViewCacheSize(2);
        bg.setItemPrefetchEnabled(true);
        bg.setItemPrefetchCount(1);
        bg.setAdapter(bgAdapter);
        fg.setAdapter(FixedRows.stable(20, VIEWPORT, VIEWPORT));
        stage.addView(bg);
        stage.addView(fg);
        mountAndLayout(stage, VIEWPORT, VIEWPORT);

        final LayoutManager<?> bgLayout = host(bg).sceneLayout();
        final AdapterViewManager bgRecycler = bgLayout.getAdapterViewManager();
        bgAdapter.resetCounters();

        // Start a staged PreparedRowJob for imminent scene 1 with a tight deadline so it pauses
        // mid-preparation (after create/bind, before measure completes).
        bgLayout.mPrefetch.setPassivePrefetchScenes(new int[] {1}, 1, 1);
        bgLayout.mPrefetch.prefetchAdjacent(0, clock.mNow + 1_500_000L);
        assertThat(bgRecycler.hasPendingPreparedJob(false)).isTrue();
        assertThat(bgRecycler.hasBoundCached(1)).isFalse();

        // Drag slows so scene 1 is no longer imminent (imminentCount = 0) with boundCapacity == 2:
        // shouldSchedulePrefetch() must stay true to drain the pending job, prefetchAdjacent() must
        // finish draining it into mBound, and subsequent shouldSchedulePrefetch() must be false.
        bgLayout.mPrefetch.setPassivePrefetchScenes(new int[] {1}, 1, 0);
        assertThat(bgLayout.mPrefetch.shouldSchedulePrefetch(0)).isTrue();
        bgLayout.mPrefetch.prefetchAdjacent(0, clock.mNow + 10_000_000L);
        assertThat(bgRecycler.hasPendingPreparedJob(false)).isFalse();
        assertThat(bgRecycler.hasBoundCached(1)).isTrue();
        assertThat(bgLayout.mPrefetch.shouldSchedulePrefetch(0)).isFalse();
        mRoot.removeView(stage);
    }

    @Test
    public void
            parallaxView_pendingPassiveS2Job_cancelledWhenPromotingWouldEvictEarlierUpcomingOrReversalOrCached() {
        final Clock clock = new Clock();
        clock.mNow = 100_000_000_000L;
        final ParallaxView stage = new ParallaxView(mActivity);
        stage.setOptions(ONE_SCENE_START);
        final TimedListView bg = new TimedListView(mActivity, clock);
        final VerticalListView<Adapter> fg = new VerticalListView<Adapter>(mActivity);
        final TimedStagedAdapter bgAdapter =
                new TimedStagedAdapter(
                        20, VIEWPORT, VIEWPORT, clock, 1_000_000L, 1_000_000L, 1_000_000L);
        bg.setItemViewCacheSize(3);
        bg.setItemPrefetchEnabled(true);
        bg.setItemPrefetchCount(1);
        bg.setAdapter(bgAdapter);
        fg.setAdapter(FixedRows.stable(20, VIEWPORT, VIEWPORT));
        stage.addView(bg);
        stage.addView(fg);
        mountAndLayout(stage, VIEWPORT, VIEWPORT);

        final LayoutManager<?> bgLayout = host(bg).sceneLayout();
        final AdapterViewManager bgRecycler = bgLayout.getAdapterViewManager();

        // Case 1: Pending STAGE_S2_DONE job for scene 4 must be cancelled rather than evicting
        // earlier already-cached upcoming scenes [2, 3] when scenes = [2, 3, 4].
        assertThat(bgRecycler.prefetch(bg, 2, 0, 0, Long.MAX_VALUE)).isTrue();
        assertThat(bgRecycler.prefetch(bg, 3, 0, 0, Long.MAX_VALUE)).isTrue();
        bgLayout.mPrefetch.setPassivePrefetchScenes(new int[] {4}, 1, 1);
        bgLayout.mPrefetch.prefetchAdjacent(0, clock.mNow + 2_500_000L);
        bg.setItemViewCacheSize(2);
        assertThat(bgRecycler.hasBoundCached(2)).isTrue();
        assertThat(bgRecycler.hasBoundCached(3)).isTrue();
        assertThat(bgRecycler.nextPendingMeasurePosition()).isEqualTo(4);
        bgLayout.mPrefetch.setPassivePrefetchScenes(new int[] {2, 3, 4}, 3, 3);
        bgLayout.mPrefetch.prefetchAdjacent(0, clock.mNow + 10_000_000L);
        assertThat(bgRecycler.hasBoundCached(2)).isTrue();
        assertThat(bgRecycler.hasBoundCached(3)).isTrue();
        assertThat(bgRecycler.hasBoundCached(4)).isFalse();
        assertThat(bgRecycler.hasPendingPreparedJob(false)).isFalse();

        // Case 2: Pending STAGE_S2_DONE job for scene 5 when mBound is full of non-prefetched
        // reversal entries and drag slows (imminentCount = 0) must cancel without evicting.
        bg.setItemViewCacheSize(3);
        bgRecycler.clearRecycledViews();
        bg.setItemPrefetchEnabled(false);
        assertThat(fg.scrollByPixels(VIEWPORT)).isPositive();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(fg.scrollByPixels(VIEWPORT)).isPositive();
        shadowOf(Looper.getMainLooper()).idle();
        bg.setItemPrefetchEnabled(true);
        bgLayout.mPrefetch.setPassivePrefetchScenes(new int[] {5}, 1, 1);
        bgLayout.mPrefetch.prefetchAdjacent(0, clock.mNow + 2_500_000L);
        bg.setItemViewCacheSize(2);
        assertThat(bgRecycler.hasBoundCached(0)).isTrue();
        assertThat(bgRecycler.hasBoundCached(1)).isTrue();
        assertThat(bgRecycler.wouldEvictNonPrefetchedOnPrefetch()).isTrue();
        assertThat(bgRecycler.nextPendingMeasurePosition()).isEqualTo(5);
        bgLayout.mPrefetch.setPassivePrefetchScenes(new int[] {5}, 1, 0);
        bgLayout.mPrefetch.prefetchAdjacent(0, clock.mNow + 10_000_000L);
        assertThat(bgRecycler.hasBoundCached(0)).isTrue();
        assertThat(bgRecycler.hasBoundCached(1)).isTrue();
        assertThat(bgRecycler.hasBoundCached(5)).isFalse();
        assertThat(bgRecycler.hasPendingPreparedJob(false)).isFalse();
        assertThat(bgLayout.mPrefetch.shouldSchedulePrefetch(0)).isFalse();

        // Case 3: Stale non-S3 job on a currently drawn position that then recycles into mBound
        // must be cancelled cleanly without looping shouldSchedulePrefetch or evicting it.
        bg.setItemViewCacheSize(3);
        bgRecycler.clearRecycledViews();
        assertThat(bgLayout.getViewForPosition(2)).isNotNull();
        bgRecycler.prefetch(bg, 2, 0, 0, clock.mNow + 1_500_000L);
        assertThat(bgRecycler.nextPendingPreparedPosition(false)).isEqualTo(2);
        dragVerticalDirected(fg, -VIEWPORT);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(bgRecycler.hasBoundCached(2)).isTrue();
        assertThat(bgRecycler.nextPendingPreparedPosition(false)).isEqualTo(2);
        bg.setItemViewCacheSize(2);
        bgLayout.mPrefetch.setPassivePrefetchScenes(new int[] {2}, 1, 0);
        assertThat(bgLayout.mPrefetch.shouldSchedulePrefetch(0)).isTrue();
        bgLayout.mPrefetch.prefetchAdjacent(0, clock.mNow + 10_000_000L);
        assertThat(bgRecycler.hasBoundCached(2)).isTrue();
        assertThat(bgRecycler.hasPendingPreparedJob(false)).isFalse();
        assertThat(bgLayout.mPrefetch.shouldSchedulePrefetch(0)).isFalse();
        mRoot.removeView(stage);
    }
}
