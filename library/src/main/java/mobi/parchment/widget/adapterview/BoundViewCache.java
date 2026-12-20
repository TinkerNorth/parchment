// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import java.util.Arrays;
import java.util.List;

/**
 * Eviction policy for off-screen bound views combining S3-FIFO scan resistance with Kinematic
 * Belady-OPT viewport awareness.
 *
 * <p>Operates directly on the caller's entry list using primitive state and a fixed-size ghost ring
 * buffer so steady-state cache operations allocate zero heap objects.
 *
 * @param <E> bound-entry type exposing S3-FIFO and admission metadata
 */
final class BoundViewCache<E extends BoundViewCache.Slot> {
    static final int INVALID_POSITION = LayoutManager.INVALID_POSITION;
    static final int MAX_FREQ = 3;
    static final int DEFAULT_GHOST_CAPACITY = 64;
    static final int APPROACHING_WINDOW = 2;

    private static final int TIER_NORMAL = 0;
    private static final int TIER_APPROACHING = 1;
    private static final int TIER_LANDING = 2;

    /** Metadata contract implemented by cached bound-view entries. */
    interface Slot {
        int position();

        int cacheFreq();

        void setCacheFreq(int freq);

        boolean isMainQueue();

        void setMainQueue(boolean main);

        long cacheSeq();

        void setCacheSeq(long seq);

        boolean isPrefetched();

        void setPrefetched(boolean prefetched);
    }

    private final int[] mGhostPositions;
    private int mGhostStart;
    private int mGhostCount;
    private long mClock;
    private int mViewportFirst = INVALID_POSITION;
    private int mViewportLast = INVALID_POSITION;
    private int mCircularCount;
    private int mScrollDirection;
    private boolean mFastScroll;
    private int mLandingFirst = INVALID_POSITION;
    private int mLandingLast = INVALID_POSITION;

    BoundViewCache() {
        this(DEFAULT_GHOST_CAPACITY);
    }

    BoundViewCache(final int ghostCapacity) {
        if (ghostCapacity < 0) {
            throw new IllegalArgumentException("Ghost capacity must be nonnegative");
        }
        mGhostPositions = new int[ghostCapacity];
        Arrays.fill(mGhostPositions, INVALID_POSITION);
    }

    void updateViewport(
            final int viewportFirst,
            final int viewportLast,
            final int scrollDirection,
            final boolean fastScroll) {
        updateViewport(viewportFirst, viewportLast, scrollDirection, fastScroll, 0);
    }

    void updateViewport(
            final int viewportFirst,
            final int viewportLast,
            final int scrollDirection,
            final boolean fastScroll,
            final int circularItemCount) {
        if (viewportFirst < 0 || viewportLast < 0) {
            mViewportFirst = INVALID_POSITION;
            mViewportLast = INVALID_POSITION;
            mCircularCount = 0;
        } else if (circularItemCount > 1
                && viewportFirst < circularItemCount
                && viewportLast < circularItemCount) {
            mViewportFirst = viewportFirst;
            mViewportLast = viewportLast;
            mCircularCount = circularItemCount;
        } else {
            mCircularCount = 0;
            if (viewportFirst <= viewportLast) {
                mViewportFirst = viewportFirst;
                mViewportLast = viewportLast;
            } else {
                mViewportFirst = viewportLast;
                mViewportLast = viewportFirst;
            }
        }
        mScrollDirection = Integer.compare(scrollDirection, 0);
        mFastScroll = fastScroll;
    }

    void setLandingZone(final int landingFirst, final int landingLast) {
        if (landingFirst < 0 || landingLast < 0) {
            clearLandingZone();
            return;
        }
        if (landingFirst <= landingLast) {
            mLandingFirst = landingFirst;
            mLandingLast = landingLast;
        } else {
            mLandingFirst = landingLast;
            mLandingLast = landingFirst;
        }
    }

    void clearLandingZone() {
        mLandingFirst = INVALID_POSITION;
        mLandingLast = INVALID_POSITION;
    }

