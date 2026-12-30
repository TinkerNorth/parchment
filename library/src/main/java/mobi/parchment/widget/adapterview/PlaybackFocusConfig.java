// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import androidx.annotation.NonNull;
import java.util.Objects;

/**
 * Immutable configuration for {@link ActivePlaybackFocusController} single-winner autoplay focus
 * selection.
 */
public final class PlaybackFocusConfig {

    /** Default minimum visible item area fraction required for eligibility ({@code 0.6f}). */
    public static final float DEFAULT_MIN_VISIBLE_FRACTION = 0.6f;

    /** Default target focus line along the visible viewport ({@code 0.5f}, viewport center). */
    public static final float DEFAULT_TARGET_FOCUS_FRACTION = 0.5f;

    /**
     * Default maximum scroll speed in pixels per second before suppressing switches ({@code
     * 1500f}).
     */
    public static final float DEFAULT_MAX_SCROLL_VELOCITY_PX_PER_SEC = 1500f;

    /** Default dwell duration in milliseconds before committing a new winner ({@code 150L}). */
    public static final long DEFAULT_DWELL_MILLIS = 150L;

    /**
     * Default normalized hysteresis advantage granted to the currently active item ({@code 0.15f}).
     */
    public static final float DEFAULT_HYSTERESIS_FRACTION = 0.15f;

    /**
     * Default preference for prioritizing the View-focused child in non-touch mode ({@code true}).
     */
    public static final boolean DEFAULT_PREFER_FOCUSED_ITEM = true;

    private static final PlaybackFocusConfig DEFAULTS = new Builder().build();

    private final float mMinVisibleFraction;
    private final float mTargetFocusFraction;
    private final float mMaxScrollVelocityPxPerSec;
    private final long mDwellMillis;
    private final float mHysteresisFraction;
    private final boolean mPreferFocusedItem;

    private PlaybackFocusConfig(@NonNull final Builder builder) {
        mMinVisibleFraction = builder.mMinVisibleFraction;
        mTargetFocusFraction = builder.mTargetFocusFraction;
        mMaxScrollVelocityPxPerSec = builder.mMaxScrollVelocityPxPerSec;
        mDwellMillis = builder.mDwellMillis;
        mHysteresisFraction = builder.mHysteresisFraction;
        mPreferFocusedItem = builder.mPreferFocusedItem;
    }

    /**
     * Returns the default immutable {@link PlaybackFocusConfig} instance.
     *
     * @return default configuration
     */
    @NonNull
    public static PlaybackFocusConfig defaults() {
        return DEFAULTS;
    }

    /**
     * Returns the minimum visible area fraction in {@code (0, 1]} required for a child to qualify
     * for active playback.
     *
     * @return minimum visible fraction in {@code (0, 1]}
     */
    public float getMinVisibleFraction() {
        return mMinVisibleFraction;
    }

    /**
     * Returns the target focus line along the visible viewport's primary scroll axis in {@code [0,
     * 1]}, where {@code 0} is the leading edge, {@code 0.5} is the center, and {@code 1} is the
     * trailing edge.
     *
     * @return target focus fraction in {@code [0, 1]}
     */
    public float getTargetFocusFraction() {
        return mTargetFocusFraction;
    }

    /**
     * Returns the maximum absolute scroll velocity in pixels per second above which switching to a
     * new active playback item is suppressed.
     *
     * @return nonnegative velocity threshold in pixels per second
     */
    public float getMaxScrollVelocityPxPerSec() {
        return mMaxScrollVelocityPxPerSec;
    }

    /**
     * Returns the continuous dwell duration in milliseconds that a new winning candidate must hold
     * focus before becoming active.
     *
     * @return nonnegative dwell duration in milliseconds
     */
    public long getDwellMillis() {
        return mDwellMillis;
    }

    /**
     * Returns the normalized viewport-distance advantage in {@code [0, 1]} applied to the currently
     * active item to prevent rapid flip-flopping between nearly equidistant items.
     *
     * @return hysteresis fraction in {@code [0, 1]}
     */
    public float getHysteresisFraction() {
        return mHysteresisFraction;
    }

    /**
     * Returns whether an eligible visible View-focused child is preferred over purely geometric
     * distance when the host is in non-touch mode (such as Android TV D-pad navigation).
     *
     * @return {@code true} to prefer the focused item in non-touch mode
     */
    public boolean isPreferFocusedItem() {
        return mPreferFocusedItem;
    }

