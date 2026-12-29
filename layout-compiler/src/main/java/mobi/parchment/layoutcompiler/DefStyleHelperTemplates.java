// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

/**
 * Java 17 text-block templates for AOSP {@code defStyleAttr} fallback helpers ({@code TextView}
 * family, {@code ImageButton}, and {@code ScrollView}/{@code HorizontalScrollView}).
 */
final class DefStyleHelperTemplates {
    private static final String APPLY_TEXT_DEF_STYLE_FALLBACK_TEMPLATE =
            """

                private static void applyTextDefStyleFallback(
                        final TextView view,
                        final Context context,
                        final int defStyleAttr,
                        final int styleResId) {
                    final Resources.Theme theme = context.getTheme();
                    if (theme == null) {
                        return;
                    }
                    final TypedValue defStyleTv = new TypedValue();
                    if (!theme.resolveAttribute(defStyleAttr, defStyleTv, true)
                            || defStyleTv.resourceId == 0) {
                        return;
                    }
                    final Resources.Theme scratch = context.getResources().newTheme();
                    scratch.setTo(theme);
                    scratch.applyStyle(defStyleTv.resourceId, true);
                    final int[] attrs;
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        attrs =
                                new int[] {
            $BASE_ATTRS                        android.R.attr.breakStrategy,
                                    android.R.attr.hyphenationFrequency,
                                    android.R.attr.textFontWeight,
                                };
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        attrs =
                                new int[] {
            $BASE_ATTRS                        android.R.attr.breakStrategy,
                                    android.R.attr.hyphenationFrequency,
                                };
                    } else {
                        attrs =
                                new int[] {
            $BASE_ATTRS                    };
                    }
                    final TypedArray merged = scratch.obtainStyledAttributes(null, attrs, 0, styleResId);
                    try {
                        final TypedArray base =
                                context.obtainStyledAttributes(null, attrs, 0, styleResId);
                        try {
                            final TypedValue mVal = new TypedValue();
                            final TypedValue bVal = new TypedValue();
                            final boolean hasMBg = merged.getValue(6, mVal);
                            final boolean hasBBg = base.getValue(6, bVal);
                            if (!sameTypedValue(hasMBg, mVal, hasBBg, bVal)) {
                                final boolean styleHasPadding = hasStylePadding(context, styleResId);
                                final boolean wasRel = styleHasPadding && view.isPaddingRelative();
                                final int p0 =
                                        styleHasPadding
                                                ? (wasRel ? view.getPaddingStart() : view.getPaddingLeft())
                                                : 0;
                                final int pTop = styleHasPadding ? view.getPaddingTop() : 0;
                                final int p2 =
                                        styleHasPadding
                                                ? (wasRel ? view.getPaddingEnd() : view.getPaddingRight())
                                                : 0;
                                final int pBottom = styleHasPadding ? view.getPaddingBottom() : 0;
                                if (hasMBg) {
                                    final int bgResId = merged.getResourceId(6, 0);
                                    view.setBackground(
                                            bgResId != 0 ? context.getDrawable(bgResId) : merged.getDrawable(6));
                                } else {
                                    view.setBackground(null);
                                }
                                if (styleHasPadding) {
                                    if (wasRel) {
                                        view.setPaddingRelative(p0, pTop, p2, pBottom);
                                    } else {
                                        view.setPadding(p0, pTop, p2, pBottom);
                                    }
                                }
                            }
                            final boolean hasMTa = merged.getValue(0, mVal);
                            final boolean hasBTa = base.getValue(0, bVal);
                            if (!sameTypedValue(hasMTa, mVal, hasBTa, bVal) && hasMTa) {
                                final int ap = merged.getResourceId(0, 0);
                                if (ap != 0) {
                                    final Typeface styleTypeface = view.getTypeface();
                                    applyTextAppearance(view, context, ap);
                                    applyStyleTextAppearanceOverrides(
                                            view, context, styleResId, styleTypeface, true);
                                }
                            }
                            final boolean hasMSize = merged.getValue(1, mVal);
                            final boolean hasBSize = base.getValue(1, bVal);
                            if (!sameTypedValue(hasMSize, mVal, hasBSize, bVal) && hasMSize) {
                                final int textSize = merged.getDimensionPixelSize(1, -1);
                                if (textSize >= 0) {
                                    view.setTextSize(TypedValue.COMPLEX_UNIT_PX, textSize);
                                }
                            }
                            final boolean fontChanged =
                                    !sameTypedValue(
                                            merged.getValue($FONT_FAMILY_IDX, mVal),
                                            mVal,
                                            base.getValue($FONT_FAMILY_IDX, bVal),
                                            bVal)
                                            || !sameTypedValue(
                                                    merged.getValue(2, mVal),
                                                    mVal,
                                                    base.getValue(2, bVal),
                                                    bVal)
                                            || !sameTypedValue(
                                                    merged.getValue(3, mVal),
                                                    mVal,
                                                    base.getValue(3, bVal),
                                                    bVal)
                                            || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                                                    && attrs.length > $FONT_WEIGHT_IDX
                                                    && !sameTypedValue(
                                                            merged.getValue($FONT_WEIGHT_IDX, mVal),
                                                            mVal,
                                                            base.getValue($FONT_WEIGHT_IDX, bVal),
                                                            bVal));
                            if (fontChanged) {
                                final int typefaceIndex = merged.getInt(2, -1);
                                final int styleIndex = merged.getInt(3, -1);
                                final int fontWeight =
                                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && attrs.length > $FONT_WEIGHT_IDX
                                                ? merged.getInt($FONT_WEIGHT_IDX, -1)
                                                : -1;
                                Typeface fontTf = null;
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && merged.hasValue($FONT_FAMILY_IDX)) {
                                    try {
                                        fontTf = merged.getFont($FONT_FAMILY_IDX);
                                    } catch (final UnsupportedOperationException
                                            | Resources.NotFoundException ignored) {
                                    }
                                }
                                final String fontFamily =
                                        fontTf == null ? merged.getString($FONT_FAMILY_IDX) : null;
                                if (fontTf != null || fontFamily != null) {
                                    final Typeface baseTf =
                                            fontTf != null
                                                    ? fontTf
                                                    : Typeface.create(fontFamily, Typeface.NORMAL);
                                    final int resolvedStyle =
                                            styleIndex >= 0
                                                    ? styleIndex
                                                    : (view.getTypeface() != null
                                                            ? view.getTypeface().getStyle()
                                                            : Typeface.NORMAL);
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && fontWeight >= 0) {
                                        view.setTypeface(
                                                Typeface.create(
                                                        baseTf,
                                                        Math.min(1000, fontWeight),
                                                        (resolvedStyle & Typeface.ITALIC) != 0));
                                    } else {
                                        view.setTypeface(baseTf, resolvedStyle);
                                    }
                                } else if (typefaceIndex >= 0 || styleIndex >= 0 || fontWeight >= 0) {
                                    final Typeface tfBase;
                                    if (typefaceIndex == 0) {
                                        tfBase = null;
                                    } else if (typefaceIndex == 1) {
                                        tfBase = Typeface.SANS_SERIF;
                                    } else if (typefaceIndex == 2) {
                                        tfBase = Typeface.SERIF;
                                    } else if (typefaceIndex == 3) {
                                        tfBase = Typeface.MONOSPACE;
                                    } else {
                                        tfBase = view.getTypeface();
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
                                                        tfBase,
                                                        Math.min(1000, fontWeight),
                                                        (resolvedStyle & Typeface.ITALIC) != 0));
                                    } else if (styleIndex == Typeface.NORMAL) {
                                        view.setTypeface(
                                                typefaceIndex < 0 && tfBase != null
                                                        ? Typeface.create(tfBase, Typeface.NORMAL)
                                                        : tfBase,
                                                Typeface.NORMAL);
                                    } else if (styleIndex >= 0) {
                                        view.setTypeface(tfBase, styleIndex);
                                    } else {
                                        view.setTypeface(tfBase, resolvedStyle);
                                    }
                                }
                            }
                            final boolean hasMColor = merged.getValue(4, mVal);
                            final boolean hasBColor = base.getValue(4, bVal);
                            if (!sameTypedValue(hasMColor, mVal, hasBColor, bVal) && hasMColor) {
                                final ColorStateList textColor = merged.getColorStateList(4);
                                if (textColor != null) {
                                    view.setTextColor(textColor);
                                }
                            }
                            final boolean hasMAllCaps = merged.getValue($ALL_CAPS_IDX, mVal);
                            final boolean hasBAllCaps = base.getValue($ALL_CAPS_IDX, bVal);
                            if (!sameTypedValue(hasMAllCaps, mVal, hasBAllCaps, bVal) && hasMAllCaps) {
                                view.setAllCaps(merged.getBoolean($ALL_CAPS_IDX, false));
                            }
                            final boolean hasMGrav = merged.getValue(5, mVal);
                            final boolean hasBGrav = base.getValue(5, bVal);
                            if (!sameTypedValue(hasMGrav, mVal, hasBGrav, bVal) && hasMGrav) {
                                view.setGravity(merged.getInt(5, Gravity.TOP | Gravity.START));
                            }
                            final boolean hasMFoc = merged.getValue(7, mVal);
                            final boolean hasBFoc = base.getValue(7, bVal);
                            if (!sameTypedValue(hasMFoc, mVal, hasBFoc, bVal) && hasMFoc) {
                                view.setFocusable(merged.getBoolean(7, false));
                            }
                            final boolean hasMFocTouch = merged.getValue(8, mVal);
                            final boolean hasBFocTouch = base.getValue(8, bVal);
                            if (!sameTypedValue(hasMFocTouch, mVal, hasBFocTouch, bVal) && hasMFocTouch) {
                                view.setFocusableInTouchMode(merged.getBoolean(8, false));
                            }
                            final boolean hasMClick = merged.getValue(9, mVal);
                            final boolean hasBClick = base.getValue(9, bVal);
                            if (!sameTypedValue(hasMClick, mVal, hasBClick, bVal) && hasMClick) {
                                view.setClickable(merged.getBoolean(9, false));
                            }
            $COMPOUND_BUTTON_BLOCK                final boolean hasMMinW = merged.getValue($MIN_WIDTH_IDX, mVal);
                            final boolean hasBMinW = base.getValue($MIN_WIDTH_IDX, bVal);
                            if (!sameTypedValue(hasMMinW, mVal, hasBMinW, bVal) && hasMMinW) {
                                final int minW = merged.getDimensionPixelSize($MIN_WIDTH_IDX, -1);
                                if (minW >= 0) {
                                    view.setMinimumWidth(minW);
                                    view.setMinWidth(minW);
                                }
                            }
                            final boolean hasMMinH = merged.getValue($MIN_HEIGHT_IDX, mVal);
                            final boolean hasBMinH = base.getValue($MIN_HEIGHT_IDX, bVal);
                            if (!sameTypedValue(hasMMinH, mVal, hasBMinH, bVal) && hasMMinH) {
                                final int minH = merged.getDimensionPixelSize($MIN_HEIGHT_IDX, -1);
                                if (minH >= 0) {
                                    view.setMinimumHeight(minH);
                                    view.setMinHeight(minH);
                                }
                            }
            $BUTTON_ANIMATOR_BLOCK                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && attrs.length > $BREAK_STRATEGY_IDX) {
                                final boolean hasMBreak = merged.getValue($BREAK_STRATEGY_IDX, mVal);
                                final boolean hasBBreak = base.getValue($BREAK_STRATEGY_IDX, bVal);
                                if (!sameTypedValue(hasMBreak, mVal, hasBBreak, bVal) && hasMBreak) {
                                    view.setBreakStrategy(merged.getInt($BREAK_STRATEGY_IDX, 0));
                                }
                                final boolean hasMHyphen = merged.getValue($HYPHENATION_IDX, mVal);
                                final boolean hasBHyphen = base.getValue($HYPHENATION_IDX, bVal);
                                if (!sameTypedValue(hasMHyphen, mVal, hasBHyphen, bVal) && hasMHyphen) {
                                    view.setHyphenationFrequency(merged.getInt($HYPHENATION_IDX, 0));
                                }
                            }
                        } finally {
                            base.recycle();
                        }
                    } finally {
                        merged.recycle();
                    }
                }
            """;

