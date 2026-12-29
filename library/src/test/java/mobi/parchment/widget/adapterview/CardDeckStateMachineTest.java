// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.CardDeckStateMachine.DIR_DOWN;
import static mobi.parchment.widget.adapterview.CardDeckStateMachine.DIR_LEFT;
import static mobi.parchment.widget.adapterview.CardDeckStateMachine.DIR_NONE;
import static mobi.parchment.widget.adapterview.CardDeckStateMachine.DIR_RIGHT;
import static mobi.parchment.widget.adapterview.CardDeckStateMachine.DIR_UP;
import static mobi.parchment.widget.adapterview.CardDeckStateMachine.INVALID_POSITION;
import static mobi.parchment.widget.adapterview.CardDeckStateMachine.INVALID_ROW_ID;
import static mobi.parchment.widget.adapterview.CardDeckStateMachine.resolveDragDirection;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class CardDeckStateMachineTest {
    private static final float EPSILON = 0.0001f;
    private final CardDeckStateMachine mDeck = new CardDeckStateMachine(3);

    @Test(expected = IllegalArgumentException.class)
    public void negativeHistoryCapacityIsInvalid() {
        new CardDeckStateMachine(-1);
    }

    @Test
    public void zeroCapacityRetainsFocusWithoutRecordingDismissals() {
        final CardDeckStateMachine disabled = new CardDeckStateMachine(0);
        disabled.pushUndo(4, 42L, DIR_LEFT);
        disabled.restoreUndoSnapshot(3, new int[] {4}, new long[] {42L}, new int[] {DIR_LEFT});
        disabled.copyUndoSnapshot(new int[0], new long[0], new int[0]);
        assertFalse(disabled.popUndo());
        assertEquals(3, disabled.mFocusedPosition);
        assertEquals(0, disabled.mUndoSize);
    }

    @Test
    public void wrappedHistoryRoundTripsOldestFirstAndRestoresOnlyNewestEntriesThatFit() {
        mDeck.pushUndo(0, 11L, DIR_RIGHT);
        mDeck.pushUndo(1, 12L, DIR_UP);
        mDeck.pushUndo(2, Long.MAX_VALUE, DIR_DOWN);
        mDeck.pushUndo(3, -42L, DIR_LEFT);
        mDeck.pushUndo(INVALID_POSITION, 14L, DIR_RIGHT);
        mDeck.pushUndo(5, 15L, DIR_NONE);
        final int[] positions = new int[3];
        final long[] ids = new long[3];
        final int[] directions = new int[3];
        mDeck.copyUndoSnapshot(positions, ids, directions);
        assertArrayEquals(new int[] {1, 2, 3}, positions);
        assertArrayEquals(new long[] {12L, Long.MAX_VALUE, -42L}, ids);
        assertArrayEquals(new int[] {DIR_UP, DIR_DOWN, DIR_LEFT}, directions);
        final CardDeckStateMachine restored = new CardDeckStateMachine(2);
        restored.restoreUndoSnapshot(7, positions, ids, directions);
        assertEquals(7, restored.mFocusedPosition);
        assertTrue(restored.popUndo());
        assertEquals(-42L, restored.mLastPoppedItemId);
        assertEquals(3, restored.mLastPoppedPosition);
        assertEquals(DIR_LEFT, restored.mLastPoppedDirection);
        assertTrue(restored.popUndo());
        assertEquals(Long.MAX_VALUE, restored.mLastPoppedItemId);
        assertEquals(DIR_DOWN, restored.mLastPoppedDirection);
        assertFalse(restored.popUndo());
        assertEquals(INVALID_POSITION, restored.mLastPoppedPosition);
        assertEquals(INVALID_ROW_ID, restored.mLastPoppedItemId);
        assertEquals(DIR_NONE, restored.mLastPoppedDirection);
    }

    @Test
    public void malformedSnapshotSkipsBadRecordsAndNeverCombinesMismatchedArrays() {
        mDeck.pushUndo(1, 99L, DIR_UP);
        mDeck.restoreUndoSnapshot(
                -8,
                new int[] {-3, 4, 5, 6, 7},
                new long[] {1L, 2L, 3L, 4L},
                new int[] {DIR_LEFT, DIR_NONE, 100, DIR_UP, DIR_DOWN});
        assertEquals(INVALID_POSITION, mDeck.mFocusedPosition);
        assertEquals(1, mDeck.mUndoSize);
        assertTrue(mDeck.popUndo());
        assertEquals(6, mDeck.mLastPoppedPosition);
        assertEquals(4L, mDeck.mLastPoppedItemId);
        mDeck.pushUndo(2, 10L, DIR_RIGHT);
        mDeck.restoreUndoSnapshot(1, null, null, null);
        assertFalse(mDeck.popUndo());
    }

    @Test
    public void allowedDirectionsGateProgressAndFallBackToTheOtherAxis() {
        mDeck.mDismissThresholdFraction = 0.5f;
        mDeck.setAllowedDirections(false, true, true, false);
        assertEquals(DIR_RIGHT, mDeck.firstAllowedDirection());
        mDeck.computeDragMetrics(-250f, -25f, 200f, 100f);
        assertEquals(-16f, mDeck.mTiltDeg, EPSILON);
        assertEquals(0f, mDeck.mSwipeProgressX, EPSILON);
        assertEquals(-0.5f, mDeck.mSwipeProgressY, EPSILON);
        assertEquals(0.5f, mDeck.mUnderlyingProgress, EPSILON);
        assertEquals(DIR_UP, mDeck.mReportedDirection);
        mDeck.computeDragMetrics(100f, 60f, 200f, 100f);
        assertEquals(8f, mDeck.mTiltDeg, EPSILON);
        assertEquals(1f, mDeck.mSwipeProgressX, EPSILON);
        assertEquals(0f, mDeck.mSwipeProgressY, EPSILON);
        assertEquals(DIR_RIGHT, mDeck.mReportedDirection);
        mDeck.setAllowedDirections(false, false, false, false);
        assertEquals(DIR_NONE, mDeck.firstAllowedDirection());
        mDeck.computeDragMetrics(100f, 60f, 0f, 0f);
        assertEquals(DIR_NONE, mDeck.mReportedDirection);
        assertEquals(0f, mDeck.mUnderlyingProgress, EPSILON);
        assertEquals(DIR_NONE, release(100f, 60f, 1200f, 1200f));
    }

    @Test
    public void releaseChoosesNormalizedDistanceAndRejectsFastReversalsOnEachAxis() {
        mDeck.mDismissThresholdFraction = 0.5f;
        mDeck.mDismissVelocityThresholdPxPerSec = 1000f;
        assertEquals(DIR_NONE, release(99f, -49f, 999f, -999f));
        assertEquals(DIR_RIGHT, release(100f, -50f, 0f, 0f));
        assertEquals(DIR_UP, release(100f, -51f, 0f, 0f));
        assertEquals(DIR_NONE, release(100f, 0f, -500f, 0f));
        assertEquals(DIR_NONE, release(0f, -50f, 0f, 500f));
        assertEquals(DIR_LEFT, release(0f, 0f, -1000f, 0f));
        assertEquals(DIR_DOWN, release(0f, 0f, 0f, 1000f));
        assertEquals(-600f, mDeck.resolveReleaseVelocity(40f, 900f, -600f), 0f);
        assertEquals(900f, mDeck.resolveReleaseVelocity(40f, 900f, -499f), 0f);
        assertEquals(800f, mDeck.resolveReleaseVelocity(40f, 0f, 800f), 0f);
    }

    private int release(final float x, final float y, final float vx, final float vy) {
        return mDeck.evaluateReleaseCommitDirection(x, y, vx, vy, 200f, 100f);
    }

    @Test
    public void exitTargetsClearTheLargerOfHostAndCardAndPreserveTheOtherCoordinate() {
        assertExit(DIR_LEFT, -540f, -27f);
        assertExit(DIR_RIGHT, 540f, -27f);
        assertExit(DIR_UP, 14f, -405f);
        assertExit(DIR_DOWN, 14f, 405f);
        assertFalse(mDeck.computeExitTarget(DIR_NONE, 0f, 0f, 1f, 1f, 1f, 1f));
        assertEquals(DIR_NONE, resolveDragDirection(0f, 0f));
        assertEquals(DIR_LEFT, resolveDragDirection(-3f, 3f));
        assertEquals(DIR_RIGHT, resolveDragDirection(5f, -4f));
        assertEquals(DIR_UP, resolveDragDirection(1f, -2f));
        assertEquals(DIR_DOWN, resolveDragDirection(-1f, 2f));
    }

    private void assertExit(final int direction, final float x, final float y) {
        assertTrue(mDeck.computeExitTarget(direction, 14f, -27f, 400f, 200f, 100f, 300f));
        assertEquals(x, mDeck.mDismissTargetX, EPSILON);
        assertEquals(y, mDeck.mDismissTargetY, EPSILON);
    }

    @Test
    public void interruptionClearsOnlyTransientMotionAndPreservesFocusAndHistory() {
        mDeck.mState = CardDeckStateMachine.STATE_DISMISSING;
        mDeck.mActivePosition = 7;
        mDeck.mActiveItemId = 19L;
        mDeck.mPendingDismissDirection = DIR_UP;
        mDeck.mFocusedPosition = 6;
        mDeck.pushUndo(3, 27L, DIR_LEFT);
        mDeck.computeDragMetrics(120f, -90f, 200f, 100f);
        mDeck.computeExitTarget(DIR_UP, 120f, -90f, 200f, 100f, 200f, 100f);
        mDeck.resetTracking();
        assertEquals(CardDeckStateMachine.STATE_IDLE, mDeck.mState);
        assertEquals(INVALID_POSITION, mDeck.mActivePosition);
        assertEquals(INVALID_ROW_ID, mDeck.mActiveItemId);
        assertEquals(DIR_NONE, mDeck.mPendingDismissDirection);
        assertEquals(DIR_NONE, mDeck.mReportedDirection);
        assertEquals(0f, mDeck.mUnderlyingProgress, 0f);
        assertEquals(0f, mDeck.mDismissTargetX, 0f);
        assertEquals(0f, mDeck.mDismissTargetY, 0f);
        assertEquals(6, mDeck.mFocusedPosition);
        assertTrue(mDeck.popUndo());
        assertEquals(27L, mDeck.mLastPoppedItemId);
    }
}
