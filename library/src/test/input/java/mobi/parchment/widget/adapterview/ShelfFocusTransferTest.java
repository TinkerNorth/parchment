// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.content.Context;
import android.graphics.Rect;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import mobi.parchment.widget.adapterview.ParchmentViewTestFixtures.FixedRowsAdapter;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;

@RunWith(RobolectricTestRunner.class)
public final class ShelfFocusTransferTest {
    private static final int WIDTH = 300;
    private static final int ROW = 100;
    private static final int CARD = 80;
    private static final int LAST_ROW = 19;
    private static final int REMEMBERED = 15;
    private ActivityController<Activity> mController;
    private AbstractAdapterView<Rows, View> mFeed;
    private Shelf mShelf;

    @Before
    public void mount() {
        mController = Robolectric.buildActivity(Activity.class);
        final Activity activity = mController.setup().visible().windowFocusChanged(true).get();
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        mFeed = new ListView<>(activity);
        final Rows rows = new Rows();
        mFeed.setAdapter(rows);
        ParchmentViewTestFixtures.mountAndLayout(root, mFeed, WIDTH, 3 * ROW);
        mShelf = rows.mShelf;
    }

    @After
    public void close() {
        ParchmentViewTestFixtures.closeActivity(mController);
    }

    @Test
    public void downThroughTwoWrappersResumesTheRememberedCardInShelfCoordinates() {
        final View remembered = mShelf.getChildAt(1);
        assertThat(remembered.requestFocus()).isTrue();
        assertThat(column(0, 2).requestFocus()).isTrue();
        mShelf.mPrevious = null;
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        assertThat(mFeed.findFocus()).isSameAs(remembered);
        // Two left margins (10 and 22) and a wrapper scrolled 4 pixels toward the end.
        assertThat(mShelf.mPrevious).isEqualTo(new Rect(172, -100, 272, 0));
    }

