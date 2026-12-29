// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.app.ActionBar;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.PixelCopy;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.CardDeckTouchController;

/**
 * Debug-only deterministic frame capture harness matching {@code website/capture/encode.py} and
 * {@code website/capture/manifest.json}. Supports hiding chrome, centering the 3:2 stage on
 * portrait capture displays, waiting until all visible {@link CoastImage} artwork has decoded, and
 * capturing scroll-walk or 2D card-deck keyframes via {@link PixelCopy}.
 */
final class CaptureWalkHarness implements CaptureHooks.Session {
    static final String EXTRA_HIDE_CHROME = "hide_chrome";
    static final String EXTRA_CAPTURE = "capture";
    static final String EXTRA_POSITIONS = "positions";
    static final String EXTRA_STEPS = "steps";
    static final String EXTRA_HOLD = "hold";
    static final String EXTRA_FULL_STAGE = "full_stage";

    private static final CaptureHooks.Driver DRIVER =
            new CaptureHooks.Driver() {
                @Override
                public boolean shouldHideChrome(final Activity activity) {
                    return CaptureWalkHarness.shouldHideChrome(activity);
                }

                @Nullable
                @Override
                public CaptureHooks.Session attachScroll(
                        final Activity activity,
                        final View stage,
                        @Nullable final AbstractAdapterView<?, ?> scroller,
                        final int... chromeViewIds) {
                    return CaptureWalkHarness.attachScroll(
                            activity, stage, scroller, chromeViewIds);
                }

                @Nullable
                @Override
                public CaptureHooks.Session attachSpatial(
                        final SpatialGalleryActivity activity,
                        final View stage,
                        @Nullable final AbstractAdapterView<?, ?> scroller,
                        @Nullable final CardDeckTouchController deckController,
                        final boolean isCardDeck,
                        final int... chromeViewIds) {
                    return CaptureWalkHarness.attachSpatial(
                            activity, stage, scroller, deckController, isCardDeck, chromeViewIds);
                }
            };

    static void install() {
        CaptureHooks.setDriver(DRIVER);
    }

    private static final String LOG_TAG = "CAP";
    private static final Pattern SAFE_CAPTURE_ID = Pattern.compile("^[A-Za-z0-9_-]+$");
    private static final int DEFAULT_STEPS = 40;
    private static final int DEFAULT_DECK_STEPS = 28;
    private static final int DEFAULT_HOLD = 12;
    private static final int JPEG_QUALITY = 92;
    private static final int MAX_ARTWORK_WAIT_FRAMES = 120;
    private static final int MAX_DECK_ANIM_WAIT_FRAMES = 90;
    private static final int INITIAL_SCROLL_CHUNK_PX = 240;
    private static final float STAGE_ASPECT_HEIGHT_RATIO = 2f / 3f;
    private static final float DECK_HORIZONTAL_EXIT_FACTOR = 1.4f;
    private static final float DECK_VERTICAL_EXIT_FACTOR = 1.3f;
    private static final float DECK_PEEL_LIFT_RIGHT = -0.08f;
    private static final float DECK_PEEL_LIFT_LEFT = -0.06f;

    private final Activity mActivity;
    private final View mStage;
    @Nullable private final AbstractAdapterView<?, ?> mScroller;
    @Nullable private final CardDeckTouchController mDeckController;
    private final String mCaptureId;
    private final File mOutputDir;
    private final Handler mMainHandler = new Handler(Looper.getMainLooper());
    @Nullable private final HandlerThread mCopyThread;
    @Nullable private final Handler mCopyHandler;
    private final ExecutorService mWriter = Executors.newSingleThreadExecutor();
    private final int[] mLocationScratch = new int[2];
    private final Rect mCopyRect = new Rect();
    private final List<FrameAction> mActions;

