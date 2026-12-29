// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

/**
 * Java 17 text-block templates for API 21+ {@code TextAppearance}, default text size, and style
 * textAppearance override helpers.
 */
final class TextAppearanceHelperTemplates {
    private static final String APPLY_TEXT_APPEARANCE_TEMPLATE =
            """

                private static void applyTextAppearance(
                        final TextView view, final Context context, final int styleResId) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        view.setTextAppearance(styleResId);
                        return;
                    }
                    final int[] attrs = {
                        android.R.attr.textSize,
                        android.R.attr.typeface,
                        android.R.attr.textStyle,
                        android.R.attr.textColor,
                        android.R.attr.textColorHighlight,
                        android.R.attr.textColorHint,
                        android.R.attr.textColorLink,
                        android.R.attr.shadowColor,
                        android.R.attr.shadowDx,
                        android.R.attr.shadowDy,
                        android.R.attr.shadowRadius,
                        android.R.attr.textAllCaps,
                        android.R.attr.fontFamily,
                        android.R.attr.elegantTextHeight,
                        android.R.attr.letterSpacing,
                        android.R.attr.fontFeatureSettings,
                    };
                    final TypedArray ta = context.obtainStyledAttributes(styleResId, attrs);
                    try {
                        final int textSize = ta.getDimensionPixelSize(0, -1);
                        if (textSize >= 0) {
                            view.setTextSize(TypedValue.COMPLEX_UNIT_PX, textSize);
                        }
                        final int typefaceIndex = ta.getInt(1, -1);
                        final int styleIndex = ta.getInt(2, -1);
                        final String fontFamily = ta.getString(12);
                        if (fontFamily != null) {
                            final int resolvedStyle = styleIndex >= 0 ? styleIndex : Typeface.NORMAL;
                            view.setTypeface(Typeface.create(fontFamily, Typeface.NORMAL), resolvedStyle);
                        } else if (typefaceIndex >= 0 || styleIndex >= 0) {
                            final Typeface base;
                            if (typefaceIndex == 1) {
                                base = Typeface.SANS_SERIF;
                            } else if (typefaceIndex == 2) {
                                base = Typeface.SERIF;
                            } else if (typefaceIndex == 3) {
                                base = Typeface.MONOSPACE;
                            } else {
                                base = null;
                            }
                            if (styleIndex >= 0) {
                                view.setTypeface(base, styleIndex);
                            } else {
                                view.setTypeface(base);
                            }
                        }
                        final ColorStateList textColor = ta.getColorStateList(3);
                        if (textColor != null) {
                            view.setTextColor(textColor);
                        }
                        if (ta.hasValue(4)) {
                            view.setHighlightColor(ta.getColor(4, 0));
                        }
                        final ColorStateList hintColor = ta.getColorStateList(5);
                        if (hintColor != null) {
                            view.setHintTextColor(hintColor);
                        }
                        final ColorStateList linkColor = ta.getColorStateList(6);
                        if (linkColor != null) {
                            view.setLinkTextColor(linkColor);
                        }
                        final int shadowColor = ta.getColor(7, 0);
                        if (shadowColor != 0) {
                            view.setShadowLayer(
                                    ta.getFloat(10, 0f),
                                    ta.getFloat(8, 0f),
                                    ta.getFloat(9, 0f),
                                    shadowColor);
                        }
                        if (ta.hasValue(11)) {
                            view.setAllCaps(ta.getBoolean(11, false));
                        }
                        if (ta.hasValue(13)) {
                            view.setElegantTextHeight(ta.getBoolean(13, false));
                        }
                        if (ta.hasValue(14)) {
                            view.setLetterSpacing(ta.getFloat(14, 0f));
                        }
                        final String fontFeatureSettings = ta.getString(15);
                        if (fontFeatureSettings != null) {
                            view.setFontFeatureSettings(fontFeatureSettings);
                        }
                    } finally {
                        ta.recycle();
                    }
                }
            """;

