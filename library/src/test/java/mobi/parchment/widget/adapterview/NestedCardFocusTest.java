// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import java.time.Duration;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
public final class NestedCardFocusTest {
    private static final int SIZE = 240;
    private static final int ROW = 60;
    private static final int DISTANCE = 2 * ROW + ROW / 2;
    private ActivityController<Activity> mController;
    private AbstractAdapterView<Cards, View> mList;
    private View mRail;

    @Before
    public void mount() {
        mController = Robolectric.buildActivity(Activity.class);
        final Activity activity = mController.setup().visible().windowFocusChanged(true).get();
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        mList = new ListView<>(activity, Orientation.vertical, SnapPosition.start);
        mList.setAdapter(new Cards());
        ParchmentViewTestFixtures.mountAndLayout(root, mList, SIZE, SIZE);
        mRail = new View(activity);
        mRail.setFocusable(true);
        root.addView(mRail, 0, new FrameLayout.LayoutParams(ROW, ROW));
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(mList.isInTouchMode()).isFalse();
        assertThat(mRail.requestFocus()).isTrue();
    }

    @After
    public void close() {
        ParchmentViewTestFixtures.closeActivity(mController);
    }

    @Test
    @Config(sdk = {24, 36})
    public void restoringFocusSkipsBothActionsOnTheCulledCard() {
        try (final CardDeckTouchController deck = new CardDeckTouchController()) {
            deck.attach(mList);
            final View action = action(0, 1);
            assertThat(action.requestFocus()).isTrue();
            hideCard(0);
            assertThat(mList.findFocus()).isSameAs(action);
            assertThat(action.isShown()).isTrue();
            assertThat(mList.getFocusables(View.FOCUS_FORWARD))
                    .doesNotContain(action(0, 0), action)
                    .contains(action(1, 0), action(1, 1));
            assertThat(mList.restoreDefaultFocus()).isTrue();
            assertThat(mList.findFocus()).isIn(action(1, 0), action(1, 1));
        }
    }

    @Test
    @Config(sdk = {24, 36})
    public void aRememberedShelfActionCannotRestoreFocusToACulledCard() {
        new ShelfStateStore().bind(42L, mList, mList.getAdapter());
        ParchmentViewTestFixtures.layoutExactly(mList, SIZE, SIZE);
        final View action = action(0, 1);
        action.setId(View.generateViewId());
        assertThat(action.requestFocus()).isTrue();
        assertThat(mList.sceneLayout().mFocus.hasRememberedShelfFocus()).isTrue();
        hideCard(0);
        assertThat(mList.restoreDefaultFocus()).isTrue();
        assertThat(mList.findFocus()).isIn(action(1, 0), action(1, 1));
    }

    @Test
    public void androidDefaultActionCannotKeepFocusOnACulledCard() {
        final View action = action(0, 1);
        action.setFocusedByDefault(true);
        assertThat(action.requestFocus()).isTrue();
        hideCard(0);
        assertThat(mList.restoreDefaultFocus()).isTrue();
        assertThat(mList.findFocus()).isIn(action(1, 0), action(1, 1));
    }

    @Test
    public void androidDefaultActionOnAVisibleCardStillWins() {
        final View action = action(2, 1);
        action.setFocusedByDefault(true);
        hideCard(0);
        assertThat(mList.restoreDefaultFocus()).isTrue();
        assertThat(mList.findFocus()).isSameAs(action);
    }

    @Test
    public void restoringFocusPreservesTheSecondActionOnAVisibleCard() {
        try (final CardDeckTouchController deck = new CardDeckTouchController()) {
            deck.attach(mList);
            final View action = action(0, 1);
            assertThat(action.requestFocus()).isTrue();
            hideCard(1);
            assertThat(mList.restoreDefaultFocus()).isTrue();
            assertThat(mList.findFocus()).isSameAs(action);
        }
    }

    @Test
    public void scrollingPastTheFocusedActionSkipsTheCulledNeighbor() {
        assertThat(action(1, 1).requestFocus()).isTrue();
        hideCard(2);
        assertThat(mList.scrollByPixels(DISTANCE)).isEqualTo(DISTANCE);
        verifyAfterScroll(2, 2, 3);
    }

