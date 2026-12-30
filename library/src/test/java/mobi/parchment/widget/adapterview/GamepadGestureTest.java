// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;

@RunWith(RobolectricTestRunner.class)
public final class GamepadGestureTest {
    private static final int RIGHT = KeyEvent.KEYCODE_DPAD_RIGHT;
    private static final int CENTER = KeyEvent.KEYCODE_DPAD_CENTER;
    private static final long FIRST = 1000L;
    private ActivityController<Activity> mController;
    private final Cards mCards = new Cards();
    private ListView<Cards> mList;

    @Before
    public void focusFirstCard() {
        mController = Robolectric.buildActivity(Activity.class);
        final Activity activity = mController.setup().visible().windowFocusChanged(true).get();
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        mList = new ListView<>(activity, Orientation.horizontal, SnapPosition.start);
        mList.setAdapter(mCards);
        ParchmentViewTestFixtures.mountAndLayout(root, mList, 500, 100);
        assertThat(mList.getChildAt(0).requestFocus()).isTrue();
    }

    @After
    public void close() {
        ParchmentViewTestFixtures.closeActivity(mController);
    }

    @Test
    public void hatExtendsTheRangeOnceBeforeTheMatchingDpadKey() {
        mList.setMultiSelectEnabled(true);
        try (DragRangeSelectController range = DragRangeSelectController.attach(mList, null)) {
            assertThat(range.onItemLongClick(0)).isTrue();
            assertThat(hat(1f, FIRST)).isTrue();
            assertRange(range, 1);
            assertThat(tap(RIGHT, FIRST + 10)).isTrue();
            assertRange(range, 1);
            hat(0f, FIRST + 20);
            assertThat(hat(1f, FIRST + 100)).isTrue();
            assertRange(range, 2);
        }
    }

    @Test
    public void dpadExtendsTheRangeWithoutThePairedHatMovingFocusAgain() {
        mList.setMultiSelectEnabled(true);
        try (DragRangeSelectController range = DragRangeSelectController.attach(mList, null)) {
            assertThat(range.onItemLongClick(0)).isTrue();
            tap(RIGHT, FIRST);
            assertRange(range, 1);
            assertThat(hat(1f, FIRST + 10)).isTrue();
            assertRange(range, 1);
            hat(0f, FIRST + 20);
            tap(RIGHT, FIRST + 100);
            assertRange(range, 2);
        }
    }

    private void assertRange(final DragRangeSelectController range, final int end) {
        assertThat(range.getCurrentPosition()).isEqualTo(end);
        assertThat(focusedPosition()).isEqualTo(end);
        for (int index = 0; index < mCards.getCount(); index++) {
            assertThat(mList.isItemChecked(index)).isEqualTo(index <= end);
        }
    }

    @Test
    public void hatDismissesOnlyTheTopCardAndDoesNotConsumeAnUnrelatedKeyUp() {
        final float duration =
                Settings.Global.getFloat(
                        mList.getContext().getContentResolver(),
                        Settings.Global.ANIMATOR_DURATION_SCALE,
                        1f);
        Settings.Global.putFloat(
                mList.getContext().getContentResolver(),
                Settings.Global.ANIMATOR_DURATION_SCALE,
                0f);
        mList.setSnapAlignment(SnapAlignment.CENTER);
        mList.setItemMotionPolicy(CardTransformPresets.cardDeckStack());
        ParchmentViewTestFixtures.layoutExactly(mList, 500, 100);
        final List<Long> ids = new ArrayList<>();
        try (CardDeckTouchController deck = new CardDeckTouchController()) {
            deck.setAllowedDirections(true, true, false, false);
            deck.setOnCardDismissedListener((position, id, direction) -> ids.add(id));
            deck.attach(mList);
            assertThat(hat(1f, FIRST)).isTrue();
            assertThat(ids).containsExactly(11L);
            assertThat(tap(RIGHT, FIRST + 10)).isTrue();
            assertThat(ids).containsExactly(11L);
            assertThat(focusedPosition()).isEqualTo(1);
            hat(0f, FIRST + 20);
            tap(RIGHT, FIRST + 100);
            assertThat(ids).containsExactly(11L, 12L);
            assertThat(hat(1f, FIRST + 110)).isTrue();
            assertThat(ids).containsExactly(11L, 12L);
            assertThat(focusedPosition()).isEqualTo(2);
            assertThat(up(RIGHT, FIRST + 150)).isFalse();
        } finally {
            Settings.Global.putFloat(
                    mList.getContext().getContentResolver(),
                    Settings.Global.ANIMATOR_DURATION_SCALE,
                    duration);
        }
    }

