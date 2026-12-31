// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.AnimationFrameSchedulingTest.CountingGridPatternView;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class PatternRetirementTest {
    private static final int TILE = 64;
    private static final int WIDTH = 5 * TILE;
    private static final int JUMP = 10 * TILE;
    private static final int COUNT = 64;
    private final Activity mActivity = Robolectric.buildActivity(Activity.class).setup().get();
    private final Tiles mTiles = new Tiles();
    private CountingGridPatternView mGrid;

    @Before
    public void mountFiveTiles() {
        mGrid =
                (CountingGridPatternView)
                        View.inflate(mActivity, R.layout.counting_grid_pattern_view, null);
        final List<GridPatternItemDefinition> strip = new ArrayList<>();
        for (int column = 0; column < COUNT; column++) {
            strip.add(new GridPatternItemDefinition(0, column, 1, 1));
        }
        mGrid.addGridPatternGroupDefinition(strip);
        mGrid.setItemViewCacheSize(0);
        mGrid.setItemPrefetchEnabled(false);
        mGrid.setAdapter(mTiles);
        mActivity.setContentView(mGrid, new FrameLayout.LayoutParams(WIDTH, TILE));
        ProfileViews.layoutExact(mGrid, WIDTH, TILE);
        assertWindow(mTiles, 0);
        assertThat(mTiles.mBound).containsExactly(0, 1, 2, 3, 4);
    }

    @Test
    public void tenTileJumpAndReturnRetireOnlyNeighborsOfBothFocusOwners() {
        final AccessibilityManager manager =
                (AccessibilityManager) mActivity.getSystemService(Context.ACCESSIBILITY_SERVICE);
        shadowOf(manager).setEnabled(true);
        shadowOf(manager).setTouchExplorationEnabled(true);
        final View keyboard = mGrid.getChildAt(1);
        final View reader = mGrid.getChildAt(3);
        assertThat(keyboard.requestFocus()).isTrue();
        assertThat(
                        reader.performAccessibilityAction(
                                AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null))
                .isTrue();

        final AbstractAdapterView<?, ?> host = mGrid;
        mTiles.mBound.clear();
        host.scrollForInput(-JUMP);
        assertThat(mTiles.mUnbound).containsExactly(0, 2, 4);
        assertThat(mTiles.mBound).containsExactly(10, 11, 12, 13, 14);
        assertThat(mGrid.getChildCount()).isEqualTo(7);
        assertFocused(1, keyboard, -JUMP);
        assertFocused(3, reader, -JUMP);
        assertThat(mGrid.findFocus()).isSameAs(keyboard);
        assertThat(reader.isAccessibilityFocused()).isTrue();
        for (int position = 10; position < 15; position++) {
            final View tile = mGrid.mLayoutManager.getViewForPosition(position);
            assertTile(mTiles, tile, position, (position - 10) * TILE);
        }

        mTiles.mBound.clear();
        mTiles.mUnbound.clear();
        host.scrollForInput(JUMP);
        assertThat(mTiles.mUnbound).containsExactly(14, 13, 12, 11, 10);
        assertThat(mTiles.mBound).containsExactly(0, 2, 4);
        assertWindow(mTiles, 0);
        assertThat(mGrid.getChildAt(1)).isSameAs(keyboard);
        assertThat(mGrid.getChildAt(3)).isSameAs(reader);
        assertThat(mGrid.findFocus()).isSameAs(keyboard);
        assertThat(reader.isAccessibilityFocused()).isTrue();
    }

    @Test
    public void replacingTheAdapterOnFirstUnbindReleasesEachOldTileOnceAndKeepsTheJump() {
        final AbstractAdapterView<?, ?> host = mGrid;
        final Tiles replacement = new Tiles();
        mTiles.mSwapHost = mGrid;
        mTiles.mReplacement = replacement;
        host.scrollForInput(-JUMP);
        ProfileViews.layoutExact(mGrid, WIDTH, TILE);

        assertThat(mTiles.mBound).containsExactly(0, 1, 2, 3, 4);
        assertThat(mTiles.mUnbound).containsExactlyInAnyOrder(0, 1, 2, 3, 4);
        assertThat(mTiles.mReleased).containsExactlyInAnyOrder(0, 1, 2, 3, 4);
        assertWindow(replacement, 10);
        assertThat(replacement.mBound).containsExactly(10, 11, 12, 13, 14);
        assertThat(replacement.mUnbound).isEmpty();
        assertThat(replacement.mReleased).isEmpty();
    }

    private void assertFocused(final int position, final View tile, final int offset) {
        assertThat(mGrid.mLayoutManager.getViewForPosition(position)).isSameAs(tile);
        assertTile(mTiles, tile, position, offset + position * TILE);
    }

    private void assertWindow(final Tiles owner, final int first) {
        assertThat(mGrid.getAdapter()).isSameAs(owner);
        assertThat(mGrid.getChildCount()).isEqualTo(5);
        for (int index = 0; index < 5; index++) {
            assertTile(owner, mGrid.getChildAt(index), first + index, index * TILE);
        }
    }

    private void assertTile(
            final Tiles owner, final View view, final int position, final int left) {
        final Tile tile = (Tile) view;
        assertThat(tile.getParent()).isSameAs(mGrid);
        assertThat(tile.mOwner).isSameAs(owner);
        assertThat(tile.mPosition).isEqualTo(position);
        assertThat(mGrid.getPositionForView(tile)).isEqualTo(position);
        assertThat(tile.getLeft()).isEqualTo(left);
        assertThat(tile.getRight()).isEqualTo(left + TILE);
    }

    private static final class Tiles extends BaseAdapter {
        private final List<Integer> mBound = new ArrayList<>();
        private final List<Integer> mUnbound = new ArrayList<>();
        private final List<Integer> mReleased = new ArrayList<>();
        private CountingGridPatternView mSwapHost;
        private Tiles mReplacement;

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
        public View getView(final int position, final View reusable, final ViewGroup parent) {
            final Tile tile =
                    reusable == null ? new Tile(parent.getContext(), this) : (Tile) reusable;
            mBound.add(position);
            tile.mPosition = position;
            return tile;
        }
    }

    private static final class Tile extends View implements RowLifecycle {
        private final Tiles mOwner;
        private int mPosition;

        Tile(final Context context, final Tiles owner) {
            super(context);
            mOwner = owner;
            setLayoutParams(new ViewGroup.LayoutParams(TILE, TILE));
            setFocusableInTouchMode(true);
        }

        @Override
        public void onRowUnbound() {
            mOwner.mUnbound.add(mPosition);
            final CountingGridPatternView host = mOwner.mSwapHost;
            if (host == null) return;
            mOwner.mSwapHost = null;
            host.setAdapter(mOwner.mReplacement);
        }

        @Override
        public void onRowReleased() {
            mOwner.mReleased.add(mPosition);
        }
    }
}