    void clearKinematicState() {
        mViewportFirst = INVALID_POSITION;
        mViewportLast = INVALID_POSITION;
        mCircularCount = 0;
        mScrollDirection = 0;
        mFastScroll = false;
        mLandingFirst = INVALID_POSITION;
        mLandingLast = INVALID_POSITION;
    }

    void onCacheHit(final E slot) {
        if (slot == null) {
            return;
        }
        if (slot.isPrefetched()) {
            slot.setPrefetched(false);
            removeGhost(slot.position());
            return;
        }
        final int current = clampedFreq(slot.cacheFreq());
        slot.setCacheFreq(Math.min(MAX_FREQ, current + 1));
        slot.setMainQueue(true);
        removeGhost(slot.position());
    }

    void onFreshBind(final E slot, final int position) {
        if (slot == null) {
            return;
        }
        slot.setPrefetched(false);
        if (removeGhost(position)) {
            slot.setMainQueue(true);
            slot.setCacheFreq(1);
        } else {
            slot.setMainQueue(false);
            slot.setCacheFreq(0);
        }
    }

    void onAdmit(final List<E> entries, final E slot, final boolean prefetched) {
        if (entries == null || slot == null) {
            return;
        }
        slot.setPrefetched(prefetched);
        slot.setCacheSeq(++mClock);
        entries.add(slot);
    }

    void recordEviction(final int position) {
        final int cap = mGhostPositions.length;
        if (position < 0 || cap == 0) {
            return;
        }
        removeGhost(position);
        if (mGhostCount == cap) {
            mGhostPositions[mGhostStart] = position;
            mGhostStart = mGhostStart + 1 == cap ? 0 : mGhostStart + 1;
        } else {
            mGhostPositions[ghostSlot(mGhostCount)] = position;
            mGhostCount++;
        }
    }

    void remapGhost(final AdapterUpdate update) {
        if (update == null || mGhostCount == 0) {
            return;
        }
        int writeOffset = 0;
        for (int readOffset = 0; readOffset < mGhostCount; readOffset++) {
            final int previous = mGhostPositions[ghostSlot(readOffset)];
            if (previous < 0) {
                continue;
            }
            final int next = update.mapPosition(previous);
            if (next < 0 || update.payloadAt(next) != AdapterUpdate.UNCHANGED) {
                continue;
            }
            if (containsGhostInPrefix(writeOffset, next)) {
                continue;
            }
            mGhostPositions[ghostSlot(writeOffset)] = next;
            writeOffset++;
        }
        for (int clearOffset = writeOffset; clearOffset < mGhostCount; clearOffset++) {
            mGhostPositions[ghostSlot(clearOffset)] = INVALID_POSITION;
        }
        mGhostCount = writeOffset;
        if (mGhostCount == 0) {
            mGhostStart = 0;
        }
    }

    void clearGhost() {
        Arrays.fill(mGhostPositions, INVALID_POSITION);
        mGhostStart = 0;
        mGhostCount = 0;
        clearKinematicState();
    }

    boolean shouldAdmitDetached(
            final List<E> entries,
            final int minIndex,
            final int capacity,
            final int incomingPosition) {
        if (entries == null || entries.size() < capacity) {
            return true;
        }
        final int victim = selectEvictionIndex(entries, minIndex, capacity, false);
        if (victim < 0 || victim >= entries.size()) {
            return true;
        }
        return protectionTier(incomingPosition) >= protectionTier(entries.get(victim).position());
    }

