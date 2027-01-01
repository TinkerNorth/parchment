// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package android.content.res;

import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;

public final class TypedArray {
    public int textAppearanceResId;
    public Typeface fontTypeface;
    public String fontFamilyName;

    public int getDimensionPixelSize(int index, int defValue) {
        return defValue;
    }

    public int getResourceId(int index, int defValue) {
        if (index == 0 && textAppearanceResId != 0) {
            return textAppearanceResId;
        }
        return defValue;
    }

    public int getInt(int index, int defValue) {
        return defValue;
    }

    public int getColor(int index, int defValue) {
        return defValue;
    }

    public String getString(int index) {
        if (index == 12 && fontFamilyName != null) {
            return fontFamilyName;
        }
        return null;
    }

    public Typeface getFont(int index) {
        if (index == 12) {
            return fontTypeface;
        }
        return null;
    }

    public ColorStateList getColorStateList(int index) {
        return null;
    }

    public Drawable getDrawable(int index) {
        return null;
    }

    public boolean getValue(int index, TypedValue outValue) {
        if (index == 0 && textAppearanceResId != 0) {
            outValue.type = 1;
            outValue.resourceId = textAppearanceResId;
            outValue.data = textAppearanceResId;
            return true;
        }
        return false;
    }

    public boolean hasValue(int index) {
        if (index == 12) {
            return fontTypeface != null || fontFamilyName != null;
        }
        return false;
    }

    public boolean getBoolean(int index, boolean defValue) {
        return defValue;
    }

    public float getFloat(int index, float defValue) {
        return defValue;
    }

    public void recycle() {}
}
