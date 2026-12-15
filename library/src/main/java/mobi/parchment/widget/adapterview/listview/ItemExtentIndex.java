// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.listview;

import android.content.res.Configuration;
import android.graphics.Rect;
import android.view.ViewGroup;
import java.util.Arrays;

/** Cumulative item steps for one adapter generation and measurement environment. */
final class ItemExtentIndex {
    static final int MAX_MATERIALIZED_ROWS = 1_200_000;
    static final int MAX_DELTA_ENTRIES = 4096;
    static final int MAX_PATCHES_PER_FRAME = 4;
    private static final int MAX_INCREMENTAL_REFRESH = 4096;
    private static final int SMALL_REFRESH_THRESHOLD = 64;
    private static final long NO_TOTAL = -1L;
    private static final long NO_START = -1L;
    private static final int NO_POSITION = -1;
    private static final int MODE_NONE = 0;
    private static final int MODE_PREFIX = 1;
    private static final int MODE_SCALAR = 2;

    private final ItemExtentProvider mProvider;
    private final boolean mVertical;
    private final boolean mCircular;
    private long mGeneration;
    private int mMode = MODE_NONE;
    private int mMutationVersion;
    private long mTotal = NO_TOTAL;
    private boolean mTotalStale;
    private boolean mRetired;
    private final int mCount;
    private final ViewGroup mViewport;
    private final int mWidthSpec;
    private final int mHeightSpec;
    private final int mWidth;
    private final int mHeight;
    private final Rect mPadding;
    private final int mLayoutDirection;
    private final Configuration mConfiguration;
    private final int mSpacing;
    private ExtentSumTree.SparseDeltaTree mDeltas;
    private ExtentSumTree mTree;
    private int[] mPendingPositions;
    private long[] mPendingSteps;
    private int mPendingCount;
    private MeasuredRows mMeasured;
    private boolean mSeeking;
    private int mSeekSource;
    private int mSeekDestination;
    private boolean mSeekClamped;
    private boolean mSeekNeedsReseek;
    private int mPatchCountInFrame;

    ItemExtentIndex(
            final ItemExtentProvider provider,
            final int count,
            final ListLayoutManager layout,
            final ViewGroup viewport) {
        mProvider = provider;
        mVertical = layout.isVerticalScroll();
        mCircular = layout.isCircularScroll();
        mCount = count;
        mWidthSpec = layout.getWidthMeasureSpec();
        mHeightSpec = layout.getHeightMeasureSpec();
        mWidth = viewport.getMeasuredWidth();
        mHeight = viewport.getMeasuredHeight();
        mViewport = viewport;
        mPadding =
                new Rect(
                        viewport.getPaddingLeft(),
                        viewport.getPaddingTop(),
                        viewport.getPaddingRight(),
                        viewport.getPaddingBottom());
        mLayoutDirection = viewport.getLayoutDirection();
        mConfiguration = new Configuration(viewport.getResources().getConfiguration());
        mSpacing = layout.getCellSpacing();
    }

    void build() {
        final int version = mMutationVersion;
        mGeneration = mProvider.getItemExtentGeneration(mViewport, mVertical);
        if (mRetired || mCount <= 0 || mMutationVersion != version) {
            return;
        }
        final long total = mProvider.getItemExtentPrefix(mCount, mViewport, mVertical);
        if (mRetired || mMutationVersion != version) {
            return;
        }
        if (isTotalInRange(total)) {
            final long startPrefix = mProvider.getItemExtentPrefix(0, mViewport, mVertical);
            if (mRetired || mMutationVersion != version) {
                return;
            }
            if (startPrefix == 0L) {
                mTotal = total;
                mMode = MODE_PREFIX;
                return;
            }
        }
        if (total != NO_TOTAL) {
            if (!mRetired) {
                ensureMeasuredRows();
            }
            return;
        }
        if (mCircular && mCount > MAX_MATERIALIZED_ROWS) {
            return;
        }
        mTree = new ExtentSumTree();
        mMode = MODE_SCALAR;
    }

    private boolean isTotalInRange(final long total) {
        final long maxTotal = (long) mCount * Integer.MAX_VALUE;
        final boolean atLeastCount = total >= mCount;
        final boolean withinMax = total <= maxTotal;
        return atLeastCount && withinMax;
    }

