// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import java.util.Map;

/**
 * Stage 3 emitter for root {@code ViewGroup.LayoutParams}, child {@code addView} layout params,
 * {@code layout_gravity}, {@code layout_weight}, and {@code RelativeLayout} positioning rules.
 */
final class LayoutParamsEmitter {
    private LayoutParamsEmitter() {}

    static void emitRootLayoutParams(
            final JavaSourceWriter writer,
            final String varName,
            final String widthExpr,
            final String heightExpr,
            final String styleExpr,
            final boolean styleIsDynamic,
            final Map<String, XmlAttribute> attrs,
            final String sourceName,
            final int line) {
        final StringBuilder body = writer.body();
        final Map<String, ValueParser.DimExpr> marginDims =
                MarginEmitter.parseAllMarginDims(attrs, sourceName, line);
        final boolean hasMargins = MarginEmitter.hasEffectiveMargins(marginDims);
        final boolean hasGravity = attrs.containsKey("layout_gravity");
        final boolean hasWeight = attrs.containsKey("layout_weight");
        final boolean hasRelativeRules =
                validateAndHasEffectiveRelativeRules(attrs, sourceName, line);
        final boolean hasStyle = styleExpr != null;
        if (hasMargins || hasStyle) {
            writer.markRootNeedsMargins();
        }

        if (!hasMargins && !hasGravity && !hasWeight && !hasRelativeRules && !hasStyle) {
            body.append("        ")
                    .append(varName)
                    .append(".setLayoutParams(createRootLayoutParams(parent, ")
                    .append(widthExpr)
                    .append(", ")
                    .append(heightExpr)
                    .append("));\n");
            return;
        }

        final String lpType =
                (hasMargins || hasStyle)
                        ? "ViewGroup.MarginLayoutParams"
                        : "ViewGroup.LayoutParams";
        final String lpVar = varName + "Lp";
        body.append("        final ")
                .append(lpType)
                .append(' ')
                .append(lpVar)
                .append(" = createRootLayoutParams(parent, ")
                .append(widthExpr)
                .append(", ")
                .append(heightExpr)
                .append(");\n");
        if (hasStyle || hasMargins) {
            MarginEmitter.emitStyleAndMargins(writer, lpVar, styleExpr, styleIsDynamic, marginDims);
        }
        emitDynamicParentLayoutParams(
                writer, lpVar, varName, attrs, hasRelativeRules, sourceName, line);
        body.append("        ")
                .append(varName)
                .append(".setLayoutParams(")
                .append(lpVar)
                .append(");\n");
    }

