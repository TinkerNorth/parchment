// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.graphics.drawable.Drawable;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EdgeEffect;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.engine.ScrollPhysicsEngine;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroup;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.gridview.Group;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

/**
 * What the inherited {@code android.widget.AdapterView} counts answer: {@code getCount()}, {@code
 * getFirstVisiblePosition()} and {@code getLastVisiblePosition()}, across the three views, both
 * orientations, padding, cell spacing, circular scrolling and every way an adapter can change.
 *
 * <p>A real {@code android.widget.ListView} is laid out beside the Parchment one wherever the two
 * are meant to agree, so the rule is pinned against the widget rather than against its
 * documentation.
 */
@RunWith(RobolectricTestRunner.class)
public class AdapterViewSurfaceTest {

    private static final int VIEW_SIZE = 300;
    private static final int CELL_SIZE = 100;
    private static final int PADDING = 30;
    private static final int NO_ITEMS = 0;
    private static final int NO_CHILDREN = 0;
    private static final int INVALID_POSITION = android.widget.AdapterView.INVALID_POSITION;
    private static final int FIRST_CHILD = 0;

    private Activity mActivity;
    private FrameLayout mContent;

    @Before
    public void setup() {
        mActivity = Robolectric.buildActivity(Activity.class).setup().get();
        mContent = new FrameLayout(mActivity);
        mActivity.setContentView(mContent);
    }

    @Test
    public void outwardTouchPullsTheLeadingPhysicalEdgeAndReleasesOnCancel() {
        final SurfaceListView vertical = listView(R.layout.surface_vertical_list_view, 20);
        vertical.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        final EdgeRecorder recorder = new EdgeRecorder();
        vertical.setEdgeEffectFactory(recorder);
        edgeDrag(vertical, true, false);
        assertThat(recorder.mEdges).containsExactly(Gravity.TOP);
        assertThat(recorder.mEffect.mDistance).isBetween(0f, 1f).isPositive();
        assertThat(recorder.mEffect.mReleases).isPositive();
        assertThat(vertical.getChildAt(0).getTop()).isZero();
        final SurfaceListView horizontal = listView(R.layout.surface_list_view, 20);
        horizontal.setOverScrollMode(View.OVER_SCROLL_ALWAYS);
        horizontal.setEdgeEffectFactory(recorder);
        edgeDrag(horizontal, false, false);
        assertThat(recorder.mEdges).containsExactly(Gravity.TOP, Gravity.LEFT);
        assertThat(recorder.mEffect.mDistance).isPositive();
    }

    @Test
    public void shortFiniteContentHonorsAlwaysIfScrollableAndNeverAndCircularHasNoEdge() {
        final SurfaceListView shortList = listView(R.layout.surface_list_view, 1);
        final EdgeRecorder recorder = new EdgeRecorder();
        shortList.setEdgeEffectFactory(recorder);
        shortList.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        edgeDrag(shortList, false, false);
        shortList.setOverScrollMode(View.OVER_SCROLL_NEVER);
        edgeDrag(shortList, false, true);
        final SurfaceListView circular = listView(R.layout.surface_circular_list_view, 4);
        circular.setOverScrollMode(View.OVER_SCROLL_ALWAYS);
        circular.setEdgeEffectFactory(recorder);
        edgeDrag(circular, false, false);
        assertThat(recorder.mEdges).isEmpty();
        shortList.setOverScrollMode(View.OVER_SCROLL_ALWAYS);
        edgeDrag(shortList, false, true);
        assertThat(recorder.mEdges).containsExactly(Gravity.RIGHT);
        assertThat(recorder.mEffect.mDistance).isPositive();
    }

    @Test
    public void aTerminalFlingFrameAbsorbsTheSpeedAtTheBoundaryAfterEarlierTravel() {
        final EdgeRecorder recorder = new EdgeRecorder();
        final AbstractAdapterView<?, ?> host = flingTowardTop(recorder, null);
        final ScrollAnimator scroll =
                host.mAdapterViewInitializer.getChildTouchListener().scrollAnimator();
        final long now = scroll.nowNanos();
        final long end = now + scroll.remainingDurationNanos(now);
        final double speed = scroll.predictVelocityAtNanos(0L);
        final double target = scroll.predictOffsetAtNanos(end);
        final long first = now + 8_000_000L;
        host.mVsyncScheduler.dispatchFrameForTest(first, first, 0L);
        assertThat(host.getChildAt(0).getTop()).isBetween(-69, -1);
        assertThat(recorder.mEdges).isEmpty();

        host.mVsyncScheduler.dispatchFrameForTest(end, end, 0L);
        host.mVsyncScheduler.dispatchFrameForTest(end + 1, end + 1, 0L);
        assertThat(host.getChildAt(0).getTop()).isZero();
        assertThat(recorder.mEdges).containsExactly(Gravity.TOP);
        assertThat(recorder.mEffect.mAbsorptions).isOne();
        assertThat(recorder.mEffect.mAbsorbed)
                .isEqualTo(
                        (int)
                                Math.round(
                                        ScrollPhysicsEngine.splineImpactVelocity(
                                                speed, 70, target)));
    }

    @Test
    public void aRetargetedFlingUsesItsNewSpeedAndSubtractsBothParentContributions() {
        final EdgeRecorder recorder = new EdgeRecorder();
        final EdgeParent parent = new EdgeParent(false);
        final AbstractAdapterView<?, ?> host = flingTowardTop(recorder, parent);
        final ScrollAnimator scroll =
                host.mAdapterViewInitializer.getChildTouchListener().scrollAnimator();
        scroll.setFinalOffset(250);
        final double speed = scroll.predictVelocityAtNanos(0L);
        final long end = scroll.nowNanos() + 3_000_000_000L;
        host.mVsyncScheduler.dispatchFrameForTest(end, end, 0L);

        assertThat(parent.mChild).isEqualTo(-70);
        assertThat(parent.mRemainder).isEqualTo(-160);
        assertThat(recorder.mEdges).containsExactly(Gravity.TOP);
        assertThat(recorder.mEffect.mAbsorbed)
                .isEqualTo(
                        (int)
                                Math.round(
                                        ScrollPhysicsEngine.splineImpactVelocity(
                                                speed, 70 + 20 + 30, 250)));
    }

    @Test
    public void aSeekStartedByAnEdgeEffectSurvivesTheEndOfTheNestedFling() {
        final AbstractAdapterView<?, ?> host =
                flingTowardTop(new EdgeRecorder(), new EdgeParent(false));
        host.setEdgeEffectFactory((view, edge) ->
                new EdgeEffect(view.getContext()) {
                    @Override
                    public void onAbsorb(final int velocity) {
                        view.smoothScrollToPosition(12);
                    }
                });
        final ScrollAnimator scroll =
                host.mAdapterViewInitializer.getChildTouchListener().scrollAnimator();
        scroll.setFinalOffset(250);
        final long end = scroll.nowNanos() + 3_000_000_000L;
        host.mVsyncScheduler.dispatchFrameForTest(end, end, 0L);

        assertThat(host.currentScrollState()).isEqualTo(ScrollState.settling);
    }

