// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.snapposition;

import java.util.Objects;
import mobi.parchment.widget.adapterview.SnapPosition;

/** Selects a {@link SnapPositionInterface} for a {@link SnapPosition} mode and edge policy. */
public final class SnapPositionSelector {

    private SnapPositionSelector() {}

    /**
     * Returns the snap strategy for the requested alignment and finite-edge policy.
     *
     * @param <Cell> layout cell type managed by the host
     * @param snapPosition requested alignment mode
     * @param scrollWithinContent {@code true} to clamp snap targets within finite content edges
     * @return configured snap strategy
     */
    public static <Cell> SnapPositionInterface<Cell> getSnapPositionInterface(
            final SnapPosition snapPosition, final boolean scrollWithinContent) {
        if (needsTheContentBound(snapPosition, scrollWithinContent)) {
            return getScrollWithinContentSnapPosition(snapPosition);
        }
        return getUnboundedSnapPosition(snapPosition);
    }

    private static <Cell> SnapPositionInterface<Cell> getScrollWithinContentSnapPosition(
            final SnapPosition snapPosition) {
        final SnapPositionInterface<Cell> snapPositionInterface =
                getUnboundedSnapPosition(snapPosition);
        return new ScrollWithinContentSnapPosition<Cell>(snapPositionInterface);
    }

    private static boolean needsTheContentBound(
            final SnapPosition snapPosition, final boolean scrollWithinContent) {
        final boolean alreadyBoundsTheContent = snapPosition == SnapPosition.onScreen;
        return scrollWithinContent && !alreadyBoundsTheContent;
    }

    private static <Cell> SnapPositionInterface<Cell> getUnboundedSnapPosition(
            final SnapPosition snapPosition) {
        Objects.requireNonNull(snapPosition, "snapPosition");
        if (snapPosition == SnapPosition.center) return new CenterSnapPosition<Cell>();
        if (snapPosition == SnapPosition.end) return new EndSnapPosition<Cell>();
        if (snapPosition == SnapPosition.start) return new StartSnapPosition<Cell>();
        return new OnScreenSnapPosition<Cell>();
    }
}
