// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Stage 3 emitter for AOSP-accurate {@code android:layout_margin*} precedence and style layout
 * parameter application on {@code ViewGroup.MarginLayoutParams}.
 */
final class MarginEmitter {
    private MarginEmitter() {}

    static Map<String, ValueParser.DimExpr> parseAllMarginDims(
            final Map<String, XmlAttribute> attrs, final String sourceName, final int line) {
        final Map<String, ValueParser.DimExpr> parsed = new LinkedHashMap<>();
        for (final String key : AndroidAttributeTables.LAYOUT_MARGIN_ATTRS) {
            final XmlAttribute attr = attrs.get(key);
            if (attr != null) {
                final int unresolvedThemeDefault =
                        ("layout_margin".equals(key)
                                        || "layout_marginHorizontal".equals(key)
                                        || "layout_marginVertical".equals(key))
                                ? -1
                                : 0;
                parsed.put(
                        key,
                        ValueParser.parseDimPx(
                                attr.getValue(),
                                key,
                                true,
                                unresolvedThemeDefault,
                                sourceName,
                                line));
            }
        }
        return parsed;
    }

    static boolean hasEffectiveMargins(final Map<String, ValueParser.DimExpr> dims) {
        if (dims.isEmpty()) {
            return false;
        }
        final ValueParser.DimExpr all = dims.get("layout_margin");
        return (all != null && all.sign() != ValueParser.SignKind.NEGATIVE_LITERAL)
                || hasEffectiveNonAllMargins(dims);
    }

    static boolean hasEffectiveNonAllMargins(final Map<String, ValueParser.DimExpr> dims) {
        final ValueParser.DimExpr horiz = dims.get("layout_marginHorizontal");
        final ValueParser.DimExpr vert = dims.get("layout_marginVertical");
        return (horiz != null && horiz.sign() != ValueParser.SignKind.NEGATIVE_LITERAL)
                || (vert != null && vert.sign() != ValueParser.SignKind.NEGATIVE_LITERAL)
                || dims.containsKey("layout_marginLeft")
                || dims.containsKey("layout_marginTop")
                || dims.containsKey("layout_marginRight")
                || dims.containsKey("layout_marginBottom")
                || dims.containsKey("layout_marginStart")
                || dims.containsKey("layout_marginEnd");
    }

    static void emitStyleAndMargins(
            final JavaSourceWriter writer,
            final String lpVar,
            final String styleExpr,
            final boolean styleIsDynamic,
            final Map<String, ValueParser.DimExpr> dims) {
        final ValueParser.DimExpr all = dims.get("layout_margin");
        if (all != null && all.sign() == ValueParser.SignKind.NON_NEGATIVE_LITERAL) {
            if (styleExpr != null) {
                writer.requireHelper(HelperId.APPLY_STYLE_GRAVITY_AND_WEIGHT);
                emitStyleLpCall(
                        writer,
                        "        ",
                        "applyStyleGravityAndWeight",
                        styleExpr,
                        styleIsDynamic,
                        lpVar);
            }
            final String expr = writer.use(all);
            final String val =
                    ValueParser.isNonTrivialExpr(expr)
                            ? writer.emitLocalIntIndented("        ", lpVar + "Margin", expr)
                            : expr;
            writer.call(lpVar, "setMargins", val + ", " + val + ", " + val + ", " + val);
            return;
        }
        if (all != null && all.sign() == ValueParser.SignKind.RUNTIME_DIMEN) {
            final String val =
                    writer.emitLocalIntIndented("        ", lpVar + "Margin", writer.use(all));
            writer.line("        if (" + val + " >= 0) {");
            if (styleExpr != null) {
                writer.requireHelper(HelperId.APPLY_STYLE_GRAVITY_AND_WEIGHT);
                emitStyleLpCall(
                        writer,
                        "            ",
                        "applyStyleGravityAndWeight",
                        styleExpr,
                        styleIsDynamic,
                        lpVar);
            }
            writer.call(
                    "            ",
                    lpVar,
                    "setMargins",
                    val + ", " + val + ", " + val + ", " + val);
            if (styleExpr != null || hasEffectiveNonAllMargins(dims)) {
                writer.line("        } else {");
                if (styleExpr != null) {
                    writer.requireHelper(HelperId.APPLY_STYLE_LAYOUT_PARAMS);
                    emitStyleLpCall(
                            writer,
                            "            ",
                            "applyStyleLayoutParams",
                            styleExpr,
                            styleIsDynamic,
                            lpVar);
                }
                if (hasEffectiveNonAllMargins(dims)) {
                    emitNonAllMargins(writer, lpVar, dims, "            ");
                }
            }
            writer.line("        }");
            return;
        }
        if (styleExpr != null) {
            writer.requireHelper(HelperId.APPLY_STYLE_LAYOUT_PARAMS);
            emitStyleLpCall(
                    writer, "        ", "applyStyleLayoutParams", styleExpr, styleIsDynamic, lpVar);
        }
        if (hasEffectiveNonAllMargins(dims)) {
            emitNonAllMargins(writer, lpVar, dims, "        ");
        }
    }

    private static void emitStyleLpCall(
            final JavaSourceWriter writer,
            final String indent,
            final String helperName,
            final String styleExpr,
            final boolean styleIsDynamic,
            final String lpVar) {
        final String call = helperName + "(context, " + styleExpr + ", " + lpVar + ");";
        if (styleIsDynamic) {
            writer.line(indent, "if (" + styleExpr + " != 0) {");
            writer.line(indent + "    ", call);
            writer.line(indent, "}");
        } else {
            writer.line(indent, call);
        }
    }

