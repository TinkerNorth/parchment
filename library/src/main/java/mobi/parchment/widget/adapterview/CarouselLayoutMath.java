// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import androidx.annotation.Nullable;
import mobi.parchment.engine.CarouselEngine;

/**
 * Pure-JVM scroll-bar, focal-snap, magnetic-snap, indicator page-state, pixel-range, and
 * seek-distance math extracted from {@link MaskedCarouselLayout}. Zero {@code android.*} imports
 * and zero allocations.
 */
final class CarouselLayoutMath {
    private static final int INVALID_POSITION = -1;

    private CarouselLayoutMath() {}

    static boolean isSlotOutOfWindow(
            final CarouselEngine g,
            final long scroll,
            final long firstSlot,
            final long endSlot,
            final long slot,
            final int position) {
        if (g.isCircular()) {
            return slot == Long.MIN_VALUE
                    || slot < firstSlot
                    || slot >= endSlot
                    || position != g.adapterPosition(slot)
                    || g.endForSlot(slot, scroll) <= g.startForSlot(slot, scroll)
                    || !g.isPrimarySlotForPosition(slot, scroll, firstSlot, endSlot);
        }
        return position < firstSlot
                || position >= endSlot
                || g.end(position, scroll) <= g.start(position, scroll);
    }

    static int reachableStopCount(final CarouselEngine g, final int count, final int main) {
        if (count <= 0) return 0;
        if (main <= 0 || g.isCircular()) return count;
        return g.maxScroll() <= 0L ? 1 : Math.min(count, g.maxFocalIndex() + 1);
    }

    static long computePlaceWindowBeforeScroll(
            final CarouselEngine g,
            final int oldStep,
            final boolean cellsEmpty,
            final int anchor,
            final int anchorOffset,
            final int startPadding,
            final long currentScroll) {
        final long relative = anchorOffset - (long) startPadding;
        final long offset =
                oldStep > 0 ? Math.round(relative * (double) g.step() / oldStep) : relative;
        long before = cellsEmpty ? g.clamp((long) anchor * g.step() - offset) : currentScroll;
        if (oldStep > 0 && !g.isCircular() && (g.end(anchor, before) <= g.start(anchor, before))) {
            before = g.focalScroll(anchor);
        }
        return before;
    }

    static void findVisibleRange(
            final CarouselEngine g,
            final long scroll,
            final long firstSlot,
            final long endSlot,
            final int[] outFirstLast) {
        int firstVisible = INVALID_POSITION;
        int lastVisible = INVALID_POSITION;
        for (long slot = firstSlot; slot < endSlot; slot++) {
            if (g.endForSlot(slot, scroll) > g.startForSlot(slot, scroll)
                    && g.isPrimarySlotForPosition(slot, scroll, firstSlot, endSlot)) {
                final int p = g.adapterPosition(slot);
                if (firstVisible == INVALID_POSITION) firstVisible = p;
                lastVisible = p;
            }
        }
        outFirstLast[0] = firstVisible;
        outFirstLast[1] = lastVisible;
    }

    static int drawnRevealDisplacement(
            final CarouselEngine g, final long scroll, final int position) {
        final long first = g.focalScroll(position - g.largeCount() + 1);
        final long last = g.focalScroll(position);
        return bounded(-(Math.max(first, Math.min(scroll, last)) - scroll));
    }

    static int bounded(final long value) {
        return (int) Math.max(-Integer.MAX_VALUE, Math.min(Integer.MAX_VALUE, value));
    }

    static float validateCornerRadius(final float radiusPx) {
        if (!Float.isFinite(radiusPx) || radiusPx < 0f) {
            throw new IllegalArgumentException(
                    "Card corner radius must be finite and nonnegative: " + radiusPx);
        }
        return radiusPx == 0f ? 0f : radiusPx;
    }

    static float validateMaskParallaxFactor(final float factor) {
        if (!Float.isFinite(factor) || factor < 0f || factor > 1f) {
            throw new IllegalArgumentException(
                    "Item mask parallax factor must be finite and in [0, 1]: " + factor);
        }
        return factor == 0f ? 0f : factor;
    }

