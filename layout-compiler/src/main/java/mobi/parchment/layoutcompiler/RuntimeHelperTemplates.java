// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import java.util.Set;
import java.util.TreeSet;

/**
 * Stage 4 declarative runtime helper templates rendered from a transitively closed {@link HelperId}
 * set using Java 17 text blocks.
 */
final class RuntimeHelperTemplates {
    private static final String ROOT_LAYOUT_PARAMS_TEMPLATE =
            """

                private static $RETURN_TYPE createRootLayoutParams(
                        final ViewGroup parent, final int width, final int height) {
                    if (parent instanceof LinearLayout) {
                        return new LinearLayout.LayoutParams(width, height);
                    }
                    if (parent instanceof FrameLayout) {
                        return new FrameLayout.LayoutParams(width, height);
                    }
                    if (parent instanceof RelativeLayout) {
                        return new RelativeLayout.LayoutParams(width, height);
                    }
                    return new $RETURN_TYPE(width, height);
                }
            """;

    private static final String CHILD_LAYOUT_PARAMS_TEMPLATE =
            """

                private static ViewGroup.MarginLayoutParams createChildLayoutParams(
                        final ViewGroup parent, final int width, final int height) {
                    if (parent instanceof LinearLayout) {
                        return new LinearLayout.LayoutParams(width, height);
                    }
                    if (parent instanceof FrameLayout) {
                        return new FrameLayout.LayoutParams(width, height);
                    }
                    if (parent instanceof RelativeLayout) {
                        return new RelativeLayout.LayoutParams(width, height);
                    }
                    return new ViewGroup.MarginLayoutParams(width, height);
                }
            """;

    private static final String CREATE_STYLED_PROGRESS_BAR_TEMPLATE =
            """

                private static ProgressBar createStyledProgressBar(
                        final Context context, final int styleResId) {
                    final int[] coreAttrs = {
                        android.R.attr.indeterminateOnly,
                        android.R.attr.indeterminateDrawable,
                        android.R.attr.progressDrawable,
                    };
                    final boolean hasCoreStyle;
                    final TypedArray ta = context.obtainStyledAttributes(styleResId, coreAttrs);
                    try {
                        hasCoreStyle = ta.hasValue(0) || ta.hasValue(1) || ta.hasValue(2);
                    } finally {
                        ta.recycle();
                    }
                    if (hasCoreStyle) {
                        return new ProgressBar(context, null, 0, styleResId);
                    }
                    final ProgressBar view =
                            new ProgressBar(context, null, android.R.attr.progressBarStyle, 0);
                    applyViewStyleOverrides(view, context, styleResId);
                    return view;
                }
            """;

