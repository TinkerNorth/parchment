// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package android.content.res;

import android.util.AttributeSet;
import android.util.DisplayMetrics;
import android.util.TypedValue;

public final class Resources {
    public static class NotFoundException extends RuntimeException {
        private static final long serialVersionUID = 1L;
    }

    public final Configuration configuration = new Configuration();

    public static final class Theme {
        public boolean resolveDefStyleAttrs;
        public int applyStyleCount;
        public int baseTextAppearanceResId;
        public int defStyleTextAppearanceResId;

        public boolean resolveAttribute(int resid, TypedValue outValue, boolean resolveRefs) {
            if (resolveDefStyleAttrs) {
                outValue.resourceId = resid;
                return true;
            }
            return false;
        }

        public void applyStyle(int resId, boolean force) {
            applyStyleCount++;
        }

        public void setTo(Theme other) {
            this.resolveDefStyleAttrs = other.resolveDefStyleAttrs;
            this.baseTextAppearanceResId = other.baseTextAppearanceResId;
            this.defStyleTextAppearanceResId = other.defStyleTextAppearanceResId;
        }

        public TypedArray obtainStyledAttributes(
                AttributeSet set, int[] attrs, int defStyleAttr, int defStyleRes) {
            TypedArray ta = new TypedArray();
            if (attrs != null && attrs.length > 0 && attrs[0] == android.R.attr.textAppearance) {
                ta.textAppearanceResId =
                        applyStyleCount > 0 && defStyleTextAppearanceResId != 0
                                ? defStyleTextAppearanceResId
                                : baseTextAppearanceResId;
            }
            return ta;
        }
    }

    public Configuration getConfiguration() {
        return configuration;
    }

    public Theme newTheme() {
        return new Theme();
    }

    public DisplayMetrics getDisplayMetrics() {
        return new DisplayMetrics();
    }

    public int getDimensionPixelSize(int id) {
        return 0;
    }

    public float getDimension(int id) {
        return 0f;
    }

    public int getInteger(int id) {
        return 0;
    }

    public boolean getBoolean(int id) {
        return false;
    }

    public void getValue(int id, TypedValue outValue, boolean resolveRefs) {}

    public XmlResourceParser getXml(int id) {
        return null;
    }
}
