// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview.internal;

import static mobi.parchment.widget.adapterview.AbstractAdapterView.UNKNOWN_SCROLL_OFFSET;

import android.graphics.PointF;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import androidx.annotation.RestrictTo;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import mobi.parchment.engine.PatternPinnedHeader;
import mobi.parchment.engine.PatternViewportEngine;
import mobi.parchment.widget.adapterview.OnViewportChangedListener;
import mobi.parchment.widget.adapterview.ScrollCompletion;
import mobi.parchment.widget.adapterview.ScrollState;
import mobi.parchment.widget.adapterview.SnapAlignment;
import mobi.parchment.widget.adapterview.ViewportObservers;
import mobi.parchment.widget.adapterview.ViewportState;

/**
 * Coordinates focus memory, reading-line alignment, offscreen focus search, smooth-scroll targets,
 * snap/fling targets, viewport observation, and accessibility semantics for {@code
 * PatternLayoutManager}.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public final class PatternNavigationCoordinator
        implements PatternFocusKeyline.Host,
                PatternFocusMemory.VisibilityCheck,
                PatternFocusNavigator.SearchHost,
                PatternScrollRequest.Host,
                RecyclerPolicyAnchor.LeadingInsetMeasure,
                ViewportObservers.Source {

    /** Minimal callbacks back into the owning {@code PatternLayoutManager}. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public interface Host {
        /**
         * Returns the owning {@link RecyclerView.LayoutManager}.
         *
         * @return layout manager
         */
        RecyclerView.LayoutManager layoutManager();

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
         * Returns whether a {@code PatternSnapHelper} is currently attached to {@code host}.
         *
         * @param host attached RecyclerView
         * @return {@code true} when snapping is active
         */
        boolean hasSnapHelper(RecyclerView host);

        /**
         * Fills a content-coordinate chunk for offscreen focus search.
         *
         * @param recycler RecyclerView recycler
         * @param chunkStart inclusive leading pixel
         * @param chunkEnd exclusive trailing pixel
         * @param preLayout {@code true} during pre-layout
         */
        void fillChunk(
                RecyclerView.Recycler recycler, long chunkStart, long chunkEnd, boolean preLayout);

        /**
         * Requests placement of {@code position} at {@code edgeFromPadding}.
         *
         * @param position target adapter position
         * @param edgeFromPadding optional signed offset from padded leading edge
         */
        void requestPosition(int position, Integer edgeFromPadding);
    }

    private final PatternLayoutState mState;
    private final PatternSectionIndexCache mSectionCache;
    private final PatternAccessibilityBridge mAccessibility;
    private final PatternFocusMemory mFocusMemory;
    private final PatternReducedMotion mReducedMotion;
    private final PatternAccessibilityBridge.HeadingAnnouncer mAnnouncer;
    private final MainThreadPoster mPoster;
    private final Host mHost;

    private PatternScrollRequest mScrollRequest;
    private PatternFocusKeyline mFocusKeyline;
    private ViewportObservers mViewportObservers;
    private ViewportState mViewportState = ViewportState.EMPTY;
    private int mSmoothItemTarget = RecyclerView.NO_POSITION;

    /**
     * Creates a navigation coordinator backed by the shared layout state and collaborators.
     *
     * @param state shared layout state
     * @param sectionCache section index cache
     * @param accessibility accessibility bridge
     * @param focusMemory focus memory state machine
     * @param reducedMotion reduced-motion observer
     * @param announcer heading arrival announcer
     * @param poster main-thread poster
     * @param host owning layout manager callbacks
     */
    public PatternNavigationCoordinator(
            final PatternLayoutState state,
            final PatternSectionIndexCache sectionCache,
            final PatternAccessibilityBridge accessibility,
            final PatternFocusMemory focusMemory,
            final PatternReducedMotion reducedMotion,
            final PatternAccessibilityBridge.HeadingAnnouncer announcer,
            final MainThreadPoster poster,
            final Host host) {
        mState = state;
        mSectionCache = sectionCache;
        mAccessibility = accessibility;
        mFocusMemory = focusMemory;
        mReducedMotion = reducedMotion;
        mAnnouncer = announcer;
        mPoster = poster;
        mHost = host;
    }

    /**
     * Attaches accessibility and reduced-motion observers to {@code host}.
     *
     * @param host attached RecyclerView
     */
    public void onAttachedToWindow(final RecyclerView host) {
        mAccessibility.attach(host);
        mReducedMotion.attach(host);
    }

    /** Detaches observers and cancels in-flight smooth scroll or focus alignment. */
    public void onDetachedFromWindow() {
        finishRequest(ScrollCompletion.Outcome.INTERRUPTED);
        mAccessibility.detach();
        mReducedMotion.detach();
        cancelFocusKeyline();
    }

    /** Cancels active focus-keyline pivot scrolling and queued alignment callbacks. */
    public void cancelFocusKeyline() {
        if (mFocusKeyline != null) {
            mFocusKeyline.clearPivotScrolling();
            mFocusKeyline.cancelAlignment();
        }
    }

    /**
     * Configures reading-line focus alignment, or clears it when {@code alignment} is {@code null}.
     *
     * @param alignment reading-line alignment, or {@code null}
     */
    public void setFocusAlignment(final SnapAlignment alignment) {
        if (mFocusKeyline != null) mFocusKeyline.cancelAlignment();
        mFocusKeyline =
                alignment == null ? null : new PatternFocusKeyline(this, alignment, mReducedMotion);
        if (mFocusKeyline != null) {
            mFocusKeyline.scheduleOrAwaitIdle(mHost.host());
        }
    }

    /**
     * Records child focus and schedules reading-line alignment when not in touch mode.
     *
     * @param parent host RecyclerView
     * @param child direct item child view
     * @param focused focused descendant view, or {@code null}
     * @return {@code true} if handled by reading-line alignment, {@code false} to delegate to super
     */
    public boolean onRequestChildFocus(
            final RecyclerView parent, final View child, final View focused) {
        mFocusMemory.rememberChild(parent, mHost.layoutManager(), child, focused);
        if (mFocusKeyline == null || focused == null || parent.isInTouchMode()) {
            return false;
        }
        if (mFocusKeyline.isPivotScrolling() || mHost.layoutManager().isSmoothScrolling()) {
            finishRequest(ScrollCompletion.Outcome.INTERRUPTED);
            mFocusKeyline.clearPivotScrolling();
            parent.stopScroll();
        }
        mFocusKeyline.request(parent);
        return true;
    }

    /**
     * Attempts to re-enter the remembered focus target when focus returns from outside.
     *
     * @param recyclerView host RecyclerView
     * @param views destination focusable list
     * @param direction focus direction
     * @param focusableMode focusable mode flags
     * @return {@code true} if a remembered target supplied focusables
     */
    public boolean addRememberedFocusables(
            final RecyclerView recyclerView,
            final ArrayList<View> views,
            final int direction,
            final int focusableMode) {
        if (recyclerView.hasFocus() || recyclerView.isInTouchMode() || !mFocusMemory.hasMemory()) {
            return false;
        }
        final View target = rememberedFocusTarget(recyclerView);
        if (target == null) return false;
        final int before = views.size();
        target.addFocusables(views, direction, focusableMode);
        return views.size() > before;
    }

    /**
     * Reveals {@code rect} inside {@code child} while clearing an active pinned header when needed.
     *
     * @param parent host RecyclerView
     * @param child item child view
     * @param rect rectangle in child coordinates
     * @param immediate {@code true} for immediate scroll
     * @param focusedChildVisible {@code true} to keep focused child visible
     * @return {@code Boolean.TRUE}/{@code Boolean.FALSE} if handled, or {@code null} to delegate to
     *     super
     */
    public Boolean requestChildRectangleClearingHeader(
            final RecyclerView parent,
            final View child,
            final Rect rect,
            final boolean immediate,
            final boolean focusedChildVisible) {
        final RecyclerView.LayoutManager layout = mHost.layoutManager();
        final int clearance =
                PatternFocusNavigator.pinnedHeaderClearanceFor(
                        layout,
                        mState.mPinnedHeader,
                        child,
                        mState.mOffset,
                        mState.viewportExtent(layout));
        if (clearance <= 0) return null;
        return Boolean.valueOf(
                PatternFocusNavigator.requestChildRectangleClearingHeader(
                        layout,
                        parent,
                        child,
                        rect,
                        immediate,
                        focusedChildVisible,
                        mState.mVertical,
                        mState.mReverseLayout,
                        clearance));
    }

    /**
     * Expands offscreen chunks during failed focus search when adjacent geometry is committed.
     *
     * @param focused currently focused view
     * @param direction focus search direction
     * @param recycler RecyclerView recycler
     * @param state RecyclerView state
     * @return next focusable view, or {@code null}
     */
    public View onFocusSearchFailed(
            final View focused,
            final int direction,
            final RecyclerView.Recycler recycler,
            final RecyclerView.State state) {
        if (currentEngine() == null || !canUseAdjacentGeometry(state)) return null;
        final RecyclerView.LayoutManager layout = mHost.layoutManager();
        return PatternFocusNavigator.findNextOffscreenFocus(
                layout,
                this,
                focused,
                direction,
                recycler,
                state,
                mState.mVertical,
                mState.mReverseLayout,
                mState.mOffset,
                mState.mContent,
                mState.viewportExtent(layout));
    }

    /**
     * Collects initial prefetch positions for a cold or pending-jump layout pass.
     *
     * @param itemCount adapter item count
     * @param registry destination prefetch registry
     */
    public void collectInitialPrefetchPositions(
            final int itemCount, final RecyclerView.LayoutManager.LayoutPrefetchRegistry registry) {
        if (itemCount == 0) return;
        final int target =
                mState.hasPendingPosition() ? mState.mPendingPosition : mState.mRestoredTile;
        final PatternSectionIndexCache.Snapshot snapshot =
                target == RecyclerView.NO_POSITION
                        ? mSectionCache.resolveRequested(
                                itemCount,
                                mHost.layoutManager().isAttachedToWindow(),
                                mHost.host(),
                                mHost.currentAdapter(),
                                false)
                        : null;
        PatternPrefetchPlanner.collectInitial(
                itemCount,
                target,
                mState.mInitialAnchor,
                mState.mStackFromEnd,
                mState.mAnchor,
                mState.mVertical,
                snapshot != null ? snapshot.engine() : null,
                snapshot,
                registry);
    }

    /**
     * Collects adjacent prefetch positions ahead of an incremental scroll delta.
     *
     * @param dx horizontal scroll delta
     * @param dy vertical scroll delta
     * @param state RecyclerView state
     * @param registry destination prefetch registry
     */
    public void collectAdjacentPrefetchPositions(
            final int dx,
            final int dy,
            final RecyclerView.State state,
            final RecyclerView.LayoutManager.LayoutPrefetchRegistry registry) {
        final int distance = mState.mVertical ? dy : dx;
        final PatternViewportEngine engine = currentEngine();
        if (distance == 0 || engine == null || !canUseAdjacentGeometry(state)) return;
        final RecyclerView.LayoutManager layout = mHost.layoutManager();
        PatternPrefetchPlanner.collectAdjacent(
                layout,
                engine,
                distance,
                mState.mVertical,
                mState.mReverseLayout,
                mState.mOffset,
                mState.mContent,
                mState.viewportExtent(layout),
                registry);
    }

    /**
     * Collects upcoming media positions for {@code host} when layout and adapter state are settled.
     *
     * @param host attached RecyclerView
     * @param direction signed travel direction, or {@code 0} for default reading order
     * @param registry destination prefetch registry
     * @return {@code true} when geometry was committed and queried
     */
    public boolean collectMediaPositions(
            final RecyclerView host,
            final int direction,
            final RecyclerView.LayoutManager.LayoutPrefetchRegistry registry) {
        final PatternViewportEngine engine = currentEngine();
        final RecyclerView.LayoutManager layout = mHost.layoutManager();
        if (mHost.host() != host
                || host.hasPendingAdapterUpdates()
                || host.isLayoutRequested()
                || host.isComputingLayout()
                || mState.mCount == 0
                || engine == null
                || !mSectionCache.isCommittedVersionCurrent()
                || mState.hasPendingPosition()
                || (mSectionCache.hasLookup()
                        && mSectionCache.isSectionDataPending(
                                layout.isAttachedToWindow(), host, mHost.currentAdapter()))) {
            return false;
        }
        PatternPrefetchPlanner.collectAdjacent(
                layout,
                engine,
                direction == 0 ? mState.orderSign() : direction,
                mState.mVertical,
                mState.mReverseLayout,
                mState.mOffset,
                mState.mContent,
                mState.viewportExtent(layout),
                registry);
        return true;
    }

    private boolean canUseAdjacentGeometry(final RecyclerView.State state) {
        return mState.mCount > 0
                && !state.isPreLayout()
                && state.getItemCount() == mState.mCount
                && mSectionCache.isCommittedVersionCurrent()
                && (!mSectionCache.hasLookup()
                        || !mSectionCache.isSectionDataPending(
                                mHost.layoutManager().isAttachedToWindow(),
                                mHost.host(),
                                mHost.currentAdapter()))
                && !mState.hasPendingPosition();
    }

    /**
     * Finalizes post-layout focus restoration, anchor capture, focus-keyline scheduling, and
     * chapter arrival announcements.
     *
     * @param host attached host RecyclerView, or {@code null}
     * @param engine committed viewport engine
     * @param policy active policy anchor for this pass, or {@code null}
     * @param policyPosition resolved adapter position for {@code policy}
     * @param placingTile {@code true} when an explicit jump was applied
     * @param ownedKeyboard {@code true} when {@code host} held keyboard focus before layout
     */
    public void finishPostLayout(
            final RecyclerView host,
            final PatternViewportEngine engine,
            final RecyclerPolicyAnchor policy,
            final int policyPosition,
            final boolean placingTile,
            final boolean ownedKeyboard) {
        final RecyclerView.LayoutManager layout = mHost.layoutManager();
        if (!mSectionCache.isCommittedVersionCurrent()) {
            mSectionCache.scheduleRetryLayout();
        } else if (policy != null && policy == mState.mPolicyAnchor) {
            mState.clearPolicyAnchor();
            mFocusMemory.setRestorePending(false);
            policy.restoreFocus(
                    host, layout, mState.mLaidOutViewport, ownedKeyboard, policyPosition);
        } else if (mFocusMemory.isRestorePending()
                && host != null
                && !mState.mLaidOutViewport.isEmpty()) {
            mFocusMemory.setRestorePending(false);
            if (ownedKeyboard || host.hasFocus() || host.getRootView().findFocus() == null) {
                final View target = rememberedFocusTarget(host);
                if (target != null && !target.isFocused()) target.requestFocus();
            }
        }
        mState.rememberAnchor(engine, mSectionCache);
        notifyViewportChanged(host);
        mState.mRestoredTile = RecyclerView.NO_POSITION;
        if (mFocusKeyline != null && host != null) {
            mFocusKeyline.afterLayout(host);
            // Reattaching a scrap view can report its existing focus as a new request.
            if (placingTile) mFocusKeyline.cancelAlignment();
        }
        final int heading =
                mAccessibility.pendingChapterHeading(
                        mState.chapterSnapshotToken(mSectionCache.layoutVersion()));
        if (heading >= 0) {
            mAccessibility.onChapterArrived(
                    engine.firstPositionInGroup(engine.groupForPixel(mState.mOffset)),
                    layout.findViewByPosition(heading),
                    mAnnouncer);
        }
    }

    /**
     * Handles an accepted smooth-scroll request with optional completion delivery.
     *
     * @param position target adapter position
     * @param completion optional terminal completion callback
     * @return {@code true} if the request was accepted
     */
    public boolean smoothScrollToPosition(final int position, final ScrollCompletion completion) {
        final RecyclerView host = mHost.host();
        if (host == null
                || !host.isAttachedToWindow()
                || host.getLayoutManager() != mHost.layoutManager()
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
        mScrollRequest = new PatternScrollRequest(this, host, target, completion, mPoster);
        mScrollRequest.start();
        return true;
    }

    /**
     * Prepares focus-keyline, scroll-request, and chapter-navigation state before starting {@code
     * scroller}.
     *
     * @param scroller incoming smooth scroller
     * @return target position to track after {@code super.startSmoothScroll}
     */
    public int beforeStartSmoothScroll(final RecyclerView.SmoothScroller scroller) {
        cancelFocusKeyline();
        final int target = scroller.getTargetPosition();
        if (mScrollRequest != null && !mScrollRequest.owns(scroller)) {
            finishRequest(ScrollCompletion.Outcome.REPLACED);
        }
        if (target != RecyclerView.NO_POSITION
                && mAccessibility.pendingChapterHeading(
                                mState.chapterSnapshotToken(mSectionCache.layoutVersion()))
                        >= 0) {
            mAccessibility.clearChapterNavigation();
            mState.clearPendingJump();
        }
        return target;
    }

    /**
     * Records the active smooth-scroll target item position.
     *
     * @param target smooth-scroll target position
     */
    public void setSmoothItemTarget(final int target) {
        mSmoothItemTarget = target;
    }

    /**
     * Returns the active smooth-scroll target item position, or {@link RecyclerView#NO_POSITION}.
     *
     * @return smooth-scroll target position
     */
    public int smoothItemTarget() {
        return mSmoothItemTarget;
    }

    /**
     * Updates scroll-request, focus-keyline, viewport observers, and target state on scroll state
     * change.
     *
     * @param state new {@link RecyclerView} scroll state
     */
    public void onScrollStateChanged(final int state) {
        final RecyclerView host = mHost.host();
        if (mScrollRequest != null) mScrollRequest.stateChanged(state);
        if (mFocusKeyline != null) mFocusKeyline.onScrollStateChanged(state, host);
        notifyViewportChanged(host);
        if (state != RecyclerView.SCROLL_STATE_SETTLING
                || !mHost.layoutManager().isSmoothScrolling()) {
            mSmoothItemTarget = RecyclerView.NO_POSITION;
        }
    }

    /**
     * Cancels any active scroll request and stops the host scroller when an explicit position jump
     * replaces it.
     */
    public void cancelForExplicitPosition() {
        cancelFocusKeyline();
        if (mScrollRequest != null) {
            finishRequest(ScrollCompletion.Outcome.REPLACED);
            final RecyclerView host = mHost.host();
            if (host != null) host.stopScroll();
        }
    }

    /**
     * Finishes the active smooth-scroll request with {@code outcome} if one is running.
     *
     * @param outcome terminal scroll outcome
     */
    public void finishRequest(final ScrollCompletion.Outcome outcome) {
        if (mScrollRequest != null) mScrollRequest.finish(outcome);
    }

    /**
     * Computes the unit scroll direction vector toward {@code position}.
     *
     * @param position target adapter position
     * @return unit scroll vector, or {@code null} when unmeasured or empty
     */
    public PointF computeScrollVectorForPosition(final int position) {
        final PatternViewportEngine engine = currentEngine();
        if (mState.mCount == 0 || engine == null) return null;
        final int target = Math.max(0, Math.min(mState.mCount - 1, position));
        final int direction =
                mState.orderSign() * Long.compare(engine.tileStart(target), mState.mOffset);
        return new PointF(mState.mVertical ? 0 : direction, mState.mVertical ? direction : 0);
    }

    /**
     * Computes the signed fling target position for {@code PatternSnapHelper}.
     *
     * @param direction signed velocity signum
     * @return target adapter position, or {@link RecyclerView#NO_POSITION}
     */
    public int flingTarget(final int direction) {
        final PatternViewportEngine engine = currentEngine();
        if (mState.mCount == 0 || direction == 0 || engine == null) {
            return RecyclerView.NO_POSITION;
        }
        final int viewportSize = mState.viewportExtent(mHost.layoutManager());
        final long offset = mState.mOffset;
        final int group = engine.groupForPixel(offset);
        final int last = engine.groupCount() - 1;
        if (Integer.signum(direction) == mState.orderSign()) {
            if (group == last || offset == mState.clamp(mState.mContent, viewportSize)) {
                return RecyclerView.NO_POSITION;
            }
            return engine.firstPositionInGroup(group + 1);
        }
        if (offset > engine.groupStartPixel(group)) return engine.firstPositionInGroup(group);
        return group == 0 ? RecyclerView.NO_POSITION : engine.firstPositionInGroup(group - 1);
    }

    /**
     * Returns the exact committed scroll offset in pixels, or {@code UNKNOWN_SCROLL_OFFSET}.
     *
     * @return signed pixel offset, or {@code UNKNOWN_SCROLL_OFFSET}
     */
    public long getScrollOffsetPixels() {
        final RecyclerView host = mHost.host();
        if (host == null
                || !host.isAttachedToWindow()
                || host.getLayoutManager() != mHost.layoutManager()
                || host.hasPendingAdapterUpdates()
                || host.isComputingLayout()
                || currentEngine() == null
                || !mSectionCache.isCommittedVersionCurrent()) {
            return UNKNOWN_SCROLL_OFFSET;
        }
        return mState.signedScrollOffset();
    }

    /**
     * Registers a viewport observer.
     *
     * @param listener observer to add
     */
    public void addOnViewportChangedListener(final OnViewportChangedListener listener) {
        if (listener == null) return;
        if (mViewportObservers == null) {
            mViewportObservers = new ViewportObservers(this);
        }
        mViewportObservers.add(mHost.host(), listener);
    }

    /**
     * Unregisters a viewport observer.
     *
     * @param listener observer to remove
     */
    public void removeOnViewportChangedListener(final OnViewportChangedListener listener) {
        if (mViewportObservers != null) mViewportObservers.remove(listener);
    }

    /**
     * Notifies viewport observers of a committed layout, scroll, or host change.
     *
     * @param host attached host RecyclerView, or {@code null}
     */
    public void notifyViewportChanged(final RecyclerView host) {
        if (mViewportObservers != null) mViewportObservers.changed(host);
    }

    /**
     * Populates collection-level accessibility actions and reverse-scroll actions.
     *
     * @param info node info to update
     */
    public void describeCollection(final AccessibilityNodeInfoCompat info) {
        final PatternViewportEngine committed = committedAccessibilityChapters();
        final int currentFirst =
                committed != null
                        ? committed.firstPositionInGroup(committed.groupForPixel(mState.mOffset))
                        : 0;
        final int viewportSize = mState.viewportExtent(mHost.layoutManager());
        mAccessibility.describeCollection(
                mHost.host(),
                info,
                committed,
                mState.chapterSnapshotToken(mSectionCache.layoutVersion()),
                currentFirst,
                mState.mReverseLayout,
                mState.mOffset,
                mState.clamp(mState.mContent, viewportSize));
    }

    /**
     * Handles Parchment chapter accessibility actions when applicable.
     *
     * @param action accessibility action ID
     * @return {@code true} if handled, {@code false} when unavailable
     */
    public boolean performChapterAction(final int action) {
        final PatternViewportEngine committed = committedAccessibilityChapters();
        if (committed == null) return false;
        final int target =
                mAccessibility.requestChapterAction(
                        committed,
                        mState.chapterSnapshotToken(mSectionCache.layoutVersion()),
                        committed.firstPositionInGroup(committed.groupForPixel(mState.mOffset)),
                        action);
        if (target < 0) return false;
        mHost.requestPosition(target, 0);
        return true;
    }

    /**
     * Returns the collection row or column count for accessibility.
     *
     * @param count state item count
     * @param along {@code true} for scroll-axis line count, {@code false} for cross-axis breadth
     * @return bounded collection size
     */
    public int collectionSize(final int count, final boolean along) {
        if (count == 0) return 0;
        final PatternSectionIndexCache.Snapshot snapshot =
                mSectionCache.accessibilitySnapshot(
                        count,
                        mHost.layoutManager().isAttachedToWindow(),
                        mHost.host(),
                        mHost.currentAdapter());
        return PatternAccessibilityBridge.collectionSize(snapshot.engine(), along);
    }

    /**
     * Populates item-level accessibility metadata for {@code itemView}.
     *
     * @param itemCount state item count
     * @param itemView item root view
     * @param info node info to populate
     */
    public void populateItemAccessibilityInfo(
            final int itemCount, final View itemView, final AccessibilityNodeInfoCompat info) {
        final RecyclerView.LayoutManager layout = mHost.layoutManager();
        final int position = layout.getPosition(itemView);
        if (position < 0 || position >= itemCount) return;
        final PatternSectionIndexCache.Snapshot snapshot =
                mSectionCache.accessibilitySnapshot(
                        itemCount,
                        layout.isAttachedToWindow(),
                        mHost.host(),
                        mHost.currentAdapter());
        PatternAccessibilityBridge.populateItemInfo(
                snapshot.engine(), snapshot, position, mState.mVertical, itemView, info);
    }

    /**
     * Populates visible bounds on an accessibility scroll event.
     *
     * @param event event to update
     */
    public void populateAccessibilityEvent(final AccessibilityEvent event) {
        PatternAccessibilityBridge.populateEventBounds(mHost.layoutManager(), this, event);
    }

    /**
     * Returns the attached pinned heading view, or {@code null}.
     *
     * @return pinned heading view, or {@code null}
     */
    public View pinnedExposureView() {
        final PatternPinnedHeader pinned = mState.mPinnedHeader;
        return pinned == null ? null : mHost.layoutManager().findViewByPosition(pinned.position());
    }

    @Override
    public ViewportState getViewportState() {
        final RecyclerView host = mHost.host();
        final RecyclerView.LayoutManager layout = mHost.layoutManager();
        if (!isViewportReady(host, layout)) {
            return ViewportState.EMPTY;
        }
        int first = RecyclerView.NO_POSITION;
        int last = RecyclerView.NO_POSITION;
        int edge = 0;
        final boolean vertical = mState.mVertical;
        for (int i = 0; i < layout.getChildCount(); i++) {
            final View child = layout.getChildAt(i);
            final int position = layout.getPosition(child);
            if (!isPositionVisible(position)) continue;
            if (first == RecyclerView.NO_POSITION || position < first) {
                first = position;
                edge =
                        vertical
                                ? child.getTop() - layout.getPaddingTop()
                                : child.getLeft() - layout.getPaddingLeft();
            }
            last = Math.max(last, position);
        }
        final int width =
                Math.max(0, layout.getWidth() - layout.getPaddingLeft() - layout.getPaddingRight());
        final int height =
                Math.max(
                        0, layout.getHeight() - layout.getPaddingTop() - layout.getPaddingBottom());
        final int count = mState.mCount;
        mViewportState =
                ViewportObservers.capture(
                        mViewportState,
                        first,
                        last,
                        edge,
                        count,
                        width,
                        height,
                        count == 0 ? UNKNOWN_SCROLL_OFFSET : getScrollOffsetPixels(),
                        vertical,
                        scrollStateFor(host.getScrollState()));
        return mViewportState;
    }

    @Override
    public boolean isOwnedHost(final RecyclerView view) {
        return view.getLayoutManager() == mHost.layoutManager();
    }

    @Override
    public boolean isVertical() {
        return mState.mVertical;
    }

    @Override
    public boolean isReverseLayout() {
        return mState.mReverseLayout;
    }

    @Override
    public boolean isSmoothScrolling() {
        return mHost.layoutManager().isSmoothScrolling();
    }

    @Override
    public View pinnedHeadingView() {
        return pinnedExposureView();
    }

    @Override
    public boolean canScrollBy(final int delta) {
        return scrollDestination(delta) != mState.mOffset;
    }

    @Override
    public boolean isPositionVisible(final int position) {
        final RecyclerView.LayoutManager layout = mHost.layoutManager();
        return mState.isPositionVisible(currentEngine(), position, mState.viewportExtent(layout));
    }

    @Override
    public void fillChunk(
            final RecyclerView.Recycler recycler,
            final long chunkStart,
            final long chunkEnd,
            final boolean preLayout) {
        mHost.fillChunk(recycler, chunkStart, chunkEnd, preLayout);
    }

    @Override
    public RecyclerView.LayoutManager layoutManager() {
        return mHost.layoutManager();
    }

    @Override
    public long distanceToTileStart(final int position) {
        return mState.distanceToTileStart(currentEngine(), position);
    }

    @Override
    public long scrollDestination(final int delta) {
        return mState.scrollDestination(delta, mState.viewportExtent(mHost.layoutManager()));
    }

    @Override
    public long snapDistance(final int position) {
        final PatternViewportEngine engine = currentEngine();
        if (engine == null || position < 0 || position >= mState.mCount) return 0L;
        final int viewportSize = mState.viewportExtent(mHost.layoutManager());
        final int group = engine.groupForPosition(position);
        final long offset = mState.mOffset;
        if (group == engine.groupCount() - 1
                && offset == mState.clamp(mState.mContent, viewportSize)) {
            return 0L;
        }
        return mState.orderSign()
                * (mState.clamp(engine.groupStartPixel(group), viewportSize) - offset);
    }

    @Override
    public boolean hasSnapHelper() {
        final RecyclerView host = mHost.host();
        return host != null && mHost.hasSnapHelper(host);
    }

    @Override
    public void onScrollRequestFinished(final PatternScrollRequest request) {
        if (mScrollRequest == request) mScrollRequest = null;
    }

    @Override
    public int leadingInset(final Rect bounds, final Rect viewport) {
        return mState.leadingInset(bounds, viewport);
    }

    private View rememberedFocusTarget(final RecyclerView host) {
        final Rect laidOut = mState.mLaidOutViewport;
        if (host.getDescendantFocusability() == ViewGroup.FOCUS_BLOCK_DESCENDANTS
                || laidOut.isEmpty()) {
            return null;
        }
        final RecyclerView.LayoutManager layout = mHost.layoutManager();
        final View heading = pinnedExposureView();
        final View target =
                mFocusMemory.findTarget(
                        host,
                        mHost.currentAdapter(),
                        layout,
                        mState.mCount,
                        this,
                        heading == null ? laidOut : null);
        if (target == null || heading == null) return target;
        // A pinned heading may completely cover the part of a body control inside the viewport.
        // In that case let normal focus search offer other visible controls.
        final Rect visible = new Rect();
        target.getDrawingRect(visible);
        host.offsetDescendantRectToMyCoords(target, visible);
        if (!visible.intersect(laidOut)) return null;
        if (layout.findContainingItemView(target) == heading) return target;
        return heading.getLeft() <= visible.left
                        && heading.getTop() <= visible.top
                        && heading.getRight() >= visible.right
                        && heading.getBottom() >= visible.bottom
                ? null
                : target;
    }

    private boolean isViewportReady(
            final RecyclerView host, final RecyclerView.LayoutManager layout) {
        return host != null
                && host.isAttachedToWindow()
                && host.getLayoutManager() == layout
                && host.isLaidOut()
                && !host.hasPendingAdapterUpdates()
                && !host.isLayoutRequested()
                && !host.isComputingLayout()
                && (mState.mCount == 0
                        || (currentEngine() != null && mSectionCache.isCommittedVersionCurrent()));
    }

    private static ScrollState scrollStateFor(final int state) {
        if (state == RecyclerView.SCROLL_STATE_DRAGGING) return ScrollState.dragging;
        if (state == RecyclerView.SCROLL_STATE_SETTLING) return ScrollState.settling;
        return ScrollState.idle;
    }

    private PatternViewportEngine currentEngine() {
        final PatternSectionIndexCache.Snapshot snapshot = mSectionCache.layoutSnapshot();
        return snapshot != null ? snapshot.engine() : null;
    }

    private PatternViewportEngine committedAccessibilityChapters() {
        final RecyclerView host = mHost.host();
        final PatternViewportEngine engine = currentEngine();
        return host != null
                        && host.getLayoutManager() == mHost.layoutManager()
                        && host.isEnabled()
                        && !host.isLayoutSuppressed()
                        && mSectionCache.hasLookup()
                        && engine != null
                        && mState.mCount > 0
                        && mSectionCache.isCommittedVersionCurrent()
                        && !host.hasPendingAdapterUpdates()
                ? engine
                : null;
    }
}