    @Test
    public void aParentTakingTheEntireFinalRemainderPreventsAbsorption() {
        final EdgeRecorder recorder = new EdgeRecorder();
        final EdgeParent parent = new EdgeParent(true);
        final AbstractAdapterView<?, ?> host = flingTowardTop(recorder, parent);
        final long end =
                host.mAdapterViewInitializer.getChildTouchListener().scrollAnimator().nowNanos()
                        + 3_000_000_000L;
        host.mVsyncScheduler.dispatchFrameForTest(end, end, 0L);
        assertThat(parent.mChild).isEqualTo(-70);
        assertThat(parent.mRemainder).isNegative();
        assertThat(recorder.mEdges).isEmpty();
    }

    private AbstractAdapterView<?, ?> flingTowardTop(
            final EdgeRecorder recorder, final EdgeParent parent) {
        final SurfaceListView view = listView(R.layout.surface_vertical_list_view, 20);
        animateBy(view, -90);
        assertThat(view.getChildAt(0).getTop()).isEqualTo(-90);
        view.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        view.setEdgeEffectFactory(recorder);
        view.setNestedScrollingEnabled(true);
        if (parent != null) view.setNestedFlingConnection(parent);
        final int slop = android.view.ViewConfiguration.get(mActivity).getScaledTouchSlop();
        final long down = android.os.SystemClock.uptimeMillis();
        edgeTouch(view, down, down, MotionEvent.ACTION_DOWN, true, 60);
        edgeTouch(view, down, down + 16, MotionEvent.ACTION_MOVE, true, 80 + slop);
        edgeTouch(view, down, down + 32, MotionEvent.ACTION_UP, true, 100 + slop);
        assertThat(view.getChildAt(0).getTop()).isEqualTo(-70);
        return view;
    }

    private static final class EdgeParent implements NestedFlingConnection {
        private final boolean mTakeAll;
        private int mChild;
        private int mRemainder;

        EdgeParent(final boolean takeAll) {
            mTakeAll = takeAll;
        }

        @Override
        public boolean start(final int axis) {
            return true;
        }

        @Override
        public int preScroll(final int distance) {
            return -20;
        }

        @Override
        public int scroll(final int consumed, final int unconsumed) {
            mChild = consumed;
            mRemainder = unconsumed;
            return mTakeAll ? unconsumed : -30;
        }

        @Override
        public void stop() {}
    }

    @Test
    public void aFlingEndingExactlyAtTheBoundaryHasNoExcessToAbsorb() {
        final EdgeRecorder recorder = new EdgeRecorder();
        final AbstractAdapterView<?, ?> host = flingTowardTop(recorder, null);
        final ScrollAnimator scroll =
                host.mAdapterViewInitializer.getChildTouchListener().scrollAnimator();
        scroll.setFinalOffset(70);
        final long end = scroll.nowNanos() + 3_000_000_000L;
        host.mVsyncScheduler.dispatchFrameForTest(end, end, 0L);
        assertThat(host.getChildAt(0).getTop()).isZero();
        assertThat(recorder.mEdges).isEmpty();
    }

    @Test
    public void aSecondLayoutDuringSceneCommitDoesNotTurnAnExactLandingIntoAnImpact() {
        final EdgeRecorder recorder = new EdgeRecorder();
        final AbstractAdapterView<?, ?> host = flingTowardTop(recorder, null);
        host.setSceneHost(
                new SceneHost() {
                    private boolean mLaidOut;

                    @Override
                    public void onForegroundCommitted() {
                        if (mLaidOut) return;
                        mLaidOut = true;
                        layOut(host);
                    }

                    @Override
                    public void onSceneDataChanged() {}
                },
                false);
        final ScrollAnimator scroll =
                host.mAdapterViewInitializer.getChildTouchListener().scrollAnimator();
        scroll.setFinalOffset(70);
        final long end = scroll.nowNanos() + 3_000_000_000L;
        host.mVsyncScheduler.dispatchFrameForTest(end, end, 0L);

        assertThat(host.getChildAt(0).getTop()).isZero();
        assertThat(recorder.mEdges).isEmpty();
    }

    @Test
    public void aLocalScrollDuringSceneCommitCancelsThePendingImpact() {
        final EdgeRecorder recorder = new EdgeRecorder();
        final AbstractAdapterView<?, ?> host = flingTowardTop(recorder, null);
        host.setSceneHost(
                new SceneHost() {
                    private boolean mLaidOut;

                    @Override
                    public void onForegroundCommitted() {
                        if (mLaidOut) return;
                        mLaidOut = true;
                        assertThat(host.scrollByPixels(10)).isEqualTo(10);
                    }

                    @Override
                    public void onSceneDataChanged() {}
                },
                false);
        final ScrollAnimator scroll =
                host.mAdapterViewInitializer.getChildTouchListener().scrollAnimator();
        scroll.setFinalOffset(250);
        final long end = scroll.nowNanos() + 3_000_000_000L;
        host.mVsyncScheduler.dispatchFrameForTest(end, end, 0L);

        assertThat(host.getChildAt(0).getTop()).isEqualTo(-10);
        assertThat(recorder.mEdges).isEmpty();
    }

    @Test
    public void aDataChangeThatStopsTheFlingBeforeTheLastFrameDoesNotHitAnEdge() {
        final EdgeRecorder recorder = new EdgeRecorder();
        final AbstractAdapterView<?, ?> host = flingTowardTop(recorder, null);
        final long end =
                host.mAdapterViewInitializer.getChildTouchListener().scrollAnimator().nowNanos()
                        + 3_000_000_000L;
        ((BaseAdapter) host.getAdapter()).notifyDataSetChanged();
        host.mVsyncScheduler.dispatchFrameForTest(end, end, 0L);
        layOut(host);

        assertThat(host.getChildAt(0).getTop()).isEqualTo(-70);
        assertThat(recorder.mEdges).isEmpty();
    }

    @Test
    public void aSnapDoesNotReuseTheSpeedOfTheFlingItReplaced() {
        final EdgeRecorder recorder = new EdgeRecorder();
        final AbstractAdapterView<?, ?> host = flingTowardTop(recorder, null);
        final ScrollAnimator scroll =
                host.mAdapterViewInitializer.getChildTouchListener().scrollAnimator();
        scroll.snapTo(200);
        final long end = scroll.nowNanos() + 3_000_000_000L;
        host.mVsyncScheduler.dispatchFrameForTest(end, end, 0L);
        assertThat(host.getChildAt(0).getTop()).isZero();
        assertThat(recorder.mEdges).isEmpty();
    }

    @Test
    public void aLiveSplineStillUsesTheSpeedAtTheSampledTime() {
        final EdgeRecorder recorder = new EdgeRecorder();
        final AbstractAdapterView<?, ?> host = flingTowardTop(recorder, null);
        final ScrollAnimator scroll =
                host.mAdapterViewInitializer.getChildTouchListener().scrollAnimator();
        final long now = scroll.nowNanos();
        final long frame = now + scroll.remainingDurationNanos(now) - 1L;
        final int speed = Math.round((float) scroll.predictVelocityAtNanos(frame));
        host.mVsyncScheduler.dispatchFrameForTest(frame, frame, 0L);
        assertThat(host.getChildAt(0).getTop()).isZero();
        assertThat(recorder.mEdges).containsExactly(Gravity.TOP);
        assertThat(recorder.mEffect.mAbsorptions).isOne();
        assertThat(recorder.mEffect.mAbsorbed).isEqualTo(speed).isPositive();
    }

