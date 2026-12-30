// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import android.view.ViewGroup;
import android.view.ViewGroup.LayoutParams;

/**
 * Measurement cache and deferred RTL-direction resolution tracker for attached child entries.
 *
 * <p>Validates cached specs, layout direction, and live {@code configGeneration} epochs so stale
 * pre-config measurements are always invalidated while valid RTL cached rows avoid redundant
 * re-measurement.
 */
final class RowMeasureCache {
    private final AdapterViewManager mEnv;
    private final BoundAndUpdateCache mCache;
    private final ScrapPoolRegistry mScrap;

    RowMeasureCache(
            final AdapterViewManager env,
            final BoundAndUpdateCache cache,
            final ScrapPoolRegistry scrap) {
        mEnv = env;
        mCache = cache;
        mScrap = scrap;
    }

    boolean takeViewMeasured(
            final AdapterViewManager.Entry entry,
            final int width,
            final int height,
            final boolean fresh,
            final boolean measureOnAttach) {
        entry.mFromUpdateScrap = false;
        final View view = entry.mView;
        if (mCache.mHasOrphanViewportEntries) {
            final AdapterViewManager.Entry orphan = mCache.findOrphanViewportEntry(view);
            if (orphan != null) {
                mCache.removeViewportEntry(orphan);
            }
        }
        mCache.mAttached.put(view, entry);
        final DeferredMeasurementHook hook = mCache.deferredMeasurementHook();
        final boolean deferred =
                measureOnAttach
                        && (hook == null
                                ? !view.canResolveLayoutDirection()
                                : hook.needsDirection(view));
        final ChildCacheLifecycleHook lifecycleHook = mCache.lifecycleHook();
        if (deferred
                && !fresh
                && entry.mMeasured
                && entry.mMeasuredRtl
                && entry.mConfigGeneration == mCache.configGeneration()
                && !view.isLayoutRequested()
                && (lifecycleHook == null
                        || lifecycleHook.hostLayoutDirection() == View.LAYOUT_DIRECTION_RTL)
                && isMeasuredForSpecs(entry, width, height)) {
            return false;
        }
        if (fresh || deferred) {
            entry.mMeasured = false;
            entry.mPrefetchMeasured = false;
        }
        return measureEntry(entry, width, height, deferred);
    }

    private boolean measureEntry(
            final AdapterViewManager.Entry entry,
            final int width,
            final int height,
            final boolean deferred) {
        entry.beginMeasurement();
        try {
            if (deferred) {
                entry.mDeferredLegacyNanos = -1L;
                ensureLayoutParams(entry.mView, width, height);
                return false;
            }
            return measureRow(entry, width, height);
        } finally {
            mEnv.endRowMeasurement(entry);
        }
    }

    void measureAfterAttachment(final View view, final int width, final int height) {
        final AdapterViewManager.Entry entry = mCache.mAttached.get(view);
        if (entry == null) return;
        if (entry.mMeasured && entry.mConfigGeneration == mCache.configGeneration()) {
            if (directionChanged(entry) || !isMeasuredForSpecs(entry, width, height)) {
                measureEntry(entry, width, height);
            }
            return;
        }
        final ScrapPoolRegistry.Pool pool = mScrap.poolOrNull(entry.mType);
        final long bindCost = entry.mDeferredLegacyNanos;
        final boolean reused = entry.mDeferredReuse;
        final long start = pool != null ? mEnv.nanoTime() : 0L;
        view.forceLayout();
        measureEntry(entry, width, height);
        if (pool == null) return;
        final long cost = mEnv.nanoTime() - start;
        if (bindCost < 0L) {
            pool.recordMeasure(cost);
        } else {
            pool.recordLegacy(reused, bindCost + cost);
        }
    }

    boolean measureEntry(final AdapterViewManager.Entry entry, final int width, final int height) {
        return measureEntry(entry, width, height, false);
    }

