// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import java.util.Map;

/**
 * Stage 3 emitter for view construction, common {@code View} attributes, container attributes,
 * background/padding/foreground ordering, focus/TV attributes, and min/max dimensions.
 */
final class BaseViewEmitter {
    private BaseViewEmitter() {}

    static void emitConstructor(
            final JavaSourceWriter writer,
            final String varName,
            final String typeName,
            final ViewKind kind,
            final String styleExpr,
            final boolean styleIsDynamic) {
        if (kind == ViewKind.CUSTOM) {
            writer.line(
                    "        final "
                            + typeName
                            + " "
                            + varName
                            + " = new "
                            + typeName
                            + "(context, null);");
            return;
        }
        if (styleExpr == null) {
            writer.line(
                    "        final "
                            + typeName
                            + " "
                            + varName
                            + " = new "
                            + typeName
                            + "(context);");
            return;
        }
        if (kind.defStyleAttr == null) {
            final String init =
                    styleIsDynamic
                            ? styleExpr
                                    + " != 0 ? new "
                                    + typeName
                                    + "(context, null, 0, "
                                    + styleExpr
                                    + ") : new "
                                    + typeName
                                    + "(context)"
                            : "new " + typeName + "(context, null, 0, " + styleExpr + ")";
            writer.line("        final " + typeName + " " + varName + " = " + init + ";");
            return;
        }
        if (kind == ViewKind.PROGRESS_BAR) {
            writer.requireHelper(HelperId.CREATE_STYLED_PROGRESS_BAR);
            final String init =
                    styleIsDynamic
                            ? styleExpr
                                    + " != 0 ? createStyledProgressBar(context, "
                                    + styleExpr
                                    + ") : new ProgressBar(context)"
                            : "createStyledProgressBar(context, " + styleExpr + ")";
            writer.line("        final " + typeName + " " + varName + " = " + init + ";");
            return;
        }
        final String fallbackHelper;
        if (kind.isTextViewFamily()) {
            writer.requireHelper(HelperId.APPLY_TEXT_DEF_STYLE_FALLBACK);
            if (kind.isCompoundButton()) {
                writer.requireHelper(HelperId.TEXT_DEF_STYLE_COMPOUND_BUTTON);
            }
            if (kind == ViewKind.BUTTON) {
                writer.requireHelper(HelperId.TEXT_DEF_STYLE_BUTTON_ANIMATOR);
            }
            fallbackHelper = "applyTextDefStyleFallback";
        } else if (kind == ViewKind.IMAGE_BUTTON) {
            writer.requireHelper(HelperId.APPLY_IMAGE_BUTTON_DEF_STYLE_FALLBACK);
            fallbackHelper = "applyImageButtonDefStyleFallback";
        } else {
            writer.requireHelper(HelperId.APPLY_SCROLL_VIEW_DEF_STYLE_FALLBACK);
            fallbackHelper = "applyScrollViewDefStyleFallback";
        }
        final String fallbackCall =
                fallbackHelper
                        + "("
                        + varName
                        + ", context, "
                        + kind.defStyleAttr
                        + ", "
                        + styleExpr
                        + ");";
        if (styleIsDynamic) {
            writer.line("        final " + typeName + " " + varName + ";");
            writer.line("        if (" + styleExpr + " != 0) {");
            writer.line(
                    "            "
                            + varName
                            + " = new "
                            + typeName
                            + "(context, null, 0, "
                            + styleExpr
                            + ");");
            writer.line("            " + fallbackCall);
            writer.line("        } else {");
            writer.line("            " + varName + " = new " + typeName + "(context);");
            writer.line("        }");
        } else {
            writer.line(
                    "        final "
                            + typeName
                            + " "
                            + varName
                            + " = new "
                            + typeName
                            + "(context, null, 0, "
                            + styleExpr
                            + ");");
            writer.line("        " + fallbackCall);
        }
    }

