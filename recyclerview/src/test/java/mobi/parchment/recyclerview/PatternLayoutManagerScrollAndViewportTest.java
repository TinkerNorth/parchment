// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview;

import static mobi.parchment.recyclerview.PatternLayoutTestFixture.Receipt;
import static mobi.parchment.recyclerview.PatternLayoutTestFixture.Viewports;
import static mobi.parchment.recyclerview.PatternLayoutTestFixture.single;
import static org.assertj.core.api.Assertions.assertThat;

import android.content.pm.ApplicationInfo;
import android.view.View;
import android.widget.FrameLayout;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import mobi.parchment.widget.adapterview.OnViewportChangedListener;
import mobi.parchment.widget.adapterview.ScrollCompletion;
import mobi.parchment.widget.adapterview.ScrollItemState;
import mobi.parchment.widget.adapterview.ScrollState;
import mobi.parchment.widget.adapterview.ViewportState;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
import mobi.parchment.widget.adapterview.gridpatternview.PatternSnapHelper;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowLooper;

@RunWith(RobolectricTestRunner.class)
public final class PatternLayoutManagerScrollAndViewportTest {
    private final PatternLayoutTestFixture mF = new PatternLayoutTestFixture();

    @Test
    public void aLiveHorizontalDirectionChangeInterruptsAnOldRequestAndAllowsANewArrival() {
        mF.mActivity.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        mF.mRows.mCount = 80;
        mF.mLayout = single(false);
        mF.mLayout.setUseLogicalDirection(true);
        mF.mView.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        mF.mount(false);
        final List<String> receipts = new ArrayList<>();
        mF.requestCompletion(48, receipts, "initial");
        mF.mView.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        mF.mView.requestLayout();
        mF.layout(false);
        mF.requestCompletion(35, receipts, "rtl");
        ShadowLooper.idleMainLooper(6, TimeUnit.SECONDS);
        assertThat(mF.mLayout.findViewByPosition(35)).isNotNull();
        assertThat(receipts).containsExactly("initial INTERRUPTED", "rtl COMPLETED");
    }

    @Test
    public void reversingInterruptsOneRequestAndReportsARealArrivalInTheNewOrder() {
        mF.mRows.mCount = 80;
        mF.setup(true);
        final List<String> receipts = new ArrayList<>();
        mF.requestCompletion(48, receipts, "initial");
        mF.mLayout.setReverseLayout(true);
        mF.layout(true);
        mF.requestCompletion(35, receipts, "reversed");
        ShadowLooper.idleMainLooper(6, TimeUnit.SECONDS);
        assertThat(mF.mLayout.findViewByPosition(35)).isNotNull();
        assertThat(receipts).containsExactly("initial INTERRUPTED", "reversed COMPLETED");
    }

    @Test
    public void aSuppressedRecyclerViewDeclinesRequestsUntilScrollingResumes() {
        mF.mRows.mCount = 80;
        mF.setup(true);
        final List<String> receipts = new ArrayList<>();
        mF.mView.suppressLayout(true);
        assertThat(mF.mLayout.smoothScrollToPosition(18, new Receipt(receipts, "suppressed")))
                .isFalse();
        assertThat(mF.mLayout.smoothScrollToPosition(18, null)).isFalse();
        mF.mView.suppressLayout(false);
        mF.requestCompletion(24, receipts, "resumed");
        ShadowLooper.idleMainLooper(6, TimeUnit.SECONDS);
        assertThat(receipts).containsExactly("resumed COMPLETED");
        assertThat(mF.mLayout.findViewByPosition(24)).isNotNull();
    }

    @Test
    public void twoRecyclerRequestsDeliverIndependentReplacementAndArrival() {
        mF.mRows.mCount = 80;
        mF.setup(true);
        final List<String> receipts = new ArrayList<>();
        mF.requestCompletion(56, receipts, "old");
        mF.requestCompletion(18, receipts, "new");
        ShadowLooper.idleMainLooper(6, TimeUnit.SECONDS);
        assertThat(receipts).containsExactly("old REPLACED", "new COMPLETED");
        assertThat(mF.mLayout.findViewByPosition(18)).isNotNull();
    }

