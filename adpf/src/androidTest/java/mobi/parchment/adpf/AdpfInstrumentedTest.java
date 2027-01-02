// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.adpf;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import androidx.annotation.NonNull;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import mobi.parchment.widget.adapterview.WorkloadHintSink;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class AdpfInstrumentedTest {

    private static final String EMPTY_ACTIVITY_CLASS =
            "androidx.test.core.app.InstrumentationActivityInvoker$EmptyActivity";
    private static final long HINT_COOLDOWN_CLEAR_MS = 320L;
    private static final long LAYOUT_WAIT_TIMEOUT_MS = 5_000L;

    @Test
    public void adpfWorkloadHintSinkMatchesDeviceApiContract() {
        final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        final Context context = instrumentation.getTargetContext();

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) {
            assertFalse(AdpfWorkloadHintSink.isAvailable());
            assertFalse(AdpfNativeBridge.wasNativeLibraryLoadAttemptedForTest());

            final AdpfWorkloadHintSink closedSink;
            try (AdpfWorkloadHintSink sink = AdpfWorkloadHintSink.create()) {
                closedSink = sink;
                assertFalse(AdpfNativeBridge.wasNativeLibraryLoadAttemptedForTest());
                assertFalse(sink.isActive());
                assertEquals(0, sink.getDispatchedHintCount());
                assertEquals(0, sink.getAcceptedHintCount());
                assertEquals(0, sink.getRateLimitedHintCount());
                assertEquals(AdpfWorkloadHintSink.RESULT_UNAVAILABLE, sink.getLastResultCode());

                sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.TOUCH_DOWN);
                sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.FLING_START);
                sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.PROGRAMMATIC_JUMP);
                assertEquals(0, sink.getDispatchedHintCount());
                assertFalse(AdpfNativeBridge.wasNativeLibraryLoadAttemptedForTest());
            }
            // Repeated close() after try-with-resources must remain an idempotent no-op.
            closedSink.close();
            assertFalse(closedSink.isActive());
            return;
        }

        final boolean available = AdpfWorkloadHintSink.isAvailable();

        // Exercise native validation guards and generational handle-table safety directly on API
        // 36+.
        final AdpfNativeBridge.Ops nativeOps = AdpfNativeBridge.ops();
        assertEquals(0L, nativeOps.createSessionForCurrentThread(-1L));
        assertEquals(
                AdpfWorkloadHintSink.RESULT_INVALID_HANDLE,
                nativeOps.notifyWorkloadIncrease(
                        0L, true, false, AdpfNativeBridge.REASON_TOUCH_DOWN));
        assertEquals(
                AdpfWorkloadHintSink.RESULT_INVALID_ARG,
                nativeOps.notifyWorkloadIncrease(
                        1L, false, false, AdpfNativeBridge.REASON_TOUCH_DOWN));
        assertEquals(
                AdpfWorkloadHintSink.RESULT_INVALID_ARG,
                nativeOps.notifyWorkloadIncrease(1L, true, false, -1));
        assertEquals(
                AdpfWorkloadHintSink.RESULT_INVALID_ARG,
                nativeOps.notifyWorkloadIncrease(1L, true, false, 99));
        assertEquals(
                AdpfWorkloadHintSink.RESULT_INVALID_HANDLE,
                nativeOps.notifyWorkloadIncrease(
                        1L, true, false, AdpfNativeBridge.REASON_TOUCH_DOWN));
        final long bogusPackedHandle = (1L << 32) | 1L;
        assertEquals(
                AdpfWorkloadHintSink.RESULT_INVALID_HANDLE,
                nativeOps.notifyWorkloadIncrease(
                        bogusPackedHandle, true, false, AdpfNativeBridge.REASON_TOUCH_DOWN));
        nativeOps.closeSession(0L);
        nativeOps.closeSession(1L);
        nativeOps.closeSession(bogusPackedHandle);

        final String replacement = available ? verifyReplacementSession(nativeOps) : "unsupported";
        instrumentation.runOnMainSync(new Api36CpuProbe(context, available));
        reportProbe("replacement", replacement);
    }

    // Keep device-dependent coverage visible in raw instrumentation results (am instrument -w -r).
    // An inactive sink is a valid fallback even when the runtime exposes the native API.
    private static void reportProbe(final String name, final String outcome) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) return;
        final Bundle results = new Bundle();
        results.putString("parchment.adpf." + name, outcome);
        InstrumentationRegistry.getInstrumentation().addResults(results);
    }

    private static void reportSink(final String name, final AdpfWorkloadHintSink sink) {
        reportProbe(
                name,
                "dispatched="
                        + sink.getDispatchedHintCount()
                        + " accepted="
                        + sink.getAcceptedHintCount()
                        + " gpu="
                        + sink.getGpuDispatchedHintCount()
                        + " last="
                        + sink.getLastResultCode());
    }

    private static void assertHalResult(final int code) {
        assertTrue(
                "Unexpected ADPF hint status code: " + code,
                code == AdpfWorkloadHintSink.RESULT_OK
                        || code == AdpfWorkloadHintSink.RESULT_RATE_LIMITED
                        || code == AdpfWorkloadHintSink.RESULT_NOT_SUPPORTED
                        || code == AdpfWorkloadHintSink.RESULT_PIPE
                        || code == AdpfWorkloadHintSink.RESULT_PERMISSION_DENIED);
    }

    private static String verifyReplacementSession(final AdpfNativeBridge.Ops ops) {
        final long retired = ops.createSessionForCurrentThread(0L);
        if (retired == 0L) return "initial-unavailable";
        ops.closeSession(retired);
        ops.closeSession(retired);
        assertEquals(
                AdpfWorkloadHintSink.RESULT_INVALID_HANDLE,
                ops.notifyWorkloadIncrease(
                        retired, true, false, AdpfNativeBridge.REASON_TOUCH_DOWN));

        final long replacement = ops.createSessionForCurrentThread(0L);
        if (replacement == 0L) return "replacement-unavailable";
        try {
            assertNotEquals(retired, replacement);
            assertEquals(
                    AdpfWorkloadHintSink.RESULT_INVALID_HANDLE,
                    ops.notifyWorkloadIncrease(
                            retired, true, false, AdpfNativeBridge.REASON_TOUCH_DOWN));
            ops.closeSession(retired);
            // A late close for the old generation must leave the new session usable. The HAL
            // can still rate-limit or deny this hint.
            assertHalResult(
                    ops.notifyWorkloadIncrease(
                            replacement, true, false, AdpfNativeBridge.REASON_TOUCH_DOWN));
        } finally {
            ops.closeSession(replacement);
        }
        assertEquals(
                AdpfWorkloadHintSink.RESULT_INVALID_HANDLE,
                ops.notifyWorkloadIncrease(
                        replacement, true, false, AdpfNativeBridge.REASON_TOUCH_DOWN));
        // packHandle stores the slot in the low word. Only reuse exercises its generation check.
        return (int) retired == (int) replacement ? "same-slot" : "different-slot";
    }

    @Test
    public void adpfGpuWorkloadHintMatchesDeviceApiContract() {
        final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        final Context context = instrumentation.getTargetContext();

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) {
            try (AdpfWorkloadHintSink sink = AdpfWorkloadHintSink.create()) {
                assertFalse(sink.isActive());
                sink.notifyGpuWorkloadIncrease(true, 16_000_000L);
                assertEquals(0, sink.getDispatchedHintCount());
                assertEquals(0, sink.getGpuDispatchedHintCount());
                assertEquals(0, sink.getGpuAcceptedHintCount());
                assertFalse(AdpfNativeBridge.wasNativeLibraryLoadAttemptedForTest());
            }
            return;
        }

        instrumentation.runOnMainSync(new Api36GpuProbe(context));
    }

    @Test
    public void endToEndAttachedListViewRoutesTouchFlingAndProgrammaticJumpsToAdpfSink() {
        final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        final Activity activity = launchHostActivity(instrumentation);
        final AtomicReference<ListView<FixedHeightRowAdapter>> listRef = new AtomicReference<>();
        final AtomicReference<AdpfWorkloadHintSink> adpfRef = new AtomicReference<>();
        final AtomicReference<ObservingAdpfSink> observerRef = new AtomicReference<>();
        final AtomicBoolean activeInitially = new AtomicBoolean(false);
        try {
            instrumentation.runOnMainSync(
                    new MountListRunnable(activity, 120, false, listRef, adpfRef, observerRef));
            waitForAttachedLaidOutList(instrumentation, listRef.get());

            final ListView<FixedHeightRowAdapter> listView = listRef.get();
            final AdpfWorkloadHintSink adpfSink = adpfRef.get();
            final ObservingAdpfSink observer = observerRef.get();
            activeInitially.set(adpfSink.isActive());

            // 1. Real ACTION_DOWN touch dispatches WorkloadHintSink.Reason.TOUCH_DOWN.
            instrumentation.runOnMainSync(new TapDispatchRunnable(listView));
            assertTrue(
                    "Expected TOUCH_DOWN hint from real ACTION_DOWN touch",
                    observer.countFor(WorkloadHintSink.Reason.TOUCH_DOWN) >= 1);
            assertAllEventsMatch(observer, true, false);

            // 2. Real drag-to-fling MotionEvent sequence dispatches Reason.FLING_START.
            SystemClock.sleep(HINT_COOLDOWN_CLEAR_MS);
            final FlingGestureState flingState = new FlingGestureState();
            instrumentation.runOnMainSync(new FlingStartRunnable(listView, flingState));
            // Wait past AbstractAdapterView's 250 ms cooldown while already dragging past slop
            // so GestureDetector's long-press timer is cancelled and ACTION_UP emits FLING_START.
            SystemClock.sleep(HINT_COOLDOWN_CLEAR_MS);
            instrumentation.runOnMainSync(new FlingFinishRunnable(listView, flingState));
            assertTrue(
                    "Expected FLING_START hint from real fling gesture",
                    observer.countFor(WorkloadHintSink.Reason.FLING_START) >= 1);

            // 3. Programmatic scrollToPosition dispatches Reason.PROGRAMMATIC_JUMP.
            instrumentation.runOnMainSync(new StopScrollRunnable(listView));
            SystemClock.sleep(HINT_COOLDOWN_CLEAR_MS);
            final int jumpsBeforeReveal =
                    observer.countFor(WorkloadHintSink.Reason.PROGRAMMATIC_JUMP);
            instrumentation.runOnMainSync(new ScrollToPositionRunnable(listView, 40));
            instrumentation.waitForIdleSync();
            assertEquals(
                    jumpsBeforeReveal + 1,
                    observer.countFor(WorkloadHintSink.Reason.PROGRAMMATIC_JUMP));

            // 4. Programmatic smoothScrollToPosition dispatches Reason.PROGRAMMATIC_JUMP.
            SystemClock.sleep(HINT_COOLDOWN_CLEAR_MS);
            final AtomicBoolean smoothAccepted = new AtomicBoolean(false);
            instrumentation.runOnMainSync(
                    new SmoothScrollToPositionRunnable(listView, 80, smoothAccepted));
            assertTrue("Expected smoothScrollToPosition(80) to be accepted", smoothAccepted.get());
            assertEquals(
                    jumpsBeforeReveal + 2,
                    observer.countFor(WorkloadHintSink.Reason.PROGRAMMATIC_JUMP));
            assertAllEventsMatch(observer, true, false);

            // Verify real AdpfWorkloadHintSink / JNI contract across API 24-37.
            verifyNativeDispatchContract(adpfSink, observer, activeInitially.get(), false);

            // Detaching and closing stops all further observations and native dispatches.
            final int observedBeforeClose = observer.getEventCount();
            final int dispatchedBeforeClose = adpfSink.getDispatchedHintCount();
            instrumentation.runOnMainSync(new DetachAndCloseRunnable(listView, adpfSink));
            assertNull(listView.getWorkloadHintSink());
            assertFalse(adpfSink.isActive());

            SystemClock.sleep(HINT_COOLDOWN_CLEAR_MS);
            instrumentation.runOnMainSync(new TapDispatchRunnable(listView));
            assertEquals(observedBeforeClose, observer.getEventCount());
            assertEquals(dispatchedBeforeClose, adpfSink.getDispatchedHintCount());
            reportSink("listCpu", adpfSink);
        } finally {
            cleanupHostAndSink(instrumentation, activity, listRef.get(), adpfRef.get());
        }
    }

    @Test
    public void endToEndAttachedListViewWithGpuHintsForwardsGpuFlagToAdpfSink() {
        final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        final Activity activity = launchHostActivity(instrumentation);
        final AtomicReference<ListView<FixedHeightRowAdapter>> listRef = new AtomicReference<>();
        final AtomicReference<AdpfWorkloadHintSink> adpfRef = new AtomicReference<>();
        final AtomicReference<ObservingAdpfSink> observerRef = new AtomicReference<>();
        try {
            instrumentation.runOnMainSync(
                    new MountListRunnable(activity, 80, true, listRef, adpfRef, observerRef));
            waitForAttachedLaidOutList(instrumentation, listRef.get());

            final ListView<FixedHeightRowAdapter> listView = listRef.get();
            final AdpfWorkloadHintSink adpfSink = adpfRef.get();
            final ObservingAdpfSink observer = observerRef.get();
            final boolean activeInitially = adpfSink.isActive();

            instrumentation.runOnMainSync(new TapDispatchRunnable(listView));
            assertEquals(1, observer.countFor(WorkloadHintSink.Reason.TOUCH_DOWN));

            SystemClock.sleep(HINT_COOLDOWN_CLEAR_MS);
            instrumentation.runOnMainSync(new ScrollToPositionRunnable(listView, 30));
            instrumentation.waitForIdleSync();
            assertEquals(1, observer.countFor(WorkloadHintSink.Reason.PROGRAMMATIC_JUMP));
            assertAllEventsMatch(observer, true, true);

            verifyNativeDispatchContract(adpfSink, observer, activeInitially, true);
            reportSink("listGpu", adpfSink);
        } finally {
            cleanupHostAndSink(instrumentation, activity, listRef.get(), adpfRef.get());
        }
    }

    private static Activity launchHostActivity(final Instrumentation instrumentation) {
        final Context context = instrumentation.getTargetContext();
        final Intent launchIntent =
                new Intent()
                        .setClassName(context, EMPTY_ACTIVITY_CLASS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        final Activity activity = instrumentation.startActivitySync(launchIntent);
        instrumentation.waitForIdleSync();
        return activity;
    }

    private static void waitForAttachedLaidOutList(
            final Instrumentation instrumentation, final ListView<?> listView) {
        final long deadlineMs = SystemClock.uptimeMillis() + LAYOUT_WAIT_TIMEOUT_MS;
        final AtomicBoolean ready = new AtomicBoolean(false);
        final ReadyCheckRunnable probe = new ReadyCheckRunnable(listView, ready);
        while (SystemClock.uptimeMillis() < deadlineMs) {
            instrumentation.runOnMainSync(probe);
            if (ready.get()) {
                return;
            }
            SystemClock.sleep(16L);
        }
        instrumentation.runOnMainSync(probe);
        assertTrue(
                "Timed out waiting for attached, visible, laid-out ListView with children",
                ready.get());
    }

    private static void assertAllEventsMatch(
            final ObservingAdpfSink observer,
            final boolean expectedCpu,
            final boolean expectedGpu) {
        final List<ObservedHint> events = observer.snapshotEvents();
        assertFalse("Expected at least one observed workload hint", events.isEmpty());
        for (int index = 0; index < events.size(); index++) {
            final ObservedHint event = events.get(index);
            assertEquals(
                    "Unexpected CPU flag on hint #" + index + " (" + event.mReason + ")",
                    expectedCpu,
                    event.mCpu);
            assertEquals(
                    "Unexpected GPU flag on hint #" + index + " (" + event.mReason + ")",
                    expectedGpu,
                    event.mGpu);
        }
    }

    private static void verifyNativeDispatchContract(
            final AdpfWorkloadHintSink adpfSink,
            final ObservingAdpfSink observer,
            final boolean activeInitially,
            final boolean expectGpu) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) {
            assertFalse(adpfSink.isActive());
            assertEquals(0, adpfSink.getDispatchedHintCount());
            assertEquals(0, adpfSink.getGpuDispatchedHintCount());
            assertEquals(AdpfWorkloadHintSink.RESULT_UNAVAILABLE, adpfSink.getLastResultCode());
            assertFalse(AdpfNativeBridge.wasNativeLibraryLoadAttemptedForTest());
            return;
        }

        final int observedCount = observer.getEventCount();
        if (!activeInitially) {
            assertEquals(0, adpfSink.getDispatchedHintCount());
            assertEquals(0, adpfSink.getGpuDispatchedHintCount());
            return;
        }

        final int code = adpfSink.getLastResultCode();
        assertHalResult(code);
        final int dispatched = adpfSink.getDispatchedHintCount();
        if (code == AdpfWorkloadHintSink.RESULT_OK && adpfSink.getRateLimitedHintCount() == 0) {
            assertEquals(observedCount, dispatched);
        } else {
            assertTrue(
                    "Expected dispatched count in [1, " + observedCount + "], got " + dispatched,
                    dispatched >= 1 && dispatched <= observedCount);
        }
        if (expectGpu) {
            assertTrue(
                    "Expected GPU dispatched count in [1, "
                            + dispatched
                            + "], got "
                            + adpfSink.getGpuDispatchedHintCount(),
                    adpfSink.getGpuDispatchedHintCount() >= 1
                            && adpfSink.getGpuDispatchedHintCount() <= dispatched);
        } else {
            assertEquals(0, adpfSink.getGpuDispatchedHintCount());
        }
        if (code == AdpfWorkloadHintSink.RESULT_PIPE
                || (code == AdpfWorkloadHintSink.RESULT_NOT_SUPPORTED
                        && (!expectGpu || adpfSink.getGpuDispatchedHintCount() < dispatched))) {
            assertFalse(adpfSink.isActive());
        }
    }

    private static void cleanupHostAndSink(
            final Instrumentation instrumentation,
            final Activity activity,
            final ListView<?> listView,
            final AdpfWorkloadHintSink sink) {
        instrumentation.runOnMainSync(new CleanupRunnable(activity, listView, sink));
        instrumentation.waitForIdleSync();
    }

    private static final class ObservedHint {
        final boolean mCpu;
        final boolean mGpu;
        final WorkloadHintSink.Reason mReason;

        ObservedHint(final boolean cpu, final boolean gpu, final WorkloadHintSink.Reason reason) {
            mCpu = cpu;
            mGpu = gpu;
            mReason = reason;
        }
    }

    private static final class ObservingAdpfSink implements WorkloadHintSink {
        private final AdpfWorkloadHintSink mDelegate;
        private final List<ObservedHint> mEvents = new ArrayList<>();

        ObservingAdpfSink(final AdpfWorkloadHintSink delegate) {
            mDelegate = delegate;
        }

        @Override
        public void notifyWorkloadIncrease(
                final boolean cpu, final boolean gpu, @NonNull final Reason reason) {
            synchronized (mEvents) {
                mEvents.add(new ObservedHint(cpu, gpu, reason));
            }
            mDelegate.notifyWorkloadIncrease(cpu, gpu, reason);
        }

        @Override
        public void notifyGpuWorkloadIncrease(final boolean gpu, final long durationNanos) {
            mDelegate.notifyGpuWorkloadIncrease(gpu, durationNanos);
        }

        int getEventCount() {
            synchronized (mEvents) {
                return mEvents.size();
            }
        }

        int countFor(final Reason reason) {
            synchronized (mEvents) {
                int count = 0;
                for (int index = 0; index < mEvents.size(); index++) {
                    if (mEvents.get(index).mReason == reason) {
                        count++;
                    }
                }
                return count;
            }
        }

        List<ObservedHint> snapshotEvents() {
            synchronized (mEvents) {
                return new ArrayList<>(mEvents);
            }
        }
    }

    private static final class FixedHeightRowAdapter extends BaseAdapter {
        private final int mCount;
        private final int mRowHeightPx;

        FixedHeightRowAdapter(final int count, final int rowHeightPx) {
            mCount = count;
            mRowHeightPx = rowHeightPx;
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
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            if (convertView != null) {
                return convertView;
            }
            final View row = new View(parent.getContext());
            row.setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, mRowHeightPx));
            return row;
        }
    }

    private static final class FlingGestureState {
        long mDownTime;
        float mCenterX;
        float mCurrentY;
    }

    private static final class MountListRunnable implements Runnable {
        private final Activity mActivity;
        private final int mItemCount;
        private final boolean mEnableGpuHints;
        private final AtomicReference<ListView<FixedHeightRowAdapter>> mListRef;
        private final AtomicReference<AdpfWorkloadHintSink> mAdpfRef;
        private final AtomicReference<ObservingAdpfSink> mObserverRef;

        MountListRunnable(
                final Activity activity,
                final int itemCount,
                final boolean enableGpuHints,
                final AtomicReference<ListView<FixedHeightRowAdapter>> listRef,
                final AtomicReference<AdpfWorkloadHintSink> adpfRef,
                final AtomicReference<ObservingAdpfSink> observerRef) {
            mActivity = activity;
            mItemCount = itemCount;
            mEnableGpuHints = enableGpuHints;
            mListRef = listRef;
            mAdpfRef = adpfRef;
            mObserverRef = observerRef;
        }

        // Ownership transfers via mAdpfRef to DetachAndCloseRunnable in the test's finally block;
        // create() must execute on the UI thread to bind the ADPF session to the main thread.
        @Override
        @SuppressLint("ParchmentUnclosedAdpfSink")
        public void run() {
            final float density = mActivity.getResources().getDisplayMetrics().density;
            final int rowHeightPx = Math.max(96, Math.round(72f * density));
            final FrameLayout root = new FrameLayout(mActivity);
            final ListView<FixedHeightRowAdapter> listView = new ListView<>(mActivity);
            listView.setAdapter(new FixedHeightRowAdapter(mItemCount, rowHeightPx));
            listView.setGpuWorkloadHintsEnabled(mEnableGpuHints);
            final AdpfWorkloadHintSink adpfSink = AdpfWorkloadHintSink.create();
            final ObservingAdpfSink observer = new ObservingAdpfSink(adpfSink);
            listView.setWorkloadHintSink(observer);
            assertSame(observer, listView.getWorkloadHintSink());
            root.addView(
                    listView,
                    new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT));
            mActivity.setContentView(root);
            mListRef.set(listView);
            mAdpfRef.set(adpfSink);
            mObserverRef.set(observer);
        }
    }

    private static final class ReadyCheckRunnable implements Runnable {
        private final ListView<?> mListView;
        private final AtomicBoolean mReady;

        ReadyCheckRunnable(final ListView<?> listView, final AtomicBoolean ready) {
            mListView = listView;
            mReady = ready;
        }

        @Override
        public void run() {
            mReady.set(
                    mListView.isAttachedToWindow()
                            && mListView.getVisibility() == View.VISIBLE
                            && mListView.getWindowVisibility() == View.VISIBLE
                            && mListView.isShown()
                            && mListView.getWidth() > 0
                            && mListView.getHeight() > 0
                            && mListView.getChildCount() > 0);
        }
    }

    private static final class TapDispatchRunnable implements Runnable {
        private final ListView<?> mListView;

        TapDispatchRunnable(final ListView<?> listView) {
            mListView = listView;
        }

        @Override
        public void run() {
            final float x = mListView.getWidth() * 0.5f;
            final float y = mListView.getHeight() * 0.5f;
            final long now = SystemClock.uptimeMillis();
            final MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0);
            final MotionEvent up =
                    MotionEvent.obtain(now, now + 4L, MotionEvent.ACTION_UP, x, y, 0);
            try {
                mListView.dispatchTouchEvent(down);
                mListView.dispatchTouchEvent(up);
            } finally {
                down.recycle();
                up.recycle();
            }
        }
    }

    private static final class FlingStartRunnable implements Runnable {
        private final ListView<?> mListView;
        private final FlingGestureState mState;

        FlingStartRunnable(final ListView<?> listView, final FlingGestureState state) {
            mListView = listView;
            mState = state;
        }

        @Override
        public void run() {
            final int height = mListView.getHeight();
            final int touchSlop =
                    ViewConfiguration.get(mListView.getContext()).getScaledTouchSlop();
            final float startX = mListView.getWidth() * 0.5f;
            final float startY = height * 0.85f;
            final float initialDrag = Math.min(touchSlop + 8f, height * 0.15f);
            final long downTime = SystemClock.uptimeMillis();
            final MotionEvent down =
                    MotionEvent.obtain(
                            downTime, downTime, MotionEvent.ACTION_DOWN, startX, startY, 0);
            final MotionEvent firstMove =
                    MotionEvent.obtain(
                            downTime,
                            downTime + 4L,
                            MotionEvent.ACTION_MOVE,
                            startX,
                            startY - initialDrag,
                            0);
            try {
                mListView.dispatchTouchEvent(down);
                mListView.dispatchTouchEvent(firstMove);
            } finally {
                down.recycle();
                firstMove.recycle();
            }
            mState.mDownTime = downTime;
            mState.mCenterX = startX;
            mState.mCurrentY = startY - initialDrag;
        }
    }

    private static final class FlingFinishRunnable implements Runnable {
        private final ListView<?> mListView;
        private final FlingGestureState mState;

        FlingFinishRunnable(final ListView<?> listView, final FlingGestureState state) {
            mListView = listView;
            mState = state;
        }

        @Override
        public void run() {
            final float density = mListView.getResources().getDisplayMetrics().density;
            final float availableTravel = Math.max(40f, mState.mCurrentY - 16f);
            final float stepPx = Math.min(24f * density, availableTravel / 5f);
            final long endTime = SystemClock.uptimeMillis();
            final long firstStepTime = Math.max(mState.mDownTime + 10L, endTime - 40L);
            float y = mState.mCurrentY;
            long eventTime = firstStepTime;
            for (int step = 0; step < 5; step++) {
                y -= stepPx;
                eventTime = firstStepTime + (step * 8L);
                final MotionEvent move =
                        MotionEvent.obtain(
                                mState.mDownTime,
                                eventTime,
                                MotionEvent.ACTION_MOVE,
                                mState.mCenterX,
                                y,
                                0);
                try {
                    mListView.dispatchTouchEvent(move);
                } finally {
                    move.recycle();
                }
            }
            final MotionEvent up =
                    MotionEvent.obtain(
                            mState.mDownTime,
                            Math.max(eventTime, endTime),
                            MotionEvent.ACTION_UP,
                            mState.mCenterX,
                            y,
                            0);
            try {
                mListView.dispatchTouchEvent(up);
            } finally {
                up.recycle();
            }
        }
    }

    private static final class StopScrollRunnable implements Runnable {
        private final ListView<?> mListView;

        StopScrollRunnable(final ListView<?> listView) {
            mListView = listView;
        }

        @Override
        public void run() {
            mListView.stopScroll();
        }
    }

    private static final class ScrollToPositionRunnable implements Runnable {
        private final ListView<?> mListView;
        private final int mPosition;

        ScrollToPositionRunnable(final ListView<?> listView, final int position) {
            mListView = listView;
            mPosition = position;
        }

        @Override
        public void run() {
            mListView.scrollToPosition(mPosition);
        }
    }

    private static final class SmoothScrollToPositionRunnable implements Runnable {
        private final ListView<?> mListView;
        private final int mPosition;
        private final AtomicBoolean mAccepted;

        SmoothScrollToPositionRunnable(
                final ListView<?> listView, final int position, final AtomicBoolean accepted) {
            mListView = listView;
            mPosition = position;
            mAccepted = accepted;
        }

        @Override
        public void run() {
            mAccepted.set(mListView.smoothScrollToPosition(mPosition, null));
        }
    }

    private static final class DetachAndCloseRunnable implements Runnable {
        private final ListView<?> mListView;
        private final AdpfWorkloadHintSink mSink;

        DetachAndCloseRunnable(final ListView<?> listView, final AdpfWorkloadHintSink sink) {
            mListView = listView;
            mSink = sink;
        }

        @Override
        public void run() {
            mListView.stopScroll();
            mListView.setWorkloadHintSink(null);
            mSink.close();
        }
    }

    private static final class CleanupRunnable implements Runnable {
        private final Activity mActivity;
        private final ListView<?> mListView;
        private final AdpfWorkloadHintSink mSink;

        CleanupRunnable(
                final Activity activity,
                final ListView<?> listView,
                final AdpfWorkloadHintSink sink) {
            mActivity = activity;
            mListView = listView;
            mSink = sink;
        }

        @Override
        public void run() {
            if (mListView != null) {
                mListView.stopScroll();
                mListView.setWorkloadHintSink(null);
            }
            if (mSink != null) {
                mSink.close();
            }
            if (mActivity != null && !mActivity.isFinishing()) {
                mActivity.finish();
            }
        }
    }

    private static final class Api36CpuProbe implements Runnable {
        private final Context mContext;
        private final boolean mAvailable;

        Api36CpuProbe(final Context context, final boolean available) {
            mContext = context;
            mAvailable = available;
        }

        @Override
        public void run() {
            final AdpfWorkloadHintSink sink = AdpfWorkloadHintSink.create();
            final ListView<?> listView = new ListView<>(mContext);
            listView.setWorkloadHintSink(sink);
            assertSame(sink, listView.getWorkloadHintSink());

            final boolean active = sink.isActive();
            if (!mAvailable) {
                assertFalse(active);
            }
            sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.TOUCH_DOWN);
            sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.FLING_START);
            sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.PROGRAMMATIC_JUMP);

            if (active) {
                final int code = sink.getLastResultCode();
                assertHalResult(code);
                if (code == AdpfWorkloadHintSink.RESULT_OK && sink.getRateLimitedHintCount() == 0) {
                    assertEquals(3, sink.getDispatchedHintCount());
                } else {
                    assertTrue(
                            sink.getDispatchedHintCount() >= 1
                                    && sink.getDispatchedHintCount() <= 3);
                }
                if (code == AdpfWorkloadHintSink.RESULT_NOT_SUPPORTED
                        || code == AdpfWorkloadHintSink.RESULT_PIPE) {
                    assertFalse(sink.isActive());
                }
            } else {
                assertEquals(0, sink.getDispatchedHintCount());
            }

            listView.setWorkloadHintSink(null);
            assertNull(listView.getWorkloadHintSink());

            sink.close();
            sink.close();
            assertFalse(sink.isActive());

            final int dispatchedAfterClose = sink.getDispatchedHintCount();
            sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.TOUCH_DOWN);
            assertEquals(dispatchedAfterClose, sink.getDispatchedHintCount());
            reportSink("cpu", sink);
        }
    }

    private static final class Api36GpuProbe implements Runnable {
        private final Context mContext;

        Api36GpuProbe(final Context context) {
            mContext = context;
        }

        @Override
        public void run() {
            final AdpfWorkloadHintSink sink = AdpfWorkloadHintSink.create();
            final ListView<?> listView = new ListView<>(mContext);
            assertFalse(listView.isGpuWorkloadHintsEnabled());
            listView.setGpuWorkloadHintsEnabled(true);
            assertTrue(listView.isGpuWorkloadHintsEnabled());
            listView.setWorkloadHintSink(sink);

            final boolean active = sink.isActive();
            sink.notifyGpuWorkloadIncrease(true, 16_000_000L);
            if (active) {
                assertEquals(1, sink.getGpuDispatchedHintCount());
            } else {
                assertEquals(0, sink.getGpuDispatchedHintCount());
            }

            listView.setWorkloadHintSink(null);
            sink.close();
            final int afterClose = sink.getGpuDispatchedHintCount();
            sink.notifyGpuWorkloadIncrease(true, 16_000_000L);
            assertEquals(afterClose, sink.getGpuDispatchedHintCount());
            reportSink("gpu", sink);
        }
    }
}