    static int leadingEdgeRemainingPx(
            final CarouselEngine g, final long scroll, final int adapterScrollDirection) {
        final int step = g.step();
        if (step <= 0) return 0;
        final long rem = CarouselGeometry.floorModLong(scroll, step);
        return adapterScrollDirection >= 0 ? (int) (rem == 0L ? 0L : step - rem) : (int) rem;
    }

    static boolean resolvePixelRange(
            final CarouselEngine g,
            final int count,
            final int main,
            final long scroll,
            final long startDeltaPx,
            final long endDeltaPx,
            final int[] outFirstLast) {
        final int step = g.step();
        if (count <= 0 || main <= 0 || endDeltaPx < startDeltaPx || step <= 0) {
            outFirstLast[0] = INVALID_POSITION;
            outFirstLast[1] = INVALID_POSITION;
            return false;
        }
        final long totalExtent = (long) count * step;
        if (g.isCircular()) {
            final long baseScroll = CarouselGeometry.floorModLong(scroll, totalExtent);
            final long qStart =
                    startDeltaPx > Long.MAX_VALUE - baseScroll
                            ? Long.MAX_VALUE
                            : baseScroll + startDeltaPx;
            final long qEnd =
                    endDeltaPx > Long.MAX_VALUE - baseScroll
                            ? Long.MAX_VALUE
                            : baseScroll + endDeltaPx;
            final long effectiveEnd = Math.max(qStart, qEnd - 1L);
            final long rawFirst = CarouselGeometry.floorDivLong(qStart, step);
            final long rawLast = CarouselGeometry.floorDivLong(effectiveEnd, step);
            final long span = Math.max(0L, rawLast - rawFirst);
            final int first = (int) CarouselGeometry.floorModLong(rawFirst, count);
            final int last =
                    (int) Math.min((long) count - 1L, first + Math.min((long) count - 1L, span));
            outFirstLast[0] = first;
            outFirstLast[1] = last;
            return true;
        }
        final long rawSpan = endDeltaPx - startDeltaPx;
        final long span = rawSpan < 0L ? totalExtent : Math.max(1L, rawSpan);
        long qStart =
                startDeltaPx > Long.MAX_VALUE - scroll ? Long.MAX_VALUE : scroll + startDeltaPx;
        long qEnd = endDeltaPx > Long.MAX_VALUE - scroll ? Long.MAX_VALUE : scroll + endDeltaPx;
        if (qEnd <= 0L) {
            qStart = 0L;
            qEnd = span;
        } else if (qStart < 0L) {
            qStart = 0L;
        }
        if (qStart >= totalExtent) {
            qEnd = totalExtent;
            qStart = span >= totalExtent ? 0L : totalExtent - span;
        }
        final long effectiveEnd = Math.max(qStart, qEnd - 1L);
        final int first =
                (int)
                        Math.max(
                                0L,
                                Math.min(
                                        (long) count - 1L,
                                        CarouselGeometry.floorDivLong(qStart, step)));
        final int last =
                (int)
                        Math.max(
                                first,
                                Math.min(
                                        (long) count - 1L,
                                        CarouselGeometry.floorDivLong(effectiveEnd, step)));
        outFirstLast[0] = first;
        outFirstLast[1] = last;
        return true;
    }

    static int computePlacedSceneStart(
            final CarouselEngine g,
            final int startPadding,
            final long scroll,
            final int position,
            final long virtualSlot) {
        final int step = g.step();
        if (g.isCircular() && step > 0) {
            if (virtualSlot != Long.MIN_VALUE) {
                return bounded(startPadding + virtualSlot * step - scroll);
            }
            final long baseScroll =
                    CarouselGeometry.cycleLength(g) > 0L
                            ? CarouselGeometry.floorModLong(scroll, CarouselGeometry.cycleLength(g))
                            : scroll;
            return bounded(startPadding + (long) position * step - baseScroll);
        }
        return bounded(startPadding + (long) position * step - scroll);
    }

    private static long lowerFocalScroll(final CarouselEngine g, final long ref, final int step) {
        if (g.isCircular()) {
            return CarouselGeometry.floorDivLong(ref, step) * step;
        }
        return g.focalScroll((int) Math.min(g.maxFocalIndex(), ref / step));
    }

    private static long upperFocalScroll(
            final CarouselEngine g, final long ref, final int step, final long lowerScroll) {
        if (g.isCircular()) {
            return lowerScroll + step;
        }
        final int maxFocalIndex = g.maxFocalIndex();
        return g.focalScroll(
                Math.min(maxFocalIndex, (int) Math.min(maxFocalIndex, ref / step) + 1));
    }