    static void emitChildAttachment(
            final JavaSourceWriter writer,
            final String varName,
            final String parentVar,
            final ViewKind parentKind,
            final String widthExpr,
            final String heightExpr,
            final String styleExpr,
            final boolean styleIsDynamic,
            final Map<String, XmlAttribute> attrs,
            final String sourceName,
            final int line) {
        final StringBuilder body = writer.body();
        final Map<String, ValueParser.DimExpr> marginDims =
                MarginEmitter.parseAllMarginDims(attrs, sourceName, line);
        final boolean hasMargins = MarginEmitter.hasEffectiveMargins(marginDims);
        final boolean hasGravity = attrs.containsKey("layout_gravity");
        final boolean hasWeight = attrs.containsKey("layout_weight");
        final boolean hasRelativeRules =
                validateAndHasEffectiveRelativeRules(attrs, sourceName, line);
        final boolean hasStyle = styleExpr != null;
        final boolean needsMutations =
                hasMargins || hasGravity || hasWeight || hasRelativeRules || hasStyle;

        if (parentKind == ViewKind.CUSTOM) {
            writer.requireHelper(HelperId.CHILD_LAYOUT_PARAMS);
            if (!needsMutations) {
                body.append("        ")
                        .append(parentVar)
                        .append(".addView(")
                        .append(varName)
                        .append(", createChildLayoutParams(")
                        .append(parentVar)
                        .append(", ")
                        .append(widthExpr)
                        .append(", ")
                        .append(heightExpr)
                        .append("));\n");
                return;
            }
            final String lpVar = varName + "Lp";
            body.append("        final ViewGroup.MarginLayoutParams ")
                    .append(lpVar)
                    .append(" = createChildLayoutParams(")
                    .append(parentVar)
                    .append(", ")
                    .append(widthExpr)
                    .append(", ")
                    .append(heightExpr)
                    .append(");\n");
            if (hasStyle || hasMargins) {
                MarginEmitter.emitStyleAndMargins(
                        writer, lpVar, styleExpr, styleIsDynamic, marginDims);
            }
            emitDynamicParentLayoutParams(
                    writer, lpVar, varName, attrs, hasRelativeRules, sourceName, line);
            body.append("        ")
                    .append(parentVar)
                    .append(".addView(")
                    .append(varName)
                    .append(", ")
                    .append(lpVar)
                    .append(");\n");
            return;
        }

        final String lpClass;
        if (parentKind == ViewKind.LINEAR_LAYOUT) {
            lpClass = "LinearLayout.LayoutParams";
        } else if (parentKind.isFrameLayout()) {
            lpClass = "FrameLayout.LayoutParams";
        } else {
            lpClass = "RelativeLayout.LayoutParams";
        }

        if (!needsMutations) {
            body.append("        ")
                    .append(parentVar)
                    .append(".addView(")
                    .append(varName)
                    .append(", new ")
                    .append(lpClass)
                    .append('(')
                    .append(widthExpr)
                    .append(", ")
                    .append(heightExpr)
                    .append("));\n");
            return;
        }

        final String lpVar = varName + "Lp";
        body.append("        final ")
                .append(lpClass)
                .append(' ')
                .append(lpVar)
                .append(" = new ")
                .append(lpClass)
                .append('(')
                .append(widthExpr)
                .append(", ")
                .append(heightExpr)
                .append(");\n");
        if (hasStyle || hasMargins) {
            MarginEmitter.emitStyleAndMargins(writer, lpVar, styleExpr, styleIsDynamic, marginDims);
        }
        if (hasGravity) {
            final String gravityExpr =
                    writer.use(
                            ValueParser.parseGravity(
                                    attrs.get("layout_gravity").getValue(),
                                    "layout_gravity",
                                    sourceName,
                                    line));
            body.append("        ")
                    .append(lpVar)
                    .append(".gravity = ")
                    .append(gravityExpr)
                    .append(";\n");
        }
        if (hasWeight) {
            final String weightExpr =
                    ValueParser.parseFloatLiteral(
                            attrs.get("layout_weight").getValue(),
                            "layout_weight",
                            sourceName,
                            line);
            body.append("        ")
                    .append(lpVar)
                    .append(".weight = ")
                    .append(weightExpr)
                    .append(";\n");
        }
        if (hasRelativeRules) {
            emitRelativeRulesIndented(writer, lpVar, attrs, sourceName, line, "        ");
        }
        body.append("        ")
                .append(parentVar)
                .append(".addView(")
                .append(varName)
                .append(", ")
                .append(lpVar)
                .append(");\n");
    }

    private static void emitDynamicParentLayoutParams(
            final JavaSourceWriter writer,
            final String lpVar,
            final String varName,
            final Map<String, XmlAttribute> attrs,
            final boolean hasRelativeRules,
            final String sourceName,
            final int line) {
        final StringBuilder body = writer.body();
        if (attrs.containsKey("layout_gravity")) {
            final String gravityExpr =
                    writer.use(
                            ValueParser.parseGravity(
                                    attrs.get("layout_gravity").getValue(),
                                    "layout_gravity",
                                    sourceName,
                                    line));
            body.append("        if (")
                    .append(lpVar)
                    .append(" instanceof LinearLayout.LayoutParams) {\n");
            body.append("            ((LinearLayout.LayoutParams) ")
                    .append(lpVar)
                    .append(").gravity = ")
                    .append(gravityExpr)
                    .append(";\n");
            body.append("        } else if (")
                    .append(lpVar)
                    .append(" instanceof FrameLayout.LayoutParams) {\n");
            body.append("            ((FrameLayout.LayoutParams) ")
                    .append(lpVar)
                    .append(").gravity = ")
                    .append(gravityExpr)
                    .append(";\n");
            body.append("        }\n");
        }
        if (attrs.containsKey("layout_weight")) {
            final String weightExpr =
                    ValueParser.parseFloatLiteral(
                            attrs.get("layout_weight").getValue(),
                            "layout_weight",
                            sourceName,
                            line);
            body.append("        if (")
                    .append(lpVar)
                    .append(" instanceof LinearLayout.LayoutParams) {\n");
            body.append("            ((LinearLayout.LayoutParams) ")
                    .append(lpVar)
                    .append(").weight = ")
                    .append(weightExpr)
                    .append(";\n");
            body.append("        }\n");
        }
        if (hasRelativeRules) {
            final String rlVar = varName + "RelativeLp";
            body.append("        if (")
                    .append(lpVar)
                    .append(" instanceof RelativeLayout.LayoutParams) {\n");
            body.append("            final RelativeLayout.LayoutParams ")
                    .append(rlVar)
                    .append(" = (RelativeLayout.LayoutParams) ")
                    .append(lpVar)
                    .append(";\n");
            emitRelativeRulesIndented(writer, rlVar, attrs, sourceName, line, "            ");
            body.append("        }\n");
        }
    }

