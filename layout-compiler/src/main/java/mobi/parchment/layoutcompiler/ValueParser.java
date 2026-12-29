// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Stage 2 pure, side-effect-free Android XML attribute value parser. Returns immutable expression
 * descriptors carrying exact resource/import/helper requirements without mutating any writer state.
 */
final class ValueParser {
    private static final Pattern DIMENSION_PATTERN =
            Pattern.compile("^([+-]?(?:\\d+(?:\\.\\d+)?|\\.\\d+))(dp|dip|sp|px)$");
    private static final Pattern INTEGER_PATTERN = Pattern.compile("^[+-]?\\d+$");
    private static final float MAX_ABS_DIMENSION = 1_000_000f;

    private ValueParser() {}

    enum SignKind {
        NON_NEGATIVE_LITERAL,
        NEGATIVE_LITERAL,
        RUNTIME_DIMEN
    }

    record DimExpr(String code, HelperId helper, boolean usesAppR, SignKind sign) {}

    record ResourceRef(String code, boolean usesAppR) {}

    record StyleRef(String code, boolean isThemeAttr, boolean usesAppR) {}

    record BoolExpr(String code, Boolean literal, boolean usesAppR) {}

    record CodeExpr(
            String code, boolean usesAppR, String requiredImport, HelperId requiredHelper) {}

    static DimExpr parseLayoutSize(
            final String rawValue, final String attrName, final String sourceName, final int line) {
        final String value = rawValue.trim();
        if ("match_parent".equals(value) || "fill_parent".equals(value)) {
            return new DimExpr(
                    "ViewGroup.LayoutParams.MATCH_PARENT",
                    null,
                    false,
                    SignKind.NON_NEGATIVE_LITERAL);
        }
        if ("wrap_content".equals(value)) {
            return new DimExpr(
                    "ViewGroup.LayoutParams.WRAP_CONTENT",
                    null,
                    false,
                    SignKind.NON_NEGATIVE_LITERAL);
        }
        return parseDimPx(value, attrName, false, 0, sourceName, line);
    }

    static DimExpr parseDimPx(
            final String rawValue,
            final String attrName,
            final boolean allowNegative,
            final String sourceName,
            final int line) {
        return parseDimPx(rawValue, attrName, allowNegative, 0, sourceName, line);
    }

    static DimExpr parseDimPx(
            final String rawValue,
            final String attrName,
            final boolean allowNegative,
            final int unresolvedThemeDefault,
            final String sourceName,
            final int line) {
        final String value = rawValue.trim();
        final ResourceRef themeRef = parseThemeAttrRef(value);
        if (themeRef != null) {
            return new DimExpr(
                    "resolveThemeDimenPx(context, "
                            + themeRef.code()
                            + ", "
                            + unresolvedThemeDefault
                            + ")",
                    HelperId.RESOLVE_THEME_DIMEN_PX,
                    themeRef.usesAppR(),
                    SignKind.RUNTIME_DIMEN);
        }
        final ResourceRef dimenRef = parseResourceRef(value, "dimen", null, null);
        if (dimenRef != null) {
            return new DimExpr(
                    "context.getResources().getDimensionPixelSize(" + dimenRef.code() + ")",
                    null,
                    dimenRef.usesAppR(),
                    SignKind.RUNTIME_DIMEN);
        }
        final Matcher matcher = DIMENSION_PATTERN.matcher(value);
        if (!matcher.matches()) {
            throw invalidValue("android:" + attrName, rawValue, sourceName, line);
        }
        final float amount =
                parseDimensionAmount(
                        matcher.group(1), "android:" + attrName, allowNegative, sourceName, line);
        final String unit = matcher.group(2);
        final SignKind sign =
                amount < 0f ? SignKind.NEGATIVE_LITERAL : SignKind.NON_NEGATIVE_LITERAL;
        if (amount == 0f) {
            return new DimExpr("0", null, false, SignKind.NON_NEGATIVE_LITERAL);
        }
        if ("px".equals(unit)) {
            int rounded = (int) (amount >= 0f ? amount + 0.5f : amount - 0.5f);
            if (rounded == 0) {
                rounded = amount > 0f ? 1 : -1;
            }
            return new DimExpr(Integer.toString(rounded), null, false, sign);
        }
        if ("dp".equals(unit) || "dip".equals(unit)) {
            return new DimExpr(
                    "dpToPx(context, " + formatFloat(amount) + ")", HelperId.DP_TO_PX, false, sign);
        }
        return new DimExpr(
                "spToPx(context, " + formatFloat(amount) + ")", HelperId.SP_TO_PX, false, sign);
    }

