// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.util.List;
import java.util.Locale;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ListView;
import mobi.parchment.widget.foldable.FoldHingeBounds;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

/**
 * Empirical soak and resilience tests for 1M-item collections, live {@link Configuration} rebuilds
 * (dark mode, font scale, locale/RTL, orientation, fold hinge), {@link
 * AbstractAdapterView#clearRecycledViews()}, stale async-job rejection, and integer re-entrancy
 * depth counters ({@code mLayoutFrameDepth} / {@code mFinishingDetachedViews}).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "mdpi")
public final class MillionItemConfigAndTrimSoakTest {
    private static final int MILLION = 1_000_000;
    private static final int VIEWPORT_WIDTH = 400;
    private static final int VIEWPORT_HEIGHT = 600;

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
        if (mController != null) {
            mController.destroy();
        }
    }

    @Test
    public void millionItemFixedExtentScrollAcross64BitOffsetsSurvivesLiveConfigAndTrimSoak() {
        final ListView<MillionFixedAdapter> list = new ListView<>(mActivity);
        // 3000px * 1,000,000 = 3,000,000,000px (> Integer.MAX_VALUE = 2,147,483,647).
        final MillionFixedAdapter adapter = new MillionFixedAdapter(mActivity, MILLION, 3_000);
        list.setItemViewCacheSize(4);
        list.setAdapter(adapter);
        mountAndLayout(list, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);

        // Jump past Integer.MAX_VALUE pixel offset (~item 800,000 => ~2.4B px).
        list.scrollToPositionWithOffset(800_000, 0);
        layoutExact(list, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        assertThat(list.getChildCount()).isGreaterThan(0);
        assertThat(list.getFirstVisiblePosition()).isEqualTo(800_000);
        assertThat(list.getViewportState().getScrollOffsetPixels())
                .isGreaterThan((long) Integer.MAX_VALUE);

        // Step across live config changes: uiMode (Dark <-> Light), fontScale (0.85 -> 2.0),
        // locale/RTL, orientation, and FoldHingeBounds, plus clearRecycledViews() calls.
        final AdapterViewManager recycler = list.sceneLayout().getAdapterViewManager();
        final int initialConfigGen = recycler.configGeneration();
        final Configuration config = new Configuration(mActivity.getResources().getConfiguration());

        config.uiMode =
                (config.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                        | Configuration.UI_MODE_NIGHT_YES;
        list.dispatchConfigurationChanged(config);
        layoutExact(list, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        assertThat(recycler.configGeneration()).isGreaterThan(initialConfigGen);
        assertThat(list.getFirstVisiblePosition()).isEqualTo(800_000);

        final int genAfterDark = recycler.configGeneration();
        config.fontScale = 2.0f;
        list.dispatchConfigurationChanged(config);
        layoutExact(list, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        assertThat(recycler.configGeneration()).isGreaterThan(genAfterDark);
        assertThat(list.getFirstVisiblePosition()).isEqualTo(800_000);

        final int genAfterFont = recycler.configGeneration();
        final Locale arabic = Locale.forLanguageTag("ar");
        config.setLocale(arabic);
        config.setLayoutDirection(arabic);
        list.dispatchConfigurationChanged(config);
        layoutExact(list, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        assertThat(recycler.configGeneration()).isGreaterThan(genAfterFont);
        assertThat(list.getFirstVisiblePosition()).isEqualTo(800_000);

        final int genAfterLocale = recycler.configGeneration();
        config.orientation = Configuration.ORIENTATION_LANDSCAPE;
        list.setFoldHingeBounds(new FoldHingeBounds(new Rect(180, 0, 220, 600), true, true));
        list.dispatchConfigurationChanged(config);
        layoutExact(list, VIEWPORT_HEIGHT, VIEWPORT_WIDTH);
        assertThat(recycler.configGeneration()).isGreaterThan(genAfterLocale);
        assertThat(list.getChildCount()).isGreaterThan(0);
        assertThat(list.getFirstVisiblePosition()).isEqualTo(800_000);

        // Scroll forward & backward to populate bound/scrap caches, then trim repeatedly.
        for (int step = 0; step < 5; step++) {
            list.scrollByPixels(3_000);
        }
        list.clearRecycledViews();
        assertThat(recycler.boundEntriesForTest()).isEmpty();
        assertThat(totalScrapCount(recycler)).isZero();
        assertThat(((AbstractAdapterView<?, ?>) list).mDetachedHost.detachedViewsForTest())
                .isEmpty();

        // Scroll after trim must keep rendering cleanly without crashes.
        list.scrollByPixels(-3_000);
        assertThat(list.getChildCount()).isGreaterThan(0);
        assertThat(list.getFirstVisiblePosition()).isEqualTo(800_004);
    }

    @Test
    public void
            liveConfigurationChangeRemeasuresVariableRowsDiscardsFlingCacheAndRejectsStalePrep() {
        final ListView<VariableHeightAdapter> list = new ListView<>(mActivity);
        final VariableHeightAdapter adapter = new VariableHeightAdapter(mActivity, 200);
        list.setItemViewCacheSize(4);
        list.setFlingLayerCachingEnabled(true);
        list.setAdapter(adapter);
        mountAndLayout(list, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        assertThat(list.getChildCount()).isGreaterThan(0);

        // Scroll so items 0..3 enter bound cache with pre-config generation.
        for (int i = 0; i < 6; i++) {
            list.scrollByPixels(100);
        }
        final AdapterViewManager recycler = list.sceneLayout().getAdapterViewManager();
        assertThat(recycler.boundEntriesForTest()).isNotEmpty();
        final int preConfigGen = recycler.configGeneration();
        assertThat(recycler.boundEntriesForTest().get(0).mConfigGeneration).isEqualTo(preConfigGen);

        // Simulate fontScale = 2.0f doubling row heights.
        adapter.mHeightMultiplier = 2;
        final int measuresBefore = adapter.mMeasureCalls;
        final Configuration config = new Configuration(mActivity.getResources().getConfiguration());
        config.fontScale = 2.0f;
        list.dispatchConfigurationChanged(config);
        layoutExact(list, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);

        assertThat(recycler.configGeneration()).isGreaterThan(preConfigGen);
        assertThat(adapter.mMeasureCalls).isGreaterThan(measuresBefore);
        assertThat(list.getCachedFlingLayerCount()).isZero();
        // Every visible child must reflect the doubled 2.0x height.
        assertThat(list.getChildCount()).isGreaterThan(0);
        for (int i = 0; i < list.getChildCount(); i++) {
            final View child = list.getChildAt(i);
            final int pos = list.getPositionForView(child);
            assertThat(child.getHeight()).isEqualTo(adapter.expectedHeight(pos));
        }

        // Scrolling back to position 0 must measure at the new 2.0x height (no stale cache entry).
        list.scrollByPixels(-600);
        final View row0 = list.sceneLayout().getViewForPosition(0);
        assertThat(row0).isNotNull();
        assertThat(row0.getHeight()).isEqualTo(adapter.expectedHeight(0));
    }

    @Test
    public void liveConfigurationChangeNotifiesAttachedParallaxStage() {
        final TrackingParallaxStage trackingStage = new TrackingParallaxStage(mActivity);
        final ListView<VariableHeightAdapter> background = new ListView<>(mActivity);
        final ListView<VariableHeightAdapter> foreground = new ListView<>(mActivity);
        background.setAdapter(new VariableHeightAdapter(mActivity, 40));
        foreground.setAdapter(new VariableHeightAdapter(mActivity, 40));
        trackingStage.addView(background);
        trackingStage.addView(foreground);
        mRoot.addView(trackingStage, new FrameLayout.LayoutParams(VIEWPORT_WIDTH, VIEWPORT_HEIGHT));
        layoutExact(trackingStage, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);

        trackingStage.mInvalidations = 0;
        final Configuration config = new Configuration(mActivity.getResources().getConfiguration());
        config.uiMode =
                (config.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                        | Configuration.UI_MODE_NIGHT_YES;
        foreground.dispatchConfigurationChanged(config);

        assertThat(trackingStage.mInvalidations).isGreaterThan(0);
    }

    @Test
    public void clearRecycledViewsMidLayoutAndReentrantMutationsKeepDepthCountersBalanced() {
        final ListView<VariableHeightAdapter> list = new ListView<>(mActivity);
        final VariableHeightAdapter adapter = new VariableHeightAdapter(mActivity, 100);
        list.setItemViewCacheSize(4);
        list.setAdapter(adapter);
        mountAndLayout(list, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);

        // Scroll to build up bound and scrap pools.
        for (int step = 0; step < 8; step++) {
            list.scrollByPixels(100);
        }
        final AdapterViewManager recycler = list.sceneLayout().getAdapterViewManager();
        final AbstractAdapterView<?, ?> host = list;

        // Re-entrantly invoke clearRecycledViews() and notifyDataSetChanged() inside child removal.
        final int[] reentrantCalls = new int[1];
        list.setOnHierarchyChangeListener(
                new ViewGroup.OnHierarchyChangeListener() {
                    @Override
                    public void onChildViewAdded(final View parent, final View child) {}

                    @Override
                    public void onChildViewRemoved(final View parent, final View child) {
                        if (reentrantCalls[0]++ < 2) {
                            list.clearRecycledViews();
                            if (reentrantCalls[0] == 2) {
                                adapter.mCount = 60;
                                adapter.notifyDataSetChanged();
                            }
                        }
                    }
                });

        // Mark a drawn child transient so removeViewInLayout triggers onChildViewRemoved
        // synchronously mid-layout during the jump.
        list.getChildAt(0).setHasTransientState(true);
        list.scrollToPositionWithOffset(40, 0);
        layoutExact(list, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        list.setOnHierarchyChangeListener(null);

        assertThat(reentrantCalls[0]).isGreaterThan(0);
        assertThat(host.mFramePipeline.isInLayoutFrame()).isFalse();
        assertThat(host.mDetachedHost.isFinishingDetachedViews()).isFalse();
        assertThat(host.mDetachedHost.detachedViewsForTest()).isEmpty();
        assertThat(list.getChildCount()).isGreaterThan(0);

        // A clean trim at rest empties all pools and leaves zero dangling detached views.
        list.clearRecycledViews();
        assertThat(recycler.boundEntriesForTest()).isEmpty();
        assertThat(totalScrapCount(recycler)).isZero();
        assertThat(host.mDetachedHost.detachedViewsForTest()).isEmpty();
    }

    @Test
    public void warmRtlDragReversalAvoidsRedundantRemeasureOnCachedRows() {
        final ListView<VariableHeightAdapter> list = new ListView<>(mActivity);
        final VariableHeightAdapter adapter = new VariableHeightAdapter(mActivity, 80);
        list.setItemViewCacheSize(6);
        list.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        list.setAdapter(adapter);
        mRoot.addView(list, new FrameLayout.LayoutParams(VIEWPORT_WIDTH, VIEWPORT_HEIGHT));
        layoutExact(list, VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
        shadowOf(Looper.getMainLooper()).idle();

        // Scroll forward by 2 rows so rows 0..1 move into mBound with mMeasuredRtl == true.
        list.scrollByPixels(200);
        final int measuresBeforeReversal = adapter.mMeasureCalls;
        // Reverse back into those exact cached rows.
        list.scrollByPixels(-200);
        final int measuresOnReversal = adapter.mMeasureCalls - measuresBeforeReversal;

        // Cached RTL rows with identical specs and configGeneration must NOT suffer 4x re-measure.
        assertThat(measuresOnReversal).isLessThanOrEqualTo(1);
    }

    private void mountAndLayout(final View view, final int width, final int height) {
        mRoot.addView(view, new FrameLayout.LayoutParams(width, height));
        layoutExact(view, width, height);
    }

    private static void layoutExact(final View view, final int width, final int height) {
        final int widthSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY);
        final int heightSpec = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY);
        view.forceLayout();
        view.measure(widthSpec, heightSpec);
        view.layout(0, 0, width, height);
    }

    private static int totalScrapCount(final AdapterViewManager recycler) {
        int total = 0;
        final List<ScrapPoolRegistry.Pool> pools = recycler.scrapPoolsForTest();
        for (int i = 0; i < pools.size(); i++) {
            total += pools.get(i).mViews.size();
        }
        return total;
    }

    private static final class TrackingParallaxStage extends ParallaxStage {
        int mInvalidations;

        TrackingParallaxStage(final Context context) {
            super(context);
        }

        @Override
        public void onDescendantInvalidated(final View child, final View target) {
            mInvalidations++;
            super.onDescendantInvalidated(child, target);
        }

        @Override
        public void invalidate() {
            mInvalidations++;
            super.invalidate();
        }
    }

    private static final class MillionFixedAdapter extends BaseAdapter
            implements FixedItemExtentProvider {
        private final Context mContext;
        private final int mCount;
        private final int mExtentPx;

        MillionFixedAdapter(final Context context, final int count, final int extentPx) {
            mContext = context;
            mCount = count;
            mExtentPx = extentPx;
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
            return position + 1L;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public int getFixedItemExtent(final ViewGroup parent, final boolean vertical) {
            return mExtentPx;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final TextView row =
                    convertView instanceof TextView
                            ? (TextView) convertView
                            : new TextView(mContext);
            row.setText("Item " + position);
            row.setLayoutParams(new ViewGroup.LayoutParams(VIEWPORT_WIDTH, mExtentPx));
            return row;
        }
    }

    private static final class VariableHeightAdapter extends BaseAdapter {
        private final Context mContext;
        int mCount;
        int mHeightMultiplier = 1;
        int mMeasureCalls;

        VariableHeightAdapter(final Context context, final int count) {
            mContext = context;
            mCount = count;
        }

        int expectedHeight(final int position) {
            return (80 + (position % 3) * 20) * mHeightMultiplier;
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
            return position + 100L;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final CountingRow row =
                    convertView instanceof CountingRow
                            ? (CountingRow) convertView
                            : new CountingRow(mContext, this);
            row.mPosition = position;
            row.setText("Row " + position);
            row.setLayoutParams(
                    new ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, expectedHeight(position)));
            return row;
        }

        private static final class CountingRow extends TextView {
            private final VariableHeightAdapter mOwner;
            int mPosition;

            CountingRow(final Context context, final VariableHeightAdapter owner) {
                super(context);
                mOwner = owner;
            }

            @Override
            protected void onMeasure(final int widthMeasureSpec, final int heightMeasureSpec) {
                mOwner.mMeasureCalls++;
                final int w = View.MeasureSpec.getSize(widthMeasureSpec);
                setMeasuredDimension(w, mOwner.expectedHeight(mPosition));
            }
        }
    }
}
