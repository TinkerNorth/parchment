// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.app.ActionBar;
import android.app.Activity;
import android.content.res.Resources;
import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewTreeObserver;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import androidx.annotation.NonNull;
import mobi.parchment.adpf.AdpfWorkloadHintSink;
import mobi.parchment.recyclerview.AndroidXNestedFling;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.OnScrollListener;
import mobi.parchment.widget.adapterview.ScrollState;
import mobi.parchment.widget.adapterview.WorkloadHintSink;
import mobi.parchment.widget.adapterview.gridview.GridView;

public final class MotionActivity extends Activity
        implements RadioGroup.OnCheckedChangeListener,
                CompoundButton.OnCheckedChangeListener,
                View.OnClickListener,
                OnScrollListener,
                ViewTreeObserver.OnPreDrawListener {
    private static final String STATE_PEAK_PREDICTION_PX = "peakPredictionPx";
    private static final String STATE_ADPF_BURST_COUNT = "adpfBurstCount";
    private static final String STATE_ADPF_ACCEPTED_BASE = "adpfAcceptedBase";
    private static final String STATE_LAST_ADPF_REASON = "lastAdpfReason";
    private static final float SHORT_FLING_FRICTION = 4f * ViewConfiguration.getScrollFriction();
    private static final float ZERO_DISPLAY_EPSILON_PX = 0.05f;

    private GridView<CoastAdapter> mGrid;
    private TextView mPredictionStatus;
    private CheckBox mAdpfHints;
    private TextView mAdpfStatus;
    private AdpfWorkloadHintSink mAdpfSink;
    private float mPeakPredictionPx;
    private boolean mDragging;
    private boolean mHasRenderedStatus;
    private boolean mLastDisplayedEnabled;
    private float mLastDisplayedLivePx;
    private float mLastDisplayedPeakPx;
    private int mAdpfBurstCount;
    private int mAdpfAcceptedBase;
    private WorkloadHintSink.Reason mLastAdpfReason;
    private boolean mAdpfStatusPending;
    private final WorkloadHintSink mAdpfTelemetrySink = new AdpfTelemetrySink(this);
    private final Runnable mAdpfStatusRunnable = new AdpfStatusRunnable(this);

    @Override
    protected void onCreate(final Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_motion);
        final ActionBar actionBar = getActionBar();
        if (actionBar != null) {
            actionBar.setDisplayHomeAsUpEnabled(true);
        }
        if (state != null) {
            final float savedPeak = state.getFloat(STATE_PEAK_PREDICTION_PX, 0f);
            mPeakPredictionPx = Float.isFinite(savedPeak) && savedPeak > 0f ? savedPeak : 0f;
            mAdpfBurstCount = Math.max(0, state.getInt(STATE_ADPF_BURST_COUNT, 0));
            mAdpfAcceptedBase = Math.max(0, state.getInt(STATE_ADPF_ACCEPTED_BASE, 0));
            mLastAdpfReason = parseAdpfReason(state.getString(STATE_LAST_ADPF_REASON));
        }
        mGrid = findViewById(R.id.parchment_view);
        mPredictionStatus = findViewById(R.id.motion_prediction_status);
        mAdpfHints = findViewById(R.id.motion_adpf_hints);
        mAdpfStatus = findViewById(R.id.motion_adpf_status);
        mGrid.setAdapter(new CoastAdapter(getResources(), R.layout.list_item_vertical_picture));
        mGrid.addOnScrollListener(this);
        mGrid.getViewTreeObserver().addOnPreDrawListener(this);
        AndroidXNestedFling.install(mGrid);
        final RadioGroup edges = findViewById(R.id.motion_edges);
        edges.setOnCheckedChangeListener(this);
        final CheckBox shorter = findViewById(R.id.motion_short);
        shorter.setOnCheckedChangeListener(this);
        final CheckBox touchPrediction = findViewById(R.id.motion_touch_prediction);
        touchPrediction.setOnCheckedChangeListener(this);
        mAdpfHints.setOnCheckedChangeListener(this);
        findViewById(R.id.motion_end).setOnClickListener(this);
        findViewById(R.id.motion_top).setOnClickListener(this);
        onCheckedChanged(edges, edges.getCheckedRadioButtonId());
        mGrid.setTouchPredictionEnabled(touchPrediction.isChecked());
        renderPredictionStatus(mGrid, true);
        if (mAdpfHints.isChecked()) {
            applyAdpfHints(true);
        } else {
            renderAdpfStatus();
        }
        TvMode.applyOverscanToActivityRoot(this);
    }

    @Override
    protected void onSaveInstanceState(@NonNull final Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putFloat(STATE_PEAK_PREDICTION_PX, mPeakPredictionPx);
        outState.putInt(STATE_ADPF_BURST_COUNT, mAdpfBurstCount);
        final int acceptedTotal =
                mAdpfSink == null
                        ? mAdpfAcceptedBase
                        : mAdpfAcceptedBase + mAdpfSink.getAcceptedHintCount();
        outState.putInt(STATE_ADPF_ACCEPTED_BASE, acceptedTotal);
        if (mLastAdpfReason != null) {
            outState.putString(STATE_LAST_ADPF_REASON, mLastAdpfReason.name());
        }
    }

    @Override
    protected void onRestoreInstanceState(@NonNull final Bundle savedInstanceState) {
        super.onRestoreInstanceState(savedInstanceState);
        if (!mGrid.isTouchPredictionEnabled()) {
            mPeakPredictionPx = 0f;
            mDragging = false;
        }
        renderPredictionStatus(mGrid, false);
        if (!mAdpfHints.isChecked()) {
            detachAdpfSink(true);
        } else if (mAdpfSink == null) {
            applyAdpfHints(true);
        }
        renderAdpfStatus();
    }

    @Override
    protected void onDestroy() {
        detachAdpfSink(false);
        if (mGrid != null) {
            mGrid.removeOnScrollListener(this);
            final ViewTreeObserver observer = mGrid.getViewTreeObserver();
            if (observer.isAlive()) {
                observer.removeOnPreDrawListener(this);
            }
        }
        super.onDestroy();
    }

    @Override
    public boolean onOptionsItemSelected(final MenuItem item) {
        return UpIsBack.handles(this, item) || super.onOptionsItemSelected(item);
    }

    @Override
    public void onCheckedChanged(final CompoundButton box, final boolean checked) {
        if (box.getId() == R.id.motion_touch_prediction) {
            applyTouchPrediction(checked);
            return;
        }
        if (box.getId() == R.id.motion_adpf_hints) {
            applyAdpfHints(checked);
            return;
        }
        mGrid.setFlingFriction(
                checked ? SHORT_FLING_FRICTION : ViewConfiguration.getScrollFriction());
    }

    @Override
    public void onCheckedChanged(final RadioGroup group, final int mode) {
        final boolean handoff = mode == R.id.motion_handoff;
        final boolean effect = mode == R.id.motion_effect;
        mGrid.setNestedScrollingEnabled(handoff);
        mGrid.setOverScrollMode(
                effect ? View.OVER_SCROLL_IF_CONTENT_SCROLLS : View.OVER_SCROLL_NEVER);
        findViewById(R.id.motion_note).setVisibility(handoff ? View.VISIBLE : View.GONE);
        final TextView hint = findViewById(R.id.motion_hint);
        if (handoff) hint.setText(R.string.motion_handoff_hint);
        else hint.setText(effect ? R.string.motion_effect_hint : R.string.motion_stop_hint);
    }

    @Override
    public void onClick(final View button) {
        findViewById(R.id.motion_page).scrollTo(0, 0);
        mGrid.scrollToPosition(button.getId() == R.id.motion_top ? 0 : mGrid.getCount() - 1);
    }

    @Override
    public void onScrolled(final AbstractAdapterView<?, ?> view, final int displacement) {
        if (displacement != 0) {
            updateDragState(view.getScrollItemState().getScrollState());
        }
        renderPredictionStatus(view, false);
    }

    @Override
    public void onScrollStateChanged(
            final AbstractAdapterView<?, ?> view, final ScrollState scrollState) {
        updateDragState(scrollState);
        renderPredictionStatus(view, false);
    }

    @Override
    public boolean onPreDraw() {
        if (mGrid != null) {
            renderPredictionStatus(mGrid, false);
        }
        return true;
    }

    private void applyTouchPrediction(final boolean enabled) {
        mGrid.setTouchPredictionEnabled(enabled);
        if (!enabled) {
            mPeakPredictionPx = 0f;
            mDragging = false;
        }
        renderPredictionStatus(mGrid, false);
    }

    private void updateDragState(final ScrollState scrollState) {
        if (scrollState == ScrollState.dragging) {
            if (!mDragging) {
                mDragging = true;
                mPeakPredictionPx = 0f;
            }
        } else {
            mDragging = false;
        }
    }

    private void renderPredictionStatus(final AbstractAdapterView<?, ?> view, final boolean force) {
        final boolean enabled = view.isTouchPredictionEnabled();
        if (!enabled) {
            if (!force && mHasRenderedStatus && !mLastDisplayedEnabled) {
                return;
            }
            mHasRenderedStatus = true;
            mLastDisplayedEnabled = false;
            mLastDisplayedLivePx = 0f;
            mLastDisplayedPeakPx = 0f;
            mPredictionStatus.setText(R.string.motion_prediction_off);
            return;
        }
        final float live = view.getVisualDragPredictionOffsetPx();
        final float magnitude = Math.abs(live);
        if (magnitude > mPeakPredictionPx) {
            mPeakPredictionPx = magnitude;
        }
        final float displayLive = magnitude < ZERO_DISPLAY_EPSILON_PX ? 0f : live;
        if (!force
                && mHasRenderedStatus
                && mLastDisplayedEnabled
                && Float.compare(displayLive, mLastDisplayedLivePx) == 0
                && Float.compare(mPeakPredictionPx, mLastDisplayedPeakPx) == 0) {
            return;
        }
        mHasRenderedStatus = true;
        mLastDisplayedEnabled = true;
        mLastDisplayedLivePx = displayLive;
        mLastDisplayedPeakPx = mPeakPredictionPx;
        mPredictionStatus.setText(
                getString(R.string.motion_prediction_active, displayLive, mPeakPredictionPx));
    }

    private void applyAdpfHints(final boolean enabled) {
        if (!enabled) {
            detachAdpfSink(true);
            renderAdpfStatus();
            return;
        }
        if (mAdpfSink == null) {
            mAdpfSink = AdpfWorkloadHintSink.create();
        }
        mGrid.setWorkloadHintSink(mAdpfTelemetrySink);
        cancelPendingAdpfStatus();
        renderAdpfStatus();
    }

    private void detachAdpfSink(final boolean resetTelemetry) {
        cancelPendingAdpfStatus();
        if (mGrid != null) {
            mGrid.setWorkloadHintSink(null);
        }
        if (mAdpfSink != null) {
            mAdpfSink.close();
            mAdpfSink = null;
        }
        if (resetTelemetry) {
            mAdpfBurstCount = 0;
            mAdpfAcceptedBase = 0;
            mLastAdpfReason = null;
        }
    }

    void onAdpfWorkloadIncrease(
            final boolean cpu, final boolean gpu, @NonNull final WorkloadHintSink.Reason reason) {
        if (mAdpfSink == null) {
            return;
        }
        if (cpu || gpu) {
            mAdpfBurstCount++;
            mLastAdpfReason = reason;
        }
        mAdpfSink.notifyWorkloadIncrease(cpu, gpu, reason);
        scheduleAdpfStatusUpdate();
    }

    private void scheduleAdpfStatusUpdate() {
        if (mAdpfStatus == null || mAdpfStatusPending) {
            return;
        }
        mAdpfStatusPending = true;
        if (!mAdpfStatus.post(mAdpfStatusRunnable)) {
            mAdpfStatusPending = false;
        }
    }

    boolean isAdpfStatusPending() {
        return mAdpfStatusPending;
    }

    private void cancelPendingAdpfStatus() {
        mAdpfStatusPending = false;
        if (mAdpfStatus != null) {
            mAdpfStatus.removeCallbacks(mAdpfStatusRunnable);
        }
    }

    void runPendingAdpfStatus() {
        mAdpfStatusPending = false;
        if (isFinishing() || isDestroyed()) {
            return;
        }
        renderAdpfStatus();
    }

    String formatAdpfStatus(
            final boolean active,
            final int burstCount,
            final int acceptedCount,
            final WorkloadHintSink.Reason reason) {
        final String label =
                reason == null ? getString(R.string.motion_adpf_reason_none) : reason.name();
        final Resources resources = getResources();
        if (active) {
            return resources.getQuantityString(
                    R.plurals.motion_adpf_active, burstCount, burstCount, acceptedCount, label);
        }
        return resources.getQuantityString(
                R.plurals.motion_adpf_unavailable, burstCount, burstCount, label);
    }

    private void renderAdpfStatus() {
        if (mAdpfStatus == null) {
            return;
        }
        if (mAdpfSink == null) {
            mAdpfStatus.setText(R.string.motion_adpf_off);
            return;
        }
        final boolean active = mAdpfSink.isActive();
        final int accepted = active ? mAdpfAcceptedBase + mAdpfSink.getAcceptedHintCount() : 0;
        mAdpfStatus.setText(formatAdpfStatus(active, mAdpfBurstCount, accepted, mLastAdpfReason));
    }

    private static WorkloadHintSink.Reason parseAdpfReason(final String raw) {
        if (raw == null) {
            return null;
        }
        try {
            return WorkloadHintSink.Reason.valueOf(raw);
        } catch (final IllegalArgumentException ignored) {
            return null;
        }
    }

    private static final class AdpfTelemetrySink implements WorkloadHintSink {
        private final MotionActivity mActivity;

        AdpfTelemetrySink(final MotionActivity activity) {
            mActivity = activity;
        }

        @Override
        public void notifyWorkloadIncrease(
                final boolean cpu, final boolean gpu, @NonNull final Reason reason) {
            mActivity.onAdpfWorkloadIncrease(cpu, gpu, reason);
        }
    }

    private static final class AdpfStatusRunnable implements Runnable {
        private final MotionActivity mActivity;

        AdpfStatusRunnable(final MotionActivity activity) {
            mActivity = activity;
        }

        @Override
        public void run() {
            mActivity.runPendingAdpfStatus();
        }
    }
}
