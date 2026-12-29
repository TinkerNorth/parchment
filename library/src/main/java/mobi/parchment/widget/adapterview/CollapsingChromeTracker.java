// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.widget.Adapter;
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

    private static final long DISCRETE_SNAP_SETTLE_DELAY_MS = 150L;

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
    @Nullable private Adapter mObservedAdapter;
    private float mCollapseProgress;
    private boolean mChromeVisible = true;
    private boolean mSnapHeaderToNearestEdge;
    private float mHeaderSnapBiasPx;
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
        mObservedAdapter = host.getAdapter();

        final long initialOffset = normalizedOffset(host, host.exactScrollOffset());
        if (initialOffset != AbstractAdapterView.UNKNOWN_SCROLL_OFFSET) {
            mLastExactOffset = initialOffset;
            mHasLastExactOffset = true;
            mTrackedOffset = initialOffset;
            mCollapseProgress = computeProgress((float) initialOffset);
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
        if (!enabled) {
            mHost.removeCallbacks(mObserver);
        }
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
        mHost.removeCallbacks(mObserver);
        final boolean changed = Float.compare(mCollapseProgress, 0f) != 0 || !mChromeVisible;
        mCollapseProgress = 0f;
        mChromeVisible = true;
        mHeaderSnapBiasPx = 0f;
        mCumulativeDownPx = 0f;
        mCumulativeUpPx = 0f;
        mLastExactOffset = 0L;
        mHasLastExactOffset = false;
        mTrackedOffset = 0L;
        mLastScrollState = ScrollState.idle;
        mObservedAdapter = mHost.getAdapter();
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
        mHost.removeCallbacks(mObserver);
        mListener = null;
        mObservedAdapter = null;
        mHost.removeOnScrollListener(mObserver);
    }

    private float computeProgress(final float effectiveOffsetPx) {
        if (effectiveOffsetPx <= 0f) {
            return 0f;
        }
        final double ratio = (double) effectiveOffsetPx / (double) mCollapseRangePx;
        if (ratio >= 1.0) {
            return 1f;
        }
        return (float) ratio;
    }

    private static long normalizedOffset(
            @NonNull final AbstractAdapterView<?, ?> view, final long rawExactOffset) {
        if (rawExactOffset == AbstractAdapterView.UNKNOWN_SCROLL_OFFSET) {
            return AbstractAdapterView.UNKNOWN_SCROLL_OFFSET;
        }
        if (!view.sceneLayout().getScrollDirectionManager().reversed()) {
            return rawExactOffset;
        }
        return rawExactOffset == Long.MIN_VALUE ? Long.MAX_VALUE : -rawExactOffset;
    }

    void handleScrolled(final AbstractAdapterView<?, ?> view, final int displacement) {
        if (mClosed) {
            return;
        }
        mObservedAdapter = view.getAdapter();
        final long exact = normalizedOffset(view, view.exactScrollOffset());
        final long offset;
        final float delta;
        if (exact != AbstractAdapterView.UNKNOWN_SCROLL_OFFSET) {
            offset = exact;
            if (mHasLastExactOffset) {
                delta = (float) (exact - mLastExactOffset);
            } else if (displacement == 0) {
                delta = 0f;
            } else {
                final int dir = view.sceneLayout().physicalToAdapterDirection(displacement);
                final float magnitude =
                        displacement == Integer.MIN_VALUE
                                ? (float) Integer.MAX_VALUE
                                : (float) Math.abs(displacement);
                delta = dir * magnitude;
            }
            mLastExactOffset = exact;
            mHasLastExactOffset = true;
            mTrackedOffset = exact;
        } else {
            if (displacement == 0) {
                delta = 0f;
            } else {
                final int dir = view.sceneLayout().physicalToAdapterDirection(displacement);
                final float magnitude =
                        displacement == Integer.MIN_VALUE
                                ? (float) Integer.MAX_VALUE
                                : (float) Math.abs(displacement);
                delta = dir * magnitude;
            }
            mTrackedOffset = Math.max(0L, mTrackedOffset + (long) delta);
            offset = mTrackedOffset;
            mHasLastExactOffset = false;
        }

        if (offset <= 0L) {
            mHeaderSnapBiasPx = 0f;
        } else if (mHeaderSnapBiasPx != 0f) {
            final float effective = (float) offset - mHeaderSnapBiasPx;
            if (effective <= 0f) {
                mHeaderSnapBiasPx = (float) offset;
            } else if (effective >= mCollapseRangePx) {
                if (offset >= mCollapseRangePx) {
                    mHeaderSnapBiasPx = 0f;
                } else {
                    mHeaderSnapBiasPx = (float) offset - mCollapseRangePx;
                }
            }
        }

        final float nextProgress = computeProgress((float) offset - mHeaderSnapBiasPx);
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
        mHost.removeCallbacks(mObserver);
        if (mSnapHeaderToNearestEdge
                && view.currentScrollState() == ScrollState.idle
                && mCollapseProgress > 0f
                && mCollapseProgress < 1f) {
            mHost.postDelayed(mObserver, DISCRETE_SNAP_SETTLE_DELAY_MS);
        }
    }

    void handleScrollItemsChanged(
            final AbstractAdapterView<?, ?> view, final ScrollItemState state) {
        if (mClosed) {
            return;
        }
        final Adapter adapter = view.getAdapter();
        final boolean adapterSwapped = adapter != mObservedAdapter;
        mObservedAdapter = adapter;
        if (state == ScrollItemState.EMPTY || view.getCount() == 0) {
            mLastExactOffset = 0L;
            mHasLastExactOffset = false;
            mTrackedOffset = 0L;
            mHeaderSnapBiasPx = 0f;
            mCumulativeDownPx = 0f;
            mCumulativeUpPx = 0f;
            if (Float.compare(mCollapseProgress, 0f) != 0 || !mChromeVisible) {
                mCollapseProgress = 0f;
                mChromeVisible = true;
                if (mListener != null) {
                    mListener.onChromeStateChanged(mCollapseProgress, mChromeVisible);
                }
            }
            return;
        }
        final long exact = normalizedOffset(view, view.exactScrollOffset());
        if (exact != AbstractAdapterView.UNKNOWN_SCROLL_OFFSET) {
            if (!adapterSwapped && mHasLastExactOffset && exact == mLastExactOffset) {
                return;
            }
            mLastExactOffset = exact;
            mHasLastExactOffset = true;
            mTrackedOffset = exact;
            mHeaderSnapBiasPx = 0f;
            mCumulativeDownPx = 0f;
            mCumulativeUpPx = 0f;
            final float nextProgress = computeProgress((float) exact);
            final boolean nextVisible = exact <= 0L || mChromeVisible;
            if (Float.compare(nextProgress, mCollapseProgress) != 0
                    || nextVisible != mChromeVisible) {
                mCollapseProgress = nextProgress;
                mChromeVisible = nextVisible;
                if (mListener != null) {
                    mListener.onChromeStateChanged(mCollapseProgress, mChromeVisible);
                }
            }
            return;
        }
        if (adapterSwapped) {
            mHasLastExactOffset = false;
            mTrackedOffset = 0L;
            mHeaderSnapBiasPx = 0f;
            mCumulativeDownPx = 0f;
            mCumulativeUpPx = 0f;
            if (state.getCurrentPosition() <= 0
                    && (Float.compare(mCollapseProgress, 0f) != 0 || !mChromeVisible)) {
                mCollapseProgress = 0f;
                mChromeVisible = true;
                if (mListener != null) {
                    mListener.onChromeStateChanged(mCollapseProgress, mChromeVisible);
                }
            }
        }
    }

    void handleScrollStateChanged(final ScrollState scrollState) {
        if (mClosed) {
            return;
        }
        mHost.removeCallbacks(mObserver);
        final ScrollState previous = mLastScrollState;
        mLastScrollState = scrollState;
        if (scrollState == ScrollState.idle && previous != ScrollState.idle) {
            snapHeaderIfNeeded();
        }
    }

    void snapHeaderIfNeeded() {
        if (mClosed
                || !mSnapHeaderToNearestEdge
                || mHost.currentScrollState() != ScrollState.idle
                || mCollapseProgress <= 0f
                || mCollapseProgress >= 1f) {
            return;
        }
        final float snapped = mCollapseProgress >= 0.5f ? 1f : 0f;
        final float targetEffective = snapped * mCollapseRangePx;
        mHeaderSnapBiasPx = (float) mTrackedOffset - targetEffective;
        mCollapseProgress = snapped;
        if (mListener != null) {
            mListener.onChromeStateChanged(mCollapseProgress, mChromeVisible);
        }
    }

    private static final class ScrollObserver implements OnScrollListener, Runnable {
        private final CollapsingChromeTracker mTracker;

        ScrollObserver(@NonNull final CollapsingChromeTracker tracker) {
            mTracker = tracker;
        }

        @Override
        public void run() {
            mTracker.snapHeaderIfNeeded();
        }

        @Override
        public void onScrollItemsChanged(
                final AbstractAdapterView<?, ?> view, final ScrollItemState state) {
            mTracker.handleScrollItemsChanged(view, state);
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
