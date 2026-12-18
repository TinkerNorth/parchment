// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.junit.Test;

public final class BoundViewCacheTest {

    private static final class TestSlot implements BoundViewCache.Slot {
        private int mPosition;
        private int mCacheFreq;
        private boolean mMainQueue;
        private long mCacheSeq;
        private boolean mPrefetched;

        private TestSlot(final int position) {
            mPosition = position;
        }

        private TestSlot copy() {
            final TestSlot clone = new TestSlot(mPosition);
            clone.mCacheFreq = mCacheFreq;
            clone.mMainQueue = mMainQueue;
            clone.mCacheSeq = mCacheSeq;
            clone.mPrefetched = mPrefetched;
            return clone;
        }

        @Override
        public int position() {
            return mPosition;
        }

        @Override
        public int cacheFreq() {
            return mCacheFreq;
        }

        @Override
        public void setCacheFreq(final int freq) {
            mCacheFreq = freq;
        }

        @Override
        public boolean isMainQueue() {
            return mMainQueue;
        }

        @Override
        public void setMainQueue(final boolean main) {
            mMainQueue = main;
        }

        @Override
        public long cacheSeq() {
            return mCacheSeq;
        }

        @Override
        public void setCacheSeq(final long seq) {
            mCacheSeq = seq;
        }

        @Override
        public boolean isPrefetched() {
            return mPrefetched;
        }

        @Override
        public void setPrefetched(final boolean prefetched) {
            mPrefetched = prefetched;
        }
    }

    private static TestSlot findByPosition(final List<TestSlot> entries, final int position) {
        for (int index = entries.size() - 1; index >= 0; index--) {
            final TestSlot slot = entries.get(index);
            if (slot.position() == position) {
                return slot;
            }
        }
        return null;
    }

    private static void admitWithEviction(
            final BoundViewCache<TestSlot> cache,
            final List<TestSlot> entries,
            final TestSlot slot,
            final int capacity,
            final boolean prefetched) {
        while (entries.size() >= capacity && capacity > 0) {
            final int peek = cache.selectEvictionIndex(entries, 0, capacity, false);
            final int commit = cache.selectEvictionIndex(entries, 0, capacity, true);
            assertThat(commit).isEqualTo(peek);
            final TestSlot evicted = entries.remove(commit);
            cache.recordEviction(evicted.position());
        }
        if (capacity > 0) {
            cache.onAdmit(entries, slot, prefetched);
        }
    }

    private static List<TestSlot> snapshot(final List<TestSlot> entries) {
        final List<TestSlot> copies = new ArrayList<>(entries.size());
        for (int index = 0; index < entries.size(); index++) {
            copies.add(entries.get(index).copy());
        }
        return copies;
    }

    private static void assertSnapshotsIdentical(
            final List<TestSlot> actual, final List<TestSlot> expected) {
        assertThat(actual).hasSameSizeAs(expected);
        for (int index = 0; index < actual.size(); index++) {
            final TestSlot a = actual.get(index);
            final TestSlot b = expected.get(index);
            assertThat(a.position()).isEqualTo(b.position());
            assertThat(a.cacheFreq()).isEqualTo(b.cacheFreq());
            assertThat(a.isMainQueue()).isEqualTo(b.isMainQueue());
            assertThat(a.cacheSeq()).isEqualTo(b.cacheSeq());
            assertThat(a.isPrefetched()).isEqualTo(b.isPrefetched());
        }
    }

    @Test
    public void peekAndCommitSelectIdenticalVictimAcrossRandomizedWorkloads() {
        final Random random = new Random(20261215L);
        final int[] capacities = {0, 1, 2, 3, 4, 8, 12};

        for (final int capacity : capacities) {
            final BoundViewCache<TestSlot> cache = new BoundViewCache<>();
            final List<TestSlot> entries = new ArrayList<>();
            int viewport = 50;
            int activeCircularCount = 0;

            for (int step = 0; step < 300; step++) {
                final int mode = random.nextInt(12);
                if (mode < 3) {
                    // Linear forward or backward scroll.
                    activeCircularCount = 0;
                    final int dir = random.nextBoolean() ? 1 : -1;
                    final boolean fast = random.nextInt(3) == 0;
                    viewport = Math.max(0, Math.min(400, viewport + dir * (fast ? 5 : 1)));
                    cache.updateViewport(viewport, viewport + 2, dir, fast);
                    cache.clearLandingZone();
                } else if (mode == 3) {
                    // Stationary viewport.
                    activeCircularCount = 0;
                    cache.updateViewport(viewport, viewport + 2, 0, false);
                } else if (mode == 4) {
                    // Jump with landing zone.
                    final int landing = random.nextInt(350);
                    cache.setLandingZone(landing, landing + 3);
                } else if (mode == 5) {
                    // Unknown viewport.
                    activeCircularCount = 0;
                    cache.clearKinematicState();
                } else if (mode == 6 || mode == 7) {
                    // Circular viewport, including straddling-seam and N == 2 edge cases.
                    final int[] ringSizes = {2, 16, 100};
                    activeCircularCount = ringSizes[random.nextInt(ringSizes.length)];
                    final int first = random.nextInt(activeCircularCount);
                    final int span = random.nextInt(Math.min(4, activeCircularCount));
                    final int last = (first + span) % activeCircularCount;
                    final int dir = random.nextInt(3) - 1;
                    final boolean fast = random.nextInt(3) == 0;
                    cache.updateViewport(first, last, dir, fast, activeCircularCount);
                }

                // Access a position: cache hit (including prefetched first display), fresh bind,
                // negative sentinel, or out-of-range circular position.
                final int position;
                final int posChoice = random.nextInt(12);
                if (posChoice < 5 && !entries.isEmpty()) {
                    position = entries.get(random.nextInt(entries.size())).position();
                } else if (posChoice == 5) {
                    position = -1 - random.nextInt(3);
                } else if (posChoice == 6 && activeCircularCount > 1) {
                    position = activeCircularCount + random.nextInt(10);
                } else {
                    position =
                            activeCircularCount > 1
                                    ? random.nextInt(activeCircularCount)
                                    : random.nextInt(400);
                }
                final TestSlot hit = findByPosition(entries, position);
                final TestSlot slot;
                if (hit != null) {
                    entries.remove(hit);
                    final boolean wasPrefetched = hit.isPrefetched();
                    final boolean wasMain = hit.isMainQueue();
                    final int prevFreq = hit.cacheFreq();
                    cache.onCacheHit(hit);
                    assertThat(hit.isPrefetched()).isFalse();
                    if (wasPrefetched) {
                        assertThat(hit.isMainQueue()).isEqualTo(wasMain);
                        assertThat(hit.cacheFreq()).isEqualTo(prevFreq);
                    }
                    slot = hit;
                } else {
                    slot = new TestSlot(position);
                    cache.onFreshBind(slot, position);
                    // Periodically inject an S-queue entry with freq > 0 to stress promotion
                    // parity.
                    if (random.nextInt(7) == 0) {
                        slot.setMainQueue(false);
                        slot.setCacheFreq(1 + random.nextInt(BoundViewCache.MAX_FREQ));
                    }
                }

                final int minIndex =
                        entries.size() > 1 && random.nextInt(5) == 0
                                ? random.nextInt(entries.size())
                                : 0;

                final int evictionThreshold = capacity == 0 ? 3 : capacity;
                if (entries.size() >= evictionThreshold) {
                    final List<TestSlot> beforePeek = snapshot(entries);
                    final int peek = cache.selectEvictionIndex(entries, minIndex, capacity, false);
                    assertSnapshotsIdentical(entries, beforePeek);
                    assertThat(peek).isBetween(minIndex, entries.size() - 1);

                    final int commit = cache.selectEvictionIndex(entries, minIndex, capacity, true);
                    assertThat(commit).isEqualTo(peek);

                    // Entries before minIndex must never be mutated by commit.
                    for (int prior = 0; prior < minIndex; prior++) {
                        assertThat(entries.get(prior).cacheFreq())
                                .isEqualTo(beforePeek.get(prior).cacheFreq());
                        assertThat(entries.get(prior).isMainQueue())
                                .isEqualTo(beforePeek.get(prior).isMainQueue());
                    }

                    final TestSlot evicted = entries.remove(commit);
                    cache.recordEviction(evicted.position());
                }

                cache.onAdmit(entries, slot, random.nextInt(3) == 0);
            }
        }
    }

