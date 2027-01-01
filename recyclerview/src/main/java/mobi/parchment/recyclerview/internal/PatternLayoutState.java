// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview.internal;

import android.graphics.Rect;
import android.os.Bundle;
import android.os.Parcelable;
import android.view.View;
import androidx.annotation.RestrictTo;
import androidx.recyclerview.widget.RecyclerView;
import mobi.parchment.engine.PatternPinnedHeader;
import mobi.parchment.engine.PatternViewportEngine;

/**
 * Owns layout configuration, scroll coordinates, anchor pose, pending jumps, saved-state
 * serialization, and adapter mutation reconciliation for {@code PatternLayoutManager}.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public final class PatternLayoutState {
    private static final String POSITION = "position";
    private static final String REMAINDER = "remainder";
    private static final String PENDING = "pending";
    private static final String PENDING_EDGE = "pendingEdge";
    private static final String TILE = "tile";
    private static final String POLICY_ANCHOR = "policyAnchor";

    final boolean mVertical;
    final int mSpacing;
    final float mRatio;
    final Rect mLaidOutViewport = new Rect();
    private final PreLayoutBackup mBackup = new PreLayoutBackup();

    private boolean mRequestedReverse;
    private boolean mUseLogicalDirection;
    boolean mReverseLayout;
    boolean mStackFromEnd;
    boolean mInitialAnchor = true;

    PatternPinnedHeader mPinnedHeader;
    RecyclerPolicyAnchor mPolicyAnchor;
    private boolean mPolicyAnchorAwaitingData;
    int mMeasuredBreadth = -1;
    long mOffset;
    long mContent;
    int mCount;
    int mAnchor;
    long mRemainder;
    int mPendingPosition = RecyclerView.NO_POSITION;
    Integer mPendingEdge;
    long mItemVersion;
    int mRestoredTile = RecyclerView.NO_POSITION;
    private int mPreLayoutVisibleStart;
    private int mPreLayoutVisibleEnd;
    boolean mHasPreLayoutBounds;

    /**
     * Creates a mutable layout state container for the supplied orientation, spacing, and ratio.
     *
     * @param vertical {@code true} for vertical scrolling, {@code false} for horizontal
     * @param spacing nonnegative inter-tile spacing in pixels
     * @param ratio positive finite height-to-width unit ratio
     */
    public PatternLayoutState(final boolean vertical, final int spacing, final float ratio) {
        mVertical = vertical;
        mSpacing = spacing;
        mRatio = ratio;
    }

    /**
     * Returns whether scrolling is vertical.
     *
     * @return {@code true} for vertical scrolling
     */
    public boolean isVertical() {
        return mVertical;
    }

    /**
     * Returns inter-tile spacing in pixels.
     *
     * @return spacing in pixels
     */
    public int spacing() {
        return mSpacing;
    }

    /**
     * Returns whether physical layout progression is reversed.
     *
     * @return {@code true} if reversed
     */
    public boolean isReverseLayout() {
        return mReverseLayout;
    }

    /**
     * Returns the committed scroll offset in content pixels.
     *
     * @return committed scroll offset
     */
    public long offset() {
        return mOffset;
    }

    /**
     * Returns total measured content length in pixels.
     *
     * @return total content length
     */
    public long content() {
        return mContent;
    }

    /**
     * Returns the item count observed by the latest layout pass.
     *
     * @return item count
     */
    public int count() {
        return mCount;
    }

    /**
     * Returns the current anchor adapter position.
     *
     * @return anchor adapter position
     */
    public int anchor() {
        return mAnchor;
    }

    /**
     * Returns whether an explicit tile jump is queued.
     *
     * @return {@code true} when a pending jump is queued
     */
    public boolean hasPendingPosition() {
        return mPendingPosition != RecyclerView.NO_POSITION;
    }

    /**
     * Returns whether a policy-switch anchor is retained.
     *
     * @return {@code true} when a policy anchor is retained
     */
    public boolean hasPolicyAnchor() {
        return mPolicyAnchor != null;
    }

    /** Clears the retained policy anchor and awaiting-data latch. */
    public void clearPolicyAnchor() {
        mPolicyAnchor = null;
        mPolicyAnchorAwaitingData = false;
    }

    /** Converts a live holder-backed policy anchor to its serializable form on detach. */
    public void detachPolicyAnchor() {
        if (mPolicyAnchor != null) {
            mPolicyAnchor = RecyclerPolicyAnchor.read(mPolicyAnchor.save());
        }
    }

    /**
     * Captures a policy anchor before a section-policy switch.
     *
     * @param host attached RecyclerView, or {@code null}
     * @param layout owning layout manager
     * @param insetMeasure leading-inset calculator
     */
    public void capturePolicyAnchor(
            final RecyclerView host,
            final RecyclerView.LayoutManager layout,
            final RecyclerPolicyAnchor.LeadingInsetMeasure insetMeasure) {
        mPolicyAnchor =
                RecyclerPolicyAnchor.capture(
                        host, layout, insetMeasure, mLaidOutViewport, mPinnedHeader);
        mPolicyAnchorAwaitingData = false;
    }

    /** Clears the committed viewport rectangle. */
    public void clearLaidOutViewport() {
        mLaidOutViewport.setEmpty();
    }

    /**
     * Returns the monotonic structural mutation version counter.
     *
     * @return structural mutation version
     */
    public long itemVersion() {
        return mItemVersion;
    }

    /** Increments the structural mutation version counter. */
    public void bumpItemVersion() {
        mItemVersion++;
    }

    /** Clears pre-layout visibility bounds. */
    public void clearPreLayoutBounds() {
        mHasPreLayoutBounds = false;
    }

    /**
     * Updates logical RTL direction following for horizontal layouts.
     *
     * @param enabled {@code true} to follow RTL layout direction
     * @return {@code true} if the setting changed
     */
    public boolean setUseLogicalDirection(final boolean enabled) {
        if (mVertical || mUseLogicalDirection == enabled) return false;
        mUseLogicalDirection = enabled;
        return true;
    }

    /**
     * Updates the requested reverse-layout flag.
     *
     * @param reverse {@code true} to reverse physical progression
     * @return {@code true} if the setting changed
     */
    public boolean setReverseLayout(final boolean reverse) {
        if (mRequestedReverse == reverse) return false;
        mRequestedReverse = reverse;
        return true;
    }

    /**
     * Updates the stack-from-end flag.
     *
     * @param enabled {@code true} to start at the trailing end
     * @return {@code true} if the setting changed
     */
    public boolean setStackFromEnd(final boolean enabled) {
        if (mStackFromEnd == enabled) return false;
        mStackFromEnd = enabled;
        return true;
    }

    /** Clears pending jumps/policy anchors and re-arms the initial anchor after an order reset. */
    public void resetOrder() {
        clearPolicyAnchor();
        clearPendingJump();
        mInitialAnchor = true;
    }

    /**
     * Queues an explicit position jump and clears any active policy anchor.
     *
     * @param position target adapter position
     * @param edgeFromPadding optional signed offset from padded leading edge, or {@code null}
     */
    public void requestPosition(final int position, final Integer edgeFromPadding) {
        mPendingEdge = edgeFromPadding;
        clearPolicyAnchor();
        mPendingPosition = Math.max(0, position);
    }

    /**
     * Returns whether predictive item animations can safely run for the current state.
     *
     * @param engine committed viewport engine, or {@code null}
     * @param cache section index cache
     * @param layoutDirection current layout direction
     * @return {@code true} when predictive animations are supported
     */
    public boolean supportsPredictiveAnimations(
            final PatternViewportEngine engine,
            final PatternSectionIndexCache cache,
            final int layoutDirection) {
        return !mInitialAnchor
                && engine != null
                && cache.isCommittedVersionCurrent()
                && mReverseLayout == desiredReverseLayout(layoutDirection)
                && mPendingPosition == RecyclerView.NO_POSITION
                && mRestoredTile == RecyclerView.NO_POSITION
                && !cache.hasLookup()
                && mPolicyAnchor == null
                && !cache.isRecoveringSectionAnchor();
    }

    /**
     * Returns the padded viewport extent along the scroll axis.
     *
     * @param layout owning layout manager
     * @return nonnegative viewport extent in pixels
     */
    public int viewportExtent(final RecyclerView.LayoutManager layout) {
        return Math.max(
                0,
                mVertical
                        ? layout.getHeight() - layout.getPaddingTop() - layout.getPaddingBottom()
                        : layout.getWidth() - layout.getPaddingLeft() - layout.getPaddingRight());
    }

    /**
     * Scales a 64-bit scroll metric into 32-bit scrollbar coordinates.
     *
     * @param value nonnegative metric in pixels
     * @return scaled 32-bit scrollbar metric
     */
    public int metric(final long value) {
        if (mContent <= Integer.MAX_VALUE) return (int) value;
        return (int) ((double) value / mContent * Integer.MAX_VALUE);
    }

    /**
     * Computes the scrollbar offset metric along the active axis.
     *
     * @param viewportSize padded viewport extent along scroll axis
     * @return scaled scrollbar offset
     */
    public int scrollOffsetMetric(final int viewportSize) {
        return metric(Math.max(0L, mReverseLayout ? mContent - viewportSize - mOffset : mOffset));
    }

    /**
     * Computes the scrollbar extent metric along the active axis.
     *
     * @param viewportSize padded viewport extent along scroll axis
     * @return scaled scrollbar extent
     */
    public int scrollExtentMetric(final int viewportSize) {
        return metric(Math.min(viewportSize, mContent));
    }

    /**
     * Returns whether {@code position} intersects the committed viewport or is the active pinned
     * header.
     *
     * @param engine committed viewport engine, or {@code null}
     * @param position adapter position
     * @param viewportSize padded viewport extent along scroll axis
     * @return {@code true} if visible
     */
    public boolean isPositionVisible(
            final PatternViewportEngine engine, final int position, final int viewportSize) {
        if (engine == null || position < 0 || position >= mCount || viewportSize == 0) {
            return false;
        }
        if (mPinnedHeader != null && position == mPinnedHeader.position()) return true;
        final long start = engine.tileStart(position) - mOffset;
        final long end = engine.tileEnd(position) - mOffset;
        return end > 0L && start < viewportSize;
    }

    /**
     * Returns whether {@code position} is currently pinned past its natural origin.
     *
     * @param position adapter position
     * @return {@code true} if pinned past natural start
     */
    public boolean isPinnedHeaderOriginOffScreen(final int position) {
        return mPinnedHeader != null
                && position == mPinnedHeader.position()
                && mOffset > mPinnedHeader.naturalStart();
    }

    /**
     * Serializes anchor, pending jump, visible tile, focus memory, and optional policy anchor into
     * a {@link Bundle}.
     *
     * @param host attached RecyclerView, or {@code null}
     * @param layout owning layout manager
     * @param engine committed viewport engine, or {@code null}
     * @param viewportSize padded viewport extent along scroll axis
     * @param focusMemory focus memory state machine
     * @param hasLookup {@code true} when a section layout lookup is active
     * @param insetMeasure leading-inset calculator
     * @return saved instance state bundle
     */
    public Bundle saveInstanceState(
            final RecyclerView host,
            final RecyclerView.LayoutManager layout,
            final PatternViewportEngine engine,
            final int viewportSize,
            final PatternFocusMemory focusMemory,
            final boolean hasLookup,
            final RecyclerPolicyAnchor.LeadingInsetMeasure insetMeasure) {
        final Bundle state = new Bundle();
        if (!mInitialAnchor) {
            state.putInt(POSITION, mAnchor);
            state.putLong(REMAINDER, mRemainder);
        }
        state.putInt(PENDING, mPendingPosition);
        if (mPendingPosition != RecyclerView.NO_POSITION && mPendingEdge != null) {
            state.putInt(PENDING_EDGE, mPendingEdge);
        }
        int tile = mRestoredTile;
        for (int index = 0; index < layout.getChildCount(); index++) {
            final int position = layout.getPosition(layout.getChildAt(index));
            if (isPositionVisible(engine, position, viewportSize)) {
                tile = position;
                break;
            }
        }
        state.putInt(TILE, tile);
        focusMemory.saveTo(state, host, layout);
        if (hasLookup && mPendingPosition == RecyclerView.NO_POSITION) {
            final RecyclerPolicyAnchor policy =
                    mPolicyAnchor != null
                            ? mPolicyAnchor
                            : RecyclerPolicyAnchor.capture(
                                    host, layout, insetMeasure, mLaidOutViewport, mPinnedHeader);
            if (policy != null) state.putBundle(POLICY_ANCHOR, policy.save());
        }
        return state;
    }

    /**
     * Restores layout pose and focus memory from a previously saved {@link Parcelable}.
     *
     * @param saved saved parcelable state
     * @param focusMemory focus memory state machine
     * @return {@code true} if {@code saved} was a valid state bundle
     */
    public boolean restoreInstanceState(
            final Parcelable saved, final PatternFocusMemory focusMemory) {
        if (!(saved instanceof Bundle)) return false;
        final Bundle state = (Bundle) saved;
        mInitialAnchor = !state.containsKey(POSITION);
        mAnchor = Math.max(0, state.getInt(POSITION));
        mRemainder = Math.max(0L, state.getLong(REMAINDER));
        if (mPendingPosition == RecyclerView.NO_POSITION) {
            mPendingPosition = state.getInt(PENDING, RecyclerView.NO_POSITION);
            mPendingEdge = state.containsKey(PENDING_EDGE) ? state.getInt(PENDING_EDGE) : null;
            if (mPendingPosition == RecyclerView.NO_POSITION) {
                mPolicyAnchor = RecyclerPolicyAnchor.read(state.getBundle(POLICY_ANCHOR));
                mPolicyAnchorAwaitingData = mPolicyAnchor != null;
            }
        }
        mRestoredTile = state.getInt(TILE, RecyclerView.NO_POSITION);
        focusMemory.restoreFrom(state, mPendingPosition != RecyclerView.NO_POSITION);
        return true;
    }

    /**
     * Reconciles anchor and focus memory after items are inserted.
     *
     * @param position insertion index
     * @param count inserted count
     * @param focusMemory focus memory state machine
     */
    public void onItemsAdded(
            final int position, final int count, final PatternFocusMemory focusMemory) {
        if (mCount > 0 && position <= mAnchor) mAnchor += count;
        focusMemory.onItemsAdded(position, count);
    }

    /**
     * Reconciles anchor, section cache, and focus memory after items are removed.
     *
     * @param position first removed index
     * @param count removed count
     * @param cache section index cache
     * @param focusMemory focus memory state machine
     */
    public void onItemsRemoved(
            final int position,
            final int count,
            final PatternSectionIndexCache cache,
            final PatternFocusMemory focusMemory) {
        cache.onItemsRemoved(mAnchor, position, count);
        if (position <= mAnchor) mAnchor = Math.max(position, mAnchor - count);
        focusMemory.onItemsRemoved(position, count);
    }

    /**
     * Reconciles anchor and focus memory after a contiguous range of items moves.
     *
     * @param from source index
     * @param to destination index
     * @param count moved count
     * @param focusMemory focus memory state machine
     */
    public void onItemsMoved(
            final int from, final int to, final int count, final PatternFocusMemory focusMemory) {
        if (mAnchor >= from && mAnchor - from < count) {
            mAnchor = to + (mAnchor - from);
        } else {
            if (mAnchor >= from + count) mAnchor -= count;
            if (mAnchor >= to) mAnchor += count;
        }
        focusMemory.onItemsMoved(from, to, count);
    }

    /**
     * Reconciles section cache and focus memory after a full dataset change.
     *
     * @param cache section index cache
     * @param focusMemory focus memory state machine
     */
    public void onItemsChanged(
            final PatternSectionIndexCache cache, final PatternFocusMemory focusMemory) {
        cache.setRecoverSectionAnchor(true);
        focusMemory.onItemsChanged();
    }

    long signedScrollOffset() {
        return mReverseLayout ? -mOffset : mOffset;
    }

    void clearPendingJump() {
        mPendingPosition = RecyclerView.NO_POSITION;
        mPendingEdge = null;
    }

    void updateLaidOutViewport(final RecyclerView.LayoutManager layout) {
        mLaidOutViewport.set(
                layout.getPaddingLeft(),
                layout.getPaddingTop(),
                layout.getWidth() - layout.getPaddingRight(),
                layout.getHeight() - layout.getPaddingBottom());
    }

    long chapterSnapshotToken(final long layoutVersion) {
        return (layoutVersion << 16) ^ mItemVersion ^ mCount;
    }

    void recordPreLayoutBounds(final RecyclerView.LayoutManager layout) {
        mPreLayoutVisibleStart = mVertical ? layout.getPaddingTop() : layout.getPaddingLeft();
        mPreLayoutVisibleEnd =
                mVertical
                        ? layout.getHeight() - layout.getPaddingBottom()
                        : layout.getWidth() - layout.getPaddingRight();
        mHasPreLayoutBounds = true;
    }

    boolean wasVisibleInPreLayout(final Rect decor) {
        if (!mHasPreLayoutBounds) return true;
        final int start = mVertical ? decor.top : decor.left;
        final int end = mVertical ? decor.bottom : decor.right;
        return end > mPreLayoutVisibleStart && start < mPreLayoutVisibleEnd;
    }

    boolean desiredReverseLayout(final int layoutDirection) {
        final boolean rtl = mUseLogicalDirection && layoutDirection == View.LAYOUT_DIRECTION_RTL;
        return mRequestedReverse != rtl;
    }

    boolean resolveLayoutDirection(final int layoutDirection) {
        final boolean reversed = desiredReverseLayout(layoutDirection);
        if (mReverseLayout == reversed) return false;
        mReverseLayout = reversed;
        return true;
    }

    int breadthExtent(final RecyclerView.LayoutManager layout) {
        return Math.max(
                0,
                mVertical
                        ? layout.getWidth() - layout.getPaddingLeft() - layout.getPaddingRight()
                        : layout.getHeight() - layout.getPaddingTop() - layout.getPaddingBottom());
    }

    int orderSign() {
        return mReverseLayout ? -1 : 1;
    }

    long clamp(final long offset, final int viewportSize) {
        final long limit = mContent - viewportSize;
        if (limit < 0L) return mStackFromEnd ? limit : 0L;
        return Math.max(0L, Math.min(limit, offset));
    }

    long scrollDestination(final int delta, final int viewportSize) {
        return clamp(mOffset + (long) orderSign() * delta, viewportSize);
    }

    int physicalStart(final int start, final int extent, final int viewportSize) {
        return mReverseLayout ? viewportSize - start - extent : start;
    }

    int leadingInset(final Rect bounds, final Rect viewport) {
        if (mVertical) {
            return mReverseLayout ? viewport.bottom - bounds.bottom : bounds.top - viewport.top;
        }
        return mReverseLayout ? viewport.right - bounds.right : bounds.left - viewport.left;
    }

    int leadingInset(final Rect bounds, final RecyclerView.LayoutManager layout) {
        if (mVertical) {
            return mReverseLayout
                    ? (layout.getHeight() - layout.getPaddingBottom()) - bounds.bottom
                    : bounds.top - layout.getPaddingTop();
        }
        return mReverseLayout
                ? (layout.getWidth() - layout.getPaddingRight()) - bounds.right
                : bounds.left - layout.getPaddingLeft();
    }

    long distanceToTileStart(final PatternViewportEngine engine, final int position) {
        if (engine == null || position < 0 || position >= mCount) return 0L;
        return Math.abs(engine.tileStart(position) - mOffset);
    }

    void backupForPreLayout() {
        mBackup.capture(this);
    }

    void restoreAfterPreLayout() {
        mBackup.restore(this);
    }

    void resetForEmpty(final int previousCount) {
        if (!mPolicyAnchorAwaitingData && previousCount > 0) {
            clearPolicyAnchor();
        }
        mLaidOutViewport.setEmpty();
        mPinnedHeader = null;
        mHasPreLayoutBounds = false;
        mContent = 0L;
        mOffset = 0L;
    }

    void resolveLayoutOffset(
            final PatternViewportEngine engine,
            final int viewportSize,
            final boolean preLayout,
            final int preLayoutAnchorPos,
            final int preLayoutAnchorInset,
            final RecyclerPolicyAnchor policy,
            final int policyPosition) {
        final int last = mCount - 1;
        if (preLayout) {
            mOffset =
                    preLayoutAnchorPos != RecyclerView.NO_POSITION
                            ? clamp(
                                    engine.tileStart(preLayoutAnchorPos) - preLayoutAnchorInset,
                                    viewportSize)
                            : clamp(mBackup.mOffset, viewportSize);
            return;
        }
        if (mPendingPosition != RecyclerView.NO_POSITION) {
            final int position = Math.min(last, mPendingPosition);
            long leading = engine.tileStart(position);
            if (mPendingEdge != null) {
                leading =
                        mReverseLayout
                                ? engine.tileEnd(position) - viewportSize + mPendingEdge
                                : leading - mPendingEdge;
            }
            mOffset = clamp(leading, viewportSize);
            mPendingPosition = RecyclerView.NO_POSITION;
            mPendingEdge = null;
            return;
        }
        if (mInitialAnchor) {
            mOffset = clamp(mStackFromEnd ? mContent : 0L, viewportSize);
            return;
        }
        final int anchor = Math.min(last, mAnchor);
        mOffset =
                clamp(
                        engine.groupStartPixel(engine.groupForPosition(anchor)) + mRemainder,
                        viewportSize);
        if (policy != null) {
            mOffset = policy.offset(policyPosition, engine, viewportSize, mOffset);
        }
    }

    void rememberAnchor(final PatternViewportEngine engine, final PatternSectionIndexCache cache) {
        if (engine == null) return;
        final int group = engine.groupForPixel(mOffset);
        mAnchor = engine.firstPositionInGroup(group);
        mRemainder = mOffset - engine.groupStartPixel(group);
        cache.rememberSectionAnchor(mAnchor);
    }

    private static final class PreLayoutBackup {
        int mAnchor;
        long mRemainder;
        long mOffset;
        boolean mInitialAnchor;
        int mPendingPosition;
        Integer mPendingEdge;
        int mRestoredTile;

        void capture(final PatternLayoutState state) {
            mAnchor = state.mAnchor;
            mRemainder = state.mRemainder;
            mOffset = state.mOffset;
            mInitialAnchor = state.mInitialAnchor;
            mPendingPosition = state.mPendingPosition;
            mPendingEdge = state.mPendingEdge;
            mRestoredTile = state.mRestoredTile;
        }

        void restore(final PatternLayoutState state) {
            state.mAnchor = mAnchor;
            state.mRemainder = mRemainder;
            state.mOffset = mOffset;
            state.mInitialAnchor = mInitialAnchor;
            state.mPendingPosition = mPendingPosition;
            state.mPendingEdge = mPendingEdge;
            state.mRestoredTile = mRestoredTile;
        }
    }
}
