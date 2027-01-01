// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;
import android.view.View;
import java.util.ArrayDeque;
import mobi.parchment.widget.adapterview.DeterministicFuzzHarness.SeedCase;
import mobi.parchment.widget.adapterview.DeterministicFuzzHarness.Session;
import mobi.parchment.widget.adapterview.InputModalityArbiter.EffectTape;
import mobi.parchment.widget.adapterview.ParchmentViewTestFixtures.FixedRowsAdapter;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

@RunWith(RobolectricTestRunner.class)
public final class InputModalityAndControllerFuzzTest {
    private static final String NAME = "InputModalityAndControllerFuzzTest";

    @Test
    public void nestedInterruptionsReleaseKeysWithoutCorruptingOuterEffects() {
        DeterministicFuzzHarness.runCorpus(NAME, 8192, new InputCase());
    }

    @Test
    public void deckAndAutoPlayRespectHistoryAndPauseGates() {
        DeterministicFuzzHarness.runCorpus(NAME, 8192, new MachineCase());
    }

    @Test
    public void recycledLeasesRetainOnlyTheCurrentOwners() {
        DeterministicFuzzHarness.runCorpus(NAME, 4096, new LeaseCase());
    }

    @Test
    public void interruptedGesturesAndLassosReleaseRowsAndKeys() {
        DeterministicFuzzHarness.runCorpus(NAME, 512, new ControllerCase());
    }

    private static final class InputCase implements SeedCase {
        private static final int[] DIRECTIONAL_KEYS = {
            InputModalityArbiter.KEY_DPAD_UP,
            InputModalityArbiter.KEY_DPAD_DOWN,
            InputModalityArbiter.KEY_DPAD_LEFT,
            InputModalityArbiter.KEY_DPAD_RIGHT
        };

        @Override
        public void run(final Session random, final int steps) {
            final InputModalityArbiter input = new InputModalityArbiter();
            long now = 0L;
            for (int step = 0; step < steps; step++) {
                now += random.nextInt(40);
                final int op = random.nextInt(4);
                final boolean nested = random.nextInt(4) == 0 || step == steps - 1;
                final boolean resetAfter = nested && random.nextBoolean();
                random.recordOp(
                        step,
                        "input="
                                + op
                                + " at="
                                + now
                                + " nested="
                                + nested
                                + " reset="
                                + resetAfter);
                final EffectTape tape;
                switch (op) {
                    case 0:
                        tape =
                                input.onJoystickMove(
                                        (random.nextInt(3) - 1),
                                        (random.nextInt(3) - 1),
                                        (random.nextInt(5) - 2) * 0.45f,
                                        (random.nextInt(5) - 2) * 0.45f,
                                        0f,
                                        0f,
                                        random.nextBoolean() ? 0.8f : 0.1f,
                                        random.nextBoolean() ? 0.8f : 0.1f,
                                        now);
                        break;
                    case 1:
                        input.markStickRepeatScheduled(random.nextBoolean());
                        tape = input.onStickRepeatTick(random.nextBoolean(), random.nextBoolean());
                        break;
                    case 2:
                        tape =
                                input.onScrollAxis(
                                        random.nextInt(3),
                                        100,
                                        9,
                                        (random.nextInt(7) - 3) * 0.4,
                                        1.0f,
                                        random.nextBoolean());
                        break;
                    default:
                        {
                            final int key =
                                    DIRECTIONAL_KEYS[random.nextInt(DIRECTIONAL_KEYS.length)];
                            input.recordNavigationOutcome(
                                    InputModalityArbiter.SOURCE_DPAD,
                                    key,
                                    now,
                                    random.nextBoolean());
                            tape = input.onJoystickMove(0f, 1f, 0f, 0.85f, 0f, 0f, 0f, 0.8f, now);
                            break;
                        }
                }
                try {
                    final int size = tape.size();
                    final int firstOp = size > 0 ? tape.op(0) : 0;
                    final int firstArg0 = size > 0 ? tape.arg0(0) : 0;
                    if (nested) {
                        final EffectTape inner =
                                input.onScrollAxis(
                                        random.nextInt(3), 100, 9, 0.5, 2.0f, random.nextBoolean());
                        try {
                            assertEquals(2, input.reentrancyDepth());
                            assertTrue(inner != tape);
                            if (resetAfter) {
                                input.reset();
                                assertFalse(input.isStickRepeatScheduled());
                                assertEquals(
                                        InputModalityArbiter.KEY_UNKNOWN, input.stickDirection());
                            }
                            assertEquals(size, tape.size());
                            if (size > 0) {
                                assertEquals(firstOp, tape.op(0));
                                assertEquals(firstArg0, tape.arg0(0));
                            }
                        } finally {
                            input.releaseTape();
                        }
                    }
                    for (int i = 0; i < size; i++) {
                        if (tape.op(i) == InputModalityArbiter.OP_NAVIGATE) {
                            input.recordNavigationOutcome(
                                    tape.arg1(i), tape.arg0(i), now, random.nextBoolean());
                        } else if (tape.op(i) == InputModalityArbiter.OP_SCROLL_PIXELS) {
                            input.recordScrollApplied(
                                    tape.arg0(i), random.nextBoolean() ? tape.arg0(i) : 0);
                        }
                    }
                } finally {
                    input.releaseTape();
                }
                assertEquals(0, input.reentrancyDepth());
            }
            input.reset();
            assertFalse(input.isStickRepeatScheduled());
            assertEquals(InputModalityArbiter.KEY_UNKNOWN, input.stickDirection());
        }
    }

