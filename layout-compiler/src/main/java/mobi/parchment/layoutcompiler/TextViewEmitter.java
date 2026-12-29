// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import java.util.Map;

/**
 * Stage 3 emitter for {@code TextView}, {@code Button}, {@code CheckBox}, {@code RadioButton}, and
 * {@code EditText} attributes in exact AOSP {@code TextView} constructor order.
 */
final class TextViewEmitter {
    private TextViewEmitter() {}

    static void emit(
            final JavaSourceWriter writer,
            final String varName,
            final String tag,
            final ViewKind kind,
            final String resolvedStyleExpr,
            final boolean styleIsDynamic,
            final Map<String, XmlAttribute> attrs,
            final String sourceName,
            final int line) {
        if (!kind.isTextViewFamily() && kind != ViewKind.CUSTOM) {
            return;
        }
        final boolean hasStyle = resolvedStyleExpr != null;

        // Exact AOSP TextView constructor order:
        // textAppearance -> textColor/textSize -> inputType/imeOptions/selectAllOnFocus ->
        // typeface -> letterSpacing/includeFontPadding/lineSpacing -> maxEms/ems/minEms ->
        // compound drawables -> allCaps(false) -> singleLine(false) -> maxLines/minLines/lines
        // -> singleLine(true) -> ellipsize -> allCaps(true) -> text/hint.
        final ValueParser.StyleRef textAppearanceRef =
                emitTextAppearance(
                        writer,
                        varName,
                        hasStyle,
                        resolvedStyleExpr,
                        styleIsDynamic,
                        attrs,
                        sourceName,
                        line);

        if (attrs.containsKey("textColor")) {
            emitTextColor(writer, varName, attrs.get("textColor").getValue(), sourceName, line);
        }
        if (attrs.containsKey("textSize")) {
            emitTextSize(
                    writer,
                    varName,
                    kind,
                    resolvedStyleExpr,
                    textAppearanceRef,
                    attrs.get("textSize").getValue(),
                    sourceName,
                    line);
        }
        if (kind.isEditableText() || kind == ViewKind.CUSTOM) {
            if (attrs.containsKey("inputType")) {
                writer.call(
                        varName,
                        "setInputType",
                        writer.use(
                                ValueParser.parseInputType(
                                        attrs.get("inputType").getValue(), sourceName, line)));
            }
            if (attrs.containsKey("imeOptions")) {
                writer.call(
                        varName,
                        "setImeOptions",
                        writer.use(
                                ValueParser.parseImeOptions(
                                        attrs.get("imeOptions").getValue(), sourceName, line)));
            }
            if (attrs.containsKey("selectAllOnFocus")) {
                writer.call(
                        varName,
                        "setSelectAllOnFocus",
                        writer.use(
                                ValueParser.parseBooleanExpr(
                                        attrs.get("selectAllOnFocus").getValue(),
                                        "selectAllOnFocus",
                                        sourceName,
                                        line)));
            }
        }
        if (attrs.containsKey("fontFamily") || attrs.containsKey("textStyle")) {
            emitTypeface(
                    writer,
                    varName,
                    attrs.get("fontFamily"),
                    attrs.get("textStyle"),
                    sourceName,
                    line);
        }
        if (attrs.containsKey("letterSpacing")) {
            writer.call(
                    varName,
                    "setLetterSpacing",
                    ValueParser.parseFloatLiteral(
                            attrs.get("letterSpacing").getValue(),
                            "letterSpacing",
                            sourceName,
                            line));
        }
        if (attrs.containsKey("includeFontPadding")) {
            writer.call(
                    varName,
                    "setIncludeFontPadding",
                    writer.use(
                            ValueParser.parseBooleanExpr(
                                    attrs.get("includeFontPadding").getValue(),
                                    "includeFontPadding",
                                    sourceName,
                                    line)));
        }
        if (attrs.containsKey("lineSpacingExtra") || attrs.containsKey("lineSpacingMultiplier")) {
            final String extraExpr =
                    attrs.containsKey("lineSpacingExtra")
                            ? writer.use(
                                    ValueParser.parseDimPx(
                                            attrs.get("lineSpacingExtra").getValue(),
                                            "lineSpacingExtra",
                                            true,
                                            sourceName,
                                            line))
                            : varName + ".getLineSpacingExtra()";
            final String multExpr =
                    attrs.containsKey("lineSpacingMultiplier")
                            ? ValueParser.parseFloatLiteral(
                                    attrs.get("lineSpacingMultiplier").getValue(),
                                    "lineSpacingMultiplier",
                                    sourceName,
                                    line)
                            : varName + ".getLineSpacingMultiplier()";
            writer.call(varName, "setLineSpacing", extraExpr + ", " + multExpr);
        }

        // Exact AOSP TextView constructor order: setMaxEms -> setEms -> setMinEms
        emitNonNegIntAttr(writer, varName, attrs, "maxEms", "setMaxEms", sourceName, line);
        emitNonNegIntAttr(writer, varName, attrs, "ems", "setEms", sourceName, line);
        emitNonNegIntAttr(writer, varName, attrs, "minEms", "setMinEms", sourceName, line);

        if (AndroidAttributeTables.hasAny(attrs, AndroidAttributeTables.COMPOUND_DRAWABLE_ATTRS)) {
            emitCompoundDrawables(writer, varName, tag, kind, hasStyle, attrs, sourceName, line);
        }
        if (attrs.containsKey("drawablePadding")) {
            writer.call(
                    varName,
                    "setCompoundDrawablePadding",
                    writer.use(
                            ValueParser.parseDimPx(
                                    attrs.get("drawablePadding").getValue(),
                                    "drawablePadding",
                                    true,
                                    sourceName,
                                    line)));
        }

        final ValueParser.BoolExpr allCaps =
                attrs.containsKey("textAllCaps")
                        ? ValueParser.parseBooleanExpr(
                                attrs.get("textAllCaps").getValue(),
                                "textAllCaps",
                                sourceName,
                                line)
                        : null;
        final String allCapsVar =
                emitDeferredFalseBool(writer, varName, allCaps, "AllCaps", "setAllCaps");

        final ValueParser.BoolExpr singleLine =
                attrs.containsKey("singleLine")
                        ? ValueParser.parseBooleanExpr(
                                attrs.get("singleLine").getValue(), "singleLine", sourceName, line)
                        : null;
        final String singleLineVar =
                emitDeferredFalseBool(writer, varName, singleLine, "SingleLine", "setSingleLine");

        emitNonNegIntAttr(writer, varName, attrs, "maxLines", "setMaxLines", sourceName, line);
        emitNonNegIntAttr(writer, varName, attrs, "minLines", "setMinLines", sourceName, line);
        emitNonNegIntAttr(writer, varName, attrs, "lines", "setLines", sourceName, line);

        emitDeferredTrueBool(writer, varName, singleLine, singleLineVar, "setSingleLine");
        emitEllipsize(writer, varName, kind, attrs, singleLine, singleLineVar, sourceName, line);
        emitDeferredTrueBool(writer, varName, allCaps, allCapsVar, "setAllCaps");

        if (attrs.containsKey("text")) {
            emitTextOrHint(
                    writer,
                    varName,
                    "setText",
                    attrs.get("text").getValue(),
                    "text",
                    sourceName,
                    line);
        }
        if (attrs.containsKey("hint")) {
            emitTextOrHint(
                    writer,
                    varName,
                    "setHint",
                    attrs.get("hint").getValue(),
                    "hint",
                    sourceName,
                    line);
        }
    }

