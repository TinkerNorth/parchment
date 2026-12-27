// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.database.DataSetObserver;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Looper;
import android.os.Parcel;
import android.util.AttributeSet;
import android.view.Display;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.Adapter;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import androidx.annotation.NonNull;
import androidx.test.core.app.ApplicationProvider;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "mdpi")
public final class CoreObserversAndAdaptersHardeningTest {
    private static final int SHELF_SIZE = 192;
    private static final int SHELF_TILE = 64;
    private static final int PREFETCH_VIEWPORT = 128;
    private static final int PREFETCH_CELL = 64;

    // -------------------------------------------------------------------------
    // P0-11: WorkingRangeTracker circular wrap-around
    // -------------------------------------------------------------------------

    @Test
    public void workingRangeTracker_circularPreSeamForwardAndReverse_wrapsAcrossSeamCleanly() {
        final Context context = ApplicationProvider.getApplicationContext();
        final View host = new View(context);
        // 2 items/screen (viewport 400, average item 200):
        // DISPLAY = 2.0 screens (4 items), PRELOAD = 3.0 screens (6 items),
        // TRAILING = 1.5 screens (3 items).
        final WorkingRangeSpec spec =
                new WorkingRangeSpec.Builder()
                        .displayLeadingScreens(2.0f)
                        .preloadLeadingScreens(3.0f)
                        .trailingScreens(1.5f)
                        .build();
        final WorkingRangeTracker tracker = new WorkingRangeTracker(spec);
        final RecordingRangeListener listener = new RecordingRangeListener();
        final WorkingRangeSubscription sub = tracker.subscribe(listener);

        // Pre-seam forward window [7, 8] of 10:
        // Leading DISPLAY (4 items) = [9..9] + wrap [0..2]
        // Leading PRELOAD (6 items) = [9..9] + wrap [0..4]
        // Trailing (3 items)        = [4..6] + wrap EMPTY
        assertThat(
                        tracker.update(
                                host,
                                ThermalGovernor.Tier.NOMINAL,
                                7,
                                8,
                                10,
                                400,
                                200,
                                1,
                                -1,
                                -1,
                                true))
                .isTrue();
        final WorkingRangeSnapshot preSeamFwd = tracker.getCurrentSnapshot();
        assertThat(preSeamFwd.getVisibleFirst()).isEqualTo(7);
        assertThat(preSeamFwd.getVisibleLast()).isEqualTo(8);
        assertThat(preSeamFwd.getDisplayFirst()).isEqualTo(9);
        assertThat(preSeamFwd.getDisplayLast()).isEqualTo(9);
        assertThat(tracker.displayWrapFirst()).isEqualTo(0);
        assertThat(tracker.displayWrapLast()).isEqualTo(2);
        assertThat(preSeamFwd.getPreloadFirst()).isEqualTo(9);
        assertThat(preSeamFwd.getPreloadLast()).isEqualTo(9);
        assertThat(tracker.preloadWrapFirst()).isEqualTo(0);
        assertThat(tracker.preloadWrapLast()).isEqualTo(4);
        assertThat(preSeamFwd.getTrailingFirst()).isEqualTo(4);
        assertThat(preSeamFwd.getTrailingLast()).isEqualTo(6);
        assertThat(tracker.trailingWrapFirst()).isEqualTo(WorkingRangeSnapshot.EMPTY_POSITION);

        assertThat(tracker.contains(9, WorkingRangeTier.DISPLAY)).isTrue();
        assertThat(tracker.contains(0, WorkingRangeTier.DISPLAY)).isTrue();
        assertThat(tracker.contains(1, WorkingRangeTier.DISPLAY)).isTrue();
        assertThat(tracker.contains(2, WorkingRangeTier.DISPLAY)).isTrue();
        assertThat(tracker.contains(3, WorkingRangeTier.DISPLAY)).isFalse();
        assertThat(tracker.contains(7, WorkingRangeTier.DISPLAY)).isFalse();
        assertThat(tracker.contains(8, WorkingRangeTier.DISPLAY)).isFalse();

        assertThat(listener.mEnters)
                .containsExactlyInAnyOrder(
                        "PRELOAD:9",
                        "PRELOAD:0",
                        "PRELOAD:1",
                        "PRELOAD:2",
                        "PRELOAD:3",
                        "PRELOAD:4",
                        "DISPLAY:9",
                        "DISPLAY:0",
                        "DISPLAY:1",
                        "DISPLAY:2",
                        "TRAILING:4",
                        "TRAILING:5",
                        "TRAILING:6");

        // Initial delivery to a newly attached subscriber includes wrapped continuation items too.
        final RecordingRangeListener lateListener = new RecordingRangeListener();
        final WorkingRangeSubscription lateSub = tracker.subscribe(lateListener);
        tracker.deliverInitialSnapshot(lateSub, host);
        assertThat(lateListener.mEnters)
                .contains("DISPLAY:9", "DISPLAY:0", "DISPLAY:1", "DISPLAY:2", "PRELOAD:4");
        lateSub.close();

        // Stepping forward by 1 to [8, 9] of 10 shifts DISPLAY to [0..3] and PRELOAD to [0..5].
        // Items 0..2 (DISPLAY) and 0..4 (PRELOAD) must remain active with ZERO exit/enter churn.
        listener.clear();
        assertThat(
                        tracker.update(
                                host,
                                ThermalGovernor.Tier.NOMINAL,
                                8,
                                9,
                                10,
                                400,
                                200,
                                1,
                                -1,
                                -1,
                                true))
                .isTrue();
        assertThat(tracker.displayFirst()).isEqualTo(0);
        assertThat(tracker.displayLast()).isEqualTo(3);
        assertThat(tracker.displayWrapFirst()).isEqualTo(WorkingRangeSnapshot.EMPTY_POSITION);
        assertThat(tracker.preloadFirst()).isEqualTo(0);
        assertThat(tracker.preloadLast()).isEqualTo(5);
        assertThat(tracker.preloadWrapFirst()).isEqualTo(WorkingRangeSnapshot.EMPTY_POSITION);
        assertThat(listener.mExits).containsExactly("PRELOAD:9", "DISPLAY:9", "TRAILING:4");
        assertThat(listener.mEnters).containsExactly("PRELOAD:5", "DISPLAY:3", "TRAILING:7");

        // Thermal downgrade where ONLY wrapped segments shrink while primary bounds stay identical
        // (trailing already <= 0.4 screen): must still return true and emit wrap-segment exits.
        final WorkingRangeSpec tightTrailingSpec =
                new WorkingRangeSpec.Builder()
                        .displayLeadingScreens(2.0f)
                        .preloadLeadingScreens(3.0f)
                        .trailingScreens(0.4f)
                        .build();
        tracker.setSpec(tightTrailingSpec);
        tracker.update(host, ThermalGovernor.Tier.NOMINAL, 7, 8, 10, 400, 200, 1, -1, -1, true);
        final WorkingRangeSnapshot beforeModerate = tracker.getCurrentSnapshot();
        listener.clear();
        assertThat(
                        tracker.update(
                                host,
                                ThermalGovernor.Tier.MODERATE,
                                7,
                                8,
                                10,
                                400,
                                200,
                                1,
                                -1,
                                -1,
                                true))
                .isTrue();
        assertThat(tracker.getCurrentSnapshot()).isSameAs(beforeModerate);
        assertThat(tracker.displayFirst()).isEqualTo(9);
        assertThat(tracker.displayLast()).isEqualTo(9);
        assertThat(tracker.displayWrapFirst()).isEqualTo(WorkingRangeSnapshot.EMPTY_POSITION);
        assertThat(tracker.preloadFirst()).isEqualTo(9);
        assertThat(tracker.preloadLast()).isEqualTo(9);
        assertThat(tracker.preloadWrapFirst()).isEqualTo(0);
        assertThat(tracker.preloadWrapLast()).isEqualTo(0);
        assertThat(listener.mExits)
                .containsExactlyInAnyOrder(
                        "PRELOAD:1",
                        "PRELOAD:2",
                        "PRELOAD:3",
                        "PRELOAD:4",
                        "DISPLAY:0",
                        "DISPLAY:1",
                        "DISPLAY:2");
        tracker.setSpec(spec);

        // Pre-seam reverse window [1, 2] of 10 (dir = -1):
        // Leading reverse DISPLAY (4 items) = [0..0] + wrap [7..9]
        // Leading reverse PRELOAD (6 items) = [0..0] + wrap [5..9]
        // Trailing reverse (3 items)        = [3..5] + wrap EMPTY
        tracker.clear(host);
        listener.clear();
        assertThat(
                        tracker.update(
                                host,
                                ThermalGovernor.Tier.NOMINAL,
                                1,
                                2,
                                10,
                                400,
                                200,
                                -1,
                                -1,
                                -1,
                                true))
                .isTrue();
        assertThat(tracker.displayFirst()).isEqualTo(0);
        assertThat(tracker.displayLast()).isEqualTo(0);
        assertThat(tracker.displayWrapFirst()).isEqualTo(7);
        assertThat(tracker.displayWrapLast()).isEqualTo(9);
        assertThat(tracker.preloadFirst()).isEqualTo(0);
        assertThat(tracker.preloadLast()).isEqualTo(0);
        assertThat(tracker.preloadWrapFirst()).isEqualTo(5);
        assertThat(tracker.preloadWrapLast()).isEqualTo(9);
        assertThat(tracker.trailingFirst()).isEqualTo(3);
        assertThat(tracker.trailingLast()).isEqualTo(5);
        assertThat(tracker.trailingWrapFirst()).isEqualTo(WorkingRangeSnapshot.EMPTY_POSITION);
        assertThat(listener.mEnters)
                .contains("DISPLAY:0", "DISPLAY:7", "DISPLAY:8", "DISPLAY:9", "PRELOAD:5");

        // Pre-seam trailing wrap in both directions:
        // Forward at [1, 2]: trailing (3 items) wraps backward -> [0..0] + wrap [8..9].
        tracker.update(host, ThermalGovernor.Tier.NOMINAL, 1, 2, 10, 400, 200, 1, -1, -1, true);
        assertThat(tracker.trailingFirst()).isEqualTo(0);
        assertThat(tracker.trailingLast()).isEqualTo(0);
        assertThat(tracker.trailingWrapFirst()).isEqualTo(8);
        assertThat(tracker.trailingWrapLast()).isEqualTo(9);

        // Reverse at [7, 8]: trailing (3 items) wraps forward -> [9..9] + wrap [0..1].
        tracker.update(host, ThermalGovernor.Tier.NOMINAL, 7, 8, 10, 400, 200, -1, -1, -1, true);
        assertThat(tracker.trailingFirst()).isEqualTo(9);
        assertThat(tracker.trailingLast()).isEqualTo(9);
        assertThat(tracker.trailingWrapFirst()).isEqualTo(0);
        assertThat(tracker.trailingWrapLast()).isEqualTo(1);

        // Clearing emits exits for wrapped segments and resets all wrap bounds to EMPTY.
        listener.clear();
        assertThat(tracker.clear(host)).isTrue();
        assertThat(listener.mExits).contains("TRAILING:9", "TRAILING:0", "TRAILING:1");
        assertThat(tracker.trailingWrapFirst()).isEqualTo(WorkingRangeSnapshot.EMPTY_POSITION);
        assertThat(tracker.trailingWrapLast()).isEqualTo(WorkingRangeSnapshot.EMPTY_POSITION);
        sub.close();
    }

