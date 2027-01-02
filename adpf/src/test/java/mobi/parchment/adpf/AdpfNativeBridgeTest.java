// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.adpf;

import static org.assertj.core.api.Assertions.assertThat;

import mobi.parchment.widget.adapterview.WorkloadHintSink;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/** Pure-JVM tests for {@link AdpfNativeBridge} load-failure fallback, caching, and reason codes. */
public final class AdpfNativeBridgeTest {

    @Before
    public void setUp() {
        AdpfNativeBridge.resetNativeLoadStateForTest();
    }

    @After
    public void tearDown() {
        AdpfNativeBridge.resetNativeLoadStateForTest();
    }

    @Test
    public void opsFallbackSafelyOnMissingNativeLibraryAndCacheLoadFailure() {
        assertThat(AdpfNativeBridge.wasNativeLibraryLoadAttemptedForTest()).isFalse();

        final AdpfNativeBridge.Ops firstOps = AdpfNativeBridge.ops();
        final AdpfNativeBridge.Ops secondOps = AdpfNativeBridge.ops();
        assertThat(firstOps).isSameAs(secondOps);

        // First call attempts System.loadLibrary("parchment_adpf") and caches the failure.
        assertThat(firstOps.isSupported()).isFalse();
        assertThat(AdpfNativeBridge.wasNativeLibraryLoadAttemptedForTest()).isTrue();

        // Subsequent calls take the cached sLoadAttempted fast path and return safe fallbacks.
        assertThat(secondOps.isSupported()).isFalse();
        assertThat(secondOps.createSessionForCurrentThread(0L)).isZero();
        assertThat(
                        secondOps.notifyWorkloadIncrease(
                                1L, true, false, AdpfNativeBridge.REASON_TOUCH_DOWN))
                .isEqualTo(AdpfWorkloadHintSink.RESULT_UNAVAILABLE);
        secondOps.closeSession(1L);
        assertThat(AdpfNativeBridge.wasNativeLibraryLoadAttemptedForTest()).isTrue();
    }

    @Test
    public void toReasonCodeMapsEveryWorkloadHintReason() {
        assertThat(AdpfNativeBridge.toReasonCode(WorkloadHintSink.Reason.TOUCH_DOWN))
                .isEqualTo(AdpfNativeBridge.REASON_TOUCH_DOWN);
        assertThat(AdpfNativeBridge.toReasonCode(WorkloadHintSink.Reason.FLING_START))
                .isEqualTo(AdpfNativeBridge.REASON_FLING_START);
        assertThat(AdpfNativeBridge.toReasonCode(WorkloadHintSink.Reason.PROGRAMMATIC_JUMP))
                .isEqualTo(AdpfNativeBridge.REASON_PROGRAMMATIC_JUMP);
    }
}
