// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/**
 * Pure-JVM directional, page, boundary, and multi-cell grid neighbor navigation planner extracted
 * from {@link CollectionNavigation}.
 */
final class NavigationPlanner {
    static final int INVALID_POSITION = -1;

    // Focus direction constants matching android.view.View.FOCUS_* values.
    static final int FOCUS_LEFT = 17;
    static final int FOCUS_UP = 33;
    static final int FOCUS_RIGHT = 66;
    static final int FOCUS_DOWN = 130;

    /** Predicate testing whether an adapter position is enabled for navigation focus. */
    interface PositionPredicate {
        boolean isEnabled(int position);
    }

    /** Pure geometry query port for cell-based grid/pattern neighbor resolution. */
    interface CellGeometrySource {
        int windowCellLimit();

        int getCellPosition(int adapterPosition);

        int getCellBreadthUnits(int cell);

        int getFirstAdapterPositionInCell(int cell);

        int getLastAdapterPositionInCell(int cell);

        /**
         * Writes {@code [left, top, right, bottom]} of {@code adapterPosition} into {@code out}.
         */
        void getItemBoundsInCell(int adapterPosition, int[] out);
    }

    private NavigationPlanner() {}

    static boolean isDirectionalKey(final int key) {
        return InputModalityArbiter.isDirectionalKey(key);
    }

    static boolean isPageOrBoundaryKey(final int key) {
        return InputModalityArbiter.isPageOrBoundaryKey(key);
    }

    static boolean isNavigationKey(final int key) {
        return InputModalityArbiter.isNavigationKey(key);
    }

    static int focusDirection(final int key) {
        switch (key) {
            case InputModalityArbiter.KEY_DPAD_LEFT:
                return FOCUS_LEFT;
            case InputModalityArbiter.KEY_DPAD_RIGHT:
                return FOCUS_RIGHT;
            case InputModalityArbiter.KEY_DPAD_UP:
                return FOCUS_UP;
            default:
                return FOCUS_DOWN;
        }
    }

    static boolean isPhysicalForward(final int key) {
        return key == InputModalityArbiter.KEY_DPAD_RIGHT
                || key == InputModalityArbiter.KEY_DPAD_DOWN;
    }

    static boolean isHorizontalKey(final int key) {
        return key == InputModalityArbiter.KEY_DPAD_LEFT
                || key == InputModalityArbiter.KEY_DPAD_RIGHT;
    }

    static boolean isVerticalKey(final int key) {
        return key == InputModalityArbiter.KEY_DPAD_UP || key == InputModalityArbiter.KEY_DPAD_DOWN;
    }

    static boolean resolveLogicalForward(
            final boolean physicalForward, final boolean along, final int axisDelta) {
        return along && axisDelta < 0 ? !physicalForward : physicalForward;
    }

    static int axisFocusDirection(
            final boolean forward, final boolean verticalScroll, final int axisDelta) {
        final boolean physicalForward = axisDelta < 0 ? !forward : forward;
        if (verticalScroll) {
            return physicalForward ? FOCUS_DOWN : FOCUS_UP;
        }
        return physicalForward ? FOCUS_RIGHT : FOCUS_LEFT;
    }

    static int singleOversizedItemStepPx(final int viewportSize) {
        return Math.max(1, viewportSize / 5);
    }

    static int estimatePageStep(
            final int firstVisible,
            final int lastVisible,
            final int childCount,
            final int viewportSize,
            final int coveredPx) {
        if (firstVisible < 0 || lastVisible < firstVisible) {
            return Math.max(1, childCount);
        }
        final int drawnSpan = lastVisible - firstVisible + 1;
        if (drawnSpan <= 1 || viewportSize <= 0 || coveredPx <= viewportSize) {
            return drawnSpan;
        }
        final int estimated =
                (int) Math.round((double) drawnSpan * (double) viewportSize / (double) coveredPx);
        return Math.max(1, estimated);
    }

    static int findEnabledInDirection(
            final int start, final int delta, final int count, final PositionPredicate enabled) {
        for (int position = start; position >= 0 && position < count; position += delta) {
            if (enabled.isEnabled(position)) {
                return position;
            }
        }
        return INVALID_POSITION;
    }

    static int findBoundaryTarget(
            final boolean toEnd, final int count, final PositionPredicate enabled) {
        if (count <= 0) {
            return INVALID_POSITION;
        }
        return toEnd
                ? findEnabledInDirection(count - 1, -1, count, enabled)
                : findEnabledInDirection(0, 1, count, enabled);
    }

    static int findFirstEnabled(
            final int firstVisible,
            final int lastVisible,
            final boolean forward,
            final int count,
            final boolean circular,
            final PositionPredicate enabled) {
        if (count <= 0) {
            return INVALID_POSITION;
        }
        int position = forward ? firstVisible : lastVisible;
        for (int visited = 0; visited < count; visited++) {
            if (position < 0 || position >= count) {
                return INVALID_POSITION;
            }
            if (enabled.isEnabled(position)) {
                return position;
            }
            position += forward ? 1 : -1;
            if (circular) {
                if (position == count) {
                    position = 0;
                }
                if (position < 0) {
                    position = count - 1;
                }
            }
        }
        return INVALID_POSITION;
    }

