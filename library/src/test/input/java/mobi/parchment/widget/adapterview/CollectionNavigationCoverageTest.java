// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import java.util.BitSet;
import mobi.parchment.widget.adapterview.SharedTestAdapters.FixedRows;
import mobi.parchment.widget.adapterview.SharedTestViews.HorizontalListView;
import mobi.parchment.widget.adapterview.SharedTestViews.VerticalListView;
import mobi.parchment.widget.adapterview.listview.ListView;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryItemAspectRatios;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "mdpi")
public final class CollectionNavigationCoverageTest {

    private ActivityController<Activity> mController;
    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mController = Robolectric.buildActivity(Activity.class).setup();
        mActivity = mController.get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
    }

    @After
    public void tearDown() {
        ParchmentViewTestFixtures.closeActivity(mController);
    }

    @Test
    public void enterVisibleFocusCoversDisabledEmptySelectedDrawnAndFallbackPaths() {
        final VerticalListView<Adapter> list = new VerticalListView<>(mActivity);
        final CollectionNavigation nav = ((AbstractAdapterView<?, ?>) list).mNavigation;
        // Empty host returns false.
        assertThat(nav.enterVisibleFocus(KeyEvent.KEYCODE_DPAD_DOWN)).isFalse();

        final SelectableRows adapter = new SelectableRows(mActivity, 10, 100);
        list.setAdapter(adapter);
        mount(list, 200, 300);

        // Disabled host returns false.
        list.setEnabled(false);
        assertThat(nav.enterVisibleFocus(KeyEvent.KEYCODE_DPAD_DOWN)).isFalse();
        list.setEnabled(true);

        // All items disabled -> firstEnabled returns INVALID_POSITION -> returns false.
        for (int i = 0; i < 10; i++) {
            adapter.disable(i);
        }
        assertThat(nav.enterVisibleFocus(KeyEvent.KEYCODE_DPAD_DOWN)).isFalse();
        for (int i = 0; i < 10; i++) {
            adapter.enable(i);
        }

        // No prior selection -> enters first visible enabled item forward (0) and backward (last
        // visible).
        assertThat(nav.enterVisibleFocus(KeyEvent.KEYCODE_DPAD_DOWN)).isTrue();
        assertThat(list.getSelectedItemPosition()).isZero();

        list.clearFocus();
        assertThat(nav.enterVisibleFocus(KeyEvent.KEYCODE_DPAD_UP)).isTrue();
        assertThat(list.getSelectedItemPosition()).isGreaterThanOrEqualTo(0);

        // Selected item drawn & enabled is reused directly.
        list.setSelection(1);
        ParchmentViewTestFixtures.layoutExactly(list, 200, 300);
        list.clearFocus();
        assertThat(nav.enterVisibleFocus(KeyEvent.KEYCODE_DPAD_DOWN)).isTrue();
        assertThat(list.getSelectedItemPosition()).isEqualTo(1);

        // Selected item disabled -> falls back to firstEnabled.
        adapter.disable(1);
        list.clearFocus();
        assertThat(nav.enterVisibleFocus(KeyEvent.KEYCODE_DPAD_DOWN)).isTrue();
        assertThat(list.getSelectedItemPosition()).isZero();
        adapter.enable(1);

        // Selected item off-screen (not drawn) -> falls back to firstEnabled.
        list.setSelection(9);
        list.scrollToPosition(0);
        ParchmentViewTestFixtures.layoutExactly(list, 200, 300);
        list.clearFocus();
        assertThat(nav.enterVisibleFocus(KeyEvent.KEYCODE_DPAD_DOWN)).isTrue();
    }

    @Test
    public void moveCoversGuardsNonDirectionalCrossAxisWithinItemOversizedAndSpatial() {
        final VerticalListView<Adapter> list = new VerticalListView<>(mActivity);
        final CollectionNavigation nav = ((AbstractAdapterView<?, ?>) list).mNavigation;
        assertThat(nav.move(KeyEvent.KEYCODE_DPAD_DOWN, false)).isFalse();

        // Single oversized item (> viewport height) scrolls incrementally via
        // singleOversizedItemStepPx.
        final ListView<Adapter> oversizedList =
                new ListView<>(mActivity, Orientation.vertical, SnapPosition.onScreen);
        final CollectionNavigation oversizedNav =
                ((AbstractAdapterView<?, ?>) oversizedList).mNavigation;
        oversizedList.setAdapter(new OversizedSingleAdapter(mActivity, 900));
        mount(oversizedList, 200, 300);
        assertThat(oversizedNav.move(KeyEvent.KEYCODE_A, false)).isFalse();
        assertThat(oversizedNav.move(KeyEvent.KEYCODE_DPAD_RIGHT, false)).isFalse();
        assertThat(oversizedNav.move(KeyEvent.KEYCODE_DPAD_DOWN, false)).isTrue();
        // Selecting the oversized single item reveals its bottom edge; DPAD_UP scrolls up, then
        // DPAD_DOWN scrolls back down.
        assertThat(oversizedNav.move(KeyEvent.KEYCODE_DPAD_UP, false)).isTrue();
        assertThat(oversizedNav.move(KeyEvent.KEYCODE_DPAD_DOWN, false)).isTrue();

        // Disabled host returns false.
        list.setAdapter(FixedRows.stable(6, 200, 100).withContext(mActivity).withFocusable(true));
        mount(list, 200, 300);
        list.setEnabled(false);
        assertThat(nav.move(KeyEvent.KEYCODE_DPAD_DOWN, false)).isFalse();
        list.setEnabled(true);

        // Multi-button compound row exercises moveWithinItem() before advancing to next item.
        list.setAdapter(new TwoButtonRowAdapter(mActivity, 6));
        ParchmentViewTestFixtures.layoutExactly(list, 200, 300);
        final ViewGroup row0 = (ViewGroup) list.sceneLayout().getViewForPosition(0);
        assertThat(row0).isNotNull();
        final View firstButton = row0.getChildAt(0);
        final View secondButton = row0.getChildAt(1);
        assertThat(firstButton.requestFocus()).isTrue();
        assertThat(nav.move(KeyEvent.KEYCODE_DPAD_RIGHT, false)).isTrue();
        assertThat(list.findFocus()).isSameAs(secondButton);
        assertThat(nav.move(KeyEvent.KEYCODE_DPAD_DOWN, true)).isTrue();
        assertThat(list.getSelectedItemPosition()).isEqualTo(1);

        // SpatialLayout delegation via MasonryGridView for both move() and neighborForKey().
        final MasonryGridView<Adapter> masonry = new MasonryGridView<>(mActivity);
        final CollectionNavigation masonryNav = ((AbstractAdapterView<?, ?>) masonry).mNavigation;
        masonry.setAdapter(new FocusableMasonryRows(mActivity, 10));
        mount(masonry, 200, 300);
        assertThat(
                        masonryNav.neighborForKey(
                                LayoutManager.INVALID_POSITION, KeyEvent.KEYCODE_DPAD_DOWN))
                .isEqualTo(LayoutManager.INVALID_POSITION);
        assertThat(masonryNav.neighborForKey(0, KeyEvent.KEYCODE_A))
                .isEqualTo(LayoutManager.INVALID_POSITION);
        assertThat(masonryNav.neighborForKey(0, KeyEvent.KEYCODE_DPAD_RIGHT)).isEqualTo(1);
        assertThat(masonryNav.neighborForKey(0, KeyEvent.KEYCODE_DPAD_DOWN)).isEqualTo(2);
        assertThat(masonryNav.move(KeyEvent.KEYCODE_DPAD_DOWN, false)).isTrue();
        assertThat(masonryNav.move(KeyEvent.KEYCODE_DPAD_RIGHT, false)).isTrue();

        // Linear neighborForKey on horizontal list.
        final HorizontalListView hList = new HorizontalListView(mActivity);
        final CollectionNavigation hNav = ((AbstractAdapterView<?, ?>) hList).mNavigation;
        assertThat(hNav.neighborForKey(0, KeyEvent.KEYCODE_DPAD_RIGHT))
                .isEqualTo(LayoutManager.INVALID_POSITION);
        hList.setAdapter(FixedRows.stable(6, 100, 100).withContext(mActivity).withFocusable(true));
        mount(hList, 300, 100);
        assertThat(hNav.neighborForKey(0, KeyEvent.KEYCODE_DPAD_RIGHT)).isEqualTo(1);
        assertThat(hNav.neighborForKey(1, KeyEvent.KEYCODE_DPAD_LEFT)).isZero();
        assertThat(CollectionNavigation.isDirectionalKey(KeyEvent.KEYCODE_DPAD_UP)).isTrue();
        assertThat(CollectionNavigation.isNavigationKey(KeyEvent.KEYCODE_PAGE_DOWN)).isTrue();
        assertThat(CollectionNavigation.isPageOrBoundaryKey(KeyEvent.KEYCODE_MOVE_HOME)).isTrue();
        assertThat(CollectionNavigation.focusDirection(KeyEvent.KEYCODE_DPAD_LEFT))
                .isEqualTo(View.FOCUS_LEFT);
    }

    @Test
    public void movePageOrBoundaryCoversHomeEndPageUpDownChannelsReversedAndNoSource() {
        final VerticalListView<Adapter> list = new VerticalListView<>(mActivity);
        final CollectionNavigation nav = ((AbstractAdapterView<?, ?>) list).mNavigation;
        final SelectableRows adapter = new SelectableRows(mActivity, 20, 100);
        list.setAdapter(adapter);
        mount(list, 200, 300);

        // No current selection/focus -> PAGE_DOWN uses firstVisible anchor, PAGE_UP uses
        // lastVisible.
        assertThat(nav.move(KeyEvent.KEYCODE_PAGE_DOWN, false)).isTrue();
        assertThat(list.getSelectedItemPosition()).isGreaterThan(0);

        // BUTTON_R1 and CHANNEL_DOWN also page forward; PAGE_UP pages backward.
        final int afterPageDown = list.getSelectedItemPosition();
        assertThat(nav.move(KeyEvent.KEYCODE_BUTTON_R1, true)).isTrue();
        assertThat(list.getSelectedItemPosition()).isGreaterThan(afterPageDown);

        final int afterR1 = list.getSelectedItemPosition();
        assertThat(nav.move(KeyEvent.KEYCODE_CHANNEL_DOWN, false)).isTrue();
        assertThat(list.getSelectedItemPosition()).isGreaterThan(afterR1);

        assertThat(nav.move(KeyEvent.KEYCODE_PAGE_UP, false)).isTrue();

        // MOVE_END and MOVE_HOME jump to boundary positions.
        assertThat(nav.move(KeyEvent.KEYCODE_MOVE_END, false)).isTrue();
        assertThat(list.getSelectedItemPosition()).isEqualTo(19);
        assertThat(nav.move(KeyEvent.KEYCODE_MOVE_HOME, false)).isTrue();
        assertThat(list.getSelectedItemPosition()).isZero();

        // Disable all items -> HOME/END and PAGE_DOWN return false cleanly.
        for (int i = 0; i < 20; i++) {
            adapter.disable(i);
        }
        assertThat(nav.move(KeyEvent.KEYCODE_MOVE_END, false)).isFalse();
        assertThat(nav.move(KeyEvent.KEYCODE_PAGE_DOWN, false)).isFalse();
        for (int i = 0; i < 20; i++) {
            adapter.enable(i);
        }

        // Reversed reading line flips PAGE_DOWN/PAGE_UP direction.
        final VerticalListView<Adapter> reversed = new VerticalListView<>(mActivity);
        reversed.setReverseLayout(true);
        final CollectionNavigation revNav = ((AbstractAdapterView<?, ?>) reversed).mNavigation;
        reversed.setAdapter(new SelectableRows(mActivity, 15, 100));
        mount(reversed, 200, 300);
        assertThat(revNav.move(KeyEvent.KEYCODE_PAGE_UP, false)).isTrue();
        assertThat(revNav.move(KeyEvent.KEYCODE_PAGE_DOWN, false)).isTrue();
        assertThat(revNav.move(KeyEvent.KEYCODE_MOVE_END, false)).isTrue();
        assertThat(revNav.move(KeyEvent.KEYCODE_MOVE_HOME, false)).isTrue();
    }

    private void mount(final View view, final int width, final int height) {
        ParchmentViewTestFixtures.mountAndLayout(mRoot, view, width, height);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static final class SelectableRows extends BaseAdapter {
        private final Context mContext;
        private final int mCount;
        private final int mRowHeight;
        private final BitSet mDisabled = new BitSet();

        SelectableRows(final Context context, final int count, final int rowHeight) {
            mContext = context;
            mCount = count;
            mRowHeight = rowHeight;
        }

        void disable(final int pos) {
            mDisabled.set(pos);
        }

        void enable(final int pos) {
            mDisabled.clear(pos);
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return Integer.valueOf(position);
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
        public boolean isEnabled(final int position) {
            return !mDisabled.get(position);
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View row = convertView != null ? convertView : new View(mContext);
            row.setLayoutParams(new ViewGroup.LayoutParams(200, mRowHeight));
            row.setFocusable(!mDisabled.get(position));
            return row;
        }
    }

    private static final class TwoButtonRowAdapter extends BaseAdapter {
        private final Context mContext;
        private final int mCount;

        TwoButtonRowAdapter(final Context context, final int count) {
            mContext = context;
            mCount = count;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return Integer.valueOf(position);
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final LinearLayout row = new LinearLayout(mContext);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setLayoutParams(new ViewGroup.LayoutParams(200, 100));
            final Button left = new Button(mContext);
            left.setFocusable(true);
            final Button right = new Button(mContext);
            right.setFocusable(true);
            row.addView(left, new LinearLayout.LayoutParams(100, 100));
            row.addView(right, new LinearLayout.LayoutParams(100, 100));
            return row;
        }
    }

    private static final class FocusableMasonryRows extends BaseAdapter
            implements MasonryItemAspectRatios {
        private final Context mContext;
        private final int mCount;

        FocusableMasonryRows(final Context context, final int count) {
            mContext = context;
            mCount = count;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return Integer.valueOf(position);
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public float getItemAspectRatio(final int position) {
            return 1.0f;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View tile = convertView != null ? convertView : new View(mContext);
            tile.setFocusable(true);
            return tile;
        }
    }

    private static final class OversizedSingleAdapter extends BaseAdapter {
        private final Context mContext;
        private final int mHeightPx;

        OversizedSingleAdapter(final Context context, final int heightPx) {
            mContext = context;
            mHeightPx = heightPx;
        }

        @Override
        public int getCount() {
            return 1;
        }

        @Override
        public Object getItem(final int position) {
            return Integer.valueOf(position);
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View view =
                    new View(mContext) {
                        @Override
                        protected void onMeasure(
                                final int widthMeasureSpec, final int heightMeasureSpec) {
                            setMeasuredDimension(200, mHeightPx);
                        }
                    };
            view.setFocusable(true);
            return view;
        }
    }
}