    @Test
    public void aLateUpwardFlingReachesThePhysicalBottom() {
        final EdgeRecorder recorder = new EdgeRecorder();
        final SurfaceListView view = listView(R.layout.surface_vertical_list_view, 4);
        final AbstractAdapterView<?, ?> host = view;
        animateBy(view, -30);
        assertThat(view.getChildAt(0).getTop()).isEqualTo(-30);
        view.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        view.setEdgeEffectFactory(recorder);
        view.getGestureListener().onFling(null, null, 0f, -2400f);
        view.getGestureListener().onUp();
        final ScrollAnimator scroll =
                host.mAdapterViewInitializer.getChildTouchListener().scrollAnimator();
        final long now = scroll.nowNanos();
        final long frame = now + scroll.remainingDurationNanos(now);
        final double speed = -scroll.predictVelocityAtNanos(0);
        final double total = -scroll.predictOffsetAtNanos(frame);
        host.mVsyncScheduler.dispatchFrameForTest(frame, frame, 0L);
        assertThat(recorder.mEdges).containsExactly(Gravity.BOTTOM);
        assertThat(recorder.mEffect.mAbsorptions).isOne();
        assertThat(recorder.mEffect.mAbsorbed)
                .isEqualTo(
                        (int)
                                Math.round(
                                        ScrollPhysicsEngine.splineImpactVelocity(
                                                speed, 70, total)));
    }

    private static void edgeDrag(final View view, final boolean vertical, final boolean trailing) {
        final long time = android.os.SystemClock.uptimeMillis();
        final int start = trailing ? 220 : 60;
        final int end = trailing ? 60 : 220;
        edgeTouch(view, time, time, MotionEvent.ACTION_DOWN, vertical, start);
        edgeTouch(view, time, time + 40, MotionEvent.ACTION_MOVE, vertical, end);
        edgeTouch(view, time, time + 60, MotionEvent.ACTION_CANCEL, vertical, end);
    }