    @Test
    public void microReversalAfterForwardScrollHitsAllThreeTrailingItemsWithZeroBinds() {
        final int capacity = 3;
        final BoundViewCache<TestSlot> cache = new BoundViewCache<>();
        final List<TestSlot> entries = new ArrayList<>();

        // Scroll forward past 20 items: items 0..19 detach behind viewport 1..20.
        for (int detachedPos = 0; detachedPos < 20; detachedPos++) {
            final int viewportPos = detachedPos + 1;
            cache.updateViewport(viewportPos, viewportPos, 1, false);
            final TestSlot slot = new TestSlot(detachedPos);
            cache.onFreshBind(slot, detachedPos);
            admitWithEviction(cache, entries, slot, capacity, false);
        }

        // Cache must retain the 3 closest trailing neighbors (17, 18, 19).
        assertThat(entries).extracting(TestSlot::position).containsExactlyInAnyOrder(17, 18, 19);

        // Reverse by 3 items (19, 18, 17): all 3 must hit cache with zero fresh binds.
        int freshBinds = 0;
        int cacheHits = 0;
        for (int pos = 19; pos >= 17; pos--) {
            cache.updateViewport(pos + 1, pos + 1, -1, false);
            final TestSlot cached = findByPosition(entries, pos);
            if (cached != null) {
                entries.remove(cached);
                cache.onCacheHit(cached);
                cacheHits++;
            } else {
                freshBinds++;
            }
        }
        assertThat(cacheHits).isEqualTo(3);
        assertThat(freshBinds).isZero();
    }

    @Test
    public void microReversalAfterBackwardScrollHitsAllThreeTrailingItemsWithZeroBinds() {
        final int capacity = 3;
        final BoundViewCache<TestSlot> cache = new BoundViewCache<>();
        final List<TestSlot> entries = new ArrayList<>();

        // Scroll backward past 20 items: items 100..81 detach behind viewport 99..80.
        for (int detachedPos = 100; detachedPos >= 81; detachedPos--) {
            final int viewportPos = detachedPos - 1;
            cache.updateViewport(viewportPos, viewportPos, -1, false);
            final TestSlot slot = new TestSlot(detachedPos);
            cache.onFreshBind(slot, detachedPos);
            admitWithEviction(cache, entries, slot, capacity, false);
        }

        assertThat(entries).extracting(TestSlot::position).containsExactlyInAnyOrder(81, 82, 83);

        int freshBinds = 0;
        int cacheHits = 0;
        for (int pos = 81; pos <= 83; pos++) {
            cache.updateViewport(pos - 1, pos - 1, 1, false);
            final TestSlot cached = findByPosition(entries, pos);
            if (cached != null) {
                entries.remove(cached);
                cache.onCacheHit(cached);
                cacheHits++;
            } else {
                freshBinds++;
            }
        }
        assertThat(cacheHits).isEqualTo(3);
        assertThat(freshBinds).isZero();
    }

    @Test
    public void fastFlingScanResistanceProtectsHotMainItemsWhileChurningSmallQueue() {
        final int capacity = 4;
        final BoundViewCache<TestSlot> cache = new BoundViewCache<>();
        final List<TestSlot> entries = new ArrayList<>();

        // Warm two hot items (5 and 6) into the protected Main queue.
        final TestSlot hotA = new TestSlot(5);
        cache.onFreshBind(hotA, 5);
        cache.onCacheHit(hotA);
        cache.onAdmit(entries, hotA, false);

        final TestSlot hotB = new TestSlot(6);
        cache.onFreshBind(hotB, 6);
        cache.onCacheHit(hotB);
        cache.onAdmit(entries, hotB, false);

        assertThat(hotA.isMainQueue()).isTrue();
        assertThat(hotB.isMainQueue()).isTrue();

        // Fast-fling past 50 one-hit-wonder items (100..149).
        for (int pos = 100; pos < 150; pos++) {
            cache.updateViewport(pos + 1, pos + 2, 1, true);
            final TestSlot scanItem = new TestSlot(pos);
            cache.onFreshBind(scanItem, pos);
            admitWithEviction(cache, entries, scanItem, capacity, false);
        }

        // Both hot Main items survive intact; Small queue keeps the two closest trailing rows.
        assertThat(entries)
                .extracting(TestSlot::position)
                .containsExactlyInAnyOrder(5, 6, 148, 149);
        assertThat(findByPosition(entries, 5).isMainQueue()).isTrue();
        assertThat(findByPosition(entries, 6).isMainQueue()).isTrue();
        assertThat(findByPosition(entries, 148).isMainQueue()).isFalse();
        assertThat(findByPosition(entries, 149).isMainQueue()).isFalse();
    }

