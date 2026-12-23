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
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.LayoutInflater;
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

    @Test
    public void tabSkipsTheHiddenButtonOnAPartlyVisibleCard() throws InterruptedException {
        open(LinearLayout.HORIZONTAL, null, 0);
        mActivity.getScenario().onActivity(this::focusThirdPrimary);
        assertSame(mAfter, tab(0));
        mActivity.getScenario().onActivity(this::checkThirdCard);
    }

    @Test
    public void tabReachesTheSameButtonWithOnePixelShowing() throws InterruptedException {
        open(LinearLayout.HORIZONTAL, null, 1);
        mActivity.getScenario().onActivity(this::focusThirdPrimary);
        assertSame(mTarget, tab(0));
    }

    @Test
    public void tabIncludesTheButtonInUnclippedPadding() throws InterruptedException {
        open(LinearLayout.HORIZONTAL, null, END);
        mActivity.getScenario().onActivity(this::allowPadding);
        awaitFrame();
        mActivity.getScenario().onActivity(this::focusThirdPrimary);
        assertSame(mTarget, tab(0));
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
        assertSame(mTarget, tab(KeyEvent.META_SHIFT_ON));
    }

    @Test
    public void tabReturnsToTheRememberedButtonWithOnePixelShowing() throws InterruptedException {
        open(LinearLayout.HORIZONTAL, new ShelfStateStore(), 1);
        mActivity.getScenario().onActivity(this::rememberThirdDetails);
        assertSame(mTarget, tab(0));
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
        mActivity.getScenario().onActivity(this::linkHiddenButton);
        assertSame(mTarget, tab(0));
    }

    private void linkHiddenButton(final HarnessActivity activity) {
        focus(activity, card(3).findViewById(PRIMARY));
        mTarget = card(3).findViewById(DETAILS);
        mTarget.setId(View.generateViewId());
        activity.getCurrentFocus().setNextFocusForwardId(mTarget.getId());
        assertFalse(mTarget.getLocalVisibleRect(new Rect()));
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
