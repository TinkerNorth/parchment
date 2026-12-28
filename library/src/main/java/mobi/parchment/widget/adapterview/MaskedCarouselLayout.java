// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.ListAdapter;
import androidx.annotation.Nullable;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.utilities.ViewGroupUtilities;

final class MaskedCarouselLayout extends ListLayoutManager implements SpatialLayout {
    private final MaskedCarouselView<?> mHost;
    private final int mPeek;
    MaskedCarouselView.Preset mPreset;
    int mPreferred;
    private CarouselGeometry mGeometry;
    private CarouselGeometry mPlacedGeometry;
    private int mWidth, mHeight, mCount = -1;
    private int mOldStep;
    private long mScroll;
    private boolean mReflow = true;
    private float mCornerRadiusPx;
    private boolean mHardwareShaderMaskingEnabled = true;
    private boolean mAgslUnavailable;
    private boolean mSyncingWindowMasks;
    private boolean mNeedsWindowMaskResync;
    private boolean mFocalSnapEnabled;
    private boolean mVertical;
    private boolean mCircularScroll;
    private float mItemMaskParallaxFactor = 0.5f;
    private boolean mTapToFocusEnabled;
    private MaskedCarouselView.OnCarouselItemMaskListener mItemMaskListener;
    private final Runnable mAgslUnavailableCallback = new AgslUnavailableCallback(this);

    MaskedCarouselLayout(
            final MaskedCarouselView<?> host,
            final AdapterViewManager recycler,
            final MaskedCarouselView.Preset preset,
            final int preferred,
            final int peek,
            final int spacing,
            final float cornerRadiusPx) {
        super(
                host,
                host,
                recycler,
                new LayoutManagerAttributes(
                        false,
                        false,
                        false,
                        0,
                        SnapPosition.onScreen,
                        true,
                        spacing,
                        false,
                        false,
                        false));
        if (spacing < 0 || preferred <= 0)
            throw new IllegalArgumentException(
                    "Carousel needs positive card width and nonnegative spacing");
        mCornerRadiusPx = validateCornerRadius(cornerRadiusPx);
        mHost = host;
        mPreset = preset;
        mPreferred = preferred;
        mPeek = peek;
    }

    static float validateCornerRadius(final float radiusPx) {
        if (!Float.isFinite(radiusPx) || radiusPx < 0f) {
            throw new IllegalArgumentException(
                    "Card corner radius must be finite and nonnegative: " + radiusPx);
        }
        return radiusPx == 0f ? 0f : radiusPx;
    }

    static float validateMaskParallaxFactor(final float factor) {
        if (!Float.isFinite(factor) || factor < 0f || factor > 1f) {
            throw new IllegalArgumentException(
                    "Item mask parallax factor must be finite and in [0, 1]: " + factor);
        }
        return factor == 0f ? 0f : factor;
    }

    float getCardCornerRadius() {
        return mCornerRadiusPx;
    }

    void setCardCornerRadius(final float radiusPx) {
        final float normalized = validateCornerRadius(radiusPx);
        if (Float.compare(mCornerRadiusPx, normalized) == 0) {
            return;
        }
        mCornerRadiusPx = normalized;
        syncWindowMasks();
        mHost.invalidate();
    }

    boolean isHardwareShaderMaskingEnabled() {
        return mHardwareShaderMaskingEnabled;
    }

    void setHardwareShaderMaskingEnabled(final boolean enabled) {
        if (mHardwareShaderMaskingEnabled == enabled) {
            return;
        }
        mHardwareShaderMaskingEnabled = enabled;
        syncWindowMasks();
        mHost.invalidate();
    }

    boolean isAgslUnavailable() {
        return mAgslUnavailable;
    }

    void markAgslUnavailable() {
        if (!mAgslUnavailable) {
            mAgslUnavailable = true;
            syncWindowMasks();
            mHost.invalidate();
        }
    }

    @Override
    public boolean isVerticalScroll() {
        return mVertical;
    }

    void setVertical(final boolean vertical) {
        if (mVertical != vertical) {
            mVertical = vertical;
            getScrollDirectionManager().setVerticalScroll(vertical);
            requestReflow();
        }
    }

    boolean isCircularScrollEnabled() {
        return mCircularScroll;
    }

    @Override
    boolean isCircular() {
        return geometry().isCircularActive();
    }

    void setCircularScroll(final boolean circular) {
        if (mCircularScroll != circular) {
            mCircularScroll = circular;
            requestReflow();
        }
    }

    float getItemMaskParallaxFactor() {
        return mItemMaskParallaxFactor;
    }

    void setItemMaskParallaxFactor(final float factor) {
        final float normalized = validateMaskParallaxFactor(factor);
        if (Float.compare(mItemMaskParallaxFactor, normalized) == 0) {
            return;
        }
        mItemMaskParallaxFactor = normalized;
        final boolean isRtl = isHorizontalRtl();
        for (int i = 0; i < mHost.getChildCount(); i++) {
            final View child = mHost.getChildAt(i);
            if (child instanceof CarouselWindow) {
                ((CarouselWindow) child).setMaskParallaxFactor(normalized, isRtl);
            }
        }
        mHost.invalidate();
    }

    boolean isTapToFocusEnabled() {
        return mTapToFocusEnabled;
    }

    void setTapToFocusEnabled(final boolean enabled) {
        if (mTapToFocusEnabled == enabled) {
            return;
        }
        mTapToFocusEnabled = enabled;
        for (int i = 0; i < mHost.getChildCount(); i++) {
            final View child = mHost.getChildAt(i);
            if (child instanceof CarouselWindow) {
                final CarouselWindow window = (CarouselWindow) child;
                final int pos = getPosition(window);
                window.setInterceptTapForFocus(enabled && isNonFocalPreview(window, pos));
            }
        }
    }