    static void emitBaseAndContainerAttributes(
            final JavaSourceWriter writer,
            final String varName,
            final String tag,
            final ViewKind kind,
            final boolean hasStyle,
            final Boolean effectiveRtl,
            final Map<String, XmlAttribute> attrs,
            final String sourceName,
            final int line) {
        // 1. android:id & android:layoutDirection (early so relative padding/drawables see it)
        emitIdAttr(writer, varName, attrs, "id", "setId", sourceName, line);
        if (attrs.containsKey("layoutDirection")) {
            final String val = attrs.get("layoutDirection").getValue();
            final String dirExpr = AndroidAttributeTables.LAYOUT_DIRECTIONS.get(val);
            if (dirExpr == null) {
                throw ValueParser.invalidValue("android:layoutDirection", val, sourceName, line);
            }
            writer.call(varName, "setLayoutDirection", dirExpr);
        }

        // 2. Container / LinearLayout / ScrollView / gravity attributes
        if (kind.isContainer() || kind == ViewKind.CUSTOM) {
            emitBoolAttr(
                    writer, varName, attrs, "clipToPadding", "setClipToPadding", sourceName, line);
            emitBoolAttr(
                    writer, varName, attrs, "clipChildren", "setClipChildren", sourceName, line);
            if (attrs.containsKey("descendantFocusability")) {
                final String val = attrs.get("descendantFocusability").getValue();
                final String focusabilityExpr =
                        AndroidAttributeTables.DESCENDANT_FOCUSABILITIES.get(val);
                if (focusabilityExpr == null) {
                    throw ValueParser.invalidValue(
                            "android:descendantFocusability", val, sourceName, line);
                }
                writer.call(varName, "setDescendantFocusability", focusabilityExpr);
            }
            emitBoolAttr(
                    writer,
                    varName,
                    attrs,
                    "addStatesFromChildren",
                    "setAddStatesFromChildren",
                    sourceName,
                    line);
        }
        if (attrs.containsKey("orientation")) {
            final String val = attrs.get("orientation").getValue();
            final String orientationExpr;
            if ("horizontal".equals(val)) {
                orientationExpr = "LinearLayout.HORIZONTAL";
            } else if ("vertical".equals(val)) {
                orientationExpr = "LinearLayout.VERTICAL";
            } else {
                throw ValueParser.invalidValue("android:orientation", val, sourceName, line);
            }
            writer.call(varName, "setOrientation", orientationExpr);
        }
        if (attrs.containsKey("gravity")) {
            writer.call(
                    varName,
                    "setGravity",
                    writer.use(
                            ValueParser.parseGravity(
                                    attrs.get("gravity").getValue(), "gravity", sourceName, line)));
        }
        emitFloatAttr(writer, varName, attrs, "weightSum", "setWeightSum", sourceName, line);
        emitBoolAttr(
                writer, varName, attrs, "baselineAligned", "setBaselineAligned", sourceName, line);
        if (kind.isScrollView() || kind == ViewKind.CUSTOM) {
            emitBoolAttr(
                    writer, varName, attrs, "fillViewport", "setFillViewport", sourceName, line);
        }

        // 3. android:background (ALWAYS emitted BEFORE padding)
        if (attrs.containsKey("background")) {
            emitBackground(writer, varName, attrs.get("background").getValue(), sourceName, line);
        }

        // 4. android:padding*
        if (AndroidAttributeTables.hasAny(attrs, AndroidAttributeTables.PADDING_ATTRS)) {
            PaddingEmitter.emitPadding(
                    writer, varName, tag, kind, hasStyle, effectiveRtl, attrs, sourceName, line);
        }

        // 5. android:foreground & android:foregroundGravity (foreground ALWAYS before gravity)
        if (attrs.containsKey("foreground") || attrs.containsKey("foregroundGravity")) {
            emitForeground(
                    writer,
                    varName,
                    kind,
                    attrs.get("foreground"),
                    attrs.get("foregroundGravity"),
                    sourceName,
                    line);
        }

        // 6. Common View attributes
        emitCommonViewAttributes(writer, varName, kind, attrs, sourceName, line);
    }

    static void emitMaxDimensions(
            final JavaSourceWriter writer,
            final String varName,
            final ViewKind kind,
            final Map<String, XmlAttribute> attrs,
            final String sourceName,
            final int line) {
        if (!kind.isImageViewFamily() && !kind.isTextViewFamily() && kind != ViewKind.CUSTOM) {
            return;
        }
        if (attrs.containsKey("maxWidth")) {
            writer.call(
                    varName,
                    "setMaxWidth",
                    writer.use(
                            ValueParser.parseDimPx(
                                    attrs.get("maxWidth").getValue(),
                                    "maxWidth",
                                    false,
                                    sourceName,
                                    line)));
        }
        if (attrs.containsKey("maxHeight")) {
            writer.call(
                    varName,
                    "setMaxHeight",
                    writer.use(
                            ValueParser.parseDimPx(
                                    attrs.get("maxHeight").getValue(),
                                    "maxHeight",
                                    false,
                                    sourceName,
                                    line)));
        }
    }