    /**
     * Selects the eviction victim index in {@code entries[minIndex..size)}.
     *
     * <p>When {@code commitState} is {@code false}, this method is strictly read-only and returns
     * the exact index that {@code commitState == true} selects.
     */
    int selectEvictionIndex(
            final List<E> entries,
            final int minIndex,
            final int capacity,
            final boolean commitState) {
        if (entries == null) {
            return INVALID_POSITION;
        }
        final int size = entries.size();
        final int start = Math.max(0, minIndex);
        if (start >= size) {
            return INVALID_POSITION;
        }
        if (start == size - 1) {
            return start;
        }

        int minTier = TIER_LANDING;
        int totalSmallCount = 0;
        for (int index = start; index < size; index++) {
            final E slot = entries.get(index);
            if (!slot.isMainQueue()) {
                totalSmallCount++;
            }
            final int tier = protectionTier(slot.position());
            if (tier < minTier) {
                minTier = tier;
            }
        }

        final int smallTarget = Math.max(1, capacity / 4);
        int tierSmallCount = 0;
        int tierSmallColdCount = 0;
        int tierMainCount = 0;

        int bestSmallColdIdx = INVALID_POSITION;
        long bestSmallColdScore = Long.MIN_VALUE;
        long bestSmallColdSeq = Long.MAX_VALUE;
        boolean bestSmallColdPrefetched = true;

        int bestPromotedOrMainZeroIdx = INVALID_POSITION;
        long bestPromotedOrMainZeroScore = Long.MIN_VALUE;
        long bestPromotedOrMainZeroSeq = Long.MAX_VALUE;
        boolean bestPromotedOrMainZeroPrefetched = true;

        int bestMainIdx = INVALID_POSITION;
        int mainMinFreq = Integer.MAX_VALUE;
        long bestMainScore = Long.MIN_VALUE;
        long bestMainSeq = Long.MAX_VALUE;
        boolean bestMainPrefetched = true;

        for (int index = start; index < size; index++) {
            final E slot = entries.get(index);
            final int position = slot.position();
            if (protectionTier(position) != minTier) {
                continue;
            }
            final long score = kinematicEvictionScore(position);
            final long seq = slot.cacheSeq();
            final boolean prefetched = slot.isPrefetched();
            final int freq = clampedFreq(slot.cacheFreq());

            if (!slot.isMainQueue()) {
                tierSmallCount++;
                if (freq == 0) {
                    tierSmallColdCount++;
                    if (bestSmallColdIdx < 0
                            || isWorseCandidate(
                                    score,
                                    seq,
                                    prefetched,
                                    bestSmallColdScore,
                                    bestSmallColdSeq,
                                    bestSmallColdPrefetched)) {
                        bestSmallColdIdx = index;
                        bestSmallColdScore = score;
                        bestSmallColdSeq = seq;
                        bestSmallColdPrefetched = prefetched;
                    }
                }
                if (bestPromotedOrMainZeroIdx < 0
                        || isWorseCandidate(
                                score,
                                seq,
                                prefetched,
                                bestPromotedOrMainZeroScore,
                                bestPromotedOrMainZeroSeq,
                                bestPromotedOrMainZeroPrefetched)) {
                    bestPromotedOrMainZeroIdx = index;
                    bestPromotedOrMainZeroScore = score;
                    bestPromotedOrMainZeroSeq = seq;
                    bestPromotedOrMainZeroPrefetched = prefetched;
                }
            } else {
                tierMainCount++;
                if (freq == 0) {
                    if (bestPromotedOrMainZeroIdx < 0
                            || isWorseCandidate(
                                    score,
                                    seq,
                                    prefetched,
                                    bestPromotedOrMainZeroScore,
                                    bestPromotedOrMainZeroSeq,
                                    bestPromotedOrMainZeroPrefetched)) {
                        bestPromotedOrMainZeroIdx = index;
                        bestPromotedOrMainZeroScore = score;
                        bestPromotedOrMainZeroSeq = seq;
                        bestPromotedOrMainZeroPrefetched = prefetched;
                    }
                }
                if (bestMainIdx < 0
                        || freq < mainMinFreq
                        || (freq == mainMinFreq
                                && isWorseCandidate(
                                        score,
                                        seq,
                                        prefetched,
                                        bestMainScore,
                                        bestMainSeq,
                                        bestMainPrefetched))) {
                    bestMainIdx = index;
                    mainMinFreq = freq;
                    bestMainScore = score;
                    bestMainSeq = seq;
                    bestMainPrefetched = prefetched;
                }
            }
        }

        final boolean evictFromSmall =
                tierSmallCount > 0
                        && (tierMainCount == 0
                                || totalSmallCount > smallTarget
                                || (mFastScroll && tierSmallColdCount > 0));
        if (evictFromSmall) {
            if (tierSmallColdCount > 0) {
                return bestSmallColdIdx;
            }
            if (commitState) {
                for (int index = start; index < size; index++) {
                    final E slot = entries.get(index);
                    if (!slot.isMainQueue() && protectionTier(slot.position()) == minTier) {
                        slot.setMainQueue(true);
                        slot.setCacheFreq(0);
                    }
                }
            }
            return bestPromotedOrMainZeroIdx;
        }

        if (commitState && mainMinFreq > 0) {
            for (int index = start; index < size; index++) {
                final E slot = entries.get(index);
                if (slot.isMainQueue() && protectionTier(slot.position()) == minTier) {
                    slot.setCacheFreq(Math.max(0, clampedFreq(slot.cacheFreq()) - mainMinFreq));
                }
            }
        }
        return bestMainIdx;
    }