    @Nullable
    MaskedCarouselView.OnCarouselItemMaskListener getOnCarouselItemMaskListener() {
        return mItemMaskListener;
    }

    void setOnCarouselItemMaskListener(
            @Nullable final MaskedCarouselView.OnCarouselItemMaskListener listener) {
        if (mItemMaskListener == listener) {
            return;
        }
        mItemMaskListener = listener;
        if (listener != null && mGeometry != null && mHost.getChildCount() > 0) {
            dispatchCurrentWindowMasks();
        }
    }

    private void dispatchCurrentWindowMasks() {
        final CarouselGeometry g = geometry();
        final int fullExtent = g.fullWidth();
        if (fullExtent <= 0) {
            return;
        }
        for (int i = 0; i < mHost.getChildCount(); i++) {
            final View child = mHost.getChildAt(i);
            if (child instanceof CarouselWindow) {
                final CarouselWindow window = (CarouselWindow) child;
                final int pos = getPosition(window);
                if (pos == INVALID_POSITION) {
                    continue;
                }
                final int start =
                        mVertical
                                ? window.getTop() - mHost.getPaddingTop()
                                : window.getLeft() - mHost.getPaddingLeft();
                final int end =
                        mVertical
                                ? window.getBottom() - mHost.getPaddingTop()
                                : window.getRight() - mHost.getPaddingLeft();
                final int exposedPx = g.exposedInViewport(start, end);
                window.dispatchMaskChangedIfNeeded(
                        mHost,
                        pos,
                        g.maskFraction(exposedPx),
                        g.focalFraction(exposedPx),
                        exposedPx,
                        fullExtent,
                        mItemMaskListener);
            }
        }
    }

    void syncWindowMasks() {
        if (mSyncingWindowMasks) {
            mNeedsWindowMaskResync = true;
            return;
        }
        mSyncingWindowMasks = true;
        try {
            do {
                mNeedsWindowMaskResync = false;
                final boolean hostHwEligible = isHostHardwareEligible();
                for (int i = 0; i < mHost.getChildCount(); i++) {
                    final View child = mHost.getChildAt(i);
                    if (child instanceof CarouselWindow) {
                        syncWindowMask((CarouselWindow) child, hostHwEligible);
                    }
                }
            } while (mNeedsWindowMaskResync);
        } finally {
            mSyncingWindowMasks = false;
        }
    }

    private boolean isHostHardwareEligible() {
        return !mHost.hasSoftwareLayerInHierarchy() && mHost.isHardwareAccelerated();
    }

    private void prepareWindowMask(final CarouselWindow window, final boolean hostHwEligible) {
        window.updateMaskConfig(
                mCornerRadiusPx,
                mHardwareShaderMaskingEnabled && !mAgslUnavailable,
                hostHwEligible,
                mAgslUnavailableCallback);
    }

    private void syncWindowMask(final CarouselWindow window, final boolean hostHwEligible) {
        window.configureMask(
                mCornerRadiusPx,
                mHardwareShaderMaskingEnabled && !mAgslUnavailable,
                hostHwEligible,
                mAgslUnavailableCallback);
    }

    void setPreset(final MaskedCarouselView.Preset preset) {
        if (mPreset != preset) {
            mPreset = preset;
            requestReflow();
        }
    }

    void setPreferred(final int width) {
        if (width <= 0) throw new IllegalArgumentException("Preferred card width must be positive");
        if (mPreferred != width) {
            mPreferred = width;
            requestReflow();
        }
    }

    private void requestReflow() {
        mReflow = true;
        mHost.requestLayout();
    }

    long focalOffsetForPosition(final int position) {
        final CarouselGeometry g = geometry();
        return g.focalScroll(position);
    }

    int getCurrentFocalPosition() {
        return geometry().focalPosition(mScroll);
    }

    int getReachableStopCount() {
        final int count = getAdapterCount();
        if (count <= 0) {
            return 0;
        }
        if (mainExtent() <= 0) {
            return count;
        }
        final CarouselGeometry g = geometry();
        if (g.isCircularActive()) {
            return count;
        }
        if (g.maxScroll() <= 0L) {
            return 1;
        }
        return Math.min(count, g.maxFocalIndex() + 1);
    }

    boolean isNonFocalPreview(final View row, final int position) {
        final CarouselGeometry g = geometry();
        final int full = g.fullWidth();
        if (full <= 0 || position == INVALID_POSITION) {
            return false;
        }
        if (row instanceof CarouselWindow) {
            final CarouselWindow window = (CarouselWindow) row;
            if (window.isCropped()) {
                return true;
            }
            if (g.isUncontainedFlow()) {
                final int start =
                        mVertical
                                ? window.getTop() - mHost.getPaddingTop()
                                : window.getLeft() - mHost.getPaddingLeft();
                final int end =
                        mVertical
                                ? window.getBottom() - mHost.getPaddingTop()
                                : window.getRight() - mHost.getPaddingLeft();
                return g.exposedInViewport(start, end) < full;
            }
        }
        return false;
    }