    private static final String COMPOUND_BUTTON_BLOCK_TEMPLATE =
            """
                            if (view instanceof CompoundButton) {
                                final boolean hasMBtn = merged.getValue($BUTTON_IDX, mVal);
                                final boolean hasBBtn = base.getValue($BUTTON_IDX, bVal);
                                if (!sameTypedValue(hasMBtn, mVal, hasBBtn, bVal)) {
                                    if (hasMBtn) {
                                        final int btnResId = merged.getResourceId($BUTTON_IDX, 0);
                                        ((CompoundButton) view).setButtonDrawable(
                                                btnResId != 0
                                                        ? context.getDrawable(btnResId)
                                                        : merged.getDrawable($BUTTON_IDX));
                                    } else {
                                        ((CompoundButton) view).setButtonDrawable(null);
                                    }
                                }
                            }
            """;

    private static final String BUTTON_ANIMATOR_BLOCK_TEMPLATE =
            """
                            final boolean hasMAnim = merged.getValue($ANIMATOR_IDX, mVal);
                            final boolean hasBAnim = base.getValue($ANIMATOR_IDX, bVal);
                            if (!sameTypedValue(hasMAnim, mVal, hasBAnim, bVal)) {
                                final int animRes = hasMAnim ? merged.getResourceId($ANIMATOR_IDX, 0) : 0;
                                view.setStateListAnimator(
                                        animRes != 0
                                                ? AnimatorInflater.loadStateListAnimator(context, animRes)
                                                : null);
                            }
            """;

