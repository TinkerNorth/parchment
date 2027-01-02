// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public final class NestedShelfStateStoreBindingTest extends NestedShelfPoolTestSupport {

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
        shelf.sceneLayout().mRequests.selectPosition(6);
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
        assertThat(host(shelf).mShelfBinding).isNull();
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
}
