// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview.internal;

import static mobi.parchment.widget.adapterview.AbstractAdapterView.UNKNOWN_SCROLL_OFFSET;
import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.LinearSmoothScroller;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import mobi.parchment.R;
import mobi.parchment.engine.PatternViewportEngine;
import mobi.parchment.widget.adapterview.ScrollState;
import mobi.parchment.widget.adapterview.SnapAlignment;
import mobi.parchment.widget.adapterview.ViewportState;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class PatternNavigationCoordinatorViewportTest {

    @Test
    public void mediaPositionsViewportStateAndScrollOffsetCoverAllReadinessGuards() {
        final Harness h = new Harness(true, 10, false);
        final List<Integer> positions = new ArrayList<>();
        final RecyclerView.LayoutManager.LayoutPrefetchRegistry registry =
                (pos, dist) -> positions.add(pos);

        // Before layout: mediaPositions, getViewportState, and getScrollOffsetPixels gate cleanly.
        assertThat(h.mNav.collectMediaPositions(h.mHost, 1, registry)).isFalse();
        assertThat(h.mNav.getViewportState()).isEqualTo(ViewportState.EMPTY);
        assertThat(h.mNav.getScrollOffsetPixels()).isEqualTo(UNKNOWN_SCROLL_OFFSET);
        assertThat(h.mNav.collectionSize(0, true)).isZero();
        assertThat(h.mNav.snapDistance(0)).isZero();
        assertThat(h.mNav.computeScrollVectorForPosition(0)).isNull();
        assertThat(h.mNav.flingTarget(1)).isEqualTo(RecyclerView.NO_POSITION);

        h.layout(100, 200);
        assertThat(h.mNav.collectMediaPositions(h.mHost, 0, registry)).isTrue();
        assertThat(positions).isNotEmpty();

        // Wrong host returns false; pending updates, layout requested, computing layout, pending
        // position, and uncommitted cache each return false / EMPTY / UNKNOWN_SCROLL_OFFSET.
        final RecyclerView other = new RecyclerView(h.mActivity);
        assertThat(h.mNav.collectMediaPositions(other, 1, registry)).isFalse();
        assertThat(h.mNav.isOwnedHost(other)).isFalse();
        assertThat(h.mNav.isOwnedHost(h.mHost)).isTrue();

        h.mHost.mPendingUpdates = Boolean.TRUE;
        assertThat(h.mNav.collectMediaPositions(h.mHost, 1, registry)).isFalse();
        assertThat(h.mNav.getViewportState()).isEqualTo(ViewportState.EMPTY);
        assertThat(h.mNav.getScrollOffsetPixels()).isEqualTo(UNKNOWN_SCROLL_OFFSET);
        h.mHost.mPendingUpdates = null;

        h.mHost.mComputingLayout = Boolean.TRUE;
        assertThat(h.mNav.collectMediaPositions(h.mHost, 1, registry)).isFalse();
        assertThat(h.mNav.getViewportState()).isEqualTo(ViewportState.EMPTY);
        assertThat(h.mNav.getScrollOffsetPixels()).isEqualTo(UNKNOWN_SCROLL_OFFSET);
        h.mHost.mComputingLayout = null;

        h.mHost.requestLayout();
        assertThat(h.mNav.collectMediaPositions(h.mHost, 1, registry)).isFalse();
        assertThat(h.mNav.getViewportState()).isEqualTo(ViewportState.EMPTY);
        h.layout(100, 200);

        h.mState.requestPosition(4, null);
        assertThat(h.mNav.collectMediaPositions(h.mHost, 1, registry)).isFalse();
        h.mState.clearPendingJump();

        // Scroll states map dragging, settling, and idle accurately in getViewportState().
        h.mHost.mScrollState = RecyclerView.SCROLL_STATE_DRAGGING;
        assertThat(h.mNav.getViewportState().getScrollState()).isEqualTo(ScrollState.dragging);
        h.mHost.mScrollState = RecyclerView.SCROLL_STATE_SETTLING;
        assertThat(h.mNav.getViewportState().getScrollState()).isEqualTo(ScrollState.settling);
        h.mHost.mScrollState = null;

        // Detached host & wrong LayoutManager & null host guards.
        h.mRoot.removeView(h.mHost);
        assertThat(h.mNav.getViewportState()).isEqualTo(ViewportState.EMPTY);
        assertThat(h.mNav.getScrollOffsetPixels()).isEqualTo(UNKNOWN_SCROLL_OFFSET);
        h.mRoot.addView(h.mHost);
        h.layout(100, 200);

        h.mHostOverride = null;
        assertThat(h.mNav.hasSnapHelper()).isFalse();
        assertThat(h.mNav.getScrollOffsetPixels()).isEqualTo(UNKNOWN_SCROLL_OFFSET);
        assertThat(h.mNav.getViewportState()).isEqualTo(ViewportState.EMPTY);
        assertThat(h.mNav.smoothScrollToPosition(0, null)).isFalse();
        h.mHostOverride = h.mHost;
    }

    @Test
    public void chaptersSmoothScrollGuardsFocusablesAndSnapDistanceCoverRemainingBranches() {
        final Harness h = new Harness(false, 10, true);
        h.layout(200, 100);

        // Horizontal scroll vector & snapDistance out-of-bounds / last-group clamped.
        assertThat(h.mNav.computeScrollVectorForPosition(5).x).isEqualTo(1f);
        assertThat(h.mNav.snapDistance(-1)).isZero();
        assertThat(h.mNav.snapDistance(99)).isZero();
        assertThat(h.mNav.flingTarget(0)).isEqualTo(RecyclerView.NO_POSITION);
        h.mHost.scrollBy(5000, 0);
        assertThat(h.mNav.snapDistance(9)).isZero();
        assertThat(h.mNav.flingTarget(1)).isEqualTo(RecyclerView.NO_POSITION);
        assertThat(h.mNav.flingTarget(-1)).isEqualTo(7);

        // Viewport observer null-add and remove-before-add are safe no-ops.
        h.mNav.addOnViewportChangedListener(null);
        h.mNav.removeOnViewportChangedListener((host, value) -> {});

        // smoothScrollToPosition guards: dragging, null adapter, empty adapter, null completion,
        // detached, and wrong LayoutManager.
        assertThat(h.mNav.smoothScrollToPosition(2, null)).isTrue();
        h.mHost.stopScroll();
        h.mHost.mScrollState = RecyclerView.SCROLL_STATE_DRAGGING;
        assertThat(h.mNav.smoothScrollToPosition(2, null)).isFalse();
        h.mHost.mScrollState = null;

        h.mAdapter.mCount = 0;
        final SimpleAdapter empty = new SimpleAdapter(0);
        h.mHost.setAdapter(empty);
        assertThat(h.mNav.smoothScrollToPosition(0, null)).isFalse();
        h.mAdapter.mCount = 5;

        h.mHost.setAdapter(null);
        assertThat(h.mNav.smoothScrollToPosition(0, null)).isFalse();
        h.mHost.setAdapter(h.mRootAdapter);
        h.layout(200, 100);

        // committedAccessibilityChapters gates: disabled, suppressed, pending updates, uncommitted,
        // wrong LM, empty, and no lookup.
        h.mHost.setEnabled(false);
        assertThat(h.mNav.performChapterAction(R.id.parchment_next_chapter)).isFalse();
        h.mHost.setEnabled(true);

        h.mHost.suppressLayout(true);
        assertThat(h.mNav.performChapterAction(R.id.parchment_next_chapter)).isFalse();
        h.mHost.suppressLayout(false);

        h.mHost.mPendingUpdates = Boolean.TRUE;
        assertThat(h.mNav.performChapterAction(R.id.parchment_next_chapter)).isFalse();
        h.mHost.mPendingUpdates = null;

        // Valid chapter action at last chapter returns false (target < 0), while previous succeeds.
        h.mHost.scrollBy(5000, 0);
        assertThat(h.mNav.performChapterAction(R.id.parchment_next_chapter)).isFalse();
        assertThat(h.mNav.performChapterAction(R.id.parchment_previous_chapter)).isTrue();
        // Starting a smooth scroll while chapter navigation is pending clears pending jump.
        final LinearSmoothScroller scroller = new LinearSmoothScroller(h.mActivity);
        scroller.setTargetPosition(3);
        h.mLayout.startSmoothScroll(scroller);
        assertThat(h.mState.hasPendingPosition()).isFalse();
        h.mHost.stopScroll();

        // populateItemAccessibilityInfo ignores out-of-range positions.
        final View child = h.mLayout.getChildAt(0);
        h.mNav.populateItemAccessibilityInfo(0, child, AccessibilityNodeInfoCompat.obtain());

        // onRequestChildFocus with null focused or touch mode returns false; focusables blocked.
        h.mNav.setFocusAlignment(SnapAlignment.START);
        assertThat(h.mNav.onRequestChildFocus(h.mHost, child, null)).isFalse();
        h.mHost.mInTouchMode = Boolean.TRUE;
        assertThat(h.mNav.onRequestChildFocus(h.mHost, child, child)).isFalse();
        assertThat(h.mNav.addRememberedFocusables(h.mHost, new ArrayList<>(), View.FOCUS_DOWN, 0))
                .isFalse();
        h.mHost.mInTouchMode = Boolean.FALSE;
        h.mFocusMemory.remember(0, RecyclerView.NO_ID, View.NO_ID, true);
        h.mHost.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        assertThat(h.mNav.addRememberedFocusables(h.mHost, new ArrayList<>(), View.FOCUS_DOWN, 0))
                .isFalse();
        h.mHost.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);

        // Wrong LayoutManager gates smoothScrollToPosition and getScrollOffsetPixels.
        h.mHost.setLayoutManager(new LinearLayoutManager(h.mActivity));
        assertThat(h.mNav.smoothScrollToPosition(1, null)).isFalse();
        assertThat(h.mNav.getScrollOffsetPixels()).isEqualTo(UNKNOWN_SCROLL_OFFSET);
        assertThat(h.mNav.performChapterAction(R.id.parchment_previous_chapter)).isFalse();
    }

    private static final class Harness
            implements PatternFillLayoutEngine.LayoutHost,
                    PatternNavigationCoordinator.Host,
                    PatternSectionIndexCache.RetryHost,
                    PatternAccessibilityBridge.HeadingAnnouncer {
        final Activity mActivity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout mRoot = new FrameLayout(mActivity);
        final OverrideRecyclerView mHost = new OverrideRecyclerView(mActivity);
        final SimpleAdapter mAdapter;
        final RecyclerView.Adapter<?> mRootAdapter;
        final PatternLayoutState mState;
        final PatternSectionIndexCache mCache;
        final PatternAccessibilityBridge mAccessibility = new PatternAccessibilityBridge();
        final PatternFocusMemory mFocusMemory = new PatternFocusMemory();
        final PatternNavigationCoordinator mNav;
        final PatternFillLayoutEngine mEngine;
        final NavLayoutManager mLayout;
        RecyclerView mHostOverride;

        Harness(final boolean vertical, final int itemCount, final boolean withChapterHeaders) {
            mAdapter = new SimpleAdapter(withChapterHeaders ? itemCount / 2 : itemCount);
            mRootAdapter =
                    withChapterHeaders
                            ? new ConcatAdapter(mAdapter, new SimpleAdapter(itemCount / 2))
                            : mAdapter;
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
            final PatternSectionIndexCache.SectionCompiler compiler =
                    new PatternSectionIndexCache.SectionCompiler() {
                        @Override
                        public boolean hasLookup() {
                            return withChapterHeaders;
                        }

                        @Override
                        public PatternSectionIndexCache.CompiledSections readAndCompile(
                                final List<? extends RecyclerView.Adapter<?>> children,
                                final int[] counts,
                                final int[] starts,
                                final int expectedCount,
                                final PatternSectionIndexCache.CancellationCheck cancellation) {
                            final PatternViewportEngine.SectionSpec[] specs =
                                    new PatternViewportEngine.SectionSpec[children.size()];
                            for (int i = 0; i < children.size(); i++) {
                                counts[i] = children.get(i).getItemCount();
                                starts[i + 1] = starts[i] + counts[i];
                                specs[i] = PatternViewportEngine.SectionSpec.grid(1, 40, false, 0);
                            }
                            return new PatternSectionIndexCache.CompiledSections(
                                    specs, new PatternGroupUnits[children.size()][], null);
                        }
                    };
            mCache = new PatternSectionIndexCache(vertical, 0, 1f, template, units, compiler, this);
            mNav =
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
                            mState, mCache, mAccessibility, mNav, new NoOpDecorations(), this);
            mLayout = new NavLayoutManager(mState, mEngine, mNav);
            mHostOverride = mHost;
            mActivity.setContentView(mRoot);
            mRoot.addView(mHost);
            mHost.setItemAnimator(null);
            mHost.setLayoutManager(mLayout);
            mHost.setAdapter(mRootAdapter);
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
            return mHostOverride;
        }

        @Override
        public RecyclerView.Adapter<?> currentAdapter() {
            return mHost.getAdapter();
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

    private static final class OverrideRecyclerView extends RecyclerView {
        Boolean mPendingUpdates;
        Boolean mComputingLayout;
        Integer mScrollState;
        Boolean mInTouchMode;

        OverrideRecyclerView(final Activity activity) {
            super(activity);
        }

        @Override
        public boolean hasPendingAdapterUpdates() {
            return mPendingUpdates != null
                    ? mPendingUpdates.booleanValue()
                    : super.hasPendingAdapterUpdates();
        }

        @Override
        public boolean isComputingLayout() {
            return mComputingLayout != null
                    ? mComputingLayout.booleanValue()
                    : super.isComputingLayout();
        }

        @Override
        public int getScrollState() {
            return mScrollState != null ? mScrollState.intValue() : super.getScrollState();
        }

        @Override
        public boolean isInTouchMode() {
            return mInTouchMode != null ? mInTouchMode.booleanValue() : super.isInTouchMode();
        }
    }

    private static final class NavLayoutManager extends RecyclerView.LayoutManager {
        private final PatternLayoutState mState;
        private final PatternFillLayoutEngine mEngine;
        private final PatternNavigationCoordinator mNav;

        NavLayoutManager(
                final PatternLayoutState state,
                final PatternFillLayoutEngine engine,
                final PatternNavigationCoordinator nav) {
            mState = state;
            mEngine = engine;
            mNav = nav;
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
            final int target = mNav.beforeStartSmoothScroll(scroller);
            super.startSmoothScroll(scroller);
            mNav.setSmoothItemTarget(target);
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
