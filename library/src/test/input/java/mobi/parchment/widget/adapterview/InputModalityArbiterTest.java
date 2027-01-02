// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.Test;

public final class InputModalityArbiterTest {

    @Test
    public void twoDeepReentrancyScratchStackPreservesOuterTapeWithZeroAllocation() {
        final InputModalityArbiter arbiter = new InputModalityArbiter();

        final InputModalityArbiter.EffectTape outer =
                arbiter.onJoystickMove(0f, 1f, 0f, 0.85f, 0f, 0f, 0f, 0.8f, 1000L);
        try {
            assertThat(arbiter.reentrancyDepth()).isEqualTo(1);
            assertThat(outer.size()).isEqualTo(3);
            assertThat(outer.op(0)).isEqualTo(InputModalityArbiter.OP_NAVIGATE);
            assertThat(outer.arg0(0)).isEqualTo(InputModalityArbiter.KEY_DPAD_DOWN);
            assertThat(outer.arg1(0)).isEqualTo(InputModalityArbiter.SOURCE_HAT);
            assertThat(outer.op(1)).isEqualTo(InputModalityArbiter.OP_NAVIGATE);
            assertThat(outer.arg0(1)).isEqualTo(InputModalityArbiter.KEY_DPAD_DOWN);
            assertThat(outer.arg1(1)).isEqualTo(InputModalityArbiter.SOURCE_STICK);
            assertThat(outer.op(2)).isEqualTo(InputModalityArbiter.OP_NAVIGATE);
            assertThat(outer.arg0(2)).isEqualTo(InputModalityArbiter.KEY_PAGE_DOWN);

            // Re-entrant call while draining outer tape acquires second scratch tape without
            // mutating outer.
            final InputModalityArbiter.EffectTape inner = arbiter.onStickRepeatTick(false, true);
            try {
                assertThat(arbiter.reentrancyDepth()).isEqualTo(2);
                assertThat(inner).isNotSameAs(outer);
                assertThat(inner.size()).isEqualTo(1);
                assertThat(inner.op(0)).isEqualTo(InputModalityArbiter.OP_CANCEL_STICK_REPEAT);

                // Outer tape remains completely intact.
                assertThat(outer.size()).isEqualTo(3);
                assertThat(outer.arg0(0)).isEqualTo(InputModalityArbiter.KEY_DPAD_DOWN);
                assertThat(outer.arg0(2)).isEqualTo(InputModalityArbiter.KEY_PAGE_DOWN);
            } finally {
                arbiter.releaseTape();
            }
            assertThat(arbiter.reentrancyDepth()).isEqualTo(1);
        } finally {
            arbiter.releaseTape();
        }
        assertThat(arbiter.reentrancyDepth()).isZero();

        // Subsequent top-level call reuses exact pre-allocated tape slot 0 (zero allocation).
        final InputModalityArbiter.EffectTape reused =
                arbiter.onScrollAxis(1, 100, 9, 2.0, 1.0f, true);
        try {
            assertThat(reused).isSameAs(outer);
            assertThat(reused.op(0)).isEqualTo(InputModalityArbiter.OP_SCROLL_PIXELS);
            assertThat(reused.arg0(0)).isEqualTo(2);
        } finally {
            arbiter.releaseTape();
        }
    }