    boolean readIndicatorPageState(final int[] outCountAndPage, final float[] outOffsetFraction) {
        final int count = getAdapterCount();
        outCountAndPage[0] = count;
        if (count <= 0) {
            outCountAndPage[1] = 0;
            outOffsetFraction[0] = 0f;
            return true;
        }
        final CarouselGeometry g = geometry();
        final int st = g.step();
        if (count == 1 || st <= 0) {
            outCountAndPage[1] = 0;
            outOffsetFraction[0] = 0f;
            return true;
        }
        if (g.isCircularActive()) {
            final long cycle = g.cycleLength();
            final long mod = CarouselGeometry.floorModLong(mScroll, cycle);
            final int page = (int) Math.min(count - 1L, mod / st);
            final float frac = (float) (mod - (long) page * st) / (float) st;
            outCountAndPage[1] = page;
            outOffsetFraction[0] = Math.max(0f, Math.min(1f, frac));
            return true;
        }
        final long max = g.maxScroll();
        if (max <= 0L) {
            outCountAndPage[1] = 0;
            outOffsetFraction[0] = 0f;
            return true;
        }
        final long bounded = g.clamp(mScroll);
        final int maxIdx = g.maxFocalIndex();
        if (bounded >= max) {
            outCountAndPage[1] = maxIdx;
            outOffsetFraction[0] = 0f;
            return true;
        }
        final int page = (int) Math.min(maxIdx, bounded / st);
        final long lowerScroll = g.focalScroll(page);
        final long upperScroll = g.focalScroll(Math.min(maxIdx, page + 1));
        final long span = upperScroll - lowerScroll;
        final float frac =
                span <= 0L
                        ? 0f
                        : Math.max(
                                0f, Math.min(1f, (float) (bounded - lowerScroll) / (float) span));
        outCountAndPage[1] = page;
        outOffsetFraction[0] = frac;
        return true;
    }

    @Override
    protected int initialMediaDirection() {
        return isHorizontalRtl() ? -1 : 1;
    }

    @Override
    protected int upcomingPosition(final int displacement, final int end, final int previous) {
        final int step = (displacement < 0) != isHorizontalRtl() ? 1 : -1;
        final int raw;
        if (previous != INVALID_POSITION) {
            raw = previous + step;
        } else {
            final View edge = mCells.get(step > 0 ? mCells.size() - 1 : 0);
            raw = getPosition(edge) + step;
        }
        if (geometry().isCircularActive()) {
            final int count = getAdapterCount();
            return count > 0 ? CarouselGeometry.floorModInt(raw, count) : INVALID_POSITION;
        }
        return raw;
    }

    @Override
    protected int mediaDimension(final int position, final boolean width) {
        return width
                ? getChildWidthMeasureSpecSize(position)
                : getChildHeightMeasureSpecSize(position);
    }

    @Override
    public int getViewGroupSize(final ViewGroup viewGroup) {
        return mVertical
                ? ViewGroupUtilities.getViewGroupMeasuredHeight(viewGroup)
                : ViewGroupUtilities.getViewGroupMeasuredWidth(viewGroup);
    }

    @Override
    public int getCellStart(final View view) {
        return mVertical ? view.getTop() : view.getLeft();
    }

    @Override
    public int getCellEnd(final View view) {
        return mVertical ? view.getBottom() : view.getRight();
    }

    @Override
    public int getCellSize(final View view) {
        return mVertical ? view.getMeasuredHeight() : view.getMeasuredWidth();
    }

    @Override
    public int getCellBreadth(final View view) {
        return mVertical ? view.getMeasuredWidth() : view.getMeasuredHeight();
    }

    @Override
    public void measure(final ViewGroup parent, final int widthSpec, final int heightSpec) {
        final int width =
                Math.max(
                        0,
                        View.MeasureSpec.getSize(widthSpec)
                                - mHost.getPaddingLeft()
                                - mHost.getPaddingRight());
        final int height =
                Math.max(
                        0,
                        View.MeasureSpec.getSize(heightSpec)
                                - mHost.getPaddingTop()
                                - mHost.getPaddingBottom());
        if (mReflow || width != mWidth || height != mHeight) {
            beginGridReflow();
            final CarouselGeometry previous = mPlacedGeometry != null ? mPlacedGeometry : mGeometry;
            mOldStep = previous == null ? 0 : previous.step();
            mReflow = false;
            mWidth = width;
            mHeight = height;
            mGeometry = null;
            endGridReflow();
        }
        super.measure(parent, widthSpec, heightSpec);
    }

    private int mainExtent() {
        return mVertical ? mHeight : mWidth;
    }

    private int crossExtent() {
        return mVertical ? mWidth : mHeight;
    }

    private CarouselGeometry geometry() {
        final int count = getAdapterCount();
        if (mGeometry == null || mCount != count) {
            mCount = count;
            mGeometry =
                    new CarouselGeometry(
                            mainExtent(),
                            getCellSpacing(),
                            mPreferred,
                            mPeek,
                            mPreset,
                            count,
                            mCircularScroll);
        }
        return mGeometry;
    }

    private boolean hostRtl() {
        return mHost.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
    }

    private boolean isHorizontalRtl() {
        return !mVertical && hostRtl();
    }

    @Override
    protected int boundCacheScrollDirection(final int displacement) {
        if (displacement == 0) return 0;
        return (displacement < 0) != isHorizontalRtl() ? 1 : -1;
    }

    @Override
    protected int estimateAverageItemExtent() {
        final int step = geometry().step();
        return step > 0 ? step : super.estimateAverageItemExtent();
    }

    @Override
    protected int leadingEdgeRemainingPx(final int adapterScrollDirection) {
        final int step = geometry().step();
        if (step <= 0) {
            return 0;
        }
        final long rem = floorMod(mScroll, step);
        return adapterScrollDirection >= 0 ? (int) (rem == 0L ? 0L : step - rem) : (int) rem;
    }

