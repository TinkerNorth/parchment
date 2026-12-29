// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.graphics.BlendMode;
import android.graphics.ColorSpace;
import android.graphics.HardwareBufferRenderer;
import android.graphics.PixelFormat;
import android.graphics.RecordingCanvas;
import android.graphics.Rect;
import android.graphics.RenderNode;
import android.hardware.DataSpace;
import android.hardware.HardwareBuffer;
import android.hardware.SyncFence;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.AttachedSurfaceControl;
import android.view.SurfaceControl;
import androidx.annotation.RequiresApi;
import java.time.Duration;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * API 34+ {@link HardwareParallaxPlane.Backend} implementation backed by {@link SurfaceControl},
 * {@link HardwareBuffer}, and {@link HardwareBufferRenderer}.
 */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
final class Api34HardwareParallaxBackend implements HardwareParallaxPlane.Backend {
    private static final String SURFACE_NAME = "ParchmentParallaxPlane";
    private static final long BUFFER_USAGE =
            HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE
                    | HardwareBuffer.USAGE_GPU_COLOR_OUTPUT
                    | HardwareBuffer.USAGE_COMPOSER_OVERLAY;

    private final Executor mMainExecutor;

    Api34HardwareParallaxBackend(final Context context) {
        Executor executor = null;
        if (context != null) {
            try {
                executor = context.getMainExecutor();
            } catch (final RuntimeException ignored) {
                executor = null;
            }
        }
        if (executor == null) {
            executor = new HandlerMainExecutor(new Handler(Looper.getMainLooper()));
        }
        mMainExecutor = executor;
    }

    @Override
    public boolean isBufferSupported(final int width, final int height) {
        try {
            return HardwareBuffer.isSupported(
                    width, height, HardwareBuffer.RGBA_8888, 1, BUFFER_USAGE);
        } catch (final RuntimeException unavailable) {
            return false;
        }
    }

    @Override
    public boolean isHostReady(
            final ParallaxStage stage, final HardwareParallaxPlane.ParallaxSurfaceHost host) {
        if (host == null || !host.isSurfaceAvailable()) {
            return false;
        }
        final AttachedSurfaceControl root = stage.getRootSurfaceControl();
        if (root == null) {
            return false;
        }
        final SurfaceControl hostSc = host.getSurfaceControl();
        return hostSc != null && hostSc.isValid();
    }

    @Override
    public HardwareParallaxPlane.PlaneSurface createPlaneSurface(
            final HardwareParallaxPlane.ParallaxSurfaceHost host) {
        final SurfaceControl parentSc = host.getSurfaceControl();
        if (parentSc == null || !parentSc.isValid()) {
            return null;
        }
        try {
            final SurfaceControl sc =
                    new SurfaceControl.Builder()
                            .setName(SURFACE_NAME)
                            .setParent(parentSc)
                            .setHidden(true)
                            .setOpaque(true)
                            .setFormat(PixelFormat.RGBA_8888)
                            .build();
            return new Api34PlaneSurface(sc);
        } catch (final RuntimeException unavailable) {
            return null;
        }
    }

    @Override
    public HardwareParallaxPlane.FrameTransaction createTransaction() {
        try {
            return new Api34Transaction(new SurfaceControl.Transaction());
        } catch (final RuntimeException unavailable) {
            return null;
        }
    }

    @Override
    public boolean applyTransactionOnDraw(
            final ParallaxStage stage, final HardwareParallaxPlane.FrameTransaction transaction) {
        final AttachedSurfaceControl root = stage.getRootSurfaceControl();
        if (root == null || !(transaction instanceof Api34Transaction)) {
            return false;
        }
        try {
            return root.applyTransactionOnDraw(((Api34Transaction) transaction).nativeTx());
        } catch (final RuntimeException unavailable) {
            return false;
        }
    }

    @Override
    public HardwareParallaxPlane.BufferSlotBackend createBufferSlot(
            final int width, final int height) {
        final HardwareBuffer buffer;
        try {
            buffer =
                    HardwareBuffer.create(width, height, HardwareBuffer.RGBA_8888, 1, BUFFER_USAGE);
        } catch (final RuntimeException unavailable) {
            return null;
        }
        final HardwareBufferRenderer renderer;
        try {
            renderer = new HardwareBufferRenderer(buffer);
        } catch (final RuntimeException unavailable) {
            buffer.close();
            return null;
        }
        return new Api34BufferSlotBackend(buffer, renderer, mMainExecutor);
    }

