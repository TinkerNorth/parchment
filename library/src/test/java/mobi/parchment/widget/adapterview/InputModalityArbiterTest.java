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
            final InputModalityArbiter.EffectTape inner = arbiter.onTouchDown(0);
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

        final InputModalityArbiter.EffectTape move = arbiter.onTouchMove(0);
        arbiter.releaseTape();
        assertThat(move.isEmpty()).isTrue();
        assertThat(arbiter.isTouchActive()).isTrue();

        final InputModalityArbiter.EffectTape end = arbiter.onTouchEnd(0, false);
        arbiter.releaseTape();
        assertThat(end.isEmpty()).isTrue();
        assertThat(arbiter.isTouchActive()).isFalse();

        // Subsequent top-level call reuses exact pre-allocated tape slot 0 (zero allocation).
        final InputModalityArbiter.EffectTape reused =
                arbiter.onDpadKey(InputModalityArbiter.KEY_DPAD_DOWN, true, 0, 1100L, false);
        try {
            assertThat(reused).isSameAs(outer);
        } finally {
            arbiter.releaseTape();
        }
    }

    @Test
    public void outcomeGatedHatAndDpadDeduplicationOnlySuppressesHandledMoves() {
        final InputModalityArbiter arbiter = new InputModalityArbiter();

        // Unhandled DPAD move must NOT suppress a subsequent HAT move within 25ms.
        final InputModalityArbiter.EffectTape dpadMissed =
                arbiter.onDpadKey(InputModalityArbiter.KEY_DPAD_DOWN, true, 0, 1000L, false);
        try {
            assertThat(dpadMissed.size()).isEqualTo(1);
            assertThat(dpadMissed.op(0)).isEqualTo(InputModalityArbiter.OP_NAVIGATE);
        } finally {
            arbiter.releaseTape();
        }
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
        // Record HAT move as handled -> subsequent DPAD within 25ms IS deduped!
        arbiter.recordNavigationOutcome(
                InputModalityArbiter.SOURCE_HAT, InputModalityArbiter.KEY_DPAD_DOWN, 1010L, true);

        final InputModalityArbiter.EffectTape dpadDeduped =
                arbiter.onDpadKey(InputModalityArbiter.KEY_DPAD_DOWN, true, 0, 1030L, false);
        try {
            assertThat(dpadDeduped.size()).isEqualTo(1);
            assertThat(dpadDeduped.op(0)).isEqualTo(InputModalityArbiter.OP_CONSUME_NOOP);
            assertThat(dpadDeduped.arg0(0)).isEqualTo(InputModalityArbiter.CONSUME_REASON_DEDUPED);
            assertThat(arbiter.swallowKeyCode()).isEqualTo(InputModalityArbiter.KEY_DPAD_DOWN);
        } finally {
            arbiter.releaseTape();
        }

        // Key UP consumes swallowed key code once.
        final InputModalityArbiter.EffectTape dpadUp =
                arbiter.onDpadKey(InputModalityArbiter.KEY_DPAD_DOWN, false, 0, 1035L, false);
        try {
            assertThat(dpadUp.size()).isEqualTo(1);
            assertThat(dpadUp.op(0)).isEqualTo(InputModalityArbiter.OP_CONSUME_NOOP);
            assertThat(dpadUp.arg0(0)).isEqualTo(InputModalityArbiter.CONSUME_REASON_SWALLOWED_UP);
            assertThat(arbiter.swallowKeyCode()).isEqualTo(InputModalityArbiter.KEY_UNKNOWN);
        } finally {
            arbiter.releaseTape();
        }

        // Reset HAT to neutral, then DPAD handled -> HAT within 25ms is deduped.
        final InputModalityArbiter.EffectTape hatNeutral =
                arbiter.onJoystickMove(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 1050L);
        arbiter.releaseTape();
        assertThat(hatNeutral.isEmpty()).isTrue();

        final InputModalityArbiter.EffectTape dpadHit =
                arbiter.onDpadKey(InputModalityArbiter.KEY_DPAD_RIGHT, true, 0, 1100L, false);
        arbiter.releaseTape();
        assertThat(dpadHit.op(0)).isEqualTo(InputModalityArbiter.OP_NAVIGATE);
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
    public void dpadRepeatThrottlingAndLayoutGateWorkCleanly() {
        final InputModalityArbiter arbiter = new InputModalityArbiter();

        final InputModalityArbiter.EffectTape first =
                arbiter.onDpadKey(InputModalityArbiter.KEY_DPAD_DOWN, true, 0, 1000L, false);
        arbiter.releaseTape();
        assertThat(first.op(0)).isEqualTo(InputModalityArbiter.OP_NAVIGATE);
        assertThat(first.arg1(0)).isZero();

        // Repeat at +30ms (< 90ms): throttled.
        final InputModalityArbiter.EffectTape fastRepeat =
                arbiter.onDpadKey(InputModalityArbiter.KEY_DPAD_DOWN, true, 1, 1030L, false);
        arbiter.releaseTape();
        assertThat(fastRepeat.op(0)).isEqualTo(InputModalityArbiter.OP_CONSUME_NOOP);
        assertThat(fastRepeat.arg0(0)).isEqualTo(InputModalityArbiter.CONSUME_REASON_THROTTLED);

        // Repeat at +100ms while layoutRequested: throttled.
        final InputModalityArbiter.EffectTape layoutRepeat =
                arbiter.onDpadKey(InputModalityArbiter.KEY_DPAD_DOWN, true, 2, 1100L, true);
        arbiter.releaseTape();
        assertThat(layoutRepeat.op(0)).isEqualTo(InputModalityArbiter.OP_CONSUME_NOOP);

        // Repeat at +100ms when layout settled: navigates with repeating=1.
        final InputModalityArbiter.EffectTape validRepeat =
                arbiter.onDpadKey(InputModalityArbiter.KEY_DPAD_DOWN, true, 3, 1100L, false);
        arbiter.releaseTape();
        assertThat(validRepeat.op(0)).isEqualTo(InputModalityArbiter.OP_NAVIGATE);
        assertThat(validRepeat.arg1(0)).isEqualTo(1);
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
    public void confirmPressTokenValidatesRowIdentityBindGenLongPressAndSelfMoveTransaction() {
        final InputModalityArbiter arbiter = new InputModalityArbiter();

        // Start confirm press on (rowToken=101L, bindGen=5).
        final InputModalityArbiter.EffectTape down =
                arbiter.onConfirmKeyDown(InputModalityArbiter.KEY_DPAD_CENTER, 0, false, 101L, 5);
        arbiter.releaseTape();
        assertThat(down.size()).isEqualTo(1);
        assertThat(down.op(0)).isEqualTo(InputModalityArbiter.OP_CONFIRM_PRESS_START);
        assertThat(arbiter.hasActiveConfirmPress()).isTrue();
        final InputModalityArbiter.ConfirmPressToken token = arbiter.snapshotConfirmPressToken();
        assertThat(token).isNotNull();
        assertThat(token.matches(InputModalityArbiter.KEY_DPAD_CENTER, 101L, 5)).isTrue();
        assertThat(token.matches(InputModalityArbiter.KEY_DPAD_CENTER, 101L, 6)).isFalse();

        // Focus change during self-move transaction does NOT clear confirm press.
        arbiter.beginSelfMoveTransaction();
        assertThat(arbiter.isInSelfMoveTransaction()).isTrue();
        final InputModalityArbiter.EffectTape selfFocus =
                arbiter.onLifecycleEvent(HostLifecycleHub.EVENT_FOCUS_CHANGED);
        arbiter.releaseTape();
        assertThat(selfFocus.isEmpty()).isTrue();
        assertThat(arbiter.hasActiveConfirmPress()).isTrue();
        arbiter.endSelfMoveTransaction();
        assertThat(arbiter.isInSelfMoveTransaction()).isFalse();

        // Up with mismatched bindGen (rebound row) suppresses OP_CONFIRM_CLICK.
        final InputModalityArbiter.EffectTape staleUp =
                arbiter.onConfirmKeyUp(InputModalityArbiter.KEY_DPAD_CENTER, true, false, 101L, 6);
        arbiter.releaseTape();
        assertThat(staleUp.size()).isEqualTo(1);
        assertThat(staleUp.op(0)).isEqualTo(InputModalityArbiter.OP_CLEAR_CONFIRM_PRESS);
        assertThat(arbiter.hasActiveConfirmPress()).isFalse();

        // Matching down + up triggers OP_CONFIRM_CLICK.
        arbiter.onConfirmKeyDown(InputModalityArbiter.KEY_BUTTON_A, 0, false, 202L, 9);
        arbiter.releaseTape();
        final InputModalityArbiter.EffectTape validUp =
                arbiter.onConfirmKeyUp(InputModalityArbiter.KEY_BUTTON_A, true, false, 202L, 9);
        arbiter.releaseTape();
        assertThat(validUp.size()).isEqualTo(2);
        assertThat(validUp.op(0)).isEqualTo(InputModalityArbiter.OP_CLEAR_CONFIRM_PRESS);
        assertThat(validUp.op(1)).isEqualTo(InputModalityArbiter.OP_CONFIRM_CLICK);
        assertThat(validUp.arg0(1)).isEqualTo(InputModalityArbiter.KEY_BUTTON_A);
        assertThat(validUp.arg1(1)).isEqualTo(9);

        // Long-press fires once and suppresses click on up.
        arbiter.onConfirmKeyDown(InputModalityArbiter.KEY_ENTER, 0, false, 303L, 2);
        arbiter.releaseTape();
        final InputModalityArbiter.EffectTape longPress =
                arbiter.onConfirmKeyDown(InputModalityArbiter.KEY_ENTER, 1, true, 303L, 2);
        arbiter.releaseTape();
        assertThat(longPress.size()).isEqualTo(1);
        assertThat(longPress.op(0)).isEqualTo(InputModalityArbiter.OP_CONFIRM_LONG_PRESS);
        assertThat(arbiter.isConfirmLongPressed()).isTrue();

        final InputModalityArbiter.EffectTape afterLongUp =
                arbiter.onConfirmKeyUp(InputModalityArbiter.KEY_ENTER, true, false, 303L, 2);
        arbiter.releaseTape();
        assertThat(afterLongUp.size()).isEqualTo(1);
        assertThat(afterLongUp.op(0)).isEqualTo(InputModalityArbiter.OP_CLEAR_CONFIRM_PRESS);
    }

    @Test
    public void scrollAxisAccumulatesFractionsPerDeviceAndResetsOnBoundaryOrSwitch() {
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

        // Lifecycle detach clears all state cleanly.
        final InputModalityArbiter.EffectTape detach =
                arbiter.onLifecycleEvent(HostLifecycleHub.EVENT_DETACHED);
        arbiter.releaseTape();
        assertThat(detach.isEmpty()).isTrue();
    }
}
