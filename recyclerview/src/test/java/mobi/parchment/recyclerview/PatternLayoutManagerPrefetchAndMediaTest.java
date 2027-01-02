// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview;

import static mobi.parchment.recyclerview.PatternLayoutTestFixture.ItemState;
import static mobi.parchment.recyclerview.PatternLayoutTestFixture.MediaRows;
import static mobi.parchment.recyclerview.PatternLayoutTestFixture.Registry;
import static mobi.parchment.recyclerview.PatternLayoutTestFixture.manager;
import static org.assertj.core.api.Assertions.assertThat;

import android.content.pm.ApplicationInfo;
import android.os.Parcelable;
import android.view.View;
import android.widget.FrameLayout;
import androidx.recyclerview.widget.RecyclerView;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import mobi.parchment.widget.adapterview.MediaForecastSubscription;
import mobi.parchment.widget.adapterview.MediaTarget;
import mobi.parchment.widget.adapterview.OnUpcomingMediaListener;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
import mobi.parchment.widget.adapterview.gridpatternview.RecyclerUpcomingMedia;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowLooper;

@RunWith(RobolectricTestRunner.class)
public final class PatternLayoutManagerPrefetchAndMediaTest {
    private final PatternLayoutTestFixture mF = new PatternLayoutTestFixture();

    @Test
    public void
            upcomingMediaUsesBothNearestMosaicTilesAndReplacesItsRequestsOnReversalResizeAndClose() {
        final MediaRows rows = new MediaRows();
        mF.mLayout = manager(false);
        mF.mount(false, rows);
        mF.mView.setLayoutParams(new FrameLayout.LayoutParams(212, 112));
        ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
        final ForecastEvents events = new ForecastEvents();
        final int binds = rows.binds();
        final MediaForecastSubscription observation =
                RecyclerUpcomingMedia.observe(mF.mView, events);
        ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
        assertThat(rows.binds()).isEqualTo(binds);
        assertThat(events.mLive).hasSize(2);
        final MediaTarget first = events.mLive.get(0);
        assertThat(first.getPosition()).isEqualTo(3);
        assertThat(first.getItemId()).isEqualTo(Long.MIN_VALUE + 3);
        assertThat(first.getWidthPixels()).isEqualTo(48);
        assertThat(first.getHeightPixels()).isEqualTo(48);
        mF.mView.scrollBy(140, 0);
        ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
        assertThat(mF.mLayout.findViewByPosition(3).getWidth()).isEqualTo(first.getWidthPixels());
        assertThat(events.mCancelled).contains(first);
        mF.mView.scrollBy(-1, 0);
        ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
        assertThat(events.mLive).isNotEmpty();
        final MediaTarget backwards = events.mLive.get(0);
        assertThat(backwards.getPosition()).isLessThan(3);
        mF.mView.setLayoutParams(new FrameLayout.LayoutParams(212, 140));
        ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
        assertThat(events.mCancelled).contains(backwards);
        observation.close();
        assertThat(events.mLive).isEmpty();
    }

    @Test
    public void closingAForecastTwiceRemovesOnlyItsListenerAndCancelsQueuedWork() {
        final List<RecyclerView.OnScrollListener> added = new ArrayList<>();
        final List<RecyclerView.OnScrollListener> removed = new ArrayList<>();
        final RecyclerView host =
                new RecyclerView(mF.mActivity) {
                    @Override
                    public void addOnScrollListener(final OnScrollListener listener) {
                        added.add(listener);
                        super.addOnScrollListener(listener);
                    }

                    @Override
                    public void removeOnScrollListener(final OnScrollListener listener) {
                        removed.add(listener);
                        super.removeOnScrollListener(listener);
                    }
                };
        host.setPadding(5, 3, 7, 9);
        host.setLayoutManager(manager(false));
        host.setAdapter(new MediaRows());
        mF.mActivity.setContentView(host, new FrameLayout.LayoutParams(212, 112));
        final ForecastEvents first = new ForecastEvents();
        final ForecastEvents second = new ForecastEvents();
        final MediaForecastSubscription one = RecyclerUpcomingMedia.observe(host, first);
        final MediaForecastSubscription two = RecyclerUpcomingMedia.observe(host, second);
        try {
            ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
            assertThat(added).hasSize(2);
            assertThat(first.mLive).hasSize(2);
            assertThat(second.mLive).hasSize(2);
            final List<MediaTarget> pending = new ArrayList<>(first.mLive);
            host.scrollBy(140, 0);
            one.close();
            one.close();
            ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
            assertThat(second.mCancelled).isNotEmpty();
            // Reverse toward the now unbound first group. Only the second subscription should
            // issue new requests.
            host.scrollBy(-1, 0);
            ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
            assertThat(second.mLive).isNotEmpty();
            assertThat(second.mLive.get(0).getPosition()).isLessThan(pending.get(0).getPosition());
            assertThat(removed).containsExactly(added.get(0));
            assertThat(first.mLive).isEmpty();
            assertThat(first.mCancelled).containsExactlyInAnyOrderElementsOf(pending);
        } finally {
            one.close();
            two.close();
        }
        assertThat(removed).containsExactlyElementsOf(added);
        assertThat(second.mLive).isEmpty();
    }