    private static final String APPLY_IMAGE_BUTTON_DEF_STYLE_FALLBACK_TEMPLATE =
            """

                private static void applyImageButtonDefStyleFallback(
                        final ImageButton view,
                        final Context context,
                        final int defStyleAttr,
                        final int styleResId) {
                    final Resources.Theme theme = context.getTheme();
                    if (theme == null) {
                        return;
                    }
                    final TypedValue defStyleTv = new TypedValue();
                    if (!theme.resolveAttribute(defStyleAttr, defStyleTv, true)
                            || defStyleTv.resourceId == 0) {
                        return;
                    }
                    final Resources.Theme scratch = context.getResources().newTheme();
                    scratch.setTo(theme);
                    scratch.applyStyle(defStyleTv.resourceId, true);
                    final int[] attrs = {
                        android.R.attr.background,
                        android.R.attr.focusable,
                        android.R.attr.clickable,
                        android.R.attr.scaleType,
                        android.R.attr.minWidth,
                        android.R.attr.minHeight,
                        android.R.attr.stateListAnimator,
                    };
                    final TypedArray merged = scratch.obtainStyledAttributes(null, attrs, 0, styleResId);
                    try {
                        final TypedArray base =
                                context.obtainStyledAttributes(null, attrs, 0, styleResId);
                        try {
                            final TypedValue mVal = new TypedValue();
                            final TypedValue bVal = new TypedValue();
                            final boolean hasMBg = merged.getValue(0, mVal);
                            final boolean hasBBg = base.getValue(0, bVal);
                            if (!sameTypedValue(hasMBg, mVal, hasBBg, bVal)) {
                                final boolean styleHasPadding = hasStylePadding(context, styleResId);
                                final boolean wasRel = styleHasPadding && view.isPaddingRelative();
                                final int p0 =
                                        styleHasPadding
                                                ? (wasRel ? view.getPaddingStart() : view.getPaddingLeft())
                                                : 0;
                                final int pTop = styleHasPadding ? view.getPaddingTop() : 0;
                                final int p2 =
                                        styleHasPadding
                                                ? (wasRel ? view.getPaddingEnd() : view.getPaddingRight())
                                                : 0;
                                final int pBottom = styleHasPadding ? view.getPaddingBottom() : 0;
                                if (hasMBg) {
                                    final int bgResId = merged.getResourceId(0, 0);
                                    view.setBackground(
                                            bgResId != 0 ? context.getDrawable(bgResId) : merged.getDrawable(0));
                                } else {
                                    view.setBackground(null);
                                }
                                if (styleHasPadding) {
                                    if (wasRel) {
                                        view.setPaddingRelative(p0, pTop, p2, pBottom);
                                    } else {
                                        view.setPadding(p0, pTop, p2, pBottom);
                                    }
                                }
                            }
                            final boolean hasMFoc = merged.getValue(1, mVal);
                            final boolean hasBFoc = base.getValue(1, bVal);
                            if (!sameTypedValue(hasMFoc, mVal, hasBFoc, bVal) && hasMFoc) {
                                view.setFocusable(merged.getBoolean(1, false));
                            }
                            final boolean hasMClick = merged.getValue(2, mVal);
                            final boolean hasBClick = base.getValue(2, bVal);
                            if (!sameTypedValue(hasMClick, mVal, hasBClick, bVal) && hasMClick) {
                                view.setClickable(merged.getBoolean(2, false));
                            }
                            final boolean hasMScale = merged.getValue(3, mVal);
                            final boolean hasBScale = base.getValue(3, bVal);
                            if (!sameTypedValue(hasMScale, mVal, hasBScale, bVal) && hasMScale) {
                                final int scaleIdx = merged.getInt(3, -1);
                                final ImageView.ScaleType[] scaleTypes = {
                                    ImageView.ScaleType.MATRIX,
                                    ImageView.ScaleType.FIT_XY,
                                    ImageView.ScaleType.FIT_START,
                                    ImageView.ScaleType.FIT_CENTER,
                                    ImageView.ScaleType.FIT_END,
                                    ImageView.ScaleType.CENTER,
                                    ImageView.ScaleType.CENTER_CROP,
                                    ImageView.ScaleType.CENTER_INSIDE,
                                };
                                if (scaleIdx >= 0 && scaleIdx < scaleTypes.length) {
                                    view.setScaleType(scaleTypes[scaleIdx]);
                                }
                            }
                            final boolean hasMMinW = merged.getValue(4, mVal);
                            final boolean hasBMinW = base.getValue(4, bVal);
                            if (!sameTypedValue(hasMMinW, mVal, hasBMinW, bVal) && hasMMinW) {
                                final int minW = merged.getDimensionPixelSize(4, -1);
                                if (minW >= 0) {
                                    view.setMinimumWidth(minW);
                                }
                            }
                            final boolean hasMMinH = merged.getValue(5, mVal);
                            final boolean hasBMinH = base.getValue(5, bVal);
                            if (!sameTypedValue(hasMMinH, mVal, hasBMinH, bVal) && hasMMinH) {
                                final int minH = merged.getDimensionPixelSize(5, -1);
                                if (minH >= 0) {
                                    view.setMinimumHeight(minH);
                                }
                            }
                            final boolean hasMAnim = merged.getValue(6, mVal);
                            final boolean hasBAnim = base.getValue(6, bVal);
                            if (!sameTypedValue(hasMAnim, mVal, hasBAnim, bVal)) {
                                final int animRes = hasMAnim ? merged.getResourceId(6, 0) : 0;
                                view.setStateListAnimator(
                                        animRes != 0
                                                ? AnimatorInflater.loadStateListAnimator(context, animRes)
                                                : null);
                            }
                        } finally {
                            base.recycle();
                        }
                    } finally {
                        merged.recycle();
                    }
                }
            """;

