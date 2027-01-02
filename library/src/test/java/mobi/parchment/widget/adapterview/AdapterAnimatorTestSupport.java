// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import androidx.test.core.app.ApplicationProvider;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.widget.adapterview.ScrollCompletionTest.Receipt;
import mobi.parchment.widget.adapterview.SharedTestAdapters.TestAdapter;
import mobi.parchment.widget.adapterview.SharedTestViews.MyViewGroup;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import org.robolectric.shadows.ShadowSystemClock;

/** Shared harness, constants, and test doubles for {@link AdapterAnimator} unit test suites. */
final class AdapterAnimatorTestSupport {

    static final int VIEW_GROUP_SIZE = 300;
    static final int VIEW_SIZE = 100;
    static final int ADAPTER_SIZE = 10;
    static final float FLING_VELOCITY = -1000f;
    static final int FLING_DISTANCE = -194;
    static final int VIEWPORT_PAGING = 0;
    static final int ONE_CELL_PER_GESTURE = 1;
    static final long FLING_DURATION = 555;
    static final long MAX_SNAP_DURATION = 500;
    static final int FIRST_CELL = 0;
    static final int SECOND_CELL = 1;
    static final int THIRD_CELL = 2;
    static final int FOURTH_CELL = 3;
    static final int FIFTH_CELL = 4;
    static final int SIXTH_CELL = 5;
    static final int SEVENTH_CELL = 6;
    static final int LAST_CELL = ADAPTER_SIZE - 1;
    static final int EMPTY_ADAPTER = 0;
    static final int TWO_CELLS = 2;
    static final int CENTRED_CELL_START = (VIEW_GROUP_SIZE - VIEW_SIZE) / 2;
    static final boolean REFUSES_EVERY_FRAME = true;
    static final boolean HONOURS_EVERY_FRAME = false;
    static final long ONE_FRAME = 16;
    static final long A_WHOLE_ANIMATION = 5000;
    static final int REST_FRAME_LIMIT = 500;
    static final boolean SELECT_ON_SNAP = true;
    static final boolean NO_SELECT_ON_SNAP = false;
    static final boolean SCROLL_WITHIN_CONTENT = true;
    static final boolean SCROLL_PAST_CONTENT = false;
    static final boolean CIRCULAR = true;
    static final boolean NOT_CIRCULAR = false;
    static final float A_DRAG = 45f;
    static final int START_OF_THE_VIEW = 0;

    final Context mContext = ApplicationProvider.getApplicationContext();
    final RecordingFrameScheduler mFrameScheduler = new RecordingFrameScheduler();
    final MyViewGroup mViewGroup = new MyViewGroup(mContext);
    final AdapterViewManager mAdapterViewManager = new AdapterViewManager();
    final Animation mAnimation = new Animation();
    final ScrollListenerDispatcher mScrollListenerDispatcher = new ScrollListenerDispatcher();
    ListLayoutManager mLayoutManager;
    AdapterAnimator mAdapterAnimator;

    void setup() {
        setup(false, SnapPosition.onScreen);
    }

    void setup(final boolean snapToPosition, final SnapPosition snapPosition) {
        setup(snapToPosition, snapPosition, false, VIEWPORT_PAGING);
    }

    void setup(
            final boolean snapToPosition,
            final SnapPosition snapPosition,
            final boolean isViewPager,
            final int viewPagerInterval) {
        setup(
                snapToPosition,
                snapPosition,
                isViewPager,
                viewPagerInterval,
                NO_SELECT_ON_SNAP,
                SCROLL_PAST_CONTENT,
                NOT_CIRCULAR,
                null,
                HONOURS_EVERY_FRAME);
    }

    void setup(
            final boolean snapToPosition,
            final SnapPosition snapPosition,
            final boolean isViewPager,
            final int viewPagerInterval,
            final boolean selectOnSnap,
            final boolean scrollWithinContent,
            final boolean isCircularScroll,
            final OnSelectedListener onSelectedListener,
            final boolean refusesEveryFrame) {
        final LayoutManagerAttributes attributes =
                new LayoutManagerAttributes(
                        isCircularScroll,
                        snapToPosition,
                        isViewPager,
                        viewPagerInterval,
                        snapPosition,
                        scrollWithinContent,
                        0,
                        selectOnSnap,
                        false,
                        false);
        mLayoutManager =
                new ListLayoutManager(
                        mViewGroup, onSelectedListener, mAdapterViewManager, attributes);
        useAnimatorBridge(bridgeFor(mLayoutManager, refusesEveryFrame), isViewPager);
        ParchmentViewTestFixtures.layoutExactly(mViewGroup, VIEW_GROUP_SIZE, VIEW_GROUP_SIZE);
        assertThat(mViewGroup.isLayoutRequested()).isFalse();
    }

