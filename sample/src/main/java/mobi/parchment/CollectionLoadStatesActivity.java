// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.app.ActionBar;
import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.MenuItem;
import android.view.View;
import android.widget.Spinner;
import android.widget.TextView;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.listview.ListView;

public final class CollectionLoadStatesActivity extends Activity implements View.OnClickListener {
    private enum Status {
        READY,
        LOADING,
        FAILED
    }

    private enum Response {
        PRINTS,
        EMPTY,
        FAIL_ONCE
    }

    private static final String STATUS = "status";
    private static final String RESPONSE = "response";
    private static final String ATTEMPT = "attempt";
    private static final String HAS_PRINTS = "hasPrints";
    private static final long SIMULATED_DELAY_MS = 750L;

    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final CompleteRequest mComplete = new CompleteRequest(this);
    private Status mStatus = Status.READY;
    private Response mResponse = Response.PRINTS;
    private int mAttempt;
    private ListView<CoastAdapter> mList;
    private TextView mEmpty;
    private TextView mBanner;
    private Spinner mChoices;
    private View mRequest;
    private View mRetry;
    private View mProgress;

    @Override
    protected void onCreate(final Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_collection_load_states);
        final ActionBar actionBar = getActionBar();
        if (actionBar != null) {
            actionBar.setDisplayHomeAsUpEnabled(true);
        }
        mList = findViewById(R.id.parchment_view);
        mEmpty = findViewById(R.id.load_empty_status);
        mBanner = findViewById(R.id.load_banner);
        mChoices = findViewById(R.id.load_response);
        mRequest = findViewById(R.id.load_request);
        mRetry = findViewById(R.id.load_retry);
        mProgress = findViewById(R.id.load_progress);
        mList.setEmptyView(mEmpty);
        mRequest.setOnClickListener(this);
        mRetry.setOnClickListener(this);
        if (state != null) {
            mStatus = Status.valueOf(state.getString(STATUS, Status.READY.name()));
            mResponse = Response.valueOf(state.getString(RESPONSE, Response.PRINTS.name()));
            mAttempt = state.getInt(ATTEMPT);
            showPrints(state.getBoolean(HAS_PRINTS));
        }
        render();
        TvMode.applyOverscanToActivityRoot(this);
        if (mStatus == Status.LOADING) mMain.postDelayed(mComplete, SIMULATED_DELAY_MS);
    }

    @Override
    public void onClick(final View view) {
        if (mStatus == Status.LOADING) return;
        if (view == mRequest) {
            mResponse = Response.values()[mChoices.getSelectedItemPosition()];
            mAttempt = 0;
        } else if (mStatus != Status.FAILED) {
            return;
        }
        mAttempt++;
        mStatus = Status.LOADING;
        render();
        mMain.postDelayed(mComplete, SIMULATED_DELAY_MS);
    }

    private void complete() {
        if (mResponse == Response.FAIL_ONCE && mAttempt == 1) {
            mStatus = Status.FAILED;
        } else {
            mStatus = Status.READY;
            showPrints(mResponse != Response.EMPTY);
        }
        render();
    }

    private void showPrints(final boolean hasPrints) {
        if (hasPrints == (mList.getAdapter() != null)) return;
        final CoastAdapter prints =
                hasPrints
                        ? new CoastAdapter(getResources(), R.layout.list_item_vertical_picture)
                        : null;
        mList.setAdapter(prints);
    }

    private void render() {
        final boolean loading = mStatus == Status.LOADING;
        final boolean failed = mStatus == Status.FAILED;
        final boolean hasPrints = mList.getCount() > 0;
        mRequest.setEnabled(!loading);
        mChoices.setEnabled(!loading);
        mRetry.setVisibility(failed ? View.VISIBLE : View.GONE);
        mProgress.setVisibility(loading ? View.VISIBLE : View.GONE);
        mBanner.setVisibility(hasPrints && (loading || failed) ? View.VISIBLE : View.GONE);
        if (loading) {
            mEmpty.setText(R.string.load_loading);
            mBanner.setText(R.string.load_refreshing);
        } else if (failed) {
            mEmpty.setText(R.string.load_failed);
            mBanner.setText(R.string.load_refresh_failed);
        } else {
            mEmpty.setText(R.string.load_empty);
        }
    }

    @Override
    protected void onSaveInstanceState(final Bundle state) {
        super.onSaveInstanceState(state);
        state.putString(STATUS, mStatus.name());
        state.putString(RESPONSE, mResponse.name());
        state.putInt(ATTEMPT, mAttempt);
        state.putBoolean(HAS_PRINTS, mList.getCount() > 0);
    }

    @Override
    protected void onDestroy() {
        mMain.removeCallbacks(mComplete);
        super.onDestroy();
    }

    @Override
    public boolean onOptionsItemSelected(final MenuItem item) {
        return UpIsBack.handles(this, item) || super.onOptionsItemSelected(item);
    }

    private static final class CompleteRequest implements Runnable {
        private final CollectionLoadStatesActivity mScreen;

        CompleteRequest(final CollectionLoadStatesActivity screen) {
            mScreen = screen;
        }

        @Override
        public void run() {
            mScreen.complete();
        }
    }
}
