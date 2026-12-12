// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.RestrictTo;

/** Shares descendant bounds and the focus-to-layout handoff with the optional pattern bridge. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public abstract class FocusKeylineController implements Runnable {
    private final SnapAlignment mAlignment;
    private final Rect mBounds = new Rect();
    private final Rect mViewport = new Rect();
    private ViewGroup mPending;
    private boolean mPosted;

    protected FocusKeylineController(final SnapAlignment alignment) {
        mAlignment = alignment;
    }

    public final void request(final ViewGroup host) {
        if (host == null || !host.isAttachedToWindow()) return;
        if (mPending != host) cancel();
        mPending = host;
        if (mPosted) return;
        mPosted = true;
        host.postOnAnimation(this);
    }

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

    protected abstract int distance(ViewGroup host, View focus);

    protected abstract void scroll(ViewGroup host, int distance);

    protected final int distance(
            final ViewGroup host,
            final View focused,
            final boolean vertical,
            final boolean fromEnd) {
        focused.getDrawingRect(mBounds);
        host.offsetDescendantRectToMyCoords(focused, mBounds);
        final int leading = vertical ? host.getPaddingTop() : host.getPaddingLeft();
        final int trailing =
                vertical
                        ? host.getHeight() - host.getPaddingBottom()
                        : host.getWidth() - host.getPaddingRight();
        final int extent = vertical ? mBounds.height() : mBounds.width();
        if (extent <= 0 || trailing <= leading) return 0;
        final long offset = mAlignment.start(trailing - leading, extent);
        final long desired = fromEnd ? trailing - extent - offset : leading + offset;
        final int actual = vertical ? mBounds.top : mBounds.left;
        return (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, actual - desired));
    }
}
