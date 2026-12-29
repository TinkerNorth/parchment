// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import androidx.annotation.NonNull;

/**
 * Unified focal-item and page-state resolver shared across {@link CarouselIndicatorView}, {@link
 * CarouselAutoPlayController}, and {@link CardDeckTouchController}.
 */
final class FocalItemResolver {
    private FocalItemResolver() {}

    static boolean isCenteredHost(@NonNull final AbstractAdapterView<?, ?> host) {
        final LayoutManager<?> layout = host.sceneLayout();
        return layout != null
                && (layout.getEffectiveSnapPosition() == SnapPosition.center
                        || SnapAlignment.CENTER.equals(layout.sceneSnapAlignment())
                        || host.getItemMotionPolicy() instanceof SpatialMotionPolicy);
    }

    static int readAutoPlayStopCount(@NonNull final AbstractAdapterView<?, ?> host) {
        final int count = host.getCount();
        if (count <= 0) return 0;
        return host instanceof MaskedCarouselView
                ? Math.max(
                        0, Math.min(count, ((MaskedCarouselView<?>) host).getAutoPlayStopCount()))
                : count;
    }

    static int readFocalPosition(@NonNull final AbstractAdapterView<?, ?> host) {
        final int stopCount = readAutoPlayStopCount(host);
        if (stopCount <= 0) return 0;
        if (host instanceof MaskedCarouselView) {
            final int pos = ((MaskedCarouselView<?>) host).getCurrentFocalPosition();
            return pos < 0 ? 0 : Math.min(stopCount - 1, pos);
        }
        if (isCenteredHost(host) && host.getChildCount() > 0) {
            final LayoutManager<?> layout = host.sceneLayout();
            if (layout != null) {
                final ScrollDirectionManager direction = layout.getScrollDirectionManager();
                final float viewportCenter =
                        layout.getStartSizePadding() + layout.getSizeInsidePadding(host) * 0.5f;
                final View pinnedHeading = layout.getPinnedHeading();
                int bestPos = LayoutManager.INVALID_POSITION;
                float bestDist = Float.POSITIVE_INFINITY;
                for (int i = 0, n = host.getChildCount(); i < n; i++) {
                    final View child = host.getChildAt(i);
                    if (child == null
                            || child == pinnedHeading
                            || host.isChildVisuallyHidden(child)) {
                        continue;
                    }
                    final int pos = host.getPositionForView(child);
                    if (pos < 0) continue;
                    final float dist =
                            Math.abs(
                                    viewportCenter
                                            - (direction.getViewStart(child)
                                                            + direction.getViewEnd(child))
                                                    * 0.5f);
                    if (dist < bestDist) {
                        bestDist = dist;
                        bestPos = pos;
                    }
                }
                if (bestPos >= 0) return Math.min(stopCount - 1, bestPos);
            }
        }
        final int pos = host.getFirstVisiblePosition();
        return pos < 0 ? 0 : Math.min(stopCount - 1, pos);
    }

