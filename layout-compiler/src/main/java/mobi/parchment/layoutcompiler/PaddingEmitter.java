// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Stage 3 emitter for AOSP-accurate {@code android:padding*} precedence, runtime {@code
 * @dimen}/{@code ?attr} guards, and RTL padding preservation.
 */
final class PaddingEmitter {
    private PaddingEmitter() {}

    static void emitPadding(
            final JavaSourceWriter writer,
            final String varName,
            final String tag,
            final ViewKind kind,
            final boolean hasStyle,
            final Boolean effectiveRtl,
            final Map<String, XmlAttribute> attrs,
            final String sourceName,
            final int line) {
        final Map<String, ValueParser.DimExpr> dims = new LinkedHashMap<>();
        for (final String key : AndroidAttributeTables.PADDING_ATTRS) {
            final XmlAttribute attr = attrs.get(key);
            if (attr != null) {
                final int unresolvedThemeDefault =
                        ("padding".equals(key)
                                        || "paddingHorizontal".equals(key)
                                        || "paddingVertical".equals(key))
                                ? -1
                                : 0;
                dims.put(
                        key,
                        ValueParser.parseDimPx(
                                attr.getValue(),
                                key,
                                false,
                                unresolvedThemeDefault,
                                sourceName,
                                line));
            }
        }

        final ValueParser.DimExpr all = dims.get("padding");
        final ValueParser.DimExpr horiz = dims.get("paddingHorizontal");
        final ValueParser.DimExpr vert = dims.get("paddingVertical");
        final ValueParser.DimExpr left = dims.get("paddingLeft");
        final ValueParser.DimExpr top = dims.get("paddingTop");
        final ValueParser.DimExpr right = dims.get("paddingRight");
        final ValueParser.DimExpr bottom = dims.get("paddingBottom");
        final ValueParser.DimExpr start = dims.get("paddingStart");
        final ValueParser.DimExpr end = dims.get("paddingEnd");

        final boolean relative = start != null || end != null;
        if (relative && (left != null || right != null)) {
            throw LayoutCompilationException.unsupported(
                    sourceName,
                    line,
                    "Cannot mix relative (paddingStart/paddingEnd) and physical"
                            + " (paddingLeft/paddingRight) padding attributes on <"
                            + tag
                            + ">.");
        }

        final boolean hasBackground =
                attrs.containsKey("background")
                        && !"@null".equals(attrs.get("background").getValue())
                        && !attrs.get("background").getValue().startsWith("#");

        if (all != null && all.sign() == ValueParser.SignKind.NON_NEGATIVE_LITERAL) {
            if (relative) {
                final int allUses = (start == null ? 1 : 0) + (end == null ? 1 : 0) + 2;
                final String baseAll =
                        writer.emitSharedLocalIndented(
                                "        ", all, allUses, varName + "Padding");
                final String startExpr = start != null ? writer.use(start) : baseAll;
                final String endExpr = end != null ? writer.use(end) : baseAll;
                writer.call(
                        varName,
                        "setPaddingRelative",
                        startExpr + ", " + baseAll + ", " + endExpr + ", " + baseAll);
            } else {
                final String p =
                        writer.emitSharedLocalIndented("        ", all, 4, varName + "Padding");
                writer.call(varName, "setPadding", p + ", " + p + ", " + p + ", " + p);
            }
            return;
        }

        if (all != null && all.sign() == ValueParser.SignKind.RUNTIME_DIMEN) {
            final String val =
                    writer.emitLocalIntIndented("        ", varName + "Padding", writer.use(all));
            writer.line("        if (" + val + " >= 0) {");
            if (relative) {
                final String startExpr = start != null ? writer.use(start) : val;
                final String endExpr = end != null ? writer.use(end) : val;
                writer.call(
                        "            ",
                        varName,
                        "setPaddingRelative",
                        startExpr + ", " + val + ", " + endExpr + ", " + val);
            } else {
                writer.call(
                        "            ",
                        varName,
                        "setPadding",
                        val + ", " + val + ", " + val + ", " + val);
            }
            final boolean hasFallback =
                    horiz != null
                            || vert != null
                            || start != null
                            || end != null
                            || left != null
                            || top != null
                            || right != null
                            || bottom != null;
            if (hasFallback) {
                writer.line("        } else {");
                emitNonAllPadding(
                        writer,
                        varName,
                        kind,
                        hasStyle,
                        hasBackground,
                        effectiveRtl,
                        horiz,
                        vert,
                        start,
                        end,
                        left,
                        top,
                        right,
                        bottom,
                        "            ");
            }
            writer.line("        }");
            return;
        }

        emitNonAllPadding(
                writer,
                varName,
                kind,
                hasStyle,
                hasBackground,
                effectiveRtl,
                horiz,
                vert,
                start,
                end,
                left,
                top,
                right,
                bottom,
                "        ");
    }

