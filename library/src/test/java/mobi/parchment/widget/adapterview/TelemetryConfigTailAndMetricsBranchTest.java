// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.LocaleList;
import android.os.Looper;
import android.os.Parcelable;
import android.os.PowerManager;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.View;
import android.view.accessibility.AccessibilityManager;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import mobi.parchment.widget.haptics.HapticDetentConfig;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * Branch coverage for {@link CollectionViewportTelemetry}, {@link
 * CollectionConfigAndStateCoordinator}, {@link TailFollow}, and {@link CollectionNavigation}.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class TelemetryConfigTailAndMetricsBranchTest {

    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mActivity = Robolectric.buildActivity(Activity.class).setup().visible().get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
    }

    @Test
    public void collectionViewportTelemetryHapticsA11yWorkloadAndStateBranches() {
        final SharedTestViews.VerticalListView<SharedTestAdapters.FixedExtentRows> list =
                new SharedTestViews.VerticalListView<>(mActivity);
        final AbstractAdapterView<?, ?> host = list;
        final CollectionViewportTelemetry telemetry = host.mFramePipeline.mTelemetry;

        // Detached state: displayFrameIntervalNanos fallback, empty ViewportState, null removal.
        assertEquals(16_666_667L, telemetry.displayFrameIntervalNanos());
        assertSame(ViewportState.EMPTY, telemetry.getViewportState());
        assertSame(ScrollItemState.EMPTY, telemetry.getScrollItemState());
        telemetry.removeOnViewportChangedListener((v, state) -> {});

        // Validation guards.
        try {
            telemetry.installThermalGovernorForTest(null);
            fail("Expected IllegalArgumentException");
        } catch (final IllegalArgumentException expected) {
            // Expected.
        }
        try {
            telemetry.installFrameRateControllerForTest(null);
            fail("Expected IllegalArgumentException");
        } catch (final IllegalArgumentException expected) {
            // Expected.
        }
        try {
            telemetry.notifyGpuWorkloadIncrease(-1L);
            fail("Expected IllegalArgumentException");
        } catch (final IllegalArgumentException expected) {
            // Expected.
        }

        // Attach and lay out vertical list.
        list.setAdapter(new SharedTestAdapters.FixedExtentRows(10, 200, 100));
        ParchmentViewTestFixtures.mountAndLayout(mRoot, list, 200, 300);
        ParchmentViewTestFixtures.makeWindowVisible(list);

        // Display frame interval cache miss -> cache hit.
        final long interval1 = telemetry.displayFrameIntervalNanos();
        final long interval2 = telemetry.displayFrameIntervalNanos();
        assertEquals(interval1, interval2);

        // ViewportState on populated vertical & layoutRequested.
        final ViewportState vs = telemetry.getViewportState();
        assertEquals(10, vs.getItemCount());
        assertTrue(vs.isVertical());
        list.requestLayout();
        assertSame(ViewportState.EMPTY, telemetry.getViewportState());
        ParchmentViewTestFixtures.layoutExactly(list, 200, 300);

        // Horizontal ViewportState leading edge & empty adapter branches.
        final SharedTestViews.HorizontalListView hList =
                new SharedTestViews.HorizontalListView(mActivity);
        final CollectionViewportTelemetry hTelemetry =
                ((AbstractAdapterView<?, ?>) hList).mFramePipeline.mTelemetry;
        hList.setAdapter(new SharedTestAdapters.FixedExtentRows(5, 100, 80));
        mRoot.addView(hList);
        ParchmentViewTestFixtures.layoutExactly(hList, 240, 100);
        final ViewportState hvs = hTelemetry.getViewportState();
        assertFalse(hvs.isVertical());
        assertEquals(5, hvs.getItemCount());

        hList.setAdapter(new SharedTestAdapters.FixedExtentRows(0, 100, 80));
        ParchmentViewTestFixtures.layoutExactly(hList, 240, 100);
        assertEquals(0, hTelemetry.getViewportState().getItemCount());

        // Haptic detents: disabled, enabled, idle/0, non-idle crossing with & without prior ts.
        telemetry.setHapticDetentConfig(HapticDetentConfig.disabled());
        assertNull(telemetry.getHapticDetentController());
        final HapticDetentConfig enabledHaptics =
                new HapticDetentConfig.Builder().setEnabled(true).setMinIntervalMs(0L).build();
        telemetry.setHapticDetentConfig(enabledHaptics);
        assertNotNull(telemetry.getHapticDetentController());
        telemetry.commitScrollItems(ScrollState.idle);
        telemetry.maybeEmitSnapCrossingHaptic(0, ScrollState.idle);
        telemetry.clearScrollItems();
        telemetry.commitScrollItems(ScrollState.dragging);
        telemetry.maybeEmitSnapCrossingHaptic(10, ScrollState.dragging);
        list.scrollBy(0, 120);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
        telemetry.maybeEmitSnapCrossingHaptic(120, ScrollState.dragging);
        list.scrollBy(0, 120);
        telemetry.maybeEmitSnapCrossingHaptic(0, ScrollState.settling);

        // Scroll accessibility throttling: disabled -> enabled -> immediate -> throttled pending ->
        // flush -> dispatchPending -> cancel.
        final AccessibilityManager am =
                (AccessibilityManager) mActivity.getSystemService(Context.ACCESSIBILITY_SERVICE);
        if (am != null) {
            shadowOf(am).setEnabled(false);
            telemetry.scheduleScrollAccessibilityEvent(20);
            telemetry.dispatchPendingScrollAccessibilityEvent();
            telemetry.flushScrollAccessibilityEvent();

            shadowOf(am).setEnabled(true);
            telemetry.scheduleScrollAccessibilityEvent(0);
            telemetry.scheduleScrollAccessibilityEvent(20); // immediate
            telemetry.scheduleScrollAccessibilityEvent(20); // throttled -> pending = true
            telemetry.flushScrollAccessibilityEventIfPending();
            telemetry.scheduleScrollAccessibilityEvent(20); // throttled -> pending = true
            shadowOf(am).setEnabled(false);
            telemetry.scheduleScrollAccessibilityEvent(20); // clears pending while a11y off
            shadowOf(am).setEnabled(true);
            telemetry.scheduleScrollAccessibilityEvent(20);
            telemetry.dispatchPendingScrollAccessibilityEvent();
            telemetry.cancelScrollAccessibilityEvent();
            shadowOf(am).setEnabled(false);
        }

        // Workload hints: disabled, no sink, enabled + cooldown, SEVERE thermal, GONE view.
        final AtomicInteger gpuHints = new AtomicInteger();
        telemetry.notifyGpuWorkloadIncrease(1_000_000L);
        telemetry.setGpuWorkloadHintsEnabled(true);
        telemetry.notifyGpuWorkloadIncrease(1_000_000L); // null sink
        telemetry.setWorkloadHintSink((cpu, gpu, reason) -> gpuHints.incrementAndGet());
        telemetry.notifyGpuWorkloadIncrease(2_000_000L);
        assertEquals(1, gpuHints.get());
        // Within cooldown -> suppressed.
        telemetry.notifyGpuWorkloadIncrease(2_000_000L);
        assertEquals(1, gpuHints.get());
        // Visibility GONE -> suppressed.
        list.setVisibility(View.GONE);
        telemetry.notifyGpuWorkloadIncrease(2_000_000L);
        list.setVisibility(View.VISIBLE);
        // Severe thermal tier -> suppressed.
        final SharedTestViews.FakeThermalSource thermalSource =
                new SharedTestViews.FakeThermalSource();
        thermalSource.mStatus = PowerManager.THERMAL_STATUS_SEVERE;
        telemetry.installThermalGovernorForTest(new ThermalGovernor(thermalSource));
        telemetry.notifyGpuWorkloadIncrease(2_000_000L);
        assertEquals(1, gpuHints.get());

        // Passive thermal tier sync picks max(foreground, local).
        assertEquals(
                ThermalGovernor.Tier.SEVERE,
                telemetry.syncPassiveThermalTier(ThermalGovernor.Tier.NOMINAL));
        final SharedTestViews.FakeThermalSource nominalSource =
                new SharedTestViews.FakeThermalSource();
        nominalSource.mStatus = PowerManager.THERMAL_STATUS_NONE;
        telemetry.installThermalGovernorForTest(new ThermalGovernor(nominalSource));
        assertEquals(
                ThermalGovernor.Tier.MODERATE,
                telemetry.syncPassiveThermalTier(ThermalGovernor.Tier.MODERATE));

        // Fling layer cache toggle & detach.
        list.setFlingLayerCachingEnabled(true);
        assertTrue(telemetry.isFlingLayerCachingEnabled());
        list.setFlingLayerCachingEnabled(false);
        assertEquals(0, telemetry.getCachedFlingLayerCount());
    }

    @Test
    public void collectionConfigAndStateCoordinatorBranches() {
        final ParallaxView stage = new ParallaxView(mActivity);
        final SharedTestViews.VerticalListView<SharedTestAdapters.FixedExtentRows> bg =
                new SharedTestViews.VerticalListView<>(mActivity);
        final SharedTestViews.VerticalListView<SharedTestAdapters.FixedExtentRows> fg =
                new SharedTestViews.VerticalListView<>(mActivity);
        bg.setAdapter(new SharedTestAdapters.FixedExtentRows(5, 200, 100));
        fg.setAdapter(new SharedTestAdapters.FixedExtentRows(5, 200, 100));
        stage.addView(bg);
        stage.addView(fg);
        mRoot.addView(stage);
        ParchmentViewTestFixtures.layoutExactly(stage, 200, 300);

        final CollectionConfigAndStateCoordinator fgCoord =
                new CollectionConfigAndStateCoordinator(fg, mActivity);
        final CollectionConfigAndStateCoordinator bgCoord =
                new CollectionConfigAndStateCoordinator(bg, mActivity);

        // Null and unchanged configuration -> no-op.
        fgCoord.onConfigurationChanged(null);
        final Configuration base = new Configuration(mActivity.getResources().getConfiguration());
        fgCoord.onConfigurationChanged(base);

        // Trigger every visual config change branch on active fg (with ParallaxView parent) &
        // passive bg!
        fg.setItemAnimationsEnabled(true);
        final Configuration c1 = new Configuration(base);
        c1.uiMode ^= Configuration.UI_MODE_NIGHT_MASK;
        fgCoord.onConfigurationChanged(c1);

        final Configuration c2 = new Configuration(c1);
        c2.fontScale = c1.fontScale + 0.25f;
        fgCoord.onConfigurationChanged(c2);

        final Configuration c3 = new Configuration(c2);
        c3.densityDpi = c2.densityDpi + 40;
        fgCoord.onConfigurationChanged(c3);

        final Configuration c4 = new Configuration(c3);
        c4.orientation =
                c3.orientation == Configuration.ORIENTATION_PORTRAIT
                        ? Configuration.ORIENTATION_LANDSCAPE
                        : Configuration.ORIENTATION_PORTRAIT;
        fgCoord.onConfigurationChanged(c4);

        final Configuration c5 = new Configuration(c4);
        c5.screenLayout ^= Configuration.SCREENLAYOUT_SIZE_LARGE;
        fgCoord.onConfigurationChanged(c5);

        final Configuration c6 = new Configuration(c5);
        c6.setLocales(new LocaleList(Locale.FRANCE));
        fgCoord.onConfigurationChanged(c6);

        // Passive background takes the else branch in rebuildForConfigurationChange.
        bgCoord.onConfigurationChanged(c1);
        fgCoord.clearRecycledViews();

        // unwrapSuperState with raw Bundle, AbsSavedState, and CheckedItemsState.
        final Bundle raw = new Bundle();
        raw.putInt("k", 1);
        assertSame(raw, fgCoord.unwrapSuperState(raw));
        final Parcelable saved = fgCoord.onSaveInstanceState(raw);
        assertSame(raw, fgCoord.unwrapSuperState(saved));
        fg.setMultiSelectEnabled(true);
        fg.setItemChecked(0, true);
        final Parcelable savedChecked = fgCoord.onSaveInstanceState(raw);
        assertTrue(savedChecked instanceof CheckedItemsState);
        assertSame(raw, fgCoord.unwrapSuperState(savedChecked));
        fgCoord.finishRestoreInstanceState(savedChecked);
        assertTrue(fg.isItemChecked(0));
    }

    @Test
    public void tailFollowAndCollectionNavigationBranches() {
        final SharedTestViews.VerticalListView<AppendableAdapter> list =
                new SharedTestViews.VerticalListView<>(mActivity);
        final AppendableAdapter adapter = new AppendableAdapter(mActivity, 4);
        list.setAdapter(adapter);
        mRoot.addView(list);
        ParchmentViewTestFixtures.layoutExactly(list, 200, 320);

        final LayoutManager<?> layout = ((AbstractAdapterView<?, ?>) list).sceneLayout();
        final TailFollow<?> tail = new TailFollow<>(layout, 120);
        // Near tail for viewport shrink when all 4 items fit -> true.
        assertTrue(tail.isNearTailForViewportShrink(320));

        // Negative spacing and snap-to-position variants suppress tail-follow.
        final ConfiguredListView negSpacingList =
                new ConfiguredListView(mActivity, false, false, -4);
        negSpacingList.setAdapter(new AppendableAdapter(mActivity, 4));
        mRoot.addView(negSpacingList);
        ParchmentViewTestFixtures.layoutExactly(negSpacingList, 200, 320);
        final TailFollow<?> negTail =
                new TailFollow<>(((AbstractAdapterView<?, ?>) negSpacingList).sceneLayout(), 120);
        assertFalse(negTail.isNearTailForViewportShrink(320));

        final ConfiguredListView snapList = new ConfiguredListView(mActivity, false, true, 0);
        snapList.setAdapter(new AppendableAdapter(mActivity, 4));
        mRoot.addView(snapList);
        ParchmentViewTestFixtures.layoutExactly(snapList, 200, 320);
        final TailFollow<?> snapTail =
                new TailFollow<>(((AbstractAdapterView<?, ?>) snapList).sceneLayout(), 120);
        assertFalse(snapTail.isNearTailForViewportShrink(320));

        // Append with update == null (stable ID match), touching=true suppressed, touching=false
        // arms mPending, then second append carries pending=true forward and consume() returns
        // true!
        adapter.mCount = 5;
        tail.onChanged(null, true);
        assertFalse(tail.consume());

        adapter.mCount = 6;
        tail.onChanged(null, false);
        adapter.mCount = 7;
        tail.onChanged(identityUpdate(), false);
        assertTrue(tail.consume());
        assertFalse(tail.consume());

        // Far from tail (many items, viewport at top) -> not near tail.
        adapter.mCount = 20;
        adapter.notifyDataSetChanged();
        ParchmentViewTestFixtures.layoutExactly(list, 200, 200);
        final TailFollow<?> farTail = new TailFollow<>(layout, 40);
        assertFalse(farTail.isNearTailForViewportShrink(200));

        // Passive host suppresses consume() & isNearTailForViewportShrink.
        final ParallaxView stage = new ParallaxView(mActivity);
        final SharedTestViews.VerticalListView<AppendableAdapter> bg =
                new SharedTestViews.VerticalListView<>(mActivity);
        final SharedTestViews.VerticalListView<AppendableAdapter> fg =
                new SharedTestViews.VerticalListView<>(mActivity);
        bg.setAdapter(new AppendableAdapter(mActivity, 4));
        fg.setAdapter(new AppendableAdapter(mActivity, 4));
        stage.addView(bg);
        stage.addView(fg);
        mRoot.addView(stage);
        ParchmentViewTestFixtures.layoutExactly(stage, 200, 300);
        final TailFollow<?> bgTail =
                new TailFollow<>(((AbstractAdapterView<?, ?>) bg).sceneLayout(), 200);
        assertFalse(bgTail.isNearTailForViewportShrink(300));
        bgTail.onChanged(identityUpdate(), false);
        assertFalse(bgTail.consume());

        // CollectionNavigation branches: disabled host, empty host, enabled/disabled ListAdapter
        // items during enterVisibleFocus & page/boundary move keys.
        final CollectionNavigation nav = ((AbstractAdapterView<?, ?>) list).mNavigation;
        list.setEnabled(false);
        assertFalse(nav.enterVisibleFocus(KeyEvent.KEYCODE_DPAD_DOWN));
        list.setEnabled(true);
        nav.enterVisibleFocus(KeyEvent.KEYCODE_DPAD_DOWN);

        adapter.mDisabledPosition = 1;
        nav.move(KeyEvent.KEYCODE_PAGE_DOWN, false);
        nav.move(KeyEvent.KEYCODE_PAGE_UP, false);
        nav.move(KeyEvent.KEYCODE_MOVE_END, false);
        nav.move(KeyEvent.KEYCODE_MOVE_HOME, false);

        adapter.mCount = 0;
        adapter.notifyDataSetChanged();
        ParchmentViewTestFixtures.layoutExactly(list, 200, 200);
        assertFalse(nav.enterVisibleFocus(KeyEvent.KEYCODE_DPAD_DOWN));
        assertFalse(nav.move(KeyEvent.KEYCODE_PAGE_DOWN, false));
    }

    private static AdapterUpdate identityUpdate() {
        return new AdapterUpdate() {
            @Override
            public boolean changesStructure() {
                return true;
            }

            @Override
            public int mapPosition(final int previous) {
                return previous;
            }

            @Override
            public Object payloadAt(final int position) {
                return UNCHANGED;
            }
        };
    }

    private static final class ConfiguredListView extends ListView<AppendableAdapter> {
        private final boolean mCircular;
        private final boolean mSnap;
        private final int mSpacing;

        ConfiguredListView(
                final Context context,
                final boolean circular,
                final boolean snap,
                final int spacing) {
            super(context);
            mCircular = circular;
            mSnap = snap;
            mSpacing = spacing;
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributes) {
            final AdapterViewManager recycler = new AdapterViewManager();
            final LayoutManagerAttributes layoutAttributes =
                    new LayoutManagerAttributes(
                            mCircular,
                            false,
                            mSnap,
                            mSpacing,
                            mSnap ? SnapPosition.center : SnapPosition.onScreen,
                            false,
                            0,
                            false,
                            false,
                            false);
            final ListLayoutManager layout =
                    new ListLayoutManager(this, this, recycler, layoutAttributes);
            return createAdapterViewInitializer(context, true, recycler, layout, false, null, 0);
        }
    }

    private static final class AppendableAdapter extends BaseAdapter {
        private final Context mContext;
        int mCount;
        int mDisabledPosition = -1;

        AppendableAdapter(final Context context, final int count) {
            mContext = context;
            mCount = count;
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
            return 100L + position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public boolean areAllItemsEnabled() {
            return mDisabledPosition < 0;
        }

        @Override
        public boolean isEnabled(final int position) {
            return position != mDisabledPosition;
        }

        @Override
        public View getView(
                final int position, final View convertView, final android.view.ViewGroup parent) {
            final View v = convertView != null ? convertView : new View(mContext);
            v.setFocusable(true);
            v.setLayoutParams(new android.view.ViewGroup.LayoutParams(200, 80));
            return v;
        }
    }
}
