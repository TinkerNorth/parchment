// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.After;
import org.junit.Before;
import org.robolectric.Robolectric;
import org.robolectric.util.ReflectionHelpers;

abstract class HardwareParallaxPlaneTestSupport {
    static final int VIEWPORT = 200;

    Activity mActivity;
    AnimationMatrixFrameLayout mRoot;
    final List<ParallaxStage> mCreatedStages = new ArrayList<>();

    @Before
    public void setUp() {
        mActivity =
                Robolectric.buildActivity(Activity.class)
                        .setup()
                        .visible()
                        .windowFocusChanged(true)
                        .get();
        mActivity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED);
        mRoot = new AnimationMatrixFrameLayout(mActivity);
        mRoot.setBackgroundColor(Color.DKGRAY);
        mActivity.setContentView(mRoot);
        Settings.Global.putFloat(
                mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        shadowOf(Looper.getMainLooper()).idle();
    }

    @After
    public void tearDown() {
        for (final ParallaxStage stage : mCreatedStages) {
            stage.setHardwareBackgroundPlaneEnabled(false);
            if (stage.getParent() instanceof ViewGroup) {
                ((ViewGroup) stage.getParent()).removeView(stage);
            }
        }
        mCreatedStages.clear();
        Settings.Global.putFloat(
                mActivity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(HardwareParallaxPlane.activePlaneCountForTest()).isZero();
    }

    static void layoutStage(final View stage, final int width, final int height) {
        ParchmentViewTestFixtures.layoutExactly(stage, width, height);
    }

    Mounted mountStage(
            final FakeBackend backend,
            final int bgCount,
            final int bgRowH,
            final int fgCount,
            final int fgRowH) {
        final ParallaxView stage = new ParallaxView(mActivity);
        mCreatedStages.add(stage);
        stage.installHardwareParallaxBackendForTest(backend);
        final TrackingListView background = new TrackingListView(mActivity);
        final ListView<SolidRows> foreground = new ListView<>(mActivity);
        background.setBackgroundColor(Color.BLACK);
        background.setAdapter(new SolidRows(bgCount, bgRowH, Color.BLUE));
        foreground.setAdapter(new SolidRows(fgCount, fgRowH, Color.TRANSPARENT));
        stage.addView(background);
        stage.addView(foreground);
        mRoot.addView(stage, new FrameLayout.LayoutParams(VIEWPORT, VIEWPORT));
        forceHardwareAccelerated(stage);
        layoutStage(stage, VIEWPORT, VIEWPORT);
        return new Mounted(stage, background, foreground);
    }

    void enableAndSignalSurface(final Mounted mounted, final FakeBackend backend) {
        mounted.mStage.setHardwareBackgroundPlaneEnabled(true);
        signalSurfaceCreated(mounted.mStage);
        backend.mHostReady = true;
    }

    void activateInitialFrame(final Mounted mounted, final FakeBackend backend) {
        enableAndSignalSurface(mounted, backend);
        dispatchPreDraw(mounted.mStage);
        assertThat(backend.mPendingRenders).isNotEmpty();
        backend.completeNextRender(true, new FakeFence(true));
        dispatchPreDraw(mounted.mStage);
        assertThat(mounted.mStage.isHardwareBackgroundPlaneActive()).isTrue();
    }

    static void signalSurfaceCreated(final ParallaxStage stage) {
        final HardwareParallaxPlane.ParallaxSurfaceHost host = stage.surfaceHostForTest();
        if (host != null) {
            host.surfaceCreated(host.getHolder());
        }
    }

    static void dispatchPreDraw(final View view) {
        view.getViewTreeObserver().dispatchOnPreDraw();
    }

    static void forceHardwareAccelerated(final View view) {
        setHardwareAccelerated(view, true);
        setWindowVisibility(view, View.VISIBLE);
    }

    static void setHardwareAccelerated(final View view, final boolean enabled) {
        final Object attachInfo = ReflectionHelpers.getField(view, "mAttachInfo");
        if (attachInfo != null) {
            ReflectionHelpers.setField(attachInfo, "mHardwareAccelerated", enabled);
        }
    }

    static void setWindowVisibility(final View view, final int visibility) {
        final Object attachInfo = ReflectionHelpers.getField(view, "mAttachInfo");
        if (attachInfo != null) {
            ReflectionHelpers.setField(attachInfo, "mWindowVisibility", visibility);
        }
    }

    static final class AnimationMatrixFrameLayout extends FrameLayout {
        Matrix mAnimationMatrix;

        AnimationMatrixFrameLayout(final Context context) {
            super(context);
        }

        @Override
        public Matrix getAnimationMatrix() {
            return mAnimationMatrix;
        }
    }

    static final class Mounted {
        final ParallaxView mStage;
        final TrackingListView mBackground;
        final ListView<SolidRows> mForeground;

        Mounted(
                final ParallaxView stage,
                final TrackingListView background,
                final ListView<SolidRows> foreground) {
            mStage = stage;
            mBackground = background;
            mForeground = foreground;
        }
    }

    static final class TrackingListView extends ListView<IncrementalAdapter> {
        TrackingListView(final Context context) {
            super(context);
        }
    }

    static final class SolidRows extends IncrementalAdapter implements FixedItemExtentProvider {
        private final int mCount;
        private final int mHeight;
        private final int mColor;

        SolidRows(final int count, final int height, final int color) {
            mCount = count;
            mHeight = height;
            mColor = color;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public int getFixedItemExtent(final ViewGroup viewport, final boolean vertical) {
            return mHeight;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final SolidView view =
                    convertView instanceof SolidView
                            ? (SolidView) convertView
                            : new SolidView(parent.getContext(), mColor);
            view.setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, mHeight));
            return view;
        }

        @Override
        public View getView(
                final int position,
                final View convertView,
                final ViewGroup parent,
                final Object payload) {
            return getView(position, convertView, parent);
        }
    }