    private boolean measureRow(
            final AdapterViewManager.Entry entry,
            final int widthMeasureSpec,
            final int heightMeasureSpec) {
        final View view = entry.mView;
        final LayoutParams layoutParams =
                ensureLayoutParams(view, widthMeasureSpec, heightMeasureSpec);

        final int childWidthMeasureSpec = childMeasureSpec(widthMeasureSpec, layoutParams.width);
        final int childHeightMeasureSpec = childMeasureSpec(heightMeasureSpec, layoutParams.height);

        if (entry.mMeasured
                && (directionChanged(entry)
                        || entry.mConfigGeneration != mCache.configGeneration())) {
            entry.mMeasured = false;
            view.forceLayout();
        }
        final boolean alreadyMeasured =
                entry.mMeasured
                        && entry.mConfigGeneration == mCache.configGeneration()
                        && (!view.isLayoutRequested() || entry.mPrefetchMeasured)
                        && entry.mWidthSpec == childWidthMeasureSpec
                        && entry.mHeightSpec == childHeightMeasureSpec
                        && entry.mMeasuredWidth == view.getMeasuredWidth()
                        && entry.mMeasuredHeight == view.getMeasuredHeight();
        if (alreadyMeasured) {
            entry.mPrefetchMeasured = false;
            return false;
        }

        view.measure(childWidthMeasureSpec, childHeightMeasureSpec);

        entry.mMeasured = true;
        entry.mConfigGeneration = mCache.configGeneration();
        entry.mMeasuredRtl =
                mEnv.tracksLayoutDirection()
                        && view.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        entry.mPrefetchMeasured = false;
        entry.mWidthSpec = childWidthMeasureSpec;
        entry.mHeightSpec = childHeightMeasureSpec;
        entry.mMeasuredWidth = view.getMeasuredWidth();
        entry.mMeasuredHeight = view.getMeasuredHeight();
        return true;
    }

    boolean isMeasuredFor(
            final View view, final int widthMeasureSpec, final int heightMeasureSpec) {
        final AdapterViewManager.Entry entry = mCache.mAttached.get(view);
        if (entry == null
                || !entry.mMeasured
                || entry.mConfigGeneration != mCache.configGeneration()
                || view.isLayoutRequested()
                || directionChanged(entry)) {
            return false;
        }
        return isMeasuredForSpecs(entry, widthMeasureSpec, heightMeasureSpec);
    }

    boolean isMeasuredForSpecs(
            final AdapterViewManager.Entry entry,
            final int widthMeasureSpec,
            final int heightMeasureSpec) {
        final LayoutParams layoutParams = entry.mView.getLayoutParams();
        if (layoutParams == null) {
            return false;
        }
        return entry.mWidthSpec == childMeasureSpec(widthMeasureSpec, layoutParams.width)
                && entry.mHeightSpec == childMeasureSpec(heightMeasureSpec, layoutParams.height)
                && entry.mMeasuredWidth == entry.mView.getMeasuredWidth()
                && entry.mMeasuredHeight == entry.mView.getMeasuredHeight();
    }

    LayoutParams measureView(
            final View view, final int widthMeasureSpec, final int heightMeasureSpec) {
        final AdapterViewManager.Entry entry = mCache.mAttached.get(view);
        if (entry != null) {
            final DeferredMeasurementHook hook = mCache.deferredMeasurementHook();
            if (hook != null && hook.needsPassiveProbe(view)) {
                hook.measurePassiveProbe(entry, widthMeasureSpec, heightMeasureSpec);
            } else {
                measureEntry(entry, widthMeasureSpec, heightMeasureSpec);
            }
            return view.getLayoutParams();
        }
        final LayoutParams layoutParams =
                ensureLayoutParams(view, widthMeasureSpec, heightMeasureSpec);
        final int childWidthMeasureSpec = childMeasureSpec(widthMeasureSpec, layoutParams.width);
        final int childHeightMeasureSpec = childMeasureSpec(heightMeasureSpec, layoutParams.height);
        view.measure(childWidthMeasureSpec, childHeightMeasureSpec);
        return layoutParams;
    }

    int childMeasureSpec(final int parentSpec, final int childDimension) {
        return mEnv.exactItemDimensions()
                ? parentSpec
                : ViewGroup.getChildMeasureSpec(parentSpec, 0, childDimension);
    }

    boolean directionChanged(final AdapterViewManager.Entry entry) {
        if (!mEnv.tracksLayoutDirection()) return false;
        final boolean rtl = entry.mView.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        return rtl != entry.mMeasuredRtl;
    }

    static LayoutParams ensureLayoutParams(
            final View view, final int widthMeasureSpec, final int heightMeasureSpec) {
        LayoutParams layoutParams = view.getLayoutParams();
        if (layoutParams == null) {
            layoutParams =
                    new LayoutParams(
                            defaultLayoutDimension(widthMeasureSpec),
                            defaultLayoutDimension(heightMeasureSpec));
            view.setLayoutParams(layoutParams);
        }
        return layoutParams;
    }

    private static int defaultLayoutDimension(final int measureSpec) {
        return View.MeasureSpec.getMode(measureSpec) == View.MeasureSpec.UNSPECIFIED
                ? LayoutParams.WRAP_CONTENT
                : LayoutParams.MATCH_PARENT;
    }
}
