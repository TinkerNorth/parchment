// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.domain.atlas;

public final class AtlasFramingMath {
    public static final int MAX_CARD_DIMENSION_PX = 1280;
    public static final int MAX_BACKDROP_WIDTH_PX = 1920;
    public static final int MAX_BACKDROP_HEIGHT_PX = 1080;

    private AtlasFramingMath() {}

    public static int decodeSample(
            final int sourceWidth,
            final int sourceHeight,
            final float zoom,
            final int width,
            final int height,
            final boolean backdrop) {
        final int maxWidth = backdrop ? MAX_BACKDROP_WIDTH_PX : MAX_CARD_DIMENSION_PX;
        final int maxHeight = backdrop ? MAX_BACKDROP_HEIGHT_PX : MAX_CARD_DIMENSION_PX;
        final int boundedWidth = Math.max(1, Math.min(width, maxWidth));
        final int boundedHeight = Math.max(1, Math.min(height, maxHeight));
        final int fit =
                Math.min(
                        sourceWidth / (int) Math.ceil(boundedWidth * zoom),
                        sourceHeight / (int) Math.ceil(boundedHeight * zoom));
        return Math.max(1, Integer.highestOneBit(fit));
    }

    public static int[] cappedOverrideDimensions(
            final boolean isTv,
            final int sourceWidth,
            final int sourceHeight,
            final int sample,
            final boolean backdrop) {
        int targetWidth = Math.max(1, sourceWidth / sample);
        int targetHeight = Math.max(1, sourceHeight / sample);
        if (backdrop || isTv) {
            final int maxWidth = backdrop ? MAX_BACKDROP_WIDTH_PX : MAX_CARD_DIMENSION_PX;
            final int maxHeight = backdrop ? MAX_BACKDROP_HEIGHT_PX : MAX_CARD_DIMENSION_PX;
            if (targetWidth > maxWidth || targetHeight > maxHeight) {
                final float scale =
                        Math.min((float) maxWidth / targetWidth, (float) maxHeight / targetHeight);
                targetWidth = Math.max(1, Math.round(targetWidth * scale));
                targetHeight = Math.max(1, Math.round(targetHeight * scale));
            }
        }
        return new int[] {targetWidth, targetHeight};
    }
}