    static DimExpr parseDimFloat(
            final String rawValue,
            final String attrName,
            final boolean allowNegative,
            final String sourceName,
            final int line) {
        final String value = rawValue.trim();
        final ResourceRef themeRef = parseThemeAttrRef(value);
        if (themeRef != null) {
            return new DimExpr(
                    "resolveThemeDimenFloat(context, " + themeRef.code() + ")",
                    HelperId.RESOLVE_THEME_DIMEN_FLOAT,
                    themeRef.usesAppR(),
                    SignKind.RUNTIME_DIMEN);
        }
        final ResourceRef dimenRef = parseResourceRef(value, "dimen", null, null);
        if (dimenRef != null) {
            return new DimExpr(
                    "context.getResources().getDimension(" + dimenRef.code() + ")",
                    null,
                    dimenRef.usesAppR(),
                    SignKind.RUNTIME_DIMEN);
        }
        final Matcher matcher = DIMENSION_PATTERN.matcher(value);
        if (!matcher.matches()) {
            throw invalidValue("android:" + attrName, rawValue, sourceName, line);
        }
        final float amount =
                parseDimensionAmount(
                        matcher.group(1), "android:" + attrName, allowNegative, sourceName, line);
        final String unit = matcher.group(2);
        final SignKind sign =
                amount < 0f ? SignKind.NEGATIVE_LITERAL : SignKind.NON_NEGATIVE_LITERAL;
        if (amount == 0f) {
            return new DimExpr("0f", null, false, SignKind.NON_NEGATIVE_LITERAL);
        }
        if ("px".equals(unit)) {
            return new DimExpr(formatFloat(amount), null, false, sign);
        }
        if ("dp".equals(unit) || "dip".equals(unit)) {
            return new DimExpr(
                    "dpToPxFloat(context, " + formatFloat(amount) + ")",
                    HelperId.DP_TO_PX_FLOAT,
                    false,
                    sign);
        }
        return new DimExpr(
                "spToPxFloat(context, " + formatFloat(amount) + ")",
                HelperId.SP_TO_PX_FLOAT,
                false,
                sign);
    }

    static ResourceRef parseIdRef(
            final String rawValue, final String attrName, final String sourceName, final int line) {
        final String value = rawValue.trim();
        if (value.startsWith("@+id/") || value.startsWith("@id/")) {
            final String name = value.substring(value.indexOf('/') + 1);
            if (!Identifiers.isValidResourceName(name)) {
                throw invalidValue("android:" + attrName, rawValue, sourceName, line);
            }
            return new ResourceRef("R.id." + name, true);
        }
        if (value.startsWith("@android:id/")) {
            final String name = value.substring(12);
            if (!Identifiers.isValidResourceName(name)) {
                throw invalidValue("android:" + attrName, rawValue, sourceName, line);
            }
            return new ResourceRef("android.R.id." + name, false);
        }
        throw invalidValue("android:" + attrName, rawValue, sourceName, line);
    }

    static StyleRef parseStyleRef(
            final String rawValue, final String attrName, final String sourceName, final int line) {
        final String value = rawValue.trim();
        final ResourceRef themeRef = parseThemeAttrRef(value);
        if (themeRef != null) {
            return new StyleRef(themeRef.code(), true, themeRef.usesAppR());
        }
        if (value.startsWith("@style/")) {
            final String normalized = Identifiers.normalizeStyleName(value.substring(7));
            if (normalized == null) {
                throw invalidValue(attrName, rawValue, sourceName, line);
            }
            return new StyleRef("R.style." + normalized, false, true);
        }
        if (value.startsWith("@android:style/")) {
            final String normalized = Identifiers.normalizeStyleName(value.substring(15));
            if (normalized == null) {
                throw invalidValue(attrName, rawValue, sourceName, line);
            }
            return new StyleRef("android.R.style." + normalized, false, false);
        }
        throw invalidValue(attrName, rawValue, sourceName, line);
    }

