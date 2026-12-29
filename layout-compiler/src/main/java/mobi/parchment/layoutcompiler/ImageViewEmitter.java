// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import java.util.Map;

/** Stage 3 emitter for {@code ImageView} and {@code ImageButton} attributes. */
final class ImageViewEmitter {
    private ImageViewEmitter() {}

    static void emit(
            final JavaSourceWriter writer,
            final String varName,
            final ViewKind kind,
            final boolean hasStyle,
            final Map<String, XmlAttribute> attrs,
            final String sourceName,
            final int line) {
        if (!kind.isImageViewFamily() && kind != ViewKind.CUSTOM) {
            return;
        }
        final StringBuilder body = writer.body();
        if (attrs.containsKey("scaleType")) {
            final String val = attrs.get("scaleType").getValue();
            final String enumName = AndroidAttributeTables.SCALE_TYPES.get(val);
            if (enumName == null) {
                throw ValueParser.invalidValue("android:scaleType", val, sourceName, line);
            }
            writer.addImport("android.widget.ImageView");
            body.append("        ")
                    .append(varName)
                    .append(".setScaleType(ImageView.ScaleType.")
                    .append(enumName)
                    .append(");\n");
        }
        if (attrs.containsKey("src")) {
            emitImageSrc(writer, varName, attrs.get("src").getValue(), sourceName, line);
        }
        if (attrs.containsKey("adjustViewBounds")) {
            final String adjust =
                    writer.use(
                            ValueParser.parseBooleanExpr(
                                    attrs.get("adjustViewBounds").getValue(),
                                    "adjustViewBounds",
                                    sourceName,
                                    line));
            body.append("        ")
                    .append(varName)
                    .append(".setAdjustViewBounds(")
                    .append(adjust)
                    .append(");\n");
        }
        if (attrs.containsKey("tint")) {
            emitImageTint(
                    writer,
                    varName,
                    kind,
                    hasStyle,
                    attrs.get("tint").getValue(),
                    sourceName,
                    line);
        }
    }

    private static void emitImageSrc(
            final JavaSourceWriter writer,
            final String varName,
            final String value,
            final String sourceName,
            final int line) {
        final StringBuilder body = writer.body();
        if ("@null".equals(value)) {
            body.append("        ").append(varName).append(".setImageDrawable(null);\n");
            return;
        }
        if (value.startsWith("#")) {
            final String hex = ValueParser.parseHexColor(value, "android:src", sourceName, line);
            writer.addImport("android.graphics.drawable.ColorDrawable");
            body.append("        ")
                    .append(varName)
                    .append(".setImageDrawable(new ColorDrawable(")
                    .append(hex)
                    .append("));\n");
            return;
        }
        final ValueParser.ResourceRef themeRef = ValueParser.parseThemeAttrRef(value);
        if (themeRef != null) {
            writer.requireHelper(HelperId.RESOLVE_THEME_DRAWABLE);
            body.append("        ")
                    .append(varName)
                    .append(".setImageDrawable(resolveThemeDrawable(context, ")
                    .append(writer.use(themeRef))
                    .append("));\n");
            return;
        }
        final ValueParser.ResourceRef resRef =
                ValueParser.parseResourceRef(value, "drawable", "color", "mipmap");
        if (resRef != null) {
            body.append("        ")
                    .append(varName)
                    .append(".setImageResource(")
                    .append(writer.use(resRef))
                    .append(");\n");
            return;
        }
        throw ValueParser.invalidValue("android:src", value, sourceName, line);
    }

    private static void emitImageTint(
            final JavaSourceWriter writer,
            final String varName,
            final ViewKind kind,
            final boolean hasStyle,
            final String value,
            final String sourceName,
            final int line) {
        final StringBuilder body = writer.body();
        if ("@null".equals(value)) {
            body.append("        ").append(varName).append(".setImageTintList(null);\n");
            return;
        }
        if (value.startsWith("#")) {
            final String hex = ValueParser.parseHexColor(value, "android:tint", sourceName, line);
            writer.addImport("android.content.res.ColorStateList");
            body.append("        ")
                    .append(varName)
                    .append(".setImageTintList(ColorStateList.valueOf(")
                    .append(hex)
                    .append("));\n");
            emitImageTintMode(writer, varName, kind, hasStyle, "        ");
            return;
        }
        final ValueParser.ResourceRef themeRef = ValueParser.parseThemeAttrRef(value);
        if (themeRef != null) {
            writer.requireHelper(HelperId.RESOLVE_THEME_COLOR_STATE_LIST);
            final String tintVar = varName + "Tint";
            body.append("        final ColorStateList ")
                    .append(tintVar)
                    .append(" = resolveThemeColorStateList(context, ")
                    .append(writer.use(themeRef))
                    .append(");\n");
            body.append("        if (").append(tintVar).append(" != null) {\n");
            body.append("            ")
                    .append(varName)
                    .append(".setImageTintList(")
                    .append(tintVar)
                    .append(");\n");
            emitImageTintMode(writer, varName, kind, hasStyle, "            ");
            body.append("        }\n");
            return;
        }
        final ValueParser.ResourceRef colorRef =
                ValueParser.parseResourceRef(value, "color", null, null);
        if (colorRef != null) {
            writer.requireHelper(HelperId.RESOLVE_COLOR_STATE_LIST);
            final String tintVar = varName + "Tint";
            body.append("        final ColorStateList ")
                    .append(tintVar)
                    .append(" = resolveColorStateList(context, ")
                    .append(writer.use(colorRef))
                    .append(");\n");
            body.append("        if (").append(tintVar).append(" != null) {\n");
            body.append("            ")
                    .append(varName)
                    .append(".setImageTintList(")
                    .append(tintVar)
                    .append(");\n");
            emitImageTintMode(writer, varName, kind, hasStyle, "            ");
            body.append("        }\n");
            return;
        }
        throw ValueParser.invalidValue("android:tint", value, sourceName, line);
    }

    private static void emitImageTintMode(
            final JavaSourceWriter writer,
            final String varName,
            final ViewKind kind,
            final boolean hasStyle,
            final String indent) {
        final StringBuilder body = writer.body();
        writer.addImport("android.graphics.PorterDuff");
        if (!hasStyle && kind != ViewKind.CUSTOM) {
            body.append(indent)
                    .append(varName)
                    .append(".setImageTintMode(PorterDuff.Mode.SRC_ATOP);\n");
        } else {
            body.append(indent)
                    .append("if (")
                    .append(varName)
                    .append(".getImageTintMode() == null) {\n");
            body.append(indent)
                    .append("    ")
                    .append(varName)
                    .append(".setImageTintMode(PorterDuff.Mode.SRC_ATOP);\n");
            body.append(indent).append("}\n");
        }
    }
}