    @Test
    public void pairedDirectionsMoveAGrabbedCardOnlyOnceInEitherOrder() {
        mCards.mNotify = true;
        mCards.mIncremental = true;
        grab();
        assertThat(hat(1f, FIRST)).isTrue();
        assertThat(mCards.mMoves).containsExactly(1);
        assertThat(tap(RIGHT, FIRST + 10)).isTrue();
        ParchmentViewTestFixtures.layoutExactly(mList, 500, 100);
        assertThat(mCards.mMoves).containsExactly(1);
        assertThat(focusedPosition()).isEqualTo(1);
        hat(0f, FIRST + 20);
        tap(RIGHT, FIRST + 100);
        assertThat(hat(1f, FIRST + 110)).isTrue();
        ParchmentViewTestFixtures.layoutExactly(mList, 500, 100);
        assertThat(mCards.mMoves).containsExactly(1, 2);
        assertThat(focusedPosition()).isEqualTo(2);
        assertThat(mList.findFocus().getTag()).isEqualTo(11L);
        tap(CENTER, FIRST + 150);
        assertNoLift();
    }

    @Test
    public void repeatedMovesKeepTheGrabbedIdAcrossFullRefresh() {
        moveTwice(false);
    }

    @Test
    public void repeatedMovesKeepTheGrabbedIdAcrossIncrementalNotification() {
        moveTwice(true);
    }

    @Test
    public void aReleaseWithoutAnActualKeyPressCannotEndAPriorHatAction() {
        grab();
        assertThat(hat(1f, FIRST)).isTrue();
        assertThat(up(RIGHT, FIRST + 60)).isFalse();
        assertThat(mCards.mMoves).containsExactly(1);
        tap(CENTER, FIRST + 100);
        assertNoLift();
    }

    @Test
    public void aRefreshOutsideTheMoveReleasesTheGrab() {
        grab();
        mCards.notifyDataSetChanged();
        ParchmentViewTestFixtures.layoutExactly(mList, 500, 100);
        tap(RIGHT, FIRST);
        assertThat(mCards.mMoves).isEmpty();
        assertNoLift();
    }

    @Test
    public void aRefreshThatDidNotMoveTheGrabbedIdEndsReorder() {
        mCards.mDuringMove = mCards::notifyDataSetChanged;
        assertGrabCancelledAfterMove();
    }

    @Test
    public void aReplacementAdapterCannotInheritAGrabEvenWithMatchingIds() {
        mCards.mDuringMove =
                () -> {
                    final Cards replacement = new Cards();
                    replacement.mIds.add(1, replacement.mIds.remove(0));
                    mList.setAdapter(replacement);
                };
        assertGrabCancelledAfterMove();
    }

    private void assertGrabCancelledAfterMove() {
        grab();
        tap(RIGHT, FIRST);
        ParchmentViewTestFixtures.layoutExactly(mList, 500, 100);
        assertNoLift();
        tap(RIGHT, FIRST + 100);
        assertThat(mCards.mMoves).containsExactly(1);
        assertNoLift();
    }

    private void moveTwice(final boolean incremental) {
        mCards.mNotify = true;
        mCards.mIncremental = incremental;
        final List<Long> clicks = new ArrayList<>();
        mList.setOnItemClickListener((parent, view, position, id) -> clicks.add(id));
        grab();
        for (int position = 1; position <= 2; position++) {
            tap(RIGHT, FIRST + position * 100L);
            ParchmentViewTestFixtures.layoutExactly(mList, 500, 100);
            assertThat(mCards.mMoves).hasSize(position);
            assertThat(focusedPosition()).isEqualTo(position);
            assertThat(mList.findFocus().getTag()).isEqualTo(11L);
        }
        tap(CENTER, FIRST + 400);
        assertThat(clicks).isEmpty();
        assertNoLift();
    }

    private void assertNoLift() {
        for (int i = 0; i < mList.getChildCount(); i++) {
            assertThat(mList.getChildAt(i).getTranslationZ()).isZero();
        }
    }

