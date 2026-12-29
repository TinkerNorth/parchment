// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview.internal;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import androidx.annotation.RestrictTo;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.RecyclerViewAccessibilityDelegate;
import mobi.parchment.R;
import mobi.parchment.engine.PatternViewportEngine;

/**
 * Accessibility collaborator managing item delegate hydration, collection/item semantics,
 * reverse-layout scroll actions, and {@link PatternViewportEngine}-backed chapter navigation.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public final class PatternAccessibilityBridge
        implements AccessibilityManager.AccessibilityStateChangeListener {

    /** Callback delivering API-versioned heading arrival announcements. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public interface HeadingAnnouncer {
        /**
         * Announces arrival at {@code heading} after a chapter navigation action completes.
         *
         * @param first first adapter position in the current group
         * @param heading arrived heading view, or {@code null}
         */
        void announceHeadingArrival(int first, View heading);
    }

    private RecyclerView mHost;
    private AccessibilityManager mAccessibility;
    private boolean mRefreshCustomDelegates;

    private long mChapterToken = Long.MIN_VALUE;
    private int mChapterTarget = RecyclerView.NO_POSITION;
    private int mVisibleAtArrival = RecyclerView.NO_POSITION;
    private boolean mChapterPending;

    /** Creates an accessibility bridge initially detached from any host RecyclerView. */
    public PatternAccessibilityBridge() {}

    /**
     * Attaches accessibility-state observation to {@code host}.
     *
     * @param host attached RecyclerView
     */
    public void attach(final RecyclerView host) {
        if (mAccessibility != null) {
            mAccessibility.removeAccessibilityStateChangeListener(this);
        }
        mHost = host;
        mAccessibility =
                (AccessibilityManager)
                        host.getContext().getSystemService(Context.ACCESSIBILITY_SERVICE);
        mRefreshCustomDelegates = false;
        if (mAccessibility == null) return;
        mAccessibility.addAccessibilityStateChangeListener(this);
        if (host.getChildCount() != 0 && mAccessibility.isEnabled()) {
            mRefreshCustomDelegates = true;
            host.requestLayout();
        }
    }

    /** Detaches accessibility-state observation and clears pending chapter navigation state. */
    public void detach() {
        if (mAccessibility != null) mAccessibility.removeAccessibilityStateChangeListener(this);
        mAccessibility = null;
        mHost = null;
        mRefreshCustomDelegates = false;
        clearChapterNavigation();
    }

    /** Marks the end of a non-empty layout pass so deferred custom-delegate rebinds finish. */
    public void finishLayout() {
        mRefreshCustomDelegates = false;
    }

    @Override
    public void onAccessibilityStateChanged(final boolean enabled) {
        if (enabled && mHost != null && mAccessibility != null && mAccessibility.isEnabled()) {
            mRefreshCustomDelegates = true;
            mHost.requestLayout();
        }
    }

    /**
     * Obtains a holder view from {@code recycler}, installing AndroidX's item accessibility
     * delegate when an accessibility service was enabled after initial binding.
     *
     * @param recycler RecyclerView recycler
     * @param position adapter item position
     * @param preLayout {@code true} during pre-layout
     * @return obtained item view
     */
    public View obtain(
            final RecyclerView.Recycler recycler, final int position, final boolean preLayout) {
        final View view = recycler.getViewForPosition(position);
        if (preLayout || mHost == null || mAccessibility == null || !mAccessibility.isEnabled()) {
            return view;
        }
        final ViewGroup.LayoutParams rawParams = view.getLayoutParams();
        if (rawParams instanceof RecyclerView.LayoutParams
                && ((RecyclerView.LayoutParams) rawParams).isItemRemoved()) {
            return view;
        }
        final RecyclerViewAccessibilityDelegate hostDelegate =
                mHost.getCompatAccessibilityDelegate();
        if (hostDelegate == null) return view;
        final AccessibilityDelegateCompat itemDelegate = hostDelegate.getItemDelegate();
        if (itemDelegate == null || ViewCompat.getAccessibilityDelegate(view) == itemDelegate) {
            return view;
        }
        if (!ViewCompat.hasAccessibilityDelegate(view)) {
            if (view.getImportantForAccessibility() == View.IMPORTANT_FOR_ACCESSIBILITY_AUTO) {
                view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            }
            ViewCompat.setAccessibilityDelegate(view, itemDelegate);
        } else if (mRefreshCustomDelegates) {
            // A holder bound before accessibility was enabled may already carry an application
            // delegate. Re-binding lets AndroidX save that delegate and restore it on recycle.
            recycler.bindViewToPosition(view, position);
        }
        return view;
    }

    /**
     * Returns whether {@code action} is one of Parchment's chapter-navigation accessibility
     * actions.
     *
     * @param action accessibility action ID
     * @return {@code true} if handled
     */
    public static boolean handlesChapterAction(final int action) {
        return action == R.id.parchment_next_chapter || action == R.id.parchment_previous_chapter;
    }

    /** Clears pending and remembered chapter-navigation cursor state. */
    public void clearChapterNavigation() {
        mChapterToken = Long.MIN_VALUE;
        mChapterTarget = RecyclerView.NO_POSITION;
        mVisibleAtArrival = RecyclerView.NO_POSITION;
        mChapterPending = false;
    }

    /**
     * Publishes chapter-navigation actions and reversed scroll-direction actions on the collection
     * node info.
     *
     * @param host host RecyclerView, or {@code null}
     * @param info node info to populate
     * @param committedEngine committed engine when chapter actions are eligible, or {@code null}
     * @param snapshotToken version token identifying the committed section structure
     * @param currentGroupFirst first adapter position of the current anchor group
     * @param reverseLayout {@code true} when physical progression is reversed
     * @param offset current scroll offset in content pixels
     * @param maxOffset clamped maximum scroll offset in content pixels
     */
    public void describeCollection(
            final RecyclerView host,
            final AccessibilityNodeInfoCompat info,
            final PatternViewportEngine committedEngine,
            final long snapshotToken,
            final int currentGroupFirst,
            final boolean reverseLayout,
            final long offset,
            final long maxOffset) {
        if (committedEngine != null && host != null && host.isEnabled()) {
            final AccessibilityNodeInfo unwrapped = info.unwrap();
            addChapterAction(
                    host,
                    unwrapped,
                    committedEngine,
                    snapshotToken,
                    currentGroupFirst,
                    R.id.parchment_previous_chapter,
                    R.string.parchment_previous_chapter);
            addChapterAction(
                    host,
                    unwrapped,
                    committedEngine,
                    snapshotToken,
                    currentGroupFirst,
                    R.id.parchment_next_chapter,
                    R.string.parchment_next_chapter);
        }
        if (!reverseLayout) return;
        info.removeAction(
                AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SCROLL_FORWARD);
        info.removeAction(
                AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SCROLL_BACKWARD);
        if (offset < maxOffset) {
            info.addAction(
                    AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SCROLL_FORWARD);
        }
        if (offset > 0L) {
            info.addAction(
                    AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SCROLL_BACKWARD);
        }
    }

    /**
     * Resolves and records the destination heading position for a chapter action.
     *
     * @param engine committed pattern viewport engine
     * @param snapshotToken version token identifying the committed section structure
     * @param currentGroupFirst first adapter position of the current anchor group
     * @param action chapter action ID
     * @return heading adapter position, or {@code -1} if unavailable
     */
    public int requestChapterAction(
            final PatternViewportEngine engine,
            final long snapshotToken,
            final int currentGroupFirst,
            final int action) {
        final int next = chapterTarget(engine, snapshotToken, currentGroupFirst, action);
        if (next >= 0) {
            mChapterToken = snapshotToken;
            mChapterTarget = next;
            mChapterPending = true;
        }
        return next;
    }

    /**
     * Returns the pending chapter heading position if still valid for {@code snapshotToken}.
     *
     * @param snapshotToken version token of the committed section structure
     * @return pending heading position, or {@code -1}
     */
    public int pendingChapterHeading(final long snapshotToken) {
        if (mChapterToken != snapshotToken) clearChapterNavigation();
        return mChapterPending ? mChapterTarget : -1;
    }

    /**
     * Completes a pending chapter navigation and announces the reached heading view.
     *
     * @param currentGroupFirst first adapter position in the arrived anchor group
     * @param heading arrived heading view, or {@code null}
     * @param announcer API-versioned heading announcer
     */
    public void onChapterArrived(
            final int currentGroupFirst, final View heading, final HeadingAnnouncer announcer) {
        mChapterPending = false;
        if (heading == null || !heading.isShown()) {
            clearChapterNavigation();
            return;
        }
        mVisibleAtArrival = currentGroupFirst;
        announcer.announceHeadingArrival(currentGroupFirst, heading);
    }

    /**
     * Maps scroll accessibility action constants across {@code reverseLayout}.
     *
     * @param action incoming accessibility action ID
     * @param reverseLayout {@code true} when physical progression is reversed
     * @return physical action ID to pass to {@link RecyclerView.LayoutManager}
     */
    public static int resolveScrollAction(final int action, final boolean reverseLayout) {
        if (!reverseLayout) return action;
        if (action == AccessibilityNodeInfoCompat.ACTION_SCROLL_FORWARD) {
            return AccessibilityNodeInfoCompat.ACTION_SCROLL_BACKWARD;
        }
        if (action == AccessibilityNodeInfoCompat.ACTION_SCROLL_BACKWARD) {
            return AccessibilityNodeInfoCompat.ACTION_SCROLL_FORWARD;
        }
        return action;
    }

    /**
     * Returns the collection row or column count along or across the scroll axis.
     *
     * @param engine pattern viewport engine, or {@code null} when empty
     * @param along {@code true} for scroll-axis line count, {@code false} for cross-axis breadth
     * @return bounded collection dimension
     */
    public static int collectionSize(final PatternViewportEngine engine, final boolean along) {
        if (engine == null || engine.itemCount() == 0) return 0;
        return along ? engine.lineCount() : engine.breadthUnits();
    }

    /**
     * Populates per-item {@link AccessibilityNodeInfoCompat.CollectionItemInfoCompat} and heading
     * semantics using {@link PatternViewportEngine} and {@link PatternGroupUnits}.
     *
     * @param engine pattern viewport engine for the current item count
     * @param unitsProvider grid-unit metadata provider matching {@code engine}
     * @param position adapter item position
     * @param vertical {@code true} for vertical scrolling
     * @param host item root view
     * @param info item accessibility node info
     */
    public static void populateItemInfo(
            final PatternViewportEngine engine,
            final PatternPrefetchPlanner.GroupUnitsProvider unitsProvider,
            final int position,
            final boolean vertical,
            final View host,
            final AccessibilityNodeInfoCompat info) {
        if (engine == null || position < 0 || position >= engine.itemCount()) return;
        final int group = engine.groupForPosition(position);
        if (group < 0) return;
        final long line = engine.lineForGroup(group);
        final PatternGroupUnits units = unitsProvider.unitsForGroup(group);
        final int tileIndex = position - engine.firstPositionInGroup(group);
        final int row = bounded((vertical ? line : 0L) + units.top(tileIndex));
        final int column = bounded((vertical ? 0L : line) + units.left(tileIndex));
        final boolean heading = engine.isHeaderGroup(group);
        if (heading) info.setHeading(true);
        info.setCollectionItemInfo(
                AccessibilityNodeInfoCompat.CollectionItemInfoCompat.obtain(
                        row,
                        units.height(tileIndex),
                        column,
                        units.width(tileIndex),
                        heading,
                        host.isSelected()));
    }

    /**
     * Populates visible {@code fromIndex} and {@code toIndex} on an accessibility event.
     *
     * @param layout owning layout manager
     * @param visibility visible-position predicate
     * @param event accessibility event to populate
     */
    public static void populateEventBounds(
            final RecyclerView.LayoutManager layout,
            final PatternFocusMemory.VisibilityCheck visibility,
            final AccessibilityEvent event) {
        int first = RecyclerView.NO_POSITION;
        int last = RecyclerView.NO_POSITION;
        for (int index = 0; index < layout.getChildCount(); index++) {
            final View child = layout.getChildAt(index);
            if (child == null) continue;
            final int position = layout.getPosition(child);
            if (!visibility.isPositionVisible(position)) continue;
            if (first == RecyclerView.NO_POSITION || position < first) first = position;
            last = Math.max(last, position);
        }
        event.setFromIndex(first);
        event.setToIndex(last);
    }

    private void addChapterAction(
            final View host,
            final AccessibilityNodeInfo node,
            final PatternViewportEngine engine,
            final long snapshotToken,
            final int first,
            final int action,
            final int labelRes) {
        if (chapterTarget(engine, snapshotToken, first, action) >= 0) {
            node.addAction(
                    new AccessibilityNodeInfo.AccessibilityAction(
                            action, host.getResources().getText(labelRes)));
        }
    }

    private int chapterTarget(
            final PatternViewportEngine engine,
            final long snapshotToken,
            final int first,
            final int action) {
        if (engine == null || !engine.hasChapterHeadings()) return -1;
        final boolean atCursor =
                mChapterToken == snapshotToken && (mChapterPending || first == mVisibleAtArrival);
        return engine.adjacentHeading(
                atCursor ? mChapterTarget : first, action == R.id.parchment_next_chapter);
    }

    private static int bounded(final long coordinate) {
        return (int) Math.min(Integer.MAX_VALUE, coordinate);
    }
}
