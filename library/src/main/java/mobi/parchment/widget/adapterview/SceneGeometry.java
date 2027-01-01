// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import java.util.Arrays;
import mobi.parchment.engine.ParallaxProjectionEngine;

/** Local measurements and lazy access to a plane's exact pixel index. */
final class SceneGeometry<Cell> implements ParallaxStage.Source {
    private static final int CACHE_SIZE = 64;
    private final LayoutManager<Cell> mLayout;
    private final int[] mCells = new int[CACHE_SIZE];
    private final int[] mExtents = new int[CACHE_SIZE];
    private int mGeneration;
    private boolean mIndexDisagreed;
    private boolean mUsingIndex;
    private boolean mIndexChecked;
    private boolean mLayoutRequested;
    private boolean mPredictingHandoff;
    private int mWidth;
    private int mHeight;
    private int mPaddingLeft;
    private int mPaddingTop;
    private int mPaddingRight;
    private int mPaddingBottom;
    private int mLayoutDirection;
    private int mSpacing;
    private long mHintGeneration;
    private long mRevision;

    SceneGeometry(final LayoutManager<Cell> layout) {
        mLayout = layout;
        measured();
    }

    void reconfigured() {
        mRevision++;
        measured();
    }

    void measured() {
        Arrays.fill(mCells, LayoutManager.INVALID_POSITION);
        mIndexDisagreed = false;
        mUsingIndex = false;
        mIndexChecked = false;
        beginFrame();
    }

    void invalidateIndex() {
        mUsingIndex = false;
        mIndexChecked = false;
    }

    void disagreed() {
        if (mUsingIndex) {
            mIndexDisagreed = true;
            mUsingIndex = false;
            mIndexChecked = true;
            mRevision++;
        } else {
            mUsingIndex = false;
            mIndexChecked = false;
        }
    }

    private boolean revisionChanged(final long expectedRevision) {
        return mRevision != expectedRevision;
    }

    void beginFrame() {
        mLayout.beginSceneGeometryFrame();
        final long revisionBefore = mRevision;
        final long hints = mLayout.sceneHintGeneration();
        final boolean reconfiguredDuringCallback = revisionChanged(revisionBefore);
        final int width = mLayout.mViewGroup.getMeasuredWidth();
        final int height = mLayout.mViewGroup.getMeasuredHeight();
        final int paddingLeft = mLayout.mViewGroup.getPaddingLeft();
        final int paddingTop = mLayout.mViewGroup.getPaddingTop();
        final int paddingRight = mLayout.mViewGroup.getPaddingRight();
        final int paddingBottom = mLayout.mViewGroup.getPaddingBottom();
        final int layoutDirection = mLayout.mViewGroup.getLayoutDirection();
        final int spacing = mLayout.getCellSpacing();
        final int generation = mLayout.mAdapterViewManager.bindingGeneration();
        final boolean layoutRequested = mLayout.mViewGroup.isLayoutRequested();
        if (reconfiguredDuringCallback
                || mWidth != width
                || mHeight != height
                || mPaddingLeft != paddingLeft
                || mPaddingTop != paddingTop
                || mPaddingRight != paddingRight
                || mPaddingBottom != paddingBottom
                || mLayoutDirection != layoutDirection
                || mSpacing != spacing
                || mGeneration != generation
                || mHintGeneration != hints) {
            Arrays.fill(mCells, LayoutManager.INVALID_POSITION);
            mWidth = width;
            mHeight = height;
            mPaddingLeft = paddingLeft;
            mPaddingTop = paddingTop;
            mPaddingRight = paddingRight;
            mPaddingBottom = paddingBottom;
            mLayoutDirection = layoutDirection;
            mSpacing = spacing;
            mGeneration = generation;
            if (!reconfiguredDuringCallback) mHintGeneration = hints;
            mLayoutRequested = layoutRequested;
            mIndexDisagreed = false;
            mUsingIndex = false;
            mIndexChecked = false;
            return;
        }
        if (layoutRequested || mLayoutRequested) {
            mLayoutRequested = layoutRequested;
            mUsingIndex = false;
            mIndexChecked = false;
        } else if (mUsingIndex && !mLayout.isScenePixelIndexCurrent()) {
            mUsingIndex = false;
            mIndexChecked = false;
        }
    }

    private void checkGeneration() {
        if (mGeneration != mLayout.mAdapterViewManager.bindingGeneration()) beginFrame();
    }

    @Override
    public int anchor() {
        return mLayout.mCells.isEmpty()
                ? LayoutManager.INVALID_POSITION
                : mLayout.mWindow.startCellPosition();
    }

    @Override
    public long anchorStart() {
        return (long) mLayout.mWindow.offset() - mLayout.getStartSizePadding();
    }

    @Override
    public SnapPosition alignment() {
        final SnapPosition snap = mLayout.getEffectiveSnapPosition();
        return mLayout.isSnapToPosition() && snap != SnapPosition.onScreen
                ? snap
                : SnapPosition.center;
    }

    @Override
    public int count() {
        return Math.max(0, mLayout.getCellCount());
    }

    @Override
    public int viewport() {
        return Math.max(0, mLayout.getSizeInsidePadding(mLayout.mViewGroup));
    }

    @Override
    public int spacing() {
        return mLayout.getCellSpacing();
    }

    @Override
    public boolean circular() {
        return mLayout.isCircular();
    }

    @Override
    public SnapAlignment snapAlignment() {
        return mLayout.mSnap.alignment();
    }

    @Override
    public SnapPosition boundAlignment(final SnapPosition fallback) {
        return mLayout.getEffectiveSnapPosition();
    }