    private final Object mCopyLock = new Object();
    private int mActionIndex;
    private int mFrameIndex;
    private long mAppliedScrollOffset;
    private int mArtworkWaitFrames;
    private int mDeckAnimWaitFrames;
    private boolean mDeckGestureActive;
    private long mDeckDownTimeMs;
    private volatile boolean mClosed;
    private boolean mCopyInFlight;
    @Nullable private Bitmap mFrameBitmap;

    private CaptureWalkHarness(
            final Activity activity,
            final View stage,
            @Nullable final AbstractAdapterView<?, ?> scroller,
            @Nullable final CardDeckTouchController deckController,
            final String captureId,
            final List<FrameAction> actions) {
        mActivity = activity;
        mStage = stage;
        mScroller = scroller;
        mDeckController = deckController;
        mCaptureId = captureId;
        mOutputDir = new File(activity.getFilesDir(), captureId);
        mActions = actions;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            mCopyThread = new HandlerThread("ParchmentPixelCopy");
            mCopyThread.start();
            mCopyHandler = new Handler(mCopyThread.getLooper());
        } else {
            mCopyThread = null;
            mCopyHandler = null;
        }
    }

    static boolean shouldHideChrome(final Activity activity) {
        final Intent intent = activity.getIntent();
        if (intent == null) {
            return false;
        }
        if (intent.getBooleanExtra(EXTRA_HIDE_CHROME, false)) {
            return true;
        }
        final String captureId = intent.getStringExtra(EXTRA_CAPTURE);
        return captureId != null && !captureId.trim().isEmpty();
    }

    @Nullable
    static CaptureWalkHarness attachScroll(
            final Activity activity,
            final View stage,
            @Nullable final AbstractAdapterView<?, ?> scroller,
            final int... chromeViewIds) {
        return attachInternal(activity, stage, scroller, null, false, chromeViewIds);
    }

    @Nullable
    static CaptureWalkHarness attachSpatial(
            final SpatialGalleryActivity activity,
            final View stage,
            @Nullable final AbstractAdapterView<?, ?> scroller,
            @Nullable final CardDeckTouchController deckController,
            final boolean isCardDeck,
            final int... chromeViewIds) {
        return attachInternal(activity, stage, scroller, deckController, isCardDeck, chromeViewIds);
    }

    @Nullable
    private static CaptureWalkHarness attachInternal(
            final Activity activity,
            final View stage,
            @Nullable final AbstractAdapterView<?, ?> scroller,
            @Nullable final CardDeckTouchController deckController,
            final boolean isCardDeck,
            final int... chromeViewIds) {
        final Intent intent = activity.getIntent();
        if (intent == null) {
            return null;
        }
        final boolean hideChrome = shouldHideChrome(activity);
        final String rawCapture = intent.getStringExtra(EXTRA_CAPTURE);
        final String captureId = rawCapture == null ? "" : rawCapture.trim();
        final boolean hasCapture = !captureId.isEmpty();
        final boolean fullStage = intent.getBooleanExtra(EXTRA_FULL_STAGE, false);

        if (hideChrome) {
            applyChromeHiding(activity, stage, hasCapture && !fullStage, chromeViewIds);
        }

        if (!hasCapture || captureId.startsWith("live")) {
            return null;
        }
        if (!SAFE_CAPTURE_ID.matcher(captureId).matches()) {
            Log.w(LOG_TAG, "Ignoring invalid capture id: " + captureId);
            return null;
        }
        if (scroller == null) {
            return null;
        }

        final List<FrameAction> actions;
        if (isCardDeck && deckController != null) {
            final int steps = Math.max(1, intent.getIntExtra(EXTRA_STEPS, DEFAULT_DECK_STEPS));
            final int hold = Math.max(0, intent.getIntExtra(EXTRA_HOLD, DEFAULT_HOLD));
            actions = buildCardDeckSchedule(steps, hold);
        } else {
            final int[] positions = parsePositions(intent.getStringExtra(EXTRA_POSITIONS));
            if (positions.length == 0) {
                return null;
            }
            final int steps = Math.max(1, intent.getIntExtra(EXTRA_STEPS, DEFAULT_STEPS));
            final int hold = Math.max(0, intent.getIntExtra(EXTRA_HOLD, DEFAULT_HOLD));
            actions = buildScrollSchedule(positions, steps, hold);
        }

        final CaptureWalkHarness harness =
                new CaptureWalkHarness(
                        activity, stage, scroller, deckController, captureId, actions);
        harness.start();
        return harness;
    }

    static int[] parsePositions(@Nullable final String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return new int[0];
        }
        final String[] parts = raw.split(",");
        final List<Integer> parsed = new ArrayList<>(parts.length);
        for (int index = 0; index < parts.length; index++) {
            final String token = parts[index].trim();
            if (token.isEmpty()) {
                continue;
            }
            try {
                parsed.add(Integer.valueOf(Integer.parseInt(token)));
            } catch (final NumberFormatException ignored) {
                return new int[0];
            }
        }
        final int[] result = new int[parsed.size()];
        for (int index = 0; index < parsed.size(); index++) {
            result[index] = parsed.get(index).intValue();
        }
        return result;
    }

    static List<FrameAction> buildScrollSchedule(
            final int[] positions, final int steps, final int hold) {
        final List<FrameAction> actions = new ArrayList<>();
        final int initHold = (hold / 2) + 1;
        for (int index = 0; index < initHold; index++) {
            actions.add(FrameAction.scrollTo(positions[0]));
        }
        for (int segment = 0; segment < positions.length - 1; segment++) {
            final int start = positions[segment];
            final int end = positions[segment + 1];
            for (int step = 1; step <= steps; step++) {
                final double t = (double) step / (double) steps;
                final double eased = 0.5 * (1.0 - Math.cos(Math.PI * t));
                final long target = Math.round(start + (end - start) * eased);
                actions.add(FrameAction.scrollTo(target));
            }
            for (int held = 0; held < hold; held++) {
                actions.add(FrameAction.scrollTo(end));
            }
        }
        return actions;
    }

    static List<FrameAction> buildCardDeckSchedule(final int steps, final int hold) {
        final List<FrameAction> actions = new ArrayList<>();
        final int initHold = (hold / 2) + 1;
        addDeckHold(actions, initHold);
        addDeckSwipe(actions, steps, DECK_HORIZONTAL_EXIT_FACTOR, DECK_PEEL_LIFT_RIGHT);
        addDeckHold(actions, hold);
        addDeckSwipe(actions, steps, -DECK_HORIZONTAL_EXIT_FACTOR, DECK_PEEL_LIFT_LEFT);
        addDeckHold(actions, hold);
        addDeckSwipe(actions, steps, 0f, -DECK_VERTICAL_EXIT_FACTOR);
        addDeckHold(actions, hold);
        for (int undo = 0; undo < 3; undo++) {
            actions.add(FrameAction.deckUndo());
            addDeckHold(actions, Math.max(1, hold));
        }
        return actions;
    }

    private static void addDeckHold(final List<FrameAction> actions, final int count) {
        for (int index = 0; index < count; index++) {
            actions.add(FrameAction.deckHold());
        }
    }

    private static void addDeckSwipe(
            final List<FrameAction> actions,
            final int steps,
            final float endFactorX,
            final float endFactorY) {
        actions.add(FrameAction.deckDown());
        for (int step = 1; step <= steps; step++) {
            final double t = (double) step / (double) steps;
            final double eased = 0.5 * (1.0 - Math.cos(Math.PI * t));
            actions.add(
                    FrameAction.deckMove(
                            (float) (endFactorX * eased), (float) (endFactorY * eased)));
        }
        actions.add(FrameAction.deckUp(endFactorX, endFactorY));
    }

    private static void applyChromeHiding(
            final Activity activity,
            final View stage,
            final boolean centerThreeByTwo,
            final int... chromeViewIds) {
        final ActionBar actionBar = activity.getActionBar();
        if (actionBar != null) {
            actionBar.hide();
        }
        for (int index = 0; index < chromeViewIds.length; index++) {
            final View chrome = activity.findViewById(chromeViewIds[index]);
            if (chrome != null) {
                chrome.setVisibility(View.GONE);
            }
        }
        if (stage.getParent() instanceof ViewGroup) {
            final ViewGroup parent = (ViewGroup) stage.getParent();
            for (int index = 0; index < parent.getChildCount(); index++) {
                final View sibling = parent.getChildAt(index);
                if (sibling != stage) {
                    sibling.setVisibility(View.GONE);
                }
            }
        }
        if (centerThreeByTwo && stage.getParent() instanceof LinearLayout) {
            final LinearLayout root = (LinearLayout) stage.getParent();
            root.setFitsSystemWindows(false);
            root.setGravity(Gravity.CENTER_VERTICAL);
            final DisplayMetrics metrics = activity.getResources().getDisplayMetrics();
            final int widthPx = Math.max(1, metrics.widthPixels);
            final int heightPx = Math.max(1, metrics.heightPixels);
            final int targetHeight =
                    Math.min(heightPx, Math.round(widthPx * STAGE_ASPECT_HEIGHT_RATIO));
            final LinearLayout.LayoutParams params =
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, targetHeight, 0f);
            stage.setLayoutParams(params);
        }
    }

    private void start() {
        prepareOutputDir();
        mStage.postOnAnimation(new StepRunner(this));
    }

    private void prepareOutputDir() {
        if (mOutputDir.isDirectory()) {
            final File[] existing = mOutputDir.listFiles();
            if (existing != null) {
                for (int index = 0; index < existing.length; index++) {
                    if (existing[index].isFile() && !existing[index].delete()) {
                        Log.w(LOG_TAG, "Could not delete old frame " + existing[index].getName());
                    }
                }
            }
        } else if (!mOutputDir.mkdirs()) {
            Log.w(LOG_TAG, "Could not create capture dir " + mOutputDir.getAbsolutePath());
        }
    }

    @Override
    public void close() {
        mClosed = true;
        mMainHandler.removeCallbacksAndMessages(null);
        synchronized (mCopyLock) {
            if (!mCopyInFlight) {
                recycleFrameBitmapLocked();
            }
            mWriter.shutdown();
        }
        if (mCopyThread != null) {
            mCopyThread.quitSafely();
        }
    }

    private void recycleFrameBitmapLocked() {
        if (mFrameBitmap != null) {
            if (!mFrameBitmap.isRecycled()) {
                mFrameBitmap.recycle();
            }
            mFrameBitmap = null;
        }
    }

    private void tick() {
        if (mClosed || mActivity.isFinishing() || mActivity.isDestroyed()) {
            return;
        }
        if (mActionIndex >= mActions.size()) {
            finishCapture();
            return;
        }
        if (mStage.getWidth() <= 0
                || mStage.getHeight() <= 0
                || (mScroller != null && mScroller.getChildCount() == 0)) {
            mStage.postOnAnimation(new StepRunner(this));
            return;
        }
        if (mDeckController != null && mDeckController.isAnimating()) {
            if (mDeckAnimWaitFrames++ < MAX_DECK_ANIM_WAIT_FRAMES) {
                mStage.postOnAnimation(new StepRunner(this));
                return;
            }
        }
        mDeckAnimWaitFrames = 0;

        final FrameAction action = mActions.get(mActionIndex);
        applyAction(action);

        if (!action.mCapturesFrame) {
            mActionIndex++;
            mStage.postOnAnimation(new StepRunner(this));
            return;
        }

        mArtworkWaitFrames = 0;
        mStage.postOnAnimation(new ArtworkReadyRunner(this));
    }

    private void applyAction(final FrameAction action) {
        if (mScroller == null) {
            return;
        }
        switch (action.mKind) {
            case SCROLL_TO:
                applyScrollTarget(action.mTargetOffset);
                break;
            case DECK_HOLD:
                mScroller.refreshItemMotion();
                break;
            case DECK_DOWN:
                dispatchDeckTouch(MotionEvent.ACTION_DOWN, 0f, 0f);
                break;
            case DECK_MOVE:
                dispatchDeckTouch(MotionEvent.ACTION_MOVE, action.mFactorX, action.mFactorY);
                break;
            case DECK_UP:
                dispatchDeckTouch(MotionEvent.ACTION_UP, action.mFactorX, action.mFactorY);
                break;
            case DECK_UNDO:
                if (mDeckController != null && mDeckController.canUndo()) {
                    mDeckController.undoLastDismiss();
                }
                break;
        }
    }

    private void applyScrollTarget(final long targetOffset) {
        if (mScroller == null) {
            return;
        }
        long remaining = targetOffset - mAppliedScrollOffset;
        while (remaining != 0L) {
            final int step;
            if (Math.abs(remaining) > INITIAL_SCROLL_CHUNK_PX) {
                step = remaining > 0L ? INITIAL_SCROLL_CHUNK_PX : -INITIAL_SCROLL_CHUNK_PX;
            } else {
                step = (int) remaining;
            }
            final int consumed = mScroller.scrollByPixels(step);
            mAppliedScrollOffset += step;
            remaining -= step;
            if (consumed == 0) {
                mAppliedScrollOffset = targetOffset;
                break;
            }
        }
        mScroller.refreshItemMotion();
    }

    private void dispatchDeckTouch(
            final int motionAction, final float factorX, final float factorY) {
        if (mScroller == null) {
            return;
        }
        final float width = Math.max(1f, mScroller.getWidth());
        final float height = Math.max(1f, mScroller.getHeight());
        final float centerX = width * 0.5f;
        final float centerY = height * 0.5f;
        final float x = centerX + (factorX * width);
        final float y = centerY + (factorY * height);
        final long now = SystemClock.uptimeMillis();
        if (motionAction == MotionEvent.ACTION_DOWN) {
            mDeckDownTimeMs = now;
            mDeckGestureActive = true;
        } else if (!mDeckGestureActive) {
            return;
        }
        final MotionEvent event = MotionEvent.obtain(mDeckDownTimeMs, now, motionAction, x, y, 0);
        try {
            mScroller.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
        if (motionAction == MotionEvent.ACTION_UP || motionAction == MotionEvent.ACTION_CANCEL) {
            mDeckGestureActive = false;
        }
    }

    private void awaitArtworkAndCapture() {
        if (mClosed || mActivity.isFinishing() || mActivity.isDestroyed()) {
            return;
        }
        if (!areAllVisibleCoastImagesLoaded(mStage)
                && mArtworkWaitFrames++ < MAX_ARTWORK_WAIT_FRAMES) {
            mStage.postOnAnimation(new ArtworkReadyRunner(this));
            return;
        }
        mStage.postOnAnimation(new CaptureFrameRunner(this));
    }

    static boolean areAllVisibleCoastImagesLoaded(final View root) {
        if (root.getVisibility() != View.VISIBLE) {
            return true;
        }
        if (root instanceof CoastImage) {
            return ((CoastImage) root).isArtworkLoaded();
        }
        if (root instanceof ViewGroup) {
            final ViewGroup group = (ViewGroup) root;
            final int count = group.getChildCount();
            for (int index = 0; index < count; index++) {
                if (!areAllVisibleCoastImagesLoaded(group.getChildAt(index))) {
                    return false;
                }
            }
        }
        return true;
    }

    private void captureCurrentFrame() {
        if (mClosed || mActivity.isFinishing() || mActivity.isDestroyed()) {
            return;
        }
        final Window window = mActivity.getWindow();
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O
                || window == null
                || mCopyHandler == null) {
            mActionIndex++;
            mStage.postOnAnimation(new StepRunner(this));
            return;
        }
        requestPixelCopy(window);
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private void requestPixelCopy(final Window window) {
        final int width = mStage.getWidth();
        final int height = mStage.getHeight();
        if (width <= 0 || height <= 0) {
            mActionIndex++;
            mStage.postOnAnimation(new StepRunner(this));
            return;
        }
        mStage.getLocationInWindow(mLocationScratch);
        final int left = Math.max(0, mLocationScratch[0]);
        final int top = Math.max(0, mLocationScratch[1]);
        mCopyRect.set(left, top, left + width, top + height);
        final Bitmap target;
        final int frameNumber = mFrameIndex;
        synchronized (mCopyLock) {
            if (mClosed) {
                return;
            }
            if (mFrameBitmap == null
                    || mFrameBitmap.isRecycled()
                    || mFrameBitmap.getWidth() != width
                    || mFrameBitmap.getHeight() != height) {
                recycleFrameBitmapLocked();
                mFrameBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            }
            target = mFrameBitmap;
            mCopyInFlight = true;
        }
        try {
            PixelCopy.request(
                    window,
                    mCopyRect,
                    target,
                    new PixelCopyCallback(this, target, frameNumber),
                    mCopyHandler);
        } catch (final RuntimeException error) {
            synchronized (mCopyLock) {
                mCopyInFlight = false;
                if (mClosed) {
                    recycleFrameBitmapLocked();
                }
            }
            throw error;
        }
    }

    private void onPixelCopyCompleted(
            final int copyResult, final Bitmap source, final int frameNumber) {
        final boolean captured;
        synchronized (mCopyLock) {
            mCopyInFlight = false;
            if (mClosed) {
                recycleFrameBitmapLocked();
                if (!source.isRecycled() && source != mFrameBitmap) {
                    source.recycle();
                }
                return;
            }
            if (copyResult == PixelCopy.SUCCESS && !source.isRecycled()) {
                final Bitmap snapshot = source.copy(Bitmap.Config.ARGB_8888, false);
                mWriter.execute(new FrameWriteTask(mOutputDir, frameNumber, snapshot));
                captured = true;
            } else {
                captured = false;
                Log.w(LOG_TAG, "PixelCopy failed (" + copyResult + ") at frame " + frameNumber);
            }
        }
        mMainHandler.post(new AdvanceAfterCopyRunner(this, captured));
    }

    private void advanceAfterCopy(final boolean capturedFrame) {
        if (mClosed) {
            return;
        }
        if (capturedFrame) {
            mFrameIndex++;
        }
        mActionIndex++;
        mStage.postOnAnimation(new StepRunner(this));
    }

    private void finishCapture() {
        final int totalFrames = mFrameIndex;
        synchronized (mCopyLock) {
            if (!mClosed && !mWriter.isShutdown()) {
                mWriter.execute(new CaptureDoneTask(mCaptureId, totalFrames));
                mWriter.shutdown();
            }
        }
    }

    enum ActionKind {
        SCROLL_TO,
        DECK_HOLD,
        DECK_DOWN,
        DECK_MOVE,
        DECK_UP,
        DECK_UNDO
    }

    static final class FrameAction {
        final ActionKind mKind;
        final long mTargetOffset;
        final float mFactorX;
        final float mFactorY;
        final boolean mCapturesFrame;

        private FrameAction(
                final ActionKind kind,
                final long targetOffset,
                final float factorX,
                final float factorY,
                final boolean capturesFrame) {
            mKind = kind;
            mTargetOffset = targetOffset;
            mFactorX = factorX;
            mFactorY = factorY;
            mCapturesFrame = capturesFrame;
        }

        static FrameAction scrollTo(final long offset) {
            return new FrameAction(ActionKind.SCROLL_TO, offset, 0f, 0f, true);
        }

        static FrameAction deckHold() {
            return new FrameAction(ActionKind.DECK_HOLD, 0L, 0f, 0f, true);
        }

        static FrameAction deckDown() {
            return new FrameAction(ActionKind.DECK_DOWN, 0L, 0f, 0f, false);
        }

        static FrameAction deckMove(final float factorX, final float factorY) {
            return new FrameAction(ActionKind.DECK_MOVE, 0L, factorX, factorY, true);
        }

        static FrameAction deckUp(final float factorX, final float factorY) {
            return new FrameAction(ActionKind.DECK_UP, 0L, factorX, factorY, false);
        }

        static FrameAction deckUndo() {
            return new FrameAction(ActionKind.DECK_UNDO, 0L, 0f, 0f, false);
        }
    }

    private static final class StepRunner implements Runnable {
        private final CaptureWalkHarness mOwner;

        StepRunner(final CaptureWalkHarness owner) {
            mOwner = owner;
        }

        @Override
        public void run() {
            mOwner.tick();
        }
    }

    private static final class ArtworkReadyRunner implements Runnable {
        private final CaptureWalkHarness mOwner;

        ArtworkReadyRunner(final CaptureWalkHarness owner) {
            mOwner = owner;
        }

        @Override
        public void run() {
            mOwner.awaitArtworkAndCapture();
        }
    }

    private static final class CaptureFrameRunner implements Runnable {
        private final CaptureWalkHarness mOwner;

        CaptureFrameRunner(final CaptureWalkHarness owner) {
            mOwner = owner;
        }

        @Override
        public void run() {
            mOwner.captureCurrentFrame();
        }
    }

    private static final class AdvanceAfterCopyRunner implements Runnable {
        private final CaptureWalkHarness mOwner;
        private final boolean mCapturedFrame;

        AdvanceAfterCopyRunner(final CaptureWalkHarness owner, final boolean capturedFrame) {
            mOwner = owner;
            mCapturedFrame = capturedFrame;
        }

        @Override
        public void run() {
            mOwner.advanceAfterCopy(mCapturedFrame);
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private static final class PixelCopyCallback implements PixelCopy.OnPixelCopyFinishedListener {
        private final CaptureWalkHarness mOwner;
        private final Bitmap mSource;
        private final int mFrameNumber;

        PixelCopyCallback(
                final CaptureWalkHarness owner, final Bitmap source, final int frameNumber) {
            mOwner = owner;
            mSource = source;
            mFrameNumber = frameNumber;
        }

        @Override
        public void onPixelCopyFinished(final int copyResult) {
            mOwner.onPixelCopyCompleted(copyResult, mSource, mFrameNumber);
        }
    }

    private static final class FrameWriteTask implements Runnable {
        private final File mOutputDir;
        private final int mFrameNumber;
        private final Bitmap mBitmap;

        FrameWriteTask(final File outputDir, final int frameNumber, final Bitmap bitmap) {
            mOutputDir = outputDir;
            mFrameNumber = frameNumber;
            mBitmap = bitmap;
        }

        @Override
        public void run() {
            final File outFile =
                    new File(mOutputDir, String.format(Locale.US, "%04d.jpg", mFrameNumber));
            try (FileOutputStream out = new FileOutputStream(outFile)) {
                mBitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out);
                out.flush();
            } catch (final IOException error) {
                Log.e(LOG_TAG, "Failed writing " + outFile.getName(), error);
            } finally {
                mBitmap.recycle();
            }
        }
    }

    private static final class CaptureDoneTask implements Runnable {
        private final String mCaptureId;
        private final int mFrameCount;

        CaptureDoneTask(final String captureId, final int frameCount) {
            mCaptureId = captureId;
            mFrameCount = frameCount;
        }

        @Override
        public void run() {
            Log.i(LOG_TAG, "DONE " + mCaptureId + " " + mFrameCount);
        }
    }
}
