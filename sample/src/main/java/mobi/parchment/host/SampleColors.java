// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.host;

import android.content.res.Resources;
import android.util.TypedValue;
import androidx.annotation.ColorInt;
import androidx.annotation.ColorRes;

/** Resolves the sample's solid palette colors and aliases on API 21 and later. */
public final class SampleColors {
    private SampleColors() {}

    @ColorInt
    public static int resolve(final Resources resources, @ColorRes final int color) {
        final TypedValue value = new TypedValue();
        resources.getValue(color, value, true);
        return value.data;
    }
}