    private static final String APPLY_VIEW_STYLE_OVERRIDES_TEMPLATE =
            """

                private static void applyViewStyleOverrides(
                        final View view, final Context context, final int styleResId) {
                    final int[] attrs;
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        attrs =
                                new int[] {
                                    android.R.attr.background,
                                    android.R.attr.padding,
                                    android.R.attr.paddingLeft,
                                    android.R.attr.paddingTop,
                                    android.R.attr.paddingRight,
                                    android.R.attr.paddingBottom,
                                    android.R.attr.paddingStart,
                                    android.R.attr.paddingEnd,
                                    android.R.attr.paddingHorizontal,
                                    android.R.attr.paddingVertical,
                                };
                    } else {
                        attrs =
                                new int[] {
                                    android.R.attr.background,
                                    android.R.attr.padding,
                                    android.R.attr.paddingLeft,
                                    android.R.attr.paddingTop,
                                    android.R.attr.paddingRight,
                                    android.R.attr.paddingBottom,
                                    android.R.attr.paddingStart,
                                    android.R.attr.paddingEnd,
                                };
                    }
                    final TypedArray ta = context.obtainStyledAttributes(styleResId, attrs);
                    try {
                        if (ta.hasValue(0)) {
                            final int bgResId = ta.getResourceId(0, 0);
                            view.setBackground(
                                    bgResId != 0 ? context.getDrawable(bgResId) : ta.getDrawable(0));
                        }
                        final int padding = ta.getDimensionPixelSize(1, -1);
                        final int start = ta.getDimensionPixelSize(6, -1);
                        final int end = ta.getDimensionPixelSize(7, -1);
                        final int horiz = attrs.length > 8 ? ta.getDimensionPixelSize(8, -1) : -1;
                        final int vert = attrs.length > 9 ? ta.getDimensionPixelSize(9, -1) : -1;
                        final int left = ta.getDimensionPixelSize(2, -1);
                        final int top = ta.getDimensionPixelSize(3, -1);
                        final int right = ta.getDimensionPixelSize(4, -1);
                        final int bottom = ta.getDimensionPixelSize(5, -1);
                        if (start >= 0 || end >= 0) {
                            final int pStart =
                                    start >= 0
                                            ? start
                                            : (padding >= 0
                                                    ? padding
                                                    : (horiz >= 0
                                                            ? horiz
                                                            : existingPaddingStart(view, context)));
                            final int pEnd =
                                    end >= 0
                                            ? end
                                            : (padding >= 0
                                                    ? padding
                                                    : (horiz >= 0
                                                            ? horiz
                                                            : existingPaddingEnd(view, context)));
                            final int pTop =
                                    padding >= 0
                                            ? padding
                                            : (vert >= 0
                                                    ? vert
                                                    : (top >= 0 ? top : view.getPaddingTop()));
                            final int pBottom =
                                    padding >= 0
                                            ? padding
                                            : (vert >= 0
                                                    ? vert
                                                    : (bottom >= 0 ? bottom : view.getPaddingBottom()));
                            view.setPaddingRelative(pStart, pTop, pEnd, pBottom);
                        } else if (padding >= 0) {
                            view.setPadding(padding, padding, padding, padding);
                        } else if (horiz >= 0 || left >= 0 || right >= 0 || vert >= 0 || top >= 0 || bottom >= 0) {
                            final int pTop = vert >= 0 ? vert : (top >= 0 ? top : view.getPaddingTop());
                            final int pBottom =
                                    vert >= 0 ? vert : (bottom >= 0 ? bottom : view.getPaddingBottom());
                            if (horiz < 0 && left < 0 && right < 0 && view.isPaddingRelative()) {
                                view.setPaddingRelative(
                                        view.getPaddingStart(), pTop, view.getPaddingEnd(), pBottom);
                            } else {
                                final int pLeft =
                                        horiz >= 0 ? horiz : (left >= 0 ? left : view.getPaddingLeft());
                                final int pRight =
                                        horiz >= 0 ? horiz : (right >= 0 ? right : view.getPaddingRight());
                                view.setPadding(pLeft, pTop, pRight, pBottom);
                            }
                        }
                    } finally {
                        ta.recycle();
                    }
                }
            """;

    private static final String SAME_TYPED_VALUE_TEMPLATE =
            """

                private static boolean sameTypedValue(
                        final boolean hasA,
                        final TypedValue a,
                        final boolean hasB,
                        final TypedValue b) {
                    if (hasA != hasB) {
                        return false;
                    }
                    if (!hasA) {
                        return true;
                    }
                    if (a.type != b.type || a.resourceId != b.resourceId) {
                        return false;
                    }
                    if (a.type == TypedValue.TYPE_STRING) {
                        final String sa = a.string != null ? a.string.toString() : null;
                        final String sb = b.string != null ? b.string.toString() : null;
                        return Objects.equals(sa, sb);
                    }
                    return a.data == b.data;
                }
            """;