    boolean containsGhost(final int position) {
        if (position < 0 || mGhostCount == 0) {
            return false;
        }
        return indexOfGhostOffset(position) >= 0;
    }

    int ghostSize() {
        return mGhostCount;
    }

    int ghostCapacity() {
        return mGhostPositions.length;
    }

    int viewportFirst() {
        return mViewportFirst;
    }

    int viewportLast() {
        return mViewportLast;
    }

    int scrollDirection() {
        return mScrollDirection;
    }

    boolean isFastScroll() {
        return mFastScroll;
    }

    int landingFirst() {
        return mLandingFirst;
    }

    int landingLast() {
        return mLandingLast;
    }

    void setClockForTesting(final long clock) {
        mClock = clock;
    }

    private int protectionTier(final int position) {
        if (mLandingFirst >= 0 && position >= mLandingFirst && position <= mLandingLast) {
            return TIER_LANDING;
        }
        if (isInsideViewport(position) || isImmediatelyApproaching(position)) {
            return TIER_APPROACHING;
        }
        return TIER_NORMAL;
    }

    private boolean isInsideViewport(final int position) {
        if (position < 0 || mViewportFirst < 0) {
            return false;
        }
        if (mCircularCount > 1) {
            return position < mCircularCount && isInsideCircularViewport(position);
        }
        return position >= mViewportFirst && position <= mViewportLast;
    }

    private boolean isImmediatelyApproaching(final int position) {
        if (position < 0 || mViewportFirst < 0 || mScrollDirection == 0) {
            return false;
        }
        if (mCircularCount > 1) {
            if (position >= mCircularCount || isInsideCircularViewport(position)) {
                return false;
            }
            final long cwDist = circularForwardDistance(position);
            final long ccwDist = circularBackwardDistance(position);
            final long ahead =
                    mScrollDirection > 0
                            ? (cwDist <= ccwDist ? cwDist : -1L)
                            : (ccwDist <= cwDist ? ccwDist : -1L);
            return ahead >= 1L && ahead <= APPROACHING_WINDOW;
        }
        if (mScrollDirection > 0) {
            final long ahead = (long) position - mViewportLast;
            return ahead >= 1L && ahead <= APPROACHING_WINDOW;
        }
        final long ahead = (long) mViewportFirst - position;
        return ahead >= 1L && ahead <= APPROACHING_WINDOW;
    }

