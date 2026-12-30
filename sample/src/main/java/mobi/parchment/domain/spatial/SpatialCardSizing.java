// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.domain.spatial;

public final class SpatialCardSizing {
    private final float mDensity;
    private final int mOverscan;
    private final boolean mTvMode;

    public SpatialCardSizing(final float density, final boolean tvMode, final int overscan) {
        mDensity = density;
        mTvMode = tvMode;
        mOverscan = overscan;
    }

    private static final int SHELF_CARD_WIDTH_DP = 220;
    private static final int ACCORDION_CARD_WIDTH_DP = 200;
    private static final int CARD_HEIGHT_DP = 280;
    private static final int DECK_CARD_HEIGHT_DP = 264;
    private static final int DECK_MIN_CARD_HEIGHT_DP = 160;
    private static final int DECK_CLEARANCE_DP = 64;
    private static final int DECK_MAX_WIDE_CARD_WIDTH_DP = 420;
    private static final int DECK_MIN_WIDE_CARD_WIDTH_DP = 240;
    private static final float DECK_WIDE_ASPECT_RATIO = 1.45f;
    private static final int PAGER_MAX_WIDE_CARD_WIDTH_DP = 460;
    private static final int PAGER_MIN_WIDE_CARD_WIDTH_DP = 260;
    private static final float PAGER_WIDE_ASPECT_RATIO = 1.55f;
    private static final int PAGER_MIN_HORIZONTAL_PAD_DP = 24;

    public int computeCardWidthPx(
            final SpatialMode mode, final int stageWidthPx, final int stageHeightPx) {
        final boolean wide = mTvMode || stageWidthPx > stageHeightPx;
        if (mode == SpatialMode.CARD_DECK) {
            if (!wide) {
                return 0;
            }
            final int cardHeight = computeCardHeightPx(mode, stageHeightPx);
            final int horizontalMargin = mTvMode ? mOverscan : dpPx(PAGER_MIN_HORIZONTAL_PAD_DP);
            final int available = Math.max(1, stageWidthPx - (2 * horizontalMargin));
            final int proportional =
                    Math.max(
                            dpPx(DECK_MIN_WIDE_CARD_WIDTH_DP),
                            Math.round(cardHeight * DECK_WIDE_ASPECT_RATIO));
            final int capped = Math.min(dpPx(DECK_MAX_WIDE_CARD_WIDTH_DP), proportional);
            return Math.max(1, Math.min(available, capped));
        }
        if (mode == SpatialMode.CARD_CUBE || mode == SpatialMode.BOOK_FLIP) {
            final int horizontalPad = Math.max(dpPx(PAGER_MIN_HORIZONTAL_PAD_DP), stageWidthPx / 6);
            final int base = Math.max(1, stageWidthPx - (2 * horizontalPad));
            if (!wide) {
                return base;
            }
            final int cardHeight = computeCardHeightPx(mode, stageHeightPx);
            final int proportional =
                    Math.max(
                            dpPx(PAGER_MIN_WIDE_CARD_WIDTH_DP),
                            Math.round(cardHeight * PAGER_WIDE_ASPECT_RATIO));
            final int capped = Math.min(dpPx(PAGER_MAX_WIDE_CARD_WIDTH_DP), proportional);
            return Math.max(1, Math.min(base, capped));
        }
        final int desiredDp =
                mode == SpatialMode.ACCORDION_FOLD ? ACCORDION_CARD_WIDTH_DP : SHELF_CARD_WIDTH_DP;
        return Math.max(1, Math.min(dpPx(desiredDp), stageWidthPx));
    }

    public int computeCardHeightPx(final SpatialMode mode, final int stageHeightPx) {
        if (mode == SpatialMode.CARD_DECK) {
            final int maxDeckHeight =
                    Math.max(
                            dpPx(DECK_MIN_CARD_HEIGHT_DP), stageHeightPx - dpPx(DECK_CLEARANCE_DP));
            final int preferred = Math.min(dpPx(DECK_CARD_HEIGHT_DP), maxDeckHeight);
            return Math.max(1, Math.min(stageHeightPx, preferred));
        }
        return Math.max(1, Math.min(dpPx(CARD_HEIGHT_DP), stageHeightPx));
    }

    public int dpPx(final int dp) {
        return Math.max(1, Math.round(dp * mDensity));
    }
}
