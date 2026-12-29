// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.ListAdapter;
import androidx.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.engine.CarouselEngine;

final class MaskedCarouselLayout extends LayoutManager<View>
        implements SpatialLayout, Runnable, ThermalGovernor.TierListener {
    static final int AGSL_AUTO = 0;
    static final int AGSL_EXPLICIT_ENABLED = 1;
    static final int AGSL_EXPLICIT_DISABLED = 2;

    private final MaskedCarouselView<?> mHost;
    private final int mPeek;
    private final int[] mVisibleRangeScratch = new int[2];
    MaskedCarouselView.Preset mPreset;
    int mPreferred;
    private CarouselEngine mGeometry;
    private CarouselEngine mPlacedGeometry;
    private int mWidth, mHeight, mCount = -1, mOldStep;
    private long mScroll;
    private boolean mReflow = true;
    private float mCornerRadiusPx;
    private int mHardwareShaderMode = AGSL_AUTO;
    private boolean mAgslUnavailable;
    private boolean mSyncingWindowMasks, mNeedsWindowMaskResync;
    private boolean mFocalSnapEnabled, mVertical, mCircularScroll, mTapToFocusEnabled;
    private float mItemMaskParallaxFactor = 0.5f;
    private MaskedCarouselView.OnCarouselItemMaskListener mItemMaskListener;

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
        if (spacing < 0 || preferred <= 0) {
            throw new IllegalArgumentException(
                    "Carousel needs positive card width and nonnegative spacing");
        }
        mCornerRadiusPx = CarouselLayoutMath.validateCornerRadius(cornerRadiusPx);
        mHost = host;
        mPreset = preset;
        mPreferred = preferred;
        mPeek = peek;
        syncScrollDirection();
    }

    @Override
    public void run() {
        markAgslUnavailable();
    }

    float getCardCornerRadius() {
        return mCornerRadiusPx;
    }

    void setCardCornerRadius(final float radiusPx) {
        final float normalized = CarouselLayoutMath.validateCornerRadius(radiusPx);
        if (Float.compare(mCornerRadiusPx, normalized) == 0) return;
        mCornerRadiusPx = normalized;
        syncWindowMasks();
        mHost.invalidate();
    }

    @Override
    public void onThermalTierChanged() {
        if (mHardwareShaderMode == AGSL_AUTO) syncWindowMasks();
    }

    boolean isHardwareShaderMaskingEnabled() {
        if (mHardwareShaderMode == AGSL_EXPLICIT_ENABLED) return true;
        if (mHardwareShaderMode == AGSL_EXPLICIT_DISABLED) return false;
        return mHost.currentThermalTier() == ThermalGovernor.Tier.NOMINAL
                && !mHost.systemEnvironmentHub().prefersOutlineMasks();
    }

    void setHardwareShaderMaskingEnabled(final boolean enabled) {
        final int nextMode = enabled ? AGSL_EXPLICIT_ENABLED : AGSL_EXPLICIT_DISABLED;
        if (mHardwareShaderMode == nextMode) return;
        mHardwareShaderMode = nextMode;
        syncWindowMasks();
        mHost.invalidate();
    }

    int hardwareShaderModeForTest() {
        return mHardwareShaderMode;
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
            syncScrollDirection();
            mReflow = true;
            mHost.requestLayout();
        }
    }

    void syncScrollDirection() {
        getScrollDirectionManager().setOrder(false, logicalRtl());
    }

    @Override
    boolean logicalRtl() {
        return !mVertical && mHost.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
    }

    boolean isCircularScrollEnabled() {
        return mCircularScroll;
    }

    @Override
    boolean isCircular() {
        return geometry().isCircular();
    }

    void setCircularScroll(final boolean circular) {
        if (mCircularScroll != circular) {
            mCircularScroll = circular;
            mReflow = true;
            mHost.requestLayout();
        }
    }

    float getItemMaskParallaxFactor() {
        return mItemMaskParallaxFactor;
    }

    void setItemMaskParallaxFactor(final float factor) {
        final float normalized = CarouselLayoutMath.validateMaskParallaxFactor(factor);
        if (Float.compare(mItemMaskParallaxFactor, normalized) == 0) return;
        mItemMaskParallaxFactor = normalized;
        final boolean isRtl = logicalRtl();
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
        if (mTapToFocusEnabled == enabled) return;
        mTapToFocusEnabled = enabled;
        for (int i = 0; i < mHost.getChildCount(); i++) {
            final View child = mHost.getChildAt(i);
            if (child instanceof CarouselWindow) {
                final CarouselWindow window = (CarouselWindow) child;
                window.setInterceptTapForFocus(
                        enabled && isNonFocalPreview(window, getPosition(window)));
            }
        }
    }

    @Nullable
    MaskedCarouselView.OnCarouselItemMaskListener getOnCarouselItemMaskListener() {
        return mItemMaskListener;
    }

    private int mainExtent() {
        return mVertical ? mHeight : mWidth;
    }

    private int exposedInViewport(final CarouselEngine g, final View view) {
        final int pad = mVertical ? mHost.getPaddingTop() : mHost.getPaddingLeft();
        return g.exposedInViewport(
                (mVertical ? view.getTop() : view.getLeft()) - pad,
                (mVertical ? view.getBottom() : view.getRight()) - pad);
    }

    void setOnCarouselItemMaskListener(
            @Nullable final MaskedCarouselView.OnCarouselItemMaskListener listener) {
        if (mItemMaskListener == listener) return;
        mItemMaskListener = listener;
        if (listener == null || mGeometry == null || mHost.getChildCount() <= 0) return;
        final CarouselEngine g = geometry();
        final int fullExtent = g.fullWidth();
        if (fullExtent <= 0) return;
        for (int i = 0; i < mHost.getChildCount(); i++) {
            final View child = mHost.getChildAt(i);
            if (child instanceof CarouselWindow) {
                final CarouselWindow window = (CarouselWindow) child;
                final int pos = getPosition(window);
                if (pos == INVALID_POSITION) continue;
                final int exposedPx = exposedInViewport(g, window);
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
                final boolean hostHwEligible =
                        !mHost.hasSoftwareLayerInHierarchy() && mHost.isHardwareAccelerated();
                final boolean shaderAllowed = isHardwareShaderMaskingEnabled() && !mAgslUnavailable;
                for (int i = 0; i < mHost.getChildCount(); i++) {
                    final View child = mHost.getChildAt(i);
                    if (child instanceof CarouselWindow) {
                        ((CarouselWindow) child)
                                .configureMask(
                                        mCornerRadiusPx, shaderAllowed, hostHwEligible, this);
                    }
                }
            } while (mNeedsWindowMaskResync);
        } finally {
            mSyncingWindowMasks = false;
        }
    }

    void setPreset(final MaskedCarouselView.Preset preset) {
        if (mPreset != preset) {
            mPreset = preset;
            mReflow = true;
            mHost.requestLayout();
        }
    }

    void setPreferred(final int width) {
        if (width <= 0) throw new IllegalArgumentException("Preferred card width must be positive");
        if (mPreferred != width) {
            mPreferred = width;
            mReflow = true;
            mHost.requestLayout();
        }
    }

    long focalOffsetForPosition(final int position) {
        return geometry().focalScroll(position);
    }

    int getCurrentFocalPosition() {
        return geometry().focalPosition(mScroll);
    }

    int getReachableStopCount() {
        return CarouselLayoutMath.reachableStopCount(geometry(), getAdapterCount(), mainExtent());
    }

    boolean isNonFocalPreview(final View row, final int position) {
        final CarouselEngine g = geometry();
        final int full = g.fullWidth();
        if (full <= 0 || position == INVALID_POSITION || !(row instanceof CarouselWindow)) {
            return false;
        }
        final CarouselWindow window = (CarouselWindow) row;
        return window.isCropped() || (g.isUncontainedFlow() && exposedInViewport(g, window) < full);
    }

    boolean readIndicatorPageState(final int[] outCountAndPage, final float[] outOffsetFraction) {
        return CarouselLayoutMath.readIndicatorPageState(
                geometry(), getAdapterCount(), mScroll, outCountAndPage, outOffsetFraction);
    }

    @Override
    protected boolean usesStandardCellLayout() {
        return false;
    }

    @Override
    protected boolean supportsTabFocusNavigation() {
        return false;
    }

    @Override
    protected int upcomingPosition(final int displacement, final int end, final int previous) {
        final int step = displacement < 0 ? 1 : -1;
        final int raw =
                previous != INVALID_POSITION
                        ? previous + step
                        : getPosition(mCells.get(step > 0 ? mCells.size() - 1 : 0)) + step;
        if (geometry().isCircular()) {
            final int count = getAdapterCount();
            return count > 0 ? CarouselGeometry.floorModInt(raw, count) : INVALID_POSITION;
        }
        return raw;
    }

    @Override
    protected int mediaDimension(final int position, final boolean width) {
        return width
                ? (mVertical ? mWidth : geometry().fullWidth())
                : (mVertical ? geometry().fullWidth() : mHeight);
    }

    @Override
    public void measure(final ViewGroup parent, final int widthSpec, final int heightSpec) {
        syncScrollDirection();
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
            final CarouselEngine prev = mPlacedGeometry != null ? mPlacedGeometry : mGeometry;
            mOldStep = prev == null ? 0 : prev.step();
            mReflow = false;
            mWidth = width;
            mHeight = height;
            mGeometry = null;
            endGridReflow();
        }
        super.measure(parent, widthSpec, heightSpec);
    }

    private CarouselEngine geometry() {
        final int count = getAdapterCount();
        if (mGeometry == null || mCount != count) {
            mCount = count;
            mGeometry =
                    CarouselGeometry.create(
                            mVertical ? mHeight : mWidth,
                            getCellSpacing(),
                            mPreferred,
                            mPeek,
                            mPreset,
                            count,
                            mCircularScroll);
        }
        return mGeometry;
    }

    @Override
    protected int estimateAverageItemExtent() {
        final int step = geometry().step();
        return step > 0 ? step : super.estimateAverageItemExtent();
    }

    @Override
    protected int leadingEdgeRemainingPx(final int adapterScrollDirection) {
        return CarouselLayoutMath.leadingEdgeRemainingPx(
                geometry(), mScroll, adapterScrollDirection);
    }

    @Override
    protected boolean resolvePixelRange(
            final long startDeltaPx,
            final long endDeltaPx,
            final int viewportSize,
            final int[] outFirstLast) {
        return CarouselLayoutMath.resolvePixelRange(
                geometry(),
                getAdapterCount(),
                mVertical ? mHeight : mWidth,
                mScroll,
                startDeltaPx,
                endDeltaPx,
                outFirstLast);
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

    private void saveOldStepIfNeeded() {
        if (!mCells.isEmpty()
                && mPlacedGeometry != null
                && mOldStep == 0
                && mPlacedGeometry.step() > 0
                && mCount != getAdapterCount()) {
            mOldStep = mPlacedGeometry.step();
        }
    }

    @Override
    protected void invalidatePixelIndex() {
        saveOldStepIfNeeded();
        super.invalidatePixelIndex();
    }

    @Override
    protected boolean invalidateItemGeometry(
            final int first, final int end, final boolean structural) {
        if (structural) saveOldStepIfNeeded();
        return structural;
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
        final CarouselEngine g = mGeometry;
        if (g == null) return 0;
        final int position = getPosition(drawn);
        if (g.isUncontainedFlow()) {
            return isNonFocalPreview(drawn, position)
                    ? getScrollToPositionDistance(mHost, position)
                    : 0;
        }
        if ((mVertical ? drawn.getHeight() : drawn.getWidth()) >= g.fullWidth()) return 0;
        return g.isCircular()
                ? getScrollToPositionDistance(mHost, position)
                : CarouselLayoutMath.drawnRevealDisplacement(g, mScroll, position);
    }

    @Override
    protected long cellStartForEdge(final int position, final int edge) {
        final CarouselEngine layout = geometry();
        final long scroll = layout.scrollForEdge(position, edge, logicalRtl());
        return getStartSizePadding() + (long) position * layout.step() - scroll;
    }

    @Override
    int preferredAnchorCellIndex() {
        final CarouselEngine g = !mCells.isEmpty() ? mPlacedGeometry : null;
        if (g == null || !g.isCircular()) return INVALID_POSITION;
        final int step = g.step();
        final long focalSlot =
                step > 0
                        ? CarouselGeometry.floorDivLong(mScroll + step / 2L, step)
                        : Long.MIN_VALUE;
        final int focalPos = g.focalPosition(mScroll);
        int fallback = INVALID_POSITION;
        for (int i = 0; i < mCells.size(); i++) {
            final View cell = mCells.get(i);
            if (step > 0
                    && cell instanceof CarouselWindow
                    && ((CarouselWindow) cell).mVirtualSlot == focalSlot) {
                return i;
            }
            if (fallback == INVALID_POSITION && getPosition(cell) == focalPos) fallback = i;
        }
        return fallback;
    }

    @Override
    protected int getPlacedSceneStart(final View row) {
        final CarouselEngine g =
                !mCells.isEmpty() && mPlacedGeometry != null
                        ? mPlacedGeometry
                        : (mGeometry != null ? mGeometry : geometry());
        final long slot =
                row instanceof CarouselWindow
                        ? ((CarouselWindow) row).mVirtualSlot
                        : Long.MIN_VALUE;
        return CarouselLayoutMath.computePlacedSceneStart(
                g, getStartSizePadding(), mScroll, getPosition(row), slot);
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
        syncScrollDirection();
        final int generation = bindingGeneration();
        final CarouselEngine g = geometry();
        final boolean isRtl = logicalRtl();
        final boolean viewRtl = mHost.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        final int main = mVertical ? mHeight : mWidth;
        final int cross = mVertical ? mWidth : mHeight;
        final long before =
                CarouselLayoutMath.computePlaceWindowBeforeScroll(
                        g,
                        mOldStep,
                        mCells.isEmpty(),
                        anchor,
                        anchorOffset,
                        getStartSizePadding(),
                        mScroll);
        mOldStep = 0;
        mScroll = g.clamp(before - (long) displacement);
        final int applied = CarouselLayoutMath.bounded(before - mScroll);
        if (generation != bindingGeneration()) throw new AdapterViewManager.StaleSceneBinding();
        final long firstSlot = g.firstSlot(mScroll);
        final long endSlot = g.endExclusiveSlot(mScroll);
        if (cross > 0) {
            CarouselLayoutMath.findVisibleRange(
                    g, mScroll, firstSlot, endSlot, mVisibleRangeScratch);
        } else {
            mVisibleRangeScratch[0] = INVALID_POSITION;
            mVisibleRangeScratch[1] = INVALID_POSITION;
        }
        syncBoundCacheViewportRange(
                mVisibleRangeScratch[0], mVisibleRangeScratch[1], applied, main);
        final boolean forwardEvict = boundCacheScrollDirection(applied) >= 0;
        for (int i = forwardEvict ? 0 : mCells.size() - 1;
                forwardEvict ? i < mCells.size() : i >= 0; ) {
            final View row = mCells.get(i);
            final long rowSlot =
                    row instanceof CarouselWindow
                            ? ((CarouselWindow) row).mVirtualSlot
                            : Long.MIN_VALUE;
            if (cross <= 0
                    || CarouselLayoutMath.isSlotOutOfWindow(
                            g, mScroll, firstSlot, endSlot, rowSlot, getPosition(row))) {
                detachViewportView(mCells.remove(i));
                if (generation != bindingGeneration()) {
                    throw new AdapterViewManager.StaleSceneBinding();
                }
                if (!forwardEvict) i--;
            } else {
                i += forwardEvict ? 1 : -1;
            }
        }

        final boolean hostHwEligible =
                !mHost.hasSoftwareLayerInHierarchy() && mHost.isHardwareAccelerated();
        final boolean shaderAllowed = isHardwareShaderMaskingEnabled() && !mAgslUnavailable;
        final boolean circular = g.isCircular();
        final int fullExtent = g.fullWidth();
        int child = 0;
        for (long slot = firstSlot; slot < endSlot && cross > 0; slot++) {
            final int start = g.startForSlot(slot, mScroll);
            final int last = g.endForSlot(slot, mScroll);
            if (last <= start || !g.isPrimarySlotForPosition(slot, mScroll, firstSlot, endSlot)) {
                continue;
            }
            final int p = g.adapterPosition(slot);
            final View existing = child < mCells.size() ? mCells.get(child) : null;
            final View row;
            if (existing != null
                    && getPosition(existing) == p
                    && (!circular
                            || (existing instanceof CarouselWindow
                                    && ((CarouselWindow) existing).mVirtualSlot == slot))) {
                row = existing;
            } else {
                final int width = getChildWidthMeasureSpec(p);
                final int height = getChildHeightMeasureSpec(p);
                row = mAdapterViewManager.getView(mHost, p, width, height, viewRtl);
                if (generation != bindingGeneration()) {
                    throw new AdapterViewManager.StaleSceneBinding();
                }
                if (row instanceof CarouselWindow) ((CarouselWindow) row).mVirtualSlot = slot;
                mCells.add(child, row);
                attachViewportView(row, p, child);
                if (generation != bindingGeneration()) {
                    throw new AdapterViewManager.StaleSceneBinding();
                }
                mAdapterViewManager.measureAfterAttachment(row, width, height);
                if (generation != bindingGeneration()) {
                    throw new AdapterViewManager.StaleSceneBinding();
                }
            }
            final int exposedPx = g.exposedInViewport(start, last);
            if (row instanceof CarouselWindow) {
                final CarouselWindow window = (CarouselWindow) row;
                window.mVirtualSlot = slot;
                window.configureCarouselState(
                        mVertical,
                        isRtl,
                        mItemMaskParallaxFactor,
                        mTapToFocusEnabled && exposedPx < fullExtent);
                window.updateMaskConfig(mCornerRadiusPx, shaderAllowed, hostHwEligible, this);
            }
            final int left =
                    mHost.getPaddingLeft() + (mVertical ? 0 : (isRtl ? mWidth - last : start));
            final int top = mHost.getPaddingTop() + (mVertical ? start : 0);
            row.layout(
                    left,
                    top,
                    left + (mVertical ? mWidth : (last - start)),
                    top + (mVertical ? (last - start) : mHeight));
            if (row instanceof CarouselWindow) {
                final CarouselWindow window = (CarouselWindow) row;
                window.syncMaskToBounds();
                window.dispatchMaskChangedIfNeeded(
                        mHost,
                        p,
                        g.maskFraction(exposedPx),
                        g.focalFraction(exposedPx),
                        exposedPx,
                        fullExtent,
                        mItemMaskListener);
            }
            row.setSelected(isViewSelected(p));
            if (generation != bindingGeneration()) throw new AdapterViewManager.StaleSceneBinding();
            child++;
        }
        mPlacedGeometry = g;
        return applied;
    }

    @Override
    long exactScrollOffset() {
        return logicalRtl() ? -mScroll : mScroll;
    }

    @Override
    public boolean hasAScrollTarget() {
        return geometry().maxScroll() > 0;
    }

    @Override
    boolean canScrollForInput(final int direction) {
        final CarouselEngine g = geometry();
        if (g.isCircular()) return direction != 0;
        return direction > 0 ? mScroll < g.maxScroll() : direction < 0 && mScroll > 0;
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
        return hasFocalSnap()
                ? CarouselLayoutMath.nearestFocalAdjustment(
                        geometry(), getAdapterCount(), mScroll, 0, 0f, mHost.getMaxFlingItems())
                : 0;
    }

    @Override
    int getFocalFlingSnapAdjustment(final int displacement, final float velocityPxPerSec) {
        return hasFocalSnap()
                ? CarouselLayoutMath.nearestFocalAdjustment(
                        geometry(),
                        getAdapterCount(),
                        mScroll,
                        displacement,
                        velocityPxPerSec,
                        mHost.getMaxFlingItems())
                : 0;
    }

    @Override
    int projectedFocalScrollItem(final int displacement) {
        final CarouselEngine g = geometry();
        final int count = getAdapterCount();
        if (g.step() <= 0 || count <= 0) return INVALID_POSITION;
        return g.focalPosition(
                CarouselLayoutMath.nearestReachableFocalScroll(
                        g, g.clamp(mScroll - (long) displacement), 0f));
    }

    @Override
    public float getScrollBarRange() {
        final int main = mainExtent();
        return getAdapterCount() <= 0 || main <= 0
                ? 0f
                : (float)
                        Math.min(
                                (double) Integer.MAX_VALUE,
                                CarouselLayoutMath.computeScrollBarRange(geometry(), main));
    }

    @Override
    public float getScrollBarOffset() {
        final int main = mainExtent();
        return getAdapterCount() <= 0 || main <= 0
                ? 0f
                : CarouselLayoutMath.computeScrollBarOffset(
                        geometry(), main, mScroll, logicalRtl());
    }

    @Override
    public float getScrollBarExtent() {
        final int main = mainExtent();
        return getAdapterCount() <= 0 || main <= 0
                ? 0f
                : CarouselLayoutMath.computeScrollBarExtent(geometry(), main);
    }

    @Override
    int getMagneticSnapAdjustment(
            final ViewGroup viewGroup, final int displacement, final float velocityPxPerSec) {
        return CarouselLayoutMath.computeMagneticSnapAdjustment(
                geometry(),
                getAdapterCount(),
                mainExtent(),
                mScroll,
                displacement,
                velocityPxPerSec,
                mHost.getMaxFlingItems(),
                mHost.getMagneticSnapPolicy());
    }

    @Override
    int focusScrollDistance(final int target, final View child, final int direction) {
        final CarouselEngine g = geometry();
        final int count = getAdapterCount();
        if (count <= 0 || g.step() <= 0 || g.maxScroll() <= 0L) return 0;
        if (g.isCircular()) {
            final boolean forwardDir =
                    mVertical
                            ? direction == View.FOCUS_DOWN
                            : (direction == View.FOCUS_RIGHT) != logicalRtl();
            return getScrollDirectionManager()
                    .delta(
                            CarouselLayoutMath.computeCircularFocusDelta(
                                    g, count, mScroll, target, forwardDir));
        }
        return isNonFocalPreview(child, target)
                ? getScrollDirectionManager()
                        .delta(CarouselLayoutMath.bounded(mScroll - g.focalScroll(target)))
                : 0;
    }

    @Override
    int adjacentFocusScrollDelta(final ViewGroup parent, final int position) {
        return getScrollDirectionManager().delta(getScrollToPositionDistance(parent, position));
    }

    @Override
    public int getScrollToPositionDistance(final ViewGroup parent, final int position) {
        return CarouselLayoutMath.computeScrollToPositionDistance(
                geometry(), getAdapterCount(), mScroll, position);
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
            if (direction != View.FOCUS_UP && direction != View.FOCUS_DOWN) return INVALID_POSITION;
            step = direction == View.FOCUS_DOWN ? 1 : -1;
        } else {
            if (direction != View.FOCUS_LEFT && direction != View.FOCUS_RIGHT) {
                return INVALID_POSITION;
            }
            step = (direction == View.FOCUS_RIGHT) != logicalRtl() ? 1 : -1;
        }
        final int count = getAdapterCount();
        if (count <= 0) return INVALID_POSITION;
        final Adapter adapter = mHost.getAdapter();
        final boolean circular = geometry().isCircular();
        final int maxSteps = circular ? count - 1 : count;
        for (int offset = 1; offset <= maxSteps; offset++) {
            final int raw = source + step * offset;
            if (!circular && (raw < 0 || raw >= count)) break;
            final int p = circular ? CarouselGeometry.floorModInt(raw, count) : raw;
            if (!(adapter instanceof ListAdapter) || ((ListAdapter) adapter).isEnabled(p)) return p;
        }
        return INVALID_POSITION;
    }

    @Override
    public void measure(final View view, final ViewGroup viewGroup) {
        mAdapterViewManager.measureView(
                view, getChildWidthMeasureSpec(0), getChildHeightMeasureSpec(0));
    }

    @Override
    protected View getCell(final int adapterPosition) {
        return mAdapterViewManager.getView(
                mViewGroup,
                adapterPosition,
                getChildWidthMeasureSpec(adapterPosition),
                getChildHeightMeasureSpec(adapterPosition));
    }

    @Override
    public void layoutCell(
            final View view,
            final int cellStart,
            final int cellEnd,
            final int firstAdapterPositionInCell,
            final int breadth,
            final int cellSpacing) {
        final int viewBreadth = getViewBreadth(view);
        final int start = (breadth - viewBreadth) / 2;
        getScrollDirectionManager().layout(view, cellStart, cellEnd, start, start + viewBreadth);
    }

    @Override
    protected int getCellCount() {
        return getAdapterCount();
    }

    @Override
    protected int getCellPosition(final int adapterPosition) {
        return adapterPosition;
    }

    @Override
    protected int getFirstAdapterPositionInCell(final int cellPosition) {
        return cellPosition;
    }

    @Override
    protected int getLastAdapterPositionInCell(final int cellPosition) {
        return cellPosition;
    }

    @Override
    protected int getDrawPosition(final List<View> views, final int drawCellPosition) {
        return drawCellPosition;
    }

    @Override
    public View getView(final View view) {
        return view;
    }

    @Override
    public View getFirstView(final View view) {
        return view;
    }

    @Override
    public View getLastView(final View view) {
        return view;
    }

    @Override
    public View getFirstAdapterPositionView(final View view) {
        return view;
    }

    @Override
    public View getLastAdapterPositionView(final View view) {
        return view;
    }

    @Override
    public int getCellViewCount(final View view) {
        return 1;
    }

    @Override
    public View getCellView(final View view, final int viewIndex) {
        return view;
    }

    @Override
    public List<View> getViews(final View view) {
        final List<View> views = new ArrayList<>(1);
        views.add(view);
        return views;
    }

    @Override
    public int getCellStart(final View view) {
        return getViewStart(view);
    }

    @Override
    public int getCellEnd(final View view) {
        return getViewEnd(view);
    }

    @Override
    public int getCellSize(final View view) {
        return getViewSize(view);
    }

    @Override
    public int getCellBreadth(final View view) {
        return getViewBreadth(view);
    }
}
