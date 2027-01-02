// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import org.json.JSONException;
import org.json.JSONObject;

final class Phase14AgslCarouselMaskScenario implements Phase14AbBridge.Scenario {
    private static final int ITEM_COUNT = 60;
    private static final int WARMUP_FRAMES = 18;
    private static final int DRAG_FRAMES = 96;
    private static final int MAX_FLING_FRAMES = 200;
    private static final int SETTLE_QUIET_FRAMES = 6;
    private static final float FLING_VELOCITY_PX_PER_SEC = 5400f;

    private final boolean mTreatment;
    private final Phase14AbBridge.ScrollDistanceTracker mScrollTracker =
            new Phase14AbBridge.ScrollDistanceTracker();
    private Phase14CarouselView mCarousel;
    private int mStep;
    private int mMeasuredFrames;
    private int mDragStepPx;
    private boolean mFlingLaunched;
    private int mFlingFrames;
    private int mQuietFrames;
    private boolean mObservedMaskActive;

    Phase14AgslCarouselMaskScenario(final boolean treatment) {
        mTreatment = treatment;
    }

    @Override
    public void mount(
            final Phase14AbBridge.Session session,
            final Phase14AbActivity activity,
            final FrameLayout root) {
        final LayoutInflater inflater = LayoutInflater.from(activity);
        mCarousel = (Phase14CarouselView) inflater.inflate(R.layout.phase14_carousel, root, false);
        mCarousel.setHardwareShaderMaskingEnabled(mTreatment);
        mCarousel.addOnScrollListener(mScrollTracker);
        final float density = activity.getResources().getDisplayMetrics().density;
        final int cardHeightPx =
                activity.getResources().getDimensionPixelSize(R.dimen.phase14_carousel_height);
        final int cardWidthPx =
                activity.getResources().getDimensionPixelSize(R.dimen.phase14_carousel_card_width);
        mDragStepPx = Math.max(12, Math.round(21f * density));
        mCarousel.setAdapter(
                Phase14CarouselCardView.createAdapter(ITEM_COUNT, cardWidthPx, cardHeightPx));
        final FrameLayout.LayoutParams params =
                new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, cardHeightPx, Gravity.CENTER);
        root.addView(mCarousel, params);
    }

    @Override
    public void onFrame(final Phase14AbBridge.Session session, final long frameTimeNanos) {
        if (mCarousel == null || mCarousel.getChildCount() == 0) {
            return;
        }
        if (mStep < WARMUP_FRAMES) {
            if (mStep < WARMUP_FRAMES / 2) {
                mCarousel.scrollByPixels(12);
            } else if (mStep < WARMUP_FRAMES - 2) {
                mCarousel.scrollByPixels(-12);
            } else if (mStep == WARMUP_FRAMES - 2) {
                mCarousel.scrollToPosition(0);
            }
            mStep++;
            return;
        }
        if (!session.isMeasuring()) {
            mObservedMaskActive = mCarousel.isHardwareShaderMaskingActive();
            mScrollTracker.start();
            session.beginMeasurement(frameTimeNanos);
        }
        if (mMeasuredFrames < DRAG_FRAMES) {
            mCarousel.scrollByPixels(mDragStepPx);
            mScrollTracker.consumeFrameDeltaPx();
            mMeasuredFrames++;
            return;
        }
        if (!mFlingLaunched) {
            final float cy = Math.max(1f, mCarousel.getHeight() * 0.5f);
            Phase14InstrumentationInput.launchFling(
                    mCarousel.mController, 640f, cy, 520f, cy, -FLING_VELOCITY_PX_PER_SEC, 0f);
            mFlingLaunched = true;
            return;
        }
        final long delta = mScrollTracker.consumeFrameDeltaPx();
        if (delta == 0L) {
            mQuietFrames++;
        } else {
            mQuietFrames = 0;
        }
        mFlingFrames++;
        if (mQuietFrames >= SETTLE_QUIET_FRAMES || mFlingFrames >= MAX_FLING_FRAMES) {
            mScrollTracker.stop();
            final long distance = mScrollTracker.totalPx();
            final boolean maskActiveEnd = mCarousel.isHardwareShaderMaskingActive();
            final boolean maskActive = mObservedMaskActive && maskActiveEnd;
            final boolean isAndroid =
                    !BenchmarkTelemetry.ENV_HOST_JVM.equals(session.environment());
            final boolean expectedMatch = !isAndroid || (maskActive == mTreatment);
            final boolean valid = expectedMatch && distance > 0L;
            final String detail =
                    valid
                            ? ""
                            : "agslMaskActive="
                                    + maskActive
                                    + " expected="
                                    + mTreatment
                                    + " scrollDistancePx="
                                    + distance;
            final float cornerRadiusPx = mCarousel.getCardCornerRadius();
            final boolean flingSettled = mQuietFrames >= SETTLE_QUIET_FRAMES;
            session.completeMeasurement(
                    frameTimeNanos,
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
                            target.put("agslMaskEnabled", mTreatment);
                            target.put("agslMaskActive", maskActive);
                            target.put("cardCornerRadiusPx", (double) cornerRadiusPx);
                            target.put("flingSettled", flingSettled);
                            target.put("scrollDistancePx", distance);
                        }
                    });
        }
    }
}
