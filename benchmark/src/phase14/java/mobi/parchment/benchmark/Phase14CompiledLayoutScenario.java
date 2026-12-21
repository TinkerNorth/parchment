// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.content.Context;
import android.os.Debug;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.util.Locale;
import mobi.parchment.benchmark.generated.Phase14BenchCardFactory;
import mobi.parchment.widget.adapterview.StagedAdapter;
import org.json.JSONException;
import org.json.JSONObject;

final class Phase14CompiledLayoutScenario implements Phase14AbBridge.Scenario {
    static final int EXPECTED_CARD_VIEW_COUNT = 9;
    private static final int BULK_WARMUP_CARDS = 20;
    private static final int BULK_MEASURE_CARDS = 200;
    private static final int ITEM_COUNT = 180;
    private static final int VIEW_TYPE_COUNT = 120;
    private static final int COLD_SCROLL_STEPS = 60;
    private static final int SETTLE_FRAMES_BEFORE_SCROLL = 6;

    private final boolean mTreatment;
    private final Phase14AbBridge.ScrollDistanceTracker mScrollTracker =
            new Phase14AbBridge.ScrollDistanceTracker();
    private Phase14GraphicsScenarios.ControllableListView mListView;
    private ColdScrollStagedAdapter mAdapter;

    private boolean mBulkCompleted;
    private int mPreScrollFrames;
    private int mScrollSteps;
    private int mCardStepPx;

    private ParityResult mParity;
    private double mInflateCpuUsPerCard;
    private double mInflateWallUsPerCard;
    private Double mInflateAllocatedBytesPerCard;

    Phase14CompiledLayoutScenario(final boolean treatment) {
        mTreatment = treatment;
    }