    @Override
    public void executeOnMainThread(final Runnable action) {
        mMainExecutor.execute(action);
    }

    private static final class HandlerMainExecutor implements Executor {
        private final Handler mHandler;

        HandlerMainExecutor(final Handler handler) {
            mHandler = handler;
        }

        @Override
        public void execute(final Runnable command) {
            mHandler.post(command);
        }
    }

    private static final class Api34PlaneSurface implements HardwareParallaxPlane.PlaneSurface {
        private final SurfaceControl mSurfaceControl;
        private boolean mReleased;

        Api34PlaneSurface(final SurfaceControl surfaceControl) {
            mSurfaceControl = surfaceControl;
        }

        SurfaceControl nativeSurface() {
            return mSurfaceControl;
        }

        @Override
        public boolean isValid() {
            return !mReleased && mSurfaceControl.isValid();
        }

        @Override
        public void release() {
            if (mReleased) {
                return;
            }
            mReleased = true;
            mSurfaceControl.release();
        }
    }

    private static final class Api34FenceHandle implements HardwareParallaxPlane.FenceHandle {
        private final SyncFence mFence;
        private boolean mClosed;

        Api34FenceHandle(final SyncFence fence) {
            mFence = fence;
        }

        SyncFence validNativeFenceOrNull() {
            return !mClosed && mFence.isValid() ? mFence : null;
        }

        @Override
        public boolean awaitZero() {
            if (mClosed || !mFence.isValid()) {
                return true;
            }
            return mFence.await(Duration.ZERO);
        }

        @Override
        public void close() {
            if (mClosed) {
                return;
            }
            mClosed = true;
            mFence.close();
        }
    }

    private static final class ReleaseFenceConsumer implements Consumer<SyncFence> {
        private final HardwareParallaxPlane.ReleaseCallback mCallback;

        ReleaseFenceConsumer(final HardwareParallaxPlane.ReleaseCallback callback) {
            mCallback = callback;
        }

        @Override
        public void accept(final SyncFence fence) {
            mCallback.onRelease(fence != null ? new Api34FenceHandle(fence) : null);
        }
    }

    private static final class Api34Transaction implements HardwareParallaxPlane.FrameTransaction {
        private final SurfaceControl.Transaction mTransaction;
        private boolean mClosed;

        Api34Transaction(final SurfaceControl.Transaction transaction) {
            mTransaction = transaction;
        }

        SurfaceControl.Transaction nativeTx() {
            return mTransaction;
        }

        @Override
        public void setBuffer(
                final HardwareParallaxPlane.PlaneSurface surface,
                final HardwareParallaxPlane.BufferSlotBackend slot,
                final HardwareParallaxPlane.FenceHandle acquireFence,
                final HardwareParallaxPlane.ReleaseCallback releaseCallback) {
            final SyncFence nativeFence =
                    acquireFence instanceof Api34FenceHandle
                            ? ((Api34FenceHandle) acquireFence).validNativeFenceOrNull()
                            : null;
            final Consumer<SyncFence> releaseConsumer =
                    releaseCallback == null ? null : new ReleaseFenceConsumer(releaseCallback);
            mTransaction.setBuffer(
                    ((Api34PlaneSurface) surface).nativeSurface(),
                    ((Api34BufferSlotBackend) slot).nativeBuffer(),
                    nativeFence,
                    releaseConsumer);
        }

        @Override
        public void clearBuffer(final HardwareParallaxPlane.PlaneSurface surface) {
            mTransaction.setBuffer(((Api34PlaneSurface) surface).nativeSurface(), null);
        }

        @Override
        public void setPosition(
                final HardwareParallaxPlane.PlaneSurface surface, final float x, final float y) {
            mTransaction.setPosition(((Api34PlaneSurface) surface).nativeSurface(), x, y);
        }

        @Override
        public void setCrop(final HardwareParallaxPlane.PlaneSurface surface, final Rect crop) {
            mTransaction.setCrop(((Api34PlaneSurface) surface).nativeSurface(), crop);
        }

