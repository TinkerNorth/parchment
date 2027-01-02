// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.os.Parcelable;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo.CollectionInfo;
import android.view.accessibility.AccessibilityNodeInfo.CollectionItemInfo;
import java.time.Duration;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridview.GridSpanSizeLookup;
import mobi.parchment.widget.adapterview.gridview.GridView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
public final class GridSpanUpdatesTest {
    private static final int WIDTH = 300;
    private static final int HEIGHT = 120;
    private final Activity mActivity = Robolectric.buildActivity(Activity.class).setup().get();

    @Test
    public void prependingBeforeAWideCardAnimatesItsNeighborAcrossBothAxes() {
        final Cards cards = new Cards(12, true);
        cards.mFeature = 0;
        final GridView<Cards> grid = grid(cards);
        grid.setItemAnimationsEnabled(true);
        final View before = child(grid, 1);
        final int oldLeft = before.getLeft();
        final int oldTop = before.getTop();
        assertThat(oldLeft).isEqualTo(200);

        cards.mInserted = 1;
        cards.notifyItemRangeInserted(0, 1);
        size(grid);
        final View moved = child(grid, 2);
        assertThat(grid.getItemIdAtPosition(2)).isEqualTo(1);
        assertThat(moved.getLeft()).isZero();
        assertThat(moved.getTop()).isEqualTo(oldTop + before.getHeight());
        assertThat(moved.getX()).isEqualTo((float) oldLeft);
        assertThat(moved.getY()).isEqualTo((float) oldTop);
        assertThat(child(grid, 0).getAlpha()).isZero();

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
        assertThat(moved.getTranslationX()).isZero();
        assertThat(moved.getTranslationY()).isZero();
        assertThat(child(grid, 0).getAlpha()).isEqualTo(1f);
    }

    @Test
    public void spanChangeReflowsTheDrawnWindowAndInsertionCarriesItsSelection() {
        final Cards cards = new Cards(36, true);
        final GridView<Cards> grid = grid(cards);
        grid.setSelection(2);
        cards.mFeature = 1;
        cards.notifyItemRangeChanged(1, 1, "featured");
        size(grid);
        assertThat(child(grid, 2).getTop()).isEqualTo(child(grid, 0).getBottom());
        assertThat(item(grid, 1).getColumnSpan()).isEqualTo(2);
        assertThat(child(grid, 1).getTag()).isEqualTo("featured");
        assertThat(grid.getSelectedItemId()).isEqualTo(2);

        cards.mInserted = 1;
        cards.notifyItemRangeInserted(0, 1);
        size(grid);
        assertThat(grid.getSelectedItemPosition()).isEqualTo(3);
        assertThat(grid.getSelectedItemId()).isEqualTo(2);
        assertThat(child(grid, 2).getTop()).isEqualTo(child(grid, 3).getTop());
        assertThat(item(grid, 3).getColumnIndex()).isEqualTo(2);
    }

    @Test
    public void retypedSecondRowDoesNotReplayAnEarlierPayloadWhenSpansStayTheSame() {
        final Cards cards = new Cards(12, true);
        final GridView<Cards> grid = grid(cards);
        cards.mRetyped = 1;
        cards.notifyItemRangeChanged(0, 2, "increment");
        size(grid);

        assertThat(cards.mPayloadBinds).isOne();
        assertThat(child(grid, 1).getTag()).isEqualTo(1);
    }

    @Test
    public void coarseNotificationRebuildsTheBandAroundTheFocusedPositionalItem() {
        final Cards cards = new Cards(48, false);
        final GridView<Cards> grid = grid(cards);
        final AbstractAdapterView<?, ?> host = grid;
        host.scrollForInput(-80);
        final View focus = child(grid, 10);
        assertThat(focus.requestFocus()).isTrue();
        final int oldTop = focus.getTop();
        cards.mFeature = 0;
        cards.notifyDataSetChanged();
        size(grid);

        assertThat(child(grid, 10).getTop()).isEqualTo(oldTop);
        assertThat(grid.getPositionForView(grid.findFocus())).isEqualTo(10);
        assertThat(item(grid, 10).getColumnIndex()).isEqualTo(2);
    }

