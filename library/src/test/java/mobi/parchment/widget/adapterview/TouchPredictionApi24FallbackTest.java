// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.os.Build;
import android.view.MotionEvent;
import mobi.parchment.widget.adapterview.SharedTestAdapters.FixedRows;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 24, qualifiers = "mdpi")
public final class TouchPredictionApi24FallbackTest extends TouchPredictionTestSupport {

    @Test
    public void api24Fallback_usesMillisecondTimestampsAndSynthesizesPresentationTime() {
        assertThat(Build.VERSION.SDK_INT).isEqualTo(24);

        final ProbeListView list = ProbeListView.create(mActivity, true, false);
        list.setAdapter(new FixedRows(30, VIEWPORT, CELL_SIZE));
        list.setTouchPredictionEnabled(true);
        mount(list, VIEWPORT, VIEWPORT);

        // On API 24, LegacyFrameCallbackAdapter delivers presentationTimeNanos == frameTimeNanos;
        // AbstractAdapterView must synthesize targetPresentationNanos = frameTimeNanos +
        // frameIntervalNanos cleanly without touching API 34+ classes.
        driveFastDragAndDispatchVsync(list, true, -1, 0L);
        assertThat(list.getVisualDragPredictionOffsetPx()).isNegative();
        assertThat(
                        host(list)
                                .mTouchCoordinator
                                .touchPredictionControllerForTest()
                                .isStylusPredictorInstantiated())
                .isFalse();

        // Stylus touch on API 24 safely falls back to Kalman prediction without instantiating API
        // 34 MotionPredictor.
        final TouchPredictionController stylus24 = new TouchPredictionController(mActivity);
        final ScrollTrajectoryPredictor pred24 = new ScrollTrajectoryPredictor(16);
        long tMs = 4_000L;
        float y = 400f;
        final MotionEvent down =
                obtainTypedPointer(
                        tMs, tMs, MotionEvent.ACTION_DOWN, 100f, y, MotionEvent.TOOL_TYPE_STYLUS);
        try {
            stylus24.recordMotionEvent(down, true, pred24);
        } finally {
            down.recycle();
        }
        for (int i = 0; i < 6; i++) {
            tMs += PACKET_240HZ_MS;
            y -= 6f;
            final MotionEvent move =
                    obtainTypedPointer(
                            4_000L,
                            tMs,
                            MotionEvent.ACTION_MOVE,
                            100f,
                            y,
                            MotionEvent.TOOL_TYPE_STYLUS);
            try {
                stylus24.recordMotionEvent(move, true, pred24);
            } finally {
                move.recycle();
            }
        }
        assertThat(stylus24.isStylusPredictorInstantiated()).isFalse();
        assertThat(
                        stylus24.computePredictionOffset(
                                stylus24.lastSampleTimeNanos(),
                                stylus24.lastSampleTimeNanos() + 10_000_000L,
                                FRAME_60HZ_NANOS,
                                1.0f,
                                pred24,
                                500,
                                pred24.confirmedDirection()))
                .isNegative();
    }
}