    private static ValueParser.StyleRef emitTextAppearance(
            final JavaSourceWriter writer,
            final String varName,
            final boolean hasStyle,
            final String resolvedStyleExpr,
            final boolean styleIsDynamic,
            final Map<String, XmlAttribute> attrs,
            final String sourceName,
            final int line) {
        if (!attrs.containsKey("textAppearance")) {
            return null;
        }
        final ValueParser.StyleRef ref =
                writer.use(
                        ValueParser.parseStyleRef(
                                attrs.get("textAppearance").getValue(),
                                "textAppearance",
                                sourceName,
                                line));
        final String styleTypefaceVar = hasStyle ? varName + "StyleTypeface" : null;
        if (hasStyle) {
            writer.addImport("android.graphics.Typeface");
            writer.line(
                    "        final Typeface "
                            + styleTypefaceVar
                            + " = "
                            + varName
                            + ".getTypeface();");
        }
        if (ref.isThemeAttr()) {
            writer.requireHelper(HelperId.APPLY_THEME_TEXT_APPEARANCE);
            writer.line(
                    "        applyThemeTextAppearance("
                            + varName
                            + ", context, "
                            + ref.code()
                            + ");");
        } else {
            writer.requireHelper(HelperId.APPLY_TEXT_APPEARANCE);
            writer.line(
                    "        applyTextAppearance(" + varName + ", context, " + ref.code() + ");");
        }
        if (hasStyle) {
            writer.requireHelper(HelperId.APPLY_STYLE_TEXT_APPEARANCE_OVERRIDES);
            final boolean applyStyleTextSize = !attrs.containsKey("textSize");
            final String overrideCall =
                    "applyStyleTextAppearanceOverrides("
                            + varName
                            + ", context, "
                            + resolvedStyleExpr
                            + ", "
                            + styleTypefaceVar
                            + ", "
                            + applyStyleTextSize
                            + ");";
            if (styleIsDynamic) {
                writer.line("        if (" + resolvedStyleExpr + " != 0) {");
                writer.line("            " + overrideCall);
                writer.line("        }");
            } else {
                writer.line("        " + overrideCall);
            }
        }
        return ref;
    }

