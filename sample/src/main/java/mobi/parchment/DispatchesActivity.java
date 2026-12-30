// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.app.ActionBar;
import android.database.DataSetObserver;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import mobi.parchment.adpf.AdpfWorkloadHintSink;
import mobi.parchment.generated.DispatchReportFactory;
import mobi.parchment.host.BaseSampleActivity;
import mobi.parchment.sample.R;
import mobi.parchment.ui.feature.dispatches.DispatchReportsAdapter;
import mobi.parchment.widget.adapterview.OnPrependAnchorListener;
import mobi.parchment.widget.adapterview.PrependAnchorPolicy;
import mobi.parchment.widget.adapterview.listview.ListView;

public final class DispatchesActivity extends BaseSampleActivity implements View.OnClickListener {
    private static final int PAGE_SIZE = 10;
    private static final int FIRST_REPORT = 21;
    private static final int LAST_REPORT = 40;
    private static final int ITEM_CACHE_SIZE = 4;
    private static final int WARM_ROW_COUNT = 6;
    private static final String STATE_FIRST = "first";
    private static final String STATE_LAST = "last";
    private static final String STATE_ANCHOR_POLICY = "anchorPolicy";
    private static final String STATE_LAST_PREPENDED = "lastPrepended";

    private final ExecutorService mWorker = Executors.newSingleThreadExecutor();
    private final Publication mPublication = new Publication(this);
    private final PrependAnchorCallback mPrependAnchorCallback = new PrependAnchorCallback(this);
    private ListView<DispatchReportsAdapter> mFeed;
    private View mLatest;
    @Nullable private Button mTvAnchor;
    private AdpfWorkloadHintSink mAdpfSink;
    private PrependAnchorPolicy mAnchorPolicy = PrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR;
    private int mFirst;
    private int mLast;
    private int mLastPrependedCount;
    private int mLastFirstNewPosition = -1;

