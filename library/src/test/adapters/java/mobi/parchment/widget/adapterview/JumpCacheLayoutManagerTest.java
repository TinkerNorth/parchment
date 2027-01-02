// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Random;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.SnapSettleTest.SettleGridPatternView;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
public final class JumpCacheLayoutManagerTest {
    private static final int WIDTH = 192;
    private static final int HEIGHT = 128;
    private static final int COUNT = 1200;
    private static final int PAGE = 3;
    private static final int FAR = 900;
    private static final int NEAR = 60;
    private final Tiles mTiles = new Tiles();
    private SettleGridPatternView mGrid;
    private int mWindow;

    @Before
    public void setUp() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        mGrid = (SettleGridPatternView) View.inflate(activity, R.layout.jump_cache_carousel, null);
        mGrid.addGridPatternGroupDefinition(
                Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 2, 2),
                        new GridPatternItemDefinition(0, 2, 1, 1),
                        new GridPatternItemDefinition(1, 2, 1, 1)));
        mGrid.setItemViewCacheSize(2);
        mGrid.setItemPrefetchEnabled(true);
        mGrid.setAdapter(mTiles);
        activity.setContentView(mGrid, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        layout();
        jump(COUNT - PAGE);
        mWindow = mGrid.getChildCount();
        mGrid.setItemViewCacheSize(mWindow);
    }

    @Test
    public void aPrefetchedPageReversalBindsOnlyEnteringTilesWithinTheTwoTileCache() {
        mGrid.setItemViewCacheSize(2);
        moveFrames(-8, 12);
        moveFrames(8, 12);
        final LayoutManager<?> manager = mGrid.getLayoutManager();
        final View upperTile = manager.getViewForPosition(COUNT - 2);
        final View lowerTile = manager.getViewForPosition(COUNT - 1);
        final int initialBinds = mTiles.mBinds;
        moveFrames(-8, 24);
        assertThat(manager.getViewForPosition(COUNT - 2)).isNull();
        assertThat(manager.getViewForPosition(COUNT - 1)).isNull();
        moveFrames(8, 24);
        assertTiles(COUNT - PAGE);
        assertThat(mTiles.mBinds - initialBinds).isLessThanOrEqualTo(3);
        assertThat(manager.getViewForPosition(COUNT - 2)).isSameAs(upperTile);
        assertThat(manager.getViewForPosition(COUNT - 1)).isSameAs(lowerTile);
    }

    @Test
    public void aPartlyDrawnGroupPrefetchesAnEnteringTileOnceBeforeItIsVisible() {
        mGrid.setItemViewCacheSize(2);
        moveFrames(-8, 15);
        final LayoutManager<?> manager = mGrid.getLayoutManager();
        assertThat(manager.mPrefetch.adjacentPosition(-8))
                .isEqualTo(LayoutManager.INVALID_POSITION);
        final AbstractAdapterView<?, ?> host = mGrid;
        host.scrollForInput(-8);
        assertThat(manager.mPrefetch.adjacentPosition(-8)).isOne();
        final int beforePrefetch = mTiles.mBinds;
        manager.mPrefetch.prefetchAdjacent(-8, Long.MAX_VALUE);
        manager.mPrefetch.prefetchAdjacent(-8, Long.MAX_VALUE);
        assertThat(mTiles.mBinds - beforePrefetch).isOne();
        assertThat(manager.getViewForPosition(1)).isNull();
        host.scrollForInput(-8);
        assertThat(mTiles.mBinds - beforePrefetch).isEqualTo(2);
        assertThat(manager.getViewForPosition(1).getContentDescription())
                .isEqualTo(mTiles.label(1));
        assertThat(manager.getViewForPosition(2).getContentDescription())
                .isEqualTo(mTiles.label(2));
    }

    @Test
    public void pairedPrefetchBindsBothMissingTilesOnceAndReusesThemOnEntry() {
        mGrid.setItemPrefetchCount(2);
        mGrid.setItemViewCacheSize(8);
        enterPairOnNextStep();
        final LayoutManager<?> manager = mGrid.getLayoutManager();
        final int before = mTiles.mBinds;
        manager.mPrefetch.prefetchAdjacent(-8, Long.MAX_VALUE);
        assertThat(mTiles.mBinds - before).isEqualTo(2);
        manager.mPrefetch.prefetchAdjacent(-8, Long.MAX_VALUE);
        assertThat(mTiles.mBinds - before).isEqualTo(2);
        assertThat(manager.getViewForPosition(1)).isNull();
        assertThat(manager.getViewForPosition(2)).isNull();
        ((AbstractAdapterView<?, ?>) mGrid).scrollForInput(-8);
        assertThat(mTiles.mBinds - before).isEqualTo(2);
        assertThat(manager.getViewForPosition(2)).isNotNull();
    }

    @Test
    public void aSecondCandidateCannotEvictTheFirstEvenAcrossCallbacks() {
        mGrid.setItemPrefetchCount(2);
        mGrid.setItemViewCacheSize(1);
        enterPairOnNextStep();
        final int before = mTiles.mBinds;
        final LayoutManager<?> manager = mGrid.getLayoutManager();
        manager.mPrefetch.prefetchAdjacent(-8, Long.MAX_VALUE);
        manager.mPrefetch.prefetchAdjacent(-8, Long.MAX_VALUE);
        assertThat(mTiles.mBinds - before).isOne();
    }

    @Test
    public void preparingAMissingTileCannotEvictItsAlreadyCachedEnteringSibling() {
        mGrid.setItemPrefetchCount(2);
        mGrid.setItemViewCacheSize(2);
        enterPairOnNextStep();
        final LayoutManager<?> manager = mGrid.getLayoutManager();
        final AdapterViewManager recycler = manager.getAdapterViewManager();
        final int spec = View.MeasureSpec.makeMeasureSpec(HEIGHT / 2, View.MeasureSpec.EXACTLY);
        final View sibling = recycler.getView(mGrid, 2, spec, spec);
        recycler.recycleDetached(sibling);
        recycler.recycleDetached(recycler.getView(mGrid, NEAR, spec, spec));
        final int before = mTiles.mBinds;
        manager.mPrefetch.prefetchAdjacent(-8, Long.MAX_VALUE);
        // Kinematic Belady-OPT evicts far NEAR instead of entering sibling 2, prefetching 1 early.
        assertThat(mTiles.mBinds - before).isOne();
        assertThat(manager.getViewForPosition(1)).isNull();
        final int afterPrefetch = mTiles.mBinds;
        ((AbstractAdapterView<?, ?>) mGrid).scrollForInput(-8);
        assertThat(mTiles.mBinds).isEqualTo(afterPrefetch);
        assertThat(manager.getViewForPosition(1)).isNotNull();
        assertThat(manager.getViewForPosition(2)).isSameAs(sibling);
    }

    @Test
    public void preparingAMissingTileSkipsPrefetchWhenOnlyEnteringSiblingFitsInCache() {
        mGrid.setItemPrefetchCount(2);
        mGrid.setItemViewCacheSize(1);
        enterPairOnNextStep();
        final LayoutManager<?> manager = mGrid.getLayoutManager();
        final AdapterViewManager recycler = manager.getAdapterViewManager();
        final int spec = View.MeasureSpec.makeMeasureSpec(HEIGHT / 2, View.MeasureSpec.EXACTLY);
        final View sibling = recycler.getView(mGrid, 2, spec, spec);
        recycler.recycleDetached(sibling);
        final int before = mTiles.mBinds;
        manager.mPrefetch.prefetchAdjacent(-8, Long.MAX_VALUE);
        assertThat(mTiles.mBinds).isEqualTo(before);
        ((AbstractAdapterView<?, ?>) mGrid).scrollForInput(-8);
        assertThat(mTiles.mBinds - before).isOne();
        assertThat(manager.getViewForPosition(2)).isSameAs(sibling);
    }

    @Test
    public void pairedPrefetchKeepsBothReturningBindings() {
        mGrid.setItemPrefetchCount(2);
        aPrefetchedPageReversalBindsOnlyEnteringTilesWithinTheTwoTileCache();
    }

    @Test
    public void disablingPrefetchAndReenablingWithTheBooleanRestoresASingleCandidate() {
        mGrid.setItemPrefetchCount(2);
        mGrid.setItemViewCacheSize(8);
        enterPairOnNextStep();
        final int before = mTiles.mBinds;
        final LayoutManager<?> manager = mGrid.getLayoutManager();
        mGrid.setItemPrefetchCount(0);
        manager.mPrefetch.prefetchAdjacent(-8, Long.MAX_VALUE);
        assertThat(mTiles.mBinds).isEqualTo(before);
        mGrid.setItemPrefetchEnabled(true);
        manager.mPrefetch.prefetchAdjacent(-8, Long.MAX_VALUE);
        assertThat(mTiles.mBinds - before).isOne();
    }

    @Test(expected = IllegalArgumentException.class)
    public void aThirdCandidateIsRejected() {
        mGrid.setItemPrefetchCount(3);
    }

    @Test(expected = IllegalArgumentException.class)
    public void aNegativeCandidateCountIsRejected() {
        mGrid.setItemPrefetchCount(-1);
    }

    private void enterPairOnNextStep() {
        moveFrames(-8, 15);
        ((AbstractAdapterView<?, ?>) mGrid).scrollForInput(-8);
        assertThat(mGrid.getLayoutManager().mPrefetch.adjacentPosition(-8)).isOne();
    }

    @Test
    public void aRetypedTileAtTheReversalEdgeGetsItsNewBinding() {
        mGrid.setItemViewCacheSize(2);
        moveFrames(-8, 24);
        final int position = COUNT - 1;
        final LayoutManager<?> manager = mGrid.getLayoutManager();
        assertThat(manager.getViewForPosition(position)).isNull();
        mTiles.mChanged = position;
        mTiles.notifyItemRangeChanged(position, 1, null);
        moveFrames(8, 1);
        final View tile = manager.getViewForPosition(position);
        assertThat(tile.getTag()).isEqualTo(2);
        assertThat(tile.getContentDescription()).isEqualTo(mTiles.label(position));
    }

    private void moveFrames(final int displacement, final int count) {
        final AbstractAdapterView<?, ?> host = mGrid;
        for (int frame = 0; frame < count; frame++) {
            host.scrollForInput(displacement);
            mGrid.getLayoutManager().mPrefetch.prefetchAdjacent(displacement, Long.MAX_VALUE);
        }
    }

    @Test
    public void twoAlternatingDestinationsReuseTheirBindingsWithinOneDetachedWindow() {
        final int initialBinds = mTiles.mBinds;
        for (int index = 0; index < 16; index++) {
            final int target = index % 2 == 0 ? FAR : NEAR;
            jump(target);
            assertRetainedBudget(mWindow);
        }
        assertThat(mTiles.mBinds - initialBinds).isEqualTo(2 * mWindow);
    }

    @Test
    public void aBudgetForTwoDetachedWindowsKeepsBothOlderDestinations() {
        mGrid.setItemViewCacheSize(2 * mWindow);
        final int third = FAR - COUNT / 4;
        jump(NEAR);
        jump(FAR);
        jump(third);
        final int binds = mTiles.mBinds;
        jump(NEAR);
        jump(FAR);
        jump(third);
        assertThat(mTiles.mBinds).isEqualTo(binds);
        assertRetainedBudget(2 * mWindow);
    }

    @Test
    public void randomJumpsRebindMissesAndStopCreatingTilesOnceTheBudgetIsFull() {
        final Random positions = new Random(46);
        jump(NEAR);
        jump(FAR);
        final int creates = mTiles.mCreates;
        for (int index = 0; index < 32; index++) {
            final int page = positions.nextInt(COUNT / PAGE);
            jump(page * PAGE);
            assertRetainedBudget(mWindow);
        }
        assertThat(mTiles.mCreates).isEqualTo(creates);
    }

    @Test
    public void alternatingJumpsKeepTwoWarmBindingsWithoutCreatingMoreTiles() {
        mGrid.setItemViewCacheSize(2);
        moveFrames(-8, 12);
        moveFrames(8, 12);
        final int binds = mTiles.mBinds;
        final int creates = mTiles.mCreates;
        for (int step = 0; step < 16; step++) {
            jump(step % 2 == 0 ? FAR : NEAR);
            assertRetainedBudget(2);
        }
        assertThat(mTiles.mBinds - binds).isEqualTo(20);
        assertThat(mTiles.mCreates).isEqualTo(creates);
        assertThat(creates).isEqualTo(mWindow + 2);
    }

    @Test
    public void randomJumpsUseWarmDonorsWithoutIncreasingTheTwoTileBudget() {
        mGrid.setItemViewCacheSize(2);
        moveFrames(-8, 12);
        moveFrames(8, 12);
        final int binds = mTiles.mBinds;
        final int creates = mTiles.mCreates;
        final Random positions = new Random(46);
        for (int step = 0; step < 32; step++) {
            jump(positions.nextInt(COUNT / PAGE) * PAGE);
            assertRetainedBudget(2);
        }
        assertThat(mTiles.mBinds - binds).isEqualTo(93);
        assertThat(mTiles.mCreates).isEqualTo(creates);
        assertThat(creates).isEqualTo(mWindow + 2);
    }

    @Test
    public void aFractionOfAWindowContinuesToRecycleTheOutgoingTilesByType() {
        mGrid.setItemViewCacheSize(2);
        jump(NEAR);
        jump(FAR);
        final int binds = mTiles.mBinds;
        final int creates = mTiles.mCreates;
        jump(NEAR);
        assertThat(mTiles.mBinds - binds).isEqualTo(mWindow);
        assertThat(mTiles.mCreates).isEqualTo(creates);
    }

    @Test
    public void aTransientOutgoingTileIsDroppedWhileItsSiblingsKeepTheirBindings() {
        jump(NEAR);
        final View tile = mGrid.getLayoutManager().getViewForPosition(NEAR);
        tile.setHasTransientState(true);
        jump(FAR);
        final int binds = mTiles.mBinds;
        jump(NEAR);
        assertThat(mTiles.mBinds - binds).isOne();
        assertThat(mGrid.getLayoutManager().getViewForPosition(NEAR)).isNotSameAs(tile);
    }

    @Test
    public void aCachedTileThatAcquiresTransientStateIsDiscardedOnReturn() {
        jump(NEAR);
        final View tile = mGrid.getLayoutManager().getViewForPosition(NEAR);
        jump(FAR);
        tile.setHasTransientState(true);
        jump(NEAR);
        assertThat(mGrid.getLayoutManager().getViewForPosition(NEAR)).isNotSameAs(tile);
    }

    @Test
    public void aChangedAndRetypedDetachedTileIsReboundByTheCorrectAdapterType() {
        jump(NEAR);
        jump(FAR);
        mTiles.mChanged = NEAR;
        mTiles.notifyItemRangeChanged(NEAR, 1, null);
        jump(NEAR);
        final View view = mGrid.getLayoutManager().getViewForPosition(NEAR);
        assertThat(view.getTag()).isEqualTo(mTiles.getItemViewType(NEAR));
    }

    @Test
    public void aLegacyFullRefreshRebindsTheDrawnWindowEvenWithCacheSpace() {
        mTiles.mStable = false;
        jump(NEAR);
        mTiles.mRevision++;
        mTiles.notifyDataSetChanged();
        layout();
        assertTiles(NEAR);
    }

    @Test
    public void alternatingJumpsReuseOneBindingWhenOnlyFourTilesHaveBeenCreated() {
        final int initialBinds = warmFourTilesWithoutPrefetch();
        for (int step = 0; step < 16; step++) {
            jump(step % 2 == 0 ? FAR : NEAR);
            assertFourLiveViews();
        }
        assertThat(mTiles.mBinds - initialBinds).isEqualTo(34);
    }

    @Test
    public void oneWayJumpsBindThreeNewPositionsWithoutCreatingAFifthTile() {
        final int initialBinds = warmFourTilesWithoutPrefetch();
        for (int page = 1; page <= 16; page++) {
            jump(30 * page);
            assertFourLiveViews();
        }
        assertThat(mTiles.mBinds - initialBinds).isEqualTo(48);
    }

    private int warmFourTilesWithoutPrefetch() {
        mGrid.setItemViewCacheSize(2);
        mGrid.setItemPrefetchEnabled(false);
        moveFrames(-8, 12);
        moveFrames(8, 12);
        assertFourLiveViews();
        return mTiles.mBinds;
    }

    private void assertFourLiveViews() {
        assertThat(mTiles.mCreates).isEqualTo(4);
        assertThat(mGrid.getChildCount()).isEqualTo(PAGE);
        final int[] types = new int[PAGE];
        for (int index = 0; index < PAGE; index++) {
            final View tile = mGrid.getChildAt(index);
            final int position = mGrid.getPositionForView(tile);
            types[index] = mTiles.getItemViewType(position);
        }
        assertThat(types).containsExactlyInAnyOrder(0, 1, 1);
        final AdapterViewManager recycler = mGrid.getLayoutManager().getAdapterViewManager();
        final List<?> retained = recycler.boundEntriesForTest();
        assertThat(retained).hasSize(1);
        final int retainedType = ReflectionHelpers.getField(retained.get(0), "mType");
        assertThat(retainedType).isZero();
        assertRetainedBudget(1);
    }

    private void assertRetainedBudget(final int budget) {
        final AdapterViewManager recycler = mGrid.getLayoutManager().getAdapterViewManager();
        final List<?> bound = recycler.boundEntriesForTest();
        final List<?> pools = recycler.scrapPoolsForTest();
        int detached = bound.size();
        for (final Object pool : pools) {
            final Collection<?> scrap = ReflectionHelpers.getField(pool, "mViews");
            detached += scrap.size();
        }
        assertThat(detached).isLessThanOrEqualTo(budget);
    }

    private void jump(final int target) {
        mGrid.setSelection(target);
        layout();
        assertTiles(target);
    }

    private void assertTiles(final int target) {
        final LayoutManager<?> manager = mGrid.getLayoutManager();
        assertThat(manager.getViewForPosition(target).getLeft()).isZero();
        for (int index = 0; index < mGrid.getChildCount(); index++) {
            final View tile = mGrid.getChildAt(index);
            final int position = mGrid.getPositionForView(tile);
            assertThat(tile.getContentDescription().toString()).isEqualTo(mTiles.label(position));
        }
    }

    private void layout() {
        final int width = View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY);
        final int height = View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY);
        mGrid.forceLayout();
        mGrid.measure(width, height);
        mGrid.layout(0, 0, WIDTH, HEIGHT);
    }

    private static final class Tiles extends IncrementalAdapter {
        private int mBinds;
        private int mCreates;
        private int mRevision;
        private int mChanged = -1;
        private boolean mStable = true;

        @Override
        public boolean hasStableIds() {
            return mStable;
        }

        @Override
        public int getCount() {
            return COUNT;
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
            return PAGE;
        }

        @Override
        public int getItemViewType(final int position) {
            if (position == mChanged) return 2;
            return position % PAGE == 0 ? 0 : 1;
        }

        private String label(final int position) {
            return position + "/" + mRevision + "/" + getItemViewType(position);
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            mBinds++;
            final int type = getItemViewType(position);
            final View tile;
            if (convertView == null) {
                mCreates++;
                tile = new View(parent.getContext());
                tile.setTag(type);
            } else {
                assertThat(convertView.getTag()).isEqualTo(type);
                assertThat(convertView.hasTransientState()).isFalse();
                tile = convertView;
            }
            tile.setContentDescription(label(position));
            return tile;
        }
    }
}
