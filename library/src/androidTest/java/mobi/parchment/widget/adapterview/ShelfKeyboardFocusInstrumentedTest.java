// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Instrumentation;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.Adapter;
import android.widget.BaseAdapter;
import android.widget.Button;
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
public final class ShelfKeyboardFocusInstrumentedTest {
    private static final int CARD = 80;
    private static final int WIDTH = 3 * CARD - 24;
    private static final int COUNT = 6;
    private static final String BEFORE = "Before";
    private static final String HOST = "Shelf";
    private static final String AFTER = "After";

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mActivity =
            new ActivityScenarioRule<>(HarnessActivity.class);

    private Screen mScreen;

    @Test
    public void shiftTabLeavesTheUnboundShelf() throws InterruptedException {
        open(null);
        mActivity.getScenario().onActivity(mScreen::verifyUnboundCandidates);
        moveBackToFirstStop();
        final String previous = shiftTab();
        assertEquals(BEFORE, HOST.equals(previous) ? shiftTab() : previous);
    }

    @Test
    public void shiftTabLeavesTheBoundShelfAndTabReturnsToTheLeadingCard()
            throws InterruptedException {
        open(new ShelfStateStore());
        moveBackToFirstStop();
        assertEquals(BEFORE, shiftTab());
        assertEquals("Print 4", press(KeyEvent.KEYCODE_TAB, 0));
    }

    @Test
    public void tabRestoresTheRememberedMiddleCardThenLeavesTheBoundShelf()
            throws InterruptedException {
        open(new ShelfStateStore());
        assertEquals("Print 5", shiftTab());
        mActivity.getScenario().onActivity(mScreen::focusBefore);
        assertEquals("Print 5", press(KeyEvent.KEYCODE_TAB, 0));
        assertEquals("Print 6", press(KeyEvent.KEYCODE_TAB, 0));
        assertEquals(AFTER, press(KeyEvent.KEYCODE_TAB, 0));
        assertEquals("Print 6", shiftTab());
    }

    @Test
    public void tabRestoresDetailsOnTheMiddleCardThenShiftTabLeavesTheBoundShelf()
            throws InterruptedException {
        open(new ShelfStateStore(), new PrintsWithButtons());
        assertEquals("Print 5 details", shiftTab());
        mActivity.getScenario().onActivity(mScreen::focusBefore);
        assertEquals("Print 5 details", press(KeyEvent.KEYCODE_TAB, 0));
        assertEquals("Print 5", shiftTab());
        assertEquals("Print 4 details", shiftTab());
        assertEquals("Print 4", shiftTab());
        assertEquals(BEFORE, shiftTab());
        assertEquals("Print 4", press(KeyEvent.KEYCODE_TAB, 0));
    }

    @Test
    public void blockingDescendantsKeepsTheShelfAsAStopAfterAChildTookFocus()
            throws InterruptedException {
        open(new ShelfStateStore());
        mActivity.getScenario().onActivity(mScreen::blockDescendants);
    }

    @Test
    public void reverseTraversalKeepsTheEarlierEntriesAndTheFocusedCard()
            throws InterruptedException {
        open(new ShelfStateStore());
        mActivity.getScenario().onActivity(mScreen::verifyFocusCandidates);
    }

    private void open(final ShelfStateStore store) throws InterruptedException {
        open(store, new Prints());
    }

    private void open(final ShelfStateStore store, final Prints prints)
            throws InterruptedException {
        mScreen = new Screen(store, prints);
        mActivity.getScenario().onActivity(mScreen::attach);
        assertTrue("Shelf has window focus and cards", mScreen.mReady.await(5, TimeUnit.SECONDS));
        mActivity.getScenario().onActivity(mScreen::focusFirst);
        for (int print = 2; print <= COUNT; print++) {
            assertEquals("Print " + print, press(KeyEvent.KEYCODE_DPAD_RIGHT, 0));
        }
    }

    private void moveBackToFirstStop() {
        assertEquals("Print 5", shiftTab());
        assertEquals("Print 4", shiftTab());
    }

    private String shiftTab() {
        return press(KeyEvent.KEYCODE_TAB, KeyEvent.META_SHIFT_ON);
    }

    private String press(final int key, final int modifiers) {
        final Instrumentation input = InstrumentationRegistry.getInstrumentation();
        final long down = SystemClock.uptimeMillis();
        input.sendKeySync(new KeyEvent(down, down, KeyEvent.ACTION_DOWN, key, 0, modifiers));
        input.sendKeySync(
                new KeyEvent(
                        down, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, key, 0, modifiers));
        input.waitForIdleSync();
        mActivity.getScenario().onActivity(mScreen::readFocus);
        return mScreen.mFocus;
    }

    private static final class Screen implements ViewTreeObserver.OnPreDrawListener {
        private final CountDownLatch mReady = new CountDownLatch(1);
        private final ShelfStateStore mStore;
        private final Prints mPrints;
        private ListView<Adapter> mShelf;
        private Button mBefore;
        private String mFocus;

        Screen(final ShelfStateStore store, final Prints prints) {
            mStore = store;
            mPrints = prints;
        }

