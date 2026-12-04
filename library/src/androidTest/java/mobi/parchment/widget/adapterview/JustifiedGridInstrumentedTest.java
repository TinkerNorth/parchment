// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.graphics.Rect;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import androidx.test.annotation.UiThreadTest;
import androidx.test.core.app.ActivityScenario.ActivityAction;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.justifiedgridview.JustifiedGridView;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class JustifiedGridInstrumentedTest implements ActivityAction<HarnessActivity> {
    // With the XML's asymmetric padding there are exactly 320 horizontal content pixels.
    private static final int WIDTH = 340;
    private static final int HEIGHT = 175;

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

    @UiThreadTest
    @Test
    public void inflatedGalleryFillsTheFirstRowAndCapsTheFinalPortrait() {
        final JustifiedGridView<Photos> grid = gallery(new Photos(4, 2f, 1f, 1f, 0.4f));
        assertItem(grid, 0, new Rect(7, 3, 157, 78));
        assertItem(grid, 1, new Rect(167, 3, 242, 78));
        assertItem(grid, 2, new Rect(252, 3, 327, 78));
        assertItem(grid, 3, new Rect(7, 88, 37, 163));

        grid.setTargetRowHeight(50);
        measure(grid, WIDTH);
        // All four photos now fit on one incomplete row at their target height.
        assertItem(grid, 0, new Rect(7, 3, 107, 53));
        assertItem(grid, 3, new Rect(237, 3, 257, 53));
    }

    @UiThreadTest
    @Test
    public void changingDirectionMirrorsRowsAndPhysicalFocusNavigation() {
        final JustifiedGridView<Photos> grid = gallery(new Photos(4, 2f, 1f, 1f, 0.4f));
        grid.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        measure(grid, WIDTH);
        assertEquals(View.LAYOUT_DIRECTION_RTL, grid.getLayoutDirection());
        assertItem(grid, 0, new Rect(177, 3, 327, 78));
        assertItem(grid, 1, new Rect(92, 3, 167, 78));
        assertItem(grid, 2, new Rect(7, 3, 82, 78));
        assertItem(grid, 3, new Rect(297, 88, 327, 163));
        assertTrue(item(grid, 0).requestFocus());
        assertTrue(
                grid.dispatchKeyEvent(
                        new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)));
        grid.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_LEFT));
        assertEquals(1, grid.getPositionForView(grid.findFocus()));
    }

    @UiThreadTest
    @Test
    public void resizeAndStableIdEditsReflowTheFocusedPhoto() {
        final Photos photos = new Photos(4, 2f, 1f, 1f, 0.4f);
        final JustifiedGridView<Photos> grid = gallery(photos);
        assertTrue(item(grid, 0).requestFocus());
        measure(grid, 170);
        assertItem(grid, 0, new Rect(7, 3, 157, 78));
        assertItem(grid, 1, new Rect(7, 88, 77, 158));
        assertItem(grid, 2, new Rect(87, 88, 157, 158));
        assertEquals(0L, grid.findFocus().getTag());
        photos.prependPanorama();
        measure(grid, WIDTH);
        assertEquals(1, grid.getPositionForView(grid.findFocus()));
        assertEquals(0L, grid.findFocus().getTag());
        // The insert preserves the focused photo's viewport anchor. Reveal the prepended photo.
        scroll(grid, -HEIGHT);
        assertItem(grid, 0, new Rect(7, 3, 327, 67));
        assertItem(grid, 1, new Rect(7, 77, 157, 152));
        photos.removePanorama();
        measure(grid, WIDTH);
        assertEquals(0, grid.getPositionForView(grid.findFocus()));
        photos.widenFirstPhoto();
        measure(grid, WIDTH);
        assertItem(grid, 0, new Rect(7, 3, 327, 67));
        assertItem(grid, 1, new Rect(7, 77, 82, 152));
        assertItem(grid, 3, new Rect(177, 77, 207, 152));
    }

    @UiThreadTest
    @Test
    public void distantJumpsRecycleIntoTheNewDimensionsAndClampAtBothEnds() {
        final Photos photos = new Photos(4000, 2f, 1f, 1f, 5f);
        final JustifiedGridView<Photos> grid = gallery(photos);
        // Each repeated group consumes two rows of heights 75 and 64 with two 10px gaps.
        final int jump = 600 * 159 + 17;
        photos.mBinds = 0;
        scroll(grid, jump);
        assertItem(grid, 2400, new Rect(7, -14, 157, 61));
        assertItem(grid, 2401, new Rect(167, -14, 242, 61));
        assertItem(grid, 2403, new Rect(7, 71, 327, 135));
        assertTrue(
                "Jump bound " + photos.mBinds + " for " + grid.getChildCount() + " attached",
                photos.mBinds > 0 && photos.mBinds <= grid.getChildCount());
        assertTrue("Expected at least one recycled view", photos.mReuses > 0);
        scroll(grid, 200000);
        assertItem(grid, 3999, new Rect(7, 106, 327, 170));
        scroll(grid, -200000);
        assertItem(grid, 0, new Rect(7, 3, 157, 78));
        assertItem(grid, 3, new Rect(7, 88, 327, 152));
    }

    private JustifiedGridView<Photos> gallery(final Photos photos) {
        final View inflated =
                mActivity
                        .getLayoutInflater()
                        .inflate(
                                R.layout.instrumented_justified_gallery,
                                mActivity.content(),
                                false);
        final JustifiedGridView<Photos> grid = inflated.findViewById(R.id.parchment_view);
        grid.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        grid.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        grid.setAdapter(photos);
        mActivity.content().addView(grid, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        measure(grid, WIDTH);
        return grid;
    }

    private static void scroll(final AbstractAdapterView<?, ?> grid, final int distance) {
        grid.scrollForInput(-distance);
    }

    private static void measure(final View grid, final int width) {
        grid.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY));
        grid.layout(0, 0, width, HEIGHT);
    }

    private static View item(final JustifiedGridView<?> grid, final int position) {
        for (int index = 0; index < grid.getChildCount(); index++) {
            final View child = grid.getChildAt(index);
            if (grid.getPositionForView(child) == position) return child;
        }
        throw new AssertionError("Missing position " + position);
    }

    private static void assertItem(
            final JustifiedGridView<?> grid, final int position, final Rect expected) {
        final View child = item(grid, position);
        final Rect bounds = new Rect();
        child.getHitRect(bounds);
        assertEquals("Bounds at " + position, expected, bounds);
        assertEquals(expected.width(), child.getMeasuredWidth());
        assertEquals(expected.height(), child.getMeasuredHeight());
        assertEquals(grid.getItemIdAtPosition(position), child.getTag());
    }

    private static final class Photos extends IncrementalAdapter implements ItemAspectRatios {
        private final int mCount;
        private final float[] mRatios;
        private boolean mPrepended;
        private int mBinds;
        private int mReuses;

        Photos(final int count, final float... ratios) {
            mCount = count;
            mRatios = ratios;
        }

        @Override
        public int getCount() {
            return mCount + (mPrepended ? 1 : 0);
        }

        @Override
        public Long getItem(final int position) {
            return getItemId(position);
        }

        @Override
        public long getItemId(final int position) {
            return mPrepended ? position - 1 : position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public float getItemAspectRatio(final int position) {
            final int id = (int) getItemId(position);
            return id < 0 ? 5f : mRatios[id % mRatios.length];
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final View view;
            if (recycled == null) {
                view = new View(parent.getContext());
                // Explicit adapter dimensions must never leak into the row's exact measure specs.
                view.setLayoutParams(new ViewGroup.LayoutParams(7, 9));
                view.setFocusableInTouchMode(true);
            } else {
                view = recycled;
                mReuses++;
            }
            mBinds++;
            view.setTag(getItem(position));
            return view;
        }

        void prependPanorama() {
            mPrepended = true;
            notifyItemRangeInserted(0, 1);
        }

        void removePanorama() {
            mPrepended = false;
            notifyItemRangeRemoved(0, 1);
        }

        void widenFirstPhoto() {
            mRatios[0] = 5f;
            notifyItemRangeChanged(0, 1, null);
        }
    }
}
