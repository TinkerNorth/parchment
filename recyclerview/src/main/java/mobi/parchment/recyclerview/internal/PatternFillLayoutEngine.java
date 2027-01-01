// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview.internal;

import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.RestrictTo;
import androidx.recyclerview.widget.RecyclerView;
import java.util.List;
import mobi.parchment.engine.PatternPinnedHeader;
import mobi.parchment.engine.PatternViewportEngine;
import mobi.parchment.widget.adapterview.ScrollCompletion;

/**
 * Executes pre-layout/post-layout passes, visible-slice tile and pinned-heading placement,
 * predictive disappearing-scrap layout, and incremental scroll/recycling passes.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public final class PatternFillLayoutEngine {
    private static final long MIN_DISAPPEARING_OFFSET = Integer.MIN_VALUE / 4;
    private static final long MAX_DISAPPEARING_OFFSET = Integer.MAX_VALUE / 4;

    /**
     * Section heading Z-order and decoration painting sink implemented by {@code SectionBridge}.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public interface DecorationSink {
        /** Clears any transient Z-order override applied to a pinned heading view. */
        void clearHeadingZ();

        /**
         * Elevates {@code pinned} above body cards within {@code parent}.
         *
         * @param parent parent container
         * @param pinned active pinned heading view
         */
        void placeHeadingZ(ViewGroup parent, View pinned);

        /** Clears active section decorations after empty or unmeasured passes. */
        void clearDecorations();

        /**
         * Commits section decoration geometry for the current layout or scroll pose.
         *
         * @param snapshot committed section snapshot
         * @param breadth measured cross-axis breadth in pixels
         * @param spacing inter-tile spacing in pixels
         * @param ratio aspect ratio multiplier
         * @param offset current scroll offset in content pixels
         * @param pinned active pinned heading view, or {@code null}
         * @param reverseLayout {@code true} when physical progression is reversed
         */
        void commitDecorations(
                PatternSectionIndexCache.Snapshot snapshot,
                int breadth,
                int spacing,
                float ratio,
                long offset,
                View pinned,
                boolean reverseLayout);
    }

    /** Minimal lifecycle callbacks back into the owning {@code PatternLayoutManager}. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public interface LayoutHost {
        /**
         * Returns the attached host RecyclerView, or {@code null}.
         *
         * @return host RecyclerView, or {@code null}
         */
        RecyclerView host();

        /**
         * Returns the currently bound adapter, or {@code null}.
         *
         * @return current adapter, or {@code null}
         */
        RecyclerView.Adapter<?> currentAdapter();

        /**
         * Synchronizes host and adapter references before layout when detached hosts install
         * adapters before the layout manager.
         *
         * @param recycler RecyclerView recycler
         * @param preLayout {@code true} during pre-layout
         */
        void syncHostAndAdapter(RecyclerView.Recycler recycler, boolean preLayout);

        /** Invalidates cached committed scenes after direction, snapshot, or empty changes. */
        void invalidateCommittedScenes();
    }

    private final PatternLayoutState mState;
    private final PatternSectionIndexCache mSectionCache;
    private final PatternAccessibilityBridge mAccessibility;
    private final PatternNavigationCoordinator mNavigation;
    private final DecorationSink mDecorations;
    private final LayoutHost mHost;
    private final PatternGroupUnits.VisibleSlice mVisibleSlice =
            new PatternGroupUnits.VisibleSlice();
    private final Rect mBoundsRect = new Rect();
    private final Rect mDecorRect = new Rect();

    private int mPreLayoutAnchorPosition = RecyclerView.NO_POSITION;
    private int mPreLayoutAnchorInset;

    /**
     * Creates a fill and layout engine bound to the shared state and collaborators.
     *
     * @param state shared mutable layout state
     * @param sectionCache section/chapter snapshot cache
     * @param accessibility accessibility delegate and chapter bridge
     * @param navigation navigation and focus coordinator
     * @param decorations section heading Z and decoration sink
     * @param host owning layout manager callbacks
     */
    public PatternFillLayoutEngine(
            final PatternLayoutState state,
            final PatternSectionIndexCache sectionCache,
            final PatternAccessibilityBridge accessibility,
            final PatternNavigationCoordinator navigation,
            final DecorationSink decorations,
            final LayoutHost host) {
        mState = state;
        mSectionCache = sectionCache;
        mAccessibility = accessibility;
        mNavigation = navigation;
        mDecorations = decorations;
        mHost = host;
    }

    /**
     * Executes a full RecyclerView pre-layout or post-layout pass.
     *
     * @param layout owning layout manager
     * @param recycler RecyclerView recycler
     * @param state RecyclerView layout state
     */
    public void layoutChildren(
            final RecyclerView.LayoutManager layout,
            final RecyclerView.Recycler recycler,
            final RecyclerView.State state) {
        final boolean preLayout = state.isPreLayout();
        final int previousCount = mState.mCount;
        mState.mCount = state.getItemCount();
        capturePreLayoutAnchor(layout, preLayout);
        resolveDirectionForLayout(layout);
        mHost.syncHostAndAdapter(recycler, preLayout);
        final RecyclerView host = mHost.host();
        final boolean ownedKeyboard = !preLayout && host != null && host.hasFocus();
        mDecorations.clearHeadingZ();
        layout.detachAndScrapAttachedViews(recycler);
        if (mState.mCount == 0) {
            handleEmptyLayout(preLayout, previousCount, host);
            return;
        }
        mState.backupForPreLayout();
        final PatternViewportEngine engine = measureAndCommitSnapshot(layout, host);
        runNonEmptyPass(layout, recycler, state, host, engine, preLayout, ownedKeyboard);
    }

    /**
     * Fills visible body and pinned-heading tiles intersecting {@code [windowStart, windowEnd)}.
     *
     * @param layout owning layout manager
     * @param recycler RecyclerView recycler
     * @param windowStart inclusive leading content pixel
     * @param windowEnd exclusive trailing content pixel
     * @param preLayout {@code true} during pre-layout
     */
    public void fill(
            final RecyclerView.LayoutManager layout,
            final RecyclerView.Recycler recycler,
            final long windowStart,
            final long windowEnd,
            final boolean preLayout) {
        final PatternSectionIndexCache.Snapshot snapshot = mSectionCache.layoutSnapshot();
        final PatternViewportEngine engine = snapshot != null ? snapshot.engine() : null;
        final int viewportSize = mState.viewportExtent(layout);
        if (viewportSize == 0 || engine == null) {
            mDecorations.clearDecorations();
            return;
        }
        // Snapshot the visible slice before invoking user bind/attach callbacks so re-entrant
        // queries cannot overwrite the engine's internal visible buffer.
        final int visibleCount =
                mVisibleSlice.capture(engine, windowStart, windowEnd, mState.mOffset);
        final int bodies = partitionBodyCount(layout, engine);
        final View pinned = placeActivePinnedHeader(layout, recycler, engine, bodies, preLayout);
        fillVisibleSlots(layout, recycler, engine, visibleCount, bodies, preLayout);
        if (pinned != null) {
            mDecorations.placeHeadingZ((ViewGroup) pinned.getParent(), pinned);
        }
        mDecorations.commitDecorations(
                snapshot,
                mState.mMeasuredBreadth,
                mState.mSpacing,
                mState.mRatio,
                mState.mOffset,
                pinned,
                mState.mReverseLayout);
    }

    /**
     * Scrolls by {@code distance} physical pixels along the active axis, recycling departed tiles
     * and filling entering tiles.
     *
     * @param layout owning layout manager
     * @param recycler RecyclerView recycler
     * @param distance signed physical scroll distance in pixels
     * @return consumed physical scroll distance in pixels
     */
    public int scroll(
            final RecyclerView.LayoutManager layout,
            final RecyclerView.Recycler recycler,
            final int distance) {
        final PatternSectionIndexCache.Snapshot snapshot = mSectionCache.layoutSnapshot();
        final PatternViewportEngine engine = snapshot != null ? snapshot.engine() : null;
        if (mState.mCount == 0 || engine == null) return 0;
        final int viewportSize = mState.viewportExtent(layout);
        final long previousOffset = mState.mOffset;
        final long destination = mState.scrollDestination(distance, viewportSize);
        final int consumed = (int) ((destination - previousOffset) * mState.orderSign());
        if (consumed == 0) return 0;
        mState.mOffset = destination;
        final PatternPinnedHeader next = engine.pinnedHeaderAt(destination);
        if (mState.mPinnedHeader != next) mDecorations.clearHeadingZ();
        mState.mPinnedHeader = next;
        recycleDepartedChildren(
                layout, recycler, engine, previousOffset, destination, viewportSize);
        if (mState.mVertical) layout.offsetChildrenVertical(-consumed);
        else layout.offsetChildrenHorizontal(-consumed);
        fill(layout, recycler, destination, destination + viewportSize, false);
        mState.rememberAnchor(engine, mSectionCache);
        mNavigation.notifyViewportChanged(mHost.host());
        return consumed;
    }

    private void resolveDirectionForLayout(final RecyclerView.LayoutManager layout) {
        if (!mState.resolveLayoutDirection(layout.getLayoutDirection())) return;
        mHost.invalidateCommittedScenes();
        final RecyclerView host = mHost.host();
        if (host != null
                && host.getLayoutManager() == layout
                && (layout.isSmoothScrolling()
                        || host.getScrollState() == RecyclerView.SCROLL_STATE_SETTLING)) {
            mNavigation.finishRequest(ScrollCompletion.Outcome.INTERRUPTED);
            host.stopScroll();
        }
    }

    private void runNonEmptyPass(
            final RecyclerView.LayoutManager layout,
            final RecyclerView.Recycler recycler,
            final RecyclerView.State state,
            final RecyclerView host,
            final PatternViewportEngine engine,
            final boolean preLayout,
            final boolean ownedKeyboard) {
        final int viewportSize = mState.viewportExtent(layout);
        final RecyclerPolicyAnchor policy =
                !preLayout && mSectionCache.isCommittedVersionCurrent()
                        ? mState.mPolicyAnchor
                        : null;
        final int policyPosition =
                policy == null
                        ? RecyclerView.NO_POSITION
                        : policy.resolve(mHost.currentAdapter(), mState.mCount);
        final boolean placingTile = !preLayout && mState.hasPendingPosition();
        mState.resolveLayoutOffset(
                engine,
                viewportSize,
                preLayout,
                mPreLayoutAnchorPosition,
                mPreLayoutAnchorInset,
                policy,
                policyPosition);
        if (preLayout) {
            executePreLayout(layout, recycler, engine, viewportSize);
            return;
        }
        executePostLayout(
                layout,
                recycler,
                state,
                host,
                engine,
                viewportSize,
                policy,
                policyPosition,
                placingTile,
                ownedKeyboard);
    }

    private void capturePreLayoutAnchor(
            final RecyclerView.LayoutManager layout, final boolean preLayout) {
        mPreLayoutAnchorPosition = RecyclerView.NO_POSITION;
        mPreLayoutAnchorInset = 0;
        if (!preLayout || mState.mCount <= 0) return;
        for (int index = 0; index < layout.getChildCount(); index++) {
            final View child = layout.getChildAt(index);
            if (child == null) continue;
            final int pos = layout.getPosition(child);
            if (pos < 0 || pos >= mState.mCount) continue;
            layout.getDecoratedBoundsWithMargins(child, mBoundsRect);
            mPreLayoutAnchorPosition = pos;
            mPreLayoutAnchorInset = mState.leadingInset(mBoundsRect, layout);
            return;
        }
    }

    private void handleEmptyLayout(
            final boolean preLayout, final int previousCount, final RecyclerView host) {
        if (preLayout) return;
        mState.resetForEmpty(previousCount);
        mDecorations.clearDecorations();
        mHost.invalidateCommittedScenes();
        mSectionCache.clearForEmpty();
        mAccessibility.finishLayout();
        mNavigation.notifyViewportChanged(host);
    }

    private PatternViewportEngine measureAndCommitSnapshot(
            final RecyclerView.LayoutManager layout, final RecyclerView host) {
        final int breadth = mState.breadthExtent(layout);
        final PatternSectionIndexCache.Snapshot priorSnapshot = mSectionCache.layoutSnapshot();
        final int resolvedAnchor =
                mSectionCache.measureAndCommit(
                        mState.mCount,
                        breadth,
                        layout.isAttachedToWindow(),
                        host,
                        mHost.currentAdapter(),
                        mState.mAnchor);
        mState.mAnchor = resolvedAnchor;
        final PatternSectionIndexCache.Snapshot snapshot = mSectionCache.layoutSnapshot();
        if (snapshot != priorSnapshot) {
            mHost.invalidateCommittedScenes();
        }
        mState.mMeasuredBreadth = breadth;
        final PatternViewportEngine engine = snapshot.engine();
        mState.mContent = engine.totalLength();
        return engine;
    }

    private void executePreLayout(
            final RecyclerView.LayoutManager layout,
            final RecyclerView.Recycler recycler,
            final PatternViewportEngine engine,
            final int viewportSize) {
        mState.recordPreLayoutBounds(layout);
        final long offset = mState.mOffset;
        mState.mPinnedHeader = engine.pinnedHeaderAt(offset);
        fill(layout, recycler, offset, offset + viewportSize, true);
        final long extraSpace = removedExtent(layout, engine, viewportSize);
        if (extraSpace > 0L) {
            final long extendedStart = Math.max(0L, offset - extraSpace);
            final long extendedEnd = Math.min(mState.mContent, offset + viewportSize + extraSpace);
            if (extendedEnd > extendedStart) {
                fill(layout, recycler, extendedStart, extendedEnd, true);
            }
        }
        mState.restoreAfterPreLayout();
    }

    private void executePostLayout(
            final RecyclerView.LayoutManager layout,
            final RecyclerView.Recycler recycler,
            final RecyclerView.State state,
            final RecyclerView host,
            final PatternViewportEngine engine,
            final int viewportSize,
            final RecyclerPolicyAnchor policy,
            final int policyPosition,
            final boolean placingTile,
            final boolean ownedKeyboard) {
        mState.mInitialAnchor = false;
        final long offset = mState.mOffset;
        mState.mPinnedHeader = engine.pinnedHeaderAt(offset);
        fill(layout, recycler, offset, offset + viewportSize, false);
        if (state.willRunPredictiveAnimations() && viewportSize > 0) {
            layoutDisappearingScrap(layout, recycler, engine);
        }
        mState.clearPreLayoutBounds();
        if (viewportSize > 0) mAccessibility.finishLayout();
        mState.updateLaidOutViewport(layout);
        mNavigation.finishPostLayout(
                host, engine, policy, policyPosition, placingTile, ownedKeyboard);
    }

    private int partitionBodyCount(
            final RecyclerView.LayoutManager layout, final PatternViewportEngine engine) {
        // Actual heading views follow the adapter-sorted body views in drawing and hit-test
        // order. Keeping this partition as they enter and leave the pin avoids detaching focus.
        int bodies = layout.getChildCount();
        while (engine.hasPinnedHeaders()
                && bodies > 0
                && engine.isPinnedHeaderGroup(
                        engine.groupForPosition(
                                layout.getPosition(layout.getChildAt(bodies - 1))))) {
            bodies--;
        }
        return bodies;
    }

    private View placeActivePinnedHeader(
            final RecyclerView.LayoutManager layout,
            final RecyclerView.Recycler recycler,
            final PatternViewportEngine engine,
            final int headingStart,
            final boolean preLayout) {
        final PatternPinnedHeader pinnedHeader = mState.mPinnedHeader;
        if (pinnedHeader == null) return null;
        final int at =
                insertionIndex(
                        layout, headingStart, layout.getChildCount(), pinnedHeader.position());
        return placeHeading(
                layout,
                recycler,
                engine,
                at,
                pinnedHeader.position(),
                pinnedHeader.placedStart(mState.mOffset),
                preLayout);
    }

    private void fillVisibleSlots(
            final RecyclerView.LayoutManager layout,
            final RecyclerView.Recycler recycler,
            final PatternViewportEngine engine,
            final int visibleCount,
            int bodies,
            final boolean preLayout) {
        final PatternPinnedHeader pinnedHeader = mState.mPinnedHeader;
        final long offset = mState.mOffset;
        int heading = bodies;
        int child = 0;
        for (int slot = 0; slot < visibleCount; slot++) {
            final int position = mVisibleSlice.position(slot);
            if (mVisibleSlice.isPinnedHeading(slot)) {
                heading = insertionIndex(layout, heading, layout.getChildCount(), position);
                if (pinnedHeader == null || position != pinnedHeader.position()) {
                    placeHeading(
                            layout,
                            recycler,
                            engine,
                            heading,
                            position,
                            offset + mVisibleSlice.mainEdge(slot),
                            preLayout);
                }
                heading++;
                continue;
            }
            child = insertionIndex(layout, child, bodies, position);
            final View retained = child < bodies ? layout.getChildAt(child) : null;
            if (retained == null || layout.getPosition(retained) != position) {
                final View entering = mAccessibility.obtain(recycler, position, preLayout);
                layout.addView(entering, child);
                bodies++;
                heading++;
                layoutTile(
                        layout,
                        entering,
                        mVisibleSlice.width(slot),
                        mVisibleSlice.height(slot),
                        mVisibleSlice.mainEdge(slot),
                        mVisibleSlice.crossEdge(slot));
            }
            child++;
        }
    }

    private static int insertionIndex(
            final RecyclerView.LayoutManager layout, int child, final int end, final int position) {
        while (child < end && layout.getPosition(layout.getChildAt(child)) < position) child++;
        return child;
    }

    private View placeHeading(
            final RecyclerView.LayoutManager layout,
            final RecyclerView.Recycler recycler,
            final PatternViewportEngine engine,
            final int childIndex,
            final int position,
            final long contentStart,
            final boolean preLayout) {
        final int mainEdge = (int) (contentStart - mState.mOffset);
        final View heading = layout.getChildAt(childIndex);
        if (heading == null || layout.getPosition(heading) != position) {
            final View entering = mAccessibility.obtain(recycler, position, preLayout);
            layout.addView(entering, childIndex);
            layoutTile(
                    layout,
                    entering,
                    engine.tileWidth(position),
                    engine.tileHeight(position),
                    mainEdge,
                    engine.tileCrossStart(position));
            return entering;
        }
        layout.getDecoratedBoundsWithMargins(heading, mBoundsRect);
        final int viewportSize = mState.viewportExtent(layout);
        if (mState.mVertical) {
            heading.offsetTopAndBottom(
                    layout.getPaddingTop()
                            + mState.physicalStart(mainEdge, mBoundsRect.height(), viewportSize)
                            - mBoundsRect.top);
        } else {
            heading.offsetLeftAndRight(
                    layout.getPaddingLeft()
                            + mState.physicalStart(mainEdge, mBoundsRect.width(), viewportSize)
                            - mBoundsRect.left);
        }
        return heading;
    }

    private void layoutTile(
            final RecyclerView.LayoutManager layout,
            final View child,
            final int tileWidth,
            final int tileHeight,
            final int mainEdge,
            final int crossEdge) {
        layout.calculateItemDecorationsForChild(child, mDecorRect);
        final RecyclerView.LayoutParams params =
                (RecyclerView.LayoutParams) child.getLayoutParams();
        final int width =
                Math.max(
                        0,
                        tileWidth
                                - mDecorRect.left
                                - mDecorRect.right
                                - params.leftMargin
                                - params.rightMargin);
        final int height =
                Math.max(
                        0,
                        tileHeight
                                - mDecorRect.top
                                - mDecorRect.bottom
                                - params.topMargin
                                - params.bottomMargin);
        child.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        final int viewportSize = mState.viewportExtent(layout);
        final boolean vertical = mState.mVertical;
        final int left =
                layout.getPaddingLeft()
                        + (vertical
                                ? crossEdge
                                : mState.physicalStart(mainEdge, tileWidth, viewportSize));
        final int top =
                layout.getPaddingTop()
                        + (vertical
                                ? mState.physicalStart(mainEdge, tileHeight, viewportSize)
                                : crossEdge);
        layout.layoutDecoratedWithMargins(child, left, top, left + tileWidth, top + tileHeight);
    }

    private void recycleDepartedChildren(
            final RecyclerView.LayoutManager layout,
            final RecyclerView.Recycler recycler,
            final PatternViewportEngine engine,
            final long previousOffset,
            final long destination,
            final int viewportSize) {
        final RecyclerView host = mHost.host();
        final View focusedChild = host != null ? host.getFocusedChild() : null;
        final int count = mState.mCount;
        for (int index = layout.getChildCount() - 1; index >= 0; index--) {
            final View row = layout.getChildAt(index);
            final int position = layout.getPosition(row);
            if (!mState.isPositionVisible(engine, position, viewportSize)
                    && !PatternFocusNavigator.isFocusedCandidateMovingTowardViewport(
                            row,
                            focusedChild,
                            position,
                            engine,
                            count,
                            previousOffset,
                            destination,
                            viewportSize)) {
                layout.removeAndRecycleViewAt(index, recycler);
            }
        }
    }

    private long removedExtent(
            final RecyclerView.LayoutManager layout,
            final PatternViewportEngine engine,
            final int viewportSize) {
        if (viewportSize <= 0) return 0L;
        final RecyclerView.Adapter<?> adapter = mHost.currentAdapter();
        final int count = mState.mCount;
        final int insertedDelta = adapter != null ? Math.max(0, adapter.getItemCount() - count) : 0;
        final long offset = mState.mOffset;
        long extra = 0L;
        for (int index = 0; index < layout.getChildCount(); index++) {
            final View child = layout.getChildAt(index);
            if (child == null) continue;
            final RecyclerView.LayoutParams params =
                    (RecyclerView.LayoutParams) child.getLayoutParams();
            if (params == null
                    || !isVacatedPreLayoutChild(
                            params, engine, count, insertedDelta, offset, viewportSize)) {
                continue;
            }
            layout.getDecoratedBoundsWithMargins(child, mBoundsRect);
            final int extent = mState.mVertical ? mBoundsRect.height() : mBoundsRect.width();
            extra += Math.max(0, extent) + (long) mState.mSpacing;
            if (extra >= viewportSize) return viewportSize;
        }
        return extra;
    }

    private static boolean isVacatedPreLayoutChild(
            final RecyclerView.LayoutParams params,
            final PatternViewportEngine engine,
            final int count,
            final int insertedDelta,
            final long offset,
            final int viewportSize) {
        if (params.isItemRemoved()) return true;
        final int layoutPosition = params.getViewLayoutPosition();
        final int adapterPosition = params.getAbsoluteAdapterPosition();
        if (adapterPosition == RecyclerView.NO_POSITION
                || (adapterPosition >= layoutPosition
                        && adapterPosition - layoutPosition <= insertedDelta)) {
            return false;
        }
        if (adapterPosition >= count) return true;
        final long start = engine.tileStart(adapterPosition);
        final long end = engine.tileEnd(adapterPosition);
        return end <= offset || start >= offset + viewportSize;
    }

    private void layoutDisappearingScrap(
            final RecyclerView.LayoutManager layout,
            final RecyclerView.Recycler recycler,
            final PatternViewportEngine engine) {
        final List<RecyclerView.ViewHolder> scrapList = recycler.getScrapList();
        final int count = mState.mCount;
        final long offset = mState.mOffset;
        for (int index = scrapList.size() - 1; index >= 0; index--) {
            final View scrap = scrapList.get(index).itemView;
            final RecyclerView.LayoutParams params =
                    (RecyclerView.LayoutParams) scrap.getLayoutParams();
            if (params == null || params.isItemRemoved()) continue;
            final int position = params.getViewLayoutPosition();
            if (position < 0 || position >= count) continue;
            if (mState.mHasPreLayoutBounds) {
                layout.getDecoratedBoundsWithMargins(scrap, mBoundsRect);
                if (!mState.wasVisibleInPreLayout(mBoundsRect)) continue;
            }
            layout.addDisappearingView(scrap);
            final long rawMain = engine.tileStart(position) - offset;
            final int mainEdge =
                    (int)
                            Math.max(
                                    MIN_DISAPPEARING_OFFSET,
                                    Math.min(MAX_DISAPPEARING_OFFSET, rawMain));
            layoutTile(
                    layout,
                    scrap,
                    engine.tileWidth(position),
                    engine.tileHeight(position),
                    mainEdge,
                    engine.tileCrossStart(position));
        }
    }
}
