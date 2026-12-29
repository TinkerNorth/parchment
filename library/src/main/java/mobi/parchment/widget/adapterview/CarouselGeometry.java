// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import androidx.annotation.Nullable;
import mobi.parchment.engine.CarouselEngine;

/** Views preset conversion and signed slot arithmetic for the shared carousel engine. */
final class CarouselGeometry {
    private CarouselGeometry() {}

    static CarouselEngine create(
            final int width,
            final int spacing,
            final int preferred,
            final int preview,
            @Nullable final MaskedCarouselView.Preset preset,
            final int count,
            final boolean circular) {
        return CarouselEngine.createUnboundedCircular(
                width, spacing, preferred, preview, enginePreset(preset), count, circular);
    }

    private static CarouselEngine.Preset enginePreset(
            @Nullable final MaskedCarouselView.Preset preset) {
        if (preset == MaskedCarouselView.Preset.MULTI_BROWSE) {
            return CarouselEngine.Preset.MULTI_BROWSE;
        }
        if (preset == MaskedCarouselView.Preset.CENTERED_HERO) {
            return CarouselEngine.Preset.CENTERED_HERO;
        }
        if (preset == MaskedCarouselView.Preset.UNCONTAINED) {
            return CarouselEngine.Preset.UNCONTAINED;
        }
        if (preset == MaskedCarouselView.Preset.FULL_SCREEN) {
            return CarouselEngine.Preset.FULL_SCREEN;
        }
        return CarouselEngine.Preset.HERO;
    }

    /** The Views cycle includes the final step even when the layout is finite. */
    static long cycleLength(final CarouselEngine geometry) {
        return (long) geometry.itemCount() * geometry.step();
    }

    static long floorDivLong(final long x, final long y) {
        long r = x / y;
        if ((x ^ y) < 0L && (r * y != x)) {
            r--;
        }
        return r;
    }

    static long floorModLong(final long x, final long y) {
        final long r = x % y;
        return r < 0L ? r + y : r;
    }

    static int floorModInt(final int x, final int y) {
        final int r = x % y;
        return r < 0 ? r + y : r;
    }

    static int floorModLongToInt(final long x, final int y) {
        final long r = x % y;
        return (int) (r < 0L ? r + y : r);
    }
}
