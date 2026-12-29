// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;

import android.animation.ValueAnimator;
import android.app.Instrumentation;
import android.content.ContentResolver;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.provider.Settings;
import androidx.annotation.RequiresApi;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.IOException;
import java.io.InputStream;
import org.junit.rules.TestRule;
import org.junit.runner.Description;
import org.junit.runners.model.Statement;

/**
 * Shared JUnit {@link TestRule} that enforces an explicit {@link
 * Settings.Global#ANIMATOR_DURATION_SCALE} for the duration of an instrumented test (preventing CI
 * {@code disable-animations: true} from silently bypassing animation-gated assertions) and
 * unconditionally restores the prior scale in {@code finally}.
 */
public final class AnimatorScaleRule implements TestRule {

    /** Default synchronization timeout waiting for provider and {@link ValueAnimator} updates. */
    public static final long DEFAULT_TIMEOUT_MS = 8_000L;

    private static final long POLL_INTERVAL_MS = 20L;
    private static final float SCALE_EPSILON = 0.001f;

    private final float mTargetScale;
    private final long mTimeoutMs;

    /** Creates a rule that enables normal system animations ({@code scale = 1f}). */
    public AnimatorScaleRule() {
        this(1f, DEFAULT_TIMEOUT_MS);
    }

    /**
     * Creates a rule enforcing {@code targetScale} while the test executes.
     *
     * @param targetScale desired non-negative {@code animator_duration_scale}
     */
    public AnimatorScaleRule(final float targetScale) {
        this(targetScale, DEFAULT_TIMEOUT_MS);
    }

    /**
     * Creates a rule enforcing {@code targetScale} with an explicit synchronization timeout.
     *
     * @param targetScale desired non-negative {@code animator_duration_scale}
     * @param timeoutMs positive synchronization timeout in milliseconds
     */
    public AnimatorScaleRule(final float targetScale, final long timeoutMs) {
        if (Float.isNaN(targetScale) || targetScale < 0f) {
            throw new IllegalArgumentException("targetScale must be non-negative: " + targetScale);
        }
        if (timeoutMs <= 0L) {
            throw new IllegalArgumentException("timeoutMs must be positive: " + timeoutMs);
        }
        mTargetScale = targetScale;
        mTimeoutMs = timeoutMs;
    }

    @Override
    public Statement apply(final Statement base, final Description description) {
        return new ScaledStatement(base, mTargetScale, mTimeoutMs);
    }

    /**
     * Sets {@code settings put global animator_duration_scale} via {@link android.app.UiAutomation}
     * and awaits propagation to both {@link Settings.Global} and {@link ValueAnimator}.
     */
    public static void setAndAwaitScale(final float scale, final long timeoutMs)
            throws IOException {
        final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        final ContentResolver resolver = instrumentation.getTargetContext().getContentResolver();
        writeAnimatorScale(instrumentation, formatScale(scale));
        awaitAnimatorDurationScale(resolver, scale, timeoutMs);
    }

    /** Polls {@link Settings.Global#ANIMATOR_DURATION_SCALE} until it matches {@code expected}. */
    public static void awaitAnimatorDurationScale(
            final ContentResolver resolver, final float expected, final long timeoutMs) {
        final long deadline = SystemClock.uptimeMillis() + timeoutMs;
        final boolean expectEnabled = expected > 0f;
        float actual = readAnimatorScale(resolver);
        while ((Math.abs(actual - expected) > SCALE_EPSILON
                        || !animatorsEnabledMatches(expectEnabled))
                && SystemClock.uptimeMillis() < deadline) {
            SystemClock.sleep(POLL_INTERVAL_MS);
            actual = readAnimatorScale(resolver);
        }
        assertEquals(
                "Timed out waiting for animator_duration_scale == " + expected,
                expected,
                actual,
                SCALE_EPSILON);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            assertEquals(
                    "Timed out waiting for ValueAnimator.areAnimatorsEnabled() == " + expectEnabled,
                    expectEnabled,
                    Api26Animators.areEnabled());
        }
    }

    private static boolean animatorsEnabledMatches(final boolean expected) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            return Api26Animators.areEnabled() == expected;
        }
        return true;
    }

    private static float readAnimatorScale(final ContentResolver resolver) {
        return Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
    }

    private static String formatScale(final float scale) {
        if (scale == 0f) {
            return "0";
        }
        if (scale == 1f) {
            return "1";
        }
        return Float.toString(scale);
    }

    private static float parseScale(final String raw, final float fallback) {
        if (raw == null || raw.isEmpty()) {
            return fallback;
        }
        try {
            return Float.parseFloat(raw);
        } catch (final NumberFormatException ignored) {
            return fallback;
        }
    }

    private static void writeAnimatorScale(
            final Instrumentation instrumentation, final String value) throws IOException {
        final ParcelFileDescriptor pfd =
                instrumentation
                        .getUiAutomation()
                        .executeShellCommand(
                                "settings put global animator_duration_scale " + value);
        try (InputStream stream = new ParcelFileDescriptor.AutoCloseInputStream(pfd)) {
            while (stream.read() != -1) {
                // Drain command output to guarantee completion before polling Settings.Global.
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private static final class Api26Animators {
        static boolean areEnabled() {
            return ValueAnimator.areAnimatorsEnabled();
        }
    }

    private static final class ScaledStatement extends Statement {
        private final Statement mBase;
        private final float mTargetScale;
        private final long mTimeoutMs;

        ScaledStatement(final Statement base, final float targetScale, final long timeoutMs) {
            mBase = base;
            mTargetScale = targetScale;
            mTimeoutMs = timeoutMs;
        }

        @Override
        public void evaluate() throws Throwable {
            final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
            final ContentResolver resolver =
                    instrumentation.getTargetContext().getContentResolver();
            final String originalRaw =
                    Settings.Global.getString(resolver, Settings.Global.ANIMATOR_DURATION_SCALE);
            final String restoreRaw =
                    originalRaw != null && !originalRaw.isEmpty() ? originalRaw : "1";
            final float restoreNumeric = parseScale(restoreRaw, 1f);
            Throwable primaryFailure = null;
            try {
                writeAnimatorScale(instrumentation, formatScale(mTargetScale));
                awaitAnimatorDurationScale(resolver, mTargetScale, mTimeoutMs);
                mBase.evaluate();
            } catch (final Throwable thrown) {
                primaryFailure = thrown;
                throw thrown;
            } finally {
                try {
                    writeAnimatorScale(instrumentation, restoreRaw);
                    awaitAnimatorDurationScale(resolver, restoreNumeric, mTimeoutMs);
                } catch (final Throwable restoreFailure) {
                    if (primaryFailure != null) {
                        primaryFailure.addSuppressed(restoreFailure);
                    } else {
                        throw restoreFailure;
                    }
                }
            }
        }
    }
}
