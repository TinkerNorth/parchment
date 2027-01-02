// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.widget.BaseAdapter;
import java.time.Duration;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroup;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.gridview.Group;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class AnimationFrameSchedulingTest extends AnimationFrameSchedulingTestSupport {

    @Test
    public void aFlingOffersMotionAfterFingerUpAndTheParentCanConsumeAllOfIt() {
        final SettlingParent parent = new SettlingParent();
        mListView.setNestedFlingConnection(parent);
        fling();
        idleMainLooper();
        assertThat(parent.mAxis).isEqualTo(View.SCROLL_AXIS_HORIZONTAL);
        assertThat(parent.mDistances).isGreaterThan(0);
        assertThat(parent.mChild).isZero();
        assertThat(parent.mRemainders).isZero();
        assertThat(parent.mStops).isOne();
        assertThat(firstChild().getLeft()).isEqualTo(CENTRED_CELL_START);
    }

    @Test
    public void aCollapsingParentCanTakeMoreThanOneFlingFramePastTheFiniteEdge() {
        final SettlingParent parent = new SettlingParent();
        parent.mConsumeBefore = false;
        mListView.setNestedFlingConnection(parent);
        mListView.mGestureListener.onFling(down(), moveTo(100f), -12_000f, 0f);
        mListView.mGestureListener.onUp();
        idleMainLooper();
        assertThat(parent.mChild).isEqualTo((ADAPTER_SIZE - 1) * CELL_SIZE);
        assertThat(parent.mRemainderFrames).isGreaterThan(1);
        assertThat(parent.mRemainders).isEqualTo(parent.mDistances - parent.mChild);
        assertThat(parent.mStops).isOne();
    }

    @Test
    public void aFlingPastTheWholeWindowOffersOnlyTravelBeyondTheEndpointToTheParent() {
        final SettlingParent parent = new SettlingParent();
        parent.mConsumeBefore = false;
        mListView.setNestedFlingConnection(parent);
        mListView.mGestureListener.onFling(down(), moveTo(100f), -12_000f, 0f);
        mListView.mGestureListener.onUp();
        ShadowSystemClock.advanceBy(Duration.ofMillis(A_LATE_FRAME));
        idleMainLooper();

        assertThat(parent.mChild).isEqualTo((ADAPTER_SIZE - 1) * CELL_SIZE);
        assertThat(parent.mRemainderFrames).isOne();
        assertThat(parent.mRemainders).isEqualTo(parent.mDistances - parent.mChild);
        assertThat(parent.mStops).isOne();
    }

    @Test
    public void aSaturatedNegativeFlingStillOffersPositiveScrollToTheParent() {
        final SettlingParent parent = new SettlingParent();
        parent.mConsumeBefore = false;
        mListView.setNestedFlingConnection(parent);
        fling();
        mListView.mGestureListener.scrollAnimator().setFinalOffset(Integer.MIN_VALUE);
        ShadowSystemClock.advanceBy(Duration.ofMillis(A_LATE_FRAME));
        idleMainLooper();

        assertThat(parent.mDistances).isEqualTo(Integer.MAX_VALUE);
        assertThat(parent.mChild).isEqualTo((ADAPTER_SIZE - 1) * CELL_SIZE);
        assertThat(parent.mRemainders).isEqualTo(Integer.MAX_VALUE - parent.mChild);
        assertThat(parent.mStops).isOne();
    }

    @Test
    public void aDragPastBothEndpointsConsumesTravelWithoutReportingJumpsAsScrolls() {
        final TouchParent parent = attachTouchParent();
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);
        touch(mListView, MotionEvent.ACTION_DOWN, 200, 150);
        touch(mListView, MotionEvent.ACTION_MOVE, -1800, 150);
        touch(mListView, MotionEvent.ACTION_MOVE, 200, 150);

        final int travel = (ADAPTER_SIZE - 1) * CELL_SIZE;
        assertThat(parent.mChild).containsExactly(travel, -travel);
        assertThat(parent.mRemainders).containsExactly(2000 - 7 - travel, -2000 + 7 + travel);
        assertThat(listener.mDisplacements).isEmpty();
        touch(mListView, MotionEvent.ACTION_CANCEL, 200, 150);
    }

    @Test
    public void offscreenPointerCoordinatesKeepNestedScrollTravelInTheRightDirection() {
        final TouchParent parent = attachTouchParent();
        touch(mListView, MotionEvent.ACTION_DOWN, 200, 150);
        touch(mListView, MotionEvent.ACTION_MOVE, 150, 150);
        touch(mListView, MotionEvent.ACTION_MOVE, Integer.MIN_VALUE, 150);
        assertThat(mListView.getLastVisiblePosition()).isEqualTo(LAST_CELL);
        touch(mListView, MotionEvent.ACTION_MOVE, Integer.MAX_VALUE, 150);
        assertThat(mListView.getFirstVisiblePosition()).isEqualTo(FIRST_CELL);

        final int travel = (ADAPTER_SIZE - 1) * CELL_SIZE;
        assertThat(parent.mChild).containsExactly(43, travel - 43, -travel);
        assertThat(parent.mRemainders.get(1)).isPositive();
        assertThat(parent.mRemainders.get(2)).isNegative();
        touch(mListView, MotionEvent.ACTION_CANCEL, 200, 150);
    }

    @Test
    public void offscreenPointerCoordinatesKeepTheStandaloneViewportPopulated() {
        mListView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        touch(mListView, MotionEvent.ACTION_DOWN, 200, 150);
        touch(mListView, MotionEvent.ACTION_MOVE, 150, 150);
        touch(mListView, MotionEvent.ACTION_MOVE, Integer.MIN_VALUE, 150);
        assertThat(mListView.getLastVisiblePosition()).isEqualTo(LAST_CELL);
        touch(mListView, MotionEvent.ACTION_MOVE, Integer.MAX_VALUE, 150);
        assertThat(mListView.getFirstVisiblePosition()).isEqualTo(FIRST_CELL);
        assertThat(firstChild().getLeft()).isEqualTo(CENTRED_CELL_START);
        touch(mListView, MotionEvent.ACTION_CANCEL, 200, 150);
    }

    @Test
    public void aPixelScrollFromFlingPreScrollIsAppliedOnlyOnce() {
        final SettlingParent parent = new SettlingParent();
        parent.mBefore = () -> assertThat(mListView.scrollByPixels(10)).isEqualTo(10);
        mListView.setNestedFlingConnection(parent);
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);
        fling();
        ShadowSystemClock.advanceBy(Duration.ofMillis(A_LATE_FRAME));
        idleMainLooper();

        assertThat(parent.mStops).isOne();
        assertThat(listener.mDisplacements).containsExactly(-10);
        assertThat(firstChild().getLeft()).isEqualTo(CENTRED_CELL_START - 10);
    }

    @Test
    public void aNewTouchFromFlingPreScrollCancelsTheOldStep() {
        final SettlingParent parent = new SettlingParent();
        parent.mBefore = () -> touch(mListView, MotionEvent.ACTION_DOWN, 200, 150);
        mListView.setNestedFlingConnection(parent);
        final RecordingScrollListener listener = new RecordingScrollListener();
        mListView.setOnScrollListener(listener);
        fling();
        ShadowSystemClock.advanceBy(Duration.ofMillis(A_LATE_FRAME));
        idleMainLooper();

        assertThat(parent.mStops).isOne();
        assertThat(listener.mDisplacements).isEmpty();
        assertThat(firstChild().getLeft()).isEqualTo(CENTRED_CELL_START);
        touch(mListView, MotionEvent.ACTION_CANCEL, 200, 150);
    }

    @Test
    public void publicStopEndsTheNonTouchParentOnceAndPreventsFurtherMotion() {
        final SettlingParent parent = new SettlingParent();
        mListView.setNestedFlingConnection(parent);
        fling();
        runFrames(3);
        final int before = parent.mDistances;
        assertThat(before).isPositive();
        mListView.stopScroll();
        mListView.stopScroll();
        idleMainLooper();
        assertThat(parent.mDistances).isEqualTo(before);
        assertThat(parent.mStops).isOne();
        assertThat(mListView.getScrollItemState().getScrollState()).isEqualTo(ScrollState.idle);
    }

    @Test
    public void aNewTouchStopsTheNonTouchSessionImmediately() {
        final SettlingParent parent = new SettlingParent();
        mListView.setNestedFlingConnection(parent);
        fling();
        runFrames(3);
        assertThat(parent.mDistances).isPositive();
        mListView.mGestureListener.onDown(down());
        assertThat(parent.mStops).isOne();
        final int before = parent.mDistances;
        idleMainLooper();
        assertThat(parent.mDistances).isEqualTo(before);
        assertThat(parent.mStops).isOne();
    }

    @Test
    public void disablingNestedScrollingStopsTheFlingSessionAndAProgrammaticSeekNeverRestartsIt() {
        final SettlingParent parent = new SettlingParent();
        mListView.setNestedFlingConnection(parent);
        fling();
        runFrames(3);
        mListView.setNestedScrollingEnabled(false);
        assertThat(parent.mStops).isOne();
        idleMainLooper();
        mListView.setNestedScrollingEnabled(true);
        mListView.smoothScrollToPosition(0);
        idleMainLooper();
        assertThat(parent.mStarts).isOne();
    }

    @Test
    public void detachingDuringAFlingStopsTheNestedParentExactlyOnce() {
        final SettlingParent parent = new SettlingParent();
        mListView.setNestedFlingConnection(parent);
        fling();
        runFrames(3);
        mContent.removeView(mListView);
        assertThat(parent.mStops).isOne();
        mContent.addView(mListView);
        idleMainLooper();
        assertThat(parent.mStarts).isOne();
        assertThat(parent.mStops).isOne();
    }

    @Test
    public void aParentThatDeclinesReceivesNoMoreFlingCalls() {
        final SettlingParent parent = new SettlingParent();
        parent.mAccept = false;
        mListView.setNestedFlingConnection(parent);
        fling();
        idleMainLooper();
        assertThat(parent.mStarts).isOne();
        assertThat(parent.mStops).isZero();
        assertThat(parent.mDistances).isZero();
        assertThat(mListView.getChildAt(2).getLeft()).isEqualTo(CENTRED_CELL_START);
    }

    @Test
    public void replacingTheConnectionDuringStartBalancesTheAcceptingParentOnly() {
        final SettlingParent original = new SettlingParent();
        final SettlingParent replacement = new SettlingParent();
        original.mList = mListView;
        original.mReplacement = replacement;
        mListView.setNestedFlingConnection(original);
        fling();
        assertThat(original.mStops).isOne();
        idleMainLooper();
        assertThat(original.mDistances).isZero();
        assertThat(replacement.mStarts).isZero();
        assertThat(replacement.mDistances).isZero();
        assertThat(replacement.mStops).isZero();
    }

    @Test
    public void disablingNestedScrollingDuringStartClosesTheAcceptedSession() {
        final SettlingParent original = new SettlingParent();
        original.mList = mListView;
        mListView.setNestedFlingConnection(original);
        fling();
        assertThat(original.mStops).isOne();
        idleMainLooper();
        assertThat(original.mDistances).isZero();
        assertThat(original.mStops).isOne();
    }

    @Test
    public void removingTheConnectionDuringStartClosesTheAcceptedSession() {
        final SettlingParent original = new SettlingParent();
        original.mRemove = true;
        original.mList = mListView;
        mListView.setNestedFlingConnection(original);
        fling();
        assertThat(original.mStops).isOne();
        idleMainLooper();
        assertThat(original.mDistances).isZero();
    }

    @Test
    public void cancellingFromFlingPreScrollDoesNotConsumeOrOpenAFrame() {
        final NestedDrag drag = new NestedDrag(mListView, false);
        final CancellingFling parent = new CancellingFling(drag, true);
        drag.setFlingConnection(parent);
        assertThat(drag.startFling()).isTrue();
        final Animation frame = new Animation();
        frame.setDisplacement(-17);
        final NestedDrag.Fling session = drag.beforeFlingLayout(frame, true);
        assertThat(drag.afterFlingLayout(session, 17, -5, 600, -17.0)).isFalse();
        assertThat(frame.getDisplacement()).isEqualTo(-17);
        assertThat(drag.deferFlingStop()).isFalse();
        assertThat(parent.mStops).isOne();
    }

    @Test
    public void cancellingFromFlingPostScrollDoesNotStopTheChildWithTheOldRemainder() {
        final NestedDrag drag = new NestedDrag(mListView, false);
        final CancellingFling parent = new CancellingFling(drag, false);
        drag.setFlingConnection(parent);
        assertThat(drag.startFling()).isTrue();
        final Animation frame = new Animation();
        frame.setDisplacement(-17);
        final NestedDrag.Fling session = drag.beforeFlingLayout(frame, true);
        assertThat(drag.afterFlingLayout(session, 17, -5, 600, -17.0)).isFalse();
        assertThat(parent.mStops).isOne();
    }

    private static final class CancellingFling implements NestedFlingConnection {
        private final NestedDrag mDrag;
        private final boolean mPre;
        int mStops;

        CancellingFling(final NestedDrag drag, final boolean pre) {
            mDrag = drag;
            mPre = pre;
        }

        @Override
        public boolean start(final int axis) {
            return true;
        }

        @Override
        public int preScroll(final int distance) {
            if (!mPre) return 0;
            mDrag.stopFling();
            return distance;
        }

        @Override
        public int scroll(final int consumed, final int unconsumed) {
            mDrag.stopFling();
            return 0;
        }

        @Override
        public void stop() {
            mStops++;
        }
    }

    private static final class SettlingParent implements NestedFlingConnection {
        private CountingListView mList;
        private SettlingParent mReplacement;
        private boolean mRemove;
        private int mStarts;
        private int mStops;
        private int mAxis;
        private int mDistances;
        private int mChild;
        private int mRemainders;
        private int mRemainderFrames;
        private boolean mConsumeBefore = true;
        private Runnable mBefore;
        private boolean mAccept = true;

        @Override
        public boolean start(final int axis) {
            mStarts++;
            mAxis = axis;
            if (mList != null) {
                if (mRemove || mReplacement != null) mList.setNestedFlingConnection(mReplacement);
                else mList.setNestedScrollingEnabled(false);
            }
            return mAccept;
        }

        @Override
        public int preScroll(final int distance) {
            mDistances += distance;
            if (mBefore != null) mBefore.run();
            return mConsumeBefore ? distance : 0;
        }

        @Override
        public int scroll(final int consumed, final int unconsumed) {
            mChild += consumed;
            mRemainders += unconsumed;
            if (unconsumed != 0) mRemainderFrames++;
            return unconsumed;
        }

        @Override
        public void stop() {
            mStops++;
        }
    }

    public static final class CountingListView extends ListView<BaseAdapter> {
        int mLayoutRequests;
        int mLayoutRequestsDuringLayout;
        int mFrameRequests;
        int mFramesRun;
        int mLayoutPasses;
        ChildTouchGestureListener mGestureListener;
        ReportingDetector mDetector;
        LayoutManager<View> mLayoutManager;
        boolean mInLayout;

        float mPeakVelocity;
        float mLastVelocity;

        @Override
        public void setFrameContentVelocity(final float pixelsPerSecond) {
            mPeakVelocity = Math.max(mPeakVelocity, pixelsPerSecond);
            mLastVelocity = pixelsPerSecond;
        }

        public CountingListView(final Context context, final AttributeSet attributeSet) {
            super(context, attributeSet);
        }

        void reset() {
            mLayoutRequests = 0;
            mLayoutRequestsDuringLayout = 0;
            mFrameRequests = 0;
            mFramesRun = 0;
            mLayoutPasses = 0;
        }

        @Override
        protected AdapterViewInitializer<View> createAdapterViewInitializer(
                final Context context,
                final boolean isViewPager,
                final AdapterViewManager adapterViewManager,
                final LayoutManager<View> layoutManager,
                final boolean isVerticalScroll,
                final Drawable divider,
                final int dividerSize) {
            final AdapterViewInitializer<View> initializer =
                    super.createAdapterViewInitializer(
                            context,
                            isViewPager,
                            adapterViewManager,
                            layoutManager,
                            isVerticalScroll,
                            divider,
                            dividerSize);
            mGestureListener = initializer.getChildTouchListener();
            mLayoutManager = layoutManager;
            mDetector = new ReportingDetector(context, mGestureListener);
            return new AdapterViewInitializer<>(
                    mGestureListener,
                    mDetector,
                    layoutManager,
                    adapterViewManager,
                    initializer.getCellDivider());
        }

        @Override
        public void requestLayout() {
            mLayoutRequests++;
            if (mInLayout) mLayoutRequestsDuringLayout++;
            super.requestLayout();
        }

        @Override
        public void requestAnimationFrame() {
            mFrameRequests++;
            super.requestAnimationFrame();
        }

        @Override
        protected void onAnimationFrame() {
            mFramesRun++;
            super.onAnimationFrame();
        }

        @Override
        protected void onLayout(
                final boolean changed,
                final int left,
                final int top,
                final int right,
                final int bottom) {
            mLayoutPasses++;
            mInLayout = true;
            super.onLayout(changed, left, top, right, bottom);
            mInLayout = false;
        }
    }

    public static final class CountingGridView extends GridView<BaseAdapter> {
        ChildTouchGestureListener mGestureListener;
        LayoutManager<Group> mLayoutManager;

        public CountingGridView(final Context context, final AttributeSet attributeSet) {
            super(context, attributeSet);
        }

        @Override
        protected AdapterViewInitializer<Group> createAdapterViewInitializer(
                final Context context,
                final boolean isViewPager,
                final AdapterViewManager adapterViewManager,
                final LayoutManager<Group> layoutManager,
                final boolean isVerticalScroll,
                final Drawable divider,
                final int dividerSize) {
            final AdapterViewInitializer<Group> initializer =
                    super.createAdapterViewInitializer(
                            context,
                            isViewPager,
                            adapterViewManager,
                            layoutManager,
                            isVerticalScroll,
                            divider,
                            dividerSize);
            mGestureListener = initializer.getChildTouchListener();
            mLayoutManager = layoutManager;
            return initializer;
        }
    }

    public static final class CountingGridPatternView extends GridPatternView<BaseAdapter> {
        ChildTouchGestureListener mGestureListener;
        LayoutManager<GridPatternGroup> mLayoutManager;

        public CountingGridPatternView(final Context context, final AttributeSet attributeSet) {
            super(context, attributeSet);
        }

        @Override
        protected AdapterViewInitializer<GridPatternGroup> createAdapterViewInitializer(
                final Context context,
                final boolean isViewPager,
                final AdapterViewManager adapterViewManager,
                final LayoutManager<GridPatternGroup> layoutManager,
                final boolean isVerticalScroll,
                final Drawable divider,
                final int dividerSize) {
            final AdapterViewInitializer<GridPatternGroup> initializer =
                    super.createAdapterViewInitializer(
                            context,
                            isViewPager,
                            adapterViewManager,
                            layoutManager,
                            isVerticalScroll,
                            divider,
                            dividerSize);
            mGestureListener = initializer.getChildTouchListener();
            mLayoutManager = layoutManager;
            return initializer;
        }
    }
}
