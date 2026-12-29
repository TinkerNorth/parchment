// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview.internal;

import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.RestrictTo;
import androidx.recyclerview.widget.RecyclerView;
import mobi.parchment.widget.adapterview.FocusKeylineController;
import mobi.parchment.widget.adapterview.SnapAlignment;

/**
 * Focus reading-line alignment collaborator delegating pinned-heading clearance directly to {@link
 * FocusKeylineController} and zero-IPC {@link PatternReducedMotion}.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public final class PatternFocusKeyline extends FocusKeylineController {
    private static final int FOCUS_PIVOT_DURATION_MS = 180;

    /** Callback surface supplied by {@code PatternLayoutManager}. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public interface Host {
        /**
         * Returns whether {@code view} is currently driven by this layout manager.
         *
         * @param view candidate RecyclerView
         * @return {@code true} if owned
         */
        boolean isOwnedHost(RecyclerView view);

        /**
         * Returns whether scrolling is vertical.
         *
         * @return {@code true} for vertical scrolling
         */
        boolean isVertical();

        /**
         * Returns whether physical progression is reversed.
         *
         * @return {@code true} if reversed
         */
        boolean isReverseLayout();

        /**
         * Returns whether a smooth scroller is active.
         *
         * @return {@code true} when smooth scrolling
         */
        boolean isSmoothScrolling();

        /**
         * Returns the currently pinned heading view if attached, or {@code null}.
         *
         * @return pinned heading child view, or {@code null}
         */
        View pinnedHeadingView();

        /**
         * Returns whether scrolling by {@code delta} pixels would move the committed scroll offset.
         *
         * @param delta signed scroll delta in pixels
         * @return {@code true} if scrolling changes the committed offset
         */
        boolean canScrollBy(int delta);
    }

    private final Host mHost;
    private final PatternReducedMotion mReducedMotion;
    private boolean mAwaitingIdle;
    private boolean mPivotScrolling;

    /**
     * Creates a focus keyline controller for {@code host} and {@code alignment}.
     *
     * @param host layout manager host callbacks
     * @param alignment target reading-line alignment
     * @param reducedMotion zero-IPC reduced-motion monitor
     */
    public PatternFocusKeyline(
            final Host host,
            final SnapAlignment alignment,
            final PatternReducedMotion reducedMotion) {
        super(alignment);
        mHost = host;
        mReducedMotion = reducedMotion;
    }

    /**
     * Returns whether a focus-driven smooth pivot animation is currently in progress.
     *
     * @return {@code true} when pivot scrolling
     */
    public boolean isPivotScrolling() {
        return mPivotScrolling;
    }

    /** Clears the active focus-pivot flag without cancelling queued alignment callbacks. */
    public void clearPivotScrolling() {
        mPivotScrolling = false;
    }

    /** Cancels pending alignment callbacks and clears the awaiting-idle latch. */
    public void cancelAlignment() {
        mAwaitingIdle = false;
        cancel();
    }

    /**
     * Schedules alignment immediately or defers until idle when {@code host} is currently settling.
     *
     * @param host attached RecyclerView, or {@code null}
     */
    public void scheduleOrAwaitIdle(final RecyclerView host) {
        if (host != null
                && (host.getScrollState() == RecyclerView.SCROLL_STATE_SETTLING
                        || mHost.isSmoothScrolling())) {
            mAwaitingIdle = true;
        } else {
            request(host);
        }
    }

    /**
     * Updates focus-keyline state when {@link RecyclerView} scroll state changes.
     *
     * @param state new {@link RecyclerView} scroll state
     * @param host attached RecyclerView, or {@code null}
     */
    public void onScrollStateChanged(final int state, final RecyclerView host) {
        if (state != RecyclerView.SCROLL_STATE_IDLE) {
            if (state == RecyclerView.SCROLL_STATE_DRAGGING) {
                mPivotScrolling = false;
                cancelAlignment();
            } else if (!mAwaitingIdle) {
                cancelAlignment();
            }
        } else {
            mPivotScrolling = false;
            if (mAwaitingIdle) {
                mAwaitingIdle = false;
                request(host);
            }
        }
    }

    @Override
    protected int distance(final ViewGroup host, final View focused) {
        final RecyclerView view = (RecyclerView) host;
        if (!mHost.isOwnedHost(view)) return 0;
        final int state = view.getScrollState();
        if (state != RecyclerView.SCROLL_STATE_IDLE) {
            // RecyclerView can still be revealing a child when the next D-pad event arrives.
            mAwaitingIdle = state == RecyclerView.SCROLL_STATE_SETTLING;
            return 0;
        }
        final boolean reversed = mHost.isReverseLayout();
        return distance(
                host, focused, mHost.isVertical(), reversed, mHost.pinnedHeadingView(), reversed);
    }

    @Override
    protected void scroll(final ViewGroup host, final int distance) {
        final RecyclerView view = (RecyclerView) host;
        if (!mHost.canScrollBy(distance)) return;
        final int dx = mHost.isVertical() ? 0 : distance;
        final int dy = mHost.isVertical() ? distance : 0;
        if (mReducedMotion.isReducedMotion(host)
                || view.getOnFlingListener() != null
                || mHost.isSmoothScrolling()) {
            host.scrollBy(dx, dy);
            return;
        }
        mPivotScrolling = true;
        view.smoothScrollBy(dx, dy, null, FOCUS_PIVOT_DURATION_MS);
        if (view.getScrollState() == RecyclerView.SCROLL_STATE_IDLE) {
            mPivotScrolling = false;
        }
    }
}
