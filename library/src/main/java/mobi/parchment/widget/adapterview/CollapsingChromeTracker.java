// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.Objects;

/**
 * Zero-allocation collapsing hero and floating chrome visibility tracker driven by 64-bit
 * collection scroll offsets.
 *
 * <p>Computes normalized {@code collapseProgress} in {@code [0, 1]} over {@code collapseRangePx}
 * and maintains hysteretic {@code chromeVisible} state (hiding after cumulative downward movement
 * reaches {@code hideThresholdPx} while scrolled past zero, and revealing after cumulative upward
 * movement reaches {@code showThresholdPx} or upon returning to offset {@code <= 0}).
 *
 * <p>Call {@link #close()} to unregister the scroll listener and release references.
 */
public final class CollapsingChromeTracker implements AutoCloseable {

    /** Receives updates whenever hero collapse progress or chrome visibility changes. */
    public interface OnChromeStateChangedListener {
        /**
         * Called when either {@code collapseProgress} or {@code chromeVisible} changes.
         *
         * @param collapseProgress normalized hero collapse progress in {@code [0, 1]}
         * @param chromeVisible {@code true} when floating chrome should be visible
         */
        void onChromeStateChanged(float collapseProgress, boolean chromeVisible);
    }

    private final AbstractAdapterView<?, ?> mHost;
    private final float mCollapseRangePx;
    private final float mHideThresholdPx;
    private final float mShowThresholdPx;
    private final ScrollObserver mObserver;

    @Nullable private OnChromeStateChangedListener mListener;
    private float mCollapseProgress;
    private boolean mChromeVisible = true;
    private boolean mSnapHeaderToNearestEdge;
    private float mCumulativeDownPx;
    private float mCumulativeUpPx;
    private long mLastExactOffset;
    private boolean mHasLastExactOffset;
    private long mTrackedOffset;
    private ScrollState mLastScrollState = ScrollState.idle;
    private boolean mClosed;

    private CollapsingChromeTracker(
            @NonNull final AbstractAdapterView<?, ?> host,
            final float collapseRangePx,
            final float hideThresholdPx,
            final float showThresholdPx,
            @Nullable final OnChromeStateChangedListener listener) {
        mHost = host;
        mCollapseRangePx = collapseRangePx;
        mHideThresholdPx = hideThresholdPx;
        mShowThresholdPx = showThresholdPx;
        mListener = listener;
        mObserver = new ScrollObserver(this);

        final long initialOffset = host.exactScrollOffset();
        if (initialOffset != AbstractAdapterView.UNKNOWN_SCROLL_OFFSET) {
            mLastExactOffset = initialOffset;
            mHasLastExactOffset = true;
            mTrackedOffset = initialOffset;
            mCollapseProgress = computeProgress(initialOffset);
        }
        host.addOnScrollListener(mObserver);
    }

    /**
     * Attaches a collapsing hero and floating chrome tracker to {@code host}.
     *
     * @param host non-null collection view to observe
     * @param collapseRangePx positive finite scroll distance in pixels over which collapse progress
     *     transitions from {@code 0} to {@code 1}
     * @param hideThresholdPx nonnegative finite cumulative downward scroll distance required to
     *     hide floating chrome when scrolled past offset zero
     * @param showThresholdPx nonnegative finite cumulative upward scroll distance required to
     *     reveal floating chrome
     * @param listener callback notified whenever collapse progress or chrome visibility changes
     * @return closeable {@link CollapsingChromeTracker}
     * @throws NullPointerException if {@code host} is {@code null}
     * @throws IllegalArgumentException if {@code collapseRangePx <= 0}, or if {@code
     *     hideThresholdPx} or {@code showThresholdPx} is negative or non-finite
     */
    @MainThread
    @NonNull
    public static CollapsingChromeTracker attach(
            @NonNull final AbstractAdapterView<?, ?> host,
            final float collapseRangePx,
            final float hideThresholdPx,
            final float showThresholdPx,
            @Nullable final OnChromeStateChangedListener listener) {
        Objects.requireNonNull(host, "host");
        if (!Float.isFinite(collapseRangePx) || collapseRangePx <= 0f) {
            throw new IllegalArgumentException("collapseRangePx must be finite and > 0");
        }
        if (!Float.isFinite(hideThresholdPx) || hideThresholdPx < 0f) {
            throw new IllegalArgumentException("hideThresholdPx must be finite and >= 0");
        }
        if (!Float.isFinite(showThresholdPx) || showThresholdPx < 0f) {
            throw new IllegalArgumentException("showThresholdPx must be finite and >= 0");
        }
        return new CollapsingChromeTracker(
                host, collapseRangePx, hideThresholdPx, showThresholdPx, listener);
    }

    /**
     * Enables or disables snapping mid-collapse progress to the nearest edge ({@code 0f} or {@code
     * 1f}) when an active drag or fling settles to {@link ScrollState#idle}.
     *
     * @param enabled {@code true} to snap mid-collapse progress on idle
     */
    public void setSnapHeaderToNearestEdge(final boolean enabled) {
        mSnapHeaderToNearestEdge = enabled;
    }

