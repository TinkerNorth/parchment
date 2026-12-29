// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.CollectionHostExtension.CAP_LIFECYCLE;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import mobi.parchment.widget.adapterview.CollectionHostExtension.Registry;
import org.junit.Test;

public final class CollectionHostExtensionTest {
    @Test
    public void originalHostDoesNotDeliverToAnExtensionMovedDuringDispatch() {
        final Registry first = new Registry();
        final Registry second = new Registry();
        final Recorder recorder = new Recorder();
        final MoveOnEvent mover = new MoveOnEvent(recorder, second);
        first.register(recorder);
        first.register(mover);
        first.dispatchHostEvent(HostLifecycleHub.EVENT_DETACHED);
        assertEquals(0, recorder.mCalls);
        mover.unregisterFromHost();
        assertFalse(first.hasCapability(CAP_LIFECYCLE));
        second.dispatchHostEvent(HostLifecycleHub.EVENT_LAYOUT_COMPLETE);
        assertEquals(1, recorder.mCalls);
        recorder.unregisterFromHost();
        assertFalse(second.hasCapability(CAP_LIFECYCLE));
    }

    @Test
    public void reattachingToSameHostOnlyObservesSubsequentDispatches() {
        final Registry registry = new Registry();
        final Recorder recorder = new Recorder();
        final MoveOnEvent mover = new MoveOnEvent(recorder, registry);
        registry.register(recorder);
        registry.register(mover);
        registry.dispatchHostEvent(HostLifecycleHub.EVENT_STOP_SCROLL);
        assertEquals(0, recorder.mCalls);
        mover.unregisterFromHost();
        registry.register(recorder);
        registry.dispatchHostEvent(HostLifecycleHub.EVENT_LAYOUT_COMPLETE);
        assertEquals(1, recorder.mCalls);
    }

    private static final class Recorder extends CollectionHostExtension {
        private int mCalls;

        Recorder() {
            super(CAP_LIFECYCLE, PRIORITY_CARD_DECK);
        }

        @Override
        void onHostEvent(final int event) {
            mCalls++;
        }
    }

    private static final class MoveOnEvent extends CollectionHostExtension {
        private final Recorder mRecorder;
        private final Registry mDestination;

        MoveOnEvent(final Recorder recorder, final Registry destination) {
            super(CAP_LIFECYCLE, PRIORITY_PINCH_ZOOM);
            mRecorder = recorder;
            mDestination = destination;
        }

        @Override
        void onHostEvent(final int event) {
            mRecorder.unregisterFromHost();
            mDestination.register(mRecorder);
        }
    }
}
