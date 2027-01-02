// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.Test;

/** Pure unit tests covering edge branches and rejection paths in {@link ValueParser}. */
public final class ValueParserTest {
    private static final String SRC = "probe.xml";

    @Test
    public void parsesLayoutSizesDimensionsAndRejectsOutOfRangeOrInvalidUnits() {
        assertThat(ValueParser.parseLayoutSize("fill_parent", "layout_width", SRC, 1).code())
                .isEqualTo("ViewGroup.LayoutParams.MATCH_PARENT");
        assertThat(ValueParser.parseLayoutSize("match_parent", "layout_width", SRC, 1).code())
                .isEqualTo("ViewGroup.LayoutParams.MATCH_PARENT");
        assertThat(ValueParser.parseLayoutSize("wrap_content", "layout_height", SRC, 1).code())
                .isEqualTo("ViewGroup.LayoutParams.WRAP_CONTENT");

        assertThat(ValueParser.parseDimPx("0.1px", "paddingLeft", false, SRC, 2).code())
                .isEqualTo("1");
        assertThat(ValueParser.parseDimPx("-0.1px", "layout_marginTop", true, SRC, 2).code())
                .isEqualTo("-1");
        assertThat(ValueParser.parseDimPx("-0dp", "paddingLeft", false, SRC, 2).code())
                .isEqualTo("0");

        assertThat(ValueParser.parseDimFloat("0px", "elevation", false, SRC, 3).code())
                .isEqualTo("0f");
        assertThat(ValueParser.parseDimFloat("3.5px", "elevation", false, SRC, 3).code())
                .isEqualTo("3.5f");
        assertThat(ValueParser.parseDimFloat("2dip", "elevation", false, SRC, 3).code())
                .isEqualTo("dpToPxFloat(context, 2f)");

        assertThatThrownBy(() -> ValueParser.parseDimPx("1000001dp", "padding", false, SRC, 4))
                .isInstanceOf(LayoutCompilationException.class)
                .hasMessageContaining("probe.xml:4:");
        assertThatThrownBy(() -> ValueParser.parseDimFloat("-1dp", "elevation", false, SRC, 5))
                .isInstanceOf(LayoutCompilationException.class)
                .hasMessageContaining("probe.xml:5:");
        assertThatThrownBy(() -> ValueParser.parseDimFloat("10in", "elevation", false, SRC, 6))
                .isInstanceOf(LayoutCompilationException.class)
                .hasMessageContaining("probe.xml:6:");
    }

    @Test
    public void parsesIdsStylesThemeAttrsAndRejectsMalformedRefs() {
        assertThat(ValueParser.parseIdRef("@android:id/list", "id", SRC, 1))
                .isEqualTo(new ValueParser.ResourceRef("android.R.id.list", false));
        assertThatThrownBy(() -> ValueParser.parseIdRef("@android:id/class", "id", SRC, 2))
                .isInstanceOf(LayoutCompilationException.class);
        assertThatThrownBy(() -> ValueParser.parseIdRef("@string/name", "id", SRC, 3))
                .isInstanceOf(LayoutCompilationException.class);

        assertThat(ValueParser.parseStyleRef("@android:style/Text.Small", "style", SRC, 4))
                .isEqualTo(new ValueParser.StyleRef("android.R.style.Text_Small", false, false));
        assertThatThrownBy(() -> ValueParser.parseStyleRef("@style/123Bad", "style", SRC, 5))
                .isInstanceOf(LayoutCompilationException.class);
        assertThatThrownBy(() -> ValueParser.parseStyleRef("@android:style/", "style", SRC, 6))
                .isInstanceOf(LayoutCompilationException.class);
        assertThatThrownBy(() -> ValueParser.parseStyleRef("plain_style", "style", SRC, 7))
                .isInstanceOf(LayoutCompilationException.class);

        assertThat(ValueParser.parseThemeAttrRef("?")).isNull();
        assertThat(ValueParser.parseThemeAttrRef("?dimen/foo")).isNull();
        assertThat(ValueParser.parseThemeAttrRef("?attr/class")).isNull();
        assertThat(ValueParser.parseThemeAttrRef("?android:textColorPrimary"))
                .isEqualTo(new ValueParser.ResourceRef("android.R.attr.textColorPrimary", false));

        assertThat(ValueParser.parseResourceRef("@dimen/", "dimen", null, null)).isNull();
        assertThat(ValueParser.parseResourceRef("@/foo", "dimen", null, null)).isNull();
        assertThat(ValueParser.parseResourceRef("@color/a", "dimen", null, null)).isNull();
        assertThat(ValueParser.parseResourceRef("@mipmap/ic_app", "drawable", "color", "mipmap"))
                .isEqualTo(new ValueParser.ResourceRef("R.mipmap.ic_app", true));
        assertThat(ValueParser.parseResourceRef("@string/a", "drawable", "color", "mipmap"))
                .isNull();
        assertThat(ValueParser.parseResourceRef("@dimen/123bad", "dimen", null, null)).isNull();
    }