    private long kinematicEvictionScore(final int position) {
        if (position < 0) {
            return Long.MAX_VALUE;
        }
        if (mViewportFirst < 0) {
            return 0L;
        }
        if (mCircularCount > 1) {
            if (position >= mCircularCount) {
                return Long.MAX_VALUE;
            }
            if (isInsideCircularViewport(position)) {
                return 0L;
            }
            final long cwDist = circularForwardDistance(position);
            final long ccwDist = circularBackwardDistance(position);
            if (mScrollDirection > 0) {
                return cwDist <= ccwDist ? cwDist : ccwDist * 2L + 2L;
            }
            if (mScrollDirection < 0) {
                return ccwDist <= cwDist ? ccwDist : cwDist * 2L + 2L;
            }
            return Math.min(cwDist, ccwDist);
        }
        if (mScrollDirection > 0) {
            if (position > mViewportLast) {
                return (long) position - mViewportLast;
            }
            if (position < mViewportFirst) {
                return ((long) mViewportFirst - position) * 2L + 2L;
            }
            return 0L;
        }
        if (mScrollDirection < 0) {
            if (position < mViewportFirst) {
                return (long) mViewportFirst - position;
            }
            if (position > mViewportLast) {
                return ((long) position - mViewportLast) * 2L + 2L;
            }
            return 0L;
        }
        if (position < mViewportFirst) {
            return (long) mViewportFirst - position;
        }
        if (position > mViewportLast) {
            return (long) position - mViewportLast;
        }
        return 0L;
    }

    private boolean isInsideCircularViewport(final int position) {
        if (mViewportFirst <= mViewportLast) {
            return position >= mViewportFirst && position <= mViewportLast;
        }
        return position >= mViewportFirst || position <= mViewportLast;
    }

    private long circularForwardDistance(final int position) {
        return position >= mViewportLast
                ? (long) position - mViewportLast
                : (long) mCircularCount - mViewportLast + position;
    }

    private long circularBackwardDistance(final int position) {
        return mViewportFirst >= position
                ? (long) mViewportFirst - position
                : (long) mViewportFirst + mCircularCount - position;
    }

    private static int clampedFreq(final int freq) {
        if (freq <= 0) {
            return 0;
        }
        return Math.min(MAX_FREQ, freq);
    }

    private static boolean isWorseCandidate(
            final long candidateScore,
            final long candidateSeq,
            final boolean candidatePrefetched,
            final long bestScore,
            final long bestSeq,
            final boolean bestPrefetched) {
        if (candidateScore != bestScore) {
            return candidateScore > bestScore;
        }
        if (candidateSeq != bestSeq) {
            return candidateSeq < bestSeq;
        }
        return !candidatePrefetched && bestPrefetched;
    }

    private int ghostSlot(final int offset) {
        final int sum = mGhostStart + offset;
        final int cap = mGhostPositions.length;
        return sum >= cap ? sum - cap : sum;
    }

    private int indexOfGhostOffset(final int position) {
        for (int offset = 0; offset < mGhostCount; offset++) {
            if (mGhostPositions[ghostSlot(offset)] == position) {
                return offset;
            }
        }
        return -1;
    }

    private boolean containsGhostInPrefix(final int prefixCount, final int position) {
        for (int offset = 0; offset < prefixCount; offset++) {
            if (mGhostPositions[ghostSlot(offset)] == position) {
                return true;
            }
        }
        return false;
    }

    private boolean removeGhost(final int position) {
        if (position < 0 || mGhostCount == 0) {
            return false;
        }
        final int offset = indexOfGhostOffset(position);
        if (offset < 0) {
            return false;
        }
        if (offset == 0) {
            mGhostPositions[mGhostStart] = INVALID_POSITION;
            mGhostStart = mGhostStart + 1 == mGhostPositions.length ? 0 : mGhostStart + 1;
            mGhostCount--;
            if (mGhostCount == 0) {
                mGhostStart = 0;
            }
            return true;
        }
        for (int shift = offset; shift < mGhostCount - 1; shift++) {
            mGhostPositions[ghostSlot(shift)] = mGhostPositions[ghostSlot(shift + 1)];
        }
        mGhostCount--;
        mGhostPositions[ghostSlot(mGhostCount)] = INVALID_POSITION;
        return true;
    }
}
