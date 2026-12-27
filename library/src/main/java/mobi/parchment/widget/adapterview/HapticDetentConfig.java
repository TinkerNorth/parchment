// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import androidx.annotation.NonNull;

/**
 * Immutable configuration governing velocity-aware, cooldown-throttled tactile detents in {@link
 * HapticDetentController}.
 */
public final class HapticDetentConfig {

    /** Default minimum interval between consecutive detents in milliseconds ({@code 28L}). */
    public static final long DEFAULT_MIN_INTERVAL_MS = 28L;

    /**
     * Default maximum scroll/scrub speed in pixels per second above which tick detents are
     * suppressed ({@code 4500f}).
     */
    public static final float DEFAULT_MAX_VELOCITY_PX_PER_SEC = 4500f;

    private static final HapticDetentConfig DEFAULTS = new Builder().build();
    private static final HapticDetentConfig DISABLED = new Builder().setEnabled(false).build();

    private final boolean mEnabled;
    private final long mMinIntervalMs;
    private final float mMaxVelocityPxPerSec;
    private final boolean mSnapTickEnabled;
    private final boolean mScrubTickEnabled;
    private final boolean mGestureDetentsEnabled;

    private HapticDetentConfig(@NonNull final Builder builder) {
        mEnabled = builder.mEnabled;
        mMinIntervalMs = builder.mMinIntervalMs;
        mMaxVelocityPxPerSec = builder.mMaxVelocityPxPerSec;
        mSnapTickEnabled = builder.mSnapTickEnabled;
        mScrubTickEnabled = builder.mScrubTickEnabled;
        mGestureDetentsEnabled = builder.mGestureDetentsEnabled;
    }

    /**
     * Returns the default enabled haptic detent configuration.
     *
     * @return immutable default configuration
     */
    @NonNull
    public static HapticDetentConfig defaults() {
        return DEFAULTS;
    }

    /**
     * Returns an immutable configuration with all haptic detents disabled.
     *
     * @return disabled configuration
     */
    @NonNull
    public static HapticDetentConfig disabled() {
        return DISABLED;
    }

    /**
     * Returns whether haptic detents are globally enabled.
     *
     * @return {@code true} when haptics are enabled
     */
    public boolean isEnabled() {
        return mEnabled;
    }

    /**
     * Returns the minimum cooldown interval in milliseconds between consecutive detents.
     *
     * @return nonnegative cooldown interval in milliseconds
     */
    public long getMinIntervalMs() {
        return mMinIntervalMs;
    }

    /**
     * Returns the maximum speed in pixels per second above which {@link HapticDetentType#SNAP_TICK}
     * and {@link HapticDetentType#SCRUB_TICK} detents are suppressed.
     *
     * @return nonnegative finite velocity limit in pixels per second
     */
    public float getMaxVelocityPxPerSec() {
        return mMaxVelocityPxPerSec;
    }

    /**
     * Returns whether {@link HapticDetentType#SNAP_TICK} detents are enabled.
     *
     * @return {@code true} if snap tick detents are enabled
     */
    public boolean isSnapTickEnabled() {
        return mSnapTickEnabled;
    }

    /**
     * Returns whether {@link HapticDetentType#SCRUB_TICK} detents are enabled.
     *
     * @return {@code true} if scrub tick detents are enabled
     */
    public boolean isScrubTickEnabled() {
        return mScrubTickEnabled;
    }

    /**
     * Returns whether gesture detents ({@link HapticDetentType#DRAG_START}, {@link
     * HapticDetentType#SWIPE_THRESHOLD}, {@link HapticDetentType#CONFIRM}, and {@link
     * HapticDetentType#REJECT}) are enabled.
     *
     * @return {@code true} if gesture detents are enabled
     */
    public boolean isGestureDetentsEnabled() {
        return mGestureDetentsEnabled;
    }