    @Test
    public void fastFlingProtectsCooledMainItemsOverColdTrailingSmallEntries() {
        final int capacity = 8;
        final BoundViewCache<TestSlot> cache = new BoundViewCache<>();
        final List<TestSlot> entries = new ArrayList<>();

        // Main item aged to freq == 0, far behind viewport; smallCount (1) < smallTarget (2).
        final TestSlot cooledMain = new TestSlot(1);
        cooledMain.setMainQueue(true);
        cooledMain.setCacheFreq(0);
        cache.onAdmit(entries, cooledMain, false);

        final TestSlot trailingSmall = new TestSlot(49);
        cache.onFreshBind(trailingSmall, 49);
        cache.onAdmit(entries, trailingSmall, false);

        cache.updateViewport(50, 52, 1, true);
        final int victim = cache.selectEvictionIndex(entries, 0, capacity, false);
        assertThat(entries.get(victim).position()).isEqualTo(49);
    }

    @Test
    public void ghostQueuePromotesReboundRegionToMainAndResistsSubsequentScanPollution() {
        final int capacity = 4;
        final BoundViewCache<TestSlot> cache = new BoundViewCache<>();
        final List<TestSlot> entries = new ArrayList<>();

        // Populate initial region A (10, 11) and region B (100, 101).
        cache.updateViewport(12, 13, 1, false);
        for (final int pos : new int[] {10, 11, 100, 101}) {
            final TestSlot slot = new TestSlot(pos);
            cache.onFreshBind(slot, pos);
            admitWithEviction(cache, entries, slot, capacity, false);
        }

        // Jump to region C (200..203) to evict region A (10, 11) into the Ghost ring.
        cache.updateViewport(205, 206, 1, false);
        for (int pos = 200; pos <= 203; pos++) {
            final TestSlot slot = new TestSlot(pos);
            cache.onFreshBind(slot, pos);
            admitWithEviction(cache, entries, slot, capacity, false);
        }
        assertThat(cache.containsGhost(10)).isTrue();
        assertThat(cache.containsGhost(11)).isTrue();

        // Return to region A: fresh bind must hit Ghost and promote directly to Main (freq = 1).
        final TestSlot rebound10 = new TestSlot(10);
        cache.onFreshBind(rebound10, 10);
        final TestSlot rebound11 = new TestSlot(11);
        cache.onFreshBind(rebound11, 11);

        assertThat(cache.containsGhost(10)).isFalse();
        assertThat(cache.containsGhost(11)).isFalse();
        assertThat(rebound10.isMainQueue()).isTrue();
        assertThat(rebound10.cacheFreq()).isEqualTo(1);
        assertThat(rebound11.isMainQueue()).isTrue();
        assertThat(rebound11.cacheFreq()).isEqualTo(1);

        cache.updateViewport(12, 13, 1, false);
        admitWithEviction(cache, entries, rebound10, capacity, false);
        admitWithEviction(cache, entries, rebound11, capacity, false);

        // Scan 30 new positions: ghost-promoted Main items (10, 11) must survive intact.
        for (int pos = 300; pos < 330; pos++) {
            cache.updateViewport(pos + 1, pos + 1, 1, false);
            final TestSlot scan = new TestSlot(pos);
            cache.onFreshBind(scan, pos);
            admitWithEviction(cache, entries, scan, capacity, false);
        }

        assertThat(entries)
                .extracting(TestSlot::position)
                .containsExactlyInAnyOrder(10, 11, 328, 329);
    }

    @Test
    public void kinematicBeladyOptProtectsEnteringSiblingOverFarItemForwardAndBackward() {
        // Forward direction: viewport [0, 0], dir = +1, cache holds [pos=2 (entering), pos=60].
        final BoundViewCache<TestSlot> forwardCache = new BoundViewCache<>();
        final List<TestSlot> forwardEntries = new ArrayList<>();
        final TestSlot enteringForward = new TestSlot(2);
        forwardCache.onFreshBind(enteringForward, 2);
        forwardCache.onAdmit(forwardEntries, enteringForward, false);

        final TestSlot farForward = new TestSlot(60);
        forwardCache.onFreshBind(farForward, 60);
        forwardCache.onAdmit(forwardEntries, farForward, false);

        forwardCache.updateViewport(0, 0, 1, false);
        final int forwardPeek = forwardCache.selectEvictionIndex(forwardEntries, 0, 2, false);
        final int forwardCommit = forwardCache.selectEvictionIndex(forwardEntries, 0, 2, true);
        assertThat(forwardPeek).isEqualTo(1);
        assertThat(forwardCommit).isEqualTo(forwardPeek);
        assertThat(forwardEntries.get(forwardCommit).position()).isEqualTo(60);

        // Reverse direction: viewport [100, 100], dir = -1, cache holds [pos=98 (entering),
        // pos=40].
        final BoundViewCache<TestSlot> reverseCache = new BoundViewCache<>();
        final List<TestSlot> reverseEntries = new ArrayList<>();
        final TestSlot enteringReverse = new TestSlot(98);
        reverseCache.onFreshBind(enteringReverse, 98);
        reverseCache.onAdmit(reverseEntries, enteringReverse, false);

        final TestSlot farReverse = new TestSlot(40);
        reverseCache.onFreshBind(farReverse, 40);
        reverseCache.onAdmit(reverseEntries, farReverse, false);

        reverseCache.updateViewport(100, 100, -1, false);
        final int reversePeek = reverseCache.selectEvictionIndex(reverseEntries, 0, 2, false);
        final int reverseCommit = reverseCache.selectEvictionIndex(reverseEntries, 0, 2, true);
        assertThat(reversePeek).isEqualTo(1);
        assertThat(reverseCommit).isEqualTo(reversePeek);
        assertThat(reverseEntries.get(reverseCommit).position()).isEqualTo(40);
    }

