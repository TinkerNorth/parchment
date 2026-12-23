// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Instrumentation;
import android.graphics.Rect;
import android.os.Build;
import android.os.SystemClock;
import android.view.FocusFinder;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.Adapter;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class ShelfKeyboardEdgeInstrumentedTest {
    private static final int CARD = 80;
    private static final int BUTTON = 24;
    private static final int SIZE = 3 * CARD;
    private static final int START = 8;
    private static final int END = 16;
    private static final int CLIP_INSET = 16;
    private static final int PRIMARY = android.R.id.button1;
    private static final int DETAILS = android.R.id.button2;

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mActivity =
            new ActivityScenarioRule<>(HarnessActivity.class);

    private ListView<Adapter> mShelf;
    private ShelfStateStore mStore;
    private Button mBefore;
    private Button mAfter;
    private boolean mVertical;
    private int mPixels;
    private View mTarget;
    private View mFocused;
    private int mCardStart;
    private int mVisible;
    private View.OnFocusChangeListener mOnFocus;

    @Test
    public void tabSkipsTheHiddenButtonOnAPartlyVisibleCard() throws InterruptedException {
        open(LinearLayout.HORIZONTAL, null, 0);
        mActivity.getScenario().onActivity(this::focusThirdPrimary);
        assertSame(mAfter, tab(0));
        mActivity.getScenario().onActivity(this::checkThirdCard);
    }

    @Test
    public void tabReachesTheSameButtonWithOnePixelShowing() throws InterruptedException {
        openThirdButton(null);
        checkTabMotion(23, BUTTON);
    }

    @Test
    public void tabStopsWhenTheWideButtonFillsThePaddedViewport() throws InterruptedException {
        open(LinearLayout.HORIZONTAL, null, 1);
        mActivity.getScenario().onActivity(this::widenThirdButton);
        awaitFrame();
        mActivity.getScenario().onActivity(this::focusThirdPrimary);
        final int viewport = SIZE - START - END;
        checkTabMotion(viewport - 1, viewport);
    }

    private void widenThirdButton(final HarnessActivity activity) {
        final View row = card(3);
        setWidth(row, CARD - BUTTON + SIZE);
        setWidth(row.findViewById(DETAILS), SIZE);
    }

    private static void setWidth(final View view, final int width) {
        final ViewGroup.LayoutParams params = view.getLayoutParams();
        params.width = width;
        view.setLayoutParams(params);
    }

    @Test
    public void tabRevealsTheButtonUpToTheRightClipOfTheShelf() throws InterruptedException {
        open(LinearLayout.HORIZONTAL, null, CLIP_INSET + 1);
        mActivity.getScenario().onActivity(this::clipThirdButtonToOnePixel);
        checkTabMotion(BUTTON - 1, BUTTON);
    }

    private void clipThirdButtonToOnePixel(final HarnessActivity activity) {
        focusThirdPrimary(activity);
        mShelf.setClipBounds(new Rect(0, 0, SIZE - END - CLIP_INSET, CARD));
    }

    @Test
    public void shiftTabRevealsTheButtonDownToTheTopClipOfTheShelf() throws InterruptedException {
        open(LinearLayout.VERTICAL, new ShelfStateStore(), 1);
        mActivity.getScenario().onActivity(this::clipFirstButtonToOnePixel);
        checkTabMotion(1 - BUTTON, BUTTON);
    }

    private void clipFirstButtonToOnePixel(final HarnessActivity activity) {
        focusFirstDetails(activity);
        mTarget.setTranslationY(CLIP_INSET);
        mShelf.setClipBounds(new Rect(0, START + CLIP_INSET, CARD, SIZE));
    }

    @Test
    public void tabIncludesTheButtonInUnclippedPadding() throws InterruptedException {
        open(LinearLayout.HORIZONTAL, null, END);
        mActivity.getScenario().onActivity(this::allowPadding);
        awaitFrame();
        mActivity.getScenario().onActivity(this::focusThirdPrimary);
        checkTabMotion(8, BUTTON);
    }

    @Test
    public void shiftTabSkipsTheHiddenTopButtonInABoundVerticalList() throws InterruptedException {
        open(LinearLayout.VERTICAL, new ShelfStateStore(), 0);
        mActivity.getScenario().onActivity(this::focusFirstDetails);
        assertSame(mBefore, tab(KeyEvent.META_SHIFT_ON));
        mActivity.getScenario().onActivity(this::checkFirstCard);
    }

    @Test
    public void shiftTabIncludesOnePixelOfTheTopButtonInABoundVerticalList()
            throws InterruptedException {
        open(LinearLayout.VERTICAL, new ShelfStateStore(), 1);
        mActivity.getScenario().onActivity(this::focusFirstDetails);
        checkTabMotion(-23, BUTTON);
    }

    @Test
    public void tabFromTheShelfRevealsTheFirstPartlyVisibleControl() throws InterruptedException {
        open(LinearLayout.VERTICAL, new ShelfStateStore(), 1);
        mActivity.getScenario().onActivity(this::focusShelf);
        checkTabMotion(1 - BUTTON, BUTTON, 0);
    }

    @Test
    public void leavingTheFocusedShelfDoesNotScrollOnRedirectedEntry() throws InterruptedException {
        open(LinearLayout.VERTICAL, new ShelfStateStore(), 1);
        mActivity.getScenario().onActivity(this::redirectBeforeShelf);
        checkTabMotion(0, 1, KeyEvent.META_SHIFT_ON);
    }

    private void redirectBeforeShelf(final HarnessActivity activity) {
        focusShelf(activity);
        mBefore.setOnFocusChangeListener(this::redirectToFirstButton);
    }

    private void focusShelf(final HarnessActivity activity) {
        move(BUTTON - 1);
        mTarget = card(1).findViewById(PRIMARY);
        mShelf.setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);
        focus(activity, mShelf);
        checkFirstCard(activity);
    }

    @Test
    public void tabReturnsToTheRememberedButtonWithOnePixelShowing() throws InterruptedException {
        open(LinearLayout.HORIZONTAL, new ShelfStateStore(), 1);
        mActivity.getScenario().onActivity(this::rememberThirdDetails);
        checkTabMotion(0, 1);
    }

    @Test
    public void tabMovesOnlyFourPixelsWhenTheFocusedButtonRelayoutsInward()
            throws InterruptedException {
        openThirdButton(this::insetButton);
        checkTabMotion(4, BUTTON);
    }

    private void insetButton(final View button, final boolean focused) {
        if (!focused) return;
        final FrameLayout.LayoutParams size = (FrameLayout.LayoutParams) button.getLayoutParams();
        size.leftMargin -= 19;
        button.setLayoutParams(size);
    }

    @Test
    public void tabMovesOnlyFourPixelsForTheTranslatedButton() throws InterruptedException {
        openThirdButton(null);
        mActivity.getScenario().onActivity(this::translatePartlyInside);
        checkTabMotion(4, BUTTON);
    }

    private void translatePartlyInside(final HarnessActivity activity) {
        // The button now occupies [204, 228). The card still extends to 247.
        mTarget.setTranslationX(-19);
        measureButton(activity);
        assertEquals(20, mVisible);
    }

    @Test
    public void tabLeavesTheViewportAloneWhenTheTranslatedButtonFits() throws InterruptedException {
        openThirdButton(null);
        mActivity.getScenario().onActivity(this::translateFullyInside);
        checkTabMotion(0, BUTTON);
    }

    private void translateFullyInside(final HarnessActivity activity) {
        mTarget.setTranslationX(-23);
        measureButton(activity);
        assertEquals(BUTTON, mVisible);
    }

    @Test
    public void tabHonorsRevealOnFocusWhenAvailable() throws InterruptedException {
        openThirdButton(this::declineReveal);
        if (Build.VERSION.SDK_INT >= 25) checkTabMotion(0, 1);
        else checkTabMotion(23, BUTTON);
    }

    private void declineReveal(final View button, final boolean focused) {
        if (focused && Build.VERSION.SDK_INT >= 25) button.setRevealOnFocusHint(false);
    }

    @Test
    public void aNewerPixelScrollInTheFocusCallbackWinsOverTab() throws InterruptedException {
        openThirdButton(this::scrollOnFocus);
        checkTabMotion(3, 4);
    }

    private void scrollOnFocus(final View button, final boolean focused) {
        if (focused) mShelf.scrollByPixels(3);
    }

    @Test
    public void clearingANewFocusLineCannotReviveAnEarlierTab() throws InterruptedException {
        openThirdButton(this::clearLineOnFocus);
        checkTabMotion(0, 1);
    }

    private void clearLineOnFocus(final View button, final boolean focused) {
        if (!focused) return;
        mShelf.setFocusAlignment(new SnapAlignment(.5, .5));
        mShelf.setFocusAlignment(null);
    }

    @Test
    public void tabDoesNotRevealASecondProgrammaticFocusChange() throws InterruptedException {
        openThirdButton(this::redirectToFirstButton);
        mActivity.getScenario().onActivity(this::measureButton);
        tab(0);
        awaitFrame();
        mActivity.getScenario().onActivity(this::checkRedirectedFocus);
    }

    private void redirectToFirstButton(final View button, final boolean focused) {
        if (!focused) return;
        button.setOnFocusChangeListener(null);
        card(1).findViewById(PRIMARY).requestFocus();
    }

    @Test
    public void returningFromOutsideToTheSameButtonCancelsTabReveal() throws InterruptedException {
        openThirdButton(this::returnToButton);
        checkTabMotion(0, 1);
    }

    private void returnToButton(final View button, final boolean focused) {
        if (!focused) return;
        button.setOnFocusChangeListener(null);
        assertTrue(mAfter.requestFocus());
        assertTrue(button.requestFocus());
    }

    @Test
    public void returningFromTheShelfToTheSameButtonCancelsTabReveal() throws InterruptedException {
        openThirdButton(this::returnThroughShelf);
        checkTabMotion(0, 1);
    }

    private void returnThroughShelf(final View button, final boolean focused) {
        if (!focused) return;
        button.setOnFocusChangeListener(null);
        mShelf.setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);
        assertTrue(mShelf.requestFocus());
        assertTrue(mShelf.isFocused());
        assertTrue(button.requestFocus());
    }

    @Test
    public void tabExitDoesNotScrollForFocusRedirectedBackIntoTheShelf()
            throws InterruptedException {
        openThirdButton(null);
        mActivity.getScenario().onActivity(this::redirectOnExit);
        tab(0);
        awaitFrame();
        mActivity.getScenario().onActivity(this::checkRedirectedFocus);
    }

    private void redirectOnExit(final HarnessActivity activity) {
        focus(activity, mTarget);
        measureButton(activity);
        mAfter.setOnFocusChangeListener(this::redirectToFirstButton);
    }

    @Test
    public void theShelfDoesNotScrollForPixelsHiddenByTheCard() throws InterruptedException {
        openThirdButton(null);
        mActivity.getScenario().onActivity(this::clipAtFirstPixel);
        checkTabMotion(0, 1);
    }

    private void clipAtFirstPixel(final HarnessActivity activity) {
        card(3).setClipBounds(new Rect(0, 0, CARD - BUTTON + 1, CARD));
    }

    @Test
    public void tabStopsOnceThePartInsideTheCardIsVisible() throws InterruptedException {
        openThirdButton(null);
        mActivity.getScenario().onActivity(this::clipAtFourthPixel);
        checkTabMotion(3, 4);
    }

    private void clipAtFourthPixel(final HarnessActivity activity) {
        card(3).setClipBounds(new Rect(0, 0, CARD - BUTTON + 4, CARD));
    }

    private void checkRedirectedFocus(final HarnessActivity activity) {
        readFocus(activity);
        assertSame(card(1).findViewById(PRIMARY), mFocused);
        // The Tab stop was clipped on the right. The new focus is clipped on the left.
        assertEquals("Signed scroll", 0, mCardStart - card(3).getLeft());
        final Rect visible = new Rect();
        assertTrue(mFocused.getLocalVisibleRect(visible));
        assertEquals(BUTTON - 1, visible.width());
    }

    @Test
    public void aNewTouchCancelsTheQueuedRevealEvenIfTheTouchIsCancelled()
            throws InterruptedException {
        openThirdButton(this::touchOnFocus);
        checkTabMotion(0, 1);
    }

    private void touchOnFocus(final View button, final boolean focused) {
        if (!focused) return;
        final long down = SystemClock.uptimeMillis();
        final MotionEvent event =
                MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, CARD, CARD / 2f, 0);
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        try {
            assertTrue(mShelf.dispatchTouchEvent(event));
            event.setAction(MotionEvent.ACTION_CANCEL);
            mShelf.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    @Test
    public void aChildThatHandlesTabChoosesItsOwnPlacement() throws InterruptedException {
        openThirdButton(null);
        mActivity.getScenario().onActivity(this::handleTab);
        checkTabMotion(0, 1);
    }

    private void handleTab(final HarnessActivity activity) {
        card(3).findViewById(PRIMARY).setOnKeyListener(this::focusDuringTab);
    }

    @Test
    @SdkSuppress(minSdkVersion = 28)
    public void directFocusInAnUnhandledKeyListenerKeepsTheOffset() throws InterruptedException {
        openThirdButton(null);
        mActivity.getScenario().onActivity(this::handleUnhandledTab);
        checkTabMotion(0, 1);
    }

    private void handleUnhandledTab(final HarnessActivity activity) {
        if (Build.VERSION.SDK_INT >= 28) {
            card(3).findViewById(PRIMARY).addOnUnhandledKeyEventListener(this::handleKey);
        }
    }

    private boolean handleKey(final View button, final KeyEvent event) {
        return focusDuringTab(button, event.getKeyCode(), event);
    }

    @Test
    @SdkSuppress(minSdkVersion = 28)
    public void tabTraversalThroughFocusFinderRevealsTheNextButton() throws InterruptedException {
        openThirdButton(null);
        mActivity.getScenario().onActivity(this::delegateTab);
        checkTabMotion(23, BUTTON);
    }

    private void delegateTab(final HarnessActivity activity) {
        if (Build.VERSION.SDK_INT >= 28) {
            card(3).findViewById(PRIMARY).addOnUnhandledKeyEventListener(this::findNextButton);
        }
    }

    private boolean findNextButton(final View button, final KeyEvent event) {
        if (event.getKeyCode() != KeyEvent.KEYCODE_TAB || event.getAction() != KeyEvent.ACTION_DOWN)
            return false;
        final View next =
                FocusFinder.getInstance().findNextFocus(mShelf, button, View.FOCUS_FORWARD);
        assertSame(mTarget, next);
        return next.requestFocus(View.FOCUS_FORWARD);
    }

    private boolean focusDuringTab(final View button, final int key, final KeyEvent event) {
        return key == KeyEvent.KEYCODE_TAB
                && event.getAction() == KeyEvent.ACTION_DOWN
                && mTarget.requestFocus();
    }

    @Test
    public void aChildScrollDuringTabDispatchWinsEvenWhenTabBubbles() throws InterruptedException {
        openThirdButton(null);
        mActivity.getScenario().onActivity(this::listenForTab);
        checkTabMotion(3, 4);
    }

    private void listenForTab(final HarnessActivity activity) {
        card(3).findViewById(PRIMARY).setOnKeyListener(this::scrollDuringTab);
    }

    private boolean scrollDuringTab(final View button, final int key, final KeyEvent event) {
        if (key == KeyEvent.KEYCODE_TAB && event.getAction() == KeyEvent.ACTION_DOWN) {
            mShelf.scrollByPixels(3);
        }
        return false;
    }

    @Test
    public void anOffsetRequestedOnFocusSurvivesTheNextLayout() throws InterruptedException {
        openThirdButton(this::placeFirstCard);
        checkTabMotion(5, 6);
    }

    private void placeFirstCard(final View button, final boolean focused) {
        if (focused) mShelf.scrollToPositionWithOffset(0, -6);
    }

    @Test
    public void tabKeepsTheActiveFocusLineForTheDetailsButton() throws InterruptedException {
        openThirdButton(null);
        mActivity.getScenario().onActivity(this::alignWithPrimary);
        awaitFrame();
        mActivity.getScenario().onActivity(this::checkThirdCard);
        checkTabMotion(CARD - BUTTON, BUTTON);
    }

    private void alignWithPrimary(final HarnessActivity activity) {
        // Keep the primary button in place, then align details to that same leading edge.
        mShelf.setFocusAlignment(new SnapAlignment(0, 0, 2 * CARD - mPixels));
    }

    private void openThirdButton(final View.OnFocusChangeListener onFocus)
            throws InterruptedException {
        mOnFocus = onFocus;
        open(LinearLayout.HORIZONTAL, null, 1);
        mActivity.getScenario().onActivity(this::focusThirdPrimary);
    }

    private void checkTabMotion(final int distance, final int visible) throws InterruptedException {
        checkTabMotion(distance, visible, mVertical ? KeyEvent.META_SHIFT_ON : 0);
    }

    private void checkTabMotion(final int distance, final int visible, final int modifiers)
            throws InterruptedException {
        mActivity.getScenario().onActivity(this::measureButton);
        final int before = mCardStart;
        assertSame(mTarget, tab(modifiers));
        // A focus listener can request layout before the first animation callback.
        awaitFrame();
        mActivity.getScenario().onActivity(this::measureButton);
        assertSame(mTarget, mFocused);
        assertEquals("Signed scroll", distance, before - mCardStart);
        assertEquals("Exposed button pixels", visible, mVisible);
    }

    private void measureButton(final HarnessActivity activity) {
        readFocus(activity);
        final View row = card(mVertical ? 1 : 3);
        assertSame(row, mTarget.getParent());
        mCardStart = mVertical ? row.getTop() : row.getLeft();
        final Rect visible = new Rect();
        assertTrue(mTarget.getLocalVisibleRect(visible));
        mVisible = mVertical ? visible.height() : visible.width();
    }

    @Test
    public void tabCannotRestoreAHiddenButtonThroughTheShelf() throws InterruptedException {
        open(LinearLayout.HORIZONTAL, new ShelfStateStore(), 0);
        mActivity.getScenario().onActivity(this::rememberThirdDetails);
        // The focusable shelf can be a stop before the first exposed control.
        if (tab(0) == mShelf) tab(0);
        mActivity.getScenario().onActivity(this::checkVisibleEntry);
    }

    @Test
    public void enteringThroughTheHostSkipsTheClippedFirstButton() throws InterruptedException {
        open(LinearLayout.VERTICAL, null, 0);
        mActivity.getScenario().onActivity(this::enterThroughHost);
    }

    @Test
    public void theInnerClipAndButtonTranslationDetermineTheLastTabStop()
            throws InterruptedException {
        open(LinearLayout.HORIZONTAL, null, 0);
        mActivity.getScenario().onActivity(this::checkInnerClip);
    }

    private void enterThroughHost(final HarnessActivity activity) {
        move(BUTTON);
        focus(activity, mBefore);
        final View first = card(1);
        final View primary = first.findViewById(PRIMARY);
        assertFalse(primary.getLocalVisibleRect(new Rect()));
        mShelf.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        assertTrue(mShelf.requestFocus(View.FOCUS_FORWARD));
        assertSame(first.findViewById(DETAILS), activity.getCurrentFocus());
        assertEquals(START - BUTTON, first.getTop());
        assertEquals(AdapterView.INVALID_ROW_ID, mShelf.getSelectedItemId());
    }

    @Test
    public void aRememberedControlWithoutAnIdCannotSendTabToAClippedSibling()
            throws InterruptedException {
        open(LinearLayout.VERTICAL, new ShelfStateStore(), 0);
        mActivity.getScenario().onActivity(this::rememberDetailsWithoutId);
        assertSame(mTarget, tab(0));
    }

    private void rememberDetailsWithoutId(final HarnessActivity activity) {
        move(BUTTON);
        final View first = card(1);
        mTarget = first.findViewById(DETAILS);
        mTarget.setId(View.NO_ID);
        focus(activity, mTarget);
        assertTrue(mBefore.requestFocus());
        assertFalse(first.findViewById(PRIMARY).getLocalVisibleRect(new Rect()));
        assertTrue(mTarget.getLocalVisibleRect(new Rect()));
    }

    @Test
    public void tabReentersTheVisibleButtonWhenTheRememberedCardStopsTakingFocus()
            throws InterruptedException {
        open(LinearLayout.VERTICAL, new ShelfStateStore(), 0);
        mActivity.getScenario().onActivity(this::rememberCard);
        assertSame(mTarget, tab(0));
    }

    private void rememberCard(final HarnessActivity activity) {
        final View first = card(1);
        first.setId(View.generateViewId());
        first.setFocusable(true);
        focus(activity, first);
        assertTrue(mBefore.requestFocus());
        first.setFocusable(false);
        move(BUTTON);
        mTarget = first.findViewById(DETAILS);
        assertFalse(first.findViewById(PRIMARY).getLocalVisibleRect(new Rect()));
        assertTrue(mTarget.getLocalVisibleRect(new Rect()));
    }

    @Test
    public void aDefinedTabDestinationCanPointOutsideTheVisibleArea() throws InterruptedException {
        open(LinearLayout.HORIZONTAL, null, 0);
        mActivity.getScenario().onActivity(this::linkButton);
        assertSame(mTarget, tab(0));
    }

    @Test
    public void aDefinedTabDestinationWithOnePixelShowingIsRevealed() throws InterruptedException {
        open(LinearLayout.HORIZONTAL, null, 1);
        mActivity.getScenario().onActivity(this::linkButton);
        checkTabMotion(23, BUTTON);
    }

    private void linkButton(final HarnessActivity activity) {
        focusThirdPrimary(activity);
        mTarget.setId(View.generateViewId());
        activity.getCurrentFocus().setNextFocusForwardId(mTarget.getId());
    }

    @Test
    public void aFocusableShelfIsTheLastStopWhenItsOnlyCandidateIsClipped()
            throws InterruptedException {
        open(LinearLayout.HORIZONTAL, null, 0);
        mActivity.getScenario().onActivity(this::leaveOneHiddenCandidate);
    }

    private void leaveOneHiddenCandidate(final HarnessActivity activity) {
        focus(activity, mBefore);
        final View hidden = card(3).findViewById(DETAILS);
        for (final View child : mShelf.getFocusables(View.FOCUS_RIGHT)) {
            if (child != mShelf && child != hidden) child.setFocusable(false);
        }
        mShelf.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        assertFalse(hidden.getLocalVisibleRect(new Rect()));
        assertTrue(mShelf.isFocusable());
        final ArrayList<View> stops = candidates(View.FOCUS_FORWARD);
        assertEquals(2, stops.size());
        assertSame(mShelf, stops.get(1));
        mShelf.setFocusable(false);
        assertEquals(1, candidates(View.FOCUS_FORWARD).size());
    }

    @Test
    public void tabCanReachAButtonDrawnBeyondItsCard() throws InterruptedException {
        open(LinearLayout.HORIZONTAL, null, 0);
        mActivity.getScenario().onActivity(this::allowOverflow);
    }

    private void allowOverflow(final HarnessActivity activity) {
        mShelf.setClipChildren(false);
        final View first = card(1);
        final View details = first.findViewById(DETAILS);
        details.setTranslationX(BUTTON);
        assertStop(details, true);
        first.setPadding(0, 0, 1, 0);
        assertStop(details, false);
    }

    @Test
    public void theShelfCanClipAButtonEvenIfTheCardAllowsOverflow() throws InterruptedException {
        open(LinearLayout.HORIZONTAL, null, 0);
        mActivity.getScenario().onActivity(this::clipOverflow);
    }

    private void clipOverflow(final HarnessActivity activity) {
        final ViewGroup first = (ViewGroup) card(1);
        first.setClipChildren(false);
        first.setClipToPadding(false);
        final View details = first.findViewById(DETAILS);
        details.setTranslationX(BUTTON);
        assertStop(details, false);
        details.setTranslationX(BUTTON - 1);
        assertStop(details, true);
    }

    private void assertStop(final View stop, final boolean visible) {
        assertEquals(visible, stop.getLocalVisibleRect(new Rect()));
        assertEquals(visible, candidates(View.FOCUS_FORWARD).contains(stop));
        assertEquals(visible, candidates(View.FOCUS_BACKWARD).contains(stop));
    }

    private void checkInnerClip(final HarnessActivity activity) {
        final View third = card(3);
        final View details = third.findViewById(DETAILS);
        assertFalse(candidates(View.FOCUS_FORWARD).contains(details));
        details.setTranslationX(-1);
        assertTrue(candidates(View.FOCUS_FORWARD).contains(details));
        mShelf.setClipBounds(new Rect(0, 0, SIZE - END - 1, CARD));
        assertFalse(candidates(View.FOCUS_FORWARD).contains(details));
        mShelf.setClipBounds(null);
        third.setClipBounds(new Rect(0, 0, CARD - BUTTON - 1, CARD));
        assertFalse(candidates(View.FOCUS_FORWARD).contains(details));
        assertTrue(candidates(View.FOCUS_FORWARD).contains(third.findViewById(PRIMARY)));
        assertTrue(candidates(View.FOCUS_RIGHT).contains(details));
    }

    private void open(final int orientation, final ShelfStateStore store, final int pixels)
            throws InterruptedException {
        mVertical = orientation == LinearLayout.VERTICAL;
        mStore = store;
        mPixels = pixels;
        mActivity.getScenario().onActivity(this::attach);
        awaitFrame();
    }

    private void attach(final HarnessActivity activity) {
        final LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        mBefore = new Button(activity);
        column.addView(mBefore, SIZE, CARD);
        final int resource =
                mVertical
                        ? R.layout.instrumented_orientation_vertical
                        : R.layout.instrumented_orientation_horizontal;
        final View inflated = LayoutInflater.from(activity).inflate(resource, column, false);
        mShelf = inflated.findViewById(R.id.parchment_view);
        if (mVertical) mShelf.setPadding(0, START, 0, END);
        else mShelf.setPadding(START, 0, END, 0);
        final Cards cards = new Cards(mVertical);
        if (mStore == null) mShelf.setAdapter(cards);
        else mStore.bind(1L, mShelf, cards);
        column.addView(mShelf, mVertical ? CARD : SIZE, mVertical ? SIZE : CARD);
        mAfter = new Button(activity);
        column.addView(mAfter, SIZE, CARD);
        activity.content().addView(column);
    }

    private void allowPadding(final HarnessActivity activity) {
        mShelf.setClipToPadding(false);
    }

    private View card(final int number) {
        final View card = mShelf.findViewWithTag(number);
        assertNotNull("Retained card " + number, card);
        return card;
    }

    private void focusThirdPrimary(final HarnessActivity activity) {
        if (mShelf.getClipToPadding()) move(mPixels);
        final View card = card(3);
        focus(activity, card.findViewById(PRIMARY));
        mTarget = card.findViewById(DETAILS);
        if (mOnFocus != null) mTarget.setOnFocusChangeListener(mOnFocus);
        checkThirdCard(activity);
    }

    private void checkThirdCard(final HarnessActivity activity) {
        // The third card starts at 168. Its details button starts at the clip edge, 224.
        final int offset = mShelf.getClipToPadding() ? mPixels : 0;
        assertEquals(START + 2 * CARD - offset, card(3).getLeft());
        assertSame(mTarget, card(3).findViewById(DETAILS));
        checkEdge(card(3).findViewById(PRIMARY), SIZE - END - offset);
    }

    private void focusFirstDetails(final HarnessActivity activity) {
        move(BUTTON - mPixels);
        final View card = card(1);
        focus(activity, card.findViewById(DETAILS));
        mTarget = card.findViewById(PRIMARY);
        checkFirstCard(activity);
    }

    private void checkFirstCard(final HarnessActivity activity) {
        assertEquals(START - BUTTON + mPixels, card(1).getTop());
        assertSame(mTarget, card(1).findViewById(PRIMARY));
        checkEdge(card(1).findViewById(DETAILS), START + mPixels);
    }

    private void checkEdge(final View sibling, final int edge) {
        final Rect bounds = new Rect();
        mTarget.getDrawingRect(bounds);
        mShelf.offsetDescendantRectToMyCoords(mTarget, bounds);
        assertEquals(edge, mVertical ? bounds.bottom : bounds.left);
        if (mPixels == 0) {
            assertFalse(mTarget.getLocalVisibleRect(bounds));
        } else {
            assertTrue(mTarget.getLocalVisibleRect(bounds));
            assertEquals(mPixels, mVertical ? bounds.height() : bounds.width());
        }
        for (final int direction : new int[] {View.FOCUS_FORWARD, View.FOCUS_BACKWARD}) {
            final ArrayList<View> stops = candidates(direction);
            assertTrue(stops.contains(sibling));
            assertEquals("Tab direction " + direction, mPixels > 0, stops.contains(mTarget));
        }
        assertTrue(candidates(mVertical ? View.FOCUS_UP : View.FOCUS_RIGHT).contains(mTarget));
        assertEquals(AdapterView.INVALID_ROW_ID, mShelf.getSelectedItemId());
    }

    private ArrayList<View> candidates(final int direction) {
        final ArrayList<View> stops = new ArrayList<>();
        stops.add(mBefore);
        mShelf.addFocusables(stops, direction, View.FOCUSABLES_ALL);
        assertSame(mBefore, stops.get(0));
        return stops;
    }

    private void rememberThirdDetails(final HarnessActivity activity) {
        move(BUTTON);
        mTarget = card(3).findViewById(DETAILS);
        focus(activity, mTarget);
        assertTrue(mBefore.requestFocus());
        assertSame(mBefore, activity.getCurrentFocus());
        move(mPixels - BUTTON);
        checkThirdCard(activity);
    }

    private void checkVisibleEntry(final HarnessActivity activity) {
        assertSame(mFocused, mShelf.findFocus());
        assertTrue(mFocused != mShelf && mFocused != mTarget);
        assertTrue(mFocused.getLocalVisibleRect(new Rect()));
        checkThirdCard(activity);
    }

    private void move(final int distance) {
        if (distance != 0) assertEquals(distance, mShelf.scrollByPixels(distance));
    }

    private static void focus(final HarnessActivity activity, final View target) {
        assertTrue(target.requestFocusFromTouch());
        assertSame(target, activity.getCurrentFocus());
    }

    private View tab(final int modifiers) throws InterruptedException {
        final Instrumentation input = InstrumentationRegistry.getInstrumentation();
        final long now = SystemClock.uptimeMillis();
        final KeyEvent down =
                new KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB, 0, modifiers);
        input.sendKeySync(down);
        input.sendKeySync(KeyEvent.changeAction(down, KeyEvent.ACTION_UP));
        awaitFrame();
        mActivity.getScenario().onActivity(this::readFocus);
        return mFocused;
    }

    private void readFocus(final HarnessActivity activity) {
        mFocused = activity.getCurrentFocus();
        assertNotNull(mFocused);
        assertEquals(AdapterView.INVALID_ROW_ID, mShelf.getSelectedItemId());
    }

    private void awaitFrame() throws InterruptedException {
        final Frame frame = new Frame();
        mActivity.getScenario().onActivity(frame::post);
        assertTrue("Shelf reached pre-draw", frame.mDrawn.await(5, TimeUnit.SECONDS));
    }

    private final class Frame implements Runnable, ViewTreeObserver.OnPreDrawListener {
        private final CountDownLatch mDrawn = new CountDownLatch(1);

        void post(final HarnessActivity activity) {
            mShelf.postOnAnimation(this);
        }

        @Override
        public void run() {
            mShelf.getViewTreeObserver().addOnPreDrawListener(this);
            mShelf.invalidate();
        }

        @Override
        public boolean onPreDraw() {
            if (mShelf.hasWindowFocus()
                    && !mShelf.isLayoutRequested()
                    && mShelf.getChildCount() > 0) {
                mShelf.getViewTreeObserver().removeOnPreDrawListener(this);
                mDrawn.countDown();
            } else {
                mShelf.postInvalidateOnAnimation();
            }
            return true;
        }
    }

    private static final class Cards extends BaseAdapter {
        private final boolean mVertical;

        Cards(final boolean vertical) {
            mVertical = vertical;
        }

        @Override
        public int getCount() {
            return 6;
        }

        @Override
        public Integer getItem(final int position) {
            return position + 1;
        }

        @Override
        public long getItemId(final int position) {
            return position + 1L;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final View card = recycled == null ? newCard(parent) : recycled;
            card.setTag(getItem(position));
            return card;
        }

        private View newCard(final ViewGroup parent) {
            final FrameLayout card = new FrameLayout(parent.getContext());
            card.setLayoutParams(new ViewGroup.LayoutParams(CARD, CARD));
            for (final int id : new int[] {PRIMARY, DETAILS}) {
                final Button button = new Button(parent.getContext());
                button.setId(id);
                final FrameLayout.LayoutParams size =
                        new FrameLayout.LayoutParams(
                                mVertical ? CARD : BUTTON, mVertical ? BUTTON : CARD);
                if (id == DETAILS) {
                    if (mVertical) size.topMargin = CARD - BUTTON;
                    else size.leftMargin = CARD - BUTTON;
                }
                card.addView(button, size);
            }
            return card;
        }
    }
}
