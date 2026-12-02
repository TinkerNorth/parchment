// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.os.ConditionVariable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.LinearSnapHelper;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import mobi.parchment.harness.AttachScrollListener;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.harness.ParchmentViewHarness;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class LiveSnapParityInstrumentedTest {
    private static final int VIEWPORT_WIDTH = 360;
    private static final int ROW_HEIGHT = 600;
    private static final int INITIAL_WIDTH = 180;
    private static final int CHANGED_WIDTH = 240;
    private static final int ROW_COUNT = 10;
    private static final int TARGET = 0;
    private static final int DISTANCE = 240;
    private static final int START_Y = 500;
    private static final int GESTURE_STEPS = 8;
    private static final int TIMEOUT_MS = 5000;

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mActivityRule =
            new ActivityScenarioRule<>(HarnessActivity.class);

    @Test
    public void parchmentRemeasuresAndRedrawsTheSameVisibleRowDuringTheReleaseSnap() {
        final Probe probe = new Probe();
        final ParchmentViewHarness<ListView<BaseAdapter>> harness =
                ParchmentViewHarness.attach(
                        mActivityRule.getScenario(),
                        R.layout.instrumented_settle_list_center,
                        VIEWPORT_WIDTH,
                        ROW_HEIGHT);
        harness.setAdapter(new PlatformRows(probe));
        probe.awaitInitialDraw();
        harness.apply(new AttachScrollListener<>(probe));
        harness.dragAndRelease(
                INITIAL_WIDTH, START_Y, INITIAL_WIDTH, START_Y - DISTANCE, GESTURE_STEPS);
        probe.assertLiveUpdate();
    }

    @Test
    public void recyclerViewRemeasuresAndRedrawsTheSameVisibleRowDuringTheSnapHelperSettle() {
        final Probe probe = new Probe();
        final RecyclerSnap snap = new RecyclerSnap(probe);
        mActivityRule.getScenario().onActivity(snap);
        probe.awaitInitialDraw();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(snap);
        probe.assertLiveUpdate();
    }

    private static final class Probe extends RecyclerView.OnScrollListener
            implements OnScrollListener, Runnable {
        private final ConditionVariable mInitialDraw = new ConditionVariable();
        private final ConditionVariable mIdle = new ConditionVariable();
        private final Rect mVisible = new Rect();
        private Row mTarget;
        private boolean mSettling;
        private boolean mRequested;
        private boolean mDrewChange;
        private int mRequestTop;
        private int mDrawTop;
        private int mIdleTop;
        private int mIdlePosition;

        @Override
        public void onScrolled(final AbstractAdapterView<?, ?> view, final int displacement) {}

        @Override
        public void onScrollStateChanged(
                final AbstractAdapterView<?, ?> view, final ScrollState state) {
            if (state == ScrollState.dragging) return;
            stateChanged(state == ScrollState.settling);
        }

        @Override
        public void onScrollStateChanged(final RecyclerView view, final int state) {
            if (state == RecyclerView.SCROLL_STATE_DRAGGING) return;
            stateChanged(state == RecyclerView.SCROLL_STATE_SETTLING);
        }

        private void stateChanged(final boolean settling) {
            mSettling = settling;
            if (settling) {
                mTarget.postOnAnimation(this);
            } else if (mRequested) {
                mIdleTop = mTarget.getTop();
                mIdlePosition = adapterPosition(mTarget);
                mIdle.open();
            }
        }

        @Override
        public void run() {
            if (!mSettling || mRequested) return;
            mRequested = true;
            mRequestTop = mTarget.getTop();
            mTarget.getLayoutParams().width = CHANGED_WIDTH;
            mTarget.mColor = Color.BLUE;
            mTarget.requestLayout();
            mTarget.invalidate();
        }

        private static int adapterPosition(final Row row) {
            if (row.getParent() instanceof RecyclerView) {
                final RecyclerView host = (RecyclerView) row.getParent();
                return host.getChildAdapterPosition(row);
            }
            final AbstractAdapterView<?, ?> host = (AbstractAdapterView<?, ?>) row.getParent();
            if (host == null) return -1;
            return host.getPositionForView(row);
        }

        private void drawn(final Row row) {
            if (row.mPosition != TARGET || !row.getLocalVisibleRect(mVisible)) return;
            if (mTarget == null && row.mColor == Color.RED && row.getWidth() == INITIAL_WIDTH) {
                mTarget = row;
                mInitialDraw.open();
            }
            if (row != mTarget || !mSettling || !mRequested || row.mColor != Color.BLUE) return;
            if (row.getWidth() != CHANGED_WIDTH || row.getMeasuredWidth() != CHANGED_WIDTH) return;
            if (adapterPosition(row) != TARGET || mDrewChange) return;
            mDrewChange = true;
            mDrawTop = row.getTop();
        }

        private void awaitInitialDraw() {
            assertTrue(
                    "the original row never drew at its initial width",
                    mInitialDraw.block(TIMEOUT_MS));
        }

        private void assertLiveUpdate() {
            assertTrue("the snap never settled after the layout request", mIdle.block(TIMEOUT_MS));
            assertNotEquals("the row was already aligned when changed", 0, mRequestTop);
            assertTrue("the resized row never drew blue during settling", mDrewChange);
            assertNotEquals("the row had already reached its snap point on redraw", 0, mDrawTop);
            assertEquals(TARGET, mIdlePosition);
            assertEquals("the same row must finish centered", 0, mIdleTop);
        }
    }

    private static final class Row extends View {
        private final Probe mProbe;
        private int mPosition;
        private int mColor = Color.RED;

        private Row(final Context context, final Probe probe) {
            super(context);
            mProbe = probe;
        }

        @Override
        protected void onDraw(final Canvas canvas) {
            super.onDraw(canvas);
            canvas.drawColor(mColor);
            mProbe.drawn(this);
        }
    }

    private static final class PlatformRows extends BaseAdapter {
        private final Probe mProbe;

        private PlatformRows(final Probe probe) {
            mProbe = probe;
        }

        @Override
        public int getCount() {
            return ROW_COUNT;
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
            final Row row;
            if (convertView == null) {
                row = new Row(parent.getContext(), mProbe);
                row.setLayoutParams(new ViewGroup.LayoutParams(INITIAL_WIDTH, ROW_HEIGHT));
            } else {
                row = (Row) convertView;
            }
            row.mPosition = position;
            return row;
        }
    }

    private static final class Holder extends RecyclerView.ViewHolder {
        private final Row mRow;

        private Holder(final Row row) {
            super(row);
            mRow = row;
        }
    }

    private static final class RecyclerRows extends RecyclerView.Adapter<Holder> {
        private final Probe mProbe;

        private RecyclerRows(final Probe probe) {
            mProbe = probe;
        }

        @Override
        public int getItemCount() {
            return ROW_COUNT;
        }

        @Override
        public Holder onCreateViewHolder(final ViewGroup parent, final int type) {
            final Row row = new Row(parent.getContext(), mProbe);
            row.setLayoutParams(new RecyclerView.LayoutParams(INITIAL_WIDTH, ROW_HEIGHT));
            return new Holder(row);
        }

        @Override
        public void onBindViewHolder(final Holder holder, final int position) {
            holder.mRow.mPosition = position;
        }
    }

    private static final class RecyclerSnap
            implements ActivityScenario.ActivityAction<HarnessActivity>, Runnable {
        private final Probe mProbe;
        private RecyclerView mRecycler;

        private RecyclerSnap(final Probe probe) {
            mProbe = probe;
        }

        @Override
        public void perform(final HarnessActivity activity) {
            mRecycler = new RecyclerView(activity);
            mRecycler.setLayoutManager(new LinearLayoutManager(activity));
            mRecycler.setAdapter(new RecyclerRows(mProbe));
            activity.content()
                    .addView(mRecycler, new FrameLayout.LayoutParams(VIEWPORT_WIDTH, ROW_HEIGHT));
        }

        @Override
        public void run() {
            mRecycler.addOnScrollListener(mProbe);
            mRecycler.scrollBy(0, DISTANCE);
            final LinearSnapHelper snap = new LinearSnapHelper();
            snap.attachToRecyclerView(mRecycler);
        }
    }
}
