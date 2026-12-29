// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import java.util.Map;

/** Stage 3 emitter for {@code ProgressBar} and {@code CompoundButton} family attributes. */
final class CompoundViewEmitter {
    private CompoundViewEmitter() {}

    static void emitProgressBar(
            final JavaSourceWriter writer,
            final String varName,
            final ViewKind kind,
            final Map<String, XmlAttribute> attrs,
            final String sourceName,
            final int line) {
        if (kind != ViewKind.PROGRESS_BAR && kind != ViewKind.CUSTOM) {
            return;
        }
        final StringBuilder body = writer.body();
        // Exact AOSP order: setIndeterminate(false) -> setMax -> setProgress ->
        // setIndeterminate(true)
        final ValueParser.BoolExpr indeterminate =
                attrs.containsKey("indeterminate")
                        ? ValueParser.parseBooleanExpr(
                                attrs.get("indeterminate").getValue(),
                                "indeterminate",
                                sourceName,
                                line)
                        : null;
        final String indeterminateVar =
                indeterminate != null && indeterminate.literal() == null
                        ? varName + "Indeterminate"
                        : null;
        if (indeterminateVar != null) {
            body.append("        final boolean ")
                    .append(indeterminateVar)
                    .append(" = ")
                    .append(writer.use(indeterminate))
                    .append(";\n");
            body.append("        if (!").append(indeterminateVar).append(") {\n");
            body.append("            ").append(varName).append(".setIndeterminate(false);\n");
            body.append("        }\n");
        } else if (indeterminate != null && Boolean.FALSE.equals(indeterminate.literal())) {
            body.append("        ").append(varName).append(".setIndeterminate(false);\n");
        }
        if (attrs.containsKey("max")) {
            final String maxExpr =
                    writer.use(
                            ValueParser.parseNonNegativeIntExpr(
                                    attrs.get("max").getValue(), "max", sourceName, line));
            body.append("        ")
                    .append(varName)
                    .append(".setMax(")
                    .append(maxExpr)
                    .append(");\n");
        }
        if (attrs.containsKey("progress")) {
            final String progressExpr =
                    writer.use(
                            ValueParser.parseNonNegativeIntExpr(
                                    attrs.get("progress").getValue(),
                                    "progress",
                                    sourceName,
                                    line));
            body.append("        ")
                    .append(varName)
                    .append(".setProgress(")
                    .append(progressExpr)
                    .append(");\n");
        }
        if (indeterminateVar != null) {
            body.append("        if (").append(indeterminateVar).append(") {\n");
            body.append("            ").append(varName).append(".setIndeterminate(true);\n");
            body.append("        }\n");
        } else if (indeterminate != null && Boolean.TRUE.equals(indeterminate.literal())) {
            body.append("        ").append(varName).append(".setIndeterminate(true);\n");
        }
    }

    static void emitCompoundButton(
            final JavaSourceWriter writer,
            final String varName,
            final ViewKind kind,
            final Map<String, XmlAttribute> attrs,
            final String sourceName,
            final int line) {
        if (!kind.isCompoundButton() && kind != ViewKind.CUSTOM) {
            return;
        }
        final StringBuilder body = writer.body();
        // CompoundButton attributes: button BEFORE checked
        if (attrs.containsKey("button")) {
            emitCompoundButtonDrawable(
                    writer, varName, attrs.get("button").getValue(), sourceName, line);
        }
        if (attrs.containsKey("checked")) {
            final String checked =
                    writer.use(
                            ValueParser.parseBooleanExpr(
                                    attrs.get("checked").getValue(), "checked", sourceName, line));
            body.append("        ")
                    .append(varName)
                    .append(".setChecked(")
                    .append(checked)
                    .append(");\n");
        }
    }

    private static void emitCompoundButtonDrawable(
            final JavaSourceWriter writer,
            final String varName,
            final String value,
            final String sourceName,
            final int line) {
        final StringBuilder body = writer.body();
        if ("@null".equals(value)) {
            body.append("        ").append(varName).append(".setButtonDrawable(null);\n");
            return;
        }
        if (value.startsWith("#")) {
            final String hex = ValueParser.parseHexColor(value, "android:button", sourceName, line);
            writer.addImport("android.graphics.drawable.ColorDrawable");
            body.append("        ")
                    .append(varName)
                    .append(".setButtonDrawable(new ColorDrawable(")
                    .append(hex)
                    .append("));\n");
            return;
        }
        final ValueParser.ResourceRef themeRef = ValueParser.parseThemeAttrRef(value);
        if (themeRef != null) {
            writer.requireHelper(HelperId.RESOLVE_THEME_DRAWABLE);
            body.append("        ")
                    .append(varName)
                    .append(".setButtonDrawable(resolveThemeDrawable(context, ")
                    .append(writer.use(themeRef))
                    .append("));\n");
            return;
        }
        final ValueParser.ResourceRef resRef =
                ValueParser.parseResourceRef(value, "drawable", "color", null);
        if (resRef != null) {
            body.append("        ")
                    .append(varName)
                    .append(".setButtonDrawable(")
                    .append(writer.use(resRef))
                    .append(");\n");
            return;
        }
        throw ValueParser.invalidValue("android:button", value, sourceName, line);
    }
}