    private static final class MachineCase implements SeedCase {
        private static final int CAPACITY = 7;

        @Override
        public void run(final Session random, final int steps) {
            final CardDeckStateMachine deck = new CardDeckStateMachine(CAPACITY);
            final ArrayDeque<Long> history = new ArrayDeque<>();
            final AutoPlayStateMachine play = new AutoPlayStateMachine();
            play.resetOnAttach(false, 0, 0L);
            long now = 0L;
            for (int step = 0; step < steps; step++) {
                now += random.nextInt(5000);
                final int action = random.nextInt(10);
                random.recordOp(step, "deck/play action=" + action + " at=" + now);
                if (action < 2) {
                    assertEquals(!history.isEmpty(), deck.popUndo());
                    if (!history.isEmpty())
                        assertEquals(history.removeLast().longValue(), deck.mLastPoppedItemId);
                } else if (action == 2) {
                    deck.resetTracking();
                } else {
                    final int dx = random.nextInt(-500, 501);
                    final int dy = random.nextInt(-500, 501);
                    final int width = random.nextInt(500);
                    final int height = random.nextInt(500);
                    deck.setAllowedDirections(
                            random.nextBoolean(),
                            random.nextBoolean(),
                            random.nextBoolean(),
                            random.nextBoolean());
                    deck.computeDragMetrics(dx, dy, width, height);
                    assertTrue(Math.abs(deck.mSwipeProgressX) <= 1f);
                    assertTrue(Math.abs(deck.mSwipeProgressY) <= 1f);
                    assertEquals(
                            Math.max(
                                    Math.abs(deck.mSwipeProgressX), Math.abs(deck.mSwipeProgressY)),
                            deck.mUnderlyingProgress,
                            0f);
                    final int direction =
                            deck.evaluateReleaseCommitDirection(
                                    dx,
                                    dy,
                                    random.nextInt(-2000, 2001),
                                    random.nextInt(-2000, 2001),
                                    width,
                                    height);
                    if (direction != CardDeckStateMachine.DIR_NONE) {
                        assertTrue(deck.isDirectionAllowed(direction));
                        final long id = random.nextLong();
                        deck.pushUndo(step, id, direction);
                        if (history.size() == CAPACITY) history.removeFirst();
                        history.addLast(id);
                    }
                }
                assertEquals(history.size(), deck.mUndoSize);
                checkSchedule(random, play, now);
            }
        }