    @Test
    public void approachingBoundaryProtectsDistanceTwoOverDistanceThreeAndDistanceOneOverTwo() {
        final BoundViewCache<TestSlot> cache = new BoundViewCache<>();
        final List<TestSlot> entries = new ArrayList<>();
        cache.updateViewport(10, 10, 1, false);

        final TestSlot distTwo = new TestSlot(12);
        cache.onFreshBind(distTwo, 12);
        cache.onAdmit(entries, distTwo, false);

        final TestSlot distThree = new TestSlot(13);
        cache.onFreshBind(distThree, 13);
        cache.onAdmit(entries, distThree, false);

        // aheadDist = 2 is protected in the approaching tier, so aheadDist = 3 is evicted first.
        assertThat(entries.get(cache.selectEvictionIndex(entries, 0, 2, false)).position())
                .isEqualTo(13);

        // When only approaching entries exist, aheadDist = 2 is evicted before aheadDist = 1.
        entries.clear();
        final TestSlot distOne = new TestSlot(11);
        cache.onFreshBind(distOne, 11);
        cache.onAdmit(entries, distOne, true);
        cache.onAdmit(entries, distTwo, false);
        assertThat(entries.get(cache.selectEvictionIndex(entries, 0, 2, false)).position())
                .isEqualTo(12);
    }

    @Test
    public void landingZoneProtectionShieldsTargetItemsOverCloserIntermediateItems() {
        final BoundViewCache<TestSlot> cache = new BoundViewCache<>();
        final List<TestSlot> entries = new ArrayList<>();

        cache.updateViewport(10, 10, 1, true);
        cache.setLandingZone(500, 505);

        // Older cold S item inside the predicted landing zone.
        final TestSlot landingSlot = new TestSlot(502);
        cache.onFreshBind(landingSlot, 502);
        cache.onAdmit(entries, landingSlot, true);

        // Newer intermediate blur-past item much closer to current viewport.
        final TestSlot intermediate = new TestSlot(15);
        cache.onFreshBind(intermediate, 15);
        cache.onAdmit(entries, intermediate, false);

        // Even an immediately-approaching non-landing item yields to a landing-zone target.
        final TestSlot approachingNonLanding = new TestSlot(11);
        cache.onFreshBind(approachingNonLanding, 11);
        cache.onCacheHit(approachingNonLanding);
        cache.onAdmit(entries, approachingNonLanding, false);

        final int firstVictim = cache.selectEvictionIndex(entries, 0, 3, true);
        assertThat(entries.remove(firstVictim).position()).isEqualTo(15);

        final int secondVictim = cache.selectEvictionIndex(entries, 0, 3, true);
        assertThat(entries.remove(secondVictim).position()).isEqualTo(11);

        assertThat(entries).extracting(TestSlot::position).containsExactly(502);

        // Clearing the landing zone restores normal kinematic ranking (far item 502 evicted first).
        cache.clearLandingZone();
        final TestSlot near = new TestSlot(14);
        cache.onFreshBind(near, 14);
        cache.onAdmit(entries, near, false);
        final int afterClear = cache.selectEvictionIndex(entries, 0, 2, false);
        assertThat(entries.get(afterClear).position()).isEqualTo(502);
    }

    @Test
    public void remapGhostHandlesInsertRemoveMoveChangeAndDeduplication() {
        final BoundViewCache<TestSlot> cache = new BoundViewCache<>(8);

        // Force wraparound first so mGhostStart > 0 during remap.
        for (int pos = 100; pos < 105; pos++) {
            cache.recordEviction(pos);
        }
        for (final int pos : new int[] {5, 10, 15, 20, 25}) {
            cache.recordEviction(pos);
        }
        // Surviving ring holds [102, 103, 104, 5, 10, 15, 20, 25] with mGhostStart == 2.
        assertThat(cache.ghostSize()).isEqualTo(8);

        // INSERT 3 items at position 10: >= 10 shifts by +3.
        cache.remapGhost(new RangeUpdate(RangeUpdate.Kind.INSERT, 10, 3, 0, null));
        assertThat(cache.containsGhost(5)).isTrue();
        assertThat(cache.containsGhost(13)).isTrue();
        assertThat(cache.containsGhost(18)).isTrue();
        assertThat(cache.containsGhost(23)).isTrue();
        assertThat(cache.containsGhost(28)).isTrue();
        assertThat(cache.containsGhost(105)).isTrue();
        assertThat(cache.containsGhost(106)).isTrue();
        assertThat(cache.containsGhost(107)).isTrue();
        assertThat(cache.ghostSize()).isEqualTo(8);

        // REMOVE 7 items at position 12 (drops 13 and 18; shifts >= 19 by -7).
        cache.remapGhost(new RangeUpdate(RangeUpdate.Kind.REMOVE, 12, 7, 0, null));
        assertThat(cache.containsGhost(5)).isTrue();
        assertThat(cache.containsGhost(13)).isFalse();
        assertThat(cache.containsGhost(18)).isFalse();
        assertThat(cache.containsGhost(16)).isTrue();
        assertThat(cache.containsGhost(21)).isTrue();
        assertThat(cache.containsGhost(98)).isTrue();
        assertThat(cache.containsGhost(99)).isTrue();
        assertThat(cache.containsGhost(100)).isTrue();
        assertThat(cache.ghostSize()).isEqualTo(6);

        // MOVE 1 item from 16 to 2 (16 -> 2, 5 -> 6, 21 -> 21).
        cache.remapGhost(new RangeUpdate(RangeUpdate.Kind.MOVE, 16, 1, 2, null));
        assertThat(cache.containsGhost(2)).isTrue();
        assertThat(cache.containsGhost(6)).isTrue();
        assertThat(cache.containsGhost(21)).isTrue();
        assertThat(cache.ghostSize()).isEqualTo(6);

        // CHANGE at position 6 with null payload drops 6; CHANGE at 2 with payload drops 2.
        cache.remapGhost(new RangeUpdate(RangeUpdate.Kind.CHANGE, 6, 1, 0, null));
        assertThat(cache.containsGhost(6)).isFalse();
        assertThat(cache.ghostSize()).isEqualTo(5);

        cache.remapGhost(new RangeUpdate(RangeUpdate.Kind.CHANGE, 2, 1, 0, "payload"));
        assertThat(cache.containsGhost(2)).isFalse();
        assertThat(cache.ghostSize()).isEqualTo(4);

        // Synthetic update mapping multiple entries to the same position must deduplicate cleanly.
        cache.remapGhost(
                new AdapterUpdate() {
                    @Override
                    public boolean changesStructure() {
                        return true;
                    }

                    @Override
                    public int mapPosition(final int previous) {
                        return previous >= 98 ? 7 : 21;
                    }

                    @Override
                    public Object payloadAt(final int position) {
                        return AdapterUpdate.UNCHANGED;
                    }
                });
        assertThat(cache.ghostSize()).isEqualTo(2);
        assertThat(cache.containsGhost(7)).isTrue();
        assertThat(cache.containsGhost(21)).isTrue();
    }

