// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.MaskedCarouselTestSupport.dispatchMultiTouch;
import static mobi.parchment.widget.adapterview.MaskedCarouselTestSupport.dispatchTouch;
import static mobi.parchment.widget.adapterview.MaskedCarouselTestSupport.driveToRest;
import static mobi.parchment.widget.adapterview.MaskedCarouselTestSupport.layoutSize;
import static mobi.parchment.widget.adapterview.MaskedCarouselTestSupport.performSwipe;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EdgeEffect;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.MaskedCarouselTestSupport.Cards;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public final class MaskedCarouselVerticalAndGeometryTest {
    private final MaskedCarouselTestSupport mHost = new MaskedCarouselTestSupport();

    @Test
    public void verticalCarouselSupportsRealDragFlingMomentumScrollStatesEdgesNestedAndAutoPlay() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final RecordingNestedParent nestedParent = new RecordingNestedParent(activity);
        activity.setContentView(nestedParent);

        final MaskedCarouselView<Cards> carousel = new MaskedCarouselView<>(activity);
        carousel.setOverScrollMode(View.OVER_SCROLL_ALWAYS);
        final List<Integer> edgeGravities = new ArrayList<>();
        // Install edge factory before switching to vertical to verify dynamic axis update.
        carousel.setEdgeEffectFactory((host, gravity) -> {
            edgeGravities.add(gravity);
            return new EdgeEffect(host.getContext());
        });
        carousel.setVertical(true);
        carousel.setPreset(MaskedCarouselView.Preset.HERO);
        carousel.setAdapter(mHost.mCards);
        nestedParent.addView(carousel, new FrameLayout.LayoutParams(200, 400));
        shadowOf(Looper.getMainLooper()).idle();
        layoutSize(carousel, 200, 400);
        ParchmentViewTestFixtures.makeWindowVisible(carousel);

        // Verify vertical overscroll at top pulls Gravity.TOP (never Gravity.LEFT) and dispatches
        // vertical nested scroll axis to parent.
        nestedParent.mAcceptNested = false;
        performSwipe(carousel, false, 100f, 100f, 220f, 4, 15L, true);
        assertEquals(0L, carousel.getScrollOffsetPixels());
        assertTrue(edgeGravities.contains(Gravity.TOP));
        assertFalse(edgeGravities.contains(Gravity.LEFT));

        nestedParent.mAcceptNested = true;
        nestedParent.mStartedAxes.clear();
        nestedParent.mPreScrollDy = 0;
        performSwipe(carousel, false, 100f, 340f, 240f, 3, 20L, true);
        assertTrue(nestedParent.mStartedAxes.contains(View.SCROLL_AXIS_VERTICAL));
        assertFalse(nestedParent.mStartedAxes.contains(View.SCROLL_AXIS_HORIZONTAL));
        assertTrue(nestedParent.mPreScrollDy > 0);
        nestedParent.mAcceptNested = false;

        // Reset to top and verify real drag + fling momentum, ScrollState transitions, and
        // CarouselAutoPlayController pause-on-drag.
        carousel.scrollToPosition(0);
        layoutSize(carousel, 200, 400);
        final List<ScrollState> states = new ArrayList<>();
        carousel.addOnScrollListener(
                new OnScrollListener() {
                    @Override
                    public void onScrolled(
                            final AbstractAdapterView<?, ?> view, final int displacement) {}

                    @Override
                    public void onScrollStateChanged(
                            final AbstractAdapterView<?, ?> view, final ScrollState state) {
                        states.add(state);
                    }
                });
        final CarouselAutoPlayController autoPlay = new CarouselAutoPlayController();
        autoPlay.setPauseOnReducedMotion(false);
        autoPlay.setPauseOnTalkBack(false);
        autoPlay.attach(carousel);
        assertTrue(autoPlay.isRunning());

        final long downTime = SystemClock.uptimeMillis();
        dispatchTouch(carousel, downTime, downTime, MotionEvent.ACTION_DOWN, 100f, 360f);
        dispatchTouch(carousel, downTime, downTime + 10L, MotionEvent.ACTION_MOVE, 100f, 320f);
        assertFalse("Auto-play must pause immediately on vertical drag", autoPlay.isRunning());
        dispatchTouch(carousel, downTime, downTime + 20L, MotionEvent.ACTION_MOVE, 100f, 280f);
        dispatchTouch(carousel, downTime, downTime + 30L, MotionEvent.ACTION_MOVE, 100f, 240f);
        dispatchTouch(carousel, downTime, downTime + 40L, MotionEvent.ACTION_MOVE, 100f, 200f);
        final long scrollAtRelease = carousel.getScrollOffsetPixels();
        assertTrue(scrollAtRelease > 100L);
        assertEquals(ScrollState.dragging, carousel.currentScrollState());

        dispatchTouch(carousel, downTime, downTime + 45L, MotionEvent.ACTION_UP, 100f, 180f);
        assertEquals(ScrollState.settling, carousel.currentScrollState());
        driveToRest(carousel, 200, 400);

        final long scrollAfterFling = carousel.getScrollOffsetPixels();
        assertTrue(
                "Vertical fling must carry momentum past release ("
                        + scrollAfterFling
                        + " <= "
                        + scrollAtRelease
                        + ")",
                scrollAfterFling > scrollAtRelease + 100L);
        assertEquals(ScrollState.idle, carousel.currentScrollState());
        assertEquals(
                Arrays.asList(ScrollState.dragging, ScrollState.settling, ScrollState.idle),
                states);
        autoPlay.detach();
    }

    @Test
    public void verticalCarouselMultiTouchPointerLiftDoesNotTeleport() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);

        final MaskedCarouselView<Cards> carousel = new MaskedCarouselView<>(activity);
        carousel.setVertical(true);
        carousel.setPreset(MaskedCarouselView.Preset.HERO);
        carousel.setAdapter(mHost.mCards);
        root.addView(carousel, new FrameLayout.LayoutParams(200, 400));
        shadowOf(Looper.getMainLooper()).idle();
        layoutSize(carousel, 200, 400);

        final long downTime = SystemClock.uptimeMillis();
        // Pointer 0 down and drag vertically past touch slop.
        dispatchTouch(carousel, downTime, downTime, MotionEvent.ACTION_DOWN, 100f, 350f);
        dispatchTouch(carousel, downTime, downTime + 10L, MotionEvent.ACTION_MOVE, 100f, 300f);
        assertTrue(carousel.getScrollOffsetPixels() > 0L);

        // Pointer 1 lands 200px higher on screen; both pointers move up 10px together.
        dispatchMultiTouch(
                carousel,
                downTime,
                downTime + 20L,
                MotionEvent.ACTION_POINTER_DOWN | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                new int[] {0, 1},
                new float[] {100f, 100f},
                new float[] {300f, 100f});
        dispatchMultiTouch(
                carousel,
                downTime,
                downTime + 30L,
                MotionEvent.ACTION_MOVE,
                new int[] {0, 1},
                new float[] {100f, 100f},
                new float[] {290f, 90f});
        final long scrollBeforeLift = carousel.getScrollOffsetPixels();

        // Lift pointer 0 while pointer 1 stays down at y = 90.
        dispatchMultiTouch(
                carousel,
                downTime,
                downTime + 40L,
                MotionEvent.ACTION_POINTER_UP | (0 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                new int[] {0, 1},
                new float[] {100f, 100f},
                new float[] {290f, 90f});

        // Remaining pointer 1 moves up 20px (90 -> 70); scroll must advance by 20px, not 220px.
        dispatchMultiTouch(
                carousel,
                downTime,
                downTime + 50L,
                MotionEvent.ACTION_MOVE,
                new int[] {1},
                new float[] {100f},
                new float[] {70f});
        final long scrollAfterLiftMove = carousel.getScrollOffsetPixels();
        assertEquals(scrollBeforeLift + 20L, scrollAfterLiftMove);

        dispatchMultiTouch(
                carousel,
                downTime,
                downTime + 400L,
                MotionEvent.ACTION_UP,
                new int[] {1},
                new float[] {100f},
                new float[] {70f});
    }

    @Test
    public void verticalCarouselPassesTapsThroughToChildButtonAndInterceptsVerticalDrags() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);

        final int[] buttonClicks = new int[1];
        final ButtonCards buttonCards = new ButtonCards(buttonClicks);
        final MaskedCarouselView<ButtonCards> carousel = new MaskedCarouselView<>(activity);
        carousel.setVertical(true);
        carousel.setPreset(MaskedCarouselView.Preset.FULL_SCREEN);
        carousel.setAdapter(buttonCards);
        root.addView(carousel, new FrameLayout.LayoutParams(200, 400));
        shadowOf(Looper.getMainLooper()).idle();
        layoutSize(carousel, 200, 400);

        // Tap inside child Button with minor sub-slop jitter delivers click without scrolling.
        final long tapDown = SystemClock.uptimeMillis();
        dispatchTouch(carousel, tapDown, tapDown, MotionEvent.ACTION_DOWN, 100f, 100f);
        dispatchTouch(carousel, tapDown, tapDown + 10L, MotionEvent.ACTION_MOVE, 100f, 102f);
        dispatchTouch(carousel, tapDown, tapDown + 20L, MotionEvent.ACTION_UP, 100f, 102f);
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(1, buttonClicks[0]);
        assertEquals(0L, carousel.getScrollOffsetPixels());

        // Vertical drag starting on child Button past slop intercepts and scrolls without clicking.
        final long dragDown = tapDown + 100L;
        dispatchTouch(carousel, dragDown, dragDown, MotionEvent.ACTION_DOWN, 100f, 300f);
        dispatchTouch(carousel, dragDown, dragDown + 20L, MotionEvent.ACTION_MOVE, 100f, 250f);
        dispatchTouch(carousel, dragDown, dragDown + 40L, MotionEvent.ACTION_MOVE, 100f, 180f);
        dispatchTouch(carousel, dragDown, dragDown + 400L, MotionEvent.ACTION_UP, 100f, 180f);
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(1, buttonClicks[0]);
        assertTrue(carousel.getScrollOffsetPixels() > 80L);
    }

    @Test
    public void dynamicHorizontalToVerticalToHorizontalOrientationToggleWorksNatively() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);

        final MaskedCarouselView<Cards> carousel = new MaskedCarouselView<>(activity);
        carousel.setPreset(MaskedCarouselView.Preset.HERO);
        carousel.setAdapter(mHost.mCards);
        root.addView(carousel, new FrameLayout.LayoutParams(300, 300));
        shadowOf(Looper.getMainLooper()).idle();
        layoutSize(carousel, 300, 300);

        // 1. Starts HORIZONTAL: horizontal drag + fling works; vertical cross-axis ignored.
        assertFalse(carousel.isVertical());
        performSwipe(carousel, false, 150f, 260f, 140f, 3, 15L, true);
        assertEquals(0L, carousel.getScrollOffsetPixels());
        final long horizontalRelease =
                performSwipe(carousel, true, 150f, 260f, 120f, 4, 10L, false);
        assertEquals(ScrollState.settling, carousel.currentScrollState());
        driveToRest(carousel, 300, 300);
        assertTrue(carousel.getScrollOffsetPixels() > horizontalRelease + 50L);

        // 2. Toggle to VERTICAL: horizontal cross-axis ignored; vertical drag + fling works.
        carousel.setVertical(true);
        layoutSize(carousel, 300, 300);
        assertTrue(carousel.isVertical());
        assertTrue(carousel.canScrollVertically(1));
        assertFalse(carousel.canScrollHorizontally(1));
        carousel.scrollToPosition(0);
        layoutSize(carousel, 300, 300);
        performSwipe(carousel, true, 150f, 260f, 140f, 3, 15L, true);
        assertEquals(0L, carousel.getScrollOffsetPixels());
        final long verticalRelease = performSwipe(carousel, false, 150f, 260f, 120f, 4, 10L, false);
        assertEquals(ScrollState.settling, carousel.currentScrollState());
        driveToRest(carousel, 300, 300);
        assertTrue(carousel.getScrollOffsetPixels() > verticalRelease + 50L);

        // 3. Toggle back to HORIZONTAL: vertical cross-axis ignored; horizontal drag + fling works.
        carousel.setVertical(false);
        layoutSize(carousel, 300, 300);
        assertFalse(carousel.isVertical());
        assertTrue(carousel.canScrollHorizontally(1));
        assertFalse(carousel.canScrollVertically(1));
        carousel.scrollToPosition(0);
        layoutSize(carousel, 300, 300);
        performSwipe(carousel, false, 150f, 260f, 140f, 3, 15L, true);
        assertEquals(0L, carousel.getScrollOffsetPixels());
        final long secondHorizontalRelease =
                performSwipe(carousel, true, 150f, 260f, 120f, 4, 10L, false);
        assertEquals(ScrollState.settling, carousel.currentScrollState());
        driveToRest(carousel, 300, 300);
        assertTrue(carousel.getScrollOffsetPixels() > secondHorizontalRelease + 50L);
    }

    @Test
    public void uncontainedPixel8GeometryNeverSnapsBackwardAtEndAndIndicatorAgreesAtEveryStop() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);

        final Cards cards = new Cards();
        cards.mCount = 5;
        final View inflated =
                activity.getLayoutInflater().inflate(R.layout.masked_carousel, root, false);
        final MaskedCarouselView<Cards> carousel = inflated.findViewById(R.id.masked_carousel);
        carousel.setPreset(MaskedCarouselView.Preset.UNCONTAINED);
        carousel.setPreferredCardWidth(525);
        carousel.setFocalSnapEnabled(true);
        carousel.setAdapter(cards);
        root.addView(carousel, new FrameLayout.LayoutParams(1080, 400));
        shadowOf(Looper.getMainLooper()).idle();
        layoutSize(carousel, 1080, 400);

        final MaskedCarouselLayout layout = (MaskedCarouselLayout) carousel.sceneLayout();
        assertEquals(10, layout.getCellSpacing());
        assertEquals(0L, carousel.focalOffsetForPosition(0));
        assertEquals(535L, carousel.focalOffsetForPosition(1));
        assertEquals(1070L, carousel.focalOffsetForPosition(2));
        assertEquals(1585L, carousel.focalOffsetForPosition(3));
        assertEquals(1585L, carousel.focalOffsetForPosition(4));

        // Verify focalPosition(focalScroll(pos)), projectedFocalScrollItem, and indicator agree at
        // every reachable focal stop (0..3).
        final int[] countAndPage = new int[2];
        final float[] offsetFrac = new float[1];
        for (int pos = 0; pos <= 3; pos++) {
            carousel.scrollToPositionWithOffset(pos, 0);
            layoutSize(carousel, 1080, 400);
            final long focalOffset = carousel.focalOffsetForPosition(pos);
            assertEquals(focalOffset, carousel.getScrollOffsetPixels());
            assertEquals(pos, carousel.getCurrentFocalPosition());
            assertEquals(pos, layout.projectedFocalScrollItem(0));
            assertEquals(0, layout.getFocalSnapDistance());
            assertTrue(carousel.readIndicatorPageState(countAndPage, offsetFrac));
            assertEquals(5, countAndPage[0]);
            assertEquals(pos, countAndPage[1]);
            assertEquals(0f, offsetFrac[0], 0.0001f);
        }

        // Verify intermediate midpoint on final partial span [1070, 1585] agrees across APIs.
        carousel.scrollToPosition(0);
        layoutSize(carousel, 1080, 400);
        carousel.scrollByPixels(1327);
        assertEquals(2, carousel.getCurrentFocalPosition());
        assertTrue(carousel.readIndicatorPageState(countAndPage, offsetFrac));
        assertEquals(2, countAndPage[1]);
        assertEquals(257f / 515f, offsetFrac[0], 0.001f);

        carousel.scrollByPixels(1);
        assertEquals(3, carousel.getCurrentFocalPosition());
        assertTrue(carousel.readIndicatorPageState(countAndPage, offsetFrac));
        assertEquals(2, countAndPage[1]);
        assertEquals(258f / 515f, offsetFrac[0], 0.001f);

        // Scroll to end (maxScroll = 1585) and release drag: must stay at 1585, NEVER snap back!
        carousel.scrollByPixels(5000);
        assertEquals(1585L, carousel.getScrollOffsetPixels());
        assertEquals(3, layout.projectedFocalScrollItem(0));
        assertEquals(1585L, carousel.focalOffsetForPosition(layout.projectedFocalScrollItem(0)));

        performSwipe(carousel, true, 200f, 600f, 520f, 2, 100L, true);
        driveToRest(carousel, 1080, 400);
        assertEquals(1585L, carousel.getScrollOffsetPixels());
        assertEquals(3, carousel.getCurrentFocalPosition());

        // Drag released past final midpoint (1450) snaps forward to maxScroll (1585), never back.
        carousel.scrollToPosition(0);
        layoutSize(carousel, 1080, 400);
        carousel.scrollByPixels(1400);
        final int slop = ViewConfiguration.get(activity).getScaledTouchSlop();
        final long downTime = SystemClock.uptimeMillis();
        dispatchTouch(carousel, downTime, downTime, MotionEvent.ACTION_DOWN, 600f, 200f);
        dispatchTouch(
                carousel,
                downTime,
                downTime + 100L,
                MotionEvent.ACTION_MOVE,
                600f - (50 + slop),
                200f);
        dispatchTouch(
                carousel,
                downTime,
                downTime + 450L,
                MotionEvent.ACTION_MOVE,
                600f - (50 + slop),
                200f);
        dispatchTouch(
                carousel,
                downTime,
                downTime + 500L,
                MotionEvent.ACTION_UP,
                600f - (50 + slop),
                200f);
        driveToRest(carousel, 1080, 400);
        assertEquals(1585L, carousel.getScrollOffsetPixels());
        assertEquals(3, carousel.getCurrentFocalPosition());
    }

    @Test
    public void twoItemCircularCenteredHeroNeverRendersDuplicateItemOnScreen() {
        final Cards twoCards = new Cards();
        twoCards.mCount = 2;
        mHost.mount(false, twoCards);
        mHost.mCarousel.setPadding(0, 0, 0, 0);
        mHost.mCarousel.setPreset(MaskedCarouselView.Preset.CENTERED_HERO);
        mHost.mCarousel.setCircularScroll(true);
        layoutSize(mHost.mCarousel, 300, 100);

        final int step = (int) mHost.mCarousel.focalOffsetForPosition(1);
        assertTrue(step > 0);
        assertDistinctTwoChildren(mHost.mCarousel);

        mHost.mCarousel.scrollByPixels(step);
        assertDistinctTwoChildren(mHost.mCarousel);

        mHost.mCarousel.scrollByPixels(-2 * step);
        assertDistinctTwoChildren(mHost.mCarousel);
    }

    private static void assertDistinctTwoChildren(final MaskedCarouselView<?> carousel) {
        assertEquals(2, carousel.getChildCount());
        final Set<Integer> positions = new HashSet<>();
        for (int i = 0; i < carousel.getChildCount(); i++) {
            final int pos = carousel.getPositionForView(carousel.getChildAt(i));
            assertTrue("Duplicate rendered adapter position: " + pos, positions.add(pos));
        }
        assertEquals(2, positions.size());
    }

    private static final class RecordingNestedParent extends FrameLayout {
        boolean mAcceptNested;
        final List<Integer> mStartedAxes = new ArrayList<>();
        int mPreScrollDy;

        RecordingNestedParent(final Context context) {
            super(context);
        }

        @Override
        public boolean onStartNestedScroll(
                final View child, final View target, final int nestedScrollAxes) {
            mStartedAxes.add(nestedScrollAxes);
            return mAcceptNested;
        }

        @Override
        public void onNestedPreScroll(
                final View target, final int dx, final int dy, final int[] consumed) {
            mPreScrollDy += dy;
            if (dy != 0) {
                consumed[1] = dy / 2;
            }
        }
    }

    private static final class ButtonCards extends BaseAdapter {
        private final int[] mClicks;

        ButtonCards(final int[] clicks) {
            mClicks = clicks;
        }

        @Override
        public int getCount() {
            return 10;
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
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            return convertView instanceof FrameLayout
                    ? (FrameLayout) convertView
                    : createContainer(parent.getContext());
        }

        private FrameLayout createContainer(final Context context) {
            final FrameLayout frame = new FrameLayout(context);
            final Button button = new Button(context);
            button.setOnClickListener(view -> mClicks[0]++);
            frame.addView(
                    button,
                    new FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT));
            return frame;
        }
    }
}
