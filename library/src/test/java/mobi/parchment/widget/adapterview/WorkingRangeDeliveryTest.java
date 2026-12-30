// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import android.view.View;
import androidx.annotation.NonNull;
import androidx.test.core.app.ApplicationProvider;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class WorkingRangeDeliveryTest {
    private final WorkingRangeTracker mTracker = new WorkingRangeTracker();
    private final View mHost = new View(ApplicationProvider.getApplicationContext());

    @Test
    public void replacementDuringSnapshotExitsOldEdgesAndRetainsTheMiddle() {
        final Observer first = subscribe();
        final Observer second = subscribe();
        preload(2, 6);
        first.mEvents.clear();
        second.mEvents.clear();

        // The interrupted frame hides all five items before either listener gets their exits.
        first.mNextSnapshot = () -> preload(3, 5);
        preload(8, 9);

        assertThat(first.mEvents)
                .containsExactly("snapshot 8", "snapshot 3", "-PRELOAD:2", "-PRELOAD:6");
        assertThat(second.mEvents).containsExactly("snapshot 3", "-PRELOAD:2", "-PRELOAD:6");
        assertThat(first.mActive).containsExactlyInAnyOrder("PRELOAD:3", "PRELOAD:4", "PRELOAD:5");
        assertThat(second.mActive).isEqualTo(first.mActive);
        mTracker.clear(mHost);
        assertThat(first.mActive).isEmpty();
        assertThat(second.mActive).isEmpty();
    }

    @Test
    public void replacementDuringExitRestoresOnlyTheObserverThatReceivedTheExit() {
        final Observer first = subscribe();
        final Observer second = subscribe();
        preload(1, 5);
        first.mEvents.clear();
        second.mEvents.clear();

        first.mNextItem = () -> preload(1, 3);
        preload(8, 9);

        assertThat(first.mEvents)
                .containsExactly(
                        "snapshot 8",
                        "-PRELOAD:1",
                        "snapshot 1",
                        "-PRELOAD:4",
                        "-PRELOAD:5",
                        "+PRELOAD:1");
        assertThat(second.mEvents)
                .containsExactly("snapshot 8", "snapshot 1", "-PRELOAD:4", "-PRELOAD:5");
        assertThat(second.mActive).isEqualTo(first.mActive);
    }

    @Test
    public void retryAfterThrowingSnapshotNotifiesOnlyTheObserverThatMissedIt() {
        final Observer first = subscribe();
        final Observer second = subscribe();
        preload(1, 2);
        first.mEvents.clear();
        second.mEvents.clear();
        final IllegalStateException failure = new IllegalStateException("snapshot failed");
        first.mNextSnapshot =
                () -> {
                    throw failure;
                };

        assertThatThrownBy(() -> mTracker.clear(mHost)).isSameAs(failure);
        assertThat(first.mEvents).containsExactly("snapshot -1");
        assertThat(second.mEvents).isEmpty();
        mTracker.clear(mHost);
        mTracker.clear(mHost);

        assertThat(first.mEvents).containsExactly("snapshot -1", "-PRELOAD:1", "-PRELOAD:2");
        assertThat(second.mEvents).containsExactlyElementsOf(first.mEvents);
        assertThat(first.mActive).isEmpty();
        assertThat(second.mActive).isEmpty();
    }

    @Test
    public void retryingClearAfterThrowingExitFinishesTheSurvivorsExitsExactlyOnce() {
        final Observer survivor = interruptClearDuringFirstExit();

        mTracker.clear(mHost);
        mTracker.clear(mHost);

        assertThat(survivor.mEvents)
                .containsExactly("snapshot -1", "-PRELOAD:1", "-PRELOAD:2", "-PRELOAD:3");
        assertThat(survivor.mActive).isEmpty();
    }

    @Test
    public void changedFrameAfterThrowingExitDrainsTheSurvivorsOldItemsBeforeEnteringNewOnes() {
        final Observer survivor = interruptClearDuringFirstExit();

        preload(8, 9);

        assertThat(survivor.mEvents)
                .containsExactly(
                        "snapshot -1",
                        "snapshot 8",
                        "-PRELOAD:1",
                        "-PRELOAD:2",
                        "-PRELOAD:3",
                        "+PRELOAD:8",
                        "+PRELOAD:9");
        mTracker.clear(mHost);
        assertThat(survivor.mActive).isEmpty();
    }

    private Observer interruptClearDuringFirstExit() {
        final Observer first = new Observer();
        final WorkingRangeSubscription subscription = mTracker.subscribe(first);
        final Observer survivor = subscribe();
        preload(1, 3);
        survivor.mEvents.clear();
        final IllegalStateException failure = new IllegalStateException("exit failed");
        first.mNextItem =
                () -> {
                    throw failure;
                };
        assertThatThrownBy(() -> mTracker.clear(mHost)).isSameAs(failure);
        subscription.close();
        return survivor;
    }

    @Test
    public void nestedEnterThenExitCancelsBothSupersededGenerations() {
        final Observer first = subscribe();
        final Observer second = subscribe();
        first.mNextItem =
                () -> {
                    first.mNextItem = () -> preload(2, 3);
                    preload(6, 7);
                };

        preload(2, 5);

        assertThat(first.mEvents)
                .containsExactly(
                        "snapshot 2",
                        "+PRELOAD:2",
                        "snapshot 6",
                        "-PRELOAD:2",
                        "snapshot 2",
                        "+PRELOAD:2",
                        "+PRELOAD:3");
        assertThat(second.mEvents)
                .containsExactly(
                        "snapshot 2", "snapshot 6", "snapshot 2", "+PRELOAD:2", "+PRELOAD:3");
        assertThat(mTracker.preloadLast()).isEqualTo(3);
        mTracker.clear(mHost);
        assertThat(first.mActive).isEmpty();
        assertThat(second.mActive).isEmpty();
    }

    @Test
    public void observerAddedAfterNestedPublishReceivesTheLatestRangeWithoutAnotherFrame() {
        final Observer first = subscribe();
        final Observer joining = new Observer();
        first.mNextSnapshot =
                () -> {
                    preload(6, 7);
                    mTracker.deliverInitialSnapshot(mTracker.subscribe(joining), mHost);
                };

        preload(2, 3);

        assertThat(first.mEvents)
                .containsExactly("snapshot 2", "snapshot 6", "+PRELOAD:6", "+PRELOAD:7");
        assertThat(joining.mEvents).containsExactly("snapshot 6", "+PRELOAD:6", "+PRELOAD:7");
    }

    @Test
    public void resetDuringEmptySnapshotKeepsPendingObserverWaitingForReplacementLayout() {
        final Observer first = subscribe();
        final Observer pending = subscribe();
        first.mNextSnapshot = () -> mTracker.resetBeforeLayout(mHost);

        mTracker.clear(mHost);

        assertThat(first.mEvents).containsExactly("snapshot -1");
        assertThat(pending.mEvents).isEmpty();
        preload(6, 7);
        assertThat(pending.mEvents).containsExactly("snapshot 6", "+PRELOAD:6", "+PRELOAD:7");
    }

    @Test
    public void clearDuringInitialSnapshotExitsOnlyTheExistingObserversItems() {
        final Observer existing = subscribe();
        preload(2, 3);
        final Observer joining = new Observer();
        joining.mNextSnapshot = () -> mTracker.clear(mHost);

        mTracker.deliverInitialSnapshot(mTracker.subscribe(joining), mHost);

        assertThat(joining.mEvents).containsExactly("snapshot 2", "snapshot -1");
        assertThat(existing.mActive).isEmpty();
        assertThat(existing.mEvents).endsWith("snapshot -1", "-PRELOAD:2", "-PRELOAD:3");
    }

    @Test
    public void interruptedInitialEnterPreservesWrappedItemsOnlyForTheirCurrentObserver() {
        final Observer existing = subscribe();
        // PRELOAD [9] + [0..3], DISPLAY [9] + [0], TRAILING [6].
        circularWindow(7, 8);
        existing.mEvents.clear();
        final Observer joining = new Observer();
        joining.mNextItem = () -> circularWindow(8, 9);

        mTracker.deliverInitialSnapshot(mTracker.subscribe(joining), mHost);

        assertThat(existing.mEvents)
                .containsExactly(
                        "snapshot 0",
                        "-PRELOAD:9",
                        "-DISPLAY:9",
                        "-TRAILING:6",
                        "+PRELOAD:4",
                        "+DISPLAY:1",
                        "+TRAILING:7");
        assertThat(joining.mEvents)
                .containsExactly(
                        "snapshot 9",
                        "+PRELOAD:9",
                        "snapshot 0",
                        "-PRELOAD:9",
                        "+PRELOAD:0",
                        "+PRELOAD:1",
                        "+PRELOAD:2",
                        "+PRELOAD:3",
                        "+PRELOAD:4",
                        "+DISPLAY:0",
                        "+DISPLAY:1",
                        "+TRAILING:7");
        assertThat(joining.mActive).isEqualTo(existing.mActive);
    }

    @Test
    public void pendingObserverPreservesPrimaryThenWrappedExitOrderForExistingObserver() {
        final Observer existing = subscribe();
        circularWindow(7, 8);
        existing.mEvents.clear();
        final Observer pending = subscribe();

        mTracker.update(mHost, ThermalGovernor.Tier.SEVERE, 7, 8, 10, 2, 1, 1, -1, -1, true);

        assertThat(existing.mEvents)
                .containsExactly(
                        "snapshot -1",
                        "-PRELOAD:9",
                        "-PRELOAD:0",
                        "-PRELOAD:1",
                        "-PRELOAD:2",
                        "-PRELOAD:3",
                        "-DISPLAY:9",
                        "-DISPLAY:0",
                        "-TRAILING:6");
        assertThat(pending.mEvents).containsExactly("snapshot -1");
        assertThat(existing.mActive).isEmpty();
        assertThat(pending.mActive).isEmpty();
    }

    @Test
    public void pendingSubscriptionsStartEmptyOnChangedAndIdenticalFrames() {
        final Observer existing = subscribe();
        preload(2, 4);
        existing.mEvents.clear();
        final Observer beforeChange = subscribe();
        assertThat(beforeChange.mEvents).isEmpty();
        preload(3, 5);
        assertThat(existing.mEvents).containsExactly("snapshot 3", "-PRELOAD:2", "+PRELOAD:5");
        assertThat(beforeChange.mEvents)
                .containsExactly("snapshot 3", "+PRELOAD:3", "+PRELOAD:4", "+PRELOAD:5");

        final Observer beforeRepeat = subscribe();
        assertThat(beforeRepeat.mEvents).isEmpty();
        preload(3, 5);
        preload(3, 5);
        assertThat(beforeRepeat.mEvents)
                .containsExactly("snapshot 3", "+PRELOAD:3", "+PRELOAD:4", "+PRELOAD:5");
        assertThat(beforeChange.mEvents).containsExactlyElementsOf(beforeRepeat.mEvents);
        assertThat(existing.mEvents).containsExactly("snapshot 3", "-PRELOAD:2", "+PRELOAD:5");
        mTracker.clear(mHost);
        assertThat(existing.mActive).isEmpty();
        assertThat(beforeChange.mActive).isEmpty();
        assertThat(beforeRepeat.mActive).isEmpty();
    }

    private Observer subscribe() {
        final Observer observer = new Observer();
        mTracker.subscribe(observer);
        return observer;
    }

    private void preload(final int first, final int last) {
        mTracker.publish(mHost, 0, 0, -1, -1, first, last, -1, -1, -1, -1, 1);
    }

    private void circularWindow(final int first, final int last) {
        mTracker.update(
                mHost, ThermalGovernor.Tier.NOMINAL, first, last, 10, 2, 1, 1, -1, -1, true);
    }

    private static final class Observer implements OnWorkingRangeListener {
        final List<String> mEvents = new ArrayList<>();
        final Set<String> mActive = new HashSet<>();
        Runnable mNextSnapshot;
        Runnable mNextItem;

        @Override
        public void onWorkingRangeChanged(
                @NonNull final View host, @NonNull final WorkingRangeSnapshot snapshot) {
            mEvents.add("snapshot " + snapshot.getPreloadFirst());
            final Runnable action = mNextSnapshot;
            mNextSnapshot = null;
            if (action != null) action.run();
        }

        @Override
        public void onItemEnteredRange(final int position, @NonNull final WorkingRangeTier tier) {
            final String key = tier + ":" + position;
            assertThat(mActive.add(key)).as("duplicate entry for %s in %s", key, mEvents).isTrue();
            recordItem("+" + key);
        }

        @Override
        public void onItemExitedRange(final int position, @NonNull final WorkingRangeTier tier) {
            final String key = tier + ":" + position;
            assertThat(mActive.remove(key)).as("unpaired exit for %s in %s", key, mEvents).isTrue();
            recordItem("-" + key);
        }

        private void recordItem(final String event) {
            mEvents.add(event);
            final Runnable action = mNextItem;
            mNextItem = null;
            if (action != null) action.run();
        }
    }
}
