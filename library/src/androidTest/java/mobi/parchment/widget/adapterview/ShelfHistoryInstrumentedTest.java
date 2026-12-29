// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario.ActivityAction;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class ShelfHistoryInstrumentedTest {
    private static final int WIDTH = 240;
    private static final int HEIGHT = 88;
    private static final int CARD = 80;
    private static final int PRIMARY = android.R.id.button1;
    private static final int SECONDARY = android.R.id.button2;
    private static final long[] KEYS = {101, 202, 303, 404, 505, 606, 707, 808};

    @Rule
    public final ActivityScenarioRule<Screen> mActivity = new ActivityScenarioRule<>(Screen.class);

    @Test
    public void nativeFeedReturnsToTheSameCardPixelAndControl() {
        mActivity.getScenario().onActivity(new Reuse(false));
    }

    @Test
    public void recyclerFeedReturnsToTheSameCardPixelAndControl() {
        mActivity.getScenario().onActivity(new Reuse(true));
    }

    @Test
    public void nativeFeedReturnsToTheSecondaryControlAtItsTvKeyline() throws InterruptedException {
        focusedLine(false);
    }

    @Test
    public void recyclerFeedReturnsToTheSecondaryControlAtItsTvKeyline()
            throws InterruptedException {
        focusedLine(true);
    }

    @Test
    public void recyclerPatternAlignsTheActualRemoteFocusedButtonFromTheRightReadingEdge()
            throws InterruptedException {
        final PatternShelf operation = new PatternShelf();
        mActivity.getScenario().onActivity(operation);
        assertTrue(
                "Pattern focused the initial card",
                operation.mPresented.await(5, TimeUnit.SECONDS));
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN);
        mActivity.getScenario().onActivity(operation);
        assertTrue(
                "Pattern presented the focused control",
                operation.mPresented.await(5, TimeUnit.SECONDS));
        mActivity.getScenario().onActivity(operation);
        assertTrue(
                "Pattern presented the new reading direction",
                operation.mPresented.await(5, TimeUnit.SECONDS));
        mActivity.getScenario().onActivity(operation);
    }

    private static final class PatternShelf implements ActivityAction<Screen> {
        private RecyclerView mGallery;
        private PatternLayoutManager mManager;
        private int mPhase;
        private CountDownLatch mPresented;

        @Override
        public void perform(final Screen activity) {
            if (mPhase++ == 0) {
                final GridPatternItemDefinition square = new GridPatternItemDefinition(0, 0, 1, 1);
                final GridPatternGroupDefinition row =
                        new GridPatternGroupDefinition(false, Collections.singletonList(square));
                mManager =
                        new PatternLayoutManager(
                                RecyclerView.HORIZONTAL, 0, 1, Collections.singletonList(row));
                mManager.setUseLogicalDirection(true);
                mManager.setFocusAlignment(new SnapAlignment(.75, .5));
                mGallery = new RecyclerView(activity);
                mGallery.setPadding(8, 0, 16, 0);
                mGallery.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
                mGallery.setLayoutManager(mManager);
                mGallery.setAdapter(new PatternCards());
                final FrameLayout root = new FrameLayout(activity);
                activity.setContentView(root);
                root.addView(mGallery, new FrameLayout.LayoutParams(WIDTH, HEIGHT, Gravity.CENTER));
                mManager.scrollToPositionWithOffset(12, 0);
                measure(mGallery);
                final View primary = mManager.findViewByPosition(12).findViewById(PRIMARY);
                assertTrue(primary.requestFocusFromTouch());
            } else if (mPhase >= 3) {
                final View focused = mGallery.findFocus();
                assertNotNull(focused);
                assertEquals(SECONDARY, focused.getId());
                assertEquals(
                        12,
                        mGallery.getChildAdapterPosition(mGallery.findContainingItemView(focused)));
                final Rect bounds = new Rect();
                focused.getDrawingRect(bounds);
                mGallery.offsetDescendantRectToMyCoords(focused, bounds);
                if (mPhase == 3) {
                    assertEquals(WIDTH - 16 - (WIDTH - 8 - 16) * 3 / 4, bounds.centerX());
                    mGallery.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
                    mGallery.requestLayout();
                } else {
                    assertEquals(8 + (WIDTH - 8 - 16) * 3 / 4, bounds.centerX());
                    return;
                }
            }
            mPresented = new CountDownLatch(1);
            mGallery.postOnAnimation(new Presented(mGallery, mPresented));
        }
    }

    private static final class PatternCards extends RecyclerView.Adapter<Holder> {
        private final Cards mCards = new Cards(101, false);

        @Override
        public int getItemCount() {
            return mCards.getCount();
        }

        @Override
        public Holder onCreateViewHolder(final ViewGroup parent, final int type) {
            final View card = mCards.getView(0, null, parent);
            card.setLayoutParams(new RecyclerView.LayoutParams(CARD, HEIGHT));
            return new Holder(card);
        }

        @Override
        public void onBindViewHolder(final Holder holder, final int position) {
            mCards.bind(holder.itemView, position);
        }
    }

    private void focusedLine(final boolean recycler) throws InterruptedException {
        final TvShelf operation = new TvShelf(recycler);
        for (int phase = 0; phase < 4; phase++) {
            operation.mPhase = phase;
            operation.mPresented = new CountDownLatch(1);
            mActivity.getScenario().onActivity(operation);
            assertTrue(
                    "Shelf completed two frames", operation.mPresented.await(5, TimeUnit.SECONDS));
        }
    }

    private static final class TvShelf implements ActivityAction<Screen> {
        private final boolean mRecycler;
        private Feed mFeed;
        private Shelf mShelf;
        private int mPhase;
        private CountDownLatch mPresented;

        TvShelf(final boolean recycler) {
            mRecycler = recycler;
        }

        @Override
        public void perform(final Screen activity) {
            if (mPhase == 0) {
                mFeed = activity.open(mRecycler, false, false);
                mShelf = mFeed.show(0);
                mShelf.mShelf.setFocusAlignment(new SnapAlignment(.75, .5));
                positionAndFocus(mShelf, 5, 13);
                remote(mShelf.mShelf, KeyEvent.KEYCODE_DPAD_UP, PRIMARY);
                remote(mShelf.mShelf, KeyEvent.KEYCODE_DPAD_DOWN, SECONDARY);
            } else if (mPhase == 1) {
                checkLine();
                positionAndFocus(mFeed.show(1), 9, 27);
                mFeed.show(2);
                mFeed.show(3);
                mShelf = mFeed.show(0);
                mShelf.mShelf.setFocusAlignment(new SnapAlignment(.75, .5));
                assertTrue(
                        "Shelf re-entry restores remembered control",
                        mShelf.mShelf.requestFocus(View.FOCUS_FORWARD));
                assertEquals(SECONDARY, mShelf.mShelf.findFocus().getId());
                assertEquals(6, mShelf.mShelf.getPositionForView(mShelf.mShelf.findFocus()));
            } else {
                checkLine();
                assertTrue("Outer holder reused", mFeed.mReuses > 0);
                if (mPhase == 2) {
                    mShelf.mShelf.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
                    mShelf.mShelf.requestLayout();
                }
            }
            final View root = activity.getWindow().getDecorView();
            root.postOnAnimation(new Presented(root, mPresented));
        }

        private static void remote(final ListView<Cards> host, final int key, final int expected) {
            host.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key));
            host.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, key));
            assertEquals("D-pad reaches real card control", expected, host.findFocus().getId());
        }

        private void checkLine() {
            final Shelf visible = mFeed.visible(KEYS[0]);
            assertNotNull("The active shelf is still visible", visible);
            final View focused = visible.mShelf.findFocus();
            assertNotNull("The returning shelf retains keyboard focus", focused);
            mShelf = visible;
            assertEquals(SECONDARY, focused.getId());
            assertEquals(6, mShelf.mShelf.getPositionForView(focused));
            final Rect bounds = new Rect();
            focused.getDrawingRect(bounds);
            mShelf.mShelf.offsetDescendantRectToMyCoords(focused, bounds);
            final int line = mPhase == 3 ? WIDTH / 4 : WIDTH * 3 / 4;
            assertEquals("Focused control center", line, bounds.centerX());
            assertEquals(
                    "Programmatic selection stays independent",
                    6,
                    mShelf.mShelf.getSelectedItemId());
        }
    }

    private static final class Presented implements Runnable {
        private static final int MAX_WAIT_FRAMES = 180;
        private final View mRoot;
        private final CountDownLatch mLatch;
        private int mFrames;
        private int mIdleFrames;

        Presented(final View root, final CountDownLatch latch) {
            mRoot = root;
            mLatch = latch;
        }

        @Override
        public void run() {
            mFrames++;
            if (isSettling(mRoot)) {
                mIdleFrames = 0;
            } else {
                mIdleFrames++;
            }
            if (mIdleFrames >= 2 || mFrames >= MAX_WAIT_FRAMES) {
                mLatch.countDown();
            } else {
                mRoot.postOnAnimation(this);
            }
        }

        private static boolean isSettling(final View view) {
            if (view instanceof RecyclerView) {
                final RecyclerView recycler = (RecyclerView) view;
                if (recycler.getScrollState() != RecyclerView.SCROLL_STATE_IDLE
                        || recycler.isLayoutRequested()) {
                    return true;
                }
            }
            if (view instanceof ViewGroup) {
                final ViewGroup group = (ViewGroup) view;
                for (int i = 0; i < group.getChildCount(); i++) {
                    if (isSettling(group.getChildAt(i))) {
                        return true;
                    }
                }
            }
            return false;
        }
    }

    private static final class Reuse implements ActivityAction<Screen> {
        private final boolean mRecycler;

        Reuse(final boolean recycler) {
            mRecycler = recycler;
        }

        @Override
        public void perform(final Screen activity) {
            final Feed feed = activity.open(mRecycler, false, false);
            final Shelf first = feed.show(0);
            final String before = positionAndFocus(first, 5, 13);
            assertEquals("5@-13 selected=6 focus=6/secondary", before);
            final Shelf second = feed.show(1);
            final String secondStart = viewport(second);
            final String secondBefore = positionAndFocus(second, 9, 27);
            assertEquals("9@-27 selected=10 focus=10/secondary", secondBefore);
            final Shelf third = feed.show(2);
            final String thirdStart = viewport(third);
            positionAndFocus(third, 12, 7);
            final Shelf fourth = feed.show(3);
            final String fourthStart = viewport(fourth);
            positionAndFocus(fourth, 17, 3);
            final Shelf returning = feed.show(0);
            assertEquals(
                    "Attaching the holder preserves its selection without taking keyboard focus",
                    "5@-13 selected=6 focus=-1/none",
                    positionAndFocus(returning));
            returning.mShelf.requestFocus(View.FOCUS_FORWARD);
            final String after = positionAndFocus(returning);
            assertTrue(
                    "Outer holder must bind more than one key: " + feed.mBindings,
                    feed.mReuses > 0);
            assertEquals("Fresh shelf starts at its leading edge", "0@0", secondStart);
            assertEquals("Returning to shelf 101 after cross-key holder reuse", before, after);
            assertEquals("Fresh shelf 303", "0@0", thirdStart);
            assertEquals("Fresh shelf 404", "0@0", fourthStart);

            final ListView<Cards> shelf = returning.mShelf;
            final int initial = card(shelf, 6).getLeft();
            shelf.setUseLogicalDirection(true);
            shelf.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
            measure(shelf);
            assertEquals(WIDTH - initial, card(shelf, 6).getRight());
            final View focus = shelf.findFocus();
            assertNotNull("The returning shelf still owns keyboard focus in RTL", focus);
            assertEquals(SECONDARY, focus.getId());
            assertEquals(6, shelf.getItemIdAtPosition(shelf.getPositionForView(focus)));
        }
    }

    @Test
    public void nativeFeedRestoresOffscreenShelfAfterRecreationAndReorder() {
        recreate(false);
    }

    @Test
    public void recyclerFeedRestoresOffscreenShelfAfterRecreationAndReorder() {
        recreate(true);
    }

    private void recreate(final boolean recycler) {
        mActivity.getScenario().onActivity(new LeaveShelf(recycler));
        mActivity.getScenario().recreate();
        mActivity.getScenario().onActivity(new ReturnAfterRecreation());
    }

    public static final class Screen extends Activity {
        private static final String RECYCLER = "recycler";
        private static final String SHELVES = "shelves";
        private final ShelfStateStore mStore = new ShelfStateStore();
        private Feed mFeed;

        Feed open(final boolean recycler, final boolean reordered, final boolean tall) {
            mFeed = new Feed(this, recycler, reordered, tall);
            return mFeed;
        }

        @Override
        protected void onCreate(final Bundle state) {
            super.onCreate(state);
            if (state != null && state.containsKey(RECYCLER)) {
                mStore.restoreState(state.getBundle(SHELVES));
                open(state.getBoolean(RECYCLER), true, false);
            }
        }

        @Override
        protected void onSaveInstanceState(final Bundle state) {
            super.onSaveInstanceState(state);
            if (mFeed != null) {
                state.putBoolean(RECYCLER, mFeed.mRecycler != null);
                state.putBundle(SHELVES, mStore.saveState());
            }
        }
    }

    private static final class LeaveShelf implements ActivityAction<Screen> {
        private final boolean mRecycler;

        LeaveShelf(final boolean recycler) {
            mRecycler = recycler;
        }

        @Override
        public void perform(final Screen screen) {
            final Feed feed = screen.open(mRecycler, false, false);
            assertEquals(
                    "5@-13 selected=6 focus=6/secondary", positionAndFocus(feed.show(0), 5, 13));
            positionAndFocus(feed.show(1), 9, 27);
            positionAndFocus(feed.show(3), 17, 3);
            assertTrue(
                    "Shelf 101 is offscreen when the Activity is saved", feed.visible(101) == null);
        }
    }

    private static final class ReturnAfterRecreation implements ActivityAction<Screen> {
        @Override
        public void perform(final Screen screen) {
            final Feed feed = screen.mFeed;
            assertTrue(feed.mReordered);
            assertEquals(101, feed.key(6));
            final Shelf row = feed.show(6);
            final Cards cards = row.mShelf.getAdapter();
            assertEquals("Recreated shelf is initially bound to empty data", 0, cards.getCount());
            cards.mEmpty = false;
            cards.notifyDataSetChanged();
            measure(row.mShelf);
            assertEquals("Original leading card moved to position 7", 5L, cards.getItemId(7));
            assertEquals("Original focused card moved to position 8", 6L, cards.getItemId(8));
            row.mShelf.requestFocus(View.FOCUS_FORWARD);
            final String after = positionAndFocus(row);
            assertEquals("Recreated offscreen shelf", "5@-13 selected=6 focus=6/secondary", after);
        }
    }

    @Test
    public void nativeFeedSeparatesPhysicalHorizontalAndVerticalDrags()
            throws InterruptedException {
        gestures(false);
    }

    @Test
    public void recyclerFeedSeparatesPhysicalHorizontalAndVerticalDrags()
            throws InterruptedException {
        gestures(true);
    }

    private void gestures(final boolean recycler) throws InterruptedException {
        final Gestures gestures = new Gestures(recycler);
        mActivity.getScenario().onActivity(gestures);
        assertTrue("Feed reached its first pre-draw", gestures.mPlaced.await(5, TimeUnit.SECONDS));
        drag(gestures, -136, 0);
        mActivity.getScenario().onActivity(new CheckDrag(gestures, true));
        drag(gestures, 0, -106);
        mActivity.getScenario().onActivity(new CheckDrag(gestures, false));
    }

    private static final class Gestures
            implements ActivityAction<Screen>, ViewTreeObserver.OnPreDrawListener {
        final CountDownLatch mPlaced = new CountDownLatch(1);
        final boolean mRecycler;
        private ViewGroup mHost;
        final int[] mPoint = new int[2];
        String mOuter;
        String mHorizontal;

        Gestures(final boolean recycler) {
            mRecycler = recycler;
        }

        @Override
        public void perform(final Screen screen) {
            mHost = screen.open(mRecycler, false, true).mOuter;
            mHost.getViewTreeObserver().addOnPreDrawListener(this);
        }

        @Override
        public boolean onPreDraw() {
            mHost.getViewTreeObserver().removeOnPreDrawListener(this);
            mPlaced.countDown();
            return true;
        }
    }

    private static final class StartDrag implements ActivityAction<Screen> {
        final Gestures mState;
        final int mDx;
        final int mDy;
        long mDown;

        StartDrag(final Gestures state, final int dx, final int dy) {
            mState = state;
            mDx = dx;
            mDy = dy;
        }

        @Override
        public void perform(final Screen screen) {
            final Feed feed = screen.mFeed;
            final boolean horizontal = mDx != 0;
            final Shelf row = feed.visible(horizontal ? 101 : 202);
            assertNotNull(row);
            final Rect visible = new Rect();
            assertTrue(row.mShelf.getLocalVisibleRect(visible));
            final int x = Math.min(visible.right - 8, visible.left + (horizontal ? 190 : 128));
            final int y = Math.min(visible.bottom - 8, visible.top + (horizontal ? 44 : 66));
            assertTrue("Drag starts inside visible shelf", visible.contains(x, y));
            row.mShelf.getLocationInWindow(mState.mPoint);
            mState.mPoint[0] += x;
            mState.mPoint[1] += y;
            mState.mOuter = feed.outerViewport();
            mState.mHorizontal = viewport(row);
            mDown = SystemClock.uptimeMillis();
            final int[] start = mState.mPoint;
            new WindowPointer(mDown, MotionEvent.ACTION_DOWN, start[0], start[1]).perform(screen);
            // Cross touch slop before an instrumentation round trip can turn the drag into a hold.
            new WindowPointer(
                            mDown,
                            MotionEvent.ACTION_MOVE,
                            start[0] + mDx / 2f,
                            start[1] + mDy / 2f)
                    .perform(screen);
        }
    }

    private void drag(final Gestures state, final int dx, final int dy) {
        final StartDrag drag = new StartDrag(state, dx, dy);
        mActivity.getScenario().onActivity(drag);
        final int[] start = state.mPoint;
        final long down = drag.mDown;
        for (int i = 7; i <= 12; i++) {
            SystemClock.sleep(16);
            pointer(
                    down,
                    MotionEvent.ACTION_MOVE,
                    start[0] + dx * i / 12f,
                    start[1] + dy * i / 12f);
        }
        // Release after holding the final point, isolating pointer displacement from a fling.
        SystemClock.sleep(160);
        pointer(down, MotionEvent.ACTION_MOVE, start[0] + dx, start[1] + dy);
        pointer(down, MotionEvent.ACTION_UP, start[0] + dx, start[1] + dy);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    }

    private void pointer(final long down, final int action, final float x, final float y) {
        mActivity.getScenario().onActivity(new WindowPointer(down, action, x, y));
    }

    private static final class WindowPointer implements ActivityAction<Screen> {
        private final long mDown;
        private final int mAction;
        private final float mX;
        private final float mY;

        WindowPointer(final long down, final int action, final float x, final float y) {
            mDown = down;
            mAction = action;
            mX = x;
            mY = y;
        }

        @Override
        public void perform(final Screen screen) {
            final MotionEvent event =
                    MotionEvent.obtain(mDown, SystemClock.uptimeMillis(), mAction, mX, mY, 0);
            event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            try {
                screen.dispatchTouchEvent(event);
            } finally {
                event.recycle();
            }
        }
    }

    private static final class CheckDrag implements ActivityAction<Screen> {
        final Gestures mState;
        final boolean mHorizontal;

        CheckDrag(final Gestures state, final boolean horizontal) {
            mState = state;
            mHorizontal = horizontal;
        }

        @Override
        public void perform(final Screen screen) {
            final Feed feed = screen.mFeed;
            final Shelf target = feed.visible(mHorizontal ? 101 : 202);
            assertNotNull(target);
            final String outer = feed.outerViewport();
            final String inner = viewport(target);
            if (mHorizontal) {
                assertEquals(
                        "Horizontal drag leaves the outer list in place", mState.mOuter, outer);
                assertTrue("Touched shelf scrolls", !mState.mHorizontal.equals(inner));
                assertEquals(
                        "Untouched shelf remains at start", "0@0", viewport(feed.visible(202)));
            } else {
                assertEquals(
                        "Vertical drag leaves the touched shelf in place",
                        mState.mHorizontal,
                        inner);
                assertTrue("Outer list scrolls", !mState.mOuter.equals(outer));
            }
        }
    }

    @Test
    public void nativeOuterDrawsANewerSnapshotWhenAPreparedDuplicateAttaches()
            throws InterruptedException {
        final Handoff handoff = new Handoff();
        mActivity.getScenario().onActivity(handoff);
        assertTrue(
                "Timed out waiting for prepared duplicate snapshot draw",
                handoff.mDrawn.await(3, TimeUnit.SECONDS));
        mActivity.getScenario().onActivity(new CheckHandoff(handoff));
    }

    private static final class Handoff
            implements ActivityAction<Screen>, ViewTreeObserver.OnPreDrawListener {
        private final CountDownLatch mDrawn = new CountDownLatch(1);
        private Feed mFeed;
        private Shelf mDuplicate;

        @Override
        public void perform(final Screen screen) {
            mFeed = screen.open(false, false, false);
            final Shelf current = mFeed.show(0);
            assertEquals("2@-7 selected=3 focus=3/secondary", positionAndFocus(current, 2, 7));
            mFeed.mStore.saveState();
            mDuplicate = new Shelf(screen, ++mFeed.mNextSerial);
            mDuplicate.setLayoutParams(new ViewGroup.LayoutParams(WIDTH, HEIGHT));
            mFeed.bind(mDuplicate, 0);
            measure(mDuplicate);
            assertEquals(
                    "Detached preparation uses the currently saved history",
                    "2@-7",
                    viewport(mDuplicate));
            assertTrue(!mDuplicate.isAttachedToWindow());
            assertEquals("5@-13 selected=6 focus=6/secondary", positionAndFocus(current, 5, 13));
            mFeed.mOuter.getViewTreeObserver().addOnPreDrawListener(this);
            mFeed.mNative.setAdapter(new PremeasuredRows(mFeed, mDuplicate));
        }

        @Override
        public boolean onPreDraw() {
            if (mDuplicate.isAttachedToWindow()
                    && mDuplicate.mShelf.getChildCount() > 0
                    && "5@-13".equals(viewport(mDuplicate))) {
                mFeed.mOuter.getViewTreeObserver().removeOnPreDrawListener(this);
                mDrawn.countDown();
            }
            return true;
        }
    }

    private static final class CheckHandoff implements ActivityAction<Screen> {
        private final Handoff mHandoff;

        CheckHandoff(final Handoff handoff) {
            mHandoff = handoff;
        }

        @Override
        public void perform(final Screen screen) {
            mHandoff.mFeed.mOuter.getViewTreeObserver().removeOnPreDrawListener(mHandoff);
            final Shelf duplicate = mHandoff.mDuplicate;
            assertTrue(
                    "The native outer actually attached the prepared row",
                    duplicate.isAttachedToWindow());
            final String after =
                    duplicate.mShelf.getChildCount() == 0 ? "empty" : viewport(duplicate);
            assertEquals(
                    "First live owner advanced after the duplicate was measured", "5@-13", after);
            assertEquals(
                    "Newer viewport was drawn in a natural traversal",
                    0L,
                    mHandoff.mDrawn.getCount());
            duplicate.mShelf.requestFocus(View.FOCUS_FORWARD);
            assertEquals("5@-13 selected=6 focus=6/secondary", positionAndFocus(duplicate));
        }
    }

    private static final class PremeasuredRows extends NativeRows {
        private final Feed mFeed;
        private final Shelf mPrepared;

        PremeasuredRows(final Feed feed, final Shelf prepared) {
            super(feed);
            mFeed = feed;
            mPrepared = prepared;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            if (position != 0) return super.getView(position, recycled, parent);
            mFeed.bind(mPrepared, 0);
            return mPrepared;
        }
    }

    private static String positionAndFocus(final Shelf row, final int leading, final int inset) {
        final ListView<Cards> shelf = row.mShelf;
        final View first = leading(shelf);
        final int current = shelf.getPositionForView(first) * CARD - first.getLeft();
        scroll(shelf, leading * CARD + inset - current);
        shelf.setSelection(leading + 1);
        final View target = card(shelf, leading + 1);
        assertTrue("secondary button takes focus", target.findViewById(SECONDARY).requestFocus());
        return positionAndFocus(row);
    }

    private static String positionAndFocus(final Shelf row) {
        final ListView<Cards> shelf = row.mShelf;
        final View focus = shelf.findFocus();
        final int position = focus == null ? -1 : shelf.getPositionForView(focus);
        final String control =
                focus == null
                        ? "none"
                        : focus.getId() == SECONDARY
                                ? "secondary"
                                : focus.getId() == PRIMARY ? "primary" : "shelf";
        return viewport(row)
                + " selected="
                + shelf.getSelectedItemId()
                + " focus="
                + (position < 0 ? -1 : shelf.getItemIdAtPosition(position))
                + "/"
                + control;
    }

    private static String viewport(final Shelf row) {
        final View first = leading(row.mShelf);
        final int position = row.mShelf.getPositionForView(first);
        return row.mShelf.getItemIdAtPosition(position) + "@" + first.getLeft();
    }

    private static View leading(final ListView<?> shelf) {
        View first = null;
        for (int i = 0; i < shelf.getChildCount(); i++) {
            final View tile = shelf.getChildAt(i);
            if (tile.getRight() <= 0 || tile.getLeft() >= WIDTH) continue;
            if (first == null || tile.getLeft() < first.getLeft()) first = tile;
        }
        assertNotNull("Missing shelf cards", first);
        return first;
    }

    private static View card(final ListView<?> shelf, final int position) {
        for (int i = 0; i < shelf.getChildCount(); i++) {
            final View tile = shelf.getChildAt(i);
            if (shelf.getPositionForView(tile) == position) return tile;
        }
        throw new AssertionError("Missing card " + position);
    }

    private static void measure(final View view) {
        measure(view, HEIGHT);
    }

    private static void measure(final View view, final int height) {
        view.measure(
                View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, WIDTH, height);
    }

    private static void scroll(final AbstractAdapterView<?, ?> view, final int distance) {
        view.scrollForInput(-distance);
    }

    private static final class Feed {
        private final ShelfStateStore mStore;
        private final ViewGroup mOuter;
        private final ListView<NativeRows> mNative;
        private final RecyclerView mRecycler;
        private final List<String> mBindings = new ArrayList<>();
        private final Cards[] mCards = new Cards[KEYS.length];
        private int mNextSerial;
        private int mReuses;
        private int mPosition;

        private final boolean mReordered;

        Feed(
                final Screen activity,
                final boolean recycler,
                final boolean reordered,
                final boolean tall) {
            mStore = activity.mStore;
            mReordered = reordered;
            for (int i = 0; i < KEYS.length; i++) mCards[i] = new Cards(key(i), reordered);
            if (recycler) {
                mNative = null;
                mRecycler = new RecyclerView(activity);
                final LinearLayoutManager manager = new LinearLayoutManager(activity);
                manager.setItemPrefetchEnabled(false);
                mRecycler.setLayoutManager(manager);
                mRecycler.setItemAnimator(null);
                mRecycler.setItemViewCacheSize(0);
                mRecycler.setAdapter(new RecyclerRows(this));
                mOuter = mRecycler;
            } else {
                mRecycler = null;
                mNative = new ListView<>(activity);
                mNative.setItemViewCacheSize(0);
                mNative.setItemPrefetchEnabled(false);
                mNative.setAdapter(new NativeRows(this));
                mOuter = mNative;
            }
            final FrameLayout root = new FrameLayout(activity);
            activity.setContentView(root);
            final int height = tall ? HEIGHT * 2 : HEIGHT;
            root.addView(mOuter, new FrameLayout.LayoutParams(WIDTH, height, Gravity.CENTER));
            measure(mOuter, height);
        }

        Shelf show(final int position) {
            final int distance = (position - mPosition) * HEIGHT;
            if (mNative == null) mRecycler.scrollBy(0, distance);
            else scroll(mNative, distance);
            mPosition = position;
            for (int i = 0; i < mOuter.getChildCount(); i++) {
                final Shelf row = (Shelf) mOuter.getChildAt(i);
                if (row.mKey == key(position) && row.getBottom() > 0 && row.getTop() < HEIGHT) {
                    measure(row.mShelf);
                    return row;
                }
            }
            throw new AssertionError("Missing outer key " + key(position) + " after " + mBindings);
        }

        long key(final int position) {
            return KEYS[(position + (mReordered ? 2 : 0)) % KEYS.length];
        }

        Shelf visible(final long key) {
            for (int i = 0; i < mOuter.getChildCount(); i++) {
                final Shelf shelf = (Shelf) mOuter.getChildAt(i);
                if (shelf.mKey == key
                        && shelf.getBottom() > 0
                        && shelf.getTop() < mOuter.getHeight()) return shelf;
            }
            return null;
        }

        String outerViewport() {
            Shelf leading = null;
            for (int i = 0; i < mOuter.getChildCount(); i++) {
                final Shelf shelf = (Shelf) mOuter.getChildAt(i);
                if (shelf.getBottom() <= 0 || shelf.getTop() >= mOuter.getHeight()) continue;
                if (leading == null || shelf.getTop() < leading.getTop()) leading = shelf;
            }
            assertNotNull(leading);
            return leading.mKey + "@" + leading.getTop();
        }

        void bind(final Shelf row, final int position) {
            if (row.mKey != 0 && row.mKey != key(position)) mReuses++;
            row.mKey = key(position);
            mBindings.add(row.mSerial + "=" + row.mKey);
            mStore.bind(row.mKey, row.mShelf, mCards[position]);
        }
    }

    private static final class Shelf extends FrameLayout {
        final ListView<Cards> mShelf;
        final int mSerial;
        long mKey;

        Shelf(final Context context, final int serial) {
            super(context);
            mSerial = serial;
            final View inflated =
                    LayoutInflater.from(context)
                            .inflate(R.layout.instrumented_orientation_horizontal, this, false);
            mShelf = inflated.findViewById(R.id.parchment_view);
            mShelf.setUseLogicalDirection(true);
            mShelf.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            addView(mShelf, new LayoutParams(WIDTH, HEIGHT));
        }
    }

    private static class NativeRows extends BaseAdapter {
        private final Feed mFeed;

        NativeRows(final Feed feed) {
            mFeed = feed;
        }

        @Override
        public int getCount() {
            return KEYS.length;
        }

        @Override
        public Long getItem(final int position) {
            return mFeed.key(position);
        }

        @Override
        public long getItemId(final int position) {
            return mFeed.key(position);
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final Shelf row =
                    recycled == null
                            ? new Shelf(parent.getContext(), ++mFeed.mNextSerial)
                            : (Shelf) recycled;
            row.setLayoutParams(new ViewGroup.LayoutParams(WIDTH, HEIGHT));
            mFeed.bind(row, position);
            return row;
        }
    }

    private static final class Holder extends RecyclerView.ViewHolder {
        Holder(final View row) {
            super(row);
        }
    }

    private static final class RecyclerRows extends RecyclerView.Adapter<Holder> {
        private final Feed mFeed;

        RecyclerRows(final Feed feed) {
            mFeed = feed;
            setHasStableIds(true);
        }

        @Override
        public int getItemCount() {
            return KEYS.length;
        }

        @Override
        public long getItemId(final int position) {
            return mFeed.key(position);
        }

        @Override
        public Holder onCreateViewHolder(final ViewGroup parent, final int type) {
            final Shelf row = new Shelf(parent.getContext(), ++mFeed.mNextSerial);
            row.setLayoutParams(new RecyclerView.LayoutParams(WIDTH, HEIGHT));
            return new Holder(row);
        }

        @Override
        public void onBindViewHolder(final Holder holder, final int position) {
            mFeed.bind((Shelf) holder.itemView, position);
        }
    }

    private static final class Cards extends BaseAdapter {
        private final long mKey;
        private final boolean mMoved;
        private boolean mEmpty;

        Cards(final long key, final boolean moved) {
            mKey = key;
            mMoved = moved;
            mEmpty = moved;
        }

        @Override
        public int getCount() {
            return mEmpty ? 0 : 40;
        }

        @Override
        public Long getItem(final int position) {
            return getItemId(position);
        }

        @Override
        public long getItemId(final int position) {
            return (position + (mMoved ? 38 : 0)) % 40;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final LinearLayout card;
            if (recycled == null) {
                card = new LinearLayout(parent.getContext());
                card.setOrientation(LinearLayout.VERTICAL);
                card.setLayoutParams(new ViewGroup.LayoutParams(CARD, HEIGHT));
                for (final int id : new int[] {PRIMARY, SECONDARY}) {
                    final Button button = new Button(parent.getContext());
                    button.setId(id);
                    button.setFocusableInTouchMode(true);
                    final LinearLayout.LayoutParams size =
                            new LinearLayout.LayoutParams(id == SECONDARY ? 48 : CARD, HEIGHT / 2);
                    size.gravity = Gravity.LEFT;
                    card.addView(button, size);
                }
            } else card = (LinearLayout) recycled;
            bind(card, position);
            return card;
        }

        void bind(final View card, final int position) {
            ((Button) card.findViewById(PRIMARY)).setText(mKey + "/" + getItemId(position));
            ((Button) card.findViewById(SECONDARY)).setText("More");
        }
    }
}