    static final class SolidView extends View {
        private final Paint mPaint = new Paint();

        SolidView(final Context context, final int color) {
            super(context);
            mPaint.setColor(color);
        }

        @Override
        protected void onDraw(final Canvas canvas) {
            if (Color.alpha(mPaint.getColor()) != 0) {
                canvas.drawRect(0f, 0f, getWidth(), getHeight(), mPaint);
            }
        }
    }

    static final class FakeFence implements HardwareParallaxPlane.FenceHandle {
        boolean mSignaled;
        int mAwaitZeroCalls;
        int mCloseCount;

        FakeFence(final boolean signaled) {
            mSignaled = signaled;
        }

        @Override
        public boolean awaitZero() {
            mAwaitZeroCalls++;
            return mSignaled;
        }

        @Override
        public void close() {
            mCloseCount++;
        }
    }

    static final class FakeSurface implements HardwareParallaxPlane.PlaneSurface {
        boolean mReleased;

        @Override
        public boolean isValid() {
            return !mReleased;
        }

        @Override
        public void release() {
            mReleased = true;
        }
    }

    static final class PendingRender {
        final FakeSlot mSlot;
        final int mContentW;
        final int mContentH;
        final int mBackdropColor;
        final HardwareParallaxPlane.RenderCallback mCallback;

        PendingRender(
                final FakeSlot slot,
                final int contentW,
                final int contentH,
                final int backdropColor,
                final HardwareParallaxPlane.RenderCallback callback) {
            mSlot = slot;
            mContentW = contentW;
            mContentH = contentH;
            mBackdropColor = backdropColor;
            mCallback = callback;
        }
    }

    static final class FakeSlot implements HardwareParallaxPlane.BufferSlotBackend {
        final int mWidth;
        final int mHeight;
        final FakeBackend mBackend;
        int mCloseCount;

        FakeSlot(final int width, final int height, final FakeBackend backend) {
            mWidth = width;
            mHeight = height;
            mBackend = backend;
        }

