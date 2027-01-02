// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Deterministic dwell-time and boundary checks with no Android host or wall clock. */
public final class AutoPlayStateMachineTest {
    private final AutoPlayStateMachine mState = new AutoPlayStateMachine();

    @Test
    public void touchResumeWaitsForBothDelayAndVisibilityThenStartsFresh() {
        mState.resetOnAttach(false, 2, 100L);
        mState.onDragStarted();
        assertEquals(AutoPlayStateMachine.SCHEDULE_BLOCKED, schedule(true, 800L));
        mState.onScrollIdleAfterTouch(900L);
        assertEquals(AutoPlayStateMachine.SCHEDULE_RESUME, schedule(true, 1_000L));
        assertEquals(1_400L, mState.mNextDelayMs);
        assertEquals(AutoPlayStateMachine.SCHEDULE_NONE, schedule(false, 1_100L));
        assertEquals(AutoPlayStateMachine.SCHEDULE_BLOCKED, schedule(false, 3_000L));
        assertEquals(AutoPlayStateMachine.SCHEDULE_TICK, schedule(true, 5_000L));
        assertEquals(4_000L, mState.mNextDelayMs);
        assertEquals(0f, mState.readProgress(true, 5_000L), 0f);
    }

    @Test
    public void resumeDelayNearLongLimitCannotWrapIntoImmediatePlayback() {
        mState.resetOnAttach(false, 0, 100L);
        mState.setResumeDelayMillis(Long.MAX_VALUE, 100L);
        mState.restartAfterInteraction(500L);
        assertEquals(AutoPlayStateMachine.SCHEDULE_RESUME, schedule(true, 501L));
        assertEquals(Long.MAX_VALUE - 501L, mState.mNextDelayMs);
        mState.setResumeDelayMillis(2_000L, 700L);
        assertEquals(AutoPlayStateMachine.SCHEDULE_RESUME, schedule(true, 700L));
        assertEquals(1_800L, mState.mNextDelayMs);
    }

    @Test
    public void repeatedVisibilityChangesAndManualPausePreserveOnlyActiveDwell() {
        mState.resetOnAttach(false, 0, 100L);
        assertEquals(AutoPlayStateMachine.SCHEDULE_BLOCKED, schedule(false, 1_100L));
        assertEquals(AutoPlayStateMachine.SCHEDULE_BLOCKED, schedule(false, 8_100L));
        assertEquals(AutoPlayStateMachine.SCHEDULE_TICK, schedule(true, 9_100L));
        assertEquals(3_000L, mState.mNextDelayMs);
        assertTrue(mState.setUserPaused(true, true, 10_100L));
        assertFalse(mState.setUserPaused(true, false, 11_100L));
        assertEquals(AutoPlayStateMachine.SCHEDULE_BLOCKED, schedule(true, 12_100L));
        assertTrue(mState.setUserPaused(false, false, 13_100L));
        assertEquals(AutoPlayStateMachine.SCHEDULE_TICK, schedule(true, 13_100L));
        assertEquals(2_000L, mState.mNextDelayMs);
    }

    @Test
    public void pingPongVisitsBothEndpointsOnceAndStopRearmsAfterGrowth() {
        mState.resetOnAttach(false, 0, 0L);
        mState.setLoopMode(AutoPlayStateMachine.LOOP_PING_PONG);
        final int[] expected = {1, 2, 1, 0, 1, 2};
        for (int index = 0; index < expected.length; index++) {
            assertEquals(expected[index], advance(3, index));
        }
        mState.setLoopMode(AutoPlayStateMachine.LOOP_STOP);
        assertEquals(-1, advance(3, 10L));
        assertTrue(mState.mStoppedAtEnd);
        mState.syncExternalPosition(2, 4);
        assertFalse(mState.mStoppedAtEnd);
        assertEquals(3, advance(4, 20L));
        mState.setLoopMode(AutoPlayStateMachine.LOOP_WRAP);
        assertEquals(0, advance(4, 30L));
    }

    @Test
    public void rejectedReversalDoesNotChangeDirectionWhenAnotherSlideArrives() {
        mState.resetOnAttach(false, 2, 100L);
        mState.setLoopMode(AutoPlayStateMachine.LOOP_PING_PONG);
        assertEquals(1, mState.nextPosition(3));
        assertEquals(2, mState.mCurrentPosition);
        assertEquals(3, advance(4, 200L));
        assertEquals(2, advance(4, 300L));
        assertEquals(1, advance(4, 400L));
    }

    @Test
    public void aSingleStopDoesNotFinishTheCurrentDwell() {
        mState.resetOnAttach(false, 0, 100L);
        mState.setLoopMode(AutoPlayStateMachine.LOOP_STOP);
        assertEquals(AutoPlayStateMachine.NO_ADVANCE, advance(1, 200L));
        assertFalse(mState.mStoppedAtEnd);
        assertEquals(0, mState.mCurrentPosition);
        assertEquals(1, advance(2, 300L));
    }

    private int advance(final int stopCount, final long now) {
        final int next = mState.nextPosition(stopCount);
        mState.commitAdvance(next, now);
        return next;
    }

    private int schedule(final boolean visible, final long now) {
        return mState.evaluateSchedule(true, visible, false, false, false, 3, now);
    }
}
