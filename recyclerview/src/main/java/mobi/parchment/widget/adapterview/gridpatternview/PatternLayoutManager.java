// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import static mobi.parchment.widget.adapterview.AbstractAdapterView.UNKNOWN_SCROLL_OFFSET;

import android.animation.ValueAnimator;
import android.graphics.PointF;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcelable;
import android.provider.Settings;
import android.view.FocusFinder;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import androidx.annotation.RequiresApi;
import androidx.annotation.RestrictTo;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.recyclerview.widget.LinearSmoothScroller;
import androidx.recyclerview.widget.RecyclerView;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import mobi.parchment.widget.adapterview.FocusKeylineController;
import mobi.parchment.widget.adapterview.OnViewportChangedListener;
import mobi.parchment.widget.adapterview.ScrollCompletion;
import mobi.parchment.widget.adapterview.ScrollState;
import mobi.parchment.widget.adapterview.SnapAlignment;
import mobi.parchment.widget.adapterview.ViewportObservers;
import mobi.parchment.widget.adapterview.ViewportState;

/** Finite, repeating Parchment tile groups for an AndroidX RecyclerView. */
public final class PatternLayoutManager extends RecyclerView.LayoutManager
        implements RecyclerView.SmoothScroller.ScrollVectorProvider {
    private static final int SECTION_READ_ATTEMPTS = 2;
    private static final int MAX_FOCUS_SEARCH_VIEWPORTS = 3;
    private static final int FOCUS_PIVOT_DURATION_MS = 180;
    private static final long MIN_DISAPPEARING_OFFSET = Integer.MIN_VALUE / 4;
    private static final long MAX_DISAPPEARING_OFFSET = Integer.MAX_VALUE / 4;
    private static final String POSITION = "position";
    private static final String REMAINDER = "remainder";
    private static final String FOCUSED_POSITION = "focusedPosition";
    private static final String FOCUSED_ID = "focusedId";
    private static final String FOCUSED_DESCENDANT_ID = "focusedDescendantId";
    private static final String FOCUSED_IS_ROW = "focusedIsRow";
    private final boolean mVertical;
    private boolean mRequestedReverse, mUseLogicalDirection;
    private boolean mReverseLayout, mStackFromEnd, mInitialAnchor = true;
    private final int mSpacing;
    private final float mRatio;
    private final PatternChapterIndex.Template mTemplate;
    private int[] mChapterStarts = {};
    private long mLayoutVersion = -1;
    private long mRequestedVersion;
    private WeakReference<RecyclerView> mHost = new WeakReference<>(null);
    private RecyclerView.Adapter<?> mAdapter;
    private final ChapterAccessibility mChapterAccessibility = new ChapterAccessibility();
    private final RecyclerItemAccessibility mItemAccessibility = new RecyclerItemAccessibility();
    private SectionLayoutLookup<? super RecyclerView.Adapter<?>> mLookup;
    private final RecyclerSections.Watch mSectionWatch = new RecyclerSections.Watch();
    private RecyclerSections.Read mSectionRead;
    private RetrySections mRetrySections;
    private RecyclerSections mRequestedSections;
    private RecyclerSections mLayoutSections;
    private int mAnchorSection;
    private long mAnchorId = RecyclerView.NO_ID;
    private int mAnchorLocal;
    private boolean mRecoverSectionAnchor;
    private PatternChapterIndex mRequestedIndex;
    private PatternChapterIndex mLayoutIndex;
    private PatternChapterIndex.Pixels mPixels;
    private PatternChapterIndex.PinnedHeader mPinnedHeader;
    private final PinnedHeadingZ mHeadingZ = new PinnedHeadingZ();
    private final RecyclerSectionDrawing mSectionDrawing = new RecyclerSectionDrawing();
    private int mBreadth = -1;
    private final BitSet mVisible = new BitSet();
    private final Rect mDecor = new Rect();
    private final Rect mLaidOutViewport = new Rect();
    private RecyclerPolicyAnchor mPolicyAnchor;
    private long mOffset;
    private long mContent;
    private int mCount;
    private int mAnchor;
    private long mRemainder;
    private int mPendingPosition = RecyclerView.NO_POSITION;
    private Integer mPendingEdge;
    private long mItemVersion;
    private PatternScrollRequest mScrollRequest;
    private FocusKeylineController mFocusKeyline;
    private boolean mFocusAwaitingIdle;
    private boolean mFocusPivotScrolling;
    private int mLastFocusedPosition = RecyclerView.NO_POSITION;
    private long mLastFocusedId = RecyclerView.NO_ID;
    private int mLastFocusedDescendantId = View.NO_ID;
    private boolean mLastFocusedIsRow;
    private boolean mRestoreFocusPending;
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
        private final PatternChapterIndex mIndex;
        private final PatternChapterIndex.Pixels mPixels;
        private final int mViewport;
        private final RecyclerView.Adapter<?> mAdapter;

        private CommittedScenes(final PatternLayoutManager manager, final RecyclerView host) {
            mManager = manager;
            mIndex = manager.mLayoutIndex;
            mPixels = manager.mPixels;
            mViewport = manager.viewport();
            mAdapter = host.getAdapter();
        }

        /**
         * Returns the number of committed pattern groups.
         *
         * @return total group count
         */
        public int count() {
            return mIndex.groupCount();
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
            return mPixels.groupForPixel(mManager.mOffset);
        }

        /**
         * Returns the anchor group's start position relative to the viewport leading edge.
         *
         * @return signed offset in pixels
         */
        public long anchorStart() {
            return mPixels.start(anchor()) - mManager.mOffset;
        }

        /**
         * Returns the cumulative start coordinate of the given group.
         *
         * @param group group index
         * @return group start coordinate in pixels
         */
        public long start(final int group) {
            return mPixels.start(group);
        }

        /**
         * Returns the stable adapter ID of the first item in the given group.
         *
         * @param group group index
         * @return stable item ID
         */
        public long key(final int group) {
            if (!mAdapter.hasStableIds())
                throw new IllegalStateException(
                        "A keyed scene mapping requires stable adapter IDs");
            return mAdapter.getItemId(mIndex.first(group));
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
        if (host.getLayoutManager() != this
                || host.isComputingLayout()
                || host.hasPendingAdapterUpdates()
                || mHost.get() != host
                || host.getAdapter() != mAdapter
                || mPixels == null
                || mLayoutVersion != mRequestedVersion) return null;
        if (mCommittedScenes == null
                || mCommittedScenes.mPixels != mPixels
                || mCommittedScenes.mViewport != viewport()
                || mCommittedScenes.mAdapter != mAdapter)
            mCommittedScenes = new CommittedScenes(this, host);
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
        final List<GridPatternGroupDefinition> definitions = new ArrayList<>(groups.size());
        for (final GridPatternGroupDefinition group : groups) {
            final GridPatternGroupDefinition snapshot =
                    new GridPatternGroupDefinition(group, mVertical);
            if (snapshot.getNumberOfItems() == 0)
                throw new IllegalArgumentException("Pattern groups must contain drawable tiles");
            definitions.add(snapshot);
        }
        mTemplate = new PatternChapterIndex.Template(mVertical, definitions);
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
        final int[] snapshot = PatternChapterIndex.copyStarts(starts);
        if (Arrays.equals(mChapterStarts, snapshot)) return;
        mChapterStarts = snapshot;
        if (mLookup == null) {
            invalidateIndex();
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
                            mHost.get(), this, mLaidOutViewport, mPinnedHeader);
        }
        mLookup = lookup;
        if (lookup == null) mSectionWatch.observe(null);
        invalidateIndex();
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
        mRequestedVersion++;
        requestLayout();
    }

    /**
     * Aligns the actual keyboard-focused descendant on the padded scroll axis. Null clears the
     * line.
     *
     * @param alignment reading-line alignment for focused descendants, or {@code null} to disable
     */
    public void setFocusAlignment(final SnapAlignment alignment) {
        cancelFocusAlignment();
        mFocusKeyline = alignment == null ? null : new PatternFocusKeyline(this, alignment);
        if (mFocusKeyline != null) {
            final RecyclerView host = mHost.get();
            if (host != null
                    && (host.getScrollState() == RecyclerView.SCROLL_STATE_SETTLING
                            || isSmoothScrolling())) {
                mFocusAwaitingIdle = true;
            } else {
                mFocusKeyline.request(host);
            }
        }
    }

    private void cancelFocusAlignment() {
        mFocusAwaitingIdle = false;
        if (mFocusKeyline != null) mFocusKeyline.cancel();
    }

    @Override
    public boolean onRequestChildFocus(
            final RecyclerView parent,
            final RecyclerView.State state,
            final View child,
            final View focused) {
        rememberFocusedChild(parent, child, focused);
        if (mFocusKeyline == null || focused == null || parent.isInTouchMode())
            return super.onRequestChildFocus(parent, state, child, focused);
        if (mFocusPivotScrolling || isSmoothScrolling()) {
            finishRequest(ScrollCompletion.Outcome.INTERRUPTED);
            mFocusPivotScrolling = false;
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
        if (!recyclerView.hasFocus()
                && !recyclerView.isInTouchMode()
                && (mLastFocusedId != RecyclerView.NO_ID
                        || mLastFocusedPosition != RecyclerView.NO_POSITION)) {
            final View target = findRememberedFocusTarget(recyclerView, false);
            if (target != null) {
                final int before = views.size();
                target.addFocusables(views, direction, focusableMode);
                if (views.size() > before) return true;
            }
        }
        return super.onAddFocusables(recyclerView, views, direction, focusableMode);
    }

    @Override
    public boolean requestChildRectangleOnScreen(
            final RecyclerView parent,
            final View child,
            final Rect rect,
            final boolean immediate,
            final boolean focusedChildVisible) {
        final int clearance = pinnedHeaderClearanceFor(child);
        if (clearance <= 0) {
            return super.requestChildRectangleOnScreen(
                    parent, child, rect, immediate, focusedChildVisible);
        }
        final int parentLeft = getPaddingLeft() + (!mVertical && !mReverseLayout ? clearance : 0);
        final int parentTop = getPaddingTop() + (mVertical && !mReverseLayout ? clearance : 0);
        final int parentRight =
                getWidth() - getPaddingRight() - (!mVertical && mReverseLayout ? clearance : 0);
        final int parentBottom =
                getHeight() - getPaddingBottom() - (mVertical && mReverseLayout ? clearance : 0);
        final int childLeft = child.getLeft() + rect.left - child.getScrollX();
        final int childTop = child.getTop() + rect.top - child.getScrollY();
        final int childRight = childLeft + rect.width();
        final int childBottom = childTop + rect.height();
        final int dx =
                mVertical
                        ? 0
                        : rectangleScrollDelta(parentLeft, parentRight, childLeft, childRight);
        final int dy =
                mVertical
                        ? rectangleScrollDelta(parentTop, parentBottom, childTop, childBottom)
                        : 0;
        if (dx == 0 && dy == 0) return false;
        if (focusedChildVisible
                && !isFocusedChildVisibleInBoundsAfterScrolling(
                        parent, parentLeft, parentTop, parentRight, parentBottom, dx, dy)) {
            return false;
        }
        if (immediate) parent.scrollBy(dx, dy);
        else parent.smoothScrollBy(dx, dy);
        return true;
    }

    private static int rectangleScrollDelta(
            final int parentStart, final int parentEnd, final int childStart, final int childEnd) {
        final int offScreenStart = Math.min(0, childStart - parentStart);
        final int offScreenEnd = Math.max(0, childEnd - parentEnd);
        if (offScreenStart != 0) return offScreenStart;
        return Math.min(childStart - parentStart, offScreenEnd);
    }

    private boolean isFocusedChildVisibleInBoundsAfterScrolling(
            final RecyclerView parent,
            final int parentLeft,
            final int parentTop,
            final int parentRight,
            final int parentBottom,
            final int dx,
            final int dy) {
        final View focusedChild = parent.getFocusedChild();
        if (focusedChild == null) return false;
        getDecoratedBoundsWithMargins(focusedChild, mDecor);
        return mDecor.left - dx < parentRight
                && mDecor.right - dx > parentLeft
                && mDecor.top - dy < parentBottom
                && mDecor.bottom - dy > parentTop;
    }

    private int pinnedHeaderClearanceFor(final View child) {
        if (mPinnedHeader == null || child == null) return 0;
        final int position = getPosition(child);
        if (position == mPinnedHeader.mPosition) return 0;
        final long visibleEnd =
                mPinnedHeader.placedStart(mOffset) + mPinnedHeader.mExtent - mOffset;
        return (int) Math.max(0L, Math.min(viewport(), visibleEnd));
    }

    private void rememberFocusedChild(
            final RecyclerView parent, final View child, final View focused) {
        if (parent == null || child == null || focused == null) return;
        final int position = getPosition(child);
        if (position == RecyclerView.NO_POSITION) return;
        mLastFocusedPosition = position;
        final RecyclerView.ViewHolder holder = parent.getChildViewHolder(child);
        mLastFocusedId = holder != null ? holder.getItemId() : RecyclerView.NO_ID;
        mLastFocusedIsRow = focused == child;
        mLastFocusedDescendantId = mLastFocusedIsRow ? View.NO_ID : focused.getId();
    }

    private void clearFocusMemory() {
        mLastFocusedPosition = RecyclerView.NO_POSITION;
        mLastFocusedId = RecyclerView.NO_ID;
        mLastFocusedDescendantId = View.NO_ID;
        mLastFocusedIsRow = false;
        mRestoreFocusPending = false;
    }

    private View findRememberedFocusTarget(
            final RecyclerView host, final boolean requireLaidOutViewport) {
        if (host == null || mCount <= 0) return null;
        View row = null;
        if (mLastFocusedId != RecyclerView.NO_ID && mAdapter != null && mAdapter.hasStableIds()) {
            final RecyclerView.ViewHolder holder = host.findViewHolderForItemId(mLastFocusedId);
            if (holder != null) row = holder.itemView;
        }
        if (row == null && mLastFocusedPosition >= 0 && mLastFocusedPosition < mCount) {
            row = findViewByPosition(mLastFocusedPosition);
        }
        if (row == null) return null;
        final int position = getPosition(row);
        if (!isPositionVisible(position)) return null;
        final View target;
        if (mLastFocusedIsRow) {
            target = row;
        } else if (mLastFocusedDescendantId != View.NO_ID) {
            target = row.findViewById(mLastFocusedDescendantId);
        } else {
            target = row;
        }
        if (target == null || target.getVisibility() != View.VISIBLE) return null;
        if (requireLaidOutViewport && !mLaidOutViewport.isEmpty()) {
            mDecor.set(0, 0, target.getWidth(), target.getHeight());
            host.offsetDescendantRectToMyCoords(target, mDecor);
            if (!Rect.intersects(mDecor, mLaidOutViewport)) return null;
        }
        return target;
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private static final class Api26Animators {
        private Api26Animators() {}

        static boolean areAnimatorsEnabled() {
            return ValueAnimator.areAnimatorsEnabled();
        }
    }

    private static boolean isReducedMotion(final View host) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && !Api26Animators.areAnimatorsEnabled()) {
            return true;
        }
        try {
            return Settings.Global.getFloat(
                            host.getContext().getContentResolver(),
                            Settings.Global.ANIMATOR_DURATION_SCALE,
                            1f)
                    <= 0f;
        } catch (final SecurityException ignored) {
            return false;
        }
    }

    private static final class PatternFocusKeyline extends FocusKeylineController {
        private final PatternLayoutManager mLayout;
        private final SnapAlignment mAlignment;
        private final Rect mBounds = new Rect();

        PatternFocusKeyline(final PatternLayoutManager layout, final SnapAlignment alignment) {
            super(alignment);
            mLayout = layout;
            mAlignment = alignment;
        }

        @Override
        protected int distance(final ViewGroup host, final View focused) {
            final RecyclerView view = (RecyclerView) host;
            if (view.getLayoutManager() != mLayout) return 0;
            final int state = view.getScrollState();
            if (state != RecyclerView.SCROLL_STATE_IDLE) {
                // RecyclerView can still be revealing a child when the next D-pad event arrives.
                mLayout.mFocusAwaitingIdle = state == RecyclerView.SCROLL_STATE_SETTLING;
                return 0;
            }
            final View containingChild = mLayout.findContainingItemView(focused);
            final int clearance = mLayout.pinnedHeaderClearanceFor(containingChild);
            if (clearance <= 0) {
                return distance(host, focused, mLayout.mVertical, mLayout.mReverseLayout);
            }
            focused.getDrawingRect(mBounds);
            host.offsetDescendantRectToMyCoords(focused, mBounds);
            final int rawLeading = mLayout.mVertical ? host.getPaddingTop() : host.getPaddingLeft();
            final int rawTrailing =
                    mLayout.mVertical
                            ? host.getHeight() - host.getPaddingBottom()
                            : host.getWidth() - host.getPaddingRight();
            final int leading = mLayout.mReverseLayout ? rawLeading : rawLeading + clearance;
            final int trailing = mLayout.mReverseLayout ? rawTrailing - clearance : rawTrailing;
            final int extent = mLayout.mVertical ? mBounds.height() : mBounds.width();
            if (extent <= 0 || trailing <= leading) return 0;
            final long offset = alignmentStart(mAlignment, trailing - leading, extent);
            final long desired =
                    mLayout.mReverseLayout ? trailing - extent - offset : leading + offset;
            final int actual = mLayout.mVertical ? mBounds.top : mBounds.left;
            return (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, actual - desired));
        }

        private static long alignmentStart(
                final SnapAlignment alignment, final int size, final long extent) {
            if (size <= 0) return 0;
            final long distance =
                    (long)
                            (size * alignment.getViewportFraction()
                                    - extent * alignment.getCellFraction());
            final long leadingLimit = extent > 0 ? 1L - extent : 0;
            final long trailingLimit = extent > 0 ? size - 1L : size;
            return Math.max(
                    leadingLimit, Math.min(trailingLimit, distance + alignment.getOffsetPx()));
        }

        @Override
        protected void scroll(final ViewGroup host, final int distance) {
            final RecyclerView view = (RecyclerView) host;
            if (mLayout.scrollDestination(distance) == mLayout.mOffset) return;
            final int dx = mLayout.mVertical ? 0 : distance;
            final int dy = mLayout.mVertical ? distance : 0;
            if (isReducedMotion(host)
                    || view.getOnFlingListener() != null
                    || mLayout.isSmoothScrolling()) {
                host.scrollBy(dx, dy);
                return;
            }
            mLayout.mFocusPivotScrolling = true;
            view.smoothScrollBy(dx, dy, null, FOCUS_PIVOT_DURATION_MS);
            if (view.getScrollState() == RecyclerView.SCROLL_STATE_IDLE) {
                mLayout.mFocusPivotScrolling = false;
            }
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
        mPolicyAnchor = null;
        mPendingPosition = RecyclerView.NO_POSITION;
        mPendingEdge = null;
        mInitialAnchor = true;
        requestLayout();
    }

    private int physicalStart(final int start, final int extent) {
        return mReverseLayout ? viewport() - start - extent : start;
    }

    int leadingInset(final Rect bounds, final Rect viewport) {
        if (mVertical)
            return mReverseLayout ? viewport.bottom - bounds.bottom : bounds.top - viewport.top;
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

    private void invalidateIndex() {
        mCommittedScenes = null;
        if (mSectionRead != null) mSectionRead.mCancelled = true;
        mRequestedVersion++;
        mRequestedIndex = null;
        mRequestedSections = null;
    }

    private boolean sectionDataPending() {
        if (isAttachedToWindow()) return !mSectionWatch.observes(mAdapter);
        // AndroidX can remove a manager from a detached host without a lifecycle callback.
        final RecyclerView host = mHost.get();
        return host == null || host.hasPendingAdapterUpdates();
    }

    private PatternChapterIndex requestedIndex(final int count) {
        if (mSectionRead != null) return new PatternChapterIndex(mTemplate, mChapterStarts, count);
        if (mLookup != null && mAdapter != null && sectionDataPending()) {
            invalidateIndex();
            if (isAttachedToWindow()) mSectionWatch.observe(mAdapter);
        }
        if (mLayoutVersion == mRequestedVersion
                && mLayoutIndex != null
                && mLayoutIndex.itemCount() == count) {
            mRequestedSections = mLayoutSections;
            mRequestedIndex = mLayoutIndex;
        } else if (mRequestedIndex == null || mRequestedIndex.itemCount() != count) {
            mRequestedSections = mLookup == null ? null : readSections(count);
            final PatternChapterIndex index =
                    mRequestedSections == null
                            ? new PatternChapterIndex(mTemplate, mChapterStarts, count)
                            : mRequestedSections.mIndex;
            // An unfinished section read supplies geometry for this call only.
            if (mRequestedSections == null && mLookup != null) return index;
            mRequestedIndex = index;
        }
        return mRequestedIndex;
    }

    private RecyclerSections readSections(final int count) {
        mSectionRead = new RecyclerSections.Read();
        try {
            for (int attempt = 0; attempt < SECTION_READ_ATTEMPTS; attempt++) {
                final RecyclerSections sections =
                        mSectionRead.read(mAdapter, mLookup, mTemplate, count);
                if (!mSectionRead.mCancelled) return sections;
            }
            // RecyclerView intercepts immediate layout requests during onLayoutChildren.
            retrySectionLayout();
            return null;
        } finally {
            mSectionRead = null;
        }
    }

    private void retrySectionLayout() {
        if (mRetrySections == null) mRetrySections = new RetrySections(this);
        removeCallbacks(mRetrySections);
        postOnAnimation(mRetrySections);
    }

    private static final class RetrySections implements Runnable {
        private final PatternLayoutManager mManager;

        RetrySections(final PatternLayoutManager manager) {
            mManager = manager;
        }

        @Override
        public void run() {
            if (mManager.mLayoutVersion != mManager.mRequestedVersion) {
                mManager.requestLayout();
            }
        }
    }

    private void measurePattern(final int breadth) {
        final PatternChapterIndex index = requestedIndex(mCount);
        final RecyclerSections sections = mRequestedSections;
        final long version = mRequestedIndex == index ? mRequestedVersion : -1;
        if (mRecoverSectionAnchor && mLayoutSections != null && sections != null) {
            mAnchor =
                    sections.restore(
                            mLayoutSections.child(mAnchorSection),
                            mAnchorLocal,
                            mAnchorId,
                            mAnchor);
        }
        mRecoverSectionAnchor = false;
        if (mLayoutIndex == index && mBreadth == breadth) {
            if (version >= 0) mLayoutVersion = version;
            return;
        }
        mBreadth = breadth;
        mLayoutVersion = version;
        mLayoutSections = sections;
        mLayoutIndex = index;
        mCommittedScenes = null;
        mPixels = index.measure(breadth, mSpacing, mRatio);
    }

    private PatternGeometry geometry(final int group) {
        return mPixels.geometry(group);
    }

    @Override
    public void onAttachedToWindow(final RecyclerView host) {
        super.onAttachedToWindow(host);
        mItemAccessibility.attach(host);
        mSectionDrawing.attach(host);
        rememberHost(host);
        updateAdapter(host.getAdapter());
    }

    private void rememberHost(final RecyclerView host) {
        final RecyclerView previous = mHost.get();
        if (previous == host) return;
        if (previous != null) {
            mPolicyAnchor = null;
            mLaidOutViewport.setEmpty();
        }
        mHost = new WeakReference<>(host);
        viewportChanged();
    }

    @Override
    public void onDetachedFromWindow(
            final RecyclerView host, final RecyclerView.Recycler recycler) {
        finishRequest(ScrollCompletion.Outcome.INTERRUPTED);
        if (mPolicyAnchor != null) mPolicyAnchor = RecyclerPolicyAnchor.read(mPolicyAnchor.save());
        mHeadingZ.clear();
        mChapterAccessibility.clear();
        mItemAccessibility.detach();
        mSectionDrawing.detach(host);
        mHasPreLayoutBounds = false;
        mFocusPivotScrolling = false;
        cancelFocusAlignment();
        viewportChanged();
        super.onDetachedFromWindow(host, recycler);
        mCommittedScenes = null;
        if (mRetrySections != null) removeCallbacks(mRetrySections);
        mSectionWatch.observe(null);
    }

    @Override
    @SuppressWarnings("rawtypes") // AndroidX declares both callback parameters as raw Adapter.
    public void onAdapterChanged(
            final RecyclerView.Adapter previous, final RecyclerView.Adapter next) {
        updateAdapter(next);
    }

    private void updateAdapter(final RecyclerView.Adapter<?> adapter) {
        if (mAdapter == adapter) return;
        finishRequest(ScrollCompletion.Outcome.INTERRUPTED);
        mItemVersion++;
        mCommittedScenes = null;
        if (mAdapter != null) {
            mPolicyAnchor = null;
            clearFocusMemory();
        }
        mHeadingZ.clear();
        mSectionWatch.observe(null);
        mAdapter = adapter;
        if (mLookup != null) {
            invalidateIndex();
            mRecoverSectionAnchor = true;
        }
    }

    private long tileStart(final int position) {
        final int group = mLayoutIndex.groupForPosition(position);
        return mPixels.start(group)
                + geometry(group).tile(position - mLayoutIndex.first(group)).mStart;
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
                && mPixels != null
                && mLayoutVersion == mRequestedVersion
                && mReverseLayout == desiredReverseLayout()
                && mPendingPosition == RecyclerView.NO_POSITION
                && mRestoredTile == RecyclerView.NO_POSITION
                && mLookup == null
                && mPolicyAnchor == null
                && !mRecoverSectionAnchor;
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

    @Override
    public void onLayoutChildren(
            final RecyclerView.Recycler recycler, final RecyclerView.State state) {
        final boolean preLayout = state.isPreLayout();
        mCount = state.getItemCount();
        int preLayoutAnchorPosition = RecyclerView.NO_POSITION;
        int preLayoutAnchorInset = 0;
        if (preLayout && mCount > 0) {
            for (int index = 0; index < getChildCount(); index++) {
                final View child = getChildAt(index);
                if (child == null) continue;
                final int pos = getPosition(child);
                if (pos < 0 || pos >= mCount) continue;
                getDecoratedBoundsWithMargins(child, mDecor);
                preLayoutAnchorPosition = pos;
                preLayoutAnchorInset = leadingInset(mDecor);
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
                && (mLookup != null || mPolicyAnchor != null)
                && mCount > 0
                && (mHost.get() == null || mAdapter == null)) {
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
        mHeadingZ.clear();
        detachAndScrapAttachedViews(recycler);
        if (mCount == 0) {
            if (preLayout) return;
            mPolicyAnchor = null;
            mLaidOutViewport.setEmpty();
            mSectionDrawing.clear();
            mCommittedScenes = null;
            mLayoutIndex = null;
            mRequestedIndex = null;
            mRequestedSections = null;
            mLayoutSections = null;
            mRecoverSectionAnchor = false;
            mPixels = null;
            mPinnedHeader = null;
            mHasPreLayoutBounds = false;
            mContent = 0;
            mOffset = 0;
            mItemAccessibility.finishLayout();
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
                mVertical
                        ? getWidth() - getPaddingLeft() - getPaddingRight()
                        : getHeight() - getPaddingTop() - getPaddingBottom();
        measurePattern(Math.max(0, breadth));
        mContent = mPixels.start(mLayoutIndex.groupCount()) - mSpacing;
        final int last = mCount - 1;
        final RecyclerPolicyAnchor policy =
                !preLayout && mLayoutVersion == mRequestedVersion ? mPolicyAnchor : null;
        final int policyPosition =
                policy == null ? RecyclerView.NO_POSITION : policy.resolve(mAdapter, mCount);
        final boolean placingTile = !preLayout && mPendingPosition != RecyclerView.NO_POSITION;
        if (preLayout) {
            // Anchor preLayout to the currently laid-out child's pre-layout position and inset so
            // preLayout stays aligned whether AdapterHelper shifted positions for invisible
            // removals or postponed structural edits until post-layout.
            mOffset =
                    preLayoutAnchorPosition != RecyclerView.NO_POSITION
                            ? clamp(tileStart(preLayoutAnchorPosition) - preLayoutAnchorInset)
                            : clamp(savedOffset);
        } else if (placingTile) {
            final int position = Math.min(last, mPendingPosition);
            final int group = mLayoutIndex.groupForPosition(position);
            final PatternGeometry.Tile tile =
                    geometry(group).tile(position - mLayoutIndex.first(group));
            long leading = mPixels.start(group) + tile.mStart;
            if (mPendingEdge != null) {
                leading =
                        mReverseLayout
                                ? mPixels.start(group) + tile.mEnd - viewport() + mPendingEdge
                                : leading - mPendingEdge;
            }
            mOffset = clamp(leading);
            mPendingPosition = RecyclerView.NO_POSITION;
            mPendingEdge = null;
        } else if (mInitialAnchor) {
            mOffset = clamp(mStackFromEnd ? mContent : 0);
        } else {
            final int anchor = Math.min(last, mAnchor);
            mOffset = clamp(mPixels.start(mLayoutIndex.groupForPosition(anchor)) + mRemainder);
            if (policy != null)
                mOffset = policy.offset(policyPosition, mPixels, viewport(), mOffset);
        }
        final int viewportSize = viewport();
        if (preLayout) {
            mPreLayoutVisibleStart = mVertical ? getPaddingTop() : getPaddingLeft();
            mPreLayoutVisibleEnd =
                    mVertical ? getHeight() - getPaddingBottom() : getWidth() - getPaddingRight();
            mHasPreLayoutBounds = true;
            mPinnedHeader = mPixels.pinnedHeaderAt(mOffset);
            fill(recycler, mOffset, mOffset + viewportSize, true);
            final long extraSpace = removedExtent(viewportSize);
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
        mPinnedHeader = mPixels.pinnedHeaderAt(mOffset);
        fill(recycler, mOffset, mOffset + viewportSize, false);
        if (state.willRunPredictiveAnimations() && viewportSize > 0) {
            layoutDisappearingScrap(recycler);
        }
        mHasPreLayoutBounds = false;
        if (viewportSize > 0) mItemAccessibility.finishLayout();
        mLaidOutViewport.set(
                getPaddingLeft(),
                getPaddingTop(),
                getWidth() - getPaddingRight(),
                getHeight() - getPaddingBottom());
        if (mLayoutVersion != mRequestedVersion) {
            retrySectionLayout();
        } else if (policy != null && policy == mPolicyAnchor) {
            mPolicyAnchor = null;
            mRestoreFocusPending = false;
            policy.restoreFocus(host, this, mLaidOutViewport, ownedKeyboard, policyPosition);
        } else if (mRestoreFocusPending && host != null) {
            mRestoreFocusPending = false;
            if (ownedKeyboard || host.hasFocus() || host.getRootView().findFocus() == null) {
                final View target = findRememberedFocusTarget(host, true);
                if (target != null && !target.isFocused()) target.requestFocus();
            }
        }
        rememberAnchor();
        mRestoredTile = RecyclerView.NO_POSITION;
        if (mFocusKeyline != null && host != null) {
            mFocusKeyline.afterLayout(host);
            // Reattaching a scrap view can report its existing focus as a new request.
            if (placingTile) cancelFocusAlignment();
        }
        final int heading = mChapterAccessibility.pending(mLayoutIndex);
        if (heading >= 0)
            mChapterAccessibility.arrived(
                    mLayoutIndex.first(currentGroup()), findViewByPosition(heading));
    }

    private long removedExtent(final int viewportSize) {
        if (viewportSize <= 0) return 0L;
        final int insertedDelta =
                mAdapter != null ? Math.max(0, mAdapter.getItemCount() - mCount) : 0;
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
                        final int group = mLayoutIndex.groupForPosition(adapterPosition);
                        final PatternGeometry.Tile tile =
                                geometry(group).tile(adapterPosition - mLayoutIndex.first(group));
                        final long start = mPixels.start(group) + tile.mStart;
                        final long end = mPixels.start(group) + tile.mEnd;
                        vacated = end <= mOffset || start >= mOffset + viewportSize;
                    }
                }
            }
            if (!vacated) continue;
            getDecoratedBoundsWithMargins(child, mDecor);
            final int extent = mVertical ? mDecor.height() : mDecor.width();
            extra += Math.max(0, extent) + (long) mSpacing;
            if (extra >= viewportSize) return viewportSize;
        }
        return extra;
    }

    private void layoutDisappearingScrap(final RecyclerView.Recycler recycler) {
        final List<RecyclerView.ViewHolder> scrapList = recycler.getScrapList();
        for (int index = scrapList.size() - 1; index >= 0; index--) {
            final RecyclerView.ViewHolder holder = scrapList.get(index);
            final View scrap = holder.itemView;
            final RecyclerView.LayoutParams params =
                    (RecyclerView.LayoutParams) scrap.getLayoutParams();
            if (params == null || params.isItemRemoved()) continue;
            final int position = params.getViewLayoutPosition();
            if (position < 0 || position >= mCount) continue;
            if (mHasPreLayoutBounds) {
                getDecoratedBoundsWithMargins(scrap, mDecor);
                final int scrapStart = mVertical ? mDecor.top : mDecor.left;
                final int scrapEnd = mVertical ? mDecor.bottom : mDecor.right;
                if (scrapEnd <= mPreLayoutVisibleStart || scrapStart >= mPreLayoutVisibleEnd) {
                    continue;
                }
            }
            addDisappearingView(scrap);
            final int group = mLayoutIndex.groupForPosition(position);
            final long rawStart = mPixels.start(group) - mOffset;
            final int start =
                    (int)
                            Math.max(
                                    MIN_DISAPPEARING_OFFSET,
                                    Math.min(MAX_DISAPPEARING_OFFSET, rawStart));
            layoutTile(scrap, geometry(group).tile(position - mLayoutIndex.first(group)), start);
        }
    }

    private long clamp(final long offset) {
        final long limit = mContent - viewport();
        if (limit < 0) return mStackFromEnd ? limit : 0;
        return Math.max(0L, Math.min(limit, offset));
    }

    private int currentGroup() {
        return mPixels.groupForPixel(mOffset);
    }

    private void rememberAnchor() {
        viewportChanged();
        final int group = currentGroup();
        mAnchor = mLayoutIndex.first(group);
        mRemainder = mOffset - mPixels.start(group);
        if (mLayoutSections != null) {
            mAnchorSection = mLayoutSections.sectionAt(mAnchor);
            mAnchorLocal = mAnchor - mLayoutSections.start(mAnchorSection);
            final RecyclerView.Adapter<?> child = mLayoutSections.child(mAnchorSection);
            mAnchorId = child.hasStableIds() ? child.getItemId(mAnchorLocal) : RecyclerView.NO_ID;
        }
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
        if (mCount == 0) return 0;
        final long previousOffset = mOffset;
        final long destination = scrollDestination(distance);
        final int consumed = (int) ((destination - previousOffset) * orderSign());
        if (consumed == 0) return 0;
        mOffset = destination;
        final PatternChapterIndex.PinnedHeader next = mPixels.pinnedHeaderAt(mOffset);
        if (mPinnedHeader != next) mHeadingZ.clear();
        mPinnedHeader = next;
        final RecyclerView host = mHost.get();
        final View focusedChild = host != null ? host.getFocusedChild() : null;
        for (int index = getChildCount() - 1; index >= 0; index--) {
            final View row = getChildAt(index);
            final int position = getPosition(row);
            if (!isPositionVisible(position)
                    && !isFocusedCandidateMovingTowardViewport(
                            row, focusedChild, position, previousOffset, destination)) {
                removeAndRecycleViewAt(index, recycler);
            }
        }
        if (mVertical) offsetChildrenVertical(-consumed);
        else offsetChildrenHorizontal(-consumed);
        fill(recycler, mOffset, mOffset + viewport(), false);
        rememberAnchor();
        return consumed;
    }

    private boolean isFocusedCandidateMovingTowardViewport(
            final View row,
            final View focusedChild,
            final int position,
            final long previousOffset,
            final long nextOffset) {
        if (!row.hasFocus() && row != focusedChild) return false;
        if (position < 0 || position >= mCount || mPixels == null || mLayoutIndex == null) {
            return false;
        }
        final int group = mLayoutIndex.groupForPosition(position);
        final PatternGeometry.Tile tile =
                geometry(group).tile(position - mLayoutIndex.first(group));
        final long tileStart = mPixels.start(group) + tile.mStart;
        final long tileEnd = mPixels.start(group) + tile.mEnd;
        if (nextOffset > previousOffset) return tileStart >= nextOffset + viewport();
        if (nextOffset < previousOffset) return tileEnd <= nextOffset;
        return false;
    }

    @Override
    public void collectInitialPrefetchPositions(
            final int itemCount, final LayoutPrefetchRegistry registry) {
        if (itemCount == 0) return;
        final int target =
                mPendingPosition == RecyclerView.NO_POSITION ? mRestoredTile : mPendingPosition;
        if (target != RecyclerView.NO_POSITION) {
            registry.addPosition(Math.min(itemCount - 1, target), 0);
            return;
        }
        final PatternChapterIndex index = requestedIndex(itemCount);
        if (index != mRequestedIndex) return;
        if (mInitialAnchor && mStackFromEnd) {
            registry.addPosition(itemCount - 1, 0);
            return;
        }
        final int group = index.groupForPosition(Math.min(itemCount - 1, mAnchor));
        final int first = index.first(group);
        final GridPatternGroupDefinition definition = index.definition(group);
        final int leading = definition.getFirstGridGroupPosition(index.count(group));
        final int previous = definition.getFirstGridGroupPosition(leading);
        if (previous >= 0
                && startLine(definition.itemAt(previous))
                        == startLine(definition.itemAt(leading))) {
            registry.addPosition(first + previous, 0);
        }
        registry.addPosition(first + leading, 0);
    }

    private int startLine(final GridPatternItemDefinition tile) {
        return mVertical ? tile.getTop() : tile.getLeft();
    }

    @Override
    public void collectAdjacentPrefetchPositions(
            final int dx,
            final int dy,
            final RecyclerView.State state,
            final LayoutPrefetchRegistry registry) {
        final int distance = mVertical ? dy : dx;
        if (distance == 0
                || mCount == 0
                || state.isPreLayout()
                || state.getItemCount() != mCount
                || mLayoutVersion != mRequestedVersion
                || (mLookup != null && sectionDataPending())
                || mPendingPosition != RecyclerView.NO_POSITION) return;
        adjacentPositions(distance, registry);
    }

    boolean mediaPositions(
            final RecyclerView host, final int direction, final LayoutPrefetchRegistry registry) {
        if (mHost.get() != host
                || host.hasPendingAdapterUpdates()
                || host.isLayoutRequested()
                || host.isComputingLayout()
                || mCount == 0
                || mPixels == null
                || mLayoutVersion != mRequestedVersion
                || mPendingPosition != RecyclerView.NO_POSITION
                || (mLookup != null && sectionDataPending())) return false;
        adjacentPositions(direction == 0 ? orderSign() : direction, registry);
        return true;
    }

    PatternGeometry.Tile mediaTile(final int position) {
        final int group = mLayoutIndex.groupForPosition(position);
        return geometry(group).tile(position - mLayoutIndex.first(group));
    }

    private void adjacentPositions(final int distance, final LayoutPrefetchRegistry registry) {
        final int size = viewport();
        final boolean forward = mReverseLayout ? distance < 0 : distance > 0;
        final long edge = forward ? mOffset + size : mOffset;
        final long low = forward ? edge : Math.max(0, edge - size);
        final long high = forward ? Math.min(mContent, edge + size) : edge;
        if (low >= high) return;
        final int front = mPixels.groupForPixel(low);
        final int back = mPixels.groupForPixel(high - 1);
        for (int group = forward ? front : back;
                group >= front && group <= back;
                group += forward ? 1 : -1) {
            if (registerNearestEdge(group, low, high, forward, registry)) return;
        }
    }

    private boolean registerNearestEdge(
            final int group,
            final long low,
            final long high,
            final boolean forward,
            final LayoutPrefetchRegistry registry) {
        final long start = mPixels.start(group);
        final PatternGeometry geometry = geometry(group);
        geometry.intersecting(low - start, high - start, mLayoutIndex.count(group), mVisible);
        final int first = mLayoutIndex.first(group);
        long nearest = Long.MAX_VALUE;
        int candidate = RecyclerView.NO_POSITION;
        int neighbor = RecyclerView.NO_POSITION;
        for (int index = mVisible.nextSetBit(0);
                index >= 0;
                index = mVisible.nextSetBit(index + 1)) {
            final PatternGeometry.Tile tile = geometry.tile(index);
            final long gap = forward ? start + tile.mStart - low : high - (start + tile.mEnd);
            if (gap < 0 || gap > nearest) continue;
            if (gap == nearest && neighbor != RecyclerView.NO_POSITION) continue;
            final int position = first + index;
            if (findViewByPosition(position) != null) continue;
            if (gap < nearest) {
                nearest = gap;
                candidate = position;
                neighbor = RecyclerView.NO_POSITION;
            } else if (neighbor == RecyclerView.NO_POSITION) {
                neighbor = position;
            }
        }
        if (candidate == RecyclerView.NO_POSITION) return false;
        registry.addPosition(candidate, (int) nearest);
        if (neighbor != RecyclerView.NO_POSITION) registry.addPosition(neighbor, (int) nearest);
        return true;
    }

    View pinnedExposureView() {
        return mPinnedHeader == null ? null : findViewByPosition(mPinnedHeader.mPosition);
    }

    boolean isPositionVisible(final int position) {
        if (position < 0 || position >= mCount || viewport() == 0) return false;
        if (mPinnedHeader != null && position == mPinnedHeader.mPosition) return true;
        final int group = mLayoutIndex.groupForPosition(position);
        final PatternGeometry.Tile tile =
                geometry(group).tile(position - mLayoutIndex.first(group));
        final long start = mPixels.start(group) - mOffset;
        return start + tile.mEnd > 0 && start + tile.mStart < viewport();
    }

    boolean isPinnedHeaderOriginOffScreen(final int position) {
        return mPinnedHeader != null
                && position == mPinnedHeader.mPosition
                && mOffset > mPinnedHeader.mNaturalStart;
    }

    private void fill(
            final RecyclerView.Recycler recycler,
            final long windowStart,
            final long windowEnd,
            final boolean preLayout) {
        if (viewport() == 0) {
            mSectionDrawing.clear();
            return;
        }
        // Actual heading views follow the adapter-sorted body views in drawing and hit-test
        // order. Keeping this partition as they enter and leave the pin avoids detaching focus.
        int bodies = getChildCount();
        while (mLayoutIndex.hasPinnedHeaders()
                && bodies > 0
                && mLayoutIndex.isPinnedHeader(
                        mLayoutIndex.groupForPosition(getPosition(getChildAt(bodies - 1))))) {
            bodies--;
        }
        int heading = bodies;
        View pinned = null;
        if (mPinnedHeader != null) {
            final int at = insertionIndex(heading, getChildCount(), mPinnedHeader.mPosition);
            pinned =
                    placeHeading(
                            recycler,
                            at,
                            mPinnedHeader.mGroup,
                            mPinnedHeader.mPosition,
                            mPinnedHeader.placedStart(mOffset),
                            preLayout);
        }
        int child = 0;
        final int last = mLayoutIndex.groupCount() - 1;
        int group = mPixels.groupForPixel(windowStart);
        while (true) {
            final long groupStart = mPixels.start(group);
            final long start = groupStart - mOffset;
            if (groupStart >= windowEnd) break;
            final PatternGeometry geometry = geometry(group);
            geometry.intersecting(
                    windowStart - groupStart,
                    windowEnd - groupStart,
                    mLayoutIndex.count(group),
                    mVisible);
            final int first = mLayoutIndex.first(group);
            final boolean headingGroup = mLayoutIndex.isPinnedHeader(group);
            for (int index = mVisible.nextSetBit(0);
                    index >= 0;
                    index = mVisible.nextSetBit(index + 1)) {
                final int position = first + index;
                if (headingGroup) {
                    heading = insertionIndex(heading, getChildCount(), position);
                    if (mPinnedHeader == null || position != mPinnedHeader.mPosition) {
                        placeHeading(recycler, heading, group, position, groupStart, preLayout);
                    }
                    heading++;
                    continue;
                }
                child = insertionIndex(child, bodies, position);
                final View retained = child < bodies ? getChildAt(child) : null;
                if (retained == null || getPosition(retained) != position) {
                    final View entering = mItemAccessibility.obtain(recycler, position, preLayout);
                    addView(entering, child);
                    bodies++;
                    heading++;
                    layoutTile(entering, geometry.tile(index), (int) start);
                }
                child++;
            }
            if (group == last) break;
            group++;
        }
        if (pinned != null) mHeadingZ.place((ViewGroup) pinned.getParent(), pinned);
        if (mLayoutIndex.hasDecorations())
            mSectionDrawing.commit(mPixels, mVertical, mOffset, pinned, mReverseLayout);
        else mSectionDrawing.clear();
    }

    private int insertionIndex(int child, final int end, final int position) {
        while (child < end && getPosition(getChildAt(child)) < position) child++;
        return child;
    }

    private View placeHeading(
            final RecyclerView.Recycler recycler,
            final int child,
            final int group,
            final int position,
            final long contentStart,
            final boolean preLayout) {
        final int start = (int) (contentStart - mOffset);
        final View heading = getChildAt(child);
        if (heading == null || getPosition(heading) != position) {
            final View entering = mItemAccessibility.obtain(recycler, position, preLayout);
            addView(entering, child);
            layoutTile(entering, geometry(group).tile(0), start);
            return entering;
        }
        getDecoratedBoundsWithMargins(heading, mDecor);
        if (mVertical)
            heading.offsetTopAndBottom(
                    getPaddingTop() + physicalStart(start, mDecor.height()) - mDecor.top);
        else
            heading.offsetLeftAndRight(
                    getPaddingLeft() + physicalStart(start, mDecor.width()) - mDecor.left);
        return heading;
    }

    private void layoutTile(final View child, final PatternGeometry.Tile tile, final int start) {
        calculateItemDecorationsForChild(child, mDecor);
        final RecyclerView.LayoutParams params =
                (RecyclerView.LayoutParams) child.getLayoutParams();
        final int width =
                Math.max(
                        0,
                        tile.mWidth
                                - mDecor.left
                                - mDecor.right
                                - params.leftMargin
                                - params.rightMargin);
        final int height =
                Math.max(
                        0,
                        tile.mHeight
                                - mDecor.top
                                - mDecor.bottom
                                - params.topMargin
                                - params.bottomMargin);
        child.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        final int left =
                getPaddingLeft()
                        + (mVertical ? tile.mLeft : physicalStart(start + tile.mLeft, tile.mWidth));
        final int top =
                getPaddingTop()
                        + (mVertical ? physicalStart(start + tile.mTop, tile.mHeight) : tile.mTop);
        layoutDecoratedWithMargins(child, left, top, left + tile.mWidth, top + tile.mHeight);
    }

    @Override
    public void scrollToPosition(final int position) {
        mChapterAccessibility.clear();
        requestPosition(position, null);
    }

    /**
     * Places a tile at a signed pixel distance from the padded leading edge on the next layout.
     *
     * @param position target adapter position
     * @param edgeFromPadding signed offset in pixels from the padded leading edge
     */
    public void scrollToPositionWithOffset(final int position, final int edgeFromPadding) {
        mChapterAccessibility.clear();
        requestPosition(position, edgeFromPadding);
    }

    private void requestPosition(final int position, final Integer edgeFromPadding) {
        mFocusPivotScrolling = false;
        cancelFocusAlignment();
        if (mScrollRequest != null) {
            finishRequest(ScrollCompletion.Outcome.REPLACED);
            final RecyclerView host = mHost.get();
            if (host != null) host.stopScroll();
        }
        mPendingEdge = edgeFromPadding;
        mPolicyAnchor = null;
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
                || mPixels == null
                || mLayoutVersion != mRequestedVersion) {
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
                || (mCount != 0 && (mPixels == null || mLayoutVersion != mRequestedVersion)))
            return ViewportState.EMPTY;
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
            mViewportObservers = new ViewportObservers(new ViewportSource(this));
        }
        mViewportObservers.add(mHost.get(), listener);
    }

    private static final class ViewportSource implements ViewportObservers.Source {
        private final PatternLayoutManager mManager;

        ViewportSource(final PatternLayoutManager manager) {
            mManager = manager;
        }

        @Override
        public ViewportState getViewportState() {
            return mManager.getViewportState();
        }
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
        mFocusPivotScrolling = false;
        cancelFocusAlignment();
        final int target = scroller.getTargetPosition();
        if (mScrollRequest != null && !mScrollRequest.owns(scroller))
            finishRequest(ScrollCompletion.Outcome.REPLACED);
        if (target != RecyclerView.NO_POSITION
                && mChapterAccessibility.pending(mLayoutIndex) >= 0) {
            mChapterAccessibility.clear();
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
        if (state != RecyclerView.SCROLL_STATE_IDLE) {
            if (state == RecyclerView.SCROLL_STATE_DRAGGING) {
                mFocusPivotScrolling = false;
                cancelFocusAlignment();
            } else if (!mFocusAwaitingIdle) {
                cancelFocusAlignment();
            }
        } else {
            mFocusPivotScrolling = false;
            if (mFocusAwaitingIdle) {
                mFocusAwaitingIdle = false;
                if (mFocusKeyline != null) mFocusKeyline.request(mHost.get());
            }
        }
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
                || host.getAdapter() == null) return false;
        final int count = host.getAdapter().getItemCount();
        if (count == 0) return false;
        final int target = Math.max(0, Math.min(position, count - 1));
        if (completion == null) {
            host.smoothScrollToPosition(target);
            return true;
        }
        finishRequest(ScrollCompletion.Outcome.REPLACED);
        mScrollRequest = new PatternScrollRequest(this, host, target, completion);
        mScrollRequest.start();
        return true;
    }

    long distanceToTileStart(final int position) {
        if (position < 0 || position >= mCount) return 0;
        return Math.abs(tileStart(position) - mOffset);
    }

    long scrollDestination(final int delta) {
        return clamp(mOffset + (long) orderSign() * delta);
    }

    void finished(final PatternScrollRequest request) {
        if (mScrollRequest == request) mScrollRequest = null;
    }

    private void finishRequest(final ScrollCompletion.Outcome outcome) {
        if (mScrollRequest != null) mScrollRequest.finish(outcome);
    }

    long itemVersion() {
        return mItemVersion;
    }

    int smoothItemTarget() {
        return mSmoothItemTarget;
    }

    @Override
    public void smoothScrollToPosition(
            final RecyclerView host, final RecyclerView.State state, final int position) {
        if (state.getItemCount() == 0) return;
        mPolicyAnchor = null;
        final LinearSmoothScroller scroller = new LinearSmoothScroller(host.getContext());
        scroller.setTargetPosition(Math.max(0, Math.min(position, state.getItemCount() - 1)));
        startSmoothScroll(scroller);
    }

    @Override
    public PointF computeScrollVectorForPosition(final int position) {
        if (mCount == 0) return null;
        final int target = Math.max(0, Math.min(mCount - 1, position));
        final int direction = orderSign() * Long.compare(tileStart(target), mOffset);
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
        if (mPendingPosition != RecyclerView.NO_POSITION && mPendingEdge != null)
            state.putInt("pendingEdge", mPendingEdge);
        int tile = mRestoredTile;
        for (int index = 0; index < getChildCount(); index++) {
            final int position = getPosition(getChildAt(index));
            if (isPositionVisible(position)) {
                tile = position;
                break;
            }
        }
        state.putInt("tile", tile);
        int focusedPosition = mLastFocusedPosition;
        long focusedId = mLastFocusedId;
        int focusedDescendantId = mLastFocusedDescendantId;
        boolean focusedIsRow = mLastFocusedIsRow;
        final RecyclerView host = mHost.get();
        if (host != null) {
            final View liveFocus = host.findFocus();
            final View liveRow = liveFocus != null ? findContainingItemView(liveFocus) : null;
            if (liveRow != null) {
                final int livePos = getPosition(liveRow);
                if (livePos != RecyclerView.NO_POSITION) {
                    focusedPosition = livePos;
                    final RecyclerView.ViewHolder holder = host.getChildViewHolder(liveRow);
                    focusedId = holder != null ? holder.getItemId() : RecyclerView.NO_ID;
                    focusedIsRow = liveFocus == liveRow;
                    focusedDescendantId = focusedIsRow ? View.NO_ID : liveFocus.getId();
                }
            }
        }
        if (focusedPosition != RecyclerView.NO_POSITION || focusedId != RecyclerView.NO_ID) {
            state.putInt(FOCUSED_POSITION, focusedPosition);
            state.putLong(FOCUSED_ID, focusedId);
            state.putInt(FOCUSED_DESCENDANT_ID, focusedDescendantId);
            state.putBoolean(FOCUSED_IS_ROW, focusedIsRow);
        }
        if (mLookup != null && mPendingPosition == RecyclerView.NO_POSITION) {
            final RecyclerPolicyAnchor policy =
                    mPolicyAnchor != null
                            ? mPolicyAnchor
                            : RecyclerPolicyAnchor.capture(
                                    host, this, mLaidOutViewport, mPinnedHeader);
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
            }
        }
        mRestoredTile = state.getInt("tile", RecyclerView.NO_POSITION);
        mLastFocusedPosition = state.getInt(FOCUSED_POSITION, RecyclerView.NO_POSITION);
        mLastFocusedId = state.getLong(FOCUSED_ID, RecyclerView.NO_ID);
        mLastFocusedDescendantId = state.getInt(FOCUSED_DESCENDANT_ID, View.NO_ID);
        mLastFocusedIsRow = state.getBoolean(FOCUSED_IS_ROW, false);
        mRestoreFocusPending =
                mPendingPosition == RecyclerView.NO_POSITION
                        && (mLastFocusedPosition != RecyclerView.NO_POSITION
                                || mLastFocusedId != RecyclerView.NO_ID);
        requestLayout();
    }

    @Override
    public void onItemsAdded(final RecyclerView host, final int position, final int count) {
        onSectionStructureChanged(host);
        if (mCount > 0 && position <= mAnchor) mAnchor += count;
        if (mLastFocusedPosition != RecyclerView.NO_POSITION && position <= mLastFocusedPosition) {
            mLastFocusedPosition += count;
        }
    }

    @Override
    public void onItemsRemoved(final RecyclerView host, final int position, final int count) {
        onSectionStructureChanged(host);
        if (mLayoutSections != null
                && position <= mAnchor - mAnchorLocal
                && (long) position + count
                        >= (long) mAnchor - mAnchorLocal + mLayoutSections.count(mAnchorSection)) {
            mRecoverSectionAnchor = true;
        }
        if (position <= mAnchor) mAnchor = Math.max(position, mAnchor - count);
        if (mLastFocusedPosition != RecyclerView.NO_POSITION) {
            if (mLastFocusedPosition >= position && mLastFocusedPosition < position + count) {
                mLastFocusedPosition = RecyclerView.NO_POSITION;
            } else if (mLastFocusedPosition >= position + count) {
                mLastFocusedPosition -= count;
            }
        }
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
        if (mLastFocusedPosition != RecyclerView.NO_POSITION) {
            if (mLastFocusedPosition >= from && mLastFocusedPosition - from < count) {
                mLastFocusedPosition = to + (mLastFocusedPosition - from);
            } else {
                if (mLastFocusedPosition >= from + count) mLastFocusedPosition -= count;
                if (mLastFocusedPosition >= to) mLastFocusedPosition += count;
            }
        }
    }

    @Override
    public void onItemsChanged(final RecyclerView host) {
        onSectionStructureChanged(host);
        mRecoverSectionAnchor = true;
    }

    private void onSectionStructureChanged(final RecyclerView host) {
        mItemVersion++;
        rememberHost(host);
        if (mLookup != null && !isAttachedToWindow()) invalidateIndex();
    }

    @Override
    public View onFocusSearchFailed(
            final View focused,
            final int direction,
            final RecyclerView.Recycler recycler,
            final RecyclerView.State state) {
        if (getChildCount() == 0 || mPixels == null || mLayoutIndex == null) return null;
        final int resolvedDirection;
        if (direction == View.FOCUS_FORWARD) {
            resolvedDirection =
                    mVertical
                            ? View.FOCUS_DOWN
                            : (getLayoutDirection() == View.LAYOUT_DIRECTION_RTL
                                    ? View.FOCUS_LEFT
                                    : View.FOCUS_RIGHT);
        } else if (direction == View.FOCUS_BACKWARD) {
            resolvedDirection =
                    mVertical
                            ? View.FOCUS_UP
                            : (getLayoutDirection() == View.LAYOUT_DIRECTION_RTL
                                    ? View.FOCUS_RIGHT
                                    : View.FOCUS_LEFT);
        } else {
            resolvedDirection = direction;
        }
        final boolean forward =
                resolvedDirection
                        == (mVertical
                                ? (mReverseLayout ? View.FOCUS_UP : View.FOCUS_DOWN)
                                : (mReverseLayout ? View.FOCUS_LEFT : View.FOCUS_RIGHT));
        final boolean backward =
                resolvedDirection
                        == (mVertical
                                ? (mReverseLayout ? View.FOCUS_DOWN : View.FOCUS_UP)
                                : (mReverseLayout ? View.FOCUS_RIGHT : View.FOCUS_LEFT));
        if (!forward && !backward) return null;
        final int size = viewport();
        if (size <= 0) return null;
        final ViewGroup host = (ViewGroup) getChildAt(0).getParent();
        if (host == null) return null;
        final View focusedChild = focused != null ? findContainingItemView(focused) : null;
        for (int step = 0; step < MAX_FOCUS_SEARCH_VIEWPORTS; step++) {
            final long chunkStart;
            final long chunkEnd;
            if (forward) {
                chunkStart = mOffset + (long) (step + 1) * size;
                if (chunkStart >= mContent) break;
                chunkEnd = Math.min(mContent, chunkStart + size);
            } else {
                chunkEnd = mOffset - (long) step * size;
                if (chunkEnd <= 0L) break;
                chunkStart = Math.max(0L, chunkEnd - size);
            }
            if (chunkEnd <= chunkStart) break;
            fill(recycler, chunkStart, chunkEnd, state.isPreLayout());
            final View nextFocus =
                    FocusFinder.getInstance().findNextFocus(host, focused, direction);
            final View keepChild = nextFocus != null ? findContainingItemView(nextFocus) : null;
            for (int index = getChildCount() - 1; index >= 0; index--) {
                final View child = getChildAt(index);
                if (child == null || child == keepChild || child == focusedChild) continue;
                final int position = getPosition(child);
                if (!isPositionVisible(position)) {
                    removeAndRecycleViewAt(index, recycler);
                }
            }
            if (nextFocus != null) return nextFocus;
        }
        return null;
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

    private PatternChapterIndex accessibilityIndex(final int count) {
        // Attached views still belong to the last layout until RecyclerView applies the update.
        return mLayoutIndex != null && mLayoutIndex.itemCount() == count
                ? mLayoutIndex
                : requestedIndex(count);
    }

    private int collectionSize(final int count, final boolean along) {
        if (count == 0) return 0;
        final PatternChapterIndex index = accessibilityIndex(count);
        return along ? bounded(index.line(index.groupCount())) : index.breadth();
    }

    private static int bounded(final long coordinate) {
        return (int) Math.min(Integer.MAX_VALUE, coordinate);
    }

    private PatternChapterIndex committedAccessibilityChapters() {
        final RecyclerView host = mHost.get();
        return host != null
                        && host.getLayoutManager() == this
                        && host.isEnabled()
                        && !host.isLayoutSuppressed()
                        && mLookup != null
                        && mPixels != null
                        && mCount > 0
                        && mLayoutVersion == mRequestedVersion
                        && !host.hasPendingAdapterUpdates()
                ? mLayoutIndex
                : null;
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(
            final RecyclerView.Recycler recycler,
            final RecyclerView.State state,
            final AccessibilityNodeInfoCompat info) {
        super.onInitializeAccessibilityNodeInfo(recycler, state, info);
        final PatternChapterIndex index = committedAccessibilityChapters();
        if (index != null)
            mChapterAccessibility.describe(
                    mHost.get(), info.unwrap(), index, index.first(currentGroup()));
        if (!mReverseLayout) return;
        info.removeAction(
                AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SCROLL_FORWARD);
        info.removeAction(
                AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SCROLL_BACKWARD);
        if (mOffset < clamp(mContent))
            info.addAction(
                    AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SCROLL_FORWARD);
        if (mOffset > 0)
            info.addAction(
                    AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SCROLL_BACKWARD);
    }

    @Override
    public boolean performAccessibilityAction(
            final RecyclerView.Recycler recycler,
            final RecyclerView.State state,
            final int action,
            final Bundle arguments) {
        if (ChapterAccessibility.handles(action)) {
            final PatternChapterIndex index = committedAccessibilityChapters();
            if (index == null) return false;
            final int target =
                    mChapterAccessibility.request(index, index.first(currentGroup()), action);
            if (target < 0) return false;
            requestPosition(target, 0);
            return true;
        }
        int physical = action;
        if (mReverseLayout) {
            if (action == AccessibilityNodeInfoCompat.ACTION_SCROLL_FORWARD)
                physical = AccessibilityNodeInfoCompat.ACTION_SCROLL_BACKWARD;
            else if (action == AccessibilityNodeInfoCompat.ACTION_SCROLL_BACKWARD)
                physical = AccessibilityNodeInfoCompat.ACTION_SCROLL_FORWARD;
        }
        return super.performAccessibilityAction(recycler, state, physical, arguments);
    }

    @Override
    public void onInitializeAccessibilityNodeInfoForItem(
            final RecyclerView.Recycler recycler,
            final RecyclerView.State state,
            final View host,
            final AccessibilityNodeInfoCompat info) {
        final int position = getPosition(host);
        if (position < 0 || position >= state.getItemCount()) return;
        final PatternChapterIndex index = accessibilityIndex(state.getItemCount());
        final int group = index.groupForPosition(position);
        final long line = index.line(group);
        final GridPatternItemDefinition tile =
                index.definition(group).itemAt(position - index.first(group));
        final int row = bounded((mVertical ? line : 0L) + tile.getTop());
        final int column = bounded((mVertical ? 0L : line) + tile.getLeft());
        final boolean heading = index.isHeader(group);
        if (heading) info.setHeading(true);
        info.setCollectionItemInfo(
                AccessibilityNodeInfoCompat.CollectionItemInfoCompat.obtain(
                        row,
                        tile.getHeight(),
                        column,
                        tile.getWidth(),
                        heading,
                        host.isSelected()));
    }

    @Override
    public void onInitializeAccessibilityEvent(
            final RecyclerView.Recycler recycler,
            final RecyclerView.State state,
            final AccessibilityEvent event) {
        super.onInitializeAccessibilityEvent(recycler, state, event);
        int first = RecyclerView.NO_POSITION;
        int last = RecyclerView.NO_POSITION;
        for (int index = 0; index < getChildCount(); index++) {
            final int position = getPosition(getChildAt(index));
            if (!isPositionVisible(position)) continue;
            if (first == RecyclerView.NO_POSITION || position < first) first = position;
            last = Math.max(last, position);
        }
        event.setFromIndex(first);
        event.setToIndex(last);
    }

    private int metric(final long value) {
        // Preserve direction at both ends even when content exceeds the platform's int range.
        if (mContent <= Integer.MAX_VALUE) return (int) value;
        return (int) ((double) value / mContent * Integer.MAX_VALUE);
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
        if (position < 0 || position >= mCount) return 0;
        final int group = mLayoutIndex.groupForPosition(position);
        if (group == mLayoutIndex.groupCount() - 1 && mOffset == clamp(mContent)) return 0;
        return orderSign() * (clamp(mPixels.start(group)) - mOffset);
    }

    int flingTarget(final int direction) {
        if (mCount == 0 || direction == 0) return RecyclerView.NO_POSITION;
        final int group = currentGroup();
        final int last = mLayoutIndex.groupCount() - 1;
        if (Integer.signum(direction) == orderSign()) {
            if (group == last || mOffset == clamp(mContent)) return RecyclerView.NO_POSITION;
            return mLayoutIndex.first(group + 1);
        }
        if (mOffset > mPixels.start(group)) return mLayoutIndex.first(group);
        return group == 0 ? RecyclerView.NO_POSITION : mLayoutIndex.first(group - 1);
    }
}
