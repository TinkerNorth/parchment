// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package android.content;

import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import java.util.HashMap;
import java.util.Map;

public class Context {
    public final Resources resources = new Resources();
    public final Resources.Theme theme = new Resources.Theme();
    private final Map<Integer, Typeface> styleFonts = new HashMap<>();
    private final Map<Integer, String> styleFontFamilies = new HashMap<>();

    public void registerStyleFont(int styleResId, Typeface tf) {
        styleFonts.put(styleResId, tf);
    }

    public void registerStyleFontFamily(int styleResId, String family) {
        styleFontFamilies.put(styleResId, family);
    }

    public Typeface resolveStyleFont(int styleResId) {
        return styleFonts.get(styleResId);
    }

    public String resolveStyleFontFamily(int styleResId) {
        return styleFontFamilies.get(styleResId);
    }

    public Resources getResources() {
        return resources;
    }

    public Resources.Theme getTheme() {
        return theme;
    }

    public CharSequence getText(int resId) {
        return "";
    }

    public String getString(int resId) {
        return "";
    }

    public Drawable getDrawable(int resId) {
        return new Drawable();
    }

    public ColorStateList getColorStateList(int id) {
        return new ColorStateList(new int[0][], new int[0]);
    }

    public TypedArray obtainStyledAttributes(int resid, int[] attrs) {
        TypedArray ta = new TypedArray();
        ta.fontTypeface = styleFonts.get(resid);
        ta.fontFamilyName = styleFontFamilies.get(resid);
        return ta;
    }

    public TypedArray obtainStyledAttributes(AttributeSet set, int[] attrs) {
        return new TypedArray();
    }

    public TypedArray obtainStyledAttributes(
            AttributeSet set, int[] attrs, int defStyleAttr, int defStyleRes) {
        return theme.obtainStyledAttributes(set, attrs, defStyleAttr, defStyleRes);
    }
}
