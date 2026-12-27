// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.adpf;

import mobi.parchment.widget.adapterview.WorkloadHintSink;

/** Package-private JNI bridge and test seam for {@code libparchment_adpf.so}. */
final class AdpfNativeBridge {

    static final int REASON_TOUCH_DOWN = 0;
    static final int REASON_FLING_START = 1;
    static final int REASON_PROGRAMMATIC_JUMP = 2;
    static final int REASON_GPU_BURST = 3;

    private static final String LIBRARY_NAME = "parchment_adpf";
    private static final Object LOAD_LOCK = new Object();

    private static volatile boolean sLoadAttempted;
    private static volatile boolean sLibraryLoaded;
    private static volatile Ops sOpsOverride;

    interface Ops {
        boolean isSupported();

        long createSessionForCurrentThread(long initialTargetWorkDurationNanos);

        int notifyWorkloadIncrease(long sessionHandle, boolean cpu, boolean gpu, int reasonCode);

        void closeSession(long sessionHandle);
    }

    private static final Ops NATIVE_OPS =
            new Ops() {
                @Override
                public boolean isSupported() {
                    if (!ensureLibraryLoaded()) {
                        return false;
                    }
                    try {
                        return nativeIsSupported();
                    } catch (final UnsatisfiedLinkError ignored) {
                        return false;
                    }
                }

                @Override
                public long createSessionForCurrentThread(
                        final long initialTargetWorkDurationNanos) {
                    if (!ensureLibraryLoaded()) {
                        return 0L;
                    }
                    try {
                        return nativeCreateSessionForCurrentThread(initialTargetWorkDurationNanos);
                    } catch (final UnsatisfiedLinkError ignored) {
                        return 0L;
                    }
                }

                @Override
                public int notifyWorkloadIncrease(
                        final long sessionHandle,
                        final boolean cpu,
                        final boolean gpu,
                        final int reasonCode) {
                    if (!ensureLibraryLoaded()) {
                        return AdpfWorkloadHintSink.RESULT_UNAVAILABLE;
                    }
                    try {
                        return nativeNotifyWorkloadIncrease(sessionHandle, cpu, gpu, reasonCode);
                    } catch (final UnsatisfiedLinkError ignored) {
                        return AdpfWorkloadHintSink.RESULT_UNAVAILABLE;
                    }
                }

                @Override
                public void closeSession(final long sessionHandle) {
                    if (!ensureLibraryLoaded()) {
                        return;
                    }
                    try {
                        nativeCloseSession(sessionHandle);
                    } catch (final UnsatisfiedLinkError ignored) {
                        // Best-effort teardown when native symbols are unavailable.
                    }
                }
            };

    private AdpfNativeBridge() {}

    static Ops ops() {
        final Ops override = sOpsOverride;
        return override != null ? override : NATIVE_OPS;
    }

    static int toReasonCode(final WorkloadHintSink.Reason reason) {
        switch (reason) {
            case TOUCH_DOWN:
                return REASON_TOUCH_DOWN;
            case FLING_START:
                return REASON_FLING_START;
            case PROGRAMMATIC_JUMP:
                return REASON_PROGRAMMATIC_JUMP;
            default:
                throw new IllegalArgumentException("Unsupported workload hint reason: " + reason);
        }
    }

    static void setOpsForTest(final Ops ops) {
        sOpsOverride = ops;
    }

    static boolean wasNativeLibraryLoadAttemptedForTest() {
        synchronized (LOAD_LOCK) {
            return sLoadAttempted;
        }
    }

    static void resetNativeLoadStateForTest() {
        synchronized (LOAD_LOCK) {
            sLoadAttempted = false;
            sLibraryLoaded = false;
        }
    }

    private static boolean ensureLibraryLoaded() {
        if (sLoadAttempted) {
            return sLibraryLoaded;
        }
        synchronized (LOAD_LOCK) {
            if (!sLoadAttempted) {
                boolean loaded;
                try {
                    System.loadLibrary(LIBRARY_NAME);
                    loaded = true;
                } catch (final UnsatisfiedLinkError | SecurityException ignored) {
                    loaded = false;
                }
                sLibraryLoaded = loaded;
                sLoadAttempted = true;
            }
            return sLibraryLoaded;
        }
    }

    private static native boolean nativeIsSupported();

    private static native long nativeCreateSessionForCurrentThread(
            long initialTargetWorkDurationNanos);

    private static native int nativeNotifyWorkloadIncrease(
            long sessionHandle, boolean cpu, boolean gpu, int reasonCode);

    private static native void nativeCloseSession(long sessionHandle);
}