    @Override
    public void mount(
            final Phase14AbBridge.Session session,
            final Phase14AbActivity activity,
            final FrameLayout root) {
        final LayoutInflater inflater = LayoutInflater.from(activity);
        mListView =
                (Phase14GraphicsScenarios.ControllableListView)
                        inflater.inflate(R.layout.phase14_vertical_list, root, false);
        mListView.setItemViewCacheSize(0);
        mListView.setItemPrefetchEnabled(false);
        mListView.setItemPrefetchCount(0);
        mListView.addOnScrollListener(mScrollTracker);
        mAdapter = new ColdScrollStagedAdapter(activity, mTreatment);
        mListView.setAdapter(mAdapter);
        root.addView(
                mListView,
                new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    @Override
    public void onFrame(final Phase14AbBridge.Session session, final long frameTimeNanos) {
        if (mListView == null || mListView.getChildCount() == 0 || mListView.getWidth() <= 0) {
            return;
        }
        if (!mBulkCompleted) {
            final int measuredChildHeight = mListView.getChildAt(0).getHeight();
            mCardStepPx = Math.max(120, measuredChildHeight);
            runBulkCreationAndParity(session);
            mBulkCompleted = true;
            return;
        }
        if (mPreScrollFrames < SETTLE_FRAMES_BEFORE_SCROLL) {
            mPreScrollFrames++;
            return;
        }
        if (!session.isMeasuring()) {
            mAdapter.resetMetrics();
            mAdapter.setCountingEnabled(true);
            mScrollTracker.start();
            session.beginMeasurement(frameTimeNanos);
        }
        if (mScrollSteps < COLD_SCROLL_STEPS) {
            mListView.scrollByPixels(mCardStepPx);
            mScrollSteps++;
            return;
        }

        mAdapter.setCountingEnabled(false);
        mScrollTracker.stop();
        final int createCount = mAdapter.createViewCount();
        final double createTotalCpuMs = BenchmarkTelemetry.nanosToMs(mAdapter.createViewCpuNanos());
        final double createAvgCpuUs =
                createCount > 0 ? (mAdapter.createViewCpuNanos() / 1000.0) / createCount : 0.0;
        final long distance = mScrollTracker.totalPx();
        final boolean parityOk =
                mParity != null
                        && mParity.mMatched
                        && mParity.mCompiledViewCount == EXPECTED_CARD_VIEW_COUNT;
        final boolean countsOk = createCount >= 40 && distance > 0L && mInflateWallUsPerCard > 0.0;
        final boolean valid = parityOk && countsOk;
        final String detail =
                valid
                        ? ""
                        : "parity="
                                + (mParity == null ? "null" : mParity.mDetail)
                                + " createViewCount="
                                + createCount
                                + " scrollDistancePx="
                                + distance;
        session.completeMeasurement(
                frameTimeNanos,
                new Phase14AbBridge.ScenarioOutcome() {
                    @Override
                    public boolean isValid() {
                        return valid;
                    }

                    @Override
                    public String validationDetail() {
                        return detail;
                    }

                    @Override
                    public void writeMetrics(
                            final JSONObject target, final Phase14FrameCollector collector)
                            throws JSONException {
                        target.put("compiledFactoryEnabled", mTreatment);
                        target.put("structuralParity", parityOk);
                        target.put(
                                "cardViewCount", mParity == null ? 0 : mParity.mCompiledViewCount);
                        target.put("inflateBatchCount", BULK_MEASURE_CARDS);
                        target.put("inflateCpuUsPerCard", mInflateCpuUsPerCard);
                        target.put("inflateWallUsPerCard", mInflateWallUsPerCard);
                        Phase14AbBridge.Session.putNullable(
                                target,
                                "inflateAllocatedBytesPerCard",
                                mInflateAllocatedBytesPerCard);
                        target.put("createViewCount", createCount);
                        target.put("createViewTotalCpuMs", createTotalCpuMs);
                        target.put("createViewAvgCpuUs", createAvgCpuUs);
                        target.put("scrollDistancePx", distance);
                    }
                });
    }

    private void runBulkCreationAndParity(final Phase14AbBridge.Session session) {
        final Context context = session.activity();
        final LayoutInflater inflater = LayoutInflater.from(context);
        mParity = verifyStructuralParity(context, mListView, mListView.getWidth());

        final View[] warmup = new View[BULK_WARMUP_CARDS];
        for (int i = 0; i < BULK_WARMUP_CARDS; i++) {
            warmup[i] =
                    mTreatment
                            ? Phase14BenchCardFactory.INSTANCE.createView(context, mListView, 0)
                            : inflater.inflate(R.layout.phase14_bench_card, mListView, false);
        }
        if (warmup[BULK_WARMUP_CARDS - 1] == null) {
            throw new IllegalStateException("Warmup card creation returned null");
        }

        final View[] measured = new View[BULK_MEASURE_CARDS];
        final Long allocBefore = BenchmarkTelemetry.currentAllocatedBytes(session.environment());
        final long cpuBefore = Debug.threadCpuTimeNanos();
        final long wallBefore = System.nanoTime();
        for (int i = 0; i < BULK_MEASURE_CARDS; i++) {
            measured[i] =
                    mTreatment
                            ? Phase14BenchCardFactory.INSTANCE.createView(context, mListView, 0)
                            : inflater.inflate(R.layout.phase14_bench_card, mListView, false);
        }
        final long wallAfter = System.nanoTime();
        final long cpuAfter = Debug.threadCpuTimeNanos();
        final Long allocAfter = BenchmarkTelemetry.currentAllocatedBytes(session.environment());
        if (measured[BULK_MEASURE_CARDS - 1] == null) {
            throw new IllegalStateException("Measured card creation returned null");
        }

        final long wallDelta = Math.max(1L, wallAfter - wallBefore);
        final long cpuDelta =
                cpuAfter >= cpuBefore && cpuBefore >= 0L ? cpuAfter - cpuBefore : wallDelta;
        mInflateWallUsPerCard = (wallDelta / 1000.0) / (double) BULK_MEASURE_CARDS;
        mInflateCpuUsPerCard = (cpuDelta / 1000.0) / (double) BULK_MEASURE_CARDS;
        final Long allocDelta = BenchmarkTelemetry.allocatedBytesDelta(allocBefore, allocAfter);
        mInflateAllocatedBytesPerCard =
                allocDelta == null ? null : allocDelta.doubleValue() / (double) BULK_MEASURE_CARDS;
    }

    static final class ParityResult {
        final boolean mMatched;
        final int mInflatedViewCount;
        final int mCompiledViewCount;
        final String mDetail;

        ParityResult(
                final boolean matched,
                final int inflatedViewCount,
                final int compiledViewCount,
                final String detail) {
            mMatched = matched;
            mInflatedViewCount = inflatedViewCount;
            mCompiledViewCount = compiledViewCount;
            mDetail = detail;
        }
    }

    static ParityResult verifyStructuralParity(
            final Context context, final ViewGroup parent, final int viewportWidthPx) {
        final View inflated =
                LayoutInflater.from(context).inflate(R.layout.phase14_bench_card, parent, false);
        final View compiled = Phase14BenchCardFactory.INSTANCE.createView(context, parent, 0);
        final int widthSpec =
                View.MeasureSpec.makeMeasureSpec(
                        Math.max(1, viewportWidthPx), View.MeasureSpec.EXACTLY);
        final int heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        inflated.measure(widthSpec, heightSpec);
        inflated.layout(0, 0, inflated.getMeasuredWidth(), inflated.getMeasuredHeight());
        compiled.measure(widthSpec, heightSpec);
        compiled.layout(0, 0, compiled.getMeasuredWidth(), compiled.getMeasuredHeight());

        final int inflatedCount = countViews(inflated);
        final int compiledCount = countViews(compiled);
        final StringBuilder mismatch = new StringBuilder();
        if (inflatedCount != compiledCount) {
            mismatch.append("viewCount ").append(inflatedCount).append("!=").append(compiledCount);
        } else {
            compareNodes(inflated, compiled, "root", mismatch);
        }
        return new ParityResult(
                mismatch.length() == 0, inflatedCount, compiledCount, mismatch.toString());
    }

    private static int countViews(final View node) {
        int count = 1;
        if (node instanceof ViewGroup) {
            final ViewGroup group = (ViewGroup) node;
            for (int i = 0; i < group.getChildCount(); i++) {
                count += countViews(group.getChildAt(i));
            }
        }
        return count;
    }

    private static void compareNodes(
            final View inflated, final View compiled, final String path, final StringBuilder out) {
        if (out.length() > 0) {
            return;
        }
        if (!inflated.getClass().getName().equals(compiled.getClass().getName())) {
            out.append(path)
                    .append(" class ")
                    .append(inflated.getClass().getName())
                    .append("!=")
                    .append(compiled.getClass().getName());
            return;
        }
        if (inflated.getId() != compiled.getId()) {
            out.append(path)
                    .append(" id ")
                    .append(inflated.getId())
                    .append("!=")
                    .append(compiled.getId());
            return;
        }
        if (inflated.getMeasuredWidth() != compiled.getMeasuredWidth()
                || inflated.getMeasuredHeight() != compiled.getMeasuredHeight()) {
            out.append(path)
                    .append(" size ")
                    .append(inflated.getMeasuredWidth())
                    .append('x')
                    .append(inflated.getMeasuredHeight())
                    .append("!=")
                    .append(compiled.getMeasuredWidth())
                    .append('x')
                    .append(compiled.getMeasuredHeight());
            return;
        }
        if (inflated.getPaddingLeft() != compiled.getPaddingLeft()
                || inflated.getPaddingTop() != compiled.getPaddingTop()
                || inflated.getPaddingRight() != compiled.getPaddingRight()
                || inflated.getPaddingBottom() != compiled.getPaddingBottom()) {
            out.append(path).append(" padding mismatch");
            return;
        }
        if (inflated instanceof ViewGroup && compiled instanceof ViewGroup) {
            final ViewGroup groupA = (ViewGroup) inflated;
            final ViewGroup groupB = (ViewGroup) compiled;
            if (groupA.getChildCount() != groupB.getChildCount()) {
                out.append(path).append(" childCount mismatch");
                return;
            }
            for (int i = 0; i < groupA.getChildCount(); i++) {
                compareNodes(groupA.getChildAt(i), groupB.getChildAt(i), path + "[" + i + "]", out);
                if (out.length() > 0) {
                    return;
                }
            }
        }
    }

    private static final class CardHolder {
        final TextView mTitle;
        final TextView mBody;
        final TextView mMeta;
        final TextView mBadge;

        CardHolder(final View root) {
            mTitle = root.findViewById(R.id.phase14_card_title);
            mBody = root.findViewById(R.id.phase14_card_body);
            mMeta = root.findViewById(R.id.phase14_card_meta);
            mBadge = root.findViewById(R.id.phase14_card_badge);
        }
    }

    private static final class ColdScrollStagedAdapter extends BaseAdapter
            implements StagedAdapter {
        private static final String[] REGIONS = {
            "North Harbour", "West Sound", "Tidewater Shelf", "East Headland"
        };

        private final LayoutInflater mInflater;
        private final boolean mTreatment;
        private final String[] mTitles = new String[ITEM_COUNT];
        private final String[] mBodies = new String[ITEM_COUNT];
        private final String[] mMetas = new String[ITEM_COUNT];
        private final String[] mBadges = new String[ITEM_COUNT];

        private boolean mCountingEnabled;
        private int mCreateViewCount;
        private long mCreateViewCpuNanos;

        ColdScrollStagedAdapter(final Context context, final boolean treatment) {
            mInflater = LayoutInflater.from(context);
            mTreatment = treatment;
            for (int i = 0; i < ITEM_COUNT; i++) {
                final String region = REGIONS[i % REGIONS.length];
                mTitles[i] = String.format(Locale.US, "%s Dispatch #%03d", region, i + 1);
                mBodies[i] =
                        String.format(
                                Locale.US,
                                "Compiled layout benchmark row %d exercising multi-line text"
                                        + " measurement and nine-view card construction.",
                                i + 1);
                mMetas[i] =
                        String.format(Locale.US, "Edition %d · Sector %d", i % 9 + 1, i % 12 + 1);
                mBadges[i] = String.format(Locale.US, "T%02d", i % 24);
            }
        }

        void setCountingEnabled(final boolean enabled) {
            mCountingEnabled = enabled;
        }

        void resetMetrics() {
            mCreateViewCount = 0;
            mCreateViewCpuNanos = 0L;
        }

        int createViewCount() {
            return mCreateViewCount;
        }

        long createViewCpuNanos() {
            return mCreateViewCpuNanos;
        }

        @Override
        public int getCount() {
            return ITEM_COUNT;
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
        public int getViewTypeCount() {
            return VIEW_TYPE_COUNT;
        }

        @Override
        public int getItemViewType(final int position) {
            return position % VIEW_TYPE_COUNT;
        }

        @Override
        public View createView(final Context context, final ViewGroup parent, final int viewType) {
            final long cpuBefore = mCountingEnabled ? Debug.threadCpuTimeNanos() : 0L;
            final long wallBefore = mCountingEnabled ? System.nanoTime() : 0L;
            final View view =
                    mTreatment
                            ? Phase14BenchCardFactory.INSTANCE.createView(context, parent, viewType)
                            : mInflater.inflate(R.layout.phase14_bench_card, parent, false);
            if (mCountingEnabled) {
                final long cpuAfter = Debug.threadCpuTimeNanos();
                final long wallAfter = System.nanoTime();
                final long delta =
                        cpuAfter >= cpuBefore && cpuBefore >= 0L
                                ? cpuAfter - cpuBefore
                                : Math.max(0L, wallAfter - wallBefore);
                mCreateViewCpuNanos += delta;
                mCreateViewCount++;
            }
            view.setTag(new CardHolder(view));
            return view;
        }

        @Override
        public void bindView(final int position, final View view, final ViewGroup parent) {
            final Object tag = view.getTag();
            final CardHolder holder =
                    tag instanceof CardHolder ? (CardHolder) tag : new CardHolder(view);
            if (!(tag instanceof CardHolder)) {
                view.setTag(holder);
            }
            holder.mTitle.setText(mTitles[position]);
            holder.mBody.setText(mBodies[position]);
            holder.mMeta.setText(mMetas[position]);
            holder.mBadge.setText(mBadges[position]);
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View view =
                    convertView != null
                            ? convertView
                            : createView(parent.getContext(), parent, getItemViewType(position));
            bindView(position, view, parent);
            return view;
        }
    }
}