    @Test
    public void sameCountReorderFindsTheFocusedStableIdInItsNewBand() {
        final Cards cards = new Cards(48, true);
        final GridView<Cards> grid = grid(cards);
        final AbstractAdapterView<?, ?> host = grid;
        host.scrollForInput(-80);
        grid.setSelection(10);
        final View focus = child(grid, 10);
        assertThat(focus.requestFocus()).isTrue();
        final int oldTop = focus.getTop();
        cards.mInserted = 1;
        cards.mCount--;
        cards.mFeature = 10;
        cards.notifyDataSetChanged();
        size(grid);

        assertThat(grid.getSelectedItemId()).isEqualTo(10);
        assertThat(grid.getSelectedItemPosition()).isEqualTo(11);
        assertThat(grid.getPositionForView(grid.findFocus())).isEqualTo(11);
        assertThat(child(grid, 11).getTop()).isEqualTo(oldTop);
        assertThat(item(grid, 11).getColumnSpan()).isEqualTo(2);
    }

    @Test
    public void reattachingAfterAMissedSpanChangePreservesThePositionalAnchor() {
        final Cards cards = new Cards(60, false);
        final GridView<Cards> grid = grid(cards);
        final AbstractAdapterView<?, ?> host = grid;
        host.scrollForInput(-150);
        final int anchor = grid.getFirstVisiblePosition();
        final int offset = child(grid, anchor).getTop();
        final ViewGroup parent = (ViewGroup) grid.getParent();
        parent.removeView(grid);
        assertThat(grid.createAccessibilityNodeInfo().getCollectionInfo().getRowCount())
                .isEqualTo(20);
        cards.mFullBefore = 6;
        cards.notifyDataSetChanged();
        parent.addView(grid);
        size(grid);
        assertThat(grid.createAccessibilityNodeInfo().getCollectionInfo().getRowCount())
                .isEqualTo(24);
        assertThat(child(grid, anchor).getTop()).isEqualTo(offset);
    }

    @Test
    public void replacingAndClearingTheLookupRetainsThePartlyVisibleFocusedItem() {
        final Cards cards = new Cards(48, false);
        final GridView<Cards> grid = grid(cards);
        final AbstractAdapterView<?, ?> host = grid;
        host.scrollForInput(-80);
        grid.setSelection(11);
        final View focus = child(grid, 11);
        assertThat(focus.requestFocus()).isTrue();
        final int oldTop = focus.getTop();
        final Cards policy = new Cards(48, false);
        policy.mFeature = 11;
        grid.setSpanSizeLookup(policy);
        size(grid);
        assertThat(item(grid, 11).getColumnIndex()).isZero();
        assertThat(child(grid, 11).getTop()).isEqualTo(oldTop);
        assertThat(grid.getPositionForView(grid.findFocus())).isEqualTo(11);
        grid.setSpanSizeLookup(null);
        size(grid);
        assertThat(item(grid, 11).getColumnIndex()).isEqualTo(2);
        assertThat(child(grid, 11).getTop()).isEqualTo(oldTop);
        assertThat(grid.getSelectedItemPosition()).isEqualTo(11);
    }

    @Test
    public void savedPositionalAnchorSurvivesNewFixedCountAndNewSpanPolicy() {
        final Cards cards = new Cards(80, false);
        final GridView<Cards> original = grid(cards);
        final AbstractAdapterView<?, ?> host = original;
        host.scrollForInput(-125);
        final View focus = child(original, 17);
        assertThat(focus.requestFocus()).isTrue();
        original.setSelection(17);
        final int offset = focus.getTop();
        final Parcelable state = host.onSaveInstanceState();

        final GridView<Cards> restored = new GridView<>(mActivity);
        restored.setFixedLaneCount(2);
        cards.mFeature = 17;
        restored.setSpanSizeLookup(cards);
        final AbstractAdapterView<?, ?> restoringHost = restored;
        restoringHost.onRestoreInstanceState(state);
        restored.setAdapter(cards);
        mActivity.setContentView(restored);
        size(restored);

        assertThat(restored.getSelectedItemPosition()).isEqualTo(17);
        assertThat(child(restored, 17).getTop()).isEqualTo(offset);
        assertThat(restored.getPositionForView(restored.findFocus())).isEqualTo(17);
        assertThat(item(restored, 17).getColumnSpan()).isEqualTo(2);
    }

