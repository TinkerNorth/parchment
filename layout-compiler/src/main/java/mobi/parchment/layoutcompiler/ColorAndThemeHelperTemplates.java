// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

/**
 * Java 17 text-block templates for theme attribute resolution ({@code ?attr/...}) and API 21–22
 * {@code ColorStateList} XML selector parsing helpers.
 */
final class ColorAndThemeHelperTemplates {
    static final String RESOLVE_THEME_RES_ID_TEMPLATE =
            """

                private static int resolveThemeResId(
                        final Context context, final int attrResId) {
                    final TypedValue tv = new TypedValue();
                    if (context.getTheme() != null
                            && context.getTheme().resolveAttribute(attrResId, tv, true)) {
                        return tv.resourceId;
                    }
                    return 0;
                }
            """;

    static final String RESOLVE_THEME_DIMEN_PX_TEMPLATE =
            """

                private static int resolveThemeDimenPx(
                        final Context context, final int attrResId, final int defaultValue) {
                    final TypedValue tv = new TypedValue();
                    if (context.getTheme() != null
                            && context.getTheme().resolveAttribute(attrResId, tv, true)
                            && tv.type == TypedValue.TYPE_DIMENSION) {
                        return TypedValue.complexToDimensionPixelSize(
                                tv.data, context.getResources().getDisplayMetrics());
                    }
                    return defaultValue;
                }
            """;

    static final String RESOLVE_THEME_DIMEN_FLOAT_TEMPLATE =
            """

                private static float resolveThemeDimenFloat(
                        final Context context, final int attrResId) {
                    final TypedValue tv = new TypedValue();
                    if (context.getTheme() != null
                            && context.getTheme().resolveAttribute(attrResId, tv, true)
                            && tv.type == TypedValue.TYPE_DIMENSION) {
                        return TypedValue.complexToDimension(
                                tv.data, context.getResources().getDisplayMetrics());
                    }
                    return 0f;
                }
            """;

    static final String RESOLVE_THEME_DRAWABLE_TEMPLATE =
            """

                private static Drawable resolveThemeDrawable(
                        final Context context, final int attrResId) {
                    final TypedValue tv = new TypedValue();
                    if (context.getTheme() != null
                            && context.getTheme().resolveAttribute(attrResId, tv, true)) {
                        if (tv.type >= TypedValue.TYPE_FIRST_COLOR_INT
                                && tv.type <= TypedValue.TYPE_LAST_COLOR_INT) {
                            return new ColorDrawable(tv.data);
                        }
                        if (tv.resourceId != 0) {
                            return context.getDrawable(tv.resourceId);
                        }
                    }
                    return null;
                }
            """;

    static final String APPLY_THEME_BACKGROUND_TEMPLATE =
            """

                private static void applyThemeBackground(
                        final View view, final Context context, final int attrResId) {
                    final TypedValue tv = new TypedValue();
                    if (context.getTheme() != null
                            && context.getTheme().resolveAttribute(attrResId, tv, true)) {
                        if (tv.type >= TypedValue.TYPE_FIRST_COLOR_INT
                                && tv.type <= TypedValue.TYPE_LAST_COLOR_INT) {
                            view.setBackgroundColor(tv.data);
                        } else if (tv.resourceId != 0) {
                            view.setBackgroundResource(tv.resourceId);
                        } else if (tv.type == TypedValue.TYPE_NULL) {
                            view.setBackground(null);
                        }
                    }
                }
            """;

    static final String APPLY_THEME_TEXT_COLOR_TEMPLATE =
            """

                private static void applyThemeTextColor(
                        final TextView view, final Context context, final int attrResId) {
                    final TypedValue tv = new TypedValue();
                    if (context.getTheme() != null
                            && context.getTheme().resolveAttribute(attrResId, tv, true)) {
                        if (tv.type >= TypedValue.TYPE_FIRST_COLOR_INT
                                && tv.type <= TypedValue.TYPE_LAST_COLOR_INT) {
                            view.setTextColor(tv.data);
                        } else if (tv.resourceId != 0) {
                            applyTextColor(view, context, tv.resourceId);
                        }
                    }
                }
            """;

    static final String APPLY_THEME_TEXT_APPEARANCE_TEMPLATE =
            """

                private static void applyThemeTextAppearance(
                        final TextView view, final Context context, final int attrResId) {
                    final int styleResId = resolveThemeResId(context, attrResId);
                    if (styleResId != 0) {
                        applyTextAppearance(view, context, styleResId);
                    }
                }
            """;

    static final String APPLY_TEXT_COLOR_TEMPLATE =
            """

                private static void applyTextColor(
                        final TextView view, final Context context, final int colorResId) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        view.setTextColor(context.getColorStateList(colorResId));
                        return;
                    }
                    final TypedValue value = new TypedValue();
                    context.getResources().getValue(colorResId, value, true);
                    if (value.type >= TypedValue.TYPE_FIRST_COLOR_INT
                            && value.type <= TypedValue.TYPE_LAST_COLOR_INT) {
                        view.setTextColor(value.data);
                        return;
                    }
                    if (value.type == TypedValue.TYPE_STRING) {
                        final ColorStateList selector = parseColorStateListXml(context, colorResId);
                        if (selector != null) {
                            view.setTextColor(selector);
                        }
                    }
                }
            """;

