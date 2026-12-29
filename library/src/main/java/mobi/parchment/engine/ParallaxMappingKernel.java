// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Package-private pure-JVM implementations of positional and key-based parallax scene mappings. */
final class ParallaxMappingKernel {
    private ParallaxMappingKernel() {}

    static ParallaxProjectionEngine.SceneMapping byPosition(final int[] targets) {
        final int[] copy = targets.clone();
        for (int i = 0; i < copy.length; i++) {
            if (copy[i] < -1) {
                throw new IllegalArgumentException("Invalid scene ordinal " + copy[i]);
            }
        }
        return new PositionalMapping(copy);
    }

    static ParallaxProjectionEngine.SceneMapping byKeys(
            final long[] foregroundKeys, final long[] pairedBackgroundKeys) {
        if (foregroundKeys.length != pairedBackgroundKeys.length) {
            throw new IllegalArgumentException("Each foreground key needs a paired background key");
        }
        final Map<Long, Long> map = new HashMap<>(foregroundKeys.length);
        for (int i = 0; i < foregroundKeys.length; i++) {
            final Long key = Long.valueOf(foregroundKeys[i]);
            if (map.put(key, Long.valueOf(pairedBackgroundKeys[i])) != null) {
                throw new IllegalArgumentException("Duplicate foreground key " + foregroundKeys[i]);
            }
        }
        return new KeyedMapping(map);
    }

    private static final class PositionalMapping implements ParallaxProjectionEngine.SceneMapping {
        private final int[] mPositions;

        PositionalMapping(final int[] positions) {
            mPositions = positions;
        }

        @Override
        public boolean equals(final Object other) {
            return this == other
                    || (other instanceof PositionalMapping
                            && Arrays.equals(mPositions, ((PositionalMapping) other).mPositions));
        }

        @Override
        public int hashCode() {
            return Arrays.hashCode(mPositions);
        }

        @Override
        public boolean usesKeys() {
            return false;
        }

        @Override
        public int[] resolve(
                final ParallaxProjectionEngine.Plane foreground,
                final ParallaxProjectionEngine.Plane background,
                final long foregroundGeneration,
                final long backgroundGeneration) {
            final int count = foreground.count();
            final int[] resolved = new int[count];
            final int bgCount = background.count();
            for (int i = 0; i < count; i++) {
                final int target = count == mPositions.length ? mPositions[i] : -1;
                resolved[i] = target < bgCount ? target : -1;
            }
            return resolved;
        }
    }

    private static final class KeyedMapping implements ParallaxProjectionEngine.SceneMapping {
        private static final int HASH_MULTIPLIER = 31;

        private final Map<Long, Long> mKeys;

        KeyedMapping(final Map<Long, Long> keys) {
            mKeys = keys;
        }

        @Override
        public boolean equals(final Object other) {
            return this == other
                    || (other instanceof KeyedMapping
                            && mKeys.equals(((KeyedMapping) other).mKeys));
        }

        @Override
        public int hashCode() {
            return HASH_MULTIPLIER * mKeys.hashCode();
        }

        @Override
        public boolean usesKeys() {
            return true;
        }

        @Override
        public int[] resolve(
                final ParallaxProjectionEngine.Plane foreground,
                final ParallaxProjectionEngine.Plane background,
                final long foregroundGeneration,
                final long backgroundGeneration) {
            final int count = foreground.count();
            final int[] resolved = new int[count];
            final int bgCount = background.count();
            final Map<Long, Integer> ordinals = new HashMap<>(bgCount);
            for (int i = 0; i < bgCount; i++) {
                final long key = background.key(i);
                if (background.generation() != backgroundGeneration
                        || foreground.generation() != foregroundGeneration) {
                    return null;
                }
                if (ordinals.put(Long.valueOf(key), Integer.valueOf(i)) != null) {
                    throw new IllegalArgumentException("Duplicate background scene key " + key);
                }
            }
            final Set<Long> seen = new HashSet<>(count);
            for (int i = 0; i < count; i++) {
                final long key = foreground.key(i);
                if (foreground.generation() != foregroundGeneration
                        || background.generation() != backgroundGeneration) {
                    return null;
                }
                final Long boxedKey = Long.valueOf(key);
                if (!seen.add(boxedKey)) {
                    throw new IllegalArgumentException("Duplicate foreground scene key " + key);
                }
                final Long desiredKey = mKeys.get(boxedKey);
                final Integer target = ordinals.get(desiredKey);
                resolved[i] = target == null ? -1 : target.intValue();
            }
            return resolved;
        }
    }
}