    @Override
    protected boolean resolvePixelRange(
            final long startDeltaPx,
            final long endDeltaPx,
            final int viewportSize,
            final int[] outFirstLast) {
        final int count = getAdapterCount();
        final int main = mainExtent();
        if (count <= 0 || main <= 0 || endDeltaPx < startDeltaPx) {
            outFirstLast[0] = INVALID_POSITION;
            outFirstLast[1] = INVALID_POSITION;
            return false;
        }
        final CarouselGeometry g = geometry();
        final int step = g.step();
        if (step <= 0) {
            outFirstLast[0] = INVALID_POSITION;
            outFirstLast[1] = INVALID_POSITION;
            return false;
        }
        final long totalExtent = (long) count * step;
        if (g.isCircularActive()) {
            final long baseScroll = floorMod(mScroll, totalExtent);
            final long qStart =
                    startDeltaPx > Long.MAX_VALUE - baseScroll
                            ? Long.MAX_VALUE
                            : baseScroll + startDeltaPx;
            final long qEnd =
                    endDeltaPx > Long.MAX_VALUE - baseScroll
                            ? Long.MAX_VALUE
                            : baseScroll + endDeltaPx;
            final long effectiveEnd = Math.max(qStart, qEnd - 1L);
            final long rawFirst = floorDiv(qStart, step);
            final long rawLast = floorDiv(effectiveEnd, step);
            return resolveCellIntervalToPositions(rawFirst, rawLast, count, count, outFirstLast);
        }
        final long baseScroll = mScroll;
        final long rawSpan = endDeltaPx - startDeltaPx;
        final long span = rawSpan < 0L ? totalExtent : Math.max(1L, rawSpan);
        long qStart =
                startDeltaPx > Long.MAX_VALUE - baseScroll
                        ? Long.MAX_VALUE
                        : baseScroll + startDeltaPx;
        long qEnd =
                endDeltaPx > Long.MAX_VALUE - baseScroll ? Long.MAX_VALUE : baseScroll + endDeltaPx;
        if (qEnd <= 0L) {
            qStart = 0L;
            qEnd = span;
        } else if (qStart < 0L) {
            qStart = 0L;
        }
        if (qStart >= totalExtent) {
            qEnd = totalExtent;
            qStart = span >= totalExtent ? 0L : totalExtent - span;
        }
        final long effectiveEnd = Math.max(qStart, qEnd - 1L);
        final long rawFirst = floorDiv(qStart, step);
        final long rawLast = floorDiv(effectiveEnd, step);
        final int first = (int) Math.max(0L, Math.min((long) count - 1L, rawFirst));
        final int last = (int) Math.max(first, Math.min((long) count - 1L, rawLast));
        outFirstLast[0] = first;
        outFirstLast[1] = last;
        return true;
    }

    @Override
    protected boolean canShiftDrawnCells() {
        return false;
    }

    @Override
    protected boolean savesItemPositionAnchor() {
        return true;
    }

    @Override
    protected boolean hasVariableCellMembership() {
        return true;
    }

    @Override
    protected boolean supportsSubpixelCanvasTranslation() {
        return false;
    }

    @Override
    protected void invalidatePixelIndex() {
        captureStepBeforeCountChange();
        super.invalidatePixelIndex();
    }

    @Override
    protected boolean invalidateItemGeometry(
            final int first, final int end, final boolean structural) {
        if (structural) {
            captureStepBeforeCountChange();
        }
        return structural;
    }

    private void captureStepBeforeCountChange() {
        if (!mCells.isEmpty()
                && mPlacedGeometry != null
                && mOldStep == 0
                && mPlacedGeometry.step() > 0
                && mCount != getAdapterCount()) {
            mOldStep = mPlacedGeometry.step();
        }
    }

    @Override
    public int measureBreadth(final ViewGroup parent, final int spec) {
        return View.MeasureSpec.getSize(spec);
    }

    @Override
    protected int getChildWidthMeasureSpecMode() {
        return View.MeasureSpec.EXACTLY;
    }

    @Override
    protected int getChildHeightMeasureSpecMode() {
        return View.MeasureSpec.EXACTLY;
    }

    @Override
    protected int getChildWidthMeasureSpecSize(final int p) {
        return mVertical ? mWidth : geometry().fullWidth();
    }

    @Override
    protected int getChildHeightMeasureSpecSize(final int p) {
        return mVertical ? geometry().fullWidth() : mHeight;
    }

    @Override
    void discardReflowAnchor() {
        mOldStep = 0;
    }

    @Override
    protected int revealCellStart(final int position) {
        return getStartSizePadding();
    }

    @Override
    int drawnRevealDisplacement(final View drawn, final int start, final int end) {
        final CarouselGeometry g = mGeometry;
        if (g == null) {
            return 0;
        }
        final int drawnExtent = mVertical ? drawn.getHeight() : drawn.getWidth();
        if (g.isUncontainedFlow()) {
            final int paddingStart = mVertical ? mHost.getPaddingTop() : mHost.getPaddingLeft();
            final int itemStart = (mVertical ? drawn.getTop() : drawn.getLeft()) - paddingStart;
            final int itemEnd = (mVertical ? drawn.getBottom() : drawn.getRight()) - paddingStart;
            if (g.exposedInViewport(itemStart, itemEnd) >= g.fullWidth()) {
                return 0;
            }
            return getScrollToPositionDistance(mHost, getPosition(drawn));
        }
        if (drawnExtent >= g.fullWidth()) return 0;
        final int position = getPosition(drawn);
        if (g.isCircularActive()) {
            return getScrollToPositionDistance(mHost, position);
        }
        final long first = g.focalScroll(position - g.largeCount() + 1);
        final long last = g.focalScroll(position);
        final long delta = Math.max(first, Math.min(mScroll, last)) - mScroll;
        return bounded(isHorizontalRtl() ? delta : -delta);
    }

