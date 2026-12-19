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

    MaskedCarouselLayout(
            final MaskedCarouselView<?> host,
            final AdapterViewManager recycler,
            final MaskedCarouselView.Preset preset,
            final int preferred,
            final int peek,
            final int spacing) {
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
        mHost = host;
        mPreset = preset;
        mPreferred = preferred;
        mPeek = peek;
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
            mOldStep = mGeometry == null ? 0 : mGeometry.step();
            beginGridReflow();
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
        long before = g.clamp((long) anchor * g.step() - offset);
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
        int child = 0;
        for (int p = first; p < end && mHeight > 0; p++) {
            final int start = g.start(p, mScroll), last = g.end(p, mScroll);
            if (last <= start) continue;
            final View row;
            if (child < mCells.size() && getPosition(mCells.get(child)) == p)
                row = mCells.get(child);
            else {
                row =
                        mAdapterViewManager.getView(
                                mHost,
                                p,
                                getChildWidthMeasureSpec(p),
                                getChildHeightMeasureSpec(p));
                checkGeneration(generation);
                mCells.add(child, row);
                attachViewportView(row, p, child);
                checkGeneration(generation);
            }
            final int left = mHost.getPaddingLeft() + (rtl() ? mWidth - last : start);
            final int top = mHost.getPaddingTop();
            row.layout(left, top, left + last - start, top + mHeight);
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
}
