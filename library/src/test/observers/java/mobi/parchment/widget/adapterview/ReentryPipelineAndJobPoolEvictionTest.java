// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class ReentryPipelineAndJobPoolEvictionTest {

    private ActivityController<Activity> mController;
    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mController =
                Robolectric.buildActivity(Activity.class)
                        .setup()
                        .visible()
                        .windowFocusChanged(true);
        mActivity = mController.get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
    }

    @After
    public void tearDown() {
        ParchmentViewTestFixtures.closeActivity(mController);
    }

    private static final class SteppingClockManager extends AdapterViewManager {
        long mNow = 50_000_000L;
        long mStep = 100_000L;

        @Override
        long nanoTime() {
            final long v = mNow;
            mNow += mStep;
            return v;
        }
    }

    private static final class MutatingStagedRows extends BaseAdapter
            implements StagedAdapter, SharedRowPoolProvider {
        SharedRowPool mSharedPool;
        int mCount = 12;
        boolean mAsync = true;
        int mMutateOnType = -1;
        int mMutateOnCreate = -1;
        int mMutateOnBind = -1;
        int mMutateOnPrepare = -1;
        boolean mTransientOnBind;
        int mInvalidTypePos = -1;
        boolean mViewTypeChanged;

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
            return 3000L + position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(final int position) {
            if (position == mInvalidTypePos) return -1;
            if (position == mMutateOnType) {
                mMutateOnType = -1;
                notifyDataSetChanged();
            }
            return mViewTypeChanged ? 1 : 0;
        }

        @Override
        public boolean supportsAsyncPreparation() {
            return mAsync;
        }

        @Override
        public Object prepareItem(final int position) {
            if (position == mMutateOnPrepare) {
                mMutateOnPrepare = -1;
                notifyDataSetChanged();
            }
            return "prep-" + position;
        }

        @Override
        @NonNull
        public View createView(
                @NonNull final Context context, final ViewGroup parent, final int viewType) {
            if (mMutateOnCreate >= 0) {
                mMutateOnCreate = -1;
                notifyDataSetChanged();
            }
            final TextView tv = new TextView(context);
            tv.setLayoutParams(new ViewGroup.LayoutParams(200, 100));
            return tv;
        }

        @Override
        public void bindView(
                final int position, @NonNull final View view, @NonNull final ViewGroup parent) {
            if (position == mMutateOnBind) {
                mMutateOnBind = -1;
                notifyDataSetChanged();
            }
            if (mTransientOnBind) view.setHasTransientState(true);
            ((TextView) view).setText("row:" + position);
        }

        @Override
        public SharedRowPool getSharedRowPool(final int viewType) {
            return mSharedPool;
        }

        @Override
        public View getView(final int position, final View cv, final ViewGroup parent) {
            final View v = cv != null ? cv : createView(parent.getContext(), parent, 0);
            bindView(position, v, parent);
            return v;
        }
    }

    @Test
    public void reentrantMutationsDuringPrefetchAndObtainCoverStaleGenerationGuards() {
        final SteppingClockManager mgr = new SteppingClockManager();
        final MutatingStagedRows adapter = new MutatingStagedRows();
        mgr.setAdapter(adapter);
        mgr.setPrefetchCount(2);
        mgr.setItemViewCacheSize(4);

        final int wSpec = View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY);
        final int hSpec = View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY);

        // 1. Invalid view type & out-of-range guards in prepareWorkerOnly & prefetchStep!
        adapter.mInvalidTypePos = 0;
        mgr.prepareWorkerOnly(0, wSpec, hSpec);
        mgr.prefetchStep(mRoot, 0, wSpec, hSpec, mgr.mNow + 5_000_000L, true);
        adapter.mInvalidTypePos = -1;
        mgr.prepareWorkerOnly(-1, wSpec, hSpec);
        mgr.prepareWorkerOnly(99, wSpec, hSpec);

        // 2. Re-entrant notifyDataSetChanged inside getItemViewType during prepareWorkerOnly &
        // prefetchStep!
        mgr.prepareWorkerOnly(1, wSpec, hSpec);
        adapter.mMutateOnType = 1;
        mgr.prepareWorkerOnly(1, wSpec, hSpec);
        adapter.mMutateOnType = 2;
        mgr.prefetchStep(mRoot, 2, wSpec, hSpec, mgr.mNow + 5_000_000L, true);

        // 3. ViewType mismatch on existing job in prepareWorkerOnly (L62)!
        mgr.prepareWorkerOnly(3, wSpec, hSpec);
        adapter.mViewTypeChanged = true;
        mgr.prepareWorkerOnly(3, wSpec, hSpec);
        adapter.mViewTypeChanged = false;

        // 4. Re-entrant notifyDataSetChanged inside createView (S1) & bindView (S2) during
        // prefetchStep!
        adapter.mMutateOnCreate = 4;
        mgr.prefetchStep(mRoot, 4, wSpec, hSpec, mgr.mNow + 5_000_000L, true);

        // Seed scrap view so S2 bind pulls scrap, then mutates inside bindView (hits L507 & L530)!
        final View seeded = mgr.getView(mRoot, 5, wSpec, hSpec);
        mgr.recycle(seeded);
        mgr.clearRecycledViews(); // keep scrap path clean
        final View s5 = mgr.getView(mRoot, 5, wSpec, hSpec);
        mgr.recycle(s5);
        adapter.mMutateOnBind = 6;
        mgr.prefetchStep(mRoot, 6, wSpec, hSpec, mgr.mNow + 10_000_000L, true);

        // 5. Re-entrant notifyDataSetChanged during pickupPreparedForObtain (L357, L381, L396)!
        mgr.mStep = 900_000L; // stop after S1/S2 so job stays in pool!
        mgr.prefetchStep(mRoot, 7, wSpec, hSpec, mgr.mNow + 1_200_000L, true);
        adapter.mMutateOnType = 7;
        assertNotNull(mgr.getView(mRoot, 7, wSpec, hSpec));

        mgr.prefetchStep(mRoot, 8, wSpec, hSpec, mgr.mNow + 1_200_000L, true);
        adapter.mMutateOnBind = 8;
        assertNotNull(mgr.getView(mRoot, 8, wSpec, hSpec));

        // 6. Fill job pool with S1_DONE jobs then evict oldest S1_DONE (L524-L525)!
        mgr.mStep = 1_500_000L;
        for (int p = 0; p < 8; p++) {
            mgr.prefetchStep(mRoot, p, wSpec, hSpec, mgr.mNow + 1_800_000L, false);
        }
        // Also fill job pool with S3_DONE jobs (allowDisplayListWarmup=true with short deadline
        // before S4) then evict S3 (L519)!
        mgr.mStep = 100_000L;
        for (int p = 0; p < 6; p++) {
            mgr.prefetchStep(mRoot, p, wSpec, hSpec, mgr.mNow + 500_000L, true);
            mgr.prefetchStep(mRoot, p, wSpec, hSpec, mgr.mNow + 500_000L, true);
        }
        mgr.nextPendingPreparedPosition(true);
        mgr.nextPendingPreparedPosition(false);

        // 7. BoundAndUpdateCache transient-state & SharedRowPool eviction paths!
        final SharedRowPool shared = new SharedRowPool(8);
        adapter.mSharedPool = shared;
        mgr.setAdapter(adapter);
        adapter.mTransientOnBind = true;
        final View transientRow = mgr.getView(mRoot, 9, wSpec, hSpec);
        assertTrue(transientRow.hasTransientState());
        mgr.recycle(transientRow);
        transientRow.setHasTransientState(false);
        adapter.mTransientOnBind = false;

        // Fill & evict bound cache to shared pool!
        for (int p = 0; p < 6; p++) {
            final View v = mgr.getView(mRoot, p, wSpec, hSpec);
            mgr.recycle(v);
        }
        adapter.mSharedPool = null;
        mgr.setAdapter(adapter);
        shared.close();
        mgr.clearRecycledViews();
    }
}
