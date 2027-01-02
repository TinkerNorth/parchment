// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.app.Instrumentation;
import android.app.UiAutomation;
import android.os.Build;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import mobi.parchment.adpf.AdpfWorkloadHintSink;
import org.json.JSONException;
import org.json.JSONObject;

final class Phase14AdpfWorkloadHintsScenario implements Phase14AbBridge.Scenario {
    private static final int ITEM_COUNT = 300;
    private static final int CARD_HEIGHT_DP = 112;
    private static final int WARMUP_FRAMES = 12;
    private static final int BURST_COUNT = 5;
    private static final int BURST_SLICE_FRAMES = 6;
    private static final long IDLE_DWELL_MS = 1500L;
    private static final long BURST_SETTLE_MS = 650L;
    private static final int JUMP_DELTA_ITEMS = 35;

    private final boolean mTreatment;
    private final Phase14AbBridge.ScrollDistanceTracker mScrollTracker =
            new Phase14AbBridge.ScrollDistanceTracker();
    private Phase14ControllableListView mListView;
    private AdpfWorkloadHintSink mAdpfSink;
    private int mWarmupFrames;
    private boolean mReadySignaled;
    private Phase14InstrumentationInput.VerticalTouchTrack mTrack;

    Phase14AdpfWorkloadHintsScenario(final boolean treatment) {
        mTreatment = treatment;
    }

