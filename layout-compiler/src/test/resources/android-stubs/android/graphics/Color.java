// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package android.graphics;

public final class Color {
    public static final int MAGENTA = 0xFFFF00FF;

    public static int alpha(int color) {
        return color >>> 24;
    }
}
