// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public final class NestedShelfOuterBoundCacheTest extends NestedShelfPoolTestSupport {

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
        shelfZero.sceneLayout().mRequests.selectPosition(4);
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
        shelfZero.sceneLayout().mRequests.selectPosition(4);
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
}
