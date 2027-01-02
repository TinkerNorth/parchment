// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Locale;
import org.json.JSONException;
import org.json.JSONObject;

final class Phase14FlingLayerCacheScenario implements Phase14AbBridge.Scenario {
    private static final int ITEM_COUNT = 400;
    private static final int CARD_HEIGHT_DP = 148;
    private static final int WARMUP_FRAMES = 14;
    private static final int WARMUP_QUIET_FRAMES = 6;
    private static final int SETTLE_QUIET_FRAMES = 8;
    private static final int MAX_FLING_FRAMES = 240;
    private static final float FLING_VELOCITY_PX_PER_SEC = 6500f;

    private final boolean mTreatment;
    private final Phase14AbBridge.ScrollDistanceTracker mScrollTracker =
            new Phase14AbBridge.ScrollDistanceTracker();
    private final int[] mChildOnDrawCount = new int[1];
    private final boolean[] mCountingDraws = new boolean[1];
    private Phase14ControllableListView mListView;
    private int mStep;
    private boolean mFlingLaunched;
    private int mFlingFrames;
    private int mQuietFrames;
    private int mPeakCachedLayers;

    Phase14FlingLayerCacheScenario(final boolean treatment) {
        mTreatment = treatment;
    }

    @Override
    public void mount(
            final Phase14AbBridge.Session session,
            final Phase14AbActivity activity,
            final FrameLayout root) {
        final LayoutInflater inflater = LayoutInflater.from(activity);
        mListView =
                (Phase14ControllableListView)
                        inflater.inflate(R.layout.phase14_vertical_list, root, false);
        mListView.setClipChildren(true);
        mListView.setItemViewCacheSize(6);
        mListView.setItemPrefetchCount(2);
        mListView.setFlingLayerCachingEnabled(mTreatment);
        mListView.addOnScrollListener(mScrollTracker);
        final int cardHeightPx =
                Math.max(
                        1,
                        Math.round(
                                CARD_HEIGHT_DP
                                        * activity.getResources().getDisplayMetrics().density));
        mListView.setAdapter(
                new SparklineCardAdapter(
                        ITEM_COUNT, cardHeightPx, mChildOnDrawCount, mCountingDraws));
        root.addView(
                mListView,
                new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    @Override
    public void onFrame(final Phase14AbBridge.Session session, final long frameTimeNanos) {
        if (mListView == null || mListView.getChildCount() == 0) {
            return;
        }
        if (mStep < WARMUP_FRAMES) {
            if (mStep < WARMUP_FRAMES / 2) {
                mListView.scrollByPixels(16);
            } else {
                mListView.scrollByPixels(-16);
            }
            mStep++;
            return;
        }
        if (mStep < WARMUP_FRAMES + WARMUP_QUIET_FRAMES) {
            if (mStep == WARMUP_FRAMES) {
                mListView.scrollToPosition(0);
            }
            mStep++;
            return;
        }
        if (!mFlingLaunched) {
            mChildOnDrawCount[0] = 0;
            mCountingDraws[0] = true;
            mPeakCachedLayers = 0;
            mScrollTracker.start();
            session.beginMeasurement(frameTimeNanos);
            final float cx = Math.max(1f, mListView.getWidth() * 0.5f);
            Phase14InstrumentationInput.launchFling(
                    mListView.mController, cx, 900f, cx, 780f, 0f, -FLING_VELOCITY_PX_PER_SEC);
            mFlingLaunched = true;
            return;
        }
        final int liveLayers = mListView.getCachedFlingLayerCount();
        if (liveLayers > mPeakCachedLayers) {
            mPeakCachedLayers = liveLayers;
        }
        final long delta = mScrollTracker.consumeFrameDeltaPx();
        if (delta == 0L) {
            mQuietFrames++;
        } else {
            mQuietFrames = 0;
        }
        mFlingFrames++;
        if ((mQuietFrames >= SETTLE_QUIET_FRAMES && mScrollTracker.totalPx() > 0L)
                || mFlingFrames >= MAX_FLING_FRAMES) {
            mCountingDraws[0] = false;
            mScrollTracker.stop();
            final int postSettleLayers = mListView.getCachedFlingLayerCount();
            final int childDraws = mChildOnDrawCount[0];
            final int peakLayers = mPeakCachedLayers;
            final long distance = mScrollTracker.totalPx();
            final boolean isAndroid =
                    !BenchmarkTelemetry.ENV_HOST_JVM.equals(session.environment());
            final boolean cacheStateOk =
                    !isAndroid
                            || (mTreatment
                                    ? (peakLayers > 0 && postSettleLayers == 0)
                                    : (peakLayers == 0 && postSettleLayers == 0));
            final boolean valid = cacheStateOk && distance > 0L;
            final String detail =
                    valid
                            ? ""
                            : "treatment="
                                    + mTreatment
                                    + " peakCachedLayers="
                                    + peakLayers
                                    + " postSettleCachedLayers="
                                    + postSettleLayers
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
                            target.put("flingLayerCachingEnabled", mTreatment);
                            target.put("childOnDrawCount", childDraws);
                            target.put("peakCachedLayers", peakLayers);
                            target.put("postSettleCachedLayers", postSettleLayers);
                            target.put("scrollDistancePx", distance);
                        }
                    });
        }
    }

    private static final class SparklineCardAdapter extends BaseAdapter {
        private static final String[] SECTORS = {
            "North Harbour", "East Basin", "South Channel", "West Ridge"
        };

        private final int mCount;
        private final int mCardHeightPx;
        private final int[] mChildOnDrawCount;
        private final boolean[] mCountingDraws;

        SparklineCardAdapter(
                final int count,
                final int cardHeightPx,
                final int[] childOnDrawCount,
                final boolean[] countingDraws) {
            mCount = count;
            mCardHeightPx = cardHeightPx;
            mChildOnDrawCount = childOnDrawCount;
            mCountingDraws = countingDraws;
        }

        @Override
        public int getCount() {
            return mCount;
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
            final SparklineCardView card =
                    convertView instanceof SparklineCardView
                            ? (SparklineCardView) convertView
                            : new SparklineCardView(parent.getContext());
            card.setLayoutParams(
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, mCardHeightPx));
            card.configureCounters(mChildOnDrawCount, mCountingDraws);
            final String title =
                    String.format(
                            Locale.US,
                            "%s · Station %03d",
                            SECTORS[position % SECTORS.length],
                            position);
            final String metric =
                    String.format(
                            Locale.US,
                            "+%.2f m · %.1f kn",
                            1.2 + (position % 19) * 0.15,
                            6.0 + (position % 13) * 0.7);
            final String region =
                    String.format(
                            Locale.US,
                            "Sector %d · Depth %d m",
                            position % 12 + 1,
                            14 + position % 40);
            final String footer =
                    String.format(Locale.US, "24-segment telemetry series #%d", position);
            card.bind(position, title, metric, region, footer);
            return card;
        }
    }

    public static final class SparklineCardView extends LinearLayout {
        private TextView mTitleView;
        private TextView mMetricView;
        private TextView mRegionView;
        private TextView mFooterView;
        private SparklineView mSparkline;

        public SparklineCardView(final Context context) {
            super(context);
            init(context);
        }

        public SparklineCardView(final Context context, final AttributeSet attrs) {
            super(context, attrs);
            init(context);
        }

        public SparklineCardView(
                final Context context, final AttributeSet attrs, final int defStyle) {
            super(context, attrs, defStyle);
            init(context);
        }

        private void init(final Context context) {
            final float density = context.getResources().getDisplayMetrics().density;
            final int padH = Math.round(14f * density);
            final int padV = Math.round(8f * density);
            setOrientation(VERTICAL);
            setPadding(padH, padV, padH, padV);
            setBackgroundColor(0xFFF6F2EA);

            final LinearLayout header = new LinearLayout(context);
            header.setOrientation(HORIZONTAL);
            header.setGravity(Gravity.CENTER_VERTICAL);

            mTitleView = createRowText(context, 15f, 0xFF16212C, true);
            mMetricView = createRowText(context, 13f, 0xFF1F4E5F, true);
            header.addView(
                    mTitleView,
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            header.addView(
                    mMetricView,
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT));
            addView(
                    header,
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT));

            mRegionView = createRowText(context, 12f, 0xFF4A5568, false);
            addView(
                    mRegionView,
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT));

            mSparkline = new SparklineView(context);
            final LinearLayout.LayoutParams sparkParams =
                    new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
            sparkParams.topMargin = Math.round(4f * density);
            sparkParams.bottomMargin = Math.round(4f * density);
            addView(mSparkline, sparkParams);

            mFooterView = createRowText(context, 12f, 0xFF64748B, false);
            addView(
                    mFooterView,
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        private static TextView createRowText(
                final Context context, final float sp, final int color, final boolean bold) {
            final TextView view = new TextView(context);
            view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
            view.setTextColor(color);
            if (bold) {
                view.setTypeface(Typeface.DEFAULT_BOLD);
            }
            view.setMaxLines(1);
            view.setEllipsize(TextUtils.TruncateAt.END);
            view.setIncludeFontPadding(false);
            return view;
        }

        void configureCounters(final int[] counter, final boolean[] enabled) {
            mSparkline.configureCounters(counter, enabled);
        }

        void bind(
                final int seed,
                final String title,
                final String metric,
                final String region,
                final String footer) {
            setBackgroundColor((seed & 1) == 0 ? 0xFFF6F2EA : 0xFFEDE8DC);
            mTitleView.setText(title);
            mMetricView.setText(metric);
            mRegionView.setText(region);
            mFooterView.setText(footer);
            mSparkline.setSeed(seed);
        }
    }

    public static final class SparklineView extends View {
        private static final int SEGMENTS = 24;

        private final Paint mGridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mPointPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path mLinePath = new Path();
        private final Path mFillPath = new Path();
        private final float[] mValues = new float[SEGMENTS + 1];
        private int[] mDrawCounter;
        private boolean[] mCountingEnabled;

        public SparklineView(final Context context) {
            super(context);
            init(context);
        }

        public SparklineView(final Context context, final AttributeSet attrs) {
            super(context, attrs);
            init(context);
        }

        public SparklineView(final Context context, final AttributeSet attrs, final int defStyle) {
            super(context, attrs, defStyle);
            init(context);
        }

        private void init(final Context context) {
            final float density = context.getResources().getDisplayMetrics().density;
            mGridPaint.setColor(0xFFD2C8B4);
            mGridPaint.setStrokeWidth(Math.max(1f, density * 0.75f));
            mFillPaint.setColor(0x331F4E5F);
            mFillPaint.setStyle(Paint.Style.FILL);
            mStrokePaint.setColor(0xFF1F4E5F);
            mStrokePaint.setStyle(Paint.Style.STROKE);
            mStrokePaint.setStrokeWidth(Math.max(2f, density * 1.6f));
            mStrokePaint.setStrokeJoin(Paint.Join.ROUND);
            mStrokePaint.setStrokeCap(Paint.Cap.ROUND);
            mPointPaint.setColor(0xFFC46D3B);
            mPointPaint.setStyle(Paint.Style.FILL);
            setSeed(0);
        }

        void configureCounters(final int[] counter, final boolean[] enabled) {
            mDrawCounter = counter;
            mCountingEnabled = enabled;
        }

        void setSeed(final int seed) {
            for (int i = 0; i <= SEGMENTS; i++) {
                final double phase = (seed * 0.37) + (i * 0.42);
                final double wave = 0.5 + 0.32 * Math.sin(phase) + 0.14 * Math.cos(phase * 1.9);
                mValues[i] = (float) Math.max(0.08, Math.min(0.92, wave));
            }
            invalidate();
        }

        @Override
        protected void onDraw(final Canvas canvas) {
            if (mDrawCounter != null && mCountingEnabled != null && mCountingEnabled[0]) {
                mDrawCounter[0]++;
            }
            final int w = getWidth();
            final int h = getHeight();
            if (w <= 4 || h <= 4) {
                return;
            }
            for (int row = 1; row <= 3; row++) {
                final float y = (h * row) / 4f;
                canvas.drawLine(0f, y, w, y, mGridPaint);
            }
            for (int col = 1; col <= 3; col++) {
                final float x = (w * col) / 4f;
                canvas.drawLine(x, 0f, x, h, mGridPaint);
            }

            mLinePath.rewind();
            mFillPath.rewind();
            final float stepX = (float) w / (float) SEGMENTS;
            final float firstY = h * (1f - mValues[0]);
            mLinePath.moveTo(0f, firstY);
            mFillPath.moveTo(0f, h);
            mFillPath.lineTo(0f, firstY);
            for (int i = 1; i <= SEGMENTS; i++) {
                final float x = i * stepX;
                final float y = h * (1f - mValues[i]);
                mLinePath.lineTo(x, y);
                mFillPath.lineTo(x, y);
            }
            mFillPath.lineTo(w, h);
            mFillPath.close();

            canvas.drawPath(mFillPath, mFillPaint);
            canvas.drawPath(mLinePath, mStrokePaint);
            for (int i = 0; i <= SEGMENTS; i += 4) {
                canvas.drawCircle(i * stepX, h * (1f - mValues[i]), 3.5f, mPointPaint);
            }
        }
    }
}