    static int computeMagneticSnapAdjustment(
            final CarouselEngine g,
            final int count,
            final int main,
            final long scroll,
            final int displacement,
            final float velocityPxPerSec,
            final int maxFlingItems,
            @Nullable final MagneticSnapPolicy policy) {
        final int step = g.step();
        if (main <= 0 || count <= 0 || step <= 0 || g.maxScroll() <= 0L) return 0;
        final long projectedScroll = g.clamp(scroll - (long) displacement);
        final long lowerScroll = lowerFocalScroll(g, projectedScroll, step);
        final long upperScroll = upperFocalScroll(g, projectedScroll, step, lowerScroll);
        final int lowerTarget = bounded(scroll - lowerScroll);
        final int upperTarget = bounded(scroll - upperScroll);
        final int chosen =
                policy != null
                        ? policy.selectCandidateTarget(
                                displacement, lowerTarget, upperTarget, velocityPxPerSec)
                        : MagneticSnapPolicy.preferCandidate(
                                displacement, lowerTarget, upperTarget, velocityPxPerSec);
        final long rawTargetScroll =
                chosen == lowerTarget
                        ? lowerScroll
                        : (chosen == upperTarget ? upperScroll : g.clamp(scroll - (long) chosen));
        final long clampedScroll =
                clampTargetScrollToMaxFlingItems(g, scroll, rawTargetScroll, maxFlingItems);
        return bounded((scroll - clampedScroll) - (long) displacement);
    }

    static boolean readIndicatorPageState(
            final CarouselEngine g,
            final int count,
            final long scroll,
            final int[] outCountAndPage,
            final float[] outOffsetFraction) {
        outCountAndPage[0] = count;
        if (count <= 0) {
            outCountAndPage[1] = 0;
            outOffsetFraction[0] = 0f;
            return true;
        }
        final int st = g.step();
        if (count == 1 || st <= 0) {
            outCountAndPage[1] = 0;
            outOffsetFraction[0] = 0f;
            return true;
        }
        if (g.isCircular()) {
            final long cycle = CarouselGeometry.cycleLength(g);
            final long mod = CarouselGeometry.floorModLong(scroll, cycle);
            final int page = (int) Math.min(count - 1L, mod / st);
            final float frac = (float) (mod - (long) page * st) / (float) st;
            outCountAndPage[1] = page;
            outOffsetFraction[0] = Math.max(0f, Math.min(1f, frac));
            return true;
        }
        final long max = g.maxScroll();
        if (max <= 0L) {
            outCountAndPage[1] = 0;
            outOffsetFraction[0] = 0f;
            return true;
        }
        final long bounded = g.clamp(scroll);
        final int maxIdx = g.maxFocalIndex();
        if (bounded >= max) {
            outCountAndPage[1] = maxIdx;
            outOffsetFraction[0] = 0f;
            return true;
        }
        final int page = (int) Math.min(maxIdx, bounded / st);
        final long lowerScroll = g.focalScroll(page);
        final long upperScroll = g.focalScroll(Math.min(maxIdx, page + 1));
        final long span = upperScroll - lowerScroll;
        final float frac =
                span <= 0L
                        ? 0f
                        : Math.max(
                                0f, Math.min(1f, (float) (bounded - lowerScroll) / (float) span));
        outCountAndPage[1] = page;
        outOffsetFraction[0] = frac;
        return true;
    }

    static double computeScrollBarRange(final CarouselEngine g, final int main) {
        if (g.isCircular()) {
            final long cycle = CarouselGeometry.cycleLength(g);
            return cycle <= 0L ? 0.0 : (double) cycle + (double) main;
        }
        return (double) g.maxScroll() + (double) main;
    }

    private static double scrollBarScale(final double range) {
        return range > Integer.MAX_VALUE ? (double) Integer.MAX_VALUE / range : 1.0;
    }

