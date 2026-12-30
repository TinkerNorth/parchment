// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.domain.selection;

public final class HingeRectMath {
    private static final int MIN_CONTENT_WIDTH = 3;
    private static final int MAX_WIDTH_DIVISOR = 4;

    public final int mLeft;
    public final int mRight;

    private HingeRectMath(final int left, final int right) {
        mLeft = left;
        mRight = right;
    }

    public static HingeRectMath center(
            final int width, final int height, final int requestedWidth) {
        if (width < MIN_CONTENT_WIDTH || height <= 0) {
            return null;
        }
        final int limit = width / MAX_WIDTH_DIVISOR;
        final int hinge = Math.max(1, Math.min(limit, requestedWidth));
        final int left = (width - hinge) / 2;
        return new HingeRectMath(left, left + hinge);
    }
}