    boolean matches(
            final ItemExtentProvider provider, final int count, final ListLayoutManager layout) {
        final boolean sameProvider = provider == mProvider;
        if (!sameProvider) {
            return false;
        }
        final boolean vertical = layout.isVerticalScroll();
        final long generation = provider.getItemExtentGeneration(mViewport, vertical);
        final boolean sameGeneration = mGeneration == generation;
        final boolean sameDimensions =
                mCount == count
                        && mVertical == vertical
                        && mCircular == layout.isCircularScroll()
                        && mSpacing == layout.getCellSpacing()
                        && mWidthSpec == layout.getWidthMeasureSpec()
                        && mHeightSpec == layout.getHeightMeasureSpec()
                        && mWidth == mViewport.getMeasuredWidth()
                        && mHeight == mViewport.getMeasuredHeight();
        final boolean sameEnvironment =
                mPadding.left == mViewport.getPaddingLeft()
                        && mPadding.top == mViewport.getPaddingTop()
                        && mPadding.right == mViewport.getPaddingRight()
                        && mPadding.bottom == mViewport.getPaddingBottom()
                        && mLayoutDirection == mViewport.getLayoutDirection()
                        && mConfiguration.equals(mViewport.getResources().getConfiguration());
        return sameGeneration && sameDimensions && sameEnvironment;
    }

    void prepareFrame() {
        if (mRetired || mMode == MODE_NONE) {
            return;
        }
        if (!mSeeking) {
            mPatchCountInFrame = 0;
        }
        if (mMode == MODE_PREFIX) {
            ensureFreshTotal();
        }
    }

    boolean isReadyForSeek() {
        return isKnown() && !(mMode == MODE_PREFIX && mTotalStale);
    }

    int mutationVersion() {
        return mMutationVersion;
    }

    boolean hasFastTotalExtent() {
        if (mRetired || mMode == MODE_NONE) {
            return false;
        }
        if (mMode == MODE_PREFIX) {
            return true;
        }
        return mTree != null && mTree.rowCount() >= mCount;
    }

    void beginSeek(final int sourceCell, final int destinationCell, final boolean clamped) {
        mSeeking = true;
        mSeekSource = sourceCell;
        mSeekDestination = destinationCell;
        mSeekClamped = clamped;
        mSeekNeedsReseek = false;
    }

    boolean seekNeedsReseek() {
        return !mRetired && mSeeking && mSeekNeedsReseek;
    }

    void failSeek() {
        mSeeking = false;
        mSeekNeedsReseek = false;
        if (mMode == MODE_PREFIX) {
            failPrefixIndex();
        } else {
            invalidateKnownExtents();
        }
    }

    void finishSeek() {
        mSeeking = false;
        mSeekNeedsReseek = false;
        mPatchCountInFrame = 0;
    }

    void onRangeChanged(final int firstPosition, final int endPosition) {
        if (mRetired || mMode == MODE_NONE) {
            return;
        }
        final int start = Math.max(0, firstPosition);
        final int end = Math.min(mCount, endPosition);
        if (start >= end) {
            return;
        }
        final int version = ++mMutationVersion;
        if (mMode == MODE_PREFIX) {
            if (mDeltas != null) {
                mDeltas.clearRange(start, end);
            }
            mTotalStale = true;
            return;
        }
        if (mTree == null) {
            return;
        }
        clearPendingScalarRange(start, end);
        final int materialized = mTree.rowCount();
        if (start >= materialized) {
            return;
        }
        final int clampedEnd = Math.min(end, materialized);
        final int affected = clampedEnd - start;
        if (start == 0 && clampedEnd == materialized && affected > SMALL_REFRESH_THRESHOLD) {
            mTree.clear();
            return;
        }
        if (affected > MAX_INCREMENTAL_REFRESH
                || (clampedEnd == materialized && affected > SMALL_REFRESH_THRESHOLD)) {
            mTree.truncate(start);
            return;
        }
        final boolean updated =
                mTree.invalidateRange(
                        start,
                        clampedEnd,
                        new ExtentSumTree.StepProvider() {
                            @Override
                            public long stepAt(final int position) {
                                final int extent =
                                        mProvider.getItemExtent(position, mViewport, mVertical);
                                if (mRetired
                                        || mMode != MODE_SCALAR
                                        || mTree == null
                                        || mMutationVersion != version
                                        || extent <= 0) {
                                    return NO_START;
                                }
                                final long step = (long) extent + mSpacing;
                                return step > 0L ? step : NO_START;
                            }
                        });
        if (!updated && !mRetired && mMutationVersion == version) {
            invalidateKnownExtents();
        }
    }

