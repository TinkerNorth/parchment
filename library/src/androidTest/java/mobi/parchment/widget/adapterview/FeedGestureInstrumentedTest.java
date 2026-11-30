// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;

import android.content.Context;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.BaseAdapter;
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
    public void perpendicularSwipeReportsTheSwipedRowWithoutScrollingTheList() {
        final Record actions = attach();
        final long down = SystemClock.uptimeMillis();
        send(actions.mView, down, MotionEvent.ACTION_DOWN, 40, 150);
        send(actions.mView, down, MotionEvent.ACTION_MOVE, 240, 150);
        send(actions.mView, down, MotionEvent.ACTION_UP, 245, 150);
        assertEquals(1, actions.mFrom);
        assertEquals(View.FOCUS_RIGHT, actions.mDirection);
    }

    private Record attach() {
        final ParchmentViewHarness<ListView<BaseAdapter>> harness =
                ParchmentViewHarness.attach(
                        mRule.getScenario(), R.layout.instrumented_surface_list, 300, 300);
        final Context context = ApplicationProvider.getApplicationContext();
        harness.setAdapter(new FixedSizeAdapter(context, 10, 300, 100));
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

    private static final class Record
            implements OnItemGestureListener,
                    ParchmentViewHarness.ViewSetup<ListView<BaseAdapter>> {
        ListView<BaseAdapter> mView;
        volatile int mFrom = -1, mTo = -1, mDirection;

        @Override
        public void setUp(final ListView<BaseAdapter> view) {
            view.setOnItemGestureListener(this);
            mView = view;
        }

        @Override
        public boolean canDrag(final int position) {
            return true;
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