    @Override
    public boolean boundsToContent() {
        return mLayout.mLayoutManagerAttributes.scrollWithinContent()
                || (mLayout.mSnap.alignment() == null
                        && mLayout.getEffectiveSnapPosition() == SnapPosition.onScreen);
    }

    @Override
    public long generation() {
        return ((long) mLayout.mAdapterViewManager.bindingGeneration() << 32) + mRevision;
    }

    @Override
    public long key(final int cell) {
        final int position = mLayout.getFirstAdapterPositionInCell(cell);
        final Long key = mLayout.stableIdAt(position);
        if (key == null)
            throw new IllegalStateException("A keyed scene mapping requires stable adapter IDs");
        return key;
    }

    double handoffDistancePx(final ParallaxProjectionEngine engine, final int direction) {
        final boolean previous = mPredictingHandoff;
        mPredictingHandoff = true;
        try {
            return engine.handoffDistancePx(direction);
        } finally {
            mPredictingHandoff = previous;
        }
    }

    @Override
    public long extent(final int cell) {
        if (cell < 0 || cell >= count()) return -1;
        checkGeneration();
        final int slot = cell % CACHE_SIZE;
        final Cell drawn = mLayout.mPassive.drawnScene(cell);
        if (drawn != null) return observe(cell, mLayout.getCellSize(drawn));
        if (mCells[slot] == cell) return mExtents[slot];
        if (indexed()) {
            final long extent = indexedExtent(cell);
            if (mGeneration == mLayout.mAdapterViewManager.bindingGeneration()
                    && mLayout.isScenePixelIndexCurrent()
                    && extent >= 0) {
                return extent;
            }
            if (mGeneration != mLayout.mAdapterViewManager.bindingGeneration()) {
                invalidateIndex();
                return -1;
            }
            disagreed();
            return -1;
        }
        if (mPredictingHandoff) return -1;
        final int generation = mGeneration;
        final int clears = mLayout.passiveClearCount();
        final int size;
        mLayout.mAdapterViewManager.beginSceneBindings();
        try {
            size = mLayout.mPassive.measureScene(cell, false);
        } catch (final IllegalStateException | IndexOutOfBoundsException changed) {
            if (generation == mLayout.mAdapterViewManager.bindingGeneration()
                    && clears == mLayout.passiveClearCount()) throw changed;
            return -1;
        } finally {
            mLayout.mAdapterViewManager.endSceneBindings();
        }
        if (size < 0
                || generation != mLayout.mAdapterViewManager.bindingGeneration()
                || clears != mLayout.passiveClearCount()) return -1;
        return observe(cell, size);
    }

    int observe(final int cell, final int size) {
        if (mUsingIndex && (!mLayout.isScenePixelIndexCurrent() || indexedExtent(cell) != size)) {
            disagreed();
        }
        final int slot = cell % CACHE_SIZE;
        mCells[slot] = cell;
        mExtents[slot] = size;
        return size;
    }

    private long indexedExtent(final int cell) {
        final long start = mLayout.getIndexedCellStart(cell);
        final long next = mLayout.getIndexedCellStart(cell + 1);
        if (start < 0 || next < 0) return -1;
        return next - start - spacing();
    }

    boolean indexed() {
        checkGeneration();
        if (mIndexDisagreed) return false;
        if (mIndexChecked) return mUsingIndex;
        final int generation = mGeneration;
        final boolean prepared = mLayout.preparePixelIndex();
        if (generation != mLayout.mAdapterViewManager.bindingGeneration()) {
            mUsingIndex = false;
            mIndexChecked = false;
            return false;
        }
        mIndexChecked = true;
        if (!prepared) {
            mUsingIndex = false;
            return false;
        }
        for (int slot = 0; slot < CACHE_SIZE; slot++) {
            if (mCells[slot] >= 0) {
                final long expected = indexedExtent(mCells[slot]);
                if (generation != mLayout.mAdapterViewManager.bindingGeneration()) {
                    mUsingIndex = false;
                    mIndexChecked = false;
                    return false;
                }
                if (!mLayout.isScenePixelIndexCurrent()) {
                    mUsingIndex = false;
                    return false;
                }
                if (expected != mExtents[slot]) {
                    mIndexDisagreed = true;
                    mUsingIndex = false;
                    return false;
                }
            }
        }
        mUsingIndex = true;
        return true;
    }

    @Override
    public long distance(final int first, final int last, final boolean traverse) {
        if (first == last) return 0;
        if (last == first + 1) {
            final long extent = extent(first);
            return extent < 0 ? Long.MIN_VALUE : extent + spacing();
        }
        if (indexed()) {
            final long end = mLayout.getIndexedCellStart(last);
            final long start = mLayout.getIndexedCellStart(first);
            if (mGeneration == mLayout.mAdapterViewManager.bindingGeneration()
                    && mLayout.isScenePixelIndexCurrent()
                    && start >= 0
                    && end >= 0) {
                return end - start;
            }
            if (mGeneration != mLayout.mAdapterViewManager.bindingGeneration()) {
                invalidateIndex();
                return Long.MIN_VALUE;
            }
            disagreed();
            return Long.MIN_VALUE;
        }
        if (!traverse && last - first > CACHE_SIZE) return Long.MIN_VALUE;
        long distance = 0;
        for (int cell = first; cell < last; cell++) {
            if (!traverse
                    && mCells[cell % CACHE_SIZE] != cell
                    && mLayout.mPassive.drawnScene(cell) == null) return Long.MIN_VALUE;
            final long extent = extent(cell);
            if (extent < 0) return Long.MIN_VALUE;
            distance += extent + spacing();
        }
        return distance;
    }
}
