// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import android.graphics.PointF;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Parcelable;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import androidx.annotation.RestrictTo;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.recyclerview.widget.LinearSmoothScroller;
import androidx.recyclerview.widget.RecyclerView;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.engine.PatternViewportEngine;
import mobi.parchment.recyclerview.internal.MainThreadPoster;
import mobi.parchment.recyclerview.internal.PatternAccessibilityBridge;
import mobi.parchment.recyclerview.internal.PatternFillLayoutEngine;
import mobi.parchment.recyclerview.internal.PatternFocusMemory;
import mobi.parchment.recyclerview.internal.PatternLayoutState;
import mobi.parchment.recyclerview.internal.PatternNavigationCoordinator;
import mobi.parchment.recyclerview.internal.PatternReducedMotion;
import mobi.parchment.recyclerview.internal.PatternSectionIndexCache;
import mobi.parchment.widget.adapterview.OnViewportChangedListener;
import mobi.parchment.widget.adapterview.ScrollCompletion;
import mobi.parchment.widget.adapterview.SnapAlignment;
import mobi.parchment.widget.adapterview.ViewportState;

/** Finite, repeating Parchment tile groups for an AndroidX RecyclerView. */
public final class PatternLayoutManager extends RecyclerView.LayoutManager
        implements RecyclerView.SmoothScroller.ScrollVectorProvider {

    private final PatternLayoutState mState;
    private final SectionBridge mSectionBridge;
    private final PatternSectionIndexCache mSectionCache;
    private final PatternAccessibilityBridge mAccessibility = new PatternAccessibilityBridge();
    private final PatternFocusMemory mFocusMemory = new PatternFocusMemory();
    private final PatternNavigationCoordinator mNavigation;
    private final PatternFillLayoutEngine mFillEngine;
    private final HostCallbacks mCallbacks = new HostCallbacks(this);

    private WeakReference<RecyclerView> mHost = new WeakReference<RecyclerView>(null);
    // RecyclerView can remove its manager without an adapter callback, even off-window.
    // A cleared reference still identifies a previous binding for focus and anchor invalidation.
    private WeakReference<RecyclerView.Adapter<?>> mAdapter;
    private CommittedScenes mCommittedScenes;

    /** Geometry shared with the optional paired-host implementation. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public static final class CommittedScenes {
        private final PatternLayoutState mState;
        private final PatternViewportEngine mEngine;
        private final int mViewport;
        private final RecyclerView.Adapter<?> mAdapter;

        private CommittedScenes(
                final PatternLayoutManager manager,
                final PatternViewportEngine engine,
                final RecyclerView host) {
            mState = manager.mState;
            mEngine = engine;
            mViewport = manager.viewport();
            mAdapter = host.getAdapter();
        }

        /**
         * Returns the number of committed pattern groups.
         *
         * @return total group count
         */
        public int count() {
            return mEngine.groupCount();
        }

        /**
         * Returns the padded viewport extent along the scroll axis.
         *
         * @return viewport size in pixels
         */
        public int viewport() {
            return mViewport;
        }

        /**
         * Returns the inter-tile spacing along the scroll axis.
         *
         * @return spacing in pixels
         */
        public int spacing() {
            return mState.spacing();
        }

        /**
         * Returns the index of the group containing the current scroll offset.
         *
         * @return anchor group index
         */
        public int anchor() {
            return mEngine.groupForPixel(mState.offset());
        }

        /**
         * Returns the anchor group's start position relative to the viewport leading edge.
         *
         * @return signed offset in pixels
         */
        public long anchorStart() {
            return mEngine.groupStartPixel(anchor()) - mState.offset();
        }

        /**
         * Returns the cumulative start coordinate of the given group.
         *
         * @param group group index
         * @return group start coordinate in pixels
         */
        public long start(final int group) {
            return mEngine.groupStartPixel(group);
        }

        /**
         * Returns the stable adapter ID of the first item in the given group.
         *
         * @param group group index
         * @return stable item ID
         */
        public long key(final int group) {
            if (!mAdapter.hasStableIds()) {
                throw new IllegalStateException(
                        "A keyed scene mapping requires stable adapter IDs");
            }
            return mAdapter.getItemId(mEngine.firstPositionInGroup(group));
        }
    }

    /**
     * Returns geometry only for the current host after RecyclerView commits its adapter updates.
     *
     * @param host attached RecyclerView hosting this layout manager
     * @return committed scene geometry snapshot, or {@code null} when layout is not committed
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public CommittedScenes committedScenes(final RecyclerView host) {
        final PatternViewportEngine engine = currentEngine();
        if (!isAttachedToWindow()
                || host.getLayoutManager() != this
                || host.isComputingLayout()
                || host.hasPendingAdapterUpdates()
                || mHost.get() != host
                || host.getAdapter() != currentAdapter()
                || engine == null
                || !mSectionCache.isCommittedVersionCurrent()) {
            return null;
        }
        if (mCommittedScenes == null
                || mCommittedScenes.mEngine != engine
                || mCommittedScenes.mViewport != viewport()
                || mCommittedScenes.mAdapter != currentAdapter()) {
            mCommittedScenes = new CommittedScenes(this, engine, host);
        }
        return mCommittedScenes;
    }

    /**
     * Copies the supplied groups and repeats them in order until the adapter ends.
     *
     * @param orientation {@link RecyclerView#HORIZONTAL} or {@link RecyclerView#VERTICAL}
     * @param spacing nonnegative pixel spacing between tiles
     * @param ratio positive finite height-to-width ratio of one pattern unit
     * @param groups non-empty list of pattern group definitions
     */
    public PatternLayoutManager(
            final int orientation,
            final int spacing,
            final float ratio,
            final List<GridPatternGroupDefinition> groups) {
        if (orientation != RecyclerView.HORIZONTAL && orientation != RecyclerView.VERTICAL) {
            throw new IllegalArgumentException("Unknown scroll orientation");
        }
        final boolean vertical = orientation == RecyclerView.VERTICAL;
        if (spacing < 0
                || Float.isNaN(ratio)
                || Float.isInfinite(ratio)
                || ratio <= 0
                || groups.isEmpty()) {
            throw new IllegalArgumentException(
                    "Supply a pattern, nonnegative spacing and a positive finite ratio");
        }
        final SectionBridge.TemplatePlan plan = SectionBridge.buildTemplatePlan(vertical, groups);
        final MainThreadPoster poster = MainThreadPoster.mainLooper();
        mState = new PatternLayoutState(vertical, spacing, ratio);
        mSectionBridge = new SectionBridge(vertical, plan.mDefinitions, poster);
        mSectionCache =
                new PatternSectionIndexCache(
                        vertical,
                        spacing,
                        ratio,
                        plan.mEngineTemplate,
                        plan.mTemplateUnits,
                        mSectionBridge,
                        mCallbacks);
        mNavigation =
                new PatternNavigationCoordinator(
                        mState,
                        mSectionCache,
                        mAccessibility,
                        mFocusMemory,
                        new PatternReducedMotion(),
                        mSectionBridge,
                        poster,
                        mCallbacks);
        mFillEngine =
                new PatternFillLayoutEngine(
                        mState,
                        mSectionCache,
                        mAccessibility,
                        mNavigation,
                        mSectionBridge,
                        mCallbacks);
    }

    /**
     * Restarts the pattern at each supplied adapter position. Position zero is implicit. Supply
     * increasing nonnegative positions, or no positions to restore one continuous pattern.
     * Positions beyond the current data become active as the adapter grows. Publish the new starts
     * with the adapter's data before notifying RecyclerView of an edit.
     *
     * @param starts increasing nonnegative adapter positions where a chapter restarts
     */
    public void setPatternChapterStarts(final int... starts) {
        if (mSectionCache.setChapterStarts(starts)) {
            mCommittedScenes = null;
            requestLayout();
        }
    }

    /**
     * Selects a layout for each immediate ConcatAdapter child, or for the single adapter of a
     * regular RecyclerView. A null descriptor uses the constructor's groups. Call again to refresh
     * the lookup, or pass null to restore the configured chapter starts.
     *
     * @param lookup section layout provider, or {@code null} to restore chapter starts
     */
    public void setSectionLayoutLookup(
            final SectionLayoutLookup<? super RecyclerView.Adapter<?>> lookup) {
        if (!mState.hasPolicyAnchor() && !mState.hasPendingPosition() && !isSmoothScrolling()) {
            mState.capturePolicyAnchor(mHost.get(), this, mNavigation);
        }
        mCommittedScenes = null;
        mSectionBridge.setLookup(lookup);
        mSectionCache.onLookupChanged(lookup != null);
        requestLayout();
    }

    /**
     * Follows Android layout direction for horizontal patterns; changing direction keeps the
     * logical anchor.
     *
     * @param enabled {@code true} to mirror horizontal progression in RTL layouts
     */
    public void setUseLogicalDirection(final boolean enabled) {
        if (!mState.setUseLogicalDirection(enabled)) return;
        mCommittedScenes = null;
        mSectionCache.bumpRequestedVersion();
        requestLayout();
    }

    /**
     * Aligns the actual keyboard-focused descendant on the padded scroll axis. Null clears the
     * line.
     *
     * @param alignment reading-line alignment for focused descendants, or {@code null} to disable
     */
    public void setFocusAlignment(final SnapAlignment alignment) {
        mNavigation.setFocusAlignment(alignment);
    }

    /**
     * Places increasing adapter positions toward the physical top or left.
     *
     * @param reverse {@code true} to lay out items in reverse physical order
     */
    public void setReverseLayout(final boolean reverse) {
        if (mState.setReverseLayout(reverse)) resetOrder();
    }

    /**
     * Starts at the last group and aligns short content to the end of the layout.
     *
     * @param enabled {@code true} to anchor content at the end of the viewport
     */
    public void setStackFromEnd(final boolean enabled) {
        if (mState.setStackFromEnd(enabled)) resetOrder();
    }

    private void resetOrder() {
        final RecyclerView host = mHost.get();
        if (host != null) host.stopScroll();
        mCommittedScenes = null;
        mState.resetOrder();
        requestLayout();
    }

    @Override
    public boolean onRequestChildFocus(
            final RecyclerView parent,
            final RecyclerView.State state,
            final View child,
            final View focused) {
        return mNavigation.onRequestChildFocus(parent, child, focused)
                || super.onRequestChildFocus(parent, state, child, focused);
    }

    @Override
    public boolean onAddFocusables(
            final RecyclerView recyclerView,
            final ArrayList<View> views,
            final int direction,
            final int focusableMode) {
        return mNavigation.addRememberedFocusables(recyclerView, views, direction, focusableMode)
                || super.onAddFocusables(recyclerView, views, direction, focusableMode);
    }

    @Override
    public boolean requestChildRectangleOnScreen(
            final RecyclerView parent,
            final View child,
            final Rect rect,
            final boolean immediate,
            final boolean focusedChildVisible) {
        final Boolean handled =
                mNavigation.requestChildRectangleClearingHeader(
                        parent, child, rect, immediate, focusedChildVisible);
        return handled != null
                ? handled.booleanValue()
                : super.requestChildRectangleOnScreen(
                        parent, child, rect, immediate, focusedChildVisible);
    }

    @Override
    public void onAttachedToWindow(final RecyclerView host) {
        super.onAttachedToWindow(host);
        mNavigation.onAttachedToWindow(host);
        mSectionBridge.attach(host);
        rememberHost(host);
        updateAdapter(host.getAdapter());
    }

    private void rememberHost(final RecyclerView host) {
        final RecyclerView previous = mHost.get();
        if (previous == host) return;
        if (previous != null) {
            mState.clearPolicyAnchor();
            mState.clearLaidOutViewport();
        }
        mHost = new WeakReference<RecyclerView>(host);
        mNavigation.notifyViewportChanged(host);
    }

    @Override
    public void onDetachedFromWindow(
            final RecyclerView host, final RecyclerView.Recycler recycler) {
        mNavigation.onDetachedFromWindow();
        mState.detachPolicyAnchor();
        mState.clearPreLayoutBounds();
        mSectionBridge.detach(host);
        mNavigation.notifyViewportChanged(mHost.get());
        super.onDetachedFromWindow(host, recycler);
        mCommittedScenes = null;
        mSectionCache.onDetachedFromWindow();
    }

    @Override
    @SuppressWarnings("rawtypes") // AndroidX declares both callback parameters as raw Adapter.
    public void onAdapterChanged(
            final RecyclerView.Adapter previous, final RecyclerView.Adapter next) {
        updateAdapter(next);
    }

    private RecyclerView.Adapter<?> currentAdapter() {
        return mAdapter == null ? null : mAdapter.get();
    }

    private void updateAdapter(final RecyclerView.Adapter<?> adapter) {
        if (adapter == null ? mAdapter == null : adapter == currentAdapter()) return;
        mNavigation.finishRequest(ScrollCompletion.Outcome.INTERRUPTED);
        mState.bumpItemVersion();
        mCommittedScenes = null;
        if (mAdapter != null) {
            mState.clearPolicyAnchor();
            mFocusMemory.clear();
        }
        mSectionBridge.clearHeadingZ();
        mAdapter = adapter == null ? null : new WeakReference<>(adapter);
        mSectionCache.onAdapterReplaced();
    }

    @Override
    public RecyclerView.LayoutParams generateDefaultLayoutParams() {
        return new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    @Override
    public boolean canScrollHorizontally() {
        return !mState.isVertical();
    }

    @Override
    public boolean canScrollVertically() {
        return mState.isVertical();
    }

    @Override
    public boolean supportsPredictiveItemAnimations() {
        return mState.supportsPredictiveAnimations(
                currentEngine(), mSectionCache, getLayoutDirection());
    }

    @Override
    public void onLayoutChildren(
            final RecyclerView.Recycler recycler, final RecyclerView.State state) {
        mFillEngine.layoutChildren(this, recycler, state);
    }

    @Override
    public int scrollHorizontallyBy(
            final int dx, final RecyclerView.Recycler recycler, final RecyclerView.State state) {
        return mState.isVertical() ? 0 : mFillEngine.scroll(this, recycler, dx);
    }

    @Override
    public int scrollVerticallyBy(
            final int dy, final RecyclerView.Recycler recycler, final RecyclerView.State state) {
        return mState.isVertical() ? mFillEngine.scroll(this, recycler, dy) : 0;
    }

    @Override
    public void collectInitialPrefetchPositions(
            final int itemCount, final LayoutPrefetchRegistry registry) {
        mNavigation.collectInitialPrefetchPositions(itemCount, registry);
    }

    @Override
    public void collectAdjacentPrefetchPositions(
            final int dx,
            final int dy,
            final RecyclerView.State state,
            final LayoutPrefetchRegistry registry) {
        mNavigation.collectAdjacentPrefetchPositions(dx, dy, state, registry);
    }

    boolean mediaPositions(
            final RecyclerView host, final int direction, final LayoutPrefetchRegistry registry) {
        return mNavigation.collectMediaPositions(host, direction, registry);
    }

    int mediaTileWidth(final int position) {
        final PatternViewportEngine engine = currentEngine();
        return engine == null ? 0 : engine.tileWidth(position);
    }

    int mediaTileHeight(final int position) {
        final PatternViewportEngine engine = currentEngine();
        return engine == null ? 0 : engine.tileHeight(position);
    }

    View pinnedExposureView() {
        return mNavigation.pinnedExposureView();
    }

    boolean isPositionVisible(final int position) {
        return mState.isPositionVisible(currentEngine(), position, viewport());
    }

    boolean isPinnedHeaderOriginOffScreen(final int position) {
        return mState.isPinnedHeaderOriginOffScreen(position);
    }

    @Override
    public void scrollToPosition(final int position) {
        mAccessibility.clearChapterNavigation();
        requestPosition(position, null);
    }

    /**
     * Places a tile at a signed pixel distance from the padded leading edge on the next layout.
     *
     * @param position target adapter position
     * @param edgeFromPadding signed offset in pixels from the padded leading edge
     */
    public void scrollToPositionWithOffset(final int position, final int edgeFromPadding) {
        mAccessibility.clearChapterNavigation();
        requestPosition(position, edgeFromPadding);
    }

    private void requestPosition(final int position, final Integer edgeFromPadding) {
        mNavigation.cancelForExplicitPosition();
        mState.requestPosition(position, edgeFromPadding);
        requestLayout();
    }

    /**
     * Exact pixel offset of the finite pattern, or UNKNOWN_SCROLL_OFFSET before a committed layout.
     *
     * @return signed scroll offset in pixels, or {@link
     *     mobi.parchment.widget.adapterview.AbstractAdapterView#UNKNOWN_SCROLL_OFFSET}
     */
    public long getScrollOffsetPixels() {
        return mNavigation.getScrollOffsetPixels();
    }

    /**
     * A snapshot of the committed padded viewport, visible endpoints and motion.
     *
     * @return immutable viewport snapshot, or {@link ViewportState#EMPTY} when unavailable
     */
    public ViewportState getViewportState() {
        return mNavigation.getViewportState();
    }

    /**
     * Registers a listener notified when the committed viewport snapshot changes.
     *
     * @param listener viewport observer to add
     */
    public void addOnViewportChangedListener(final OnViewportChangedListener listener) {
        mNavigation.addOnViewportChangedListener(listener);
    }

    /**
     * Unregisters a previously added viewport observer.
     *
     * @param listener viewport observer to remove
     */
    public void removeOnViewportChangedListener(final OnViewportChangedListener listener) {
        mNavigation.removeOnViewportChangedListener(listener);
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

    /**
     * Animates to a tile and reports the terminal outcome of that accepted request on the main
     * looper.
     *
     * @param position target adapter position
     * @param completion optional callback invoked with the terminal scroll outcome
     * @return {@code true} if the scroll request was accepted
     */
    public boolean smoothScrollToPosition(final int position, final ScrollCompletion completion) {
        return mNavigation.smoothScrollToPosition(position, completion);
    }

    @Override
    public void smoothScrollToPosition(
            final RecyclerView host, final RecyclerView.State state, final int position) {
        if (state.getItemCount() == 0) return;
        mState.clearPolicyAnchor();
        final LinearSmoothScroller scroller = new LinearSmoothScroller(host.getContext());
        scroller.setTargetPosition(Math.max(0, Math.min(position, state.getItemCount() - 1)));
        startSmoothScroll(scroller);
    }

    @Override
    public PointF computeScrollVectorForPosition(final int position) {
        return mNavigation.computeScrollVectorForPosition(position);
    }

    @Override
    public Parcelable onSaveInstanceState() {
        return mState.saveInstanceState(
                mHost.get(),
                this,
                currentEngine(),
                viewport(),
                mFocusMemory,
                mSectionCache.hasLookup(),
                mNavigation);
    }

    @Override
    public void onRestoreInstanceState(final Parcelable saved) {
        if (mState.restoreInstanceState(saved, mFocusMemory)) {
            requestLayout();
        }
    }

    @Override
    public void onItemsAdded(final RecyclerView host, final int position, final int count) {
        onSectionStructureChanged(host);
        mState.onItemsAdded(position, count, mFocusMemory);
    }

    @Override
    public void onItemsRemoved(final RecyclerView host, final int position, final int count) {
        onSectionStructureChanged(host);
        mState.onItemsRemoved(position, count, mSectionCache, mFocusMemory);
    }

    @Override
    public void onItemsMoved(
            final RecyclerView host, final int from, final int to, final int count) {
        onSectionStructureChanged(host);
        mState.onItemsMoved(from, to, count, mFocusMemory);
    }

    @Override
    public void onItemsChanged(final RecyclerView host) {
        onSectionStructureChanged(host);
        mState.onItemsChanged(mSectionCache, mFocusMemory);
    }

    private void onSectionStructureChanged(final RecyclerView host) {
        mState.bumpItemVersion();
        rememberHost(host);
        if (mSectionCache.hasLookup() && !isAttachedToWindow()) {
            mCommittedScenes = null;
            mSectionCache.invalidate();
        }
    }

    @Override
    public View onFocusSearchFailed(
            final View focused,
            final int direction,
            final RecyclerView.Recycler recycler,
            final RecyclerView.State state) {
        return mNavigation.onFocusSearchFailed(focused, direction, recycler, state);
    }

    @Override
    public int getRowCountForAccessibility(
            final RecyclerView.Recycler recycler, final RecyclerView.State state) {
        return mNavigation.collectionSize(state.getItemCount(), mState.isVertical());
    }

    @Override
    public int getColumnCountForAccessibility(
            final RecyclerView.Recycler recycler, final RecyclerView.State state) {
        return mNavigation.collectionSize(state.getItemCount(), !mState.isVertical());
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(
            final RecyclerView.Recycler recycler,
            final RecyclerView.State state,
            final AccessibilityNodeInfoCompat info) {
        super.onInitializeAccessibilityNodeInfo(recycler, state, info);
        mNavigation.describeCollection(info);
    }

    @Override
    public boolean performAccessibilityAction(
            final RecyclerView.Recycler recycler,
            final RecyclerView.State state,
            final int action,
            final Bundle arguments) {
        if (PatternAccessibilityBridge.handlesChapterAction(action)) {
            return mNavigation.performChapterAction(action);
        }
        return super.performAccessibilityAction(
                recycler,
                state,
                PatternAccessibilityBridge.resolveScrollAction(action, mState.isReverseLayout()),
                arguments);
    }

    @Override
    public void onInitializeAccessibilityNodeInfoForItem(
            final RecyclerView.Recycler recycler,
            final RecyclerView.State state,
            final View host,
            final AccessibilityNodeInfoCompat info) {
        mNavigation.populateItemAccessibilityInfo(state.getItemCount(), host, info);
    }

    @Override
    public void onInitializeAccessibilityEvent(
            final RecyclerView.Recycler recycler,
            final RecyclerView.State state,
            final AccessibilityEvent event) {
        super.onInitializeAccessibilityEvent(recycler, state, event);
        mNavigation.populateAccessibilityEvent(event);
    }

    @Override
    public int computeHorizontalScrollOffset(final RecyclerView.State state) {
        return mState.isVertical() ? 0 : mState.scrollOffsetMetric(viewport());
    }

    @Override
    public int computeVerticalScrollOffset(final RecyclerView.State state) {
        return mState.isVertical() ? mState.scrollOffsetMetric(viewport()) : 0;
    }

    @Override
    public int computeHorizontalScrollRange(final RecyclerView.State state) {
        return mState.isVertical() ? 0 : mState.metric(mState.content());
    }

    @Override
    public int computeVerticalScrollRange(final RecyclerView.State state) {
        return mState.isVertical() ? mState.metric(mState.content()) : 0;
    }

    @Override
    public int computeHorizontalScrollExtent(final RecyclerView.State state) {
        return mState.isVertical() ? 0 : mState.scrollExtentMetric(viewport());
    }

    @Override
    public int computeVerticalScrollExtent(final RecyclerView.State state) {
        return mState.isVertical() ? mState.scrollExtentMetric(viewport()) : 0;
    }

    long snapDistance(final int position) {
        return mNavigation.snapDistance(position);
    }

    int flingTarget(final int direction) {
        return mNavigation.flingTarget(direction);
    }

    long itemVersion() {
        return mState.itemVersion();
    }

    int smoothItemTarget() {
        return mNavigation.smoothItemTarget();
    }

    private PatternViewportEngine currentEngine() {
        final PatternSectionIndexCache.Snapshot snapshot = mSectionCache.layoutSnapshot();
        return snapshot != null ? snapshot.engine() : null;
    }

    private int viewport() {
        return mState.viewportExtent(this);
    }

    private void syncHostAndAdapter(final RecyclerView.Recycler recycler, final boolean preLayout) {
        final RecyclerView previousHost = mHost.get();
        if (previousHost != null && previousHost.getLayoutManager() != this) {
            mHost.clear();
            updateAdapter(null);
        }
        if (!preLayout
                && (mSectionCache.hasLookup() || mState.hasPolicyAnchor())
                && mState.count() > 0
                && (mHost.get() == null || currentAdapter() == null)) {
            // A detached host may install its adapter before this manager. AndroidX supplies
            // neither an attach nor an adapter-change callback in that order.
            final View first =
                    recycler.getViewForPosition(Math.min(mState.count() - 1, mState.anchor()));
            addView(first);
            final RecyclerView host = (RecyclerView) first.getParent();
            rememberHost(host);
            updateAdapter(host.getAdapter());
        }
    }

    private static final class HostCallbacks
            implements PatternSectionIndexCache.RetryHost,
                    PatternFillLayoutEngine.LayoutHost,
                    PatternNavigationCoordinator.Host {
        private final PatternLayoutManager mOwner;

        HostCallbacks(final PatternLayoutManager owner) {
            mOwner = owner;
        }

        @Override
        public RecyclerView.LayoutManager layoutManager() {
            return mOwner;
        }

        @Override
        public RecyclerView host() {
            return mOwner.mHost.get();
        }

        @Override
        public RecyclerView.Adapter<?> currentAdapter() {
            return mOwner.currentAdapter();
        }

        @Override
        public boolean hasSnapHelper(final RecyclerView host) {
            return host.getOnFlingListener() instanceof PatternSnapMarker;
        }

        @Override
        public void fillChunk(
                final RecyclerView.Recycler recycler,
                final long chunkStart,
                final long chunkEnd,
                final boolean preLayout) {
            mOwner.mFillEngine.fill(mOwner, recycler, chunkStart, chunkEnd, preLayout);
        }

        @Override
        public void requestPosition(final int position, final Integer edgeFromPadding) {
            mOwner.requestPosition(position, edgeFromPadding);
        }

        @Override
        public void syncHostAndAdapter(
                final RecyclerView.Recycler recycler, final boolean preLayout) {
            mOwner.syncHostAndAdapter(recycler, preLayout);
        }

        @Override
        public void invalidateCommittedScenes() {
            mOwner.mCommittedScenes = null;
        }

        @Override
        public void scheduleRetry(final Runnable retry) {
            mOwner.postOnAnimation(retry);
        }

        @Override
        public void cancelRetry(final Runnable retry) {
            mOwner.removeCallbacks(retry);
        }

        @Override
        public void requestRetryLayout() {
            mOwner.requestLayout();
        }
    }
}
