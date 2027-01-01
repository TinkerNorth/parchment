// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package android.widget;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.View;

public class TextView extends View {
    private CharSequence mText;
    private CharSequence mHint;
    private TextUtils.TruncateAt mEllipsize;
    private Typeface mTypeface;

    public TextView(Context c) {
        super(c);
    }

    public TextView(Context c, AttributeSet a) {
        super(c, a);
    }

    public TextView(Context c, AttributeSet a, int d, int s) {
        super(c, a, d, s);
        if (c != null && s != 0) {
            Typeface font = c.resolveStyleFont(s);
            if (font != null) {
                mTypeface = font;
            } else {
                String family = c.resolveStyleFontFamily(s);
                if (family != null) {
                    mTypeface = Typeface.create(family, Typeface.NORMAL);
                }
            }
        }
    }

    public void setGravity(int g) {}

    public void setText(int resId) {}

    public void setText(CharSequence text) {
        mText = text;
    }

    public CharSequence getText() {
        return mText;
    }

    public void setHint(int resId) {}

    public void setHint(CharSequence hint) {
        mHint = hint;
    }

    public CharSequence getHint() {
        return mHint;
    }

    public void setTextAppearance(int resId) {
        mTypeface = Typeface.SANS_SERIF;
    }

    public void setTextColor(int color) {}

    public void setTextColor(ColorStateList colors) {}

    public void setHighlightColor(int color) {}

    public void setHintTextColor(ColorStateList colors) {}

    public void setLinkTextColor(ColorStateList colors) {}

    public void setShadowLayer(float radius, float dx, float dy, int color) {}

    public int getShadowColor() {
        return 0;
    }

    public float getShadowRadius() {
        return 0f;
    }

    public float getShadowDx() {
        return 0f;
    }

    public float getShadowDy() {
        return 0f;
    }

    public void setTextSize(int unit, float size) {}

    public void setMaxLines(int maxLines) {}

    public void setMinLines(int minLines) {}

    public void setLines(int lines) {}

    public void setSingleLine(boolean singleLine) {}

    public void setEllipsize(TextUtils.TruncateAt where) {
        mEllipsize = where;
    }

    public TextUtils.TruncateAt getEllipsize() {
        return mEllipsize;
    }

    public void setAllCaps(boolean allCaps) {}

    public void setIncludeFontPadding(boolean include) {}

    public void setTypeface(Typeface tf) {
        mTypeface = tf;
    }

    public void setTypeface(Typeface tf, int style) {
        mTypeface = style > 0 ? Typeface.create(tf, style) : tf;
    }

    public Typeface getTypeface() {
        return mTypeface;
    }

    public void setBreakStrategy(int breakStrategy) {}

    public void setHyphenationFrequency(int hyphenationFrequency) {}

    public void setElegantTextHeight(boolean elegant) {}

    public void setLetterSpacing(float spacing) {}

    public void setFontFeatureSettings(String settings) {}

    public void setLineSpacing(float add, float mult) {}

    public float getLineSpacingExtra() {
        return 0f;
    }

    public float getLineSpacingMultiplier() {
        return 1f;
    }

    public void setMinWidth(int minWidth) {}

    public void setMinHeight(int minHeight) {}

    public void setMaxWidth(int maxWidth) {}

    public void setMaxHeight(int maxHeight) {}

    public void setEms(int ems) {}

    public void setMinEms(int minEms) {}

    public void setMaxEms(int maxEms) {}

    public void setInputType(int type) {}

    public void setImeOptions(int imeOptions) {}

    public void setSelectAllOnFocus(boolean selectAll) {}

    public Drawable[] getCompoundDrawables() {
        return new Drawable[4];
    }

    public Drawable[] getCompoundDrawablesRelative() {
        return new Drawable[4];
    }

    public void setCompoundDrawablesWithIntrinsicBounds(
            Drawable l, Drawable t, Drawable r, Drawable b) {}

    public void setCompoundDrawablesRelativeWithIntrinsicBounds(
            Drawable s, Drawable t, Drawable e, Drawable b) {}

    public void setCompoundDrawablePadding(int pad) {}
}