    void useAnimatorBridge(final LayoutManagerBridge bridge, final boolean isViewPager) {
        mAdapterAnimator =
                new AdapterAnimator(
                        mViewGroup,
                        mFrameScheduler,
                        isViewPager,
                        false,
                        bridge,
                        ViewConfiguration.get(mContext),
                        mScrollListenerDispatcher);
    }

    static LayoutManagerBridge bridgeFor(
            final LayoutManager<?> layoutManager, final boolean refusesEveryFrame) {
        if (refusesEveryFrame) return new RefusingBridge(layoutManager);
        return new LayoutManagerBridge(layoutManager);
    }

    void layOutCenterSnappingList() {
        layOutList(true, SnapPosition.center, false, VIEWPORT_PAGING);
    }

    void layOutCenterSnappingList(final BaseAdapter adapter) {
        layOutList(
                true,
                SnapPosition.center,
                false,
                VIEWPORT_PAGING,
                ADAPTER_SIZE,
                NO_SELECT_ON_SNAP,
                SCROLL_PAST_CONTENT,
                NOT_CIRCULAR,
                null,
                adapter);
    }

    void layOutList(
            final boolean snapToPosition,
            final SnapPosition snapPosition,
            final boolean isViewPager,
            final int viewPagerInterval) {
        layOutList(snapToPosition, snapPosition, isViewPager, viewPagerInterval, ADAPTER_SIZE);
    }

    void layOutList(
            final boolean snapToPosition,
            final SnapPosition snapPosition,
            final boolean isViewPager,
            final int viewPagerInterval,
            final int adapterSize) {
        layOutList(
                snapToPosition,
                snapPosition,
                isViewPager,
                viewPagerInterval,
                adapterSize,
                NO_SELECT_ON_SNAP,
                SCROLL_PAST_CONTENT,
                NOT_CIRCULAR,
                null,
                TestAdapter.horizontal(VIEW_SIZE));
    }

    void layOutList(
            final boolean snapToPosition,
            final SnapPosition snapPosition,
            final boolean isViewPager,
            final int viewPagerInterval,
            final int adapterSize,
            final boolean selectOnSnap,
            final boolean scrollWithinContent,
            final boolean isCircularScroll,
            final OnSelectedListener onSelectedListener,
            final BaseAdapter adapter) {
        layOutList(
                snapToPosition,
                snapPosition,
                isViewPager,
                viewPagerInterval,
                adapterSize,
                selectOnSnap,
                scrollWithinContent,
                isCircularScroll,
                onSelectedListener,
                adapter,
                HONOURS_EVERY_FRAME);
    }

    void layOutList(
            final boolean snapToPosition,
            final SnapPosition snapPosition,
            final boolean isViewPager,
            final int viewPagerInterval,
            final int adapterSize,
            final boolean selectOnSnap,
            final boolean scrollWithinContent,
            final boolean isCircularScroll,
            final OnSelectedListener onSelectedListener,
            final BaseAdapter adapter,
            final boolean refusesEveryFrame) {
        setup(
                snapToPosition,
                snapPosition,
                isViewPager,
                viewPagerInterval,
                selectOnSnap,
                scrollWithinContent,
                isCircularScroll,
                onSelectedListener,
                refusesEveryFrame);
        mAdapterViewManager.setAdapter(adapter);
        if (adapter instanceof TestAdapter) {
            ((TestAdapter) adapter).setAdapterSize(adapterSize);
        }
        layout();
    }

    void layout() {
        mAdapterAnimator.computeScrollOffset();
        final Animation animation = mAdapterAnimator.getAnimation();
        mLayoutManager.layout(mViewGroup, animation, 0, 0, VIEW_GROUP_SIZE, VIEW_GROUP_SIZE);
    }

    void frame() {
        layout();
        mAdapterAnimator.onFrameLaidOut();
    }

    void runToRest() {
        for (int frames = 0; frames < REST_FRAME_LIMIT; frames++) {
            ShadowSystemClock.advanceBy(Duration.ofMillis(ONE_FRAME));
            frame();
            if (mAdapterAnimator.getState() == AdapterAnimator.State.notMoving) return;
        }
        throw new AssertionError("the animation never came to rest");
    }

    List<Integer> runToRestCollectingDisplacements() {
        final List<Integer> displacements = new ArrayList<Integer>();
        for (int frames = 0; frames < REST_FRAME_LIMIT; frames++) {
            ShadowSystemClock.advanceBy(Duration.ofMillis(ONE_FRAME));
            frame();
            displacements.add(mLayoutManager.getFrameDisplacement());
            if (mAdapterAnimator.getState() == AdapterAnimator.State.notMoving)
                return displacements;
        }
        throw new AssertionError("the animation never came to rest");
    }