    void observeDrawn(final int position, final int extent) {
        if (mRetired || mMeasured != null || mMode != MODE_SCALAR) {
            observe(position, extent);
            return;
        }
        if (position < 0 || position >= mCount || extent <= 0) {
            invalidateKnownExtents();
            return;
        }
        if (mTree == null) {
            return;
        }
        if (position < mTree.rowCount()) {
            observeScalarMaterialized(position, extent);
            return;
        }
        observeScalarUnmaterialized(position, extent, false);
    }

    void observe(final int position, final int extent) {
        if (mRetired) {
            return;
        }
        if (mMeasured != null) {
            mMeasured.observe(position, extent, mSpacing);
            return;
        }
        if (!isKnown()) {
            return;
        }
        final boolean outOfRange = position < 0 || position >= mCount || extent <= 0;
        if (outOfRange) {
            if (mMode == MODE_PREFIX) {
                failPrefixIndex();
                recordMeasured(position, extent);
            } else {
                invalidateKnownExtents();
            }
            return;
        }
        if (mMode == MODE_PREFIX) {
            observePrefix(position, extent);
        } else if (mMode == MODE_SCALAR) {
            observeScalar(position, extent);
        }
    }

    private void observePrefix(final int position, final int actualExtent) {
        if (!ensureFreshTotal()) {
            if (!mRetired && mMode == MODE_NONE) {
                recordMeasured(position, actualExtent);
            }
            return;
        }
        final int version = mMutationVersion;
        final long rawStart = rawPrefixStart(position);
        if (mRetired || mMode != MODE_PREFIX || mTotalStale || mMutationVersion != version) {
            if (!mRetired && mMode == MODE_PREFIX && mSeeking) {
                mSeekNeedsReseek = true;
            }
            return;
        }
        if (rawStart < 0L) {
            failPrefixIndex();
            recordMeasured(position, actualExtent);
            return;
        }
        final long rawNext = rawPrefixStart(position + 1);
        if (mRetired || mMode != MODE_PREFIX || mTotalStale || mMutationVersion != version) {
            if (!mRetired && mMode == MODE_PREFIX && mSeeking) {
                mSeekNeedsReseek = true;
            }
            return;
        }
        if (rawNext < 0L) {
            failPrefixIndex();
            recordMeasured(position, actualExtent);
            return;
        }
        final long rawExpected = rawNext - rawStart - mSpacing;
        if (rawExpected <= 0L || rawExpected > Integer.MAX_VALUE) {
            failPrefixIndex();
            recordMeasured(position, actualExtent);
            return;
        }
        final long existingDelta = mDeltas == null ? 0L : mDeltas.deltaAt(position);
        final long expected = rawExpected + existingDelta;
        if (expected == actualExtent) {
            return;
        }
        final long diff = (long) actualExtent - expected;
        mPatchCountInFrame++;
        if (mPatchCountInFrame > MAX_PATCHES_PER_FRAME) {
            failPrefixIndex();
            recordMeasured(position, actualExtent);
            return;
        }
        if (mDeltas == null) {
            mDeltas = new ExtentSumTree.SparseDeltaTree();
        }
        if (!mDeltas.addDelta(position, diff) || mDeltas.entryCount() > MAX_DELTA_ENTRIES) {
            failPrefixIndex();
            recordMeasured(position, actualExtent);
            return;
        }
        final long totalDelta = mDeltas.prefixSum(mCount);
        final long rawTotalStart = mTotal + (long) mCount * mSpacing;
        final long minimumTotalStart = (long) mCount * (1L + mSpacing);
        if (applyDeltaChecked(rawTotalStart, totalDelta, minimumTotalStart) < 0L) {
            failPrefixIndex();
            recordMeasured(position, actualExtent);
            return;
        }
        notePatchedDuringSeek(position);
    }

    private void observeScalar(final int position, final int actualExtent) {
        if (mTree == null) {
            return;
        }
        if (position < mTree.rowCount()) {
            observeScalarMaterialized(position, actualExtent);
            return;
        }
        if (!mSeeking) {
            return;
        }
        observeScalarUnmaterialized(position, actualExtent, true);
    }