    private static void edgeTouch(
            final View view,
            final long down,
            final long now,
            final int action,
            final boolean vertical,
            final int coordinate) {
        final MotionEvent event =
                MotionEvent.obtain(
                        down,
                        now,
                        action,
                        vertical ? 75 : coordinate,
                        vertical ? coordinate : 75,
                        0);
        try {
            view.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    private static final class EdgeRecorder implements CollectionEdgeEffectFactory {
        private final List<Integer> mEdges = new ArrayList<>();
        private RecordedEffect mEffect;

        @Override
        public EdgeEffect createEdgeEffect(final AbstractAdapterView<?, ?> host, final int edge) {
            mEdges.add(edge);
            mEffect = new RecordedEffect(host.getContext());
            return mEffect;
        }
    }

    private static final class RecordedEffect extends EdgeEffect {
        private float mDistance;
        private int mReleases;
        private int mAbsorbed;
        private int mAbsorptions;

        @Override
        public void onAbsorb(final int velocity) {
            mAbsorbed = velocity;
            mAbsorptions++;
            super.onAbsorb(velocity);
        }

        RecordedEffect(final Context context) {
            super(context);
        }

        @Override
        public void onPull(final float distance, final float displacement) {
            mDistance += distance;
            super.onPull(distance, displacement);
        }

        @Override
        public void onRelease() {
            mReleases++;
            super.onRelease();
        }
    }

    @Test
    public void getCount_withAnAdapter_isTheAdaptersCount() {
        final SurfaceListView listView = listView(R.layout.surface_list_view, 3);

        assertThat(listView.getAdapter().getCount()).isEqualTo(3);
        assertThat(listView.getCount()).isEqualTo(3);
    }

    @Test
    public void getCount_withNoAdapter_isZero() {
        final SurfaceListView listView = inflateListView(R.layout.surface_list_view);
        attach(listView);
        layOut(listView);

        assertThat(listView.getAdapter()).isNull();
        assertThat(listView.getCount()).isEqualTo(NO_ITEMS);
    }

    @Test
    public void getCount_withNoAdapterAndNoLayout_isZero() {
        final SurfaceListView listView = new SurfaceListView(mActivity, null);

        assertThat(listView.getCount()).isEqualTo(NO_ITEMS);
        assertThat(listView.getFirstVisiblePosition()).isEqualTo(0);
        assertThat(listView.getLastVisiblePosition()).isEqualTo(INVALID_POSITION);
    }

    @Test
    public void getCount_afterADataSetChange_followsTheAdapter() {
        final ResizableAdapter adapter = new ResizableAdapter(mActivity, 3);
        final SurfaceListView listView = listView(R.layout.surface_list_view, adapter);
        assertThat(listView.getCount()).isEqualTo(3);

        adapter.setCount(7);
        layOut(listView);

        assertThat(listView.getCount()).isEqualTo(7);
    }

    @Test
    public void getCount_matchesThePlatformListViewThroughTheSameSequence() {
        final ResizableAdapter adapter = new ResizableAdapter(mActivity, 3);
        final ResizableAdapter platformAdapter = new ResizableAdapter(mActivity, 3);
        final SurfaceListView listView = listView(R.layout.surface_list_view, adapter);
        final android.widget.ListView platformListView = platformListView(platformAdapter);

        assertThat(listView.getCount()).isEqualTo(platformListView.getCount());

        adapter.setCount(7);
        platformAdapter.setCount(7);
        layOut(listView);
        layOut(platformListView);

        assertThat(listView.getCount()).isEqualTo(platformListView.getCount());

        adapter.setCount(0);
        platformAdapter.setCount(0);
        layOut(listView);
        layOut(platformListView);

        assertThat(listView.getCount()).isEqualTo(platformListView.getCount());
    }

    @Test
    public void theEnginesInvalidPosition_isTheFrameworksInvalidPosition() {
        assertThat(LayoutManager.INVALID_POSITION).isEqualTo(INVALID_POSITION);
    }

    @Test
    public void anEmptyAdapter_reportsNoCountAndNoVisiblePositions() {
        final SurfaceListView listView = listView(R.layout.surface_list_view, 0);

        assertThat(listView.getChildCount()).isEqualTo(NO_CHILDREN);
        assertThat(listView.getCount()).isEqualTo(NO_ITEMS);
        assertThat(listView.getFirstVisiblePosition()).isEqualTo(0);
        assertThat(listView.getLastVisiblePosition()).isEqualTo(INVALID_POSITION);
    }

    @Test
    public void anEmptyAdapter_reportsTheSamePairAsThePlatformListView() {
        final SurfaceListView listView = listView(R.layout.surface_list_view, 0);
        final android.widget.ListView platformListView = platformListView(0);

        assertThat(listView.getFirstVisiblePosition())
                .isEqualTo(platformListView.getFirstVisiblePosition());
        assertThat(listView.getLastVisiblePosition())
                .isEqualTo(platformListView.getLastVisiblePosition());
    }

    @Test
    public void aSingleItem_reportsThatItemAsFirstAndLastVisible() {
        final SurfaceListView listView = listView(R.layout.surface_list_view, 1);

        assertThat(listView.getFirstVisiblePosition()).isEqualTo(0);
        assertThat(listView.getLastVisiblePosition()).isEqualTo(0);
    }

    @Test
    public void fewerItemsThanFillTheViewport_reportsEveryItemAsVisible() {
        final SurfaceListView listView = listView(R.layout.surface_list_view, 2);

        assertThat(listView.getFirstVisiblePosition()).isEqualTo(0);
        assertThat(listView.getLastVisiblePosition()).isEqualTo(1);
    }

    @Test
    public void moreItemsThanFillTheViewport_leavesOutTheCellAttachedAtTheEndEdge() {
        final SurfaceListView listView = listView(R.layout.surface_list_view, 10);

        assertThat(listView.getChildCount()).isEqualTo(4);
        assertThat(childStart(listView, 3)).isEqualTo(VIEW_SIZE);
        assertThat(listView.getFirstVisiblePosition()).isEqualTo(0);
        assertThat(listView.getLastVisiblePosition()).isEqualTo(2);
    }

    @Test
    public void onTheFirstLayout_reportsTheSamePairAsThePlatformListView() {
        final SurfaceListView listView = listView(R.layout.surface_list_view, 10);
        final android.widget.ListView platformListView = platformListView(10);

        assertThat(listView.getFirstVisiblePosition())
                .isEqualTo(platformListView.getFirstVisiblePosition());
        assertThat(listView.getLastVisiblePosition())
                .isEqualTo(platformListView.getLastVisiblePosition());
    }

    @Test
    public void aCellOnePixelPastTheStartEdge_matchesThePlatformListView() {
        final SurfaceListView listView = listView(R.layout.surface_list_view, 10);
        final android.widget.ListView platformListView = platformListView(10);

        animateBy(listView, -CELL_SIZE - 1);
        platformListView.scrollListBy(CELL_SIZE + 1);

        assertThat(childStart(listView, FIRST_CHILD)).isEqualTo(-1);
        assertThat(listView.getFirstVisiblePosition()).isEqualTo(1);
        assertThat(listView.getLastVisiblePosition()).isEqualTo(4);
        assertThat(listView.getFirstVisiblePosition())
                .isEqualTo(platformListView.getFirstVisiblePosition());
        assertThat(listView.getLastVisiblePosition())
                .isEqualTo(platformListView.getLastVisiblePosition());
    }

    @Test
    public void aCellWithItsEndOnTheStartEdge_hasNoPixelOnScreenAndIsNotVisible() {
        final SurfaceListView listView = listView(R.layout.surface_list_view, 10);

        animateBy(listView, -CELL_SIZE);

        assertThat(childStart(listView, FIRST_CHILD)).isEqualTo(-CELL_SIZE);
        assertThat(childEnd(listView, FIRST_CHILD)).isEqualTo(0);
        assertThat(listView.getFirstVisiblePosition()).isEqualTo(1);
        assertThat(listView.getLastVisiblePosition()).isEqualTo(3);
    }

    @Test
    public void aCellWithItsEndOnTheStartEdge_isWhereParchmentAndThePlatformListViewDisagree() {
        final SurfaceListView listView = listView(R.layout.surface_list_view, 10);
        final android.widget.ListView platformListView = platformListView(10);

        animateBy(listView, -CELL_SIZE);
        platformListView.scrollListBy(CELL_SIZE);

        assertThat(platformListView.getFirstVisiblePosition()).isEqualTo(0);
        assertThat(listView.getFirstVisiblePosition()).isEqualTo(1);
        assertThat(listView.getLastVisiblePosition())
                .isEqualTo(platformListView.getLastVisiblePosition());
    }

    @Test
    public void aCellWithItsEndOnTheStartEdge_readsTheSameWhicheverWayTheContentArrived() {
        final SurfaceListView forwards = listView(R.layout.surface_list_view, 20);
        final SurfaceListView backwards = listView(R.layout.surface_list_view, 20);

        animateBy(forwards, -CELL_SIZE);
        animateBy(backwards, -2 * CELL_SIZE);
        animateBy(backwards, CELL_SIZE);

        assertThat(childStart(backwards, FIRST_CHILD))
                .isNotEqualTo(childStart(forwards, FIRST_CHILD));
        assertThat(backwards.getFirstVisiblePosition())
                .isEqualTo(forwards.getFirstVisiblePosition());
        assertThat(backwards.getLastVisiblePosition()).isEqualTo(forwards.getLastVisiblePosition());
    }

    @Test
    public void scrolledSoTheFirstCellIsPartlyOffScreen_countsThatCellAsVisible() {
        final SurfaceListView listView = listView(R.layout.surface_list_view, 10);

        animateBy(listView, -255);

        assertThat(childStart(listView, FIRST_CHILD)).isEqualTo(-55);
        assertThat(listView.getFirstVisiblePosition()).isEqualTo(2);
        assertThat(listView.getLastVisiblePosition()).isEqualTo(5);
    }

    @Test
    public void aCellHeldOffScreenForItsSpacingGap_isNotCountedAsVisible() {
        final SurfaceListView listView = listView(R.layout.surface_spaced_list_view, 10);

        animateBy(listView, -110);

        assertThat(listView.getChildCount()).isEqualTo(4);
        assertThat(childEnd(listView, FIRST_CHILD)).isEqualTo(-10);
        assertThat(listView.getFirstVisiblePosition()).isEqualTo(1);
        assertThat(listView.getLastVisiblePosition()).isEqualTo(3);
    }

    @Test
    public void atTheVeryEndOfTheContent_reportsTheLastAdapterPosition() {
        final SurfaceListView listView = listView(R.layout.surface_list_view, 5);

        animateBy(listView, -10000);

        assertThat(listView.getCount()).isEqualTo(5);
        assertThat(listView.getFirstVisiblePosition()).isEqualTo(2);
        assertThat(listView.getLastVisiblePosition()).isEqualTo(4);
    }

    @Test
    public void withPadding_everyCellInsideThePaddingIsVisible() {
        final SurfaceListView listView = listView(R.layout.surface_padded_list_view, 10);

        assertThat(childStart(listView, FIRST_CHILD)).isEqualTo(PADDING);
        assertThat(listView.getFirstVisiblePosition()).isEqualTo(0);
        assertThat(listView.getLastVisiblePosition()).isEqualTo(2);
    }

    @Test
    public void withPadding_onTheFirstLayout_matchesThePlatformListView() {
        final SurfaceListView listView = listView(R.layout.surface_padded_list_view, 10);
        final android.widget.ListView platformListView = paddedPlatformListView(10);

        assertThat(listView.getFirstVisiblePosition())
                .isEqualTo(platformListView.getFirstVisiblePosition());
        assertThat(listView.getLastVisiblePosition())
                .isEqualTo(platformListView.getLastVisiblePosition());
    }

    @Test
    public void withPadding_aCellEndingInsideTheStartPadding_isNotVisible() {
        final SurfaceListView listView = listView(R.layout.surface_padded_list_view, 10);
        final android.widget.ListView platformListView = paddedPlatformListView(10);

        animateBy(listView, -110);
        platformListView.scrollListBy(110);

        assertThat(childEnd(listView, FIRST_CHILD)).isEqualTo(20);
        assertThat(listView.getFirstVisiblePosition()).isEqualTo(1);
        assertThat(listView.getLastVisiblePosition()).isEqualTo(3);
        assertThat(listView.getFirstVisiblePosition())
                .isEqualTo(platformListView.getFirstVisiblePosition());
        assertThat(listView.getLastVisiblePosition())
                .isEqualTo(platformListView.getLastVisiblePosition());
    }

    @Test
    public void aVerticalListView_reportsTheSameVisibleRangeAsAHorizontalOne() {
        final SurfaceListView verticalListView = listView(R.layout.surface_vertical_list_view, 10);
        final SurfaceListView horizontalListView = listView(R.layout.surface_list_view, 10);

        assertThat(verticalListView.getChildAt(FIRST_CHILD).getTop()).isEqualTo(0);
        assertThat(verticalListView.getFirstVisiblePosition())
                .isEqualTo(horizontalListView.getFirstVisiblePosition());
        assertThat(verticalListView.getLastVisiblePosition())
                .isEqualTo(horizontalListView.getLastVisiblePosition());
    }

    @Test
    public void aVerticalListView_scrolledPastItsFirstCell_reportsTheVisibleCells() {
        final SurfaceListView verticalListView = listView(R.layout.surface_vertical_list_view, 10);
        final android.widget.ListView platformListView = platformListView(10);

        animateBy(verticalListView, -CELL_SIZE - 1);
        platformListView.scrollListBy(CELL_SIZE + 1);

        assertThat(verticalListView.getChildAt(FIRST_CHILD).getTop()).isEqualTo(-1);
        assertThat(verticalListView.getFirstVisiblePosition()).isEqualTo(1);
        assertThat(verticalListView.getLastVisiblePosition()).isEqualTo(4);
        assertThat(verticalListView.getFirstVisiblePosition())
                .isEqualTo(platformListView.getFirstVisiblePosition());
        assertThat(verticalListView.getLastVisiblePosition())
                .isEqualTo(platformListView.getLastVisiblePosition());
    }

    @Test
    public void aVerticalListView_measuresItsVisibleRangeInsideItsVerticalPadding() {
        final SurfaceListView verticalListView =
                listView(R.layout.surface_vertical_padded_list_view, 10);

        animateBy(verticalListView, -110);

        assertThat(verticalListView.getChildAt(FIRST_CHILD).getBottom()).isEqualTo(20);
        assertThat(verticalListView.getFirstVisiblePosition()).isEqualTo(1);
        assertThat(verticalListView.getLastVisiblePosition()).isEqualTo(3);
    }

    @Test
    public void aViewportSmallerThanItsPadding_reportsNothingVisible() {
        final SurfaceListView listView = listView(R.layout.surface_fat_padding_list_view, 10);

        assertThat(listView.getChildCount()).isGreaterThan(NO_CHILDREN);
        assertThat(listView.getFirstVisiblePosition()).isEqualTo(0);
        assertThat(listView.getLastVisiblePosition()).isEqualTo(INVALID_POSITION);
    }

    @Test
    public void aViewportSmallerThanItsPadding_reportsTheSamePairAsThePlatformListView() {
        final SurfaceListView listView = listView(R.layout.surface_fat_padding_list_view, 10);
        final android.widget.ListView platformListView = fatPaddedPlatformListView(10);

        assertThat(platformListView.getChildCount()).isEqualTo(NO_CHILDREN);
        assertThat(listView.getFirstVisiblePosition())
                .isEqualTo(platformListView.getFirstVisiblePosition());
        assertThat(listView.getLastVisiblePosition())
                .isEqualTo(platformListView.getLastVisiblePosition());
    }

    @Test
    public void aViewLaidOutLargerThanItWasMeasured_readsItsViewportFromTheLayout() {
        final SurfaceListView listView = inflateListView(R.layout.surface_list_view);
        listView.setAdapter(new ResizableAdapter(mActivity, 10));
        attach(listView);

        final int unspecified = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        listView.forceLayout();
        listView.measure(unspecified, unspecified);
        listView.layout(0, 0, VIEW_SIZE, VIEW_SIZE);

        assertThat(listView.getMeasuredWidth()).isEqualTo(0);
        assertThat(listView.getWidth()).isEqualTo(VIEW_SIZE);
        assertThat(listView.getChildCount()).isGreaterThan(NO_CHILDREN);
        assertThat(listView.getFirstVisiblePosition()).isEqualTo(0);
        assertThat(listView.getLastVisiblePosition()).isEqualTo(2);
    }

    @Test
    public void circularScroll_acrossTheWrapPoint_reportsRealAdapterPositions() {
        final SurfaceListView listView = listView(R.layout.surface_circular_list_view, 4);

        animateBy(listView, -250);

        assertThat(listView.getChildCount()).isEqualTo(4);
        assertThat(listView.getPositionForView(listView.getChildAt(FIRST_CHILD))).isEqualTo(2);
        assertThat(listView.getFirstVisiblePosition()).isEqualTo(2);
        assertThat(listView.getLastVisiblePosition()).isEqualTo(1);
    }

    @Test
    public void circularScroll_neverReportsAPositionOutsideTheAdapter() {
        final SurfaceListView listView = listView(R.layout.surface_circular_list_view, 4);

        for (int step = 0; step < 12; step++) {
            animateBy(listView, -CELL_SIZE - 5);

            assertThat(listView.getFirstVisiblePosition()).isBetween(0, listView.getCount() - 1);
            assertThat(listView.getLastVisiblePosition()).isBetween(0, listView.getCount() - 1);
        }
    }

    @Test
    public void circularScroll_scrolledBackwards_neverReportsAPositionOutsideTheAdapter() {
        final SurfaceListView listView = listView(R.layout.surface_circular_list_view, 4);

        for (int step = 0; step < 12; step++) {
            animateBy(listView, CELL_SIZE + 5);

            assertThat(listView.getFirstVisiblePosition()).isBetween(0, listView.getCount() - 1);
            assertThat(listView.getLastVisiblePosition()).isBetween(0, listView.getCount() - 1);
        }
    }

    @Test
    public void aGridView_reportsThePositionsInsideTheVisibleCellsNotTheChildren() {
        final SurfaceGridView gridView = gridView(12);

        assertThat(gridView.getChildCount()).isEqualTo(8);
        assertThat(gridView.getCount()).isEqualTo(12);
        assertThat(gridView.getFirstVisiblePosition()).isEqualTo(0);
        assertThat(gridView.getLastVisiblePosition()).isEqualTo(5);
    }

    @Test
    public void aGridView_scrolledPastItsFirstCell_reportsTheFirstPositionInTheVisibleCell() {
        final SurfaceGridView gridView = gridView(12);

        animateBy(gridView, -155);

        assertThat(gridView.getFirstVisiblePosition()).isEqualTo(2);
        assertThat(gridView.getLastVisiblePosition()).isEqualTo(9);
    }

    @Test
    public void aGridView_withAPartlyFilledLastCell_reportsTheLastRealAdapterPosition() {
        final SurfaceGridView gridView = gridView(5);

        assertThat(gridView.getCount()).isEqualTo(5);
        assertThat(gridView.getFirstVisiblePosition()).isEqualTo(0);
        assertThat(gridView.getLastVisiblePosition()).isEqualTo(4);
    }

    @Test
    public void aGridView_withASingleItem_reportsThatItem() {
        final SurfaceGridView gridView = gridView(1);

        assertThat(gridView.getFirstVisiblePosition()).isEqualTo(0);
        assertThat(gridView.getLastVisiblePosition()).isEqualTo(0);
    }

    @Test
    public void aGridView_withAnEmptyAdapter_reportsNoVisiblePositions() {
        final SurfaceGridView gridView = gridView(0);

        assertThat(gridView.getCount()).isEqualTo(NO_ITEMS);
        assertThat(gridView.getFirstVisiblePosition()).isEqualTo(0);
        assertThat(gridView.getLastVisiblePosition()).isEqualTo(INVALID_POSITION);
    }

    @Test
    public void aGridPatternView_reportsThePositionsInsideTheVisibleCells() {
        final SurfaceGridPatternView patternView = gridPatternView(12);

        assertThat(patternView.getChildCount()).isEqualTo(4);
        assertThat(childEnd(patternView, 3)).isEqualTo(VIEW_SIZE);
        assertThat(patternView.getCount()).isEqualTo(12);
        assertThat(patternView.getFirstVisiblePosition()).isEqualTo(0);
        assertThat(patternView.getLastVisiblePosition()).isEqualTo(3);
    }

    @Test
    public void aGridPatternView_scrolledPastItsFirstGroup_reportsTheVisibleGroupsPositions() {
        final SurfaceGridPatternView patternView = gridPatternView(12);

        animateBy(patternView, -155);

        assertThat(childStart(patternView, FIRST_CHILD)).isEqualTo(-5);
        assertThat(patternView.getFirstVisiblePosition()).isEqualTo(2);
        assertThat(patternView.getLastVisiblePosition()).isEqualTo(7);
    }

    @Test
    public void aGridPatternView_withASingleItem_reportsThatItem() {
        final SurfaceGridPatternView patternView = gridPatternView(1);

        assertThat(patternView.getCount()).isEqualTo(1);
        assertThat(patternView.getFirstVisiblePosition()).isEqualTo(0);
        assertThat(patternView.getLastVisiblePosition()).isEqualTo(0);
    }

    @Test
    public void aGridPatternView_withAPartlyFilledLastGroup_reportsTheLastRealAdapterPosition() {
        final SurfaceGridPatternView patternView = gridPatternView(3);

        assertThat(patternView.getCount()).isEqualTo(3);
        assertThat(patternView.getFirstVisiblePosition()).isEqualTo(0);
        assertThat(patternView.getLastVisiblePosition()).isEqualTo(2);
    }

    @Test
    public void aGridPatternView_withAnEmptyAdapter_reportsNoVisiblePositions() {
        final SurfaceGridPatternView patternView = gridPatternView(0);

        assertThat(patternView.getCount()).isEqualTo(NO_ITEMS);
        assertThat(patternView.getFirstVisiblePosition()).isEqualTo(0);
        assertThat(patternView.getLastVisiblePosition()).isEqualTo(INVALID_POSITION);
    }

    @Test
    public void aGridPatternView_afterADataSetChange_redrawsAndReportsTheNewPositions() {
        final ResizableAdapter adapter = new ResizableAdapter(mActivity, 12);
        final SurfaceGridPatternView patternView = gridPatternView(adapter);
        animateBy(patternView, -10000);
        final int firstBeforeTheChange = patternView.getFirstVisiblePosition();

        adapter.setCount(4);
        layOut(patternView);

        assertThat(firstBeforeTheChange).isGreaterThan(0);
        assertThat(patternView.getCount()).isEqualTo(4);
        assertThat(patternView.getFirstVisiblePosition()).isEqualTo(0);
        assertThat(patternView.getLastVisiblePosition()).isEqualTo(3);
    }

    @Test
    public void aDataSetChangeThatShrinksTheAdapter_reportsPositionsInsideTheNewCount() {
        final ResizableAdapter adapter = new ResizableAdapter(mActivity, 10);
        final SurfaceListView listView = listView(R.layout.surface_list_view, adapter);
        animateBy(listView, -10000);
        assertThat(listView.getFirstVisiblePosition()).isEqualTo(7);

        adapter.setCount(2);
        layOut(listView);

        assertThat(listView.getCount()).isEqualTo(2);
        assertThat(listView.getFirstVisiblePosition()).isEqualTo(0);
        assertThat(listView.getLastVisiblePosition()).isEqualTo(1);
    }

    @Test
    public void aDataSetChangeThatEmptiesTheAdapter_reportsNoVisiblePositions() {
        final ResizableAdapter adapter = new ResizableAdapter(mActivity, 5);
        final SurfaceListView listView = listView(R.layout.surface_list_view, adapter);

        adapter.setCount(0);
        layOut(listView);

        assertThat(listView.getCount()).isEqualTo(NO_ITEMS);
        assertThat(listView.getChildCount()).isEqualTo(NO_CHILDREN);
        assertThat(listView.getFirstVisiblePosition()).isEqualTo(0);
        assertThat(listView.getLastVisiblePosition()).isEqualTo(INVALID_POSITION);
    }

    @Test
    public void aDataSetChangeThatRefillsTheAdapter_reportsTheNewPositions() {
        final ResizableAdapter adapter = new ResizableAdapter(mActivity, 0);
        final SurfaceListView listView = listView(R.layout.surface_list_view, adapter);
        assertThat(listView.getLastVisiblePosition()).isEqualTo(INVALID_POSITION);

        adapter.setCount(10);
        layOut(listView);

        assertThat(listView.getCount()).isEqualTo(10);
        assertThat(listView.getFirstVisiblePosition()).isEqualTo(0);
        assertThat(listView.getLastVisiblePosition()).isEqualTo(2);
    }

    @Test
    public void aDetachedView_reportsNoVisiblePositions() {
        final SurfaceListView listView = listView(R.layout.surface_list_view, 10);
        assertThat(listView.getLastVisiblePosition()).isEqualTo(2);

        mContent.removeView(listView);

        assertThat(listView.isAttachedToWindow()).isFalse();
        assertThat(listView.getCount()).isEqualTo(10);
        assertThat(listView.getFirstVisiblePosition()).isEqualTo(0);
        assertThat(listView.getLastVisiblePosition()).isEqualTo(INVALID_POSITION);
    }

    @Test
    public void aReAttachedView_reportsItsVisiblePositionsAgain() {
        final SurfaceListView listView = listView(R.layout.surface_list_view, 10);
        final int originalChildCount = listView.getChildCount();
        mContent.removeView(listView);

        attach(listView);
        layOut(listView);

        assertThat(listView.getChildCount()).isEqualTo(originalChildCount);
        assertThat(listView.isAttachedToWindow()).isTrue();
        assertThat(listView.getFirstVisiblePosition()).isEqualTo(0);
        assertThat(listView.getLastVisiblePosition()).isEqualTo(2);
    }

    @Test
    public void setAdapterToNull_removesEveryChildAndUnregistersTheOldAdapter() {
        final ResizableAdapter adapter = new ResizableAdapter(mActivity, 5);
        final SurfaceListView listView = listView(R.layout.surface_list_view, adapter);

        listView.setAdapter(null);
        layOut(listView);

        assertThat(listView.getAdapter()).isNull();
        assertThat(listView.getCount()).isEqualTo(NO_ITEMS);
        assertThat(listView.getChildCount()).isEqualTo(NO_CHILDREN);
        adapter.setCount(2);
        assertThat(listView.isLayoutRequested()).isFalse();
        assertThat(listView.getFirstVisiblePosition()).isEqualTo(0);
        assertThat(listView.getLastVisiblePosition()).isEqualTo(INVALID_POSITION);
    }

    @Test
    public void replacingTheAdapterWithOneThatIsShorterThanTheDrawnCells_drawsOnlyTheNewChildren() {
        final SurfaceListView listView = listView(R.layout.surface_list_view, 20);
        animateBy(listView, -1000);
        assertThat(listView.getFirstVisiblePosition()).isEqualTo(10);

        listView.setAdapter(new ResizableAdapter(mActivity, 3));
        layOut(listView);

        assertThat(listView.getCount()).isEqualTo(3);
        assertThat(listView.getChildCount()).isGreaterThan(NO_CHILDREN);
        assertThat(listView.getFirstVisiblePosition()).isEqualTo(0);
        assertThat(listView.getLastVisiblePosition()).isEqualTo(2);
    }

    @Test
    public void replacingTheAdapterWithOneThatHasOnlySomeOfTheDrawnCells_stopsAtTheCount() {
        final SurfaceListView listView = listView(R.layout.surface_list_view, 20);
        animateBy(listView, -1000);
        assertThat(listView.getFirstVisiblePosition()).isEqualTo(10);
        assertThat(listView.getLastVisiblePosition()).isEqualTo(12);

        listView.setAdapter(new ResizableAdapter(mActivity, 12));
        layOut(listView);

        assertThat(listView.getCount()).isEqualTo(12);
        assertThat(listView.getLastVisiblePosition()).isEqualTo(11);
    }

    @Test
    public void replacingTheAdapterWithAnEquallyLongOneRebindsEveryChild() {
        final SurfaceListView listView = listView(R.layout.surface_list_view, 20);
        animateBy(listView, -1000);
        final View oldChild = listView.getChildAt(0);
        final ResizableAdapter replacement = new ResizableAdapter(mActivity, 20);

        listView.setAdapter(replacement);
        layOut(listView);

        assertThat(listView.getFirstVisiblePosition()).isEqualTo(10);
        assertThat(listView.getPositionForView(oldChild)).isEqualTo(INVALID_POSITION);
        listView.onClick(oldChild);
        assertThat(oldChild.getParent()).isNull();
        for (int index = 0; index < listView.getChildCount(); index++) {
            final View child = listView.getChildAt(index);
            assertThat(child.getTag()).isSameAs(replacement);
        }
    }

    @Test
    public void replacingAnAdapterClampsOrClearsTheSelectedPositionAtOnce() {
        final SurfaceListView listView = listView(R.layout.surface_list_view, 5);
        listView.setSelection(2);
        assertThat(listView.getSelectedItemPosition()).isEqualTo(2);

        listView.setAdapter(new ResizableAdapter(mActivity, 2));
        assertThat(listView.getSelectedItemPosition()).isEqualTo(1);
        assertThat(listView.getSelectedItemId()).isEqualTo(10L);

        final PositionWhenCleared listener = new PositionWhenCleared();
        listView.setOnItemSelectedListener(listener);
        listView.setAdapter(new ResizableAdapter(mActivity, 0));
        assertThat(listener.mPosition).isEqualTo(INVALID_POSITION);
        assertThat(listView.getSelectedItemPosition()).isEqualTo(INVALID_POSITION);
        assertThat(listView.getSelectedItemId())
                .isEqualTo(android.widget.AdapterView.INVALID_ROW_ID);
    }

    @Test
    public void clearingAnAlignedPageKeepsItsFirstItemWhenThePatternIsRebuilt() {
        final ResizableAdapter adapter = new ResizableAdapter(mActivity, 36);
        final SurfaceGridPatternView view = gridPatternView(adapter);
        view.scrollToPosition(16);
        layOut(view);
        assertThat(view.getFirstVisiblePosition()).isEqualTo(16);
        assertThat(childStart(view, 0)).isZero();

        view.clear();
        layOut(view);
        assertThat(view.getFirstVisiblePosition()).isEqualTo(16);
        assertThat(view.getPositionForView(view.getChildAt(0))).isEqualTo(16);
        assertThat(childStart(view, 0)).isZero();
        assertThat(childEnd(view, 0)).isEqualTo(VIEW_SIZE);

        adapter.setCount(0);
        layOut(view);
        assertThat(view.getChildCount()).isZero();
        adapter.setCount(36);
        layOut(view);
        assertThat(view.getFirstVisiblePosition()).isZero();
        assertThat(childStart(view, 0)).isZero();
        assertThat(childEnd(view, 0)).isEqualTo(VIEW_SIZE);
    }

    @Test
    public void clearingALaidOutPatternRebindsEveryChildToTheFallback() {
        final ResizableAdapter adapter = new ResizableAdapter(mActivity, 20);
        final SurfaceGridPatternView view = gridPatternView(adapter);
        final View firstChild = view.getChildAt(0);
        final int oldWidth = firstChild.getWidth();

        view.clear();
        assertThat(view.isLayoutRequested()).isTrue();
        layOut(view);

        final int fallbackWidth = view.getChildAt(0).getWidth();
        assertThat(fallbackWidth).isNotEqualTo(oldWidth);
        for (int index = 0; index < view.getChildCount(); index++) {
            final View child = view.getChildAt(index);
            assertThat(view.getPositionForView(child)).isEqualTo(index);
        }
    }

    @Test
    public void aDataSetChangeAfterAReAttach_reachesTheLayoutEngine() {
        final ResizableAdapter adapter = new ResizableAdapter(mActivity, 10);
        final SurfaceListView listView = listView(R.layout.surface_list_view, adapter);
        mContent.removeView(listView);
        attach(listView);
        layOut(listView);

        adapter.setCount(2);
        layOut(listView);

        assertThat(listView.getCount()).isEqualTo(2);
        assertThat(listView.getFirstVisiblePosition()).isEqualTo(0);
        assertThat(listView.getLastVisiblePosition()).isEqualTo(1);
    }

    @Test
    public void aDataSetChangeThatEmptiesTheAdapterAfterAReAttach_reachesTheLayoutEngine() {
        final ResizableAdapter adapter = new ResizableAdapter(mActivity, 10);
        final SurfaceListView listView = listView(R.layout.surface_list_view, adapter);
        mContent.removeView(listView);
        attach(listView);
        layOut(listView);

        adapter.setCount(0);
        layOut(listView);

        assertThat(listView.getCount()).isEqualTo(NO_ITEMS);
        assertThat(listView.getChildCount()).isEqualTo(NO_CHILDREN);
        assertThat(listView.getFirstVisiblePosition()).isEqualTo(0);
        assertThat(listView.getLastVisiblePosition()).isEqualTo(INVALID_POSITION);
    }

    @Test
    public void aDetachedView_reportsNothingVisible_whereAPlatformListViewKeepsItsChildren() {
        final SurfaceListView listView = listView(R.layout.surface_list_view, 10);
        final android.widget.ListView platformListView = platformListView(10);

        mContent.removeView(listView);
        mContent.removeView(platformListView);

        assertThat(listView.getChildCount()).isEqualTo(NO_CHILDREN);
        assertThat(listView.getFirstVisiblePosition()).isEqualTo(0);
        assertThat(listView.getLastVisiblePosition()).isEqualTo(INVALID_POSITION);
        assertThat(platformListView.getLastVisiblePosition()).isEqualTo(2);
    }

    @Test
    public void setSelection_doesNotChangeWhatIsReportedAsVisible() {
        final SurfaceListView listView = listView(R.layout.surface_list_view, 10);

        listView.setSelection(1);
        layOut(listView);

        assertThat(listView.getSelectedItemPosition()).isEqualTo(1);
        assertThat(listView.getFirstVisiblePosition()).isEqualTo(0);
        assertThat(listView.getLastVisiblePosition()).isEqualTo(2);
    }

    private SurfaceListView inflateListView(final int layoutId) {
        return (SurfaceListView) View.inflate(mActivity, layoutId, null);
    }

    private void attach(final View view) {
        mContent.addView(view, new FrameLayout.LayoutParams(VIEW_SIZE, VIEW_SIZE));
    }

    private SurfaceListView listView(final int layoutId, final int count) {
        return listView(layoutId, new ResizableAdapter(mActivity, count));
    }

    private SurfaceListView listView(final int layoutId, final ResizableAdapter adapter) {
        final SurfaceListView listView = inflateListView(layoutId);
        listView.setAdapter(adapter);
        attach(listView);
        layOut(listView);
        return listView;
    }

    private android.widget.ListView platformListView(final int count) {
        return platformListView(new ResizableAdapter(mActivity, count));
    }

    private android.widget.ListView platformListView(final ResizableAdapter adapter) {
        final android.widget.ListView platformListView = new android.widget.ListView(mActivity);
        platformListView.setDividerHeight(0);
        platformListView.setAdapter(adapter);
        attach(platformListView);
        layOut(platformListView);
        return platformListView;
    }

    private android.widget.ListView paddedPlatformListView(final int count) {
        final android.widget.ListView platformListView = new android.widget.ListView(mActivity);
        platformListView.setDividerHeight(0);
        platformListView.setPadding(0, PADDING, 0, PADDING);
        platformListView.setAdapter(new ResizableAdapter(mActivity, count));
        attach(platformListView);
        layOut(platformListView);
        return platformListView;
    }

    private android.widget.ListView fatPaddedPlatformListView(final int count) {
        final android.widget.ListView platformListView = new android.widget.ListView(mActivity);
        platformListView.setDividerHeight(0);
        platformListView.setPadding(0, 200, 0, 200);
        platformListView.setAdapter(new ResizableAdapter(mActivity, count));
        attach(platformListView);
        layOut(platformListView);
        return platformListView;
    }

    private SurfaceGridView gridView(final int count) {
        final SurfaceGridView gridView =
                (SurfaceGridView) View.inflate(mActivity, R.layout.surface_grid_view, null);
        gridView.setAdapter(new ResizableAdapter(mActivity, count));
        attach(gridView);
        layOut(gridView);
        return gridView;
    }

    private SurfaceGridPatternView gridPatternView(final int count) {
        return gridPatternView(new ResizableAdapter(mActivity, count));
    }

    private SurfaceGridPatternView gridPatternView(final ResizableAdapter adapter) {
        final SurfaceGridPatternView patternView =
                (SurfaceGridPatternView)
                        View.inflate(mActivity, R.layout.surface_grid_pattern_view, null);
        final List<GridPatternItemDefinition> itemDefinitions =
                new ArrayList<GridPatternItemDefinition>();
        itemDefinitions.add(new GridPatternItemDefinition(0, 0, 1, 1));
        itemDefinitions.add(new GridPatternItemDefinition(1, 0, 1, 1));
        patternView.addGridPatternGroupDefinition(itemDefinitions);
        patternView.setAdapter(adapter);
        attach(patternView);
        layOut(patternView);
        return patternView;
    }

    private static int childStart(final ViewGroup viewGroup, final int index) {
        return viewGroup.getChildAt(index).getLeft();
    }

    private static int childEnd(final ViewGroup viewGroup, final int index) {
        return viewGroup.getChildAt(index).getRight();
    }

    private static void animateBy(final SurfaceView view, final int distance) {
        view.getGestureListener().setAnimateToDistance(distance);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static void layOut(final View view) {
        final int measureSpec =
                View.MeasureSpec.makeMeasureSpec(VIEW_SIZE, View.MeasureSpec.EXACTLY);
        view.forceLayout();
        view.measure(measureSpec, measureSpec);
        view.layout(0, 0, VIEW_SIZE, VIEW_SIZE);
    }

    private interface SurfaceView {
        ChildTouchGestureListener getGestureListener();
    }

    public static final class SurfaceListView extends ListView<BaseAdapter> implements SurfaceView {
        private ChildTouchGestureListener mGestureListener;

        public SurfaceListView(final Context context, final AttributeSet attributeSet) {
            super(context, attributeSet);
        }

        @Override
        public ChildTouchGestureListener getGestureListener() {
            return mGestureListener;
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
            return initializer;
        }
    }

    public static final class SurfaceGridView extends GridView<BaseAdapter> implements SurfaceView {
        private ChildTouchGestureListener mGestureListener;

        public SurfaceGridView(final Context context, final AttributeSet attributeSet) {
            super(context, attributeSet);
        }

        @Override
        public ChildTouchGestureListener getGestureListener() {
            return mGestureListener;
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
            return initializer;
        }
    }

    public static final class SurfaceGridPatternView extends GridPatternView<BaseAdapter>
            implements SurfaceView {
        private ChildTouchGestureListener mGestureListener;

        public SurfaceGridPatternView(final Context context, final AttributeSet attributeSet) {
            super(context, attributeSet);
        }

        @Override
        public ChildTouchGestureListener getGestureListener() {
            return mGestureListener;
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
            return initializer;
        }
    }

    private static final class PositionWhenCleared
            implements android.widget.AdapterView.OnItemSelectedListener {
        private int mPosition = Integer.MAX_VALUE;

        @Override
        public void onItemSelected(
                final android.widget.AdapterView<?> parent,
                final View child,
                final int position,
                final long id) {}

        @Override
        public void onNothingSelected(final android.widget.AdapterView<?> parent) {
            mPosition = parent.getSelectedItemPosition();
        }
    }

    private static final class ResizableAdapter extends BaseAdapter {
        private final Context mContext;
        private int mCount;

        private ResizableAdapter(final Context context, final int count) {
            mContext = context;
            mCount = count;
        }

        private void setCount(final int count) {
            mCount = count;
            notifyDataSetChanged();
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return "item" + position;
        }

        @Override
        public long getItemId(final int position) {
            if (position < 0 || position >= mCount) {
                throw new IndexOutOfBoundsException("No adapter item at " + position);
            }
            return position * 10L;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View view = viewToFill(convertView);
            view.setTag(this);
            return view;
        }

        private View viewToFill(final View convertView) {
            if (convertView != null) return convertView;
            final FrameLayout view = new FrameLayout(mContext);
            view.setLayoutParams(new ViewGroup.LayoutParams(CELL_SIZE, CELL_SIZE));
            return view;
        }
    }
}