    private static final String HAS_STYLE_PADDING_TEMPLATE =
            """

                private static boolean hasStylePadding(
                        final Context context, final int styleResId) {
                    final int[] attrs;
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        attrs =
                                new int[] {
                                    android.R.attr.padding,
                                    android.R.attr.paddingLeft,
                                    android.R.attr.paddingTop,
                                    android.R.attr.paddingRight,
                                    android.R.attr.paddingBottom,
                                    android.R.attr.paddingStart,
                                    android.R.attr.paddingEnd,
                                    android.R.attr.paddingHorizontal,
                                    android.R.attr.paddingVertical,
                                };
                    } else {
                        attrs =
                                new int[] {
                                    android.R.attr.padding,
                                    android.R.attr.paddingLeft,
                                    android.R.attr.paddingTop,
                                    android.R.attr.paddingRight,
                                    android.R.attr.paddingBottom,
                                    android.R.attr.paddingStart,
                                    android.R.attr.paddingEnd,
                                };
                    }
                    final TypedArray ta = context.obtainStyledAttributes(styleResId, attrs);
                    try {
                        for (int i = 0; i < attrs.length; i++) {
                            if (ta.hasValue(i)) {
                                return true;
                            }
                        }
                        return false;
                    } finally {
                        ta.recycle();
                    }
                }
            """;

    private static final String EXISTING_PADDING_START_TEMPLATE =
            """

                private static int existingPaddingStart(
                        final View view, final Context context) {
                    if (view.isPaddingRelative()) {
                        return view.getPaddingStart();
                    }
                    return context.getResources().getConfiguration().getLayoutDirection()
                                    == View.LAYOUT_DIRECTION_RTL
                            ? view.getPaddingRight()
                            : view.getPaddingLeft();
                }
            """;

    private static final String EXISTING_PADDING_END_TEMPLATE =
            """

                private static int existingPaddingEnd(
                        final View view, final Context context) {
                    if (view.isPaddingRelative()) {
                        return view.getPaddingEnd();
                    }
                    return context.getResources().getConfiguration().getLayoutDirection()
                                    == View.LAYOUT_DIRECTION_RTL
                            ? view.getPaddingLeft()
                            : view.getPaddingRight();
                }
            """;

    private static final String APPLY_STYLE_GRAVITY_AND_WEIGHT_TEMPLATE =
            """

                private static void applyStyleGravityAndWeight(
                        final Context context, final int styleResId, final ViewGroup.LayoutParams lp) {
                    final int[] attrs = {
                        android.R.attr.layout_gravity,
                        android.R.attr.layout_weight,
                    };
                    final TypedArray ta = context.obtainStyledAttributes(styleResId, attrs);
                    try {
                        if (ta.hasValue(0)) {
                            final int gravity = ta.getInt(0, -1);
                            if (lp instanceof LinearLayout.LayoutParams) {
                                ((LinearLayout.LayoutParams) lp).gravity = gravity;
                            } else if (lp instanceof FrameLayout.LayoutParams) {
                                ((FrameLayout.LayoutParams) lp).gravity = gravity;
                            }
                        }
                        if (ta.hasValue(1) && lp instanceof LinearLayout.LayoutParams) {
                            ((LinearLayout.LayoutParams) lp).weight = ta.getFloat(1, 0f);
                        }
                    } finally {
                        ta.recycle();
                    }
                }
            """;

