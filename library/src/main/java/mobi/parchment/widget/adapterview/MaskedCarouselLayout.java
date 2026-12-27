// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.ListAdapter;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;

final class MaskedCarouselLayout extends ListLayoutManager implements SpatialLayout {
    private final MaskedCarouselView<?> mHost;
    private final int mPeek;
    MaskedCarouselView.Preset mPreset;
    int mPreferred;
    private CarouselGeometry mGeometry;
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

    @Override
    protected int initialMediaDirection() {
        return rtl() ? -1 : 1;
    }

    @Override
    protected int upcomingPosition(final int displacement, final int end, final int previous) {
        final int step = (displacement < 0) != rtl() ? 1 : -1;
        if (previous != INVALID_POSITION) return previous + step;
        final View edge = mCells.get(step > 0 ? mCells.size() - 1 : 0);
        return getPosition(edge) + step;
    }

    @Override
    protected int mediaDimension(final int position, final boolean width) {
        return width
                ? getChildWidthMeasureSpecSize(position)
                : getChildHeightMeasureSpecSize(position);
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
            mOldStep = mGeometry == null ? 0 : mGeometry.step();
            mReflow = false;
            mWidth = width;
            mHeight = height;
            mGeometry = null;
            endGridReflow();
        }
        super.measure(parent, widthSpec, heightSpec);
    }

    private CarouselGeometry geometry() {
        final int count = getAdapterCount();
        if (mGeometry == null || mCount != count) {
            mCount = count;
            mGeometry =
                    new CarouselGeometry(
                            mWidth,
                            getCellSpacing(),
                            mPreferred,
                            mPeek,
                            mPreset == MaskedCarouselView.Preset.MULTI_BROWSE,
                            count);
        }
        return mGeometry;
    }

    private boolean rtl() {
        return mHost.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
    }

    @Override
    protected int boundCacheScrollDirection(final int displacement) {
        if (displacement == 0) return 0;
        return (displacement < 0) != rtl() ? 1 : -1;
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
        if (count <= 0 || mWidth <= 0 || endDeltaPx < startDeltaPx) {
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
        final long rawSpan = endDeltaPx - startDeltaPx;
        final long span = rawSpan < 0L ? totalExtent : Math.max(1L, rawSpan);
        long qStart =
                startDeltaPx > Long.MAX_VALUE - mScroll ? Long.MAX_VALUE : mScroll + startDeltaPx;
        long qEnd = endDeltaPx > Long.MAX_VALUE - mScroll ? Long.MAX_VALUE : mScroll + endDeltaPx;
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
    protected boolean invalidateItemGeometry(
            final int first, final int end, final boolean structural) {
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
        return geometry().fullWidth();
    }

    @Override
    protected int getChildHeightMeasureSpecSize(final int p) {
        return mHeight;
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
        if (drawn.getWidth() >= g.fullWidth()) return 0;
        final int position = getPosition(drawn);
        final long first = g.focalScroll(position - g.largeCount() + 1);
        final long last = g.focalScroll(position);
        final long delta = Math.max(first, Math.min(mScroll, last)) - mScroll;
        return bounded(rtl() ? delta : -delta);
    }

    @Override
    protected long cellStartForEdge(final int position, final int edge) {
        final CarouselGeometry layout = geometry();
        final long scroll = layout.scrollForEdge(position, edge, rtl());
        return getStartSizePadding() + (long) position * layout.step() - scroll;
    }

    @Override
    protected int getPlacedSceneStart(final View row) {
        return bounded(
                getStartSizePadding() + (long) getPosition(row) * geometry().step() - mScroll);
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
        final long relative = anchorOffset - (long) getStartSizePadding();
        final long offset =
                mOldStep > 0 ? Math.round(relative * (double) g.step() / mOldStep) : relative;
        long before = mCells.isEmpty() ? g.clamp((long) anchor * g.step() - offset) : mScroll;
        if (mOldStep > 0 && (g.end(anchor, before) <= g.start(anchor, before)))
            before = g.focalScroll(anchor);
        mOldStep = 0;
        mScroll = g.clamp(before + (rtl() ? (long) displacement : -(long) displacement));
        final int applied = bounded(rtl() ? mScroll - before : before - mScroll);
        checkGeneration(generation);
        final int first = g.first(mScroll), end = g.endExclusive(mScroll);
        int firstVisible = INVALID_POSITION;
        int lastVisible = INVALID_POSITION;
        if (mHeight > 0) {
            for (int p = first; p < end; p++) {
                if (g.end(p, mScroll) > g.start(p, mScroll)) {
                    if (firstVisible == INVALID_POSITION) firstVisible = p;
                    lastVisible = p;
                }
            }
        }
        syncBoundCacheViewportRange(firstVisible, lastVisible, applied, size);
        final int direction = boundCacheScrollDirection(applied);
        if (direction >= 0) {
            int i = 0;
            while (i < mCells.size()) {
                final View row = mCells.get(i);
                final int p = getPosition(row);
                if (p < first
                        || p >= end
                        || mHeight <= 0
                        || g.end(p, mScroll) <= g.start(p, mScroll)) {
                    detachViewportView(mCells.remove(i));
                    checkGeneration(generation);
                } else {
                    i++;
                }
            }
        } else {
            for (int i = mCells.size() - 1; i >= 0; i--) {
                final View row = mCells.get(i);
                final int p = getPosition(row);
                if (p < first
                        || p >= end
                        || mHeight <= 0
                        || g.end(p, mScroll) <= g.start(p, mScroll)) {
                    detachViewportView(mCells.remove(i));
                    checkGeneration(generation);
                }
            }
        }
        final boolean hostHwEligible = isHostHardwareEligible();
        int child = 0;
        for (int p = first; p < end && mHeight > 0; p++) {
            final int start = g.start(p, mScroll), last = g.end(p, mScroll);
            if (last <= start) continue;
            final View row;
            if (child < mCells.size() && getPosition(mCells.get(child)) == p)
                row = mCells.get(child);
            else {
                final int width = getChildWidthMeasureSpec(p);
                final int height = getChildHeightMeasureSpec(p);
                row = mAdapterViewManager.getView(mHost, p, width, height, rtl());
                checkGeneration(generation);
                mCells.add(child, row);
                attachViewportView(row, p, child);
                checkGeneration(generation);
                mAdapterViewManager.measureAfterAttachment(row, width, height);
                checkGeneration(generation);
            }
            final int left = mHost.getPaddingLeft() + (rtl() ? mWidth - last : start);
            final int top = mHost.getPaddingTop();
            if (row instanceof CarouselWindow) {
                prepareWindowMask((CarouselWindow) row, hostHwEligible);
            }
            row.layout(left, top, left + last - start, top + mHeight);
            if (row instanceof CarouselWindow) {
                ((CarouselWindow) row).syncMaskToBounds();
            }
            row.setSelected(isViewSelected(p));
            checkGeneration(generation);
            child++;
        }
        return applied;
    }

    private void checkGeneration(final int generation) {
        if (generation != bindingGeneration()) throw new AdapterViewManager.StaleSceneBinding();
    }

    private static int bounded(final long value) {
        return (int) Math.max(-Integer.MAX_VALUE, Math.min(Integer.MAX_VALUE, value));
    }

    @Override
    long exactScrollOffset() {
        return rtl() ? -mScroll : mScroll;
    }

    @Override
    public boolean hasAScrollTarget() {
        return geometry().maxScroll() > 0;
    }

    @Override
    int accessibilityForwardDirection() {
        return rtl() ? -1 : 1;
    }

    @Override
    boolean canScrollForInput(final int direction) {
        final int logical = rtl() ? -direction : direction;
        return logical > 0 ? mScroll < geometry().maxScroll() : logical < 0 && mScroll > 0;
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
        if (step <= 0 || getAdapterCount() <= 0) {
            return INVALID_POSITION;
        }
        final long projectedScroll =
                g.clamp(mScroll + (rtl() ? (long) displacement : -(long) displacement));
        final long targetScroll = nearestReachableFocalScroll(g, projectedScroll, 0f);
        return (int) Math.min(getAdapterCount() - 1L, targetScroll / step);
    }

    @Override
    public float getScrollBarRange() {
        if (getAdapterCount() <= 0 || mWidth <= 0) {
            return 0f;
        }
        final double range = (double) geometry().maxScroll() + (double) mWidth;
        return (float) Math.min((double) Integer.MAX_VALUE, range);
    }

    private static double scrollBarScale(final double range) {
        return range > Integer.MAX_VALUE ? (double) Integer.MAX_VALUE / range : 1.0;
    }

    @Override
    public float getScrollBarOffset() {
        if (getAdapterCount() <= 0 || mWidth <= 0) {
            return 0f;
        }
        final CarouselGeometry g = geometry();
        final long maxScroll = g.maxScroll();
        final double range = (double) maxScroll + (double) mWidth;
        final long clamped = g.clamp(mScroll);
        final long logical = rtl() ? maxScroll - clamped : clamped;
        return (float) ((double) logical * scrollBarScale(range));
    }

    @Override
    public float getScrollBarExtent() {
        if (getAdapterCount() <= 0 || mWidth <= 0) {
            return 0f;
        }
        final double range = (double) geometry().maxScroll() + (double) mWidth;
        return (float) ((double) mWidth * scrollBarScale(range));
    }

    @Override
    int getMagneticSnapAdjustment(
            final ViewGroup viewGroup, final int displacement, final float velocityPxPerSec) {
        if (mWidth <= 0 || getAdapterCount() <= 0) {
            return 0;
        }
        final CarouselGeometry g = geometry();
        final int step = g.step();
        final long maxScroll = g.maxScroll();
        if (step <= 0 || maxScroll <= 0L || getAdapterCount() <= 0) {
            return 0;
        }
        final boolean isRtl = rtl();
        final long projectedScroll =
                g.clamp(mScroll + (isRtl ? (long) displacement : -(long) displacement));
        final int maxFocalIndex = (int) (maxScroll / step);
        final int lowerIndex = (int) Math.min(maxFocalIndex, projectedScroll / step);
        final int upperIndex = Math.min(maxFocalIndex, lowerIndex + 1);
        final long lowerScroll = g.focalScroll(lowerIndex);
        final long upperScroll = g.focalScroll(upperIndex);
        final int lowerTarget = bounded(isRtl ? lowerScroll - mScroll : mScroll - lowerScroll);
        final int upperTarget = bounded(isRtl ? upperScroll - mScroll : mScroll - upperScroll);
        final MagneticSnapPolicy policy = mHost.getMagneticSnapPolicy();
        final int chosen =
                policy != null
                        ? policy.selectCandidateTarget(
                                displacement, lowerTarget, upperTarget, velocityPxPerSec)
                        : MagneticSnapPolicy.preferCandidate(
                                displacement, lowerTarget, upperTarget, velocityPxPerSec);
        return bounded((long) chosen - (long) displacement);
    }

    private int nearestFocalAdjustment(final int displacement, final float velocityPxPerSec) {
        final CarouselGeometry g = geometry();
        final int step = g.step();
        if (step <= 0 || g.maxScroll() <= 0L || getAdapterCount() <= 0) {
            return 0;
        }
        final long projectedScroll =
                g.clamp(mScroll + (rtl() ? (long) displacement : -(long) displacement));
        final float logicalScrollVelocity = rtl() ? velocityPxPerSec : -velocityPxPerSec;
        final long targetScroll =
                nearestReachableFocalScroll(g, projectedScroll, logicalScrollVelocity);
        final long targetDisplacement = rtl() ? targetScroll - mScroll : mScroll - targetScroll;
        return bounded(targetDisplacement - displacement);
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
        final int maxFocalIndex = (int) (maxScroll / step);
        final long clamped = geometry.clamp(projectedScroll);
        final int lowerIndex = (int) Math.min(maxFocalIndex, clamped / step);
        final int upperIndex = Math.min(maxFocalIndex, lowerIndex + 1);
        final long lowerScroll = geometry.focalScroll(lowerIndex);
        final long upperScroll = geometry.focalScroll(upperIndex);
        final long distLower = clamped - lowerScroll;
        final long distUpper = upperScroll - clamped;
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
        final long delta = geometry().focalScroll(position) - mScroll;
        return bounded(rtl() ? delta : -delta);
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
        if (direction != View.FOCUS_LEFT && direction != View.FOCUS_RIGHT) return INVALID_POSITION;
        final int step = (direction == View.FOCUS_RIGHT) != rtl() ? 1 : -1;
        final Adapter adapter = mHost.getAdapter();
        for (int p = source + step; p >= 0 && p < getAdapterCount(); p += step)
            if (!(adapter instanceof ListAdapter) || ((ListAdapter) adapter).isEnabled(p)) return p;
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