    List<Integer> runTheSeek() {
        final List<Integer> displacements = new ArrayList<Integer>();
        for (int frames = 0; frames < REST_FRAME_LIMIT; frames++) {
            if (mAdapterAnimator.getState() != AdapterAnimator.State.seekingTo)
                return displacements;
            ShadowSystemClock.advanceBy(Duration.ofMillis(ONE_FRAME));
            frame();
            displacements.add(Math.abs(mLayoutManager.getFrameDisplacement()));
        }
        throw new AssertionError("the seek never ended");
    }

    List<Integer> cellStarts() {
        final List<Integer> starts = new ArrayList<Integer>();
        for (final View view : mViewGroup.mViews) {
            starts.add(view.getLeft());
        }
        return starts;
    }

    ScrollState scrollState() {
        return ScrollState.from(mAdapterAnimator.getState());
    }

    int nextFrameDisplacement() {
        mAdapterAnimator.computeScrollOffset();
        return mAdapterAnimator.getAnimation().getDisplacement();
    }

    void flingBeforeTheFirstDragFrame(final float velocity) {
        final float fingerTravel = Math.copySign(A_DRAG, velocity);
        mAdapterAnimator.onDown(down());
        final boolean moved =
                mAdapterAnimator.onScroll(down(), moveTo(fingerTravel), -fingerTravel, 0f);
        assertThat(moved).isTrue();
        mAdapterAnimator.onFling(down(), up(), velocity, 0f);
        mAdapterAnimator.onUp();
        runToRest();
    }

    SeekingCountAdapter boundedSnapList(final boolean isViewPager) {
        final SeekingCountAdapter rows = new SeekingCountAdapter();
        layOutList(
                true,
                SnapPosition.center,
                isViewPager,
                VIEWPORT_PAGING,
                ADAPTER_SIZE,
                NO_SELECT_ON_SNAP,
                SCROLL_WITHIN_CONTENT,
                NOT_CIRCULAR,
                null,
                rows);
        return rows;
    }

    void assertCountSeekLanded(final SeekingCountAdapter rows) {
        assertThat(rows.mSeekOnNextCount).isFalse();
        runToRest();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(rows.mReceipts).containsExactly("new COMPLETED");
        final View target = mLayoutManager.getViewForPosition(rows.mTarget);
        assertThat(target).isNotNull();
        assertThat(target.getLeft()).isEqualTo(CENTRED_CELL_START);
    }

    static MotionEvent down() {
        return MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 0f, 0f, 0);
    }

    static MotionEvent moveTo(final float x) {
        return MotionEvent.obtain(0, 10, MotionEvent.ACTION_MOVE, x, 0f, 0);
    }

    static MotionEvent up() {
        return MotionEvent.obtain(0, 50, MotionEvent.ACTION_UP, 200f, 0f, 0);
    }

    final class ProjectingCountBridge extends LayoutManagerBridge {
        private final SeekingCountAdapter mRows;
        boolean mSeekOnProjection;

        ProjectingCountBridge(final SeekingCountAdapter rows) {
            super(AdapterAnimatorTestSupport.this.mLayoutManager);
            mRows = rows;
        }

        @Override
        int projectedScrollItem(final ViewGroup host, final int displacement) {
            if (mSeekOnProjection) {
                mSeekOnProjection = false;
                mRows.mSeekOnNextCount = true;
            }
            return super.projectedScrollItem(host, displacement);
        }
    }

    final class SeekingCountAdapter extends TestAdapter {
        int mTarget = SEVENTH_CELL;
        final List<String> mReceipts = new ArrayList<>();
        boolean mSeekOnNextCount;

        SeekingCountAdapter() {
            super(VIEW_SIZE, false);
        }

        @Override
        public int getCount() {
            if (mSeekOnNextCount) {
                mSeekOnNextCount = false;
                assertThat(
                                mAdapterAnimator.smoothScrollToPosition(
                                        mTarget, new Receipt(mReceipts, "new")))
                        .isTrue();
            }
            return super.getCount();
        }
    }

    static final class RecordingFrameScheduler implements AnimationFrameScheduler {
        int mRequests;

        @Override
        public void requestAnimationFrame() {
            mRequests++;
        }
    }

    static final class RecordingSelectedListener implements OnSelectedListener {
        int mSelections;

        @Override
        public void onSelected(final View view) {
            mSelections++;
        }
    }

    /**
     * A bridge whose layout refuses every frame, standing in for a clamp the animator cannot see.
     */
    static final class RefusingBridge extends LayoutManagerBridge {
        RefusingBridge(final LayoutManager<?> layoutManager) {
            super(layoutManager);
        }

        @Override
        public int getFrameDisplacement() {
            return 0;
        }
    }
}