    @Override
    public boolean equals(final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof HapticDetentConfig)) {
            return false;
        }
        final HapticDetentConfig that = (HapticDetentConfig) other;
        return mEnabled == that.mEnabled
                && mMinIntervalMs == that.mMinIntervalMs
                && Float.compare(that.mMaxVelocityPxPerSec, mMaxVelocityPxPerSec) == 0
                && mSnapTickEnabled == that.mSnapTickEnabled
                && mScrubTickEnabled == that.mScrubTickEnabled
                && mGestureDetentsEnabled == that.mGestureDetentsEnabled;
    }

    @Override
    public int hashCode() {
        int result = mEnabled ? 1 : 0;
        result = 31 * result + (int) (mMinIntervalMs ^ (mMinIntervalMs >>> 32));
        result = 31 * result + Float.floatToIntBits(mMaxVelocityPxPerSec);
        result = 31 * result + (mSnapTickEnabled ? 1 : 0);
        result = 31 * result + (mScrubTickEnabled ? 1 : 0);
        result = 31 * result + (mGestureDetentsEnabled ? 1 : 0);
        return result;
    }

    @NonNull
    @Override
    public String toString() {
        return "HapticDetentConfig{enabled="
                + mEnabled
                + ", minIntervalMs="
                + mMinIntervalMs
                + ", maxVelocityPxPerSec="
                + mMaxVelocityPxPerSec
                + ", snapTickEnabled="
                + mSnapTickEnabled
                + ", scrubTickEnabled="
                + mScrubTickEnabled
                + ", gestureDetentsEnabled="
                + mGestureDetentsEnabled
                + '}';
    }

    /** Builder for immutable {@link HapticDetentConfig} instances. */
    public static final class Builder {
        private boolean mEnabled = true;
        private long mMinIntervalMs = DEFAULT_MIN_INTERVAL_MS;
        private float mMaxVelocityPxPerSec = DEFAULT_MAX_VELOCITY_PX_PER_SEC;
        private boolean mSnapTickEnabled = true;
        private boolean mScrubTickEnabled = true;
        private boolean mGestureDetentsEnabled = true;

        /** Creates a builder initialized with default values. */
        public Builder() {}

        /**
         * Enables or disables all haptic detents.
         *
         * @param enabled {@code true} to enable haptics, {@code false} to disable
         * @return this builder
         */
        @NonNull
        public Builder setEnabled(final boolean enabled) {
            mEnabled = enabled;
            return this;
        }

        /**
         * Sets the minimum cooldown interval in milliseconds between consecutive detents.
         *
         * @param minIntervalMs nonnegative interval in milliseconds
         * @return this builder
         * @throws IllegalArgumentException if {@code minIntervalMs < 0}
         */
        @NonNull
        public Builder setMinIntervalMs(final long minIntervalMs) {
            if (minIntervalMs < 0L) {
                throw new IllegalArgumentException("minIntervalMs must be >= 0");
            }
            mMinIntervalMs = minIntervalMs;
            return this;
        }

        /**
         * Sets the maximum velocity in pixels per second above which tick detents are skipped.
         *
         * @param maxVelocityPxPerSec nonnegative finite velocity limit in pixels per second
         * @return this builder
         * @throws IllegalArgumentException if {@code maxVelocityPxPerSec} is negative or non-finite
         */
        @NonNull
        public Builder setMaxVelocityPxPerSec(final float maxVelocityPxPerSec) {
            if (!Float.isFinite(maxVelocityPxPerSec) || maxVelocityPxPerSec < 0f) {
                throw new IllegalArgumentException("maxVelocityPxPerSec must be finite and >= 0");
            }
            mMaxVelocityPxPerSec = maxVelocityPxPerSec;
            return this;
        }

        /**
         * Enables or disables {@link HapticDetentType#SNAP_TICK} detents.
         *
         * @param enabled {@code true} to emit snap ticks
         * @return this builder
         */
        @NonNull
        public Builder setSnapTickEnabled(final boolean enabled) {
            mSnapTickEnabled = enabled;
            return this;
        }

        /**
         * Enables or disables {@link HapticDetentType#SCRUB_TICK} detents.
         *
         * @param enabled {@code true} to emit scrub ticks
         * @return this builder
         */
        @NonNull
        public Builder setScrubTickEnabled(final boolean enabled) {
            mScrubTickEnabled = enabled;
            return this;
        }

        /**
         * Enables or disables gesture detents (drag start, swipe threshold, confirm, and reject).
         *
         * @param enabled {@code true} to emit gesture detents
         * @return this builder
         */
        @NonNull
        public Builder setGestureDetentsEnabled(final boolean enabled) {
            mGestureDetentsEnabled = enabled;
            return this;
        }

        /**
         * Validates settings and builds an immutable {@link HapticDetentConfig}.
         *
         * @return immutable configuration instance
         */
        @NonNull
        public HapticDetentConfig build() {
            if (mMinIntervalMs < 0L) {
                throw new IllegalArgumentException("minIntervalMs must be >= 0");
            }
            if (!Float.isFinite(mMaxVelocityPxPerSec) || mMaxVelocityPxPerSec < 0f) {
                throw new IllegalArgumentException("maxVelocityPxPerSec must be finite and >= 0");
            }
            return new HapticDetentConfig(this);
        }
    }
}