    private static void emitCommonViewAttributes(
            final JavaSourceWriter writer,
            final String varName,
            final ViewKind kind,
            final Map<String, XmlAttribute> attrs,
            final String sourceName,
            final int line) {
        if (attrs.containsKey("visibility")) {
            final String val = attrs.get("visibility").getValue();
            final String visExpr;
            if ("visible".equals(val)) {
                visExpr = "View.VISIBLE";
            } else if ("invisible".equals(val)) {
                visExpr = "View.INVISIBLE";
            } else if ("gone".equals(val)) {
                visExpr = "View.GONE";
            } else {
                throw ValueParser.invalidValue("android:visibility", val, sourceName, line);
            }
            writer.call(varName, "setVisibility", visExpr);
        }
        if (attrs.containsKey("contentDescription")) {
            writer.call(
                    varName,
                    "setContentDescription",
                    writer.use(
                            ValueParser.parseCharSequenceExpr(
                                    attrs.get("contentDescription").getValue(),
                                    "contentDescription",
                                    sourceName,
                                    line)));
        }
        if (attrs.containsKey("importantForAccessibility")) {
            final String val = attrs.get("importantForAccessibility").getValue();
            final String a11yExpr;
            if ("auto".equals(val)) {
                a11yExpr = "View.IMPORTANT_FOR_ACCESSIBILITY_AUTO";
            } else if ("yes".equals(val)) {
                a11yExpr = "View.IMPORTANT_FOR_ACCESSIBILITY_YES";
            } else if ("no".equals(val)) {
                a11yExpr = "View.IMPORTANT_FOR_ACCESSIBILITY_NO";
            } else if ("noHideDescendants".equals(val)) {
                a11yExpr = "View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS";
            } else {
                throw ValueParser.invalidValue(
                        "android:importantForAccessibility", val, sourceName, line);
            }
            writer.call(varName, "setImportantForAccessibility", a11yExpr);
        }
        emitIdAttr(writer, varName, attrs, "labelFor", "setLabelFor", sourceName, line);
        if (attrs.containsKey("textAlignment")) {
            final String val = attrs.get("textAlignment").getValue();
            final String alignExpr = AndroidAttributeTables.TEXT_ALIGNMENTS.get(val);
            if (alignExpr == null) {
                throw ValueParser.invalidValue("android:textAlignment", val, sourceName, line);
            }
            writer.call(varName, "setTextAlignment", alignExpr);
        }
        emitFloatAttr(writer, varName, attrs, "alpha", "setAlpha", sourceName, line);
        if (attrs.containsKey("elevation")) {
            writer.call(
                    varName,
                    "setElevation",
                    writer.use(
                            ValueParser.parseDimFloat(
                                    attrs.get("elevation").getValue(),
                                    "elevation",
                                    false,
                                    sourceName,
                                    line)));
        }
        emitFloatAttr(writer, varName, attrs, "scaleX", "setScaleX", sourceName, line);
        emitFloatAttr(writer, varName, attrs, "scaleY", "setScaleY", sourceName, line);
        if (attrs.containsKey("transformPivotX")) {
            writer.call(
                    varName,
                    "setPivotX",
                    writer.use(
                            ValueParser.parseDimFloat(
                                    attrs.get("transformPivotX").getValue(),
                                    "transformPivotX",
                                    true,
                                    sourceName,
                                    line)));
        }
        if (attrs.containsKey("transformPivotY")) {
            writer.call(
                    varName,
                    "setPivotY",
                    writer.use(
                            ValueParser.parseDimFloat(
                                    attrs.get("transformPivotY").getValue(),
                                    "transformPivotY",
                                    true,
                                    sourceName,
                                    line)));
        }
        if (attrs.containsKey("stateListAnimator")) {
            emitStateListAnimator(
                    writer, varName, attrs.get("stateListAnimator").getValue(), sourceName, line);
        }
        if (attrs.containsKey("minWidth")) {
            emitMinDimension(
                    writer,
                    varName,
                    kind,
                    attrs.get("minWidth").getValue(),
                    true,
                    sourceName,
                    line);
        }
        if (attrs.containsKey("minHeight")) {
            emitMinDimension(
                    writer,
                    varName,
                    kind,
                    attrs.get("minHeight").getValue(),
                    false,
                    sourceName,
                    line);
        }
        emitBoolAttr(writer, varName, attrs, "clickable", "setClickable", sourceName, line);
        emitBoolAttr(writer, varName, attrs, "longClickable", "setLongClickable", sourceName, line);
        emitBoolAttr(writer, varName, attrs, "enabled", "setEnabled", sourceName, line);
        if (attrs.containsKey("focusable")) {
            final String val = attrs.get("focusable").getValue();
            if ("auto".equals(val)) {
                throw LayoutCompilationException.unsupported(
                        sourceName,
                        line,
                        "Unsupported android:focusable value 'auto' (requires API 26+).");
            }
            writer.call(
                    varName,
                    "setFocusable",
                    writer.use(ValueParser.parseBooleanExpr(val, "focusable", sourceName, line)));
        }
        emitBoolAttr(
                writer,
                varName,
                attrs,
                "focusableInTouchMode",
                "setFocusableInTouchMode",
                sourceName,
                line);
        emitIdAttr(writer, varName, attrs, "nextFocusLeft", "setNextFocusLeftId", sourceName, line);
        emitIdAttr(
                writer, varName, attrs, "nextFocusRight", "setNextFocusRightId", sourceName, line);
        emitIdAttr(writer, varName, attrs, "nextFocusUp", "setNextFocusUpId", sourceName, line);
        emitIdAttr(writer, varName, attrs, "nextFocusDown", "setNextFocusDownId", sourceName, line);
        emitIdAttr(
                writer,
                varName,
                attrs,
                "nextFocusForward",
                "setNextFocusForwardId",
                sourceName,
                line);
        emitBoolAttr(
                writer,
                varName,
                attrs,
                "duplicateParentState",
                "setDuplicateParentStateEnabled",
                sourceName,
                line);
        if (attrs.containsKey("tag")) {
            writer.call(
                    varName,
                    "setTag",
                    writer.use(
                            ValueParser.parseTagExpr(
                                    attrs.get("tag").getValue(), sourceName, line)));
        }
    }

