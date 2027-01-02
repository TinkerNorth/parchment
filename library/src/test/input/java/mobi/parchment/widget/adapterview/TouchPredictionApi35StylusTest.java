// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import android.os.Build;
import android.view.MotionEvent;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "mdpi")
public final class TouchPredictionApi35StylusTest extends TouchPredictionTestSupport {

    @Test
    public void api35StylusMotionPredictorAndNanosecondTimestamps_delegateRecycleAndClamp() {
        assertThat(Build.VERSION.SDK_INT).isEqualTo(35);

        // 1. Finger events must NEVER lazily instantiate MotionPredictor.
        final TouchPredictionController fingerOnly = new TouchPredictionController(mActivity);
        final ScrollTrajectoryPredictor fingerPred = new ScrollTrajectoryPredictor(16);
        final MotionEvent fingerDown =
                obtainTypedPointer(
                        1_000L,
                        1_000L,
                        MotionEvent.ACTION_DOWN,
                        100f,
                        300f,
                        MotionEvent.TOOL_TYPE_FINGER);
        try {
            fingerOnly.recordMotionEvent(fingerDown, true, fingerPred);
        } finally {
            fingerDown.recycle();
        }
        assertThat(fingerOnly.isStylusPredictorInstantiated()).isFalse();

        // 2. Real API 35 stylus event lazily instantiates Api34StylusPredictor without crashing
        // and uses getHistoricalEventTimeNanos / getEventTimeNanos.
        final TouchPredictionController realStylus = new TouchPredictionController(mActivity);
        final ScrollTrajectoryPredictor realPred = new ScrollTrajectoryPredictor(16);
        long tMs = 2_000L;
        final MotionEvent stylusDown =
                obtainTypedPointer(
                        tMs,
                        tMs,
                        MotionEvent.ACTION_DOWN,
                        100f,
                        300f,
                        MotionEvent.TOOL_TYPE_STYLUS);
        try {
            realStylus.recordMotionEvent(stylusDown, true, realPred);
        } finally {
            stylusDown.recycle();
        }
        assertThat(realStylus.lastToolType()).isEqualTo(MotionEvent.TOOL_TYPE_STYLUS);
        assertThat(realStylus.isStylusPredictorInstantiated()).isTrue();

        final MotionEvent stylusMove =
                obtainTypedPointer(
                        tMs,
                        tMs + 4L,
                        MotionEvent.ACTION_MOVE,
                        100f,
                        294f,
                        MotionEvent.TOOL_TYPE_STYLUS);
        stylusMove.addBatch(tMs + 8L, 100f, 288f, 1f, 1f, 0);
        stylusMove.addBatch(tMs + 12L, 100f, 282f, 1f, 1f, 0);
        try {
            realStylus.recordMotionEvent(stylusMove, true, realPred);
        } finally {
            stylusMove.recycle();
        }
        assertThat(realStylus.lastSampleTimeNanos()).isEqualTo((tMs + 12L) * 1_000_000L);
        assertThat(
                        realStylus.computePredictionOffset(
                                realStylus.lastSampleTimeNanos(),
                                realStylus.lastSampleTimeNanos() + 10_000_000L,
                                FRAME_60HZ_NANOS,
                                1.0f,
                                realPred,
                                500,
                                realPred.confirmedDirection()))
                .isNegative();

        // 3. Test-injected StylusPredictorBridge verifies record(), clamped targetTimeNanos,
        // headroom clamping, deceleration/reversal zeroing, and ALWAYS recycling MotionEvent in
        // finally.
        final TouchPredictionController wiredStylus = new TouchPredictionController(mActivity);
        final ScrollTrajectoryPredictor wiredPred = new ScrollTrajectoryPredictor(16);
        final RecordingStylusBridge bridge = new RecordingStylusBridge();
        wiredStylus.setStylusPredictorForTest(bridge);

        tMs = 3_000L;
        float y = 400f;
        final MotionEvent sDown =
                obtainTypedPointer(
                        tMs, tMs, MotionEvent.ACTION_DOWN, 100f, y, MotionEvent.TOOL_TYPE_STYLUS);
        try {
            wiredStylus.recordMotionEvent(sDown, true, wiredPred);
        } finally {
            sDown.recycle();
        }
        for (int i = 0; i < 6; i++) {
            tMs += PACKET_240HZ_MS;
            y -= 6f; // -1500 px/s
            final MotionEvent sMove =
                    obtainTypedPointer(
                            3_000L,
                            tMs,
                            MotionEvent.ACTION_MOVE,
                            100f,
                            y,
                            MotionEvent.TOOL_TYPE_STYLUS);
            try {
                wiredStylus.recordMotionEvent(sMove, true, wiredPred);
            } finally {
                sMove.recycle();
            }
        }
        assertThat(bridge.mRecordCount).isEqualTo(7);

        // Request 30 ms horizon at 60 Hz -> predict() must receive clamped <= 12 ms target!
        bridge.mNextPredictedY = y - 14f;
        final float predicted =
                wiredStylus.computePredictionOffset(
                        wiredStylus.lastSampleTimeNanos(),
                        wiredStylus.lastSampleTimeNanos() + 30_000_000L,
                        FRAME_60HZ_NANOS,
                        1.0f,
                        wiredPred,
                        500,
                        wiredPred.confirmedDirection());
        assertThat(bridge.mLastPredictTimeNanos)
                .isEqualTo(wiredStylus.lastSampleTimeNanos() + 12_000_000L);
        assertThat(predicted).isCloseTo(-14f, within(1e-3f));
        assertThat(bridge.mLastReturnedEvent).isNotNull();
        assertThat(isMotionEventRecycled(bridge.mLastReturnedEvent)).isTrue();

        // Headroom clamp (5 px) clamps stylus output and still recycles predicted MotionEvent.
        bridge.mNextPredictedY = y - 20f;
        final float headroomClamped =
                wiredStylus.computePredictionOffset(
                        wiredStylus.lastSampleTimeNanos(),
                        wiredStylus.lastSampleTimeNanos() + 10_000_000L,
                        FRAME_60HZ_NANOS,
                        1.0f,
                        wiredPred,
                        5,
                        wiredPred.confirmedDirection());
        assertThat(headroomClamped).isEqualTo(-5f);
        assertThat(isMotionEventRecycled(bridge.mLastReturnedEvent)).isTrue();

        // Opposite-sign stylus prediction is rejected (0f) and still recycles MotionEvent!
        bridge.mNextPredictedY = y + 10f;
        final float rejectedOpposite =
                wiredStylus.computePredictionOffset(
                        wiredStylus.lastSampleTimeNanos(),
                        wiredStylus.lastSampleTimeNanos() + 10_000_000L,
                        FRAME_60HZ_NANOS,
                        1.0f,
                        wiredPred,
                        500,
                        wiredPred.confirmedDirection());
        assertThat(rejectedOpposite).isZero();
        assertThat(isMotionEventRecycled(bridge.mLastReturnedEvent)).isTrue();

        // Decelerating stylus drag applies braking (< 2 dp snap to 0f) and recycles MotionEvent!
        wiredStylus.reset();
        wiredPred.reset();
        tMs = 5_000L;
        y = 600f;
        final MotionEvent dDown =
                obtainTypedPointer(
                        tMs, tMs, MotionEvent.ACTION_DOWN, 100f, y, MotionEvent.TOOL_TYPE_STYLUS);
        try {
            wiredStylus.recordMotionEvent(dDown, true, wiredPred);
        } finally {
            dDown.recycle();
        }
        final float[] stylusDecel = {
            -9f, -8.5f, -7.5f, -6.5f, -5.5f, -4.5f, -3.5f, -2.5f, -1.8f, -1.2f, -0.8f, -0.5f, -0.3f,
            -0.2f
        };
        for (final float delta : stylusDecel) {
            tMs += PACKET_240HZ_MS;
            y += delta;
            final MotionEvent dMove =
                    obtainTypedPointer(
                            5_000L,
                            tMs,
                            MotionEvent.ACTION_MOVE,
                            100f,
                            y,
                            MotionEvent.TOOL_TYPE_STYLUS);
            try {
                wiredStylus.recordMotionEvent(dMove, true, wiredPred);
            } finally {
                dMove.recycle();
            }
        }
        bridge.mNextPredictedY = y - 10f;
        final float stylusBraked =
                wiredStylus.computePredictionOffset(
                        wiredStylus.lastSampleTimeNanos(),
                        wiredStylus.lastSampleTimeNanos() + 10_000_000L,
                        FRAME_60HZ_NANOS,
                        1.0f,
                        wiredPred,
                        500,
                        wiredPred.confirmedDirection());
        assertThat(stylusBraked).isZero();
        assertThat(isMotionEventRecycled(bridge.mLastReturnedEvent)).isTrue();
    }
}