    static ResourceRef parseThemeAttrRef(final String value) {
        final String trimmed = value.trim();
        if (!trimmed.startsWith("?") || trimmed.length() < 2) {
            return null;
        }
        final String rest = trimmed.substring(1);
        final boolean isAndroid = rest.startsWith("android:");
        final String bodyPart = isAndroid ? rest.substring(8) : rest;
        final String attrName;
        final int slash = bodyPart.indexOf('/');
        if (slash >= 0) {
            if (!"attr".equals(bodyPart.substring(0, slash))) {
                return null;
            }
            attrName = bodyPart.substring(slash + 1);
        } else {
            attrName = bodyPart;
        }
        if (!Identifiers.isValidResourceName(attrName)) {
            return null;
        }
        return isAndroid
                ? new ResourceRef("android.R.attr." + attrName, false)
                : new ResourceRef("R.attr." + attrName, true);
    }

    static ResourceRef parseResourceRef(
            final String value, final String type1, final String type2, final String type3) {
        final String trimmed = value.trim();
        if (!trimmed.startsWith("@")) {
            return null;
        }
        final boolean isAndroid = trimmed.startsWith("@android:");
        final String rest = isAndroid ? trimmed.substring(9) : trimmed.substring(1);
        final int slash = rest.indexOf('/');
        if (slash <= 0 || slash == rest.length() - 1) {
            return null;
        }
        final String resType = rest.substring(0, slash);
        final String resName = rest.substring(slash + 1);
        if (!resType.equals(type1) && !resType.equals(type2) && !resType.equals(type3)) {
            return null;
        }
        if (!Identifiers.isValidResourceName(resName)) {
            return null;
        }
        return isAndroid
                ? new ResourceRef("android.R." + resType + "." + resName, false)
                : new ResourceRef("R." + resType + "." + resName, true);
    }

    static CodeExpr parseDrawableExpr(
            final String value, final String attrName, final String sourceName, final int line) {
        if ("@null".equals(value)) {
            return new CodeExpr("null", false, null, null);
        }
        if (value.startsWith("#")) {
            final String hex = parseHexColor(value, "android:" + attrName, sourceName, line);
            return new CodeExpr(
                    "new ColorDrawable(" + hex + ")",
                    false,
                    "android.graphics.drawable.ColorDrawable",
                    null);
        }
        final ResourceRef themeRef = parseThemeAttrRef(value);
        if (themeRef != null) {
            return new CodeExpr(
                    "resolveThemeDrawable(context, " + themeRef.code() + ")",
                    themeRef.usesAppR(),
                    null,
                    HelperId.RESOLVE_THEME_DRAWABLE);
        }
        final ResourceRef resRef = parseResourceRef(value, "drawable", "color", null);
        if (resRef != null) {
            return new CodeExpr(
                    "context.getDrawable(" + resRef.code() + ")", resRef.usesAppR(), null, null);
        }
        throw invalidValue("android:" + attrName, value, sourceName, line);
    }

    static CodeExpr parseTagExpr(final String value, final String sourceName, final int line) {
        return parseCharSequenceExpr(value, "tag", sourceName, line);
    }

    static CodeExpr parseCharSequenceExpr(
            final String value, final String attrName, final String sourceName, final int line) {
        if ("@null".equals(value)) {
            return new CodeExpr("null", false, null, null);
        }
        if (value.startsWith("?")) {
            throw invalidValue("android:" + attrName, value, sourceName, line);
        }
        if (value.startsWith("@")) {
            final ResourceRef strRef = parseResourceRef(value, "string", null, null);
            if (strRef == null) {
                throw invalidValue("android:" + attrName, value, sourceName, line);
            }
            return new CodeExpr(
                    "context.getText(" + strRef.code() + ")", strRef.usesAppR(), null, null);
        }
        return new CodeExpr(toJavaStringLiteral(unescapeAndroidString(value)), false, null, null);
    }

