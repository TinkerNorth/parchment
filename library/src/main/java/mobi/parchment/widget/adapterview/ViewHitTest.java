// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.Matrix;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Single-pass {@code O(N)} child hit-test utility shared by {@link CollectionMotionHitTestRouter},
 * {@link CardDeckTouchController}, {@link ItemGestures}, and {@link DragRangeSelectController}.
 *
 * <p>Acquires the host's Z-sorted hit-test order exactly once per query (eliminating per-child
 * {@code O(N²)} re-sorting during move events) and skips motion-culled and parked-dismissed
 * children consistently.
 */
final class ViewHitTest {
    private ViewHitTest() {}

    static boolean isPointInTransformedChild(
            @NonNull final View host,
            @NonNull final View child,
            final float x,
            final float y,
            @NonNull final Matrix inverseScratch,
            @NonNull final float[] pointScratch) {
        final int width = child.getWidth();
        final int height = child.getHeight();
        if (width <= 0 || height <= 0) {
            return false;
        }
        final float localX = x + host.getScrollX() - child.getLeft();
        final float localY = y + host.getScrollY() - child.getTop();
        final Matrix matrix = child.getMatrix();
        final float mappedX;
        final float mappedY;
        if (matrix == null) {
            mappedX = localX - child.getTranslationX();
            mappedY = localY - child.getTranslationY();
        } else if (matrix.isIdentity()) {
            mappedX = localX;
            mappedY = localY;
        } else {
            if (!matrix.invert(inverseScratch)) {
                return false;
            }
            pointScratch[0] = localX;
            pointScratch[1] = localY;
            inverseScratch.mapPoints(pointScratch);
            mappedX = pointScratch[0];
            mappedY = pointScratch[1];
        }
        return mappedX >= 0f && mappedX < width && mappedY >= 0f && mappedY < height;
    }

    @Nullable
    static View findTopTransformedChild(
            @NonNull final AbstractAdapterView<?, ?> host,
            final float x,
            final float y,
            @Nullable final View exclude,
            final boolean ignorePinned,
            @NonNull final Matrix inverseScratch,
            @NonNull final float[] pointScratch) {
        final int childCount = host.getChildCount();
        if (childCount <= 0) {
            return null;
        }
        final LayoutManager<?> layout = ignorePinned ? host.sceneLayout() : null;
        final View pinned = layout != null ? layout.getPinnedHeading() : null;
        final int[] order = host.acquireHitTestOrder(childCount);
        try {
            final int effectiveCount = Math.min(childCount, order.length);
            for (int i = effectiveCount - 1; i >= 0; i--) {
                final View child = host.childAtOrderedIndex(effectiveCount, order[i]);
                if (child == null
                        || child == exclude
                        || child == pinned
                        || child.getVisibility() != View.VISIBLE
                        || host.isChildVisuallyHidden(child)) {
                    continue;
                }
                if (isPointInTransformedChild(host, child, x, y, inverseScratch, pointScratch)) {
                    return child;
                }
            }
        } finally {
            host.releaseHitTestOrder(order);
        }
        return null;
    }

    @Nullable
    static View findTopBoundsHitChild(
            @NonNull final AbstractAdapterView<?, ?> host,
            @NonNull final ItemGestureBounds bounds,
            final float x,
            final float y,
            @Nullable final View exclude) {
        final int childCount = host.getChildCount();
        if (childCount <= 0) {
            return null;
        }
        final int[] order = host.acquireHitTestOrder(childCount);
        try {
            final int effectiveCount = Math.min(childCount, order.length);
            for (int i = effectiveCount - 1; i >= 0; i--) {
                final View child = host.childAtOrderedIndex(effectiveCount, order[i]);
                if (child == null
                        || child == exclude
                        || child.getVisibility() != View.VISIBLE
                        || host.isChildVisuallyHidden(child)) {
                    continue;
                }
                if (bounds.contains(child, child, x, y)) {
                    return child;
                }
            }
        } finally {
            host.releaseHitTestOrder(order);
        }
        return null;
    }
}