    private static void emitNonAllMargins(
            final JavaSourceWriter writer,
            final String lpVar,
            final Map<String, ValueParser.DimExpr> dims,
            final String indent) {
        final ValueParser.DimExpr horiz = dims.get("layout_marginHorizontal");
        final ValueParser.DimExpr vert = dims.get("layout_marginVertical");
        final ValueParser.DimExpr left = dims.get("layout_marginLeft");
        final ValueParser.DimExpr top = dims.get("layout_marginTop");
        final ValueParser.DimExpr right = dims.get("layout_marginRight");
        final ValueParser.DimExpr bottom = dims.get("layout_marginBottom");
        final ValueParser.DimExpr start = dims.get("layout_marginStart");
        final ValueParser.DimExpr end = dims.get("layout_marginEnd");

        final boolean horizIsRuntime =
                horiz != null && horiz.sign() == ValueParser.SignKind.RUNTIME_DIMEN;
        final boolean vertIsRuntime =
                vert != null && vert.sign() == ValueParser.SignKind.RUNTIME_DIMEN;

        if (!horizIsRuntime && !vertIsRuntime) {
            final String baseHoriz =
                    emitNonNegativeMarginAxisLocal(
                            writer, indent, lpVar + "MarginHorizontal", horiz);
            final String baseVert =
                    emitNonNegativeMarginAxisLocal(writer, indent, lpVar + "MarginVertical", vert);
            final String leftExpr =
                    baseHoriz != null ? baseHoriz : (left != null ? writer.use(left) : null);
            final String rightExpr =
                    baseHoriz != null ? baseHoriz : (right != null ? writer.use(right) : null);
            final String topExpr =
                    baseVert != null ? baseVert : (top != null ? writer.use(top) : null);
            final String bottomExpr =
                    baseVert != null ? baseVert : (bottom != null ? writer.use(bottom) : null);

            if (leftExpr != null && topExpr != null && rightExpr != null && bottomExpr != null) {
                writer.call(
                        indent,
                        lpVar,
                        "setMargins",
                        leftExpr + ", " + topExpr + ", " + rightExpr + ", " + bottomExpr);
            } else {
                if (leftExpr != null) {
                    writer.line(indent, lpVar + ".leftMargin = " + leftExpr + ";");
                }
                if (topExpr != null) {
                    writer.line(indent, lpVar + ".topMargin = " + topExpr + ";");
                }
                if (rightExpr != null) {
                    writer.line(indent, lpVar + ".rightMargin = " + rightExpr + ";");
                }
                if (bottomExpr != null) {
                    writer.line(indent, lpVar + ".bottomMargin = " + bottomExpr + ";");
                }
            }
        } else {
            emitRuntimeOrStaticMarginAxis(
                    writer,
                    lpVar,
                    horiz,
                    horizIsRuntime,
                    left,
                    right,
                    "MarginHorizontal",
                    "leftMargin",
                    "rightMargin",
                    indent);
            emitRuntimeOrStaticMarginAxis(
                    writer,
                    lpVar,
                    vert,
                    vertIsRuntime,
                    top,
                    bottom,
                    "MarginVertical",
                    "topMargin",
                    "bottomMargin",
                    indent);
        }

        if (start != null) {
            writer.call(indent, lpVar, "setMarginStart", writer.use(start));
        }
        if (end != null) {
            writer.call(indent, lpVar, "setMarginEnd", writer.use(end));
        }
    }

    private static String emitNonNegativeMarginAxisLocal(
            final JavaSourceWriter writer,
            final String indent,
            final String localName,
            final ValueParser.DimExpr axis) {
        if (axis == null || axis.sign() != ValueParser.SignKind.NON_NEGATIVE_LITERAL) {
            return null;
        }
        final String expr = writer.use(axis);
        return ValueParser.isNonTrivialExpr(expr)
                ? writer.emitLocalIntIndented(indent, localName, expr)
                : expr;
    }

    private static void emitRuntimeOrStaticMarginAxis(
            final JavaSourceWriter writer,
            final String lpVar,
            final ValueParser.DimExpr axis,
            final boolean axisIsRuntime,
            final ValueParser.DimExpr firstEdge,
            final ValueParser.DimExpr secondEdge,
            final String localSuffix,
            final String firstField,
            final String secondField,
            final String indent) {
        if (axisIsRuntime) {
            final String val =
                    writer.emitLocalIntIndented(indent, lpVar + localSuffix, writer.use(axis));
            writer.line(indent, "if (" + val + " >= 0) {");
            writer.line(indent + "    ", lpVar + "." + firstField + " = " + val + ";");
            writer.line(indent + "    ", lpVar + "." + secondField + " = " + val + ";");
            if (firstEdge != null || secondEdge != null) {
                writer.line(indent, "} else {");
                if (firstEdge != null) {
                    writer.line(
                            indent + "    ",
                            lpVar + "." + firstField + " = " + writer.use(firstEdge) + ";");
                }
                if (secondEdge != null) {
                    writer.line(
                            indent + "    ",
                            lpVar + "." + secondField + " = " + writer.use(secondEdge) + ";");
                }
            }
            writer.line(indent, "}");
        } else if (axis != null && axis.sign() == ValueParser.SignKind.NON_NEGATIVE_LITERAL) {
            final String val =
                    emitNonNegativeMarginAxisLocal(writer, indent, lpVar + localSuffix, axis);
            writer.line(indent, lpVar + "." + firstField + " = " + val + ";");
            writer.line(indent, lpVar + "." + secondField + " = " + val + ";");
        } else {
            if (firstEdge != null) {
                writer.line(indent, lpVar + "." + firstField + " = " + writer.use(firstEdge) + ";");
            }
            if (secondEdge != null) {
                writer.line(
                        indent, lpVar + "." + secondField + " = " + writer.use(secondEdge) + ";");
            }
        }
    }
}