    static CodeExpr parseGravity(
            final String rawValue, final String attrName, final String sourceName, final int line) {
        return parseFlagSet(
                rawValue,
                "android:" + attrName,
                AndroidAttributeTables.GRAVITY_FLAGS,
                "android.view.Gravity",
                sourceName,
                line);
    }

    static CodeExpr parseForegroundGravity(
            final String rawValue, final String sourceName, final int line) {
        return parseFlagSet(
                rawValue,
                "android:foregroundGravity",
                AndroidAttributeTables.FOREGROUND_GRAVITY_FLAGS,
                "android.view.Gravity",
                sourceName,
                line);
    }

    static CodeExpr parseInputType(final String rawValue, final String sourceName, final int line) {
        final String trimmed = rawValue.trim();
        if (trimmed.isEmpty()) {
            throw invalidValue("android:inputType", rawValue, sourceName, line);
        }
        final Set<String> constants = new LinkedHashSet<>();
        for (final String part : trimmed.split("\\|", -1)) {
            final String token = part.trim();
            final String unsupportedApi =
                    AndroidAttributeTables.UNSUPPORTED_INPUT_TYPE_FLAGS.get(token);
            if (unsupportedApi != null) {
                throw LayoutCompilationException.unsupported(
                        sourceName,
                        line,
                        "Unsupported android:inputType flag '"
                                + token
                                + "' (requires "
                                + unsupportedApi
                                + ").");
            }
            final List<String> flagConsts = AndroidAttributeTables.INPUT_TYPE_FLAGS.get(token);
            if (flagConsts == null) {
                throw invalidValue("android:inputType", rawValue, sourceName, line);
            }
            constants.addAll(flagConsts);
        }
        return new CodeExpr(String.join(" | ", constants), false, "android.text.InputType", null);
    }

    static CodeExpr parseImeOptions(
            final String rawValue, final String sourceName, final int line) {
        final String trimmed = rawValue.trim();
        if (trimmed.isEmpty()) {
            throw invalidValue("android:imeOptions", rawValue, sourceName, line);
        }
        final Set<String> constants = new LinkedHashSet<>();
        for (final String part : trimmed.split("\\|", -1)) {
            final String token = part.trim();
            if ("flagNoPersonalizedLearning".equals(token)) {
                throw LayoutCompilationException.unsupported(
                        sourceName,
                        line,
                        "Unsupported android:imeOptions flag 'flagNoPersonalizedLearning'"
                                + " (requires API 26+).");
            }
            final String constant = AndroidAttributeTables.IME_OPTIONS_FLAGS.get(token);
            if (constant == null) {
                throw invalidValue("android:imeOptions", rawValue, sourceName, line);
            }
            constants.add(constant);
        }
        return new CodeExpr(
                String.join(" | ", constants), false, "android.view.inputmethod.EditorInfo", null);
    }

    static String parseTextStyle(final String rawValue, final String sourceName, final int line) {
        final String trimmed = rawValue.trim();
        if (trimmed.isEmpty()) {
            throw invalidValue("android:textStyle", rawValue, sourceName, line);
        }
        boolean bold = false;
        boolean italic = false;
        boolean normal = false;
        for (final String part : trimmed.split("\\|", -1)) {
            final String token = part.trim();
            if ("normal".equals(token)) {
                normal = true;
            } else if ("bold".equals(token)) {
                bold = true;
            } else if ("italic".equals(token)) {
                italic = true;
            } else {
                throw invalidValue("android:textStyle", rawValue, sourceName, line);
            }
        }
        if (bold && italic) {
            return "Typeface.BOLD_ITALIC";
        }
        if (bold) {
            return "Typeface.BOLD";
        }
        if (italic) {
            return "Typeface.ITALIC";
        }
        if (normal) {
            return "Typeface.NORMAL";
        }
        throw invalidValue("android:textStyle", rawValue, sourceName, line);
    }

