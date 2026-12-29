// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.os.Build;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import java.util.Objects;

/**
 * Velocity-aware, cooldown-gated tactile detent dispatcher supporting Android API 21 through 34+.
 *
 * <p>Suppresses rapid tick buzz during high-speed flings, throttles consecutive impulses by {@link
 * HapticDetentConfig#getMinIntervalMs()}, and maps semantic {@link HapticDetentType} values onto
 * the richest platform {@link HapticFeedbackConstants} available on the running Android version.
 */
public final class HapticDetentController {

    interface Clock {
        long nowMs();
    }

    private static final Clock SYSTEM_CLOCK = new UptimeClock();

    private final HapticDetentConfig mConfig;
    private final Clock mClock;
    private final int mSdkInt;
    private boolean mHasTriggered;
    private long mLastTriggerMs;

    /**
     * Creates a haptic detent controller using the supplied configuration and the system uptime
     * clock.
     *
     * @param config non-null immutable detent configuration
     * @throws NullPointerException if {@code config} is {@code null}
     */
    public HapticDetentController(@NonNull final HapticDetentConfig config) {
        this(config, SYSTEM_CLOCK, Build.VERSION.SDK_INT);
    }

    HapticDetentController(@NonNull final HapticDetentConfig config, @NonNull final Clock clock) {
        this(config, clock, Build.VERSION.SDK_INT);
    }

    HapticDetentController(
            @NonNull final HapticDetentConfig config,
            @NonNull final Clock clock,
            final int sdkInt) {
        mConfig = Objects.requireNonNull(config, "config");
        mClock = Objects.requireNonNull(clock, "clock");
        mSdkInt = sdkInt;
    }

    /**
     * Returns the immutable configuration governing this controller.
     *
     * @return active {@link HapticDetentConfig}
     */
    @NonNull
    public HapticDetentConfig getConfig() {
        return mConfig;
    }

    /**
     * Attempts to emit a haptic detent on {@code host} at the supplied instantaneous velocity.
     *
     * <p>Returns {@code false} without invoking {@link View#performHapticFeedback(int)} when the
     * host or type is {@code null}, the host view has haptic feedback disabled ({@link
     * View#isHapticFeedbackEnabled()} is {@code false}), haptics or the detent category are
     * disabled, a tick detent's speed exceeds {@link HapticDetentConfig#getMaxVelocityPxPerSec()},
     * or the cooldown interval since the previous detent has not elapsed.
     *
     * @param host target view on which to perform haptic feedback
     * @param type semantic detent type to emit
     * @param velocityPxPerSec instantaneous scroll or scrub velocity in pixels per second
     * @return {@code true} if the detent passed all gates and triggered feedback
     */
    public boolean trigger(
            @Nullable final View host,
            @Nullable final HapticDetentType type,
            final float velocityPxPerSec) {
        if (host == null
                || type == null
                || !mConfig.isEnabled()
                || !host.isHapticFeedbackEnabled()) {
            return false;
        }
        if (!isCategoryEnabled(type)) {
            return false;
        }
        if (isVelocityGated(type)
                && (!Float.isFinite(velocityPxPerSec)
                        || Math.abs(velocityPxPerSec) > mConfig.getMaxVelocityPxPerSec())) {
            return false;
        }
        final long nowMs = mClock.nowMs();
        if (mHasTriggered
                && nowMs >= mLastTriggerMs
                && (nowMs - mLastTriggerMs) < mConfig.getMinIntervalMs()) {
            return false;
        }
        final int constant = resolveFeedbackConstant(type, mSdkInt);
        if (!host.performHapticFeedback(constant)) {
            return false;
        }
        mHasTriggered = true;
        mLastTriggerMs = nowMs;
        return true;
    }

    /**
     * Attempts to emit a haptic detent on {@code host} with zero velocity.
     *
     * @param host target view on which to perform haptic feedback
     * @param type semantic detent type to emit
     * @return {@code true} if the detent passed all gates and triggered feedback
     */
    public boolean trigger(@Nullable final View host, @Nullable final HapticDetentType type) {
        return trigger(host, type, 0f);
    }

    /** Resets cooldown tracking so the next eligible detent can fire immediately. */
    public void reset() {
        mHasTriggered = false;
        mLastTriggerMs = 0L;
    }

    private boolean isCategoryEnabled(@NonNull final HapticDetentType type) {
        switch (type) {
            case SNAP_TICK:
                return mConfig.isSnapTickEnabled();
            case SCRUB_TICK:
                return mConfig.isScrubTickEnabled();
            case DRAG_START:
            case SWIPE_THRESHOLD:
            case CONFIRM:
            case REJECT:
            default:
                return mConfig.isGestureDetentsEnabled();
        }
    }

    private static boolean isVelocityGated(@NonNull final HapticDetentType type) {
        return type == HapticDetentType.SNAP_TICK || type == HapticDetentType.SCRUB_TICK;
    }

    static int resolveFeedbackConstant(@NonNull final HapticDetentType type, final int sdkInt) {
        if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
                && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return Api34Haptics.constantFor(type);
        }
        if (sdkInt >= Build.VERSION_CODES.R && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return Api30Haptics.constantFor(type);
        }
        switch (type) {
            case SNAP_TICK:
            case SCRUB_TICK:
                return HapticFeedbackConstants.CLOCK_TICK;
            case DRAG_START:
                return HapticFeedbackConstants.LONG_PRESS;
            case SWIPE_THRESHOLD:
            case CONFIRM:
            case REJECT:
            default:
                return HapticFeedbackConstants.VIRTUAL_KEY;
        }
    }

    private static final class UptimeClock implements Clock {
        @Override
        public long nowMs() {
            return SystemClock.uptimeMillis();
        }
    }

    @RequiresApi(30)
    private static final class Api30Haptics {
        private static int constantFor(@NonNull final HapticDetentType type) {
            switch (type) {
                case SNAP_TICK:
                case SCRUB_TICK:
                    return HapticFeedbackConstants.CLOCK_TICK;
                case DRAG_START:
                case SWIPE_THRESHOLD:
                    return HapticFeedbackConstants.GESTURE_START;
                case CONFIRM:
                    return HapticFeedbackConstants.CONFIRM;
                case REJECT:
                default:
                    return HapticFeedbackConstants.REJECT;
            }
        }
    }

    @RequiresApi(34)
    private static final class Api34Haptics {
        private static int constantFor(@NonNull final HapticDetentType type) {
            switch (type) {
                case SNAP_TICK:
                    return HapticFeedbackConstants.SEGMENT_TICK;
                case SCRUB_TICK:
                    return HapticFeedbackConstants.SEGMENT_FREQUENT_TICK;
                case DRAG_START:
                    return HapticFeedbackConstants.GESTURE_START;
                case SWIPE_THRESHOLD:
                    return HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE;
                case CONFIRM:
                    return HapticFeedbackConstants.CONFIRM;
                case REJECT:
                default:
                    return HapticFeedbackConstants.REJECT;
            }
        }
    }
}
