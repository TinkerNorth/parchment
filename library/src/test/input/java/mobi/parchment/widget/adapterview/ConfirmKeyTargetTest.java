// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.FrameLayout;
import java.util.ArrayList;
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
public final class ConfirmKeyTargetTest {
    private static final int SIZE = 240;
    private static final int ROW = 60;
    private static final int CONFIRM = KeyEvent.KEYCODE_BUTTON_A;
    private static final long DOWN = 1000L;
    private final Rows mRows = new Rows();
    private final Activations mActions = new Activations();
    private ActivityController<Activity> mController;
    private ListView<Rows> mList;
    private View mPressed;

    @Before
    public void pressFirstCard() {
        mController = Robolectric.buildActivity(Activity.class);
        final Activity activity = mController.setup().visible().windowFocusChanged(true).get();
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        mList = new ListView<>(activity);
        mList.setAdapter(mRows);
        mList.setOnItemClickListener(mActions);
        mList.setOnItemLongClickListener(mActions);
        ParchmentViewTestFixtures.mountAndLayout(root, mList, SIZE, SIZE);
        mPressed = mList.getChildAt(0);
        assertThat(mPressed.requestFocus()).isTrue();
        assertThat(key(DOWN, KeyEvent.ACTION_DOWN)).isTrue();
        assertThat(mPressed.isPressed()).isTrue();
    }

    @After
    public void close() {
        ParchmentViewTestFixtures.closeActivity(mController);
    }

    @Test
    public void removingThePressedCardCannotActivateItsReplacement() {
        mRows.removeFirst();
        ParchmentViewTestFixtures.layoutExactly(mList, SIZE, SIZE);
        assertThat(mList.getItemIdAtPosition(0)).isEqualTo(2L);
        releaseOver(0);
    }

    @Test
    public void aRemovalBeforeLayoutCannotDeliverThePressToTheNextId() {
        mRows.removeFirst();
        assertThat(mList.getItemIdAtPosition(0)).isEqualTo(2L);
        assertThat(key(DOWN, KeyEvent.ACTION_UP)).isTrue();
        assertThat(mActions.mClicks).isEmpty();
        assertThat(mPressed.isPressed()).isFalse();
    }

    @Test
    public void movingFocusWhileHoldingConfirmCancelsThePress() {
        releaseOver(1);
    }

    @Test
    public void scrollingAwayCannotRedirectThePressToTheNewlyFocusedCard() {
        mList.scrollToPositionWithOffset(12, 0);
        ParchmentViewTestFixtures.layoutExactly(mList, SIZE, SIZE);
        assertThat(mList.getFirstVisiblePosition()).isEqualTo(12);
        releaseOver(12);
    }

    @Test
    public void rebindingTheSameViewAndIdCancelsItsPreviousAction() {
        mRows.mVersion++;
        mRows.notifyItemRangeChanged(0, 1, null);
        ParchmentViewTestFixtures.layoutExactly(mList, SIZE, SIZE);
        assertThat(mList.getChildAt(0)).isSameAs(mPressed);
        assertThat(mPressed.getTag()).isEqualTo(1);
        releaseOver(0);
    }

    @Test
    public void anUnhandledLongPressCannotTurnIntoAClickOnAnotherCard() {
        declineLongPress();
        releaseOver(1);
    }

    @Test
    public void anUnhandledLongPressStillClicksTheOriginalUnchangedCard() {
        declineLongPress();
        assertThat(key(DOWN, KeyEvent.ACTION_UP)).isTrue();
        assertThat(mActions.mClicks).containsExactly(1L);
    }

    private void declineLongPress() {
        final KeyEvent repeat =
                new KeyEvent(
                        DOWN,
                        DOWN + 500L,
                        KeyEvent.ACTION_DOWN,
                        CONFIRM,
                        1,
                        0,
                        -1,
                        0,
                        KeyEvent.FLAG_LONG_PRESS);
        assertThat(mList.dispatchKeyEvent(repeat)).isTrue();
        assertThat(mActions.mLongClicks).containsExactly(1L);
    }

    private void releaseOver(final int position) {
        final View current = mList.sceneLayout().getViewForPosition(position);
        assertThat(current.requestFocus()).isTrue();
        assertThat(key(DOWN, KeyEvent.ACTION_UP)).isTrue();
        assertThat(mActions.mClicks).isEmpty();
        assertThat(mPressed.isPressed()).isFalse();
        assertThat(current.isPressed()).isFalse();
        final long fresh = DOWN + 1000L;
        assertThat(key(fresh, KeyEvent.ACTION_DOWN)).isTrue();
        assertThat(key(fresh, KeyEvent.ACTION_UP)).isTrue();
        assertThat(mActions.mClicks).containsExactly(mRows.getItemId(position));
    }

    private boolean key(final long down, final int action) {
        return mList.dispatchKeyEvent(
                new KeyEvent(
                        down,
                        action == KeyEvent.ACTION_DOWN ? down : down + 600L,
                        action,
                        CONFIRM,
                        0));
    }

    private static final class Activations
            implements AdapterView.OnItemClickListener, AdapterView.OnItemLongClickListener {
        private final List<Long> mClicks = new ArrayList<>();
        private final List<Long> mLongClicks = new ArrayList<>();

        @Override
        public void onItemClick(
                final AdapterView<?> parent, final View view, final int position, final long id) {
            mClicks.add(id);
        }

        @Override
        public boolean onItemLongClick(
                final AdapterView<?> parent, final View view, final int position, final long id) {
            mLongClicks.add(id);
            return false;
        }
    }

