// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Looper;
import android.os.Parcelable;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import mobi.parchment.widget.haptics.HapticDetentConfig;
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
public class ExposurePreparationsAndScrubberTest {

    private ActivityController<Activity> mController;
    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mController = Robolectric.buildActivity(Activity.class).setup();
        mActivity = mController.get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
    }

    @After
    public void tearDown() {
        ParchmentViewTestFixtures.closeActivity(mController);
    }

    @Test
    public void tileExposureSubscriptionCoversValidationStablePositionalDwellAndLifecycle() {
        final SharedTestViews.VerticalListView<BaseAdapter> list =
                new SharedTestViews.VerticalListView<>(mActivity);
        final SharedTestAdapters.FixedRows stableRows =
                SharedTestAdapters.FixedRows.stable(10, 200, 100);
        list.setAdapter(stableRows);
        mRoot.addView(list, new FrameLayout.LayoutParams(200, 300));
        ParchmentViewTestFixtures.layoutExactly(mRoot, 200, 300);
        ParchmentViewTestFixtures.makeWindowVisible(mRoot);
        ParchmentViewTestFixtures.makeWindowVisible(list);

        // Validation guards.
        final OnTileExposureListener noop =
                new OnTileExposureListener() {
                    @Override
                    public void onTileEntered(final TileExposure tile) {}

                    @Override
                    public void onTileExited(final TileExposure tile) {}
                };
        assertThrows(
                IllegalArgumentException.class, () -> list.observeTileExposure(-0.1, 0L, noop));
        assertThrows(IllegalArgumentException.class, () -> list.observeTileExposure(1.1, 0L, noop));
        assertThrows(
                IllegalArgumentException.class,
                () -> list.observeTileExposure(Double.NaN, 0L, noop));
        assertThrows(
                IllegalArgumentException.class, () -> list.observeTileExposure(0.5, -1L, noop));

        // Stable-ID subscription with dwellMillis=50 -> enters after advancing looper, exits on
        // visibility hidden & adapter swap!
        final AtomicInteger enters = new AtomicInteger();
        final AtomicInteger exits = new AtomicInteger();
        final TileExposureSubscription stableSub =
                list.observeTileExposure(
                        0.5,
                        50L,
                        new OnTileExposureListener() {
                            @Override
                            public void onTileEntered(final TileExposure tile) {
                                enters.incrementAndGet();
                            }

                            @Override
                            public void onTileExited(final TileExposure tile) {
                                exits.incrementAndGet();
                            }
                        });
        shadowOf(Looper.getMainLooper()).idle();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
        assertTrue(enters.get() >= 1);

        // Swap to positional (non-stable-ID) adapter -> clears stable visits & records positional
        // visits!
        final SharedTestAdapters.FixedRows positionalRows =
                new SharedTestAdapters.FixedRows(10, 200, 100);
        list.setAdapter(positionalRows);
        ParchmentViewTestFixtures.layoutExactly(mRoot, 200, 300);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
        assertTrue(exits.get() >= 1);

        // Data-set revision clears positional visits; hiding view clears visits; detach/reattach &
        // double close!
        positionalRows.notifyDataSetChanged();
        ParchmentViewTestFixtures.layoutExactly(mRoot, 200, 300);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
        list.setVisibility(View.INVISIBLE);
        shadowOf(Looper.getMainLooper()).idle();
        list.setVisibility(View.VISIBLE);
        mRoot.removeView(list);
        mRoot.addView(list);
        stableSub.close();
        stableSub.close();
    }

    private static final class ContentRows extends BaseAdapter
            implements ItemContentAdapter<String, String> {
        final List<Runnable> mTasks = new ArrayList<>();
        boolean mReject;
        boolean mNullKey;
        boolean mNullResult;
        final Executor mExec =
                cmd -> {
                    if (mReject) throw new RejectedExecutionException("full");
                    mTasks.add(cmd);
                };

        void runWorkerBatch() throws InterruptedException {
            final List<Runnable> batch = new ArrayList<>(mTasks);
            mTasks.clear();
            final CountDownLatch latch = new CountDownLatch(1);
            new Thread(
                            () -> {
                                try {
                                    for (final Runnable r : batch) r.run();
                                } finally {
                                    latch.countDown();
                                }
                            })
                    .start();
            assertTrue(latch.await(5, TimeUnit.SECONDS));
        }

        @Override
        public int getCount() {
            return 8;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return 200L + position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View cv, final ViewGroup parent) {
            return cv != null ? cv : new TextView(parent.getContext());
        }

        @Override
        public String getItemPreparationKey(final int position, final int width, final int height) {
            return mNullKey ? null : "k-" + position + "-" + width + "x" + height;
        }

        @Override
        public String prepareItemContent(final String key, final CancellationSignal signal) {
            return mNullResult ? null : "v:" + key;
        }

        @Override
        public View bindPreparedItem(
                final int position,
                final View convertView,
                final ViewGroup parent,
                final String content) {
            final TextView tv =
                    convertView instanceof TextView
                            ? (TextView) convertView
                            : new TextView(parent.getContext());
            tv.setText(content);
            return tv;
        }

        @Override
        public Executor getItemPreparationExecutor() {
            return mExec;
        }
    }

    @Test
    public void itemPreparationsCoversReadyBindCapacityEvictionRejectionAndCancelOutside()
            throws Exception {
        final ContentRows adapter = new ContentRows();
        final ItemPreparations<String, String> preps = new ItemPreparations<>(adapter);
        assertTrue(preps.supportsPosition(0));

        // Null key returns ready immediately.
        adapter.mNullKey = true;
        assertTrue(preps.readyForView(0, 100, 100));
        adapter.mNullKey = false;

        // Schedule pos 0, test duplicate pending call, run worker, verify isReady & bindIfReady!
        assertFalse(preps.readyForView(0, 100, 100));
        assertTrue(preps.hasPendingOrReady(0));
        assertFalse(preps.isReady(0));
        assertFalse(preps.readyForView(0, 100, 100)); // matching pending
        adapter.runWorkerBatch();
        assertTrue(preps.isReady(0));
        assertTrue(preps.readyForView(0, 100, 100)); // matching done
        final View bound = preps.bindIfReady(0, 100, 100, null, mRoot);
        assertNotNull(bound);
        assertEquals("v:k-0-100x100", ((TextView) bound).getText().toString());

        // Null content result returns null from bindIfReady; unready bindIfReady cancels job.
        adapter.mNullResult = true;
        preps.readyForView(1, 100, 100);
        adapter.runWorkerBatch();
        assertNull(preps.bindIfReady(1, 100, 100, null, mRoot));
        adapter.mNullResult = false;

        preps.readyForView(2, 100, 100);
        assertNull(preps.bindIfReady(2, 100, 100, null, mRoot));

        // Capacity clamping & eviction + cancelOutside + RejectedExecutionException + clear!
        preps.setCapacity(4);
        preps.readyForView(0, 100, 100);
        preps.readyForView(1, 100, 100);
        preps.readyForView(2, 100, 100);
        preps.readyForView(3, 100, 100);
        preps.readyForView(4, 100, 100); // evicts pos 0
        preps.setCapacity(2); // shrinks and cancels oldest
        preps.cancelOutside(null, 3, 3, 4, 4);
        assertTrue(preps.hasPendingOrReady(3) || preps.hasPendingOrReady(4));
        adapter.runWorkerBatch();
        preps.clear();

        adapter.mReject = true;
        assertTrue(preps.readyForView(5, 100, 100)); // rejected returns true
        adapter.mReject = false;
        assertNull(ItemPreparations.forAdapter(new SharedTestAdapters.FixedRows(2, 100, 100)));
    }

    private static final class StagedIncrAdapter extends IncrementalAdapter
            implements StagedAdapter {
        int mCount = 4;
        boolean mThrowOnBind;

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
            return 100L + position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        @NonNull
        public View createView(
                @NonNull final Context context, final ViewGroup parent, final int viewType) {
            return new TextView(context);
        }

        @Override
        public void bindView(
                final int position, @NonNull final View view, @NonNull final ViewGroup parent) {
            if (mThrowOnBind) throw new IllegalStateException("staged bind boom");
            ((TextView) view).setText("s:" + position);
        }

        @Override
        public View getView(
                final int position, final View cv, final ViewGroup parent, final Object payload) {
            final TextView tv =
                    cv instanceof TextView ? (TextView) cv : new TextView(parent.getContext());
            tv.setText("p:" + position + ":" + payload);
            return tv;
        }

        @Override
        public View getView(final int position, final View cv, final ViewGroup parent) {
            return getView(position, cv, parent, null);
        }
    }

    @Test
    public void sectionAdapterStagingCollapsedUpdatesAndSectionScrubberCovered() {
        // Nested SectionAdapter with SHARED viewTypeMode + StagedAdapter + ContentRows +
        // CollapseMode!
        final SectionAdapter inner =
                new SectionAdapter(
                        4, SectionAdapter.StableIdMode.SHARED, SectionAdapter.ViewTypeMode.SHARED);
        final StagedIncrAdapter staged = new StagedIncrAdapter();
        final ContentRows content = new ContentRows();
        inner.insertSection(0, staged, 10);
        inner.insertSection(1, content, 20);

        final SectionAdapter outer =
                new SectionAdapter(
                        4, SectionAdapter.StableIdMode.SHARED, SectionAdapter.ViewTypeMode.SHARED);
        outer.insertSection(0, inner, 1);

        // Register warmed donor in SHARED mode & create/bind staged views (including throwing bind
        // releasing fresh view).
        final TextView donor = new TextView(mActivity);
        outer.registerWarmedDonor(donor, 0);
        final View created = outer.createSectionView(mActivity, mRoot, 0);
        assertNotNull(created);
        assertNotNull(outer.bindSectionView(0, created, mRoot, false, null));
        assertNotNull(outer.bindSectionView(0, null, mRoot, true, "prep"));
        assertNotNull(outer.getView(0, created, mRoot, "delta"));

        staged.mThrowOnBind = true;
        assertThrows(
                IllegalStateException.class,
                () -> outer.bindSectionView(0, null, mRoot, false, null));
        staged.mThrowOnBind = false;

        // Exercise SectionAdapterEntry collapsed KEEP_FIRST_ROW_HEADER updates (0->1, 1->1 payload,
        // 1->0, HIDE_ALL)!
        inner.setSectionCollapseMode(10, SectionAdapter.CollapseMode.KEEP_FIRST_ROW_HEADER);
        inner.setSectionExpanded(10, false);
        assertEquals(1, inner.getSectionAdapter(0) != null ? 1 : 0);
        staged.notifyItemRangeChanged(0, 1, "hdr");
        staged.mCount = 0;
        staged.notifyItemRangeRemoved(0, 4);
        staged.mCount = 2;
        staged.notifyItemRangeInserted(0, 2);
        staged.notifyDataSetInvalidated();
        inner.setSectionCollapseMode(10, SectionAdapter.CollapseMode.HIDE_ALL);
        staged.notifyDataSetChanged();

        // SectionScrubber: sections, showPosition, scrubToKey, haptics (local & host), a11y,
        // save/restore!
        final SharedTestViews.VerticalListView<BaseAdapter> host =
                new SharedTestViews.VerticalListView<>(mActivity);
        host.setHapticDetentConfig(HapticDetentConfig.defaults());
        final SectionScrubber scrubber = new SectionScrubber(mActivity);
        final List<SectionScrubber.Section> list =
                Arrays.asList(
                        new SectionScrubber.Section(1L, "Alpha", 0),
                        new SectionScrubber.Section(2L, "Beta", 10),
                        new SectionScrubber.Section(3L, "Gamma", 20));
        final List<Long> scrubbed = new ArrayList<>();
        scrubber.setHapticHost(host);
        scrubber.setSections(list);
        assertFalse(scrubber.scrubToKey(2L)); // no listener yet
        scrubber.setOnSectionScrubListener(section -> scrubbed.add(section.getKey()));
        scrubber.showPosition(-1); // negative ignored
        scrubber.showPosition(0);
        assertEquals(1L, scrubber.getCurrentSection().getKey());
        assertTrue(scrubber.scrubToKey(2L));
        assertTrue(scrubber.scrubToKey(2L)); // same key no redundant detent
        scrubber.setHapticDetentConfig(HapticDetentConfig.defaults());
        assertNotNull(scrubber.getHapticDetentConfig());

        // Accessibility actions forward, backward, setProgress (valid, null args, missing key,
        // OOB).
        scrubber.onInitializeAccessibilityNodeInfo(new AccessibilityNodeInfo());
        assertTrue(
                scrubber.performAccessibilityAction(
                        AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null));
        assertTrue(
                scrubber.performAccessibilityAction(
                        AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, null));
        assertFalse(
                scrubber.performAccessibilityAction(
                        android.R.id.accessibilityActionSetProgress, null));
        assertFalse(
                scrubber.performAccessibilityAction(
                        android.R.id.accessibilityActionSetProgress, new Bundle()));
        final Bundle oob = new Bundle();
        oob.putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 99f);
        assertFalse(
                scrubber.performAccessibilityAction(
                        android.R.id.accessibilityActionSetProgress, oob));
        final Bundle valid = new Bundle();
        valid.putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 0f);
        assertTrue(
                scrubber.performAccessibilityAction(
                        android.R.id.accessibilityActionSetProgress, valid));

        // Save/restore state + setEnabled(false).
        final Parcelable saved = scrubber.onSaveInstanceState();
        scrubber.onRestoreInstanceState(saved);
        scrubber.setSections(list);
        scrubber.setEnabled(false);
        assertFalse(scrubber.scrubToKey(3L));
        assertTrue(scrubbed.size() >= 3);
    }
}