    static float computeScrollBarOffset(
            final CarouselEngine g, final int main, final long scroll, final boolean isRtl) {
        final double range = computeScrollBarRange(g, main);
        if (range <= 0.0) return 0f;
        final long logical;
        if (g.isCircular()) {
            final long cycle = CarouselGeometry.cycleLength(g);
            final long mod = CarouselGeometry.floorModLong(scroll, cycle);
            logical = isRtl ? cycle - mod : mod;
        } else {
            final long maxScroll = g.maxScroll();
            final long clamped = g.clamp(scroll);
            logical = isRtl ? maxScroll - clamped : clamped;
        }
        return (float) ((double) logical * scrollBarScale(range));
    }

    static float computeScrollBarExtent(final CarouselEngine g, final int main) {
        final double range = computeScrollBarRange(g, main);
        return range <= 0.0 ? 0f : (float) ((double) main * scrollBarScale(range));
    }

    static long clampTargetScrollToMaxFlingItems(
            final CarouselEngine g,
            final long scroll,
            final long targetScroll,
            final int maxFlingItems) {
        final int step = g.step();
        if (maxFlingItems <= 0 || step <= 0 || g.maxScroll() <= 0L) return targetScroll;
        if (g.isCircular()) {
            final long anchorSlot = CarouselGeometry.floorDivLong(scroll + step / 2L, step);
            final long targetSlot = CarouselGeometry.floorDivLong(targetScroll + step / 2L, step);
            final long clampedSlot =
                    Math.max(
                            anchorSlot - maxFlingItems,
                            Math.min(anchorSlot + maxFlingItems, targetSlot));
            return clampedSlot * step;
        }
        final int anchorIndex = g.focalPosition(scroll);
        final int targetIndex = g.focalPosition(targetScroll);
        final int clampedIndex =
                Math.max(
                        Math.max(0, anchorIndex - maxFlingItems),
                        Math.min(
                                Math.min(g.maxFocalIndex(), anchorIndex + maxFlingItems),
                                targetIndex));
        return g.focalScroll(clampedIndex);
    }

    static long nearestReachableFocalScroll(
            final CarouselEngine geometry,
            final long projectedScroll,
            final float logicalScrollVelocity) {
        final int step = geometry.step();
        final long maxScroll = geometry.maxScroll();
        if (step <= 0 || maxScroll <= 0L) return 0L;
        final long reference =
                geometry.isCircular() ? projectedScroll : geometry.clamp(projectedScroll);
        final long lowerScroll = lowerFocalScroll(geometry, reference, step);
        final long upperScroll = upperFocalScroll(geometry, reference, step, lowerScroll);
        final long distLower = reference - lowerScroll;
        final long distUpper = upperScroll - reference;
        if (distLower < distUpper) return lowerScroll;
        if (distUpper < distLower) return upperScroll;
        return logicalScrollVelocity > 0f ? upperScroll : lowerScroll;
    }

    static int nearestFocalAdjustment(
            final CarouselEngine g,
            final int count,
            final long scroll,
            final int displacement,
            final float velocityPxPerSec,
            final int maxFlingItems) {
        final int step = g.step();
        if (step <= 0 || g.maxScroll() <= 0L || count <= 0) return 0;
        final long projectedScroll = g.clamp(scroll - (long) displacement);
        final long targetScroll =
                clampTargetScrollToMaxFlingItems(
                        g,
                        scroll,
                        nearestReachableFocalScroll(g, projectedScroll, -velocityPxPerSec),
                        maxFlingItems);
        return bounded((scroll - targetScroll) - displacement);
    }

    static int computeScrollToPositionDistance(
            final CarouselEngine g, final int count, final long scroll, final int position) {
        final int step = g.step();
        if (count <= 0 || step <= 0) return 0;
        return g.isCircular()
                ? computeCircularFocusDelta(g, count, scroll, position, true)
                : bounded(-(g.focalScroll(position) - scroll));
    }

    static int computeCircularFocusDelta(
            final CarouselEngine g,
            final int count,
            final long scroll,
            final int target,
            final boolean forwardDir) {
        final long cycle = CarouselGeometry.cycleLength(g);
        final long targetMod = (long) CarouselGeometry.floorModInt(target, count) * g.step();
        final long currentMod = CarouselGeometry.floorModLong(scroll, cycle);
        final long forward = CarouselGeometry.floorModLong(targetMod - currentMod, cycle);
        final long backward = forward - cycle;
        final long delta;
        if (forward < -backward) delta = forward;
        else if (-backward < forward) delta = backward;
        else delta = forwardDir ? forward : backward;
        return bounded(-delta);
    }
}
