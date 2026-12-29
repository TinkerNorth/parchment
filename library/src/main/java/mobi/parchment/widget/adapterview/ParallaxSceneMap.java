// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import mobi.parchment.engine.ParallaxProjectionEngine;

/**
 * Correspondence between logical foreground and background cells. Consecutive foreground cells
 * sharing a background form one chapter. Its extent includes the gaps between its members.
 */
public final class ParallaxSceneMap {
    final ParallaxProjectionEngine.SceneMapping mMapping;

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
        mMapping = ParallaxProjectionEngine.mapByKeys(foregroundKeys, pairedBackgroundKeys);
    }

    private ParallaxSceneMap(final int[] positions) {
        mMapping = ParallaxProjectionEngine.mapByPosition(positions);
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
        return new ParallaxSceneMap(targets);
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
        return mMapping.equals(that.mMapping);
    }

    @Override
    public int hashCode() {
        return mMapping.hashCode();
    }
}
