// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package android.graphics;

public final class Typeface {
    public static final int NORMAL = 0;
    public static final int BOLD = 1;
    public static final int ITALIC = 2;
    public static final int BOLD_ITALIC = 3;
    public static final Typeface SANS_SERIF = new Typeface(NORMAL, "sans-serif");
    public static final Typeface SERIF = new Typeface(NORMAL, "serif");
    public static final Typeface MONOSPACE = new Typeface(NORMAL, "monospace");
    private final int mStyle;
    public final String familyName;

    public Typeface() {
        this(NORMAL, null);
    }

    public Typeface(int style) {
        this(style, null);
    }

    public Typeface(int style, String familyName) {
        this.mStyle = style;
        this.familyName = familyName;
    }

    public int getStyle() {
        return mStyle;
    }

    public static Typeface create(String familyName, int style) {
        return new Typeface(style, familyName);
    }

    public static Typeface create(Typeface family, int style) {
        if (family != null && family.mStyle == style) {
            return family;
        }
        return new Typeface(style, family != null ? family.familyName : null);
    }

    public static Typeface create(Typeface family, int weight, boolean italic) {
        int style = (weight >= 600 ? BOLD : NORMAL) | (italic ? ITALIC : NORMAL);
        return new Typeface(style, family != null ? family.familyName : null);
    }
}
