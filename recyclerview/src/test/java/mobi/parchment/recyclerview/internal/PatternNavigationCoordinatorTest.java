// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview.internal;

import static mobi.parchment.widget.adapterview.AbstractAdapterView.UNKNOWN_SCROLL_OFFSET;
import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.graphics.PointF;
import android.view.View;
import android.view.ViewGroup;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import mobi.parchment.engine.PatternViewportEngine;
import mobi.parchment.widget.adapterview.ScrollCompletion;
import mobi.parchment.widget.adapterview.ViewportState;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class PatternNavigationCoordinatorTest {

    @Test
    public void scrollVectorFlingTargetAndSnapDistanceMatchGroupGeometryInBothOrders() {
        final Harness harness = new Harness(true, 10);
        harness.layout(100, 200);

        // At offset 0: group 0 starts at 0, group 1 (item 2) starts at 50, group 2 (item 3) at 150.
        final PointF forward = harness.mNavigation.computeScrollVectorForPosition(4);
        assertThat(forward).isNotNull();
        assertThat(forward.x).isZero();
        assertThat(forward.y).isEqualTo(1f);
        assertThat(harness.mNavigation.flingTarget(1)).isEqualTo(2);
        assertThat(harness.mNavigation.flingTarget(-1)).isEqualTo(RecyclerView.NO_POSITION);
        assertThat(harness.mNavigation.snapDistance(2)).isEqualTo(50L);

        // Scroll mid-group: backward fling returns to current group's first item (0).
        harness.mHost.scrollBy(0, 25);
        assertThat(harness.mNavigation.flingTarget(-1)).isZero();
        assertThat(harness.mNavigation.flingTarget(1)).isEqualTo(2);
        assertThat(harness.mNavigation.snapDistance(2)).isEqualTo(25L);

        // Reverse order flips direction sign and fling target polarity.
        harness.mState.mReverseLayout = true;
        final PointF reversed = harness.mNavigation.computeScrollVectorForPosition(4);
        assertThat(reversed.y).isEqualTo(-1f);
        assertThat(harness.mNavigation.flingTarget(-1)).isEqualTo(2);
        assertThat(harness.mNavigation.flingTarget(1)).isZero();
        assertThat(harness.mNavigation.getScrollOffsetPixels()).isEqualTo(-25L);
    }

    @Test
    public void getScrollOffsetAndViewportStateGateUncommittedAndSuppressedHosts() {
        final Harness harness = new Harness(true, 8);
        assertThat(harness.mNavigation.getScrollOffsetPixels()).isEqualTo(UNKNOWN_SCROLL_OFFSET);
        assertThat(harness.mNavigation.getViewportState()).isEqualTo(ViewportState.EMPTY);

        harness.layout(100, 200);
        assertThat(harness.mNavigation.getScrollOffsetPixels()).isZero();
        final ViewportState committed = harness.mNavigation.getViewportState();
        assertThat(committed.getItemCount()).isEqualTo(8);
        assertThat(committed.getFirstVisiblePosition()).isZero();
        assertThat(committed.isVertical()).isTrue();

        // Invalidated cache version reports unavailable offset & empty viewport until re-layout.
        harness.mCache.bumpRequestedVersion();
        assertThat(harness.mNavigation.getScrollOffsetPixels()).isEqualTo(UNKNOWN_SCROLL_OFFSET);
        assertThat(harness.mNavigation.getViewportState()).isEqualTo(ViewportState.EMPTY);
    }

    @Test
    public void smoothScrollToPositionRejectsSuppressedOrEmptyHostAndReportsReplacement() {
        final Harness harness = new Harness(true, 20);
        harness.layout(100, 200);
        final List<ScrollCompletion.Outcome> outcomes = new ArrayList<>();

        harness.mHost.suppressLayout(true);
        assertThat(harness.mNavigation.smoothScrollToPosition(5, outcomes::add)).isFalse();
        harness.mHost.suppressLayout(false);

        assertThat(harness.mNavigation.smoothScrollToPosition(12, outcomes::add)).isTrue();
        assertThat(harness.mNavigation.smoothItemTarget()).isEqualTo(12);
        assertThat(harness.mNavigation.smoothScrollToPosition(4, outcomes::add)).isTrue();
        assertThat(outcomes).containsExactly(ScrollCompletion.Outcome.REPLACED);

        harness.mNavigation.finishRequest(ScrollCompletion.Outcome.INTERRUPTED);
        assertThat(outcomes)
                .containsExactly(
                        ScrollCompletion.Outcome.REPLACED, ScrollCompletion.Outcome.INTERRUPTED);
    }

    @Test
    public void hasSnapHelperDelegatesThroughHostWithoutImportingSnapHelper() {
        final Harness harness = new Harness(true, 6);
        harness.layout(100, 200);
        assertThat(harness.mNavigation.hasSnapHelper()).isFalse();
        harness.mHasSnapHelper = true;
        assertThat(harness.mNavigation.hasSnapHelper()).isTrue();
    }

    private static final class Harness
            implements PatternFillLayoutEngine.LayoutHost,
                    PatternNavigationCoordinator.Host,
                    PatternSectionIndexCache.RetryHost,
                    PatternAccessibilityBridge.HeadingAnnouncer {
        final Activity mActivity = Robolectric.buildActivity(Activity.class).setup().get();
        final RecyclerView mHost = new RecyclerView(mActivity);
        final SimpleAdapter mAdapter;
        final PatternLayoutState mState;
        final PatternSectionIndexCache mCache;
        final PatternAccessibilityBridge mAccessibility = new PatternAccessibilityBridge();
        final PatternFocusMemory mFocusMemory = new PatternFocusMemory();
        final PatternNavigationCoordinator mNavigation;
        final PatternFillLayoutEngine mEngine;
        final NavLayoutManager mLayout;
        boolean mHasSnapHelper;

        Harness(final boolean vertical, final int itemCount) {
            mAdapter = new SimpleAdapter(itemCount);
            mState = new PatternLayoutState(vertical, 0, 1f);
            final PatternViewportEngine.TileSpec a = new PatternViewportEngine.TileSpec(0, 0, 1, 1);
            final PatternViewportEngine.TileSpec b =
                    new PatternViewportEngine.TileSpec(vertical ? 0 : 1, vertical ? 1 : 0, 1, 1);
            final PatternViewportEngine.TileSpec wide =
                    new PatternViewportEngine.TileSpec(0, 0, vertical ? 2 : 1, vertical ? 1 : 2);
            final PatternViewportEngine.GroupSpec pair =
                    PatternViewportEngine.GroupSpec.of(vertical, Arrays.asList(a, b));
            final PatternViewportEngine.GroupSpec single =
                    PatternViewportEngine.GroupSpec.of(vertical, Collections.singletonList(wide));
            final PatternViewportEngine.Template template =
                    PatternViewportEngine.Template.of(vertical, Arrays.asList(pair, single));
            final PatternGroupUnits[] units =
                    new PatternGroupUnits[] {
                        PatternGroupUnits.of(vertical, Arrays.asList(a, b)),
                        PatternGroupUnits.of(vertical, Collections.singletonList(wide))
                    };
            mCache =
                    new PatternSectionIndexCache(
                            vertical, 0, 1f, template, units, new EmptyCompiler(), this);
            mNavigation =
                    new PatternNavigationCoordinator(
                            mState,
                            mCache,
                            mAccessibility,
                            mFocusMemory,
                            new PatternReducedMotion(),
                            this,
                            Runnable::run,
                            this);
            mEngine =
                    new PatternFillLayoutEngine(
                            mState,
                            mCache,
                            mAccessibility,
                            mNavigation,
                            new NoOpDecorations(),
                            this);
            mLayout = new NavLayoutManager(mState, mEngine, mNavigation);
            mActivity.setContentView(mHost);
            mHost.setItemAnimator(null);
            mHost.setLayoutManager(mLayout);
            mHost.setAdapter(mAdapter);
        }

        void layout(final int width, final int height) {
            mHost.measure(
                    View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
            mHost.layout(0, 0, width, height);
        }

        @Override
        public RecyclerView.LayoutManager layoutManager() {
            return mLayout;
        }

        @Override
        public RecyclerView host() {
            return mHost;
        }

        @Override
        public RecyclerView.Adapter<?> currentAdapter() {
            return mAdapter;
        }

        @Override
        public boolean hasSnapHelper(final RecyclerView host) {
            return mHasSnapHelper;
        }

        @Override
        public void fillChunk(
                final RecyclerView.Recycler recycler,
                final long chunkStart,
                final long chunkEnd,
                final boolean preLayout) {
            mEngine.fill(mLayout, recycler, chunkStart, chunkEnd, preLayout);
        }

        @Override
        public void requestPosition(final int position, final Integer edgeFromPadding) {
            mState.requestPosition(position, edgeFromPadding);
            mLayout.requestLayout();
        }

        @Override
        public void syncHostAndAdapter(
                final RecyclerView.Recycler recycler, final boolean preLayout) {}

        @Override
        public void invalidateCommittedScenes() {}

        @Override
        public void scheduleRetry(final Runnable retry) {}

        @Override
        public void cancelRetry(final Runnable retry) {}

        @Override
        public void requestRetryLayout() {
            mLayout.requestLayout();
        }

        @Override
        public void announceHeadingArrival(final int first, final View heading) {}
    }

    private static final class NavLayoutManager extends RecyclerView.LayoutManager
            implements RecyclerView.SmoothScroller.ScrollVectorProvider {
        private final PatternLayoutState mState;
        private final PatternFillLayoutEngine mEngine;
        private final PatternNavigationCoordinator mNavigation;

        NavLayoutManager(
                final PatternLayoutState state,
                final PatternFillLayoutEngine engine,
                final PatternNavigationCoordinator navigation) {
            mState = state;
            mEngine = engine;
            mNavigation = navigation;
        }

        @Override
        public RecyclerView.LayoutParams generateDefaultLayoutParams() {
            return new RecyclerView.LayoutParams(-2, -2);
        }

        @Override
        public boolean canScrollVertically() {
            return mState.isVertical();
        }

        @Override
        public boolean canScrollHorizontally() {
            return !mState.isVertical();
        }

        @Override
        public void onLayoutChildren(
                final RecyclerView.Recycler recycler, final RecyclerView.State state) {
            mEngine.layoutChildren(this, recycler, state);
        }

        @Override
        public int scrollVerticallyBy(
                final int dy,
                final RecyclerView.Recycler recycler,
                final RecyclerView.State state) {
            return mState.isVertical() ? mEngine.scroll(this, recycler, dy) : 0;
        }

        @Override
        public int scrollHorizontallyBy(
                final int dx,
                final RecyclerView.Recycler recycler,
                final RecyclerView.State state) {
            return mState.isVertical() ? 0 : mEngine.scroll(this, recycler, dx);
        }

        @Override
        public void startSmoothScroll(final RecyclerView.SmoothScroller scroller) {
            final int target = mNavigation.beforeStartSmoothScroll(scroller);
            super.startSmoothScroll(scroller);
            mNavigation.setSmoothItemTarget(target);
        }

        @Override
        public void onScrollStateChanged(final int state) {
            super.onScrollStateChanged(state);
            mNavigation.onScrollStateChanged(state);
        }

        @Override
        public PointF computeScrollVectorForPosition(final int position) {
            return mNavigation.computeScrollVectorForPosition(position);
        }
    }

    private static final class NoOpDecorations implements PatternFillLayoutEngine.DecorationSink {
        @Override
        public void clearHeadingZ() {}

        @Override
        public void placeHeadingZ(final ViewGroup parent, final View pinned) {}

        @Override
        public void clearDecorations() {}

        @Override
        public void commitDecorations(
                final PatternSectionIndexCache.Snapshot snapshot,
                final int breadth,
                final int spacing,
                final float ratio,
                final long offset,
                final View pinned,
                final boolean reverseLayout) {}
    }

    private static final class EmptyCompiler implements PatternSectionIndexCache.SectionCompiler {
        @Override
        public boolean hasLookup() {
            return false;
        }

        @Override
        public PatternSectionIndexCache.CompiledSections readAndCompile(
                final List<? extends RecyclerView.Adapter<?>> children,
                final int[] counts,
                final int[] starts,
                final int expectedCount,
                final PatternSectionIndexCache.CancellationCheck cancellation) {
            return null;
        }
    }

    private static final class SimpleHolder extends RecyclerView.ViewHolder {
        SimpleHolder(final View view) {
            super(view);
        }
    }

    private static final class SimpleAdapter extends RecyclerView.Adapter<SimpleHolder> {
        int mCount;

        SimpleAdapter(final int count) {
            mCount = count;
        }

        @Override
        public int getItemCount() {
            return mCount;
        }

        @Override
        public SimpleHolder onCreateViewHolder(final ViewGroup parent, final int viewType) {
            final View view = new View(parent.getContext());
            view.setFocusable(true);
            return new SimpleHolder(view);
        }

        @Override
        public void onBindViewHolder(final SimpleHolder holder, final int position) {}
    }
}