    @Test
    public void outcomeGatedHatAndDpadDeduplicationOnlySuppressesHandledMoves() {
        final InputModalityArbiter arbiter = new InputModalityArbiter();

        // Unhandled DPAD move must NOT suppress a subsequent HAT move within 25ms.
        arbiter.recordNavigationOutcome(
                InputModalityArbiter.SOURCE_DPAD, InputModalityArbiter.KEY_DPAD_DOWN, 1000L, false);

        final InputModalityArbiter.EffectTape hatAfterMissed =
                arbiter.onJoystickMove(0f, 1f, 0f, 0f, 0f, 0f, 0f, 0f, 1010L);
        try {
            assertThat(hatAfterMissed.size()).isEqualTo(1);
            assertThat(hatAfterMissed.op(0)).isEqualTo(InputModalityArbiter.OP_NAVIGATE);
            assertThat(hatAfterMissed.arg1(0)).isEqualTo(InputModalityArbiter.SOURCE_HAT);
        } finally {
            arbiter.releaseTape();
        }
        // Record HAT move as handled -> subsequent DPAD within 25ms IS deduped once.
        arbiter.recordNavigationOutcome(
                InputModalityArbiter.SOURCE_HAT, InputModalityArbiter.KEY_DPAD_DOWN, 1010L, true);

        assertThat(arbiter.shouldDedupeDpadKey(InputModalityArbiter.KEY_DPAD_DOWN, 1030L)).isTrue();
        assertThat(arbiter.shouldDedupeDpadKey(InputModalityArbiter.KEY_DPAD_DOWN, 1031L))
                .isFalse();

        // Reset HAT to neutral, then DPAD handled -> HAT within 25ms is deduped.
        final InputModalityArbiter.EffectTape hatNeutral =
                arbiter.onJoystickMove(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 1050L);
        arbiter.releaseTape();
        assertThat(hatNeutral.isEmpty()).isTrue();

        arbiter.recordNavigationOutcome(
                InputModalityArbiter.SOURCE_DPAD, InputModalityArbiter.KEY_DPAD_RIGHT, 1100L, true);

        final InputModalityArbiter.EffectTape hatDeduped =
                arbiter.onJoystickMove(1f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 1120L);
        try {
            assertThat(hatDeduped.size()).isEqualTo(1);
            assertThat(hatDeduped.op(0)).isEqualTo(InputModalityArbiter.OP_CONSUME_NOOP);
            assertThat(hatDeduped.arg0(0)).isEqualTo(InputModalityArbiter.CONSUME_REASON_DEDUPED);
        } finally {
            arbiter.releaseTape();
        }
    }

    @Test
    public void stickDeadzoneHysteresisRepeatTickAndTriggersBehaveDeterministically() {
        final InputModalityArbiter arbiter = new InputModalityArbiter();

        // Inside deadzone and ambiguous diagonal: ignored.
        final InputModalityArbiter.EffectTape dead =
                arbiter.onJoystickMove(0f, 0f, 0.30f, 0.40f, 0.10f, 0.10f, 0.50f, 0.60f, 100L);
        arbiter.releaseTape();
        assertThat(dead.isEmpty()).isTrue();

        final InputModalityArbiter.EffectTape diag =
                arbiter.onJoystickMove(0f, 0f, 0.70f, 0.65f, 0f, 0f, 0f, 0f, 110L);
        arbiter.releaseTape();
        assertThat(diag.isEmpty()).isTrue();

        // Dominant downward engagement: navigates & latches stick direction.
        final InputModalityArbiter.EffectTape engage =
                arbiter.onJoystickMove(0f, 0f, 0.10f, 0.80f, 0f, 0f, 0f, 0f, 120L);
        arbiter.releaseTape();
        assertThat(engage.size()).isEqualTo(1);
        assertThat(engage.op(0)).isEqualTo(InputModalityArbiter.OP_NAVIGATE);
        assertThat(engage.arg0(0)).isEqualTo(InputModalityArbiter.KEY_DPAD_DOWN);
        arbiter.markStickRepeatScheduled(true);
        assertThat(arbiter.stickDirection()).isEqualTo(InputModalityArbiter.KEY_DPAD_DOWN);
        assertThat(arbiter.isStickRepeatScheduled()).isTrue();

        // Hold inside hysteresis band [0.32..0.55]: emits CONSUME_NOOP(STICK_HELD).
        final InputModalityArbiter.EffectTape held =
                arbiter.onJoystickMove(0f, 0f, 0.05f, 0.40f, 0f, 0f, 0f, 0f, 150L);
        arbiter.releaseTape();
        assertThat(held.size()).isEqualTo(1);
        assertThat(held.op(0)).isEqualTo(InputModalityArbiter.OP_CONSUME_NOOP);
        assertThat(held.arg0(0)).isEqualTo(InputModalityArbiter.CONSUME_REASON_STICK_HELD);

        // Repeat tick while enabled & attached emits OP_NAVIGATE.
        final InputModalityArbiter.EffectTape tick = arbiter.onStickRepeatTick(true, true);
        arbiter.releaseTape();
        assertThat(tick.size()).isEqualTo(1);
        assertThat(tick.op(0)).isEqualTo(InputModalityArbiter.OP_NAVIGATE);
        assertThat(tick.arg0(0)).isEqualTo(InputModalityArbiter.KEY_DPAD_DOWN);
        arbiter.markStickRepeatScheduled(true);

        // Release below 0.32 cancels repeat.
        final InputModalityArbiter.EffectTape release =
                arbiter.onJoystickMove(0f, 0f, 0f, 0.20f, 0f, 0f, 0f, 0f, 200L);
        arbiter.releaseTape();
        assertThat(release.size()).isEqualTo(1);
        assertThat(release.op(0)).isEqualTo(InputModalityArbiter.OP_CANCEL_STICK_REPEAT);
        assertThat(arbiter.stickDirection()).isEqualTo(InputModalityArbiter.KEY_UNKNOWN);

        // Trigger Schmitt gate: engage >= 0.65, ignore while > 0.30, re-engage after <= 0.30.
        final InputModalityArbiter.EffectTape trigOn =
                arbiter.onJoystickMove(0f, 0f, 0f, 0f, 0f, 0f, 0.70f, 0.80f, 300L);
        arbiter.releaseTape();
        assertThat(trigOn.size()).isEqualTo(2);
        assertThat(trigOn.arg0(0)).isEqualTo(InputModalityArbiter.KEY_PAGE_UP);
        assertThat(trigOn.arg0(1)).isEqualTo(InputModalityArbiter.KEY_PAGE_DOWN);

        final InputModalityArbiter.EffectTape trigHold =
                arbiter.onJoystickMove(0f, 0f, 0f, 0f, 0f, 0f, 0.50f, 0.50f, 310L);
        arbiter.releaseTape();
        assertThat(trigHold.isEmpty()).isTrue();

        final InputModalityArbiter.EffectTape trigOff =
                arbiter.onJoystickMove(0f, 0f, 0f, 0f, 0f, 0f, 0.20f, 0.20f, 320L);
        arbiter.releaseTape();
        assertThat(trigOff.isEmpty()).isTrue();

        final InputModalityArbiter.EffectTape trigAgain =
                arbiter.onJoystickMove(0f, 0f, 0f, 0f, 0f, 0f, 0.90f, 0f, 330L);
        arbiter.releaseTape();
        assertThat(trigAgain.size()).isEqualTo(1);
        assertThat(trigAgain.arg0(0)).isEqualTo(InputModalityArbiter.KEY_PAGE_UP);
    }