        void attach(final HarnessActivity activity) {
            final LinearLayout column = new LinearLayout(activity);
            column.setOrientation(LinearLayout.VERTICAL);
            column.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            mBefore = new Button(activity);
            mBefore.setTag(BEFORE);
            column.addView(mBefore, WIDTH, CARD);
            final View inflated =
                    LayoutInflater.from(activity)
                            .inflate(R.layout.instrumented_orientation_horizontal, column, false);
            mShelf = inflated.findViewById(R.id.parchment_view);
            mShelf.setTag(HOST);
            if (mStore == null) mShelf.setAdapter(mPrints);
            else mStore.bind(1L, mShelf, mPrints);
            column.addView(mShelf, WIDTH, CARD);
            final Button after = new Button(activity);
            after.setTag(AFTER);
            column.addView(after, WIDTH, CARD);
            activity.content().addView(column);
            column.getViewTreeObserver().addOnPreDrawListener(this);
        }

        @Override
        public boolean onPreDraw() {
            if (mShelf.hasWindowFocus() && mShelf.getChildCount() > 0) {
                mShelf.getViewTreeObserver().removeOnPreDrawListener(this);
                mReady.countDown();
            } else {
                mShelf.postInvalidateOnAnimation();
            }
            return true;
        }

        void focusFirst(final HarnessActivity activity) {
            final View first = mShelf.findViewWithTag("Print 1");
            assertNotNull(first);
            assertTrue(first.requestFocusFromTouch());
            assertEquals(first, activity.getCurrentFocus());
        }

        void focusBefore(final HarnessActivity activity) {
            assertTrue(mBefore.requestFocus());
            assertEquals(mBefore, activity.getCurrentFocus());
        }

        void blockDescendants(final HarnessActivity activity) {
            assertEquals("Print 6", activity.getCurrentFocus().getTag());
            mShelf.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
            final ArrayList<View> candidates = candidates(View.FOCUS_BACKWARD);
            assertEquals(2, candidates.size());
            assertSame(mBefore, candidates.get(0));
            assertSame(mShelf, candidates.get(1));
        }

        void verifyUnboundCandidates(final HarnessActivity activity) {
            final ArrayList<View> reverse = candidates(View.FOCUS_BACKWARD);
            assertSame(mBefore, reverse.get(0));
            assertSame(mShelf, reverse.get(1));
            assertTrue(reverse.contains(activity.getCurrentFocus()));
        }

        void verifyFocusCandidates(final HarnessActivity activity) {
            final View focused = activity.getCurrentFocus();
            assertEquals("Print 6", focused.getTag());
            final ArrayList<View> reverse = candidates(View.FOCUS_BACKWARD);
            assertSame(mBefore, reverse.get(0));
            assertTrue(reverse.contains(focused));
            assertFalse(reverse.contains(mShelf));
            final ArrayList<View> forward = candidates(View.FOCUS_FORWARD);
            assertSame(mBefore, forward.get(0));
            assertSame(mShelf, forward.get(1));
            assertTrue(forward.contains(focused));
            mShelf.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            final ArrayList<View> after = candidates(View.FOCUS_BACKWARD);
            assertSame(mBefore, after.get(0));
            assertTrue(after.contains(focused));
            assertFalse(after.contains(mShelf));
        }

        private ArrayList<View> candidates(final int direction) {
            final ArrayList<View> views = new ArrayList<>();
            views.add(mBefore);
            mShelf.addFocusables(views, direction, View.FOCUSABLES_ALL);
            return views;
        }

        void readFocus(final HarnessActivity activity) {
            final View focused = activity.getCurrentFocus();
            assertNotNull(focused);
            mFocus = (String) focused.getTag();
        }
    }

    private static class Prints extends BaseAdapter {
        @Override
        public int getCount() {
            return COUNT;
        }

        @Override
        public String getItem(final int position) {
            return "Print " + getItemId(position);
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
            final View card = recycled == null ? new View(parent.getContext()) : recycled;
            card.setLayoutParams(new ViewGroup.LayoutParams(CARD, CARD));
            card.setFocusable(true);
            card.setTag(getItem(position));
            return card;
        }
    }

    private static final class PrintsWithButtons extends Prints {
        private static final int PRIMARY = android.R.id.button1;
        private static final int SECONDARY = android.R.id.button2;

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final View card = recycled == null ? newCard(parent) : recycled;
            final String print = getItem(position);
            card.findViewById(PRIMARY).setTag(print);
            card.findViewById(SECONDARY).setTag(print + " details");
            return card;
        }

        private static View newCard(final ViewGroup parent) {
            final LinearLayout card = new LinearLayout(parent.getContext());
            card.setOrientation(LinearLayout.VERTICAL);
            card.setLayoutParams(new ViewGroup.LayoutParams(CARD, CARD));
            for (final int id : new int[] {PRIMARY, SECONDARY}) {
                final Button button = new Button(parent.getContext());
                button.setId(id);
                card.addView(button, CARD, CARD / 2);
            }
            return card;
        }
    }
}