    @Test
    @Config(sdk = {24, 33, 35, 36})
    public void arrowsAndAccessibilityUseTheSameOccupiedLanesInBothOrientations() {
        final Cards cards = new Cards(5, false);
        cards.mFeature = 1;
        final GridView<Cards> vertical = grid(cards);
        assertThat(item(vertical, 1).getColumnSpan()).isEqualTo(2);
        assertThat(item(vertical, 1).getColumnIndex()).isOne();
        assertThat(item(vertical, 4).getRowIndex()).isOne();
        final CollectionInfo collection =
                vertical.createAccessibilityNodeInfo().getCollectionInfo();
        assertThat(collection.getRowCount()).isEqualTo(2);
        assertThat(collection.getColumnCount()).isEqualTo(3);
        assertThat(collection.isHierarchical()).isFalse();
        assertThat(collection.getSelectionMode()).isEqualTo(CollectionInfo.SELECTION_MODE_SINGLE);
        assertThat(child(vertical, 4).requestFocus()).isTrue();
        key(vertical, KeyEvent.KEYCODE_DPAD_UP);
        assertThat(vertical.getSelectedItemPosition()).isOne();
        assertThat(item(vertical, 1).isSelected()).isTrue();
        assertThat(isLegacyItemHeading(item(vertical, 1))).isFalse();
        assertThat(item(vertical, 4).isSelected()).isFalse();
        key(vertical, KeyEvent.KEYCODE_DPAD_LEFT);
        assertThat(vertical.getSelectedItemPosition()).isZero();

        final ViewGroup root =
                (ViewGroup) View.inflate(mActivity, R.layout.wrap_content_horizontal_grid, null);
        final GridView<Cards> horizontal = root.findViewById(R.id.wrap_content_view);
        root.removeView(horizontal);
        horizontal.setFixedLaneCount(3);
        horizontal.setAdapter(cards);
        horizontal.setSpanSizeLookup(cards);
        mActivity.setContentView(horizontal);
        cards.mHorizontal = true;
        size(horizontal);
        final CollectionInfo rotated = horizontal.createAccessibilityNodeInfo().getCollectionInfo();
        assertThat(rotated.getRowCount()).isEqualTo(3);
        assertThat(rotated.getColumnCount()).isEqualTo(2);
        assertThat(item(horizontal, 1).getRowSpan()).isEqualTo(2);
        assertThat(item(horizontal, 1).getRowIndex()).isOne();
        assertThat(item(horizontal, 4).getColumnIndex()).isOne();
        assertThat(child(horizontal, 4).requestFocus()).isTrue();
        key(horizontal, KeyEvent.KEYCODE_DPAD_LEFT);
        assertThat(horizontal.getSelectedItemPosition()).isOne();
    }

    @SuppressWarnings(
            "deprecation") // CollectionItemInfo.isHeading is the public heading flag on API 24.
    private static boolean isLegacyItemHeading(final CollectionItemInfo info) {
        return info.isHeading();
    }

    @Test
    public void centerJumpToAShortMemberAlignsItsNewTallBand() {
        final GridView<Cards> grid =
                View.inflate(mActivity, R.layout.settle_grid_center, null)
                        .findViewById(R.id.settle_grid);
        final Cards cards = new Cards(90, true);
        cards.mFeature = 0;
        cards.mTallId = 32;
        grid.setFixedLaneCount(3);
        grid.setSpanSizeLookup(cards);
        grid.setAdapter(cards);
        mActivity.setContentView(grid);
        size(grid);
        grid.setSelection(33);
        size(grid);
        final View tall = child(grid, 32);
        assertThat(grid.getSelectedItemPosition()).isEqualTo(33);
        assertThat(tall.getTop() + tall.getBottom()).isEqualTo(HEIGHT);
        assertThat(child(grid, 33).getTop()).isEqualTo(tall.getTop());
    }

