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
import android.widget.LinearLayout;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class ShelfKeyboardFocusInstrumentedTest {
    private static final int CARD = 80;
    private static final int EXACT_WIDTH = 3 * CARD;
    private static final int CLIPPED_WIDTH = EXACT_WIDTH - 24;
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

    @Test
    public void shiftTabSkipsTheHiddenCardOnABoundShelf() throws InterruptedException {
        checkBackwardExit(EXACT_WIDTH, new ShelfStateStore());
    }

    @Test
    public void shiftTabSkipsTheHiddenCardOnAnUnboundShelf() throws InterruptedException {
        checkBackwardExit(EXACT_WIDTH, null);
    }

    @Test
    public void tabSkipsTheHiddenCardOnABoundShelf() throws InterruptedException {
        checkForwardExit(EXACT_WIDTH, new ShelfStateStore());
    }

    @Test
    public void tabSkipsTheHiddenCardOnAnUnboundShelf() throws InterruptedException {
        checkForwardExit(EXACT_WIDTH, null);
    }

    @Test
    public void shiftTabRevealsTheLeadingCardOnABoundShelf() throws InterruptedException {
        checkBackwardExit(CLIPPED_WIDTH, new ShelfStateStore());
    }

    @Test
    public void shiftTabRevealsTheLeadingCardOnAnUnboundShelf() throws InterruptedException {
        checkBackwardExit(CLIPPED_WIDTH, null);
    }

    @Test
    public void tabRevealsTheTrailingCardOnABoundShelf() throws InterruptedException {
        checkForwardExit(CLIPPED_WIDTH, new ShelfStateStore());
    }

    @Test
    public void tabRevealsTheTrailingCardOnAnUnboundShelf() throws InterruptedException {
        checkForwardExit(CLIPPED_WIDTH, null);
    }

    @Test
    public void forwardTabRevealsTheLeftEdgeOfALogicalRtlShelf() throws InterruptedException {
        mScreen = new Screen(CLIPPED_WIDTH, new ShelfStateStore(), new IndexedPrints());
        mActivity.getScenario().onActivity(mScreen::attachRightToLeft);
        awaitFrame();
        mActivity.getScenario().onActivity(mScreen::focusFirst);
        awaitFrame().checkRightToLeft(1, 0);
        tabFrame(0).checkRightToLeft(2, 0);
        mActivity.getScenario().onActivity(mScreen::checkLeftEdge);
        final int offset = CLIPPED_WIDTH - EXACT_WIDTH;
        tabFrame(0).checkRightToLeft(3, offset);
        awaitFrame().checkRightToLeft(3, offset);
        tabFrame(0).checkStop(AFTER, offset, AdapterView.INVALID_ROW_ID);
    }

    private void checkBackwardExit(final int width, final ShelfStateStore store)
            throws InterruptedException {
        start(width, store, new IndexedPrints()).checkCard(1, 0, AdapterView.INVALID_ROW_ID);
        for (int print = 2; print <= COUNT; print++) {
            final int offset = Math.max(0, print * CARD - width);
            pressFrame(KeyEvent.KEYCODE_DPAD_RIGHT, 0).checkCard(print, offset, print);
        }
        final int end = COUNT * CARD - width;
        tabFrame(KeyEvent.META_SHIFT_ON).checkCard(5, end, COUNT);
        mActivity.getScenario().onActivity(mScreen::checkLeadingEdge);
        final int leading = COUNT * CARD - EXACT_WIDTH;
        checkEdgeTab(KeyEvent.META_SHIFT_ON, 4, leading, COUNT);
        Frame previous = tabFrame(KeyEvent.META_SHIFT_ON);
        if (store == null && HOST.equals(previous.mFocus)) {
            previous.checkStop(HOST, leading, COUNT);
            previous = tabFrame(KeyEvent.META_SHIFT_ON);
        }
        previous.checkStop(BEFORE, leading, COUNT);
        awaitFrame().checkStop(BEFORE, leading, COUNT);
    }

    private void checkForwardExit(final int width, final ShelfStateStore store)
            throws InterruptedException {
        start(width, store, new IndexedPrints()).checkCard(1, 0, AdapterView.INVALID_ROW_ID);
        tabFrame(0).checkCard(2, 0, AdapterView.INVALID_ROW_ID);
        mActivity.getScenario().onActivity(mScreen::checkTrailingEdge);
        final int trailing = EXACT_WIDTH - width;
        checkEdgeTab(0, 3, trailing, AdapterView.INVALID_ROW_ID);
        tabFrame(0).checkStop(AFTER, trailing, AdapterView.INVALID_ROW_ID);
        awaitFrame().checkStop(AFTER, trailing, AdapterView.INVALID_ROW_ID);
    }

    private void checkEdgeTab(
            final int modifiers, final int print, final int offset, final long selection)
            throws InterruptedException {
        tabFrame(modifiers).checkCard(print, offset, selection);
        awaitFrame().checkCard(print, offset, selection);
    }

    private void open(final ShelfStateStore store) throws InterruptedException {
        open(store, new Prints());
    }

    private void open(final ShelfStateStore store, final Prints prints)
            throws InterruptedException {
        start(CLIPPED_WIDTH, store, prints);
        for (int print = 2; print <= COUNT; print++) {
            assertEquals("Print " + print, press(KeyEvent.KEYCODE_DPAD_RIGHT, 0));
        }
    }

    private Frame start(final int width, final ShelfStateStore store, final Prints prints)
            throws InterruptedException {
        mScreen = new Screen(width, store, prints);
        mActivity.getScenario().onActivity(mScreen::attach);
        awaitFrame();
        mActivity.getScenario().onActivity(mScreen::focusFirst);
        return awaitFrame();
    }

    private void moveBackToFirstStop() throws InterruptedException {
        assertEquals("Print 5", shiftTab());
        assertEquals("Print 4", shiftTab());
    }

    private String shiftTab() throws InterruptedException {
        return press(KeyEvent.KEYCODE_TAB, KeyEvent.META_SHIFT_ON);
    }

    private String press(final int key, final int modifiers) throws InterruptedException {
        return pressFrame(key, modifiers).mFocus;
    }

    private Frame tabFrame(final int modifiers) throws InterruptedException {
        return pressFrame(KeyEvent.KEYCODE_TAB, modifiers);
    }

    private Frame pressFrame(final int key, final int modifiers) throws InterruptedException {
        final Instrumentation input = InstrumentationRegistry.getInstrumentation();
        final long down = SystemClock.uptimeMillis();
        input.sendKeySync(new KeyEvent(down, down, KeyEvent.ACTION_DOWN, key, 0, modifiers));
        input.sendKeySync(
                new KeyEvent(
                        down, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, key, 0, modifiers));
        return awaitFrame();
    }

    private Frame awaitFrame() throws InterruptedException {
        final Frame frame = new Frame(mScreen.mShelf);
        mActivity.getScenario().onActivity(frame::post);
        assertTrue("Shelf reached pre-draw", frame.mDrawn.await(5, TimeUnit.SECONDS));
        return frame;
    }

    private static final class Screen {
        private final int mWidth;
        private final ShelfStateStore mStore;
        private final Prints mPrints;
        private ListView<Adapter> mShelf;
        private Button mBefore;

        Screen(final int width, final ShelfStateStore store, final Prints prints) {
            mWidth = width;
            mStore = store;
            mPrints = prints;
        }

        void attach(final HarnessActivity activity) {
            final LinearLayout column = new LinearLayout(activity);
            column.setOrientation(LinearLayout.VERTICAL);
            column.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            mBefore = new Button(activity);
            mBefore.setTag(BEFORE);
            column.addView(mBefore, mWidth, CARD);
            final View inflated =
                    LayoutInflater.from(activity)
                            .inflate(R.layout.instrumented_orientation_horizontal, column, false);
            mShelf = inflated.findViewById(R.id.parchment_view);
            mShelf.setTag(HOST);
            if (mStore == null) mShelf.setAdapter(mPrints);
            else mStore.bind(1L, mShelf, mPrints);
            column.addView(mShelf, mWidth, CARD);
            final Button after = new Button(activity);
            after.setTag(AFTER);
            column.addView(after, mWidth, CARD);
            activity.content().addView(column);
        }

        void attachRightToLeft(final HarnessActivity activity) {
            attach(activity);
            mShelf.setUseLogicalDirection(true);
            mShelf.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        }

        void checkLeftEdge(final HarnessActivity activity) {
            final int clipped = EXACT_WIDTH - mWidth;
            checkEdgeCard("Print 3", -clipped, CARD - clipped);
        }

        void checkLeadingEdge(final HarnessActivity activity) {
            final int clipped = EXACT_WIDTH - mWidth;
            if (clipped == 0) checkEdgeCard("Print 3", -CARD, 0);
            else checkEdgeCard("Print 4", -clipped, CARD - clipped);
        }

        void checkTrailingEdge(final HarnessActivity activity) {
            final int clipped = EXACT_WIDTH - mWidth;
            if (clipped == 0) checkEdgeCard("Print 4", mWidth, 0);
            else checkEdgeCard("Print 3", 2 * CARD, CARD - clipped);
        }

        private void checkEdgeCard(final String tag, final int left, final int visibleWidth) {
            final View card = mShelf.findViewWithTag(tag);
            assertNotNull("Retained " + tag, card);
            assertEquals(tag + " left", left, card.getLeft());
            final Rect bounds = new Rect();
            final int visible = card.getLocalVisibleRect(bounds) ? bounds.width() : 0;
            assertEquals(tag + " visible width before Tab", visibleWidth, visible);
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
            assertEquals(ViewGroup.FOCUS_AFTER_DESCENDANTS, mShelf.getDescendantFocusability());
            final ArrayList<View> reverse = candidates(View.FOCUS_BACKWARD);
            assertSame(mBefore, reverse.get(0));
            assertFalse(reverse.contains(mShelf));
            assertTrue(reverse.contains(activity.getCurrentFocus()));
            mShelf.setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);
            final ArrayList<View> beforeMode = candidates(View.FOCUS_BACKWARD);
            assertSame(mBefore, beforeMode.get(0));
            assertSame(mShelf, beforeMode.get(1));
            assertTrue(beforeMode.contains(activity.getCurrentFocus()));
            mShelf.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        }

        void verifyFocusCandidates(final HarnessActivity activity) {
            final View focused = activity.getCurrentFocus();
            assertEquals("Print 6", focused.getTag());
            mShelf.setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);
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
    }

    private static final class Frame implements Runnable, ViewTreeObserver.OnPreDrawListener {
        private final CountDownLatch mDrawn = new CountDownLatch(1);
        private final ListView<Adapter> mShelf;
        private String mFocus;
        private long mFocusedId = AdapterView.INVALID_ROW_ID;
        private long mOffset;
        private long mSelection;
        private int mLeft;
        private int mVisibleWidth;

        Frame(final ListView<Adapter> shelf) {
            mShelf = shelf;
        }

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
            if (!mShelf.hasWindowFocus()
                    || mShelf.isLayoutRequested()
                    || mShelf.getChildCount() == 0) {
                mShelf.postInvalidateOnAnimation();
                return true;
            }
            mShelf.getViewTreeObserver().removeOnPreDrawListener(this);
            mSelection = mShelf.getSelectedItemId();
            mOffset = mShelf.getScrollOffsetPixels();
            final View focused = mShelf.getRootView().findFocus();
            if (focused != null) readFocus(focused);
            mDrawn.countDown();
            return true;
        }

        private void readFocus(final View focused) {
            mFocus = (String) focused.getTag();
            if (!mShelf.hasFocus() || focused == mShelf) return;
            final int position = mShelf.getPositionForView(focused);
            if (position == AdapterView.INVALID_POSITION) return;
            mFocusedId = mShelf.getItemIdAtPosition(position);
            mLeft = focused.getLeft();
            final Rect visible = new Rect();
            if (focused.getLocalVisibleRect(visible)) mVisibleWidth = visible.width();
        }

        void checkStop(final String tag, final int offset, final long selection) {
            assertEquals(tag, mFocus);
            assertEquals(tag + " scroll offset", offset, mOffset);
            assertEquals(tag + " selected ID", selection, mSelection);
        }

        void checkRightToLeft(final int print, final int offset) {
            checkStop("Print " + print, offset, AdapterView.INVALID_ROW_ID);
            assertEquals(mFocus + " focused ID", print, mFocusedId);
            assertEquals(mFocus + " visible width", CARD, mVisibleWidth);
            final int left = CLIPPED_WIDTH - print * CARD - offset;
            assertEquals(mFocus + " left", left, mLeft);
        }

        void checkCard(final int print, final int offset, final long selection) {
            checkStop("Print " + print, offset, selection);
            assertEquals(mFocus + " focused ID", print, mFocusedId);
            assertEquals(mFocus + " visible width", CARD, mVisibleWidth);
            final int left = (print - 1) * CARD - offset;
            assertEquals(mFocus + " left", left, mLeft);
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

    private static final class IndexedPrints extends Prints implements FixedItemExtentProvider {
        @Override
        public int getFixedItemExtent(final ViewGroup host, final boolean vertical) {
            return CARD;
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
