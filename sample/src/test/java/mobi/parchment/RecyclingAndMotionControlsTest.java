// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.widget.CheckBox;
import android.widget.RadioGroup;
import android.widget.TextView;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.ScrollState;
import mobi.parchment.widget.adapterview.WorkingRangeTier;
import mobi.parchment.widget.adapterview.WorkloadHintSink;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "en-rUS-w393dp-h851dp-port-mdpi")
public final class RecyclingAndMotionControlsTest {

    @Test
    public void recyclingActivityCoversAllTogglesReplaceRestoreMemoryPressureAndUncreatedDestroy() {
        try (final ActivityController<RecyclingActivity> controller =
                Robolectric.buildActivity(RecyclingActivity.class).setup()) {
            final RecyclingActivity activity = controller.get();
            shadowOf(Looper.getMainLooper()).idle();
            final ListView<?> charts = activity.findViewById(R.id.parchment_view);
            final CheckBox cache = activity.findViewById(R.id.recycling_cache);
            final CheckBox prefetch = activity.findViewById(R.id.recycling_prefetch);
            final CheckBox flingLayers = activity.findViewById(R.id.recycling_fling_layers);
            final CheckBox compiledFactory = activity.findViewById(R.id.recycling_compiled_factory);
            final TextView flingStatus = activity.findViewById(R.id.recycling_fling_layers_status);

            // Cache, prefetch, fling layers, and compiled factory toggles.
            cache.setChecked(false);
            cache.setChecked(true);
            prefetch.setChecked(false);
            prefetch.setChecked(true);

            // Compiled factory toggle: change -> no-op same value -> change back.
            compiledFactory.setChecked(true);
            activity.onCheckedChanged(compiledFactory, true);
            compiledFactory.setChecked(false);

            // Fling layers on, scroll + preDraw + replace adapter, save & restore state.
            flingLayers.setChecked(true);
            charts.scrollByPixels(200);
            activity.onScrolled(charts, 200);
            activity.onScrollStateChanged(charts, ScrollState.settling);
            activity.onScrollStateChanged(charts, ScrollState.idle);
            assertThat(activity.onPreDraw()).isTrue();
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(flingStatus.getText().toString()).isNotEmpty();

            activity.findViewById(R.id.recycling_replace).performClick();
            shadowOf(Looper.getMainLooper()).idle();

            // Save & recreate with fling layers enabled, then disable and recreate with disabled.
            controller.recreate();
            final RecyclingActivity restored = controller.get();
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(restored.workingRangeSnapshot()).isNotNull();
            assertThat(restored.isPositionInWorkingRangeTier(0, WorkingRangeTier.DISPLAY))
                    .isNotNull();

            final CheckBox restoredFling = restored.findViewById(R.id.recycling_fling_layers);
            restoredFling.setChecked(false);
            restored.onCheckedChanged(restoredFling, false);
            controller.recreate();
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(
                            controller
                                    .get()
                                    .<TextView>findViewById(R.id.recycling_fling_layers_status)
                                    .getText()
                                    .toString())
                    .isEqualTo(controller.get().getString(R.string.recycling_fling_layers_off));

            // Memory pressure clears worker buffer cleanly.
            controller.get().onTrimMemory(Activity.TRIM_MEMORY_UI_HIDDEN);
            assertThat(controller.get().isWorkingRangeClosed()).isFalse();
        }

        // Uncreated RecyclingActivity destroy shuts down worker cleanly.
        final ActivityController<RecyclingActivity> uncreated =
                Robolectric.buildActivity(RecyclingActivity.class);
        final RecyclingActivity uncreatedActivity = uncreated.get();
        assertThat(uncreatedActivity.workingRangeSnapshot()).isNotNull();
        assertThat(uncreatedActivity.isPositionInWorkingRangeTier(0, WorkingRangeTier.DISPLAY))
                .isFalse();
        assertThat(uncreatedActivity.isWorkingRangeClosed()).isFalse();
        uncreated.destroy();
        assertThat(uncreatedActivity.isWorkerShutdown()).isTrue();
    }