    @Override
    protected void onCreate(final Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_dispatches);
        mFirst = state == null ? FIRST_REPORT : state.getInt(STATE_FIRST, FIRST_REPORT);
        mLast = state == null ? LAST_REPORT : state.getInt(STATE_LAST, LAST_REPORT);
        mAnchorPolicy =
                parseAnchorPolicy(state == null ? null : state.getString(STATE_ANCHOR_POLICY));
        mLastPrependedCount = state == null ? 0 : state.getInt(STATE_LAST_PREPENDED, 0);
        mFeed = findViewById(R.id.parchment_view);
        mLatest = findViewById(R.id.dispatches_latest);
        mLatest.setOnClickListener(this);
        findViewById(R.id.dispatches_older).setOnClickListener(this);
        findViewById(R.id.dispatches_receive).setOnClickListener(this);
        if (isTv()) {
            mTvAnchor = findViewById(R.id.dispatches_tv_anchor);
            mTvAnchor.setText(anchorActionTitle());
            mTvAnchor.setOnClickListener(this);
            mTvAnchor.setVisibility(View.VISIBLE);
        }
        mFeed.setAdapter(
                new DispatchReportsAdapter(
                        mWorker, getResources(), DispatchReportFactory.INSTANCE));
        mFeed.setFollowTailThreshold(
                getResources().getDimensionPixelSize(R.dimen.dispatches_follow_distance));
        mFeed.setPrependAnchorPolicy(mAnchorPolicy);
        mFeed.setOnPrependAnchorListener(mPrependAnchorCallback);
        mFeed.setItemViewCacheSize(ITEM_CACHE_SIZE);
        mFeed.setItemPrefetchEnabled(true);
        mFeed.setTouchPredictionEnabled(true);
        mAdpfSink = AdpfWorkloadHintSink.create();
        mFeed.setWorkloadHintSink(mAdpfSink);
        poolWarmer().warm(mFeed, DispatchReportFactory.INSTANCE, 0, WARM_ROW_COUNT);
        mFeed.getAdapter().registerDataSetObserver(mPublication);
        if (mLastPrependedCount > 0) {
            showPrependedSubtitle(mLastPrependedCount);
        }
        publish();
    }

    @Override
    public void onClick(final View button) {
        if (!button.isEnabled()) {
            return;
        }
        if (button == mLatest) {
            mFeed.scrollToPosition(mFeed.getCount() - 1);
            return;
        }
        if (button == mTvAnchor) {
            toggleAnchorPolicy();
            return;
        }
        if (button.getId() == R.id.dispatches_older) {
            mFirst = Math.max(1, mFirst - PAGE_SIZE);
        } else {
            mLast++;
        }
        publish();
    }

    private void publish() {
        final View older = findViewById(R.id.dispatches_older);
        older.setEnabled(mFirst > 1);
        older.setAlpha(older.isEnabled() ? 1f : 0.5f);
        mLatest.setEnabled(false);
        final ArrayList<Integer> ids = new ArrayList<>();
        for (int id = mFirst; id <= mLast; id++) {
            ids.add(id);
        }
        mFeed.getAdapter().submitList(ids);
    }

    @Override
    protected void onSaveInstanceState(@NonNull final Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt(STATE_FIRST, mFirst);
        state.putInt(STATE_LAST, mLast);
        state.putString(STATE_ANCHOR_POLICY, mAnchorPolicy.name());
        state.putInt(STATE_LAST_PREPENDED, mLastPrependedCount);
    }

    @Override
    protected void onDestroy() {
        if (mFeed != null) {
            mFeed.setOnPrependAnchorListener(null);
            mFeed.setWorkloadHintSink(null);
            if (mFeed.getAdapter() != null) {
                mFeed.getAdapter().unregisterDataSetObserver(mPublication);
            }
            mFeed.setAdapter(null);
        }
        if (mAdpfSink != null) {
            mAdpfSink.close();
            mAdpfSink = null;
        }
        mWorker.shutdown();
        super.onDestroy();
    }

    @Override
    public boolean onCreateOptionsMenu(final Menu menu) {
        getMenuInflater().inflate(R.menu.dispatches, menu);
        updateAnchorMenuItem(menu.findItem(R.id.dispatches_anchor_mode));
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(final Menu menu) {
        updateAnchorMenuItem(menu.findItem(R.id.dispatches_anchor_mode));
        return super.onPrepareOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(final MenuItem item) {
        if (item.getItemId() == R.id.dispatches_anchor_mode) {
            toggleAnchorPolicy();
            updateAnchorMenuItem(item);
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    int lastPrependedCount() {
        return mLastPrependedCount;
    }

    int lastFirstNewPosition() {
        return mLastFirstNewPosition;
    }

    AdpfWorkloadHintSink adpfSink() {
        return mAdpfSink;
    }

    private void onPublished() {
        mLatest.setEnabled(true);
        final TextView status = findViewById(R.id.dispatches_status);
        status.setText(getString(R.string.dispatches_range, mFirst, mLast));
    }

    private void onItemsPrepended(final int prependedCount, final int firstNewItemPosition) {
        mLastPrependedCount = prependedCount;
        mLastFirstNewPosition = firstNewItemPosition;
        showPrependedSubtitle(prependedCount);
    }

    private void showPrependedSubtitle(final int prependedCount) {
        final String subtitle =
                getResources()
                        .getQuantityString(
                                R.plurals.dispatches_prepended_subtitle,
                                prependedCount,
                                prependedCount);
        if (isTv()) {
            final TextView status = findViewById(R.id.dispatches_tv_prepended);
            status.setText(subtitle);
            status.setVisibility(View.VISIBLE);
            return;
        }
        final ActionBar bar = getActionBar();
        if (bar != null) {
            bar.setSubtitle(subtitle);
        }
    }

    private void toggleAnchorPolicy() {
        mAnchorPolicy =
                mAnchorPolicy == PrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR
                        ? PrependAnchorPolicy.PIN_TOP_IF_AT_TOP
                        : PrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR;
        mFeed.setPrependAnchorPolicy(mAnchorPolicy);
        if (mTvAnchor != null) {
            mTvAnchor.setText(anchorActionTitle());
        }
    }

    @StringRes
    private int anchorActionTitle() {
        return mAnchorPolicy == PrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR
                ? R.string.dispatches_anchor_pin_top
                : R.string.dispatches_anchor_maintain;
    }

    private void updateAnchorMenuItem(final MenuItem item) {
        if (item != null) {
            item.setTitle(anchorActionTitle());
        }
    }

    private static PrependAnchorPolicy parseAnchorPolicy(final String saved) {
        if (PrependAnchorPolicy.PIN_TOP_IF_AT_TOP.name().equals(saved)) {
            return PrependAnchorPolicy.PIN_TOP_IF_AT_TOP;
        }
        return PrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR;
    }

    private static final class Publication extends DataSetObserver {
        private final DispatchesActivity mActivity;

        private Publication(final DispatchesActivity activity) {
            mActivity = activity;
        }

        @Override
        public void onChanged() {
            mActivity.onPublished();
        }
    }

    private static final class PrependAnchorCallback implements OnPrependAnchorListener {
        private final DispatchesActivity mActivity;

        private PrependAnchorCallback(final DispatchesActivity activity) {
            mActivity = activity;
        }

        @Override
        public void onItemsPrepended(final int prependedCount, final int firstNewItemPosition) {
            mActivity.onItemsPrepended(prependedCount, firstNewItemPosition);
        }
    }
}