    /**
     * Returns whether mid-collapse progress snaps to {@code 0f} or {@code 1f} on scroll idle.
     *
     * @return {@code true} when edge snapping is enabled
     */
    public boolean isSnapHeaderToNearestEdge() {
        return mSnapHeaderToNearestEdge;
    }

    /**
     * Returns the latest normalized collapse progress in {@code [0, 1]}.
     *
     * @return collapse progress in {@code [0, 1]}
     */
    public float getCollapseProgress() {
        return mCollapseProgress;
    }

    /**
     * Returns whether floating chrome is currently visible.
     *
     * @return {@code true} if visible, {@code false} if hidden
     */
    public boolean isChromeVisible() {
        return mChromeVisible;
    }

    /**
     * Resets collapse progress to {@code 0f}, marks chrome visible, and clears hysteresis
     * accumulators.
     */
    @MainThread
    public void reset() {
        final boolean changed = Float.compare(mCollapseProgress, 0f) != 0 || !mChromeVisible;
        mCollapseProgress = 0f;
        mChromeVisible = true;
        mCumulativeDownPx = 0f;
        mCumulativeUpPx = 0f;
        mLastExactOffset = 0L;
        mHasLastExactOffset = false;
        mTrackedOffset = 0L;
        mLastScrollState = ScrollState.idle;
        if (changed && !mClosed && mListener != null) {
            mListener.onChromeStateChanged(mCollapseProgress, mChromeVisible);
        }
    }

    /** Unregisters this tracker from its host collection and releases listener references. */
    @Override
    @MainThread
    public void close() {
        if (mClosed) {
            return;
        }
        mClosed = true;
        mListener = null;
        mHost.removeOnScrollListener(mObserver);
    }

    private float computeProgress(final long offset) {
        if (offset <= 0L) {
            return 0f;
        }
        final double ratio = (double) offset / (double) mCollapseRangePx;
        if (ratio >= 1.0) {
            return 1f;
        }
        return (float) ratio;
    }

    private void handleScrolled(final AbstractAdapterView<?, ?> view, final int displacement) {
        if (mClosed) {
            return;
        }
        final long exact = view.exactScrollOffset();
        final long offset;
        final float delta;
        if (exact != AbstractAdapterView.UNKNOWN_SCROLL_OFFSET) {
            offset = exact;
            delta =
                    mHasLastExactOffset
                            ? (float) (exact - mLastExactOffset)
                            : (float) -displacement;
            mLastExactOffset = exact;
            mHasLastExactOffset = true;
            mTrackedOffset = exact;
        } else {
            delta = (float) -displacement;
            mTrackedOffset = Math.max(0L, mTrackedOffset - displacement);
            offset = mTrackedOffset;
            mHasLastExactOffset = false;
        }

        final float nextProgress = computeProgress(offset);
        boolean nextVisible = mChromeVisible;
        if (offset <= 0L) {
            nextVisible = true;
            mCumulativeDownPx = 0f;
            mCumulativeUpPx = 0f;
        } else if (delta > 0f) {
            mCumulativeUpPx = 0f;
            mCumulativeDownPx += delta;
            if (nextVisible && mCumulativeDownPx >= mHideThresholdPx) {
                nextVisible = false;
                mCumulativeDownPx = 0f;
            }
        } else if (delta < 0f) {
            mCumulativeDownPx = 0f;
            mCumulativeUpPx += -delta;
            if (!nextVisible && mCumulativeUpPx >= mShowThresholdPx) {
                nextVisible = true;
                mCumulativeUpPx = 0f;
            }
        }

        if (Float.compare(nextProgress, mCollapseProgress) != 0 || nextVisible != mChromeVisible) {
            mCollapseProgress = nextProgress;
            mChromeVisible = nextVisible;
            if (mListener != null) {
                mListener.onChromeStateChanged(mCollapseProgress, mChromeVisible);
            }
        }
    }

    void handleScrollStateChanged(final ScrollState scrollState) {
        if (mClosed) {
            return;
        }
        final ScrollState previous = mLastScrollState;
        mLastScrollState = scrollState;
        if (mSnapHeaderToNearestEdge
                && scrollState == ScrollState.idle
                && previous != ScrollState.idle
                && mCollapseProgress > 0f
                && mCollapseProgress < 1f) {
            final float snapped = mCollapseProgress >= 0.5f ? 1f : 0f;
            mCollapseProgress = snapped;
            if (mListener != null) {
                mListener.onChromeStateChanged(mCollapseProgress, mChromeVisible);
            }
        }
    }

    private static final class ScrollObserver implements OnScrollListener {
        private final CollapsingChromeTracker mTracker;

        private ScrollObserver(@NonNull final CollapsingChromeTracker tracker) {
            mTracker = tracker;
        }

        @Override
        public void onScrolled(final AbstractAdapterView<?, ?> view, final int displacement) {
            mTracker.handleScrolled(view, displacement);
        }

        @Override
        public void onScrollStateChanged(
                final AbstractAdapterView<?, ?> view, final ScrollState scrollState) {
            mTracker.handleScrollStateChanged(scrollState);
        }
    }
}
