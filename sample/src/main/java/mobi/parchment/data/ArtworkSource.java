// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.data;

import android.content.Context;
import mobi.parchment.sample.BuildConfig;

public final class ArtworkSource {
    private ArtworkSource() {}

    public static boolean isHosted() {
        return BuildConfig.USB_ARTWORK;
    }

    public static Object model(final Context context, final int artwork) {
        if (!isHosted()) return artwork;
        return "http://127.0.0.1:8734/"
                + context.getResources().getResourceEntryName(artwork)
                + ".webp";
    }
}