    @Test
    public void workingRangeTracker_circularWrappedVisibleAndLandingZones_preserveBothSegments() {
        final Context context = ApplicationProvider.getApplicationContext();
        final View host = new View(context);
        final WorkingRangeTracker tracker = new WorkingRangeTracker();

        // Circular straddling visible [8, 1] and straddling landing [8, 1] of 10:
        assertThat(
                        tracker.update(
                                host,
                                ThermalGovernor.Tier.NOMINAL,
                                8,
                                1,
                                10,
                                400,
                                200,
                                1,
                                8,
                                1,
                                true))
                .isTrue();
        final WorkingRangeSnapshot snapshot = tracker.getCurrentSnapshot();
        assertThat(snapshot.getVisibleFirst()).isEqualTo(8);
        assertThat(snapshot.getVisibleLast()).isEqualTo(9);
        assertThat(tracker.visibleWrapFirst()).isEqualTo(0);
        assertThat(tracker.visibleWrapLast()).isEqualTo(1);
        assertThat(tracker.containsVisible(8)).isTrue();
        assertThat(tracker.containsVisible(9)).isTrue();
        assertThat(tracker.containsVisible(0)).isTrue();
        assertThat(tracker.containsVisible(1)).isTrue();
        assertThat(tracker.containsVisible(2)).isFalse();
        assertThat(tracker.containsVisible(7)).isFalse();

        assertThat(snapshot.getLandingFirst()).isEqualTo(8);
        assertThat(snapshot.getLandingLast()).isEqualTo(9);
        assertThat(tracker.landingWrapFirst()).isEqualTo(0);
        assertThat(tracker.landingWrapLast()).isEqualTo(1);
        assertThat(tracker.containsLanding(8)).isTrue();
        assertThat(tracker.containsLanding(9)).isTrue();
        assertThat(tracker.containsLanding(0)).isTrue();
        assertThat(tracker.containsLanding(1)).isTrue();
        assertThat(tracker.containsLanding(2)).isFalse();

        // SEVERE thermal clears both primary and wrapped landing segments.
        tracker.update(host, ThermalGovernor.Tier.SEVERE, 8, 1, 10, 400, 200, 1, 8, 1, true);
        assertThat(tracker.landingFirst()).isEqualTo(WorkingRangeSnapshot.EMPTY_POSITION);
        assertThat(tracker.landingWrapFirst()).isEqualTo(WorkingRangeSnapshot.EMPTY_POSITION);

        // Non-circular inverted landing zone still normalizes to EMPTY.
        tracker.update(host, ThermalGovernor.Tier.NOMINAL, 2, 4, 10, 400, 200, 1, 8, 1, false);
        assertThat(tracker.getCurrentSnapshot().getLandingFirst())
                .isEqualTo(WorkingRangeSnapshot.EMPTY_POSITION);
        assertThat(tracker.landingWrapFirst()).isEqualTo(WorkingRangeSnapshot.EMPTY_POSITION);
    }