        @Override
        public void setVisibility(
                final HardwareParallaxPlane.PlaneSurface surface, final boolean visible) {
            mTransaction.setVisibility(((Api34PlaneSurface) surface).nativeSurface(), visible);
        }

        @Override
        public void setOpaque(
                final HardwareParallaxPlane.PlaneSurface surface, final boolean opaque) {
            mTransaction.setOpaque(((Api34PlaneSurface) surface).nativeSurface(), opaque);
        }

        @Override
        public void setDataSpaceSrgb(final HardwareParallaxPlane.PlaneSurface surface) {
            mTransaction.setDataSpace(
                    ((Api34PlaneSurface) surface).nativeSurface(), DataSpace.DATASPACE_SRGB);
        }

        @Override
        public void reparentNull(final HardwareParallaxPlane.PlaneSurface surface) {
            mTransaction.reparent(((Api34PlaneSurface) surface).nativeSurface(), null);
        }

        @Override
        public void apply() {
            mTransaction.apply();
        }

        @Override
        public void close() {
            if (mClosed) {
                return;
            }
            mClosed = true;
            mTransaction.close();
        }
    }

    private static final class RenderResultConsumer
            implements Consumer<HardwareBufferRenderer.RenderResult> {
        private final HardwareParallaxPlane.RenderCallback mCallback;

        RenderResultConsumer(final HardwareParallaxPlane.RenderCallback callback) {
            mCallback = callback;
        }

        @Override
        public void accept(final HardwareBufferRenderer.RenderResult result) {
            final SyncFence fence = result != null ? result.getFence() : null;
            final boolean ok =
                    result != null
                            && result.getStatus() == HardwareBufferRenderer.RenderResult.SUCCESS;
            mCallback.onRendered(ok, fence != null ? new Api34FenceHandle(fence) : null);
        }
    }

    private static final class Api34BufferSlotBackend
            implements HardwareParallaxPlane.BufferSlotBackend {
        private static final String NODE_NAME = "ParchmentParallaxPlane";

        private final Executor mMainExecutor;
        private final RenderNode mNode = new RenderNode(NODE_NAME);
        private final HardwareBuffer mBuffer;
        private final HardwareBufferRenderer mRenderer;
        private boolean mClosed;

        Api34BufferSlotBackend(
                final HardwareBuffer buffer,
                final HardwareBufferRenderer renderer,
                final Executor mainExecutor) {
            mBuffer = buffer;
            mRenderer = renderer;
            mMainExecutor = mainExecutor;
        }

        HardwareBuffer nativeBuffer() {
            return mBuffer;
        }

        @Override
        public boolean recordAndDraw(
                final int contentW,
                final int contentH,
                final int backdropColor,
                final HardwareParallaxPlane.CanvasDrawer drawer,
                final HardwareParallaxPlane.RenderCallback callback) {
            if (mClosed || mRenderer.isClosed()) {
                return false;
            }
            final RecordingCanvas recording;
            try {
                mNode.setPosition(0, 0, contentW, contentH);
                mNode.setClipToBounds(true);
                recording = mNode.beginRecording(contentW, contentH);
            } catch (final RuntimeException unavailable) {
                mNode.discardDisplayList();
                return false;
            }
            if (recording == null) {
                mNode.discardDisplayList();
                return false;
            }
            boolean recorded = false;
            try {
                recording.drawColor(backdropColor, BlendMode.SRC);
                drawer.draw(recording);
                recorded = true;
            } finally {
                mNode.endRecording();
                if (!recorded) {
                    mNode.discardDisplayList();
                }
            }
            try {
                mRenderer.setContentRoot(mNode);
                mRenderer
                        .obtainRenderRequest()
                        .setColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
                        .draw(mMainExecutor, new RenderResultConsumer(callback));
                return true;
            } catch (final RuntimeException unavailable) {
                mNode.discardDisplayList();
                return false;
            }
        }

        @Override
        public void close() {
            if (mClosed) {
                return;
            }
            mClosed = true;
            mNode.discardDisplayList();
            try {
                mRenderer.close();
            } finally {
                mBuffer.close();
            }
        }
    }
}