    static final String RESOLVE_COLOR_STATE_LIST_TEMPLATE =
            """

                private static ColorStateList resolveColorStateList(
                        final Context context, final int colorResId) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        return context.getColorStateList(colorResId);
                    }
                    final TypedValue value = new TypedValue();
                    context.getResources().getValue(colorResId, value, true);
                    if (value.type >= TypedValue.TYPE_FIRST_COLOR_INT
                            && value.type <= TypedValue.TYPE_LAST_COLOR_INT) {
                        return ColorStateList.valueOf(value.data);
                    }
                    if (value.type == TypedValue.TYPE_STRING) {
                        return parseColorStateListXml(context, colorResId);
                    }
                    return null;
                }
            """;

    static final String RESOLVE_THEME_COLOR_STATE_LIST_TEMPLATE =
            """

                private static ColorStateList resolveThemeColorStateList(
                        final Context context, final int attrResId) {
                    final TypedValue tv = new TypedValue();
                    if (context.getTheme() != null
                            && context.getTheme().resolveAttribute(attrResId, tv, true)) {
                        if (tv.type >= TypedValue.TYPE_FIRST_COLOR_INT
                                && tv.type <= TypedValue.TYPE_LAST_COLOR_INT) {
                            return ColorStateList.valueOf(tv.data);
                        }
                        if (tv.resourceId != 0) {
                            return resolveColorStateList(context, tv.resourceId);
                        }
                    }
                    return null;
                }
            """;

    static final String PARSE_COLOR_STATE_LIST_XML_TEMPLATE =
            """

                private static ColorStateList parseColorStateListXml(
                        final Context context, final int colorResId) {
                    final XmlResourceParser parser = context.getResources().getXml(colorResId);
                    try {
                        int eventType = parser.next();
                        while (eventType != XmlPullParser.START_TAG
                                && eventType != XmlPullParser.END_DOCUMENT) {
                            eventType = parser.next();
                        }
                        if (eventType != XmlPullParser.START_TAG || !"selector".equals(parser.getName())) {
                            return null;
                        }
                        final int innerDepth = parser.getDepth() + 1;
                        final int[] itemAttrs = {android.R.attr.color, android.R.attr.alpha};
                        final List<int[]> stateList = new ArrayList<>();
                        final List<Integer> colorList = new ArrayList<>();
                        final AttributeSet attrs = Xml.asAttributeSet(parser);
                        while ((eventType = parser.next()) != XmlPullParser.END_DOCUMENT) {
                            final int depth = parser.getDepth();
                            if (depth < innerDepth && eventType == XmlPullParser.END_TAG) {
                                break;
                            }
                            if (eventType != XmlPullParser.START_TAG
                                    || depth > innerDepth
                                    || !"item".equals(parser.getName())) {
                                continue;
                            }
                            final int baseColor;
                            final float alphaMod;
                            final TypedArray ta = context.obtainStyledAttributes(attrs, itemAttrs);
                            try {
                                baseColor = ta.getColor(0, Color.MAGENTA);
                                alphaMod = ta.getFloat(1, 1.0f);
                            } finally {
                                ta.recycle();
                            }
                            final int modulatedAlpha =
                                    Math.max(0, Math.min(255, Math.round(Color.alpha(baseColor) * alphaMod)));
                            final int color = (baseColor & 0x00FFFFFF) | (modulatedAlpha << 24);
                            final int attrCount = attrs.getAttributeCount();
                            final int[] stateSpec = new int[attrCount];
                            int specIndex = 0;
                            for (int i = 0; i < attrCount; i++) {
                                final int attrNameRes = attrs.getAttributeNameResource(i);
                                if (attrNameRes == 0
                                        || attrNameRes == android.R.attr.color
                                        || attrNameRes == android.R.attr.alpha) {
                                    continue;
                                }
                                stateSpec[specIndex++] =
                                        attrs.getAttributeBooleanValue(i, false) ? attrNameRes : -attrNameRes;
                            }
                            stateList.add(StateSet.trimStateSet(stateSpec, specIndex));
                            colorList.add(color);
                        }
                        if (colorList.isEmpty()) {
                            return null;
                        }
                        final int size = colorList.size();
                        final int[][] states = new int[size][];
                        final int[] colors = new int[size];
                        for (int i = 0; i < size; i++) {
                            states[i] = stateList.get(i);
                            colors[i] = colorList.get(i);
                        }
                        return new ColorStateList(states, colors);
                    } catch (final IOException | XmlPullParserException ex) {
                        throw new IllegalStateException(
                                "Failed to inflate ColorStateList resource 0x"
                                        + Integer.toHexString(colorResId),
                                ex);
                    } finally {
                        parser.close();
                    }
                }
            """;

    private ColorAndThemeHelperTemplates() {}
}