    @Override
    protected long cellStartForEdge(final int position, final int edge) {
        final CarouselGeometry layout = geometry();
        final long scroll = layout.scrollForEdge(position, edge, isHorizontalRtl());
        return getStartSizePadding() + (long) position * layout.step() - scroll;
    }

    @Override
    int preferredAnchorCellIndex() {
        final CarouselGeometry g = !mCells.isEmpty() ? mPlacedGeometry : null;
        if (g != null && g.isCircularActive()) {
            final int step = g.step();
            if (step > 0) {
                final long focalSlot = CarouselGeometry.floorDivLong(mScroll + step / 2L, step);
                for (int i = 0; i < mCells.size(); i++) {
                    final View cell = mCells.get(i);
                    if (cell instanceof CarouselWindow
                            && ((CarouselWindow) cell).mVirtualSlot == focalSlot) {
                        return i;
                    }
                }
            }
            final int focalPos = g.focalPosition(mScroll);
            for (int i = 0; i < mCells.size(); i++) {
                final View cell = mCells.get(i);
                if (getPosition(cell) == focalPos) {
                    return i;
                }
            }
        }
        return INVALID_POSITION;
    }

    @Override
    protected int getPlacedSceneStart(final View row) {
        final CarouselGeometry g;
        if (!mCells.isEmpty() && mPlacedGeometry != null) {
            g = mPlacedGeometry;
        } else if (mGeometry != null) {
            g = mGeometry;
        } else {
            g = geometry();
        }
        final int step = g.step();
        if (g.isCircularActive() && step > 0) {
            if (row instanceof CarouselWindow) {
                final long slot = ((CarouselWindow) row).mVirtualSlot;
                if (slot != Long.MIN_VALUE) {
                    return bounded(getStartSizePadding() + slot * step - mScroll);
                }
            }
            final long baseScroll =
                    g.cycleLength() > 0L
                            ? CarouselGeometry.floorModLong(mScroll, g.cycleLength())
                            : mScroll;
            return bounded(getStartSizePadding() + (long) getPosition(row) * step - baseScroll);
        }
        return bounded(getStartSizePadding() + (long) getPosition(row) * step - mScroll);
    }

    @Override
    public int gapAnchorPosition() {
        return INVALID_POSITION;
    }

    @Override
    public int gapAnchorOffset() {
        return 0;
    }

    @Override
    public boolean isPositionDrawn(final int p) {
        return getViewForPosition(p) != null;
    }

    @Override
    public int placeWindow(
            final int anchor, final int anchorOffset, final int displacement, final int size) {
        final int generation = bindingGeneration();
        final CarouselGeometry g = geometry();
        final boolean isRtl = isHorizontalRtl();
        final boolean viewRtl = hostRtl();
        final int main = mainExtent();
        final int cross = crossExtent();
        final long relative = anchorOffset - (long) getStartSizePadding();
        final long offset =
                mOldStep > 0 ? Math.round(relative * (double) g.step() / mOldStep) : relative;
        long before = mCells.isEmpty() ? g.clamp((long) anchor * g.step() - offset) : mScroll;
        if (mOldStep > 0
                && !g.isCircularActive()
                && (g.end(anchor, before) <= g.start(anchor, before))) {
            before = g.focalScroll(anchor);
        }
        mOldStep = 0;
        mScroll = g.clamp(before + (isRtl ? (long) displacement : -(long) displacement));
        final int applied = bounded(isRtl ? mScroll - before : before - mScroll);
        checkGeneration(generation);
        final long firstSlot = g.firstVirtual(mScroll);
        final long endSlot = g.endVirtualExclusive(mScroll);
        int firstVisible = INVALID_POSITION;
        int lastVisible = INVALID_POSITION;
        if (cross > 0) {
            for (long slot = firstSlot; slot < endSlot; slot++) {
                if (g.endForSlot(slot, mScroll) > g.startForSlot(slot, mScroll)
                        && g.isPrimarySlotForPosition(slot, mScroll, firstSlot, endSlot)) {
                    final int p = g.adapterPosition(slot);
                    if (firstVisible == INVALID_POSITION) {
                        firstVisible = p;
                    }
                    lastVisible = p;
                }
            }
        }
        syncBoundCacheViewportRange(firstVisible, lastVisible, applied, main);
        final int direction = boundCacheScrollDirection(applied);
        if (direction >= 0) {
            int i = 0;
            while (i < mCells.size()) {
                final View row = mCells.get(i);
                if (isRowOutOfWindow(row, g, firstSlot, endSlot, cross)) {
                    detachViewportView(mCells.remove(i));
                    checkGeneration(generation);
                } else {
                    i++;
                }
            }
        } else {
            for (int i = mCells.size() - 1; i >= 0; i--) {
                final View row = mCells.get(i);
                if (isRowOutOfWindow(row, g, firstSlot, endSlot, cross)) {
                    detachViewportView(mCells.remove(i));
                    checkGeneration(generation);
                }
            }
        }
        final boolean hostHwEligible = isHostHardwareEligible();
        final boolean circular = g.isCircularActive();
        final int fullExtent = g.fullWidth();
        int child = 0;
        for (long slot = firstSlot; slot < endSlot && cross > 0; slot++) {
            final int start = g.startForSlot(slot, mScroll);
            final int last = g.endForSlot(slot, mScroll);
            if (last <= start || !g.isPrimarySlotForPosition(slot, mScroll, firstSlot, endSlot)) {
                continue;
            }
            final int p = g.adapterPosition(slot);
            final View row;
            if (child < mCells.size() && matchesCellSlot(mCells.get(child), slot, p, circular)) {
                row = mCells.get(child);
            } else {
                final int width = getChildWidthMeasureSpec(p);
                final int height = getChildHeightMeasureSpec(p);
                row = mAdapterViewManager.getView(mHost, p, width, height, viewRtl);
                checkGeneration(generation);
                if (row instanceof CarouselWindow) {
                    ((CarouselWindow) row).mVirtualSlot = slot;
                }
                mCells.add(child, row);
                attachViewportView(row, p, child);
                checkGeneration(generation);
                mAdapterViewManager.measureAfterAttachment(row, width, height);
                checkGeneration(generation);
            }
            final int exposedPx = g.exposedInViewport(start, last);
            final float maskFraction = g.maskFraction(exposedPx);
            final float focalFraction = g.focalFraction(exposedPx);
            final boolean interceptTap = mTapToFocusEnabled && exposedPx < fullExtent;
            if (row instanceof CarouselWindow) {
                final CarouselWindow window = (CarouselWindow) row;
                window.mVirtualSlot = slot;
                window.configureCarouselState(
                        mVertical, isRtl, mItemMaskParallaxFactor, interceptTap);
                prepareWindowMask(window, hostHwEligible);
            }
            if (mVertical) {
                final int left = mHost.getPaddingLeft();
                final int top = mHost.getPaddingTop() + start;
                row.layout(left, top, left + mWidth, top + (last - start));
            } else {
                final int left = mHost.getPaddingLeft() + (isRtl ? mWidth - last : start);
                final int top = mHost.getPaddingTop();
                row.layout(left, top, left + (last - start), top + mHeight);
            }
            if (row instanceof CarouselWindow) {
                final CarouselWindow window = (CarouselWindow) row;
                window.syncMaskToBounds();
                window.dispatchMaskChangedIfNeeded(
                        mHost,
                        p,
                        maskFraction,
                        focalFraction,
                        exposedPx,
                        fullExtent,
                        mItemMaskListener);
            }
            row.setSelected(isViewSelected(p));
            checkGeneration(generation);
            child++;
        }
        mPlacedGeometry = g;
        return applied;
    }