    @Test
    public void scrollAxisAccumulatesFractionsPerDeviceAndResetsOnBoundaryOrReset() {
        final InputModalityArbiter arbiter = new InputModalityArbiter();

        // 0.4 px twice -> 0.8 px accumulated (still subpixel, consumes noop).
        for (int i = 0; i < 2; i++) {
            final InputModalityArbiter.EffectTape t =
                    arbiter.onScrollAxis(1, 100, 9, 0.4, 1.0f, true);
            arbiter.releaseTape();
            assertThat(t.size()).isEqualTo(1);
            assertThat(t.op(0)).isEqualTo(InputModalityArbiter.OP_CONSUME_NOOP);
            assertThat(t.arg0(0))
                    .isEqualTo(InputModalityArbiter.CONSUME_REASON_SUBPIXEL_ACCUMULATED);
        }

        // Switching to device 2 resets fraction; third 0.4 px on device 2 emits 1 px.
        for (int i = 0; i < 2; i++) {
            final InputModalityArbiter.EffectTape t =
                    arbiter.onScrollAxis(2, 100, 9, 0.4, 1.0f, true);
            arbiter.releaseTape();
            assertThat(t.op(0)).isEqualTo(InputModalityArbiter.OP_CONSUME_NOOP);
        }
        final InputModalityArbiter.EffectTape scroll =
                arbiter.onScrollAxis(2, 100, 9, 0.4, 1.0f, true);
        arbiter.releaseTape();
        assertThat(scroll.size()).isEqualTo(1);
        assertThat(scroll.op(0)).isEqualTo(InputModalityArbiter.OP_SCROLL_PIXELS);
        assertThat(scroll.arg0(0)).isEqualTo(1);

        // Partial application clears remaining 0.2 fraction.
        arbiter.recordScrollApplied(1, 0);
        final InputModalityArbiter.EffectTape afterReset =
                arbiter.onScrollAxis(2, 100, 9, 0.85, 1.0f, true);
        arbiter.releaseTape();
        assertThat(afterReset.op(0)).isEqualTo(InputModalityArbiter.OP_CONSUME_NOOP);

        // reset() clears accumulated scroll remainder and latched stick/HAT/trigger state.
        arbiter.reset();
        final InputModalityArbiter.EffectTape afterFullReset =
                arbiter.onScrollAxis(2, 100, 9, 0.5, 1.0f, true);
        arbiter.releaseTape();
        assertThat(afterFullReset.op(0)).isEqualTo(InputModalityArbiter.OP_CONSUME_NOOP);
        assertThat(arbiter.stickDirection()).isEqualTo(InputModalityArbiter.KEY_UNKNOWN);
        assertThat(arbiter.isStickRepeatScheduled()).isFalse();
    }
}