    @Override
    public boolean equals(final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof PlaybackFocusConfig)) {
            return false;
        }
        final PlaybackFocusConfig that = (PlaybackFocusConfig) other;
        return Float.compare(that.mMinVisibleFraction, mMinVisibleFraction) == 0
                && Float.compare(that.mTargetFocusFraction, mTargetFocusFraction) == 0
                && Float.compare(that.mMaxScrollVelocityPxPerSec, mMaxScrollVelocityPxPerSec) == 0
                && mDwellMillis == that.mDwellMillis
                && Float.compare(that.mHysteresisFraction, mHysteresisFraction) == 0
                && mPreferFocusedItem == that.mPreferFocusedItem;
    }

    @Override
    public int hashCode() {
        int result = Float.floatToIntBits(mMinVisibleFraction);
        result = 31 * result + Float.floatToIntBits(mTargetFocusFraction);
        result = 31 * result + Float.floatToIntBits(mMaxScrollVelocityPxPerSec);
        result = 31 * result + (int) (mDwellMillis ^ (mDwellMillis >>> 32));
        result = 31 * result + Float.floatToIntBits(mHysteresisFraction);
        result = 31 * result + (mPreferFocusedItem ? 1 : 0);
        return result;
    }

    @NonNull
    @Override
    public String toString() {
        return "PlaybackFocusConfig{minVisibleFraction="
                + mMinVisibleFraction
                + ", targetFocusFraction="
                + mTargetFocusFraction
                + ", maxScrollVelocityPxPerSec="
                + mMaxScrollVelocityPxPerSec
                + ", dwellMillis="
                + mDwellMillis
                + ", hysteresisFraction="
                + mHysteresisFraction
                + ", preferFocusedItem="
                + mPreferFocusedItem
                + '}';
    }

    /** Builder for immutable {@link PlaybackFocusConfig} instances. */
    public static final class Builder {
        private float mMinVisibleFraction = DEFAULT_MIN_VISIBLE_FRACTION;
        private float mTargetFocusFraction = DEFAULT_TARGET_FOCUS_FRACTION;
        private float mMaxScrollVelocityPxPerSec = DEFAULT_MAX_SCROLL_VELOCITY_PX_PER_SEC;
        private long mDwellMillis = DEFAULT_DWELL_MILLIS;
        private float mHysteresisFraction = DEFAULT_HYSTERESIS_FRACTION;
        private boolean mPreferFocusedItem = DEFAULT_PREFER_FOCUSED_ITEM;

        /** Creates a builder initialized with default values. */
        public Builder() {}

        /**
         * Creates a builder initialized from an existing configuration.
         *
         * @param source non-null source configuration
         * @throws NullPointerException if {@code source} is {@code null}
         */
        public Builder(@NonNull final PlaybackFocusConfig source) {
            Objects.requireNonNull(source, "source");
            mMinVisibleFraction = source.getMinVisibleFraction();
            mTargetFocusFraction = source.getTargetFocusFraction();
            mMaxScrollVelocityPxPerSec = source.getMaxScrollVelocityPxPerSec();
            mDwellMillis = source.getDwellMillis();
            mHysteresisFraction = source.getHysteresisFraction();
            mPreferFocusedItem = source.isPreferFocusedItem();
        }

        /**
         * Sets the minimum visible area fraction in {@code (0, 1]} required for eligibility.
         *
         * @param fraction finite value in {@code (0, 1]}
         * @return this builder
         * @throws IllegalArgumentException if {@code fraction} is outside {@code (0, 1]}
         */
        @NonNull
        public Builder minVisibleFraction(final float fraction) {
            if (!Float.isFinite(fraction) || fraction <= 0f || fraction > 1f) {
                throw new IllegalArgumentException("minVisibleFraction must be in (0, 1]");
            }
            mMinVisibleFraction = fraction;
            return this;
        }

        /**
         * Sets the target focus line fraction in {@code [0, 1]} along the visible viewport.
         *
         * @param fraction finite value in {@code [0, 1]}
         * @return this builder
         * @throws IllegalArgumentException if {@code fraction} is outside {@code [0, 1]}
         */
        @NonNull
        public Builder targetFocusFraction(final float fraction) {
            if (!Float.isFinite(fraction) || fraction < 0f || fraction > 1f) {
                throw new IllegalArgumentException("targetFocusFraction must be in [0, 1]");
            }
            mTargetFocusFraction = fraction;
            return this;
        }

        /**
         * Sets the maximum scroll speed in pixels per second before suppressing active switches.
         *
         * @param velocityPxPerSec nonnegative finite velocity threshold in pixels per second
         * @return this builder
         * @throws IllegalArgumentException if {@code velocityPxPerSec} is negative or non-finite
         */
        @NonNull
        public Builder maxScrollVelocityPxPerSec(final float velocityPxPerSec) {
            if (!Float.isFinite(velocityPxPerSec) || velocityPxPerSec < 0f) {
                throw new IllegalArgumentException(
                        "maxScrollVelocityPxPerSec must be finite and nonnegative");
            }
            mMaxScrollVelocityPxPerSec = velocityPxPerSec;
            return this;
        }

        /**
         * Sets the continuous dwell duration in milliseconds before committing a new winner.
         *
         * @param dwellMillis nonnegative dwell duration in milliseconds
         * @return this builder
         * @throws IllegalArgumentException if {@code dwellMillis} is negative
         */
        @NonNull
        public Builder dwellMillis(final long dwellMillis) {
            if (dwellMillis < 0L) {
                throw new IllegalArgumentException("dwellMillis must be nonnegative");
            }
            mDwellMillis = dwellMillis;
            return this;
        }

        /**
         * Sets the normalized hysteresis advantage in {@code [0, 1]} favoring the currently active
         * item.
         *
         * @param fraction finite value in {@code [0, 1]}
         * @return this builder
         * @throws IllegalArgumentException if {@code fraction} is outside {@code [0, 1]}
         */
        @NonNull
        public Builder hysteresisFraction(final float fraction) {
            if (!Float.isFinite(fraction) || fraction < 0f || fraction > 1f) {
                throw new IllegalArgumentException("hysteresisFraction must be in [0, 1]");
            }
            mHysteresisFraction = fraction;
            return this;
        }

        /**
         * Sets whether an eligible visible View-focused child should be preferred as the playback
         * winner in non-touch mode (for example on Android TV D-pad grids). Defaults to {@link
         * #DEFAULT_PREFER_FOCUSED_ITEM}.
         *
         * @param preferFocusedItem {@code true} to prefer the focused child in non-touch mode
         * @return this builder
         */
        @NonNull
        public Builder preferFocusedItem(final boolean preferFocusedItem) {
            mPreferFocusedItem = preferFocusedItem;
            return this;
        }

        /**
         * Builds an immutable {@link PlaybackFocusConfig}.
         *
         * @return configured immutable {@link PlaybackFocusConfig}
         */
        @NonNull
        public PlaybackFocusConfig build() {
            return new PlaybackFocusConfig(this);
        }
    }
}