    @Test
    public void smallHotPromotionAndMainSecondChanceAgingPreservePeekCommitParity() {
        // Case 1: S exceeds smallTarget and all S entries have freq > 0; commit promotes them to M.
        final BoundViewCache<TestSlot> promoteCache = new BoundViewCache<>();
        final List<TestSlot> promoteEntries = new ArrayList<>();
        promoteCache.updateViewport(20, 20, 1, false);

        final TestSlot sHotNear = new TestSlot(19);
        sHotNear.setMainQueue(false);
        sHotNear.setCacheFreq(2);
        promoteCache.onAdmit(promoteEntries, sHotNear, false);

        final TestSlot sHotMid = new TestSlot(12);
        sHotMid.setMainQueue(false);
        sHotMid.setCacheFreq(1);
        promoteCache.onAdmit(promoteEntries, sHotMid, false);

        final TestSlot mColdFar = new TestSlot(1);
        mColdFar.setMainQueue(true);
        mColdFar.setCacheFreq(0);
        promoteCache.onAdmit(promoteEntries, mColdFar, false);

        final int peekPromote = promoteCache.selectEvictionIndex(promoteEntries, 0, 3, false);
        assertThat(sHotNear.isMainQueue()).isFalse();
        assertThat(sHotNear.cacheFreq()).isEqualTo(2);
        assertThat(sHotMid.isMainQueue()).isFalse();
        assertThat(sHotMid.cacheFreq()).isEqualTo(1);

        final int commitPromote = promoteCache.selectEvictionIndex(promoteEntries, 0, 3, true);
        assertThat(commitPromote).isEqualTo(peekPromote);
        assertThat(promoteEntries.get(commitPromote).position()).isEqualTo(1);
        assertThat(sHotNear.isMainQueue()).isTrue();
        assertThat(sHotNear.cacheFreq()).isZero();
        assertThat(sHotMid.isMainQueue()).isTrue();
        assertThat(sHotMid.cacheFreq()).isZero();

        // Case 1b: When S is at quota (totalSmallCount == smallTarget) during normal scroll, a
        // cooled far M entry (freq == 0) is evicted rather than starving S of the reversal
        // neighbor.
        final BoundViewCache<TestSlot> cooledMainCache = new BoundViewCache<>();
        final List<TestSlot> cooledEntries = new ArrayList<>();
        cooledMainCache.updateViewport(20, 20, 1, false);
        final TestSlot cooledFarMain = new TestSlot(2);
        cooledFarMain.setMainQueue(true);
        cooledFarMain.setCacheFreq(0);
        cooledMainCache.onAdmit(cooledEntries, cooledFarMain, false);
        final TestSlot immediateNeighborSmall = new TestSlot(19);
        immediateNeighborSmall.setMainQueue(false);
        immediateNeighborSmall.setCacheFreq(0);
        cooledMainCache.onAdmit(cooledEntries, immediateNeighborSmall, false);
        final int cooledVictim = cooledMainCache.selectEvictionIndex(cooledEntries, 0, 2, true);
        assertThat(cooledEntries.get(cooledVictim).position()).isEqualTo(2);

        // Case 2: All M entries have freq > 0; commit ages surviving M entries by minFreq.
        final BoundViewCache<TestSlot> agingCache = new BoundViewCache<>();
        final List<TestSlot> agingEntries = new ArrayList<>();
        agingCache.updateViewport(20, 20, 1, false);

        final TestSlot mFreq3 = new TestSlot(5);
        mFreq3.setMainQueue(true);
        mFreq3.setCacheFreq(3);
        agingCache.onAdmit(agingEntries, mFreq3, false);

        final TestSlot mFreq2 = new TestSlot(10);
        mFreq2.setMainQueue(true);
        mFreq2.setCacheFreq(2);
        agingCache.onAdmit(agingEntries, mFreq2, false);

        final TestSlot mFreq1 = new TestSlot(18);
        mFreq1.setMainQueue(true);
        mFreq1.setCacheFreq(1);
        agingCache.onAdmit(agingEntries, mFreq1, false);

        final int peekAging = agingCache.selectEvictionIndex(agingEntries, 0, 3, false);
        assertThat(mFreq3.cacheFreq()).isEqualTo(3);
        assertThat(mFreq2.cacheFreq()).isEqualTo(2);
        assertThat(mFreq1.cacheFreq()).isEqualTo(1);

        final int commitAging = agingCache.selectEvictionIndex(agingEntries, 0, 3, true);
        assertThat(commitAging).isEqualTo(peekAging);
        assertThat(agingEntries.get(commitAging).position()).isEqualTo(18);
        assertThat(mFreq3.cacheFreq()).isEqualTo(2);
        assertThat(mFreq2.cacheFreq()).isEqualTo(1);
        assertThat(mFreq1.cacheFreq()).isZero();
    }

