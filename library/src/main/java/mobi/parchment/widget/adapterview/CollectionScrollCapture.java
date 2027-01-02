// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.os.Build;
import android.os.CancellationSignal;
import android.view.ScrollCaptureCallback;
import android.view.ScrollCaptureSession;
import android.view.Surface;
import android.widget.Adapter;
import androidx.annotation.RequiresApi;
import java.util.function.Consumer;

@RequiresApi(Build.VERSION_CODES.S)
final class CollectionScrollCapture implements ScrollCaptureCallback {
    private final AbstractAdapterView<?, ?> mView;
    private ScrollCaptureSession mSession;
    private Adapter mAdapter;
    private int mGeneration;
    private StableLayoutManagerState mOriginal;
    private long mScrollDelta;
    private boolean mMoved;

    CollectionScrollCapture(final AbstractAdapterView<?, ?> view) {
        mView = view;
    }

    static void install(final AbstractAdapterView<?, ?> view) {
        view.setScrollCaptureCallback(new CollectionScrollCapture(view));
    }

    @Override
    public void onScrollCaptureSearch(final CancellationSignal signal, final Consumer<Rect> ready) {
        if (signal.isCanceled()) return;
        final Rect bounds = new Rect();
        if (!mView.sceneLayout().isCircular()
                && (mView.canScrollVertically(1) || mView.canScrollVertically(-1))
                && mView.getLocalVisibleRect(bounds)) {
            if (!bounds.intersect(
                    mView.getPaddingLeft(),
                    mView.getPaddingTop(),
                    mView.getWidth() - mView.getPaddingRight(),
                    mView.getHeight() - mView.getPaddingBottom())) bounds.setEmpty();
            final Rect clip = mView.getClipBounds();
            if (clip != null && !bounds.intersect(clip)) bounds.setEmpty();
        } else bounds.setEmpty();
        ready.accept(bounds);
    }

    @Override
    public void onScrollCaptureStart(
            final ScrollCaptureSession session,
            final CancellationSignal signal,
            final Runnable ready) {
        if (signal.isCanceled()) return;
        mSession = session;
        mAdapter = mView.getAdapter();
        mGeneration = mView.sceneLayout().bindingGeneration();
        mOriginal = mView.sceneLayout().mState.captureViewportState();
        mScrollDelta = 0;
        mMoved = false;
        ready.run();
    }

    @Override
    public void onScrollCaptureImageRequest(
            final ScrollCaptureSession session,
            final CancellationSignal signal,
            final Rect request,
            final Consumer<Rect> complete) {
        if (signal.isCanceled()) return;
        final Rect captured = new Rect();
        final Surface initialSurface = session != null ? session.getSurface() : null;
        if (mSession != null
                && session == mSession
                && mView.isAttachedToWindow()
                && mView.sceneLayout().bindingGeneration() == mGeneration
                && !request.isEmpty()
                && initialSurface != null
                && initialSurface.isValid()) {
            final Rect bounds = session.getScrollBounds();
            final long destination =
                    Math.min(
                            request.top,
                            Math.max(mScrollDelta, (long) request.bottom - bounds.height()));
            final int displacement =
                    (int)
                            Math.max(
                                    -Integer.MAX_VALUE,
                                    Math.min(Integer.MAX_VALUE, mScrollDelta - destination));
            if (displacement != 0) {
                final int applied = mView.scrollForInput(displacement);
                mScrollDelta -= applied;
                mMoved |= applied != 0;
            }
            final long top = Math.max(request.top, mScrollDelta);
            final long bottom = Math.min(request.bottom, mScrollDelta + bounds.height());
            if (top < bottom && mView.sceneLayout().bindingGeneration() == mGeneration) {
                captured.set(
                        Math.max(0, request.left),
                        (int) top,
                        Math.min(bounds.width(), request.right),
                        (int) bottom);
                if (!captured.isEmpty() && !signal.isCanceled()) {
                    final int x = bounds.left + captured.left;
                    final int y = bounds.top + (int) (top - mScrollDelta);
                    if (!draw(session.getSurface(), captured, x, y)) {
                        captured.setEmpty();
                    }
                } else captured.setEmpty();
            }
        }
        complete.accept(captured);
    }

    private boolean draw(final Surface surface, final Rect tile, final int x, final int y) {
        if (surface == null || !surface.isValid()) {
            return false;
        }
        final Canvas canvas;
        try {
            canvas = surface.lockHardwareCanvas();
        } catch (final IllegalStateException | Surface.OutOfResourcesException failed) {
            return false;
        }
        if (canvas == null) {
            return false;
        }
        boolean posted = false;
        try {
            canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
            canvas.clipRect(0, 0, tile.width(), tile.height());
            canvas.translate(-x, -y);
            mView.draw(canvas);
            posted = true;
        } finally {
            try {
                surface.unlockCanvasAndPost(canvas);
            } catch (final IllegalStateException | IllegalArgumentException failed) {
                posted = false;
            }
        }
        return posted;
    }

    @Override
    public void onScrollCaptureEnd(final Runnable ready) {
        if (mSession != null
                && mMoved
                && mView.isAttachedToWindow()
                && mAdapter == mView.getAdapter()) {
            mView.sceneLayout().onRestoreInstanceState(mOriginal);
            mView.scrollForInput(0);
            if (mView.canRestoreShelfFocus()) mView.sceneLayout().mFocus.restoreShelfFocus();
        }
        mSession = null;
        mAdapter = null;
        mOriginal = null;
        ready.run();
    }
}
