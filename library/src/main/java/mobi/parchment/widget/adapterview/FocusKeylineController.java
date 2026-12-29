// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import androidx.annotation.RestrictTo;

/** Shares descendant bounds and the focus-to-layout handoff with the optional pattern bridge. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public abstract class FocusKeylineController implements Runnable {
    private final SnapAlignment mAlignment;
    private final Rect mBounds = new Rect();
    private final Rect mViewport = new Rect();
    private ViewGroup mPending;
    private boolean mPosted;

    /**
     * Creates a focus keyline controller for the given reading-line alignment.
     *
     * @param alignment target reading-line alignment
     */
    protected FocusKeylineController(final SnapAlignment alignment) {
        mAlignment = alignment;
    }

    /**
     * Schedules an alignment pass on the next animation frame for {@code host}.
     *
     * @param host attached collection view
     */
    public final void request(final ViewGroup host) {
        if (host == null || !host.isAttachedToWindow()) return;
        if (mPending != host) cancel();
        mPending = host;
        if (mPosted) return;
        mPosted = true;
        host.postOnAnimation(this);
    }

    /**
     * Re-evaluates viewport bounds after layout and schedules alignment if resized or pending.
     *
     * @param host laid-out collection view
     */
    public final void afterLayout(final ViewGroup host) {
        final int left = host.getPaddingLeft(), top = host.getPaddingTop();
        final int right = host.getWidth() - host.getPaddingRight();
        final int bottom = host.getHeight() - host.getPaddingBottom();
        final boolean resized =
                mViewport.left != left
                        || mViewport.top != top
                        || mViewport.right != right
                        || mViewport.bottom != bottom;
        mViewport.set(left, top, right, bottom);
        if ((resized && host.hasFocus()) || mPending == host) request(host);
    }

    /** Cancels any queued animation-frame alignment callback. */
    public final void cancel() {
        if (mPosted && mPending != null) mPending.removeCallbacks(this);
        mPending = null;
        mPosted = false;
    }

    @Override
    public final void run() {
        final ViewGroup host = mPending;
        mPosted = false;
        if (host == null) return;
        if (host.isLayoutRequested()) return;
        mPending = null;
        final View focus = host.findFocus();
        if (!host.isAttachedToWindow() || host.isInTouchMode() || focus == null || focus == host)
            return;
        final int distance = distance(host, focus);
        if (distance != 0) scroll(host, distance);
    }

    /**
     * Computes the signed pixel scroll needed to align {@code focus} on the reading line.
     *
     * @param host collection host view
     * @param focus currently focused descendant view
     * @return signed scroll distance in pixels
     */
    protected abstract int distance(ViewGroup host, View focus);

    /**
     * Scrolls {@code host} by {@code distance} pixels along its scroll axis.
     *
     * @param host collection host view
     * @param distance signed scroll distance in pixels
     */
    protected abstract void scroll(ViewGroup host, int distance);

    /**
     * Computes the signed scroll offset from {@code focused} to the configured reading line.
     *
     * @param host collection host view
     * @param focused currently focused descendant view
     * @param vertical {@code true} for vertical scrolling, {@code false} for horizontal
     * @param fromEnd {@code true} when logical reading-line coordinates run from the trailing edge
     * @return signed scroll distance in pixels
     */
    protected final int distance(
            final ViewGroup host,
            final View focused,
            final boolean vertical,
            final boolean fromEnd) {
        // Temporary B1 compatibility delegation until PR B2 updates
        // AbstractAdapterView.NativeFocusKeyline to pass layout.getPinnedHeading() and
        // layout.getScrollDirectionManager().reversed() explicitly to the 6-arg overload.
        View pinnedHeading = null;
        boolean reversed = fromEnd;
        if (host instanceof AbstractAdapterView) {
            final LayoutManager<?> layout = ((AbstractAdapterView<?, ?>) host).sceneLayout();
            pinnedHeading = layout.getPinnedHeading();
            reversed = layout.getScrollDirectionManager().reversed();
        }
        return distance(host, focused, vertical, fromEnd, pinnedHeading, reversed);
    }

    /**
     * Computes the signed scroll offset from {@code focused} to the configured reading line,
     * optionally excluding {@code pinnedHeading} from the leading or trailing viewport edge.
     *
     * @param host collection host view
     * @param focused currently focused descendant view
     * @param vertical {@code true} for vertical scrolling, {@code false} for horizontal
     * @param fromEnd {@code true} when logical reading-line coordinates run from the trailing edge
     * @param pinnedHeading optional pinned heading child view occupying the leading/trailing edge
     * @param reversed {@code true} when physical progression runs from the trailing edge
     * @return signed scroll distance in pixels
     */
    protected final int distance(
            final ViewGroup host,
            final View focused,
            final boolean vertical,
            final boolean fromEnd,
            final View pinnedHeading,
            final boolean reversed) {
        if (!computeUntransformedBounds(host, focused, mBounds)) return 0;
        int leading = vertical ? host.getPaddingTop() : host.getPaddingLeft();
        int trailing =
                vertical
                        ? host.getHeight() - host.getPaddingBottom()
                        : host.getWidth() - host.getPaddingRight();
        if (pinnedHeading != null
                && pinnedHeading.getParent() == host
                && !isDescendantOrSame(pinnedHeading, focused)) {
            if (reversed) {
                final int headingStart =
                        vertical ? pinnedHeading.getTop() : pinnedHeading.getLeft();
                if (headingStart < trailing && headingStart > leading) {
                    trailing = headingStart;
                }
            } else {
                final int headingEnd =
                        vertical ? pinnedHeading.getBottom() : pinnedHeading.getRight();
                if (headingEnd > leading && headingEnd < trailing) {
                    leading = headingEnd;
                }
            }
        }
        final int extent = vertical ? mBounds.height() : mBounds.width();
        if (extent <= 0 || trailing <= leading) return 0;
        final long offset = mAlignment.start(trailing - leading, extent);
        final long desired = fromEnd ? trailing - extent - offset : leading + offset;
        final int actual = vertical ? mBounds.top : mBounds.left;
        return (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, actual - desired));
    }

    static boolean computeUntransformedBounds(
            final ViewGroup host, final View descendant, final Rect out) {
        if (host == null || descendant == null) return false;
        out.set(0, 0, descendant.getWidth(), descendant.getHeight());
        View current = descendant;
        while (current != host) {
            final ViewParent parent = current.getParent();
            if (!(parent instanceof View)) return false;
            final View parentView = (View) parent;
            out.offset(
                    current.getLeft() - parentView.getScrollX(),
                    current.getTop() - parentView.getScrollY());
            current = parentView;
        }
        return true;
    }

    private static boolean isDescendantOrSame(final View ancestor, final View descendant) {
        View current = descendant;
        while (current != null) {
            if (current == ancestor) return true;
            final ViewParent parent = current.getParent();
            current = parent instanceof View ? (View) parent : null;
        }
        return false;
    }
}
