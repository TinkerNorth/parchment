// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview.internal;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import androidx.recyclerview.widget.RecyclerView;
import java.util.Collections;
import java.util.List;
import mobi.parchment.engine.PatternViewportEngine;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class PatternFillLayoutEngineTest {

    @Test
    public void layoutAndScrollRecycleDepartedTilesAndCommitDecorations() {
        final Harness harness = new Harness(true, 10);
        harness.layout(100, 200);

        assertThat(harness.mLayout.getChildCount()).isEqualTo(2);
        assertThat(harness.mLayout.findViewByPosition(0).getTop()).isZero();
        assertThat(harness.mLayout.findViewByPosition(1).getTop()).isEqualTo(100);
        assertThat(harness.mDecorations.mCommits).isEqualTo(1);
        assertThat(harness.mDecorations.mLastOffset).isZero();

        // Incremental scroll recycles tile 0 and binds entering tile 2.
        final int consumed = scrollBy(harness, 120);
        assertThat(consumed).isEqualTo(120);
        assertThat(harness.mState.offset()).isEqualTo(120L);
        assertThat(harness.mLayout.findViewByPosition(0)).isNull();
        assertThat(harness.mLayout.findViewByPosition(1).getTop()).isEqualTo(-20);
        assertThat(harness.mLayout.findViewByPosition(2).getTop()).isEqualTo(80);
        assertThat(harness.mDecorations.mCommits).isEqualTo(2);
        assertThat(harness.mDecorations.mLastOffset).isEqualTo(120L);
    }

    @Test
    public void emptyPostLayoutClearsStateDecorationsAndInvalidatesCommittedScenes() {
        final Harness harness = new Harness(true, 6);
        harness.layout(100, 200);
        assertThat(harness.mLayout.getChildCount()).isEqualTo(2);
        final int invalidationsBefore = harness.mInvalidations;

        harness.mAdapter.mCount = 0;
        harness.mAdapter.notifyDataSetChanged();
        harness.layout(100, 200);

        assertThat(harness.mLayout.getChildCount()).isZero();
        assertThat(harness.mState.count()).isZero();
        assertThat(harness.mState.offset()).isZero();
        assertThat(harness.mState.content()).isZero();
        assertThat(harness.mDecorations.mClearDecorationsCalls).isPositive();
        assertThat(harness.mInvalidations).isGreaterThan(invalidationsBefore);
        assertThat(harness.mCache.layoutSnapshot()).isNull();
    }

    @Test
    public void scrollReturnsZeroWhenClampedAtContentEdge() {
        final Harness harness = new Harness(false, 2);
        harness.layout(200, 100);

        assertThat(harness.mLayout.getChildCount()).isEqualTo(2);
        assertThat(scrollBy(harness, 50)).isZero();
        assertThat(scrollBy(harness, -50)).isZero();
        assertThat(harness.mState.offset()).isZero();
    }

    @Test
    public void zeroViewportClearsDecorationsWithoutAttachingChildren() {
        final Harness harness = new Harness(true, 5);
        harness.layout(100, 0);

        assertThat(harness.mLayout.getChildCount()).isZero();
        assertThat(harness.mDecorations.mClearDecorationsCalls).isPositive();
    }

    @Test
    public void fillAndScrollBeforeSnapshotAndEmptyPreLayoutHandleNullEngineGracefully() {
        final Harness harness = new Harness(true, 0);
        // Before any snapshot is committed, scroll returns 0 and fill clears decorations.
        assertThat(harness.mEngine.scroll(harness.mLayout, null, 20)).isZero();
        harness.mEngine.fill(harness.mLayout, null, 0L, 200L, false);
        assertThat(harness.mDecorations.mClearDecorationsCalls).isPositive();

        // Pre-layout with empty count does not reset committed count or clear snapshot.
        final Harness nonEmpty = new Harness(true, 4);
        nonEmpty.layout(100, 200);
        final RecyclerView.State emptyPreLayout =
                new RecyclerView.State() {
                    @Override
                    public boolean isPreLayout() {
                        return true;
                    }

                    @Override
                    public int getItemCount() {
                        return 0;
                    }
                };
        nonEmpty.mEngine.layoutChildren(
                nonEmpty.mLayout, nonEmpty.mHost.new Recycler(), emptyPreLayout);
        assertThat(nonEmpty.mCache.layoutSnapshot()).isNotNull();
    }

    private static int scrollBy(final Harness harness, final int distance) {
        final long before = harness.mState.offset();
        harness.mHost.scrollBy(
                harness.mState.isVertical() ? 0 : distance,
                harness.mState.isVertical() ? distance : 0);
        return (int) Math.abs(harness.mState.offset() - before);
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
        final RecordingDecorations mDecorations = new RecordingDecorations();
        final PatternNavigationCoordinator mNavigation;
        final PatternFillLayoutEngine mEngine;
        final EngineBackedLayoutManager mLayout;
        int mInvalidations;

        Harness(final boolean vertical, final int itemCount) {
            mAdapter = new SimpleAdapter(itemCount);
            mState = new PatternLayoutState(vertical, 0, 1f);
            final PatternViewportEngine.TileSpec tile =
                    new PatternViewportEngine.TileSpec(0, 0, 1, 1);
            final PatternViewportEngine.GroupSpec group =
                    PatternViewportEngine.GroupSpec.of(vertical, Collections.singletonList(tile));
            final PatternViewportEngine.Template template =
                    PatternViewportEngine.Template.of(vertical, Collections.singletonList(group));
            final PatternGroupUnits[] units =
                    new PatternGroupUnits[] {
                        PatternGroupUnits.of(vertical, Collections.singletonList(tile))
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
                            mState, mCache, mAccessibility, mNavigation, mDecorations, this);
            mLayout = new EngineBackedLayoutManager(mState, mEngine);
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
            return false;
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
        public void invalidateCommittedScenes() {
            mInvalidations++;
        }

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

    private static final class EngineBackedLayoutManager extends RecyclerView.LayoutManager {
        private final PatternLayoutState mState;
        private final PatternFillLayoutEngine mEngine;

        EngineBackedLayoutManager(
                final PatternLayoutState state, final PatternFillLayoutEngine engine) {
            mState = state;
            mEngine = engine;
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
    }

    private static final class RecordingDecorations
            implements PatternFillLayoutEngine.DecorationSink {
        int mClearHeadingZCalls;
        int mClearDecorationsCalls;
        int mCommits;
        long mLastOffset = -1L;

        @Override
        public void clearHeadingZ() {
            mClearHeadingZCalls++;
        }

        @Override
        public void placeHeadingZ(final ViewGroup parent, final View pinned) {}

        @Override
        public void clearDecorations() {
            mClearDecorationsCalls++;
        }

        @Override
        public void commitDecorations(
                final PatternSectionIndexCache.Snapshot snapshot,
                final int breadth,
                final int spacing,
                final float ratio,
                final long offset,
                final View pinned,
                final boolean reverseLayout) {
            mCommits++;
            mLastOffset = offset;
        }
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