    // -------------------------------------------------------------------------
    // P0-18: TileExposureSubscription & MediaForecastSubscription hardening
    // -------------------------------------------------------------------------

    @Test
    public void tileExposure_mixedStableAndPositionalRows_neverCollideOnMatchingKeyValues() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().visible().get();
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);

        final FrameLayout host = new FrameLayout(activity);
        final View stableRow = new View(activity);
        final View positionalRow = new View(activity);
        host.addView(stableRow, new FrameLayout.LayoutParams(100, 50));
        host.addView(positionalRow, new FrameLayout.LayoutParams(100, 50));
        root.addView(host, new FrameLayout.LayoutParams(100, 100));
        shadowOf(Looper.getMainLooper()).idle();
        host.layout(0, 0, 100, 100);
        stableRow.layout(0, 0, 100, 50);
        positionalRow.layout(0, 50, 100, 100);
        makeWindowVisible(host);

        // Position 0 carries stable ID 1L; position 1 is positional (stableId == null).
        // Previously both hashed to key 1L in a single LongSparseArray.
        final CompositeExposureSource source =
                new CompositeExposureSource(stableRow, 0, 1L, positionalRow, 1, null);
        final RecordingExposureListener listener = new RecordingExposureListener();
        final TileExposureSubscription sub =
                TileExposureSubscription.observe(host, source, 0.5, 0, listener);
        try {
            host.getViewTreeObserver().dispatchOnPreDraw();
            shadowOf(Looper.getMainLooper()).idle();

            assertThat(listener.mEntered).hasSize(2);
            assertThat(listener.mEntered)
                    .extracting(TileExposure::getPosition)
                    .containsExactlyInAnyOrder(0, 1);
            assertThat(listener.mEntered)
                    .extracting(TileExposure::getStableId)
                    .containsExactlyInAnyOrder(1L, null);
            assertThat(listener.mExited).isEmpty();

            // Revision bump invalidates ONLY the positional visit, never the colliding stable ID.
            listener.clear();
            source.mRevision++;
            host.getViewTreeObserver().dispatchOnPreDraw();
            shadowOf(Looper.getMainLooper()).idle();

            assertThat(listener.mExited).hasSize(1);
            assertThat(listener.mExited.get(0).getPosition()).isEqualTo(1);
            assertThat(listener.mExited.get(0).getStableId()).isNull();
            assertThat(listener.mEntered).hasSize(1);
            assertThat(listener.mEntered.get(0).getPosition()).isEqualTo(1);
            assertThat(listener.mEntered.get(0).getStableId()).isNull();

            // Moving positional row offscreen exits ONLY positional row; stable row stays entered.
            listener.clear();
            positionalRow.layout(0, 200, 100, 250);
            host.getViewTreeObserver().dispatchOnPreDraw();
            shadowOf(Looper.getMainLooper()).idle();

            assertThat(listener.mExited).hasSize(1);
            assertThat(listener.mExited.get(0).getPosition()).isEqualTo(1);
            assertThat(listener.mExited.get(0).getStableId()).isNull();
        } finally {
            sub.close();
        }
    }

    @Test
    public void tileExposure_deadFloatingViewTreeObserver_removesListenersOnDetachAndClose() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().visible().get();
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        shadowOf(Looper.getMainLooper()).idle();

        // Create a live floating ViewTreeObserver on a detached view, hand it to host on attach,
        // then attach the detached view so Android merges and kills the floating observer.
        final View floating1 = new View(activity);
        final ViewTreeObserver deadVto1 = floating1.getViewTreeObserver();
        assertThat(deadVto1.isAlive()).isTrue();

        final SwappingObserverHost host = new SwappingObserverHost(activity, deadVto1);
        root.addView(host, new FrameLayout.LayoutParams(100, 100));
        shadowOf(Looper.getMainLooper()).idle();
        makeWindowVisible(host);

        final CountingExposureSource source = new CountingExposureSource();
        final RecordingExposureListener listener = new RecordingExposureListener();
        final TileExposureSubscription sub =
                TileExposureSubscription.observe(host, source, 0.5, 0, listener);
        shadowOf(Looper.getMainLooper()).idle();

        // Merge floating1's observer into the live window observer -> deadVto1 becomes !isAlive().
        host.mOverrideObserver = null;
        root.addView(floating1);
        assertThat(deadVto1.isAlive()).isFalse();
        assertThat(host.getViewTreeObserver().isAlive()).isTrue();

        // Detach and re-attach host: if detach() failed to fall back to host.getViewTreeObserver(),
        // mWatch would be registered twice on the live observer.
        root.removeView(host);
        root.addView(host, new FrameLayout.LayoutParams(100, 100));
        shadowOf(Looper.getMainLooper()).idle();
        makeWindowVisible(host);

        source.mAdapterCalls = 0;
        root.getViewTreeObserver().dispatchOnPreDraw();
        assertThat(source.mAdapterCalls).isEqualTo(1);

        source.mAdapterCalls = 0;
        root.getViewTreeObserver().dispatchOnGlobalLayout();
        assertThat(source.mAdapterCalls).isEqualTo(1);
        sub.close();

        // Also verify close() itself falls back to host.getViewTreeObserver() when mTree died.
        final View floating2 = new View(activity);
        final ViewTreeObserver deadVto2 = floating2.getViewTreeObserver();
        host.mOverrideObserver = deadVto2;
        final TileExposureSubscription closeSub =
                TileExposureSubscription.observe(host, source, 0.5, 0, listener);
        shadowOf(Looper.getMainLooper()).idle();
        host.mOverrideObserver = null;
        root.addView(floating2);
        assertThat(deadVto2.isAlive()).isFalse();

        host.mObserverLookups = 0;
        closeSub.close();
        assertThat(host.mObserverLookups).isGreaterThanOrEqualTo(1);
    }

    @Test
    public void mediaForecast_deadFloatingViewTreeObserver_removesListenerOnDetachAndClose() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().visible().get();
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        shadowOf(Looper.getMainLooper()).idle();

        // Case 1: close() when mTree died after floating observer merge.
        final View floatingClose = new View(activity);
        final ViewTreeObserver deadForClose = floatingClose.getViewTreeObserver();
        final SwappingObserverHost hostClose = new SwappingObserverHost(activity, deadForClose);
        root.addView(hostClose, new FrameLayout.LayoutParams(100, 100));
        shadowOf(Looper.getMainLooper()).idle();

        final StubForecastSource sourceClose = new StubForecastSource();
        final StubMediaListener listenerClose = new StubMediaListener();
        final MediaForecastSubscription closeSub =
                MediaForecastSubscription.observe(hostClose, sourceClose, listenerClose);
        shadowOf(Looper.getMainLooper()).idle();

        hostClose.mOverrideObserver = null;
        root.addView(floatingClose);
        assertThat(deadForClose.isAlive()).isFalse();

        closeSub.close();
        final long revisionAfterClose = ReflectionHelpers.getField(closeSub, "mRevision");
        root.getViewTreeObserver().dispatchOnGlobalLayout();
        final long revisionAfterLayout = ReflectionHelpers.getField(closeSub, "mRevision");
        assertThat(revisionAfterLayout).isEqualTo(revisionAfterClose);

        // Case 2: detach() + re-attach when mTree died after floating observer merge.
        final View floatingDetach = new View(activity);
        final ViewTreeObserver deadForDetach = floatingDetach.getViewTreeObserver();
        final SwappingObserverHost hostDetach = new SwappingObserverHost(activity, deadForDetach);
        root.addView(hostDetach, new FrameLayout.LayoutParams(100, 100));
        shadowOf(Looper.getMainLooper()).idle();

        final StubForecastSource sourceDetach = new StubForecastSource();
        final StubMediaListener listenerDetach = new StubMediaListener();
        final MediaForecastSubscription detachSub =
                MediaForecastSubscription.observe(hostDetach, sourceDetach, listenerDetach);
        shadowOf(Looper.getMainLooper()).idle();

        hostDetach.mOverrideObserver = null;
        root.addView(floatingDetach);
        assertThat(deadForDetach.isAlive()).isFalse();

        root.removeView(hostDetach);
        root.addView(hostDetach, new FrameLayout.LayoutParams(100, 100));
        shadowOf(Looper.getMainLooper()).idle();

        final long beforeLayout = ReflectionHelpers.getField(detachSub, "mRevision");
        root.getViewTreeObserver().dispatchOnGlobalLayout();
        final long afterLayout = ReflectionHelpers.getField(detachSub, "mRevision");
        // Must increment by exactly 1 (would increment by 2 if detach() leaked the old listener).
        assertThat(afterLayout - beforeLayout).isEqualTo(1L);
        detachSub.close();
    }

    // -------------------------------------------------------------------------
    // P0-19: IncrementalAdapter lock-holding symmetry
    // -------------------------------------------------------------------------

    @Test
    public void incrementalAdapter_dispatchFullAndUpdate_neverHoldObserverLockDuringCallbacks()
            throws Exception {
        final SimpleIncrementalAdapter adapter = new SimpleIncrementalAdapter(10);
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final AtomicInteger changedCalls = new AtomicInteger();
        final AtomicInteger invalidatedCalls = new AtomicInteger();
        final AtomicInteger updateCalls = new AtomicInteger();

        final ItemUpdateObserver observer =
                new ItemUpdateObserver() {
                    @Override
                    public void onChanged() {
                        changedCalls.incrementAndGet();
                        assertCrossThreadRegistrationDoesNotDeadlock(adapter, failure);
                    }

                    @Override
                    public void onInvalidated() {
                        invalidatedCalls.incrementAndGet();
                        assertCrossThreadRegistrationDoesNotDeadlock(adapter, failure);
                    }

                    @Override
                    void onItemsUpdated(final AdapterUpdate update) {
                        updateCalls.incrementAndGet();
                        assertCrossThreadRegistrationDoesNotDeadlock(adapter, failure);
                    }
                };
        adapter.registerDataSetObserver(observer);

        adapter.notifyDataSetChanged();
        adapter.notifyDataSetInvalidated();
        adapter.notifyItemRangeChanged(0, 2, "payload");

        assertThat(failure.get()).isNull();
        assertThat(changedCalls.get()).isEqualTo(1);
        assertThat(invalidatedCalls.get()).isEqualTo(1);
        assertThat(updateCalls.get()).isEqualTo(1);
    }

    @Test
    public void incrementalAdapter_concurrentUpdateAndRegistration_isSafeAndSkipsUnregistered()
            throws Exception {
        final SimpleIncrementalAdapter adapter = new SimpleIncrementalAdapter(10);
        // Verify reentrant unregistration skips removed observers within the same dispatch.
        final AtomicInteger firstCalls = new AtomicInteger();
        final AtomicInteger secondCalls = new AtomicInteger();
        final DataSetObserver first =
                new DataSetObserver() {
                    @Override
                    public void onChanged() {
                        firstCalls.incrementAndGet();
                    }
                };
        final DataSetObserver second =
                new DataSetObserver() {
                    @Override
                    public void onChanged() {
                        secondCalls.incrementAndGet();
                        adapter.unregisterDataSetObserver(first);
                    }
                };
        adapter.registerDataSetObserver(first);
        adapter.registerDataSetObserver(second);
        adapter.notifyItemRangeChanged(0, 1, null);
        assertThat(secondCalls.get()).isEqualTo(1);
        assertThat(firstCalls.get()).isZero();
        adapter.unregisterDataSetObserver(second);

        // Concurrent registration/unregistration while dispatchUpdate runs in a tight loop.
        final AtomicBoolean stop = new AtomicBoolean(false);
        final AtomicReference<Throwable> error = new AtomicReference<>();
        final CountDownLatch started = new CountDownLatch(1);
        final Thread mutator =
                new Thread(() -> {
                    started.countDown();
                    final DataSetObserver transientObserver = new DataSetObserver() {};
                    try {
                        while (!stop.get()) {
                            adapter.registerDataSetObserver(transientObserver);
                            adapter.unregisterDataSetObserver(transientObserver);
                        }
                    } catch (final Throwable t) {
                        error.compareAndSet(null, t);
                    }
                });
        mutator.start();
        try {
            assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
            for (int i = 0; i < 400; i++) {
                adapter.notifyItemRangeChanged(0, 2, "p");
                adapter.notifyDataSetChanged();
            }
        } finally {
            stop.set(true);
            mutator.join(TimeUnit.SECONDS.toMillis(5));
        }
        assertThat(mutator.isAlive()).isFalse();
        assertThat(error.get()).isNull();
    }

    private static void assertCrossThreadRegistrationDoesNotDeadlock(
            final IncrementalAdapter adapter, final AtomicReference<Throwable> failure) {
        final CountDownLatch done = new CountDownLatch(1);
        final Thread worker =
                new Thread(() -> {
                    final DataSetObserver probe = new DataSetObserver() {};
                    try {
                        adapter.registerDataSetObserver(probe);
                        adapter.unregisterDataSetObserver(probe);
                    } catch (final Throwable t) {
                        failure.compareAndSet(null, t);
                    } finally {
                        done.countDown();
                    }
                });
        worker.start();
        try {
            if (!done.await(5, TimeUnit.SECONDS)) {
                worker.interrupt();
                failure.compareAndSet(
                        null,
                        new AssertionError(
                                "Observer lock was held during callback, causing deadlock"));
            }
            worker.join(TimeUnit.SECONDS.toMillis(2));
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            failure.compareAndSet(null, interrupted);
        }
    }

    // -------------------------------------------------------------------------
    // P1-17: ShelfStateStore bounded LRU capacity & 10,000-shelf Parcel budget
    // -------------------------------------------------------------------------

    @Test
    public void shelfStateStore_capacityValidationLruEvictionAndFocusPreservation() {
        assertThat(new ShelfStateStore().getMaxSavedEntries())
                .isEqualTo(ShelfStateStore.DEFAULT_MAX_SAVED_ENTRIES);
        assertThat(new ShelfStateStore(1).getMaxSavedEntries()).isEqualTo(1);
        assertThatThrownBy(() -> new ShelfStateStore(0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ShelfStateStore(-10))
                .isInstanceOf(IllegalArgumentException.class);

        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout screen = new FrameLayout(activity);
        activity.setContentView(screen);

        final ShelfCards cards = new ShelfCards(20);
        final ShelfStateStore store = new ShelfStateStore(3);
        final ListView<ShelfCards> holder = inflateShelf(screen);
        screen.addView(holder, new FrameLayout.LayoutParams(SHELF_SIZE, SHELF_SIZE));

        // Visit keys 1, 2, 3 with distinct scroll positions.
        bindAndScrollShelf(store, holder, cards, 1L, 4, 11);
        bindAndScrollShelf(store, holder, cards, 2L, 6, 17);
        bindAndScrollShelf(store, holder, cards, 3L, 8, 23);

        // Revisit key 2 so key 2 becomes MRU (LRU order: 1, 3, 2).
        store.bind(2L, holder, cards);
        layoutShelf(holder);
        assertThat(holder.getSelectedItemPosition()).isEqualTo(6);

        // Visit key 4 -> evicts LRU key 1; remaining saved keys: {2, 3, 4}.
        bindAndScrollShelf(store, holder, cards, 4L, 10, 29);

        final Bundle saved = store.saveState();
        assertThat(saved.getLongArray("keys")).containsExactly(2L, 3L, 4L);

        // Restore into a fresh store with smaller capacity (2): keeps 2 most recent entries.
        final ShelfStateStore smaller = new ShelfStateStore(2);
        smaller.restoreState(saved);
        final Bundle trimmed = smaller.saveState();
        assertThat(trimmed.getLongArray("keys")).hasSize(2);

        // Restore into a fresh store and verify surviving keys 2 and 4 before binding evicted key
        // 1.
        final ShelfStateStore restored = new ShelfStateStore(3);
        restored.restoreState(saved);
        screen.removeView(holder);
        final ListView<ShelfCards> fresh = inflateShelf(screen);
        screen.addView(fresh, new FrameLayout.LayoutParams(SHELF_SIZE, SHELF_SIZE));
        restored.bind(2L, fresh, cards);
        layoutShelf(fresh);
        assertThat(fresh.getSelectedItemPosition()).isEqualTo(6);
        restored.bind(4L, fresh, cards);
        layoutShelf(fresh);
        assertThat(fresh.getSelectedItemPosition()).isEqualTo(10);
        restored.bind(1L, fresh, cards);
        layoutShelf(fresh);
        assertThat(fresh.getFirstVisiblePosition()).isZero();
        assertThat(fresh.getSelectedItemPosition()).isEqualTo(-1);

        // Two simultaneously attached shelves with maxSavedEntries=1 stay live without crashing
        // and saveState() still caps serialized entries to 1.
        final ShelfStateStore singleCap = new ShelfStateStore(1);
        final ListView<ShelfCards> liveA = inflateShelf(screen);
        final ListView<ShelfCards> liveB = inflateShelf(screen);
        screen.addView(liveA, new FrameLayout.LayoutParams(SHELF_SIZE, SHELF_SIZE));
        screen.addView(liveB, new FrameLayout.LayoutParams(SHELF_SIZE, SHELF_SIZE));
        bindAndScrollShelf(singleCap, liveA, cards, 100L, 4, 11);
        bindAndScrollShelf(singleCap, liveB, cards, 200L, 6, 17);
        assertThat(singleCap.saveState().getLongArray("keys")).hasSize(1);
    }

    @Test
    public void shelfStateStore_tenThousandShelves_boundsSavedEntriesAndParcelSize() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout screen = new FrameLayout(activity);
        activity.setContentView(screen);

        final ShelfCards cards = new ShelfCards(10);
        final ShelfStateStore store = new ShelfStateStore();
        final ListView<ShelfCards> holder = inflateShelf(screen);
        screen.addView(holder, new FrameLayout.LayoutParams(SHELF_SIZE, SHELF_SIZE));
        store.bind(0L, holder, cards);
        layoutShelf(holder);

        final int totalShelves = 10_000;
        for (int key = 1; key < totalShelves; key++) {
            store.bind(key, holder, cards);
        }

        final Bundle saved = store.saveState();
        final long[] keys = saved.getLongArray("keys");
        assertThat(keys).isNotNull();
        assertThat(keys).hasSize(ShelfStateStore.DEFAULT_MAX_SAVED_ENTRIES);
        final long expectedFirstKey = totalShelves - ShelfStateStore.DEFAULT_MAX_SAVED_ENTRIES;
        assertThat(keys[0]).isEqualTo(expectedFirstKey);
        assertThat(keys[keys.length - 1]).isEqualTo(totalShelves - 1L);

        // Verify Parcel footprint stays well under Android's 1 MB Binder transaction limit.
        final Parcel parcel = Parcel.obtain();
        final int parcelBytes;
        try {
            parcel.writeBundle(saved);
            parcelBytes = parcel.dataSize();
        } finally {
            parcel.recycle();
        }
        assertThat(parcelBytes).isLessThan(128 * 1024);

        // Verify the bounded Bundle is valid and round-trips cleanly.
        final ShelfStateStore restored = new ShelfStateStore();
        restored.restoreState(saved);
        assertThat(restored.saveState().getLongArray("keys")).containsExactly(keys);
    }

    private static ListView<ShelfCards> inflateShelf(final FrameLayout screen) {
        final View inflated = View.inflate(screen.getContext(), R.layout.surface_list_view, null);
        return inflated.findViewById(R.id.surface_list_view);
    }

    private static void layoutShelf(final View shelf) {
        final int exact = View.MeasureSpec.makeMeasureSpec(SHELF_SIZE, View.MeasureSpec.EXACTLY);
        shelf.measure(exact, exact);
        shelf.layout(0, 0, SHELF_SIZE, SHELF_SIZE);
    }

    private static void bindAndScrollShelf(
            final ShelfStateStore store,
            final ListView<ShelfCards> holder,
            final ShelfCards cards,
            final long key,
            final int position,
            final int travel) {
        store.bind(key, holder, cards);
        layoutShelf(holder);
        final AbstractAdapterView<?, ?> host = holder;
        host.onRestoreInstanceState(
                new LayoutManagerState<>(View.BaseSavedState.EMPTY_STATE, -travel, position - 1));
        layoutShelf(holder);
        holder.setSelection(position);
        layoutShelf(holder);
    }

    // -------------------------------------------------------------------------
    // P1-19: AsyncListAdapter generation rollback on RejectedExecutionException
    // -------------------------------------------------------------------------

    @Test
    public void asyncListAdapter_rejectedSubmission_rollsBackGenerationSoInFlightPublishCommits() {
        final ManualExecutor worker = new ManualExecutor();
        final SimpleAsyncAdapter adapter = new SimpleAsyncAdapter(worker);
        final AtomicInteger updates = new AtomicInteger();
        adapter.registerDataSetObserver(
                new ItemUpdateObserver() {
                    @Override
                    void onItemsUpdated(final AdapterUpdate update) {
                        updates.incrementAndGet();
                    }
                });

        // 1. Submit first valid list and finish worker diff (Publish(gen=1) is queued on main).
        adapter.submitList(Arrays.asList("apple", "banana"));
        worker.runNext();
        assertThat(adapter.getCount()).isZero();

        // 2. Worker rejects the next submission BEFORE Publish(gen=1) runs on main.
        worker.mReject = true;
        assertThatExceptionOfType(RejectedExecutionException.class)
                .isThrownBy(() -> adapter.submitList(Collections.singletonList("cherry")));

        // 3. Drain main Looper: because generation rolled back to 1, Publish(gen=1) MUST commit!
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(adapter.getCount()).isEqualTo(2);
        assertThat(adapter.getItem(0)).isEqualTo("apple");
        assertThat(adapter.getItem(1)).isEqualTo("banana");
        assertThat(adapter.positionForStableId('a')).isZero();
        assertThat(adapter.positionForStableId('b')).isOne();
        assertThat(updates.get()).isEqualTo(1);

        // 4. Subsequent accepted submission still advances generation and commits cleanly.
        worker.mReject = false;
        adapter.submitList(Collections.singletonList("date"));
        worker.runNext();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(adapter.getCount()).isOne();
        assertThat(adapter.getItem(0)).isEqualTo("date");
        assertThat(updates.get()).isEqualTo(2);
    }

    // -------------------------------------------------------------------------
    // P1-11: ItemPreparations worker stall recovery on RuntimeException / Error
    // -------------------------------------------------------------------------

    @Test
    public void itemPreparations_executorThrowsRuntimeExceptionOrError_neverStallsWorker()
            throws Exception {
        final FrameLayout host = new FrameLayout(ApplicationProvider.getApplicationContext());
        final FaultyPrepAdapter adapter = new FaultyPrepAdapter();
        final ItemPreparations<Integer, String> preparations = new ItemPreparations<>(adapter);

        // Non-RejectedExecutionException RuntimeException from executor.execute(worker).
        adapter.mExecuteFailure = new IllegalStateException("executor broken");
        assertThatThrownBy(() -> preparations.readyForView(0, 100, 40))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("executor broken");

        // Worker must NOT be stalled: subsequent readyForView schedules and completes cleanly.
        adapter.mExecuteFailure = null;
        assertThat(preparations.readyForView(1, 100, 40)).isFalse();
        assertThat(adapter.mQueuedWorkers).hasSize(1);
        adapter.runNextWorkerOnBackgroundThread();
        final View bound1 = preparations.bindIfReady(1, 100, 40, null, host);
        assertThat(bound1).isNotNull();
        assertThat(bound1.getTag()).isEqualTo("prepared-1");

        // Error from executor.execute(worker).
        adapter.mExecuteFailure = new AssertionError("executor OOM");
        assertThatThrownBy(() -> preparations.readyForView(2, 100, 40))
                .isInstanceOf(AssertionError.class)
                .hasMessage("executor OOM");

        adapter.mExecuteFailure = null;
        assertThat(preparations.readyForView(3, 100, 40)).isFalse();
        assertThat(adapter.mQueuedWorkers).hasSize(1);
        adapter.runNextWorkerOnBackgroundThread();
        final View bound3 = preparations.bindIfReady(3, 100, 40, null, host);
        assertThat(bound3).isNotNull();
        assertThat(bound3.getTag()).isEqualTo("prepared-3");
    }

    @Test
    public void itemPreparations_prepareThrowsError_clearsScheduledAndAllowsRecovery()
            throws Exception {
        final FrameLayout host = new FrameLayout(ApplicationProvider.getApplicationContext());
        final FaultyPrepAdapter adapter = new FaultyPrepAdapter();
        final ItemPreparations<Integer, String> preparations = new ItemPreparations<>(adapter);

        // Queue position 0 (will throw Error) AND position 1 (unstarted sibling on same worker).
        adapter.mPrepareErrorAtKey = 0;
        assertThat(preparations.readyForView(0, 100, 40)).isFalse();
        assertThat(preparations.readyForView(1, 100, 40)).isFalse();
        assertThat(adapter.mQueuedWorkers).hasSize(1);

        final Throwable thrown = adapter.runNextWorkerCapturingThrowable();
        assertThat(thrown).isInstanceOf(AssertionError.class).hasMessage("decode error");
        assertThat(preparations.bindIfReady(0, 100, 40, null, host)).isNull();

        // Rescheduling the previously queued position 1 must work without stalling.
        adapter.mPrepareErrorAtKey = -1;
        assertThat(preparations.readyForView(1, 100, 40)).isFalse();
        assertThat(adapter.mQueuedWorkers).hasSize(1);
        adapter.runNextWorkerOnBackgroundThread();
        final View bound1 = preparations.bindIfReady(1, 100, 40, null, host);
        assertThat(bound1).isNotNull();
        assertThat(bound1.getTag()).isEqualTo("prepared-1");

        // Fresh position 2 also schedules and completes normally.
        assertThat(preparations.readyForView(2, 100, 40)).isFalse();
        assertThat(adapter.mQueuedWorkers).hasSize(1);
        adapter.runNextWorkerOnBackgroundThread();
        final View bound2 = preparations.bindIfReady(2, 100, 40, null, host);
        assertThat(bound2).isNotNull();
        assertThat(bound2.getTag()).isEqualTo("prepared-2");
    }

    // -------------------------------------------------------------------------
    // P1-12: AdjacentPrefetch.afterVsync() null display guard
    // -------------------------------------------------------------------------

    @Test
    public void
            adjacentPrefetch_nullDisplayWithPreferredDeadline_prefetchesWithoutQueryingDisplay() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().visible().get();
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);

        final NullDisplayListView view = new NullDisplayListView(activity);
        view.setAdapter(new FixedExtentAdapter(20, PREFETCH_VIEWPORT, PREFETCH_CELL));
        root.addView(view, PREFETCH_VIEWPORT, PREFETCH_VIEWPORT);
        shadowOf(Looper.getMainLooper()).idle();

        view.mGetDisplayCalls = 0;
        view.mRecycler.mPrefetchCalls = 0;

        final long frameTime = 100_000_000L;
        final long preferredDeadline = frameTime + 16_000_000L;
        view.mPrefetch.scheduleWithDeadline(-PREFETCH_VIEWPORT, frameTime, preferredDeadline);
        assertThat(view.mPrefetch.isScheduled()).isTrue();
        assertThat(view.mGetDisplayCalls).isEqualTo(1);

        shadowOf(Looper.getMainLooper()).idle();
        assertThat(view.mRecycler.mPrefetchCalls).isEqualTo(1);
        assertThat(view.mRecycler.mLastDeadline)
                .isEqualTo(preferredDeadline - AdjacentPrefetch.RENDER_MARGIN_NANOS);
    }

    @Test
    public void adjacentPrefetch_nullDisplayWithoutPreferredDeadline_abortsGracefully() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().visible().get();
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);

        final NullDisplayListView view = new NullDisplayListView(activity);
        view.setAdapter(new FixedExtentAdapter(20, PREFETCH_VIEWPORT, PREFETCH_CELL));
        root.addView(view, PREFETCH_VIEWPORT, PREFETCH_VIEWPORT);
        shadowOf(Looper.getMainLooper()).idle();

        view.mGetDisplayCalls = 0;
        view.mRecycler.mPrefetchCalls = 0;

        // No preferred deadline (0L) -> falls back to getDisplay() -> null -> cleanly aborts.
        view.mPrefetch.scheduleWithDeadline(-PREFETCH_VIEWPORT, 100_000_000L, 0L);
        assertThat(view.mGetDisplayCalls).isEqualTo(1);
        assertThat(view.mPrefetch.isScheduled()).isFalse();

        shadowOf(Looper.getMainLooper()).idle();
        assertThat(view.mRecycler.mPrefetchCalls).isZero();
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static void makeWindowVisible(final View view) {
        final Object attachment = ReflectionHelpers.getField(view, "mAttachInfo");
        if (attachment != null) {
            ReflectionHelpers.setField(attachment, "mWindowVisibility", View.VISIBLE);
        }
    }

    private static final class RecordingRangeListener implements OnWorkingRangeListener {
        private final List<String> mEnters = new ArrayList<>();
        private final List<String> mExits = new ArrayList<>();

        void clear() {
            mEnters.clear();
            mExits.clear();
        }

        @Override
        public void onWorkingRangeChanged(
                @NonNull final View view, @NonNull final WorkingRangeSnapshot snapshot) {}

        @Override
        public void onItemEnteredRange(final int position, @NonNull final WorkingRangeTier tier) {
            mEnters.add(tier.name() + ":" + position);
        }

        @Override
        public void onItemExitedRange(final int position, @NonNull final WorkingRangeTier tier) {
            mExits.add(tier.name() + ":" + position);
        }
    }

    private static final class CompositeExposureSource implements TileExposureSubscription.Source {
        private final Object mAdapter = new Object();
        private final View mFirst;
        private final int mFirstPos;
        private final Long mFirstId;
        private final View mSecond;
        private final int mSecondPos;
        private final Long mSecondId;
        private long mRevision = 1L;

        CompositeExposureSource(
                final View first,
                final int firstPos,
                final Long firstId,
                final View second,
                final int secondPos,
                final Long secondId) {
            mFirst = first;
            mFirstPos = firstPos;
            mFirstId = firstId;
            mSecond = second;
            mSecondPos = secondPos;
            mSecondId = secondId;
        }

        @Override
        public Object adapter() {
            return mAdapter;
        }

        @Override
        public long revision() {
            return mRevision;
        }

        @Override
        public boolean ready() {
            return true;
        }

        @Override
        public View pinned() {
            return null;
        }

        @Override
        public int position(final View child) {
            if (child == mFirst) return mFirstPos;
            if (child == mSecond) return mSecondPos;
            return -1;
        }

        @Override
        public Long stableId(final View child) {
            if (child == mFirst) return mFirstId;
            if (child == mSecond) return mSecondId;
            return null;
        }

        @Override
        public View content(final View child) {
            return child;
        }

        @Override
        public void release() {}
    }

    private static final class CountingExposureSource implements TileExposureSubscription.Source {
        private final Object mAdapter = new Object();
        private int mAdapterCalls;

        @Override
        public Object adapter() {
            mAdapterCalls++;
            return mAdapter;
        }

        @Override
        public long revision() {
            return 1L;
        }

        @Override
        public boolean ready() {
            return true;
        }

        @Override
        public View pinned() {
            return null;
        }

        @Override
        public int position(final View child) {
            return -1;
        }

        @Override
        public Long stableId(final View child) {
            return null;
        }

        @Override
        public View content(final View child) {
            return child;
        }

        @Override
        public void release() {}
    }

    private static final class RecordingExposureListener implements OnTileExposureListener {
        private final List<TileExposure> mEntered = new ArrayList<>();
        private final List<TileExposure> mExited = new ArrayList<>();

        void clear() {
            mEntered.clear();
            mExited.clear();
        }

        @Override
        public void onTileEntered(final TileExposure tile) {
            mEntered.add(tile);
        }

        @Override
        public void onTileExited(final TileExposure tile) {
            mExited.add(tile);
        }
    }

    private static final class SwappingObserverHost extends FrameLayout {
        private ViewTreeObserver mOverrideObserver;
        private int mObserverLookups;

        SwappingObserverHost(final Context context, final ViewTreeObserver initialObserver) {
            super(context);
            mOverrideObserver = initialObserver;
        }

        @Override
        public ViewTreeObserver getViewTreeObserver() {
            mObserverLookups++;
            if (mOverrideObserver != null) {
                return mOverrideObserver;
            }
            return super.getViewTreeObserver();
        }
    }

    private static final class StubForecastSource implements MediaForecastSubscription.Source {
        private final Object mAdapter = new Object();

        @Override
        public void start(final MediaForecastSubscription subscription) {}

        @Override
        public void stop() {}

        @Override
        public Object adapter() {
            return mAdapter;
        }

        @Override
        public boolean collect(final int physicalDirection, final MediaForecastSubscription sink) {
            return false;
        }
    }

    private static final class StubMediaListener implements OnUpcomingMediaListener {
        @Override
        public void onMediaRequested(final MediaTarget target) {}

        @Override
        public void onMediaCancelled(final MediaTarget target) {}
    }

    private static final class SimpleIncrementalAdapter extends IncrementalAdapter {
        private final int mCount;

        SimpleIncrementalAdapter(final int count) {
            mCount = count;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Integer getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View convert, final ViewGroup parent) {
            return convert == null ? new View(parent.getContext()) : convert;
        }
    }

    private static final class ShelfCards extends BaseAdapter {
        private final int mCount;

        ShelfCards(final int count) {
            mCount = count;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Long getItem(final int position) {
            return getItemId(position);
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
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final View row = recycled == null ? new View(parent.getContext()) : recycled;
            row.setLayoutParams(new ViewGroup.LayoutParams(SHELF_TILE, SHELF_TILE));
            row.setTag(getItemId(position));
            return row;
        }
    }

    private static final class ManualExecutor implements Executor {
        private final ArrayDeque<Runnable> mTasks = new ArrayDeque<>();
        private boolean mReject;

        @Override
        public void execute(final Runnable command) {
            if (mReject) {
                throw new RejectedExecutionException("saturated");
            }
            mTasks.addLast(command);
        }

        void runNext() {
            assertThat(mTasks).isNotEmpty();
            mTasks.removeFirst().run();
        }
    }

    private static final class SimpleAsyncAdapter extends AsyncListAdapter<String> {
        SimpleAsyncAdapter(final Executor worker) {
            super(worker);
        }

        @Override
        protected long getStableId(final String item) {
            return item.charAt(0);
        }

        @Override
        protected boolean areContentsTheSame(final String previous, final String next) {
            return previous.equals(next);
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            return convertView == null ? new View(parent.getContext()) : convertView;
        }
    }

    private static final class FaultyPrepAdapter extends BaseAdapter
            implements ItemContentAdapter<Integer, String>, Executor {
        private final ArrayDeque<Runnable> mQueuedWorkers = new ArrayDeque<>();
        private Throwable mExecuteFailure;
        private int mPrepareErrorAtKey = -1;

        @Override
        public int getCount() {
            return 10;
        }

        @Override
        public Integer getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View convert, final ViewGroup parent) {
            return convert == null ? new View(parent.getContext()) : convert;
        }

        @Override
        public Executor getItemPreparationExecutor() {
            return this;
        }

        @Override
        public void execute(final Runnable command) {
            if (mExecuteFailure instanceof RuntimeException) {
                throw (RuntimeException) mExecuteFailure;
            }
            if (mExecuteFailure instanceof Error) {
                throw (Error) mExecuteFailure;
            }
            mQueuedWorkers.addLast(command);
        }

        @Override
        public Integer getItemPreparationKey(
                final int position, final int width, final int height) {
            return position;
        }

        @Override
        public String prepareItemContent(final Integer key, final CancellationSignal cancellation) {
            if (key == mPrepareErrorAtKey) {
                throw new AssertionError("decode error");
            }
            return "prepared-" + key;
        }

        @Override
        public View bindPreparedItem(
                final int position,
                final View convert,
                final ViewGroup parent,
                final String content) {
            final View bound = convert == null ? new View(parent.getContext()) : convert;
            bound.setTag(content);
            return bound;
        }

        void runNextWorkerOnBackgroundThread() throws InterruptedException {
            final Throwable failure = runNextWorkerCapturingThrowable();
            assertThat(failure).isNull();
        }

        Throwable runNextWorkerCapturingThrowable() throws InterruptedException {
            assertThat(mQueuedWorkers).hasSize(1);
            final Runnable task = mQueuedWorkers.removeFirst();
            final AtomicReference<Throwable> caught = new AtomicReference<>();
            final Thread thread =
                    new Thread(() -> {
                        try {
                            task.run();
                        } catch (final Throwable t) {
                            caught.set(t);
                        }
                    });
            thread.start();
            thread.join(TimeUnit.SECONDS.toMillis(5));
            assertThat(thread.isAlive()).isFalse();
            return caught.get();
        }
    }

    private static final class NullDisplayListView extends ListView<Adapter> {
        private RecordingPrefetchRecycler mRecycler;
        private AdjacentPrefetch mPrefetch;
        private int mGetDisplayCalls;

        NullDisplayListView(final Context context) {
            super(context);
        }

        @Override
        public Display getDisplay() {
            mGetDisplayCalls++;
            return null;
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributes) {
            mRecycler = new RecordingPrefetchRecycler();
            final LayoutManagerAttributes layoutAttributes =
                    new LayoutManagerAttributes(
                            false,
                            false,
                            false,
                            0,
                            SnapPosition.onScreen,
                            false,
                            0,
                            false,
                            false,
                            true);
            final ListLayoutManager layout =
                    new ListLayoutManager(this, this, mRecycler, layoutAttributes);
            mPrefetch = AdjacentPrefetch.create(this, layout);
            return createAdapterViewInitializer(context, false, mRecycler, layout, true, null, 0);
        }
    }

    private static final class RecordingPrefetchRecycler extends AdapterViewManager {
        private int mPrefetchCalls;
        private long mLastDeadline;

        @Override
        long nanoTime() {
            return 0L;
        }

        @Override
        boolean prefetch(
                final ViewGroup parent,
                final int position,
                final int width,
                final int height,
                final long deadline) {
            mPrefetchCalls++;
            mLastDeadline = deadline;
            return true;
        }
    }

    private static final class FixedExtentAdapter extends BaseAdapter {
        private final int mCount;
        private final int mWidth;
        private final int mHeight;

        FixedExtentAdapter(final int count, final int width, final int height) {
            mCount = count;
            mWidth = width;
            mHeight = height;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Integer getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View convert, final ViewGroup parent) {
            if (convert != null) {
                return convert;
            }
            final View row = new View(parent.getContext());
            row.setLayoutParams(new ViewGroup.LayoutParams(mWidth, mHeight));
            return row;
        }
    }
}