    private boolean isRowOutOfWindow(
            final View row,
            final CarouselGeometry g,
            final long firstSlot,
            final long endSlot,
            final int cross) {
        if (cross <= 0) {
            return true;
        }
        if (g.isCircularActive()) {
            if (!(row instanceof CarouselWindow)) {
                return true;
            }
            final long slot = ((CarouselWindow) row).mVirtualSlot;
            return slot < firstSlot
                    || slot >= endSlot
                    || getPosition(row) != g.adapterPosition(slot)
                    || g.endForSlot(slot, mScroll) <= g.startForSlot(slot, mScroll)
                    || !g.isPrimarySlotForPosition(slot, mScroll, firstSlot, endSlot);
        }
        final int p = getPosition(row);
        return p < firstSlot || p >= endSlot || g.end(p, mScroll) <= g.start(p, mScroll);
    }

    private boolean matchesCellSlot(
            final View row, final long slot, final int position, final boolean circular) {
        if (getPosition(row) != position) {
            return false;
        }
        if (!circular) {
            return true;
        }
        return row instanceof CarouselWindow && ((CarouselWindow) row).mVirtualSlot == slot;
    }

    private void checkGeneration(final int generation) {
        if (generation != bindingGeneration()) throw new AdapterViewManager.StaleSceneBinding();
    }

    private static int bounded(final long value) {
        return (int) Math.max(-Integer.MAX_VALUE, Math.min(Integer.MAX_VALUE, value));
    }

    @Override
    long exactScrollOffset() {
        return isHorizontalRtl() ? -mScroll : mScroll;
    }

    @Override
    public boolean hasAScrollTarget() {
        return geometry().maxScroll() > 0;
    }

    @Override
    int accessibilityForwardDirection() {
        return isHorizontalRtl() ? -1 : 1;
    }

    @Override
    boolean canScrollForInput(final int direction) {
        final CarouselGeometry g = geometry();
        if (g.isCircularActive()) {
            return direction != 0;
        }
        final int logical = isHorizontalRtl() ? -direction : direction;
        return logical > 0 ? mScroll < g.maxScroll() : logical < 0 && mScroll > 0;
    }

    boolean isFocalSnapEnabled() {
        return mFocalSnapEnabled;
    }

    void setFocalSnapEnabled(final boolean enabled) {
        mFocalSnapEnabled = enabled;
    }

    @Override
    boolean hasFocalSnap() {
        return mFocalSnapEnabled && getAdapterCount() > 0 && geometry().maxScroll() > 0L;
    }

    @Override
    int getFocalSnapDistance() {
        if (!hasFocalSnap()) {
            return 0;
        }
        return nearestFocalAdjustment(0, 0f);
    }

    @Override
    int getFocalFlingSnapAdjustment(final int displacement, final float velocityPxPerSec) {
        if (!hasFocalSnap()) {
            return 0;
        }
        return nearestFocalAdjustment(displacement, velocityPxPerSec);
    }

