// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.HashMap;
import java.util.Map;
import org.junit.Test;

public final class ThermalPolicyMachineTest {
    private static final long ONE_SECOND = ThermalPolicyMachine.STATUS_POLL_INTERVAL_NANOS;
    private static final long TEN_SECONDS = ThermalPolicyMachine.HEADROOM_POLL_INTERVAL_NANOS;

    @Test
    public void threeTierLadderHysteresisAndPollRateLimitsWorkPureJvm() {
        final ThermalPolicyMachine machine = new ThermalPolicyMachine();
        long t = -50_000_000_000L;

        assertThat(machine.shouldPollHeadroom(t)).isTrue();
        assertThat(machine.shouldPollStatus(t)).isTrue();
        machine.recordHeadroomPoll(t, 0.50f);
        machine.recordStatusPoll(t, ThermalPolicyMachine.STATUS_NONE);
        assertThat(machine.evaluateTier()).isEqualTo(ThermalPolicyMachine.TIER_NOMINAL);

        // Within rate-limit window: neither signal polls.
        assertThat(machine.shouldPollHeadroom(t + ONE_SECOND)).isFalse();
        assertThat(machine.shouldPollStatus(t + ONE_SECOND - 1L)).isFalse();
        assertThat(machine.shouldPollStatus(t + ONE_SECOND)).isTrue();

        // Escalate NOMINAL -> MODERATE at 0.70, stay MODERATE at 0.66 (hysteresis).
        t += TEN_SECONDS;
        assertThat(machine.shouldPollHeadroom(t)).isTrue();
        machine.recordHeadroomPoll(t, 0.70f);
        assertThat(machine.evaluateTier()).isEqualTo(ThermalPolicyMachine.TIER_MODERATE);

        t += TEN_SECONDS;
        machine.recordHeadroomPoll(t, 0.66f);
        assertThat(machine.evaluateTier()).isEqualTo(ThermalPolicyMachine.TIER_MODERATE);

        // Escalate MODERATE -> SEVERE at 0.85, stay SEVERE at 0.81, de-escalate at 0.80 ->
        // MODERATE.
        t += TEN_SECONDS;
        machine.recordHeadroomPoll(t, 0.85f);
        assertThat(machine.evaluateTier()).isEqualTo(ThermalPolicyMachine.TIER_SEVERE);

        t += TEN_SECONDS;
        machine.recordHeadroomPoll(t, 0.81f);
        assertThat(machine.evaluateTier()).isEqualTo(ThermalPolicyMachine.TIER_SEVERE);

        t += TEN_SECONDS;
        machine.recordHeadroomPoll(t, 0.80f);
        assertThat(machine.evaluateTier()).isEqualTo(ThermalPolicyMachine.TIER_MODERATE);

        // De-escalate MODERATE -> NOMINAL at 0.65.
        t += TEN_SECONDS;
        machine.recordHeadroomPoll(t, 0.65f);
        assertThat(machine.evaluateTier()).isEqualTo(ThermalPolicyMachine.TIER_NOMINAL);
    }

    @Test
    public void monotonicSessionTokenRejectsStaleAsyncPushesAndDetachResetsState() {
        final ThermalPolicyMachine machine = new ThermalPolicyMachine();

        final long session1 = machine.beginAttach();
        machine.setListenersActive(true, true);
        assertThat(machine.isAttached()).isTrue();
        assertThat(machine.sessionToken()).isEqualTo(session1);

        // Active session push escalates to SEVERE and suppresses subsequent headroom polling.
        assertThat(machine.onHeadroomPush(session1, 0.92f, null)).isTrue();
        assertThat(machine.tier()).isEqualTo(ThermalPolicyMachine.TIER_SEVERE);
        assertThat(machine.shouldPollHeadroom(TEN_SECONDS)).isFalse();

        // Detach advances token and resets listener + poll gates so re-attach polls fresh.
        assertThat(machine.detach()).isTrue();
        assertThat(machine.detach()).isFalse();
        assertThat(machine.isAttached()).isFalse();
        assertThat(machine.sessionToken()).isGreaterThan(session1);
        assertThat(machine.shouldPollHeadroom(0L)).isTrue();
        assertThat(machine.shouldPollStatus(0L)).isTrue();

        // Late push from detached session1 MUST be ignored (even after fresh nominal poll).
        machine.recordHeadroomPoll(TEN_SECONDS, 0.40f);
        machine.recordStatusPoll(TEN_SECONDS, ThermalPolicyMachine.STATUS_NONE);
        assertThat(machine.evaluateTier()).isEqualTo(ThermalPolicyMachine.TIER_NOMINAL);
        assertThat(machine.onHeadroomPush(session1, 0.99f, null)).isFalse();
        assertThat(machine.onStatusPush(session1, ThermalPolicyMachine.STATUS_SEVERE)).isFalse();
        assertThat(machine.tier()).isEqualTo(ThermalPolicyMachine.TIER_NOMINAL);

        // Re-attach allocates a strictly greater session2; session1 pushes still ignored.
        final long session2 = machine.beginAttach();
        machine.setListenersActive(true, true);
        assertThat(session2).isGreaterThan(session1);
        assertThat(machine.onStatusPush(session1, ThermalPolicyMachine.STATUS_SEVERE)).isFalse();
        assertThat(machine.tier()).isEqualTo(ThermalPolicyMachine.TIER_NOMINAL);

        // Session2 push applies cleanly.
        assertThat(machine.onStatusPush(session2, ThermalPolicyMachine.STATUS_MODERATE)).isTrue();
        assertThat(machine.tier()).isEqualTo(ThermalPolicyMachine.TIER_MODERATE);
    }

    @Test
    public void thresholdClampingPrefetchAndFrameRateCapsWorkPureJvm() {
        final ThermalPolicyMachine machine = new ThermalPolicyMachine();
        final Map<Integer, Float> map = new HashMap<>();
        map.put(ThermalPolicyMachine.STATUS_MODERATE, 0.20f);
        map.put(ThermalPolicyMachine.STATUS_SEVERE, 0.30f);
        machine.applyThresholds(map);
        assertThat(machine.moderateThreshold()).isEqualTo(0.50f);
        assertThat(machine.severeThreshold()).isCloseTo(0.55f, within(1e-5f));

        assertThat(ThermalPolicyMachine.clampPrefetchCount(ThermalPolicyMachine.TIER_NOMINAL, 4))
                .isEqualTo(4);
        assertThat(ThermalPolicyMachine.clampPrefetchCount(ThermalPolicyMachine.TIER_MODERATE, 4))
                .isEqualTo(1);
        assertThat(ThermalPolicyMachine.clampPrefetchCount(ThermalPolicyMachine.TIER_SEVERE, 4))
                .isZero();

        assertThat(
                        ThermalPolicyMachine.maxFrameRateHz(
                                ThermalPolicyMachine.TIER_MODERATE, 80f, 120f))
                .isEqualTo(80f);
        assertThat(
                        ThermalPolicyMachine.maxFrameRateHz(
                                ThermalPolicyMachine.TIER_MODERATE, 80f, 50f))
                .isEqualTo(50f);
        assertThat(ThermalPolicyMachine.maxFrameRateHz(ThermalPolicyMachine.TIER_SEVERE, 80f, 24f))
                .isEqualTo(24f);
        assertThat(
                        ThermalPolicyMachine.forceReducedParallaxMotion(
                                ThermalPolicyMachine.TIER_SEVERE))
                .isTrue();
        assertThat(
                        ThermalPolicyMachine.forceReducedParallaxMotion(
                                ThermalPolicyMachine.TIER_MODERATE))
                .isFalse();
    }
}
