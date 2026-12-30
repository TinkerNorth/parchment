// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import androidx.test.core.app.ActivityScenario.ActivityAction;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.test.R;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

/** Replays the Views grid benchmark at the same pixel sizes on every display density. */
@RunWith(AndroidJUnit4.class)
public final class GridReflowInstrumentedTest
        implements ActivityAction<HarnessActivity>, Runnable, ViewTreeObserver.OnPreDrawListener {
    private static final int WIDTH = 1080;
    private static final int HEIGHT = 2400;
    private static final int NARROW = 840;
    private static final int INITIAL_COUNT = 10_000;
    private static final int APPEND_COUNT = 1_000;
    private static final int TRAVEL = 47;
    private static final int SCROLL_FRAMES = 180;
    private static final int IDLE_FRAME = SCROLL_FRAMES + 1;
    private static final int NARROW_FRAME = IDLE_FRAME + 1;
    private static final int RESTORED_FRAME = NARROW_FRAME + 1;
    private static final int APPEND_FRAME = RESTORED_FRAME + 1;
    private static final int FINAL_FRAME = APPEND_FRAME + 1;

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mActivity =
            new ActivityScenarioRule<>(HarnessActivity.class);

    private final CountDownLatch mDone = new CountDownLatch(1);
    private final Photos mPhotos = new Photos();
    private AbstractAdapterView<Photos, View> mGrid;
    private int mLayout;
    private int mFrame;
    private int mAnchor;
    private int mNarrowCount;
    private Map<Integer, Rect> mWide;
    private AssertionError mFailure;

    @Test
    public void masonryRestoresEveryTileAfterOneNarrowFrameAndKeepsItOnAppend()
            throws InterruptedException {
        checkEndpoint(R.layout.instrumented_reflow_masonry, 25, 31);
    }

    @Test
    public void justifiedRestoresEveryTileAfterOneNarrowFrameAndKeepsItOnAppend()
            throws InterruptedException {
        checkEndpoint(R.layout.instrumented_reflow_justified, 7, 9);
    }

    private void checkEndpoint(final int layout, final int wideCount, final int narrowCount)
            throws InterruptedException {
        mLayout = layout;
        mActivity.getScenario().onActivity(this);
        assertTrue("Grid did not finish drawing", mDone.await(20, TimeUnit.SECONDS));
        if (mFailure != null) throw mFailure;
        assertEquals(wideCount, mWide.size());
        assertEquals(narrowCount, mNarrowCount);
    }

    @Override
    public void perform(final HarnessActivity activity) {
        final View root = activity.getLayoutInflater().inflate(mLayout, activity.content(), false);
        mGrid = root.findViewById(R.id.parchment_view);
        mGrid.setAdapter(mPhotos);
        activity.content().addView(root, WIDTH, HEIGHT);
        mGrid.getViewTreeObserver().addOnPreDrawListener(this);
    }

    @Override
    public void run() {
        mFrame++;
        if (mFrame <= SCROLL_FRAMES) {
            mGrid.scrollByPixels(TRAVEL);
        } else if (mFrame == NARROW_FRAME || mFrame == RESTORED_FRAME) {
            mGrid.getLayoutParams().width = mFrame == NARROW_FRAME ? NARROW : WIDTH;
            mGrid.requestLayout();
        } else if (mFrame == APPEND_FRAME) {
            mPhotos.append();
        }
        mGrid.getViewTreeObserver().addOnPreDrawListener(this);
        mGrid.invalidate();
    }

    @Override
    public boolean onPreDraw() {
        mGrid.getViewTreeObserver().removeOnPreDrawListener(this);
        try {
            checkFrame();
        } catch (final AssertionError failure) {
            mFailure = new AssertionError("Grid frame " + mFrame, failure);
        }
        if (mFailure != null || mFrame == FINAL_FRAME) mDone.countDown();
        else mGrid.postOnAnimation(this);
        return true;
    }

    private void checkFrame() {
        assertEquals(HEIGHT, mGrid.getHeight());
        assertEquals(mFrame == NARROW_FRAME ? NARROW : WIDTH, mGrid.getWidth());
        assertEquals(INITIAL_COUNT + (mFrame >= APPEND_FRAME ? APPEND_COUNT : 0), mGrid.getCount());
        final Map<Integer, Rect> tiles = visible();
        if (mFrame == NARROW_FRAME) {
            mNarrowCount = tiles.size();
            assertNotNull(tiles.get(mAnchor));
            assertEquals(mWide.get(mAnchor).top, tiles.get(mAnchor).top);
            assertTrue(tiles.get(mAnchor).width() < mWide.get(mAnchor).width());
            return;
        }
        assertEquals(
                (long) Math.min(mFrame, SCROLL_FRAMES) * TRAVEL, mGrid.getScrollOffsetPixels());
        if (mFrame <= SCROLL_FRAMES) {
            if (mFrame > 0) checkTravel(mWide, tiles);
            mWide = tiles;
            if (mFrame == SCROLL_FRAMES) {
                mAnchor = mGrid.getFirstVisiblePosition();
                assertTrue(mWide.containsKey(mAnchor));
            }
        } else {
            assertEquals(mWide, tiles);
        }
    }

    private Map<Integer, Rect> visible() {
        final Map<Integer, Rect> tiles = new TreeMap<>();
        for (int index = 0; index < mGrid.getChildCount(); index++) {
            final View child = mGrid.getChildAt(index);
            final Rect bounds = new Rect();
            child.getHitRect(bounds);
            if (bounds.bottom <= 0 || bounds.top >= HEIGHT) continue;
            assertEquals(0f, child.getTranslationX(), 0f);
            assertEquals(0f, child.getTranslationY(), 0f);
            assertTrue(bounds.left >= 0 && bounds.right <= mGrid.getWidth());
            assertFalse(bounds.isEmpty());
            final int position = mGrid.getPositionForView(child);
            assertEquals(position, child.getTag());
            assertNull(tiles.put(position, bounds));
        }
        assertFalse(tiles.isEmpty());
        return tiles;
    }

    private static void checkTravel(
            final Map<Integer, Rect> before, final Map<Integer, Rect> after) {
        for (final Map.Entry<Integer, Rect> tile : before.entrySet()) {
            final Rect shifted = new Rect(tile.getValue());
            shifted.offset(0, -TRAVEL);
            assertEquals(
                    "Tile " + tile.getKey(),
                    shifted.bottom > 0 ? shifted : null,
                    after.get(tile.getKey()));
        }
        for (final Map.Entry<Integer, Rect> tile : after.entrySet()) {
            if (tile.getValue().top < HEIGHT - TRAVEL) {
                assertTrue("Unexpected tile " + tile.getKey(), before.containsKey(tile.getKey()));
            }
        }
    }

    private static final class Photos extends IncrementalAdapter implements ItemAspectRatios {
        private int mCount = INITIAL_COUNT;

        void append() {
            mCount += APPEND_COUNT;
            notifyItemRangeInserted(INITIAL_COUNT, APPEND_COUNT);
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
        public float getItemAspectRatio(final int position) {
            return (60 + (position * 37) % 121) / 100f;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final View tile = recycled == null ? new View(parent.getContext()) : recycled;
            tile.setTag(getItem(position));
            tile.setBackgroundColor(0xff32677b ^ (position * 257 & 0x007f7f7f));
            return tile;
        }
    }
}