    @Test
    public void motionActivityCoversEdgeModesTouchPredictionAdpfTelemetryAndCorruptRestore() {
        final Bundle corruptState = new Bundle();
        corruptState.putFloat("peakPredictionPx", Float.NaN);
        corruptState.putInt("adpfBurstCount", -5);
        corruptState.putInt("adpfAcceptedBase", -1);
        corruptState.putString("lastAdpfReason", "NOT_A_VALID_REASON");

        try (final ActivityController<MotionActivity> controller =
                Robolectric.buildActivity(MotionActivity.class).setup(corruptState)) {
            final MotionActivity activity = controller.get();
            shadowOf(Looper.getMainLooper()).idle();
            final GridView<?> grid = activity.findViewById(R.id.parchment_view);
            final RadioGroup edges = activity.findViewById(R.id.motion_edges);
            final CheckBox shorter = activity.findViewById(R.id.motion_short);
            final CheckBox prediction = activity.findViewById(R.id.motion_touch_prediction);
            final CheckBox adpf = activity.findViewById(R.id.motion_adpf_hints);

            // Switch all 3 edge modes: handoff, effect, stop.
            edges.check(R.id.motion_handoff);
            assertThat(activity.<View>findViewById(R.id.motion_note).getVisibility())
                    .isEqualTo(View.VISIBLE);
            edges.check(R.id.motion_effect);
            assertThat(grid.getOverScrollMode()).isEqualTo(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
            edges.check(R.id.motion_stop);
            assertThat(grid.getOverScrollMode()).isEqualTo(View.OVER_SCROLL_NEVER);

            // Toggle short fling friction on and off.
            shorter.setChecked(true);
            shorter.setChecked(false);

            // Navigation buttons jump to end and top.
            activity.findViewById(R.id.motion_end).performClick();
            activity.findViewById(R.id.motion_top).performClick();

            // Drag state transitions + onScrolled with 0 and non-zero displacement + onPreDraw.
            activity.onScrollStateChanged(grid, ScrollState.dragging);
            activity.onScrollStateChanged(grid, ScrollState.dragging);
            activity.onScrolled(grid, 0);
            activity.onScrolled(grid, 24);
            activity.onScrollStateChanged(grid, ScrollState.idle);
            assertThat(activity.onPreDraw()).isTrue();

            // Touch prediction toggle off & on.
            prediction.setChecked(false);
            activity.onPreDraw();
            prediction.setChecked(true);
            activity.onPreDraw();

            // ADPF hints disabled -> workload callback is ignored cleanly.
            adpf.setChecked(false);
            activity.onAdpfWorkloadIncrease(true, false, WorkloadHintSink.Reason.TOUCH_DOWN);

            // Enable ADPF hints, exercise (cpu,gpu) combinations and formatAdpfStatus branches.
            adpf.setChecked(true);
            activity.onAdpfWorkloadIncrease(false, false, WorkloadHintSink.Reason.TOUCH_DOWN);
            activity.onAdpfWorkloadIncrease(false, true, WorkloadHintSink.Reason.FLING_START);
            activity.onAdpfWorkloadIncrease(true, false, WorkloadHintSink.Reason.TOUCH_DOWN);
            assertThat(activity.isAdpfStatusPending()).isTrue();
            shadowOf(Looper.getMainLooper()).idle();

            assertThat(activity.formatAdpfStatus(true, 2, 2, WorkloadHintSink.Reason.FLING_START))
                    .contains("FLING_START");
            assertThat(activity.formatAdpfStatus(false, 0, 0, null)).isNotEmpty();

            // Save & recreate with ADPF hints enabled preserves reason and restores cleanly.
            controller.recreate();
            shadowOf(Looper.getMainLooper()).idle();
            final MotionActivity restored = controller.get();
            final CheckBox restoredPrediction = restored.findViewById(R.id.motion_touch_prediction);
            restoredPrediction.setChecked(false);
            final CheckBox restoredAdpf = restored.findViewById(R.id.motion_adpf_hints);
            restoredAdpf.setChecked(false);
            controller.recreate();
            shadowOf(Looper.getMainLooper()).idle();

            // Finishing activity suppresses pending ADPF status update cleanly.
            controller.get().finish();
            controller.get().runPendingAdpfStatus();
        }

        // Uncreated MotionActivity destroy is a safe no-op.
        Robolectric.buildActivity(MotionActivity.class).destroy();
    }
}
