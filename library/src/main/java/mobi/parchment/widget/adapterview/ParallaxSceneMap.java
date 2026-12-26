// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Correspondence between logical foreground and background cells. Consecutive foreground cells
 * sharing a background form one chapter. Its extent includes the gaps between its members.
 */
public final class ParallaxSceneMap {
    private static final int HASH_MULTIPLIER = 31;

    private final Map<Long, Long> mKeys;
    private final int[] mPositions;

    /**
     * Pairs stable scene keys in independent adapter namespaces. Supply parallel arrays, one pair
     * per entry. The key of a list item, grid band, or pattern group is the stable ID of its first
     * adapter item. Missing keys display stage fill in affected intervals. Keys are resolved again
     * after adapter changes. Repeated foreground keys are invalid.
     *
     * @param foregroundKeys unique stable scene keys from the foreground plane
     * @param pairedBackgroundKeys matching stable scene keys from the background plane
     */
    public ParallaxSceneMap(final long[] foregroundKeys, final long[] pairedBackgroundKeys) {
        Objects.requireNonNull(foregroundKeys);
        Objects.requireNonNull(pairedBackgroundKeys);
        if (foregroundKeys.length != pairedBackgroundKeys.length) {
            throw new IllegalArgumentException("Each foreground key needs a paired background key");
        }
        mKeys = new HashMap<>();
        for (int i = 0; i < foregroundKeys.length; i++) {
            if (mKeys.put(foregroundKeys[i], pairedBackgroundKeys[i]) != null) {
                throw new IllegalArgumentException("Duplicate foreground key " + foregroundKeys[i]);
            }
        }
        mPositions = null;
    }

    private ParallaxSceneMap(final int[] positions) {
        mPositions = positions.clone();
        for (final int target : mPositions) {
            if (target < -1) throw new IllegalArgumentException("Invalid scene ordinal " + target);
        }
        mKeys = null;
    }

    /**
     * Copies a snapshot indexed by foreground scene ordinal. Each entry gives a background scene
     * ordinal or -1 for an unpaired cell. Replace this map when edits change correspondence. A
     * foreground count mismatch suspends this snapshot until a matching update.
     *
     * @param targets background scene ordinal per foreground cell, or {@code -1} when unpaired
     * @return immutable positional scene map
     */
    public static ParallaxSceneMap byPosition(final int[] targets) {
        return new ParallaxSceneMap(Objects.requireNonNull(targets));
    }

    boolean usesKeys() {
        return mKeys != null;
    }

    int[] resolve(
            final ParallaxProjection.Plane foreground,
            final ParallaxProjection.Plane background,
            final long foregroundGeneration,
            final long backgroundGeneration) {
        final int count = foreground.count();
        final int[] resolved = new int[count];
        if (mPositions != null) {
            for (int i = 0; i < count; i++) {
                final int target = count == mPositions.length ? mPositions[i] : -1;
                resolved[i] = target < background.count() ? target : -1;
            }
            return resolved;
        }
        final Map<Long, Integer> ordinals = new HashMap<>();
        for (int i = 0; i < background.count(); i++) {
            final long key = background.key(i);
            if (background.generation() != backgroundGeneration
                    || foreground.generation() != foregroundGeneration) return null;
            if (ordinals.put(key, i) != null) {
                throw new IllegalArgumentException("Duplicate background scene key " + key);
            }
        }
        final Set<Long> seen = new HashSet<>();
        for (int i = 0; i < count; i++) {
            final long key = foreground.key(i);
            if (foreground.generation() != foregroundGeneration
                    || background.generation() != backgroundGeneration) return null;
            if (!seen.add(key))
                throw new IllegalArgumentException("Duplicate foreground scene key " + key);
            final Long desiredKey = mKeys.get(key);
            final Integer target = ordinals.get(desiredKey);
            resolved[i] = target == null ? -1 : target;
        }
        return resolved;
    }

    @Override
    public boolean equals(final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof ParallaxSceneMap)) {
            return false;
        }
        final ParallaxSceneMap that = (ParallaxSceneMap) other;
        return Objects.equals(mKeys, that.mKeys) && Arrays.equals(mPositions, that.mPositions);
    }

    @Override
    public int hashCode() {
        final int keysHash = Objects.hashCode(mKeys);
        final int positionsHash = Arrays.hashCode(mPositions);
        return HASH_MULTIPLIER * keysHash + positionsHash;
    }
}
