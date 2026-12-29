// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.domain.spatial;

import java.util.Locale;

public enum SpatialMode {
    COVER_FLOW_3D,
    CYLINDRICAL_WHEEL,
    CARD_CUBE,
    BOOK_FLIP,
    ACCORDION_FOLD,
    HELIX_DEPTH,
    CARD_DECK;

    public static SpatialMode parse(final String raw) {
        if (raw == null) {
            return null;
        }
        final String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        try {
            return SpatialMode.valueOf(trimmed.toUpperCase(Locale.ROOT));
        } catch (final IllegalArgumentException ignored) {
            // Fall through to friendly alias matching.
        }
        final String normalized =
                trimmed.toLowerCase(Locale.ROOT).replace("_", "").replace("-", "").replace(" ", "");
        switch (normalized) {
            case "coverflow":
            case "coverflow3d":
                return SpatialMode.COVER_FLOW_3D;
            case "wheel":
            case "cylinder":
            case "cylindrical":
            case "cylindricalwheel":
                return SpatialMode.CYLINDRICAL_WHEEL;
            case "cube":
            case "cardcube":
            case "3dcube":
                return SpatialMode.CARD_CUBE;
            case "book":
            case "bookflip":
            case "flip":
                return SpatialMode.BOOK_FLIP;
            case "accordion":
            case "accordionfold":
            case "fold":
                return SpatialMode.ACCORDION_FOLD;
            case "helix":
            case "helixdepth":
            case "helixdepthwheel":
                return SpatialMode.HELIX_DEPTH;
            case "deck":
            case "carddeck":
            case "swipecarddeck":
            case "swipe":
                return SpatialMode.CARD_DECK;
            default:
                return null;
        }
    }
}
