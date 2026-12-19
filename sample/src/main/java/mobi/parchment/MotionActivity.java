// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.app.Activity;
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
import mobi.parchment.recyclerview.AndroidXNestedFling;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.OnScrollListener;
import mobi.parchment.widget.adapterview.ScrollState;
import mobi.parchment.widget.adapterview.gridview.GridView;

public final class MotionActivity extends Activity
        implements RadioGroup.OnCheckedChangeListener,
                CompoundButton.OnCheckedChangeListener,
                View.OnClickListener,
                OnScrollListener,
                ViewTreeObserver.OnPreDrawListener {
    private static final String STATE_PEAK_PREDICTION_PX = "peakPredictionPx";
    private static final float SHORT_FLING_FRICTION = 4f * ViewConfiguration.getScrollFriction();
    private static final float ZERO_DISPLAY_EPSILON_PX = 0.05f;

    private GridView<CoastAdapter> mGrid;
    private TextView mPredictionStatus;
    private float mPeakPredictionPx;
    private boolean mDragging;
    private boolean mHasRenderedStatus;
    private boolean mLastDisplayedEnabled;
    private float mLastDisplayedLivePx;
    private float mLastDisplayedPeakPx;

    @Override
    protected void onCreate(final Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_motion);
        getActionBar().setDisplayHomeAsUpEnabled(true);
        if (state != null) {
            final float savedPeak = state.getFloat(STATE_PEAK_PREDICTION_PX, 0f);
            mPeakPredictionPx = Float.isFinite(savedPeak) && savedPeak > 0f ? savedPeak : 0f;
        }
        mGrid = findViewById(R.id.parchment_view);
        mPredictionStatus = findViewById(R.id.motion_prediction_status);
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
        findViewById(R.id.motion_end).setOnClickListener(this);
        findViewById(R.id.motion_top).setOnClickListener(this);
        onCheckedChanged(edges, edges.getCheckedRadioButtonId());
        mGrid.setTouchPredictionEnabled(touchPrediction.isChecked());
        renderPredictionStatus(mGrid, true);
    }

    @Override
    protected void onSaveInstanceState(@NonNull final Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putFloat(STATE_PEAK_PREDICTION_PX, mPeakPredictionPx);
    }

    @Override
    protected void onRestoreInstanceState(@NonNull final Bundle savedInstanceState) {
        super.onRestoreInstanceState(savedInstanceState);
        if (!mGrid.isTouchPredictionEnabled()) {
            mPeakPredictionPx = 0f;
            mDragging = false;
        }
        renderPredictionStatus(mGrid, false);
    }

    @Override
    protected void onDestroy() {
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
}
