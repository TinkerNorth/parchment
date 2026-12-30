// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.content.ContentResolver;
import android.content.Context;
import android.os.Build;
import android.os.Debug;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Display;
import android.view.View;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Locale;

final class BenchmarkTelemetry {
    static final String ENV_HOST_JVM = "host-jvm";
    static final String ENV_EMULATOR = "emulator";
    static final String ENV_PHYSICAL_HARDWARE = "physical-hardware";

    private static final double NANOS_PER_MILLISECOND = 1_000_000.0;
    private static final String ART_BYTES_ALLOCATED_STAT = "art.gc.bytes-allocated";
    private static final String MANAGEMENT_FACTORY_CLASS = "java.lang.management.ManagementFactory";
    private static final String SUN_THREAD_BEAN_CLASS = "com.sun.management.ThreadMXBean";
    private static final int INITIAL_STEP_CAPACITY = 128;

    private BenchmarkTelemetry() {}

    static String detectEnvironment() {
        final String fingerprint = Build.FINGERPRINT;
        final String model = Build.MODEL;
        final String hardware = Build.HARDWARE;
        final String product = Build.PRODUCT;
        final String vmName = System.getProperty("java.vm.name");
        return classifyEnvironment(fingerprint, model, hardware, product, vmName);
    }

    static String classifyEnvironment(
            final String rawFingerprint,
            final String rawModel,
            final String rawHardware,
            final String rawProduct,
            final String rawVmName) {
        final String fingerprint = safeLower(rawFingerprint);
        final String model = safeLower(rawModel);
        final String hardware = safeLower(rawHardware);
        final String product = safeLower(rawProduct);
        final String vmName = safeLower(rawVmName);
        final boolean isRobolectric =
                fingerprint.contains("robolectric") || model.contains("robolectric");
        final boolean isDalvikOrArt = vmName.contains("dalvik") || vmName.contains("art");
        if (isRobolectric || !isDalvikOrArt) {
            return ENV_HOST_JVM;
        }
        final boolean isEmulator =
                fingerprint.startsWith("generic")
                        || fingerprint.contains("emu")
                        || model.contains("emulator")
                        || model.contains("sdk_gphone")
                        || model.contains("android sdk built for")
                        || hardware.contains("ranchu")
                        || hardware.contains("goldfish")
                        || product.contains("sdk");
        if (isEmulator) {
            return ENV_EMULATOR;
        }
        return ENV_PHYSICAL_HARDWARE;
    }

    static String deviceModel() {
        final String model = Build.MODEL;
        if (model == null || model.isEmpty()) {
            return "unknown";
        }
        return model;
    }

    static int sdkInt() {
        return Build.VERSION.SDK_INT;
    }

    static int targetSdk(final Context context) {
        return context.getApplicationInfo().targetSdkVersion;
    }