    @Test
    public void stoppingBeforeTheFirstRecyclerFrameAndRemovingTheNextTargetHaveDistinctOutcomes() {
        mF.mRows.mCount = 80;
        mF.setup(false);
        final List<String> receipts = new ArrayList<>();
        mF.requestCompletion(46, receipts, "stopped");
        mF.mView.stopScroll();
        mF.requestCompletion(39, receipts, "removed");
        mF.mRows.mCount--;
        mF.mRows.notifyItemRemoved(39);
        ShadowLooper.idleMainLooper(6, TimeUnit.SECONDS);
        assertThat(receipts).containsExactly("stopped INTERRUPTED", "removed TARGET_REMOVED");
    }

    @Test
    public void aStopBetweenAnEditAndTheNextRecyclerFrameCannotRestartTheRequest() {
        mF.mRows.mCount = 70;
        mF.setup(true);
        final List<String> receipts = new ArrayList<>();
        mF.requestCompletion(15, receipts, "stopped");
        mF.mRows.mCount++;
        mF.mRows.notifyItemInserted(0);
        mF.mView.stopScroll();
        ShadowLooper.idleMainLooper(4, TimeUnit.SECONDS);
        assertThat(receipts).containsExactly("stopped INTERRUPTED");
        assertThat(mF.mLayout.findViewByPosition(16)).isNull();
    }

    @Test
    public void aRecyclerRequestFollowsItsMovedItemAndAReplacementCanStartFromItsObserver() {
        mF.mRows.mCount = 70;
        mF.setup(false);
        final List<String> receipts = new ArrayList<>();
        assertThat(mF.mLayout.smoothScrollToPosition(16, new RestartScroll(mF.mLayout, receipts)))
                .isTrue();
        mF.requestCompletion(33, receipts, "second");
        ShadowLooper.idleMainLooper(6, TimeUnit.SECONDS);
        assertThat(receipts)
                .containsExactly("first REPLACED", "second REPLACED", "third COMPLETED");
        mF.requestCompletion(34, receipts, "moved");
        mF.mRows.notifyItemMoved(34, 48);
        ShadowLooper.idleMainLooper(6, TimeUnit.SECONDS);
        assertThat(receipts).endsWith("moved COMPLETED");
        assertThat(mF.mLayout.findViewByPosition(48)).isNotNull();
    }

    @Test
    public void reversedViewportReportsSignedTravelAndPhysicalEdgesOnBothAxes() {
        for (final boolean vertical : new boolean[] {true, false}) {
            mF.mRows.mCount = 10;
            mF.mLayout = single(vertical);
            mF.mLayout.setReverseLayout(true);
            mF.mount(vertical);
            final ViewportState initial = mF.mLayout.getViewportState();
            assertThat(initial.getFirstVisibleEdgePixels()).isEqualTo(100);
            mF.mView.scrollBy(vertical ? 0 : -51, vertical ? -51 : 0);
            final ViewportState moved = mF.mLayout.getViewportState();
            assertThat(moved.getFirstVisiblePosition()).isZero();
            assertThat(moved.getFirstVisibleEdgePixels()).isEqualTo(151);
            assertThat(mF.mLayout.getScrollOffsetPixels()).isEqualTo(-51);
            assertThat(moved.getScrollOffsetPixels()).isEqualTo(mF.mLayout.getScrollOffsetPixels());
            assertThat(initial.getScrollOffsetPixels()).isZero();
        }
    }