    @Test
    public void onCacheHitSaturatesAtMaxFreqAndClearsGhost() {
        final BoundViewCache<TestSlot> cache = new BoundViewCache<>();
        cache.recordEviction(42);
        assertThat(cache.containsGhost(42)).isTrue();

        final TestSlot slot = new TestSlot(42);
        for (int hit = 0; hit < 10; hit++) {
            cache.onCacheHit(slot);
        }
        assertThat(slot.isMainQueue()).isTrue();
        assertThat(slot.cacheFreq()).isEqualTo(BoundViewCache.MAX_FREQ);
        assertThat(slot.isPrefetched()).isFalse();
        assertThat(cache.containsGhost(42)).isFalse();

        // Overflow guard: hitting a slot already at Integer.MAX_VALUE saturates without wrapping.
        slot.setCacheFreq(Integer.MAX_VALUE);
        cache.onCacheHit(slot);
        assertThat(slot.cacheFreq()).isEqualTo(BoundViewCache.MAX_FREQ);
    }

    @Test
    public void prefetchedFirstDisplayPreservesScanResistanceAndGhostPromotion() {
        final BoundViewCache<TestSlot> cache = new BoundViewCache<>();
        final List<TestSlot> entries = new ArrayList<>();

        // 1. Cold prefetched slot stays in Small (freq = 0) on first display; revisit promotes it.
        cache.recordEviction(70);
        final TestSlot coldPrefetched = new TestSlot(70);
        coldPrefetched.setMainQueue(false);
        coldPrefetched.setCacheFreq(0);
        cache.onAdmit(entries, coldPrefetched, true);
        assertThat(coldPrefetched.isPrefetched()).isTrue();

        cache.onCacheHit(coldPrefetched);
        assertThat(coldPrefetched.isPrefetched()).isFalse();
        assertThat(coldPrefetched.isMainQueue()).isFalse();
        assertThat(coldPrefetched.cacheFreq()).isZero();
        assertThat(cache.containsGhost(70)).isFalse();

        // Subsequent non-prefetched revisit promotes the slot to Main (freq = 1).
        cache.onCacheHit(coldPrefetched);
        assertThat(coldPrefetched.isMainQueue()).isTrue();
        assertThat(coldPrefetched.cacheFreq()).isEqualTo(1);

        // 2. Ghost-hit prefetched slot keeps its Main (freq = 1) promotion on first display.
        entries.clear();
        cache.recordEviction(88);
        final TestSlot ghostPrefetched = new TestSlot(88);
        cache.onFreshBind(ghostPrefetched, 88);
        assertThat(ghostPrefetched.isMainQueue()).isTrue();
        assertThat(ghostPrefetched.cacheFreq()).isEqualTo(1);
        cache.onAdmit(entries, ghostPrefetched, true);

        cache.onCacheHit(ghostPrefetched);
        assertThat(ghostPrefetched.isPrefetched()).isFalse();
        assertThat(ghostPrefetched.isMainQueue()).isTrue();
        assertThat(ghostPrefetched.cacheFreq()).isEqualTo(1);

        // 3. Prefetched scan during fast scroll cannot evict warm Main entries.
        entries.clear();
        final int capacity = 4;
        final TestSlot hotA = new TestSlot(5);
        cache.onFreshBind(hotA, 5);
        cache.onCacheHit(hotA);
        cache.onAdmit(entries, hotA, false);

        final TestSlot hotB = new TestSlot(6);
        cache.onFreshBind(hotB, 6);
        cache.onCacheHit(hotB);
        cache.onAdmit(entries, hotB, false);

        for (int pos = 100; pos < 130; pos++) {
            cache.updateViewport(pos - 1, pos - 1, 1, true);
            final TestSlot spec = new TestSlot(pos);
            cache.onFreshBind(spec, pos);
            admitWithEviction(cache, entries, spec, capacity, true);
            // First display consumes the prefetched slot without promoting to Main.
            entries.remove(spec);
            cache.onCacheHit(spec);
            assertThat(spec.isMainQueue()).isFalse();
            assertThat(spec.cacheFreq()).isZero();
            // Detach behind advancing viewport.
            cache.updateViewport(pos + 1, pos + 1, 1, true);
            admitWithEviction(cache, entries, spec, capacity, false);
        }

        assertThat(entries)
                .extracting(TestSlot::position)
                .containsExactlyInAnyOrder(5, 6, 128, 129);
    }

    @Test
    public void edgeCasesCapacityZeroOneMinIndexUnknownViewportAndStationary() {
        final BoundViewCache<TestSlot> cache = new BoundViewCache<>();
        final List<TestSlot> entries = new ArrayList<>();

        // Empty and null lists return INVALID_POSITION.
        assertThat(cache.selectEvictionIndex(null, 0, 4, false))
                .isEqualTo(BoundViewCache.INVALID_POSITION);
        assertThat(cache.selectEvictionIndex(entries, 0, 4, false))
                .isEqualTo(BoundViewCache.INVALID_POSITION);

        // Single entry with capacity 0 or 1 always selects index 0.
        final TestSlot s0 = new TestSlot(10);
        cache.onFreshBind(s0, 10);
        cache.onAdmit(entries, s0, false);
        assertThat(cache.selectEvictionIndex(entries, 0, 0, false)).isZero();
        assertThat(cache.selectEvictionIndex(entries, 0, 1, true)).isZero();

        // minIndex >= size returns INVALID_POSITION.
        assertThat(cache.selectEvictionIndex(entries, 1, 2, false))
                .isEqualTo(BoundViewCache.INVALID_POSITION);

        // Unknown viewport degrades to oldest cacheSeq FIFO within the queue.
        final TestSlot s1 = new TestSlot(200);
        cache.onFreshBind(s1, 200);
        cache.onAdmit(entries, s1, false);
        final TestSlot s2 = new TestSlot(5);
        cache.onFreshBind(s2, 5);
        cache.onAdmit(entries, s2, false);
        assertThat(cache.selectEvictionIndex(entries, 0, 3, false)).isZero();

        // minIndex > 0 strictly ignores entries before minIndex.
        assertThat(cache.selectEvictionIndex(entries, 1, 3, false)).isEqualTo(1);
        assertThat(cache.selectEvictionIndex(entries, 2, 3, false)).isEqualTo(2);

        // Stationary (direction == 0) uses symmetric distance from viewport, tie-breaking oldest.
        cache.updateViewport(50, 52, 0, false);
        entries.clear();
        final TestSlot leftClose = new TestSlot(49); // dist 1, older
        final TestSlot rightClose = new TestSlot(53); // dist 1, newer
        final TestSlot far = new TestSlot(120); // dist 68
        cache.onAdmit(entries, leftClose, false);
        cache.onAdmit(entries, rightClose, false);
        cache.onAdmit(entries, far, false);

        assertThat(entries.get(cache.selectEvictionIndex(entries, 0, 3, false)).position())
                .isEqualTo(120);
        entries.remove(2);
        // Tie at dist 1 breaks by oldest cacheSeq (leftClose).
        assertThat(entries.get(cache.selectEvictionIndex(entries, 0, 2, false)).position())
                .isEqualTo(49);

        // Reversed bounds in updateViewport and setLandingZone normalize cleanly.
        cache.updateViewport(30, 20, -42, false);
        assertThat(cache.viewportFirst()).isEqualTo(20);
        assertThat(cache.viewportLast()).isEqualTo(30);
        assertThat(cache.scrollDirection()).isEqualTo(-1);

        cache.setLandingZone(90, 80);
        assertThat(cache.landingFirst()).isEqualTo(80);
        assertThat(cache.landingLast()).isEqualTo(90);
    }

