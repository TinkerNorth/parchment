// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.ProfileViews.OperationCounters;
import mobi.parchment.widget.adapterview.ProfileViews.ProfileAdapter;
import mobi.parchment.widget.adapterview.ProfileViews.ProfileGridPatternView;
import mobi.parchment.widget.adapterview.ProfileViews.ProfileListView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class TouchMoveHotPathProfileTest {

    private static final int LEG_STEPS = 16;
    private static final int STEP_PX = 6;
    private static final int CACHE_SIZE = 2;
    private static final int NESTED_HEIGHT =
            ProfileViews.CAROUSEL_HEIGHT + ProfileViews.CAROUSEL_HEIGHT * 3 / 4;

    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mActivity = Robolectric.buildActivity(Activity.class).setup().visible().get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
        shadowOf(Looper.getMainLooper()).idle();
    }

    @Test
    public void listTouchDrag_sixteenSixPxMoves_skipsPrefetchOnInteriorMoves() {
        final ProfileListView list = createList();
        final int slop = ViewConfiguration.get(mActivity).getScaledTouchSlop();
        final TouchDriver driver =
                new TouchDriver(list, ProfileViews.LIST_WIDTH - 4, ProfileViews.LIST_HEIGHT / 4);
        driver.down();
        driver.move(-slop - STEP_PX);
        shadowOf(Looper.getMainLooper()).idle();
        final View leadingAfterPrime = list.mLayoutManager.getViewForPosition(0);
        final int primeTravel = -leadingAfterPrime.getLeft();
        assertThat(primeTravel).isPositive();
        driver.move(primeTravel);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(list.mLayoutManager.getViewForPosition(0).getLeft()).isZero();

        final OperationCounters counters = list.mCounters;
        counters.reset();
        int prefetchSchedules = 0;
        int childMutationFrames = 0;

        for (int step = 0; step < LEG_STEPS; step++) {
            final int invalidatesBefore = counters.mInvalidates;
            final int childOpsBefore = childMutationCount(counters);
            driver.move(-STEP_PX);
            if (ProfileViews.isPrefetchScheduled(list)) {
                prefetchSchedules++;
            }
            shadowOf(Looper.getMainLooper()).idle();
            final boolean mutatedChildren = childMutationCount(counters) != childOpsBefore;
            final int invalidatesDelta = counters.mInvalidates - invalidatesBefore;
            if (mutatedChildren) {
                childMutationFrames++;
                assertThat(invalidatesDelta).isOne();
            } else {
                assertThat(invalidatesDelta).isZero();
            }
        }

        final int dragInvalidates = counters.mInvalidates;
        final int leadingAfterDrag = list.mLayoutManager.getViewForPosition(1).getLeft();
        driver.up();
        shadowOf(Looper.getMainLooper()).idle();

        assertThat(prefetchSchedules).isLessThanOrEqualTo(3);
        assertThat(prefetchSchedules).isGreaterThanOrEqualTo(1);
        assertThat(childMutationFrames).isEqualTo(3);
        assertThat(dragInvalidates).isEqualTo(childMutationFrames);
        assertThat(leadingAfterDrag).isEqualTo(-32);
    }

    @Test
    public void nestedCarouselTouchReverse_thirtyTwoSixPxMoves_skipsPrefetchOnInteriorMoves() {
        final ScrollView parent = new ScrollView(mActivity);
        final LinearLayout feed = new LinearLayout(mActivity);
        feed.setOrientation(LinearLayout.VERTICAL);
        final ProfileGridPatternView sibling = inflateCarousel();
        final ProfileGridPatternView target = inflateCarousel();
        feed.addView(
                sibling,
                new LinearLayout.LayoutParams(
                        ProfileViews.CAROUSEL_WIDTH, ProfileViews.CAROUSEL_HEIGHT));
        feed.addView(
                target,
                new LinearLayout.LayoutParams(
                        ProfileViews.CAROUSEL_WIDTH, ProfileViews.CAROUSEL_HEIGHT));
        parent.addView(feed);
        mRoot.addView(
                parent, new FrameLayout.LayoutParams(ProfileViews.CAROUSEL_WIDTH, NESTED_HEIGHT));
        shadowOf(Looper.getMainLooper()).idle();
        ProfileViews.layoutExact(parent, ProfileViews.CAROUSEL_WIDTH, NESTED_HEIGHT);

        final int lastPage = ProfileViews.ITEM_COUNT - ProfileViews.CAROUSEL_PAGE_SIZE;
        sibling.setSelection(lastPage);
        target.setSelection(lastPage);
        ProfileViews.layoutExact(parent, ProfileViews.CAROUSEL_WIDTH, NESTED_HEIGHT);

        final int slop = ViewConfiguration.get(mActivity).getScaledTouchSlop();
        final int targetY = ProfileViews.CAROUSEL_HEIGHT + ProfileViews.CAROUSEL_HEIGHT / 4;
        final TouchDriver driver =
                new TouchDriver(parent, ProfileViews.CAROUSEL_WIDTH - 4, targetY);
        driver.down();
        driver.move(-slop - STEP_PX);
        shadowOf(Looper.getMainLooper()).idle();
        final int primeTravel = -target.mLayoutManager.getViewForPosition(lastPage).getLeft();
        assertThat(primeTravel).isPositive();
        driver.move(primeTravel);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(target.mLayoutManager.getViewForPosition(lastPage).getLeft()).isZero();

        final OperationCounters counters = target.mCounters;
        counters.reset();
        int prefetchSchedules = 0;
        int childMutationFrames = 0;

        final int totalMoves = LEG_STEPS * 2;
        for (int step = 0; step < totalMoves; step++) {
            final int invalidatesBefore = counters.mInvalidates;
            final int childOpsBefore = childMutationCount(counters);
            final int delta = step < LEG_STEPS ? -STEP_PX : STEP_PX;
            driver.move(delta);
            if (ProfileViews.isPrefetchScheduled(target)) {
                prefetchSchedules++;
            }
            shadowOf(Looper.getMainLooper()).idle();
            final boolean mutatedChildren = childMutationCount(counters) != childOpsBefore;
            final int invalidatesDelta = counters.mInvalidates - invalidatesBefore;
            if (mutatedChildren) {
                childMutationFrames++;
                assertThat(invalidatesDelta).isOne();
            } else {
                assertThat(invalidatesDelta).isZero();
            }
            if (step == LEG_STEPS - 1) {
                final int turningLeft =
                        target.mLayoutManager.getViewForPosition(lastPage).getLeft();
                assertThat(turningLeft).isEqualTo(-LEG_STEPS * STEP_PX);
            }
        }

        final int dragInvalidates = counters.mInvalidates;
        driver.up();
        shadowOf(Looper.getMainLooper()).idle();

        assertThat(prefetchSchedules).isLessThanOrEqualTo(2);
        assertThat(childMutationFrames).isEqualTo(2);
        assertThat(dragInvalidates).isEqualTo(childMutationFrames);
        assertThat(counters.mInvalidates).isEqualTo(childMutationFrames);
        assertThat(target.mLayoutManager.getViewForPosition(lastPage).getLeft()).isZero();
        assertThat(sibling.mLayoutManager.getViewForPosition(lastPage).getLeft()).isZero();
        assertThat(parent.getScrollY()).isZero();
    }

    private static int childMutationCount(final OperationCounters counters) {
        return counters.mAddViewInLayouts
                + counters.mRemoveViewInLayouts
                + counters.mDetachViewFromParents
                + counters.mAttachViewToParents;
    }

    @Test
    public void carouselTouchDragAcrossTileBoundary_stillPrefetchesEnteringTilesOnTime() {
        final ProfileGridPatternView carousel = inflateCarousel();
        mRoot.addView(
                carousel,
                new FrameLayout.LayoutParams(
                        ProfileViews.CAROUSEL_WIDTH, ProfileViews.CAROUSEL_HEIGHT));
        shadowOf(Looper.getMainLooper()).idle();
        ProfileViews.layoutExact(
                carousel, ProfileViews.CAROUSEL_WIDTH, ProfileViews.CAROUSEL_HEIGHT);
        final int lastPage = ProfileViews.ITEM_COUNT - ProfileViews.CAROUSEL_PAGE_SIZE;
        carousel.setSelection(lastPage);
        ProfileViews.layoutExact(
                carousel, ProfileViews.CAROUSEL_WIDTH, ProfileViews.CAROUSEL_HEIGHT);

        final int slop = ViewConfiguration.get(mActivity).getScaledTouchSlop();
        final TouchDriver driver =
                new TouchDriver(
                        carousel,
                        ProfileViews.CAROUSEL_WIDTH - 4,
                        ProfileViews.CAROUSEL_HEIGHT / 4);
        driver.down();
        driver.move(-slop - STEP_PX);
        shadowOf(Looper.getMainLooper()).idle();
        final int primeTravel = -carousel.mLayoutManager.getViewForPosition(lastPage).getLeft();
        driver.move(primeTravel);
        shadowOf(Looper.getMainLooper()).idle();

        int prefetchSchedules = 0;
        final int stepsAcrossSecondaryBoundary = 23;
        for (int step = 0; step < stepsAcrossSecondaryBoundary; step++) {
            driver.move(-STEP_PX);
            if (ProfileViews.isPrefetchScheduled(carousel)) {
                prefetchSchedules++;
            }
            shadowOf(Looper.getMainLooper()).idle();
        }
        driver.up();
        shadowOf(Looper.getMainLooper()).idle();

        assertThat(prefetchSchedules).isGreaterThanOrEqualTo(1);
        assertThat(prefetchSchedules).isLessThan(stepsAcrossSecondaryBoundary / 2);
        assertThat(carousel.mLayoutManager.getViewForPosition(1)).isNotNull();
        assertThat(carousel.mLayoutManager.getViewForPosition(2)).isNotNull();
    }

    @Test
    public void clampedEdgeDragAndZeroDisplacementAnimationFrame_skipInvalidate() {
        final ProfileListView list = createList();
        final int slop = ViewConfiguration.get(mActivity).getScaledTouchSlop();
        final TouchDriver driver = new TouchDriver(list, 16, ProfileViews.LIST_HEIGHT / 4);
        driver.down();
        driver.move(slop + STEP_PX);
        shadowOf(Looper.getMainLooper()).idle();

        final OperationCounters counters = list.mCounters;
        counters.reset();

        driver.move(STEP_PX);
        driver.move(STEP_PX);
        driver.move(STEP_PX);

        assertThat(counters.mInvalidates).isZero();
        assertThat(list.mLayoutManager.getViewForPosition(0).getLeft()).isZero();

        driver.up();
        shadowOf(Looper.getMainLooper()).idle();
        counters.reset();

        list.runAnimationFrame();
        assertThat(counters.mInvalidates).isZero();
    }

    @Test
    public void verticalAndSpacedCarouselTouchDrag_gatesPrefetchForVerticalBackwardAndSpacing() {
        final ProfileGridPatternView vertical =
                (ProfileGridPatternView)
                        View.inflate(mActivity, R.layout.profile_vertical_spaced_carousel, null);
        vertical.addGridPatternGroupDefinition(ProfileViews.carouselPattern());
        vertical.setItemViewCacheSize(CACHE_SIZE);
        vertical.setItemPrefetchEnabled(true);
        final ProfileAdapter adapter = new ProfileAdapter(vertical.mCounters, true, 0, 0);
        vertical.setAdapter(adapter);
        final int width = ProfileViews.CAROUSEL_HEIGHT;
        final int height = ProfileViews.CAROUSEL_WIDTH;
        mRoot.addView(vertical, new FrameLayout.LayoutParams(width, height));
        shadowOf(Looper.getMainLooper()).idle();
        ProfileViews.layoutExact(vertical, width, height);

        final int lastPage = ProfileViews.ITEM_COUNT - ProfileViews.CAROUSEL_PAGE_SIZE;
        vertical.setSelection(lastPage);
        ProfileViews.layoutExact(vertical, width, height);
        assertThat(vertical.mLayoutManager.getViewForPosition(lastPage).getTop()).isZero();

        final int slop = ViewConfiguration.get(mActivity).getScaledTouchSlop();
        final VerticalTouchDriver driver = new VerticalTouchDriver(vertical, width / 4, height - 4);
        driver.down();
        driver.move(-slop - STEP_PX);
        shadowOf(Looper.getMainLooper()).idle();
        final int primeTravel = -vertical.mLayoutManager.getViewForPosition(lastPage).getTop();
        assertThat(primeTravel).isPositive();
        driver.move(primeTravel);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(vertical.mLayoutManager.getViewForPosition(lastPage).getTop()).isZero();

        int forwardSchedules = 0;
        final int forwardSteps = 26;
        for (int step = 0; step < forwardSteps; step++) {
            driver.move(-STEP_PX);
            if (ProfileViews.isPrefetchScheduled(vertical)) {
                forwardSchedules++;
            }
            shadowOf(Looper.getMainLooper()).idle();
        }
        assertThat(forwardSchedules).isGreaterThanOrEqualTo(1);
        assertThat(forwardSchedules).isLessThan(forwardSteps / 2);
        assertThat(vertical.mLayoutManager.getViewForPosition(0)).isNotNull();

        int backwardSchedules = 0;
        for (int step = 0; step < forwardSteps + 4; step++) {
            driver.move(STEP_PX);
            if (ProfileViews.isPrefetchScheduled(vertical)) {
                backwardSchedules++;
            }
            shadowOf(Looper.getMainLooper()).idle();
        }
        driver.up();
        shadowOf(Looper.getMainLooper()).idle();

        assertThat(backwardSchedules).isGreaterThanOrEqualTo(1);
        assertThat(backwardSchedules).isLessThan((forwardSteps + 4) / 2);
        final int previousPageTail = lastPage - 1;
        assertThat(vertical.mLayoutManager.getViewForPosition(previousPageTail)).isNotNull();
    }

    private ProfileListView createList() {
        final ProfileListView list =
                (ProfileListView) View.inflate(mActivity, R.layout.profile_horizontal_list, null);
        list.setItemViewCacheSize(CACHE_SIZE);
        list.setItemPrefetchEnabled(true);
        final ProfileAdapter adapter =
                new ProfileAdapter(
                        list.mCounters,
                        false,
                        ProfileViews.LIST_CARD_WIDTH,
                        ProfileViews.LIST_HEIGHT);
        list.setAdapter(adapter);
        mRoot.addView(
                list,
                new FrameLayout.LayoutParams(ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT));
        shadowOf(Looper.getMainLooper()).idle();
        ProfileViews.layoutExact(list, ProfileViews.LIST_WIDTH, ProfileViews.LIST_HEIGHT);
        return list;
    }

    private ProfileGridPatternView inflateCarousel() {
        final ProfileGridPatternView carousel =
                (ProfileGridPatternView) View.inflate(mActivity, R.layout.profile_carousel, null);
        carousel.addGridPatternGroupDefinition(ProfileViews.carouselPattern());
        carousel.setItemViewCacheSize(CACHE_SIZE);
        carousel.setItemPrefetchEnabled(true);
        final ProfileAdapter adapter = new ProfileAdapter(carousel.mCounters, true, 0, 0);
        carousel.setAdapter(adapter);
        return carousel;
    }

    private static final class TouchDriver {
        private final ViewGroup mHost;
        private int mX;
        private final int mY;
        private long mDownTime;

        TouchDriver(final ViewGroup host, final int startX, final int y) {
            mHost = host;
            mX = startX;
            mY = y;
        }

        void down() {
            mDownTime = SystemClock.uptimeMillis();
            dispatch(MotionEvent.ACTION_DOWN);
        }

        void move(final int deltaX) {
            mX += deltaX;
            dispatch(MotionEvent.ACTION_MOVE);
        }

        void up() {
            dispatch(MotionEvent.ACTION_UP);
        }

        private void dispatch(final int action) {
            final long now = SystemClock.uptimeMillis();
            final MotionEvent event = MotionEvent.obtain(mDownTime, now, action, mX, mY, 0);
            event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            try {
                final boolean handled = mHost.dispatchTouchEvent(event);
                assertThat(handled).isTrue();
            } finally {
                event.recycle();
            }
        }
    }

    private static final class VerticalTouchDriver {
        private final ViewGroup mHost;
        private final int mX;
        private int mY;
        private long mDownTime;

        VerticalTouchDriver(final ViewGroup host, final int x, final int startY) {
            mHost = host;
            mX = x;
            mY = startY;
        }

        void down() {
            mDownTime = SystemClock.uptimeMillis();
            dispatch(MotionEvent.ACTION_DOWN);
        }

        void move(final int deltaY) {
            mY += deltaY;
            dispatch(MotionEvent.ACTION_MOVE);
        }

        void up() {
            dispatch(MotionEvent.ACTION_UP);
        }

        private void dispatch(final int action) {
            final long now = SystemClock.uptimeMillis();
            final MotionEvent event = MotionEvent.obtain(mDownTime, now, action, mX, mY, 0);
            event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            try {
                final boolean handled = mHost.dispatchTouchEvent(event);
                assertThat(handled).isTrue();
            } finally {
                event.recycle();
            }
        }
    }
}