    @Test
    public void aReversedRecyclerForecastsTheFirstUnboundTilesBeforeAnyMotion() {
        mF.mLayout = manager(false);
        mF.mLayout.setReverseLayout(true);
        verifyMediaEntry(-1);
    }

    @Test
    public void aLogicalRtlRecyclerForecastsInReadingOrderWithEitherReversalSetting() {
        mF.mActivity.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        mF.mView.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        for (final boolean reverse : new boolean[] {false, true}) {
            mF.mLayout = manager(false);
            mF.mLayout.setUseLogicalDirection(true);
            mF.mLayout.setReverseLayout(reverse);
            verifyMediaEntry(reverse ? 1 : -1);
        }
    }

    @Test
    public void prefetchRegistersOnlyTheAdjacentPairAtItsPaddedPixelDistance() {
        mF.setup(false);
        final Registry registry = new Registry();
        final ItemState state = new ItemState(mF.mRows.mCount);
        final int binds = mF.mRows.mBinds;
        mF.mLayout.collectAdjacentPrefetchPositions(3, 0, state, registry);
        assertThat(registry.mPositions).containsExactly(3, 4);
        assertThat(registry.mDistances).containsExactly(60, 60);
        assertThat(mF.mRows.mBinds).isEqualTo(binds);
        assertThat(mF.mView.getChildCount()).isEqualTo(3);
        mF.mView.scrollBy(130, 0);
        registry.clear();
        mF.mLayout.collectAdjacentPrefetchPositions(-3, 0, state, registry);
        assertThat(registry.mPositions).containsExactly(0, 1);
        assertThat(registry.mDistances).containsExactly(82, 82);
    }

    @Test
    public void verticalPrefetchStopsAtPartialGroupsAndSkipsStaleAndIdleRequests() {
        mF.mRows.mCount = 4;
        mF.setup(true);
        final Registry registry = new Registry();
        final ItemState state = new ItemState(mF.mRows.mCount);
        mF.mLayout.collectAdjacentPrefetchPositions(3, 0, state, registry);
        mF.mLayout.collectAdjacentPrefetchPositions(0, -3, state, registry);
        mF.mLayout.collectAdjacentPrefetchPositions(0, 3, new ItemState(6), registry);
        state.mPreLayout = true;
        mF.mLayout.collectAdjacentPrefetchPositions(0, 3, state, registry);
        assertThat(registry.mPositions).isEmpty();
        state.mPreLayout = false;
        mF.mLayout.collectInitialPrefetchPositions(6, new Registry());
        mF.mLayout.collectAdjacentPrefetchPositions(0, 3, state, registry);
        assertThat(registry.mPositions).containsExactly(3);
        assertThat(registry.mDistances).containsExactly(60);
        registry.clear();
        mF.mView.scrollToPosition(3);
        mF.mLayout.collectAdjacentPrefetchPositions(0, 3, state, registry);
        mF.layout(true);
        mF.mLayout.collectAdjacentPrefetchPositions(0, 3, state, registry);
        assertThat(registry.mPositions).isEmpty();
    }

    @Test
    public void nestedInitialPrefetchUsesTheFirstSpatialColumnAndClampsAPendingTarget() {
        final List<GridPatternItemDefinition> tiles =
                Arrays.asList(
                        new GridPatternItemDefinition(0, 8, 2, 1),
                        new GridPatternItemDefinition(0, 0, 1, 1),
                        new GridPatternItemDefinition(1, 0, 1, 1));
        mF.mLayout =
                new PatternLayoutManager(
                        RecyclerView.HORIZONTAL,
                        4,
                        1f,
                        Collections.singletonList(new GridPatternGroupDefinition(false, tiles)));
        final Registry registry = new Registry();
        mF.mLayout.collectInitialPrefetchPositions(0, registry);
        assertThat(registry.mPositions).isEmpty();
        mF.mLayout.collectInitialPrefetchPositions(9, registry);
        assertThat(registry.mPositions).containsExactly(1, 2);
        assertThat(registry.mDistances).containsExactly(0, 0);
        registry.clear();
        mF.mLayout.scrollToPosition(100);
        mF.mLayout.collectInitialPrefetchPositions(8, registry);
        assertThat(registry.mPositions).containsExactly(7);
        assertThat(mF.mRows.mBinds).isZero();
    }