    private static final String APPLY_STYLE_LAYOUT_PARAMS_TEMPLATE =
            """

                private static void applyStyleLayoutParams(
                        final Context context, final int styleResId, final ViewGroup.LayoutParams lp) {
                    final int[] attrs;
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        attrs =
                                new int[] {
                                    android.R.attr.layout_gravity,
                                    android.R.attr.layout_margin,
                                    android.R.attr.layout_marginLeft,
                                    android.R.attr.layout_marginTop,
                                    android.R.attr.layout_marginRight,
                                    android.R.attr.layout_marginBottom,
                                    android.R.attr.layout_weight,
                                    android.R.attr.layout_marginStart,
                                    android.R.attr.layout_marginEnd,
                                    android.R.attr.layout_marginHorizontal,
                                    android.R.attr.layout_marginVertical,
                                };
                    } else {
                        attrs =
                                new int[] {
                                    android.R.attr.layout_gravity,
                                    android.R.attr.layout_margin,
                                    android.R.attr.layout_marginLeft,
                                    android.R.attr.layout_marginTop,
                                    android.R.attr.layout_marginRight,
                                    android.R.attr.layout_marginBottom,
                                    android.R.attr.layout_weight,
                                    android.R.attr.layout_marginStart,
                                    android.R.attr.layout_marginEnd,
                                };
                    }
                    final TypedArray ta = context.obtainStyledAttributes(styleResId, attrs);
                    try {
                        if (ta.hasValue(0)) {
                            final int gravity = ta.getInt(0, -1);
                            if (lp instanceof LinearLayout.LayoutParams) {
                                ((LinearLayout.LayoutParams) lp).gravity = gravity;
                            } else if (lp instanceof FrameLayout.LayoutParams) {
                                ((FrameLayout.LayoutParams) lp).gravity = gravity;
                            }
                        }
                        if (ta.hasValue(6) && lp instanceof LinearLayout.LayoutParams) {
                            ((LinearLayout.LayoutParams) lp).weight = ta.getFloat(6, 0f);
                        }
                        if (lp instanceof ViewGroup.MarginLayoutParams) {
                            final ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) lp;
                            final int margin = ta.getDimensionPixelSize(1, -1);
                            if (margin >= 0) {
                                mlp.setMargins(margin, margin, margin, margin);
                            } else {
                                final int horiz =
                                        attrs.length > 9 ? ta.getDimensionPixelSize(9, -1) : -1;
                                final int vert =
                                        attrs.length > 10 ? ta.getDimensionPixelSize(10, -1) : -1;
                                if (horiz >= 0) {
                                    mlp.leftMargin = horiz;
                                    mlp.rightMargin = horiz;
                                } else {
                                    if (ta.hasValue(2)) {
                                        mlp.leftMargin = ta.getDimensionPixelSize(2, 0);
                                    }
                                    if (ta.hasValue(4)) {
                                        mlp.rightMargin = ta.getDimensionPixelSize(4, 0);
                                    }
                                }
                                if (vert >= 0) {
                                    mlp.topMargin = vert;
                                    mlp.bottomMargin = vert;
                                } else {
                                    if (ta.hasValue(3)) {
                                        mlp.topMargin = ta.getDimensionPixelSize(3, 0);
                                    }
                                    if (ta.hasValue(5)) {
                                        mlp.bottomMargin = ta.getDimensionPixelSize(5, 0);
                                    }
                                }
                                if (ta.hasValue(7)) {
                                    mlp.setMarginStart(ta.getDimensionPixelSize(7, 0));
                                }
                                if (ta.hasValue(8)) {
                                    mlp.setMarginEnd(ta.getDimensionPixelSize(8, 0));
                                }
                            }
                        }
                    } finally {
                        ta.recycle();
                    }
                }
            """;

    private static final String DIMENSION_PX_TEMPLATE =
            """

                private static int $METHOD(final Context context, final float $PARAM) {
                    final float px =
                            TypedValue.applyDimension(
                                    $UNIT,
                                    $PARAM,
                                    context.getResources().getDisplayMetrics());
                    final int res = (int) (px >= 0f ? px + 0.5f : px - 0.5f);
                    if (res != 0) {
                        return res;
                    }
                    return $PARAM == 0f ? 0 : ($PARAM > 0f ? 1 : -1);
                }
            """;

    private static final String DIMENSION_FLOAT_TEMPLATE =
            """

                private static float $METHOD(final Context context, final float $PARAM) {
                    return TypedValue.applyDimension(
                            $UNIT, $PARAM, context.getResources().getDisplayMetrics());
                }
            """;

    private RuntimeHelperTemplates() {}

    static void appendFileHeader(
            final StringBuilder out, final String outputPackage, final TreeSet<String> imports) {
        out.append("// SPDX-License-Identifier: Apache-2.0\n");
        out.append("// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.\n\n");
        out.append("package ").append(outputPackage).append(";\n\n");
        for (final String imp : imports) {
            out.append("import ").append(imp).append(";\n");
        }
        out.append('\n');
    }