        private static void checkSchedule(
                final Session random, final AutoPlayStateMachine play, final long now) {
            final int flags = random.nextInt(9);
            final boolean attached = flags != 0;
            final boolean visible = flags != 1;
            final boolean focus = flags == 2;
            final boolean reduced = flags == 3;
            final boolean talkBack = flags == 4;
            final int stops = random.nextInt(12);
            switch (random.nextInt(9)) {
                case 0:
                    play.onDragStarted();
                    break;
                case 1:
                    play.onScrollIdleAfterTouch(now);
                    break;
                case 2:
                    play.setResumeDelayMillis(random.nextInt(3000), now);
                    break;
                case 3:
                    play.setLoopMode(random.nextInt(3));
                    break;
                case 4:
                    play.setUserPaused(
                            !play.mUserPaused,
                            play.canRunNow(attached, visible, focus, reduced, talkBack, stops, now),
                            now);
                    break;
                default:
                    break;
            }
            final boolean allowed =
                    flags > 4
                            && stops > 1
                            && !play.mUserPaused
                            && !play.mTouchPaused
                            && !play.mStoppedAtEnd
                            && now >= play.mResumeAtMs;
            final int schedule =
                    play.evaluateSchedule(attached, visible, focus, reduced, talkBack, stops, now);
            assertEquals(allowed, schedule == AutoPlayStateMachine.SCHEDULE_TICK);
            assertTrue(play.mNextDelayMs >= 0L);
            final float progress = play.readProgress(allowed, now);
            assertTrue(progress >= 0f && progress <= 1f);
            if (allowed && play.mNextDelayMs == 0L) {
                final int next = play.nextPosition(stops);
                play.commitAdvance(next, now);
                if (play.mStoppedAtEnd) {
                    assertEquals(AutoPlayStateMachine.LOOP_STOP, play.mLoopMode);
                    assertEquals(-1, next);
                } else {
                    assertTrue(next >= 0 && next < stops);
                }
            }
        }
    }

    private static final class LeaseCase implements SeedCase {
        @Override
        public void run(final Session random, final int steps) {
            final ChildTransformArbiter[] hosts = {
                new ChildTransformArbiter(), new ChildTransformArbiter()
            };
            final Object[] rows = {new Object(), new Object(), new Object()};
            final ChildTransformArbiter.Lease[] tokens = new ChildTransformArbiter.Lease[10];
            final ChildTransformArbiter[] active = new ChildTransformArbiter[tokens.length];
            final Object[] target = new Object[tokens.length];
            final byte[] owner = new byte[tokens.length];
            for (int i = 0; i < tokens.length; i++) tokens[i] = new ChildTransformArbiter.Lease();
            for (int step = 0; step < steps; step++) {
                final int index = random.nextInt(tokens.length);
                final int hostIndex = random.nextInt(hosts.length);
                final int rowIndex = random.nextInt(rows.length);
                final int op = random.nextInt(10);
                final ChildTransformArbiter host = hosts[hostIndex];
                final Object row = rows[rowIndex];
                random.recordOp(
                        step,
                        "token=" + index + " host=" + hostIndex + " row=" + rowIndex + " op=" + op);
                if (op < 2) {
                    if (op == 0) host.clearAllLeases();
                    else host.releaseLeasesForTarget(row);
                    for (int i = 0; i < active.length; i++) {
                        if (active[i] == host && (op == 0 || target[i] == row)) active[i] = null;
                    }
                } else if (op < 4) {
                    tokens[index].release();
                    active[index] = null;
                } else {
                    active[index] = host;
                    target[index] = row;
                    owner[index] =
                            random.nextBoolean()
                                    ? ChildTransformArbiter.OWNER_CARD_DECK
                                    : ChildTransformArbiter.OWNER_ITEM_GESTURE;
                    tokens[index].claim(
                            host, row, owner[index], ChildTransformArbiter.PROP_TRANSLATION);
                }
                for (final ChildTransformArbiter current : hosts) {
                    boolean empty = true;
                    for (final Object child : rows) {
                        int expected = ChildTransformArbiter.OWNER_NONE;
                        for (int i = 0; i < active.length; i++) {
                            if (active[i] == current && target[i] == child)
                                expected = Math.max(expected, owner[i]);
                        }
                        assertEquals(expected, current.activeLeaseOwner(child));
                        empty &= expected == ChildTransformArbiter.OWNER_NONE;
                    }
                    assertEquals(empty, current.isPlainListBypass());
                }
            }
        }
    }