    private static void emitBoolAttr(
            final JavaSourceWriter writer,
            final String varName,
            final Map<String, XmlAttribute> attrs,
            final String attrName,
            final String setter,
            final String sourceName,
            final int line) {
        if (attrs.containsKey(attrName)) {
            writer.call(
                    varName,
                    setter,
                    writer.use(
                            ValueParser.parseBooleanExpr(
                                    attrs.get(attrName).getValue(), attrName, sourceName, line)));
        }
    }

    private static void emitFloatAttr(
            final JavaSourceWriter writer,
            final String varName,
            final Map<String, XmlAttribute> attrs,
            final String attrName,
            final String setter,
            final String sourceName,
            final int line) {
        if (attrs.containsKey(attrName)) {
            writer.call(
                    varName,
                    setter,
                    ValueParser.parseFloatLiteral(
                            attrs.get(attrName).getValue(), attrName, sourceName, line));
        }
    }

    private static void emitIdAttr(
            final JavaSourceWriter writer,
            final String varName,
            final Map<String, XmlAttribute> attrs,
            final String attrName,
            final String setter,
            final String sourceName,
            final int line) {
        if (attrs.containsKey(attrName)) {
            writer.call(
                    varName,
                    setter,
                    writer.use(
                            ValueParser.parseIdRef(
                                    attrs.get(attrName).getValue(), attrName, sourceName, line)));
        }
    }

    private static void emitStateListAnimator(
            final JavaSourceWriter writer,
            final String varName,
            final String rawValue,
            final String sourceName,
            final int line) {
        final String value = rawValue.trim();
        if ("@null".equals(value)) {
            writer.call(varName, "setStateListAnimator", "null");
            return;
        }
        final ValueParser.ResourceRef animatorRef =
                ValueParser.parseResourceRef(value, "animator", null, null);
        if (animatorRef != null) {
            writer.addImport("android.animation.AnimatorInflater");
            writer.call(
                    varName,
                    "setStateListAnimator",
                    "AnimatorInflater.loadStateListAnimator(context, "
                            + writer.use(animatorRef)
                            + ")");
            return;
        }
        throw ValueParser.invalidValue("android:stateListAnimator", rawValue, sourceName, line);
    }