    private static final class Rows extends IncrementalAdapter {
        private int mRemoved;
        private int mVersion;

        void removeFirst() {
            mRemoved++;
            notifyItemRangeRemoved(0, 1);
        }

        @Override
        public int getCount() {
            return 24 - mRemoved;
        }

        @Override
        public Long getItem(final int position) {
            return getItemId(position);
        }

        @Override
        public long getItemId(final int position) {
            return position + 1L + mRemoved;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View row = convertView != null ? convertView : new View(parent.getContext());
            row.setFocusableInTouchMode(true);
            row.setLayoutParams(new ViewGroup.LayoutParams(SIZE, ROW));
            row.setTag(mVersion);
            return row;
        }
    }

    @Test
    public void hideShowWhileHeld() {
        mList.setVisibility(View.INVISIBLE);
        mList.setVisibility(View.VISIBLE);
        assertThat(mPressed.requestFocus()).isTrue();
        releaseExpectNoClick();
    }

    @Test
    public void loseWindowVisibilityWhileHeld() {
        mList.dispatchWindowVisibilityChanged(View.GONE);
        mList.dispatchWindowVisibilityChanged(View.VISIBLE);
        releaseExpectNoClick();
    }

    @Test
    public void cancelPendingWhileHeld() {
        mList.cancelPendingInputEvents();
        releaseExpectNoClick();
    }

    @Test
    public void leaveAndReturnBeforeRelease() {
        assertThat(mList.getChildAt(1).requestFocus()).isTrue();
        assertThat(mPressed.requestFocus()).isTrue();
        releaseExpectNoClick();
    }

    @Test
    public void secondDeviceUpCannotCompleteFirstPress() {
        mList.dispatchKeyEvent(
                new KeyEvent(
                        DOWN - 10,
                        DOWN + 100,
                        KeyEvent.ACTION_UP,
                        CONFIRM,
                        0,
                        0,
                        42,
                        0,
                        0,
                        InputDevice.SOURCE_GAMEPAD));
        assertThat(mActions.mClicks).isEmpty();
        key(DOWN, KeyEvent.ACTION_UP);
        assertThat(mActions.mClicks).containsExactly(1L);
    }

    @Test
    public void twoControllerDownsThenOlderUpCannotActivateNewerTarget() {
        assertThat(mList.getChildAt(1).requestFocus()).isTrue();
        assertThat(
                        mList.dispatchKeyEvent(
                                new KeyEvent(
                                        DOWN + 50,
                                        DOWN + 50,
                                        KeyEvent.ACTION_DOWN,
                                        CONFIRM,
                                        0,
                                        0,
                                        42,
                                        0,
                                        0,
                                        InputDevice.SOURCE_GAMEPAD)))
                .isTrue();
        key(DOWN, KeyEvent.ACTION_UP);
        assertThat(mActions.mClicks).isEmpty();
        mList.dispatchKeyEvent(
                new KeyEvent(
                        DOWN + 50,
                        DOWN + 700,
                        KeyEvent.ACTION_UP,
                        CONFIRM,
                        0,
                        0,
                        42,
                        0,
                        0,
                        InputDevice.SOURCE_GAMEPAD));
        assertThat(mActions.mClicks).containsExactly(2L);
    }

    @Test
    public void secondDeviceLongPressCannotActivateNewerTarget() {
        assertThat(mList.getChildAt(1).requestFocus()).isTrue();
        assertThat(
                        mList.dispatchKeyEvent(
                                new KeyEvent(
                                        DOWN + 50,
                                        DOWN + 50,
                                        KeyEvent.ACTION_DOWN,
                                        CONFIRM,
                                        0,
                                        0,
                                        42,
                                        0,
                                        0,
                                        InputDevice.SOURCE_GAMEPAD)))
                .isTrue();
        mList.dispatchKeyEvent(
                new KeyEvent(
                        DOWN,
                        DOWN + 500,
                        KeyEvent.ACTION_DOWN,
                        CONFIRM,
                        1,
                        0,
                        -1,
                        0,
                        KeyEvent.FLAG_LONG_PRESS));
        assertThat(mActions.mLongClicks).isEmpty();
    }

    @Test
    public void cancelledUpDoesNotClick() {
        mList.dispatchKeyEvent(
                new KeyEvent(
                        DOWN,
                        DOWN + 100,
                        KeyEvent.ACTION_UP,
                        CONFIRM,
                        0,
                        0,
                        -1,
                        0,
                        KeyEvent.FLAG_CANCELED));
        assertThat(mActions.mClicks).isEmpty();
        assertThat(mPressed.isPressed()).isFalse();
    }

    @Test
    public void loseWindowFocusThenReturn() {
        mController.windowFocusChanged(false).windowFocusChanged(true);
        releaseExpectNoClick();
    }

    @Test
    public void disableThenEnableBeforeRelease() {
        mList.setEnabled(false);
        mList.setEnabled(true);
        releaseExpectNoClick();
    }

    private void releaseExpectNoClick() {
        key(DOWN, KeyEvent.ACTION_UP);
        assertThat(mActions.mClicks).isEmpty();
        assertThat(mPressed.isPressed()).isFalse();
    }

    @Test
    public void railRoundTripWhileHoldingConfirm() {
        final View rail = new View(mList.getContext());
        rail.setFocusableInTouchMode(true);
        ((ViewGroup) mList.getParent()).addView(rail, 32, 32);
        assertThat(rail.requestFocus()).isTrue();
        assertThat(mPressed.requestFocus()).isTrue();
        releaseExpectNoClick();
    }
}
