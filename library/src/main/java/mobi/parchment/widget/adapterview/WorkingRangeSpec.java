// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import androidx.annotation.NonNull;
import java.util.Objects;

/**
 * Immutable configuration describing a collection's concentric speculative working ranges and
 * preparation concurrency limits.
 *
 * <p>Distances are expressed in multiples of the padded viewport extent along the scroll axis.
 */
public final class WorkingRangeSpec {
    /** Default leading preload distance in viewport screens ({@code 2.5f}). */
    public static final float DEFAULT_PRELOAD_LEADING_SCREENS = 2.5f;

    /** Default leading display-preparation distance in viewport screens ({@code 1.0f}). */
    public static final float DEFAULT_DISPLAY_LEADING_SCREENS = 1.0f;

    /** Default trailing retention distance in viewport screens ({@code 0.4f}). */
    public static final float DEFAULT_TRAILING_SCREENS = 0.4f;

    /** Default display-list warmup opt-in flag ({@code false}). */
    public static final boolean DEFAULT_DISPLAY_LIST_WARMUP_ENABLED = false;

    /** Default maximum concurrent off-screen item preparations ({@code 6}). */
    public static final int DEFAULT_MAX_CONCURRENT_PREPARATIONS = 6;

    /** Maximum allowed leading preload distance in viewport screens ({@code 8.0f}). */
    public static final float MAX_PRELOAD_LEADING_SCREENS = 8.0f;

    /** Maximum allowed leading display-preparation distance in viewport screens ({@code 4.0f}). */
    public static final float MAX_DISPLAY_LEADING_SCREENS = 4.0f;

    /** Maximum allowed trailing retention distance in viewport screens ({@code 2.0f}). */
    public static final float MAX_TRAILING_SCREENS = 2.0f;

    /** Minimum allowed concurrent preparation cap ({@code 2}). */
    public static final int MIN_CONCURRENT_PREPARATIONS = 2;

    /** Maximum allowed concurrent preparation cap ({@code 16}). */
    public static final int MAX_CONCURRENT_PREPARATIONS = 16;

    /** Default concentric working-range configuration. */
    @NonNull public static final WorkingRangeSpec DEFAULT = new Builder().build();

    private final float mPreloadLeadingScreens;
    private final float mDisplayLeadingScreens;
    private final float mTrailingScreens;
    private final boolean mDisplayListWarmupEnabled;
    private final int mMaxConcurrentPreparations;

    private WorkingRangeSpec(final Builder builder) {
        mPreloadLeadingScreens = builder.mPreloadLeadingScreens;
        mDisplayLeadingScreens = builder.mDisplayLeadingScreens;
        mTrailingScreens = builder.mTrailingScreens;
        mDisplayListWarmupEnabled = builder.mDisplayListWarmupEnabled;
        mMaxConcurrentPreparations = builder.mMaxConcurrentPreparations;
    }

    /**
     * Returns the outer leading preload horizon in viewport screens.
     *
     * @return finite leading preload horizon in {@code [0, 8]}
     */
    public float getPreloadLeadingScreens() {
        return mPreloadLeadingScreens;
    }

    /**
     * Returns the inner leading display-preparation horizon in viewport screens.
     *
     * @return finite leading display horizon in {@code [0, 4]}
     */
    public float getDisplayLeadingScreens() {
        return mDisplayLeadingScreens;
    }

    /**
     * Returns the trailing retention horizon behind the viewport in viewport screens.
     *
     * @return finite trailing horizon in {@code [0, 2]}
     */
    public float getTrailingScreens() {
        return mTrailingScreens;
    }

    /**
     * Returns whether speculative display-list warmup is enabled for prepared views.
     *
     * @return {@code true} when display-list warmup is enabled
     */
    public boolean isDisplayListWarmupEnabled() {
        return mDisplayListWarmupEnabled;
    }

    /**
     * Returns the maximum number of concurrent speculative item preparations permitted.
     *
     * @return concurrency limit in {@code [2, 16]}
     */
    public int getMaxConcurrentPreparations() {
        return mMaxConcurrentPreparations;
    }

    /**
     * Creates a mutable {@link Builder} pre-populated with this configuration's values.
     *
     * @return new builder initialized from this specification
     */
    @NonNull
    public Builder toBuilder() {
        return new Builder(this);
    }

    @Override
    public boolean equals(final Object value) {
        if (this == value) {
            return true;
        }
        if (!(value instanceof WorkingRangeSpec)) {
            return false;
        }
        final WorkingRangeSpec other = (WorkingRangeSpec) value;
        return Float.floatToIntBits(mPreloadLeadingScreens)
                        == Float.floatToIntBits(other.mPreloadLeadingScreens)
                && Float.floatToIntBits(mDisplayLeadingScreens)
                        == Float.floatToIntBits(other.mDisplayLeadingScreens)
                && Float.floatToIntBits(mTrailingScreens)
                        == Float.floatToIntBits(other.mTrailingScreens)
                && mDisplayListWarmupEnabled == other.mDisplayListWarmupEnabled
                && mMaxConcurrentPreparations == other.mMaxConcurrentPreparations;
    }

    @Override
    public int hashCode() {
        int result = Float.floatToIntBits(mPreloadLeadingScreens);
        result = 31 * result + Float.floatToIntBits(mDisplayLeadingScreens);
        result = 31 * result + Float.floatToIntBits(mTrailingScreens);
        result = 31 * result + (mDisplayListWarmupEnabled ? 1 : 0);
        result = 31 * result + mMaxConcurrentPreparations;
        return result;
    }

