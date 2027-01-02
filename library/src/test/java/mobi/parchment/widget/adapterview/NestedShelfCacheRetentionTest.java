// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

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
public final class NestedShelfCacheRetentionTest extends NestedShelfPoolTestSupport {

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
                .containsExactly(host(shelfZero).sceneLayout().mObserver);
        assertThat(adapterOne.mActiveObservers)
                .containsExactly(host(shelfOne).sceneLayout().mObserver);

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
                .doesNotContain(host(shelfZero).sceneLayout().mObserver);
        assertThat(adapterOne.mActiveObservers)
                .hasSize(1)
                .doesNotContain(host(shelfOne).sceneLayout().mObserver);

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
                .containsExactly(host(shelfZero).sceneLayout().mObserver);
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
        ParentBoundCachePreserver.enterParentBoundCache(container);
        mRoot.removeView(container);
        assertThat(innerShelf.getChildCount()).isZero();
        assertThat(container.mEvents).containsExactly("unbind", "release");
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
}
