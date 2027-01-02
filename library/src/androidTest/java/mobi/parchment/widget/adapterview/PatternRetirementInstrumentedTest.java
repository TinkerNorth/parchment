// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Color;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.BaseAdapter;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.harness.PaintedPixels;
import mobi.parchment.harness.ParchmentViewHarness;
import mobi.parchment.harness.ParchmentViewHarness.ViewSetup;
import mobi.parchment.test.R;
import mobi.parchment.testing.rules.AccessibilitySyncRule;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class PatternRetirementInstrumentedTest {
    private static final int SIZE = 64;
    private static final int COUNT = 64;
    private static final int WINDOW = 5;
    private static final int JUMP = 10 * SIZE;

    @Rule public final AccessibilitySyncRule mAccessibility = new AccessibilitySyncRule(true);

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mActivity =
            new ActivityScenarioRule<>(HarnessActivity.class);

    private final Tiles mTiles = new Tiles(Color.RED);
    private ParchmentViewHarness<GridPatternView<BaseAdapter>> mHost;

    @Before
    public void attachStrip() {
        mHost =
                ParchmentViewHarness.attach(
                        mActivity.getScenario(),
                        R.layout.instrumented_runtime_horizontal,
                        WINDOW * SIZE,
                        SIZE);
        mHost.apply(new Strip());
        mHost.setAdapter(mTiles);
        assertPainted(mTiles, 0);
    }

    @Test
    public void distinctKeyboardAndReaderTargetsKeepTheirViewsAcrossAJumpAndReturn() {
        mHost.apply(new FocusRoundTrip(mTiles));
        assertPainted(mTiles, 0);
    }

    @Test
    public void firstUnbindCanReplaceTheAdapterAndPaintAllFiveNewTilesAtTheLanding() {
        final Tiles replacement = new Tiles(Color.BLUE);
        mHost.apply(new SwapOnUnbind(mTiles, replacement));
        mHost.apply(new CheckReplacement(mTiles, replacement));
        assertPainted(replacement, 10);
    }

    private void assertPainted(final Tiles owner, final int first) {
        final PaintedPixels pixels = mHost.paint();
        for (int index = 0; index < WINDOW; index++) {
            final int center = index * SIZE + SIZE / 2;
            assertEquals(owner.color(first + index), pixels.colourAt(center, SIZE / 2));
        }
    }

    private static final class Strip implements ViewSetup<GridPatternView<BaseAdapter>> {
        @Override
        public void setUp(final GridPatternView<BaseAdapter> grid) {
            ParchmentViewHarness.excludeDefaultFocusHighlight(grid);
            final List<GridPatternItemDefinition> tiles = new ArrayList<>();
            for (int column = 0; column < COUNT; column++) {
                tiles.add(new GridPatternItemDefinition(0, column, 1, 1));
            }
            grid.addGridPatternGroupDefinition(tiles);
            grid.setItemViewCacheSize(0);
            grid.setItemPrefetchEnabled(false);
        }
    }

    private static final class FocusRoundTrip implements ViewSetup<GridPatternView<BaseAdapter>> {
        private final Tiles mTiles;

        FocusRoundTrip(final Tiles tiles) {
            mTiles = tiles;
        }

        @Override
        public void setUp(final GridPatternView<BaseAdapter> grid) {
            final AbstractAdapterView<?, ?> host = grid;
            assertEquals(WINDOW, grid.getChildCount());
            final View keyboard = grid.getChildAt(1);
            final View reader = grid.getChildAt(3);
            assertTrue(keyboard.requestFocus());
            assertTrue(
                    reader.performAccessibilityAction(
                            AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null));
            host.scrollForInput(-JUMP);
            assertEquals(Arrays.asList(0, 2, 4), mTiles.mUnbound);
            assertEquals(WINDOW + 2, grid.getChildCount());
            assertSame(keyboard, grid.findFocus());
            assertTrue(reader.isAccessibilityFocused());
            assertSame(grid, reader.getParent());
            assertEquals(1, grid.getPositionForView(keyboard));
            assertEquals(3, grid.getPositionForView(reader));
            assertEquals(SIZE - JUMP, keyboard.getLeft());
            assertEquals(3 * SIZE - JUMP, reader.getLeft());

            mTiles.mUnbound.clear();
            host.scrollForInput(JUMP);
            assertEquals(Arrays.asList(14, 13, 12, 11, 10), mTiles.mUnbound);
            assertEquals(WINDOW, grid.getChildCount());
            assertSame(keyboard, grid.getChildAt(1));
            assertSame(reader, grid.getChildAt(3));
            assertSame(keyboard, grid.findFocus());
            assertTrue(reader.isAccessibilityFocused());
        }
    }

    private static final class SwapOnUnbind implements ViewSetup<GridPatternView<BaseAdapter>> {
        private final Tiles mOriginal;
        private final Tiles mNext;

        SwapOnUnbind(final Tiles original, final Tiles next) {
            mOriginal = original;
            mNext = next;
        }

        @Override
        public void setUp(final GridPatternView<BaseAdapter> grid) {
            mOriginal.mSwapHost = grid;
            mOriginal.mReplacement = mNext;
            final AbstractAdapterView<?, ?> host = grid;
            host.scrollForInput(-JUMP);
        }
    }

    private static final class CheckReplacement implements ViewSetup<GridPatternView<BaseAdapter>> {
        private final Tiles mOriginal;
        private final Tiles mNext;

        CheckReplacement(final Tiles original, final Tiles next) {
            mOriginal = original;
            mNext = next;
        }

        @Override
        public void setUp(final GridPatternView<BaseAdapter> grid) {
            assertSame(mNext, grid.getAdapter());
            assertEquals(WINDOW, mOriginal.mCreated.size());
            assertEquals(WINDOW, grid.getChildCount());
            for (int index = 0; index < WINDOW; index++) {
                final Tile old = mOriginal.mCreated.get(index);
                assertFalse(old.isAttachedToWindow());
                assertEquals(1, old.mUnbinds);
                assertEquals(1, old.mReleases);
                final Tile active = (Tile) grid.getChildAt(index);
                assertSame(mNext, active.mOwner);
                assertEquals(10 + index, grid.getPositionForView(active));
                assertEquals(10 + index, active.mPosition);
                assertEquals(0, active.mUnbinds);
                assertEquals(0, active.mReleases);
            }
        }
    }

    private static final class Tiles extends BaseAdapter {
        private final List<Tile> mCreated = new ArrayList<>();
        private final List<Integer> mUnbound = new ArrayList<>();
        private final int mColor;
        private GridPatternView<BaseAdapter> mSwapHost;
        private Tiles mReplacement;

        Tiles(final int color) {
            mColor = color;
        }

        int color(final int position) {
            return mColor | ((position + 1) << 8);
        }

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
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final Tile tile;
            if (recycled == null) {
                tile = new Tile(parent.getContext(), this);
                mCreated.add(tile);
            } else {
                tile = (Tile) recycled;
            }
            tile.mPosition = position;
            tile.setBackgroundColor(color(position));
            tile.setContentDescription("Tile " + position);
            return tile;
        }
    }

    private static final class Tile extends View implements RowLifecycle {
        private final Tiles mOwner;
        private int mPosition;
        private int mUnbinds;
        private int mReleases;

        Tile(final Context context, final Tiles owner) {
            super(context);
            ParchmentViewHarness.excludeDefaultFocusHighlight(this);
            mOwner = owner;
            setLayoutParams(new ViewGroup.LayoutParams(SIZE, SIZE));
            setFocusableInTouchMode(true);
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        }

        @Override
        public void onRowUnbound() {
            mUnbinds++;
            mOwner.mUnbound.add(mPosition);
            final GridPatternView<BaseAdapter> grid = mOwner.mSwapHost;
            if (grid == null) return;
            mOwner.mSwapHost = null;
            grid.setAdapter(mOwner.mReplacement);
        }

        @Override
        public void onRowReleased() {
            mReleases++;
        }
    }
}