    private static void emitMinDimension(
            final JavaSourceWriter writer,
            final String varName,
            final ViewKind kind,
            final String rawValue,
            final boolean isWidth,
            final String sourceName,
            final int line) {
        final String attrName = isWidth ? "minWidth" : "minHeight";
        if (kind == ViewKind.PROGRESS_BAR) {
            throw LayoutCompilationException.unsupported(
                    sourceName,
                    line,
                    "Unsupported attribute 'android:"
                            + attrName
                            + "' on ProgressBar (requires API 29+).");
        }
        final String viewSetter = isWidth ? "setMinimumWidth" : "setMinimumHeight";
        final String widgetSetter = isWidth ? "setMinWidth" : "setMinHeight";
        final String localSuffix = isWidth ? "MinWidth" : "MinHeight";
        final String dimExpr =
                writer.use(ValueParser.parseDimPx(rawValue, attrName, false, sourceName, line));
        if (kind.isTextViewFamily()) {
            final String val =
                    ValueParser.isNonTrivialExpr(dimExpr)
                            ? writer.emitLocalIntIndented(
                                    "        ", varName + localSuffix, dimExpr)
                            : dimExpr;
            writer.call(varName, viewSetter, val);
            writer.call(varName, widgetSetter, val);
        } else if (kind == ViewKind.CUSTOM) {
            final String val =
                    ValueParser.isNonTrivialExpr(dimExpr)
                            ? writer.emitLocalIntIndented(
                                    "        ", varName + localSuffix, dimExpr)
                            : dimExpr;
            final String viewAlias = varName + localSuffix + "View";
            writer.addImport("android.widget.TextView");
            writer.line("        final View " + viewAlias + " = " + varName + ";");
            writer.call(viewAlias, viewSetter, val);
            writer.line("        if (" + viewAlias + " instanceof TextView) {");
            writer.line(
                    "            ((TextView) "
                            + viewAlias
                            + ")."
                            + widgetSetter
                            + "("
                            + val
                            + ");");
            writer.line("        }");
        } else {
            writer.call(varName, viewSetter, dimExpr);
        }
    }

    private static void emitForeground(
            final JavaSourceWriter writer,
            final String varName,
            final ViewKind kind,
            final XmlAttribute fgAttr,
            final XmlAttribute fgGravAttr,
            final String sourceName,
            final int line) {
        final String fgExpr =
                fgAttr != null
                        ? writer.use(
                                ValueParser.parseDrawableExpr(
                                        fgAttr.getValue(), "foreground", sourceName, line))
                        : null;
        final String fgGravExpr =
                fgGravAttr != null
                        ? writer.use(
                                ValueParser.parseForegroundGravity(
                                        fgGravAttr.getValue(), sourceName, line))
                        : null;

        if (kind.isFrameLayout()) {
            if (fgExpr != null) {
                writer.call(varName, "setForeground", fgExpr);
            }
            if (fgGravExpr != null) {
                writer.call(varName, "setForegroundGravity", fgGravExpr);
            }
            return;
        }

        writer.addImport("android.os.Build");
        if (kind == ViewKind.CUSTOM) {
            final String viewAlias = varName + "ForegroundView";
            writer.line("        final View " + viewAlias + " = " + varName + ";");
            writer.line("        if (" + viewAlias + " instanceof FrameLayout) {");
            if (fgExpr != null) {
                writer.line(
                        "            ((FrameLayout) "
                                + viewAlias
                                + ").setForeground("
                                + fgExpr
                                + ");");
            }
            if (fgGravExpr != null) {
                writer.line(
                        "            ((FrameLayout) "
                                + viewAlias
                                + ").setForegroundGravity("
                                + fgGravExpr
                                + ");");
            }
            writer.line("        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {");
            if (fgExpr != null) {
                writer.call("            ", viewAlias, "setForeground", fgExpr);
            }
            if (fgGravExpr != null) {
                writer.call("            ", viewAlias, "setForegroundGravity", fgGravExpr);
            }
            writer.line("        }");
            return;
        }

        writer.line("        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {");
        if (fgExpr != null) {
            writer.call("            ", varName, "setForeground", fgExpr);
        }
        if (fgGravExpr != null) {
            writer.call("            ", varName, "setForegroundGravity", fgGravExpr);
        }
        writer.line("        }");
    }

    private static void emitBackground(
            final JavaSourceWriter writer,
            final String varName,
            final String value,
            final String sourceName,
            final int line) {
        if ("@null".equals(value)) {
            writer.call(varName, "setBackground", "null");
            return;
        }
        if (value.startsWith("#")) {
            writer.call(
                    varName,
                    "setBackgroundColor",
                    ValueParser.parseHexColor(value, "android:background", sourceName, line));
            return;
        }
        final ValueParser.ResourceRef themeRef = ValueParser.parseThemeAttrRef(value);
        if (themeRef != null) {
            writer.requireHelper(HelperId.APPLY_THEME_BACKGROUND);
            writer.line(
                    "        applyThemeBackground("
                            + varName
                            + ", context, "
                            + writer.use(themeRef)
                            + ");");
            return;
        }
        final ValueParser.ResourceRef drawableRef =
                ValueParser.parseResourceRef(value, "drawable", "color", null);
        if (drawableRef != null) {
            writer.call(varName, "setBackgroundResource", writer.use(drawableRef));
            return;
        }
        throw ValueParser.invalidValue("android:background", value, sourceName, line);
    }
}