    @Override
    int projectedFocalScrollItem(final int displacement) {
        final CarouselGeometry g = geometry();
        final int step = g.step();
        final int count = getAdapterCount();
        if (step <= 0 || count <= 0) {
            return INVALID_POSITION;
        }
        final boolean isRtl = isHorizontalRtl();
        final long projectedScroll =
                g.clamp(mScroll + (isRtl ? (long) displacement : -(long) displacement));
        final long targetScroll = nearestReachableFocalScroll(g, projectedScroll, 0f);
        return g.focalPosition(targetScroll);
    }

    @Override
    public float getScrollBarRange() {
        final int main = mainExtent();
        if (getAdapterCount() <= 0 || main <= 0) {
            return 0f;
        }
        final CarouselGeometry g = geometry();
        final double range;
        if (g.isCircularActive()) {
            final long cycle = g.cycleLength();
            if (cycle <= 0L) {
                return 0f;
            }
            range = (double) cycle + (double) main;
        } else {
            range = (double) g.maxScroll() + (double) main;
        }
        return (float) Math.min((double) Integer.MAX_VALUE, range);
    }

    private static double scrollBarScale(final double range) {
        return range > Integer.MAX_VALUE ? (double) Integer.MAX_VALUE / range : 1.0;
    }

    @Override
    public float getScrollBarOffset() {
        final int main = mainExtent();
        if (getAdapterCount() <= 0 || main <= 0) {
            return 0f;
        }
        final CarouselGeometry g = geometry();
        final boolean isRtl = isHorizontalRtl();
        if (g.isCircularActive()) {
            final long cycle = g.cycleLength();
            if (cycle <= 0L) {
                return 0f;
            }
            final double range = (double) cycle + (double) main;
            final long mod = CarouselGeometry.floorModLong(mScroll, cycle);
            final long logical = isRtl ? cycle - mod : mod;
            return (float) ((double) logical * scrollBarScale(range));
        }
        final long maxScroll = g.maxScroll();
        final double range = (double) maxScroll + (double) main;
        final long clamped = g.clamp(mScroll);
        final long logical = isRtl ? maxScroll - clamped : clamped;
        return (float) ((double) logical * scrollBarScale(range));
    }

    @Override
    public float getScrollBarExtent() {
        final int main = mainExtent();
        if (getAdapterCount() <= 0 || main <= 0) {
            return 0f;
        }
        final CarouselGeometry g = geometry();
        final double range;
        if (g.isCircularActive()) {
            final long cycle = g.cycleLength();
            if (cycle <= 0L) {
                return 0f;
            }
            range = (double) cycle + (double) main;
        } else {
            range = (double) g.maxScroll() + (double) main;
        }
        return (float) ((double) main * scrollBarScale(range));
    }

    @Override
    int getMagneticSnapAdjustment(
            final ViewGroup viewGroup, final int displacement, final float velocityPxPerSec) {
        final int count = getAdapterCount();
        if (mainExtent() <= 0 || count <= 0) {
            return 0;
        }
        final CarouselGeometry g = geometry();
        final int step = g.step();
        final long maxScroll = g.maxScroll();
        if (step <= 0 || maxScroll <= 0L) {
            return 0;
        }
        final boolean isRtl = isHorizontalRtl();
        final long projectedScroll =
                g.clamp(mScroll + (isRtl ? (long) displacement : -(long) displacement));
        final long lowerScroll;
        final long upperScroll;
        if (g.isCircularActive()) {
            final long lowerSlot = CarouselGeometry.floorDivLong(projectedScroll, step);
            lowerScroll = lowerSlot * step;
            upperScroll = (lowerSlot + 1L) * step;
        } else {
            final int maxFocalIndex = g.maxFocalIndex();
            final int lowerIndex = (int) Math.min(maxFocalIndex, projectedScroll / step);
            final int upperIndex = Math.min(maxFocalIndex, lowerIndex + 1);
            lowerScroll = g.focalScroll(lowerIndex);
            upperScroll = g.focalScroll(upperIndex);
        }
        final int lowerTarget = bounded(isRtl ? lowerScroll - mScroll : mScroll - lowerScroll);
        final int upperTarget = bounded(isRtl ? upperScroll - mScroll : mScroll - upperScroll);
        final MagneticSnapPolicy policy = mHost.getMagneticSnapPolicy();
        final int chosen =
                policy != null
                        ? policy.selectCandidateTarget(
                                displacement, lowerTarget, upperTarget, velocityPxPerSec)
                        : MagneticSnapPolicy.preferCandidate(
                                displacement, lowerTarget, upperTarget, velocityPxPerSec);
        final long rawTargetScroll =
                chosen == lowerTarget
                        ? lowerScroll
                        : (chosen == upperTarget
                                ? upperScroll
                                : g.clamp(mScroll + (isRtl ? (long) chosen : -(long) chosen)));
        final long clampedScroll = clampTargetScrollToMaxFlingItems(g, rawTargetScroll);
        final long clampedTarget = isRtl ? clampedScroll - mScroll : mScroll - clampedScroll;
        return bounded(clampedTarget - (long) displacement);
    }

    private int nearestFocalAdjustment(final int displacement, final float velocityPxPerSec) {
        final CarouselGeometry g = geometry();
        final int step = g.step();
        final int count = getAdapterCount();
        if (step <= 0 || g.maxScroll() <= 0L || count <= 0) {
            return 0;
        }
        final boolean isRtl = isHorizontalRtl();
        final long projectedScroll =
                g.clamp(mScroll + (isRtl ? (long) displacement : -(long) displacement));
        final float logicalScrollVelocity = isRtl ? velocityPxPerSec : -velocityPxPerSec;
        final long targetScroll =
                clampTargetScrollToMaxFlingItems(
                        g, nearestReachableFocalScroll(g, projectedScroll, logicalScrollVelocity));
        final long targetDisplacement = isRtl ? targetScroll - mScroll : mScroll - targetScroll;
        return bounded(targetDisplacement - displacement);
    }

