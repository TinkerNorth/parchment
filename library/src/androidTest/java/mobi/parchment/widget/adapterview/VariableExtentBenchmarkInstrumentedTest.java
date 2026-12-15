// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.os.Debug;
import android.os.SystemClock;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class VariableExtentBenchmarkInstrumentedTest {
    private static final String TAG = "ParchmentExtentBench";
    private static final int WIDTH = 160;
    private static final int HEIGHT = 192;
    private static final int ROWS = 4096;
    private static final int LARGE_COUNT = 1_000_003;
    private static final int JUMP = 48_013;
    private static final int[] EXTENTS = {31, 70, 43, 19, 82};
    private static final int FIRST_GAP_ROW = firstVisibleAt(HEIGHT - 1) + 1;
    private static final int END_GAP_ROW = firstVisibleAt(JUMP);

    private static int firstVisibleAt(final int offset) {
        int position = 0;
        int start = 0;
        while (start + extent(position) <= offset) {
            start += extent(position);
            position++;
        }
        return position;
    }

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mActivity =
            new ActivityScenarioRule<>(HarnessActivity.class);

    private enum Mode {
        MEASURED,
        INDEXED,
        COMPOSITE,
        ANDROIDX,
        LARGE_ROWS,
        LARGE_PREFIX,
        SOURCE_CONTRADICTION,
        DESTINATION_CONTRADICTION
    }

    @Test
    public void matchedVariableRowsReportColdAndWarmPixelJumps() {
        final Mode[] modes = {Mode.MEASURED, Mode.INDEXED, Mode.COMPOSITE, Mode.ANDROIDX};
        for (int round = 0; round < modes.length; round++) {
            for (int index = 0; index < modes.length; index++) {
                final Mode mode = modes[(round + index) % modes.length];
                mActivity.getScenario().onActivity(new Run(mode, round));
            }
        }
    }

    @Test
    public void largeCatalogJumpsUseTheApplicationsExactPrefixWithoutBuildingARowArray() {
        final Mode[] modes = {Mode.LARGE_ROWS, Mode.LARGE_PREFIX};
        for (int round = 0; round < modes.length; round++) {
            for (int index = 0; index < modes.length; index++) {
                mActivity
                        .getScenario()
                        .onActivity(new Run(modes[(round + index) % modes.length], round));
            }
        }
    }

    @Test
    public void contradictoryPrefixesReportMeasuredReplayAndNewGenerationRecovery() {
        final Mode[] modes = {
            Mode.LARGE_PREFIX, Mode.SOURCE_CONTRADICTION, Mode.DESTINATION_CONTRADICTION
        };
        for (int round = 0; round < modes.length; round++) {
            for (int index = 0; index < modes.length; index++) {
                mActivity
                        .getScenario()
                        .onActivity(new Run(modes[(round + index) % modes.length], round));
            }
        }
    }

    private static final class Counters {
        private int mBinds;
        private int mCreates;
        private int mMeasures;
        private int mMetadata;
        private int mPrefixes;
        private int mBadPrefixes;
        private int mGapPixels;
        private int mGapBinds;

        void reset() {
            mBinds = 0;
            mCreates = 0;
            mMeasures = 0;
            mMetadata = 0;
            mPrefixes = 0;
            mBadPrefixes = 0;
            mGapPixels = 0;
            mGapBinds = 0;
        }
    }

    private static final class Run implements ActivityScenario.ActivityAction<HarnessActivity> {
        private final Mode mMode;
        private final int mRound;
        private final Counters mCounts = new Counters();
        private ContradictoryRows mContradiction;
        private RecyclerView mRecycler;
        private ListView<BaseAdapter> mList;

        Run(final Mode mode, final int round) {
            mMode = mode;
            mRound = round;
        }

        @Override
        public void perform(final HarnessActivity activity) {
            final FrameLayout root = activity.content();
            root.removeAllViews();
            final ViewGroup host;
            if (mMode == Mode.ANDROIDX) {
                mRecycler = new RecyclerView(activity);
                mRecycler.setLayoutManager(new LinearLayoutManager(activity));
                mRecycler.setItemAnimator(null);
                mRecycler.setItemViewCacheSize(0);
                mRecycler.setAdapter(new Holders(mCounts));
                host = mRecycler;
            } else {
                final View inflated =
                        LayoutInflater.from(activity)
                                .inflate(R.layout.instrumented_snap_start, root, false);
                mList = inflated.findViewById(R.id.parchment_view);
                mList.setAdapter(rows());
                host = mList;
            }
            root.addView(host, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
            host.measure(
                    View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY));
            host.layout(0, 0, WIDTH, HEIGHT);
            assertWindow(host, 0);
            assertEquals(0, mCounts.mMetadata);
            jump(host, "cold_forward", JUMP, JUMP);
            jump(host, "warm_reverse", -JUMP, 0);
            if (mContradiction != null) {
                mContradiction.repair();
                jump(host, "repaired_forward", JUMP, JUMP);
                jump(host, "repaired_reverse", -JUMP, 0);
            } else {
                jump(host, "warm_forward", JUMP, JUMP);
            }
        }

        private BaseAdapter rows() {
            if (mMode == Mode.SOURCE_CONTRADICTION || mMode == Mode.DESTINATION_CONTRADICTION) {
                // Row 1 is already drawn. Row 980 is the first fully visible destination row.
                final int wrong = mMode == Mode.SOURCE_CONTRADICTION ? 1 : 980;
                mContradiction = new ContradictoryRows(mCounts, wrong);
                return mContradiction;
            }
            if (mMode == Mode.LARGE_ROWS) return new KnownRows(mCounts, LARGE_COUNT);
            if (mMode == Mode.LARGE_PREFIX) return new PrefixRows(mCounts);
            if (mMode == Mode.MEASURED) return new Rows(mCounts);
            if (mMode == Mode.INDEXED) return new KnownRows(mCounts, ROWS);
            final int split = EXTENTS.length * 100;
            final SectionAdapter tail = new SectionAdapter(1, false);
            tail.insertSection(0, new KnownRows(mCounts, ROWS - split));
            final SectionAdapter sections = new SectionAdapter(2, false);
            sections.insertSection(0, new KnownRows(mCounts, split));
            sections.insertSection(1, tail);
            return sections;
        }

        private void jump(
                final ViewGroup host, final String phase, final int pixels, final int offset) {
            mCounts.reset();
            final long before = SystemClock.elapsedRealtimeNanos();
            final long cpuBefore = Debug.threadCpuTimeNanos();
            if (mRecycler != null) mRecycler.scrollBy(0, pixels);
            else ((AbstractAdapterView<?, ?>) mList).scrollForInput(-pixels);
            final long cpu = Debug.threadCpuTimeNanos() - cpuBefore;
            final long elapsed = SystemClock.elapsedRealtimeNanos() - before;
            final int visible = assertWindow(host, offset);
            Log.i(
                    TAG,
                    "{\"mode\":\""
                            + mMode
                            + "\",\"round\":"
                            + mRound
                            + ",\"phase\":\""
                            + phase
                            + "\",\"offset_px\":"
                            + offset
                            + ",\"visible\":"
                            + visible
                            + ",\"binds\":"
                            + mCounts.mBinds
                            + ",\"creates\":"
                            + mCounts.mCreates
                            + ",\"measures\":"
                            + mCounts.mMeasures
                            + ",\"metadata\":"
                            + mCounts.mMetadata
                            + ",\"prefix_queries\":"
                            + mCounts.mPrefixes
                            + ",\"incorrect_prefix_reads\":"
                            + mCounts.mBadPrefixes
                            + ",\"gap_binds\":"
                            + mCounts.mGapBinds
                            + ",\"gap_pixels_bound\":"
                            + mCounts.mGapPixels
                            + ",\"elapsed_ns\":"
                            + elapsed
                            + ",\"ui_cpu_ns\":"
                            + cpu
                            + "}");
            if (mMode == Mode.LARGE_PREFIX
                    || (mContradiction != null && mContradiction.mRepaired)) {
                assertTrue(
                        "prefix queries: " + mCounts.mPrefixes,
                        mCounts.mPrefixes > 0 && mCounts.mPrefixes < 128);
                assertTrue("visible binds: " + mCounts.mBinds, mCounts.mBinds <= visible + 2);
                assertEquals(0, mCounts.mMetadata);
            } else if (mContradiction != null) {
                assertEquals(0, mCounts.mMetadata);
                assertEquals(0, mCounts.mGapBinds);
                assertTrue("bounded binds: " + mCounts.mBinds, mCounts.mBinds <= visible + 4);
                assertTrue(
                        "prefix queries: " + mCounts.mPrefixes,
                        mCounts.mPrefixes > 0 && mCounts.mPrefixes < 128);
                if (phase.equals("cold_forward")) {
                    assertTrue("Encountered a bad prefix", mCounts.mBadPrefixes > 0);
                }
            } else if (mMode == Mode.INDEXED
                    || mMode == Mode.COMPOSITE
                    || mMode == Mode.LARGE_ROWS) {
                assertTrue("visible binds: " + mCounts.mBinds, mCounts.mBinds <= visible + 2);
                if (phase.equals("cold_forward")) {
                    assertTrue(
                            "lazy metadata reads: " + mCounts.mMetadata,
                            mCounts.mMetadata > 0 && mCounts.mMetadata < 1_100);
                } else {
                    assertEquals(0, mCounts.mMetadata);
                }
            } else {
                assertEquals(0, mCounts.mMetadata);
            }
        }

        private int assertWindow(final ViewGroup host, final int offset) {
            int position = 0;
            int top = -offset;
            while (top + extent(position) <= 0) top += extent(position++);
            int visible = 0;
            for (int index = 0; index < host.getChildCount(); index++) {
                final View row = host.getChildAt(index);
                if (row.getBottom() <= 0 || row.getTop() >= HEIGHT) continue;
                final int actual =
                        mRecycler == null
                                ? mList.getPositionForView(row)
                                : mRecycler.getChildAdapterPosition(row);
                assertEquals(position, actual);
                assertEquals(0, row.getLeft());
                assertEquals(WIDTH, row.getRight());
                assertEquals(top, row.getTop());
                top += extent(position++);
                assertEquals(top, row.getBottom());
                visible++;
            }
            assertTrue(top >= HEIGHT);
            return visible;
        }
    }

    private static int extent(final int position) {
        return EXTENTS[position % EXTENTS.length];
    }

    private static final class Row extends View {
        private final Counters mCounts;

        Row(final ViewGroup parent, final Counters counts, final ViewGroup.LayoutParams params) {
            super(parent.getContext());
            mCounts = counts;
            counts.mCreates++;
            setLayoutParams(params);
        }

        void bind(final int position) {
            mCounts.mBinds++;
            final int height = extent(position);
            if (position >= FIRST_GAP_ROW && position < END_GAP_ROW) {
                mCounts.mGapBinds++;
                mCounts.mGapPixels += height;
            }
            final ViewGroup.LayoutParams params = getLayoutParams();
            if (params.height == height) return;
            params.height = height;
            setLayoutParams(params);
        }

        @Override
        protected void onMeasure(final int width, final int height) {
            mCounts.mMeasures++;
            super.onMeasure(width, height);
        }
    }

    private static class Rows extends BaseAdapter {
        final Counters mCounts;

        Rows(final Counters counts) {
            mCounts = counts;
        }

        @Override
        public int getCount() {
            return ROWS;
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
            final Row row =
                    reusable == null
                            ? new Row(
                                    parent,
                                    mCounts,
                                    new ViewGroup.LayoutParams(WIDTH, extent(position)))
                            : (Row) reusable;
            row.bind(position);
            return row;
        }
    }

    private static class KnownRows extends Rows implements ItemExtentProvider {
        private final int mCount;

        KnownRows(final Counters counts, final int count) {
            super(counts);
            mCount = count;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public int getItemExtent(
                final int position, final ViewGroup viewport, final boolean vertical) {
            mCounts.mMetadata++;
            return extent(position);
        }
    }

    private static class PrefixRows extends KnownRows {
        PrefixRows(final Counters counts) {
            super(counts, LARGE_COUNT);
        }

        @Override
        public long getItemExtentPrefix(
                final int end, final ViewGroup viewport, final boolean vertical) {
            mCounts.mPrefixes++;
            long total = 0;
            for (final int extent : EXTENTS) total += extent;
            long result = total * (end / EXTENTS.length);
            for (int index = 0; index < end % EXTENTS.length; index++) result += EXTENTS[index];
            return result;
        }
    }

    private static final class ContradictoryRows extends PrefixRows {
        private final int mWrongRow;
        private boolean mRepaired;

        ContradictoryRows(final Counters counts, final int wrongRow) {
            super(counts);
            mWrongRow = wrongRow;
        }

        void repair() {
            mRepaired = true;
        }

        @Override
        public long getItemExtentGeneration() {
            return mRepaired ? 1L : 0L;
        }

        @Override
        public long getItemExtentPrefix(
                final int end, final ViewGroup viewport, final boolean vertical) {
            final long exact = super.getItemExtentPrefix(end, viewport, vertical);
            if (mRepaired || end <= mWrongRow) return exact;
            mCounts.mBadPrefixes++;
            return exact + 13;
        }
    }

    private static final class Holder extends RecyclerView.ViewHolder {
        Holder(final Row row) {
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
            return ROWS;
        }

        @Override
        public Holder onCreateViewHolder(final ViewGroup parent, final int type) {
            return new Holder(new Row(parent, mCounts, new RecyclerView.LayoutParams(WIDTH, 0)));
        }

        @Override
        public void onBindViewHolder(final Holder holder, final int position) {
            ((Row) holder.itemView).bind(position);
        }
    }
}
