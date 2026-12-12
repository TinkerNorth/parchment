// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Context;
import android.database.MatrixCursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.ConditionVariable;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.SimpleCursorAdapter;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import mobi.parchment.harness.FixedSizeAdapter;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.harness.ParchmentViewHarness;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class FeedGestureInstrumentedTest {
    @Rule
    public final ActivityScenarioRule<HarnessActivity> mRule =
            new ActivityScenarioRule<>(HarnessActivity.class);

    @Test
    public void systemLongPressMovesTheItemToTheDropTarget() {
        final Record actions = attach();
        final long down = SystemClock.uptimeMillis();
        send(actions.mView, down, MotionEvent.ACTION_DOWN, 150, 50);
        SystemClock.sleep(ViewConfiguration.getLongPressTimeout() + 100L);
        send(actions.mView, down, MotionEvent.ACTION_MOVE, 150, 245);
        send(actions.mView, down, MotionEvent.ACTION_UP, 150, 245);
        assertEquals(0, actions.mFrom);
        assertEquals(2, actions.mTo);
    }

    @Test
    public void aDeclinedDragDeliversOneLongClickWithTheScrolledRowsStableId() {
        final Context context = ApplicationProvider.getApplicationContext();
        try (final MatrixCursor cards = new MatrixCursor(new String[] {"_id", "title"})) {
            for (int position = 0; position < 20; position++) {
                cards.addRow(new Object[] {1000L + position, "Card " + position});
            }
            final SimpleCursorAdapter adapter =
                    new SimpleCursorAdapter(
                            context,
                            android.R.layout.simple_list_item_1,
                            cards,
                            new String[] {"title"},
                            new int[] {android.R.id.text1},
                            0);
            final Record actions = attach(adapter);
            final LongClick click = new LongClick(actions);
            InstrumentationRegistry.getInstrumentation().runOnMainSync(click);
            final long down = SystemClock.uptimeMillis();
            send(actions.mView, down, MotionEvent.ACTION_DOWN, 150, click.mY);
            assertTrue("Timed out waiting for the long click", click.mReceived.block(5000));
            send(actions.mView, down, MotionEvent.ACTION_UP, 150, click.mY);

            assertEquals(1, click.mLongClicks);
            assertSame(click.mExpectedRow, click.mRow);
            assertEquals(click.mExpectedPosition, click.mPosition);
            assertEquals(1000L + click.mExpectedPosition, click.mId);
            assertEquals(0, click.mClicks);
            assertEquals(click.mExpectedPosition, actions.mDeclinedPosition);
            assertEquals(-1, actions.mFrom);
        }
    }

    @Test
    public void perpendicularSwipeReportsTheSwipedRowWithoutScrollingTheList() {
        final Record actions = attach();
        final long down = SystemClock.uptimeMillis();
        send(actions.mView, down, MotionEvent.ACTION_DOWN, 40, 150);
        send(actions.mView, down, MotionEvent.ACTION_MOVE, 240, 150);
        send(actions.mView, down, MotionEvent.ACTION_UP, 245, 150);
        assertEquals(1, actions.mFrom);
        assertEquals(View.FOCUS_RIGHT, actions.mDirection);
    }

    @Test
    public void aLongPressOutsideTheGripDeliversTheRowLongClickWithoutReordering() {
        final GripRecord gallery = gripGallery();
        final int sourceY = gallery.rowCenter(1);
        final long down = SystemClock.uptimeMillis();
        gallery.touch(down, MotionEvent.ACTION_DOWN, 150, sourceY);
        assertTrue("The row's long click was not delivered", gallery.mLongClick.block(5000));
        gallery.touch(down, MotionEvent.ACTION_MOVE, 150, gallery.rowCenter(2));
        gallery.touch(down, MotionEvent.ACTION_UP, 150, gallery.rowCenter(2));
        assertEquals(1, gallery.mLongClickPosition);
        assertEquals(-1, gallery.mFrom);
    }

    @Test
    public void theGripPaintsOnlyTheCurrentDropRowAndClearsItOnCancelAndDrop() {
        final GripRecord gallery = gripGallery();
        final long first = gallery.holdGrip(1);
        gallery.touch(first, MotionEvent.ACTION_MOVE, 40, gallery.rowCenter(0));
        gallery.awaitFeedback(0, true);
        gallery.touch(first, MotionEvent.ACTION_MOVE, 40, gallery.rowCenter(2));
        gallery.awaitFeedback(2, true);
        gallery.awaitFeedback(0, false);
        gallery.touch(first, MotionEvent.ACTION_CANCEL, 40, gallery.rowCenter(2));
        gallery.awaitFeedback(2, false);
        assertEquals(-1, gallery.mFrom);

        final long second = gallery.holdGrip(1);
        gallery.touch(second, MotionEvent.ACTION_MOVE, 40, gallery.rowCenter(2));
        gallery.awaitFeedback(2, true);
        assertEquals(1, gallery.mPaintedFrom);
        assertEquals(2, gallery.mPaintedTo);
        assertEquals(gallery.mPaintedTo, gallery.mPaintedRowPosition);
        gallery.touch(second, MotionEvent.ACTION_UP, 40, gallery.rowCenter(2));
        assertEquals(gallery.mPaintedFrom, gallery.mFrom);
        assertEquals(gallery.mPaintedTo, gallery.mTo);
        gallery.awaitFeedback(2, false);
    }

    private GripRecord gripGallery() {
        final ParchmentViewHarness<ListView<BaseAdapter>> harness =
                ParchmentViewHarness.attach(
                        mRule.getScenario(), R.layout.instrumented_surface_list, 300, 300);
        harness.setAdapter(new GripRows(ApplicationProvider.getApplicationContext()));
        final GripRecord record = new GripRecord(harness);
        harness.apply(record);
        return record;
    }

    private static final class GripRows extends ArrayAdapter<String> {
        GripRows(final Context context) {
            super(
                    context,
                    android.R.layout.simple_list_item_1,
                    new String[] {"One", "Two", "Three"});
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            if (recycled != null) return recycled;
            final FrameLayout row = new FrameLayout(parent.getContext());
            row.setLayoutParams(new ViewGroup.LayoutParams(300, 100));
            row.setBackgroundColor(Color.WHITE);
            final View grip = new View(parent.getContext());
            grip.setTag(GripRows.class);
            grip.setBackgroundColor(Color.BLUE);
            final FrameLayout.LayoutParams bounds = new FrameLayout.LayoutParams(40, 40);
            bounds.leftMargin = 24;
            bounds.topMargin = 30;
            row.addView(grip, bounds);
            return row;
        }
    }

    private static final class GripRecord extends Record
            implements AdapterView.OnItemLongClickListener {
        private final ParchmentViewHarness<ListView<BaseAdapter>> mHarness;
        private final Instrumentation mInstrument = InstrumentationRegistry.getInstrumentation();
        private final UiAutomation mScreen = mInstrument.getUiAutomation();
        private final ConditionVariable mLongClick = new ConditionVariable();
        private final ConditionVariable mGripRequested = new ConditionVariable();
        private final int[] mOrigin = new int[2];
        private final Paint mPaint = new Paint();
        private int mLongClickPosition = -1;
        private volatile int mPaintedFrom, mPaintedTo, mPaintedRowPosition;

        GripRecord(final ParchmentViewHarness<ListView<BaseAdapter>> harness) {
            mHarness = harness;
            mPaint.setColor(Color.MAGENTA);
        }

        @Override
        public void setUp(final ListView<BaseAdapter> view) {
            super.setUp(view);
            view.setOnItemLongClickListener(this);
            view.getLocationOnScreen(mOrigin);
        }

        @Override
        public View getDragHandle(final View row, final int position) {
            mGripRequested.open();
            return row.findViewWithTag(GripRows.class);
        }

        @Override
        public void onDrawDropTarget(
                final Canvas canvas, final View target, final int from, final int to) {
            mPaintedFrom = from;
            mPaintedTo = to;
            mPaintedRowPosition = mView.getPositionForView(target);
            canvas.drawRect(8, -8, 24, 8, mPaint);
        }

        @Override
        public boolean onItemLongClick(
                final AdapterView<?> parent, final View row, final int position, final long id) {
            mLongClickPosition = position;
            mLongClick.open();
            return true;
        }

        int rowCenter(final int position) {
            return mHarness.children().topOfAdapterPosition(position) + 50;
        }

        long holdGrip(final int position) {
            final long down = SystemClock.uptimeMillis();
            mGripRequested.close();
            touch(down, MotionEvent.ACTION_DOWN, 40, rowCenter(position));
            assertTrue("The long press reached the drag handle", mGripRequested.block(5000));
            mInstrument.waitForIdleSync();
            return down;
        }

        void touch(final long down, final int action, final int x, final int y) {
            final MotionEvent event =
                    MotionEvent.obtain(
                            down,
                            SystemClock.uptimeMillis(),
                            action,
                            mOrigin[0] + x,
                            mOrigin[1] + y,
                            0);
            event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            try {
                mInstrument.sendPointerSync(event);
                mInstrument.waitForIdleSync();
            } finally {
                event.recycle();
            }
        }

        void awaitFeedback(final int position, final boolean visible) {
            final int x = mOrigin[0] + 16;
            final int top = mOrigin[1] + mHarness.children().topOfAdapterPosition(position);
            final long deadline = SystemClock.uptimeMillis() + 5000;
            while (SystemClock.uptimeMillis() < deadline) {
                final Bitmap screen = mScreen.takeScreenshot();
                if (screen != null) {
                    try {
                        final boolean painted = screen.getPixel(x, top + 4) == Color.MAGENTA;
                        final boolean leaked =
                                top >= 4 && screen.getPixel(x, top - 4) == Color.MAGENTA;
                        if (painted == visible && !leaked) return;
                    } finally {
                        screen.recycle();
                    }
                }
                SystemClock.sleep(16);
            }
            throw new AssertionError(
                    "Drop feedback on row " + position + " should be visible=" + visible);
        }
    }

    private Record attach() {
        final Context context = ApplicationProvider.getApplicationContext();
        return attach(new FixedSizeAdapter(context, 10, 300, 100));
    }

    private Record attach(final BaseAdapter adapter) {
        final ParchmentViewHarness<ListView<BaseAdapter>> harness =
                ParchmentViewHarness.attach(
                        mRule.getScenario(), R.layout.instrumented_surface_list, 300, 300);
        harness.setAdapter(adapter);
        final Record record = new Record();
        harness.apply(record);
        return record;
    }

    private static void send(
            final View view, final long down, final int action, final int x, final int y) {
        final MotionEvent event =
                MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0);
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        try {
            InstrumentationRegistry.getInstrumentation().runOnMainSync(new Send(view, event));
        } finally {
            event.recycle();
        }
    }

    private static final class Send implements Runnable {
        private final View mTarget;
        private final MotionEvent mEvent;

        Send(final View target, final MotionEvent event) {
            mTarget = target;
            mEvent = event;
        }

        @Override
        public void run() {
            mTarget.dispatchTouchEvent(mEvent);
        }
    }

    private static final class LongClick
            implements Runnable,
                    AdapterView.OnItemLongClickListener,
                    AdapterView.OnItemClickListener {
        private final Record mActions;
        private final ConditionVariable mReceived = new ConditionVariable();
        private View mExpectedRow;
        private int mExpectedPosition;
        private int mY;
        private View mRow;
        private int mPosition;
        private long mId;
        private int mLongClicks;
        private int mClicks;

        LongClick(final Record actions) {
            mActions = actions;
        }

        @Override
        public void run() {
            final AbstractAdapterView<?, ?> view = mActions.mView;
            mActions.mCanDrag = false;
            view.scrollForInput(-2 * view.getChildAt(0).getHeight());
            mExpectedRow = view.getChildAt(1);
            mExpectedPosition = view.getPositionForView(mExpectedRow);
            assertTrue(mExpectedPosition > 1);
            mY = (mExpectedRow.getTop() + mExpectedRow.getBottom()) / 2;
            assertTrue(mY > 0 && mY < view.getHeight());
            view.setOnItemClickListener(this);
            view.setOnItemLongClickListener(this);
        }

        @Override
        public boolean onItemLongClick(
                final AdapterView<?> parent, final View row, final int position, final long id) {
            mLongClicks++;
            mRow = row;
            mPosition = position;
            mId = id;
            mReceived.open();
            return true;
        }

        @Override
        public void onItemClick(
                final AdapterView<?> parent, final View row, final int position, final long id) {
            mClicks++;
        }
    }

    private static class Record
            implements OnItemGestureListener,
                    ParchmentViewHarness.ViewSetup<ListView<BaseAdapter>> {
        ListView<BaseAdapter> mView;
        boolean mCanDrag = true;
        int mDeclinedPosition = -1;
        volatile int mFrom = -1, mTo = -1, mDirection;

        @Override
        public void setUp(final ListView<BaseAdapter> view) {
            view.setOnItemGestureListener(this);
            mView = view;
        }

        @Override
        public boolean canDrag(final int position) {
            if (!mCanDrag) mDeclinedPosition = position;
            return mCanDrag;
        }

        @Override
        public boolean canSwipe(final int position, final int direction) {
            return true;
        }

        @Override
        public boolean onMove(final int from, final int to) {
            mFrom = from;
            mTo = to;
            return true;
        }

        @Override
        public boolean onSwipe(final int position, final int direction) {
            mFrom = position;
            mDirection = direction;
            return true;
        }
    }
}