    private static void emitNonAllPadding(
            final JavaSourceWriter writer,
            final String varName,
            final ViewKind kind,
            final boolean hasStyle,
            final boolean hasBackground,
            final Boolean effectiveRtl,
            final ValueParser.DimExpr horiz,
            final ValueParser.DimExpr vert,
            final ValueParser.DimExpr start,
            final ValueParser.DimExpr end,
            final ValueParser.DimExpr left,
            final ValueParser.DimExpr top,
            final ValueParser.DimExpr right,
            final ValueParser.DimExpr bottom,
            final String indent) {
        final boolean relative = start != null || end != null;
        final boolean horizIsRuntime =
                horiz != null && horiz.sign() == ValueParser.SignKind.RUNTIME_DIMEN;
        final boolean vertIsRuntime =
                vert != null && vert.sign() == ValueParser.SignKind.RUNTIME_DIMEN;
        final boolean mayHaveExistingPadding =
                hasStyle || hasBackground || kind == ViewKind.CUSTOM || kind.defStyleAttr != null;

        if (relative) {
            emitRelativeNonAllPadding(
                    writer,
                    varName,
                    mayHaveExistingPadding,
                    effectiveRtl,
                    horiz,
                    horizIsRuntime,
                    vert,
                    vertIsRuntime,
                    start,
                    end,
                    top,
                    bottom,
                    indent);
            return;
        }

        final boolean preserveRelative =
                hasStyle || kind == ViewKind.CUSTOM || kind.defStyleAttr != null;
        if (horiz == null && left == null && right == null) {
            emitVerticalOnlyPadding(
                    writer, varName, preserveRelative, vert, vertIsRuntime, top, bottom, indent);
            return;
        }

        if (horizIsRuntime && left == null && right == null) {
            final String hVar =
                    writer.emitLocalIntIndented(
                            indent, varName + "PaddingHorizontal", writer.use(horiz));
            final String vVar =
                    vertIsRuntime
                            ? writer.emitLocalIntIndented(
                                    indent, varName + "PaddingVertical", writer.use(vert))
                            : (vert != null
                                    ? writer.emitSharedLocalIndented(
                                            indent, vert, 2, varName + "PaddingVertical")
                                    : null);
            writer.line(indent, "if (" + hVar + " >= 0) {");
            final String topExpr =
                    resolveEdgePaddingExpr(
                            writer, varName, vVar, vertIsRuntime, top, ".getPaddingTop()");
            final String bottomExpr =
                    resolveEdgePaddingExpr(
                            writer, varName, vVar, vertIsRuntime, bottom, ".getPaddingBottom()");
            writer.call(
                    indent + "    ",
                    varName,
                    "setPadding",
                    hVar + ", " + topExpr + ", " + hVar + ", " + bottomExpr);
            if (vert != null || top != null || bottom != null) {
                if (vertIsRuntime && top == null && bottom == null) {
                    writer.line(indent, "} else if (" + vVar + " >= 0) {");
                    emitVerticalPaddingCall(
                            writer, varName, preserveRelative, vVar, vVar, indent + "    ");
                } else {
                    writer.line(indent, "} else {");
                    emitVerticalPaddingResolved(
                            writer,
                            varName,
                            preserveRelative,
                            vVar,
                            vertIsRuntime,
                            top,
                            bottom,
                            indent + "    ");
                }
            }
            writer.line(indent, "}");
            return;
        }

        final String baseHoriz =
                horizIsRuntime
                        ? writer.emitLocalIntIndented(
                                indent, varName + "PaddingHorizontal", writer.use(horiz))
                        : writer.emitSharedLocalIndented(
                                indent,
                                horiz,
                                horiz != null ? 2 : 0,
                                varName + "PaddingHorizontal");
        final String baseVert =
                vertIsRuntime
                        ? writer.emitLocalIntIndented(
                                indent, varName + "PaddingVertical", writer.use(vert))
                        : writer.emitSharedLocalIndented(
                                indent, vert, vert != null ? 2 : 0, varName + "PaddingVertical");

        final String leftExpr =
                resolveEdgePaddingExpr(
                        writer, varName, baseHoriz, horizIsRuntime, left, ".getPaddingLeft()");
        final String rightExpr =
                resolveEdgePaddingExpr(
                        writer, varName, baseHoriz, horizIsRuntime, right, ".getPaddingRight()");
        final String topExpr =
                resolveEdgePaddingExpr(
                        writer, varName, baseVert, vertIsRuntime, top, ".getPaddingTop()");
        final String bottomExpr =
                resolveEdgePaddingExpr(
                        writer, varName, baseVert, vertIsRuntime, bottom, ".getPaddingBottom()");
        writer.call(
                indent,
                varName,
                "setPadding",
                leftExpr + ", " + topExpr + ", " + rightExpr + ", " + bottomExpr);
    }