    @Test
    public void ghostRingWraparoundDeduplicationClearAndZeroCapacity() {
        assertThatThrownBy(() -> new BoundViewCache<TestSlot>(-1))
                .isInstanceOf(IllegalArgumentException.class);

        final BoundViewCache<TestSlot> disabled = new BoundViewCache<>(0);
        disabled.recordEviction(5);
        assertThat(disabled.ghostSize()).isZero();
        assertThat(disabled.containsGhost(5)).isFalse();

        final BoundViewCache<TestSlot> cache = new BoundViewCache<>();
        assertThat(cache.ghostCapacity()).isEqualTo(BoundViewCache.DEFAULT_GHOST_CAPACITY);

        // Negative positions are ignored.
        cache.recordEviction(-1);
        assertThat(cache.ghostSize()).isZero();

        // Record 100 distinct evictions (> 64): ring retains the newest 64 (36..99).
        for (int pos = 0; pos < 100; pos++) {
            cache.recordEviction(pos);
        }
        assertThat(cache.ghostSize()).isEqualTo(64);
        final Set<Integer> retained = new HashSet<>();
        for (int pos = 0; pos < 100; pos++) {
            if (cache.containsGhost(pos)) {
                retained.add(pos);
            }
        }
        assertThat(retained).hasSize(64);
        for (int pos = 0; pos < 36; pos++) {
            assertThat(cache.containsGhost(pos)).isFalse();
        }
        for (int pos = 36; pos < 100; pos++) {
            assertThat(cache.containsGhost(pos)).isTrue();
        }

        // Re-evicting oldest entry (36) deduplicates and refreshes it so 37 drops next instead.
        cache.recordEviction(36);
        assertThat(cache.ghostSize()).isEqualTo(64);
        cache.recordEviction(100);
        assertThat(cache.ghostSize()).isEqualTo(64);
        assertThat(cache.containsGhost(36)).isTrue();
        assertThat(cache.containsGhost(37)).isFalse();
        assertThat(cache.containsGhost(100)).isTrue();

        // clearGhost resets both Ghost ring and kinematic state.
        cache.updateViewport(10, 20, 1, true);
        cache.setLandingZone(40, 45);
        cache.clearGhost();
        assertThat(cache.ghostSize()).isZero();
        assertThat(cache.containsGhost(100)).isFalse();
        assertThat(cache.viewportFirst()).isEqualTo(BoundViewCache.INVALID_POSITION);
        assertThat(cache.viewportLast()).isEqualTo(BoundViewCache.INVALID_POSITION);
        assertThat(cache.scrollDirection()).isZero();
        assertThat(cache.isFastScroll()).isFalse();
        assertThat(cache.landingFirst()).isEqualTo(BoundViewCache.INVALID_POSITION);
        assertThat(cache.landingLast()).isEqualTo(BoundViewCache.INVALID_POSITION);
    }

    @Test
    public void sequenceOrderingRemainsSafeAcrossIntegerMaxValue() {
        final BoundViewCache<TestSlot> cache = new BoundViewCache<>();
        final List<TestSlot> entries = new ArrayList<>();
        cache.setClockForTesting(Integer.MAX_VALUE - 1L);

        // Three admissions crossing Integer.MAX_VALUE (2147483647, 2147483648, 2147483649).
        final TestSlot oldest = new TestSlot(1);
        final TestSlot middle = new TestSlot(2);
        final TestSlot newest = new TestSlot(3);
        cache.onAdmit(entries, oldest, false);
        cache.onAdmit(entries, middle, false);
        cache.onAdmit(entries, newest, false);

        assertThat(oldest.cacheSeq()).isEqualTo((long) Integer.MAX_VALUE);
        assertThat(middle.cacheSeq()).isEqualTo(Integer.MAX_VALUE + 1L);
        assertThat(newest.cacheSeq()).isEqualTo(Integer.MAX_VALUE + 2L);

        // Unknown viewport -> pure FIFO by long cacheSeq without 32-bit wraparound.
        assertThat(entries.remove(cache.selectEvictionIndex(entries, 0, 3, true)).position())
                .isEqualTo(1);
        assertThat(entries.remove(cache.selectEvictionIndex(entries, 0, 3, true)).position())
                .isEqualTo(2);
        assertThat(entries.remove(cache.selectEvictionIndex(entries, 0, 3, true)).position())
                .isEqualTo(3);

        // Direct Long.MAX_VALUE comparison safety (no subtraction overflow).
        final TestSlot minLongSlot = new TestSlot(10);
        minLongSlot.setCacheSeq(Long.MIN_VALUE);
        final TestSlot maxLongSlot = new TestSlot(20);
        maxLongSlot.setCacheSeq(Long.MAX_VALUE);
        entries.add(maxLongSlot);
        entries.add(minLongSlot);
        assertThat(entries.get(cache.selectEvictionIndex(entries, 0, 2, false)).position())
                .isEqualTo(10);
    }

