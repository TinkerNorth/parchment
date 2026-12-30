// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Rect;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo.CollectionItemInfo;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.StaggeredGridLayoutManager;
import androidx.test.annotation.UiThreadTest;
import androidx.test.core.app.ActivityScenario.ActivityAction;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.util.Map;
import java.util.TreeMap;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.harness.LaidOutChildren;
import mobi.parchment.harness.ParchmentViewHarness;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryItemAspectRatios;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class MasonryGridInstrumentedTest implements ActivityAction<HarnessActivity> {
    private static final int LANE = 64;
    private static final int WIDTH = LANE * 2;
    private static final int HEIGHT = 176;
    private static final int COUNT = 4096;
    private static final int XML_PADDING = 6;
    private static final int XML_WIDTH = 2 * XML_PADDING + 3 * LANE + 2 * 4;
    private static final int[] HEIGHTS = {128, 32, 32, 64, 16, 64, 128};
    private static final int TALL = 1024;
    private static final int SHORT = 8;

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mActivityRule =
            new ActivityScenarioRule<>(HarnessActivity.class);

    private HarnessActivity mActivity;

    @Before
    public void findActivity() {
        mActivityRule.getScenario().onActivity(this);
    }

    @Override
    public void perform(final HarnessActivity activity) {
        mActivity = activity;
    }

    @Test
    @UiThreadTest
    public void ordinaryAdapterLaysOutSquareTilesAtTheMeasuredColumnWidth() {
        final MasonryGridView<Gallery> grid = nativeHost(mActivity, new Gallery(12, false));
        assertItem(grid, 0, new Rect(0, 0, LANE, LANE), 0, 0);
        assertItem(grid, 1, new Rect(LANE, 0, WIDTH, LANE), 0, 1);
        assertItem(grid, 2, new Rect(0, LANE, LANE, WIDTH), 1, 0);
        grid.setFixedLaneCount(1);
        measure(grid, WIDTH);
        assertItem(grid, 0, new Rect(0, 0, WIDTH, WIDTH), 0, 0);
        assertItem(grid, 1, new Rect(0, WIDTH, WIDTH, 2 * WIDTH), 1, 0);
    }

    @Test
    @UiThreadTest
    public void aReplacementDuringRatioLookupOwnsBothLanesAndSubsequentUpdates() {
        final MasonryGridView<Gallery> grid = new MasonryGridView<>(mActivity);
        final Gallery replacement = new KnownGallery(2, false);
        final Gallery original = new SwitchingGallery(grid, replacement);
        grid.setAdapter(original);
        mount(mActivity, grid, WIDTH);
        assertSame(replacement, grid.getAdapter());
        assertEquals(0, original.mBinds);
        assertEquals(2, grid.getChildCount());
        assertItem(grid, 0, new Rect(0, 0, LANE, 128), 0, 0);
        assertItem(grid, 1, new Rect(LANE, 0, WIDTH, 32), 0, 1);

        original.notifyDataSetChanged();
        replacement.shortenLeadingTile();
        measure(grid, WIDTH);
        assertItem(grid, 0, new Rect(0, 0, LANE, LANE), 0, 0);
        assertItem(grid, 1, new Rect(LANE, 0, WIDTH, 32), 0, 1);
        assertEquals(0, original.mBinds);
    }

    private static final class SwitchingGallery extends Gallery implements MasonryItemAspectRatios {
        private final MasonryGridView<Gallery> mGrid;
        private final Gallery mReplacement;

        SwitchingGallery(final MasonryGridView<Gallery> grid, final Gallery replacement) {
            super(COUNT, false);
            mGrid = grid;
            mReplacement = replacement;
        }

        @Override
        public float getItemAspectRatio(final int position) {
            if (position == 0) mGrid.setAdapter(mReplacement);
            return 1f;
        }
    }

    @Test
    @UiThreadTest
    public void knownRatiosMatchAndroidXThroughReversalsAndBothClamps() {
        final Gallery gallery = new KnownGallery(224, true);
        final MasonryGridView<Gallery> grid = nativeHost(mActivity, gallery);
        final RecyclerView recycler = recyclerHost(mActivity, new Photos(gallery));
        assertEquals(window(recycler), window(grid));
        assertEquals(new Rect(0, 0, LANE, TALL), window(grid).get(0));
        final int[] distances = {97, 518, -31, 679, 30000, 120, -145, -30000, -90};
        for (final int distance : distances) {
            scroll(grid, distance);
            scroll(recycler, distance);
            final Map<Integer, Rect> nativeWindow = window(grid);
            assertEquals("Scroll by " + distance, window(recycler), nativeWindow);
            if (distance == 518) {
                assertEquals(new Rect(0, -615, LANE, TALL - 615), nativeWindow.get(0));
                assertTrue(nativeWindow.containsKey(77));
                assertTrue(nativeWindow.containsKey(99));
            }
            if (distance == 30000) {
                int end = 0;
                for (final Rect bounds : nativeWindow.values()) end = Math.max(end, bounds.bottom);
                assertEquals(HEIGHT, end);
                assertTrue(nativeWindow.containsKey(gallery.getCount() - 1));
            }
        }
        assertEquals(new Rect(0, 0, LANE, TALL), window(grid).get(0));
    }

    @Test
    @UiThreadTest
    public void inflatedGalleryPreservesPhysicalLanesSpacingAndFocusAcrossAnEdit() {
        final View root =
                mActivity
                        .getLayoutInflater()
                        .inflate(R.layout.instrumented_masonry_gallery, mActivity.content(), false);
        final MasonryGridView<Gallery> grid = root.findViewById(R.id.parchment_view);
        grid.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        grid.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        final Gallery gallery = new KnownGallery(12, false);
        grid.setAdapter(gallery);
        mount(mActivity, grid, XML_WIDTH);
        assertEquals(3, grid.createAccessibilityNodeInfo().getCollectionInfo().getColumnCount());
        assertItem(grid, 0, new Rect(6, 6, 70, 134), 0, 0);
        assertItem(grid, 1, new Rect(74, 6, 138, 38), 0, 1);
        assertItem(grid, 2, new Rect(142, 6, 206, 38), 0, 2);
        assertItem(grid, 3, new Rect(74, 42, 138, 106), 1, 1);
        assertTrue(item(grid, 3).requestFocus());
        gallery.prepend();
        measure(grid, XML_WIDTH);
        assertEquals(4, grid.getPositionForView(grid.findFocus()));
        assertEquals(3L, grid.getItemIdAtPosition(4));
        assertEquals(3, grid.findFocus().getTag());
        gallery.removeFirst();
        measure(grid, XML_WIDTH);
        assertEquals(3, grid.getPositionForView(grid.findFocus()));
        assertItem(grid, 3, new Rect(74, 42, 138, 106), 1, 1);
        assertTrue(
                grid.dispatchKeyEvent(
                        new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)));
        grid.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_UP));
        assertEquals(1, grid.getPositionForView(grid.findFocus()));
    }

    @Test
    public void smoothScrollBringsAnOffscreenPrintIntoView() {
        final ParchmentViewHarness<MasonryGridView<BaseAdapter>> harness =
                ParchmentViewHarness.attach(
                        mActivityRule.getScenario(),
                        R.layout.instrumented_masonry_gallery,
                        XML_WIDTH,
                        HEIGHT);
        harness.setAdapter(new KnownGallery(224, true));
        final int target = 173;
        assertEquals(-1, harness.children().indexOfAdapterPosition(target));
        harness.smoothScrollToPosition(target);
        final LaidOutChildren after = harness.settle();
        final int index = after.indexOfAdapterPosition(target);
        assertTrue("Missing scroll destination " + target + " in " + after, index >= 0);
        assertTrue(after.top(index) >= XML_PADDING);
        assertTrue(after.bottom(index) <= HEIGHT - XML_PADDING);
    }

    @Test
    @UiThreadTest
    public void distantKnownRatioPixelJumpsBindOnlyTheDestinationChildren() {
        final Gallery gallery = new KnownGallery(COUNT, true);
        final MasonryGridView<Gallery> grid = nativeHost(mActivity, gallery);
        final int jump = 48013;
        final int[] distances = {jump, -jump, jump};
        for (final int distance : distances) {
            gallery.mBinds = 0;
            scroll(grid, distance);
            assertTrue("Expected a new window at " + distance, gallery.mBinds > 0);
            assertTrue(
                    "Bound " + gallery.mBinds + " for " + grid.getChildCount() + " children",
                    gallery.mBinds <= grid.getChildCount() + 2);
            if (distance > 0) {
                for (final int position : window(grid).keySet()) assertTrue(position > 1000);
            } else {
                assertEquals(new Rect(0, 0, LANE, TALL), window(grid).get(0));
            }
        }
    }

    @Test
    @UiThreadTest
    public void resizingAnEarlyTileAfterAJumpReflowsCachedLanes() {
        final KnownGallery gallery = new KnownGallery(224, true);
        final MasonryGridView<Gallery> grid = nativeHost(mActivity, gallery);
        scroll(grid, 1607);
        gallery.shortenLeadingTile();
        measure(grid, WIDTH);
        scroll(grid, -30000);
        final RecyclerView recycler = recyclerHost(mActivity, new Photos(gallery));
        assertEquals(new Rect(0, 0, LANE, LANE), window(grid).get(0));
        assertEquals(window(recycler), window(grid));
        scroll(grid, 1607);
        scroll(recycler, 1607);
        assertEquals(window(recycler), window(grid));
    }

    private static void assertItem(
            final MasonryGridView<?> grid,
            final int position,
            final Rect expected,
            final int row,
            final int column) {
        final View child = item(grid, position);
        final Rect bounds = new Rect();
        child.getHitRect(bounds);
        assertEquals("Position " + position, expected, bounds);
        final CollectionItemInfo info = child.createAccessibilityNodeInfo().getCollectionItemInfo();
        assertNotNull(info);
        assertEquals(row, info.getRowIndex());
        assertEquals(column, info.getColumnIndex());
        assertEquals(1, info.getColumnSpan());
        assertEquals(1, info.getRowSpan());
    }

    private static View item(final AdapterView<?> grid, final int position) {
        for (int index = 0; index < grid.getChildCount(); index++) {
            final View child = grid.getChildAt(index);
            if (grid.getPositionForView(child) == position) return child;
        }
        throw new AssertionError("Missing position " + position);
    }

    private static Map<Integer, Rect> window(final ViewGroup host) {
        final Map<Integer, Rect> visible = new TreeMap<>();
        for (int index = 0; index < host.getChildCount(); index++) {
            final View view = host.getChildAt(index);
            if (view.getTop() >= HEIGHT || view.getBottom() <= 0) continue;
            final int position =
                    host instanceof RecyclerView
                            ? ((RecyclerView) host).getChildAdapterPosition(view)
                            : ((AdapterView<?>) host).getPositionForView(view);
            assertEquals(position, view.getTag());
            final Rect bounds = new Rect();
            view.getHitRect(bounds);
            assertNull(visible.put(position, bounds));
        }
        assertFalse(visible.isEmpty());
        return visible;
    }

    private static MasonryGridView<Gallery> nativeHost(
            final HarnessActivity activity, final Gallery gallery) {
        final MasonryGridView<Gallery> grid = new MasonryGridView<>(activity);
        grid.setAdapter(gallery);
        mount(activity, grid, WIDTH);
        return grid;
    }

    private static RecyclerView recyclerHost(final HarnessActivity activity, final Photos photos) {
        final RecyclerView recycler = new RecyclerView(activity);
        recycler.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        recycler.setLayoutManager(new StaggeredGridLayoutManager(2, RecyclerView.VERTICAL));
        recycler.setItemAnimator(null);
        recycler.setAdapter(photos);
        mount(activity, recycler, WIDTH);
        return recycler;
    }

    private static void mount(
            final HarnessActivity activity, final ViewGroup host, final int width) {
        activity.content().addView(host, new FrameLayout.LayoutParams(width, HEIGHT));
        measure(host, width);
    }

    private static void measure(final ViewGroup host, final int width) {
        host.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY));
        host.layout(0, 0, width, HEIGHT);
    }

    private static void scroll(final ViewGroup host, final int pixels) {
        if (host instanceof RecyclerView) host.scrollBy(0, pixels);
        else ((AbstractAdapterView<?, ?>) host).scrollForInput(-pixels);
    }

    private static class Gallery extends IncrementalAdapter {
        private final int mCount;
        private final boolean mTallFirst;
        private boolean mPrepended;
        private boolean mShortLeadingTile;
        private int mBinds;

        Gallery(final int count, final boolean tallFirst) {
            mCount = count;
            mTallFirst = tallFirst;
        }

        @Override
        public int getCount() {
            return mCount + (mPrepended ? 1 : 0);
        }

        @Override
        public Integer getItem(final int position) {
            return (int) getItemId(position);
        }

        @Override
        public long getItemId(final int position) {
            return mPrepended ? position - 1 : position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        int height(final int position) {
            final int id = (int) getItemId(position);
            if (id == 0 && mShortLeadingTile) return LANE;
            if (mTallFirst && id <= TALL / SHORT) return id == 0 ? TALL : SHORT;
            return HEIGHTS[Math.floorMod(id, HEIGHTS.length)];
        }

        @Override
        public View getView(final int position, final View reusable, final ViewGroup parent) {
            final Tile tile;
            if (reusable == null) {
                tile = new Tile(parent.getContext());
                tile.setLayoutParams(
                        new ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT));
            } else {
                tile = (Tile) reusable;
            }
            bind(tile, position);
            return tile;
        }

        void bind(final Tile tile, final int position) {
            tile.setHeightAtLaneWidth(height(position));
            tile.setTag(getItem(position));
            tile.setFocusableInTouchMode(true);
            tile.setBackgroundColor(0xff32677b ^ (position * 257 & 0x007f7f7f));
            mBinds++;
        }

        void shortenLeadingTile() {
            mShortLeadingTile = true;
            notifyItemRangeChanged(0, 1, null);
        }

        void prepend() {
            mPrepended = true;
            notifyItemRangeInserted(0, 1);
        }

        void removeFirst() {
            mPrepended = false;
            notifyItemRangeRemoved(0, 1);
        }
    }

    private static final class KnownGallery extends Gallery implements MasonryItemAspectRatios {
        KnownGallery(final int count, final boolean tallFirst) {
            super(count, tallFirst);
        }

        @Override
        public float getItemAspectRatio(final int position) {
            return (float) LANE / height(position);
        }
    }

    private static final class Tile extends View {
        private int mHeightAtLaneWidth;

        Tile(final Context context) {
            super(context);
        }

        void setHeightAtLaneWidth(final int height) {
            if (height == mHeightAtLaneWidth) return;
            mHeightAtLaneWidth = height;
            requestLayout();
        }

        @Override
        protected void onMeasure(final int widthSpec, final int heightSpec) {
            final int width = MeasureSpec.getSize(widthSpec);
            setMeasuredDimension(width, resolveSize(width * mHeightAtLaneWidth / LANE, heightSpec));
        }
    }

    private static final class Photo extends RecyclerView.ViewHolder {
        Photo(final View tile) {
            super(tile);
        }
    }

    private static final class Photos extends RecyclerView.Adapter<Photo> {
        private final Gallery mGallery;

        Photos(final Gallery gallery) {
            mGallery = gallery;
            setHasStableIds(true);
        }

        @Override
        public Photo onCreateViewHolder(final ViewGroup parent, final int type) {
            final Tile tile = new Tile(parent.getContext());
            tile.setLayoutParams(
                    new StaggeredGridLayoutManager.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT));
            return new Photo(tile);
        }

        @Override
        public void onBindViewHolder(final Photo photo, final int position) {
            mGallery.bind((Tile) photo.itemView, position);
        }

        @Override
        public int getItemCount() {
            return mGallery.getCount();
        }

        @Override
        public long getItemId(final int position) {
            return mGallery.getItemId(position);
        }
    }
}