    private static void emitRelativeRulesIndented(
            final JavaSourceWriter writer,
            final String lpVar,
            final Map<String, XmlAttribute> attrs,
            final String sourceName,
            final int line,
            final String indent) {
        final StringBuilder body = writer.body();
        for (final Map.Entry<String, String> entry :
                AndroidAttributeTables.RELATIVE_ANCHOR_RULES.entrySet()) {
            final XmlAttribute attr = attrs.get(entry.getKey());
            if (attr != null) {
                final String idExpr =
                        writer.use(
                                ValueParser.parseIdRef(
                                        attr.getValue(), entry.getKey(), sourceName, line));
                body.append(indent)
                        .append(lpVar)
                        .append(".addRule(RelativeLayout.")
                        .append(entry.getValue())
                        .append(", ")
                        .append(idExpr)
                        .append(");\n");
            }
        }
        for (final Map.Entry<String, String> entry :
                AndroidAttributeTables.RELATIVE_BOOLEAN_RULES.entrySet()) {
            final XmlAttribute attr = attrs.get(entry.getKey());
            if (attr != null) {
                final ValueParser.BoolExpr boolExpr =
                        ValueParser.parseBooleanExpr(
                                attr.getValue(), entry.getKey(), sourceName, line);
                if (Boolean.TRUE.equals(boolExpr.literal())) {
                    body.append(indent)
                            .append(lpVar)
                            .append(".addRule(RelativeLayout.")
                            .append(entry.getValue())
                            .append(");\n");
                } else if (boolExpr.literal() == null) {
                    body.append(indent)
                            .append("if (")
                            .append(writer.use(boolExpr))
                            .append(") {\n")
                            .append(indent)
                            .append("    ")
                            .append(lpVar)
                            .append(".addRule(RelativeLayout.")
                            .append(entry.getValue())
                            .append(");\n")
                            .append(indent)
                            .append("}\n");
                }
            }
        }
        final XmlAttribute alignWithParent = attrs.get("layout_alignWithParentIfMissing");
        if (alignWithParent != null) {
            final ValueParser.BoolExpr value =
                    ValueParser.parseBooleanExpr(
                            alignWithParent.getValue(),
                            "layout_alignWithParentIfMissing",
                            sourceName,
                            line);
            body.append(indent)
                    .append(lpVar)
                    .append(".alignWithParent = ")
                    .append(writer.use(value))
                    .append(";\n");
        }
    }

    private static boolean validateAndHasEffectiveRelativeRules(
            final Map<String, XmlAttribute> attrs, final String sourceName, final int line) {
        boolean effective = false;
        for (final String key : AndroidAttributeTables.RELATIVE_ANCHOR_RULES.keySet()) {
            if (attrs.containsKey(key)) {
                effective = true;
            }
        }
        for (final String key : AndroidAttributeTables.RELATIVE_BOOLEAN_RULES.keySet()) {
            final XmlAttribute attr = attrs.get(key);
            if (attr != null) {
                final ValueParser.BoolExpr boolExpr =
                        ValueParser.parseBooleanExpr(attr.getValue(), key, sourceName, line);
                if (boolExpr.literal() == null || Boolean.TRUE.equals(boolExpr.literal())) {
                    effective = true;
                }
            }
        }
        if (attrs.containsKey("layout_alignWithParentIfMissing")) {
            ValueParser.parseBooleanExpr(
                    attrs.get("layout_alignWithParentIfMissing").getValue(),
                    "layout_alignWithParentIfMissing",
                    sourceName,
                    line);
            effective = true;
        }
        return effective;
    }
}