    @Test
    public void androidXNestedPrefetchReusesTwoSharedPoolHoldersAndRespectsDisable()
            throws ReflectiveOperationException {
        final RecyclerView.RecycledViewPool pool = new RecyclerView.RecycledViewPool();
        final RecyclerView sibling = new RecyclerView(mF.mActivity);
        sibling.setRecycledViewPool(pool);
        sibling.setAdapter(mF.mRows);
        pool.putRecycledView(mF.mRows.createViewHolder(sibling, 0));
        pool.putRecycledView(mF.mRows.createViewHolder(sibling, 0));
        mF.mLayout = manager(false);
        mF.mView.setRecycledViewPool(pool);
        mF.mView.setLayoutManager(mF.mLayout);
        mF.mView.setAdapter(mF.mRows);
        assertThat(mF.mRows.mBinds).isZero();
        mF.mLayout.setItemPrefetchEnabled(false);
        nestedPrefetch(mF.mView);
        assertThat(pool.getRecycledViewCount(0)).isEqualTo(2);
        assertThat(mF.mRows.mBinds).isZero();
        mF.mLayout.setItemPrefetchEnabled(true);
        nestedPrefetch(mF.mView);
        assertThat(mF.mView.getChildCount()).isZero();
        assertThat(pool.getRecycledViewCount(0)).isZero();
        assertThat(mF.mRows.mBinds).isEqualTo(2);
        assertThat(mF.mRows.mCreates).isEqualTo(2);
        mF.mView.setPadding(5, 3, 7, 9);
        mF.layout(false);
        assertThat(mF.mRows.mBinds).isEqualTo(3);
        assertThat(mF.mView.getChildCount()).isEqualTo(3);
    }

    @Test
    public void restoringADeepPanoramaPrefetchesTheTileAtTheSavedWindow() {
        final List<GridPatternItemDefinition> tiles = new ArrayList<>();
        for (int index = 0; index < 100; index++) {
            tiles.add(new GridPatternItemDefinition(0, index, 1, 1));
        }
        final List<GridPatternGroupDefinition> groups =
                Collections.singletonList(new GridPatternGroupDefinition(false, tiles));
        mF.mLayout = new PatternLayoutManager(RecyclerView.HORIZONTAL, 0, 1f, groups);
        mF.mount(false);
        mF.mView.scrollToPosition(950);
        mF.layout(false);
        final Parcelable saved = mF.mLayout.onSaveInstanceState();
        final PatternLayoutManager restored =
                new PatternLayoutManager(RecyclerView.HORIZONTAL, 0, 1f, groups);
        restored.onRestoreInstanceState(saved);
        final Registry registry = new Registry();
        restored.collectInitialPrefetchPositions(mF.mRows.mCount, registry);
        assertThat(registry.mPositions).containsExactly(950);
        registry.clear();
        restored.collectInitialPrefetchPositions(600, registry);
        assertThat(registry.mPositions).containsExactly(599);
    }

    private void verifyMediaEntry(final int forward) {
        final MediaRows rows = new MediaRows();
        mF.mount(false, rows);
        mF.mView.setLayoutParams(new FrameLayout.LayoutParams(212, 112));
        ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
        final ForecastEvents events = new ForecastEvents();
        final MediaForecastSubscription observation =
                RecyclerUpcomingMedia.observe(mF.mView, events);
        try {
            ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
            assertThat(events.mLive).hasSize(2);
            final MediaTarget first = events.mLive.get(0);
            assertThat(mF.mLayout.findViewByPosition(first.getPosition())).isNull();
            mF.mView.scrollBy(140 * forward, 0);
            ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
            final View arrived = mF.mLayout.findViewByPosition(first.getPosition());
            assertThat(arrived).isNotNull();
            assertThat(mF.mView.getChildViewHolder(arrived).getItemId())
                    .isEqualTo(first.getItemId());
            assertThat(arrived.getWidth()).isEqualTo(first.getWidthPixels());
            assertThat(events.mCancelled).contains(first);
            mF.mView.scrollBy(-forward, 0);
            ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
            assertThat(events.mLive).isNotEmpty();
            assertThat(events.mLive.get(0).getPosition()).isLessThan(first.getPosition());
        } finally {
            observation.close();
        }
    }

    private static void nestedPrefetch(final RecyclerView inner)
            throws ReflectiveOperationException {
        final Class<?> gapWorker = Class.forName("androidx.recyclerview.widget.GapWorker");
        final Constructor<?> constructor = gapWorker.getDeclaredConstructor();
        constructor.setAccessible(true);
        final Method prefetch =
                gapWorker.getDeclaredMethod(
                        "prefetchInnerRecyclerViewWithDeadline", RecyclerView.class, long.class);
        prefetch.setAccessible(true);
        prefetch.invoke(constructor.newInstance(), inner, Long.MAX_VALUE);
    }

    private static final class ForecastEvents implements OnUpcomingMediaListener {
        private final List<MediaTarget> mLive = new ArrayList<>();
        private final List<MediaTarget> mCancelled = new ArrayList<>();

        @Override
        public void onMediaRequested(final MediaTarget target) {
            mLive.add(target);
        }

        @Override
        public void onMediaCancelled(final MediaTarget target) {
            assertThat(mLive.remove(target)).isTrue();
            mCancelled.add(target);
        }
    }
}