    static BoolExpr parseBooleanExpr(
            final String rawValue, final String attrName, final String sourceName, final int line) {
        if ("true".equals(rawValue)) {
            return new BoolExpr("true", Boolean.TRUE, false);
        }
        if ("false".equals(rawValue)) {
            return new BoolExpr("false", Boolean.FALSE, false);
        }
        final ResourceRef boolRef = parseResourceRef(rawValue, "bool", null, null);
        if (boolRef != null) {
            return new BoolExpr(
                    "context.getResources().getBoolean(" + boolRef.code() + ")",
                    null,
                    boolRef.usesAppR());
        }
        throw invalidValue("android:" + attrName, rawValue, sourceName, line);
    }

    static String parseFloatLiteral(
            final String rawValue, final String attrName, final String sourceName, final int line) {
        final String trimmed = rawValue.trim();
        if (trimmed.isEmpty()
                || trimmed.endsWith("f")
                || trimmed.endsWith("F")
                || trimmed.endsWith("d")
                || trimmed.endsWith("D")) {
            throw invalidValue("android:" + attrName, rawValue, sourceName, line);
        }
        final float parsed;
        try {
            parsed = Float.parseFloat(trimmed);
        } catch (final NumberFormatException ex) {
            throw invalidValue("android:" + attrName, rawValue, sourceName, line);
        }
        if (!Float.isFinite(parsed)) {
            throw invalidValue("android:" + attrName, rawValue, sourceName, line);
        }
        return formatFloat(parsed == 0f ? 0f : parsed);
    }

    static CodeExpr parseNonNegativeIntExpr(
            final String rawValue, final String attrName, final String sourceName, final int line) {
        final String trimmed = rawValue.trim();
        final ResourceRef intRef = parseResourceRef(trimmed, "integer", null, null);
        if (intRef != null) {
            return new CodeExpr(
                    "context.getResources().getInteger(" + intRef.code() + ")",
                    intRef.usesAppR(),
                    null,
                    null);
        }
        if (!INTEGER_PATTERN.matcher(trimmed).matches()) {
            throw invalidValue("android:" + attrName, rawValue, sourceName, line);
        }
        final int parsed;
        try {
            parsed = Integer.parseInt(trimmed);
        } catch (final NumberFormatException ex) {
            throw invalidValue("android:" + attrName, rawValue, sourceName, line);
        }
        if (parsed < 0) {
            throw invalidValue("android:" + attrName, rawValue, sourceName, line);
        }
        return new CodeExpr(Integer.toString(parsed), false, null, null);
    }

    static String parseHexColor(
            final String rawValue,
            final String fullAttrName,
            final String sourceName,
            final int line) {
        final String trimmed = rawValue.trim();
        if (!trimmed.startsWith("#")) {
            throw invalidValue(fullAttrName, rawValue, sourceName, line);
        }
        final String hex = trimmed.substring(1);
        final int len = hex.length();
        if (len != 3 && len != 4 && len != 6 && len != 8) {
            throw invalidValue(fullAttrName, rawValue, sourceName, line);
        }
        int value = 0;
        for (int i = 0; i < len; i++) {
            final int digit = hexDigit(hex.charAt(i));
            if (digit < 0) {
                throw invalidValue(fullAttrName, rawValue, sourceName, line);
            }
            value = (value << 4) | digit;
        }
        final int argb;
        if (len == 3) {
            final int r = ((value >> 8) & 0xF) * 17;
            final int g = ((value >> 4) & 0xF) * 17;
            final int b = (value & 0xF) * 17;
            argb = 0xFF000000 | (r << 16) | (g << 8) | b;
        } else if (len == 4) {
            final int a = ((value >> 12) & 0xF) * 17;
            final int r = ((value >> 8) & 0xF) * 17;
            final int g = ((value >> 4) & 0xF) * 17;
            final int b = (value & 0xF) * 17;
            argb = (a << 24) | (r << 16) | (g << 8) | b;
        } else if (len == 6) {
            argb = 0xFF000000 | value;
        } else {
            argb = value;
        }
        return String.format(Locale.ROOT, "0x%08X", argb);
    }

    static LayoutCompilationException invalidValue(
            final String fullAttrName,
            final String value,
            final String sourceName,
            final int line) {
        return LayoutCompilationException.unsupported(
                sourceName, line, "Unsupported value '" + value + "' for " + fullAttrName + ".");
    }

