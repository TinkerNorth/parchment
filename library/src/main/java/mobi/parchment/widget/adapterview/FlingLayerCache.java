// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.animation.ValueAnimator;
import android.content.ContentResolver;
import android.content.Context;
import android.database.ContentObserver;
import android.graphics.Canvas;
import android.graphics.RecordingCanvas;
import android.graphics.RenderNode;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.widget.EditText;
import android.widget.ProgressBar;
import androidx.annotation.RequiresApi;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.IdentityHashMap;

/**
 * Opt-in API 29+ ephemeral {@code RenderNode} display-list cache for fast-fling child compositing.
 *
 * <p>All API 26+ and API 29+ platform references are bytecode-isolated inside {@code @RequiresApi}
 * static helper classes so older runtimes never attempt to verify them.
 */
final class FlingLayerCache {

    static final float ENTER_VELOCITY_DP_PER_SEC = 600f;
    static final float EXIT_VELOCITY_DP_PER_SEC = 250f;
    static final int MAX_CACHED_LAYERS = 24;
    static final int MAX_LAYER_DIMENSION_PX = 4096;
    static final long MAX_LAYER_AREA_PX = 2048L * 2048L;
    static final int MAX_INVALIDATIONS_PER_FLING = 2;

    interface Host {
        void invalidateHost();

        void postDeferredDiscard(Runnable action);

        void removeDeferredDiscard(Runnable action);
    }

    interface LayerFactory {
        LayerHandle create();
    }

    interface LayerHandle {
        void record(View child, int width, int height, boolean clipToBounds);

        boolean draw(Canvas canvas);

        boolean hasDisplayList();

        void discardDisplayList();
    }

    private final ContentResolver mContentResolver;
    private final LayerFactory mFactory;
    private final Host mHost;
    private final IdentityHashMap<View, Slot> mSlots = new IdentityHashMap<>();
    private final ArrayList<LayerHandle> mDeferredDiscards = new ArrayList<>();
    private final Runnable mFlushDeferredDiscardsRunnable = new FlushDeferredDiscardsRunnable(this);

    private ReducedMotionObserver mReducedMotionObserver;
    private boolean mObserverRegistered;
    private boolean mReducedMotion;
    private boolean mActive;
    private int mLiveLayerCount;
    private boolean mHasAnyInvalidations;
    private boolean mInDispatchDraw;
    private int mDrawPassId;
    private boolean mDeferredDiscardScheduled;