        @Override
        public boolean recordAndDraw(
                final int contentW,
                final int contentH,
                final int backdropColor,
                final HardwareParallaxPlane.CanvasDrawer drawer,
                final HardwareParallaxPlane.RenderCallback callback) {
            mBackend.mTotalRenderRequests++;
            if (mBackend.mOnRecordAndDrawHook != null) {
                final Runnable hook = mBackend.mOnRecordAndDrawHook;
                mBackend.mOnRecordAndDrawHook = null;
                hook.run();
            }
            if (mBackend.mThrowOnRecordAndDraw) {
                mBackend.mThrowOnRecordAndDraw = false;
                throw new IllegalStateException("Synthetic draw failure");
            }
            if (mBackend.mReturnFalseOnRecordAndDraw) {
                mBackend.mReturnFalseOnRecordAndDraw = false;
                return false;
            }
            final Bitmap scratch =
                    Bitmap.createBitmap(
                            Math.max(1, contentW), Math.max(1, contentH), Bitmap.Config.ARGB_8888);
            try {
                final Canvas canvas = new Canvas(scratch);
                canvas.drawColor(backdropColor);
                drawer.draw(canvas);
            } finally {
                scratch.recycle();
            }
            mBackend.mPendingRenders.add(
                    new PendingRender(this, contentW, contentH, backdropColor, callback));
            return true;
        }

        @Override
        public void close() {
            mCloseCount++;
        }
    }

    static final class FakeDrawCommit {
        boolean mBufferSet;
        boolean mBufferCleared;
        FakeSlot mSlot;
        HardwareParallaxPlane.ReleaseCallback mReleaseCallback;
        float mPosX;
        float mPosY;
        final Rect mCrop = new Rect();
        boolean mVisibleSet;
        boolean mVisible;
        boolean mOpaqueSet;
        boolean mOpaque;
        boolean mDataSpaceSrgbSet;
        boolean mReparentedNull;
        boolean mApplied;
        boolean mClosed;
    }

    static final class FakeTransaction implements HardwareParallaxPlane.FrameTransaction {
        private final FakeBackend mBackend;
        FakeDrawCommit mCurrent = new FakeDrawCommit();
        boolean mClosed;

        FakeTransaction(final FakeBackend backend) {
            mBackend = backend;
        }

        @Override
        public void setBuffer(
                final HardwareParallaxPlane.PlaneSurface surface,
                final HardwareParallaxPlane.BufferSlotBackend slot,
                final HardwareParallaxPlane.FenceHandle acquireFence,
                final HardwareParallaxPlane.ReleaseCallback releaseCallback) {
            mCurrent.mBufferSet = true;
            mCurrent.mSlot = (FakeSlot) slot;
            mCurrent.mReleaseCallback = releaseCallback;
        }

        @Override
        public void clearBuffer(final HardwareParallaxPlane.PlaneSurface surface) {
            mCurrent.mBufferCleared = true;
        }

        @Override
        public void setPosition(
                final HardwareParallaxPlane.PlaneSurface surface, final float x, final float y) {
            mCurrent.mPosX = x;
            mCurrent.mPosY = y;
        }

        @Override
        public void setCrop(final HardwareParallaxPlane.PlaneSurface surface, final Rect crop) {
            mCurrent.mCrop.set(crop);
        }

        @Override
        public void setVisibility(
                final HardwareParallaxPlane.PlaneSurface surface, final boolean visible) {
            mCurrent.mVisibleSet = true;
            mCurrent.mVisible = visible;
        }

        @Override
        public void setOpaque(
                final HardwareParallaxPlane.PlaneSurface surface, final boolean opaque) {
            mCurrent.mOpaqueSet = true;
            mCurrent.mOpaque = opaque;
        }

        @Override
        public void setDataSpaceSrgb(final HardwareParallaxPlane.PlaneSurface surface) {
            mCurrent.mDataSpaceSrgbSet = true;
        }

        @Override
        public void reparentNull(final HardwareParallaxPlane.PlaneSurface surface) {
            mCurrent.mReparentedNull = true;
        }