    private static final String APPLY_DEFAULT_TEXT_SIZE_TEMPLATE =
            """

                private static void applyDefaultTextSize(
                        final TextView view,
                        final Context context,
                        final int defStyleAttr,
                        final int styleResId,
                        final int textAppearanceResId) {
                    final int ap;
                    if (textAppearanceResId >= 0) {
                        ap = textAppearanceResId > 0 ? textAppearanceResId : -1;
                    } else {
                        final int[] taAttr = {android.R.attr.textAppearance};
                        final TypedArray sa;
                        final Resources.Theme theme = context.getTheme();
                        final TypedValue tv = new TypedValue();
                        if (defStyleAttr != 0
                                && styleResId != 0
                                && theme != null
                                && theme.resolveAttribute(defStyleAttr, tv, true)
                                && tv.resourceId != 0) {
                            final Resources.Theme scratch = context.getResources().newTheme();
                            scratch.setTo(theme);
                            scratch.applyStyle(tv.resourceId, true);
                            sa = scratch.obtainStyledAttributes(null, taAttr, 0, styleResId);
                        } else {
                            sa =
                                    context.obtainStyledAttributes(
                                            null, taAttr, defStyleAttr, styleResId);
                        }
                        try {
                            ap = sa.getResourceId(0, -1);
                        } finally {
                            sa.recycle();
                        }
                    }
                    int textSize = 15;
                    if (ap != -1) {
                        final int[] sizeAttr = {android.R.attr.textSize};
                        final TypedArray appearance = context.obtainStyledAttributes(ap, sizeAttr);
                        try {
                            textSize = appearance.getDimensionPixelSize(0, 15);
                        } finally {
                            appearance.recycle();
                        }
                    }
                    view.setTextSize(TypedValue.COMPLEX_UNIT_PX, textSize);
                }
            """;

