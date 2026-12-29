// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;

public final class HostLifecycleHubTest {

    @Test
    public void dispatchesAllParameterlessEventsAndTypedHooksInOrder() {
        final HostLifecycleHub<String> hub = new HostLifecycleHub<>();
        final List<String> log = new ArrayList<>();
        final HostLifecycleHub.Subscription<String> sub =
                hub.subscribe(
                        new HostLifecycleHub.Listener<String>() {
                            @Override
                            public void onHostEvent(final int event) {
                                log.add("EVENT:" + event);
                            }

                            @Override
                            public void onItemsUpdated(final AdapterUpdate update) {
                                log.add("UPDATE:" + update.prependedCount());
                            }

                            @Override
                            public void onChildAttached(final String child) {
                                log.add("ATTACH:" + child);
                            }

                            @Override
                            public void onChildRemoved(
                                    final String child, final int removalReason) {
                                log.add("REMOVE:" + child + ":" + removalReason);
                            }
                        });

        assertThat(hub.hasSubscribers()).isTrue();
        assertThat(hub.subscriberCount()).isEqualTo(1);

        hub.dispatchEvent(HostLifecycleHub.EVENT_ATTACHED);
        hub.dispatchEvent(HostLifecycleHub.EVENT_DETACHED);
        hub.dispatchEvent(HostLifecycleHub.EVENT_WINDOW_FOCUS_LOST);
        hub.dispatchEvent(HostLifecycleHub.EVENT_FOCUS_CHANGED);
        hub.dispatchEvent(HostLifecycleHub.EVENT_STOP_SCROLL);
        hub.dispatchEvent(HostLifecycleHub.EVENT_INTERACTION_CANCELLED);
        hub.dispatchEvent(HostLifecycleHub.EVENT_ADAPTER_REPLACED);
        hub.dispatchEvent(HostLifecycleHub.EVENT_DATASET_CHANGED);
        hub.dispatchEvent(HostLifecycleHub.EVENT_LAYOUT_COMPLETE);

        final ListDiffEngine.Difference diff = new ListDiffEngine.Difference(0, 3);
        diff.mPrependedCount = 3;
        hub.dispatchItemsUpdated(diff);
        hub.dispatchChildAttached("row-0");
        hub.dispatchChildRemoved("row-0", HostLifecycleHub.REMOVAL_SCROLL_OFF);

        assertThat(log)
                .containsExactly(
                        "EVENT:1",
                        "EVENT:2",
                        "EVENT:3",
                        "EVENT:4",
                        "EVENT:5",
                        "EVENT:6",
                        "EVENT:7",
                        "EVENT:8",
                        "EVENT:9",
                        "UPDATE:3",
                        "ATTACH:row-0",
                        "REMOVE:row-0:0");

        sub.close();
        sub.close(); // Idempotent.
        assertThat(sub.isActive()).isFalse();
        assertThat(hub.hasSubscribers()).isFalse();
        assertThat(hub.subscriberCount()).isZero();
    }

    @Test
    public void reentrantCloseAndSubscribeMidDispatchAreSafeWithActiveGuard() {
        final HostLifecycleHub<String> hub = new HostLifecycleHub<>();
        final List<String> log = new ArrayList<>();
        final AtomicReference<HostLifecycleHub.Subscription<String>> secondHolder =
                new AtomicReference<>();
        final AtomicReference<HostLifecycleHub.Subscription<String>> lateHolder =
                new AtomicReference<>();

        hub.subscribe(
                new HostEventOnlyListener() {
                    @Override
                    public void onHostEvent(final int event) {
                        log.add("first:" + event);
                        if (secondHolder.get() != null) {
                            secondHolder.get().close();
                        }
                        if (lateHolder.get() == null) {
                            lateHolder.set(
                                    hub.subscribe(
                                            new HostEventOnlyListener() {
                                                @Override
                                                public void onHostEvent(final int e) {
                                                    log.add("late:" + e);
                                                }
                                            }));
                        }
                    }
                });
        secondHolder.set(
                hub.subscribe(
                        new HostEventOnlyListener() {
                            @Override
                            public void onHostEvent(final int event) {
                                log.add("second:" + event);
                            }
                        }));

        // First dispatch: first closes second (active guard skips second immediately!) and adds
        // late (copy-on-write snapshot does not invoke late during current pass).
        hub.dispatchEvent(HostLifecycleHub.EVENT_STOP_SCROLL);
        assertThat(log).containsExactly("first:5");
        assertThat(hub.subscriberCount()).isEqualTo(2);

        // Second dispatch: late receives the new event cleanly.
        log.clear();
        hub.dispatchEvent(HostLifecycleHub.EVENT_LAYOUT_COMPLETE);
        assertThat(log).containsExactly("first:9", "late:9");

        // Clear deactivates all remaining subscriptions.
        hub.clear();
        assertThat(hub.subscriberCount()).isZero();
        assertThat(lateHolder.get().isActive()).isFalse();
    }

    private abstract static class HostEventOnlyListener
            implements HostLifecycleHub.Listener<String> {
        @Override
        public void onItemsUpdated(final AdapterUpdate update) {}

        @Override
        public void onChildAttached(final String child) {}

        @Override
        public void onChildRemoved(final String child, final int removalReason) {}
    }
}