    static int resolvePageTarget(
            final int source,
            final int pageStep,
            final boolean forward,
            final int count,
            final boolean circular,
            final PositionPredicate enabled) {
        if (count <= 0 || source < 0 || source >= count) {
            return INVALID_POSITION;
        }
        final int step = Math.max(1, pageStep);
        if (circular) {
            final int start = Math.floorMod(source + (forward ? step : -step), count);
            final int dir = forward ? 1 : -1;
            for (int visited = 0; visited < count; visited++) {
                final int candidate = Math.floorMod(start + dir * visited, count);
                if (candidate != source && enabled.isEnabled(candidate)) {
                    return candidate;
                }
            }
            return INVALID_POSITION;
        }
        final int raw = forward ? Math.min(count - 1, source + step) : Math.max(0, source - step);
        if (raw == source) {
            return INVALID_POSITION;
        }
        final int dir = forward ? 1 : -1;
        for (int candidate = raw; candidate >= 0 && candidate < count; candidate += dir) {
            if (candidate != source && enabled.isEnabled(candidate)) {
                return candidate;
            }
        }
        for (int candidate = raw - dir;
                forward ? candidate > source : candidate < source;
                candidate -= dir) {
            if (enabled.isEnabled(candidate)) {
                return candidate;
            }
        }
        return INVALID_POSITION;
    }

    static int findCellNeighbor(
            final int source,
            final boolean horizontal,
            final boolean forward,
            final boolean along,
            final int itemCount,
            final boolean circular,
            final CellGeometrySource geometry,
            final PositionPredicate enabled,
            final int[] sourceBounds,
            final int[] candidateBounds) {
        if (source < 0 || source >= itemCount) {
            return INVALID_POSITION;
        }
        final int cellLimit = geometry.windowCellLimit();
        int cell = geometry.getCellPosition(source);
        final int sourceUnits = geometry.getCellBreadthUnits(cell);
        geometry.getItemBoundsInCell(source, sourceBounds);
        for (int visited = 0; visited < cellLimit; visited++) {
            final int first = geometry.getFirstAdapterPositionInCell(cell);
            if (first >= itemCount) {
                break;
            }
            final int target =
                    nearestInCell(
                            cell,
                            first,
                            source,
                            sourceUnits,
                            horizontal,
                            forward,
                            visited == 0,
                            itemCount,
                            geometry,
                            enabled,
                            sourceBounds,
                            candidateBounds);
            if (target != INVALID_POSITION) {
                return target;
            }
            if (!along) {
                break;
            }
            cell += forward ? 1 : -1;
            if (cell < 0 || cell >= cellLimit) {
                if (!circular) {
                    break;
                }
                cell = forward ? 0 : cellLimit - 1;
            }
        }
        return INVALID_POSITION;
    }

    private static int nearestInCell(
            final int cell,
            final int first,
            final int source,
            final int sourceUnits,
            final boolean horizontal,
            final boolean forward,
            final boolean sameCell,
            final int itemCount,
            final CellGeometrySource geometry,
            final PositionPredicate enabled,
            final int[] sourceBounds,
            final int[] candidateBounds) {
        final int last = Math.min(itemCount - 1, geometry.getLastAdapterPositionInCell(cell));
        final int targetUnits = geometry.getCellBreadthUnits(cell);
        final long sourceStart =
                (long) (horizontal ? sourceBounds[1] : sourceBounds[0]) * targetUnits;
        final long sourceEnd =
                (long) (horizontal ? sourceBounds[3] : sourceBounds[2]) * targetUnits;
        int best = INVALID_POSITION;
        boolean bestOverlap = false;
        long bestMajor = Long.MAX_VALUE;
        long bestMinor = Long.MAX_VALUE;
        for (int position = first; position <= last; position++) {
            if (position == source || !enabled.isEnabled(position)) {
                continue;
            }
            geometry.getItemBoundsInCell(position, candidateBounds);
            if (sameCell && !isInDirection(sourceBounds, candidateBounds, horizontal, forward)) {
                continue;
            }
            final long start =
                    (long) (horizontal ? candidateBounds[1] : candidateBounds[0]) * sourceUnits;
            final long end =
                    (long) (horizontal ? candidateBounds[3] : candidateBounds[2]) * sourceUnits;
            final boolean overlap = start < sourceEnd && end > sourceStart;
            final long major = leadingEdge(candidateBounds, horizontal, forward);
            final long minor = Math.abs(start + end - sourceStart - sourceEnd);
            if (best != INVALID_POSITION && !overlap && bestOverlap) {
                continue;
            }
            if (overlap == bestOverlap
                    && (major > bestMajor || (major == bestMajor && minor >= bestMinor))) {
                continue;
            }
            best = position;
            bestOverlap = overlap;
            bestMajor = major;
            bestMinor = minor;
        }
        return best;
    }

    private static boolean isInDirection(
            final int[] sourceBounds,
            final int[] candidateBounds,
            final boolean horizontal,
            final boolean forward) {
        final long sourceStart = leadingEdge(sourceBounds, horizontal, forward);
        final long candidateStart = leadingEdge(candidateBounds, horizontal, forward);
        final long sourceEnd = -leadingEdge(sourceBounds, horizontal, !forward);
        final long candidateEnd = -leadingEdge(candidateBounds, horizontal, !forward);
        return candidateStart > sourceStart && candidateEnd > sourceEnd;
    }

    private static long leadingEdge(
            final int[] bounds, final boolean horizontal, final boolean forward) {
        if (horizontal) {
            return forward ? bounds[0] : -(long) bounds[2];
        }
        return forward ? bounds[1] : -(long) bounds[3];
    }
}