    @Test
    public void circularViewportMeasuresWrapDistanceAcrossSeamAccurately() {
        final BoundViewCache<TestSlot> cache = new BoundViewCache<>();
        final List<TestSlot> entries = new ArrayList<>();

        // Forward across circular seam: viewport [1197, 1199], N = 1200, dir = +1.
        // pos=0 is aheadDist=1 (approaching!), whereas pos=600 is far (dist 601).
        cache.updateViewport(1197, 1199, 1, false, 1200);
        final TestSlot seamEntering = new TestSlot(0);
        final TestSlot farAcross = new TestSlot(600);
        cache.onAdmit(entries, seamEntering, true);
        cache.onAdmit(entries, farAcross, false);
        assertThat(entries.get(cache.selectEvictionIndex(entries, 0, 2, false)).position())
                .isEqualTo(600);

        // Backward across circular seam: viewport [0, 2], N = 1200, dir = -1.
        // pos=1199 is aheadDist=1 (approaching!), whereas pos=600 is far.
        entries.clear();
        cache.updateViewport(0, 2, -1, false, 1200);
        final TestSlot seamBackward = new TestSlot(1199);
        cache.onAdmit(entries, seamBackward, true);
        cache.onAdmit(entries, farAcross, false);
        assertThat(entries.get(cache.selectEvictionIndex(entries, 0, 2, false)).position())
                .isEqualTo(600);

        // Straddling seam [1198, 0], dir = +1: pos=1 is approaching, pos=1197 is trailing dist 1,
        // pos=1190 is trailing dist 8 -> evicts 1190 first.
        entries.clear();
        cache.updateViewport(1198, 0, 1, false, 1200);
        final TestSlot nextAfterZero = new TestSlot(1);
        final TestSlot nearTrailing = new TestSlot(1197);
        final TestSlot farTrailing = new TestSlot(1190);
        cache.onAdmit(entries, nextAfterZero, true);
        cache.onAdmit(entries, nearTrailing, false);
        cache.onAdmit(entries, farTrailing, false);
        assertThat(entries.get(cache.selectEvictionIndex(entries, 0, 3, false)).position())
                .isEqualTo(1190);

        // Straddling seam [98, 2], N = 100, dir = -1: pos=97 (ahead 1) and pos=96 (ahead 2) are
        // approaching, pos=3 (behind 1) is near trailing, pos=10 (behind 8) is far trailing.
        entries.clear();
        cache.updateViewport(98, 2, -1, false, 100);
        final TestSlot aheadOne = new TestSlot(97);
        final TestSlot aheadTwo = new TestSlot(96);
        final TestSlot behindOne = new TestSlot(3);
        final TestSlot behindEight = new TestSlot(10);
        cache.onAdmit(entries, aheadOne, true);
        cache.onAdmit(entries, aheadTwo, false);
        cache.onAdmit(entries, behindOne, false);
        cache.onAdmit(entries, behindEight, false);
        assertThat(entries.remove(cache.selectEvictionIndex(entries, 0, 4, true)).position())
                .isEqualTo(10);
        assertThat(entries.remove(cache.selectEvictionIndex(entries, 0, 4, true)).position())
                .isEqualTo(3);
        assertThat(entries.remove(cache.selectEvictionIndex(entries, 0, 4, true)).position())
                .isEqualTo(96);
        assertThat(entries.remove(cache.selectEvictionIndex(entries, 0, 4, true)).position())
                .isEqualTo(97);

        // Stationary (dir = 0) on straddling seam [98, 2], N = 100: evicts farthest (50) first,
        // then breaks tie between symmetric dist-1 neighbors (97 and 3) by oldest cacheSeq.
        entries.clear();
        cache.updateViewport(98, 2, 0, false, 100);
        final TestSlot symBefore = new TestSlot(97);
        final TestSlot symAfter = new TestSlot(3);
        final TestSlot symFar = new TestSlot(50);
        cache.onAdmit(entries, symBefore, false);
        cache.onAdmit(entries, symAfter, false);
        cache.onAdmit(entries, symFar, false);
        assertThat(entries.remove(cache.selectEvictionIndex(entries, 0, 3, true)).position())
                .isEqualTo(50);
        assertThat(entries.remove(cache.selectEvictionIndex(entries, 0, 3, true)).position())
                .isEqualTo(97);

        // Positions inside a straddling-seam viewport [98, 2] (99, 0, 2) score 0 and survive over
        // an outside trailing position (97), and out-of-range position >= circularCount evicts
        // first.
        entries.clear();
        cache.updateViewport(98, 2, 1, false, 100);
        final TestSlot inside99 = new TestSlot(99);
        final TestSlot inside0 = new TestSlot(0);
        final TestSlot inside2 = new TestSlot(2);
        final TestSlot outside97 = new TestSlot(97);
        final TestSlot outOfRange = new TestSlot(100);
        cache.onAdmit(entries, inside99, false);
        cache.onAdmit(entries, inside0, false);
        cache.onAdmit(entries, inside2, false);
        cache.onAdmit(entries, outside97, false);
        cache.onAdmit(entries, outOfRange, false);
        assertThat(entries.remove(cache.selectEvictionIndex(entries, 0, 5, true)).position())
                .isEqualTo(100);
        assertThat(entries.remove(cache.selectEvictionIndex(entries, 0, 5, true)).position())
                .isEqualTo(97);
        assertThat(entries).extracting(TestSlot::position).containsExactlyInAnyOrder(99, 0, 2);

        // Minimal circular ring (circularCount == 2): viewport [0, 0], dir = +1 evicts stale
        // out-of-range position 2 first, then ahead-1 (pos 1) before inside-viewport (pos 0).
        entries.clear();
        cache.updateViewport(0, 0, 1, false, 2);
        final TestSlot ringItem0 = new TestSlot(0);
        final TestSlot ringItem1 = new TestSlot(1);
        final TestSlot ringOverflow = new TestSlot(2);
        cache.onAdmit(entries, ringItem1, true);
        cache.onAdmit(entries, ringItem0, false);
        cache.onAdmit(entries, ringOverflow, false);
        assertThat(entries.remove(cache.selectEvictionIndex(entries, 0, 3, true)).position())
                .isEqualTo(2);
        assertThat(entries.remove(cache.selectEvictionIndex(entries, 0, 3, true)).position())
                .isEqualTo(1);
    }
}