    @Test
    public void independentViewportSnapshotsFollowPatternMotionAndPaddedResizesOnBothAxes() {
        for (final boolean vertical : new boolean[] {true, false}) {
            mF.mRows.mCount = 100;
            mF.setup(vertical);
            final Viewports first = new Viewports();
            final Viewports second = new Viewports();
            mF.mLayout.addOnViewportChangedListener(first);
            mF.mLayout.addOnViewportChangedListener(second);
            ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
            final ViewportState initial = first.latest();
            assertThat(initial.getItemCount()).isEqualTo(100);
            assertThat(initial.isVertical()).isEqualTo(vertical);
            assertThat(initial.getWidthPixels()).isEqualTo(mF.mView.getWidth() - 12);
            final int calls = first.mValues.size();
            mF.mLayout.removeOnViewportChangedListener(first);
            mF.mView.scrollBy(vertical ? 0 : 32, vertical ? 32 : 0);
            ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
            assertThat(second.latest().getScrollOffsetPixels()).isEqualTo(32);
            assertThat(initial.getScrollOffsetPixels()).isZero();
            assertThat(first.mValues).hasSize(calls);
            mF.mView.setPadding(16, 3, 7, 9);
            ShadowLooper.idleMainLooper(64, TimeUnit.MILLISECONDS);
            assertThat(second.latest().getWidthPixels()).isEqualTo(mF.mView.getWidth() - 23);
            mF.mLayout.removeOnViewportChangedListener(second);
        }
    }

    @Test
    public void movingTheManagerReportsTheNewHostEvenWhenItsCommittedViewportMatches() {
        mF.mRows.mCount = 100;
        mF.setup(true);
        final Viewports reader = new Viewports();
        mF.mLayout.addOnViewportChangedListener(reader);
        ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
        final ViewportState before = reader.latest();
        assertThat(reader.mHosts).containsOnly(mF.mView);
        assertThat(before.getItemCount()).isEqualTo(100);

        final RecyclerView replacement = new RecyclerView(mF.mActivity);
        moveManagerTo(replacement);
        ShadowLooper.idleMainLooper(64, TimeUnit.MILLISECONDS);
        assertThat(reader.latest()).isEqualTo(before);
        assertThat(reader.mHosts.get(reader.mHosts.size() - 1)).isSameAs(replacement);
    }

    @Test
    public void movingTheManagerInsideACallbackSendsRemainingObserversOnlyTheNewHost() {
        mF.mRows.mCount = 100;
        mF.setup(true);
        final RecyclerView replacement = new RecyclerView(mF.mActivity);
        final Viewports reader = new Viewports();
        mF.mLayout.addOnViewportChangedListener(new MoveManager(this, replacement));
        mF.mLayout.addOnViewportChangedListener(reader);
        ShadowLooper.idleMainLooper(64, TimeUnit.MILLISECONDS);

        assertThat(reader.mHosts).doesNotContain(mF.mView);
        assertThat(reader.mHosts).contains(replacement);
        assertThat(reader.latest().getItemCount()).isEqualTo(100);
    }

    @Test
    public void attachedSnapHelperTracksRealFlingsWithoutRecordingQueriesAsActions() {
        mF.mRows.mCount = 45;
        mF.setup(true);
        mF.mView.setLayoutParams(new FrameLayout.LayoutParams(112, 212));
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        final PatternSnapHelper snap = new PatternSnapHelper();
        assertThat(snap.getScrollItemState()).isEqualTo(ScrollItemState.EMPTY);
        snap.attachToRecyclerView(mF.mView);
        final ScrollItemState rest = snap.getScrollItemState();
        assertThat(rest.getCurrentPosition()).isZero();
        assertThat(rest.getSettledPosition()).isZero();
        final int forecast = snap.findTargetSnapPosition(mF.mLayout, 0, 1200);
        assertThat(forecast).isEqualTo(2);
        assertThat(snap.getScrollItemState()).isEqualTo(rest);
        assertThat(mF.mView.fling(0, 1200)).isTrue();
        final ScrollItemState moving = snap.getScrollItemState();
        assertThat(moving.getScrollState()).isEqualTo(ScrollState.settling);
        assertThat(moving.getTargetPosition()).isEqualTo(forecast);
        assertThat(moving.getSettledPosition()).isZero();
        ShadowLooper.idleMainLooper(3, TimeUnit.SECONDS);
        assertThat(snap.getScrollItemState().getSettledPosition())
                .as(
                        "actual snap position %s at %s, offset %s, motion %s",
                        mF.mLayout.getPosition(snap.findSnapView(mF.mLayout)),
                        mF.mView.getHeight(),
                        mF.mView.computeVerticalScrollOffset(),
                        mF.mView.getScrollState())
                .isEqualTo(forecast);
        assertThat(rest.getCurrentPosition()).isZero();
        snap.attachToRecyclerView(null);
        assertThat(snap.getScrollItemState()).isEqualTo(ScrollItemState.EMPTY);
    }