    private static void emitRelativeNonAllPadding(
            final JavaSourceWriter writer,
            final String varName,
            final boolean mayHaveExistingPadding,
            final Boolean effectiveRtl,
            final ValueParser.DimExpr horiz,
            final boolean horizIsRuntime,
            final ValueParser.DimExpr vert,
            final boolean vertIsRuntime,
            final ValueParser.DimExpr start,
            final ValueParser.DimExpr end,
            final ValueParser.DimExpr top,
            final ValueParser.DimExpr bottom,
            final String indent) {
        final String baseHoriz;
        if (horizIsRuntime && (start == null || end == null)) {
            baseHoriz =
                    writer.emitLocalIntIndented(
                            indent, varName + "PaddingHorizontal", writer.use(horiz));
        } else if (horiz != null && (start == null || end == null)) {
            final int horizUses = (start == null ? 1 : 0) + (end == null ? 1 : 0);
            baseHoriz =
                    writer.emitSharedLocalIndented(
                            indent, horiz, horizUses, varName + "PaddingHorizontal");
        } else {
            baseHoriz = null;
        }
        final String baseVert =
                vertIsRuntime
                        ? writer.emitLocalIntIndented(
                                indent, varName + "PaddingVertical", writer.use(vert))
                        : (vert != null
                                ? writer.emitSharedLocalIndented(
                                        indent, vert, 2, varName + "PaddingVertical")
                                : null);

        final String startExpr =
                resolveRelativeEdgeExpr(
                        writer,
                        varName,
                        true,
                        start,
                        baseHoriz,
                        horizIsRuntime,
                        mayHaveExistingPadding,
                        effectiveRtl);
        final String endExpr =
                resolveRelativeEdgeExpr(
                        writer,
                        varName,
                        false,
                        end,
                        baseHoriz,
                        horizIsRuntime,
                        mayHaveExistingPadding,
                        effectiveRtl);
        final String topExpr =
                resolveEdgePaddingExpr(
                        writer, varName, baseVert, vertIsRuntime, top, ".getPaddingTop()");
        final String bottomExpr =
                resolveEdgePaddingExpr(
                        writer, varName, baseVert, vertIsRuntime, bottom, ".getPaddingBottom()");

        writer.call(
                indent,
                varName,
                "setPaddingRelative",
                startExpr + ", " + topExpr + ", " + endExpr + ", " + bottomExpr);
    }

    private static String resolveRelativeEdgeExpr(
            final JavaSourceWriter writer,
            final String varName,
            final boolean isStart,
            final ValueParser.DimExpr edge,
            final String baseHoriz,
            final boolean horizIsRuntime,
            final boolean mayHaveExistingPadding,
            final Boolean effectiveRtl) {
        if (edge != null) {
            return writer.use(edge);
        }
        if (baseHoriz != null) {
            if (horizIsRuntime) {
                final String fallback =
                        existingRelativePaddingExpr(
                                writer, varName, isStart, mayHaveExistingPadding, effectiveRtl);
                return baseHoriz + " >= 0 ? " + baseHoriz + " : " + parenthesizeIfTernary(fallback);
            }
            return baseHoriz;
        }
        return existingRelativePaddingExpr(
                writer, varName, isStart, mayHaveExistingPadding, effectiveRtl);
    }

    private static String resolveEdgePaddingExpr(
            final JavaSourceWriter writer,
            final String varName,
            final String baseAxis,
            final boolean axisIsRuntime,
            final ValueParser.DimExpr edge,
            final String getterSuffix) {
        if (baseAxis != null) {
            return axisIsRuntime
                    ? baseAxis
                            + " >= 0 ? "
                            + baseAxis
                            + " : "
                            + (edge != null ? writer.use(edge) : varName + getterSuffix)
                    : baseAxis;
        }
        return edge != null ? writer.use(edge) : varName + getterSuffix;
    }

