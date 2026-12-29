// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;

import android.content.Intent;
import android.os.SystemClock;
import android.util.SparseIntArray;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import androidx.test.core.app.ApplicationProvider;
import mobi.parchment.data.AtlasWalk;
import mobi.parchment.data.SampleDestination;
import mobi.parchment.host.SampleNavigator;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.fakes.RoboMenu;

@RunWith(RobolectricTestRunner.class)
public final class AtlasStripMotionTest {
    private static final int STEP = 12;
    private static final int ROUNDING_PX = 3;

    @Test
    @Config(qualifiers = "w393dp-h851dp-port-mdpi")
    public void bothStripsTravelAtThreeQuartersSpeedInPortrait() {
        roundTrip(AtlasWalk.PASSAGE);
        roundTrip(AtlasWalk.FIELD_CARDS);
    }

    @Test
    @Config(qualifiers = "w851dp-h393dp-land-mdpi")
    public void bothStripsTravelAtThreeQuartersSpeedInLandscape() {
        roundTrip(AtlasWalk.PASSAGE);
        roundTrip(AtlasWalk.FIELD_CARDS);
    }

    @Test
    @Config(qualifiers = "w393dp-h851dp-port-mdpi")
    public void reducedMotionHoldsThePrintWhileTheCaptionMovesEvenAfterRecreation() {
        final Intent intent =
                SampleNavigator.intent(
                        ApplicationProvider.getApplicationContext(),
                        SampleDestination.atlas(AtlasWalk.PASSAGE));
        final ActivityController<ParallaxGalleryActivity> controller =
                Robolectric.buildActivity(ParallaxGalleryActivity.class, intent).setup();
        final ParallaxGalleryActivity screen = controller.get();
        final Menu menu = new RoboMenu(screen);
        assertThat(screen.onCreateOptionsMenu(menu)).isTrue();
        final MenuItem reduce = menu.findItem(R.id.atlas_reduce_motion);
        assertThat(reduce.getTitle()).isEqualTo("Reduce motion");
        assertThat(screen.onOptionsItemSelected(reduce)).isTrue();
        assertThat(reduce.getTitle()).isEqualTo("Use system motion");
        controller.recreate();
        final Plane front = new Plane(controller.get().findViewById(R.id.atlas_foreground), true);
        final Plane back = new Plane(controller.get().findViewById(R.id.atlas_background), true);
        front.touch(MotionEvent.ACTION_DOWN, 250);
        front.touch(MotionEvent.ACTION_MOVE, 220);
        front.touch(MotionEvent.ACTION_MOVE, 178);
        assertThat(front.measureMovement()).isNegative();
        assertThat(back.measureMovement()).isZero();
        front.touch(MotionEvent.ACTION_CANCEL, 178);
        controller.pause().stop().destroy();
    }

    private static void roundTrip(final AtlasWalk walk) {
        final Intent intent =
                SampleNavigator.intent(
                        ApplicationProvider.getApplicationContext(), SampleDestination.atlas(walk));
        final ActivityController<ParallaxGalleryActivity> controller =
                Robolectric.buildActivity(ParallaxGalleryActivity.class, intent).setup();
        try {
            final boolean horizontal = walk == AtlasWalk.PASSAGE;
            final Plane front =
                    new Plane(controller.get().findViewById(R.id.atlas_foreground), horizontal);
            final Plane back =
                    new Plane(controller.get().findViewById(R.id.atlas_background), horizontal);
            swipeToEdge(walk, front, back, 1);
            assertThat(front.mView.getLastVisiblePosition()).isEqualTo(front.mView.getCount() - 1);
            assertThat(back.mView.getLastVisiblePosition()).isEqualTo(back.mView.getCount() - 1);
            assertThat(-front.mTravel).isGreaterThan(front.size());
            swipeToEdge(walk, front, back, -1);
            assertThat(front.mView.getFirstVisiblePosition()).isZero();
            assertThat(back.mView.getFirstVisiblePosition()).isZero();
            assertThat(front.mTravel).isZero();
            assertThat(back.mTravel).isZero();
        } finally {
            controller.pause().stop().destroy();
        }
    }

    private static void swipeToEdge(
            final AtlasWalk walk, final Plane front, final Plane back, final int direction) {
        final int length = front.size() / 2;
        final int start = direction > 0 ? front.size() * 3 / 4 : front.size() / 4;
        for (int swipe = 0; front.canScroll(direction); swipe++) {
            assertThat(swipe).as("%s reaches the edge", walk).isLessThan(100);
            final int before = front.mTravel;
            front.touch(MotionEvent.ACTION_DOWN, start);
            int distance = 0;
            for (; distance + STEP <= length; distance += STEP) {
                final int coordinate = start - direction * (distance + STEP);
                front.touch(MotionEvent.ACTION_MOVE, coordinate);
                final int moved = front.measureMovement();
                final int projected = back.measureMovement();
                assertThat(Math.abs(projected - 0.75 * moved))
                        .as("%s foreground moved %s px at %s px", walk, moved, front.mTravel)
                        .isLessThanOrEqualTo(ROUNDING_PX);
                assertThat(Math.abs(back.mTravel - 0.75 * front.mTravel))
                        .as(
                                "%s foreground travel %s, background travel %s",
                                walk, front.mTravel, back.mTravel)
                        .isLessThanOrEqualTo(ROUNDING_PX);
            }
            front.touch(MotionEvent.ACTION_CANCEL, start - direction * distance);
            assertThat(direction * (before - front.mTravel)).isPositive();
        }
    }

    private static final class Plane {
        private final AbstractAdapterView<?, ?> mView;
        private final boolean mHorizontal;
        private SparseIntArray mStarts = new SparseIntArray();
        private int mTravel;
        private long mTime = SystemClock.uptimeMillis();
        private long mDown;

        Plane(final AbstractAdapterView<?, ?> view, final boolean horizontal) {
            mView = view;
            mHorizontal = horizontal;
            measureMovement();
        }

        int size() {
            return mHorizontal ? mView.getWidth() : mView.getHeight();
        }

        boolean canScroll(final int direction) {
            return mHorizontal
                    ? mView.canScrollHorizontally(direction)
                    : mView.canScrollVertically(direction);
        }

        void touch(final int action, final int axis) {
            final float x = mHorizontal ? axis : mView.getWidth() / 2f;
            final float y = mHorizontal ? mView.getHeight() / 2f : axis;
            mTime += 16;
            if (action == MotionEvent.ACTION_DOWN) mDown = mTime;
            final MotionEvent event = MotionEvent.obtain(mDown, mTime, action, x, y, 0);
            try {
                mView.dispatchTouchEvent(event);
            } finally {
                event.recycle();
            }
        }

        int measureMovement() {
            final SparseIntArray next = new SparseIntArray();
            int moved = 0;
            boolean common = false;
            for (int i = 0; i < mView.getChildCount(); i++) {
                final View child = mView.getChildAt(i);
                final int start = mHorizontal ? child.getLeft() : child.getTop();
                final int end = mHorizontal ? child.getRight() : child.getBottom();
                if (end <= 0 || start >= size()) continue;
                final int position = mView.getPositionForView(child);
                next.put(position, start);
                final int prior = mStarts.indexOfKey(position);
                if (prior < 0) continue;
                final int delta = start - mStarts.valueAt(prior);
                if (common) assertThat(delta).isEqualTo(moved);
                moved = delta;
                common = true;
            }
            assertThat(next.size()).isPositive();
            if (mStarts.size() > 0) assertThat(common).isTrue();
            mStarts = next;
            mTravel += moved;
            return moved;
        }
    }
}