    static boolean readPageState(
            @NonNull final AbstractAdapterView<?, ?> host,
            @NonNull final int[] outCountAndPage,
            @NonNull final float[] outOffsetFraction) {
        final LayoutManager<?> layout = host.sceneLayout();
        if (host instanceof MaskedCarouselView) {
            final MaskedCarouselView<?> carousel = (MaskedCarouselView<?>) host;
            if (carousel.readIndicatorPageState(outCountAndPage, outOffsetFraction)) {
                return carousel.isCircularScroll();
            }
        }
        final boolean circular = layout != null && layout.isCircular();
        final int count = host.getCount();
        outCountAndPage[0] = count;
        outCountAndPage[1] = 0;
        outOffsetFraction[0] = 0f;
        if (count <= 0 || host.getChildCount() <= 0) return circular;
        final ScrollDirectionManager direction =
                layout != null ? layout.getScrollDirectionManager() : null;
        final boolean vertical = direction != null && direction.isVerticalScroll();
        final int spacing = layout != null ? Math.max(0, layout.getCellSpacing()) : 0;
        if (direction != null && isCenteredHost(host)) {
            final float viewportCenter =
                    layout.getStartSizePadding() + layout.getSizeInsidePadding(host) * 0.5f;
            final View pinnedHeading = layout.getPinnedHeading();
            View floorChild = null;
            int floorPos = LayoutManager.INVALID_POSITION;
            float floorDist = Float.POSITIVE_INFINITY;
            int leadingPos = LayoutManager.INVALID_POSITION;
            float leadingCenter = Float.POSITIVE_INFINITY;
            for (int i = 0, n = host.getChildCount(); i < n; i++) {
                final View child = host.getChildAt(i);
                if (child == null || child == pinnedHeading || host.isChildVisuallyHidden(child)) {
                    continue;
                }
                final int pos = host.getPositionForView(child);
                if (pos < 0) continue;
                final float childCenter =
                        (direction.getViewStart(child) + direction.getViewEnd(child)) * 0.5f;
                final float signedDist = viewportCenter - childCenter;
                if (signedDist >= -0.5f) {
                    final float clampedDist = Math.max(0f, signedDist);
                    if (clampedDist < floorDist) {
                        floorDist = clampedDist;
                        floorChild = child;
                        floorPos = pos;
                    }
                }
                if (childCenter < leadingCenter) {
                    leadingCenter = childCenter;
                    leadingPos = pos;
                }
            }
            if (floorChild != null) {
                final int step =
                        (vertical ? floorChild.getHeight() : floorChild.getWidth()) + spacing;
                outCountAndPage[1] = floorPos;
                final float raw = step > 0 ? floorDist / (float) step : 0f;
                outOffsetFraction[0] = !Float.isFinite(raw) || raw <= 0f ? 0f : Math.min(1f, raw);
                return circular;
            }
            if (leadingPos != LayoutManager.INVALID_POSITION) {
                outCountAndPage[1] = leadingPos;
                return circular;
            }
        }
        final int visibleFirstPos = host.getFirstVisiblePosition();
        final View boundFirst =
                layout != null && visibleFirstPos >= 0
                        ? layout.getViewForPosition(visibleFirstPos)
                        : null;
        final View first = boundFirst != null ? boundFirst : host.getChildAt(0);
        if (first == null) return circular;
        final int step = (vertical ? first.getHeight() : first.getWidth()) + spacing;
        final int paddingStart =
                layout != null
                        ? layout.getStartSizePadding()
                        : (vertical ? host.getPaddingTop() : host.getPaddingLeft());
        final int childStart =
                direction != null
                        ? direction.getViewStart(first)
                        : (vertical ? first.getTop() : first.getLeft());
        outCountAndPage[1] =
                visibleFirstPos >= 0
                        ? visibleFirstPos
                        : Math.max(0, host.getPositionForView(first));
        final float raw = step > 0 ? (float) (paddingStart - childStart) / (float) step : 0f;
        outOffsetFraction[0] = !Float.isFinite(raw) || raw <= 0f ? 0f : Math.min(1f, raw);
        return circular;
    }

    static int computeCenteredOffset(
            @NonNull final AbstractAdapterView<?, ?> host,
            final int position,
            final int fallbackCardExtent) {
        final LayoutManager<?> layout = host.sceneLayout();
        final boolean vertical = layout != null && layout.isVerticalScroll();
        final int hostExtent =
                vertical
                        ? Math.max(
                                0,
                                host.getHeight() - host.getPaddingTop() - host.getPaddingBottom())
                        : Math.max(
                                0,
                                host.getWidth() - host.getPaddingLeft() - host.getPaddingRight());
        if (hostExtent <= 0) return 0;
        final View target = layout != null ? layout.getViewForPosition(position) : null;
        int cardExtent = target != null ? (vertical ? target.getHeight() : target.getWidth()) : 0;
        if (cardExtent <= 0) {
            final View pinnedHeading = layout != null ? layout.getPinnedHeading() : null;
            for (int i = 0, n = host.getChildCount(); i < n; i++) {
                final View child = host.getChildAt(i);
                if (child == null || child == pinnedHeading) continue;
                final int extent = vertical ? child.getHeight() : child.getWidth();
                if (extent > 0) {
                    cardExtent = extent;
                    break;
                }
            }
        }
        if (cardExtent <= 0) cardExtent = fallbackCardExtent;
        return cardExtent <= 0 || cardExtent >= hostExtent ? 0 : (hostExtent - cardExtent) / 2;
    }
}
