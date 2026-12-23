// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.res.Configuration;
import android.database.DataSetObserver;
import android.os.Bundle;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class NestedShelfPoolContinuityTest {
    private static final int CARD_WIDTH = 64;
    private static final int CARD_HEIGHT = 80;
    private static final int SHELF_WIDTH = 240;
    private static final int OUTER_HEIGHT = 200;
    private static final int BUTTON_ID = 0x10020;

    private FrameLayout mRoot;
    private View mOutsideFocus;

    @Before
    public void setUp() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        mRoot = new FrameLayout(activity);
        activity.setContentView(mRoot);
        mOutsideFocus = new View(activity);
        mOutsideFocus.setFocusableInTouchMode(true);
        mRoot.addView(mOutsideFocus, new FrameLayout.LayoutParams(8, 8));
        mOutsideFocus.requestFocus();
    }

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
    public void shelfStateStoreBindOptInPreservesInnerScrapCoalescesLayoutAndRestoresState() {
        final ShelfStateStore store = new ShelfStateStore();
        final HorizontalShelf shelf = attachShelf();
        shelf.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        final FocusableCardAdapter shelfA = new FocusableCardAdapter(30, 100);
        final FocusableCardAdapter shelfB = new FocusableCardAdapter(30, 200);

        shelf.mRequestLayoutCount = 0;
        store.bind(1L, shelf, shelfA, true);
        assertThat(shelf.mRequestLayoutCount).isEqualTo(1);
        layoutShelf(shelf);
        assertThat(shelfA.mCreates).isEqualTo(4);

        // Scroll shelf A, select position 6, and focus its secondary button.
        host(shelf).scrollForInput(-300);
        shelf.sceneLayout().selectPosition(6);
        final View focusedButton =
                shelf.sceneLayout().getViewForPosition(6).findViewById(BUTTON_ID);
        assertThat(focusedButton.requestFocus()).isTrue();
        assertThat(mOutsideFocus.requestFocus()).isTrue();
        final int savedLeft = shelf.getChildAt(0).getLeft();
        final int savedFirstPos = shelf.getFirstVisiblePosition();

        // Switch the same shelf host to distinct compatible adapter shelf B with opt-in continuity.
        shelf.mRequestLayoutCount = 0;
        store.bind(2L, shelf, shelfB, true);
        assertThat(shelf.mRequestLayoutCount).isEqualTo(1);
        layoutShelf(shelf);
        assertThat(shelfB.mCreates).isZero();
        assertThat(shelf.getFirstVisiblePosition()).isZero();
        assertThat(shelf.getChildAt(0).getLeft()).isZero();
        assertThat(shelf.getSelectedItemPosition()).isEqualTo(-1);

        // Switch back to shelf A: zero new creates, 1 coalesced requestLayout(), exact restoration.
        final int shelfACreatesBefore = shelfA.mCreates;
        shelf.mRequestLayoutCount = 0;
        store.bind(1L, shelf, shelfA, true);
        assertThat(shelf.mRequestLayoutCount).isEqualTo(1);
        layoutShelf(shelf);
        assertThat(shelfA.mCreates).isEqualTo(shelfACreatesBefore);
        assertThat(shelf.getFirstVisiblePosition()).isEqualTo(savedFirstPos);
        assertThat(shelf.getChildAt(0).getLeft()).isEqualTo(savedLeft);
        assertThat(shelf.getSelectedItemPosition()).isEqualTo(6);
        assertThat(shelf.requestFocus(View.FOCUS_FORWARD)).isTrue();
        assertThat(mRoot.findFocus())
                .isSameAs(shelf.sceneLayout().getViewForPosition(6).findViewById(BUTTON_ID));
    }

    @Test
    public void shelfStateStoreThreeArgBindAutoPreservesSameAdapterAndSharesPoolForDistinct() {
        final ShelfStateStore store = new ShelfStateStore();
        final HorizontalShelf shelf = attachShelf();
        final LifecycleCardAdapter sharedInstance = new LifecycleCardAdapter(30, 1);

        shelf.mRequestLayoutCount = 0;
        store.bind(10L, shelf, sharedInstance);
        assertThat(shelf.mRequestLayoutCount).isEqualTo(1);
        layoutShelf(shelf);
        assertThat(sharedInstance.mCreates).isEqualTo(4);

        host(shelf).scrollForInput(-200);
        final int savedFirst = shelf.getFirstVisiblePosition();
        final int savedLeft = shelf.getChildAt(0).getLeft();

        // Rebinding to a new key with the EXACT same adapter instance preserves scrap
        // automatically.
        shelf.mRequestLayoutCount = 0;
        store.bind(20L, shelf, sharedInstance);
        assertThat(shelf.mRequestLayoutCount).isEqualTo(1);
        layoutShelf(shelf);
        assertThat(sharedInstance.mCreates).isEqualTo(4);
        assertThat(shelf.getFirstVisiblePosition()).isZero();
        assertThat(shelf.getChildAt(0).getLeft()).isZero();

        // Switching back to key 10 also produces 0 creates and restores exact offset.
        shelf.mRequestLayoutCount = 0;
        store.bind(10L, shelf, sharedInstance);
        assertThat(shelf.mRequestLayoutCount).isEqualTo(1);
        layoutShelf(shelf);
        assertThat(sharedInstance.mCreates).isEqualTo(4);
        assertThat(shelf.getFirstVisiblePosition()).isEqualTo(savedFirst);
        assertThat(shelf.getChildAt(0).getLeft()).isEqualTo(savedLeft);

        // Distinct non-shared adapters in 3-arg bind do NOT blindly reuse scrap.
        final LifecycleCardAdapter unrelated = new LifecycleCardAdapter(30, 1);
        shelf.mRequestLayoutCount = 0;
        store.bind(30L, shelf, unrelated);
        assertThat(shelf.mRequestLayoutCount).isEqualTo(1);
        layoutShelf(shelf);
        assertThat(unrelated.mCreates).isEqualTo(4);

        // Distinct adapters sharing a SharedRowPool preserve donors seamlessly in 3-arg bind.
        final SharedRowPool pool = new SharedRowPool(8);
        final SharedLifecycleAdapter pooledA = new SharedLifecycleAdapter(pool, 30);
        final SharedLifecycleAdapter pooledB = new SharedLifecycleAdapter(pool, 30);
        store.bind(40L, shelf, pooledA);
        layoutShelf(shelf);
        assertThat(pooledA.mCreates).isEqualTo(4);
        shelf.mRequestLayoutCount = 0;
        store.bind(41L, shelf, pooledB);
        assertThat(shelf.mRequestLayoutCount).isEqualTo(1);
        layoutShelf(shelf);
        assertThat(pooledB.mCreates).isZero();
        pool.close();
    }

    @Test
    public void redirectingShelfOverrideDoesNotInheritPreserveShelfScrapAndCoalescesLayout() {
        final ShelfStateStore store = new ShelfStateStore();
        final RedirectingCountingShelf shelf = new RedirectingCountingShelf(mRoot.getContext());
        mRoot.addView(shelf, new FrameLayout.LayoutParams(SHELF_WIDTH, CARD_HEIGHT));

        final LifecycleCardAdapter initial = new LifecycleCardAdapter(20, 1);
        final LifecycleCardAdapter requested = new LifecycleCardAdapter(20, 1);
        final LifecycleCardAdapter redirected = new LifecycleCardAdapter(20, 1);

        store.bind(1L, shelf, initial, true);
        layoutShelf(shelf);
        assertThat(initial.mCreates).isEqualTo(4);
        final List<LifecycleRow> initialRows = new ArrayList<>(initial.mCreatedRows);

        shelf.mRedirect = redirected;
        shelf.mInstalls = 0;
        shelf.mRequestLayoutCount = 0;
        store.bind(2L, shelf, requested, true);

        assertThat(shelf.mInstalls).isEqualTo(2);
        assertThat(shelf.getAdapter()).isSameAs(redirected);
        assertThat(host(shelf).shelfBinding()).isNull();
        assertThat(shelf.mRequestLayoutCount).isEqualTo(1);

        layoutShelf(shelf);
        // Redirected adapter must NOT inherit preserveRecycledViews = true from the store call.
        assertThat(redirected.mCreates).isEqualTo(4);
        for (final LifecycleRow row : initialRows) {
            assertThat(row.mEvents).endsWith("unbind", "release");
        }
    }

    @Test
    public void layoutCoalescingUnwindsCleanlyWhenAdapterInstallationThrows() {
        final ShelfStateStore store = new ShelfStateStore();
        final HorizontalShelf shelf = attachShelf();
        final LifecycleCardAdapter stable = new LifecycleCardAdapter(20, 1);
        stable.mStableIds = true;
        store.bind(1L, shelf, stable);
        layoutShelf(shelf);
        shelf.setMultiSelectEnabled(true);

        final LifecycleCardAdapter unstable = new LifecycleCardAdapter(20, 1);
        unstable.mStableIds = false;
        assertThatIllegalArgumentException().isThrownBy(() -> store.bind(2L, shelf, unstable));

        // Coalescing depth must be back to 0 so subsequent layout requests fire immediately.
        shelf.mRequestLayoutCount = 0;
        host(shelf).requestLayoutForCollection();
        assertThat(shelf.mRequestLayoutCount).isEqualTo(1);
    }

    @Test
    public void outerBoundCacheHitLaysOutShelfOnceAndRemapsAfterDetachedPrepend() {
        final ShelfStateStore store = new ShelfStateStore();
        final VerticalOuterList outer = new VerticalOuterList(mRoot.getContext());
        outer.setItemViewCacheSize(2);
        mRoot.addView(outer, new FrameLayout.LayoutParams(SHELF_WIDTH, OUTER_HEIGHT));

        final List<FocusableCardAdapter> adapters = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            adapters.add(new FocusableCardAdapter(30, i * 1000L));
        }
        final List<HorizontalShelf> createdShelves = new ArrayList<>();
        outer.setAdapter(
                new BaseAdapter() {
                    @Override
                    public int getCount() {
                        return adapters.size();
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
                    public View getView(
                            final int position, final View convertView, final ViewGroup parent) {
                        final HorizontalShelf shelf =
                                convertView instanceof HorizontalShelf
                                        ? (HorizontalShelf) convertView
                                        : new HorizontalShelf(parent.getContext());
                        if (convertView == null) {
                            shelf.setLayoutParams(
                                    new ViewGroup.LayoutParams(SHELF_WIDTH, CARD_HEIGHT));
                            shelf.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
                            createdShelves.add(shelf);
                        }
                        store.bind(position, shelf, adapters.get(position), true);
                        return shelf;
                    }
                });

        layoutOuter(outer);
        final HorizontalShelf shelfZero = (HorizontalShelf) outer.getChildAt(0);
        host(shelfZero).scrollForInput(-200);
        shelfZero.sceneLayout().selectPosition(4);
        final View button = shelfZero.sceneLayout().getViewForPosition(4).findViewById(BUTTON_ID);
        assertThat(button.requestFocus()).isTrue();
        assertThat(mOutsideFocus.requestFocus()).isTrue();
        final long anchorId = (Long) shelfZero.getChildAt(0).getTag();
        final int anchorLeft = shelfZero.getChildAt(0).getLeft();

        // Scroll outer list down past shelf 0's bottom edge so shelf 0 moves into outer mBound.
        host(outer).scrollForInput(-(CARD_HEIGHT + 16));
        assertThat(shelfZero.getParent()).isNull();

        // Prepend 2 items to shelf 0's stable-ID adapter while shelf 0 is detached in outer mBound.
        adapters.get(0).mStartId -= 2;
        adapters.get(0).mCount += 2;

        // Scroll back up: outer gets an exact mBound hit on shelfZero and lays it out ONCE.
        shelfZero.mOnLayoutCount = 0;
        host(outer).scrollForInput(CARD_HEIGHT + 16);
        assertThat(outer.getChildAt(0)).isSameAs(shelfZero);
        assertThat(shelfZero.mOnLayoutCount).isEqualTo(1);
        assertThat(shelfZero.isLayoutRequested()).isFalse();
        assertThat(shelfZero.getChildAt(0).getTag()).isEqualTo(anchorId);
        assertThat(shelfZero.getChildAt(0).getLeft()).isEqualTo(anchorLeft);
        assertThat(shelfZero.getSelectedItemPosition()).isEqualTo(6);
        assertThat(shelfZero.requestFocus(View.FOCUS_FORWARD)).isTrue();
        assertThat(mRoot.findFocus())
                .isSameAs(shelfZero.sceneLayout().getViewForPosition(6).findViewById(BUTTON_ID));
    }

    @Test
    public void reentrantSetAdapterNullInsideOnRowUnboundDuringSwapAdapterIsSafe() {
        final HorizontalShelf shelf = attachShelf();
        shelf.setItemViewCacheSize(2);
        final LifecycleCardAdapter first = new LifecycleCardAdapter(20, 1);
        final LifecycleCardAdapter second = new LifecycleCardAdapter(20, 1);

        shelf.setAdapter(first);
        layoutShelf(shelf);
        host(shelf).scrollForInput(-(CARD_WIDTH + 16));

        final List<LifecycleRow> rows = new ArrayList<>(first.mCreatedRows);
        assertThat(rows.get(0).getParent()).isNull();
        // Trigger re-entrant setAdapter(null) from onRowUnbound of a cached bound row.
        rows.get(0).mOnUnbind = () -> shelf.setAdapter(null);

        shelf.swapAdapter(second, true);

        assertThat(shelf.getAdapter()).isNull();
        assertThat(second.mCreates).isZero();
        for (final LifecycleRow row : rows) {
            assertThat(row.mEvents).endsWith("unbind", "release");
            assertThat(consecutiveUnbinds(row.mEvents)).isZero();
        }
    }

    @Test
    public void reentrantClearRecycledViewsDuringSwapAdapterRetainsNewAdapterWithValidScrap() {
        final AdapterViewManager manager = new AdapterViewManager();
        final LifecycleCardAdapter first = new LifecycleCardAdapter(10, 1);
        final LifecycleCardAdapter second = new LifecycleCardAdapter(10, 1);
        manager.setAdapter(first);
        manager.setItemViewCacheSize(2);

        final LifecycleRow cached = (LifecycleRow) manager.getView(mRoot, 0, 0, 0);
        final LifecycleRow attached = (LifecycleRow) manager.getView(mRoot, 1, 0, 0);
        manager.recycleDetached(cached);
        cached.mOnUnbind = manager::clearRecycledViews;

        manager.setAdapter(second, true);

        assertThat(cached.mEvents).containsExactly("bind 0", "unbind", "release");
        assertThat(attached.mEvents).containsExactly("bind 1", "unbind", "release");
        final LifecycleRow fresh = (LifecycleRow) manager.getView(mRoot, 0, 0, 0);
        assertThat(fresh).isNotIn(cached, attached);
        assertThat(second.mCreates).isEqualTo(1);
    }

    @Test
    public void reentrantShelfStateStoreBindInsideOnRowUnboundLeavesInnerBindingActive() {
        final ShelfStateStore store = new ShelfStateStore();
        final HorizontalShelf shelf = attachShelf();
        shelf.setItemViewCacheSize(2);
        final LifecycleCardAdapter first = new LifecycleCardAdapter(20, 1);
        final LifecycleCardAdapter second = new LifecycleCardAdapter(20, 1);
        final LifecycleCardAdapter third = new LifecycleCardAdapter(20, 1);

        store.bind(1L, shelf, first, true);
        layoutShelf(shelf);
        host(shelf).scrollForInput(-(CARD_WIDTH + 16));
        final List<LifecycleRow> firstRows = new ArrayList<>(first.mCreatedRows);
        assertThat(firstRows.get(0).getParent()).isNull();

        final boolean[] reentered = {false};
        firstRows.get(0).mOnUnbind =
                () -> {
                    if (!reentered[0]) {
                        reentered[0] = true;
                        store.bind(3L, shelf, third, true);
                    }
                };

        shelf.mRequestLayoutCount = 0;
        store.bind(2L, shelf, second, true);

        assertThat(reentered[0]).isTrue();
        assertThat(shelf.getAdapter()).isSameAs(third);
        assertThat(shelf.mRequestLayoutCount).isEqualTo(1);
        layoutShelf(shelf);
        assertThat(shelf.getChildCount()).isEqualTo(4);
        for (final LifecycleRow row : firstRows) {
            assertThat(consecutiveUnbinds(row.mEvents)).isZero();
        }
        // Coalescing depth is cleanly back to 0.
        shelf.mRequestLayoutCount = 0;
        host(shelf).requestLayoutForCollection();
        assertThat(shelf.mRequestLayoutCount).isEqualTo(1);
    }

    @Test
    public void wrappedNestedShelfHittingOuterBoundCacheLaysOutAndRemapsAcrossScrollJumpAndReadd() {
        final ShelfStateStore store = new ShelfStateStore();
        final SnappingVerticalOuterList outer = new SnappingVerticalOuterList(mRoot.getContext());
        outer.setItemViewCacheSize(4);
        mRoot.addView(outer, new FrameLayout.LayoutParams(SHELF_WIDTH, OUTER_HEIGHT));

        final List<FocusableCardAdapter> adapters = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            adapters.add(new FocusableCardAdapter(30, i * 1000L));
        }
        outer.setAdapter(
                new BaseAdapter() {
                    @Override
                    public int getCount() {
                        return adapters.size();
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
                    public View getView(
                            final int position, final View convertView, final ViewGroup parent) {
                        final LinearLayout wrapper;
                        final HorizontalShelf shelf;
                        if (convertView instanceof LinearLayout) {
                            wrapper = (LinearLayout) convertView;
                            shelf = (HorizontalShelf) wrapper.getChildAt(0);
                        } else {
                            wrapper = new LinearLayout(parent.getContext());
                            wrapper.setLayoutParams(
                                    new ViewGroup.LayoutParams(SHELF_WIDTH, CARD_HEIGHT));
                            shelf = new HorizontalShelf(parent.getContext());
                            shelf.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
                            wrapper.addView(
                                    shelf, new LinearLayout.LayoutParams(SHELF_WIDTH, CARD_HEIGHT));
                        }
                        store.bind(position, shelf, adapters.get(position), true);
                        return wrapper;
                    }
                });

        layoutOuter(outer);
        final LinearLayout wrapperZero = (LinearLayout) outer.getChildAt(0);
        final HorizontalShelf shelfZero = (HorizontalShelf) wrapperZero.getChildAt(0);
        host(shelfZero).scrollForInput(-200);
        shelfZero.sceneLayout().selectPosition(4);
        final long anchorId = (Long) shelfZero.getChildAt(0).getTag();
        final int anchorLeft = shelfZero.getChildAt(0).getLeft();

        // 1) Smooth scroll outer down into mBound, then prepend while detached and scroll back.
        host(outer).scrollForInput(-(CARD_HEIGHT + 16));
        assertThat(wrapperZero.getParent()).isNull();
        adapters.get(0).mStartId -= 2;
        adapters.get(0).mCount += 2;
        shelfZero.mOnLayoutCount = 0;
        host(outer).scrollForInput(CARD_HEIGHT + 16);
        assertThat(outer.getChildAt(0)).isSameAs(wrapperZero);
        assertThat(shelfZero.mOnLayoutCount).isEqualTo(1);
        assertThat(shelfZero.getChildCount()).isGreaterThan(0);
        assertThat(outer.isLayoutRequested()).isFalse();
        assertThat(shelfZero.getChildAt(0).getTag()).isEqualTo(anchorId);
        assertThat(shelfZero.getChildAt(0).getLeft()).isEqualTo(anchorLeft);
        assertThat(shelfZero.getSelectedItemPosition()).isEqualTo(6);

        // 2) Same-frame jump away and jump back at identical (0, 0, SHELF_WIDTH, CARD_HEIGHT)
        // bounds while wrapperZero stays in outer mBound.
        outer.setSelection(6);
        layoutOuter(outer);
        assertThat(wrapperZero.getParent()).isNull();
        shelfZero.mOnLayoutCount = 0;
        outer.setSelection(0);
        layoutOuter(outer);
        assertThat(outer.getChildAt(0)).isSameAs(wrapperZero);
        assertThat(shelfZero.mOnLayoutCount).isEqualTo(1);
        assertThat(shelfZero.getChildCount()).isGreaterThan(0);
        assertThat(outer.isLayoutRequested()).isFalse();
        assertThat(shelfZero.getChildAt(0).getTag()).isEqualTo(anchorId);
        assertThat(shelfZero.getChildAt(0).getLeft()).isEqualTo(anchorLeft);

        // 3) Plain ViewGroup removeView/addView of a wrapped shelf at identical bounds.
        final FrameLayout standaloneWrapper = new FrameLayout(mRoot.getContext());
        final HorizontalShelf standaloneShelf = new HorizontalShelf(mRoot.getContext());
        standaloneWrapper.addView(
                standaloneShelf, new FrameLayout.LayoutParams(SHELF_WIDTH, CARD_HEIGHT));
        mRoot.addView(standaloneWrapper, new FrameLayout.LayoutParams(SHELF_WIDTH, CARD_HEIGHT));
        store.bind(99L, standaloneShelf, new FocusableCardAdapter(20, 5000L));
        layoutRoot();
        assertThat(standaloneShelf.getChildCount()).isGreaterThan(0);
        mRoot.removeView(standaloneWrapper);
        assertThat(standaloneShelf.getChildCount()).isZero();
        mRoot.addView(standaloneWrapper, new FrameLayout.LayoutParams(SHELF_WIDTH, CARD_HEIGHT));
        layoutRoot();
        assertThat(standaloneShelf.getChildCount()).isGreaterThan(0);
    }

    @Test
    public void unwrappedNestedShelfReattachingAtUnchangedBoundsNeverRendersBlank() {
        final ShelfStateStore store = new ShelfStateStore();
        final SnappingVerticalOuterList outer = new SnappingVerticalOuterList(mRoot.getContext());
        outer.setItemViewCacheSize(4);
        mRoot.addView(outer, new FrameLayout.LayoutParams(SHELF_WIDTH, OUTER_HEIGHT));

        final List<FocusableCardAdapter> adapters = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            adapters.add(new FocusableCardAdapter(25, i * 500L));
        }
        outer.setAdapter(
                new BaseAdapter() {
                    @Override
                    public int getCount() {
                        return adapters.size();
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
                    public View getView(
                            final int position, final View convertView, final ViewGroup parent) {
                        final HorizontalShelf shelf =
                                convertView instanceof HorizontalShelf
                                        ? (HorizontalShelf) convertView
                                        : new HorizontalShelf(parent.getContext());
                        if (convertView == null) {
                            shelf.setLayoutParams(
                                    new ViewGroup.LayoutParams(SHELF_WIDTH, CARD_HEIGHT));
                        }
                        store.bind(position, shelf, adapters.get(position), true);
                        return shelf;
                    }
                });

        layoutOuter(outer);
        final HorizontalShelf shelfZero = (HorizontalShelf) outer.getChildAt(0);
        host(shelfZero).scrollForInput(-150);
        final long anchorId = (Long) shelfZero.getChildAt(0).getTag();
        final int anchorLeft = shelfZero.getChildAt(0).getLeft();

        // Jump away and back to position 0 at identical bounds via outer mBound cache hit.
        outer.setSelection(5);
        layoutOuter(outer);
        assertThat(shelfZero.getParent()).isNull();
        shelfZero.mOnLayoutCount = 0;
        outer.setSelection(0);
        layoutOuter(outer);
        assertThat(outer.getChildAt(0)).isSameAs(shelfZero);
        assertThat(shelfZero.mOnLayoutCount).isEqualTo(1);
        assertThat(shelfZero.getChildCount()).isGreaterThan(0);
        assertThat(outer.isLayoutRequested()).isFalse();
        assertThat(shelfZero.getChildAt(0).getTag()).isEqualTo(anchorId);
        assertThat(shelfZero.getChildAt(0).getLeft()).isEqualTo(anchorLeft);

        // Plain FrameLayout removeView/addView at unchanged bounds.
        final HorizontalShelf direct = attachShelf();
        store.bind(77L, direct, new FocusableCardAdapter(20, 9000L));
        layoutRoot();
        assertThat(direct.getChildCount()).isGreaterThan(0);
        mRoot.removeView(direct);
        assertThat(direct.getChildCount()).isZero();
        mRoot.addView(direct, new FrameLayout.LayoutParams(SHELF_WIDTH, CARD_HEIGHT));
        layoutRoot();
        assertThat(direct.getChildCount()).isGreaterThan(0);
    }

    @Test
    public void wrapContentHeightNestedShelfResizesWithoutOverlapOnOuterBoundCacheHit() {
        final ShelfStateStore store = new ShelfStateStore();
        final SnappingVerticalOuterList outer = new SnappingVerticalOuterList(mRoot.getContext());
        outer.setItemViewCacheSize(4);
        mRoot.addView(outer, new FrameLayout.LayoutParams(SHELF_WIDTH, OUTER_HEIGHT));

        final VariableHeightCardAdapter shelfZeroAdapter = new VariableHeightCardAdapter(15, 80);
        final List<VariableHeightCardAdapter> adapters = new ArrayList<>();
        adapters.add(shelfZeroAdapter);
        for (int i = 1; i < 8; i++) {
            adapters.add(new VariableHeightCardAdapter(15, 80));
        }

        outer.setAdapter(
                new BaseAdapter() {
                    @Override
                    public int getCount() {
                        return adapters.size();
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
                    public View getView(
                            final int position, final View convertView, final ViewGroup parent) {
                        final HorizontalShelf shelf =
                                convertView instanceof HorizontalShelf
                                        ? (HorizontalShelf) convertView
                                        : new HorizontalShelf(parent.getContext());
                        if (convertView == null) {
                            shelf.setLayoutParams(
                                    new ViewGroup.LayoutParams(
                                            SHELF_WIDTH, ViewGroup.LayoutParams.WRAP_CONTENT));
                        }
                        store.bind(position, shelf, adapters.get(position), true);
                        return shelf;
                    }
                });

        layoutOuter(outer);
        final HorizontalShelf shelfZero = (HorizontalShelf) outer.getChildAt(0);
        assertThat(shelfZero.getHeight()).isEqualTo(80);
        assertThat(outer.getChildAt(1).getTop()).isEqualTo(80);

        // 1) Prepend path: scroll down so shelfZero enters mBound, grow cards 80px -> 120px while
        // detached, then scroll back up.
        host(outer).scrollForInput(-96);
        assertThat(shelfZero.getParent()).isNull();
        shelfZeroAdapter.mCardHeight = 120;
        host(outer).scrollForInput(96);
        assertThat(outer.getChildAt(0)).isSameAs(shelfZero);
        assertThat(shelfZero.getHeight()).isEqualTo(120);
        assertThat(shelfZero.getBottom()).isEqualTo(outer.getChildAt(1).getTop());
        assertThat(shelfZero.getChildCount()).isGreaterThan(0);

        // 2) Append path: jump away so shelfZero enters mBound, clear to 0px -> re-enter -> jump
        // away -> grow 0px -> 80px -> jump back, checking updated bounds & non-overlapping sibling.
        outer.setSelection(5);
        layoutOuter(outer);
        assertThat(shelfZero.getParent()).isNull();
        shelfZeroAdapter.mCount = 0;
        outer.setSelection(0);
        layoutOuter(outer);
        assertThat(outer.getChildAt(0)).isSameAs(shelfZero);
        assertThat(shelfZero.getHeight()).isZero();
        assertThat(outer.getChildAt(1).getTop()).isZero();

        outer.setSelection(5);
        layoutOuter(outer);
        assertThat(shelfZero.getParent()).isNull();
        shelfZeroAdapter.mCount = 15;
        shelfZeroAdapter.mCardHeight = 80;
        outer.setSelection(0);
        layoutOuter(outer);
        assertThat(outer.getChildAt(0)).isSameAs(shelfZero);
        assertThat(shelfZero.getHeight()).isEqualTo(80);
        assertThat(outer.getChildAt(1).getTop()).isEqualTo(80);
        assertThat(shelfZero.getChildCount()).isGreaterThan(0);
    }

    @Test
    public void reentrantSetAdapterNullAndStoreBindFromDrawnRowUnbindPreventSplitBrain() {
        // Case A: Drawn row's onRowUnbound() calls shelf.setAdapter(null) during swapAdapter.
        final HorizontalShelf shelfA = attachShelf();
        final LifecycleCardAdapter firstA = new LifecycleCardAdapter(20, 1);
        final LifecycleCardAdapter secondA = new LifecycleCardAdapter(20, 1);
        shelfA.setAdapter(firstA);
        layoutShelf(shelfA);
        final List<LifecycleRow> drawnRowsA = new ArrayList<>(firstA.mCreatedRows);
        assertThat(drawnRowsA).hasSize(4);
        drawnRowsA.get(drawnRowsA.size() - 1).mOnUnbind = () -> shelfA.setAdapter(null);

        shelfA.swapAdapter(secondA, true);
        layoutShelf(shelfA);

        assertThat(shelfA.getAdapter()).isNull();
        assertThat(shelfA.sceneLayout().getAdapterViewManager().getAdapterCount()).isZero();
        assertThat(shelfA.getChildCount()).isZero();
        assertThat(secondA.mCreates).isZero();
        for (final LifecycleRow row : drawnRowsA) {
            assertThat(row.mEvents).endsWith("unbind", "release");
            assertThat(consecutiveUnbinds(row.mEvents)).isZero();
        }

        // Case B: Drawn row's onRowUnbound() calls store.bind(3L, shelf, third, true) during
        // store.bind(2L, shelf, second, true).
        final ShelfStateStore store = new ShelfStateStore();
        final HorizontalShelf shelfB = attachShelf();
        final LifecycleCardAdapter firstB = new LifecycleCardAdapter(20, 1);
        final LifecycleCardAdapter secondB = new LifecycleCardAdapter(20, 1);
        final LifecycleCardAdapter thirdB = new LifecycleCardAdapter(20, 1);
        thirdB.mIdOffset = 5000L;

        store.bind(1L, shelfB, firstB, true);
        layoutShelf(shelfB);
        final List<LifecycleRow> drawnRowsB = new ArrayList<>(firstB.mCreatedRows);
        final boolean[] reentered = {false};
        drawnRowsB.get(drawnRowsB.size() - 1).mOnUnbind =
                () -> {
                    if (!reentered[0]) {
                        reentered[0] = true;
                        store.bind(3L, shelfB, thirdB, true);
                    }
                };

        shelfB.mRequestLayoutCount = 0;
        store.bind(2L, shelfB, secondB, true);

        assertThat(reentered[0]).isTrue();
        assertThat(shelfB.getAdapter()).isSameAs(thirdB);
        assertThat(shelfB.mRequestLayoutCount).isEqualTo(1);
        layoutShelf(shelfB);
        assertThat(shelfB.getChildCount()).isEqualTo(4);
        // Rendered children must come from thirdB (id offset 5000), proving zero split-brain.
        assertThat(shelfB.getChildAt(0).getTag()).isEqualTo(5000L);
        assertThat(secondB.mCreates).isZero();
        for (final LifecycleRow row : drawnRowsB) {
            assertThat(consecutiveUnbinds(row.mEvents)).isZero();
        }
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
    public void detachedShelfHandlesEmptyRepopulateAndStoreRestoreStateInOuterBoundCache() {
        final ShelfStateStore store = new ShelfStateStore();
        final VerticalOuterList outer = new VerticalOuterList(mRoot.getContext());
        outer.setItemViewCacheSize(2);
        mRoot.addView(outer, new FrameLayout.LayoutParams(SHELF_WIDTH, OUTER_HEIGHT));

        final List<FocusableCardAdapter> adapters = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            adapters.add(new FocusableCardAdapter(30, i * 1000L));
        }
        outer.setAdapter(
                new BaseAdapter() {
                    @Override
                    public int getCount() {
                        return adapters.size();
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
                    public View getView(
                            final int position, final View convertView, final ViewGroup parent) {
                        final HorizontalShelf shelf =
                                convertView instanceof HorizontalShelf
                                        ? (HorizontalShelf) convertView
                                        : new HorizontalShelf(parent.getContext());
                        if (convertView == null) {
                            shelf.setLayoutParams(
                                    new ViewGroup.LayoutParams(SHELF_WIDTH, CARD_HEIGHT));
                        }
                        store.bind(position, shelf, adapters.get(position), true);
                        return shelf;
                    }
                });

        layoutOuter(outer);
        final HorizontalShelf shelfZero = (HorizontalShelf) outer.getChildAt(0);
        host(shelfZero).scrollForInput(-200);
        final long pos4Id = (Long) shelfZero.getChildAt(0).getTag();
        final int pos4Left = shelfZero.getChildAt(0).getLeft();
        final Bundle savedAtPos4 = store.saveState();

        // Sub-case A: become empty while detached in outer mBound, re-enter empty, then repopulate.
        host(outer).scrollForInput(-(CARD_HEIGHT + 16));
        assertThat(shelfZero.getParent()).isNull();
        adapters.get(0).mCount = 0;
        host(outer).scrollForInput(CARD_HEIGHT + 16);
        assertThat(outer.getChildAt(0)).isSameAs(shelfZero);
        assertThat(shelfZero.getChildCount()).isZero();
        adapters.get(0).mCount = 30;
        adapters.get(0).notifyDataSetChanged();
        layoutOuter(outer);
        assertThat(shelfZero.getChildCount()).isGreaterThan(0);
        assertThat(shelfZero.getChildAt(0).getTag()).isEqualTo(pos4Id);
        assertThat(shelfZero.getChildAt(0).getLeft()).isEqualTo(pos4Left);

        // Sub-case B: scroll further, detach into outer mBound, restoreState(savedAtPos4) while
        // detached, then re-enter via outer mBound cache hit.
        host(shelfZero).scrollForInput(-260);
        assertThat(shelfZero.getChildAt(0).getTag()).isNotEqualTo(pos4Id);
        host(outer).scrollForInput(-(CARD_HEIGHT + 16));
        assertThat(shelfZero.getParent()).isNull();
        store.restoreState(savedAtPos4);
        host(outer).scrollForInput(CARD_HEIGHT + 16);
        assertThat(outer.getChildAt(0)).isSameAs(shelfZero);
        assertThat(shelfZero.getChildCount()).isGreaterThan(0);
        assertThat(shelfZero.getChildAt(0).getTag()).isEqualTo(pos4Id);
        assertThat(shelfZero.getChildAt(0).getLeft()).isEqualTo(pos4Left);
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

    @Test
    public void
            outerBoundCacheHit_preservesLiveNestedShelfChildrenWithZeroInnerBindsMeasuresOrLayouts() {
        final ShelfStateStore store = new ShelfStateStore();
        final VerticalOuterList outer = new VerticalOuterList(mRoot.getContext());
        outer.setItemViewCacheSize(2);
        outer.setItemPrefetchEnabled(false);
        mRoot.addView(outer, new FrameLayout.LayoutParams(SHELF_WIDTH, OUTER_HEIGHT));

        final int[] innerCreates = {0};
        final int[] innerBinds = {0};
        final int[] innerMeasures = {0};
        final int[] innerLayouts = {0};
        final List<BaseAdapter> adapters = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            final long baseId = i * 1000L;
            adapters.add(
                    new BaseAdapter() {
                        @Override
                        public int getCount() {
                            return 20;
                        }

                        @Override
                        public Object getItem(final int position) {
                            return position;
                        }

                        @Override
                        public long getItemId(final int position) {
                            return baseId + position;
                        }

                        @Override
                        public boolean hasStableIds() {
                            return true;
                        }

                        @Override
                        public View getView(
                                final int position,
                                final View convertView,
                                final ViewGroup parent) {
                            final View card;
                            if (convertView != null) {
                                card = convertView;
                            } else {
                                innerCreates[0]++;
                                card =
                                        new View(parent.getContext()) {
                                            @Override
                                            protected void onMeasure(
                                                    final int widthMeasureSpec,
                                                    final int heightMeasureSpec) {
                                                innerMeasures[0]++;
                                                super.onMeasure(
                                                        widthMeasureSpec, heightMeasureSpec);
                                            }

                                            @Override
                                            protected void onLayout(
                                                    final boolean changed,
                                                    final int left,
                                                    final int top,
                                                    final int right,
                                                    final int bottom) {
                                                innerLayouts[0]++;
                                                super.onLayout(changed, left, top, right, bottom);
                                            }
                                        };
                                card.setLayoutParams(
                                        new ViewGroup.LayoutParams(CARD_WIDTH, CARD_HEIGHT));
                            }
                            innerBinds[0]++;
                            card.setTag(baseId + position);
                            return card;
                        }
                    });
        }
        outer.setAdapter(
                new BaseAdapter() {
                    @Override
                    public int getCount() {
                        return adapters.size();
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
                    public View getView(
                            final int position, final View convertView, final ViewGroup parent) {
                        final HorizontalShelf shelf =
                                convertView instanceof HorizontalShelf
                                        ? (HorizontalShelf) convertView
                                        : new HorizontalShelf(parent.getContext());
                        if (convertView == null) {
                            shelf.setLayoutParams(
                                    new ViewGroup.LayoutParams(SHELF_WIDTH, CARD_HEIGHT));
                        }
                        store.bind(position, shelf, adapters.get(position));
                        return shelf;
                    }
                });

        layoutOuter(outer);
        final HorizontalShelf shelfZero = (HorizontalShelf) outer.getChildAt(0);
        host(shelfZero).scrollForInput(-160);
        final int preservedCount = shelfZero.getChildCount();
        assertThat(preservedCount).isGreaterThan(0);
        final List<View> originalCards = new ArrayList<>();
        for (int index = 0; index < preservedCount; index++) {
            originalCards.add(shelfZero.getChildAt(index));
        }

        // Scroll shelf 0 off into outer mBound, keeping its children alive.
        host(outer).scrollForInput(-(CARD_HEIGHT + 16));
        assertThat(shelfZero.getParent()).isNull();
        assertThat(shelfZero.getChildCount()).isEqualTo(preservedCount);

        innerCreates[0] = 0;
        innerBinds[0] = 0;
        innerMeasures[0] = 0;
        innerLayouts[0] = 0;
        shelfZero.mOnLayoutCount = 0;

        // Scroll back: outer mBound hit must reattach shelfZero with zero inner work.
        host(outer).scrollForInput(CARD_HEIGHT + 16);
        assertThat(outer.getChildAt(0)).isSameAs(shelfZero);
        assertThat(shelfZero.mOnLayoutCount).isEqualTo(1);
        assertThat(shelfZero.getChildCount()).isEqualTo(preservedCount);
        for (int index = 0; index < preservedCount; index++) {
            assertThat(shelfZero.getChildAt(index)).isSameAs(originalCards.get(index));
        }
        assertThat(innerCreates[0]).isZero();
        assertThat(innerBinds[0]).isZero();
        assertThat(innerMeasures[0]).isZero();
        assertThat(innerLayouts[0]).isZero();
        assertThat(outer.isLayoutRequested()).isFalse();
        assertThat(shelfZero.isLayoutRequested()).isFalse();
    }

    @Test
    public void outerBoundCacheEviction_destroysNestedShelfChildrenAndInvokesRowLifecycle() {
        final ShelfStateStore store = new ShelfStateStore();
        final VerticalOuterList outer = new VerticalOuterList(mRoot.getContext());
        outer.setItemViewCacheSize(1);
        outer.setItemPrefetchEnabled(false);
        mRoot.addView(outer, new FrameLayout.LayoutParams(SHELF_WIDTH, OUTER_HEIGHT));

        final List<LifecycleCardAdapter> lifecycleAdapters = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            lifecycleAdapters.add(new LifecycleCardAdapter(12, i * 100 + 1));
        }
        outer.setAdapter(
                new BaseAdapter() {
                    @Override
                    public int getCount() {
                        return lifecycleAdapters.size();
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
                    public View getView(
                            final int position, final View convertView, final ViewGroup parent) {
                        final HorizontalShelf shelf =
                                convertView instanceof HorizontalShelf
                                        ? (HorizontalShelf) convertView
                                        : new HorizontalShelf(parent.getContext());
                        if (convertView == null) {
                            shelf.setLayoutParams(
                                    new ViewGroup.LayoutParams(SHELF_WIDTH, CARD_HEIGHT));
                        }
                        store.bind(position, shelf, lifecycleAdapters.get(position));
                        return shelf;
                    }
                });

        layoutOuter(outer);
        final HorizontalShelf lifecycleShelf = (HorizontalShelf) outer.getChildAt(0);
        final List<LifecycleRow> drawnLifecycleCards = new ArrayList<>();
        for (int index = 0; index < lifecycleShelf.getChildCount(); index++) {
            drawnLifecycleCards.add((LifecycleRow) lifecycleShelf.getChildAt(index));
        }
        assertThat(drawnLifecycleCards).isNotEmpty();

        // RowLifecycle children are ineligible for parent-bound preservation and detach
        // immediately.
        host(outer).scrollForInput(-(CARD_HEIGHT + 16));
        assertThat(lifecycleShelf.getChildCount()).isZero();
        for (final LifecycleRow card : drawnLifecycleCards) {
            assertThat(card.mEvents).contains("unbind");
            assertThat(consecutiveUnbinds(card.mEvents)).isZero();
        }
        mRoot.removeView(outer);

        // Plain non-RowLifecycle shelf preserved in outer mBound is torn down on eviction.
        final VerticalOuterList plainOuter = new VerticalOuterList(mRoot.getContext());
        plainOuter.setItemViewCacheSize(1);
        plainOuter.setItemPrefetchEnabled(false);
        mRoot.addView(plainOuter, new FrameLayout.LayoutParams(SHELF_WIDTH, OUTER_HEIGHT));
        final List<FocusableCardAdapter> plainAdapters = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            plainAdapters.add(new FocusableCardAdapter(12, i * 1000L));
        }
        plainOuter.setAdapter(
                new BaseAdapter() {
                    @Override
                    public int getCount() {
                        return plainAdapters.size();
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
                    public View getView(
                            final int position, final View convertView, final ViewGroup parent) {
                        final HorizontalShelf shelf =
                                convertView instanceof HorizontalShelf
                                        ? (HorizontalShelf) convertView
                                        : new HorizontalShelf(parent.getContext());
                        if (convertView == null) {
                            shelf.setLayoutParams(
                                    new ViewGroup.LayoutParams(SHELF_WIDTH, CARD_HEIGHT));
                        }
                        store.bind(position, shelf, plainAdapters.get(position));
                        return shelf;
                    }
                });
        layoutOuter(plainOuter);
        final HorizontalShelf plainShelfZero = (HorizontalShelf) plainOuter.getChildAt(0);
        final List<View> originalPlainCards = new ArrayList<>();
        for (int index = 0; index < plainShelfZero.getChildCount(); index++) {
            originalPlainCards.add(plainShelfZero.getChildAt(index));
        }
        host(plainOuter).scrollForInput(-(CARD_HEIGHT + 16));
        assertThat(plainShelfZero.getParent()).isNull();
        assertThat(plainShelfZero.getChildCount()).isEqualTo(originalPlainCards.size());

        // Evicting plainShelfZero from outer mBound via clearRecycledViews destroys all of its
        // preserved children cleanly.
        host(plainOuter).sceneLayout().getAdapterViewManager().clearRecycledViews();
        assertThat(plainShelfZero.getChildCount()).isZero();
        for (final View originalCard : originalPlainCards) {
            assertThat(originalCard.getParent()).isNull();
        }

        // Eviction triggered by parent detach also destroys any nested shelf still in mBound.
        final HorizontalShelf nextShelf = (HorizontalShelf) plainOuter.getChildAt(0);
        host(plainOuter).scrollForInput(-(CARD_HEIGHT + 16));
        assertThat(nextShelf.getParent()).isNull();
        assertThat(nextShelf.getChildCount()).isGreaterThan(0);
        mRoot.removeView(plainOuter);
        assertThat(nextShelf.getChildCount()).isZero();
    }

    @Test
    public void
            preservedNestedShelf_detachedDataChangeAndAdapterSwap_unregistersObserversAndTearsDownWithoutLeaks() {
        final VerticalOuterList outer = new VerticalOuterList(mRoot.getContext());
        outer.setItemViewCacheSize(4);
        outer.setItemPrefetchEnabled(false);
        mRoot.addView(outer, new FrameLayout.LayoutParams(SHELF_WIDTH, OUTER_HEIGHT));

        final List<ObserverTrackingCardAdapter> adapters = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            adapters.add(new ObserverTrackingCardAdapter(20, i * 1000L));
        }
        outer.setAdapter(
                new BaseAdapter() {
                    @Override
                    public int getCount() {
                        return adapters.size();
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
                    public View getView(
                            final int position, final View convertView, final ViewGroup parent) {
                        final HorizontalShelf shelf =
                                convertView instanceof HorizontalShelf
                                        ? (HorizontalShelf) convertView
                                        : new HorizontalShelf(parent.getContext());
                        if (convertView == null) {
                            shelf.setLayoutParams(
                                    new ViewGroup.LayoutParams(SHELF_WIDTH, CARD_HEIGHT));
                        }
                        shelf.setAdapter(adapters.get(position));
                        return shelf;
                    }
                });

        layoutOuter(outer);
        final HorizontalShelf shelfZero = (HorizontalShelf) outer.getChildAt(0);
        final HorizontalShelf shelfOne = (HorizontalShelf) outer.getChildAt(1);
        final ObserverTrackingCardAdapter adapterZero = adapters.get(0);
        final ObserverTrackingCardAdapter adapterOne = adapters.get(1);
        assertThat(adapterZero.mActiveObservers)
                .containsExactly(LayoutManager.ObserverAccess.get(host(shelfZero).sceneLayout()));
        assertThat(adapterOne.mActiveObservers)
                .containsExactly(LayoutManager.ObserverAccess.get(host(shelfOne).sceneLayout()));

        // Scroll both shelfZero and shelfOne offscreen into outer mBound.
        host(outer).scrollForInput(-(CARD_HEIGHT * 2 + 16));
        assertThat(shelfZero.getParent()).isNull();
        assertThat(shelfOne.getParent()).isNull();
        assertThat(shelfZero.getChildCount()).isGreaterThan(0);
        assertThat(shelfOne.getChildCount()).isGreaterThan(0);
        // LayoutManager observer must be unregistered while preserved; only the lightweight
        // CachedBoundDataSetObserver remains until invalidation.
        assertThat(adapterZero.mActiveObservers)
                .hasSize(1)
                .doesNotContain(LayoutManager.ObserverAccess.get(host(shelfZero).sceneLayout()));
        assertThat(adapterOne.mActiveObservers)
                .hasSize(1)
                .doesNotContain(LayoutManager.ObserverAccess.get(host(shelfOne).sceneLayout()));

        // 1) notifyDataSetChanged while preserved must not trigger layout requests while detached,
        // must unregister the cached observer, and must rebuild cleanly with fresh data on
        // reattach.
        shelfZero.mRequestLayoutCount = 0;
        adapterZero.mIdOffset = 90_000L;
        adapterZero.notifyDataSetChanged();
        assertThat(shelfZero.mRequestLayoutCount).isZero();
        assertThat(adapterZero.mActiveObservers).isEmpty();

        // 2) setAdapter(null) while preserved must tear down preserved children and leak zero
        // observers on the old adapter.
        shelfOne.setAdapter(null);
        assertThat(shelfOne.getChildCount()).isZero();
        assertThat(adapterOne.mActiveObservers).isEmpty();

        // Scroll back: shelfZero rebuilds with updated tags and re-registers its observer cleanly.
        host(outer).scrollForInput(CARD_HEIGHT * 2 + 16);
        assertThat(outer.getChildAt(0)).isSameAs(shelfZero);
        assertThat(shelfZero.getChildCount()).isGreaterThan(0);
        assertThat(shelfZero.getChildAt(0).getTag()).isEqualTo(90_000L);
        assertThat(adapterZero.mActiveObservers)
                .containsExactly(LayoutManager.ObserverAccess.get(host(shelfZero).sceneLayout()));
    }

    @Test
    public void samePassBoundHitAndDiscardPaths_clearRetainedFlagAndTeardownPreservedNestedShelf() {
        // 1) Same-pass mBound hit where onDetachedFromWindow/onAttachedToWindow never fire must
        // clear mRetainedInParentBoundCache so a later plain removeView destroys children.
        final HorizontalShelf directShelf = attachShelf();
        directShelf.setAdapter(new FocusableCardAdapter(20, 100L));
        layoutRoot();
        assertThat(directShelf.getChildCount()).isGreaterThan(0);

        final AdapterViewManager parentRecycler = new AdapterViewManager();
        parentRecycler.setItemViewCacheSize(2);
        parentRecycler.setAdapter(
                new BaseAdapter() {
                    @Override
                    public int getCount() {
                        return 4;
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
                    public View getView(
                            final int position, final View convertView, final ViewGroup parent) {
                        return directShelf;
                    }
                });
        final View attached = parentRecycler.getView(mRoot, 0, 0, 0);
        assertThat(attached).isSameAs(directShelf);
        parentRecycler.recycleDetached(directShelf);
        // Same-pass mBound hit while still attached (no detach/reattach callbacks).
        assertThat(parentRecycler.getView(mRoot, 0, 0, 0)).isSameAs(directShelf);
        // Plain removeView must now destroy directShelf's children instead of preserving them.
        mRoot.removeView(directShelf);
        assertThat(directShelf.getChildCount()).isZero();

        // 2) discard(row) tears down preserved nested shelf children cleanly.
        final VerticalOuterList outer = new VerticalOuterList(mRoot.getContext());
        outer.setItemViewCacheSize(2);
        outer.setItemPrefetchEnabled(false);
        mRoot.addView(outer, new FrameLayout.LayoutParams(SHELF_WIDTH, OUTER_HEIGHT));
        outer.setAdapter(
                new BaseAdapter() {
                    @Override
                    public int getCount() {
                        return 6;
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
                    public View getView(
                            final int position, final View convertView, final ViewGroup parent) {
                        final HorizontalShelf shelf =
                                convertView instanceof HorizontalShelf
                                        ? (HorizontalShelf) convertView
                                        : new HorizontalShelf(parent.getContext());
                        if (convertView == null) {
                            shelf.setLayoutParams(
                                    new ViewGroup.LayoutParams(SHELF_WIDTH, CARD_HEIGHT));
                            shelf.setAdapter(new FocusableCardAdapter(15, position * 100L));
                        }
                        return shelf;
                    }
                });
        layoutOuter(outer);
        final HorizontalShelf shelfZero = (HorizontalShelf) outer.getChildAt(0);
        assertThat(shelfZero.getChildCount()).isGreaterThan(0);
        host(outer).sceneLayout().getAdapterViewManager().discard(shelfZero);
        host(outer).removeViewInAdapterView(shelfZero);
        assertThat(shelfZero.getChildCount()).isZero();

        // 3) RowLifecycle container holding a nested shelf discarded while attached tears down the
        // nested shelf when ReleaseAfterDetach.onViewDetachedFromWindow runs.
        final LifecycleContainer container = new LifecycleContainer(mRoot.getContext());
        final HorizontalShelf innerShelf = new HorizontalShelf(mRoot.getContext());
        innerShelf.setAdapter(new FocusableCardAdapter(15, 300L));
        container.addView(innerShelf, new FrameLayout.LayoutParams(SHELF_WIDTH, CARD_HEIGHT));
        mRoot.addView(container, new FrameLayout.LayoutParams(SHELF_WIDTH, CARD_HEIGHT));
        layoutRoot();
        assertThat(innerShelf.getChildCount()).isGreaterThan(0);

        final AdapterViewManager lifecycleRecycler = new AdapterViewManager();
        lifecycleRecycler.setAdapter(
                new BaseAdapter() {
                    @Override
                    public int getCount() {
                        return 1;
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
                    public View getView(
                            final int position, final View convertView, final ViewGroup parent) {
                        return container;
                    }
                });
        assertThat(lifecycleRecycler.getView(mRoot, 0, 0, 0)).isSameAs(container);
        lifecycleRecycler.discard(container);
        // Simulate a nested shelf marked retained before the container detaches.
        AbstractAdapterView.enterParentBoundCache(container);
        mRoot.removeView(container);
        assertThat(innerShelf.getChildCount()).isZero();
        assertThat(container.mEvents).containsExactly("unbind", "release");
    }

    @Test
    public void
            twoLevelNestedCollectionReattachingFromOuterBoundCache_rebuildsInnerAndNeverRendersBlank() {
        final VerticalOuterList outer = new VerticalOuterList(mRoot.getContext());
        outer.setItemViewCacheSize(4);
        outer.setItemPrefetchEnabled(false);
        mRoot.addView(outer, new FrameLayout.LayoutParams(SHELF_WIDTH, OUTER_HEIGHT));

        outer.setAdapter(
                new BaseAdapter() {
                    @Override
                    public int getCount() {
                        return 6;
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
                    public View getView(
                            final int position, final View convertView, final ViewGroup parent) {
                        final HorizontalShelf middle =
                                convertView instanceof HorizontalShelf
                                        ? (HorizontalShelf) convertView
                                        : new HorizontalShelf(parent.getContext());
                        if (convertView == null) {
                            middle.setLayoutParams(
                                    new ViewGroup.LayoutParams(SHELF_WIDTH, CARD_HEIGHT));
                            middle.setItemViewCacheSize(2);
                            middle.setItemPrefetchEnabled(false);
                            middle.setAdapter(
                                    new BaseAdapter() {
                                        @Override
                                        public int getCount() {
                                            return 6;
                                        }

                                        @Override
                                        public Object getItem(final int cardPos) {
                                            return cardPos;
                                        }

                                        @Override
                                        public long getItemId(final int cardPos) {
                                            return position * 100L + cardPos;
                                        }

                                        @Override
                                        public boolean hasStableIds() {
                                            return true;
                                        }

                                        @Override
                                        public View getView(
                                                final int cardPos,
                                                final View cardConvert,
                                                final ViewGroup cardParent) {
                                            final HorizontalShelf inner =
                                                    cardConvert instanceof HorizontalShelf
                                                            ? (HorizontalShelf) cardConvert
                                                            : new HorizontalShelf(
                                                                    cardParent.getContext());
                                            if (cardConvert == null) {
                                                inner.setLayoutParams(
                                                        new ViewGroup.LayoutParams(
                                                                CARD_WIDTH * 2, CARD_HEIGHT));
                                                inner.setItemPrefetchEnabled(false);
                                                inner.setAdapter(
                                                        new FocusableCardAdapter(
                                                                5,
                                                                position * 1000L + cardPos * 10L));
                                            }
                                            return inner;
                                        }
                                    });
                        }
                        return middle;
                    }
                });

        layoutOuter(outer);
        final HorizontalShelf middleZero = (HorizontalShelf) outer.getChildAt(0);
        final HorizontalShelf innerZero = (HorizontalShelf) middleZero.getChildAt(0);
        assertThat(middleZero.getChildCount()).isGreaterThan(0);
        assertThat(innerZero.getChildCount()).isGreaterThan(0);

        // Scroll outer down so middleZero enters outer mBound (middle preserved, inner detached).
        host(outer).scrollForInput(-(CARD_HEIGHT + 16));
        assertThat(middleZero.getParent()).isNull();
        assertThat(middleZero.getChildCount()).isGreaterThan(0);
        assertThat(innerZero.getChildCount()).isZero();

        // Scroll outer back up: middleZero reattaches from outer mBound and must fall back cleanly
        // so innerZero is measured, laid out, and populated (never rendered blank).
        host(outer).scrollForInput(CARD_HEIGHT + 16);
        assertThat(outer.getChildAt(0)).isSameAs(middleZero);
        assertThat(middleZero.getChildCount()).isGreaterThan(0);
        final HorizontalShelf reattachedInner = (HorizontalShelf) middleZero.getChildAt(0);
        assertThat(reattachedInner).isSameAs(innerZero);
        assertThat(reattachedInner.getChildCount()).isGreaterThan(0);
        assertThat(reattachedInner.getChildAt(0).getWidth()).isEqualTo(CARD_WIDTH);
        assertThat(reattachedInner.getChildAt(0).getHeight()).isEqualTo(CARD_HEIGHT);
    }

    @Test
    public void
            preservedNestedShelf_layoutDirectionOrFontScaleChangeWhileCached_forcesFullRebuildOnReattach() {
        mRoot.getContext().getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        final VerticalOuterList outer = new VerticalOuterList(mRoot.getContext());
        outer.setItemViewCacheSize(4);
        outer.setItemPrefetchEnabled(false);
        mRoot.addView(outer, new FrameLayout.LayoutParams(SHELF_WIDTH, OUTER_HEIGHT));

        final List<ObserverTrackingCardAdapter> adapters = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            adapters.add(new ObserverTrackingCardAdapter(20, i * 1000L));
        }
        outer.setAdapter(
                new BaseAdapter() {
                    @Override
                    public int getCount() {
                        return adapters.size();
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
                    public View getView(
                            final int position, final View convertView, final ViewGroup parent) {
                        final HorizontalShelf shelf =
                                convertView instanceof HorizontalShelf
                                        ? (HorizontalShelf) convertView
                                        : new HorizontalShelf(parent.getContext());
                        if (convertView == null) {
                            shelf.setLayoutParams(
                                    new ViewGroup.LayoutParams(SHELF_WIDTH, CARD_HEIGHT));
                            shelf.setUseLogicalDirection(true);
                            shelf.setAdapter(adapters.get(position));
                        }
                        return shelf;
                    }
                });

        layoutOuter(outer);
        final HorizontalShelf shelfZero = (HorizontalShelf) outer.getChildAt(0);
        final HorizontalShelf shelfOne = (HorizontalShelf) outer.getChildAt(1);
        assertThat(shelfZero.getChildAt(0).getLeft()).isZero();

        // Scroll shelfZero into outer mBound, flip layoutDirection LTR -> RTL while cached, then
        // scroll back: snapshot must invalidate and rebuild in RTL.
        host(outer).scrollForInput(-(CARD_HEIGHT + 16));
        assertThat(shelfZero.getParent()).isNull();
        adapters.get(0).mBinds = 0;
        shelfZero.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        host(outer).scrollForInput(CARD_HEIGHT + 16);
        assertThat(outer.getChildAt(0)).isSameAs(shelfZero);
        assertThat(adapters.get(0).mBinds).isGreaterThan(0);
        assertThat(shelfZero.getChildCount()).isGreaterThan(0);
        assertThat(shelfZero.getChildAt(0).getRight()).isEqualTo(SHELF_WIDTH);

        // Scroll shelfZero & shelfOne into outer mBound, mutate Configuration.fontScale while
        // cached, then scroll back: shelfOne must invalidate snapshot and rebuild cleanly.
        host(outer).scrollForInput(-(CARD_HEIGHT * 2 + 16));
        assertThat(shelfOne.getParent()).isNull();
        final Configuration config = shelfOne.getResources().getConfiguration();
        final float originalFontScale = config.fontScale;
        adapters.get(1).mBinds = 0;
        try {
            config.fontScale = originalFontScale + 0.5f;
            host(outer).scrollForInput(CARD_HEIGHT * 2 + 16);
            assertThat(outer.getChildAt(1)).isSameAs(shelfOne);
            assertThat(adapters.get(1).mBinds).isGreaterThan(0);
            assertThat(shelfOne.getChildCount()).isGreaterThan(0);
        } finally {
            config.fontScale = originalFontScale;
        }
    }

    @Test
    public void
            preservedNestedShelf_activeSiblingOwnerInShelfStateStoreOrScrapLifecycleRow_forcesTeardown() {
        // 1) Active sibling shelf owning the same ShelfStateStore key invalidates preserved state.
        final ShelfStateStore store = new ShelfStateStore();
        final VerticalOuterList outer = new VerticalOuterList(mRoot.getContext());
        outer.setItemViewCacheSize(4);
        outer.setItemPrefetchEnabled(false);
        mRoot.addView(outer, new FrameLayout.LayoutParams(SHELF_WIDTH, OUTER_HEIGHT));

        final List<ObserverTrackingCardAdapter> adapters = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            adapters.add(new ObserverTrackingCardAdapter(20, i * 1000L));
        }
        outer.setAdapter(
                new BaseAdapter() {
                    @Override
                    public int getCount() {
                        return adapters.size();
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
                    public View getView(
                            final int position, final View convertView, final ViewGroup parent) {
                        final HorizontalShelf shelf =
                                convertView instanceof HorizontalShelf
                                        ? (HorizontalShelf) convertView
                                        : new HorizontalShelf(parent.getContext());
                        if (convertView == null) {
                            shelf.setLayoutParams(
                                    new ViewGroup.LayoutParams(SHELF_WIDTH, CARD_HEIGHT));
                        }
                        store.bind(position, shelf, adapters.get(position), true);
                        return shelf;
                    }
                });

        layoutOuter(outer);
        final HorizontalShelf shelfZero = (HorizontalShelf) outer.getChildAt(0);
        host(outer).scrollForInput(-(CARD_HEIGHT + 16));
        assertThat(shelfZero.getParent()).isNull();
        assertThat(shelfZero.getChildCount()).isGreaterThan(0);

        // Attach a sibling shelf to the same ShelfStateStore key 0L so mEntry.owner() != null.
        final HorizontalShelf sibling = attachShelf();
        store.bind(0L, sibling, adapters.get(0), true);
        layoutShelf(sibling);
        host(sibling).scrollForInput(-192);
        final long siblingLeadingId = (Long) sibling.getChildAt(0).getTag();

        adapters.get(0).mBinds = 0;
        host(outer).scrollForInput(CARD_HEIGHT + 16);
        assertThat(outer.getChildAt(0)).isSameAs(shelfZero);
        assertThat(adapters.get(0).mBinds).isGreaterThan(0);
        assertThat(shelfZero.getChildAt(0).getTag()).isEqualTo(siblingLeadingId);
        mRoot.removeView(sibling);
        mRoot.removeView(outer);

        // 2) Nested shelf whose mScrap holds a RowLifecycle row (even when visible rows are plain
        // Views) must NOT preserve children on detach; it must destroy & release the scrap row.
        final VerticalOuterList scrapOuter = new VerticalOuterList(mRoot.getContext());
        scrapOuter.setItemViewCacheSize(4);
        scrapOuter.setItemPrefetchEnabled(false);
        mRoot.addView(scrapOuter, new FrameLayout.LayoutParams(SHELF_WIDTH, OUTER_HEIGHT));
        final MixedScrapLifecycleAdapter mixedAdapter = new MixedScrapLifecycleAdapter();
        scrapOuter.setAdapter(
                new BaseAdapter() {
                    @Override
                    public int getCount() {
                        return 6;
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
                    public View getView(
                            final int position, final View convertView, final ViewGroup parent) {
                        final HorizontalShelf shelf =
                                convertView instanceof HorizontalShelf
                                        ? (HorizontalShelf) convertView
                                        : new HorizontalShelf(parent.getContext());
                        if (convertView == null) {
                            shelf.setLayoutParams(
                                    new ViewGroup.LayoutParams(SHELF_WIDTH, CARD_HEIGHT));
                            shelf.setItemViewCacheSize(0);
                            shelf.setItemPrefetchEnabled(false);
                            shelf.setAdapter(
                                    position == 0
                                            ? mixedAdapter
                                            : new FocusableCardAdapter(10, position * 100L));
                        }
                        return shelf;
                    }
                });
        layoutOuter(scrapOuter);
        final HorizontalShelf mixedShelf = (HorizontalShelf) scrapOuter.getChildAt(0);
        // Position 0 is a LifecycleRow; scroll right so pos 0 enters mScrap (bound cache = 0) while
        // all visible cells [4..7] are plain Views.
        host(mixedShelf).scrollForInput(-(CARD_WIDTH * 4));
        assertThat(mixedAdapter.mLifecycleRow).isNotNull();
        assertThat(mixedAdapter.mLifecycleRow.mEvents).containsExactly("bind 0", "unbind");

        host(scrapOuter).scrollForInput(-(CARD_HEIGHT + 16));
        assertThat(mixedShelf.getParent()).isNull();
        assertThat(mixedShelf.getChildCount()).isZero();
        assertThat(mixedAdapter.mLifecycleRow.mEvents)
                .containsExactly("bind 0", "unbind", "release");
    }

    private void layoutRoot() {
        mRoot.measure(
                View.MeasureSpec.makeMeasureSpec(SHELF_WIDTH, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(OUTER_HEIGHT, View.MeasureSpec.EXACTLY));
        mRoot.layout(0, 0, SHELF_WIDTH, OUTER_HEIGHT);
    }

    private static AbstractAdapterView<BaseAdapter, View> host(final ListView<BaseAdapter> view) {
        return view;
    }

    private HorizontalShelf attachShelf() {
        final HorizontalShelf shelf = new HorizontalShelf(mRoot.getContext());
        mRoot.addView(shelf, new FrameLayout.LayoutParams(SHELF_WIDTH, CARD_HEIGHT));
        return shelf;
    }

    private static void layoutShelf(final View shelf) {
        shelf.measure(
                View.MeasureSpec.makeMeasureSpec(SHELF_WIDTH, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(CARD_HEIGHT, View.MeasureSpec.EXACTLY));
        shelf.layout(0, 0, SHELF_WIDTH, CARD_HEIGHT);
    }

    private static void layoutOuter(final View outer) {
        outer.measure(
                View.MeasureSpec.makeMeasureSpec(SHELF_WIDTH, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(OUTER_HEIGHT, View.MeasureSpec.EXACTLY));
        outer.layout(0, 0, SHELF_WIDTH, OUTER_HEIGHT);
    }

    private static int consecutiveUnbinds(final List<String> events) {
        int doubles = 0;
        for (int index = 1; index < events.size(); index++) {
            if ("unbind".equals(events.get(index)) && "unbind".equals(events.get(index - 1))) {
                doubles++;
            }
        }
        return doubles;
    }

    private static class HorizontalShelf extends ListView<BaseAdapter> {
        int mRequestLayoutCount;
        int mOnLayoutCount;

        HorizontalShelf(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributeSet) {
            final LayoutManagerAttributes attributes =
                    new LayoutManagerAttributes(
                            false,
                            false,
                            false,
                            0,
                            SnapPosition.onScreen,
                            true,
                            0,
                            false,
                            false,
                            false);
            final AdapterViewManager manager = new AdapterViewManager();
            final ListLayoutManager layout = new ListLayoutManager(this, this, manager, attributes);
            return createAdapterViewInitializer(context, false, manager, layout, false, null, 0);
        }

        @Override
        public void requestLayout() {
            mRequestLayoutCount++;
            super.requestLayout();
        }

        @Override
        protected void onLayout(
                final boolean changed,
                final int left,
                final int top,
                final int right,
                final int bottom) {
            mOnLayoutCount++;
            super.onLayout(changed, left, top, right, bottom);
        }
    }

    private static final class RedirectingCountingShelf extends HorizontalShelf {
        BaseAdapter mRedirect;
        int mInstalls;

        RedirectingCountingShelf(final Context context) {
            super(context);
        }

        @Override
        public void setAdapter(final BaseAdapter adapter) {
            mInstalls++;
            final BaseAdapter replacement = mRedirect;
            if (replacement != null) {
                mRedirect = null;
                setAdapter(replacement);
            }
            super.setAdapter(adapter);
        }
    }

    private static final class VerticalOuterList extends ListView<BaseAdapter> {
        VerticalOuterList(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributeSet) {
            final LayoutManagerAttributes attributes =
                    new LayoutManagerAttributes(
                            false,
                            false,
                            false,
                            0,
                            SnapPosition.onScreen,
                            true,
                            0,
                            false,
                            false,
                            true);
            final AdapterViewManager manager = new AdapterViewManager();
            final ListLayoutManager layout = new ListLayoutManager(this, this, manager, attributes);
            return createAdapterViewInitializer(context, false, manager, layout, true, null, 0);
        }
    }

    private static final class SnappingVerticalOuterList extends ListView<BaseAdapter> {
        SnappingVerticalOuterList(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributeSet) {
            final LayoutManagerAttributes attributes =
                    new LayoutManagerAttributes(
                            false, true, false, 0, SnapPosition.start, true, 0, false, false, true);
            final AdapterViewManager manager = new AdapterViewManager();
            final ListLayoutManager layout = new ListLayoutManager(this, this, manager, attributes);
            return createAdapterViewInitializer(context, false, manager, layout, true, null, 0);
        }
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

    private static final class LifecycleRow extends View implements RowLifecycle {
        final List<String> mEvents = new ArrayList<>();
        Runnable mOnUnbind;

        LifecycleRow(final Context context) {
            super(context);
            setLayoutParams(new ViewGroup.LayoutParams(CARD_WIDTH, CARD_HEIGHT));
        }

        @Override
        public void onRowUnbound() {
            mEvents.add("unbind");
            if (mOnUnbind != null) mOnUnbind.run();
        }

        @Override
        public void onRowReleased() {
            mEvents.add("release");
        }
    }

    private static class LifecycleCardAdapter extends BaseAdapter {
        private final int mCount;
        private final int mTypeCount;
        boolean mStableIds = true;
        long mIdOffset;
        int mCreates;
        int mBindsForPosZero;
        final List<LifecycleRow> mCreatedRows = new ArrayList<>();

        LifecycleCardAdapter(final int count, final int typeCount) {
            mCount = count;
            mTypeCount = typeCount;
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
            return mIdOffset + position;
        }

        @Override
        public boolean hasStableIds() {
            return mStableIds;
        }

        @Override
        public int getViewTypeCount() {
            return mTypeCount;
        }

        @Override
        public int getItemViewType(final int position) {
            return position % mTypeCount;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final LifecycleRow row;
            if (convertView instanceof LifecycleRow) {
                row = (LifecycleRow) convertView;
            } else {
                row = new LifecycleRow(parent.getContext());
                mCreates++;
                mCreatedRows.add(row);
            }
            if (position == 0) mBindsForPosZero++;
            row.mEvents.add("bind " + position);
            row.setTag(getItemId(position));
            return row;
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

    private static final class VariableHeightCardAdapter extends BaseAdapter {
        int mCount;
        int mCardHeight;

        VariableHeightCardAdapter(final int count, final int cardHeight) {
            mCount = count;
            mCardHeight = cardHeight;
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
            final View row = convertView != null ? convertView : new View(parent.getContext());
            row.setLayoutParams(new ViewGroup.LayoutParams(CARD_WIDTH, mCardHeight));
            row.setTag(getItemId(position));
            return row;
        }
    }

    private static final class SharedLifecycleAdapter extends LifecycleCardAdapter
            implements SharedRowPoolProvider {
        private final SharedRowPool mPool;

        SharedLifecycleAdapter(final SharedRowPool pool, final int count) {
            super(count, 1);
            mPool = pool;
        }

        @Override
        public SharedRowPool getSharedRowPool(final int viewType) {
            return mPool;
        }
    }

    private static final class FocusableCardAdapter extends BaseAdapter {
        int mCount;
        long mStartId;
        int mCreates;

        FocusableCardAdapter(final int count, final long startId) {
            mCount = count;
            mStartId = startId;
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
            return mStartId + position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final LinearLayout row;
            if (convertView instanceof LinearLayout) {
                row = (LinearLayout) convertView;
            } else {
                mCreates++;
                final Context context = parent.getContext();
                row = new LinearLayout(context);
                row.setLayoutParams(new ViewGroup.LayoutParams(CARD_WIDTH, CARD_HEIGHT));
                row.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
                final View primary = new View(context);
                primary.setFocusableInTouchMode(true);
                row.addView(primary, new LinearLayout.LayoutParams(CARD_WIDTH / 2, CARD_HEIGHT));
                final View secondary = new View(context);
                secondary.setId(BUTTON_ID);
                secondary.setFocusableInTouchMode(true);
                row.addView(secondary, new LinearLayout.LayoutParams(CARD_WIDTH / 2, CARD_HEIGHT));
            }
            row.setTag(getItemId(position));
            return row;
        }
    }

    private static final class ObserverTrackingCardAdapter extends BaseAdapter {
        private final int mCount;
        long mIdOffset;
        final List<DataSetObserver> mActiveObservers = new ArrayList<>();
        int mBinds;

        ObserverTrackingCardAdapter(final int count, final long idOffset) {
            mCount = count;
            mIdOffset = idOffset;
        }

        @Override
        public void registerDataSetObserver(final DataSetObserver observer) {
            super.registerDataSetObserver(observer);
            mActiveObservers.add(observer);
        }

        @Override
        public void unregisterDataSetObserver(final DataSetObserver observer) {
            super.unregisterDataSetObserver(observer);
            mActiveObservers.remove(observer);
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
            return mIdOffset + position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            mBinds++;
            final View row = convertView != null ? convertView : new View(parent.getContext());
            row.setLayoutParams(new ViewGroup.LayoutParams(CARD_WIDTH, CARD_HEIGHT));
            row.setTag(getItemId(position));
            return row;
        }
    }

    private static final class LifecycleContainer extends FrameLayout implements RowLifecycle {
        final List<String> mEvents = new ArrayList<>();

        LifecycleContainer(final Context context) {
            super(context);
        }

        @Override
        public void onRowUnbound() {
            mEvents.add("unbind");
        }

        @Override
        public void onRowReleased() {
            mEvents.add("release");
        }
    }

    private static final class MixedScrapLifecycleAdapter extends BaseAdapter {
        LifecycleRow mLifecycleRow;

        @Override
        public int getCount() {
            return 16;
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
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(final int position) {
            return position == 0 ? 0 : 1;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            if (position == 0) {
                final LifecycleRow row =
                        convertView instanceof LifecycleRow
                                ? (LifecycleRow) convertView
                                : new LifecycleRow(parent.getContext());
                mLifecycleRow = row;
                row.mEvents.add("bind " + position);
                return row;
            }
            final View view = convertView != null ? convertView : new View(parent.getContext());
            view.setLayoutParams(new ViewGroup.LayoutParams(CARD_WIDTH, CARD_HEIGHT));
            return view;
        }
    }
}