    private void observeScalarMaterialized(final int position, final int actualExtent) {
        final long expectedStep = mTree.stepAt(position);
        final long actualStep = (long) actualExtent + mSpacing;
        if (expectedStep == actualStep) {
            return;
        }
        mPatchCountInFrame++;
        if (mPatchCountInFrame > MAX_PATCHES_PER_FRAME) {
            invalidateKnownExtents();
            return;
        }
        if (actualStep <= 0L || !mTree.setStep(position, actualStep)) {
            invalidateKnownExtents();
            return;
        }
        notePatchedDuringSeek(position);
    }

    private void observeScalarUnmaterialized(
            final int position, final int actualExtent, final boolean activeSeek) {
        final int version = mMutationVersion;
        final int reported = mProvider.getItemExtent(position, mViewport, mVertical);
        if (mRetired || mMode != MODE_SCALAR || mTree == null || mMutationVersion != version) {
            return;
        }
        if (reported <= 0) {
            invalidateKnownExtents();
            return;
        }
        if (position < mTree.rowCount()) {
            observeScalarMaterialized(position, actualExtent);
            return;
        }
        final long actualStep = (long) actualExtent + mSpacing;
        if (actualStep <= 0L) {
            invalidateKnownExtents();
            return;
        }
        if (reported == actualExtent) {
            removePendingScalarPatch(position);
            if (position == mTree.rowCount() && position < MAX_MATERIALIZED_ROWS) {
                if (!mTree.appendRun(1, actualStep)) {
                    invalidateKnownExtents();
                }
            }
            return;
        }
        final int existingPending = findPendingScalarIndex(position);
        if (existingPending >= 0 && mPendingSteps[existingPending] == actualStep) {
            return;
        }
        mPatchCountInFrame++;
        if (mPatchCountInFrame > MAX_PATCHES_PER_FRAME) {
            invalidateKnownExtents();
            return;
        }
        if (position == mTree.rowCount() && position < MAX_MATERIALIZED_ROWS) {
            removePendingScalarPatch(position);
            if (!mTree.appendRun(1, actualStep)) {
                invalidateKnownExtents();
                return;
            }
        } else if (!recordPendingScalarPatch(position, actualStep)) {
            invalidateKnownExtents();
            return;
        }
        if (activeSeek) {
            notePatchedDuringSeek(position);
        }
    }

    private int findPendingScalarIndex(final int position) {
        for (int index = 0; index < mPendingCount; index++) {
            if (mPendingPositions[index] == position) {
                return index;
            }
        }
        return NO_POSITION;
    }

    private boolean recordPendingScalarPatch(final int position, final long step) {
        final int existing = findPendingScalarIndex(position);
        if (existing >= 0) {
            mPendingSteps[existing] = step;
            return true;
        }
        if (mPendingCount >= MAX_DELTA_ENTRIES) {
            return false;
        }
        if (mPendingPositions == null) {
            mPendingPositions = new int[4];
            mPendingSteps = new long[4];
        } else if (mPendingCount == mPendingPositions.length) {
            final int nextCapacity = Math.min(MAX_DELTA_ENTRIES, mPendingPositions.length * 2);
            mPendingPositions = Arrays.copyOf(mPendingPositions, nextCapacity);
            mPendingSteps = Arrays.copyOf(mPendingSteps, nextCapacity);
        }
        mPendingPositions[mPendingCount] = position;
        mPendingSteps[mPendingCount] = step;
        mPendingCount++;
        return true;
    }

    private void removePendingScalarPatch(final int position) {
        final int index = findPendingScalarIndex(position);
        if (index < 0) {
            return;
        }
        final int last = mPendingCount - 1;
        if (index != last) {
            mPendingPositions[index] = mPendingPositions[last];
            mPendingSteps[index] = mPendingSteps[last];
        }
        mPendingCount--;
    }

    private long consumePendingScalarStep(final int position) {
        if (mPendingCount == 0) {
            return NO_START;
        }
        final int index = findPendingScalarIndex(position);
        if (index < 0) {
            return NO_START;
        }
        final long step = mPendingSteps[index];
        final int last = mPendingCount - 1;
        if (index != last) {
            mPendingPositions[index] = mPendingPositions[last];
            mPendingSteps[index] = mPendingSteps[last];
        }
        mPendingCount--;
        return step;
    }

    private void clearPendingScalarRange(final int start, final int end) {
        int index = 0;
        while (index < mPendingCount) {
            final int position = mPendingPositions[index];
            if (position >= start && position < end) {
                final int last = mPendingCount - 1;
                if (index != last) {
                    mPendingPositions[index] = mPendingPositions[last];
                    mPendingSteps[index] = mPendingSteps[last];
                }
                mPendingCount--;
            } else {
                index++;
            }
        }
    }

