// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.widget.adapterview.CardDeckTouchController.DismissedCard;
import mobi.parchment.widget.adapterview.CardDeckTouchController.SwipeDirection;
import mobi.parchment.widget.adapterview.SharedTestAdapters.FixedRows;
import mobi.parchment.widget.adapterview.SharedTestViews.HorizontalListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "mdpi")
public final class CardDeckEngineAndControllerTest {

    private ActivityController<Activity> mController;
    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mController = Robolectric.buildActivity(Activity.class).setup();
        mActivity = mController.get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
    }

    @After
    public void tearDown() {
        ParchmentViewTestFixtures.closeActivity(mController);
    }

    @Test
    public void dismissedCardEqualsAndControllerParameterValidationCoverAllEdges() {
        final DismissedCard a = new DismissedCard(1, 10L, SwipeDirection.LEFT);
        final DismissedCard same = new DismissedCard(1, 10L, SwipeDirection.LEFT);
        assertThat(a.equals(a)).isTrue();
        assertThat(a.equals(same)).isTrue();
        assertThat(a.hashCode()).isEqualTo(same.hashCode());
        assertThat(a.equals(null)).isFalse();
        assertThat(a.equals("card")).isFalse();
        assertThat(a).isNotEqualTo(new DismissedCard(2, 10L, SwipeDirection.LEFT));
        assertThat(a).isNotEqualTo(new DismissedCard(1, 20L, SwipeDirection.LEFT));
        assertThat(a).isNotEqualTo(new DismissedCard(1, 10L, SwipeDirection.RIGHT));
        assertThat(a.toString()).contains("LEFT");

        final CardDeckTouchController deck = new CardDeckTouchController();
        assertThatIllegalArgumentException().isThrownBy(() -> deck.setDismissThresholdFraction(0f));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> deck.setDismissThresholdFraction(1.1f));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> deck.setDismissThresholdFraction(Float.NaN));
        assertThatIllegalArgumentException().isThrownBy(() -> deck.setMaxTiltDegrees(-1f));
        assertThatIllegalArgumentException().isThrownBy(() -> deck.setMaxTiltDegrees(91f));
        assertThatIllegalArgumentException().isThrownBy(() -> deck.setMaxTiltDegrees(Float.NaN));
        assertThatIllegalArgumentException().isThrownBy(() -> deck.setUnderlyingScaleStep(-0.1f));
        assertThatIllegalArgumentException().isThrownBy(() -> deck.setUnderlyingScaleStep(0.6f));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> deck.setUnderlyingScaleStep(Float.NaN));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> deck.setDismissVelocityThresholdPxPerSecond(0f));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> deck.setDismissVelocityThresholdPxPerSecond(Float.NaN));

        deck.setDismissThresholdFraction(0.35f);
        deck.setMaxTiltDegrees(12f);
        deck.setUnderlyingScaleStep(0.06f);
        deck.setDismissVelocityThresholdPxPerSecond(1200f);
        assertThat(CardDeckTouchController.toSwipeDirection(-1)).isEqualTo(SwipeDirection.NONE);
        assertThat(CardDeckTouchController.toSwipeDirection(99)).isEqualTo(SwipeDirection.NONE);
        assertThat(deck.resolveItemId(0)).isEqualTo(AbstractAdapterView.INVALID_ROW_ID);
    }

    @Test
    public void accessibilityKeyboardFocusTransferAndControllerSwapCoverAllBranches() {
        final HorizontalListView host = new HorizontalListView(mActivity);
        host.setItemMotionPolicy(CardTransformPresets.coverFlow3D());
        host.setAdapter(FixedRows.stable(8, 160, 160).withContext(mActivity).withFocusable(true));
        host.setFocusable(true);
        mount(host, 320, 200);
        setTouchMode(host, false);

        final CardDeckTouchController deck = new CardDeckTouchController();
        // Detached accessibility / touch / key guards return cleanly.
        final AccessibilityNodeInfo emptyInfo = new AccessibilityNodeInfo();
        deck.populateAccessibilityNodeInfo(emptyInfo);
        assertThat(deck.performAccessibilityAction(AccessibilityNodeInfo.ACTION_DISMISS)).isFalse();
        assertThat(
                        deck.handleHostKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)))
                .isFalse();

        deck.attach(host);
        // Re-attaching to same host is a no-op.
        deck.attach(host);
        deck.setAllowedDirections(true, true, true, true);

        // Populate a11y actions when enabled vs disabled.
        final AccessibilityNodeInfo info = new AccessibilityNodeInfo();
        deck.populateAccessibilityNodeInfo(info);
        assertThat(info.getActionList()).isNotEmpty();

        host.setEnabled(false);
        assertThat(deck.performAccessibilityAction(AccessibilityNodeInfo.ACTION_DISMISS)).isFalse();
        assertThat(
                        deck.handleHostKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)))
                .isFalse();
        host.setEnabled(true);

        // Perform each directional a11y dismiss, ACTION_DISMISS, and undo action.
        assertThat(deck.performAccessibilityAction(deck.getDismissActionId(SwipeDirection.LEFT)))
                .isTrue();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400));
        assertThat(deck.performAccessibilityAction(deck.getDismissActionId(SwipeDirection.UP)))
                .isTrue();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400));
        assertThat(deck.performAccessibilityAction(AccessibilityNodeInfo.ACTION_DISMISS)).isTrue();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400));
        assertThat(deck.performAccessibilityAction(deck.getUndoActionId())).isTrue();
        assertThat(deck.performAccessibilityAction(999_999)).isFalse();

        // Keyboard controls: UP/DOWN/LEFT/RIGHT/BUTTON_X/BUTTON_B/DEL/repeat/modifiers/unknown.
        assertThat(deck.handleHostKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_A)))
                .isFalse();
        assertThat(
                        deck.handleHostKeyEvent(
                                new KeyEvent(
                                        0L,
                                        0L,
                                        KeyEvent.ACTION_DOWN,
                                        KeyEvent.KEYCODE_DPAD_LEFT,
                                        0,
                                        KeyEvent.META_CTRL_ON)))
                .isFalse();
        assertThat(
                        deck.handleHostKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_X)))
                .isTrue();
        assertThat(
                        deck.handleHostKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_X)))
                .isTrue();
        assertThat(
                        deck.handleHostKeyEvent(
                                new KeyEvent(
                                        0L,
                                        0L,
                                        KeyEvent.ACTION_DOWN,
                                        KeyEvent.KEYCODE_DPAD_RIGHT,
                                        1)))
                .isTrue();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400));

        assertThat(
                        deck.handleHostKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
                .isTrue();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400));

        // Undo via KEYCODE_DEL and KEYCODE_BUTTON_B.
        assertThat(
                        deck.handleHostKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL)))
                .isTrue();
        assertThat(deck.handleHostKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL)))
                .isTrue();
        assertThat(
                        deck.handleHostKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_B)))
                .isTrue();

        // Keyboard disabled ignores key events.
        deck.setKeyboardControlEnabled(false);
        assertThat(
                        deck.handleHostKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)))
                .isFalse();
        deck.setKeyboardControlEnabled(true);

        // Focused EditText inside an adapter item suppresses keyboard deck control.
        final HorizontalListView editorHost = new HorizontalListView(mActivity);
        editorHost.setAdapter(
                new android.widget.BaseAdapter() {
                    @Override
                    public int getCount() {
                        return 1;
                    }

                    @Override
                    public Object getItem(final int position) {
                        return Integer.valueOf(position);
                    }

                    @Override
                    public long getItemId(final int position) {
                        return position;
                    }

                    @Override
                    public View getView(
                            final int position,
                            final View convertView,
                            final android.view.ViewGroup parent) {
                        final EditText et = new EditText(mActivity);
                        et.setLayoutParams(new android.view.ViewGroup.LayoutParams(160, 160));
                        et.setFocusable(true);
                        et.setFocusableInTouchMode(true);
                        return et;
                    }
                });
        mount(editorHost, 320, 200);
        final CardDeckTouchController editorDeck = new CardDeckTouchController();
        editorDeck.attach(editorHost);
        final View editorView = editorHost.getChildAt(0);
        assertThat(editorView).isNotNull();
        editorView.requestFocus();
        assertThat(
                        editorDeck.handleHostKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)))
                .isFalse();
        editorDeck.detach();
        mount(host, 320, 200);

        // transferFocusToCard with preferred, excluded, and non-focusable fallback to host.
        final View card0 = host.getChildAt(0);
        final View card1 = host.getChildAt(1);
        deck.transferFocusToCard(host, card0, card1);
        deck.transferFocusToCard(host, card0, card0);
        setTouchMode(host, true);
        deck.transferFocusToCard(host, null, null);
        setTouchMode(host, false);

        // Swapping in a second controller cleanly detaches the previous controller.
        final AbstractAdapterView<?, ?> hostView = host;
        final CardDeckTouchController second = new CardDeckTouchController();
        second.attach(host);
        assertThat(hostView.mCardDeckController).isSameAs(second);
        second.detach();
        assertThat(hostView.mCardDeckController).isNull();
    }

    @Test
    public void engineCoversTouchSnapBackRegrabMultiPointerHostEventsAndBringToFront() {
        final HorizontalListView host = new HorizontalListView(mActivity);
        host.setAdapter(FixedRows.stable(10, 200, 180).withContext(mActivity).withFocusable(true));
        host.setFocusable(true);
        mount(host, 320, 200);

        final List<SwipeDirection> progressDirs = new ArrayList<>();
        final CardDeckTouchController deck = new CardDeckTouchController();
        deck.setDismissVelocityThresholdPxPerSecond(5000f);
        deck.setOnSwipeProgressListener((pos, px, py, dir) -> progressDirs.add(dir));
        deck.attach(host);

        // Small slow horizontal drag below dismiss threshold -> release starts snap-back animation.
        final View front = deck.findCardInZOrder(null);
        assertThat(front).isNotNull();
        final float cx = (front.getLeft() + front.getRight()) * 0.5f;
        final float cy = (front.getTop() + front.getBottom()) * 0.5f;

        dispatchTouch(deck, 0L, 0L, MotionEvent.ACTION_DOWN, cx, cy);
        assertThat(dispatchTouch(deck, 0L, 100L, MotionEvent.ACTION_MOVE, cx + 25f, cy)).isTrue();
        // Multi-pointer DOWN and non-primary POINTER_UP during drag.
        final MotionEvent ptrDown =
                multiPointerEvent(
                        0L, 150L, MotionEvent.ACTION_POINTER_DOWN, 1, cx + 25f, cy, cx + 50f, cy);
        final MotionEvent ptrUp =
                multiPointerEvent(
                        0L, 180L, MotionEvent.ACTION_POINTER_UP, 1, cx + 25f, cy, cx + 50f, cy);
        try {
            deck.onHostTouchEvent(ptrDown);
            deck.onHostTouchEvent(ptrUp);
        } finally {
            ptrDown.recycle();
            ptrUp.recycle();
        }
        assertThat(dispatchTouch(deck, 0L, 250L, MotionEvent.ACTION_UP, cx + 25f, cy)).isTrue();

        // While snapping back, touching the active card re-grabs it immediately into
        // STATE_DRAGGING!
        assertThat(dispatchTouch(deck, 260L, 260L, MotionEvent.ACTION_DOWN, cx + 25f, cy)).isTrue();
        // Cancel starts snap-back; cancelActiveInteraction restores card and emits neutral
        // progress.
        assertThat(dispatchTouch(deck, 260L, 270L, MotionEvent.ACTION_CANCEL, cx + 25f, cy))
                .isTrue();
        assertThat(progressDirs).contains(SwipeDirection.RIGHT);
        deck.mEngine.cancelActiveInteraction();
        assertThat(progressDirs).contains(SwipeDirection.NONE);

        // Host lifecycle events: LAYOUT_COMPLETE, MOTION_POLICY_CHANGED, WINDOW_FOCUS_LOST,
        // GRID_REFLOW, STOP_SCROLL.
        final CardDeckEngine engine = deck.mEngine;
        assertThat(deck.bringToFront(-1)).isFalse();
        assertThat(deck.bringToFront(99)).isFalse();
        host.requestFocus();
        assertThat(deck.bringToFront(2)).isTrue();
        engine.onHostEvent(HostLifecycleHub.EVENT_LAYOUT_COMPLETE);
        engine.onHostEvent(HostLifecycleHub.EVENT_MOTION_POLICY_CHANGED);
        engine.onHostEvent(HostLifecycleHub.EVENT_WINDOW_FOCUS_LOST);
        engine.onHostEvent(HostLifecycleHub.EVENT_GRID_REFLOW);
        engine.onHostEvent(HostLifecycleHub.EVENT_STOP_SCROLL);

        // onItemsUpdated structural vs non-structural.
        engine.onItemsUpdated(
                new AdapterUpdate() {
                    @Override
                    public boolean changesStructure() {
                        return false;
                    }

                    @Override
                    public int mapPosition(final int previous) {
                        return previous;
                    }

                    @Override
                    public Object payloadAt(final int position) {
                        return UNCHANGED;
                    }
                });
        engine.onItemsUpdated(
                new AdapterUpdate() {
                    @Override
                    public boolean changesStructure() {
                        return true;
                    }

                    @Override
                    public int mapPosition(final int previous) {
                        return previous;
                    }

                    @Override
                    public Object payloadAt(final int position) {
                        return UNCHANGED;
                    }
                });

        // Start dismiss and remove nextCard / activeCard via onChildRemoved.
        assertThat(deck.dismiss(SwipeDirection.RIGHT)).isTrue();
        if (engine.mNextCard != null) {
            engine.onChildRemoved(engine.mNextCard);
        }
        if (engine.mActiveCard != null) {
            engine.onChildRemoved(engine.mActiveCard);
        }
        assertThat(deck.dismiss(SwipeDirection.NONE)).isFalse();

        // Detach restores any parked cards and clears host binding.
        deck.detach();
    }

    private void mount(final View view, final int width, final int height) {
        ParchmentViewTestFixtures.mountAndLayout(mRoot, view, width, height);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static boolean dispatchTouch(
            final CardDeckTouchController deck,
            final long downTime,
            final long eventTime,
            final int action,
            final float x,
            final float y) {
        final MotionEvent ev = MotionEvent.obtain(downTime, eventTime, action, x, y, 0);
        try {
            return deck.onHostTouchEvent(ev);
        } finally {
            ev.recycle();
        }
    }

    private static MotionEvent multiPointerEvent(
            final long downTime,
            final long eventTime,
            final int maskedAction,
            final int pointerIndex,
            final float x0,
            final float y0,
            final float x1,
            final float y1) {
        final MotionEvent.PointerProperties p0 = new MotionEvent.PointerProperties();
        p0.id = 0;
        final MotionEvent.PointerProperties p1 = new MotionEvent.PointerProperties();
        p1.id = 1;
        final MotionEvent.PointerCoords c0 = new MotionEvent.PointerCoords();
        c0.x = x0;
        c0.y = y0;
        final MotionEvent.PointerCoords c1 = new MotionEvent.PointerCoords();
        c1.x = x1;
        c1.y = y1;
        return MotionEvent.obtain(
                downTime,
                eventTime,
                maskedAction | (pointerIndex << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                2,
                new MotionEvent.PointerProperties[] {p0, p1},
                new MotionEvent.PointerCoords[] {c0, c1},
                0,
                0,
                1f,
                1f,
                0,
                0,
                0,
                0);
    }

    private static void setTouchMode(final View view, final boolean inTouchMode) {
        final Object attachInfo = ReflectionHelpers.getField(view, "mAttachInfo");
        if (attachInfo != null) {
            ReflectionHelpers.setField(attachInfo, "mInTouchMode", inTouchMode);
        }
    }
}
