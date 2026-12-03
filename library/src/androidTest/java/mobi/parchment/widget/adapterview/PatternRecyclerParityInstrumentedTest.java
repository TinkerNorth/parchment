// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.os.ConditionVariable;
import android.os.Debug;
import android.os.SystemClock;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
import mobi.parchment.widget.adapterview.gridpatternview.PatternSnapHelper;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class PatternRecyclerParityInstrumentedTest {
    private static final int TILE = 80;
    private static final int WIDTH = 2 * TILE;
    private static final int HEIGHT = 192;
    private static final int COUNT = 4097;
    private static final int VELOCITY = 1400;

    private enum Mode {
        CORE,
        PATTERN,
        STOCK_GRID
    }

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mActivity =
            new ActivityScenarioRule<>(HarnessActivity.class);

    @Test
    public void compatibleFiniteGridsMatchEveryVisibleTileAcrossScrollReversalAndJump() {
        final Mode[] modes = Mode.values();
        for (int trial = 0; trial < 12; trial++) {
            final int direction = trial / modes.length % 2 == 0 ? 1 : -1;
            for (int order = 0; order < modes.length; order++) {
                final int index = (trial + direction * order + modes.length) % modes.length;
                final Compare compare = new Compare(modes[index], trial, order);
                mActivity.getScenario().onActivity(compare);
                if (modes[index] == Mode.PATTERN) {
                    assertTrue(
                            "group fling failed to settle at the exact next group",
                            compare.mSnapped.block(5000));
                    mActivity.getScenario().onActivity(new VerifySnap(compare));
                }
            }
        }
    }

    private static final class VerifySnap
            implements ActivityScenario.ActivityAction<HarnessActivity> {
        private final Compare mCompare;

        VerifySnap(final Compare compare) {
            mCompare = compare;
        }

        @Override
        public void perform(final HarnessActivity activity) {
            mCompare.assertWindow(mCompare.mSnapPosition / 2 * TILE);
            Log.i(
                    "ParchmentPatternBench",
                    "{\"mode\":\"PATTERN\",\"phase\":\"snap\",\"position\":"
                            + mCompare.mSnapPosition
                            + ",\"top\":0}");
        }
    }

    private static final class Compare extends RecyclerView.OnScrollListener
            implements ActivityScenario.ActivityAction<HarnessActivity> {
        private final Mode mMode;
        private final int mTrial;
        private final int mOrder;
        private final ConditionVariable mSnapped = new ConditionVariable();
        private final Counters mCounts = new Counters();
        private ViewGroup mHost;
        private RecyclerView mRecycler;
        private GridPatternView<BaseAdapter> mCore;
        private int mOffset;
        private int mSnapPosition = RecyclerView.NO_POSITION;

        Compare(final Mode mode, final int trial, final int order) {
            mMode = mode;
            mTrial = trial;
            mOrder = order;
        }

        @Override
        public void perform(final HarnessActivity activity) {
            final List<GridPatternItemDefinition> tiles =
                    Arrays.asList(
                            new GridPatternItemDefinition(0, 0, 1, 1),
                            new GridPatternItemDefinition(0, 1, 1, 1));
            final FrameLayout root = activity.content();
            root.removeAllViews();
            final PatternSnapHelper snap = new PatternSnapHelper();
            if (mMode == Mode.CORE) {
                final View inflated =
                        LayoutInflater.from(activity)
                                .inflate(R.layout.instrumented_finite_square_pattern, root, false);
                mCore = inflated.findViewById(R.id.parchment_view);
                mCore.addGridPatternGroupDefinition(tiles);
                mCore.setAdapter(new Rows(mCounts));
                mHost = mCore;
            } else {
                mRecycler = new RecyclerView(activity);
                final RecyclerView.LayoutManager layout;
                if (mMode == Mode.PATTERN) {
                    final GridPatternGroupDefinition group =
                            new GridPatternGroupDefinition(true, tiles);
                    layout =
                            new PatternLayoutManager(
                                    RecyclerView.VERTICAL, 0, 1f, Collections.singletonList(group));
                } else {
                    layout = new GridLayoutManager(activity, 2);
                }
                mRecycler.setLayoutManager(layout);
                mRecycler.setAdapter(new Holders(mCounts));
                mRecycler.setItemAnimator(null);
                mRecycler.setItemViewCacheSize(0);
                mHost = mRecycler;
            }
            root.addView(mHost, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
            mHost.measure(
                    View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY));
            mHost.layout(0, 0, WIDTH, HEIGHT);
            assertWindow(0);
            if (mMode == Mode.PATTERN) snap.attachToRecyclerView(mRecycler);
            move("forward", 51);
            move("reverse", -28);
            move("interior", 3);
            move("interior_reverse", -3);
            move("boundary", 26);
            move("boundary_reverse", -26);
            move("jump", 48000);
            if (mMode != Mode.PATTERN) return;
            final RecyclerView.LayoutManager layout = mRecycler.getLayoutManager();
            mSnapPosition = snap.findTargetSnapPosition(layout, 0, VELOCITY);
            assertEquals((mOffset / TILE + 1) * 2, mSnapPosition);
            mRecycler.addOnScrollListener(this);
            assertTrue(mRecycler.fling(0, VELOCITY));
        }

        @Override
        public void onScrollStateChanged(final RecyclerView recycler, final int state) {
            if (state != RecyclerView.SCROLL_STATE_IDLE) return;
            final View row = recycler.getLayoutManager().findViewByPosition(mSnapPosition);
            if (row != null && row.getTop() == 0) mSnapped.open();
        }

        private void move(final String phase, final int pixels) {
            mCounts.mBinds = 0;
            final long before = SystemClock.elapsedRealtimeNanos();
            final long cpuBefore = Debug.threadCpuTimeNanos();
            if (mCore != null) ((AbstractAdapterView<?, ?>) mCore).scrollForInput(-pixels);
            else mRecycler.scrollBy(0, pixels);
            final long cpu = Debug.threadCpuTimeNanos() - cpuBefore;
            final long elapsed = SystemClock.elapsedRealtimeNanos() - before;
            mOffset += pixels;
            final int visible = assertWindow(mOffset);
            if (mMode != Mode.STOCK_GRID) assertTrue(mCounts.mBinds <= 8);
            Log.i(
                    "ParchmentPatternBench",
                    "{\"mode\":\""
                            + mMode
                            + "\",\"phase\":\""
                            + phase
                            + "\",\"trial\":"
                            + mTrial
                            + ",\"order\":"
                            + mOrder
                            + ",\"offset_px\":"
                            + mOffset
                            + ",\"visible\":"
                            + visible
                            + ",\"attached\":"
                            + mHost.getChildCount()
                            + ",\"binds\":"
                            + mCounts.mBinds
                            + ",\"elapsed_ns\":"
                            + elapsed
                            + ",\"ui_cpu_ns\":"
                            + cpu
                            + "}");
        }

        private int assertWindow(final int offset) {
            assertTrue(mHost.getChildCount() <= 8);
            final int first = offset / TILE * 2;
            int position = first;
            for (int index = 0; index < mHost.getChildCount(); index++) {
                final TextView row = (TextView) mHost.getChildAt(index);
                if (row.getBottom() <= 0 || row.getTop() >= HEIGHT) continue;
                final int actual =
                        mCore == null
                                ? mRecycler.getChildAdapterPosition(row)
                                : mCore.getPositionForView(row);
                assertEquals(position, actual);
                assertEquals(label(position), row.getText().toString());
                final int left = position % 2 * TILE;
                final int top = position / 2 * TILE - offset;
                assertEquals(left, row.getLeft());
                assertEquals(left + TILE, row.getRight());
                assertEquals(top, row.getTop());
                assertEquals(top + TILE, row.getBottom());
                position++;
            }
            assertEquals(((offset + HEIGHT - 1) / TILE + 1) * 2, position);
            return position - first;
        }
    }

    private static String label(final int position) {
        return "Tile " + position;
    }

    private static final class Counters {
        private int mBinds;
    }

    private static final class Rows extends BaseAdapter {
        private final Counters mCounts;

        Rows(final Counters counts) {
            mCounts = counts;
        }

        @Override
        public int getCount() {
            return COUNT;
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
        public View getView(final int position, final View reusable, final ViewGroup parent) {
            final TextView row;
            if (reusable == null) {
                row = new TextView(parent.getContext());
                row.setLayoutParams(new ViewGroup.LayoutParams(TILE, TILE));
            } else {
                row = (TextView) reusable;
            }
            mCounts.mBinds++;
            row.setText(label(position));
            return row;
        }
    }

    private static final class Holder extends RecyclerView.ViewHolder {
        Holder(final TextView row) {
            super(row);
        }
    }

    private static final class Holders extends RecyclerView.Adapter<Holder> {
        private final Counters mCounts;

        Holders(final Counters counts) {
            mCounts = counts;
        }

        @Override
        public int getItemCount() {
            return COUNT;
        }

        @Override
        public Holder onCreateViewHolder(final ViewGroup parent, final int type) {
            final TextView row = new TextView(parent.getContext());
            row.setLayoutParams(new RecyclerView.LayoutParams(TILE, TILE));
            return new Holder(row);
        }

        @Override
        public void onBindViewHolder(final Holder holder, final int position) {
            mCounts.mBinds++;
            ((TextView) holder.itemView).setText(label(position));
        }
    }
}