    static void appendRootLayoutParamsHelper(
            final StringBuilder out, final boolean rootNeedsMargins) {
        final String returnType =
                rootNeedsMargins ? "ViewGroup.MarginLayoutParams" : "ViewGroup.LayoutParams";
        out.append(ROOT_LAYOUT_PARAMS_TEMPLATE.replace("$RETURN_TYPE", returnType));
    }

    static void appendHelpers(
            final StringBuilder out,
            final boolean rootNeedsMargins,
            final Set<HelperId> resolvedHelpers) {
        appendRootLayoutParamsHelper(out, rootNeedsMargins);
        if (resolvedHelpers.contains(HelperId.CHILD_LAYOUT_PARAMS)) {
            out.append(CHILD_LAYOUT_PARAMS_TEMPLATE);
        }
        if (resolvedHelpers.contains(HelperId.APPLY_TEXT_DEF_STYLE_FALLBACK)) {
            DefStyleHelperTemplates.appendApplyTextDefStyleFallbackHelper(
                    out,
                    resolvedHelpers.contains(HelperId.TEXT_DEF_STYLE_COMPOUND_BUTTON),
                    resolvedHelpers.contains(HelperId.TEXT_DEF_STYLE_BUTTON_ANIMATOR));
        }
        if (resolvedHelpers.contains(HelperId.APPLY_IMAGE_BUTTON_DEF_STYLE_FALLBACK)) {
            DefStyleHelperTemplates.appendApplyImageButtonDefStyleFallbackHelper(out);
        }
        if (resolvedHelpers.contains(HelperId.APPLY_SCROLL_VIEW_DEF_STYLE_FALLBACK)) {
            DefStyleHelperTemplates.appendApplyScrollViewDefStyleFallbackHelper(out);
        }
        if (resolvedHelpers.contains(HelperId.CREATE_STYLED_PROGRESS_BAR)) {
            out.append(CREATE_STYLED_PROGRESS_BAR_TEMPLATE);
        }
        if (resolvedHelpers.contains(HelperId.APPLY_VIEW_STYLE_OVERRIDES)) {
            out.append(APPLY_VIEW_STYLE_OVERRIDES_TEMPLATE);
        }
        if (resolvedHelpers.contains(HelperId.SAME_TYPED_VALUE)) {
            out.append(SAME_TYPED_VALUE_TEMPLATE);
        }
        if (resolvedHelpers.contains(HelperId.HAS_STYLE_PADDING)) {
            out.append(HAS_STYLE_PADDING_TEMPLATE);
        }
        if (resolvedHelpers.contains(HelperId.EXISTING_PADDING_START)) {
            out.append(EXISTING_PADDING_START_TEMPLATE);
        }
        if (resolvedHelpers.contains(HelperId.EXISTING_PADDING_END)) {
            out.append(EXISTING_PADDING_END_TEMPLATE);
        }
        if (resolvedHelpers.contains(HelperId.RESOLVE_THEME_RES_ID)) {
            out.append(ColorAndThemeHelperTemplates.RESOLVE_THEME_RES_ID_TEMPLATE);
        }
        if (resolvedHelpers.contains(HelperId.RESOLVE_THEME_DIMEN_PX)) {
            out.append(ColorAndThemeHelperTemplates.RESOLVE_THEME_DIMEN_PX_TEMPLATE);
        }
        if (resolvedHelpers.contains(HelperId.RESOLVE_THEME_DIMEN_FLOAT)) {
            out.append(ColorAndThemeHelperTemplates.RESOLVE_THEME_DIMEN_FLOAT_TEMPLATE);
        }
        if (resolvedHelpers.contains(HelperId.RESOLVE_THEME_DRAWABLE)) {
            out.append(ColorAndThemeHelperTemplates.RESOLVE_THEME_DRAWABLE_TEMPLATE);
        }
        if (resolvedHelpers.contains(HelperId.APPLY_THEME_BACKGROUND)) {
            out.append(ColorAndThemeHelperTemplates.APPLY_THEME_BACKGROUND_TEMPLATE);
        }
        if (resolvedHelpers.contains(HelperId.APPLY_THEME_TEXT_COLOR)) {
            out.append(ColorAndThemeHelperTemplates.APPLY_THEME_TEXT_COLOR_TEMPLATE);
        }
        if (resolvedHelpers.contains(HelperId.APPLY_THEME_TEXT_APPEARANCE)) {
            out.append(ColorAndThemeHelperTemplates.APPLY_THEME_TEXT_APPEARANCE_TEMPLATE);
        }
        if (resolvedHelpers.contains(HelperId.APPLY_STYLE_GRAVITY_AND_WEIGHT)) {
            out.append(APPLY_STYLE_GRAVITY_AND_WEIGHT_TEMPLATE);
        }
        if (resolvedHelpers.contains(HelperId.APPLY_STYLE_LAYOUT_PARAMS)) {
            out.append(APPLY_STYLE_LAYOUT_PARAMS_TEMPLATE);
        }
        if (resolvedHelpers.contains(HelperId.DP_TO_PX)) {
            appendDimensionPxHelper(out, "dpToPx", "dp", "TypedValue.COMPLEX_UNIT_DIP");
        }
        if (resolvedHelpers.contains(HelperId.SP_TO_PX)) {
            appendDimensionPxHelper(out, "spToPx", "sp", "TypedValue.COMPLEX_UNIT_SP");
        }
        if (resolvedHelpers.contains(HelperId.DP_TO_PX_FLOAT)) {
            appendDimensionFloatHelper(out, "dpToPxFloat", "dp", "TypedValue.COMPLEX_UNIT_DIP");
        }
        if (resolvedHelpers.contains(HelperId.SP_TO_PX_FLOAT)) {
            appendDimensionFloatHelper(out, "spToPxFloat", "sp", "TypedValue.COMPLEX_UNIT_SP");
        }
        if (resolvedHelpers.contains(HelperId.APPLY_TEXT_COLOR)) {
            out.append(ColorAndThemeHelperTemplates.APPLY_TEXT_COLOR_TEMPLATE);
        }
        if (resolvedHelpers.contains(HelperId.RESOLVE_COLOR_STATE_LIST)) {
            out.append(ColorAndThemeHelperTemplates.RESOLVE_COLOR_STATE_LIST_TEMPLATE);
        }
        if (resolvedHelpers.contains(HelperId.RESOLVE_THEME_COLOR_STATE_LIST)) {
            out.append(ColorAndThemeHelperTemplates.RESOLVE_THEME_COLOR_STATE_LIST_TEMPLATE);
        }
        if (resolvedHelpers.contains(HelperId.PARSE_COLOR_STATE_LIST_XML)) {
            out.append(ColorAndThemeHelperTemplates.PARSE_COLOR_STATE_LIST_XML_TEMPLATE);
        }
        if (resolvedHelpers.contains(HelperId.APPLY_TEXT_APPEARANCE)) {
            TextAppearanceHelperTemplates.appendApplyTextAppearanceHelper(out);
        }
        if (resolvedHelpers.contains(HelperId.APPLY_DEFAULT_TEXT_SIZE)) {
            TextAppearanceHelperTemplates.appendApplyDefaultTextSizeHelper(out);
        }
        if (resolvedHelpers.contains(HelperId.APPLY_STYLE_TEXT_APPEARANCE_OVERRIDES)) {
            TextAppearanceHelperTemplates.appendApplyStyleTextAppearanceOverridesHelper(out);
        }
    }

    private static void appendDimensionPxHelper(
            final StringBuilder out,
            final String methodName,
            final String paramName,
            final String unitConstant) {
        out.append(
                DIMENSION_PX_TEMPLATE
                        .replace("$METHOD", methodName)
                        .replace("$PARAM", paramName)
                        .replace("$UNIT", unitConstant));
    }

    private static void appendDimensionFloatHelper(
            final StringBuilder out,
            final String methodName,
            final String paramName,
            final String unitConstant) {
        out.append(
                DIMENSION_FLOAT_TEMPLATE
                        .replace("$METHOD", methodName)
                        .replace("$PARAM", paramName)
                        .replace("$UNIT", unitConstant));
    }
}