    @Test
    public void theActionBesideAShelfRemainsReachableFromItsOwnColumn() {
        final FrameLayout row = (FrameLayout) mFeed.getChildAt(1);
        final View action = new Column(row.getContext());
        row.addView(action, WIDTH / 3, ROW);
        final FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) mShelf.getLayoutParams();
        params.leftMargin = WIDTH / 3;
        params.width = 2 * CARD;
        mShelf.setLayoutParams(params);
        ParchmentViewTestFixtures.layoutExactly(mFeed, WIDTH, 3 * ROW);
        assertThat(column(0, 0).requestFocus()).isTrue();
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        assertThat(mFeed.findFocus()).isSameAs(action);
    }

    @Test
    public void movingToTheEndCannotUseTheOldColumnFromADiscardedWindow() {
        assertThat(column(0, 2).requestFocus()).isTrue();
        press(KeyEvent.KEYCODE_MOVE_END);
        final Column first = column(LAST_ROW, 0);
        assertThat(mFeed.findFocus()).isSameAs(first);
        assertThat(first.mPrevious).isNull();
    }

    @Test
    public void aScrollListenerMovingFocusCannotOverwriteTheOutgoingColumn() {
        assertThat(column(2, 2).requestFocus()).isTrue();
        final MoveDuringScroll listener = new MoveDuringScroll();
        mFeed.addOnScrollListener(listener);
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        assertThat(listener.mRan).isTrue();
        assertThat(mFeed.findFocus()).isSameAs(column(3, 2));
    }

    @Test
    public void aHiddenShelfDefersRevealingTheRememberedCardUntilVisible() {
        rememberFarCard();
        mShelf.setVisibility(View.INVISIBLE);
        verifyDeferredEntry();
        mShelf.setVisibility(View.VISIBLE);
        verifyRestoredEntry();
    }

    @Test
    public void aDisabledShelfDoesNotScrollToAnEnabledDescendant() {
        rememberFarCard();
        mShelf.setEnabled(false);
        verifyDeferredEntry();
        mShelf.setEnabled(true);
        verifyRestoredEntry();
    }

    @Test
    public void aPassiveShelfCannotReclaimFocus() {
        rememberFarCard();
        final AbstractAdapterView<?, ?> host = mShelf;
        host.setSceneHost(null, true);
        assertThat(mShelf.requestFocus(View.FOCUS_DOWN)).isFalse();
        assertThat(column(0, 2).isFocused()).isTrue();
        host.setSceneHost(null, false);
        mShelf.forceLayout();
        ParchmentViewTestFixtures.layoutExactly(mShelf, 3 * CARD, ROW);
        verifyRestoredEntry();
    }

    private void rememberFarCard() {
        moveShelfTo(REMEMBERED - 1);
        assertThat(mShelf.getChildAt(1).requestFocus()).isTrue();
        assertThat(mShelf.getPositionForView(mShelf.findFocus())).isEqualTo(REMEMBERED);
        assertThat(column(0, 2).requestFocus()).isTrue();
        moveShelfTo(0);
        assertThat(mShelf.getLastVisiblePosition()).isLessThan(REMEMBERED);
    }

    private void moveShelfTo(final int position) {
        mShelf.scrollToPositionWithOffset(position, 0);
        ParchmentViewTestFixtures.layoutExactly(mShelf, 3 * CARD, ROW);
        assertThat(mShelf.getFirstVisiblePosition()).isEqualTo(position);
    }

    private void verifyDeferredEntry() {
        assertThat(mShelf.requestFocus(View.FOCUS_DOWN)).isFalse();
        assertThat(mShelf.getFirstVisiblePosition()).isZero();
        assertThat(column(0, 2).isFocused()).isTrue();
    }

    private void verifyRestoredEntry() {
        assertThat(mShelf.requestFocus(View.FOCUS_DOWN)).isTrue();
        assertThat(mShelf.getPositionForView(mShelf.findFocus())).isEqualTo(REMEMBERED);
        assertThat(mShelf.findFocus().getLeft()).isGreaterThanOrEqualTo(0);
        assertThat(mShelf.findFocus().getRight()).isLessThanOrEqualTo(mShelf.getWidth());
    }

    private void press(final int key) {
        assertThat(mFeed.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key))).isTrue();
        mFeed.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, key));
    }

    private Column column(final int position, final int column) {
        final ViewGroup row = (ViewGroup) mFeed.sceneLayout().getViewForPosition(position);
        return (Column) row.getChildAt(column);
    }

    private static final class MoveDuringScroll implements OnScrollListener {
        private boolean mRan;

        @Override
        public void onScrolled(final AbstractAdapterView<?, ?> host, final int displacement) {
            if (mRan || displacement == 0) return;
            mRan = true;
            final ViewGroup row = (ViewGroup) host.sceneLayout().getViewForPosition(2);
            assertThat(row.getChildAt(0).requestFocus()).isTrue();
            host.mFocusCoordinator.focusItem(1, View.FOCUS_UP, false, true);
        }

        @Override
        public void onScrollStateChanged(
                final AbstractAdapterView<?, ?> host, final ScrollState state) {}
    }

    private static final class Column extends View {
        private Rect mPrevious;

        Column(final Context context) {
            super(context);
            setFocusableInTouchMode(true);
        }

        @Override
        public boolean requestFocus(final int direction, final Rect previous) {
            mPrevious = previous == null ? null : new Rect(previous);
            return super.requestFocus(direction, previous);
        }
    }

    private static final class Shelf extends ListView<FixedRowsAdapter> {
        private Rect mPrevious;

        Shelf(final Context context) {
            super(context, Orientation.horizontal, SnapPosition.start);
        }

        @Override
        public boolean requestFocus(final int direction, final Rect previous) {
            mPrevious = previous == null ? null : new Rect(previous);
            return super.requestFocus(direction, previous);
        }
    }

    private static final class Rows extends BaseAdapter {
        private final ShelfStateStore mStore = new ShelfStateStore();
        private Shelf mShelf;

        @Override
        public int getCount() {
            return LAST_ROW + 1;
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
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final Context context = parent.getContext();
            return position == 1 ? shelfRow(context) : columns(context);
        }

        private View shelfRow(final Context context) {
            final FrameLayout row = new FrameLayout(context);
            row.setLayoutParams(new ViewGroup.LayoutParams(WIDTH, ROW));
            final FrameLayout wrapper = new FrameLayout(context);
            final FrameLayout.LayoutParams outer = new FrameLayout.LayoutParams(WIDTH - 10, ROW);
            outer.leftMargin = 10;
            row.addView(wrapper, outer);
            wrapper.scrollTo(4, 0);
            mShelf = new Shelf(context);
            final FrameLayout.LayoutParams inner = new FrameLayout.LayoutParams(3 * CARD, ROW);
            inner.leftMargin = 22;
            wrapper.addView(mShelf, inner);
            mStore.bind(42L, mShelf, new FixedRowsAdapter(24, CARD, ROW, true));
            return row;
        }

        private static View columns(final Context context) {
            final LinearLayout row = new LinearLayout(context);
            row.setLayoutParams(new ViewGroup.LayoutParams(WIDTH, ROW));
            for (int index = 0; index < 3; index++) {
                row.addView(new Column(context), WIDTH / 3, ROW);
            }
            return row;
        }
    }
}