    /** A 60 Hz mode can be represented one float step above 60 by Android's vsync clock. */
    static boolean isTvRateAllowed(final float vote, final float panelHz) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            return false;
        }
        if (vote == Math.nextUp(60f)) {
            return vote == panelHz;
        }
        return vote > View.REQUESTED_FRAME_RATE_CATEGORY_HIGH && vote <= 60f;
    }

    static Double refreshRateHz(final String environment, final View view) {
        if (ENV_HOST_JVM.equals(environment) || view == null) {
            return null;
        }
        final Display display = view.getDisplay();
        if (display == null) {
            return null;
        }
        final double rate = display.getRefreshRate();
        if (rate <= 0.0) {
            return null;
        }
        return rate;
    }

    static Double animationScale(final String environment, final Context context) {
        if (ENV_HOST_JVM.equals(environment)) {
            return null;
        }
        final ContentResolver resolver = context.getContentResolver();
        final float scale =
                Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1.0f);
        return (double) scale;
    }

    static String thermalStatus(final String environment, final Context context) {
        if (ENV_HOST_JVM.equals(environment)) {
            return null;
        }
        final PowerManager powerManager = context.getSystemService(PowerManager.class);
        if (powerManager == null) {
            return "UNKNOWN";
        }
        final int code = powerManager.getCurrentThermalStatus();
        return thermalStatusName(code);
    }

    static String thermalStatusName(final int statusCode) {
        switch (statusCode) {
            case PowerManager.THERMAL_STATUS_NONE:
                return "NONE";
            case PowerManager.THERMAL_STATUS_LIGHT:
                return "LIGHT";
            case PowerManager.THERMAL_STATUS_MODERATE:
                return "MODERATE";
            case PowerManager.THERMAL_STATUS_SEVERE:
                return "SEVERE";
            case PowerManager.THERMAL_STATUS_CRITICAL:
                return "CRITICAL";
            case PowerManager.THERMAL_STATUS_EMERGENCY:
                return "EMERGENCY";
            case PowerManager.THERMAL_STATUS_SHUTDOWN:
                return "SHUTDOWN";
            default:
                return "UNKNOWN_" + statusCode;
        }
    }

    static Long pssKb(final String environment) {
        if (ENV_HOST_JVM.equals(environment)) {
            return null;
        }
        final long pss = Debug.getPss();
        if (pss <= 0L) {
            return null;
        }
        return pss;
    }

    static Long currentAllocatedBytes(final String environment) {
        if (ENV_HOST_JVM.equals(environment)) {
            return currentHostThreadAllocatedBytes();
        }
        return currentAndroidArtAllocatedBytes();
    }

    static Long allocatedBytesDelta(final Long before, final Long after) {
        if (before == null || after == null) {
            return null;
        }
        return Math.max(0L, after - before);
    }

    private static Long currentHostThreadAllocatedBytes() {
        try {
            final Class<?> factoryClass = Class.forName(MANAGEMENT_FACTORY_CLASS);
            final Method getThreadBean = factoryClass.getMethod("getThreadMXBean");
            final Object bean = getThreadBean.invoke(null);
            if (bean == null) {
                return null;
            }
            final Class<?> sunThreadBeanClass = Class.forName(SUN_THREAD_BEAN_CLASS);
            if (!sunThreadBeanClass.isInstance(bean)) {
                return null;
            }
            final Method getCurrentAllocated =
                    sunThreadBeanClass.getMethod("getCurrentThreadAllocatedBytes");
            final Object value = getCurrentAllocated.invoke(bean);
            if (value instanceof Long) {
                final long bytes = ((Long) value).longValue();
                return bytes >= 0L ? bytes : null;
            }
            return null;
        } catch (final ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    private static Long currentAndroidArtAllocatedBytes() {
        final String raw = Debug.getRuntimeStat(ART_BYTES_ALLOCATED_STAT);
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        try {
            final long parsed = Long.parseLong(raw);
            return parsed >= 0L ? parsed : null;
        } catch (final NumberFormatException ignored) {
            return null;
        }
    }

    static long heapUsedBytes() {
        final Runtime runtime = Runtime.getRuntime();
        final long total = runtime.totalMemory();
        final long free = runtime.freeMemory();
        return Math.max(0L, total - free);
    }

    static double nanosToMs(final long nanos) {
        return nanos / NANOS_PER_MILLISECOND;
    }

    static double percentileMs(final long[] samplesNanos, final int count, final double quantile) {
        if (count <= 0) {
            return 0.0;
        }
        final long[] copy = Arrays.copyOf(samplesNanos, count);
        Arrays.sort(copy);
        final int rank = (int) Math.ceil(count * quantile);
        final int boundedIndex = Math.max(0, Math.min(count - 1, rank - 1));
        return nanosToMs(copy[boundedIndex]);
    }

    private static String safeLower(final String value) {
        if (value == null) {
            return "";
        }
        return value.toLowerCase(Locale.US);
    }

    static final class StepTimer {
        private long[] mStepsNanos = new long[INITIAL_STEP_CAPACITY];
        private int mCount;

        void record(final long durationNanos) {
            if (mCount == mStepsNanos.length) {
                mStepsNanos = Arrays.copyOf(mStepsNanos, mStepsNanos.length * 2);
            }
            mStepsNanos[mCount] = Math.max(0L, durationNanos);
            mCount++;
        }

        int count() {
            return mCount;
        }

        double p50Ms() {
            return percentileMs(mStepsNanos, mCount, 0.50);
        }

        double p95Ms() {
            return percentileMs(mStepsNanos, mCount, 0.95);
        }

        double p99Ms() {
            return percentileMs(mStepsNanos, mCount, 0.99);
        }
    }
}
