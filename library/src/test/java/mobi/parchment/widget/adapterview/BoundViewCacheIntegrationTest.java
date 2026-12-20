// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import androidx.test.core.app.ApplicationProvider;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.SnapSettleTest.SettleGridPatternView;
import mobi.parchment.widget.adapterview.SnapSettleTest.SettleListView;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.justifiedgridview.JustifiedGridView;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ListView;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
public final class BoundViewCacheIntegrationTest {
    private static final int LIST_BREADTH = 160;
    private static final int ITEM_EXTENT = 64;
    private static final int GRID_WIDTH = 192;
    private static final int GRID_HEIGHT = 128;

    @Test
    public void microReversalAfterForwardAndBackwardScrollAchievesZeroBindsInListView() {
        final FixedItemsAdapter adapter = new FixedItemsAdapter(200);
        final ListView<FixedItemsAdapter> list = createVerticalList(adapter, ITEM_EXTENT * 3 - 1);
        final AbstractAdapterView<?, ?> host = list;
        list.setItemViewCacheSize(3);
        list.setItemPrefetchEnabled(false);

        // Scroll forward 20 items: items 0..19 detach behind viewport [20..22].
        for (int step = 0; step < 20; step++) {
            host.scrollForInput(-ITEM_EXTENT);
        }
        assertThat(list.getFirstVisiblePosition()).isEqualTo(20);

        // Micro-reverse 3 items (19, 18, 17): all 3 must hit cache with 0 binds.
        final int bindsBeforeReverse = adapter.mBinds;
        for (int step = 0; step < 3; step++) {
            host.scrollForInput(ITEM_EXTENT);
        }
        assertThat(list.getFirstVisiblePosition()).isEqualTo(17);
        assertThat(adapter.mBinds).isEqualTo(bindsBeforeReverse);

        // Scroll backward 10 more items: items 19..10 detach behind backward viewport [7..9].
        for (int step = 0; step < 10; step++) {
            host.scrollForInput(ITEM_EXTENT);
        }
        assertThat(list.getFirstVisiblePosition()).isEqualTo(7);

        // Micro-reverse forward 3 items (10, 11, 12): all 3 must hit cache with 0 binds.
        final int bindsBeforeForward = adapter.mBinds;
        for (int step = 0; step < 3; step++) {
            host.scrollForInput(-ITEM_EXTENT);
        }
        assertThat(list.getFirstVisiblePosition()).isEqualTo(10);
        assertThat(adapter.mBinds).isEqualTo(bindsBeforeForward);
    }

    @Test
    public void fastFlingScanResistanceProtectsWarmMainItemsInListView() {
        final FixedItemsAdapter adapter = new FixedItemsAdapter(200);
        final int viewport = ITEM_EXTENT * 2 - 1;
        final ListView<FixedItemsAdapter> list = createVerticalList(adapter, viewport);
        final AbstractAdapterView<?, ?> host = list;
        list.setItemViewCacheSize(4);
        list.setItemPrefetchEnabled(false);

        final LayoutManager<?> manager = host.sceneLayout();
        final View item0 = manager.getViewForPosition(0);
        final View item1 = manager.getViewForPosition(1);
        assertThat(item0).isNotNull();
        assertThat(item1).isNotNull();

        // Revisit items 0 and 1 once to promote only those two into the protected Main queue (M).
        jumpVerticalList(list, 50, viewport);
        jumpVerticalList(list, 0, viewport);
        assertThat(manager.getViewForPosition(0)).isSameAs(item0);
        assertThat(manager.getViewForPosition(1)).isSameAs(item1);

        // Move to a fresh region (100) so warm 0 and 1 rest in M, then fast-fling past 30 unseen
        // rows.
        jumpVerticalList(list, 100, viewport);
        for (int step = 0; step < 30; step++) {
            host.scrollForInput(-ITEM_EXTENT);
        }
        assertThat(list.getFirstVisiblePosition()).isEqualTo(130);

        // Jump back to 0: both warm Main items survive the 30-item fast fling with 0 binds.
        final int bindsBeforeReturn = adapter.mBinds;
        jumpVerticalList(list, 0, viewport);
        assertThat(adapter.mBinds).isEqualTo(bindsBeforeReturn);
        assertThat(manager.getViewForPosition(0)).isSameAs(item0);
        assertThat(manager.getViewForPosition(1)).isSameAs(item1);
    }

    @Test
    public void ghostQueuePromotionOnAlternatingJumpsProtectsReturnedRegionAgainstScan() {
        final FixedItemsAdapter adapter = new FixedItemsAdapter(300);
        final int viewport = ITEM_EXTENT * 2 - 1;
        final ListView<FixedItemsAdapter> list = createVerticalList(adapter, viewport);
        final AbstractAdapterView<?, ?> host = list;
        list.setItemViewCacheSize(4);
        list.setItemPrefetchEnabled(false);

        final LayoutManager<?> manager = host.sceneLayout();

        // Region A (0, 1) -> B (50, 51) -> C (100, 101) -> D (150, 151) evicts A into Ghost G.
        jumpVerticalList(list, 50, viewport);
        jumpVerticalList(list, 100, viewport);
        jumpVerticalList(list, 150, viewport);

        // Return to Region A: fresh bind hits Ghost G and promotes 0 and 1 directly into Main.
        jumpVerticalList(list, 0, viewport);
        final View rebound0 = manager.getViewForPosition(0);
        final View rebound1 = manager.getViewForPosition(1);
        assertThat(rebound0).isNotNull();
        assertThat(rebound1).isNotNull();

        // Jump to Region E (200, 201) so ghost-promoted 0 and 1 enter mBound in Main, then scan 30.
        jumpVerticalList(list, 200, viewport);
        for (int step = 0; step < 30; step++) {
            host.scrollForInput(-ITEM_EXTENT);
        }
        assertThat(list.getFirstVisiblePosition()).isEqualTo(230);

        // Return to Region A: ghost-promoted Main items survive the 30-item scan with 0 binds.
        final int bindsBeforeReturn = adapter.mBinds;
        jumpVerticalList(list, 0, viewport);
        assertThat(adapter.mBinds).isEqualTo(bindsBeforeReturn);
        assertThat(manager.getViewForPosition(0)).isSameAs(rebound0);
        assertThat(manager.getViewForPosition(1)).isSameAs(rebound1);
    }