    private static final String APPLY_SCROLL_VIEW_DEF_STYLE_FALLBACK_TEMPLATE =
            """

                private static void applyScrollViewDefStyleFallback(
                        final View view,
                        final Context context,
                        final int defStyleAttr,
                        final int styleResId) {
                    final Resources.Theme theme = context.getTheme();
                    if (theme == null) {
                        return;
                    }
                    final TypedValue defStyleTv = new TypedValue();
                    if (!theme.resolveAttribute(defStyleAttr, defStyleTv, true)
                            || defStyleTv.resourceId == 0) {
                        return;
                    }
                    final Resources.Theme scratch = context.getResources().newTheme();
                    scratch.setTo(theme);
                    scratch.applyStyle(defStyleTv.resourceId, true);
                    final int[] attrs = {
                        android.R.attr.background,
                        android.R.attr.scrollbars,
                    };
                    final TypedArray merged = scratch.obtainStyledAttributes(null, attrs, 0, styleResId);
                    try {
                        final TypedArray base =
                                context.obtainStyledAttributes(null, attrs, 0, styleResId);
                        try {
                            final TypedValue mVal = new TypedValue();
                            final TypedValue bVal = new TypedValue();
                            final boolean hasMBg = merged.getValue(0, mVal);
                            final boolean hasBBg = base.getValue(0, bVal);
                            if (!sameTypedValue(hasMBg, mVal, hasBBg, bVal)) {
                                final boolean styleHasPadding = hasStylePadding(context, styleResId);
                                final boolean wasRel = styleHasPadding && view.isPaddingRelative();
                                final int p0 =
                                        styleHasPadding
                                                ? (wasRel ? view.getPaddingStart() : view.getPaddingLeft())
                                                : 0;
                                final int pTop = styleHasPadding ? view.getPaddingTop() : 0;
                                final int p2 =
                                        styleHasPadding
                                                ? (wasRel ? view.getPaddingEnd() : view.getPaddingRight())
                                                : 0;
                                final int pBottom = styleHasPadding ? view.getPaddingBottom() : 0;
                                if (hasMBg) {
                                    final int bgResId = merged.getResourceId(0, 0);
                                    view.setBackground(
                                            bgResId != 0 ? context.getDrawable(bgResId) : merged.getDrawable(0));
                                } else {
                                    view.setBackground(null);
                                }
                                if (styleHasPadding) {
                                    if (wasRel) {
                                        view.setPaddingRelative(p0, pTop, p2, pBottom);
                                    } else {
                                        view.setPadding(p0, pTop, p2, pBottom);
                                    }
                                }
                            }
                            final boolean hasMBars = merged.getValue(1, mVal);
                            final boolean hasBBars = base.getValue(1, bVal);
                            if (!sameTypedValue(hasMBars, mVal, hasBBars, bVal) && hasMBars) {
                                final int scrollbars = merged.getInt(1, 0);
                                view.setHorizontalScrollBarEnabled((scrollbars & 0x00000100) != 0);
                                view.setVerticalScrollBarEnabled((scrollbars & 0x00000200) != 0);
                            }
                        } finally {
                            base.recycle();
                        }
                    } finally {
                        merged.recycle();
                    }
                }
            """;

