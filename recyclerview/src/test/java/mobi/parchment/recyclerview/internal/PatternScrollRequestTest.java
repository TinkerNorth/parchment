// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.graphics.PointF;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import androidx.recyclerview.widget.LinearSmoothScroller;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import mobi.parchment.widget.adapterview.ScrollCompletion;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class PatternScrollRequestTest {

    @Test
    public void adapterMutationsShiftRemoveAndIgnoreTargetPositionsAccurately() {
        final Harness h = new Harness(true, 20);
        final PatternScrollRequest req = h.startRequest(10);

        // Insert after target leaves position unchanged; insert at/before shifts forward.
        req.onItemRangeInserted(12, 3);
        assertThat(h.mLastScroller.getTargetPosition()).isEqualTo(10);
        req.onItemRangeInserted(4, 2);
        assertThat(h.mLastScroller.getTargetPosition()).isEqualTo(12);

        // Remove after target leaves position unchanged; remove before shifts backward.
        req.onItemRangeRemoved(15, 2);
        assertThat(h.mLastScroller.getTargetPosition()).isEqualTo(12);
        req.onItemRangeRemoved(2, 3);
        assertThat(h.mLastScroller.getTargetPosition()).isEqualTo(9);

        // Move branches:
        // 1) range moved entirely after target (from=12, to=15, count=2): target stays 9.
        req.onItemRangeMoved(12, 15, 2);
        assertThat(h.mLastScroller.getTargetPosition()).isEqualTo(9);
        // 2) range moved from after target to before target (from=12, to=3, count=2): 9 -> 11.
        req.onItemRangeMoved(12, 3, 2);
        assertThat(h.mLastScroller.getTargetPosition()).isEqualTo(11);
        // 3) range moved from before target to after target (from=1, to=15, count=2): 11 -> 9.
        req.onItemRangeMoved(1, 15, 2);
        assertThat(h.mLastScroller.getTargetPosition()).isEqualTo(9);
        // 4) range moved from before target to still before target (from=1, to=4, count=2): 9 -> 9.
        req.onItemRangeMoved(1, 4, 2);
        assertThat(h.mLastScroller.getTargetPosition()).isEqualTo(9);
        // 5) range containing target moved (from=8, to=14, count=3): 9 -> 15.
        req.onItemRangeMoved(8, 14, 3);
        assertThat(h.mLastScroller.getTargetPosition()).isEqualTo(15);

        // onChanged with target still in bounds retargets; out of bounds removes target.
        h.mAdapter.mCount = 20;
        req.onChanged();
        assertThat(h.mLastScroller.getTargetPosition()).isEqualTo(15);

        h.mAdapter.mCount = 10;
        req.onChanged();
        assertThat(h.mOutcomes).containsExactly(ScrollCompletion.Outcome.TARGET_REMOVED);

        // Calling retarget/finish after terminal outcome is a safe no-op.
        req.onItemRangeInserted(0, 1);
        req.finish(ScrollCompletion.Outcome.INTERRUPTED);
        assertThat(h.mOutcomes).containsExactly(ScrollCompletion.Outcome.TARGET_REMOVED);
    }

    @Test
    public void removeContainingTargetAndOwnsChecksReportExpectedOutcomes() {
        final Harness h = new Harness(true, 20);
        final PatternScrollRequest req = h.startRequest(5);
        final RecyclerView.SmoothScroller active = h.mLastScroller;
        assertThat(req.owns(active)).isTrue();
        assertThat(req.owns(new LinearSmoothScroller(h.mActivity))).isFalse();

        // Removing a range containing position 5 completes with TARGET_REMOVED.
        req.onItemRangeRemoved(4, 3);
        assertThat(h.mOutcomes).containsExactly(ScrollCompletion.Outcome.TARGET_REMOVED);
    }

    @Test
    public void settleChecksDestinationSnapHelperBoundsAndMatchOutcomes() {
        // 1) Destination differs without snap helper -> INTERRUPTED.
        final Harness noSnap = new Harness(true, 20);
        noSnap.mHasSnapHelper = false;
        noSnap.mCurrentOffset = 200L;
        noSnap.mLayout.mChildOffset = -60;
        noSnap.relayout();
        noSnap.mDeferStateChanged = true;
        noSnap.mScrollStateOverride = RecyclerView.SCROLL_STATE_SETTLING;
        final PatternScrollRequest req1 = noSnap.startRequest(0);
        noSnap.pumpSteps(2);
        assertThat(noSnap.mOutcomes).isEmpty();
        noSnap.mScrollStateOverride = null;
        noSnap.mCurrentOffset = 999L;
        req1.stateChanged(RecyclerView.SCROLL_STATE_IDLE);
        assertThat(noSnap.mOutcomes).containsExactly(ScrollCompletion.Outcome.INTERRUPTED);

        // 2) Destination differs with snap helper and current matches snapped offset -> COMPLETED.
        final Harness snapMatch = new Harness(true, 20);
        snapMatch.mHasSnapHelper = true;
        snapMatch.mSnapDistance = 0L;
        snapMatch.mDeferStateChanged = true;
        snapMatch.mScrollStateOverride = RecyclerView.SCROLL_STATE_SETTLING;
        final PatternScrollRequest req2 = snapMatch.startRequest(0);
        snapMatch.pumpSteps(2);
        snapMatch.mScrollStateOverride = null;
        snapMatch.mCurrentOffset = 500L;
        snapMatch.mSnapDistance = 0L;
        req2.stateChanged(RecyclerView.SCROLL_STATE_IDLE);
        assertThat(snapMatch.mOutcomes).containsExactly(ScrollCompletion.Outcome.COMPLETED);

        // 3) Destination differs with snap helper and snapDistance disagrees -> INTERRUPTED.
        final Harness snapMiss = new Harness(true, 20);
        snapMiss.mHasSnapHelper = true;
        snapMiss.mSnapDistance = 0L;
        snapMiss.mDeferStateChanged = true;
        snapMiss.mScrollStateOverride = RecyclerView.SCROLL_STATE_SETTLING;
        final PatternScrollRequest req3 = snapMiss.startRequest(0);
        snapMiss.pumpSteps(2);
        snapMiss.mScrollStateOverride = null;
        snapMiss.mCurrentOffset = 500L;
        snapMiss.mSnapDistance = 80L;
        req3.stateChanged(RecyclerView.SCROLL_STATE_IDLE);
        assertThat(snapMiss.mOutcomes).containsExactly(ScrollCompletion.Outcome.INTERRUPTED);

        // 4) Destination differs with snap helper and out-of-bounds target -> INTERRUPTED.
        final Harness outOfBounds = new Harness(true, 20);
        outOfBounds.mHasSnapHelper = true;
        outOfBounds.mSnapDistance = 0L;
        outOfBounds.mDeferStateChanged = true;
        outOfBounds.mScrollStateOverride = RecyclerView.SCROLL_STATE_SETTLING;
        final PatternScrollRequest req4 = outOfBounds.startRequest(0);
        outOfBounds.pumpSteps(2);
        outOfBounds.mScrollStateOverride = null;
        outOfBounds.mCurrentOffset = 500L;
        outOfBounds.mLayout.mItemCountOverride = 0;
        req4.stateChanged(RecyclerView.SCROLL_STATE_IDLE);
        assertThat(outOfBounds.mOutcomes).containsExactly(ScrollCompletion.Outcome.INTERRUPTED);
    }

    @Test
    public void horizontalSnapAndZeroTimeTargetFoundCoverOrientationAndIdleBranches() {
        // Horizontal snap with positive deceleration time completes at snapped destination.
        final Harness horizSnap = new Harness(false, 20);
        horizSnap.mHasSnapHelper = true;
        horizSnap.mSnapDistance = 120L;
        horizSnap.startRequest(0);
        horizSnap.runUntilFinished();
        assertThat(horizSnap.mOutcomes).containsExactly(ScrollCompletion.Outcome.COMPLETED);

        // Vertical snap with positive deceleration time completes at snapped destination.
        final Harness vertSnap = new Harness(true, 20);
        vertSnap.mHasSnapHelper = true;
        vertSnap.mSnapDistance = 120L;
        vertSnap.startRequest(0);
        vertSnap.runUntilFinished();
        assertThat(vertSnap.mOutcomes).containsExactly(ScrollCompletion.Outcome.COMPLETED);

        // Zero snap delta when host is IDLE settles immediately without scheduling a 1ms tick.
        final Harness zeroIdle = new Harness(false, 20);
        zeroIdle.mHasSnapHelper = true;
        zeroIdle.mSnapDistance = 0L;
        zeroIdle.mScrollStateOverride = RecyclerView.SCROLL_STATE_IDLE;
        zeroIdle.startRequest(0);
        zeroIdle.pumpSteps(4);
        assertThat(zeroIdle.mOutcomes).containsExactly(ScrollCompletion.Outcome.COMPLETED);

        // Non-snap horizontal path exercises calculateDxToMakeVisible.
        final Harness horizFree = new Harness(false, 20);
        horizFree.mHasSnapHelper = false;
        horizFree.mLayout.mChildOffset = -40;
        horizFree.relayout();
        horizFree.startRequest(0);
        horizFree.runUntilFinished();
        assertThat(horizFree.mOutcomes).containsExactly(ScrollCompletion.Outcome.COMPLETED);
    }

    @Test
    public void interimTargetFallbackDraggingAndStaleScrollerStopBehaveCorrectly() {
        // Null scroll vector falls back to LinearSmoothScroller (jump + stop -> INTERRUPTED).
        final Harness fallback = new Harness(true, 20);
        fallback.mLayout.mNullScrollVector = true;
        final PatternScrollRequest req1 = fallback.startRequest(15);
        // Idle while not yet found must not settle prematurely.
        req1.stateChanged(RecyclerView.SCROLL_STATE_IDLE);
        assertThat(fallback.mOutcomes).isEmpty();
        fallback.pumpSteps(6);
        assertThat(fallback.mOutcomes).containsExactly(ScrollCompletion.Outcome.INTERRUPTED);

        // Zero remaining distance with valid vector also hits fallback branch.
        final Harness zeroDist = new Harness(true, 20);
        zeroDist.mDistanceToTile = 0L;
        final PatternScrollRequest req2 = zeroDist.startRequest(15);
        zeroDist.pumpSteps(2);
        req2.stateChanged(RecyclerView.SCROLL_STATE_DRAGGING);
        assertThat(zeroDist.mOutcomes).containsExactly(ScrollCompletion.Outcome.INTERRUPTED);

        // Retargeting creates a new scroller so the old scroller's onStop is ignored.
        final Harness retarget = new Harness(true, 20);
        retarget.mDistanceToTile = 500L;
        final PatternScrollRequest req3 = retarget.startRequest(15);
        req3.onItemRangeInserted(0, 1);
        assertThat(retarget.mOutcomes).isEmpty();
        retarget.mHost.stopScroll();
        assertThat(retarget.mOutcomes).containsExactly(ScrollCompletion.Outcome.INTERRUPTED);
    }

    private static final class Harness implements PatternScrollRequest.Host {
        final Activity mActivity = Robolectric.buildActivity(Activity.class).setup().get();
        final OverrideRecyclerView mHost;
        final StubAdapter mAdapter;
        final StubLayoutManager mLayout;
        final List<ScrollCompletion.Outcome> mOutcomes = new ArrayList<>();
        PatternScrollRequest mActiveRequest;
        RecyclerView.SmoothScroller mLastScroller;
        boolean mHasSnapHelper;
        boolean mDeferStateChanged;
        long mCurrentOffset;
        long mSnapDistance;
        long mDistanceToTile = 400L;
        Integer mScrollStateOverride;

        Harness(final boolean vertical, final int count) {
            mHost = new OverrideRecyclerView(mActivity, this);
            mAdapter = new StubAdapter(count);
            mLayout = new StubLayoutManager(vertical, this);
            mActivity.setContentView(mHost);
            mHost.setItemAnimator(null);
            mHost.setLayoutManager(mLayout);
            mHost.setAdapter(mAdapter);
            relayout();
        }

        void relayout() {
            mHost.measure(
                    View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY));
            mHost.layout(0, 0, 200, 200);
        }

        PatternScrollRequest startRequest(final int position) {
            final PatternScrollRequest request =
                    new PatternScrollRequest(this, mHost, position, mOutcomes::add, Runnable::run);
            mActiveRequest = request;
            request.start();
            return request;
        }

        void pumpSteps(final int steps) {
            for (int i = 0; i < steps; i++) {
                shadowOf(Looper.getMainLooper()).idleFor(16, TimeUnit.MILLISECONDS);
            }
        }

        void runUntilFinished() {
            for (int i = 0; i < 120 && mOutcomes.isEmpty(); i++) {
                shadowOf(Looper.getMainLooper()).idleFor(16, TimeUnit.MILLISECONDS);
            }
        }

        @Override
        public RecyclerView.LayoutManager layoutManager() {
            return mLayout;
        }

        @Override
        public long distanceToTileStart(final int position) {
            return mDistanceToTile;
        }

        @Override
        public long scrollDestination(final int delta) {
            return Math.max(0L, Math.min(1000L, mCurrentOffset + delta));
        }

        @Override
        public long snapDistance(final int position) {
            return mSnapDistance;
        }

        @Override
        public boolean hasSnapHelper() {
            return mHasSnapHelper;
        }

        @Override
        public void onScrollRequestFinished(final PatternScrollRequest request) {
            if (mActiveRequest == request) mActiveRequest = null;
        }
    }

    private static final class OverrideRecyclerView extends RecyclerView {
        private final Harness mHarness;

        OverrideRecyclerView(final Activity activity, final Harness harness) {
            super(activity);
            mHarness = harness;
        }

        @Override
        public int getScrollState() {
            return mHarness.mScrollStateOverride != null
                    ? mHarness.mScrollStateOverride.intValue()
                    : super.getScrollState();
        }
    }

    private static final class StubLayoutManager extends RecyclerView.LayoutManager
            implements RecyclerView.SmoothScroller.ScrollVectorProvider {
        private final boolean mVertical;
        private final Harness mHarness;
        boolean mNullScrollVector;
        Integer mItemCountOverride;
        int mChildOffset;

        StubLayoutManager(final boolean vertical, final Harness harness) {
            mVertical = vertical;
            mHarness = harness;
        }

        @Override
        public RecyclerView.LayoutParams generateDefaultLayoutParams() {
            return new RecyclerView.LayoutParams(100, 100);
        }

        @Override
        public boolean canScrollVertically() {
            return mVertical;
        }

        @Override
        public boolean canScrollHorizontally() {
            return !mVertical;
        }

        @Override
        public int getItemCount() {
            return mItemCountOverride != null
                    ? mItemCountOverride.intValue()
                    : super.getItemCount();
        }

        @Override
        public void onLayoutChildren(
                final RecyclerView.Recycler recycler, final RecyclerView.State state) {
            detachAndScrapAttachedViews(recycler);
            if (state.getItemCount() == 0) return;
            final View child = recycler.getViewForPosition(0);
            addView(child);
            measureChildWithMargins(child, 0, 0);
            if (mVertical) {
                layoutDecoratedWithMargins(child, 0, mChildOffset, 100, mChildOffset + 100);
            } else {
                layoutDecoratedWithMargins(child, mChildOffset, 0, mChildOffset + 100, 100);
            }
        }

        @Override
        public int scrollVerticallyBy(
                final int dy,
                final RecyclerView.Recycler recycler,
                final RecyclerView.State state) {
            final long next = Math.max(0L, Math.min(1000L, mHarness.mCurrentOffset + dy));
            final int consumed = (int) (next - mHarness.mCurrentOffset);
            mHarness.mCurrentOffset = next;
            offsetChildrenVertical(-consumed);
            return consumed;
        }

        @Override
        public int scrollHorizontallyBy(
                final int dx,
                final RecyclerView.Recycler recycler,
                final RecyclerView.State state) {
            final long next = Math.max(0L, Math.min(1000L, mHarness.mCurrentOffset + dx));
            final int consumed = (int) (next - mHarness.mCurrentOffset);
            mHarness.mCurrentOffset = next;
            offsetChildrenHorizontal(-consumed);
            return consumed;
        }

        @Override
        public void startSmoothScroll(final RecyclerView.SmoothScroller smoothScroller) {
            mHarness.mLastScroller = smoothScroller;
            super.startSmoothScroll(smoothScroller);
        }

        @Override
        public void onScrollStateChanged(final int state) {
            super.onScrollStateChanged(state);
            if (!mHarness.mDeferStateChanged && mHarness.mActiveRequest != null) {
                mHarness.mActiveRequest.stateChanged(state);
            }
        }

        @Override
        public PointF computeScrollVectorForPosition(final int targetPosition) {
            if (mNullScrollVector) return null;
            return mVertical ? new PointF(0f, 1f) : new PointF(1f, 0f);
        }
    }

    private static final class StubHolder extends RecyclerView.ViewHolder {
        StubHolder(final View itemView) {
            super(itemView);
        }
    }

    private static final class StubAdapter extends RecyclerView.Adapter<StubHolder> {
        int mCount;

        StubAdapter(final int count) {
            mCount = count;
        }

        @Override
        public int getItemCount() {
            return mCount;
        }

        @Override
        public StubHolder onCreateViewHolder(final ViewGroup parent, final int viewType) {
            return new StubHolder(new View(parent.getContext()));
        }

        @Override
        public void onBindViewHolder(final StubHolder holder, final int position) {}
    }
}