    private static final class ControllerCase implements SeedCase, OnItemGestureListener {
        @Override
        public void run(final Session random, final int steps) {
            final AbstractAdapterView<FixedRowsAdapter, View> host =
                    new ListView<>(RuntimeEnvironment.getApplication());
            host.setAdapter(new FixedRowsAdapter(8, 200, 100, true));
            ParchmentViewTestFixtures.layoutExactly(host, 200, 400);
            host.setOnItemGestureListener(this);
            try (final DragRangeSelectController lasso =
                    DragRangeSelectController.attach(host, null)) {
                for (int step = 0; step < steps; step++) {
                    if (random.nextBoolean()) {
                        final int anchor = random.nextInt(host.getCount());
                        final int end = random.nextInt(host.getCount());
                        final boolean interrupt = random.nextBoolean();
                        final boolean sendKey = !interrupt || random.nextBoolean();
                        final boolean commit = sendKey && random.nextBoolean();
                        random.recordOp(
                                step,
                                "lasso="
                                        + anchor
                                        + ".."
                                        + end
                                        + " commit="
                                        + commit
                                        + " key="
                                        + sendKey
                                        + " interrupt="
                                        + interrupt);
                        final boolean[] before = new boolean[host.getCount()];
                        for (int i = 0; i < before.length; i++) before[i] = host.isItemChecked(i);
                        lasso.startSelection(anchor);
                        lasso.updateSelection(random.nextInt(before.length));
                        lasso.updateSelection(end);
                        assertTrue(lasso.isActive());
                        final int key = commit ? KeyEvent.KEYCODE_ENTER : KeyEvent.KEYCODE_ESCAPE;
                        if (sendKey) {
                            assertTrue(
                                    lasso.onHostKeyEvent(
                                            new KeyEvent(KeyEvent.ACTION_DOWN, key),
                                            host.mNavigation));
                        }
                        if (interrupt) {
                            host.extensions()
                                    .dispatchHostEvent(
                                            HostLifecycleHub.EVENT_INTERACTION_CANCELLED);
                        }
                        final KeyEvent up = new KeyEvent(KeyEvent.ACTION_UP, key);
                        assertEquals(!interrupt, lasso.onHostKeyEvent(up, host.mNavigation));
                        assertFalse(lasso.onHostKeyEvent(up, host.mNavigation));
                        for (int i = 0; i < before.length; i++) {
                            final boolean changed =
                                    commit
                                            && i >= Math.min(anchor, end)
                                            && i <= Math.max(anchor, end);
                            assertEquals(
                                    changed ? !before[anchor] : before[i], host.isItemChecked(i));
                        }
                    } else {
                        final int action = random.nextInt(4);
                        random.recordOp(step, "keyboard drag cancel=" + action);
                        final ItemGestures gestures = host.mItemGestures;
                        final View row = host.sceneLayout().getViewForPosition(0);
                        final float z = row.getTranslationZ();
                        assertTrue(gestures.pickUpFromKeyboard(row));
                        assertEquals(
                                ChildTransformArbiter.OWNER_ITEM_GESTURE,
                                host.transformArbiter().activeLeaseOwner(row));
                        final int key = KeyEvent.KEYCODE_DPAD_DOWN;
                        assertTrue(
                                gestures.onHostKeyEvent(
                                        new KeyEvent(KeyEvent.ACTION_DOWN, key), host.mNavigation));
                        if (action == 0) gestures.cancel();
                        else if (action == 1)
                            host.extensions().dispatchHostEvent(HostLifecycleHub.EVENT_DETACHED);
                        else if (action == 2)
                            host.extensions().dispatchHostEvent(HostLifecycleHub.EVENT_STOP_SCROLL);
                        else {
                            host.setOnItemGestureListener(null);
                            host.setOnItemGestureListener(this);
                        }
                        assertFalse(
                                gestures.onHostKeyEvent(
                                        new KeyEvent(KeyEvent.ACTION_UP, key), host.mNavigation));
                        assertEquals(z, row.getTranslationZ(), 0f);
                    }
                    assertFalse(lasso.isActive());
                    assertTrue(host.transformArbiter().isPlainListBypass());
                }
            }
        }

        @Override
        public boolean canDrag(final int position) {
            return true;
        }

        @Override
        public boolean canSwipe(final int position, final int direction) {
            return false;
        }

        @Override
        public boolean onMove(final int from, final int to) {
            return false;
        }

        @Override
        public boolean onSwipe(final int position, final int direction) {
            return false;
        }
    }
}
