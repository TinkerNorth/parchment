// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/** Interval geometry helpers for locating divider gaps between neighbouring tiles. */
public final class CellEdges {

    private CellEdges() {}

    /**
     * Returns whether a neighbour lies across an item's trailing edge.
     *
     * @param itemStart item start coordinate
     * @param itemEnd item end coordinate
     * @param neighbourStart neighbour start coordinate
     * @param neighbourEnd neighbour end coordinate
     * @return {@code true} when the neighbour starts at or after the item and extends beyond it
     */
    public static boolean isAcrossTheEndEdge(
            final int itemStart,
            final int itemEnd,
            final int neighbourStart,
            final int neighbourEnd) {
        final boolean neighbourStartsNoEarlier = neighbourStart >= itemStart;
        final boolean neighbourReachesFurther = neighbourEnd > itemEnd;
        return neighbourStartsNoEarlier && neighbourReachesFurther;
    }

    /**
     * Returns the start coordinate of the overlap between two intervals.
     *
     * @param itemStart first interval start
     * @param neighbourStart second interval start
     * @return maximum of the two start coordinates
     */
    public static int getOverlapStart(final int itemStart, final int neighbourStart) {
        return Math.max(itemStart, neighbourStart);
    }

    /**
     * Returns the end coordinate of the overlap between two intervals.
     *
     * @param itemEnd first interval end
     * @param neighbourEnd second interval end
     * @return minimum of the two end coordinates
     */
    public static int getOverlapEnd(final int itemEnd, final int neighbourEnd) {
        return Math.min(itemEnd, neighbourEnd);
    }

    /**
     * Returns whether the overlap interval is non-empty.
     *
     * @param overlapStart overlap start coordinate
     * @param overlapEnd overlap end coordinate
     * @return {@code true} when {@code overlapEnd > overlapStart}
     */
    public static boolean isAnOverlap(final int overlapStart, final int overlapEnd) {
        return overlapEnd > overlapStart;
    }

    /**
     * Returns whether two coordinates form a non-negative gap.
     *
     * @param gapStart gap start coordinate
     * @param gapEnd gap end coordinate
     * @return {@code true} when {@code gapEnd >= gapStart}
     */
    public static boolean isAGap(final int gapStart, final int gapEnd) {
        return gapEnd >= gapStart;
    }

    /**
     * Returns whether a candidate interval lies strictly between an item and its neighbour.
     *
     * @param itemStart item start coordinate
     * @param itemEnd item end coordinate
     * @param neighbourStart neighbour start coordinate
     * @param neighbourEnd neighbour end coordinate
     * @param candidateStart candidate start coordinate
     * @param candidateEnd candidate end coordinate
     * @return {@code true} if the candidate sits in the gap between item and neighbour
     */
    public static boolean isInTheGap(
            final int itemStart,
            final int itemEnd,
            final int neighbourStart,
            final int neighbourEnd,
            final int candidateStart,
            final int candidateEnd) {
        final boolean isAfterTheItem =
                isAcrossTheEndEdge(itemStart, itemEnd, candidateStart, candidateEnd);
        final boolean isBeforeTheNeighbour =
                isAcrossTheEndEdge(candidateStart, candidateEnd, neighbourStart, neighbourEnd);
        return isAfterTheItem && isBeforeTheNeighbour;
    }

    /**
     * Returns whether a candidate interval overlaps a target band.
     *
     * @param bandStart band start coordinate
     * @param bandEnd band end coordinate
     * @param candidateStart candidate start coordinate
     * @param candidateEnd candidate end coordinate
     * @return {@code true} when the candidate intersects the band
     */
    public static boolean reachesTheBand(
            final int bandStart,
            final int bandEnd,
            final int candidateStart,
            final int candidateEnd) {
        final int overlapStart = getOverlapStart(bandStart, candidateStart);
        final int overlapEnd = getOverlapEnd(bandEnd, candidateEnd);
        return isAnOverlap(overlapStart, overlapEnd);
    }
}