    private DefStyleHelperTemplates() {}

    static void appendApplyTextDefStyleFallbackHelper(
            final StringBuilder out,
            final boolean styledCompoundButton,
            final boolean styledButtonAnimator) {
        int nextIdx = 10;
        final int buttonIdx = styledCompoundButton ? nextIdx++ : -1;
        final int minWidthIdx = nextIdx++;
        final int minHeightIdx = nextIdx++;
        final int allCapsIdx = nextIdx++;
        final int fontFamilyIdx = nextIdx++;
        final int animatorIdx = styledButtonAnimator ? nextIdx++ : -1;
        final int breakStrategyIdx = nextIdx++;
        final int hyphenationIdx = nextIdx++;
        final int fontWeightIdx = nextIdx++;

        final StringBuilder baseAttrs = new StringBuilder();
        baseAttrs.append(
                """
                                        android.R.attr.textAppearance,
                                        android.R.attr.textSize,
                                        android.R.attr.typeface,
                                        android.R.attr.textStyle,
                                        android.R.attr.textColor,
                                        android.R.attr.gravity,
                                        android.R.attr.background,
                                        android.R.attr.focusable,
                                        android.R.attr.focusableInTouchMode,
                                        android.R.attr.clickable,
                """);
        if (styledCompoundButton) {
            baseAttrs.append("                        android.R.attr.button,\n");
        }
        baseAttrs.append(
                """
                                        android.R.attr.minWidth,
                                        android.R.attr.minHeight,
                                        android.R.attr.textAllCaps,
                                        android.R.attr.fontFamily,
                """);
        if (styledButtonAnimator) {
            baseAttrs.append("                        android.R.attr.stateListAnimator,\n");
        }

        final String compoundBlock =
                styledCompoundButton
                        ? COMPOUND_BUTTON_BLOCK_TEMPLATE.replace(
                                "$BUTTON_IDX", Integer.toString(buttonIdx))
                        : "";
        final String animatorBlock =
                styledButtonAnimator
                        ? BUTTON_ANIMATOR_BLOCK_TEMPLATE.replace(
                                "$ANIMATOR_IDX", Integer.toString(animatorIdx))
                        : "";

        out.append(
                APPLY_TEXT_DEF_STYLE_FALLBACK_TEMPLATE
                        .replace("$BASE_ATTRS", baseAttrs.toString())
                        .replace("$COMPOUND_BUTTON_BLOCK", compoundBlock)
                        .replace("$BUTTON_ANIMATOR_BLOCK", animatorBlock)
                        .replace("$FONT_FAMILY_IDX", Integer.toString(fontFamilyIdx))
                        .replace("$FONT_WEIGHT_IDX", Integer.toString(fontWeightIdx))
                        .replace("$ALL_CAPS_IDX", Integer.toString(allCapsIdx))
                        .replace("$MIN_WIDTH_IDX", Integer.toString(minWidthIdx))
                        .replace("$MIN_HEIGHT_IDX", Integer.toString(minHeightIdx))
                        .replace("$BREAK_STRATEGY_IDX", Integer.toString(breakStrategyIdx))
                        .replace("$HYPHENATION_IDX", Integer.toString(hyphenationIdx)));
    }

    static void appendApplyImageButtonDefStyleFallbackHelper(final StringBuilder out) {
        out.append(APPLY_IMAGE_BUTTON_DEF_STYLE_FALLBACK_TEMPLATE);
    }

    static void appendApplyScrollViewDefStyleFallbackHelper(final StringBuilder out) {
        out.append(APPLY_SCROLL_VIEW_DEF_STYLE_FALLBACK_TEMPLATE);
    }
}