    @Test
    public void parsesCharSequenceDrawableFloatIntBooleanAndTextStyleEdgeCases() {
        assertThat(ValueParser.parseTagExpr("@null", SRC, 1).code()).isEqualTo("null");
        assertThatThrownBy(() -> ValueParser.parseCharSequenceExpr("?attr/title", "text", SRC, 2))
                .isInstanceOf(LayoutCompilationException.class);
        assertThatThrownBy(() -> ValueParser.parseCharSequenceExpr("@dimen/x", "text", SRC, 3))
                .isInstanceOf(LayoutCompilationException.class);
        assertThatThrownBy(() -> ValueParser.parseDrawableExpr("plain_text", "src", SRC, 4))
                .isInstanceOf(LayoutCompilationException.class);

        // Float literal validation
        assertThat(ValueParser.parseFloatLiteral("-0.0", "alpha", SRC, 5)).isEqualTo("0f");
        assertThatThrownBy(() -> ValueParser.parseFloatLiteral("1.0f", "alpha", SRC, 5))
                .isInstanceOf(LayoutCompilationException.class);
        assertThatThrownBy(() -> ValueParser.parseFloatLiteral("1.0F", "alpha", SRC, 5))
                .isInstanceOf(LayoutCompilationException.class);
        assertThatThrownBy(() -> ValueParser.parseFloatLiteral("1.0d", "alpha", SRC, 5))
                .isInstanceOf(LayoutCompilationException.class);
        assertThatThrownBy(() -> ValueParser.parseFloatLiteral("1.0D", "alpha", SRC, 5))
                .isInstanceOf(LayoutCompilationException.class);
        assertThatThrownBy(() -> ValueParser.parseFloatLiteral("NaN", "alpha", SRC, 5))
                .isInstanceOf(LayoutCompilationException.class);
        assertThatThrownBy(() -> ValueParser.parseFloatLiteral("Infinity", "alpha", SRC, 5))
                .isInstanceOf(LayoutCompilationException.class);
        assertThatThrownBy(() -> ValueParser.parseFloatLiteral("not_a_float", "alpha", SRC, 5))
                .isInstanceOf(LayoutCompilationException.class);
        assertThatThrownBy(() -> ValueParser.parseFloatLiteral("", "alpha", SRC, 5))
                .isInstanceOf(LayoutCompilationException.class);
        assertThatThrownBy(() ->
                        ValueParser.parseDimPx(
                                "1" + "0".repeat(400) + "dp", "padding", false, SRC, 5))
                .isInstanceOf(LayoutCompilationException.class);

        // Non-negative integer validation including @integer and overflow
        assertThat(ValueParser.parseNonNegativeIntExpr("@integer/max_lines", "maxLines", SRC, 6))
                .isEqualTo(
                        new ValueParser.CodeExpr(
                                "context.getResources().getInteger(R.integer.max_lines)",
                                true,
                                null,
                                null));
        assertThatThrownBy(() -> ValueParser.parseNonNegativeIntExpr("-1", "maxLines", SRC, 6))
                .isInstanceOf(LayoutCompilationException.class);
        assertThatThrownBy(() ->
                        ValueParser.parseNonNegativeIntExpr("999999999999", "maxLines", SRC, 6))
                .isInstanceOf(LayoutCompilationException.class);
        assertThatThrownBy(() -> ValueParser.parseNonNegativeIntExpr("abc", "maxLines", SRC, 6))
                .isInstanceOf(LayoutCompilationException.class);

        // Text style, boolean, and flag sets
        assertThat(ValueParser.parseTextStyle("normal|bold", SRC, 7)).isEqualTo("Typeface.BOLD");
        assertThatThrownBy(() -> ValueParser.parseTextStyle("", SRC, 7))
                .isInstanceOf(LayoutCompilationException.class);
        assertThatThrownBy(() -> ValueParser.parseTextStyle("thin", SRC, 7))
                .isInstanceOf(LayoutCompilationException.class);
        assertThatThrownBy(() -> ValueParser.parseBooleanExpr("yes", "enabled", SRC, 8))
                .isInstanceOf(LayoutCompilationException.class);
        assertThatThrownBy(() -> ValueParser.parseGravity("", "gravity", SRC, 9))
                .isInstanceOf(LayoutCompilationException.class);
        assertThatThrownBy(() -> ValueParser.parseInputType("", SRC, 10))
                .isInstanceOf(LayoutCompilationException.class);
        assertThatThrownBy(() -> ValueParser.parseInputType("unknownInputType", SRC, 10))
                .isInstanceOf(LayoutCompilationException.class);
        assertThatThrownBy(() -> ValueParser.parseImeOptions("", SRC, 11))
                .isInstanceOf(LayoutCompilationException.class);
        assertThatThrownBy(() -> ValueParser.parseImeOptions("unknownOption", SRC, 11))
                .isInstanceOf(LayoutCompilationException.class);
        assertThatThrownBy(() -> ValueParser.parseHexColor("123456", "android:background", SRC, 12))
                .isInstanceOf(LayoutCompilationException.class);
    }

    @Test
    public void escapesControlSurrogateAndBidiCharactersInJavaStringLiterals() {
        assertThat(ValueParser.unescapeAndroidString("a\\tb\\?c\\'d\\\\e\\@f\\\"g\\n"))
                .isEqualTo("a\tb?c'd\\e@f\"g\n");
        // Trailing backslash, short unicode escape, malformed hex digits, and unknown escape
        assertThat(ValueParser.unescapeAndroidString("trail\\")).isEqualTo("trail\\");
        assertThat(ValueParser.unescapeAndroidString("\\u123")).isEqualTo("\\u123");
        assertThat(ValueParser.unescapeAndroidString("\\uZ000\\u0Z00\\u00Z0\\u000Z\\x"))
                .isEqualTo("\\uZ000\\u0Z00\\u00Z0\\u000Z\\x");

        final String literal =
                ValueParser.toJavaStringLiteral(
                        "a\r"
                            + "\b\f\t\u0007\u007F\u0085\u2028\u2029\u202A\u202E\u202F\u2066\u2069\u206A"
                            + "\uD83D\uDE00");
        assertThat(literal)
                .isEqualTo(
                        "\"a\\r\\b\\f\\t\\u0007\\u007f\\u0085\\u2028\\u2029\\u202a\\u202e\u202F"
                                + "\\u2066\\u2069\u206A\\ud83d\\ude00\"");
    }
}
