// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.haptics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import android.app.Activity;
import android.content.Context;
import android.view.HapticFeedbackConstants;
import android.view.View;
import java.util.ArrayList;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "mdpi")
public final class HapticDetentControllerTest {

    private Activity mActivity;

    @Before
    public void setUp() {
        mActivity = Robolectric.buildActivity(Activity.class).setup().get();
    }

    @Test
    public void hapticDetentConfigValidationAndDefaults() {
        final HapticDetentConfig defaults = HapticDetentConfig.defaults();
        assertThat(defaults.isEnabled()).isTrue();
        assertThat(defaults.getMinIntervalMs()).isEqualTo(28L);
        assertThat(defaults.getMaxVelocityPxPerSec()).isEqualTo(4500f);
        assertThat(defaults.isSnapTickEnabled()).isTrue();
        assertThat(defaults.isScrubTickEnabled()).isTrue();
        assertThat(defaults.isGestureDetentsEnabled()).isTrue();

        final HapticDetentConfig disabled = HapticDetentConfig.disabled();
        assertThat(disabled.isEnabled()).isFalse();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> new HapticDetentConfig.Builder().setMinIntervalMs(-1L));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new HapticDetentConfig.Builder().setMaxVelocityPxPerSec(-0.1f));
        assertThatIllegalArgumentException()
                .isThrownBy(
                        () -> new HapticDetentConfig.Builder().setMaxVelocityPxPerSec(Float.NaN));
        assertThatIllegalArgumentException()
                .isThrownBy(() ->
                        new HapticDetentConfig.Builder()
                                .setMaxVelocityPxPerSec(Float.POSITIVE_INFINITY));
    }

    @Test
    public void hapticDetentControllerEnforcesVelocityCooldownCategoriesAndApiTiers() {
        final long[] nowMs = {1000L};
        final HapticDetentController.Clock clock = () -> nowMs[0];
        final RecordingView host = new RecordingView(mActivity);

        final HapticDetentConfig config =
                new HapticDetentConfig.Builder()
                        .setMinIntervalMs(30L)
                        .setMaxVelocityPxPerSec(2000f)
                        .build();
        final HapticDetentController controller = new HapticDetentController(config, clock, 34);

        // High-speed fling suppresses SNAP_TICK and SCRUB_TICK.
        assertThat(controller.trigger(host, HapticDetentType.SNAP_TICK, 2500f)).isFalse();
        assertThat(controller.trigger(host, HapticDetentType.SCRUB_TICK, -2500f)).isFalse();
        assertThat(controller.trigger(host, HapticDetentType.SNAP_TICK, Float.NaN)).isFalse();
        assertThat(host.mConstants).isEmpty();

        // Within velocity limit fires and records cooldown timestamp.
        assertThat(controller.trigger(host, HapticDetentType.SNAP_TICK, 1500f)).isTrue();
        assertThat(host.mConstants).containsExactly(HapticFeedbackConstants.SEGMENT_TICK);

        // Cooldown blocks trigger at +29ms, allows at +30ms.
        nowMs[0] = 1029L;
        assertThat(controller.trigger(host, HapticDetentType.SCRUB_TICK, 500f)).isFalse();
        nowMs[0] = 1030L;
        assertThat(controller.trigger(host, HapticDetentType.SCRUB_TICK, 500f)).isTrue();
        assertThat(host.mConstants)
                .containsExactly(
                        HapticFeedbackConstants.SEGMENT_TICK,
                        HapticFeedbackConstants.SEGMENT_FREQUENT_TICK);

        // reset() clears cooldown immediately.
        controller.reset();
        assertThat(controller.trigger(host, HapticDetentType.DRAG_START, 9999f)).isTrue();
        assertThat(host.mConstants.get(host.mConstants.size() - 1))
                .isEqualTo(HapticFeedbackConstants.GESTURE_START);

        // Category toggles gate independently.
        final HapticDetentConfig noSnap =
                new HapticDetentConfig.Builder()
                        .setMinIntervalMs(0L)
                        .setSnapTickEnabled(false)
                        .setScrubTickEnabled(true)
                        .setGestureDetentsEnabled(false)
                        .build();
        final HapticDetentController filtered = new HapticDetentController(noSnap, clock, 34);
        assertThat(filtered.trigger(host, HapticDetentType.SNAP_TICK)).isFalse();
        assertThat(filtered.trigger(host, HapticDetentType.CONFIRM)).isFalse();
        assertThat(filtered.trigger(host, HapticDetentType.SCRUB_TICK)).isTrue();

        // Disabled config and null arguments return false.
        final HapticDetentController off =
                new HapticDetentController(HapticDetentConfig.disabled(), clock, 34);
        assertThat(off.trigger(host, HapticDetentType.CONFIRM)).isFalse();
        assertThat(controller.trigger(null, HapticDetentType.CONFIRM)).isFalse();
        assertThat(controller.trigger(host, null)).isFalse();

        // Verify API 34+, API 30-33, and API 21-29 mapping tiers.
        assertThat(HapticDetentController.resolveFeedbackConstant(HapticDetentType.SNAP_TICK, 34))
                .isEqualTo(HapticFeedbackConstants.SEGMENT_TICK);
        assertThat(HapticDetentController.resolveFeedbackConstant(HapticDetentType.SCRUB_TICK, 34))
                .isEqualTo(HapticFeedbackConstants.SEGMENT_FREQUENT_TICK);
        assertThat(
                        HapticDetentController.resolveFeedbackConstant(
                                HapticDetentType.SWIPE_THRESHOLD, 34))
                .isEqualTo(HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE);
        assertThat(HapticDetentController.resolveFeedbackConstant(HapticDetentType.CONFIRM, 34))
                .isEqualTo(HapticFeedbackConstants.CONFIRM);
        assertThat(HapticDetentController.resolveFeedbackConstant(HapticDetentType.REJECT, 34))
                .isEqualTo(HapticFeedbackConstants.REJECT);

        assertThat(HapticDetentController.resolveFeedbackConstant(HapticDetentType.SNAP_TICK, 30))
                .isEqualTo(HapticFeedbackConstants.CLOCK_TICK);
        assertThat(HapticDetentController.resolveFeedbackConstant(HapticDetentType.DRAG_START, 30))
                .isEqualTo(HapticFeedbackConstants.GESTURE_START);
        assertThat(
                        HapticDetentController.resolveFeedbackConstant(
                                HapticDetentType.SWIPE_THRESHOLD, 30))
                .isEqualTo(HapticFeedbackConstants.GESTURE_START);
        assertThat(HapticDetentController.resolveFeedbackConstant(HapticDetentType.CONFIRM, 30))
                .isEqualTo(HapticFeedbackConstants.CONFIRM);
        assertThat(HapticDetentController.resolveFeedbackConstant(HapticDetentType.REJECT, 30))
                .isEqualTo(HapticFeedbackConstants.REJECT);

        assertThat(HapticDetentController.resolveFeedbackConstant(HapticDetentType.SNAP_TICK, 21))
                .isEqualTo(HapticFeedbackConstants.CLOCK_TICK);
        assertThat(HapticDetentController.resolveFeedbackConstant(HapticDetentType.DRAG_START, 21))
                .isEqualTo(HapticFeedbackConstants.LONG_PRESS);
        assertThat(
                        HapticDetentController.resolveFeedbackConstant(
                                HapticDetentType.SWIPE_THRESHOLD, 21))
                .isEqualTo(HapticFeedbackConstants.VIRTUAL_KEY);
        assertThat(HapticDetentController.resolveFeedbackConstant(HapticDetentType.CONFIRM, 21))
                .isEqualTo(HapticFeedbackConstants.VIRTUAL_KEY);
        assertThat(HapticDetentController.resolveFeedbackConstant(HapticDetentType.REJECT, 21))
                .isEqualTo(HapticFeedbackConstants.VIRTUAL_KEY);
    }

    @Test
    public void hapticDetentControllerRespectsActualPerformHapticFeedbackReturnValue() {
        final long[] now = {1000L};
        final HapticDetentConfig config =
                new HapticDetentConfig.Builder().setMinIntervalMs(100L).build();
        final HapticDetentController controller = new HapticDetentController(config, () -> now[0]);

        final RejectingHapticView tvHost = new RejectingHapticView(mActivity);
        tvHost.mAccept = false;
        assertThat(controller.trigger(tvHost, HapticDetentType.CONFIRM, 0f)).isFalse();
        assertThat(tvHost.mCalls).isEqualTo(1);

        // Cooldown was NOT consumed when host rejected haptics!
        now[0] = 1010L;
        tvHost.mAccept = true;
        assertThat(controller.trigger(tvHost, HapticDetentType.CONFIRM, 0f)).isTrue();
        assertThat(tvHost.mCalls).isEqualTo(2);

        // Now cooldown IS active.
        now[0] = 1050L;
        assertThat(controller.trigger(tvHost, HapticDetentType.CONFIRM, 0f)).isFalse();
        assertThat(tvHost.mCalls).isEqualTo(2);
    }

    private static final class RecordingView extends View {
        final List<Integer> mConstants = new ArrayList<>();

        RecordingView(final Context context) {
            super(context);
        }

        @Override
        public boolean performHapticFeedback(final int feedbackConstant) {
            mConstants.add(feedbackConstant);
            return true;
        }
    }

    private static final class RejectingHapticView extends View {
        boolean mAccept;
        int mCalls;

        RejectingHapticView(final Context context) {
            super(context);
        }

        @Override
        public boolean performHapticFeedback(final int feedbackConstant) {
            mCalls++;
            return mAccept;
        }
    }
}