    private void notePatchedDuringSeek(final int position) {
        if (!mSeeking) {
            return;
        }
        if (mCircular) {
            mSeekNeedsReseek = true;
            return;
        }
        final int low = Math.min(mSeekSource, mSeekDestination);
        final int high = Math.max(mSeekSource, mSeekDestination);
        if ((position >= low && position < high)
                || (mSeekClamped && position == mSeekDestination)) {
            mSeekNeedsReseek = true;
        }
    }

    private void recordMeasured(final int position, final int extent) {
        if (mMeasured != null) {
            mMeasured.observe(position, extent, mSpacing);
        }
    }

    private boolean ensureFreshTotal() {
        if (!mTotalStale) {
            return true;
        }
        final int version = mMutationVersion;
        mTotalStale = false;
        final long total = mProvider.getItemExtentPrefix(mCount, mViewport, mVertical);
        if (mRetired || mMode != MODE_PREFIX || mTotalStale || mMutationVersion != version) {
            return false;
        }
        if (!isTotalInRange(total)) {
            failPrefixIndex();
            return false;
        }
        final long startPrefix = mProvider.getItemExtentPrefix(0, mViewport, mVertical);
        if (mRetired || mMode != MODE_PREFIX || mTotalStale || mMutationVersion != version) {
            return false;
        }
        if (startPrefix != 0L) {
            failPrefixIndex();
            return false;
        }
        mTotal = total;
        return true;
    }

    private boolean ensurePosition(final int targetCount) {
        if (mRetired || mMode != MODE_SCALAR || mTree == null) {
            return false;
        }
        if (targetCount <= mTree.rowCount()) {
            return true;
        }
        if (targetCount > mCount || targetCount > MAX_MATERIALIZED_ROWS) {
            return false;
        }
        final int version = mMutationVersion;
        while (mTree.rowCount() < targetCount) {
            final int position = mTree.rowCount();
            final long pendingStep = consumePendingScalarStep(position);
            final long step;
            if (pendingStep > 0L) {
                step = pendingStep;
            } else {
                final int extent = mProvider.getItemExtent(position, mViewport, mVertical);
                if (mRetired
                        || mMode != MODE_SCALAR
                        || mTree == null
                        || mMutationVersion != version
                        || mTree.rowCount() != position) {
                    return false;
                }
                if (extent <= 0) {
                    invalidateKnownExtents();
                    return false;
                }
                step = (long) extent + mSpacing;
            }
            if (step <= 0L || !mTree.appendRun(1, step)) {
                invalidateKnownExtents();
                return false;
            }
        }
        return !mRetired && mMode == MODE_SCALAR && mTree != null && mMutationVersion == version;
    }

    private boolean ensureThrough(final long targetPixel) {
        if (mRetired || mMode != MODE_SCALAR || mTree == null) {
            return false;
        }
        final int version = mMutationVersion;
        while (mTree.rowCount() < mCount
                && (mTree.rowCount() == 0 || mTree.totalExtent() < targetPixel)) {
            final int position = mTree.rowCount();
            if (position >= MAX_MATERIALIZED_ROWS) {
                return false;
            }
            final long pendingStep = consumePendingScalarStep(position);
            final long step;
            if (pendingStep > 0L) {
                step = pendingStep;
            } else {
                final int extent = mProvider.getItemExtent(position, mViewport, mVertical);
                if (mRetired
                        || mMode != MODE_SCALAR
                        || mTree == null
                        || mMutationVersion != version
                        || mTree.rowCount() != position) {
                    return false;
                }
                if (extent <= 0) {
                    invalidateKnownExtents();
                    return false;
                }
                step = (long) extent + mSpacing;
            }
            if (step <= 0L || !mTree.appendRun(1, step)) {
                invalidateKnownExtents();
                return false;
            }
        }
        return !mRetired
                && mMode == MODE_SCALAR
                && mTree != null
                && mMutationVersion == version
                && mTree.rowCount() > 0;
    }

    private void invalidateKnownExtents() {
        mMutationVersion++;
        mMode = MODE_NONE;
        mTotal = NO_TOTAL;
        mTotalStale = false;
        mDeltas = null;
        mTree = null;
        mPendingPositions = null;
        mPendingSteps = null;
        mPendingCount = 0;
        mSeeking = false;
        mSeekNeedsReseek = false;
    }

    private void failPrefixIndex() {
        invalidateKnownExtents();
        if (!mRetired) {
            ensureMeasuredRows();
        }
    }