    private static final String APPLY_STYLE_TEXT_APPEARANCE_OVERRIDES_TEMPLATE =
            """

                private static void applyStyleTextAppearanceOverrides(
                        final TextView view,
                        final Context context,
                        final int styleResId,
                        final Typeface styleTypeface,
                        final boolean applyTextSize) {
                    final int[] attrs;
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        attrs =
                                new int[] {
                                    android.R.attr.textSize,
                                    android.R.attr.typeface,
                                    android.R.attr.textStyle,
                                    android.R.attr.textColor,
                                    android.R.attr.textColorHighlight,
                                    android.R.attr.textColorHint,
                                    android.R.attr.textColorLink,
                                    android.R.attr.shadowColor,
                                    android.R.attr.shadowDx,
                                    android.R.attr.shadowDy,
                                    android.R.attr.shadowRadius,
                                    android.R.attr.textAllCaps,
                                    android.R.attr.fontFamily,
                                    android.R.attr.elegantTextHeight,
                                    android.R.attr.letterSpacing,
                                    android.R.attr.fontFeatureSettings,
                                    android.R.attr.textFontWeight,
                                };
                    } else {
                        attrs =
                                new int[] {
                                    android.R.attr.textSize,
                                    android.R.attr.typeface,
                                    android.R.attr.textStyle,
                                    android.R.attr.textColor,
                                    android.R.attr.textColorHighlight,
                                    android.R.attr.textColorHint,
                                    android.R.attr.textColorLink,
                                    android.R.attr.shadowColor,
                                    android.R.attr.shadowDx,
                                    android.R.attr.shadowDy,
                                    android.R.attr.shadowRadius,
                                    android.R.attr.textAllCaps,
                                    android.R.attr.fontFamily,
                                    android.R.attr.elegantTextHeight,
                                    android.R.attr.letterSpacing,
                                    android.R.attr.fontFeatureSettings,
                                };
                    }
                    final TypedArray ta = context.obtainStyledAttributes(styleResId, attrs);
                    try {
                        if (applyTextSize && ta.hasValue(0)) {
                            final int textSize = ta.getDimensionPixelSize(0, -1);
                            if (textSize >= 0) {
                                view.setTextSize(TypedValue.COMPLEX_UNIT_PX, textSize);
                            }
                        }
                        final int typefaceIndex = ta.getInt(1, -1);
                        final int styleIndex = ta.getInt(2, -1);
                        final int fontWeight = attrs.length > 16 ? ta.getInt(16, -1) : -1;
                        if (ta.hasValue(12)) {
                            Typeface fontTf = null;
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                try {
                                    fontTf = ta.getFont(12);
                                } catch (final UnsupportedOperationException
                                        | Resources.NotFoundException ignored) {
                                }
                            }
                            if (fontTf == null) {
                                final String fontFamily = ta.getString(12);
                                fontTf =
                                        fontFamily != null
                                                ? Typeface.create(fontFamily, Typeface.NORMAL)
                                                : styleTypeface;
                            }
                            final int resolvedStyle =
                                    styleIndex >= 0
                                            ? styleIndex
                                            : (view.getTypeface() != null
                                                    ? view.getTypeface().getStyle()
                                                    : Typeface.NORMAL);
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && fontWeight >= 0) {
                                view.setTypeface(
                                        Typeface.create(
                                                fontTf,
                                                Math.min(1000, fontWeight),
                                                (resolvedStyle & Typeface.ITALIC) != 0));
                            } else {
                                view.setTypeface(fontTf, resolvedStyle);
                            }
                        } else if (typefaceIndex >= 0 || styleIndex >= 0 || fontWeight >= 0) {
                            final Typeface base;
                            if (typefaceIndex == 0) {
                                base = null;
                            } else if (typefaceIndex == 1) {
                                base = Typeface.SANS_SERIF;
                            } else if (typefaceIndex == 2) {
                                base = Typeface.SERIF;
                            } else if (typefaceIndex == 3) {
                                base = Typeface.MONOSPACE;
                            } else {
                                base = view.getTypeface();
                            }
                            final int resolvedStyle =
                                    styleIndex >= 0
                                            ? styleIndex
                                            : (view.getTypeface() != null
                                                    ? view.getTypeface().getStyle()
                                                    : Typeface.NORMAL);
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && fontWeight >= 0) {
                                view.setTypeface(
                                        Typeface.create(
                                                base,
                                                Math.min(1000, fontWeight),
                                                (resolvedStyle & Typeface.ITALIC) != 0));
                            } else if (styleIndex == Typeface.NORMAL) {
                                view.setTypeface(
                                        typefaceIndex < 0 && base != null
                                                ? Typeface.create(base, Typeface.NORMAL)
                                                : base,
                                        Typeface.NORMAL);
                            } else if (styleIndex >= 0) {
                                view.setTypeface(base, styleIndex);
                            } else {
                                view.setTypeface(base, resolvedStyle);
                            }
                        }
                        final ColorStateList textColor = ta.getColorStateList(3);
                        if (textColor != null) {
                            view.setTextColor(textColor);
                        }
                        if (ta.hasValue(4)) {
                            view.setHighlightColor(ta.getColor(4, 0));
                        }
                        final ColorStateList hintColor = ta.getColorStateList(5);
                        if (hintColor != null) {
                            view.setHintTextColor(hintColor);
                        }
                        final ColorStateList linkColor = ta.getColorStateList(6);
                        if (linkColor != null) {
                            view.setLinkTextColor(linkColor);
                        }
                        if (ta.hasValue(7) || ta.hasValue(8) || ta.hasValue(9) || ta.hasValue(10)) {
                            final int shadowColor = ta.getColor(7, view.getShadowColor());
                            if (shadowColor != 0 || ta.hasValue(7)) {
                                view.setShadowLayer(
                                        ta.getFloat(10, view.getShadowRadius()),
                                        ta.getFloat(8, view.getShadowDx()),
                                        ta.getFloat(9, view.getShadowDy()),
                                        shadowColor);
                            }
                        }
                        if (ta.hasValue(11)) {
                            view.setAllCaps(ta.getBoolean(11, false));
                        }
                        if (ta.hasValue(13)) {
                            view.setElegantTextHeight(ta.getBoolean(13, false));
                        }
                        if (ta.hasValue(14)) {
                            view.setLetterSpacing(ta.getFloat(14, 0f));
                        }
                        final String fontFeatureSettings = ta.getString(15);
                        if (fontFeatureSettings != null) {
                            view.setFontFeatureSettings(fontFeatureSettings);
                        }
                    } finally {
                        ta.recycle();
                    }
                }
            """;

    private TextAppearanceHelperTemplates() {}

    static void appendApplyTextAppearanceHelper(final StringBuilder out) {
        out.append(APPLY_TEXT_APPEARANCE_TEMPLATE);
    }

    static void appendApplyDefaultTextSizeHelper(final StringBuilder out) {
        out.append(APPLY_DEFAULT_TEXT_SIZE_TEMPLATE);
    }

    static void appendApplyStyleTextAppearanceOverridesHelper(final StringBuilder out) {
        out.append(APPLY_STYLE_TEXT_APPEARANCE_OVERRIDES_TEMPLATE);
    }
}
