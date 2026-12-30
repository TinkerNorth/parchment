// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Spinner;
import android.widget.TextView;
import mobi.parchment.domain.load.CollectionLoadMachine;
import mobi.parchment.domain.load.CollectionLoadMachine.Response;
import mobi.parchment.domain.load.CollectionLoadMachine.Status;
import mobi.parchment.host.BaseSampleActivity;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.CoastAdapter;
import mobi.parchment.widget.adapterview.listview.ListView;

public final class CollectionLoadStatesActivity extends BaseSampleActivity
        implements View.OnClickListener {
    private static final String STATUS = "status";
    private static final String RESPONSE = "response";
    private static final String ATTEMPT = "attempt";
    private static final String HAS_PRINTS = "hasPrints";
    private static final long SIMULATED_DELAY_MS = 750L;

    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final CompleteRequest mComplete = new CompleteRequest(this);
    private CollectionLoadMachine mLoad;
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
        mLoad = restoreLoad(state);
        showPrints(mLoad.hasPrints());
        render();
        if (mLoad.status() == Status.LOADING) {
            mMain.postDelayed(mComplete, SIMULATED_DELAY_MS);
        }
    }

    private static CollectionLoadMachine restoreLoad(final Bundle state) {
        if (state == null) {
            return new CollectionLoadMachine();
        }
        final Status status = Status.valueOf(state.getString(STATUS, Status.READY.name()));
        final Response response =
                Response.valueOf(state.getString(RESPONSE, Response.PRINTS.name()));
        return new CollectionLoadMachine(
                status, response, state.getInt(ATTEMPT), state.getBoolean(HAS_PRINTS));
    }

    @Override
    public void onClick(final View view) {
        final boolean requested;
        if (view == mRequest) {
            final int choice = mChoices.getSelectedItemPosition();
            requested = mLoad.request(Response.values()[choice]);
        } else {
            requested = mLoad.retry();
        }
        if (requested) {
            render();
            mMain.postDelayed(mComplete, SIMULATED_DELAY_MS);
        }
    }

    private void complete() {
        mLoad.complete();
        showPrints(mLoad.hasPrints());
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
        final boolean loading = mLoad.status() == Status.LOADING;
        final boolean failed = mLoad.status() == Status.FAILED;
        final boolean hasPrints = mLoad.hasPrints();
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
        state.putString(STATUS, mLoad.status().name());
        state.putString(RESPONSE, mLoad.response().name());
        state.putInt(ATTEMPT, mLoad.attempt());
        state.putBoolean(HAS_PRINTS, mLoad.hasPrints());
    }

    @Override
    protected void onDestroy() {
        mMain.removeCallbacks(mComplete);
        super.onDestroy();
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
