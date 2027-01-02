// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package android.util;

public final class TypedValue {
    public static final int COMPLEX_UNIT_PX = 0;
    public static final int COMPLEX_UNIT_DIP = 1;
    public static final int COMPLEX_UNIT_SP = 2;
    public static final int TYPE_NULL = 0x00;
    public static final int TYPE_STRING = 0x03;
    public static final int TYPE_DIMENSION = 0x05;
    public static final int TYPE_FIRST_COLOR_INT = 0x1c;
    public static final int TYPE_LAST_COLOR_INT = 0x1f;
    public int type;
    public int data;
    public int resourceId;
    public CharSequence string;

    public static float applyDimension(int unit, float value, DisplayMetrics metrics) {
        return value;
    }

    public static float complexToDimension(int data, DisplayMetrics metrics) {
        return data;
    }

    public static int complexToDimensionPixelSize(int data, DisplayMetrics metrics) {
        return data;
    }
}
