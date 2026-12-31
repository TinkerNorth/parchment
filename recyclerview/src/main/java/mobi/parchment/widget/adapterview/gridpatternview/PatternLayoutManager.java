// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import static mobi.parchment.widget.adapterview.AbstractAdapterView.UNKNOWN_SCROLL_OFFSET;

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
import mobi.parchment.engine.PatternPinnedHeader;
import mobi.parchment.engine.PatternViewportEngine;
import mobi.parchment.recyclerview.internal.MainThreadPoster;
import mobi.parchment.recyclerview.internal.PatternAccessibilityBridge;
import mobi.parchment.recyclerview.internal.PatternFocusKeyline;
import mobi.parchment.recyclerview.internal.PatternFocusMemory;
import mobi.parchment.recyclerview.internal.PatternFocusNavigator;
import mobi.parchment.recyclerview.internal.PatternGroupUnits;
import mobi.parchment.recyclerview.internal.PatternPrefetchPlanner;
import mobi.parchment.recyclerview.internal.PatternReducedMotion;
import mobi.parchment.recyclerview.internal.PatternScrollRequest;
import mobi.parchment.recyclerview.internal.PatternSectionIndexCache;
import mobi.parchment.recyclerview.internal.RecyclerPolicyAnchor;
import mobi.parchment.widget.adapterview.OnViewportChangedListener;
import mobi.parchment.widget.adapterview.ScrollCompletion;
import mobi.parchment.widget.adapterview.ScrollState;
import mobi.parchment.widget.adapterview.SnapAlignment;
import mobi.parchment.widget.adapterview.ViewportObservers;
import mobi.parchment.widget.adapterview.ViewportState;