    @Test
    public void prefetchAdjacentUsesBeladyVictimInOfferPrefetchEvictionWhenVictimIsNotIndexZero() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final SettleGridPatternView grid =
                (SettleGridPatternView) View.inflate(activity, R.layout.jump_cache_carousel, null);
        final AbstractAdapterView<?, ?> host = grid;
        grid.addGridPatternGroupDefinition(
                Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 2, 2),
                        new GridPatternItemDefinition(0, 2, 1, 1),
                        new GridPatternItemDefinition(1, 2, 1, 1)));
        final TypedTilesAdapter tiles = new TypedTilesAdapter(1200);
        grid.setItemViewCacheSize(2);
        grid.setItemPrefetchCount(2);
        grid.setAdapter(tiles);
        activity.setContentView(grid, new FrameLayout.LayoutParams(GRID_WIDTH, GRID_HEIGHT));
        layoutView(grid, GRID_WIDTH, GRID_HEIGHT);
        grid.setSelection(1200 - 3);
        layoutView(grid, GRID_WIDTH, GRID_HEIGHT);

        // Advance until only tile 0 is drawn and tiles 1 and 2 enter on the next -8px step.
        for (int frame = 0; frame < 15; frame++) {
            host.scrollForInput(-8);
            grid.getLayoutManager().prefetchAdjacent(-8, Long.MAX_VALUE);
        }
        host.scrollForInput(-8);

        final LayoutManager<?> manager = grid.getLayoutManager();
        final AdapterViewManager recycler = manager.getAdapterViewManager();
        final int spec =
                View.MeasureSpec.makeMeasureSpec(GRID_HEIGHT / 2, View.MeasureSpec.EXACTLY);

        // Drain any leftover scrap so prefetchEviction must borrow from mBound.
        recycler.clearRecycledViews();
        // Warm reuse cost for type 1 without leaving type-1 scrap behind.
        final View warmup = recycler.getView(grid, 64, spec, spec);
        recycler.recycle(warmup);
        final View reusedWarmup = recycler.getView(grid, 67, spec, spec);
        recycler.discard(reusedWarmup);

        // Admit entering sibling pos=2 at mBound[0], then far pos=61 (same type 1) at mBound[1].
        final View sibling = recycler.getView(grid, 2, spec, spec);
        recycler.recycleDetached(sibling);
        final View farSameType = recycler.getView(grid, 61, spec, spec);
        recycler.recycleDetached(farSameType);

        final int createsBefore = tiles.mCreates;
        final int bindsBefore = tiles.mBinds;

        // Belady-OPT selects mBound[1] (pos=61, victim != 0) as donor, keeping sibling (pos=2).
        manager.prefetchAdjacent(-8, Long.MAX_VALUE);
        assertThat(tiles.mCreates).isEqualTo(createsBefore);
        assertThat(tiles.mBinds - bindsBefore).isOne();

        // Next scroll step reuses both prefetched tile 1 (using farSameType's view) and sibling 2.
        host.scrollForInput(-8);
        assertThat(tiles.mCreates).isEqualTo(createsBefore);
        assertThat(tiles.mBinds - bindsBefore).isOne();
        assertThat(manager.getViewForPosition(1)).isSameAs(farSameType);
        assertThat(manager.getViewForPosition(2)).isSameAs(sibling);
    }

    @Test
    public void reentrantOnRowUnboundDuringNonZeroVictimOfferPrefetchEvictionIsSafe() {
        final FrameLayout parent = new FrameLayout(ApplicationProvider.getApplicationContext());
        final AdapterViewManager recycler = new AdapterViewManager();
        final LifecycleRowsAdapter adapter =
                new LifecycleRowsAdapter(100, /* distinctTypes= */ false);
        recycler.setAdapter(adapter);
        recycler.setItemViewCacheSize(2);
        recycler.setItemPrefetchEnabled(true);

        // Warm reuse cost for type 0 while leaving scrap empty.
        final LifecycleRow warm = (LifecycleRow) recycler.getView(parent, 50, 0, 0);
        recycler.recycle(warm);
        final LifecycleRow reused = (LifecycleRow) recycler.getView(parent, 51, 0, 0);
        recycler.discard(reused);

        // Viewport [0, 0], dir = +1: mBound[0] = pos 1 (approaching), mBound[1] = pos 60 (victim
        // 1).
        recycler.updateBoundCacheViewport(0, 0, 1, false);
        final LifecycleRow approaching = (LifecycleRow) recycler.getView(parent, 1, 0, 0);
        recycler.recycleDetached(approaching);
        final LifecycleRow farVictim = (LifecycleRow) recycler.getView(parent, 60, 0, 0);
        recycler.recycleDetached(farVictim);

        // Re-entrant disable prefetch from victim != 0 during offerPrefetchEviction.
        farVictim.mOnUnbind = () -> recycler.setItemPrefetchEnabled(false);

        assertThat(recycler.prefetch(parent, 2, 0, 0, Long.MAX_VALUE)).isFalse();
        assertThat(farVictim.mEvents).containsExactly("bind 60", "unbind", "release");
        // Approaching item at index 0 survived untouched and hits cache with 0 rebinds.
        assertThat(recycler.getView(parent, 1, 0, 0)).isSameAs(approaching);
        assertThat(approaching.mEvents).containsExactly("bind 1");
    }

    @Test
    public void reentrantAdapterReplacementDuringNonZeroVictimCachePrefetchedEvictionIsSafe() {
        final FrameLayout parent = new FrameLayout(ApplicationProvider.getApplicationContext());
        final AdapterViewManager recycler = new AdapterViewManager();
        // Distinct types (even -> type 0, odd -> type 1) force eviction inside cachePrefetched.
        final LifecycleRowsAdapter adapter =
                new LifecycleRowsAdapter(100, /* distinctTypes= */ true);
        recycler.setAdapter(adapter);
        recycler.setItemViewCacheSize(2);
        recycler.setItemPrefetchEnabled(true);

        // Warm create cost for type 0 without leaving type-0 scrap.
        final LifecycleRow warm0 = (LifecycleRow) recycler.getView(parent, 50, 0, 0);
        recycler.discard(warm0);

        // Viewport [0, 0], dir = +1: mBound[0] = pos 1 (approaching, type 1),
        // mBound[1] = pos 61 (far, type 1 -> different from prefetched pos 2 of type 0).
        recycler.updateBoundCacheViewport(0, 0, 1, false);
        final LifecycleRow approaching = (LifecycleRow) recycler.getView(parent, 1, 0, 0);
        recycler.recycleDetached(approaching);
        final LifecycleRow farVictim = (LifecycleRow) recycler.getView(parent, 61, 0, 0);
        recycler.recycleDetached(farVictim);

        farVictim.mOnUnbind =
                () -> recycler.setAdapter(new LifecycleRowsAdapter(100, /* distinctTypes= */ true));

        assertThat(recycler.prefetch(parent, 2, 0, 0, Long.MAX_VALUE)).isFalse();
        assertThat(farVictim.mEvents).containsExactly("bind 61", "unbind", "release");
        assertThat(approaching.mEvents).containsExactly("bind 1", "unbind", "release");
        // Newly prefetched row for pos 2 must have been discarded after re-entrant adapter swap.
        final LifecycleRow prefetched = adapter.mLastCreated;
        assertThat(prefetched).isNotNull();
        assertThat(prefetched.mEvents).containsExactly("bind 2", "unbind", "release");
    }

    @Test
    public void prefetchEnabledFastScrollScanResistanceProtectsWarmMainItemsInListView() {
        final FixedItemsAdapter adapter = new FixedItemsAdapter(200);
        final int viewport = ITEM_EXTENT * 2 - 1;
        final ListView<FixedItemsAdapter> list = createVerticalList(adapter, viewport);
        final AbstractAdapterView<?, ?> host = list;
        list.setItemViewCacheSize(4);
        list.setItemPrefetchEnabled(true);

        final LayoutManager<?> manager = host.sceneLayout();
        final View item0 = manager.getViewForPosition(0);
        final View item1 = manager.getViewForPosition(1);
        assertThat(item0).isNotNull();
        assertThat(item1).isNotNull();

        // Warm 0 and 1 into Main via genuine revisit.
        jumpVerticalList(list, 50, viewport);
        jumpVerticalList(list, 0, viewport);
        assertThat(manager.getViewForPosition(0)).isSameAs(item0);
        assertThat(manager.getViewForPosition(1)).isSameAs(item1);

        // Move to fresh region 100 and scan 30 items while prefetching every entering item first.
        // First-time display of prefetched cold items must NOT promote them to Main.
        jumpVerticalList(list, 100, viewport);
        for (int step = 0; step < 30; step++) {
            manager.prefetchAdjacent(-ITEM_EXTENT, Long.MAX_VALUE);
            host.scrollForInput(-ITEM_EXTENT);
        }
        assertThat(list.getFirstVisiblePosition()).isEqualTo(130);

        final int bindsBeforeReturn = adapter.mBinds;
        jumpVerticalList(list, 0, viewport);
        assertThat(adapter.mBinds).isEqualTo(bindsBeforeReturn);
        assertThat(manager.getViewForPosition(0)).isSameAs(item0);
        assertThat(manager.getViewForPosition(1)).isSameAs(item1);
    }

    @Test
    public void capacityOneRecordsEvictionsIntoGhostAndPromotesReturningItem() {
        final FrameLayout parent = new FrameLayout(ApplicationProvider.getApplicationContext());
        final AdapterViewManager recycler = new AdapterViewManager();
        recycler.setAdapter(new FixedItemsAdapter(100));
        recycler.setItemViewCacheSize(1);
        recycler.setItemPrefetchEnabled(false);

        final View row10 = recycler.getView(parent, 10, 0, 0);
        recycler.recycleDetached(row10);
        final View row20 = recycler.getView(parent, 20, 0, 0);
        // Evicting row10 at capacity == 1 must record position 10 in Ghost G.
        recycler.recycleDetached(row20);

        final BoundViewCache<?> boundCache = ReflectionHelpers.getField(recycler, "mBoundCache");
        assertThat(boundCache.containsGhost(10)).isTrue();

        // Fresh bind on returning position 10 hits Ghost G and promotes directly into Main (M).
        final View rebound10 = recycler.getView(parent, 10, 0, 0);
        assertThat(boundCache.containsGhost(10)).isFalse();
        recycler.setItemViewCacheSize(2);
        recycler.recycleDetached(rebound10);
        // Cache now holds [20 (S, freq=0), 10 (M, freq=1)]. Admitting 30 (S) evicts 20, keeping 10.
        recycler.recycleDetached(recycler.getView(parent, 30, 0, 0));
        final View returned10 = recycler.getView(parent, 10, 0, 0);
        assertThat(returned10).isSameAs(rebound10);
    }

    @Test
    public void remapRevealRemovalClearsLandingZoneAndInsertionShiftsLandingZone() {
        final MutableIncrementalAdapter adapter = new MutableIncrementalAdapter(80);
        final int viewport = ITEM_EXTENT * 2 - 1;
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final ListView<MutableIncrementalAdapter> list = new ListView<>(activity);
        list.setAdapter(adapter);
        activity.setContentView(list, new FrameLayout.LayoutParams(LIST_BREADTH, viewport));
        layoutView(list, LIST_BREADTH, viewport);
        list.scrollToPositionWithOffset(0, 0);
        layoutView(list, LIST_BREADTH, viewport);

        final AbstractAdapterView<?, ?> host = list;
        final AdapterViewManager recycler = host.sceneLayout().getAdapterViewManager();
        final BoundViewCache<?> boundCache = ReflectionHelpers.getField(recycler, "mBoundCache");

        // Removal of the pending reveal target clears the landing zone cleanly.
        list.scrollToPositionWithOffset(40, 0);
        assertThat(boundCache.landingFirst()).isEqualTo(40);
        assertThat(boundCache.landingLast()).isEqualTo(40);
        adapter.mCount--;
        adapter.notifyItemRangeRemoved(40, 1);
        assertThat(boundCache.landingFirst()).isEqualTo(BoundViewCache.INVALID_POSITION);
        assertThat(boundCache.landingLast()).isEqualTo(BoundViewCache.INVALID_POSITION);

        // Range insertion before the pending reveal target shifts the landing zone to match.
        list.scrollToPositionWithOffset(40, 0);
        assertThat(boundCache.landingFirst()).isEqualTo(40);
        adapter.mCount += 5;
        adapter.notifyItemRangeInserted(0, 5);
        assertThat(boundCache.landingFirst()).isEqualTo(45);
        assertThat(boundCache.landingLast()).isEqualTo(45);
    }

    @Test
    public void reverseLayoutAndRtlCarouselReportExactBoundCacheScrollDirection() {
        // 1. reverseLayout ListView keeps logical adapter-position scroll direction (+1 forward)
        // and prefetches lastVisible + 1 forward / firstVisible - 1 backward.
        final FixedItemsAdapter listAdapter = new FixedItemsAdapter(100);
        final int viewport = ITEM_EXTENT * 2 - 1;
        final ListView<FixedItemsAdapter> list = createVerticalList(listAdapter, viewport);
        list.setReverseLayout(true);
        layoutView(list, LIST_BREADTH, viewport);
        list.setItemViewCacheSize(3);
        list.setItemPrefetchEnabled(true);

        final AbstractAdapterView<?, ?> listHost = list;
        final LayoutManager<?> listLayout = listHost.sceneLayout();
        final AdapterViewManager listRecycler = listLayout.getAdapterViewManager();
        final BoundViewCache<?> listCache = ReflectionHelpers.getField(listRecycler, "mBoundCache");

        // Advance to pos 5 so both forward and backward neighbors exist.
        for (int step = 0; step < 5; step++) {
            listHost.scrollForInput(ITEM_EXTENT);
        }
        assertThat(listCache.scrollDirection()).isEqualTo(1);
        final int revForwardDisp = listLayout.getFrameDisplacement();
        assertThat(revForwardDisp).isLessThan(0);
        final int revNextPos = list.getLastVisiblePosition() + 1;
        assertThat(listLayout.adjacentPosition(revForwardDisp)).isEqualTo(revNextPos);
        listLayout.prefetchAdjacent(revForwardDisp, Long.MAX_VALUE);
        assertThat(boundPositions(listRecycler)).contains(revNextPos);

        listHost.scrollForInput(-ITEM_EXTENT);
        assertThat(listCache.scrollDirection()).isEqualTo(-1);
        final int revBackwardDisp = listLayout.getFrameDisplacement();
        assertThat(revBackwardDisp).isGreaterThan(0);
        final int revPrevPos = list.getFirstVisiblePosition() - 1;
        assertThat(listLayout.adjacentPosition(revBackwardDisp)).isEqualTo(revPrevPos);
        listLayout.prefetchAdjacent(revBackwardDisp, Long.MAX_VALUE);
        assertThat(boundPositions(listRecycler)).contains(revPrevPos);

        // 2. Horizontal RTL ListView (setUseLogicalDirection(true) + LAYOUT_DIRECTION_RTL) keeps
        // +1 forward / -1 backward scrollDirection and prefetches exact logical neighbors.
        final Activity rtlListActivity = Robolectric.buildActivity(Activity.class).setup().get();
        rtlListActivity.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        final FrameLayout rtlListRoot = new FrameLayout(rtlListActivity);
        rtlListActivity.setContentView(rtlListRoot);
        final SettleListView rtlList =
                (SettleListView)
                        rtlListActivity
                                .getLayoutInflater()
                                .inflate(
                                        R.layout.settle_list_start_within_content_horizontal,
                                        rtlListRoot,
                                        false);
        rtlList.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        rtlList.setUseLogicalDirection(true);
        rtlList.setItemViewCacheSize(3);
        rtlList.setItemPrefetchEnabled(true);
        final HorizontalFixedItemsAdapter hAdapter = new HorizontalFixedItemsAdapter(100);
        rtlList.setAdapter(hAdapter);
        final int hViewport = ITEM_EXTENT * 2 - 1;
        rtlListRoot.addView(rtlList, new FrameLayout.LayoutParams(hViewport, LIST_BREADTH));
        layoutView(rtlList, hViewport, LIST_BREADTH);
        rtlList.scrollToPositionWithOffset(5, 0);
        layoutView(rtlList, hViewport, LIST_BREADTH);
        assertThat(rtlList.getLayoutDirection()).isEqualTo(View.LAYOUT_DIRECTION_RTL);

        final AbstractAdapterView<?, ?> rtlListHost = rtlList;
        final LayoutManager<?> rtlListLayout = rtlListHost.sceneLayout();
        final AdapterViewManager rtlListRecycler = rtlListLayout.getAdapterViewManager();
        final BoundViewCache<?> rtlListCache =
                ReflectionHelpers.getField(rtlListRecycler, "mBoundCache");

        // Under horizontal logical RTL, physical +32 advances toward higher positions while
        // keeping every drawn cell strictly intersecting the viewport (no boundary-touching cell).
        rtlListHost.scrollForInput(ITEM_EXTENT / 2);
        assertThat(rtlListCache.scrollDirection()).isEqualTo(1);
        final int rtlForwardDisp = rtlListLayout.getFrameDisplacement();
        assertThat(rtlForwardDisp).isLessThan(0);
        final int rtlNextPos = rtlList.getLastVisiblePosition() + 1;
        assertThat(rtlListLayout.adjacentPosition(rtlForwardDisp)).isEqualTo(rtlNextPos);
        rtlListLayout.prefetchAdjacent(rtlForwardDisp, Long.MAX_VALUE);
        assertThat(boundPositions(rtlListRecycler)).contains(rtlNextPos);

        rtlListHost.scrollForInput(-(ITEM_EXTENT / 2));
        assertThat(rtlListCache.scrollDirection()).isEqualTo(-1);
        final int rtlBackwardDisp = rtlListLayout.getFrameDisplacement();
        assertThat(rtlBackwardDisp).isGreaterThan(0);
        final int rtlPrevPos = rtlList.getFirstVisiblePosition() - 1;
        assertThat(rtlListLayout.adjacentPosition(rtlBackwardDisp)).isEqualTo(rtlPrevPos);
        rtlListLayout.prefetchAdjacent(rtlBackwardDisp, Long.MAX_VALUE);
        assertThat(boundPositions(rtlListRecycler)).contains(rtlPrevPos);

        // 3. RTL MaskedCarouselView maps positive displacement to forward (+1), prefetches
        // lastVisible + 1 forward / firstVisible - 1 backward, and retains exact closest card.
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        final FixedItemsAdapter carouselAdapter = new FixedItemsAdapter(40);
        final MaskedCarouselView<FixedItemsAdapter> carousel = new MaskedCarouselView<>(activity);
        carousel.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        carousel.setItemViewCacheSize(2);
        carousel.setItemPrefetchEnabled(true);
        carousel.setAdapter(carouselAdapter);
        activity.setContentView(carousel, new FrameLayout.LayoutParams(320, 160));
        layoutView(carousel, 320, 160);
        assertThat(carousel.getLayoutDirection()).isEqualTo(View.LAYOUT_DIRECTION_RTL);

        final AbstractAdapterView<?, ?> carouselHost = carousel;
        final LayoutManager<?> carouselLayout = carouselHost.sceneLayout();
        final AdapterViewManager carouselRecycler = carouselLayout.getAdapterViewManager();
        final BoundViewCache<?> carouselCache =
                ReflectionHelpers.getField(carouselRecycler, "mBoundCache");

        // Capture each card view as it enters so we can assert exact view identity on reversal.
        final List<View> observedCards = new ArrayList<>();
        for (int pos = 0; pos < 10; pos++) {
            observedCards.add(carouselLayout.getViewForPosition(pos));
        }
        for (int step = 0; step < 4; step++) {
            carouselHost.scrollForInput(250);
            assertThat(carouselCache.scrollDirection()).isEqualTo(1);
            for (int pos = 0; pos < 10; pos++) {
                final View drawn = carouselLayout.getViewForPosition(pos);
                if (drawn != null && observedCards.get(pos) == null) {
                    observedCards.set(pos, drawn);
                }
            }
        }
        final int firstAfterForward = carousel.getFirstVisiblePosition();
        final int lastAfterForward = carousel.getLastVisiblePosition();
        assertThat(firstAfterForward).isEqualTo(3);

        // Forward prefetch in RTL MaskedCarouselView must target lastVisible + 1.
        final int carouselForwardDisp = carouselLayout.getFrameDisplacement();
        assertThat(carouselForwardDisp).isGreaterThan(0);
        assertThat(carouselLayout.adjacentPosition(carouselForwardDisp))
                .isEqualTo(lastAfterForward + 1);
        carouselLayout.prefetchAdjacent(carouselForwardDisp, Long.MAX_VALUE);
        assertThat(boundPositions(carouselRecycler)).contains(lastAfterForward + 1);

        // Reversing by one step brings back the immediate closest card (2) with 0 binds and exact
        // view identity, and backward prefetch targets firstVisible - 1.
        final View expectedCard = observedCards.get(firstAfterForward - 1);
        assertThat(expectedCard).isNotNull();
        final int bindsBeforeReverse = carouselAdapter.mBinds;
        carouselHost.scrollForInput(-250);
        assertThat(carouselCache.scrollDirection()).isEqualTo(-1);
        assertThat(carousel.getFirstVisiblePosition()).isEqualTo(firstAfterForward - 1);
        assertThat(carouselAdapter.mBinds).isEqualTo(bindsBeforeReverse);
        assertThat(carouselLayout.getViewForPosition(firstAfterForward - 1)).isSameAs(expectedCard);

        final int carouselBackwardDisp = carouselLayout.getFrameDisplacement();
        assertThat(carouselBackwardDisp).isLessThan(0);
        assertThat(carouselLayout.adjacentPosition(carouselBackwardDisp))
                .isEqualTo(carousel.getFirstVisiblePosition() - 1);
        carouselLayout.prefetchAdjacent(carouselBackwardDisp, Long.MAX_VALUE);
        assertThat(boundPositions(carouselRecycler))
                .contains(carousel.getFirstVisiblePosition() - 1);
    }

    @Test
    public void spatialAndMultiTileLayoutsDetachFarthestFirstPreservingClosestReversalNeighbors() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();

        // 1. MasonryGridView: detaching 4 items (0, 1, 2, 3) into a size-3 cache keeps [1, 2, 3],
        // and reversing a full 2-column row protects inside-viewport [2, 3] for 0 binds.
        final AspectAdapter masonryAdapter = new AspectAdapter(40);
        final MasonryGridView<AspectAdapter> masonry = new MasonryGridView<>(activity);
        masonry.setItemViewCacheSize(3);
        masonry.setItemPrefetchEnabled(false);
        masonry.setAdapter(masonryAdapter);
        final FrameLayout hostFrame = new FrameLayout(activity);
        activity.setContentView(hostFrame);
        hostFrame.addView(masonry, new FrameLayout.LayoutParams(200, 200));
        layoutView(masonry, 200, 200);
        final AbstractAdapterView<?, ?> masonryHost = masonry;
        final View masonryItem2 = masonryHost.sceneLayout().getViewForPosition(2);
        final View masonryItem3 = masonryHost.sceneLayout().getViewForPosition(3);
        assertThat(masonryItem2).isNotNull();
        assertThat(masonryItem3).isNotNull();
        // Scroll forward by 200px in one frame: all 4 items (0, 1, 2, 3) detach simultaneously.
        masonryHost.scrollForInput(-200);
        final int masonryFirstAfterForward = masonry.getFirstVisiblePosition();
        assertThat(masonryFirstAfterForward).isEqualTo(4);
        final int masonryBindsBeforeReverse = masonryAdapter.mBinds;
        // Reverse by 1 row (100px): closest detached items 2 and 3 hit cache with 0 binds.
        masonryHost.scrollForInput(100);
        assertThat(masonry.getFirstVisiblePosition()).isEqualTo(2);
        assertThat(masonryAdapter.mBinds).isEqualTo(masonryBindsBeforeReverse);
        assertThat(masonryHost.sceneLayout().getViewForPosition(2)).isSameAs(masonryItem2);
        assertThat(masonryHost.sceneLayout().getViewForPosition(3)).isSameAs(masonryItem3);

        // 2. JustifiedGridView: detaching multiple items in one frame retains closest neighbors.
        final AspectAdapter justifiedAdapter = new AspectAdapter(40);
        final JustifiedGridView<AspectAdapter> justified = new JustifiedGridView<>(activity);
        justified.setItemViewCacheSize(2);
        justified.setItemPrefetchEnabled(false);
        justified.setAdapter(justifiedAdapter);
        hostFrame.removeAllViews();
        hostFrame.addView(justified, new FrameLayout.LayoutParams(200, 200));
        layoutView(justified, 200, 200);
        final AbstractAdapterView<?, ?> justifiedHost = justified;
        final LayoutManager<?> justifiedLayout = justifiedHost.sceneLayout();
        final List<View> justifiedInitial = new ArrayList<>();
        for (int pos = 0; pos <= justified.getLastVisiblePosition(); pos++) {
            justifiedInitial.add(justifiedLayout.getViewForPosition(pos));
        }
        // Scroll forward by 200px (1 full viewport, no skipped gap) detaching all initial rows.
        justifiedHost.scrollForInput(-200);
        final int justifiedFirstAfterForward = justified.getFirstVisiblePosition();
        assertThat(justifiedFirstAfterForward).isEqualTo(justifiedInitial.size());
        final View justifiedClosest = justifiedInitial.get(justifiedFirstAfterForward - 1);
        assertThat(justifiedClosest).isNotNull();
        final int justifiedBindsBeforeReverse = justifiedAdapter.mBinds;
        justifiedHost.scrollForInput(60);
        assertThat(justified.getFirstVisiblePosition()).isLessThan(justifiedFirstAfterForward);
        assertThat(justifiedAdapter.mBinds).isEqualTo(justifiedBindsBeforeReverse);
        assertThat(justifiedLayout.getViewForPosition(justifiedFirstAfterForward - 1))
                .isSameAs(justifiedClosest);

        // 3. LTR MaskedCarouselView: multi-card single-frame forward scroll detaches 3+ cards
        // simultaneously and retains exact closest reversal neighbors for 0 binds.
        final FixedItemsAdapter carouselAdapter = new FixedItemsAdapter(40);
        final MaskedCarouselView<FixedItemsAdapter> carousel = new MaskedCarouselView<>(activity);
        carousel.setPreset(MaskedCarouselView.Preset.MULTI_BROWSE);
        carousel.setPreferredCardWidth(80);
        carousel.setItemViewCacheSize(2);
        carousel.setItemPrefetchEnabled(false);
        carousel.setAdapter(carouselAdapter);
        hostFrame.removeAllViews();
        hostFrame.addView(carousel, new FrameLayout.LayoutParams(320, 160));
        layoutView(carousel, 320, 160);
        final AbstractAdapterView<?, ?> carouselHost = carousel;
        final LayoutManager<?> carouselLayout = carouselHost.sceneLayout();
        final List<View> carouselInitial = new ArrayList<>();
        for (int pos = 0; pos <= carousel.getLastVisiblePosition(); pos++) {
            carouselInitial.add(carouselLayout.getViewForPosition(pos));
        }
        carouselHost.scrollForInput(-320);
        final int carouselFirstAfterForward = carousel.getFirstVisiblePosition();
        assertThat(carouselFirstAfterForward).isEqualTo(3);
        final View carouselClosest = carouselInitial.get(carouselFirstAfterForward - 1);
        assertThat(carouselClosest).isNotNull();
        final int carouselBindsBeforeReverse = carouselAdapter.mBinds;
        carouselHost.scrollForInput(80);
        assertThat(carousel.getFirstVisiblePosition()).isEqualTo(carouselFirstAfterForward - 1);
        assertThat(carouselAdapter.mBinds).isEqualTo(carouselBindsBeforeReverse);
        assertThat(carouselLayout.getViewForPosition(carouselFirstAfterForward - 1))
                .isSameAs(carouselClosest);

        // 4. Multi-tile GridPatternView: detaching 4 tiles from one 6-tile group keeps closest 2.
        final FixedItemsAdapter patternAdapter = new FixedItemsAdapter(60);
        final GridPatternView<FixedItemsAdapter> pattern = new GridPatternView<>(activity);
        pattern.addGridPatternGroupDefinition(
                Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 1, 1),
                        new GridPatternItemDefinition(1, 0, 1, 1),
                        new GridPatternItemDefinition(2, 0, 1, 1),
                        new GridPatternItemDefinition(3, 0, 1, 1),
                        new GridPatternItemDefinition(4, 0, 1, 1),
                        new GridPatternItemDefinition(5, 0, 1, 1)));
        pattern.setItemViewCacheSize(2);
        pattern.setItemPrefetchEnabled(false);
        pattern.setAdapter(patternAdapter);
        hostFrame.removeAllViews();
        // Vertical 6-row group: width=64 => unit=64px, height=384px shows all 6 tiles [0..5].
        hostFrame.addView(pattern, new FrameLayout.LayoutParams(64, 384));
        layoutView(pattern, 64, 384);
        pattern.scrollToPositionWithOffset(0, 0);
        layoutView(pattern, 64, 384);
        final AbstractAdapterView<?, ?> patternHost = pattern;
        final LayoutManager<?> patternLayout = patternHost.sceneLayout();
        final View tile2 = patternLayout.getViewForPosition(2);
        final View tile3 = patternLayout.getViewForPosition(3);
        assertThat(tile2).isNotNull();
        assertThat(tile3).isNotNull();

        // Scroll forward by 256px (4 tiles) in one frame: tiles 0, 1, 2, 3 all detach from group 0.
        patternHost.scrollForInput(-256);
        assertThat(patternLayout.getViewForPosition(2)).isNull();
        assertThat(patternLayout.getViewForPosition(3)).isNull();

        // Reverse by 128px (2 tiles): closest trailing tiles 2 and 3 reattach with 0 binds.
        final int patternBindsBeforeReverse = patternAdapter.mBinds;
        patternHost.scrollForInput(128);
        assertThat(patternAdapter.mBinds).isEqualTo(patternBindsBeforeReverse);
        assertThat(patternLayout.getViewForPosition(2)).isSameAs(tile2);
        assertThat(patternLayout.getViewForPosition(3)).isSameAs(tile3);
    }

    @Test
    public void reentrantUpdateBoundViewsTrimRecycleDetachedAndSharedOfferPrefetchAreSafe() {
        final FrameLayout parent = new FrameLayout(ApplicationProvider.getApplicationContext());

        // 1. Shrinking then growing AsyncListAdapter.Difference with re-entrant onRowUnbound
        // recording a high-index eviction must never throw ArrayIndexOutOfBoundsException.
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final ListView<AsyncLifecycleAdapter> asyncList = new ListView<>(activity);
        final AsyncLifecycleAdapter asyncAdapter = new AsyncLifecycleAdapter();
        asyncList.setItemViewCacheSize(2);
        asyncList.setItemPrefetchEnabled(false);
        asyncList.setAdapter(asyncAdapter);
        activity.setContentView(asyncList, new FrameLayout.LayoutParams(LIST_BREADTH, 127));
        asyncAdapter.submitList(integerRange(0, 20));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        layoutView(asyncList, LIST_BREADTH, 127);

        final AbstractAdapterView<?, ?> asyncHost = asyncList;
        final AdapterViewManager asyncRecycler = asyncHost.sceneLayout().getAdapterViewManager();
        // Scroll to populate mBound and Ghost G with positions from the 20-item snapshot.
        for (int step = 0; step < 5; step++) {
            asyncHost.scrollForInput(-ITEM_EXTENT);
        }
        // Shrink 20 -> 5 items.
        asyncAdapter.submitList(integerRange(0, 5));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        layoutView(asyncList, LIST_BREADTH, 127);

        // Place a bound row at pos 4 whose onRowUnbound evicts a high index during the 5 -> 30
        // growth update; early remapGhost runs before callbacks so diff(5->30) never indexes 25.
        final LifecycleRow triggerRow = (LifecycleRow) asyncRecycler.getView(asyncList, 4, 0, 0);
        asyncRecycler.recycleDetached(triggerRow);
        triggerRow.mOnUnbind =
                () -> {
                    final View high = asyncRecycler.getView(asyncList, 25, 0, 0);
                    asyncRecycler.recycleDetached(high);
                    final View high2 = asyncRecycler.getView(asyncList, 26, 0, 0);
                    asyncRecycler.recycleDetached(high2);
                    final View high3 = asyncRecycler.getView(asyncList, 27, 0, 0);
                    asyncRecycler.recycleDetached(high3);
                };
        // Modify item 4's content while growing 5 -> 30 so triggerRow unbinds during update.
        final List<Integer> grown = integerRange(0, 30);
        grown.set(4, 1004);
        asyncAdapter.submitList(grown);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertThat(asyncAdapter.getCount()).isEqualTo(30);
        assertThat(asyncRecycler.getAdapterCount()).isEqualTo(30);
        assertThat(triggerRow.mEvents).contains("unbind");
        final List<?> asyncBoundAfterGrow = ReflectionHelpers.getField(asyncRecycler, "mBound");
        assertThat(asyncBoundAfterGrow.size()).isLessThanOrEqualTo(2);
        assertThat(boundPositions(asyncRecycler)).contains(27);

        // 2. Re-entrant setItemViewCacheSize inside recycleDetached and trimBoundViews never
        // overflows mBound.size() > capacity().
        final AdapterViewManager trimRecycler = new AdapterViewManager();
        trimRecycler.setAdapter(new LifecycleRowsAdapter(50, false));
        trimRecycler.setItemViewCacheSize(3);
        final LifecycleRow r0 = (LifecycleRow) trimRecycler.getView(parent, 0, 0, 0);
        final LifecycleRow r1 = (LifecycleRow) trimRecycler.getView(parent, 1, 0, 0);
        final LifecycleRow r2 = (LifecycleRow) trimRecycler.getView(parent, 2, 0, 0);
        final LifecycleRow r3 = (LifecycleRow) trimRecycler.getView(parent, 3, 0, 0);
        trimRecycler.recycleDetached(r0);
        trimRecycler.recycleDetached(r1);
        trimRecycler.recycleDetached(r2);
        r0.mOnUnbind = () -> trimRecycler.setItemViewCacheSize(1);
        trimRecycler.recycleDetached(r3);
        final List<?> boundAfterShrink = ReflectionHelpers.getField(trimRecycler, "mBound");
        assertThat(boundAfterShrink).hasSize(1);

        // Re-entrant setAdapter inside invalidateBoundViews must not have its new Ghost wiped.
        final AdapterViewManager invRecycler = new AdapterViewManager();
        invRecycler.setAdapter(new LifecycleRowsAdapter(50, false));
        invRecycler.setItemViewCacheSize(2);
        final LifecycleRow invRow = (LifecycleRow) invRecycler.getView(parent, 7, 0, 0);
        invRecycler.recycleDetached(invRow);
        final BoundViewCache<?> invCache = ReflectionHelpers.getField(invRecycler, "mBoundCache");
        invRow.mOnUnbind =
                () -> {
                    invRecycler.setAdapter(new LifecycleRowsAdapter(50, false));
                    invRecycler.setItemViewCacheSize(1);
                    final View freshA = invRecycler.getView(parent, 11, 0, 0);
                    invRecycler.recycleDetached(freshA);
                    final View freshB = invRecycler.getView(parent, 12, 0, 0);
                    invRecycler.recycleDetached(freshB);
                };
        invRecycler.invalidateBoundViews();
        assertThat(invCache.containsGhost(11)).isTrue();

        // 3. offerPrefetchEviction abort with SharedRowPool donor returns donor to SharedRowPool
        // rather than releasing it.
        final SharedRowPool sharedPool = new SharedRowPool(4);
        final AdapterViewManager sharedRecycler = new AdapterViewManager();
        sharedRecycler.setAdapter(new SharedLifecycleRowsAdapter(sharedPool, 100));
        sharedRecycler.setItemViewCacheSize(2);
        sharedRecycler.setItemPrefetchEnabled(true);

        // Warm reuse cost for type 0 without leaving local scrap.
        final LifecycleRow warm = (LifecycleRow) sharedRecycler.getView(parent, 50, 0, 0);
        sharedRecycler.recycle(warm);
        final LifecycleRow reused = (LifecycleRow) sharedRecycler.getView(parent, 51, 0, 0);
        sharedRecycler.discard(reused);

        sharedRecycler.updateBoundCacheViewport(0, 0, 1, false);
        final LifecycleRow keepNear = (LifecycleRow) sharedRecycler.getView(parent, 1, 0, 0);
        sharedRecycler.recycleDetached(keepNear);
        final LifecycleRow sharedFar = (LifecycleRow) sharedRecycler.getView(parent, 60, 0, 0);
        sharedRecycler.recycleDetached(sharedFar);
        sharedFar.mOnUnbind = () -> sharedRecycler.setItemPrefetchEnabled(false);

        assertThat(sharedRecycler.prefetch(parent, 2, 0, 0, Long.MAX_VALUE)).isFalse();
        assertThat(sharedFar.mEvents).containsExactly("bind 60", "unbind");

        // Sibling manager must receive the exact sharedFar instance from SharedRowPool.
        final AdapterViewManager sibling = new AdapterViewManager();
        sibling.setAdapter(new SharedLifecycleRowsAdapter(sharedPool, 100));
        assertThat(sibling.getView(parent, 8, 0, 0)).isSameAs(sharedFar);
        sharedPool.close();
    }

    @Test
    public void reentrantUpdateBoundViewsPreventsDoubleRemapHighIndexCrashAndShrinkOverflow() {
        final FrameLayout parent = new FrameLayout(ApplicationProvider.getApplicationContext());

        // 1. Two-entry mBound during AsyncListAdapter.Difference (5 -> 30): onRowUnbound caches
        // high post-update items (25, 26) without triggering ArrayIndexOutOfBoundsException, while
        // the surviving unchanged entry (pos 2) stays intact.
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final ListView<AsyncLifecycleAdapter> asyncList = new ListView<>(activity);
        final AsyncLifecycleAdapter asyncAdapter = new AsyncLifecycleAdapter();
        asyncList.setItemViewCacheSize(3);
        asyncList.setItemPrefetchEnabled(false);
        asyncList.setAdapter(asyncAdapter);
        activity.setContentView(asyncList, new FrameLayout.LayoutParams(LIST_BREADTH, 127));
        asyncAdapter.submitList(integerRange(0, 5));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        layoutView(asyncList, LIST_BREADTH, 127);

        final AbstractAdapterView<?, ?> asyncHost = asyncList;
        final AdapterViewManager asyncRecycler = asyncHost.sceneLayout().getAdapterViewManager();
        asyncRecycler.clearRecycledViews();
        final LifecycleRow survivingPos2 = (LifecycleRow) asyncRecycler.getView(asyncList, 2, 0, 0);
        asyncRecycler.recycleDetached(survivingPos2);
        final LifecycleRow changingPos4 = (LifecycleRow) asyncRecycler.getView(asyncList, 4, 0, 0);
        asyncRecycler.recycleDetached(changingPos4);
        final View[] cachedHigh = new View[1];
        changingPos4.mOnUnbind =
                () -> {
                    final View high25 = asyncRecycler.getView(asyncList, 25, 0, 0);
                    asyncRecycler.recycleDetached(high25);
                    final View high26 = asyncRecycler.getView(asyncList, 26, 0, 0);
                    asyncRecycler.recycleDetached(high26);
                    cachedHigh[0] = high26;
                };
        final List<Integer> grown = integerRange(0, 30);
        grown.set(4, 1004);
        asyncAdapter.submitList(grown);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertThat(asyncRecycler.getAdapterCount()).isEqualTo(30);
        assertThat(changingPos4.mEvents).contains("unbind");
        assertThat(boundPositions(asyncRecycler).size()).isLessThanOrEqualTo(3);
        assertThat(asyncRecycler.getView(asyncList, 2, 0, 0)).isSameAs(survivingPos2);
        assertThat(asyncRecycler.getView(asyncList, 26, 0, 0)).isSameAs(cachedHigh[0]);

        // 2. Two-entry mBound with RangeUpdate(INSERT, 0, 5): onRowUnbound inserting/evicting into
        // mBound never double-remaps surviving entry (5 -> 10, NOT 15).
        final AdapterViewManager insertRecycler = new AdapterViewManager();
        final ConfigurableTypeLifecycleAdapter insertAdapter =
                new ConfigurableTypeLifecycleAdapter(40);
        insertRecycler.setAdapter(insertAdapter);
        insertRecycler.setItemViewCacheSize(3);
        final LifecycleRow failingEntry = (LifecycleRow) insertRecycler.getView(parent, 0, 0, 0);
        insertRecycler.recycleDetached(failingEntry);
        final LifecycleRow survivingEntry = (LifecycleRow) insertRecycler.getView(parent, 5, 0, 0);
        insertRecycler.recycleDetached(survivingEntry);

        // After INSERT(0, 5), old pos 0 maps to 5 (make its type mismatch so it unbinds) and
        // old pos 5 maps to 10 (keeps same type 0).
        insertAdapter.mTypeOverridePos = 5;
        insertAdapter.mTypeOverrideValue = 1;
        failingEntry.mOnUnbind =
                () -> {
                    final View extra = insertRecycler.getView(parent, 20, 0, 0);
                    insertRecycler.recycleDetached(extra);
                };
        insertRecycler.updateBoundViews(new RangeUpdate(RangeUpdate.Kind.INSERT, 0, 5, 0, null));
        assertThat(failingEntry.mEvents).contains("unbind");
        assertThat(boundPositions(insertRecycler)).containsExactlyInAnyOrder(10, 20);
        assertThat(insertRecycler.getView(parent, 10, 0, 0)).isSameAs(survivingEntry);
        assertThat(insertRecycler.getView(parent, 15, 0, 0)).isNotSameAs(survivingEntry);

        // 3. getItemViewType() calling setItemViewCacheSize(0) during updateBoundViews never throws
        // IndexOutOfBoundsException and leaves mBound empty.
        final AdapterViewManager shrinkRecycler = new AdapterViewManager();
        final ConfigurableTypeLifecycleAdapter shrinkAdapter =
                new ConfigurableTypeLifecycleAdapter(40);
        shrinkRecycler.setAdapter(shrinkAdapter);
        shrinkRecycler.setItemViewCacheSize(2);
        final LifecycleRow first = (LifecycleRow) shrinkRecycler.getView(parent, 0, 0, 0);
        shrinkRecycler.recycleDetached(first);
        final LifecycleRow second = (LifecycleRow) shrinkRecycler.getView(parent, 1, 0, 0);
        shrinkRecycler.recycleDetached(second);
        shrinkAdapter.mOnTypeRead = () -> shrinkRecycler.setItemViewCacheSize(0);
        shrinkRecycler.updateBoundViews(new RangeUpdate(RangeUpdate.Kind.INSERT, 10, 2, 0, null));
        assertThat(boundPositions(shrinkRecycler)).isEmpty();
        assertThat(first.mEvents).contains("unbind");
        assertThat(second.mEvents).contains("unbind");
    }

    @Test
    public void invalidateBoundViewsDuringActiveJumpLeavesGhostEmpty() {
        final FrameLayout parent = new FrameLayout(ApplicationProvider.getApplicationContext());
        final AdapterViewManager recycler = new AdapterViewManager();
        recycler.setAdapter(new FixedItemsAdapter(100));
        recycler.setItemViewCacheSize(2);
        recycler.setItemPrefetchEnabled(false);

        // Populate mBound with prior items [0, 1] and attach outgoing items [10, 11] + target [20]
        // before beginJump, mirroring a real jump that retains > capacity() entries in mBound.
        recycler.recycleDetached(recycler.getView(parent, 0, 0, 0));
        recycler.recycleDetached(recycler.getView(parent, 1, 0, 0));
        final View outgoing10 = recycler.getView(parent, 10, 0, 0);
        final View outgoing11 = recycler.getView(parent, 11, 0, 0);
        final View probe20 = recycler.getView(parent, 20, 0, 0);
        recycler.beginJump(2, true);
        recycler.keepJumpTarget(probe20);
        recycler.recycleOutgoing(outgoing10);
        recycler.recycleOutgoing(outgoing11);
        assertThat(boundPositions(recycler)).containsExactlyInAnyOrder(0, 1, 10, 11);

        recycler.invalidateBoundViews();

        final BoundViewCache<?> boundCache = ReflectionHelpers.getField(recycler, "mBoundCache");
        assertThat(boundPositions(recycler)).isEmpty();
        assertThat(boundCache.ghostSize()).isZero();
    }

    @Test
    public void fixedItemExtentDisjointForwardSeekRetainsClosestReversalNeighbors() {
        final FixedExtentItemsAdapter adapter = new FixedExtentItemsAdapter(200);
        final int viewport = ITEM_EXTENT * 4 - 1;
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final ListView<FixedExtentItemsAdapter> list = new ListView<>(activity);
        // 4 items [10..13] exit into a size-3 cache: farthest-first retains [11, 12, 13] (NOT
        // [10, 11, 12]), leaving room for trailing detachment during immediate 2-item reversal.
        list.setItemViewCacheSize(3);
        list.setItemPrefetchEnabled(false);
        list.setAdapter(adapter);
        activity.setContentView(list, new FrameLayout.LayoutParams(LIST_BREADTH, viewport));
        layoutView(list, LIST_BREADTH, viewport);
        list.scrollToPositionWithOffset(10, 0);
        layoutView(list, LIST_BREADTH, viewport);

        final AbstractAdapterView<?, ?> host = list;
        final LayoutManager<?> layout = host.sceneLayout();
        final AdapterViewManager recycler = layout.getAdapterViewManager();
        assertThat(list.getFirstVisiblePosition()).isEqualTo(10);
        assertThat(list.getLastVisiblePosition()).isEqualTo(13);
        final View view12 = layout.getViewForPosition(12);
        final View view13 = layout.getViewForPosition(13);
        assertThat(view12).isNotNull();
        assertThat(view13).isNotNull();

        // Single-frame disjoint forward seek past the entire [10..13] window triggers
        // seekIndexedWindow; detaching farthest-first must retain [11, 12, 13] (NOT [10, 11, 12]).
        host.scrollForInput(-(ITEM_EXTENT * 4 + 1));
        assertThat(list.getFirstVisiblePosition()).isEqualTo(14);
        assertThat(boundPositions(recycler)).containsExactlyInAnyOrder(11, 12, 13);

        // Immediate reversal back onto [12, 13] must hit cache with 0 binds and exact views.
        final int bindsBeforeReverse = adapter.mBinds;
        host.scrollForInput(ITEM_EXTENT * 2 + 1);
        assertThat(list.getFirstVisiblePosition()).isEqualTo(12);
        assertThat(adapter.mBinds).isEqualTo(bindsBeforeReverse);
        assertThat(layout.getViewForPosition(12)).isSameAs(view12);
        assertThat(layout.getViewForPosition(13)).isSameAs(view13);
    }

    @Test
    public void landingZonePreservedAcrossReentrantJumpAndSurvivingRevealOnDataSetChanged() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        final SettleListView list =
                (SettleListView)
                        activity.getLayoutInflater()
                                .inflate(R.layout.settle_list_start, root, false);
        final LifecycleRowsAdapter adapter = new LifecycleRowsAdapter(100, false);
        list.setItemViewCacheSize(2);
        list.setItemPrefetchEnabled(false);
        list.setAdapter(adapter);
        final int viewport = ITEM_EXTENT * 2;
        root.addView(list, new FrameLayout.LayoutParams(LIST_BREADTH, viewport));
        layoutView(list, LIST_BREADTH, viewport);

        final AbstractAdapterView<?, ?> host = list;
        final LayoutManager<?> layout = host.sceneLayout();
        final AdapterViewManager recycler = layout.getAdapterViewManager();
        final BoundViewCache<?> boundCache = ReflectionHelpers.getField(recycler, "mBoundCache");

        // 1. Re-entrant scrollToPositionWithOffset inside applyPendingJump preserves the new
        // landing zone rather than wiping it in applyPendingJump's finally block.
        final LifecycleRow row0 = (LifecycleRow) layout.getViewForPosition(0);
        assertThat(row0).isNotNull();
        list.setSelection(30);
        assertThat(boundCache.landingFirst()).isEqualTo(30);
        row0.mOnUnbind = () -> list.scrollToPositionWithOffset(75, 0);
        // Trigger a non-layout applyPendingJump via getFirstVisiblePosition / notify or
        // setSelection
        // followed by a layout that invokes applyPendingJump -> jumpToPosition -> recycleCells.
        // Recycle outgoing into scrap (cacheSize = 0) so row0 unbinds synchronously during jump.
        list.setItemViewCacheSize(0);
        layoutView(list, LIST_BREADTH, viewport);
        assertThat(row0.mEvents).contains("unbind");
        assertThat(boundCache.landingFirst()).isEqualTo(75);
        assertThat(boundCache.landingLast()).isEqualTo(75);

        // Settle the pending reveal, then verify onDataSetChanged preserves a surviving reveal's
        // landing zone across invalidateBoundViews().
        layoutView(list, LIST_BREADTH, viewport);
        list.scrollToPositionWithOffset(40, 0);
        assertThat(boundCache.landingFirst()).isEqualTo(40);
        assertThat(boundCache.landingLast()).isEqualTo(40);
        adapter.notifyDataSetChanged();
        assertThat(boundCache.landingFirst()).isEqualTo(40);
        assertThat(boundCache.landingLast()).isEqualTo(40);
    }

    @Test
    public void fourColumnGridFullRowExitPreservesPrefetchedEnteringItem() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FixedItemsAdapter adapter = new FixedItemsAdapter(100);
        final GridView<FixedItemsAdapter> grid = new GridView<>(activity);
        grid.setFixedLaneCount(4);
        grid.setItemViewCacheSize(2);
        grid.setItemPrefetchEnabled(true);
        grid.setAdapter(adapter);
        // 4 columns x 1 row visible: height = ITEM_EXTENT - 2 (62px) keeps only one row in view
        // both before and after the -(ITEM_EXTENT + 1) full-row exit step.
        final int viewport = ITEM_EXTENT - 2;
        activity.setContentView(grid, new FrameLayout.LayoutParams(256, viewport));
        layoutView(grid, 256, viewport);
        grid.scrollToPositionWithOffset(8, 0);
        layoutView(grid, 256, viewport);

        final AbstractAdapterView<?, ?> host = grid;
        final LayoutManager<?> layout = host.sceneLayout();
        final AdapterViewManager recycler = layout.getAdapterViewManager();
        assertThat(grid.getFirstVisiblePosition()).isEqualTo(8);
        assertThat(grid.getLastVisiblePosition()).isEqualTo(11);

        // Prefetch entering item 12 into mBound (capacity = 2) before row [8..11] exits.
        assertThat(layout.adjacentPosition(-ITEM_EXTENT)).isEqualTo(12);
        layout.prefetchAdjacent(-ITEM_EXTENT, Long.MAX_VALUE);
        assertThat(boundPositions(recycler)).contains(12);
        final List<?> boundEntries = ReflectionHelpers.getField(recycler, "mBound");
        View prefetched12 = null;
        for (final Object entry : boundEntries) {
            final int pos = ReflectionHelpers.getField(entry, "mPosition");
            if (pos == 12) {
                prefetched12 = ReflectionHelpers.getField(entry, "mView");
            }
        }
        assertThat(prefetched12).isNotNull();

        // Full-row exit (-ITEM_EXTENT - 1) removes row [8..11] while mCells becomes empty;
        // empty-mCells next-position sync must protect prefetched 12 from being evicted by 8..11.
        final int bindsBeforeStep = adapter.mBinds;
        host.scrollForInput(-(ITEM_EXTENT + 1));
        assertThat(grid.getFirstVisiblePosition()).isEqualTo(12);
        assertThat(layout.getViewForPosition(12)).isSameAs(prefetched12);
        // Only the 3 non-prefetched items (13, 14, 15) in the entering row should bind.
        assertThat(adapter.mBinds - bindsBeforeStep).isEqualTo(3);
    }

    @Test
    public void
            recycleDetached_doesNotEvictApproachingOrLandingPrefetchedViewForTrailingNormalView() {
        final FixedItemsAdapter adapter = new FixedItemsAdapter(60);
        // 480px viewport with 64px items gives a 32px out-of-phase exit/entry cadence.
        final int viewport = 480;
        final ListView<FixedItemsAdapter> list = createVerticalList(adapter, viewport);
        list.setItemViewCacheSize(2);
        list.setItemPrefetchEnabled(true);

        final AbstractAdapterView<?, ?> host = list;
        final LayoutManager<?> layout = host.sceneLayout();
        final AdapterViewManager recycler = layout.getAdapterViewManager();

        // Advance slightly into forward motion and set landing zone [8..14] so prefetched 9 and 10
        // carry TIER_LANDING protection in mBound (capacity 2).
        host.scrollForInput(-33);
        layout.setSettlingLandingZone(8, 14);
        assertThat(recycler.prefetch(list, 9, 0, 0, Long.MAX_VALUE)).isTrue();
        assertThat(recycler.prefetch(list, 10, 0, 0, Long.MAX_VALUE)).isTrue();
        assertThat(boundPositions(recycler)).containsExactlyInAnyOrder(9, 10);

        final int bindsBeforeExit = adapter.mBinds;
        // Scroll 32px more: item 0 exits at trailing edge (TIER_NORMAL) before item 9 enters.
        host.scrollForInput(-32);

        // Both protected landing/approaching entries (9 and 10) must remain in mBound without
        // eviction or re-bind; trailing item 0 must bypass mBound into scrap.
        assertThat(boundPositions(recycler)).containsExactlyInAnyOrder(9, 10);
        assertThat(adapter.mBinds).isEqualTo(bindsBeforeExit);
    }

    @Test
    public void fillViewport_reversalIntoCachedView_preservesTrailingExitsWithoutSelfEviction() {
        final FixedItemsAdapter adapter = new FixedItemsAdapter(40);
        final int viewport = ITEM_EXTENT * 3 - 24;
        final ListView<FixedItemsAdapter> list = createVerticalList(adapter, viewport);
        list.setItemViewCacheSize(2);
        list.setItemPrefetchEnabled(false);

        final AbstractAdapterView<?, ?> host = list;
        final LayoutManager<?> layout = host.sceneLayout();
        final AdapterViewManager recycler = layout.getAdapterViewManager();

        // Scroll down past item 0 into [1..4] so item 0 rests in mBound and both 3 and 4 are drawn.
        host.scrollForInput(-(ITEM_EXTENT + 32));
        assertThat(boundPositions(recycler)).contains(0);
        assertThat(layout.getViewForPosition(3)).isNotNull();
        assertThat(layout.getViewForPosition(4)).isNotNull();

        // Reverse back in one step so item 0 re-enters from mBound while trailing items 3 and 4
        // exit; fillViewport headroom must preserve BOTH 3 and 4 in mBound instead of evicting 4.
        host.scrollForInput(ITEM_EXTENT + 32);
        assertThat(boundPositions(recycler)).containsExactlyInAnyOrder(3, 4);

        final int bindsBeforeReEntry = adapter.mBinds;
        host.scrollForInput(-(ITEM_EXTENT + 32));
        assertThat(adapter.mBinds).isEqualTo(bindsBeforeReEntry);
    }

    @Test
    public void recycleDetached_maxValueCacheSizeWithFillBoundHeadroom_doesNotOverflowLimit() {
        final FixedItemsAdapter adapter = new FixedItemsAdapter(40);
        final int viewport = ITEM_EXTENT * 3 - 24;
        final ListView<FixedItemsAdapter> list = createVerticalList(adapter, viewport);
        list.setItemViewCacheSize(Integer.MAX_VALUE);
        list.setItemPrefetchEnabled(false);

        final AbstractAdapterView<?, ?> host = list;
        final LayoutManager<?> layout = host.sceneLayout();
        final AdapterViewManager recycler = layout.getAdapterViewManager();

        host.scrollForInput(-(ITEM_EXTENT + 32));
        assertThat(boundPositions(recycler)).contains(0);

        // Reversal sets mFillBoundHeadroom > 0 while baseLimit == Integer.MAX_VALUE; saturation
        // prevents signed int overflow so exiting trailing views are still admitted to mBound.
        host.scrollForInput(ITEM_EXTENT + 32);
        assertThat(boundPositions(recycler)).contains(3, 4);

        final int bindsBeforeReEntry = adapter.mBinds;
        host.scrollForInput(-(ITEM_EXTENT + 32));
        assertThat(adapter.mBinds).isEqualTo(bindsBeforeReEntry);
    }

    private static List<Integer> boundPositions(final AdapterViewManager recycler) {
        final List<?> bound = ReflectionHelpers.getField(recycler, "mBound");
        final List<Integer> positions = new ArrayList<>(bound.size());
        for (final Object entry : bound) {
            positions.add(ReflectionHelpers.getField(entry, "mPosition"));
        }
        return positions;
    }

    private static List<Integer> integerRange(final int start, final int endExclusive) {
        final List<Integer> items = new ArrayList<>(endExclusive - start);
        for (int value = start; value < endExclusive; value++) {
            items.add(value);
        }
        return items;
    }

    private static ListView<FixedItemsAdapter> createVerticalList(
            final FixedItemsAdapter adapter, final int height) {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final ListView<FixedItemsAdapter> list = new ListView<>(activity);
        list.setAdapter(adapter);
        activity.setContentView(list, new FrameLayout.LayoutParams(LIST_BREADTH, height));
        layoutView(list, LIST_BREADTH, height);
        list.scrollToPositionWithOffset(0, 0);
        layoutView(list, LIST_BREADTH, height);
        return list;
    }

    private static void jumpVerticalList(
            final ListView<FixedItemsAdapter> list, final int position, final int height) {
        list.scrollToPositionWithOffset(position, 0);
        layoutView(list, LIST_BREADTH, height);
        assertThat(list.getFirstVisiblePosition()).isEqualTo(position);
    }

    private static void layoutView(final View view, final int width, final int height) {
        final int wSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY);
        final int hSpec = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY);
        view.forceLayout();
        view.measure(wSpec, hSpec);
        view.layout(0, 0, width, height);
    }

    private static final class FixedItemsAdapter extends BaseAdapter {
        private final int mCount;
        private int mBinds;

        private FixedItemsAdapter(final int count) {
            mCount = count;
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
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            mBinds++;
            final View item = convertView != null ? convertView : new View(parent.getContext());
            item.setLayoutParams(new ViewGroup.LayoutParams(LIST_BREADTH, ITEM_EXTENT));
            item.setContentDescription("item-" + position);
            return item;
        }
    }

    private static final class TypedTilesAdapter extends IncrementalAdapter {
        private final int mCount;
        private int mBinds;
        private int mCreates;

        private TypedTilesAdapter(final int count) {
            mCount = count;
        }

        @Override
        public boolean hasStableIds() {
            return true;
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
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(final int position) {
            return position % 3 == 0 ? 0 : 1;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            mBinds++;
            final View tile;
            if (convertView == null) {
                mCreates++;
                tile = new View(parent.getContext());
                tile.setTag(getItemViewType(position));
            } else {
                assertThat(convertView.getTag()).isEqualTo(getItemViewType(position));
                tile = convertView;
            }
            tile.setContentDescription("tile-" + position);
            return tile;
        }
    }

    private static final class LifecycleRow extends View implements RowLifecycle {
        private final List<String> mEvents = new ArrayList<>();
        private Runnable mOnUnbind;

        private LifecycleRow(final Context context) {
            super(context);
        }

        @Override
        public void onRowUnbound() {
            mEvents.add("unbind");
            if (mOnUnbind != null) {
                final Runnable callback = mOnUnbind;
                mOnUnbind = null;
                callback.run();
            }
        }

        @Override
        public void onRowReleased() {
            mEvents.add("release");
        }
    }

    private static final class LifecycleRowsAdapter extends BaseAdapter {
        private final int mCount;
        private final boolean mDistinctTypes;
        private LifecycleRow mLastCreated;

        private LifecycleRowsAdapter(final int count, final boolean distinctTypes) {
            mCount = count;
            mDistinctTypes = distinctTypes;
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
        public int getViewTypeCount() {
            return mDistinctTypes ? 2 : 1;
        }

        @Override
        public int getItemViewType(final int position) {
            return mDistinctTypes ? (position & 1) : 0;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final LifecycleRow row;
            if (convertView instanceof LifecycleRow) {
                row = (LifecycleRow) convertView;
            } else {
                row = new LifecycleRow(parent.getContext());
                row.setLayoutParams(new ViewGroup.LayoutParams(LIST_BREADTH, ITEM_EXTENT));
                mLastCreated = row;
            }
            row.mEvents.add("bind " + position);
            return row;
        }
    }

    private static final class MutableIncrementalAdapter extends IncrementalAdapter {
        private int mCount;

        private MutableIncrementalAdapter(final int count) {
            mCount = count;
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
            final View item = convertView != null ? convertView : new View(parent.getContext());
            item.setLayoutParams(new ViewGroup.LayoutParams(LIST_BREADTH, ITEM_EXTENT));
            return item;
        }
    }

    private static final class AspectAdapter extends BaseAdapter implements ItemAspectRatios {
        private final int mCount;
        private int mBinds;

        private AspectAdapter(final int count) {
            mCount = count;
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
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public float getItemAspectRatio(final int position) {
            return 1.0f;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            mBinds++;
            final View item = convertView != null ? convertView : new View(parent.getContext());
            item.setContentDescription("tile-" + position);
            return item;
        }
    }

    private static final class AsyncLifecycleAdapter extends AsyncListAdapter<Integer> {
        private AsyncLifecycleAdapter() {
            super(Runnable::run);
        }

        @Override
        protected long getStableId(final Integer item) {
            return item % 1000;
        }

        @Override
        protected boolean areContentsTheSame(final Integer previous, final Integer next) {
            return previous.equals(next);
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final LifecycleRow row =
                    convertView instanceof LifecycleRow
                            ? (LifecycleRow) convertView
                            : new LifecycleRow(parent.getContext());
            row.setLayoutParams(new ViewGroup.LayoutParams(LIST_BREADTH, ITEM_EXTENT));
            row.mEvents.add("bind " + position);
            return row;
        }
    }

    private static final class SharedLifecycleRowsAdapter extends BaseAdapter
            implements SharedRowPoolProvider {
        private final SharedRowPool mPool;
        private final int mCount;

        private SharedLifecycleRowsAdapter(final SharedRowPool pool, final int count) {
            mPool = pool;
            mCount = count;
        }

        @Override
        public SharedRowPool getSharedRowPool(final int viewType) {
            return mPool;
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
            final LifecycleRow row =
                    convertView instanceof LifecycleRow
                            ? (LifecycleRow) convertView
                            : new LifecycleRow(parent.getContext());
            row.mEvents.add("bind " + position);
            return row;
        }
    }

    private static final class HorizontalFixedItemsAdapter extends BaseAdapter {
        private final int mCount;

        private HorizontalFixedItemsAdapter(final int count) {
            mCount = count;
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
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View item = convertView != null ? convertView : new View(parent.getContext());
            item.setLayoutParams(new ViewGroup.LayoutParams(ITEM_EXTENT, LIST_BREADTH));
            item.setContentDescription("hitem-" + position);
            return item;
        }
    }

    private static final class FixedExtentItemsAdapter extends BaseAdapter
            implements FixedItemExtentProvider {
        private final int mCount;
        private int mBinds;

        private FixedExtentItemsAdapter(final int count) {
            mCount = count;
        }

        @Override
        public int getFixedItemExtent(final ViewGroup parent, final boolean vertical) {
            return ITEM_EXTENT;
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
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            mBinds++;
            final View item = convertView != null ? convertView : new View(parent.getContext());
            item.setLayoutParams(new ViewGroup.LayoutParams(LIST_BREADTH, ITEM_EXTENT));
            item.setContentDescription("fixed-" + position);
            return item;
        }
    }

    private static final class ConfigurableTypeLifecycleAdapter extends BaseAdapter {
        private final int mCount;
        private int mTypeOverridePos = LayoutManager.INVALID_POSITION;
        private int mTypeOverrideValue;
        private Runnable mOnTypeRead;

        private ConfigurableTypeLifecycleAdapter(final int count) {
            mCount = count;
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
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(final int position) {
            if (mOnTypeRead != null) {
                final Runnable callback = mOnTypeRead;
                mOnTypeRead = null;
                callback.run();
            }
            return position == mTypeOverridePos ? mTypeOverrideValue : 0;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final LifecycleRow row =
                    convertView instanceof LifecycleRow
                            ? (LifecycleRow) convertView
                            : new LifecycleRow(parent.getContext());
            row.mEvents.add("bind " + position);
            return row;
        }
    }
}