    private static void emitVerticalOnlyPadding(
            final JavaSourceWriter writer,
            final String varName,
            final boolean preserveRelative,
            final ValueParser.DimExpr vert,
            final boolean vertIsRuntime,
            final ValueParser.DimExpr top,
            final ValueParser.DimExpr bottom,
            final String indent) {
        if (vertIsRuntime) {
            final String vVar =
                    writer.emitLocalIntIndented(
                            indent, varName + "PaddingVertical", writer.use(vert));
            if (top == null && bottom == null) {
                writer.line(indent, "if (" + vVar + " >= 0) {");
                emitVerticalPaddingCall(
                        writer, varName, preserveRelative, vVar, vVar, indent + "    ");
                writer.line(indent, "}");
                return;
            }
            emitVerticalPaddingResolved(
                    writer, varName, preserveRelative, vVar, true, top, bottom, indent);
            return;
        }
        final String baseVert =
                writer.emitSharedLocalIndented(
                        indent, vert, vert != null ? 2 : 0, varName + "PaddingVertical");
        emitVerticalPaddingResolved(
                writer, varName, preserveRelative, baseVert, false, top, bottom, indent);
    }

    private static void emitVerticalPaddingResolved(
            final JavaSourceWriter writer,
            final String varName,
            final boolean preserveRelative,
            final String baseVert,
            final boolean vertIsRuntime,
            final ValueParser.DimExpr top,
            final ValueParser.DimExpr bottom,
            final String indent) {
        String topExpr =
                resolveEdgePaddingExpr(
                        writer, varName, baseVert, vertIsRuntime, top, ".getPaddingTop()");
        String bottomExpr =
                resolveEdgePaddingExpr(
                        writer, varName, baseVert, vertIsRuntime, bottom, ".getPaddingBottom()");
        if (preserveRelative) {
            if ((baseVert == null || vertIsRuntime)
                    && (top != null || vertIsRuntime)
                    && (ValueParser.isNonTrivialExpr(topExpr) || topExpr.contains("?"))) {
                topExpr = writer.emitLocalIntIndented(indent, varName + "PaddingTop", topExpr);
            }
            if ((baseVert == null || vertIsRuntime)
                    && (bottom != null || vertIsRuntime)
                    && (ValueParser.isNonTrivialExpr(bottomExpr) || bottomExpr.contains("?"))) {
                bottomExpr =
                        writer.emitLocalIntIndented(indent, varName + "PaddingBottom", bottomExpr);
            }
        }
        emitVerticalPaddingCall(writer, varName, preserveRelative, topExpr, bottomExpr, indent);
    }

    private static void emitVerticalPaddingCall(
            final JavaSourceWriter writer,
            final String varName,
            final boolean preserveRelative,
            final String topExpr,
            final String bottomExpr,
            final String indent) {
        if (preserveRelative) {
            writer.line(indent, "if (" + varName + ".isPaddingRelative()) {");
            writer.call(
                    indent + "    ",
                    varName,
                    "setPaddingRelative",
                    varName
                            + ".getPaddingStart(), "
                            + topExpr
                            + ", "
                            + varName
                            + ".getPaddingEnd(), "
                            + bottomExpr);
            writer.line(indent, "} else {");
            writer.call(
                    indent + "    ",
                    varName,
                    "setPadding",
                    varName
                            + ".getPaddingLeft(), "
                            + topExpr
                            + ", "
                            + varName
                            + ".getPaddingRight(), "
                            + bottomExpr);
            writer.line(indent, "}");
        } else {
            writer.call(
                    indent,
                    varName,
                    "setPadding",
                    varName
                            + ".getPaddingLeft(), "
                            + topExpr
                            + ", "
                            + varName
                            + ".getPaddingRight(), "
                            + bottomExpr);
        }
    }

    private static String existingRelativePaddingExpr(
            final JavaSourceWriter writer,
            final String varName,
            final boolean isStart,
            final boolean mayHaveExistingPadding,
            final Boolean effectiveRtl) {
        if (!mayHaveExistingPadding) {
            return varName + (isStart ? ".getPaddingStart()" : ".getPaddingEnd()");
        }
        if (Boolean.TRUE.equals(effectiveRtl)) {
            return varName
                    + ".isPaddingRelative() ? "
                    + varName
                    + (isStart ? ".getPaddingStart() : " : ".getPaddingEnd() : ")
                    + varName
                    + (isStart ? ".getPaddingRight()" : ".getPaddingLeft()");
        }
        if (Boolean.FALSE.equals(effectiveRtl)) {
            return varName
                    + ".isPaddingRelative() ? "
                    + varName
                    + (isStart ? ".getPaddingStart() : " : ".getPaddingEnd() : ")
                    + varName
                    + (isStart ? ".getPaddingLeft()" : ".getPaddingRight()");
        }
        if (isStart) {
            writer.requireHelper(HelperId.EXISTING_PADDING_START);
            return "existingPaddingStart(" + varName + ", context)";
        }
        writer.requireHelper(HelperId.EXISTING_PADDING_END);
        return "existingPaddingEnd(" + varName + ", context)";
    }

    private static String parenthesizeIfTernary(final String expr) {
        return expr.contains("?") ? "(" + expr + ")" : expr;
    }
}
