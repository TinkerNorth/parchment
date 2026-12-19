// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.RecordingCanvas;
import android.graphics.RenderNode;
import android.os.Build;
import android.os.Looper;
import android.view.View;
import android.widget.Adapter;
import androidx.annotation.RequiresApi;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Reusable 5-stage interruptible prefetch job ({@code S0}–{@code S4}) pooled by {@link
 * AdapterViewManager} to avoid steady-state allocations during scroll prefetching.
 */
final class PreparedRowJob {
    static final int STAGE_IDLE = -1;
    static final int STAGE_S0_PENDING = 0;
    static final int STAGE_S0_DONE = 1;
    static final int STAGE_S1_DONE = 2;
    static final int STAGE_S2_DONE = 3;
    static final int STAGE_S3_DONE = 4;

    int mStage = STAGE_IDLE;
    int mPosition = LayoutManager.INVALID_POSITION;
    int mViewType = Adapter.IGNORE_ITEM_VIEW_TYPE;
    int mWidthSpec;
    int mHeightSpec;
    long mSeq;
    AdapterViewManager.BindingGeneration mGeneration;
    int mSwapGeneration;
    boolean mUsesItemPreparations;
    boolean mHasStagedPrepared;
    Object mPreparedPayload;
    SectionAdapter.AsyncPreparation mSectionPrep;
    AsyncPrepareTask mAsyncTask;
    AdapterViewManager.Entry mEntry;
    boolean mReusedDonor;
    boolean mDonorFromLocalScrap;

    boolean isIdle() {
        return mStage == STAGE_IDLE;
    }

    boolean matches(
            final AdapterViewManager.BindingGeneration generation, final int swapGeneration) {
        return mGeneration == generation && mSwapGeneration == swapGeneration;
    }

    void init(
            final int position,
            final int viewType,
            final int widthSpec,
            final int heightSpec,
            final AdapterViewManager.BindingGeneration generation,
            final int swapGeneration,
            final long seq) {
        reset();
        mPosition = position;
        mViewType = viewType;
        mWidthSpec = widthSpec;
        mHeightSpec = heightSpec;
        mGeneration = generation;
        mSwapGeneration = swapGeneration;
        mSeq = seq;
    }

    void reset() {
        mStage = STAGE_IDLE;
        mPosition = LayoutManager.INVALID_POSITION;
        mViewType = Adapter.IGNORE_ITEM_VIEW_TYPE;
        mWidthSpec = 0;
        mHeightSpec = 0;
        mSeq = 0L;
        mGeneration = null;
        mSwapGeneration = 0;
        mUsesItemPreparations = false;
        mHasStagedPrepared = false;
        mPreparedPayload = null;
        mSectionPrep = null;
        mAsyncTask = null;
        mEntry = null;
        mReusedDonor = false;
        mDonorFromLocalScrap = false;
    }

    boolean startAsyncPrepare(
            final StagedAdapter directAdapter,
            final SectionAdapter.AsyncPreparation sectionPrep,
            final int position,
            final Executor executor) {
        final AsyncPrepareTask task = new AsyncPrepareTask(directAdapter, sectionPrep, position);
        mAsyncTask = task;
        mSectionPrep = sectionPrep;
        mStage = STAGE_S0_PENDING;
        try {
            executor.execute(task);
            return true;
        } catch (final RejectedExecutionException unavailable) {
            task.cancel();
            mAsyncTask = null;
            mSectionPrep = null;
            mHasStagedPrepared = false;
            mPreparedPayload = null;
            mStage = STAGE_S0_DONE;
            return false;
        }
    }

    static boolean supportsDisplayListWarmup() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q;
    }

    static boolean warmupDisplayList(final View view, final int width, final int height) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || width <= 0 || height <= 0) {
            return false;
        }
        return Api29DisplayListWarmer.warmup(view, width, height);
    }

    static final class AsyncPrepareTask implements Runnable {
        private final StagedAdapter mAdapter;
        private final SectionAdapter.AsyncPreparation mSectionPrep;
        private final int mPosition;
        private final AtomicBoolean mCancelled = new AtomicBoolean(false);
        private Object mResult;
        private long mElapsedNanos;
        private boolean mSucceeded;
        private volatile boolean mDone;

        private AsyncPrepareTask(
                final StagedAdapter adapter,
                final SectionAdapter.AsyncPreparation sectionPrep,
                final int position) {
            mAdapter = adapter;
            mSectionPrep = sectionPrep;
            mPosition = position;
        }

        void cancel() {
            mCancelled.set(true);
        }

        boolean isDone() {
            return mDone;
        }

        boolean succeeded() {
            return mSucceeded;
        }

        Object result() {
            return mResult;
        }

        long elapsedNanos() {
            return mElapsedNanos;
        }

        @Override
        public void run() {
            final boolean background = Thread.currentThread() != Looper.getMainLooper().getThread();
            if (!background || mCancelled.get()) {
                mDone = true;
                return;
            }
            try {
                final long start = System.nanoTime();
                final Object value;
                if (mSectionPrep != null) {
                    if (!mSectionPrep.isCurrent()) {
                        return;
                    }
                    value = mSectionPrep.prepare();
                } else if (mAdapter != null) {
                    value = mAdapter.prepareItem(mPosition);
                } else {
                    return;
                }
                final long elapsed = System.nanoTime() - start;
                if (!mCancelled.get()) {
                    mResult = value;
                    mElapsedNanos = Math.max(1L, elapsed);
                    mSucceeded = true;
                }
            } catch (final RuntimeException ignored) {
                mResult = null;
                mSucceeded = false;
            } finally {
                mDone = true;
            }
        }
    }

    @RequiresApi(29)
    private static final class Api29DisplayListWarmer {
        private static RenderNode sScratchNode;
        private static boolean sRecording;

        private static RenderNode scratchNode() {
            RenderNode node = sScratchNode;
            if (node == null) {
                node = new RenderNode("parchment-prefetch-warmup");
                sScratchNode = node;
            }
            return node;
        }

        static boolean warmup(final View view, final int width, final int height) {
            if (sRecording
                    || view.getParent() != null
                    || view.isAttachedToWindow()
                    || view.hasTransientState()) {
                return false;
            }
            sRecording = true;
            try {
                view.layout(0, 0, width, height);
                if (view.getParent() != null
                        || view.isAttachedToWindow()
                        || view.hasTransientState()) {
                    return false;
                }
                final RenderNode node = scratchNode();
                node.setPosition(0, 0, width, height);
                final RecordingCanvas canvas = node.beginRecording(width, height);
                if (canvas == null) {
                    node.discardDisplayList();
                    return false;
                }
                try {
                    view.draw(canvas);
                    return true;
                } catch (final RuntimeException ignored) {
                    return false;
                } finally {
                    node.endRecording();
                    node.discardDisplayList();
                }
            } catch (final RuntimeException ignored) {
                return false;
            } finally {
                sRecording = false;
            }
        }
    }
}