    @NonNull
    @Override
    public String toString() {
        return "WorkingRangeSpec{preloadLeadingScreens="
                + mPreloadLeadingScreens
                + ", displayLeadingScreens="
                + mDisplayLeadingScreens
                + ", trailingScreens="
                + mTrailingScreens
                + ", displayListWarmupEnabled="
                + mDisplayListWarmupEnabled
                + ", maxConcurrentPreparations="
                + mMaxConcurrentPreparations
                + '}';
    }

    private static float validateScreens(
            final String name, final float value, final float maxScreens) {
        if (Float.isNaN(value) || Float.isInfinite(value) || value < 0f || value > maxScreens) {
            throw new IllegalArgumentException(
                    name + " must be finite and in [0, " + maxScreens + "], got " + value);
        }
        return value == 0f ? 0f : value;
    }

    /** Constructs immutable {@link WorkingRangeSpec} instances. */
    public static final class Builder {
        private float mPreloadLeadingScreens = DEFAULT_PRELOAD_LEADING_SCREENS;
        private float mDisplayLeadingScreens = DEFAULT_DISPLAY_LEADING_SCREENS;
        private float mTrailingScreens = DEFAULT_TRAILING_SCREENS;
        private boolean mDisplayListWarmupEnabled = DEFAULT_DISPLAY_LIST_WARMUP_ENABLED;
        private int mMaxConcurrentPreparations = DEFAULT_MAX_CONCURRENT_PREPARATIONS;

        /** Creates a builder initialized to {@link WorkingRangeSpec#DEFAULT} settings. */
        public Builder() {}

        /**
         * Creates a builder initialized from an existing {@link WorkingRangeSpec}.
         *
         * @param source specification whose values are copied
         */
        public Builder(@NonNull final WorkingRangeSpec source) {
            Objects.requireNonNull(source, "source");
            mPreloadLeadingScreens = source.getPreloadLeadingScreens();
            mDisplayLeadingScreens = source.getDisplayLeadingScreens();
            mTrailingScreens = source.getTrailingScreens();
            mDisplayListWarmupEnabled = source.isDisplayListWarmupEnabled();
            mMaxConcurrentPreparations = source.getMaxConcurrentPreparations();
        }

        /**
         * Sets the outer leading preload horizon in viewport screens.
         *
         * @param screens finite horizon in {@code [0, 8]}
         * @return this builder
         * @throws IllegalArgumentException if {@code screens} is non-finite or outside {@code [0,
         *     8]}
         */
        @NonNull
        public Builder preloadLeadingScreens(final float screens) {
            mPreloadLeadingScreens =
                    validateScreens("preloadLeadingScreens", screens, MAX_PRELOAD_LEADING_SCREENS);
            return this;
        }

        /**
         * Sets the inner leading display-preparation horizon in viewport screens.
         *
         * @param screens finite horizon in {@code [0, 4]}
         * @return this builder
         * @throws IllegalArgumentException if {@code screens} is non-finite or outside {@code [0,
         *     4]}
         */
        @NonNull
        public Builder displayLeadingScreens(final float screens) {
            mDisplayLeadingScreens =
                    validateScreens("displayLeadingScreens", screens, MAX_DISPLAY_LEADING_SCREENS);
            return this;
        }

        /**
         * Sets the trailing retention horizon behind the viewport in viewport screens.
         *
         * @param screens finite horizon in {@code [0, 2]}
         * @return this builder
         * @throws IllegalArgumentException if {@code screens} is non-finite or outside {@code [0,
         *     2]}
         */
        @NonNull
        public Builder trailingScreens(final float screens) {
            mTrailingScreens = validateScreens("trailingScreens", screens, MAX_TRAILING_SCREENS);
            return this;
        }

        /**
         * Enables or disables speculative display-list warmup for prepared off-screen views.
         *
         * @param enabled {@code true} to opt in to display-list warmup
         * @return this builder
         */
        @NonNull
        public Builder displayListWarmupEnabled(final boolean enabled) {
            mDisplayListWarmupEnabled = enabled;
            return this;
        }

        /**
         * Sets the maximum number of concurrent speculative preparations.
         *
         * @param maxConcurrent integer limit in {@code [2, 16]}
         * @return this builder
         * @throws IllegalArgumentException if {@code maxConcurrent} is outside {@code [2, 16]}
         */
        @NonNull
        public Builder maxConcurrentPreparations(final int maxConcurrent) {
            if (maxConcurrent < MIN_CONCURRENT_PREPARATIONS
                    || maxConcurrent > MAX_CONCURRENT_PREPARATIONS) {
                throw new IllegalArgumentException(
                        "maxConcurrentPreparations must be in ["
                                + MIN_CONCURRENT_PREPARATIONS
                                + ", "
                                + MAX_CONCURRENT_PREPARATIONS
                                + "], got "
                                + maxConcurrent);
            }
            mMaxConcurrentPreparations = maxConcurrent;
            return this;
        }

        /**
         * Builds an immutable {@link WorkingRangeSpec} from the current builder state.
         *
         * @return immutable working-range specification
         */
        @NonNull
        public WorkingRangeSpec build() {
            return new WorkingRangeSpec(this);
        }
    }
}