    private void grab() {
        mList.setOnItemGestureListener(mCards);
        final KeyEvent down = new KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, CENTER, 0);
        assertThat(mList.dispatchKeyEvent(down)).isTrue();
        assertThat(mList.onKeyLongPress(CENTER, down)).isTrue();
        up(CENTER, down.getDownTime(), 500L);
    }

    private int focusedPosition() {
        return mList.getPositionForView(mList.findFocus());
    }

    private boolean hat(final float value, final long time) {
        return ParchmentViewTestFixtures.dispatchJoystickAxis(
                mList, MotionEvent.AXIS_HAT_X, value, time);
    }

    private boolean tap(final int keyCode, final long time) {
        assertThat(
                        mList.dispatchKeyEvent(
                                new KeyEvent(time, time, KeyEvent.ACTION_DOWN, keyCode, 0)))
                .isTrue();
        return up(keyCode, time, time + 1);
    }

    private boolean up(final int keyCode, final long time) {
        return up(keyCode, time, time);
    }

    private boolean up(final int keyCode, final long downTime, final long time) {
        return mList.dispatchKeyEvent(new KeyEvent(downTime, time, KeyEvent.ACTION_UP, keyCode, 0));
    }

    private static final class Cards extends IncrementalAdapter implements OnItemGestureListener {
        final List<Long> mIds = new ArrayList<>(Arrays.asList(11L, 12L, 13L, 14L, 15L));
        final List<Integer> mMoves = new ArrayList<>();
        Runnable mDuringMove;
        boolean mNotify;
        boolean mIncremental;

        @Override
        public int getCount() {
            return mIds.size();
        }

        @Override
        public Long getItem(final int position) {
            return mIds.get(position);
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public long getItemId(final int position) {
            return getItem(position);
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View row = convertView == null ? new View(parent.getContext()) : convertView;
            row.setLayoutParams(new ViewGroup.LayoutParams(100, 100));
            row.setFocusable(true);
            row.setTag(getItem(position));
            return row;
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
        public boolean onSwipe(final int position, final int direction) {
            return false;
        }

        @Override
        public boolean onMove(final int from, final int to) {
            mMoves.add(to);
            if (mDuringMove != null) mDuringMove.run();
            if (mNotify) {
                mIds.add(to, mIds.remove(from));
                if (mIncremental) notifyItemRangeMoved(from, to, 1);
                else notifyDataSetChanged();
            }
            return true;
        }
    }

    @Test
    public void visibilityRoundTripCancelsGrab() {
        grabReal();
        mList.setVisibility(View.INVISIBLE);
        mList.setVisibility(View.VISIBLE);
        assertThat(mList.getChildAt(1).requestFocus()).isTrue();
        checkCanceled();
    }

    @Test
    public void windowVisibilityRoundTripCancelsGrab() {
        grabReal();
        mList.dispatchWindowVisibilityChanged(View.GONE);
        mList.dispatchWindowVisibilityChanged(View.VISIBLE);
        checkCanceled();
    }

    @Test
    public void cancelPendingInputCancelsGrab() {
        grabReal();
        mList.cancelPendingInputEvents();
        checkCanceled();
    }

    @Test
    public void disableRoundTripCancelsGrab() {
        grabReal();
        mList.setEnabled(false);
        mList.setEnabled(true);
        checkCanceled();
    }

    @Test
    public void loseWindowFocusCancelsGrab() {
        grabReal();
        mController.windowFocusChanged(false).windowFocusChanged(true);
        checkCanceled();
    }

    @Test
    public void rapidMoveBeforeLayoutPreservesGrab() {
        grabReal();
        tap(RIGHT, FIRST);
        tap(RIGHT, FIRST + 100);
        ParchmentViewTestFixtures.layoutExactly(mList, 500, 100);
        assertThat(mCards.mIds).containsExactly(12L, 13L, 11L, 14L, 15L);
        assertThat(mList.findFocus().getTag()).isEqualTo(11L);
        tap(CENTER, FIRST + 200);
        assertNoLift();
    }

    @Test
    public void focusTransferredToAnotherItem() {
        grabReal();
        assertThat(mList.getChildAt(2).requestFocus()).isTrue();
        checkCanceled();
    }

    @Test
    public void rangeVisibilityRoundTrip() {
        mList.setMultiSelectEnabled(true);
        try (final DragRangeSelectController range =
                DragRangeSelectController.attach(mList, null)) {
            assertThat(range.onItemLongClick(0)).isTrue();
            mList.setVisibility(View.INVISIBLE);
            mList.setVisibility(View.VISIBLE);
            assertThat(mList.getChildAt(1).requestFocus()).isTrue();
            hat(1f, FIRST);
            assertThat(range.isActive()).isFalse();
            assertThat(mList.isItemChecked(0)).isFalse();
        }
    }

    @Test
    public void rangeWindowFocusRoundTrip() {
        mList.setMultiSelectEnabled(true);
        try (final DragRangeSelectController range =
                DragRangeSelectController.attach(mList, null)) {
            assertThat(range.onItemLongClick(0)).isTrue();
            mController.windowFocusChanged(false).windowFocusChanged(true);
            assertThat(mList.getChildAt(1).requestFocus()).isTrue();
            hat(1f, FIRST);
            assertThat(range.isActive()).isFalse();
            assertThat(mList.isItemChecked(0)).isFalse();
        }
    }

    private void grabReal() {
        mCards.mNotify = true;
        mCards.mIncremental = true;
        mList.setOnItemGestureListener(mCards);
        assertThat(mList.dispatchKeyEvent(new KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, CENTER, 0)))
                .isTrue();
        assertThat(
                        mList.dispatchKeyEvent(
                                new KeyEvent(
                                        0L,
                                        500L,
                                        KeyEvent.ACTION_DOWN,
                                        CENTER,
                                        1,
                                        0,
                                        -1,
                                        0,
                                        KeyEvent.FLAG_LONG_PRESS)))
                .isTrue();
        mList.dispatchKeyEvent(new KeyEvent(0L, 510L, KeyEvent.ACTION_UP, CENTER, 0));
        assertThat(mList.getChildAt(0).getTranslationZ()).isPositive();
    }

    private void checkCanceled() {
        hat(1f, FIRST);
        assertThat(mCards.mMoves).isEmpty();
        assertNoLift();
    }
}