    @Override
    public void mount(
            final Phase14AbBridge.Session session,
            final Phase14AbActivity activity,
            final FrameLayout root) {
        final LayoutInflater inflater = LayoutInflater.from(activity);
        mListView =
                (Phase14ControllableListView)
                        inflater.inflate(R.layout.phase14_vertical_list, root, false);
        mListView.setItemViewCacheSize(0);
        mListView.setItemPrefetchEnabled(false);
        mListView.setItemPrefetchCount(0);
        mListView.addOnScrollListener(mScrollTracker);
        if (mTreatment) {
            mAdpfSink = AdpfWorkloadHintSink.create();
            mListView.setWorkloadHintSink(mAdpfSink);
        } else {
            mListView.setWorkloadHintSink(null);
        }
        final DisplayMetrics metrics = activity.getResources().getDisplayMetrics();
        final int cardHeightPx = Math.max(1, Math.round(CARD_HEIGHT_DP * metrics.density));
        final int fallbackWidthPx = Math.max(360, metrics.widthPixels);
        mListView.setAdapter(new HeavyListingAdapter(ITEM_COUNT, cardHeightPx, fallbackWidthPx));
        root.addView(
                mListView,
                new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    @Override
    public void onFrame(final Phase14AbBridge.Session session, final long frameTimeNanos) {
        if (mListView == null || mListView.getChildCount() == 0 || mReadySignaled) {
            return;
        }
        if (!BenchmarkTelemetry.ENV_HOST_JVM.equals(session.environment())
                && !session.activity().hasWindowFocus()) {
            return;
        }
        mWarmupFrames++;
        if (mWarmupFrames >= WARMUP_FRAMES) {
            mTrack =
                    Phase14InstrumentationInput.computeVerticalTouchTrack(
                            session.activity(), mListView, "adpf-workload-hints");
            mReadySignaled = true;
            // Stop the Choreographer callback loop so 1,500 ms dwells are genuinely idle.
            session.stopFrameLoop();
            session.markInputReady();
        }
    }

    @Override
    public void destroy() {
        closeSink();
    }

    void closeSink() {
        if (mListView != null) {
            mListView.setWorkloadHintSink(null);
        }
        if (mAdpfSink != null) {
            mAdpfSink.close();
            mAdpfSink = null;
        }
    }

    static void driveInstrumentation(
            final Instrumentation instrumentation,
            final UiAutomation automation,
            final Phase14AbActivity activity,
            final Phase14AbBridge.Session session)
            throws InterruptedException {
        final Phase14AdpfWorkloadHintsScenario scenario =
                (Phase14AdpfWorkloadHintsScenario) session.scenario();

        final CountDownLatch started = new CountDownLatch(1);
        activity.runOnUiThread(() -> {
            scenario.mScrollTracker.start();
            session.beginMeasurement(System.nanoTime());
            started.countDown();
        });
        if (!started.await(5, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Timed out starting ADPF measurement");
        }

        final long[] burstStarts = new long[BURST_COUNT];
        final long[] burstEnds = new long[BURST_COUNT];

        for (int burst = 0; burst < BURST_COUNT; burst++) {
            // Ensure the collection is fully stopped before starting the 1,500 ms idle dwell.
            instrumentation.runOnMainSync(() -> scenario.mListView.stopScroll());
            SystemClock.sleep(IDLE_DWELL_MS);

            burstStarts[burst] = System.nanoTime();
            if ((burst & 1) == 0) {
                injectTouchAndFastFling(automation, scenario);
            } else {
                instrumentation.runOnMainSync(() -> {
                    final int first = Math.max(0, scenario.mListView.getFirstVisiblePosition());
                    final int target = Math.min(ITEM_COUNT - 10, first + JUMP_DELTA_ITEMS);
                    scenario.mListView.smoothScrollToPosition(target);
                });
            }
            SystemClock.sleep(BURST_SETTLE_MS);
            burstEnds[burst] = System.nanoTime();
        }

        activity.runOnUiThread(() -> {
            scenario.mListView.stopScroll();
            scenario.mScrollTracker.stop();
            final boolean available = AdpfWorkloadHintSink.isAvailable();
            final boolean sessionActive =
                    scenario.mAdpfSink != null && scenario.mAdpfSink.isActive();
            final int dispatched =
                    scenario.mAdpfSink == null ? 0 : scenario.mAdpfSink.getDispatchedHintCount();
            final int accepted =
                    scenario.mAdpfSink == null ? 0 : scenario.mAdpfSink.getAcceptedHintCount();
            final int rateLimited =
                    scenario.mAdpfSink == null ? 0 : scenario.mAdpfSink.getRateLimitedHintCount();
            final int lastResultCode =
                    scenario.mAdpfSink == null
                            ? AdpfWorkloadHintSink.RESULT_UNAVAILABLE
                            : scenario.mAdpfSink.getLastResultCode();
            final long scrollDistance = scenario.mScrollTracker.totalPx();
            final boolean api36Plus =
                    !BenchmarkTelemetry.ENV_HOST_JVM.equals(session.environment())
                            && Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA;
            final boolean adpfOk =
                    !api36Plus
                            || (scenario.mTreatment
                                    ? (available && sessionActive && dispatched >= BURST_COUNT)
                                    : (!sessionActive && dispatched == 0));
            final boolean valid = adpfOk && scrollDistance > 0L;
            final String detail =
                    valid
                            ? ""
                            : "treatment="
                                    + scenario.mTreatment
                                    + " adpfAvailable="
                                    + available
                                    + " adpfSessionActive="
                                    + sessionActive
                                    + " dispatched="
                                    + dispatched
                                    + " scrollDistancePx="
                                    + scrollDistance;

            session.completeMeasurement(
                    System.nanoTime(),
                    new Phase14AbBridge.ScenarioOutcome() {
                        @Override
                        public boolean isValid() {
                            return valid;
                        }

                        @Override
                        public String validationDetail() {
                            return detail;
                        }

                        @Override
                        public void writeMetrics(
                                final JSONObject target, final Phase14FrameCollector collector)
                                throws JSONException {
                            collector.writeBurstSliceMetrics(
                                    target,
                                    burstStarts,
                                    burstEnds,
                                    BURST_COUNT,
                                    BURST_SLICE_FRAMES);
                            target.put("adpfEnabled", scenario.mTreatment);
                            target.put("adpfAvailable", available);
                            target.put("adpfSessionActive", sessionActive);
                            target.put("adpfDispatchedHints", dispatched);
                            target.put("adpfAcceptedHints", accepted);
                            target.put("adpfRateLimitedHints", rateLimited);
                            target.put("adpfLastResultCode", lastResultCode);
                            target.put("burstCycleCount", BURST_COUNT);
                            target.put("scrollDistancePx", scrollDistance);
                        }

                        @Override
                        public void cleanup() {
                            scenario.closeSink();
                        }
                    });
        });
    }

    private static void injectTouchAndFastFling(
            final UiAutomation automation, final Phase14AdpfWorkloadHintsScenario scenario) {
        final float x = scenario.mTrack.mX;
        final float safeSpan = scenario.mTrack.mStartY - scenario.mTrack.mEndY;
        final float slowStep = Math.min(10f, (safeSpan * 0.25f) / 22f);
        final float fastStep = Math.min(60f, (safeSpan * 0.55f) / 6f);
        final long downTime = SystemClock.uptimeMillis();
        long lastEventTime = downTime;
        float y = scenario.mTrack.mStartY;
        Phase14InstrumentationInput.injectTouch(
                automation, downTime, downTime, MotionEvent.ACTION_DOWN, x, y);

        // Drag 220 ms slowly + 60 ms fast (>250 ms cooldown) so BOTH TOUCH_DOWN and FLING_START
        // fire when launching into a >= 1000 dp/s fling.
        for (int step = 0; step < 28; step++) {
            final long targetMs = downTime + (step + 1L) * 10L;
            final long sleepMs = targetMs - SystemClock.uptimeMillis();
            if (sleepMs > 0L) {
                SystemClock.sleep(sleepMs);
            }
            while (SystemClock.uptimeMillis() <= lastEventTime) {
                SystemClock.sleep(1L);
            }
            y = Math.max(scenario.mTrack.mEndY, y - (step < 22 ? slowStep : fastStep));
            lastEventTime = SystemClock.uptimeMillis();
            Phase14InstrumentationInput.injectTouch(
                    automation, downTime, lastEventTime, MotionEvent.ACTION_MOVE, x, y);
        }
        while (SystemClock.uptimeMillis() <= lastEventTime) {
            SystemClock.sleep(1L);
        }
        Phase14InstrumentationInput.injectTouch(
                automation, downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y);
    }

    private static final class HeavyListingAdapter extends BaseAdapter {
        private final int mCount;
        private final int mCardHeightPx;
        private final int mFallbackWidthPx;

        HeavyListingAdapter(final int count, final int cardHeightPx, final int fallbackWidthPx) {
            mCount = count;
            mCardHeightPx = cardHeightPx;
            mFallbackWidthPx = fallbackWidthPx;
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
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final StyledListing view =
                    convertView instanceof StyledListing
                            ? (StyledListing) convertView
                            : new StyledListing(parent.getContext());
            final int width = parent.getWidth() > 0 ? parent.getWidth() : mFallbackWidthPx;
            view.setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, mCardHeightPx));
            view.setBackgroundColor((position & 1) == 0 ? 0xFF1F2A36 : 0xFF283645);
            view.bind(position, position % 7 + 1, width, null);
            return view;
        }
    }
}