    @Test
    public void keyedBackgroundMappingTracksChangedBandStartsEvenWithTheSameNumberOfBands() {
        final Cards backCards = new Cards(8, true);
        final GridView<Cards> background = new GridView<>(mActivity);
        background.setFixedLaneCount(3);
        background.setAdapter(backCards);
        background.setSpanSizeLookup(backCards);
        final GridView<Cards> foreground = new GridView<>(mActivity);
        foreground.setAdapter(new Cards(1, true));
        final ParallaxView stage = new ParallaxView(mActivity);
        stage.addView(background);
        stage.addView(foreground);
        stage.setOptions(
                new ParallaxOptions.Builder()
                        .sceneMap(new ParallaxSceneMap(new long[] {0}, new long[] {3}))
                        .presentation(ParallaxOptions.Presentation.ONE_SCENE)
                        .build());
        mActivity.setContentView(stage);
        size(stage);
        assertThat(background.getFirstVisiblePosition()).isEqualTo(3);

        backCards.mFeature = 1;
        backCards.notifyItemRangeChanged(1, 1, null);
        size(stage);
        assertThat(background.getChildCount()).isZero();
        background.setSpanSizeLookup(null);
        size(stage);
        assertThat(background.getFirstVisiblePosition()).isEqualTo(3);
    }

    private GridView<Cards> grid(final Cards cards) {
        final GridView<Cards> grid = new GridView<>(mActivity);
        grid.setFixedLaneCount(3);
        grid.setSpanSizeLookup(cards);
        grid.setAdapter(cards);
        mActivity.setContentView(grid);
        size(grid);
        return grid;
    }

    private static void key(final View view, final int code) {
        assertThat(view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code))).isTrue();
    }

    private static View child(final GridView<?> grid, final int position) {
        for (int index = 0; index < grid.getChildCount(); index++) {
            final View child = grid.getChildAt(index);
            if (grid.getPositionForView(child) == position) return child;
        }
        throw new AssertionError("No drawn item at " + position);
    }

    private static CollectionItemInfo item(final GridView<?> grid, final int position) {
        return child(grid, position).createAccessibilityNodeInfo().getCollectionItemInfo();
    }

    private static void size(final View view) {
        view.measure(
                View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, WIDTH, HEIGHT);
    }

    private static final class Cards extends IncrementalAdapter implements GridSpanSizeLookup {
        private final boolean mStable;
        private int mCount;
        private int mInserted;
        private int mFullBefore;
        private int mFeature = -100;
        private int mTallId = -100;
        private int mRetyped = -1;
        private int mPayloadBinds;
        private boolean mHorizontal;

        Cards(final int count, final boolean stable) {
            mCount = count;
            mStable = stable;
        }

        @Override
        public int getSpanSize(final int position, final int lanes) {
            if (position < mFullBefore) return lanes;
            return getItemId(position) == mFeature ? Math.min(2, lanes) : 1;
        }

        @Override
        public int getCount() {
            return mCount + mInserted;
        }

        @Override
        public Object getItem(final int position) {
            return getItemId(position);
        }

        @Override
        public long getItemId(final int position) {
            return position - mInserted;
        }

        @Override
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(final int position) {
            return position == mRetyped ? 1 : 0;
        }

        @Override
        public boolean hasStableIds() {
            return mStable;
        }

        @Override
        public View getView(
                final int position, final View view, final ViewGroup parent, final Object payload) {
            mPayloadBinds++;
            view.setTag(payload);
            return view;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final View card = recycled == null ? new View(parent.getContext()) : recycled;
            final int extent = getItemId(position) == mTallId ? 80 : 24;
            final int fill = ViewGroup.LayoutParams.MATCH_PARENT;
            card.setLayoutParams(
                    new ViewGroup.LayoutParams(
                            mHorizontal ? extent : fill, mHorizontal ? fill : extent));
            card.setTag(getItemViewType(position));
            card.setFocusableInTouchMode(true);
            return card;
        }
    }
}