/** Finite, repeating Parchment tile groups for an AndroidX RecyclerView. */
public final class PatternLayoutManager extends RecyclerView.LayoutManager
        implements RecyclerView.SmoothScroller.ScrollVectorProvider {
    private static final long MIN_DISAPPEARING_OFFSET = Integer.MIN_VALUE / 4;
    private static final long MAX_DISAPPEARING_OFFSET = Integer.MAX_VALUE / 4;
    private static final String POSITION = "position";
    private static final String REMAINDER = "remainder";

    private final boolean mVertical;
    private final int mSpacing;
    private final float mRatio;
    private final MainThreadPoster mPoster = MainThreadPoster.mainLooper();
    private final SectionBridge mSectionBridge;
    private final PatternSectionIndexCache mSectionCache;
    private final PatternAccessibilityBridge mAccessibility = new PatternAccessibilityBridge();
    private final PatternFocusMemory mFocusMemory = new PatternFocusMemory();
    private final PatternReducedMotion mReducedMotion = new PatternReducedMotion();
    private final PatternGroupUnits.VisibleSlice mVisibleSlice =
            new PatternGroupUnits.VisibleSlice();
    private final HostCallbacks mCallbacks = new HostCallbacks(this);
    private final Rect mLaidOutViewport = new Rect();

    private boolean mRequestedReverse;
    private boolean mUseLogicalDirection;
    private boolean mReverseLayout;
    private boolean mStackFromEnd;
    private boolean mInitialAnchor = true;

    private WeakReference<RecyclerView> mHost = new WeakReference<RecyclerView>(null);
    // RecyclerView can remove its manager without an adapter callback, even off-window.
    // A cleared reference still identifies a previous binding for focus and anchor invalidation.
    private WeakReference<RecyclerView.Adapter<?>> mAdapter;
    private PatternPinnedHeader mPinnedHeader;
    private RecyclerPolicyAnchor mPolicyAnchor;
    private boolean mPolicyAnchorAwaitingData;
    private int mMeasuredBreadth = -1;
    private long mOffset;
    private long mContent;
    private int mCount;
    private int mAnchor;
    private long mRemainder;
    private int mPendingPosition = RecyclerView.NO_POSITION;
    private Integer mPendingEdge;
    private long mItemVersion;
    private PatternScrollRequest mScrollRequest;
    private PatternFocusKeyline mFocusKeyline;
    private ViewportObservers mViewportObservers;
    private ViewportState mViewportState = ViewportState.EMPTY;
    private int mSmoothItemTarget = RecyclerView.NO_POSITION;
    private int mRestoredTile = RecyclerView.NO_POSITION;
    private int mPreLayoutVisibleStart;
    private int mPreLayoutVisibleEnd;
    private boolean mHasPreLayoutBounds;
    private CommittedScenes mCommittedScenes;

    /** Geometry shared with the optional paired-host implementation. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public static final class CommittedScenes {
        private final PatternLayoutManager mManager;
        private final PatternViewportEngine mEngine;
        private final int mViewport;
        private final RecyclerView.Adapter<?> mAdapter;

        private CommittedScenes(
                final PatternLayoutManager manager,
                final PatternViewportEngine engine,
                final RecyclerView host) {
            mManager = manager;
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
            return mManager.mSpacing;
        }

        /**
         * Returns the index of the group containing the current scroll offset.
         *
         * @return anchor group index
         */
        public int anchor() {
            return mEngine.groupForPixel(mManager.mOffset);
        }

        /**
         * Returns the anchor group's start position relative to the viewport leading edge.
         *
         * @return signed offset in pixels
         */
        public long anchorStart() {
            return mEngine.groupStartPixel(anchor()) - mManager.mOffset;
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
        mVertical = orientation == RecyclerView.VERTICAL;
        if (spacing < 0
                || Float.isNaN(ratio)
                || Float.isInfinite(ratio)
                || ratio <= 0
                || groups.isEmpty()) {
            throw new IllegalArgumentException(
                    "Supply a pattern, nonnegative spacing and a positive finite ratio");
        }
        mSpacing = spacing;
        mRatio = ratio;
        final List<GridPatternGroupDefinition> definitions =
                new ArrayList<GridPatternGroupDefinition>(groups.size());
        final List<PatternViewportEngine.GroupSpec> groupSpecs =
                new ArrayList<PatternViewportEngine.GroupSpec>(groups.size());
        final PatternGroupUnits[] templateUnits = new PatternGroupUnits[groups.size()];
        for (int i = 0; i < groups.size(); i++) {
            final GridPatternGroupDefinition snapshot =
                    new GridPatternGroupDefinition(groups.get(i), mVertical);
            if (snapshot.getNumberOfItems() == 0) {
                throw new IllegalArgumentException("Pattern groups must contain drawable tiles");
            }
            definitions.add(snapshot);
            groupSpecs.add(SectionBridge.toGroupSpec(snapshot, mVertical));
            templateUnits[i] = SectionBridge.toGroupUnits(snapshot, mVertical);
        }
        final PatternViewportEngine.Template engineTemplate =
                PatternViewportEngine.Template.of(mVertical, groupSpecs);
        mSectionBridge = new SectionBridge(mVertical, definitions, mPoster);
        mSectionCache =
                new PatternSectionIndexCache(
                        mVertical,
                        mSpacing,
                        mRatio,
                        engineTemplate,
                        templateUnits,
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
        if (mPolicyAnchor == null
                && mPendingPosition == RecyclerView.NO_POSITION
                && !isSmoothScrolling()) {
            mPolicyAnchor =
                    RecyclerPolicyAnchor.capture(
                            mHost.get(), this, mCallbacks, mLaidOutViewport, mPinnedHeader);
            mPolicyAnchorAwaitingData = false;
        }
        mCommittedScenes = null;
        mSectionCache.setSectionLayoutLookup(lookup);
        requestLayout();
    }

    /**
     * Follows Android layout direction for horizontal patterns; changing direction keeps the
     * logical anchor.
     *
     * @param enabled {@code true} to mirror horizontal progression in RTL layouts
     */
    public void setUseLogicalDirection(final boolean enabled) {
        if (mVertical || mUseLogicalDirection == enabled) return;
        mUseLogicalDirection = enabled;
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
        if (mFocusKeyline != null) mFocusKeyline.cancelAlignment();
        mFocusKeyline =
                alignment == null
                        ? null
                        : new PatternFocusKeyline(mCallbacks, alignment, mReducedMotion);
        if (mFocusKeyline != null) {
            mFocusKeyline.scheduleOrAwaitIdle(mHost.get());
        }
    }

    /**
     * Places increasing adapter positions toward the physical top or left.
     *
     * @param reverse {@code true} to lay out items in reverse physical order
     */
    public void setReverseLayout(final boolean reverse) {
        if (mRequestedReverse == reverse) return;
        mRequestedReverse = reverse;
        resetOrder();
    }

    /**
     * Starts at the last group and aligns short content to the end of the layout.
     *
     * @param enabled {@code true} to anchor content at the end of the viewport
     */
    public void setStackFromEnd(final boolean enabled) {
        if (mStackFromEnd == enabled) return;
        mStackFromEnd = enabled;
        resetOrder();
    }

    private void resetOrder() {
        final RecyclerView host = mHost.get();
        if (host != null) host.stopScroll();
        mCommittedScenes = null;
        clearPolicyAnchor();
        mPendingPosition = RecyclerView.NO_POSITION;
        mPendingEdge = null;
        mInitialAnchor = true;
        requestLayout();
    }

    private void clearPolicyAnchor() {
        mPolicyAnchor = null;
        mPolicyAnchorAwaitingData = false;
    }

    @Override
    public boolean onRequestChildFocus(
            final RecyclerView parent,
            final RecyclerView.State state,
            final View child,
            final View focused) {
        mFocusMemory.rememberChild(parent, this, child, focused);
        if (mFocusKeyline == null || focused == null || parent.isInTouchMode()) {
            return super.onRequestChildFocus(parent, state, child, focused);
        }
        if (mFocusKeyline.isPivotScrolling() || isSmoothScrolling()) {
            finishRequest(ScrollCompletion.Outcome.INTERRUPTED);
            mFocusKeyline.clearPivotScrolling();
            parent.stopScroll();
        }
        mFocusKeyline.request(parent);
        return true;
    }

    @Override
    public boolean onAddFocusables(
            final RecyclerView recyclerView,
            final ArrayList<View> views,
            final int direction,
            final int focusableMode) {
        if (!recyclerView.hasFocus() && !recyclerView.isInTouchMode() && mFocusMemory.hasMemory()) {
            final View target = rememberedFocusTarget(recyclerView);
            if (target != null) {
                final int before = views.size();
                target.addFocusables(views, direction, focusableMode);
                if (views.size() > before) return true;
            }
        }
        return super.onAddFocusables(recyclerView, views, direction, focusableMode);
    }

    private View rememberedFocusTarget(final RecyclerView host) {
        if (host.getDescendantFocusability() == ViewGroup.FOCUS_BLOCK_DESCENDANTS
                || mLaidOutViewport.isEmpty()) return null;
        final View heading = pinnedExposureView();
        final View target =
                mFocusMemory.findTarget(
                        host,
                        currentAdapter(),
                        this,
                        mCount,
                        mCallbacks,
                        heading == null ? mLaidOutViewport : null);
        if (target == null || heading == null) return target;

        // A pinned heading may completely cover the part of a body control inside the viewport.
        // In that case let normal focus search offer other visible controls.
        final Rect visible = new Rect();
        target.getDrawingRect(visible);
        host.offsetDescendantRectToMyCoords(target, visible);
        if (!visible.intersect(mLaidOutViewport)) return null;
        if (findContainingItemView(target) == heading) return target;
        return heading.getLeft() <= visible.left
                        && heading.getTop() <= visible.top
                        && heading.getRight() >= visible.right
                        && heading.getBottom() >= visible.bottom
                ? null
                : target;
    }

    @Override
    public boolean requestChildRectangleOnScreen(
            final RecyclerView parent,
            final View child,
            final Rect rect,
            final boolean immediate,
            final boolean focusedChildVisible) {
        final int clearance =
                PatternFocusNavigator.pinnedHeaderClearanceFor(
                        this, mPinnedHeader, child, mOffset, viewport());
        if (clearance <= 0) {
            return super.requestChildRectangleOnScreen(
                    parent, child, rect, immediate, focusedChildVisible);
        }
        return PatternFocusNavigator.requestChildRectangleClearingHeader(
                this,
                parent,
                child,
                rect,
                immediate,
                focusedChildVisible,
                mVertical,
                mReverseLayout,
                clearance);
    }

    @Override
    public void onAttachedToWindow(final RecyclerView host) {
        super.onAttachedToWindow(host);
        mAccessibility.attach(host);
        mReducedMotion.attach(host);
        mSectionBridge.attach(host);
        rememberHost(host);
        updateAdapter(host.getAdapter());
    }

    private void rememberHost(final RecyclerView host) {
        final RecyclerView previous = mHost.get();
        if (previous == host) return;
        if (previous != null) {
            clearPolicyAnchor();
            mLaidOutViewport.setEmpty();
        }
        mHost = new WeakReference<RecyclerView>(host);
        viewportChanged();
    }

    @Override
    public void onDetachedFromWindow(
            final RecyclerView host, final RecyclerView.Recycler recycler) {
        finishRequest(ScrollCompletion.Outcome.INTERRUPTED);
        if (mPolicyAnchor != null) mPolicyAnchor = RecyclerPolicyAnchor.read(mPolicyAnchor.save());
        mAccessibility.detach();
        mReducedMotion.detach();
        mSectionBridge.detach(host);
        mHasPreLayoutBounds = false;
        if (mFocusKeyline != null) {
            mFocusKeyline.clearPivotScrolling();
            mFocusKeyline.cancelAlignment();
        }
        viewportChanged();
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
        finishRequest(ScrollCompletion.Outcome.INTERRUPTED);
        mItemVersion++;
        mCommittedScenes = null;
        if (mAdapter != null) {
            clearPolicyAnchor();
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
        return !mVertical;
    }

    @Override
    public boolean canScrollVertically() {
        return mVertical;
    }

    @Override
    public boolean supportsPredictiveItemAnimations() {
        return !mInitialAnchor
                && currentEngine() != null
                && mSectionCache.isCommittedVersionCurrent()
                && mReverseLayout == desiredReverseLayout()
                && mPendingPosition == RecyclerView.NO_POSITION
                && mRestoredTile == RecyclerView.NO_POSITION
                && !mSectionCache.hasLookup()
                && mPolicyAnchor == null
                && !mSectionCache.isRecoveringSectionAnchor();
    }

    @Override
    public void onLayoutChildren(
            final RecyclerView.Recycler recycler, final RecyclerView.State state) {
        final boolean preLayout = state.isPreLayout();
        final int previousCount = mCount;
        mCount = state.getItemCount();
        int preLayoutAnchorPosition = RecyclerView.NO_POSITION;
        int preLayoutAnchorInset = 0;
        if (preLayout && mCount > 0) {
            final Rect decor = new Rect();
            for (int index = 0; index < getChildCount(); index++) {
                final View child = getChildAt(index);
                if (child == null) continue;
                final int pos = getPosition(child);
                if (pos < 0 || pos >= mCount) continue;
                getDecoratedBoundsWithMargins(child, decor);
                preLayoutAnchorPosition = pos;
                preLayoutAnchorInset = leadingInset(decor);
                break;
            }
        }
        resolveLayoutDirection();
        final RecyclerView previousHost = mHost.get();
        if (previousHost != null && previousHost.getLayoutManager() != this) {
            mHost.clear();
            updateAdapter(null);
        }
        if (!preLayout
                && (mSectionCache.hasLookup() || mPolicyAnchor != null)
                && mCount > 0
                && (mHost.get() == null || currentAdapter() == null)) {
            // A detached host may install its adapter before this manager. AndroidX supplies
            // neither an attach nor an adapter-change callback in that order.
            final View first = recycler.getViewForPosition(Math.min(mCount - 1, mAnchor));
            addView(first);
            final RecyclerView host = (RecyclerView) first.getParent();
            rememberHost(host);
            updateAdapter(host.getAdapter());
        }
        final RecyclerView host = mHost.get();
        final boolean ownedKeyboard = !preLayout && host != null && host.hasFocus();
        mSectionBridge.clearHeadingZ();
        detachAndScrapAttachedViews(recycler);
        if (mCount == 0) {
            if (preLayout) return;
            // Preserve restored policy anchor across initial async/Paging 3 empty frames,
            // while resetting cleanly on live non-empty -> empty transitions.
            if (!mPolicyAnchorAwaitingData && previousCount > 0) {
                clearPolicyAnchor();
            }
            mLaidOutViewport.setEmpty();
            mSectionBridge.clearDecorations();
            mCommittedScenes = null;
            mSectionCache.clearForEmpty();
            mPinnedHeader = null;
            mHasPreLayoutBounds = false;
            mContent = 0L;
            mOffset = 0L;
            mAccessibility.finishLayout();
            viewportChanged();
            return;
        }
        final int savedAnchor = mAnchor;
        final long savedRemainder = mRemainder;
        final long savedOffset = mOffset;
        final boolean savedInitialAnchor = mInitialAnchor;
        final int savedPendingPosition = mPendingPosition;
        final Integer savedPendingEdge = mPendingEdge;
        final int savedRestoredTile = mRestoredTile;
        final int breadth =
                Math.max(
                        0,
                        mVertical
                                ? getWidth() - getPaddingLeft() - getPaddingRight()
                                : getHeight() - getPaddingTop() - getPaddingBottom());
        final PatternSectionIndexCache.Snapshot priorSnapshot = mSectionCache.layoutSnapshot();
        mAnchor =
                mSectionCache.measureAndCommit(
                        mCount, breadth, isAttachedToWindow(), host, currentAdapter(), mAnchor);
        final PatternSectionIndexCache.Snapshot snapshot = mSectionCache.layoutSnapshot();
        if (snapshot != priorSnapshot) {
            mCommittedScenes = null;
        }
        mMeasuredBreadth = breadth;
        final PatternViewportEngine engine = snapshot.engine();
        mContent = engine.totalLength();
        final int last = mCount - 1;
        final RecyclerPolicyAnchor policy =
                !preLayout && mSectionCache.isCommittedVersionCurrent() ? mPolicyAnchor : null;
        final int policyPosition =
                policy == null
                        ? RecyclerView.NO_POSITION
                        : policy.resolve(currentAdapter(), mCount);
        final boolean placingTile = !preLayout && mPendingPosition != RecyclerView.NO_POSITION;
        if (preLayout) {
            mOffset =
                    preLayoutAnchorPosition != RecyclerView.NO_POSITION
                            ? clamp(
                                    engine.tileStart(preLayoutAnchorPosition)
                                            - preLayoutAnchorInset)
                            : clamp(savedOffset);
        } else if (placingTile) {
            final int position = Math.min(last, mPendingPosition);
            long leading = engine.tileStart(position);
            if (mPendingEdge != null) {
                leading =
                        mReverseLayout
                                ? engine.tileEnd(position) - viewport() + mPendingEdge
                                : leading - mPendingEdge;
            }
            mOffset = clamp(leading);
            mPendingPosition = RecyclerView.NO_POSITION;
            mPendingEdge = null;
        } else if (mInitialAnchor) {
            mOffset = clamp(mStackFromEnd ? mContent : 0L);
        } else {
            final int anchor = Math.min(last, mAnchor);
            mOffset = clamp(engine.groupStartPixel(engine.groupForPosition(anchor)) + mRemainder);
            if (policy != null) {
                mOffset = policy.offset(policyPosition, engine, viewport(), mOffset);
            }
        }
        final int viewportSize = viewport();
        if (preLayout) {
            mPreLayoutVisibleStart = mVertical ? getPaddingTop() : getPaddingLeft();
            mPreLayoutVisibleEnd =
                    mVertical ? getHeight() - getPaddingBottom() : getWidth() - getPaddingRight();
            mHasPreLayoutBounds = true;
            mPinnedHeader = engine.pinnedHeaderAt(mOffset);
            fill(recycler, mOffset, mOffset + viewportSize, true);
            final long extraSpace = removedExtent(engine, viewportSize);
            if (extraSpace > 0L) {
                final long extendedStart = Math.max(0L, mOffset - extraSpace);
                final long extendedEnd = Math.min(mContent, mOffset + viewportSize + extraSpace);
                if (extendedEnd > extendedStart) fill(recycler, extendedStart, extendedEnd, true);
            }
            mAnchor = savedAnchor;
            mRemainder = savedRemainder;
            mOffset = savedOffset;
            mInitialAnchor = savedInitialAnchor;
            mPendingPosition = savedPendingPosition;
            mPendingEdge = savedPendingEdge;
            mRestoredTile = savedRestoredTile;
            return;
        }
        mInitialAnchor = false;
        mPinnedHeader = engine.pinnedHeaderAt(mOffset);
        fill(recycler, mOffset, mOffset + viewportSize, false);
        if (state.willRunPredictiveAnimations() && viewportSize > 0) {
            layoutDisappearingScrap(recycler, engine);
        }
        mHasPreLayoutBounds = false;
        if (viewportSize > 0) mAccessibility.finishLayout();
        mLaidOutViewport.set(
                getPaddingLeft(),
                getPaddingTop(),
                getWidth() - getPaddingRight(),
                getHeight() - getPaddingBottom());
        if (!mSectionCache.isCommittedVersionCurrent()) {
            mSectionCache.scheduleRetryLayout();
        } else if (policy != null && policy == mPolicyAnchor) {
            clearPolicyAnchor();
            mFocusMemory.setRestorePending(false);
            policy.restoreFocus(host, this, mLaidOutViewport, ownedKeyboard, policyPosition);
        } else if (mFocusMemory.isRestorePending() && host != null && !mLaidOutViewport.isEmpty()) {
            mFocusMemory.setRestorePending(false);
            if (ownedKeyboard || host.hasFocus() || host.getRootView().findFocus() == null) {
                final View target = rememberedFocusTarget(host);
                if (target != null && !target.isFocused()) target.requestFocus();
            }
        }
        rememberAnchor();
        mRestoredTile = RecyclerView.NO_POSITION;
        if (mFocusKeyline != null && host != null) {
            mFocusKeyline.afterLayout(host);
            // Reattaching a scrap view can report its existing focus as a new request.
            if (placingTile) mFocusKeyline.cancelAlignment();
        }
        final int heading = mAccessibility.pendingChapterHeading(chapterSnapshotToken());
        if (heading >= 0) {
            mAccessibility.onChapterArrived(
                    engine.firstPositionInGroup(currentGroup(engine)),
                    findViewByPosition(heading),
                    mSectionBridge);
        }
    }

    private long removedExtent(final PatternViewportEngine engine, final int viewportSize) {
        if (viewportSize <= 0) return 0L;
        final RecyclerView.Adapter<?> adapter = currentAdapter();
        final int insertedDelta =
                adapter != null ? Math.max(0, adapter.getItemCount() - mCount) : 0;
        final Rect decor = new Rect();
        long extra = 0L;
        for (int index = 0; index < getChildCount(); index++) {
            final View child = getChildAt(index);
            if (child == null) continue;
            final RecyclerView.LayoutParams params =
                    (RecyclerView.LayoutParams) child.getLayoutParams();
            if (params == null) continue;
            boolean vacated = params.isItemRemoved();
            if (!vacated) {
                final int layoutPosition = params.getViewLayoutPosition();
                final int adapterPosition = params.getAbsoluteAdapterPosition();
                if (adapterPosition != RecyclerView.NO_POSITION
                        && (adapterPosition < layoutPosition
                                || adapterPosition - layoutPosition > insertedDelta)) {
                    if (adapterPosition >= mCount) {
                        vacated = true;
                    } else {
                        final long start = engine.tileStart(adapterPosition);
                        final long end = engine.tileEnd(adapterPosition);
                        vacated = end <= mOffset || start >= mOffset + viewportSize;
                    }
                }
            }
            if (!vacated) continue;
            getDecoratedBoundsWithMargins(child, decor);
            final int extent = mVertical ? decor.height() : decor.width();
            extra += Math.max(0, extent) + (long) mSpacing;
            if (extra >= viewportSize) return viewportSize;
        }
        return extra;
    }

    private void layoutDisappearingScrap(
            final RecyclerView.Recycler recycler, final PatternViewportEngine engine) {
        final List<RecyclerView.ViewHolder> scrapList = recycler.getScrapList();
        final Rect decor = new Rect();
        for (int index = scrapList.size() - 1; index >= 0; index--) {
            final RecyclerView.ViewHolder holder = scrapList.get(index);
            final View scrap = holder.itemView;
            final RecyclerView.LayoutParams params =
                    (RecyclerView.LayoutParams) scrap.getLayoutParams();
            if (params == null || params.isItemRemoved()) continue;
            final int position = params.getViewLayoutPosition();
            if (position < 0 || position >= mCount) continue;
            if (mHasPreLayoutBounds) {
                getDecoratedBoundsWithMargins(scrap, decor);
                final int scrapStart = mVertical ? decor.top : decor.left;
                final int scrapEnd = mVertical ? decor.bottom : decor.right;
                if (scrapEnd <= mPreLayoutVisibleStart || scrapStart >= mPreLayoutVisibleEnd) {
                    continue;
                }
            }
            addDisappearingView(scrap);
            final long rawMain = engine.tileStart(position) - mOffset;
            final int mainEdge =
                    (int)
                            Math.max(
                                    MIN_DISAPPEARING_OFFSET,
                                    Math.min(MAX_DISAPPEARING_OFFSET, rawMain));
            layoutTile(
                    scrap,
                    engine.tileWidth(position),
                    engine.tileHeight(position),
                    mainEdge,
                    engine.tileCrossStart(position));
        }
    }

    private void fill(
            final RecyclerView.Recycler recycler,
            final long windowStart,
            final long windowEnd,
            final boolean preLayout) {
        final PatternSectionIndexCache.Snapshot snapshot = mSectionCache.layoutSnapshot();
        final PatternViewportEngine engine = snapshot != null ? snapshot.engine() : null;
        if (viewport() == 0 || engine == null) {
            mSectionBridge.clearDecorations();
            return;
        }
        // Snapshot the visible slice before invoking user bind/attach callbacks so re-entrant
        // queries cannot overwrite the engine's internal visible buffer.
        final int visibleCount = mVisibleSlice.capture(engine, windowStart, windowEnd, mOffset);
        // Actual heading views follow the adapter-sorted body views in drawing and hit-test
        // order. Keeping this partition as they enter and leave the pin avoids detaching focus.
        int bodies = getChildCount();
        while (engine.hasPinnedHeaders()
                && bodies > 0
                && engine.isPinnedHeaderGroup(
                        engine.groupForPosition(getPosition(getChildAt(bodies - 1))))) {
            bodies--;
        }
        int heading = bodies;
        View pinned = null;
        if (mPinnedHeader != null) {
            final int at = insertionIndex(heading, getChildCount(), mPinnedHeader.position());
            pinned =
                    placeHeading(
                            recycler,
                            engine,
                            at,
                            mPinnedHeader.position(),
                            mPinnedHeader.placedStart(mOffset),
                            preLayout);
        }
        int child = 0;
        for (int slot = 0; slot < visibleCount; slot++) {
            final int position = mVisibleSlice.position(slot);
            if (mVisibleSlice.isPinnedHeading(slot)) {
                heading = insertionIndex(heading, getChildCount(), position);
                if (mPinnedHeader == null || position != mPinnedHeader.position()) {
                    placeHeading(
                            recycler,
                            engine,
                            heading,
                            position,
                            mOffset + mVisibleSlice.mainEdge(slot),
                            preLayout);
                }
                heading++;
                continue;
            }
            child = insertionIndex(child, bodies, position);
            final View retained = child < bodies ? getChildAt(child) : null;
            if (retained == null || getPosition(retained) != position) {
                final View entering = mAccessibility.obtain(recycler, position, preLayout);
                addView(entering, child);
                bodies++;
                heading++;
                layoutTile(
                        entering,
                        mVisibleSlice.width(slot),
                        mVisibleSlice.height(slot),
                        mVisibleSlice.mainEdge(slot),
                        mVisibleSlice.crossEdge(slot));
            }
            child++;
        }
        if (pinned != null) mSectionBridge.placeHeadingZ((ViewGroup) pinned.getParent(), pinned);
        mSectionBridge.commitDecorations(
                snapshot, mMeasuredBreadth, mSpacing, mRatio, mOffset, pinned, mReverseLayout);
    }

    private int insertionIndex(int child, final int end, final int position) {
        while (child < end && getPosition(getChildAt(child)) < position) child++;
        return child;
    }

    private View placeHeading(
            final RecyclerView.Recycler recycler,
            final PatternViewportEngine engine,
            final int childIndex,
            final int position,
            final long contentStart,
            final boolean preLayout) {
        final int mainEdge = (int) (contentStart - mOffset);
        final View heading = getChildAt(childIndex);
        if (heading == null || getPosition(heading) != position) {
            final View entering = mAccessibility.obtain(recycler, position, preLayout);
            addView(entering, childIndex);
            layoutTile(
                    entering,
                    engine.tileWidth(position),
                    engine.tileHeight(position),
                    mainEdge,
                    engine.tileCrossStart(position));
            return entering;
        }
        final Rect decor = new Rect();
        getDecoratedBoundsWithMargins(heading, decor);
        if (mVertical) {
            heading.offsetTopAndBottom(
                    getPaddingTop() + physicalStart(mainEdge, decor.height()) - decor.top);
        } else {
            heading.offsetLeftAndRight(
                    getPaddingLeft() + physicalStart(mainEdge, decor.width()) - decor.left);
        }
        return heading;
    }

    private void layoutTile(
            final View child,
            final int tileWidth,
            final int tileHeight,
            final int mainEdge,
            final int crossEdge) {
        final Rect decor = new Rect();
        calculateItemDecorationsForChild(child, decor);
        final RecyclerView.LayoutParams params =
                (RecyclerView.LayoutParams) child.getLayoutParams();
        final int width =
                Math.max(
                        0,
                        tileWidth
                                - decor.left
                                - decor.right
                                - params.leftMargin
                                - params.rightMargin);
        final int height =
                Math.max(
                        0,
                        tileHeight
                                - decor.top
                                - decor.bottom
                                - params.topMargin
                                - params.bottomMargin);
        child.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        final int left =
                getPaddingLeft() + (mVertical ? crossEdge : physicalStart(mainEdge, tileWidth));
        final int top =
                getPaddingTop() + (mVertical ? physicalStart(mainEdge, tileHeight) : crossEdge);
        layoutDecoratedWithMargins(child, left, top, left + tileWidth, top + tileHeight);
    }

    @Override
    public int scrollHorizontallyBy(
            final int dx, final RecyclerView.Recycler recycler, final RecyclerView.State state) {
        return mVertical ? 0 : scroll(dx, recycler);
    }

    @Override
    public int scrollVerticallyBy(
            final int dy, final RecyclerView.Recycler recycler, final RecyclerView.State state) {
        return mVertical ? scroll(dy, recycler) : 0;
    }

    private int scroll(final int distance, final RecyclerView.Recycler recycler) {
        final PatternViewportEngine engine = currentEngine();
        if (mCount == 0 || engine == null) return 0;
        final long previousOffset = mOffset;
        final long destination = scrollDestination(distance);
        final int consumed = (int) ((destination - previousOffset) * orderSign());
        if (consumed == 0) return 0;
        mOffset = destination;
        final PatternPinnedHeader next = engine.pinnedHeaderAt(mOffset);
        if (mPinnedHeader != next) mSectionBridge.clearHeadingZ();
        mPinnedHeader = next;
        final RecyclerView host = mHost.get();
        final View focusedChild = host != null ? host.getFocusedChild() : null;
        final int viewportSize = viewport();
        for (int index = getChildCount() - 1; index >= 0; index--) {
            final View row = getChildAt(index);
            final int position = getPosition(row);
            if (!isPositionVisible(position)
                    && !PatternFocusNavigator.isFocusedCandidateMovingTowardViewport(
                            row,
                            focusedChild,
                            position,
                            engine,
                            mCount,
                            previousOffset,
                            destination,
                            viewportSize)) {
                removeAndRecycleViewAt(index, recycler);
            }
        }
        if (mVertical) offsetChildrenVertical(-consumed);
        else offsetChildrenHorizontal(-consumed);
        fill(recycler, mOffset, mOffset + viewportSize, false);
        rememberAnchor();
        return consumed;
    }

    @Override
    public void collectInitialPrefetchPositions(
            final int itemCount, final LayoutPrefetchRegistry registry) {
        if (itemCount == 0) return;
        final int target =
                mPendingPosition == RecyclerView.NO_POSITION ? mRestoredTile : mPendingPosition;
        final PatternSectionIndexCache.Snapshot snapshot =
                target == RecyclerView.NO_POSITION
                        ? mSectionCache.resolveRequested(
                                itemCount,
                                isAttachedToWindow(),
                                mHost.get(),
                                currentAdapter(),
                                false)
                        : null;
        PatternPrefetchPlanner.collectInitial(
                itemCount,
                target,
                mInitialAnchor,
                mStackFromEnd,
                mAnchor,
                mVertical,
                snapshot != null ? snapshot.engine() : null,
                snapshot,
                registry);
    }

    @Override
    public void collectAdjacentPrefetchPositions(
            final int dx,
            final int dy,
            final RecyclerView.State state,
            final LayoutPrefetchRegistry registry) {
        final int distance = mVertical ? dy : dx;
        final PatternViewportEngine engine = currentEngine();
        if (distance == 0 || engine == null || !canUseAdjacentGeometry(state)) return;
        PatternPrefetchPlanner.collectAdjacent(
                this,
                engine,
                distance,
                mVertical,
                mReverseLayout,
                mOffset,
                mContent,
                viewport(),
                registry);
    }

    private boolean canUseAdjacentGeometry(final RecyclerView.State state) {
        return mCount > 0
                && !state.isPreLayout()
                && state.getItemCount() == mCount
                && mSectionCache.isCommittedVersionCurrent()
                && (!mSectionCache.hasLookup()
                        || !mSectionCache.isSectionDataPending(
                                isAttachedToWindow(), mHost.get(), currentAdapter()))
                && mPendingPosition == RecyclerView.NO_POSITION;
    }

    boolean mediaPositions(
            final RecyclerView host, final int direction, final LayoutPrefetchRegistry registry) {
        final PatternViewportEngine engine = currentEngine();
        if (mHost.get() != host
                || host.hasPendingAdapterUpdates()
                || host.isLayoutRequested()
                || host.isComputingLayout()
                || mCount == 0
                || engine == null
                || !mSectionCache.isCommittedVersionCurrent()
                || mPendingPosition != RecyclerView.NO_POSITION
                || (mSectionCache.hasLookup()
                        && mSectionCache.isSectionDataPending(
                                isAttachedToWindow(), host, currentAdapter()))) {
            return false;
        }
        PatternPrefetchPlanner.collectAdjacent(
                this,
                engine,
                direction == 0 ? orderSign() : direction,
                mVertical,
                mReverseLayout,
                mOffset,
                mContent,
                viewport(),
                registry);
        return true;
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
        return mPinnedHeader == null ? null : findViewByPosition(mPinnedHeader.position());
    }

    boolean isPositionVisible(final int position) {
        final PatternViewportEngine engine = currentEngine();
        if (engine == null || position < 0 || position >= mCount || viewport() == 0) return false;
        if (mPinnedHeader != null && position == mPinnedHeader.position()) return true;
        final long start = engine.tileStart(position) - mOffset;
        final long end = engine.tileEnd(position) - mOffset;
        return end > 0L && start < viewport();
    }

    boolean isPinnedHeaderOriginOffScreen(final int position) {
        return mPinnedHeader != null
                && position == mPinnedHeader.position()
                && mOffset > mPinnedHeader.naturalStart();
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
        if (mFocusKeyline != null) {
            mFocusKeyline.clearPivotScrolling();
            mFocusKeyline.cancelAlignment();
        }
        if (mScrollRequest != null) {
            finishRequest(ScrollCompletion.Outcome.REPLACED);
            final RecyclerView host = mHost.get();
            if (host != null) host.stopScroll();
        }
        mPendingEdge = edgeFromPadding;
        clearPolicyAnchor();
        mPendingPosition = Math.max(0, position);
        requestLayout();
    }

    /**
     * Exact pixel offset of the finite pattern, or UNKNOWN_SCROLL_OFFSET before a committed layout.
     *
     * @return signed scroll offset in pixels, or {@link
     *     mobi.parchment.widget.adapterview.AbstractAdapterView#UNKNOWN_SCROLL_OFFSET}
     */
    public long getScrollOffsetPixels() {
        final RecyclerView host = mHost.get();
        if (host == null
                || !host.isAttachedToWindow()
                || host.getLayoutManager() != this
                || host.hasPendingAdapterUpdates()
                || host.isComputingLayout()
                || currentEngine() == null
                || !mSectionCache.isCommittedVersionCurrent()) {
            return UNKNOWN_SCROLL_OFFSET;
        }
        return mReverseLayout ? -mOffset : mOffset;
    }

    /**
     * A snapshot of the committed padded viewport, visible endpoints and motion.
     *
     * @return immutable viewport snapshot, or {@link ViewportState#EMPTY} when unavailable
     */
    public ViewportState getViewportState() {
        final RecyclerView host = mHost.get();
        if (host == null
                || !host.isAttachedToWindow()
                || host.getLayoutManager() != this
                || !host.isLaidOut()
                || host.hasPendingAdapterUpdates()
                || host.isLayoutRequested()
                || host.isComputingLayout()
                || (mCount != 0
                        && (currentEngine() == null
                                || !mSectionCache.isCommittedVersionCurrent()))) {
            return ViewportState.EMPTY;
        }
        int first = RecyclerView.NO_POSITION;
        int last = RecyclerView.NO_POSITION;
        int edge = 0;
        for (int i = 0; i < getChildCount(); i++) {
            final View child = getChildAt(i);
            final int position = getPosition(child);
            if (!isPositionVisible(position)) continue;
            if (first == RecyclerView.NO_POSITION || position < first) {
                first = position;
                edge =
                        mVertical
                                ? child.getTop() - getPaddingTop()
                                : child.getLeft() - getPaddingLeft();
            }
            last = Math.max(last, position);
        }
        final int width = Math.max(0, getWidth() - getPaddingLeft() - getPaddingRight());
        final int height = Math.max(0, getHeight() - getPaddingTop() - getPaddingBottom());
        final int state = host.getScrollState();
        final ScrollState motion =
                state == RecyclerView.SCROLL_STATE_DRAGGING
                        ? ScrollState.dragging
                        : state == RecyclerView.SCROLL_STATE_SETTLING
                                ? ScrollState.settling
                                : ScrollState.idle;
        mViewportState =
                ViewportObservers.capture(
                        mViewportState,
                        first,
                        last,
                        edge,
                        mCount,
                        width,
                        height,
                        mCount == 0 ? UNKNOWN_SCROLL_OFFSET : getScrollOffsetPixels(),
                        mVertical,
                        motion);
        return mViewportState;
    }

    /**
     * Registers a listener notified when the committed viewport snapshot changes.
     *
     * @param listener viewport observer to add
     */
    public void addOnViewportChangedListener(final OnViewportChangedListener listener) {
        if (listener == null) return;
        if (mViewportObservers == null) {
            mViewportObservers = new ViewportObservers(mCallbacks);
        }
        mViewportObservers.add(mHost.get(), listener);
    }

    /**
     * Unregisters a previously added viewport observer.
     *
     * @param listener viewport observer to remove
     */
    public void removeOnViewportChangedListener(final OnViewportChangedListener listener) {
        if (mViewportObservers != null) mViewportObservers.remove(listener);
    }

    private void viewportChanged() {
        if (mViewportObservers != null) mViewportObservers.changed(mHost.get());
    }

    @Override
    public void startSmoothScroll(final RecyclerView.SmoothScroller scroller) {
        if (mFocusKeyline != null) {
            mFocusKeyline.clearPivotScrolling();
            mFocusKeyline.cancelAlignment();
        }
        final int target = scroller.getTargetPosition();
        if (mScrollRequest != null && !mScrollRequest.owns(scroller)) {
            finishRequest(ScrollCompletion.Outcome.REPLACED);
        }
        if (target != RecyclerView.NO_POSITION
                && mAccessibility.pendingChapterHeading(chapterSnapshotToken()) >= 0) {
            mAccessibility.clearChapterNavigation();
            mPendingPosition = RecyclerView.NO_POSITION;
            mPendingEdge = null;
        }
        super.startSmoothScroll(scroller);
        mSmoothItemTarget = target;
    }

    @Override
    public void onScrollStateChanged(final int state) {
        super.onScrollStateChanged(state);
        if (mScrollRequest != null) mScrollRequest.stateChanged(state);
        if (mFocusKeyline != null) mFocusKeyline.onScrollStateChanged(state, mHost.get());
        viewportChanged();
        if (state != RecyclerView.SCROLL_STATE_SETTLING || !isSmoothScrolling()) {
            mSmoothItemTarget = RecyclerView.NO_POSITION;
        }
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
        final RecyclerView host = mHost.get();
        if (host == null
                || !host.isAttachedToWindow()
                || host.getLayoutManager() != this
                || host.isLayoutSuppressed()
                || host.getScrollState() == RecyclerView.SCROLL_STATE_DRAGGING
                || host.getAdapter() == null) {
            return false;
        }
        final int count = host.getAdapter().getItemCount();
        if (count == 0) return false;
        final int target = Math.max(0, Math.min(position, count - 1));
        if (completion == null) {
            host.smoothScrollToPosition(target);
            return true;
        }
        finishRequest(ScrollCompletion.Outcome.REPLACED);
        mScrollRequest = new PatternScrollRequest(mCallbacks, host, target, completion, mPoster);
        mScrollRequest.start();
        return true;
    }

    @Override
    public void smoothScrollToPosition(
            final RecyclerView host, final RecyclerView.State state, final int position) {
        if (state.getItemCount() == 0) return;
        clearPolicyAnchor();
        final LinearSmoothScroller scroller = new LinearSmoothScroller(host.getContext());
        scroller.setTargetPosition(Math.max(0, Math.min(position, state.getItemCount() - 1)));
        startSmoothScroll(scroller);
    }

    @Override
    public PointF computeScrollVectorForPosition(final int position) {
        final PatternViewportEngine engine = currentEngine();
        if (mCount == 0 || engine == null) return null;
        final int target = Math.max(0, Math.min(mCount - 1, position));
        final int direction = orderSign() * Long.compare(engine.tileStart(target), mOffset);
        return new PointF(mVertical ? 0 : direction, mVertical ? direction : 0);
    }

    @Override
    public Parcelable onSaveInstanceState() {
        final Bundle state = new Bundle();
        if (!mInitialAnchor) {
            state.putInt(POSITION, mAnchor);
            state.putLong(REMAINDER, mRemainder);
        }
        state.putInt("pending", mPendingPosition);
        if (mPendingPosition != RecyclerView.NO_POSITION && mPendingEdge != null) {
            state.putInt("pendingEdge", mPendingEdge);
        }
        int tile = mRestoredTile;
        for (int index = 0; index < getChildCount(); index++) {
            final int position = getPosition(getChildAt(index));
            if (isPositionVisible(position)) {
                tile = position;
                break;
            }
        }
        state.putInt("tile", tile);
        final RecyclerView host = mHost.get();
        mFocusMemory.saveTo(state, host, this);
        if (mSectionCache.hasLookup() && mPendingPosition == RecyclerView.NO_POSITION) {
            final RecyclerPolicyAnchor policy =
                    mPolicyAnchor != null
                            ? mPolicyAnchor
                            : RecyclerPolicyAnchor.capture(
                                    host, this, mCallbacks, mLaidOutViewport, mPinnedHeader);
            if (policy != null) state.putBundle("policyAnchor", policy.save());
        }
        return state;
    }

    @Override
    public void onRestoreInstanceState(final Parcelable saved) {
        if (!(saved instanceof Bundle)) return;
        final Bundle state = (Bundle) saved;
        mInitialAnchor = !state.containsKey(POSITION);
        mAnchor = Math.max(0, state.getInt(POSITION));
        mRemainder = Math.max(0L, state.getLong(REMAINDER));
        if (mPendingPosition == RecyclerView.NO_POSITION) {
            mPendingPosition = state.getInt("pending", RecyclerView.NO_POSITION);
            mPendingEdge = state.containsKey("pendingEdge") ? state.getInt("pendingEdge") : null;
            if (mPendingPosition == RecyclerView.NO_POSITION) {
                mPolicyAnchor = RecyclerPolicyAnchor.read(state.getBundle("policyAnchor"));
                mPolicyAnchorAwaitingData = mPolicyAnchor != null;
            }
        }
        mRestoredTile = state.getInt("tile", RecyclerView.NO_POSITION);
        mFocusMemory.restoreFrom(state, mPendingPosition != RecyclerView.NO_POSITION);
        requestLayout();
    }

    @Override
    public void onItemsAdded(final RecyclerView host, final int position, final int count) {
        onSectionStructureChanged(host);
        if (mCount > 0 && position <= mAnchor) mAnchor += count;
        mFocusMemory.onItemsAdded(position, count);
    }

    @Override
    public void onItemsRemoved(final RecyclerView host, final int position, final int count) {
        onSectionStructureChanged(host);
        mSectionCache.onItemsRemoved(mAnchor, position, count);
        if (position <= mAnchor) mAnchor = Math.max(position, mAnchor - count);
        mFocusMemory.onItemsRemoved(position, count);
    }

    @Override
    public void onItemsMoved(
            final RecyclerView host, final int from, final int to, final int count) {
        onSectionStructureChanged(host);
        if (mAnchor >= from && mAnchor - from < count) {
            mAnchor = to + (mAnchor - from);
        } else {
            if (mAnchor >= from + count) mAnchor -= count;
            if (mAnchor >= to) mAnchor += count;
        }
        mFocusMemory.onItemsMoved(from, to, count);
    }

    @Override
    public void onItemsChanged(final RecyclerView host) {
        onSectionStructureChanged(host);
        mSectionCache.setRecoverSectionAnchor(true);
        mFocusMemory.onItemsChanged();
    }

    private void onSectionStructureChanged(final RecyclerView host) {
        mItemVersion++;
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
        if (currentEngine() == null || !canUseAdjacentGeometry(state)) return null;
        return PatternFocusNavigator.findNextOffscreenFocus(
                this,
                mCallbacks,
                focused,
                direction,
                recycler,
                state,
                mVertical,
                mReverseLayout,
                mOffset,
                mContent,
                viewport());
    }

    @Override
    public int getRowCountForAccessibility(
            final RecyclerView.Recycler recycler, final RecyclerView.State state) {
        return collectionSize(state.getItemCount(), mVertical);
    }

    @Override
    public int getColumnCountForAccessibility(
            final RecyclerView.Recycler recycler, final RecyclerView.State state) {
        return collectionSize(state.getItemCount(), !mVertical);
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(
            final RecyclerView.Recycler recycler,
            final RecyclerView.State state,
            final AccessibilityNodeInfoCompat info) {
        super.onInitializeAccessibilityNodeInfo(recycler, state, info);
        final PatternViewportEngine committed = committedAccessibilityChapters();
        final int currentFirst =
                committed != null ? committed.firstPositionInGroup(currentGroup(committed)) : 0;
        mAccessibility.describeCollection(
                mHost.get(),
                info,
                committed,
                chapterSnapshotToken(),
                currentFirst,
                mReverseLayout,
                mOffset,
                clamp(mContent));
    }

    @Override
    public boolean performAccessibilityAction(
            final RecyclerView.Recycler recycler,
            final RecyclerView.State state,
            final int action,
            final Bundle arguments) {
        if (PatternAccessibilityBridge.handlesChapterAction(action)) {
            final PatternViewportEngine committed = committedAccessibilityChapters();
            if (committed == null) return false;
            final int target =
                    mAccessibility.requestChapterAction(
                            committed,
                            chapterSnapshotToken(),
                            committed.firstPositionInGroup(currentGroup(committed)),
                            action);
            if (target < 0) return false;
            requestPosition(target, 0);
            return true;
        }
        return super.performAccessibilityAction(
                recycler,
                state,
                PatternAccessibilityBridge.resolveScrollAction(action, mReverseLayout),
                arguments);
    }

    @Override
    public void onInitializeAccessibilityNodeInfoForItem(
            final RecyclerView.Recycler recycler,
            final RecyclerView.State state,
            final View host,
            final AccessibilityNodeInfoCompat info) {
        final int position = getPosition(host);
        final int itemCount = state.getItemCount();
        if (position < 0 || position >= itemCount) return;
        final PatternSectionIndexCache.Snapshot snapshot =
                mSectionCache.accessibilitySnapshot(
                        itemCount, isAttachedToWindow(), mHost.get(), currentAdapter());
        PatternAccessibilityBridge.populateItemInfo(
                snapshot.engine(), snapshot, position, mVertical, host, info);
    }

    @Override
    public void onInitializeAccessibilityEvent(
            final RecyclerView.Recycler recycler,
            final RecyclerView.State state,
            final AccessibilityEvent event) {
        super.onInitializeAccessibilityEvent(recycler, state, event);
        PatternAccessibilityBridge.populateEventBounds(this, mCallbacks, event);
    }

    @Override
    public int computeHorizontalScrollOffset(final RecyclerView.State state) {
        return mVertical
                ? 0
                : metric(Math.max(0L, mReverseLayout ? mContent - viewport() - mOffset : mOffset));
    }

    @Override
    public int computeVerticalScrollOffset(final RecyclerView.State state) {
        return mVertical
                ? metric(Math.max(0L, mReverseLayout ? mContent - viewport() - mOffset : mOffset))
                : 0;
    }

    @Override
    public int computeHorizontalScrollRange(final RecyclerView.State state) {
        return mVertical ? 0 : metric(mContent);
    }

    @Override
    public int computeVerticalScrollRange(final RecyclerView.State state) {
        return mVertical ? metric(mContent) : 0;
    }

    @Override
    public int computeHorizontalScrollExtent(final RecyclerView.State state) {
        return mVertical ? 0 : metric(Math.min(viewport(), mContent));
    }

    @Override
    public int computeVerticalScrollExtent(final RecyclerView.State state) {
        return mVertical ? metric(Math.min(viewport(), mContent)) : 0;
    }

    long snapDistance(final int position) {
        final PatternViewportEngine engine = currentEngine();
        if (engine == null || position < 0 || position >= mCount) return 0L;
        final int group = engine.groupForPosition(position);
        if (group == engine.groupCount() - 1 && mOffset == clamp(mContent)) return 0L;
        return orderSign() * (clamp(engine.groupStartPixel(group)) - mOffset);
    }

    int flingTarget(final int direction) {
        final PatternViewportEngine engine = currentEngine();
        if (mCount == 0 || direction == 0 || engine == null) return RecyclerView.NO_POSITION;
        final int group = currentGroup(engine);
        final int last = engine.groupCount() - 1;
        if (Integer.signum(direction) == orderSign()) {
            if (group == last || mOffset == clamp(mContent)) return RecyclerView.NO_POSITION;
            return engine.firstPositionInGroup(group + 1);
        }
        if (mOffset > engine.groupStartPixel(group)) return engine.firstPositionInGroup(group);
        return group == 0 ? RecyclerView.NO_POSITION : engine.firstPositionInGroup(group - 1);
    }

    long itemVersion() {
        return mItemVersion;
    }

    int smoothItemTarget() {
        return mSmoothItemTarget;
    }

    private PatternViewportEngine currentEngine() {
        final PatternSectionIndexCache.Snapshot snapshot = mSectionCache.layoutSnapshot();
        return snapshot != null ? snapshot.engine() : null;
    }

    private int collectionSize(final int count, final boolean along) {
        if (count == 0) return 0;
        final PatternSectionIndexCache.Snapshot snapshot =
                mSectionCache.accessibilitySnapshot(
                        count, isAttachedToWindow(), mHost.get(), currentAdapter());
        return PatternAccessibilityBridge.collectionSize(snapshot.engine(), along);
    }

    private PatternViewportEngine committedAccessibilityChapters() {
        final RecyclerView host = mHost.get();
        final PatternViewportEngine engine = currentEngine();
        return host != null
                        && host.getLayoutManager() == this
                        && host.isEnabled()
                        && !host.isLayoutSuppressed()
                        && mSectionCache.hasLookup()
                        && engine != null
                        && mCount > 0
                        && mSectionCache.isCommittedVersionCurrent()
                        && !host.hasPendingAdapterUpdates()
                ? engine
                : null;
    }

    private long chapterSnapshotToken() {
        return (mSectionCache.layoutVersion() << 16) ^ mItemVersion ^ mCount;
    }

    private int viewport() {
        return Math.max(
                0,
                mVertical
                        ? getHeight() - getPaddingTop() - getPaddingBottom()
                        : getWidth() - getPaddingLeft() - getPaddingRight());
    }

    private boolean desiredReverseLayout() {
        final boolean rtl =
                mUseLogicalDirection && getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        return mRequestedReverse != rtl;
    }

    private void resolveLayoutDirection() {
        final boolean reversed = desiredReverseLayout();
        if (mReverseLayout == reversed) return;
        mReverseLayout = reversed;
        mCommittedScenes = null;
        final RecyclerView host = mHost.get();
        if (host != null
                && host.getLayoutManager() == this
                && (isSmoothScrolling()
                        || host.getScrollState() == RecyclerView.SCROLL_STATE_SETTLING)) {
            finishRequest(ScrollCompletion.Outcome.INTERRUPTED);
            host.stopScroll();
        }
    }

    private int physicalStart(final int start, final int extent) {
        return mReverseLayout ? viewport() - start - extent : start;
    }

    private int leadingInset(final Rect bounds, final Rect viewport) {
        if (mVertical) {
            return mReverseLayout ? viewport.bottom - bounds.bottom : bounds.top - viewport.top;
        }
        return mReverseLayout ? viewport.right - bounds.right : bounds.left - viewport.left;
    }

    private int leadingInset(final Rect bounds) {
        if (mVertical) {
            return mReverseLayout
                    ? (getHeight() - getPaddingBottom()) - bounds.bottom
                    : bounds.top - getPaddingTop();
        }
        return mReverseLayout
                ? (getWidth() - getPaddingRight()) - bounds.right
                : bounds.left - getPaddingLeft();
    }

    private int orderSign() {
        return mReverseLayout ? -1 : 1;
    }

    private long clamp(final long offset) {
        final long limit = mContent - viewport();
        if (limit < 0L) return mStackFromEnd ? limit : 0L;
        return Math.max(0L, Math.min(limit, offset));
    }

    private int currentGroup(final PatternViewportEngine engine) {
        return engine.groupForPixel(mOffset);
    }

    private void rememberAnchor() {
        viewportChanged();
        final PatternViewportEngine engine = currentEngine();
        if (engine == null) return;
        final int group = currentGroup(engine);
        mAnchor = engine.firstPositionInGroup(group);
        mRemainder = mOffset - engine.groupStartPixel(group);
        mSectionCache.rememberSectionAnchor(mAnchor);
    }

    private long distanceToTileStart(final int position) {
        final PatternViewportEngine engine = currentEngine();
        if (engine == null || position < 0 || position >= mCount) return 0L;
        return Math.abs(engine.tileStart(position) - mOffset);
    }

    private long scrollDestination(final int delta) {
        return clamp(mOffset + (long) orderSign() * delta);
    }

    private void finishRequest(final ScrollCompletion.Outcome outcome) {
        if (mScrollRequest != null) mScrollRequest.finish(outcome);
    }

    private int metric(final long value) {
        if (mContent <= Integer.MAX_VALUE) return (int) value;
        return (int) ((double) value / mContent * Integer.MAX_VALUE);
    }

    private static final class HostCallbacks
            implements PatternFocusKeyline.Host,
                    PatternFocusMemory.VisibilityCheck,
                    PatternFocusNavigator.SearchHost,
                    PatternSectionIndexCache.RetryHost,
                    PatternScrollRequest.Host,
                    RecyclerPolicyAnchor.LeadingInsetMeasure,
                    ViewportObservers.Source {
        private final PatternLayoutManager mOwner;

        HostCallbacks(final PatternLayoutManager owner) {
            mOwner = owner;
        }

        @Override
        public boolean isOwnedHost(final RecyclerView view) {
            return view.getLayoutManager() == mOwner;
        }

        @Override
        public boolean isVertical() {
            return mOwner.mVertical;
        }

        @Override
        public boolean isReverseLayout() {
            return mOwner.mReverseLayout;
        }

        @Override
        public boolean isSmoothScrolling() {
            return mOwner.isSmoothScrolling();
        }

        @Override
        public View pinnedHeadingView() {
            return mOwner.pinnedExposureView();
        }

        @Override
        public boolean canScrollBy(final int delta) {
            return mOwner.scrollDestination(delta) != mOwner.mOffset;
        }

        @Override
        public boolean isPositionVisible(final int position) {
            return mOwner.isPositionVisible(position);
        }

        @Override
        public void fillChunk(
                final RecyclerView.Recycler recycler,
                final long chunkStart,
                final long chunkEnd,
                final boolean preLayout) {
            mOwner.fill(recycler, chunkStart, chunkEnd, preLayout);
        }

        @Override
        public RecyclerView.Adapter<?> currentAdapter() {
            return mOwner.currentAdapter();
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

        @Override
        public RecyclerView.LayoutManager layoutManager() {
            return mOwner;
        }

        @Override
        public long distanceToTileStart(final int position) {
            return mOwner.distanceToTileStart(position);
        }

        @Override
        public long scrollDestination(final int delta) {
            return mOwner.scrollDestination(delta);
        }

        @Override
        public long snapDistance(final int position) {
            return mOwner.snapDistance(position);
        }

        @Override
        public void onScrollRequestFinished(final PatternScrollRequest request) {
            if (mOwner.mScrollRequest == request) mOwner.mScrollRequest = null;
        }

        @Override
        public int leadingInset(final Rect bounds, final Rect viewport) {
            return mOwner.leadingInset(bounds, viewport);
        }

        @Override
        public ViewportState getViewportState() {
            return mOwner.getViewportState();
        }
    }
}
