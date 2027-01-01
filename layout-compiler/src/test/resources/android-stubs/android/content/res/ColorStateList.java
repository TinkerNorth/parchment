// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package android.content.res;

public final class ColorStateList {
    public ColorStateList(int[][] states, int[] colors) {}

    public static ColorStateList valueOf(int color) {
        return new ColorStateList(new int[0][], new int[0]);
    }
}