    private static void emitNonNegIntAttr(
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
                            ValueParser.parseNonNegativeIntExpr(
                                    attrs.get(attrName).getValue(), attrName, sourceName, line)));
        }
    }

    private static String emitDeferredFalseBool(
            final JavaSourceWriter writer,
            final String varName,
            final ValueParser.BoolExpr expr,
            final String varSuffix,
            final String setter) {
        if (expr == null) {
            return null;
        }
        if (expr.literal() == null) {
            final String localVar = varName + varSuffix;
            writer.line("        final boolean " + localVar + " = " + writer.use(expr) + ";");
            writer.line("        if (!" + localVar + ") {");
            writer.call("            ", varName, setter, "false");
            writer.line("        }");
            return localVar;
        }
        if (Boolean.FALSE.equals(expr.literal())) {
            writer.call(varName, setter, "false");
        }
        return null;
    }

    private static void emitDeferredTrueBool(
            final JavaSourceWriter writer,
            final String varName,
            final ValueParser.BoolExpr expr,
            final String localVar,
            final String setter) {
        if (localVar != null) {
            writer.line("        if (" + localVar + ") {");
            writer.call("            ", varName, setter, "true");
            writer.line("        }");
        } else if (expr != null && Boolean.TRUE.equals(expr.literal())) {
            writer.call(varName, setter, "true");
        }
    }

    private static void emitEllipsize(
            final JavaSourceWriter writer,
            final String varName,
            final ViewKind kind,
            final Map<String, XmlAttribute> attrs,
            final ValueParser.BoolExpr singleLine,
            final String singleLineVar,
            final String sourceName,
            final int line) {
        if (attrs.containsKey("ellipsize")) {
            final String val = attrs.get("ellipsize").getValue();
            if ("none".equals(val)) {
                writer.call(varName, "setEllipsize", "null");
            } else {
                final String mode = AndroidAttributeTables.ELLIPSIZE_MODES.get(val);
                if (mode == null) {
                    throw ValueParser.invalidValue("android:ellipsize", val, sourceName, line);
                }
                writer.addImport("android.text.TextUtils");
                writer.call(varName, "setEllipsize", "TextUtils.TruncateAt." + mode);
            }
            return;
        }
        if (kind == ViewKind.EDIT_TEXT) {
            return;
        }
        if (singleLineVar != null) {
            writer.addImport("android.text.TextUtils");
            if (kind == ViewKind.CUSTOM) {
                writer.addImport("android.widget.EditText");
                final String viewAlias = varName + "SingleLineView";
                writer.line("        final View " + viewAlias + " = " + varName + ";");
                writer.line(
                        "        if ("
                                + singleLineVar
                                + " && !("
                                + viewAlias
                                + " instanceof EditText)) {");
                writer.call("            ", varName, "setEllipsize", "TextUtils.TruncateAt.END");
                writer.line("        }");
            } else {
                writer.line("        if (" + singleLineVar + ") {");
                writer.call("            ", varName, "setEllipsize", "TextUtils.TruncateAt.END");
                writer.line("        }");
            }
        } else if (singleLine != null && Boolean.TRUE.equals(singleLine.literal())) {
            writer.addImport("android.text.TextUtils");
            if (kind == ViewKind.CUSTOM) {
                writer.addImport("android.widget.EditText");
                final String viewAlias = varName + "SingleLineView";
                writer.line("        final View " + viewAlias + " = " + varName + ";");
                writer.line("        if (!(" + viewAlias + " instanceof EditText)) {");
                writer.call("            ", varName, "setEllipsize", "TextUtils.TruncateAt.END");
                writer.line("        }");
            } else {
                writer.call(varName, "setEllipsize", "TextUtils.TruncateAt.END");
            }
        }
    }

    private static void emitCompoundDrawables(
            final JavaSourceWriter writer,
            final String varName,
            final String tag,
            final ViewKind kind,
            final boolean hasStyle,
            final Map<String, XmlAttribute> attrs,
            final String sourceName,
            final int line) {
        final XmlAttribute startAttr = attrs.get("drawableStart");
        final XmlAttribute endAttr = attrs.get("drawableEnd");
        final XmlAttribute leftAttr = attrs.get("drawableLeft");
        final XmlAttribute rightAttr = attrs.get("drawableRight");
        final XmlAttribute topAttr = attrs.get("drawableTop");
        final XmlAttribute bottomAttr = attrs.get("drawableBottom");

        final boolean hasRelative = startAttr != null || endAttr != null;
        final boolean hasPhysical = leftAttr != null || rightAttr != null;
        if (hasRelative && hasPhysical) {
            throw LayoutCompilationException.unsupported(
                    sourceName,
                    line,
                    "Cannot mix relative (drawableStart/drawableEnd) and physical"
                            + " (drawableLeft/drawableRight) compound drawables on <"
                            + tag
                            + ">.");
        }

        final String startExpr =
                parseOptionalDrawable(writer, startAttr, "drawableStart", sourceName, line);
        final String endExpr =
                parseOptionalDrawable(writer, endAttr, "drawableEnd", sourceName, line);
        final String leftExpr =
                parseOptionalDrawable(writer, leftAttr, "drawableLeft", sourceName, line);
        final String rightExpr =
                parseOptionalDrawable(writer, rightAttr, "drawableRight", sourceName, line);
        final String topExpr =
                parseOptionalDrawable(writer, topAttr, "drawableTop", sourceName, line);
        final String bottomExpr =
                parseOptionalDrawable(writer, bottomAttr, "drawableBottom", sourceName, line);
        final boolean preserveExisting =
                hasStyle || kind == ViewKind.CUSTOM || kind.defStyleAttr != null;

        if (hasRelative || hasPhysical) {
            final String firstExpr = hasRelative ? startExpr : leftExpr;
            final String thirdExpr = hasRelative ? endExpr : rightExpr;
            final String getter =
                    hasRelative ? "getCompoundDrawablesRelative" : "getCompoundDrawables";
            final String setter =
                    hasRelative
                            ? "setCompoundDrawablesRelativeWithIntrinsicBounds"
                            : "setCompoundDrawablesWithIntrinsicBounds";
            final boolean allSet =
                    firstExpr != null && topExpr != null && thirdExpr != null && bottomExpr != null;
            if (preserveExisting && !allSet) {
                writer.addImport("android.graphics.drawable.Drawable");
                final String arrVar = varName + "Drawables";
                writer.line(
                        "        final Drawable[] "
                                + arrVar
                                + " = "
                                + varName
                                + "."
                                + getter
                                + "();");
                writer.call(
                        varName,
                        setter,
                        (firstExpr != null ? firstExpr : arrVar + "[0]")
                                + ", "
                                + (topExpr != null ? topExpr : arrVar + "[1]")
                                + ", "
                                + (thirdExpr != null ? thirdExpr : arrVar + "[2]")
                                + ", "
                                + (bottomExpr != null ? bottomExpr : arrVar + "[3]"));
            } else {
                writer.call(
                        varName,
                        setter,
                        (firstExpr != null ? firstExpr : "null")
                                + ", "
                                + (topExpr != null ? topExpr : "null")
                                + ", "
                                + (thirdExpr != null ? thirdExpr : "null")
                                + ", "
                                + (bottomExpr != null ? bottomExpr : "null"));
            }
            return;
        }

        // Vertical-only compound drawables (drawableTop and/or drawableBottom)
        if (preserveExisting) {
            writer.addImport("android.graphics.drawable.Drawable");
            final String topVal =
                    emitOptionalDrawableLocal(writer, varName + "DrawableTop", topExpr);
            final String bottomVal =
                    emitOptionalDrawableLocal(writer, varName + "DrawableBottom", bottomExpr);
            final String relVar = varName + "RelDrawables";
            final String physVar = varName + "Drawables";
            writer.line(
                    "        final Drawable[] "
                            + relVar
                            + " = "
                            + varName
                            + ".getCompoundDrawablesRelative();");
            writer.line("        if (" + relVar + "[0] != null || " + relVar + "[2] != null) {");
            writer.call(
                    "            ",
                    varName,
                    "setCompoundDrawablesRelativeWithIntrinsicBounds",
                    relVar
                            + "[0], "
                            + (topVal != null ? topVal : relVar + "[1]")
                            + ", "
                            + relVar
                            + "[2], "
                            + (bottomVal != null ? bottomVal : relVar + "[3]"));
            writer.line("        } else {");
            writer.line(
                    "            final Drawable[] "
                            + physVar
                            + " = "
                            + varName
                            + ".getCompoundDrawables();");
            writer.call(
                    "            ",
                    varName,
                    "setCompoundDrawablesWithIntrinsicBounds",
                    physVar
                            + "[0], "
                            + (topVal != null ? topVal : physVar + "[1]")
                            + ", "
                            + physVar
                            + "[2], "
                            + (bottomVal != null ? bottomVal : physVar + "[3]"));
            writer.line("        }");
        } else {
            writer.call(
                    varName,
                    "setCompoundDrawablesWithIntrinsicBounds",
                    "null, "
                            + (topExpr != null ? topExpr : "null")
                            + ", null, "
                            + (bottomExpr != null ? bottomExpr : "null"));
        }
    }

    private static String parseOptionalDrawable(
            final JavaSourceWriter writer,
            final XmlAttribute attr,
            final String attrName,
            final String sourceName,
            final int line) {
        return attr != null
                ? writer.use(
                        ValueParser.parseDrawableExpr(attr.getValue(), attrName, sourceName, line))
                : null;
    }

    private static String emitOptionalDrawableLocal(
            final JavaSourceWriter writer, final String localName, final String expr) {
        if (expr != null && ValueParser.isNonTrivialExpr(expr)) {
            writer.line("        final Drawable " + localName + " = " + expr + ";");
            return localName;
        }
        return expr;
    }

    private static void emitTextOrHint(
            final JavaSourceWriter writer,
            final String varName,
            final String setter,
            final String value,
            final String attrName,
            final String sourceName,
            final int line) {
        if ("@null".equals(value)) {
            writer.call(varName, setter, "null");
            return;
        }
        if (value.startsWith("?")) {
            throw ValueParser.invalidValue("android:" + attrName, value, sourceName, line);
        }
        if (value.startsWith("@")) {
            final ValueParser.ResourceRef strRef =
                    ValueParser.parseResourceRef(value, "string", null, null);
            if (strRef == null) {
                throw ValueParser.invalidValue("android:" + attrName, value, sourceName, line);
            }
            writer.call(varName, setter, writer.use(strRef));
            return;
        }
        writer.call(
                varName,
                setter,
                ValueParser.toJavaStringLiteral(ValueParser.unescapeAndroidString(value)));
    }

    private static void emitTextColor(
            final JavaSourceWriter writer,
            final String varName,
            final String value,
            final String sourceName,
            final int line) {
        if (value.startsWith("#")) {
            writer.call(
                    varName,
                    "setTextColor",
                    ValueParser.parseHexColor(value, "android:textColor", sourceName, line));
            return;
        }
        final ValueParser.ResourceRef themeRef = ValueParser.parseThemeAttrRef(value);
        if (themeRef != null) {
            writer.requireHelper(HelperId.APPLY_THEME_TEXT_COLOR);
            writer.line(
                    "        applyThemeTextColor("
                            + varName
                            + ", context, "
                            + writer.use(themeRef)
                            + ");");
            return;
        }
        final ValueParser.ResourceRef colorRef =
                ValueParser.parseResourceRef(value, "color", null, null);
        if (colorRef != null) {
            writer.requireHelper(HelperId.APPLY_TEXT_COLOR);
            writer.line(
                    "        applyTextColor("
                            + varName
                            + ", context, "
                            + writer.use(colorRef)
                            + ");");
            return;
        }
        throw ValueParser.invalidValue("android:textColor", value, sourceName, line);
    }

    private static void emitTextSize(
            final JavaSourceWriter writer,
            final String varName,
            final ViewKind kind,
            final String resolvedStyleExpr,
            final ValueParser.StyleRef textAppearanceRef,
            final String rawValue,
            final String sourceName,
            final int line) {
        final ValueParser.ResourceRef themeRef = ValueParser.parseThemeAttrRef(rawValue.trim());
        if (themeRef != null) {
            writer.requireHelper(HelperId.RESOLVE_THEME_DIMEN_PX);
            writer.addImport("android.util.TypedValue");
            final String sizeVar = varName + "TextSize";
            writer.line(
                    "        final int "
                            + sizeVar
                            + " = resolveThemeDimenPx(context, "
                            + writer.use(themeRef)
                            + ", -1);");
            writer.line("        if (" + sizeVar + " >= 0) {");
            writer.call(
                    "            ",
                    varName,
                    "setTextSize",
                    "TypedValue.COMPLEX_UNIT_PX, " + sizeVar);
            if (resolvedStyleExpr != null || kind.defStyleAttr != null) {
                writer.requireHelper(HelperId.APPLY_DEFAULT_TEXT_SIZE);
                final String defStyleAttr = kind.defStyleAttr != null ? kind.defStyleAttr : "0";
                final String styleArg = resolvedStyleExpr != null ? resolvedStyleExpr : "0";
                final String textAppearanceExpr;
                if (textAppearanceRef == null) {
                    textAppearanceExpr = "-1";
                } else if (textAppearanceRef.isThemeAttr()) {
                    writer.requireHelper(HelperId.RESOLVE_THEME_RES_ID);
                    textAppearanceExpr =
                            "resolveThemeResId(context, " + textAppearanceRef.code() + ")";
                } else {
                    textAppearanceExpr = textAppearanceRef.code();
                }
                writer.line("        } else {");
                writer.line(
                        "            applyDefaultTextSize("
                                + varName
                                + ", context, "
                                + defStyleAttr
                                + ", "
                                + styleArg
                                + ", "
                                + textAppearanceExpr
                                + ");");
            }
            writer.line("        }");
            return;
        }
        final String pxExpr =
                writer.use(ValueParser.parseDimPx(rawValue, "textSize", false, sourceName, line));
        writer.addImport("android.util.TypedValue");
        writer.call(varName, "setTextSize", "TypedValue.COMPLEX_UNIT_PX, " + pxExpr);
    }

    private static void emitTypeface(
            final JavaSourceWriter writer,
            final String varName,
            final XmlAttribute fontFamilyAttr,
            final XmlAttribute textStyleAttr,
            final String sourceName,
            final int line) {
        writer.addImport("android.graphics.Typeface");
        final String styleConst =
                textStyleAttr != null
                        ? ValueParser.parseTextStyle(textStyleAttr.getValue(), sourceName, line)
                        : null;
        if (fontFamilyAttr != null) {
            final String familyVal = fontFamilyAttr.getValue().trim();
            if (familyVal.startsWith("@font/") || familyVal.startsWith("@android:font/")) {
                throw LayoutCompilationException.unsupported(
                        sourceName,
                        line,
                        "Unsupported android:fontFamily '"
                                + familyVal
                                + "' (font resources require API 26+).");
            }
            if (familyVal.isEmpty() || familyVal.startsWith("?")) {
                throw ValueParser.invalidValue(
                        "android:fontFamily", fontFamilyAttr.getValue(), sourceName, line);
            }
            final String familyExpr;
            if (familyVal.startsWith("@")) {
                final ValueParser.ResourceRef strRef =
                        ValueParser.parseResourceRef(familyVal, "string", null, null);
                if (strRef == null) {
                    throw ValueParser.invalidValue(
                            "android:fontFamily", fontFamilyAttr.getValue(), sourceName, line);
                }
                familyExpr = "context.getString(" + writer.use(strRef) + ")";
            } else {
                familyExpr =
                        ValueParser.toJavaStringLiteral(
                                ValueParser.unescapeAndroidString(familyVal));
            }
            final String baseTf = "Typeface.create(" + familyExpr + ", Typeface.NORMAL)";
            writer.call(
                    varName,
                    "setTypeface",
                    styleConst == null ? baseTf : baseTf + ", " + styleConst);
        } else if ("Typeface.NORMAL".equals(styleConst)) {
            writer.call(
                    varName,
                    "setTypeface",
                    "Typeface.create("
                            + varName
                            + ".getTypeface(), Typeface.NORMAL), Typeface.NORMAL");
        } else {
            writer.call(varName, "setTypeface", varName + ".getTypeface(), " + styleConst);
        }
    }
}
