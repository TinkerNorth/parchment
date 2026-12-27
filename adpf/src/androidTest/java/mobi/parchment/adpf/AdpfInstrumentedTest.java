// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.adpf;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Instrumentation;
import android.content.Context;
import android.os.Build;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import mobi.parchment.widget.adapterview.WorkloadHintSink;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class AdpfInstrumentedTest {

    @Test
    public void adpfWorkloadHintSinkMatchesDeviceApiContract() {
        final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        final Context context = instrumentation.getTargetContext();

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) {
            assertFalse(AdpfWorkloadHintSink.isAvailable());
            assertFalse(AdpfNativeBridge.wasNativeLibraryLoadAttemptedForTest());

            final AdpfWorkloadHintSink sink = AdpfWorkloadHintSink.create();
            assertFalse(AdpfNativeBridge.wasNativeLibraryLoadAttemptedForTest());
            assertFalse(sink.isActive());
            assertEquals(0, sink.getDispatchedHintCount());
            assertEquals(0, sink.getAcceptedHintCount());
            assertEquals(0, sink.getRateLimitedHintCount());
            assertEquals(AdpfWorkloadHintSink.RESULT_UNAVAILABLE, sink.getLastResultCode());

            sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.TOUCH_DOWN);
            sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.FLING_START);
            sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.PROGRAMMATIC_JUMP);
            assertEquals(0, sink.getDispatchedHintCount());
            assertFalse(AdpfNativeBridge.wasNativeLibraryLoadAttemptedForTest());

            sink.close();
            sink.close();
            assertFalse(sink.isActive());
            return;
        }

        final boolean available = AdpfWorkloadHintSink.isAvailable();

        // Exercise native validation guards directly on API 36+.
        final AdpfNativeBridge.Ops nativeOps = AdpfNativeBridge.ops();
        assertEquals(0L, nativeOps.createSessionForCurrentThread(-1L));
        assertEquals(
                AdpfWorkloadHintSink.RESULT_INVALID_HANDLE,
                nativeOps.notifyWorkloadIncrease(
                        0L, true, false, AdpfNativeBridge.REASON_TOUCH_DOWN));
        assertEquals(
                AdpfWorkloadHintSink.RESULT_INVALID_ARG,
                nativeOps.notifyWorkloadIncrease(
                        1L, false, false, AdpfNativeBridge.REASON_TOUCH_DOWN));
        assertEquals(
                AdpfWorkloadHintSink.RESULT_INVALID_ARG,
                nativeOps.notifyWorkloadIncrease(1L, true, false, -1));
        assertEquals(
                AdpfWorkloadHintSink.RESULT_INVALID_ARG,
                nativeOps.notifyWorkloadIncrease(1L, true, false, 99));
        nativeOps.closeSession(0L);

        instrumentation.runOnMainSync(() -> {
            final AdpfWorkloadHintSink sink = AdpfWorkloadHintSink.create();
            final ListView<?> listView = new ListView<>(context);
            listView.setWorkloadHintSink(sink);
            assertSame(sink, listView.getWorkloadHintSink());

            final boolean active = sink.isActive();
            if (!available) {
                assertFalse(active);
            }
            sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.TOUCH_DOWN);
            sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.FLING_START);
            sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.PROGRAMMATIC_JUMP);

            if (active) {
                final int code = sink.getLastResultCode();
                assertTrue(
                        "Unexpected ADPF hint status code: " + code,
                        code == AdpfWorkloadHintSink.RESULT_OK
                                || code == AdpfWorkloadHintSink.RESULT_RATE_LIMITED
                                || code == AdpfWorkloadHintSink.RESULT_NOT_SUPPORTED
                                || code == AdpfWorkloadHintSink.RESULT_PIPE);
                if (code == AdpfWorkloadHintSink.RESULT_OK) {
                    assertEquals(3, sink.getDispatchedHintCount());
                } else {
                    assertTrue(
                            sink.getDispatchedHintCount() >= 1
                                    && sink.getDispatchedHintCount() <= 3);
                }
                if (code == AdpfWorkloadHintSink.RESULT_NOT_SUPPORTED
                        || code == AdpfWorkloadHintSink.RESULT_PIPE) {
                    assertFalse(sink.isActive());
                }
            } else {
                assertEquals(0, sink.getDispatchedHintCount());
            }

            listView.setWorkloadHintSink(null);
            assertNull(listView.getWorkloadHintSink());

            sink.close();
            sink.close();
            assertFalse(sink.isActive());

            final int dispatchedAfterClose = sink.getDispatchedHintCount();
            sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.TOUCH_DOWN);
            assertEquals(dispatchedAfterClose, sink.getDispatchedHintCount());
        });
    }

    @Test
    public void adpfGpuWorkloadHintMatchesDeviceApiContract() {
        final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        final Context context = instrumentation.getTargetContext();

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) {
            final AdpfWorkloadHintSink sink = AdpfWorkloadHintSink.create();
            assertFalse(sink.isActive());
            sink.notifyGpuWorkloadIncrease(true, 16_000_000L);
            assertEquals(0, sink.getDispatchedHintCount());
            assertEquals(0, sink.getGpuDispatchedHintCount());
            assertEquals(0, sink.getGpuAcceptedHintCount());
            assertFalse(AdpfNativeBridge.wasNativeLibraryLoadAttemptedForTest());
            sink.close();
            return;
        }

        instrumentation.runOnMainSync(new Api36GpuProbe(context));
    }

    private static final class Api36GpuProbe implements Runnable {
        private final Context mContext;

        Api36GpuProbe(final Context context) {
            mContext = context;
        }

        @Override
        public void run() {
            final AdpfWorkloadHintSink sink = AdpfWorkloadHintSink.create();
            final ListView<?> listView = new ListView<>(mContext);
            assertFalse(listView.isGpuWorkloadHintsEnabled());
            listView.setGpuWorkloadHintsEnabled(true);
            assertTrue(listView.isGpuWorkloadHintsEnabled());
            listView.setWorkloadHintSink(sink);

            final boolean active = sink.isActive();
            sink.notifyGpuWorkloadIncrease(true, 16_000_000L);
            if (active) {
                assertEquals(1, sink.getGpuDispatchedHintCount());
            } else {
                assertEquals(0, sink.getGpuDispatchedHintCount());
            }

            listView.setWorkloadHintSink(null);
            sink.close();
            final int afterClose = sink.getGpuDispatchedHintCount();
            sink.notifyGpuWorkloadIncrease(true, 16_000_000L);
            assertEquals(afterClose, sink.getGpuDispatchedHintCount());
        }
    }
}