    private MeasuredRows ensureMeasuredRows() {
        if (mCircular || mRetired) {
            return null;
        }
        if (mMeasured == null) {
            mMeasured = new MeasuredRows();
        }
        return mMeasured;
    }

    MeasuredRows measured() {
        return mRetired ? null : mMeasured;
    }

    boolean isKnown() {
        return !mRetired && mMode != MODE_NONE;
    }

    long start(final int cell) {
        final boolean outOfRange = cell < 0 || cell > mCount;
        if (mRetired || outOfRange || mMode == MODE_NONE) {
            return NO_START;
        }
        if (mMode == MODE_SCALAR) {
            if (!ensurePosition(cell)) {
                return NO_START;
            }
            return mTree.start(cell);
        }
        if (!ensureFreshTotal()) {
            return NO_START;
        }
        final int version = mMutationVersion;
        final long rawStart = rawPrefixStart(cell);
        if (mRetired || mMode != MODE_PREFIX || mTotalStale || mMutationVersion != version) {
            return NO_START;
        }
        if (rawStart < 0L) {
            failPrefixIndex();
            return NO_START;
        }
        if (mDeltas == null || cell == 0) {
            return rawStart;
        }
        final long deltaSum = mDeltas.prefixSum(cell);
        final long minimumStart = (long) cell * (1L + mSpacing);
        final long adjusted = applyDeltaChecked(rawStart, deltaSum, minimumStart);
        if (adjusted < 0L) {
            failPrefixIndex();
            return NO_START;
        }
        return adjusted;
    }

    int find(final long minimumNextStart) {
        if (mRetired || mMode == MODE_NONE || mCount <= 0) {
            return NO_POSITION;
        }
        if (mMode == MODE_SCALAR) {
            if (!ensureThrough(minimumNextStart)) {
                return NO_POSITION;
            }
            return mTree.find(minimumNextStart);
        }
        if (!ensureFreshTotal()) {
            return NO_POSITION;
        }
        final int version = mMutationVersion;
        long lowStart = 0L;
        long highEnd = start(mCount);
        if (highEnd < 0L || !isKnown() || mMutationVersion != version) {
            return NO_POSITION;
        }
        int low = 0;
        int high = mCount - 1;
        while (low < high) {
            final int mid = (low + high) >>> 1;
            final long midEnd = start(mid + 1);
            if (midEnd < 0L || !isKnown() || mMutationVersion != version) {
                return NO_POSITION;
            }
            if (midEnd <= lowStart || midEnd >= highEnd) {
                failPrefixIndex();
                return NO_POSITION;
            }
            if (midEnd < minimumNextStart) {
                low = mid + 1;
                lowStart = midEnd;
            } else {
                high = mid;
                highEnd = midEnd;
            }
        }
        return low;
    }

    private static long applyDeltaChecked(
            final long rawStart, final long deltaSum, final long minimumStart) {
        if (deltaSum > 0L && rawStart > Long.MAX_VALUE - deltaSum) {
            return NO_START;
        }
        final long adjusted = rawStart + deltaSum;
        return adjusted >= minimumStart ? adjusted : NO_START;
    }

    private long rawPrefixStart(final int cell) {
        final long prefix = prefixAt(cell);
        final int remaining = mCount - cell;
        if (mRetired || isPrefixOutOfBounds(cell, prefix, remaining)) {
            return NO_START;
        }
        return prefix + (long) cell * mSpacing;
    }

    private long prefixAt(final int cell) {
        if (cell == mCount) {
            return mTotal;
        }
        if (cell == 0) {
            return 0L;
        }
        return mProvider.getItemExtentPrefix(cell, mViewport, mVertical);
    }

    private boolean isPrefixOutOfBounds(final int cell, final long prefix, final int remaining) {
        final long maxPrefix = (long) cell * Integer.MAX_VALUE;
        final long maxRemaining = (long) remaining * Integer.MAX_VALUE;
        final boolean belowMinimum = prefix < cell;
        final boolean aboveMaximum = prefix > maxPrefix;
        final boolean leavesTooLittle = prefix > mTotal - remaining;
        final boolean leavesTooMuch = mTotal - prefix > maxRemaining;
        return belowMinimum || aboveMaximum || leavesTooLittle || leavesTooMuch;
    }

    void retire() {
        mRetired = true;
        invalidateKnownExtents();
        mMeasured = null;
    }
}
