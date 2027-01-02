// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import android.content.Context;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.test.core.app.ApplicationProvider;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class WorkingRangeTrackerTest {

    @Test
    public void workingRangeSpec_defaultsValidationAndEquality() {
        final WorkingRangeSpec def = WorkingRangeSpec.DEFAULT;
        assertThat(def.getPreloadLeadingScreens()).isEqualTo(2.5f);
        assertThat(def.getDisplayLeadingScreens()).isEqualTo(1.0f);
        assertThat(def.getTrailingScreens()).isEqualTo(0.4f);
        assertThat(def.isDisplayListWarmupEnabled()).isFalse();
        assertThat(def.getMaxConcurrentPreparations()).isEqualTo(6);

        final WorkingRangeSpec custom =
                def.toBuilder()
                        .preloadLeadingScreens(4.0f)
                        .displayLeadingScreens(1.5f)
                        .trailingScreens(0.8f)
                        .displayListWarmupEnabled(true)
                        .maxConcurrentPreparations(12)
                        .build();
        final WorkingRangeSpec duplicate =
                new WorkingRangeSpec.Builder()
                        .preloadLeadingScreens(4.0f)
                        .displayLeadingScreens(1.5f)
                        .trailingScreens(0.8f)
                        .displayListWarmupEnabled(true)
                        .maxConcurrentPreparations(12)
                        .build();
        assertThat(custom).isEqualTo(duplicate);
        assertThat(custom.hashCode()).isEqualTo(duplicate.hashCode());
        assertThat(custom).isNotEqualTo(def);

        // Negative zero normalizes to positive zero.
        final WorkingRangeSpec negZero =
                new WorkingRangeSpec.Builder()
                        .preloadLeadingScreens(-0.0f)
                        .displayLeadingScreens(-0.0f)
                        .trailingScreens(-0.0f)
                        .build();
        final WorkingRangeSpec posZero =
                new WorkingRangeSpec.Builder()
                        .preloadLeadingScreens(0.0f)
                        .displayLeadingScreens(0.0f)
                        .trailingScreens(0.0f)
                        .build();
        assertThat(negZero).isEqualTo(posZero);
        assertThat(negZero.hashCode()).isEqualTo(posZero.hashCode());

        // Validation rejects negative, NaN, Infinity, and out-of-range values.
        assertThatThrownBy(() -> new WorkingRangeSpec.Builder().preloadLeadingScreens(-0.1f))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new WorkingRangeSpec.Builder().preloadLeadingScreens(8.1f))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new WorkingRangeSpec.Builder().preloadLeadingScreens(Float.NaN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() ->
                        new WorkingRangeSpec.Builder()
                                .preloadLeadingScreens(Float.POSITIVE_INFINITY))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> new WorkingRangeSpec.Builder().displayLeadingScreens(-0.01f))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new WorkingRangeSpec.Builder().displayLeadingScreens(4.01f))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> new WorkingRangeSpec.Builder().trailingScreens(-0.01f))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new WorkingRangeSpec.Builder().trailingScreens(2.01f))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> new WorkingRangeSpec.Builder().maxConcurrentPreparations(1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new WorkingRangeSpec.Builder().maxConcurrentPreparations(17))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void loweringThePreparationLimitKeepsCustomRangesAndWarmup() {
        final WorkingRangeSpec original =
                new WorkingRangeSpec.Builder()
                        .preloadLeadingScreens(3f)
                        .displayLeadingScreens(1.5f)
                        .trailingScreens(0.75f)
                        .displayListWarmupEnabled(true)
                        .maxConcurrentPreparations(8)
                        .build();
        final WorkingRangeSpec.Builder copy = original.toBuilder();

        assertThat(copy.build()).isEqualTo(original);
        final WorkingRangeSpec limited = copy.maxConcurrentPreparations(2).build();
        assertThat(limited.getPreloadLeadingScreens()).isEqualTo(3f);
        assertThat(limited.getDisplayLeadingScreens()).isEqualTo(1.5f);
        assertThat(limited.getTrailingScreens()).isEqualTo(0.75f);
        assertThat(limited.isDisplayListWarmupEnabled()).isTrue();
        assertThat(limited.getMaxConcurrentPreparations()).isEqualTo(2);
        assertThat(original.getMaxConcurrentPreparations()).isEqualTo(8);
    }

    @Test
    public void workingRangeSnapshot_immutabilityEmptyMatchesAndContains() {
        assertThat(WorkingRangeSnapshot.EMPTY.isEmpty()).isTrue();
        assertThat(WorkingRangeSnapshot.EMPTY.getVisibleFirst()).isEqualTo(-1);
        assertThat(WorkingRangeSnapshot.EMPTY.getScrollDirection()).isZero();
        assertThat(WorkingRangeSnapshot.EMPTY.contains(0, WorkingRangeTier.DISPLAY)).isFalse();

        final WorkingRangeSnapshot snapshot =
                new WorkingRangeSnapshot(10, 14, 15, 19, 15, 27, 8, 9, 30, 34, 42);
        assertThat(snapshot.isEmpty()).isFalse();
        assertThat(snapshot.getScrollDirection()).isEqualTo(1);
        assertThat(snapshot.matches(10, 14, 15, 19, 15, 27, 8, 9, 30, 34, 1)).isTrue();
        assertThat(snapshot.matches(10, 14, 15, 19, 15, 27, 8, 9, 30, 34, -1)).isFalse();
        assertThat(snapshot.contains(15, WorkingRangeTier.DISPLAY)).isTrue();
        assertThat(snapshot.contains(20, WorkingRangeTier.DISPLAY)).isFalse();
        assertThat(snapshot.contains(27, WorkingRangeTier.PRELOAD)).isTrue();
        assertThat(snapshot.contains(9, WorkingRangeTier.TRAILING)).isTrue();
        assertThat(snapshot.contains(-1, WorkingRangeTier.TRAILING)).isFalse();

        // Inverted bounds normalize to empty (-1, -1).
        final WorkingRangeSnapshot normalized =
                new WorkingRangeSnapshot(5, 3, -1, 4, 2, 1, 0, -2, -5, -1, 0);
        assertThat(normalized).isEqualTo(WorkingRangeSnapshot.EMPTY);
        assertThat(normalized.hashCode()).isEqualTo(WorkingRangeSnapshot.EMPTY.hashCode());
        assertThat(normalized.isEmpty()).isTrue();
    }

    @Test
    public void tracker_emitsExactEnterExitDeltasAndSuppressesDuplicateFrames() {
        final Context context = ApplicationProvider.getApplicationContext();
        final View host = new View(context);
        final WorkingRangeTracker tracker = new WorkingRangeTracker();
        final RecordingListener listener = new RecordingListener();
        final WorkingRangeSubscription sub = tracker.subscribe(listener);

        // 100 items, viewport 1000 px, average item 200 px => 5 items/screen.
        // Visible [10..14], direction +1:
        // DISPLAY (1.0 screen = 5): [15..19]
        // PRELOAD (2.5 screens = ceil(12.5) = 13): [15..27]
        // TRAILING (0.4 screens = 2): [8..9]
        assertThat(
                        tracker.update(
                                host,
                                ThermalGovernor.Tier.NOMINAL,
                                10,
                                14,
                                100,
                                1000,
                                200,
                                1,
                                -1,
                                -1))
                .isTrue();
        final WorkingRangeSnapshot initial = tracker.getCurrentSnapshot();
        assertThat(initial.getVisibleFirst()).isEqualTo(10);
        assertThat(initial.getVisibleLast()).isEqualTo(14);
        assertThat(initial.getDisplayFirst()).isEqualTo(15);
        assertThat(initial.getDisplayLast()).isEqualTo(19);
        assertThat(initial.getPreloadFirst()).isEqualTo(15);
        assertThat(initial.getPreloadLast()).isEqualTo(27);
        assertThat(initial.getTrailingFirst()).isEqualTo(8);
        assertThat(initial.getTrailingLast()).isEqualTo(9);
        assertThat(listener.mChanges).hasSize(1);
        assertThat(listener.mExits).isEmpty();
        assertThat(listener.mEnters)
                .contains(
                        "PRELOAD:15",
                        "PRELOAD:27",
                        "DISPLAY:15",
                        "DISPLAY:19",
                        "TRAILING:8",
                        "TRAILING:9");

        // Identical steady frame: ZERO callbacks and identical snapshot instance (zero alloc).
        listener.clear();
        assertThat(
                        tracker.update(
                                host,
                                ThermalGovernor.Tier.NOMINAL,
                                10,
                                14,
                                100,
                                1000,
                                200,
                                1,
                                -1,
                                -1))
                .isFalse();
        assertThat(tracker.getCurrentSnapshot()).isSameAs(initial);
        assertThat(listener.mChanges).isEmpty();
        assertThat(listener.mEnters).isEmpty();
        assertThat(listener.mExits).isEmpty();

        // Advance visible by 1 item: [11..15] ->
        // DISPLAY: [16..20] (15 exits, 20 enters)
        // PRELOAD: [16..28] (15 exits, 28 enters)
        // TRAILING: [9..10] (8 exits, 10 enters)
        assertThat(
                        tracker.update(
                                host,
                                ThermalGovernor.Tier.NOMINAL,
                                11,
                                15,
                                100,
                                1000,
                                200,
                                1,
                                -1,
                                -1))
                .isTrue();
        assertThat(listener.mChanges).hasSize(1);
        assertThat(listener.mExits).containsExactly("PRELOAD:15", "DISPLAY:15", "TRAILING:8");
        assertThat(listener.mEnters).containsExactly("PRELOAD:28", "DISPLAY:20", "TRAILING:10");

        // Scroll backward (direction -1) at [11..15]:
        // Leading becomes [6..10] (DISPLAY), [0..10] (PRELOAD); trailing becomes [16..17].
        listener.clear();
        assertThat(
                        tracker.update(
                                host,
                                ThermalGovernor.Tier.NOMINAL,
                                11,
                                15,
                                100,
                                1000,
                                200,
                                -1,
                                -1,
                                -1))
                .isTrue();
        final WorkingRangeSnapshot reversed = tracker.getCurrentSnapshot();
        assertThat(reversed.getScrollDirection()).isEqualTo(-1);
        assertThat(reversed.getDisplayFirst()).isEqualTo(6);
        assertThat(reversed.getDisplayLast()).isEqualTo(10);
        assertThat(reversed.getPreloadFirst()).isEqualTo(0);
        assertThat(reversed.getPreloadLast()).isEqualTo(10);
        assertThat(reversed.getTrailingFirst()).isEqualTo(16);
        assertThat(reversed.getTrailingLast()).isEqualTo(17);
        assertThat(reversed.contains(0, WorkingRangeTier.PRELOAD)).isTrue();
        assertThat(reversed.contains(5, WorkingRangeTier.DISPLAY)).isFalse();
        assertThat(reversed.contains(6, WorkingRangeTier.DISPLAY)).isTrue();
        assertThat(reversed.contains(10, WorkingRangeTier.PRELOAD)).isTrue();
        assertThat(reversed.contains(10, WorkingRangeTier.DISPLAY)).isTrue();
        assertThat(reversed.contains(11, WorkingRangeTier.PRELOAD)).isFalse();
        assertThat(reversed.contains(15, WorkingRangeTier.TRAILING)).isFalse();
        assertThat(reversed.contains(16, WorkingRangeTier.TRAILING)).isTrue();
        assertThat(reversed.contains(18, WorkingRangeTier.TRAILING)).isFalse();

        sub.close();
        sub.close(); // Idempotent close.
        assertThat(sub.isClosed()).isTrue();
        assertThat(tracker.hasSubscribers()).isFalse();
    }

    @Test
    public void tracker_scalesAndClearsRangesAcrossThermalTiers() {
        final Context context = ApplicationProvider.getApplicationContext();
        final View host = new View(context);
        final WorkingRangeTracker tracker = new WorkingRangeTracker();
        final RecordingListener listener = new RecordingListener();
        final WorkingRangeSubscription sub = tracker.subscribe(listener);

        // NOMINAL: 10 items/screen (viewport 1000, item 100).
        // PRELOAD 2.5 -> 25 items [20..44], DISPLAY 1.0 -> 10 items [20..29], TRAILING 0.4 -> 4
        // items [6..9].
        tracker.update(host, ThermalGovernor.Tier.NOMINAL, 10, 19, 100, 1000, 100, 1, 50, 59);
        final WorkingRangeSnapshot nominal = tracker.getCurrentSnapshot();
        assertThat(nominal.getPreloadFirst()).isEqualTo(20);
        assertThat(nominal.getPreloadLast()).isEqualTo(44);
        assertThat(nominal.getDisplayFirst()).isEqualTo(20);
        assertThat(nominal.getDisplayLast()).isEqualTo(29);
        assertThat(nominal.getTrailingFirst()).isEqualTo(6);
        assertThat(nominal.getTrailingLast()).isEqualTo(9);

        // MODERATE: PRELOAD capped at 1.0 screen (10 items: [20..29]), DISPLAY capped at 0.5 screen
        // (5 items: [20..24]).
        listener.clear();
        tracker.update(host, ThermalGovernor.Tier.MODERATE, 10, 19, 100, 1000, 100, 1, 50, 59);
        final WorkingRangeSnapshot moderate = tracker.getCurrentSnapshot();
        assertThat(moderate.getPreloadFirst()).isEqualTo(20);
        assertThat(moderate.getPreloadLast()).isEqualTo(29);
        assertThat(moderate.getDisplayFirst()).isEqualTo(20);
        assertThat(moderate.getDisplayLast()).isEqualTo(24);
        assertThat(moderate.getTrailingFirst()).isEqualTo(6);
        assertThat(moderate.getTrailingLast()).isEqualTo(9);
        assertThat(listener.mEnters).isEmpty();
        assertThat(listener.mExits)
                .contains("PRELOAD:30", "PRELOAD:44", "DISPLAY:25", "DISPLAY:29");

        // SEVERE: empty speculative PRELOAD, DISPLAY, TRAILING; visible range remains intact.
        listener.clear();
        tracker.update(host, ThermalGovernor.Tier.SEVERE, 10, 19, 100, 1000, 100, 1, 50, 59);
        final WorkingRangeSnapshot severe = tracker.getCurrentSnapshot();
        assertThat(severe.getVisibleFirst()).isEqualTo(10);
        assertThat(severe.getVisibleLast()).isEqualTo(19);
        assertThat(severe.getPreloadFirst()).isEqualTo(-1);
        assertThat(severe.getPreloadLast()).isEqualTo(-1);
        assertThat(severe.getDisplayFirst()).isEqualTo(-1);
        assertThat(severe.getDisplayLast()).isEqualTo(-1);
        assertThat(severe.getTrailingFirst()).isEqualTo(-1);
        assertThat(severe.getTrailingLast()).isEqualTo(-1);
        assertThat(severe.getLandingFirst()).isEqualTo(-1);
        assertThat(severe.getLandingLast()).isEqualTo(-1);
        assertThat(listener.mEnters).isEmpty();
        assertThat(listener.mExits)
                .contains(
                        "PRELOAD:20",
                        "PRELOAD:29",
                        "DISPLAY:20",
                        "DISPLAY:24",
                        "TRAILING:6",
                        "TRAILING:9");

        sub.close();
    }

    @Test
    public void changedFramesReuseComputedBoundsAndLeaveThePreviousFrameIntact()
            throws ReflectiveOperationException {
        final WorkingRangeTracker tracker = new WorkingRangeTracker();
        final Field current = WorkingRangeTracker.class.getDeclaredField("mBounds");
        final Field scratch = WorkingRangeTracker.class.getDeclaredField("mNextBounds");
        current.setAccessible(true);
        scratch.setAccessible(true);
        final Object first = current.get(tracker);
        final Object second = scratch.get(tracker);
        assertThat(tracker.update(null, ThermalGovernor.Tier.NOMINAL, 2, 3, 10, 2, 1, 1, -1, -1))
                .isTrue();
        assertThat(current.get(tracker)).isSameAs(second);
        final Object third = scratch.get(tracker);
        assertThat(third).isNotSameAs(first).isNotSameAs(second);
        assertThat(tracker.update(null, ThermalGovernor.Tier.NOMINAL, 2, 3, 10, 2, 1, 1, -1, -1))
                .isFalse();
        assertThat(current.get(tracker)).isSameAs(second);
        assertThat(scratch.get(tracker)).isSameAs(third);
        assertThat(tracker.clear(null)).isTrue();
        assertThat(current.get(tracker)).isSameAs(third);
        assertThat(scratch.get(tracker)).isSameAs(first);
        assertThat(((WorkingRangeMath.Bounds) second).mVisibleFirst).isEqualTo(2);
        assertThat(tracker.peekCachedSnapshotForTest()).isSameAs(WorkingRangeSnapshot.EMPTY);
    }

    @Test
    public void nestedIdenticalPublishPreservesAllRemainingExitAndEnterEvents() {
        final WorkingRangeTracker tracker = new WorkingRangeTracker();
        final View host = new View(ApplicationProvider.getApplicationContext());
        final RecordingListener listener = new RecordingListener();
        tracker.subscribe((view, snapshot) -> {
            if (snapshot.getVisibleFirst() == 2) {
                assertThat(tracker.publish(view, 2, 2, 3, 3, 3, 4, 1, 1, -1, -1, 1)).isFalse();
            }
        });
        tracker.subscribe(listener);
        tracker.publish(host, 1, 1, 2, 2, 2, 3, 0, 0, -1, -1, 1);
        listener.clear();
        tracker.publish(host, 2, 2, 3, 3, 3, 4, 1, 1, -1, -1, 1);
        assertThat(listener.mExits).containsExactly("PRELOAD:2", "DISPLAY:2", "TRAILING:0");
        assertThat(listener.mEnters).containsExactly("PRELOAD:4", "DISPLAY:3", "TRAILING:1");
    }

    @Test
    public void nestedClearDuringEnterCancelsOldDispatchAndDropsTheClosedObserver()
            throws ReflectiveOperationException {
        final WorkingRangeTracker tracker = new WorkingRangeTracker();
        final View host = new View(ApplicationProvider.getApplicationContext());
        final WorkingRangeSubscription[] first = new WorkingRangeSubscription[1];
        final RecordingListener survivor = new RecordingListener();
        first[0] =
                tracker.subscribe(
                        new OnWorkingRangeListener() {
                            @Override
                            public void onWorkingRangeChanged(
                                    @NonNull final View view,
                                    @NonNull final WorkingRangeSnapshot snapshot) {}

                            @Override
                            public void onItemEnteredRange(
                                    final int position, @NonNull final WorkingRangeTier tier) {
                                first[0].close();
                                tracker.clear(host);
                            }
                        });
        tracker.subscribe(survivor);
        tracker.publish(host, 1, 1, 2, 2, 2, 3, 0, 0, -1, -1, 1);
        assertThat(survivor.mChanges).hasSize(2);
        assertThat(survivor.mChanges.get(1)).isSameAs(WorkingRangeSnapshot.EMPTY);
        assertThat(survivor.mEnters).isEmpty();
        assertThat(survivor.mExits).isEmpty();
        assertThat(first[0].activeListener()).isNull();
        assertThat(tracker.subscriberCount()).isEqualTo(1);
        final Field activeDiff = WorkingRangeTracker.class.getDeclaredField("mDiffSubscribers");
        activeDiff.setAccessible(true);
        assertThat(activeDiff.get(tracker)).isNull();
        tracker.publish(host, 3, 3, 4, 4, 4, 4, 2, 2, -1, -1, 1);
        assertThat(survivor.mEnters).containsExactly("PRELOAD:4", "DISPLAY:4", "TRAILING:2");
        assertThat(survivor.mChanges.get(0).getVisibleFirst()).isEqualTo(1);
    }

    @Test
    public void wrapOnlyChangesKeepSnapshotIdentityAndPassivePublicationClearsOldSegments() {
        final WorkingRangeTracker tracker = new WorkingRangeTracker();
        final View host = new View(ApplicationProvider.getApplicationContext());
        final RecordingListener listener = new RecordingListener();
        tracker.subscribe(listener);
        for (int last = 0; last < 4; last++) {
            assertThat(
                            tracker.update(
                                    host,
                                    ThermalGovernor.Tier.SEVERE,
                                    8,
                                    last,
                                    10,
                                    2,
                                    1,
                                    1,
                                    9,
                                    0,
                                    true))
                    .isTrue();
            assertThat(tracker.visibleWrapLast()).isEqualTo(last);
            assertThat(tracker.getCurrentSnapshot()).isSameAs(listener.mChanges.get(0));
        }
        assertThat(listener.mChanges).hasSize(4);
        assertThat(tracker.publish(host, 8, 9, -1, -1, -1, -1, -1, -1, -1, -1, 1)).isTrue();
        assertThat(tracker.visibleWrapFirst()).isEqualTo(WorkingRangeMath.EMPTY);
        assertThat(tracker.visibleWrapLast()).isEqualTo(WorkingRangeMath.EMPTY);
        assertThat(tracker.containsVisible(0)).isFalse();
        assertThat(tracker.getCurrentSnapshot()).isSameAs(listener.mChanges.get(0));
    }

    @Test
    public void normalizedEmptyBoundsRetainNonzeroDirectionUntilCleared() {
        final WorkingRangeTracker tracker = new WorkingRangeTracker();
        tracker.publish(null, -1, 0, 4, 2, -1, -1, -1, -1, -1, -1, -7);
        assertThat(tracker.getCurrentSnapshot().isEmpty()).isTrue();
        assertThat(tracker.getCurrentSnapshot().getScrollDirection()).isEqualTo(-1);
        assertThat(tracker.clear(null)).isTrue();
        assertThat(tracker.getCurrentSnapshot()).isSameAs(WorkingRangeSnapshot.EMPTY);
    }

    @Test
    public void tracker_handlesReentrantCloseDuringCallbacksWithoutConcurrentModification() {
        final Context context = ApplicationProvider.getApplicationContext();
        final View host = new View(context);
        final WorkingRangeTracker tracker = new WorkingRangeTracker();
        final WorkingRangeSubscription[] holder = new WorkingRangeSubscription[1];
        final int[] closedListenerCallbacks = {0};
        final RecordingListener survivor = new RecordingListener();

        holder[0] =
                tracker.subscribe(
                        new OnWorkingRangeListener() {
                            @Override
                            public void onWorkingRangeChanged(
                                    @NonNull final View view,
                                    @NonNull final WorkingRangeSnapshot snapshot) {
                                closedListenerCallbacks[0]++;
                                holder[0].close();
                            }

                            @Override
                            public void onItemEnteredRange(
                                    final int position, @NonNull final WorkingRangeTier tier) {
                                closedListenerCallbacks[0]++;
                            }
                        });
        final WorkingRangeSubscription survivorSub = tracker.subscribe(survivor);

        // Must NOT throw ConcurrentModificationException; closed subscriber must receive no further
        // callbacks in the same pass, while survivor receives the full change + enter events.
        tracker.update(host, ThermalGovernor.Tier.NOMINAL, 0, 2, 20, 300, 100, 1, -1, -1);

        assertThat(holder[0].isClosed()).isTrue();
        assertThat(closedListenerCallbacks[0]).isEqualTo(1);
        assertThat(tracker.subscriberCount()).isEqualTo(1);
        assertThat(survivor.mChanges).hasSize(1);
        assertThat(survivor.mEnters).contains("DISPLAY:3", "PRELOAD:3");

        survivorSub.close();
    }

    @Test
    public void
            tracker_circularWrapForwardReverseAndStraddlingSeam_computesValidContiguousRanges() {
        final Context context = ApplicationProvider.getApplicationContext();
        final View host = new View(context);
        final WorkingRangeTracker tracker = new WorkingRangeTracker();

        // 20 items, viewport 400 px, average item 200 px => 2 items/screen.
        // DISPLAY = 2 items, PRELOAD = 5 items, TRAILING = 1 item.

        // 1. Forward at end seam: visible [18..19] wraps leading DISPLAY/PRELOAD cleanly to [0..k].
        tracker.update(host, ThermalGovernor.Tier.NOMINAL, 18, 19, 20, 400, 200, 1, -1, -1, true);
        final WorkingRangeSnapshot fwdEnd = tracker.getCurrentSnapshot();
        assertThat(fwdEnd.getVisibleFirst()).isEqualTo(18);
        assertThat(fwdEnd.getVisibleLast()).isEqualTo(19);
        assertThat(fwdEnd.getDisplayFirst()).isEqualTo(0);
        assertThat(fwdEnd.getDisplayLast()).isEqualTo(1);
        assertThat(fwdEnd.getPreloadFirst()).isEqualTo(0);
        assertThat(fwdEnd.getPreloadLast()).isEqualTo(4);
        assertThat(fwdEnd.getTrailingFirst()).isEqualTo(17);
        assertThat(fwdEnd.getTrailingLast()).isEqualTo(17);

        // 2. Reverse at start seam: visible [0..1] wraps leading DISPLAY/PRELOAD cleanly to
        // [k..19].
        tracker.update(host, ThermalGovernor.Tier.NOMINAL, 0, 1, 20, 400, 200, -1, -1, -1, true);
        final WorkingRangeSnapshot revStart = tracker.getCurrentSnapshot();
        assertThat(revStart.getVisibleFirst()).isEqualTo(0);
        assertThat(revStart.getVisibleLast()).isEqualTo(1);
        assertThat(revStart.getDisplayFirst()).isEqualTo(18);
        assertThat(revStart.getDisplayLast()).isEqualTo(19);
        assertThat(revStart.getPreloadFirst()).isEqualTo(15);
        assertThat(revStart.getPreloadLast()).isEqualTo(19);
        assertThat(revStart.getTrailingFirst()).isEqualTo(2);
        assertThat(revStart.getTrailingLast()).isEqualTo(2);

        // 3. Straddling seam: visible [18, 19, 0] (visFirst=18, visLast=0).
        // Forward (+1): offscreen gap is [1..17] -> DISPLAY [1..2], PRELOAD [1..5], TRAILING
        // [17..17].
        tracker.update(host, ThermalGovernor.Tier.NOMINAL, 18, 0, 20, 400, 200, 1, -1, -1, true);
        final WorkingRangeSnapshot seamFwd = tracker.getCurrentSnapshot();
        assertThat(seamFwd.getDisplayFirst()).isEqualTo(1);
        assertThat(seamFwd.getDisplayLast()).isEqualTo(2);
        assertThat(seamFwd.getPreloadFirst()).isEqualTo(1);
        assertThat(seamFwd.getPreloadLast()).isEqualTo(5);
        assertThat(seamFwd.getTrailingFirst()).isEqualTo(17);
        assertThat(seamFwd.getTrailingLast()).isEqualTo(17);

        // Reverse (-1): offscreen gap is [1..17] -> DISPLAY [16..17], PRELOAD [13..17], TRAILING
        // [1..1].
        tracker.update(host, ThermalGovernor.Tier.NOMINAL, 18, 0, 20, 400, 200, -1, -1, -1, true);
        final WorkingRangeSnapshot seamRev = tracker.getCurrentSnapshot();
        assertThat(seamRev.getDisplayFirst()).isEqualTo(16);
        assertThat(seamRev.getDisplayLast()).isEqualTo(17);
        assertThat(seamRev.getPreloadFirst()).isEqualTo(13);
        assertThat(seamRev.getPreloadLast()).isEqualTo(17);
        assertThat(seamRev.getTrailingFirst()).isEqualTo(1);
        assertThat(seamRev.getTrailingLast()).isEqualTo(1);
    }

    @Test
    public void adjacentPrefetch_deadlineGuardsSubnormalRefreshRateAndTimestampOverflow() {
        final long frameTime = 1_000_000_000L;
        final long subnormalDeadline =
                AdjacentPrefetch.deadline(frameTime, Float.MIN_VALUE, Long.MAX_VALUE);
        assertThat(subnormalDeadline)
                .isEqualTo(frameTime + 1_000_000_000L - AdjacentPrefetch.RENDER_MARGIN_NANOS);

        final long nearMax = Long.MAX_VALUE - 500L;
        assertThat(AdjacentPrefetch.deadline(nearMax, 60f, Long.MAX_VALUE))
                .isEqualTo(Long.MAX_VALUE);
    }

    @Test
    public void parallaxProjection_peekTargetSceneHandlesOneToOneWeightedMapWrapAndOutOfBounds() {
        final ParallaxProjection projection = new ParallaxProjection();

        // Unresolved 1:1 default behavior (no wrap).
        assertThat(projection.peekTargetScene(0, 4)).isEqualTo(0);
        assertThat(projection.peekTargetScene(3, 4)).isEqualTo(3);
        assertThat(projection.peekTargetScene(-1, 4)).isEqualTo(-1);
        assertThat(projection.peekTargetScene(4, 4)).isEqualTo(-1);
        assertThat(projection.peekTargetScene(0, 0)).isEqualTo(-1);

        // 1:1 circular Seam.WRAP wraps both positive overflow and negative / MIN_VALUE indices.
        final SimplePlane circFront = new SimplePlane(100, true, 100, 100, 100);
        final SimplePlane circBack = new SimplePlane(100, true, 100, 100, 100);
        assertThat(
                        projection.resolve(
                                circFront,
                                0,
                                0,
                                SnapPosition.start,
                                circBack,
                                ParallaxOptions.DEFAULT,
                                false))
                .isTrue();
        assertThat(projection.mWrap).isTrue();
        assertThat(projection.peekTargetScene(0, 3)).isEqualTo(0);
        assertThat(projection.peekTargetScene(3, 3)).isEqualTo(0);
        assertThat(projection.peekTargetScene(5, 3)).isEqualTo(2);
        assertThat(projection.peekTargetScene(-1, 3)).isEqualTo(2);
        assertThat(projection.peekTargetScene(-4, 3)).isEqualTo(2);
        assertThat(projection.peekTargetScene(Integer.MIN_VALUE, 3)).isEqualTo(1);

        // Circular Seam.CUT does NOT wrap.
        final ParallaxOptions cutOptions =
                new ParallaxOptions.Builder().seam(ParallaxOptions.Seam.CUT).build();
        assertThat(
                        projection.resolve(
                                circFront, 0, 0, SnapPosition.start, circBack, cutOptions, false))
                .isTrue();
        assertThat(projection.mWrap).isFalse();
        assertThat(projection.peekTargetScene(3, 3)).isEqualTo(-1);
        assertThat(projection.peekTargetScene(-1, 3)).isEqualTo(-1);

        // Weighted ParallaxSceneMap (6 foreground cells -> 3 background scenes, including unpaired
        // -1).
        final SimplePlane weightedFront = new SimplePlane(100, false, 100, 100, 100, 100, 100, 100);
        final SimplePlane weightedBack = new SimplePlane(100, false, 100, 100, 100);
        final ParallaxSceneMap sceneMap =
                ParallaxSceneMap.byPosition(new int[] {0, 0, 1, 1, -1, 2});
        final ParallaxOptions mappedOptions =
                new ParallaxOptions.Builder().sceneMap(sceneMap).build();
        assertThat(
                        projection.resolve(
                                weightedFront,
                                0,
                                0,
                                SnapPosition.start,
                                weightedBack,
                                mappedOptions,
                                false))
                .isTrue();
        assertThat(projection.peekTargetScene(0, 3)).isEqualTo(0);
        assertThat(projection.peekTargetScene(1, 3)).isEqualTo(0);
        assertThat(projection.peekTargetScene(2, 3)).isEqualTo(1);
        assertThat(projection.peekTargetScene(4, 3)).isEqualTo(-1);
        assertThat(projection.peekTargetScene(5, 3)).isEqualTo(2);
        assertThat(projection.peekTargetScene(5, 2)).isEqualTo(-1); // target 2 >= backgroundCount 2
        assertThat(projection.peekTargetScene(-1, 3)).isEqualTo(-1);
        assertThat(projection.peekTargetScene(6, 3)).isEqualTo(-1);

        // Weighted circular Seam.WRAP wraps foreground cell index cleanly into cached mTargets.
        final SimplePlane circWeightedFront =
                new SimplePlane(100, true, 100, 100, 100, 100, 100, 100);
        assertThat(
                        projection.resolve(
                                circWeightedFront,
                                0,
                                0,
                                SnapPosition.start,
                                weightedBack,
                                mappedOptions,
                                false))
                .isTrue();
        assertThat(projection.mWrap).isTrue();
        assertThat(projection.peekTargetScene(6, 3)).isEqualTo(0);
        assertThat(projection.peekTargetScene(8, 3)).isEqualTo(1);
        assertThat(projection.peekTargetScene(-1, 3)).isEqualTo(2);
        assertThat(projection.peekTargetScene(-2, 3)).isEqualTo(-1);

        // Clear resets wrap and map cleanly.
        projection.clear();
        assertThat(projection.mWrap).isFalse();
        assertThat(projection.peekTargetScene(3, 3)).isEqualTo(-1);
        assertThat(projection.peekTargetScene(2, 3)).isEqualTo(2);
    }

    private static final class RecordingListener implements OnWorkingRangeListener {
        final List<WorkingRangeSnapshot> mChanges = new ArrayList<>();
        final List<String> mEnters = new ArrayList<>();
        final List<String> mExits = new ArrayList<>();

        void clear() {
            mChanges.clear();
            mEnters.clear();
            mExits.clear();
        }

        @Override
        public void onWorkingRangeChanged(
                @NonNull final View view, @NonNull final WorkingRangeSnapshot snapshot) {
            mChanges.add(snapshot);
        }

        @Override
        public void onItemEnteredRange(final int position, @NonNull final WorkingRangeTier tier) {
            mEnters.add(tier.name() + ":" + position);
        }

        @Override
        public void onItemExitedRange(final int position, @NonNull final WorkingRangeTier tier) {
            mExits.add(tier.name() + ":" + position);
        }
    }

    private static final class SimplePlane implements ParallaxProjection.ViewPlane {
        private final int mViewport;
        private final boolean mCircular;
        private final long[] mExtents;

        SimplePlane(final int viewport, final boolean circular, final long... extents) {
            mViewport = viewport;
            mCircular = circular;
            mExtents = extents;
        }

        @Override
        public int count() {
            return mExtents.length;
        }

        @Override
        public int viewport() {
            return mViewport;
        }

        @Override
        public int spacing() {
            return 0;
        }

        @Override
        public boolean circular() {
            return mCircular;
        }

        @Override
        public long generation() {
            return 1L;
        }

        @Override
        public long key(final int cell) {
            return cell;
        }

        @Override
        public long extent(final int cell) {
            return mExtents[cell];
        }

        @Override
        public long distance(final int first, final int last, final boolean traverse) {
            long sum = 0L;
            for (int i = first; i < last; i++) {
                sum += mExtents[i];
            }
            return sum;
        }
    }
}