        @Override
        public void apply() {
            mCurrent.mApplied = true;
            mBackend.mTeardownCommits.add(mCurrent);
            mCurrent = new FakeDrawCommit();
        }

        @Override
        public void close() {
            mClosed = true;
            if (!mBackend.mTeardownCommits.isEmpty()) {
                mBackend.mTeardownCommits.get(mBackend.mTeardownCommits.size() - 1).mClosed = true;
            }
        }

        FakeDrawCommit drainForDraw() {
            final FakeDrawCommit commit = mCurrent;
            mCurrent = new FakeDrawCommit();
            return commit;
        }
    }

    static final class FakeBackend implements HardwareParallaxPlane.Backend {
        boolean mBufferSupported = true;
        boolean mHostReady = true;
        boolean mApplyTransactionSucceeds = true;
        boolean mThrowOnRecordAndDraw;
        boolean mReturnFalseOnRecordAndDraw;
        Runnable mOnRecordAndDrawHook;
        int mTotalRenderRequests;
        final List<FakeSurface> mCreatedSurfaces = new ArrayList<>();
        final List<FakeSlot> mCreatedSlots = new ArrayList<>();
        final List<FakeTransaction> mCreatedTransactions = new ArrayList<>();
        final List<PendingRender> mPendingRenders = new ArrayList<>();
        final List<FakeDrawCommit> mAppliedDraws = new ArrayList<>();
        final List<FakeDrawCommit> mTeardownCommits = new ArrayList<>();
        private final List<Runnable> mMainQueue = new ArrayList<>();

        @Override
        public boolean isBufferSupported(final int width, final int height) {
            return mBufferSupported;
        }

        @Override
        public boolean isHostReady(
                final ParallaxStage stage, final HardwareParallaxPlane.ParallaxSurfaceHost host) {
            return mHostReady && host != null && host.isSurfaceAvailable();
        }

        @Override
        public HardwareParallaxPlane.PlaneSurface createPlaneSurface(
                final HardwareParallaxPlane.ParallaxSurfaceHost host) {
            final FakeSurface surface = new FakeSurface();
            mCreatedSurfaces.add(surface);
            return surface;
        }

        @Override
        public HardwareParallaxPlane.FrameTransaction createTransaction() {
            final FakeTransaction tx = new FakeTransaction(this);
            mCreatedTransactions.add(tx);
            return tx;
        }

        @Override
        public boolean applyTransactionOnDraw(
                final ParallaxStage stage,
                final HardwareParallaxPlane.FrameTransaction transaction) {
            if (!mApplyTransactionSucceeds) {
                return false;
            }
            mAppliedDraws.add(((FakeTransaction) transaction).drainForDraw());
            return true;
        }

        @Override
        public HardwareParallaxPlane.BufferSlotBackend createBufferSlot(
                final int width, final int height) {
            final FakeSlot slot = new FakeSlot(width, height, this);
            mCreatedSlots.add(slot);
            return slot;
        }

        @Override
        public void executeOnMainThread(final Runnable action) {
            synchronized (mMainQueue) {
                mMainQueue.add(action);
            }
        }

        void flushMainThreadQueue() {
            final List<Runnable> copy;
            synchronized (mMainQueue) {
                copy = new ArrayList<>(mMainQueue);
                mMainQueue.clear();
            }
            for (final Runnable r : copy) {
                r.run();
            }
        }

        void completeNextRender(final boolean success, final FakeFence fence) {
            final PendingRender next = mPendingRenders.remove(0);
            next.mCallback.onRendered(success, fence);
        }

        FakeDrawCommit lastCommit() {
            return mAppliedDraws.get(mAppliedDraws.size() - 1);
        }

        boolean allResourcesClosed() {
            for (final FakeSurface s : mCreatedSurfaces) {
                if (!s.mReleased) return false;
            }
            for (final FakeSlot slot : mCreatedSlots) {
                if (slot.mCloseCount != 1) return false;
            }
            for (final FakeTransaction tx : mCreatedTransactions) {
                if (!tx.mClosed) return false;
            }
            return true;
        }
    }
}
