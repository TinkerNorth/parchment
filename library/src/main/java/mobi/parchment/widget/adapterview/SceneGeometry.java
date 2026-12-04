// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import java.util.Arrays;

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
    private int mWidth;
    private int mHeight;
    private int mBreadthPadding;
    private int mAxisPadding;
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
        beginFrame();
    }

    void beginFrame() {
        final int width = mLayout.mViewGroup.getMeasuredWidth();
        final int height = mLayout.mViewGroup.getMeasuredHeight();
        final int breadthPadding =
                mLayout.getStartBreadthPadding() + mLayout.getEndBreadthPadding();
        final int axisPadding = mLayout.getStartSizePadding() + mLayout.getEndSizePadding();
        final int generation = mLayout.mAdapterViewManager.bindingGeneration();
        final long hints = mLayout.sceneHintGeneration();
        if (mWidth != width
                || mHeight != height
                || mBreadthPadding != breadthPadding
                || mAxisPadding != axisPadding
                || mGeneration != generation
                || mHintGeneration != hints) {
            Arrays.fill(mCells, LayoutManager.INVALID_POSITION);
            mWidth = width;
            mHeight = height;
            mAxisPadding = axisPadding;
            mBreadthPadding = breadthPadding;
            mGeneration = generation;
            mHintGeneration = hints;
            mIndexDisagreed = false;
        }
        mUsingIndex = false;
        mIndexChecked = false;
    }

    private void checkGeneration() {
        if (mGeneration != mLayout.mAdapterViewManager.bindingGeneration()) beginFrame();
    }

    @Override
    public int anchor() {
        return mLayout.sceneAnchor();
    }

    @Override
    public long anchorStart() {
        return mLayout.sceneAnchorStart();
    }

    @Override
    public SnapPosition alignment() {
        return mLayout.sceneAlignment();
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
        return mLayout.sceneSnapAlignment();
    }

    @Override
    public SnapPosition boundAlignment(final SnapPosition fallback) {
        return mLayout.getEffectiveSnapPosition();
    }

    @Override
    public boolean boundsToContent() {
        return mLayout.sceneBoundsToContent();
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

    @Override
    public long extent(final int cell) {
        if (cell < 0 || cell >= count()) return -1;
        checkGeneration();
        final int slot = cell % CACHE_SIZE;
        final Cell drawn = mLayout.drawnScene(cell);
        if (drawn != null) return observe(cell, mLayout.getCellSize(drawn));
        if (mCells[slot] == cell) return mExtents[slot];
        if (indexed()) return indexedExtent(cell);
        final int generation = mGeneration;
        final int size;
        mLayout.mAdapterViewManager.beginSceneBindings();
        try {
            size = mLayout.measureScene(cell);
        } catch (final IllegalStateException | IndexOutOfBoundsException changed) {
            if (generation == mLayout.mAdapterViewManager.bindingGeneration()) throw changed;
            return -1;
        } finally {
            mLayout.mAdapterViewManager.endSceneBindings();
        }
        if (size < 0 || generation != mLayout.mAdapterViewManager.bindingGeneration()) return -1;
        return observe(cell, size);
    }

    int observe(final int cell, final int size) {
        if (mUsingIndex && (!mLayout.measuredIndexIsValid() || indexedExtent(cell) != size)) {
            mIndexDisagreed = true;
            mUsingIndex = false;
            mRevision++;
        }
        final int slot = cell % CACHE_SIZE;
        mCells[slot] = cell;
        mExtents[slot] = size;
        return size;
    }

    private long indexedExtent(final int cell) {
        return mLayout.getIndexedCellStart(cell + 1)
                - mLayout.getIndexedCellStart(cell)
                - spacing();
    }

    boolean indexed() {
        checkGeneration();
        if (mIndexDisagreed) return false;
        if (mIndexChecked) return mUsingIndex;
        mIndexChecked = true;
        if (!mLayout.preparePixelIndex()) return false;
        for (int slot = 0; slot < CACHE_SIZE; slot++) {
            if (mCells[slot] >= 0 && indexedExtent(mCells[slot]) != mExtents[slot]) {
                mIndexDisagreed = true;
                return false;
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
        if (indexed())
            return mLayout.getIndexedCellStart(last) - mLayout.getIndexedCellStart(first);
        if (!traverse && last - first > CACHE_SIZE) return Long.MIN_VALUE;
        long distance = 0;
        for (int cell = first; cell < last; cell++) {
            if (!traverse && mCells[cell % CACHE_SIZE] != cell && mLayout.drawnScene(cell) == null)
                return Long.MIN_VALUE;
            final long extent = extent(cell);
            if (extent < 0) return Long.MIN_VALUE;
            distance += extent + spacing();
        }
        return distance;
    }
}