    @Test
    public void horizontalSnapHelperReadsReplacedSmoothTargetsAndImmediateStops() {
        mF.mRows.mCount = 45;
        mF.setup(false);
        final PatternSnapHelper snap = new PatternSnapHelper();
        snap.attachToRecyclerView(mF.mView);
        mF.mView.smoothScrollToPosition(29);
        assertThat(snap.getScrollItemState().getTargetPosition()).isEqualTo(29);
        mF.mView.smoothScrollToPosition(11);
        assertThat(snap.getScrollItemState().getTargetPosition()).isEqualTo(11);
        mF.mView.stopScroll();
        final ScrollItemState stopped = snap.getScrollItemState();
        assertThat(stopped.getScrollState()).isEqualTo(ScrollState.idle);
        assertThat(stopped.getSettledPosition()).isEqualTo(stopped.getCurrentPosition());
        assertThat(stopped.getTargetPosition()).isEqualTo(stopped.getCurrentPosition());
        mF.mRows.mCount = 0;
        mF.mRows.notifyDataSetChanged();
        mF.layout(false);
        assertThat(snap.getScrollItemState()).isEqualTo(ScrollItemState.EMPTY);
    }

    @Test
    public void verticalGroupsSnapOncePerGroupAndRespectTheScrollEdges() {
        mF.setup(true);
        mF.assertBounds(0, 5, 3, 53, 51);
        mF.assertBounds(1, 57, 3, 105, 51);
        final PatternSnapHelper snap = new PatternSnapHelper();
        snap.attachToRecyclerView(mF.mView);
        mF.mView.scrollBy(0, 34);
        final View nearest = snap.findSnapView(mF.mLayout);
        assertThat(mF.mLayout.getPosition(nearest)).isEqualTo(2);
        assertThat(snap.calculateDistanceToFinalSnap(mF.mLayout, nearest)).containsExactly(0, 18);
        assertThat(snap.findTargetSnapPosition(mF.mLayout, 0, 900)).isEqualTo(2);
        assertThat(snap.findTargetSnapPosition(mF.mLayout, 0, -900)).isZero();
        mF.mView.scrollBy(0, Integer.MAX_VALUE);
        final View end = snap.findSnapView(mF.mLayout);
        assertThat(snap.calculateDistanceToFinalSnap(mF.mLayout, end)).containsExactly(0, 0);
        assertThat(mF.mView.canScrollVertically(1)).isFalse();
        mF.mView.scrollBy(0, Integer.MIN_VALUE);
        assertThat(mF.mView.canScrollVertically(-1)).isFalse();
    }

    private void moveManagerTo(final RecyclerView replacement) {
        mF.mView.setLayoutManager(null);
        mF.mActivity.setContentView(replacement);
        replacement.setPadding(5, 3, 7, 9);
        replacement.setItemAnimator(null);
        replacement.setLayoutManager(mF.mLayout);
        replacement.setAdapter(mF.mRows);
    }

    private static final class RestartScroll implements ScrollCompletion {
        private final PatternLayoutManager mLayout;
        private final List<String> mReceipts;

        RestartScroll(final PatternLayoutManager layout, final List<String> receipts) {
            mLayout = layout;
            mReceipts = receipts;
        }

        @Override
        public void onFinished(final Outcome outcome) {
            mReceipts.add("first " + outcome.name());
            mLayout.smoothScrollToPosition(42, new Receipt(mReceipts, "third"));
        }
    }

    private static final class MoveManager implements OnViewportChangedListener {
        private final PatternLayoutManagerScrollAndViewportTest mSuite;
        private final RecyclerView mReplacement;

        MoveManager(
                final PatternLayoutManagerScrollAndViewportTest suite,
                final RecyclerView replacement) {
            mSuite = suite;
            mReplacement = replacement;
        }

        @Override
        public void onViewportChanged(final View host, final ViewportState value) {
            mSuite.mF.mLayout.removeOnViewportChangedListener(this);
            mSuite.moveManagerTo(mReplacement);
        }
    }
}