    static boolean isNonTrivialExpr(final String expr) {
        return expr.contains("(");
    }

    static String formatFloat(final float value) {
        if (value == 0f) {
            return "0f";
        }
        return value == (int) value
                ? Integer.toString((int) value) + "f"
                : Float.toString(value) + "f";
    }

    static String unescapeAndroidString(final String value) {
        if (value.indexOf('\\') < 0) {
            return value;
        }
        final StringBuilder out = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            final char c = value.charAt(i);
            if (c == '\\' && i + 1 < value.length()) {
                final char next = value.charAt(i + 1);
                if (next == 'n') {
                    out.append('\n');
                    i++;
                    continue;
                }
                if (next == 't') {
                    out.append('\t');
                    i++;
                    continue;
                }
                if (next == 'u' && i + 5 < value.length()) {
                    final int d0 = hexDigit(value.charAt(i + 2));
                    final int d1 = hexDigit(value.charAt(i + 3));
                    final int d2 = hexDigit(value.charAt(i + 4));
                    final int d3 = hexDigit(value.charAt(i + 5));
                    if (d0 >= 0 && d1 >= 0 && d2 >= 0 && d3 >= 0) {
                        out.append((char) ((d0 << 12) | (d1 << 8) | (d2 << 4) | d3));
                        i += 5;
                        continue;
                    }
                }
                if (next == '\\' || next == '\'' || next == '"' || next == '@' || next == '?') {
                    out.append(next);
                    i++;
                    continue;
                }
            }
            out.append(c);
        }
        return out.toString();
    }

    static String toJavaStringLiteral(final String text) {
        final StringBuilder out = new StringBuilder(text.length() + 2);
        out.append('"');
        for (int i = 0; i < text.length(); i++) {
            final char c = text.charAt(i);
            switch (c) {
                case '\\' -> out.append("\\\\");
                case '"' -> out.append("\\\"");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                default -> {
                    if (c < 0x20
                            || c == 0x7F
                            || Character.isISOControl(c)
                            || Character.isSurrogate(c)
                            || c == '\u2028'
                            || c == '\u2029'
                            || (c >= '\u202A' && c <= '\u202E')
                            || (c >= '\u2066' && c <= '\u2069')) {
                        out.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        out.append('"');
        return out.toString();
    }

    private static CodeExpr parseFlagSet(
            final String rawValue,
            final String fullAttrName,
            final java.util.Map<String, String> table,
            final String requiredImport,
            final String sourceName,
            final int line) {
        final String trimmed = rawValue.trim();
        if (trimmed.isEmpty()) {
            throw invalidValue(fullAttrName, rawValue, sourceName, line);
        }
        final Set<String> flags = new LinkedHashSet<>();
        for (final String part : trimmed.split("\\|", -1)) {
            final String constant = table.get(part.trim());
            if (constant == null) {
                throw invalidValue(fullAttrName, rawValue, sourceName, line);
            }
            flags.add(constant);
        }
        return new CodeExpr(String.join(" | ", flags), false, requiredImport, null);
    }

    private static float parseDimensionAmount(
            final String numberStr,
            final String fullAttrName,
            final boolean allowNegative,
            final String sourceName,
            final int line) {
        final float amount;
        try {
            amount = Float.parseFloat(numberStr);
        } catch (final NumberFormatException ex) {
            throw invalidValue(fullAttrName, numberStr, sourceName, line);
        }
        if (!Float.isFinite(amount) || Math.abs(amount) > MAX_ABS_DIMENSION) {
            throw invalidValue(fullAttrName, numberStr, sourceName, line);
        }
        if (!allowNegative && amount < 0f) {
            throw invalidValue(fullAttrName, numberStr, sourceName, line);
        }
        return amount == 0f ? 0f : amount;
    }

    private static int hexDigit(final char ch) {
        if (ch >= '0' && ch <= '9') {
            return ch - '0';
        }
        if (ch >= 'a' && ch <= 'f') {
            return 10 + (ch - 'a');
        }
        if (ch >= 'A' && ch <= 'F') {
            return 10 + (ch - 'A');
        }
        return -1;
    }
}
