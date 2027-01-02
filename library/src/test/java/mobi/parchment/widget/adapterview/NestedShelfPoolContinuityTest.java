// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public final class NestedShelfPoolContinuityTest extends NestedShelfPoolTestSupport {

    @Test
    public void sharedRowPoolDonorsInBoundJumpAndScrapSurviveClearAndSetAdapter() {
        final SharedRowPool pool = new SharedRowPool(6);
        final AdapterViewManager first = new AdapterViewManager();
        first.setAdapter(new SharedLifecycleAdapter(pool, 10));
        first.setItemViewCacheSize(2);

        final LifecycleRow boundRow = (LifecycleRow) first.getView(mRoot, 0, 0, 0);
        final LifecycleRow jumpTargetRow = (LifecycleRow) first.getView(mRoot, 1, 0, 0);
        final LifecycleRow jumpScrapRow = (LifecycleRow) first.getView(mRoot, 2, 0, 0);
        first.recycleDetached(boundRow);
        first.beginJump(2, true);
        first.keepJumpTarget(jumpTargetRow);
        // While a jump is active, recycle() places the unbound shared donor into local mScrap.
        first.recycle(jumpScrapRow);
        assertThat(jumpScrapRow.mEvents).containsExactly("bind 2", "unbind");

        first.clearRecycledViews();
        assertThat(boundRow.mEvents).containsExactly("bind 0", "unbind");
        assertThat(jumpTargetRow.mEvents).containsExactly("bind 1", "unbind");
        // Crucial: jumpScrapRow was already unbound in mScrap; clearRecycledViews must not unbind
        // it a second time or release it.
        assertThat(jumpScrapRow.mEvents).containsExactly("bind 2", "unbind");

        final AdapterViewManager sibling = new AdapterViewManager();
        sibling.setAdapter(new SharedLifecycleAdapter(pool, 10));
        final LifecycleRow reusedA = (LifecycleRow) sibling.getView(mRoot, 4, 0, 0);
        final LifecycleRow reusedB = (LifecycleRow) sibling.getView(mRoot, 5, 0, 0);
        final LifecycleRow reusedC = (LifecycleRow) sibling.getView(mRoot, 6, 0, 0);
        assertThat(List.of(reusedA, reusedB, reusedC))
                .containsExactlyInAnyOrder(boundRow, jumpTargetRow, jumpScrapRow);

        // Replacing the adapter on sibling returns cached and detached rows to the shared pool.
        sibling.recycleDetached(reusedA);
        sibling.setAdapter(new SharedLifecycleAdapter(pool, 10));
        assertThat(reusedA.mEvents).doesNotContain("release");
        assertThat(reusedB.mEvents).doesNotContain("release");
        assertThat(reusedC.mEvents).doesNotContain("release");

        final AdapterViewManager third = new AdapterViewManager();
        third.setAdapter(new SharedLifecycleAdapter(pool, 10));
        assertThat(third.getView(mRoot, 7, 0, 0)).isIn(reusedA, reusedB, reusedC);
        pool.close();
    }

    @Test
    public void sharedRowPoolDonorsReleaseWhenTransientOrStillAttachedOrPoolClosedOnUnbind() {
        final SharedRowPool pool = new SharedRowPool(4);
        final AdapterViewManager manager = new AdapterViewManager();
        manager.setAdapter(new SharedLifecycleAdapter(pool, 10));
        manager.setItemViewCacheSize(3);

        final LifecycleRow transientRow = (LifecycleRow) manager.getView(mRoot, 0, 0, 0);
        final LifecycleRow attachedRow = (LifecycleRow) manager.getView(mRoot, 1, 0, 0);
        final LifecycleRow closingRow = (LifecycleRow) manager.getView(mRoot, 2, 0, 0);
        mRoot.addView(attachedRow);
        manager.recycleDetached(transientRow);
        manager.recycleDetached(closingRow);
        transientRow.setHasTransientState(true);
        closingRow.mOnUnbind = pool::close;

        manager.setAdapter(null);

        assertThat(transientRow.mEvents).containsExactly("bind 0", "unbind", "release");
        assertThat(attachedRow.mEvents).containsExactly("bind 1", "unbind", "release");
        assertThat(closingRow.mEvents).containsExactly("bind 2", "unbind", "release");

        final AdapterViewManager sibling = new AdapterViewManager();
        sibling.setAdapter(new SharedLifecycleAdapter(pool, 10));
        assertThat(sibling.getView(mRoot, 3, 0, 0)).isNotIn(transientRow, attachedRow, closingRow);
    }

    @Test
    public void sharedRowPoolDonorsSurviveDetachTrimScrapAndUpdateScrap() {
        // 1) detach() returns BOTH RowLifecycle and non-RowLifecycle shared rows in mScrap.
        final SharedRowPool detachPool = new SharedRowPool(4);
        final AdapterViewManager plainHost = new AdapterViewManager();
        plainHost.setAdapter(new PlainSharedAdapter(detachPool, 10));
        final View plainView = plainHost.getView(mRoot, 0, 0, 0);
        plainHost.beginJump(2, true);
        plainHost.recycle(plainView); // Stays in local mScrap while jump is active.
        plainHost.detach();
        final AdapterViewManager plainSibling = new AdapterViewManager();
        plainSibling.setAdapter(new PlainSharedAdapter(detachPool, 10));
        assertThat(plainSibling.getView(mRoot, 3, 0, 0)).isSameAs(plainView);
        detachPool.close();

        // 2) trimScrap() on finishJump() returns overflow shared donors back to SharedRowPool.
        final SharedRowPool trimPool = new SharedRowPool(8);
        final AdapterViewManager jumpHost = new AdapterViewManager();
        jumpHost.setAdapter(new SharedLifecycleAdapter(trimPool, 12));
        jumpHost.setItemViewCacheSize(1);
        final List<LifecycleRow> jumpRows = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            jumpRows.add((LifecycleRow) jumpHost.getView(mRoot, i, 0, 0));
        }
        jumpHost.beginJump(7, true);
        for (final LifecycleRow row : jumpRows) {
            jumpHost.recycle(row);
        }
        // finishJump() trims mScrap down to capacity; overflow shared rows must enter trimPool.
        jumpHost.finishJump();
        for (final LifecycleRow row : jumpRows) {
            assertThat(row.mEvents).doesNotContain("release");
            assertThat(consecutiveUnbinds(row.mEvents)).isZero();
        }
        final AdapterViewManager trimSibling = new AdapterViewManager();
        trimSibling.setAdapter(new SharedLifecycleAdapter(trimPool, 12));
        assertThat(trimSibling.getView(mRoot, 0, 0, 0)).isIn(jumpRows);
        trimPool.close();

        // 3) mUpdateScrap returns shared donors on clearRecycledViews() and setAdapter().
        final SharedRowPool updatePool = new SharedRowPool(4);
        final AdapterViewManager updateHost = new AdapterViewManager();
        updateHost.setAdapter(new SharedLifecycleAdapter(updatePool, 10));
        final LifecycleRow updateA = (LifecycleRow) updateHost.getView(mRoot, 0, 0, 0);
        final LifecycleRow updateB = (LifecycleRow) updateHost.getView(mRoot, 1, 0, 0);
        final RangeUpdate insertTail = new RangeUpdate(RangeUpdate.Kind.INSERT, 8, 1, 0, null);
        updateHost.scrapForUpdate(updateA, insertTail);
        updateHost.clearRecycledViews();
        assertThat(updateA.mEvents).containsExactly("bind 0", "unbind");

        updateHost.scrapForUpdate(updateB, insertTail);
        updateHost.setAdapter(new SharedLifecycleAdapter(updatePool, 10));
        assertThat(updateB.mEvents).containsExactly("bind 1", "unbind");

        final AdapterViewManager updateSibling = new AdapterViewManager();
        updateSibling.setAdapter(new SharedLifecycleAdapter(updatePool, 10));
        final View gotA = updateSibling.getView(mRoot, 4, 0, 0);
        final View gotB = updateSibling.getView(mRoot, 5, 0, 0);
        assertThat(List.of(gotA, gotB)).containsExactlyInAnyOrder(updateA, updateB);
        updatePool.close();
    }

    @Test
    public void swapAdapterPreservesScrapAndTransfersBoundAndDrawnViewsWithZeroNewCreates() {
        final HorizontalShelf shelf = attachShelf();
        shelf.setItemViewCacheSize(2);
        final LifecycleCardAdapter first = new LifecycleCardAdapter(20, 1);
        final LifecycleCardAdapter second = new LifecycleCardAdapter(20, 1);

        shelf.setAdapter(first);
        layoutShelf(shelf);
        // 240px viewport with 64px cards draws 4 cards (positions 0..3 -> 0..256).
        assertThat(first.mCreates).isEqualTo(4);
        final List<LifecycleRow> initialRows = new ArrayList<>(first.mCreatedRows);

        // Scroll right past card 0's trailing edge (64 + 8 = 72px) so position 0 moves into mBound
        // and positions 1..4 remain drawn (-8..248 covers the 240px viewport with 4 drawn cards).
        host(shelf).scrollForInput(-(CARD_WIDTH + 8));
        assertThat(first.mCreates).isEqualTo(5);
        initialRows.add(first.mCreatedRows.get(4));
        assertThat(initialRows.get(0).getParent()).isNull();

        // Swap to a compatible adapter with preserveRecycledViews = true.
        shelf.swapAdapter(second, true);
        layoutShelf(shelf);

        assertThat(second.mCreates).isZero();
        for (final LifecycleRow row : initialRows) {
            assertThat(row.mEvents).doesNotContain("release");
            assertThat(consecutiveUnbinds(row.mEvents)).isZero();
        }
        assertThat(shelf.getChildCount()).isEqualTo(4);
        for (int index = 0; index < shelf.getChildCount(); index++) {
            assertThat(shelf.getChildAt(index)).isIn(initialRows);
        }
    }

    @Test
    public void swapAdapterClearsScrapWhenDisabledOrTypeCountMismatchesOrAdapterIsNull() {
        final HorizontalShelf shelf = attachShelf();
        final LifecycleCardAdapter oneType = new LifecycleCardAdapter(20, 1);
        final LifecycleCardAdapter sameTypeDisabled = new LifecycleCardAdapter(20, 1);
        final LifecycleCardAdapter twoTypes = new LifecycleCardAdapter(20, 2);

        shelf.setAdapter(oneType);
        layoutShelf(shelf);
        final List<LifecycleRow> firstRows = new ArrayList<>(oneType.mCreatedRows);

        shelf.swapAdapter(sameTypeDisabled, false);
        layoutShelf(shelf);
        assertThat(sameTypeDisabled.mCreates).isEqualTo(4);
        for (final LifecycleRow row : firstRows) {
            assertThat(row.mEvents).endsWith("unbind", "release");
            assertThat(consecutiveUnbinds(row.mEvents)).isZero();
        }

        final List<LifecycleRow> secondRows = new ArrayList<>(sameTypeDisabled.mCreatedRows);
        shelf.swapAdapter(twoTypes, true);
        layoutShelf(shelf);
        assertThat(twoTypes.mCreates).isEqualTo(4);
        for (final LifecycleRow row : secondRows) {
            assertThat(row.mEvents).endsWith("unbind", "release");
            assertThat(consecutiveUnbinds(row.mEvents)).isZero();
        }

        final List<LifecycleRow> thirdRows = new ArrayList<>(twoTypes.mCreatedRows);
        shelf.swapAdapter(null, true);
        for (final LifecycleRow row : thirdRows) {
            assertThat(row.mEvents).endsWith("unbind", "release");
        }
    }

    @Test
    public void swapAdapterPreservesPoolReuseCostEstimateAcrossCompatibleSwap() {
        final AdapterViewManager manager = new AdapterViewManager();
        final LifecycleCardAdapter first = new LifecycleCardAdapter(10, 1);
        final LifecycleCardAdapter second = new LifecycleCardAdapter(10, 1);
        manager.setAdapter(first);
        manager.setItemViewCacheSize(1);
        manager.setItemPrefetchEnabled(true);

        final View firstRow = manager.getView(mRoot, 0, 0, 0);
        manager.recycle(firstRow);
        // Reusing from scrap records a non-zero mReuseCost in the Pool.
        final View reused = manager.getView(mRoot, 1, 0, 0);
        assertThat(reused).isSameAs(firstRow);
        manager.recycle(reused);

        manager.setAdapter(second, true);
        // Because Pool and its reuse-cost EWMA survive the compatible swap, prefetch succeeds
        // immediately against a generous deadline with zero new view creations.
        assertThat(manager.prefetch(mRoot, 2, 0, 0, Long.MAX_VALUE)).isTrue();
        assertThat(second.mCreates).isZero();
        assertThat(manager.getView(mRoot, 2, 0, 0)).isSameAs(firstRow);
    }

    @Test
    public void initializeFirstLayoutAnchorSkipsProbeWhenUnneededAndPreservesAllPlacements() {
        final int padLeft = 12;
        final int padRight = 16;

        // 1) OnScreen, Start, ScrollWithinContent(Start), and reversed Start skip cell-0 probe.
        final SnapPosition[] noProbeModes = {SnapPosition.onScreen, SnapPosition.start};
        for (final SnapPosition mode : noProbeModes) {
            for (final boolean bounded : new boolean[] {false, true}) {
                final ConfiguredHorizontalShelf shelf =
                        ConfiguredHorizontalShelf.create(
                                mRoot.getContext(), mode, bounded, mode != SnapPosition.onScreen);
                shelf.setPadding(padLeft, 0, padRight, 0);
                mRoot.addView(shelf, new FrameLayout.LayoutParams(SHELF_WIDTH, CARD_HEIGHT));
                final LifecycleCardAdapter adapter = new LifecycleCardAdapter(10, 1);
                shelf.setAdapter(adapter);
                layoutShelf(shelf);
                assertThat(adapter.mBindsForPosZero).isEqualTo(1);
                assertThat(shelf.getChildAt(0).getLeft()).isEqualTo(padLeft);
                mRoot.removeView(shelf);
            }
        }

        // Reversed Start also skips cell-0 probe and aligns item 0 to right edge inside padding.
        final ConfiguredHorizontalShelf reversedStart =
                ConfiguredHorizontalShelf.create(
                        mRoot.getContext(), SnapPosition.start, true, true);
        reversedStart.setPadding(padLeft, 0, padRight, 0);
        reversedStart.setReverseLayout(true);
        mRoot.addView(reversedStart, new FrameLayout.LayoutParams(SHELF_WIDTH, CARD_HEIGHT));
        final LifecycleCardAdapter revAdapter = new LifecycleCardAdapter(10, 1);
        reversedStart.setAdapter(revAdapter);
        layoutShelf(reversedStart);
        assertThat(revAdapter.mBindsForPosZero).isEqualTo(1);
        assertThat(reversedStart.getChildAt(0).getRight()).isEqualTo(SHELF_WIDTH - padRight);
        mRoot.removeView(reversedStart);

        // 2) Center preserves exact padded center placement.
        final ConfiguredHorizontalShelf center =
                ConfiguredHorizontalShelf.create(
                        mRoot.getContext(), SnapPosition.center, false, true);
        center.setPadding(padLeft, 0, padRight, 0);
        mRoot.addView(center, new FrameLayout.LayoutParams(SHELF_WIDTH, CARD_HEIGHT));
        center.setAdapter(new LifecycleCardAdapter(10, 1));
        layoutShelf(center);
        final int expectedCenterLeft =
                padLeft + (SHELF_WIDTH - padLeft - padRight - CARD_WIDTH) / 2;
        assertThat(center.getChildAt(0).getLeft()).isEqualTo(expectedCenterLeft);
        mRoot.removeView(center);

        // 3) End preserves exact end-aligned placement.
        final ConfiguredHorizontalShelf end =
                ConfiguredHorizontalShelf.create(mRoot.getContext(), SnapPosition.end, false, true);
        end.setPadding(padLeft, 0, padRight, 0);
        mRoot.addView(end, new FrameLayout.LayoutParams(SHELF_WIDTH, CARD_HEIGHT));
        end.setAdapter(new LifecycleCardAdapter(10, 1));
        layoutShelf(end);
        assertThat(end.getChildAt(0).getRight()).isEqualTo(SHELF_WIDTH - padRight);
        mRoot.removeView(end);

        // 4) Custom SnapAlignment preserves exact reading-line offset inside padding (depends on
        // cellSize via cellFraction = 0.5).
        final ConfiguredHorizontalShelf aligned =
                ConfiguredHorizontalShelf.create(
                        mRoot.getContext(), SnapPosition.start, false, true);
        aligned.setPadding(padLeft, 0, padRight, 0);
        aligned.setSnapAlignment(new SnapAlignment(0.25, 0.5, 10));
        mRoot.addView(aligned, new FrameLayout.LayoutParams(SHELF_WIDTH, CARD_HEIGHT));
        aligned.setAdapter(new LifecycleCardAdapter(10, 1));
        layoutShelf(aligned);
        // Padded size = 240 - 12 - 16 = 212 -> (long)(212 * 0.25 - 64 * 0.5) + 10 = 31.
        assertThat(aligned.getChildAt(0).getLeft()).isEqualTo(padLeft + 31);
        mRoot.removeView(aligned);

        // 5) stackFromEnd anchors last item at trailing padded edge.
        final ConfiguredHorizontalShelf stacked =
                ConfiguredHorizontalShelf.create(
                        mRoot.getContext(), SnapPosition.onScreen, true, false);
        stacked.setPadding(padLeft, 0, padRight, 0);
        stacked.setStackFromEnd(true);
        mRoot.addView(stacked, new FrameLayout.LayoutParams(SHELF_WIDTH, CARD_HEIGHT));
        stacked.setAdapter(new LifecycleCardAdapter(10, 1));
        layoutShelf(stacked);
        final View lastChild = stacked.getChildAt(stacked.getChildCount() - 1);
        assertThat(lastChild.getTag()).isEqualTo(9L);
        assertThat(lastChild.getRight()).isEqualTo(SHELF_WIDTH - padRight);
        mRoot.removeView(stacked);
    }

    private static final class ConfiguredHorizontalShelf extends ListView<BaseAdapter> {
        private static final ThreadLocal<LayoutManagerAttributes> PENDING_ATTRS =
                new ThreadLocal<>();

        private ConfiguredHorizontalShelf(final Context context) {
            super(context);
        }

        static ConfiguredHorizontalShelf create(
                final Context context,
                final SnapPosition snapPosition,
                final boolean scrollWithinContent,
                final boolean snapToPosition) {
            PENDING_ATTRS.set(
                    new LayoutManagerAttributes(
                            false,
                            snapToPosition,
                            false,
                            0,
                            snapPosition,
                            scrollWithinContent,
                            0,
                            false,
                            false,
                            false));
            try {
                return new ConfiguredHorizontalShelf(context);
            } finally {
                PENDING_ATTRS.remove();
            }
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributeSet) {
            final LayoutManagerAttributes attributes = PENDING_ATTRS.get();
            final AdapterViewManager manager = new AdapterViewManager();
            final ListLayoutManager layout = new ListLayoutManager(this, this, manager, attributes);
            return createAdapterViewInitializer(context, false, manager, layout, false, null, 0);
        }
    }

    private static final class PlainSharedAdapter extends BaseAdapter
            implements SharedRowPoolProvider {
        private final SharedRowPool mPool;
        private final int mCount;

        PlainSharedAdapter(final SharedRowPool pool, final int count) {
            mPool = pool;
            mCount = count;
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
        public SharedRowPool getSharedRowPool(final int viewType) {
            return mPool;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View row = convertView != null ? convertView : new View(parent.getContext());
            row.setLayoutParams(new ViewGroup.LayoutParams(CARD_WIDTH, CARD_HEIGHT));
            return row;
        }
    }
}
