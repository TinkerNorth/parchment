// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.os.Handler;
import android.view.GestureDetector;
import android.view.MotionEvent;

/** {@link GestureDetector} extension that forwards pointer-up and cancel events to Parchment. */
public class AdapterViewGestureDetector extends GestureDetector {
    private ChildTouchGestureListener mChildTouchGestureListener;

    /**
     * Creates a gesture detector bound to a Parchment touch listener.
     *
     * @param context view context
     * @param listener Parchment child-touch gesture listener
     */
    public AdapterViewGestureDetector(
            final Context context, final ChildTouchGestureListener listener) {
        super(context, listener);
        initialize(listener);
    }

    /**
     * Creates a gesture detector with a custom handler.
     *
     * @param context view context
     * @param listener Parchment child-touch gesture listener
     * @param handler handler supplying the looper for gesture callbacks
     */
    public AdapterViewGestureDetector(
            final Context context,
            final ChildTouchGestureListener listener,
            final Handler handler) {
        super(context, listener, handler);
        initialize(listener);
    }

    /**
     * Creates a gesture detector with a custom handler and compatibility flag.
     *
     * @param context view context
     * @param listener Parchment child-touch gesture listener
     * @param handler handler supplying the looper for gesture callbacks
     * @param unused legacy multitouch flag passed through to {@link GestureDetector}
     */
    public AdapterViewGestureDetector(
            final Context context,
            final ChildTouchGestureListener listener,
            final Handler handler,
            final boolean unused) {
        super(context, listener, handler, unused);
        initialize(listener);
    }

    /**
     * Creates a gesture detector without an explicit {@link Context}.
     *
     * @param listener Parchment child-touch gesture listener
     * @deprecated Use {@link #AdapterViewGestureDetector(Context, ChildTouchGestureListener)}.
     */
    @java.lang.Deprecated
    @SuppressWarnings("deprecation") // Preserves the deprecated GestureDetector constructor.
    public AdapterViewGestureDetector(final ChildTouchGestureListener listener) {
        super(listener);
        initialize(listener);
    }

    /**
     * Creates a gesture detector with a handler and without an explicit {@link Context}.
     *
     * @param listener Parchment child-touch gesture listener
     * @param handler handler supplying the looper for gesture callbacks
     * @deprecated Use {@link #AdapterViewGestureDetector(Context, ChildTouchGestureListener,
     *     Handler)}.
     */
    @java.lang.Deprecated
    @SuppressWarnings("deprecation") // Preserves the deprecated GestureDetector constructor.
    public AdapterViewGestureDetector(
            final ChildTouchGestureListener listener, final Handler handler) {
        super(listener, handler);
        initialize(listener);
    }

    private void initialize(final ChildTouchGestureListener onGestureListenerListener) {
        mChildTouchGestureListener = onGestureListenerListener;
    }

    @Override
    public boolean onTouchEvent(final MotionEvent motionEvent) {
        final boolean isUsed = super.onTouchEvent(motionEvent);
        final int action = motionEvent.getAction();
        final boolean up = action == MotionEvent.ACTION_UP;
        final boolean cancel = action == MotionEvent.ACTION_CANCEL;

        if (mChildTouchGestureListener == null) return isUsed;
        // GestureDetector does not report the on Up so we report it ourselves.
        if (up) mChildTouchGestureListener.onUp();
        else if (cancel) mChildTouchGestureListener.onCancel();

        return isUsed;
    }
}