    @Test
    public void scrollingBackPastTheFocusedActionSkipsTheCulledNeighbor() {
        mList.scrollToPositionWithOffset(6, 0);
        ParchmentViewTestFixtures.layoutExactly(mList, SIZE, SIZE);
        assertThat(action(9, 1).requestFocus()).isTrue();
        hideCard(7);
        assertThat(mList.scrollByPixels(-DISTANCE)).isEqualTo(-DISTANCE);
        verifyAfterScroll(3, 7, 6);
    }

    private void verifyAfterScroll(final int first, final int hidden, final int expected) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50));
        assertThat(mList.getFirstVisiblePosition()).isEqualTo(first);
        assertThat(mRail.isFocused()).isFalse();
        assertThat(mList.mMotionHost.mHitTestRouter.isMotionCulledChild(card(hidden))).isTrue();
        assertThat(mList.findFocus()).isIn(action(expected, 0), action(expected, 1));
    }

    private void hideCard(final int position) {
        final SpatialMotionPolicy policy =
                (pose, out) -> out.setVisible(pose.getPosition() != position);
        mList.setItemMotionPolicy(policy);
        assertThat(mList.mMotionHost.mHitTestRouter.isMotionCulledChild(card(position))).isTrue();
    }

    private ViewGroup card(final int position) {
        return (ViewGroup) mList.sceneLayout().getViewForPosition(position);
    }

    private View action(final int position, final int index) {
        return card(position).getChildAt(index);
    }

    private static final class Cards extends BaseAdapter {
        @Override
        public int getCount() {
            return 20;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            if (convertView != null) return convertView;
            final LinearLayout row = new LinearLayout(parent.getContext());
            row.setLayoutParams(new ViewGroup.LayoutParams(SIZE, ROW));
            for (int i = 0; i < 2; i++) {
                final View action = new View(parent.getContext());
                action.setFocusable(true);
                row.addView(action, SIZE / 2, ROW);
            }
            return row;
        }
    }

    @Test
    public void confirmCannotClickAHiddenButtonBeforeFocusRestoration() {
        final View button = action(0, 1);
        final RecordedClicks clicks = new RecordedClicks();
        button.setOnClickListener(clicks);
        assertThat(button.requestFocus()).isTrue();
        hideCard(0);
        confirm();
        assertThat(clicks.mCount).isZero();
    }

    @Test
    public void confirmCannotClickAHiddenRowBeforeFocusRestoration() {
        final RecordedClicks clicks = new RecordedClicks();
        mList.setOnItemClickListener(clicks);
        assertThat(action(0, 1).requestFocus()).isTrue();
        hideCard(0);
        confirm();
        assertThat(clicks.mCount).isZero();
    }

    @Test
    public void confirmStillClicksTheVisibleButtonAfterRestoration() {
        final RecordedClicks clicks = new RecordedClicks();
        action(1, 0).setOnClickListener(clicks);
        action(1, 1).setOnClickListener(clicks);
        assertThat(action(0, 1).requestFocus()).isTrue();
        hideCard(0);
        assertThat(mList.restoreDefaultFocus()).isTrue();
        confirm();
        assertThat(clicks.mCount).isOne();
    }

    @Test
    public void hidingThePressedButtonWhileConfirmIsHeldCancelsItsClick() {
        final View button = action(0, 1);
        final RecordedClicks clicks = new RecordedClicks();
        button.setOnClickListener(clicks);
        assertThat(button.requestFocus()).isTrue();
        sendConfirm(KeyEvent.ACTION_DOWN);
        assertThat(button.isPressed()).isTrue();
        hideCard(0);
        sendConfirm(KeyEvent.ACTION_UP);
        assertThat(clicks.mCount).isZero();
        assertThat(button.isPressed()).isFalse();
    }

    private void confirm() {
        sendConfirm(KeyEvent.ACTION_DOWN);
        sendConfirm(KeyEvent.ACTION_UP);
    }

    private void sendConfirm(final int action) {
        final long down = 1000L;
        final long time = action == KeyEvent.ACTION_DOWN ? down : down + 100L;
        mList.dispatchKeyEvent(new KeyEvent(down, time, action, KeyEvent.KEYCODE_DPAD_CENTER, 0));
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static final class RecordedClicks
            implements View.OnClickListener, AdapterView.OnItemClickListener {
        private int mCount;

        @Override
        public void onClick(final View view) {
            mCount++;
        }

        @Override
        public void onItemClick(
                final AdapterView<?> parent, final View view, final int position, final long id) {
            mCount++;
        }
    }
}
