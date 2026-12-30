// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.listview;

import android.content.res.Configuration;
import android.graphics.Rect;
import android.view.ViewGroup;
import java.util.Arrays;
import mobi.parchment.engine.ExtentSumEngine;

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

    private enum Mode {
        NONE,
        PREFIX,
        SCALAR
    }

    static final class Mutation {
        boolean mCurrent = true;

        boolean isCurrent() {
            return mCurrent;
        }
    }

    final ItemExtentProvider mProvider;
    final boolean mVertical;
    private final boolean mCircular;
    private long mGeneration;
    private Mode mMode = Mode.NONE;
    private Mutation mMutation = new Mutation();
    private long mTotal = NO_TOTAL;
    private boolean mTotalStale;
    private boolean mRetired;
    private int mCount;
    final ViewGroup mViewport;
    private final int mWidthSpec;
    private final int mHeightSpec;
    private final int mWidth;
    private final int mHeight;
    private final Rect mPadding;
    private final int mLayoutDirection;
    private final Configuration mConfiguration;
    final int mSpacing;
    private ExtentSumEngine.SparseDeltaIndex mDeltas;
    private ExtentSumEngine mTree;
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
        final Mutation mutation = mMutation;
        final long generation = mProvider.getItemExtentGeneration(mViewport, mVertical);
        if (mutation.mCurrent && mCount > 0) {
            buildForGeneration(generation);
        }
    }

    private void buildForGeneration(final long generation) {
        mGeneration = generation;
        final Mutation mutation = mMutation;
        final long total = mProvider.getItemExtentPrefix(mCount, mViewport, mVertical);
        if (!mutation.mCurrent) {
            return;
        }
        if (isTotalInRange(total)) {
            final long startPrefix = mProvider.getItemExtentPrefix(0, mViewport, mVertical);
            if (!mutation.mCurrent) {
                return;
            }
            if (startPrefix == 0L) {
                mTotal = total;
                mMode = Mode.PREFIX;
                return;
            }
        }
        if (total != NO_TOTAL) {
            ensureMeasuredRows();
            return;
        }
        if (mCircular && mCount > MAX_MATERIALIZED_ROWS) {
            return;
        }
        mTree = new ExtentSumEngine();
        mMode = Mode.SCALAR;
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
        return sameGeneration && sameDimensions && matchesEnvironment();
    }

    boolean matchesEnvironment() {
        return mPadding.left == mViewport.getPaddingLeft()
                && mPadding.top == mViewport.getPaddingTop()
                && mPadding.right == mViewport.getPaddingRight()
                && mPadding.bottom == mViewport.getPaddingBottom()
                && mLayoutDirection == mViewport.getLayoutDirection()
                && mConfiguration.equals(mViewport.getResources().getConfiguration());
    }

    void resetFramePatchBudget() {
        if (!mRetired && mMode != Mode.NONE && !mSeeking) {
            mPatchCountInFrame = 0;
        }
    }

    void prepareFrame() {
        if (mRetired || mMode == Mode.NONE) {
            return;
        }
        resetFramePatchBudget();
        if (mMode == Mode.PREFIX) {
            ensureFreshTotal();
        }
    }

    boolean isReadyForSeek() {
        return isKnown() && !(mMode == Mode.PREFIX && mTotalStale);
    }

    Mutation mutation() {
        return mMutation;
    }

    private Mutation advanceMutation() {
        mMutation.mCurrent = false;
        final Mutation next = new Mutation();
        mMutation = next;
        return next;
    }

    boolean hasFastTotalExtent() {
        if (mRetired || mMode == Mode.NONE) {
            return false;
        }
        if (mMode == Mode.PREFIX) {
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
        if (mMode == Mode.PREFIX) {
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
        if (mRetired || mMode == Mode.NONE) {
            return;
        }
        final int start = Math.max(0, firstPosition);
        final int end = Math.min(mCount, endPosition);
        if (start >= end) {
            return;
        }
        final Mutation mutation = advanceMutation();
        if (mMode == Mode.PREFIX) {
            if (mDeltas != null) {
                mDeltas.clearRange(start, end);
            }
            mTotalStale = true;
            return;
        }
        final ExtentSumEngine tree = mTree;
        if (tree == null) {
            return;
        }
        clearPendingScalarRange(start, end);
        final int materialized = tree.rowCount();
        if (start >= materialized) {
            return;
        }
        final int clampedEnd = Math.min(end, materialized);
        final int affected = clampedEnd - start;
        if (start == 0 && clampedEnd == materialized && affected > SMALL_REFRESH_THRESHOLD) {
            tree.clear();
            return;
        }
        if (affected > MAX_INCREMENTAL_REFRESH
                || (clampedEnd == materialized && affected > SMALL_REFRESH_THRESHOLD)) {
            tree.truncate(start);
            return;
        }
        final boolean updated =
                tree.invalidateRange(
                        start,
                        clampedEnd,
                        new RangeRefreshStepSource(
                                mProvider, mViewport, mVertical, mSpacing, mutation));
        if (!updated && mutation.mCurrent) {
            invalidateKnownExtents();
        }
    }

    private static final class RangeRefreshStepSource implements ExtentSumEngine.StepSource {
        private final ItemExtentProvider mProvider;
        private final ViewGroup mViewport;
        private final boolean mVertical;
        private final int mSpacing;
        private final Mutation mMutation;

        RangeRefreshStepSource(
                final ItemExtentProvider provider,
                final ViewGroup viewport,
                final boolean vertical,
                final int spacing,
                final Mutation mutation) {
            mProvider = provider;
            mViewport = viewport;
            mVertical = vertical;
            mSpacing = spacing;
            mMutation = mutation;
        }

        @Override
        public long stepAt(final int position) {
            final int extent = mProvider.getItemExtent(position, mViewport, mVertical);
            if (!mMutation.mCurrent || extent <= 0) {
                return NO_START;
            }
            final long step = (long) extent + mSpacing;
            return step > 0L ? step : NO_START;
        }
    }

    boolean coversCount(final int count) {
        return mCount == count;
    }

    boolean onItemsPrepended(final int insertedCount) {
        if (mRetired
                || mMode == Mode.NONE
                || insertedCount <= 0
                || insertedCount > Integer.MAX_VALUE - mCount) {
            return false;
        }
        final Mutation mutation = advanceMutation();
        final long generation = mProvider.getItemExtentGeneration(mViewport, mVertical);
        if (!mutation.mCurrent) {
            return true;
        }
        final ExtentSumEngine tree = mTree;
        final int materialized = tree == null ? 0 : tree.rowCount();
        mCount += insertedCount;
        if (generation != mGeneration) {
            clearKnownExtents();
            buildForGeneration(generation);
            if (!mutation.mCurrent || mMode != Mode.SCALAR) {
                return true;
            }
        } else if (mMode == Mode.PREFIX) {
            if (mDeltas != null) {
                mDeltas.shiftPositions(insertedCount);
            }
            mTotalStale = true;
            return true;
        } else {
            if (tree == null || (mCircular && mCount > MAX_MATERIALIZED_ROWS)) {
                return false;
            }
            // Stable item IDs do not guarantee stable dimensions at the new positions.
            tree.clear();
            mPendingCount = 0;
        }
        if (materialized == 0) {
            return true;
        }
        if (insertedCount > MAX_MATERIALIZED_ROWS - materialized) {
            return false;
        }
        final boolean ready = ensurePosition(insertedCount);
        return ready || !mutation.mCurrent;
    }

    void observeDrawn(final int position, final int extent) {
        if (mRetired || mMeasured != null || mMode != Mode.SCALAR) {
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
            if (mMode == Mode.PREFIX) {
                failPrefixIndex();
                recordMeasured(position, extent);
            } else {
                invalidateKnownExtents();
            }
            return;
        }
        if (mMode == Mode.PREFIX) {
            observePrefix(position, extent);
        } else if (mMode == Mode.SCALAR) {
            observeScalar(position, extent);
        }
    }

    private void markPrefixReseekIfActive() {
        if (!mRetired && mMode == Mode.PREFIX && mSeeking) {
            mSeekNeedsReseek = true;
        }
    }

    private void observePrefix(final int position, final int actualExtent) {
        if (!ensureFreshTotal()) {
            if (!mRetired && mMode == Mode.NONE) {
                recordMeasured(position, actualExtent);
            }
            return;
        }
        final Mutation mutation = mMutation;
        final long rawStart = rawPrefixStart(position);
        if (!mutation.mCurrent) {
            markPrefixReseekIfActive();
            return;
        }
        if (rawStart < 0L) {
            failPrefixIndex();
            recordMeasured(position, actualExtent);
            return;
        }
        final long rawNext = rawPrefixStart(position + 1);
        if (!mutation.mCurrent) {
            markPrefixReseekIfActive();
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
        if (mPatchCountInFrame > MAX_PATCHES_PER_FRAME
                || repeatsCorrection(position, actualExtent - rawExpected)) {
            failPrefixIndex();
            recordMeasured(position, actualExtent);
            return;
        }
        if (mDeltas == null) {
            mDeltas = new ExtentSumEngine.SparseDeltaIndex();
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

    boolean hasPrefixCorrections() {
        return mDeltas != null;
    }

    boolean seekForward() {
        return mSeekSource < mSeekDestination;
    }

    // A stale boundary changes neighboring steps in opposite directions. If
    // only one side has been measured, the other can still shift a disjoint jump.
    int uncheckedNeighbor(final int position, final boolean before, final boolean checkInner) {
        final long correction = mDeltas.deltaAt(position);
        if (correction == 0L && !checkInner) {
            return NO_POSITION;
        }
        final int neighbor = before ? position - 1 : position + 1;
        if (neighbor < 0 || neighbor >= mCount || mDeltas.deltaAt(neighbor) != 0L) {
            return NO_POSITION;
        }
        final int drawn = before ? position + 1 : position - 1;
        if (drawn >= 0 && mDeltas.deltaAt(drawn) == -correction) {
            return NO_POSITION;
        }
        return neighbor;
    }

    private boolean repeatsCorrection(final int position, final long correction) {
        if (mDeltas == null || correction == 0L) {
            return false;
        }
        final long before = position == 0 ? 0L : mDeltas.deltaAt(position - 1);
        final long after = mDeltas.deltaAt(position + 1);
        if (sameSign(correction, before) || sameSign(correction, after)) {
            return true;
        }
        // A mixed layout may drift on every other step. Require the same correction
        // twice and leave adjacent compensating pairs alone.
        if (before == 0L && position >= 2 && mDeltas.deltaAt(position - 2) == correction) {
            return true;
        }
        return after == 0L && position < mCount - 2 && mDeltas.deltaAt(position + 2) == correction;
    }

    private static boolean sameSign(final long first, final long second) {
        return (first > 0L && second > 0L) || (first < 0L && second < 0L);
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
        final Mutation mutation = mMutation;
        final ExtentSumEngine tree = mTree;
        final int reported = mProvider.getItemExtent(position, mViewport, mVertical);
        if (!mutation.mCurrent) {
            return;
        }
        if (reported <= 0) {
            invalidateKnownExtents();
            return;
        }
        if (position < tree.rowCount()) {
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
            if (position == tree.rowCount() && position < MAX_MATERIALIZED_ROWS) {
                if (!tree.appendRun(1, actualStep)) {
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
        if (position == tree.rowCount() && position < MAX_MATERIALIZED_ROWS) {
            removePendingScalarPatch(position);
            if (!tree.appendRun(1, actualStep)) {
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
        final Mutation mutation = mMutation;
        mTotalStale = false;
        final long total = mProvider.getItemExtentPrefix(mCount, mViewport, mVertical);
        if (!mutation.mCurrent) {
            return false;
        }
        if (!isTotalInRange(total)) {
            failPrefixIndex();
            return false;
        }
        final long startPrefix = mProvider.getItemExtentPrefix(0, mViewport, mVertical);
        if (!mutation.mCurrent) {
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
        final ExtentSumEngine tree = mTree;
        if (mRetired || mMode != Mode.SCALAR || tree == null) {
            return false;
        }
        if (targetCount <= tree.rowCount()) {
            return true;
        }
        if (targetCount > mCount || targetCount > MAX_MATERIALIZED_ROWS) {
            return false;
        }
        final Mutation mutation = mMutation;
        while (tree.rowCount() < targetCount) {
            final int position = tree.rowCount();
            final long pendingStep = consumePendingScalarStep(position);
            final long step;
            if (pendingStep > 0L) {
                step = pendingStep;
            } else {
                final int extent = mProvider.getItemExtent(position, mViewport, mVertical);
                if (!mutation.mCurrent || tree.rowCount() != position) {
                    return false;
                }
                if (extent <= 0) {
                    invalidateKnownExtents();
                    return false;
                }
                step = (long) extent + mSpacing;
            }
            if (step <= 0L || !tree.appendRun(1, step)) {
                invalidateKnownExtents();
                return false;
            }
        }
        return true;
    }

    private boolean ensureThrough(final long targetPixel) {
        final ExtentSumEngine tree = mTree;
        if (mRetired || mMode != Mode.SCALAR || tree == null) {
            return false;
        }
        final Mutation mutation = mMutation;
        while (tree.rowCount() < mCount
                && (tree.rowCount() == 0 || tree.totalExtent() < targetPixel)) {
            final int position = tree.rowCount();
            if (position >= MAX_MATERIALIZED_ROWS) {
                return false;
            }
            final long pendingStep = consumePendingScalarStep(position);
            final long step;
            if (pendingStep > 0L) {
                step = pendingStep;
            } else {
                final int extent = mProvider.getItemExtent(position, mViewport, mVertical);
                if (!mutation.mCurrent || tree.rowCount() != position) {
                    return false;
                }
                if (extent <= 0) {
                    invalidateKnownExtents();
                    return false;
                }
                step = (long) extent + mSpacing;
            }
            if (step <= 0L || !tree.appendRun(1, step)) {
                invalidateKnownExtents();
                return false;
            }
        }
        return tree.rowCount() > 0;
    }

    private void invalidateKnownExtents() {
        advanceMutation();
        clearKnownExtents();
    }

    private void clearKnownExtents() {
        mMode = Mode.NONE;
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
        return !mRetired && mMode != Mode.NONE;
    }

    long start(final int cell) {
        final boolean outOfRange = cell < 0 || cell > mCount;
        if (mRetired || outOfRange || mMode == Mode.NONE) {
            return NO_START;
        }
        if (mMode == Mode.SCALAR) {
            if (!ensurePosition(cell)) {
                return NO_START;
            }
            return mTree.start(cell);
        }
        if (!ensureFreshTotal()) {
            return NO_START;
        }
        final Mutation mutation = mMutation;
        final long rawStart = rawPrefixStart(cell);
        if (!mutation.mCurrent) {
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
        if (mRetired || mMode == Mode.NONE || mCount <= 0) {
            return NO_POSITION;
        }
        if (mMode == Mode.SCALAR) {
            if (!ensureThrough(minimumNextStart)) {
                return NO_POSITION;
            }
            return mTree.find(minimumNextStart);
        }
        if (!ensureFreshTotal()) {
            return NO_POSITION;
        }
        final Mutation mutation = mMutation;
        long lowStart = 0L;
        long highEnd = start(mCount);
        if (highEnd < 0L || !mutation.mCurrent) {
            return NO_POSITION;
        }
        int low = 0;
        int high = mCount - 1;
        while (low < high) {
            final int mid = (low + high) >>> 1;
            final long midEnd = start(mid + 1);
            if (midEnd < 0L || !mutation.mCurrent) {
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
