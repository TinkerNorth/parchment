// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.content.pm.ApplicationInfo;
import android.content.res.Configuration;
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
public final class NestedShelfCacheInvalidationTest extends NestedShelfPoolTestSupport {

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