    private long clampTargetScrollToMaxFlingItems(
            final CarouselGeometry g, final long targetScroll) {
        final int maxFlingItems = mHost.getMaxFlingItems();
        final int step = g.step();
        if (maxFlingItems <= 0 || step <= 0 || g.maxScroll() <= 0L) {
            return targetScroll;
        }
        if (g.isCircularActive()) {
            final long anchorSlot = CarouselGeometry.floorDivLong(mScroll + step / 2L, step);
            final long targetSlot = CarouselGeometry.floorDivLong(targetScroll + step / 2L, step);
            final long minSlot = anchorSlot - maxFlingItems;
            final long maxSlot = anchorSlot + maxFlingItems;
            final long clampedSlot = Math.max(minSlot, Math.min(maxSlot, targetSlot));
            return clampedSlot * step;
        }
        final int anchorIndex = g.focalPosition(mScroll);
        final int targetIndex = g.focalPosition(targetScroll);
        final int minIndex = Math.max(0, anchorIndex - maxFlingItems);
        final int maxIndex = Math.min(g.maxFocalIndex(), anchorIndex + maxFlingItems);
        final int clampedIndex = Math.max(minIndex, Math.min(maxIndex, targetIndex));
        return g.focalScroll(clampedIndex);
    }

    private static long nearestReachableFocalScroll(
            final CarouselGeometry geometry,
            final long projectedScroll,
            final float logicalScrollVelocity) {
        final int step = geometry.step();
        final long maxScroll = geometry.maxScroll();
        if (step <= 0 || maxScroll <= 0L) {
            return 0L;
        }
        final long reference =
                geometry.isCircularActive() ? projectedScroll : geometry.clamp(projectedScroll);
        final long lowerScroll;
        final long upperScroll;
        if (geometry.isCircularActive()) {
            final long lowerSlot = CarouselGeometry.floorDivLong(reference, step);
            lowerScroll = lowerSlot * step;
            upperScroll = (lowerSlot + 1L) * step;
        } else {
            final int maxFocalIndex = geometry.maxFocalIndex();
            final int lowerIndex = (int) Math.min(maxFocalIndex, reference / step);
            final int upperIndex = Math.min(maxFocalIndex, lowerIndex + 1);
            lowerScroll = geometry.focalScroll(lowerIndex);
            upperScroll = geometry.focalScroll(upperIndex);
        }
        final long distLower = reference - lowerScroll;
        final long distUpper = upperScroll - reference;
        if (distLower < distUpper) {
            return lowerScroll;
        }
        if (distUpper < distLower) {
            return upperScroll;
        }
        return logicalScrollVelocity > 0f ? upperScroll : lowerScroll;
    }

    @Override
    public int getScrollToPositionDistance(final ViewGroup parent, final int position) {
        final CarouselGeometry g = geometry();
        final int count = getAdapterCount();
        final int step = g.step();
        if (count <= 0 || step <= 0) {
            return 0;
        }
        final long delta;
        if (g.isCircularActive()) {
            final long cycle = g.cycleLength();
            final long targetMod = (long) CarouselGeometry.floorModInt(position, count) * step;
            final long currentMod = CarouselGeometry.floorModLong(mScroll, cycle);
            final long forward = CarouselGeometry.floorModLong(targetMod - currentMod, cycle);
            final long backward = forward - cycle;
            delta = forward <= -backward ? forward : backward;
        } else {
            delta = g.focalScroll(position) - mScroll;
        }
        return bounded(isHorizontalRtl() ? delta : -delta);
    }

    @Override
    public int getSeekDistance(final ViewGroup parent, final int position) {
        return getScrollToPositionDistance(parent, position);
    }

    @Override
    public int getSeekStepLimit(final ViewGroup parent, final int position) {
        return getScrollToPositionDistance(parent, position);
    }

    @Override
    public int neighbor(final int source, final int direction) {
        final int step;
        if (mVertical) {
            if (direction != View.FOCUS_UP && direction != View.FOCUS_DOWN) {
                return INVALID_POSITION;
            }
            step = direction == View.FOCUS_DOWN ? 1 : -1;
        } else {
            if (direction != View.FOCUS_LEFT && direction != View.FOCUS_RIGHT) {
                return INVALID_POSITION;
            }
            step = (direction == View.FOCUS_RIGHT) != isHorizontalRtl() ? 1 : -1;
        }
        final int count = getAdapterCount();
        if (count <= 0) {
            return INVALID_POSITION;
        }
        final Adapter adapter = mHost.getAdapter();
        if (geometry().isCircularActive()) {
            for (int offset = 1; offset < count; offset++) {
                final int p = CarouselGeometry.floorModInt(source + step * offset, count);
                if (!(adapter instanceof ListAdapter) || ((ListAdapter) adapter).isEnabled(p)) {
                    return p;
                }
            }
            return INVALID_POSITION;
        }
        for (int p = source + step; p >= 0 && p < count; p += step) {
            if (!(adapter instanceof ListAdapter) || ((ListAdapter) adapter).isEnabled(p)) {
                return p;
            }
        }
        return INVALID_POSITION;
    }

    private static final class AgslUnavailableCallback implements Runnable {
        private final MaskedCarouselLayout mLayout;

        private AgslUnavailableCallback(final MaskedCarouselLayout layout) {
            mLayout = layout;
        }

        @Override
        public void run() {
            mLayout.markAgslUnavailable();
        }
    }
}