    static LayerFactory defaultLayerFactory() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ? new Api29LayerFactory() : null;
    }

    FlingLayerCache(final Context context, final LayerFactory factory) {
        this(context, factory, null);
    }

    FlingLayerCache(final Context context, final LayerFactory factory, final Host host) {
        final Context appContext =
                context != null && context.getApplicationContext() != null
                        ? context.getApplicationContext()
                        : context;
        mContentResolver = appContext != null ? appContext.getContentResolver() : null;
        mFactory = factory;
        mHost = host;
        mReducedMotion = factory != null && queryReducedMotion();
    }

    boolean isSupported() {
        return mFactory != null;
    }

    void attach() {
        if (mFactory == null) {
            return;
        }
        mReducedMotion = queryReducedMotion();
        if (mReducedMotion && (mActive || mLiveLayerCount > 0)) {
            if (deactivateAndDiscard(false) && mHost != null) {
                mHost.invalidateHost();
            }
        }
        if (mObserverRegistered || mContentResolver == null) {
            return;
        }
        final Uri uri = Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE);
        if (uri == null) {
            return;
        }
        if (mReducedMotionObserver == null) {
            final Looper mainLooper = Looper.getMainLooper();
            final Handler handler = mainLooper != null ? new Handler(mainLooper) : null;
            mReducedMotionObserver = new ReducedMotionObserver(this, handler);
        }
        try {
            mContentResolver.registerContentObserver(uri, false, mReducedMotionObserver);
            mObserverRegistered = true;
        } catch (final RuntimeException ignored) {
            mObserverRegistered = false;
        }
    }

    void detach() {
        if (mObserverRegistered) {
            mObserverRegistered = false;
            if (mContentResolver != null && mReducedMotionObserver != null) {
                try {
                    mContentResolver.unregisterContentObserver(mReducedMotionObserver);
                } catch (final RuntimeException ignored) {
                    // Best-effort cleanup on detach or disable.
                }
            }
        }
        if (!mInDispatchDraw) {
            if (mDeferredDiscardScheduled && mHost != null) {
                mHost.removeDeferredDiscard(mFlushDeferredDiscardsRunnable);
            }
            flushDeferredDiscards();
        }
    }

    void beginDispatchDraw() {
        mInDispatchDraw = true;
        mDrawPassId++;
        if (mDrawPassId == 0) {
            mDrawPassId = 1;
        }
    }

    void endDispatchDraw() {
        mInDispatchDraw = false;
    }

    void flushDeferredDiscards() {
        mDeferredDiscardScheduled = false;
        if (mDeferredDiscards.isEmpty()) {
            return;
        }
        for (int index = mDeferredDiscards.size() - 1; index >= 0; index--) {
            mDeferredDiscards.remove(index).discardDisplayList();
        }
    }

    int pendingDeferredDiscardCount() {
        return mDeferredDiscards.size();
    }

    boolean isActive() {
        return mActive;
    }

    int getLiveLayerCount() {
        return mLiveLayerCount;
    }

    boolean isReducedMotionEnabled() {
        return mReducedMotion
                || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                        && !Api26Animators.areAnimatorsEnabled());
    }

    void onChildAttached(final View child) {
        if (mFactory == null || child == null) {
            return;
        }
        final Slot existing = mSlots.get(child);
        if (existing == null) {
            mSlots.put(child, new Slot(isStructurallyEligible(child)));
            return;
        }
        discardSlot(existing);
        existing.mStructurallyEligible = isStructurallyEligible(child);
        existing.mStructuralCheckDirty = false;
        existing.mInvalidationsThisFling = 0;
    }

    boolean removeChild(final View child) {
        if (child == null) {
            return false;
        }
        final Slot slot = mSlots.remove(child);
        if (slot == null) {
            return false;
        }
        return discardSlot(slot);
    }

    boolean discardChild(final View child) {
        if (child == null) {
            return false;
        }
        final Slot slot = mSlots.get(child);
        if (slot == null) {
            return false;
        }
        return discardSlot(slot);
    }

    boolean onDescendantInvalidated(final View child) {
        if (mFactory == null || child == null) {
            return false;
        }
        final Slot slot = mSlots.get(child);
        if (slot == null) {
            return false;
        }
        slot.mStructuralCheckDirty = true;
        if (slot.mRecording) {
            slot.mInvalidatedDuringRecord = true;
        }
        if (mActive
                && (slot.mLive || slot.mRecording)
                && slot.mInvalidationsThisFling < MAX_INVALIDATIONS_PER_FLING) {
            slot.mInvalidationsThisFling++;
            mHasAnyInvalidations = true;
        }
        return discardSlot(slot);
    }

    boolean updateMotionState(
            final AdapterAnimator.State state,
            final float velocityPxPerSec,
            final float density,
            final ThermalGovernor.Tier thermalTier,
            final boolean edgesActive,
            final boolean passive,
            final boolean softwareLayer) {
        if (mFactory == null) {
            return false;
        }
        final boolean globalEligible =
                !passive
                        && !edgesActive
                        && !softwareLayer
                        && thermalTier != ThermalGovernor.Tier.SEVERE
                        && !isReducedMotionEnabled();
        final float safeDensity = (density > 0f && Float.isFinite(density)) ? density : 1f;
        final float speedDpPerSec =
                Float.isFinite(velocityPxPerSec) ? Math.abs(velocityPxPerSec) / safeDensity : 0f;
        final boolean flinging = state == AdapterAnimator.State.flinging;
        if (!mActive) {
            if (globalEligible && flinging && speedDpPerSec >= ENTER_VELOCITY_DP_PER_SEC) {
                mActive = true;
                resetFlingInvalidations();
                return false;
            }
            if (mLiveLayerCount > 0) {
                return discardAllLiveLayers(false);
            }
            return false;
        }
        if (globalEligible && flinging && speedDpPerSec >= EXIT_VELOCITY_DP_PER_SEC) {
            return false;
        }
        mActive = false;
        return discardAllLiveLayers(false);
    }

    boolean deactivateAndDiscard(final boolean clearSlots) {
        mActive = false;
        return discardAllLiveLayers(clearSlots);
    }

    boolean drawChildCached(
            final Canvas canvas,
            final View child,
            final float dx,
            final float dy,
            final boolean clipChildren) {
        if (child == null) {
            return false;
        }
        if (!mActive
                || mFactory == null
                || canvas == null
                || !clipChildren
                || !canvas.isHardwareAccelerated()
                || !Float.isFinite(dx)
                || !Float.isFinite(dy)) {
            discardChild(child);
            return false;
        }
        Slot slot = mSlots.get(child);
        if (slot == null) {
            slot = new Slot(isStructurallyEligible(child));
            mSlots.put(child, slot);
        }
        if (!slot.mStructurallyEligible && !slot.mStructuralCheckDirty) {
            discardSlot(slot);
            return false;
        }
        if (slot.mInvalidationsThisFling >= MAX_INVALIDATIONS_PER_FLING) {
            discardSlot(slot);
            return false;
        }
        final int width = child.getWidth();
        final int height = child.getHeight();
        if (!isDynamicallyEligible(child, width, height)) {
            discardSlot(slot);
            return false;
        }
        final boolean needsRecord =
                !slot.mLive
                        || slot.mHandle == null
                        || !slot.mHandle.hasDisplayList()
                        || slot.mWidth != width
                        || slot.mHeight != height;
        if (needsRecord) {
            slot.mStructurallyEligible = isStructurallyEligible(child);
            slot.mStructuralCheckDirty = false;
            if (!slot.mStructurallyEligible) {
                discardSlot(slot);
                return false;
            }
            if (!slot.mLive && mLiveLayerCount >= MAX_CACHED_LAYERS) {
                return false;
            }
            if (mInDispatchDraw && slot.mHandle != null && slot.mLastDrawnPassId == mDrawPassId) {
                discardSlot(slot);
            }
            if (slot.mHandle == null) {
                slot.mHandle = mFactory.create();
                if (slot.mHandle == null) {
                    return false;
                }
            }
            final LayerHandle recordingHandle = slot.mHandle;
            slot.mRecording = true;
            slot.mInvalidatedDuringRecord = false;
            try {
                recordingHandle.record(child, width, height, true);
            } catch (final RuntimeException | Error error) {
                slot.mRecording = false;
                slot.mInvalidatedDuringRecord = false;
                discardSlot(slot);
                if (slot.mHandle != recordingHandle) {
                    recordingHandle.discardDisplayList();
                }
                throw error;
            } finally {
                slot.mRecording = false;
            }
            if (!canCommitRecordedSlot(child, slot, recordingHandle)) {
                slot.mInvalidatedDuringRecord = false;
                discardSlot(slot);
                if (slot.mHandle != recordingHandle) {
                    recordingHandle.discardDisplayList();
                }
                return false;
            }
            if (!slot.mLive) {
                slot.mLive = true;
                mLiveLayerCount++;
            }
            slot.mWidth = width;
            slot.mHeight = height;
        } else if (!slot.mStructurallyEligible) {
            discardSlot(slot);
            return false;
        }
        final int save = canvas.save();
        final boolean drawn;
        try {
            canvas.translate(child.getLeft() + dx, child.getTop() + dy);
            canvas.clipRect(0, 0, width, height);
            drawn = slot.mHandle.draw(canvas);
        } finally {
            canvas.restoreToCount(save);
        }
        if (!drawn) {
            discardSlot(slot);
            return false;
        }
        if (mInDispatchDraw) {
            slot.mLastDrawnPassId = mDrawPassId;
        }
        return true;
    }

    static boolean isStructurallyEligible(final View view) {
        if (view == null || isIneligibleView(view)) {
            return false;
        }
        if (view instanceof ViewGroup) {
            final ViewGroup group = (ViewGroup) view;
            final int count = group.getChildCount();
            for (int index = 0; index < count; index++) {
                if (!isStructurallyEligible(group.getChildAt(index))) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean isIneligibleView(final View view) {
        return view instanceof CarouselWindow
                || view instanceof EditText
                || view instanceof SurfaceView
                || view instanceof TextureView
                || view instanceof WebView
                || view instanceof ProgressBar
                || view.getLayerType() == View.LAYER_TYPE_SOFTWARE;
    }

    private static boolean isDynamicallyEligible(
            final View child, final int width, final int height) {
        if (child.getVisibility() != View.VISIBLE) {
            return false;
        }
        if (width <= 0
                || height <= 0
                || width > MAX_LAYER_DIMENSION_PX
                || height > MAX_LAYER_DIMENSION_PX
                || (long) width * (long) height > MAX_LAYER_AREA_PX) {
            return false;
        }
        if (child.getAlpha() != 1f
                || child.getAnimation() != null
                || child.hasTransientState()
                || child.isLayoutRequested()
                || child.getLayerType() != View.LAYER_TYPE_NONE
                || child.getTranslationX() != 0f
                || child.getTranslationY() != 0f
                || child.getTranslationZ() != 0f
                || child.getElevation() != 0f
                || child.getScaleX() != 1f
                || child.getScaleY() != 1f
                || child.getRotation() != 0f
                || child.getRotationX() != 0f
                || child.getRotationY() != 0f
                || child.getScrollX() != 0
                || child.getScrollY() != 0
                || child.getClipBounds() != null
                || child.getClipToOutline()
                || BlurEffects.hasAppliedEffect(child)) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                && !Api29ViewProperties.hasIdentityVisualState(child)) {
            return false;
        }
        return true;
    }

    private void onReducedMotionSettingChanged() {
        if (!mObserverRegistered) {
            return;
        }
        final boolean reduced = queryReducedMotion();
        if (reduced == mReducedMotion) {
            return;
        }
        mReducedMotion = reduced;
        if (reduced) {
            final boolean discarded = deactivateAndDiscard(false);
            if (discarded && mHost != null) {
                mHost.invalidateHost();
            }
        }
    }

    private boolean queryReducedMotion() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && !Api26Animators.areAnimatorsEnabled()) {
            return true;
        }
        if (mContentResolver == null) {
            return false;
        }
        try {
            final float scale =
                    Settings.Global.getFloat(
                            mContentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
            return !Float.isFinite(scale) || scale <= 0f;
        } catch (final RuntimeException ignored) {
            return false;
        }
    }

    private void resetFlingInvalidations() {
        if (!mHasAnyInvalidations) {
            return;
        }
        for (final Slot slot : mSlots.values()) {
            slot.mInvalidationsThisFling = 0;
        }
        mHasAnyInvalidations = false;
    }

    private boolean discardAllLiveLayers(final boolean clearSlots) {
        if (mSlots.isEmpty()) {
            mLiveLayerCount = 0;
            mHasAnyInvalidations = false;
            return false;
        }
        if (mLiveLayerCount == 0 && !mHasAnyInvalidations) {
            if (clearSlots) {
                mSlots.clear();
            } else {
                for (final Slot slot : mSlots.values()) {
                    slot.mStructuralCheckDirty = true;
                }
            }
            return false;
        }
        boolean anyDiscarded = false;
        for (final Slot slot : mSlots.values()) {
            if (discardSlot(slot)) {
                anyDiscarded = true;
            }
            slot.mInvalidationsThisFling = 0;
            slot.mStructuralCheckDirty = true;
        }
        if (clearSlots) {
            mSlots.clear();
        }
        mLiveLayerCount = 0;
        mHasAnyInvalidations = false;
        return anyDiscarded;
    }

    private boolean discardSlot(final Slot slot) {
        final boolean wasLive = slot.mLive;
        final LayerHandle handle = slot.mHandle;
        slot.mLive = false;
        slot.mWidth = 0;
        slot.mHeight = 0;
        if (wasLive) {
            mLiveLayerCount = Math.max(0, mLiveLayerCount - 1);
        }
        if (handle != null) {
            if (mInDispatchDraw && slot.mLastDrawnPassId == mDrawPassId) {
                slot.mHandle = null;
                slot.mLastDrawnPassId = 0;
                mDeferredDiscards.add(handle);
                scheduleDeferredDiscard();
            } else {
                slot.mLastDrawnPassId = 0;
                handle.discardDisplayList();
            }
        } else {
            slot.mLastDrawnPassId = 0;
        }
        return wasLive;
    }

    private void scheduleDeferredDiscard() {
        if (mDeferredDiscardScheduled || mHost == null) {
            return;
        }
        mDeferredDiscardScheduled = true;
        mHost.postDeferredDiscard(mFlushDeferredDiscardsRunnable);
    }

    private boolean canCommitRecordedSlot(
            final View child, final Slot slot, final LayerHandle recordingHandle) {
        return mActive
                && mSlots.get(child) == slot
                && slot.mHandle == recordingHandle
                && !slot.mInvalidatedDuringRecord
                && recordingHandle.hasDisplayList();
    }

    private static final class Slot {
        boolean mStructurallyEligible;
        boolean mStructuralCheckDirty;
        LayerHandle mHandle;
        boolean mLive;
        boolean mRecording;
        boolean mInvalidatedDuringRecord;
        int mWidth;
        int mHeight;
        int mInvalidationsThisFling;
        int mLastDrawnPassId;

        Slot(final boolean structurallyEligible) {
            mStructurallyEligible = structurallyEligible;
        }
    }

    private static final class FlushDeferredDiscardsRunnable implements Runnable {
        private final FlingLayerCache mCache;

        FlushDeferredDiscardsRunnable(final FlingLayerCache cache) {
            mCache = cache;
        }

        @Override
        public void run() {
            mCache.flushDeferredDiscards();
        }
    }

    private static final class ReducedMotionObserver extends ContentObserver {
        private final WeakReference<FlingLayerCache> mCacheRef;

        ReducedMotionObserver(final FlingLayerCache cache, final Handler handler) {
            super(handler);
            mCacheRef = new WeakReference<>(cache);
        }

        @Override
        public void onChange(final boolean selfChange) {
            final FlingLayerCache cache = mCacheRef.get();
            if (cache != null) {
                cache.onReducedMotionSettingChanged();
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private static final class Api26Animators {
        static boolean areAnimatorsEnabled() {
            return ValueAnimator.areAnimatorsEnabled();
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private static final class Api29ViewProperties {
        static boolean hasIdentityVisualState(final View child) {
            return child.getTransitionAlpha() == 1f && child.getAnimationMatrix() == null;
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private static final class Api29LayerFactory implements LayerFactory {
        @Override
        public LayerHandle create() {
            return new Api29LayerHandle();
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private static final class Api29LayerHandle implements LayerHandle {
        private static final String NODE_NAME = "ParchmentFlingCell";
        private final RenderNode mNode = new RenderNode(NODE_NAME);
        private boolean mRecording;
        private boolean mPendingDiscard;

        @Override
        public void record(
                final View child, final int width, final int height, final boolean clipToBounds) {
            mNode.setPosition(0, 0, width, height);
            mNode.setClipToBounds(clipToBounds);
            mNode.setUseCompositingLayer(true, null);
            final RecordingCanvas canvas = mNode.beginRecording(width, height);
            if (canvas == null) {
                mNode.setUseCompositingLayer(false, null);
                mNode.discardDisplayList();
                return;
            }
            mRecording = true;
            mPendingDiscard = false;
            boolean completed = false;
            try {
                child.draw(canvas);
                completed = true;
            } finally {
                mNode.endRecording();
                mRecording = false;
                if (!completed || mPendingDiscard) {
                    mPendingDiscard = false;
                    mNode.setUseCompositingLayer(false, null);
                    mNode.discardDisplayList();
                }
            }
        }

        @Override
        public boolean draw(final Canvas canvas) {
            if (!(canvas instanceof RecordingCanvas) || !mNode.hasDisplayList()) {
                return false;
            }
            ((RecordingCanvas) canvas).drawRenderNode(mNode);
            return true;
        }

        @Override
        public boolean hasDisplayList() {
            return !mRecording && mNode.hasDisplayList();
        }

        @Override
        public void discardDisplayList() {
            if (mRecording) {
                mPendingDiscard = true;
                return;
            }
            mPendingDiscard = false;
            mNode.setUseCompositingLayer(false, null);
            mNode.discardDisplayList();
        }
    }
}
