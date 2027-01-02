// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.lang.reflect.Method;
import java.net.URLClassLoader;
import java.nio.file.Path;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * Tests {@code TextView} and {@code EditText} setter ordering, AOSP pixel rounding for {@code
 * textSize}/{@code lineSpacingExtra}, and {@code singleLine}/{@code ellipsize} parity.
 */
public final class LayoutCompilerTextViewTest {
    @Rule public final TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    public void enforcesTextViewSetterOrderingSingleLineEllipsizeAndNormalTextStyle()
            throws IOException {
        final String xml =
                "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\">\n"
                        + "    <TextView\n"
                        + "        style=\"@style/SuiteHeading\"\n"
                        + "        android:layout_width=\"match_parent\"\n"
                        + "        android:layout_height=\"wrap_content\"\n"
                        + "        android:text=\"Hello\"\n"
                        + "        android:hint=\"Hint\"\n"
                        + "        android:textStyle=\"normal\"\n"
                        + "        android:textAllCaps=\"false\"\n"
                        + "        android:singleLine=\"true\"\n"
                        + "        android:maxLines=\"2\" />\n"
                        + "    <TextView\n"
                        + "        android:layout_width=\"match_parent\"\n"
                        + "        android:layout_height=\"wrap_content\"\n"
                        + "        android:singleLine=\"true\"\n"
                        + "        android:ellipsize=\"none\"\n"
                        + "        android:fontFamily=\"sans-serif\"\n"
                        + "        android:textStyle=\"bold\" />\n"
                        + "    <TextView\n"
                        + "        android:layout_width=\"match_parent\"\n"
                        + "        android:layout_height=\"wrap_content\"\n"
                        + "        android:singleLine=\"false\"\n"
                        + "        android:maxLines=\"3\"\n"
                        + "        android:lines=\"3\"\n"
                        + "        android:textAllCaps=\"true\" />\n"
                        + "</LinearLayout>\n";

        final String generated =
                LayoutCompiler.compileXml(
                        xml,
                        "text_ordering",
                        "mobi.parchment.sample.generated",
                        "TextOrderingFactory",
                        "mobi.parchment.sample",
                        false);

        // textStyle="normal" without fontFamily clears bold/italic from style/textAppearance.
        assertThat(generated)
                .contains(
                        "v1.setTypeface(Typeface.create(v1.getTypeface(), Typeface.NORMAL),"
                                + " Typeface.NORMAL);")
                // singleLine="true" without explicit ellipsize implies TruncateAt.END.
                .contains("v1.setEllipsize(TextUtils.TruncateAt.END);")
                // Explicit ellipsize="none" overrides implicit END on v2.
                .contains("v2.setEllipsize(null);")
                // Single Typeface.create with NORMAL base passed to 2-arg setTypeface.
                .contains(
                        "v2.setTypeface(Typeface.create(\"sans-serif\", Typeface.NORMAL),"
                                + " Typeface.BOLD);");

        // Exact ordering on v1: setAllCaps(false) < setMaxLines(2) < setSingleLine(true) <
        // setEllipsize < setText < setHint.
        final int allCapsFalseIdx = generated.indexOf("v1.setAllCaps(false);");
        final int maxLinesIdx = generated.indexOf("v1.setMaxLines(2);");
        final int singleLineTrueIdx = generated.indexOf("v1.setSingleLine(true);");
        final int ellipsizeEndIdx = generated.indexOf("v1.setEllipsize(TextUtils.TruncateAt.END);");
        final int setTextIdx = generated.indexOf("v1.setText(\"Hello\");");
        final int setHintIdx = generated.indexOf("v1.setHint(\"Hint\");");
        assertThat(allCapsFalseIdx).isPositive().isLessThan(maxLinesIdx);
        assertThat(maxLinesIdx).isLessThan(singleLineTrueIdx);
        assertThat(singleLineTrueIdx).isLessThan(ellipsizeEndIdx);
        assertThat(ellipsizeEndIdx).isLessThan(setTextIdx);
        assertThat(setTextIdx).isLessThan(setHintIdx);

        // Exact ordering on v3: setSingleLine(false) < setMaxLines(3) < setLines(3) <
        // setAllCaps(true).
        final int v3SingleFalse = generated.indexOf("v3.setSingleLine(false);");
        final int v3MaxLines = generated.indexOf("v3.setMaxLines(3);");
        final int v3Lines = generated.indexOf("v3.setLines(3);");
        final int v3AllCapsTrue = generated.indexOf("v3.setAllCaps(true);");
        assertThat(v3SingleFalse).isPositive().isLessThan(v3MaxLines);
        assertThat(v3MaxLines).isLessThan(v3Lines);
        assertThat(v3Lines).isLessThan(v3AllCapsTrue);

        CompilerTestHarness.compileGeneratedJavaWithXlintWerror(
                tempFolder, "mobi.parchment.sample.generated", "TextOrderingFactory", generated);
    }

    @Test
    public void roundsTextSizeAndLineSpacingExtraToIntegerPixelsLikeAospTextView()
            throws IOException {
        final String xml =
                "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:orientation=\"vertical\">\n"
                        + "    <TextView\n"
                        + "        android:layout_width=\"wrap_content\"\n"
                        + "        android:layout_height=\"wrap_content\"\n"
                        + "        android:textSize=\"@dimen/caption_size\"\n"
                        + "        android:lineSpacingExtra=\"@dimen/line_extra\" />\n"
                        + "    <TextView\n"
                        + "        android:layout_width=\"wrap_content\"\n"
                        + "        android:layout_height=\"wrap_content\"\n"
                        + "        android:textSize=\"14sp\"\n"
                        + "        android:lineSpacingExtra=\"3sp\" />\n"
                        + "    <TextView\n"
                        + "        android:layout_width=\"wrap_content\"\n"
                        + "        android:layout_height=\"wrap_content\"\n"
                        + "        android:textSize=\"14.5dp\"\n"
                        + "        android:lineSpacingExtra=\"-2dp\"\n"
                        + "        android:lineSpacingMultiplier=\"1.1\" />\n"
                        + "    <TextView\n"
                        + "        android:layout_width=\"wrap_content\"\n"
                        + "        android:layout_height=\"wrap_content\"\n"
                        + "        android:textSize=\"13dip\"\n"
                        + "        android:lineSpacingExtra=\"2.6px\" />\n"
                        + "    <TextView\n"
                        + "        android:layout_width=\"wrap_content\"\n"
                        + "        android:layout_height=\"wrap_content\"\n"
                        + "        android:textSize=\"16.4px\"\n"
                        + "        android:lineSpacingExtra=\"-0.1px\" />\n"
                        + "    <TextView\n"
                        + "        android:layout_width=\"wrap_content\"\n"
                        + "        android:layout_height=\"wrap_content\"\n"
                        + "        android:textSize=\"16.6px\"\n"
                        + "        android:lineSpacingExtra=\"0dp\" />\n"
                        + "    <TextView\n"
                        + "        android:layout_width=\"wrap_content\"\n"
                        + "        android:layout_height=\"wrap_content\"\n"
                        + "        android:textSize=\"0.1sp\"\n"
                        + "        android:lineSpacingExtra=\"?attr/sample_elevation\" />\n"
                        + "    <TextView\n"
                        + "        android:layout_width=\"wrap_content\"\n"
                        + "        android:layout_height=\"wrap_content\"\n"
                        + "        android:textSize=\"0sp\" />\n"
                        + "    <TextView\n"
                        + "        android:layout_width=\"wrap_content\"\n"
                        + "        android:layout_height=\"wrap_content\"\n"
                        + "        android:textSize=\"?attr/sample_text_size\" />\n"
                        + "    <TextView\n"
                        + "        android:layout_width=\"wrap_content\"\n"
                        + "        android:layout_height=\"wrap_content\"\n"
                        + "        android:textSize=\"16.5px\"\n"
                        + "        android:lineSpacingExtra=\"-0.5px\" />\n"
                        + "    <TextView\n"
                        + "        android:layout_width=\"wrap_content\"\n"
                        + "        android:layout_height=\"wrap_content\"\n"
                        + "        android:textSize=\"0px\"\n"
                        + "        android:lineSpacingExtra=\"-0.1dp\" />\n"
                        + "    <TextView\n"
                        + "        android:layout_width=\"wrap_content\"\n"
                        + "        android:layout_height=\"wrap_content\"\n"
                        + "        android:lineSpacingMultiplier=\"1.25\" />\n"
                        + "    <TextView\n"
                        + "        style=\"@style/SuiteHeading\"\n"
                        + "        android:layout_width=\"wrap_content\"\n"
                        + "        android:layout_height=\"wrap_content\"\n"
                        + "        android:textAppearance=\"@style/Text.Title\" />\n"
                        + "    <TextView\n"
                        + "        style=\"?attr/sample_text_size\"\n"
                        + "        android:layout_width=\"wrap_content\"\n"
                        + "        android:layout_height=\"wrap_content\"\n"
                        + "        android:textAppearance=\"@style/Text.Title\"\n"
                        + "        android:textSize=\"?attr/sample_text_size\" />\n"
                        + "</LinearLayout>\n";

        final String generated =
                LayoutCompiler.compileXml(
                        xml,
                        "text_rounding",
                        "mobi.parchment.sample.generated",
                        "TextRoundingFactory",
                        "mobi.parchment.sample",
                        false);

        assertThat(generated)
                .contains("import android.util.TypedValue;")
                .contains(
                        "v1.setTextSize(TypedValue.COMPLEX_UNIT_PX,"
                                + " context.getResources().getDimensionPixelSize("
                                + "R.dimen.caption_size));")
                .contains(
                        "v1.setLineSpacing(context.getResources().getDimensionPixelSize("
                                + "R.dimen.line_extra), v1.getLineSpacingMultiplier());")
                .contains("v2.setTextSize(TypedValue.COMPLEX_UNIT_PX, spToPx(context, 14f));")
                .contains(
                        "v2.setLineSpacing(spToPx(context, 3f),"
                                + " v2.getLineSpacingMultiplier());")
                .contains("v3.setTextSize(TypedValue.COMPLEX_UNIT_PX, dpToPx(context, 14.5f));")
                .contains("v3.setLineSpacing(dpToPx(context, -2f), 1.1f);")
                .contains("v4.setTextSize(TypedValue.COMPLEX_UNIT_PX, dpToPx(context, 13f));")
                .contains("v4.setLineSpacing(3, v4.getLineSpacingMultiplier());")
                .contains("v5.setTextSize(TypedValue.COMPLEX_UNIT_PX, 16);")
                .contains("v5.setLineSpacing(-1, v5.getLineSpacingMultiplier());")
                .contains("v6.setTextSize(TypedValue.COMPLEX_UNIT_PX, 17);")
                .contains("v6.setLineSpacing(0, v6.getLineSpacingMultiplier());")
                .contains("v7.setTextSize(TypedValue.COMPLEX_UNIT_PX, spToPx(context, 0.1f));")
                .contains(
                        "v7.setLineSpacing(resolveThemeDimenPx(context, R.attr.sample_elevation,"
                                + " 0), v7.getLineSpacingMultiplier());")
                .contains("v8.setTextSize(TypedValue.COMPLEX_UNIT_PX, 0);")
                .contains(
                        "final int v9TextSize = resolveThemeDimenPx(context,"
                                + " R.attr.sample_text_size, -1);")
                .contains("if (v9TextSize >= 0) {")
                .contains("v9.setTextSize(TypedValue.COMPLEX_UNIT_PX, v9TextSize);")
                .contains("applyDefaultTextSize(v9, context, android.R.attr.textViewStyle, 0, -1);")
                .contains("v10.setTextSize(TypedValue.COMPLEX_UNIT_PX, 17);")
                .contains("v10.setLineSpacing(-1, v10.getLineSpacingMultiplier());")
                .contains("v11.setTextSize(TypedValue.COMPLEX_UNIT_PX, 0);")
                .contains(
                        "v11.setLineSpacing(dpToPx(context, -0.1f),"
                                + " v11.getLineSpacingMultiplier());")
                .contains("v12.setLineSpacing(v12.getLineSpacingExtra(), 1.25f);")
                .contains(
                        "applyStyleTextAppearanceOverrides(v13, context, R.style.SuiteHeading,"
                                + " v13StyleTypeface, true);")
                .contains("if (v14Style != 0) {")
                .contains(
                        "applyStyleTextAppearanceOverrides(v14, context, v14Style,"
                                + " v14StyleTypeface, false);")
                .contains(
                        "        } else {\n"
                                + "            applyDefaultTextSize(v14, context,"
                                + " android.R.attr.textViewStyle, v14Style, R.style.Text_Title);")
                .contains("if (typefaceIndex == 0) {")
                .contains("fontTf = ta.getFont(12);")
                .contains("view.setTypeface(fontTf, resolvedStyle);")
                .doesNotContain("Typeface.create(styleTypeface, Typeface.NORMAL)")
                .contains(
                        "if (ta.hasValue(7) || ta.hasValue(8) || ta.hasValue(9) || ta.hasValue(10))"
                                + " {")
                .contains("final int shadowColor = ta.getColor(7, view.getShadowColor());")
                .contains("if (textAppearanceResId >= 0) {")
                .contains("scratch.obtainStyledAttributes(null, taAttr, 0, styleResId)")
                .doesNotContain("wrapDefStyleAttr")
                .doesNotContain("ContextThemeWrapper")
                .contains("return dp == 0f ? 0 : (dp > 0f ? 1 : -1);")
                .contains("return sp == 0f ? 0 : (sp > 0f ? 1 : -1);")
                .doesNotContain("getDimension(")
                .doesNotContain("dpToPxFloat")
                .doesNotContain("spToPxFloat")
                .doesNotContain("resolveThemeDimenFloat")
                .doesNotContain("setTextSize(TypedValue.COMPLEX_UNIT_SP")
                .doesNotContain("setTextSize(TypedValue.COMPLEX_UNIT_DIP");

        CompilerTestHarness.compileGeneratedJavaWithXlintWerror(
                tempFolder, "mobi.parchment.sample.generated", "TextRoundingFactory", generated);

        // Framework-only @android:dimen and ?android:attr on textSize/lineSpacingExtra must not
        // emit an unused app R import.
        final String frameworkOnlyXml =
                "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                    + "    android:layout_width=\"match_parent\"\n"
                    + "    android:layout_height=\"wrap_content\">\n"
                    + "    <TextView\n"
                    + "        android:layout_width=\"wrap_content\"\n"
                    + "        android:layout_height=\"wrap_content\"\n"
                    + "        android:textSize=\"@android:dimen/app_icon_size\"\n"
                    + "        android:lineSpacingExtra=\"?android:attr/listPreferredItemHeight\""
                    + " />\n"
                    + "    <TextView\n"
                    + "        android:layout_width=\"wrap_content\"\n"
                    + "        android:layout_height=\"wrap_content\"\n"
                    + "        android:textSize=\"?android:attr/listPreferredItemHeight\"\n"
                    + "        android:lineSpacingExtra=\"@android:dimen/app_icon_size\" />\n"
                    + "</LinearLayout>\n";
        final String frameworkOnly =
                LayoutCompiler.compileXml(
                        frameworkOnlyXml,
                        "framework_text_rounding",
                        "mobi.parchment.sample.generated",
                        "FrameworkTextRoundingFactory",
                        "mobi.parchment.sample",
                        false);
        assertThat(frameworkOnly)
                .contains(
                        "v1.setTextSize(TypedValue.COMPLEX_UNIT_PX,"
                                + " context.getResources().getDimensionPixelSize("
                                + "android.R.dimen.app_icon_size));")
                .contains(
                        "v1.setLineSpacing(resolveThemeDimenPx(context,"
                                + " android.R.attr.listPreferredItemHeight, 0),"
                                + " v1.getLineSpacingMultiplier());")
                .contains(
                        "final int v2TextSize = resolveThemeDimenPx(context,"
                                + " android.R.attr.listPreferredItemHeight, -1);")
                .contains("applyDefaultTextSize(v2, context, android.R.attr.textViewStyle, 0, -1);")
                .contains(
                        "v2.setLineSpacing(context.getResources().getDimensionPixelSize("
                                + "android.R.dimen.app_icon_size),"
                                + " v2.getLineSpacingMultiplier());")
                .doesNotContain("import mobi.parchment.sample.R;");
        CompilerTestHarness.compileGeneratedJavaWithXlintWerror(
                tempFolder,
                "mobi.parchment.sample.generated",
                "FrameworkTextRoundingFactory",
                frameworkOnly);

        // Standalone px / zero textSize must still import TypedValue without emitting unused
        // spToPx/dpToPx helpers.
        final String zeroSizeXml =
                "<TextView xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"wrap_content\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:textSize=\"0sp\" />\n";
        final String zeroSize =
                LayoutCompiler.compileXml(
                        zeroSizeXml,
                        "zero_text_size",
                        "mobi.parchment.sample.generated",
                        "ZeroTextSizeFactory",
                        "mobi.parchment.sample",
                        false);
        assertThat(zeroSize)
                .contains("import android.util.TypedValue;")
                .contains("root.setTextSize(TypedValue.COMPLEX_UNIT_PX, 0);")
                .doesNotContain("spToPx")
                .doesNotContain("dpToPx");
        CompilerTestHarness.compileGeneratedJavaWithXlintWerror(
                tempFolder, "mobi.parchment.sample.generated", "ZeroTextSizeFactory", zeroSize);

        CompilerTestHarness.assertStrictFailure(
                "<TextView xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"wrap_content\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:textSize=\"-1sp\" />\n",
                "bad.xml:4:",
                "android:textSize");
    }

    @Test
    public void singleLineTrueDoesNotForceTruncateAtEndOnEditTextOrCustomEditText()
            throws Exception {
        // Standalone EditText with singleLine="true" must not emit setEllipsize or unused
        // TextUtils.
        final String standaloneEditXml =
                "<EditText xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:singleLine=\"true\" />\n";
        final String standaloneEdit =
                LayoutCompiler.compileXml(
                        standaloneEditXml,
                        "single_line_edit",
                        "mobi.parchment.sample.generated",
                        "SingleLineEditFactory",
                        "mobi.parchment.sample",
                        false);
        assertThat(standaloneEdit)
                .contains("root.setSingleLine(true);")
                .doesNotContain("setEllipsize")
                .doesNotContain("TextUtils");
        CompilerTestHarness.compileGeneratedJavaWithXlintWerror(
                tempFolder,
                "mobi.parchment.sample.generated",
                "SingleLineEditFactory",
                standaloneEdit);

        final String combinedXml =
                "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:orientation=\"vertical\">\n"
                        + "    <EditText\n"
                        + "        android:layout_width=\"match_parent\"\n"
                        + "        android:layout_height=\"wrap_content\"\n"
                        + "        android:singleLine=\"true\" />\n"
                        + "    <EditText\n"
                        + "        android:layout_width=\"match_parent\"\n"
                        + "        android:layout_height=\"wrap_content\"\n"
                        + "        android:singleLine=\"true\"\n"
                        + "        android:ellipsize=\"end\" />\n"
                        + "    <TextView\n"
                        + "        android:layout_width=\"match_parent\"\n"
                        + "        android:layout_height=\"wrap_content\"\n"
                        + "        android:singleLine=\"true\" />\n"
                        + "    <mobi.parchment.CustomEditText\n"
                        + "        android:layout_width=\"match_parent\"\n"
                        + "        android:layout_height=\"wrap_content\"\n"
                        + "        android:singleLine=\"true\" />\n"
                        + "    <mobi.parchment.CustomTextView\n"
                        + "        android:layout_width=\"match_parent\"\n"
                        + "        android:layout_height=\"wrap_content\"\n"
                        + "        android:singleLine=\"true\" />\n"
                        + "</LinearLayout>\n";

        final String combined =
                LayoutCompiler.compileXml(
                        combinedXml,
                        "single_line_matrix",
                        "mobi.parchment.sample.generated",
                        "SingleLineMatrixFactory",
                        "mobi.parchment.sample",
                        false);

        assertThat(combined)
                .contains("v1.setSingleLine(true);")
                .doesNotContain("v1.setEllipsize(")
                .contains("v2.setEllipsize(TextUtils.TruncateAt.END);")
                .contains("v3.setEllipsize(TextUtils.TruncateAt.END);")
                .contains("if (!(v4SingleLineView instanceof EditText)) {")
                .contains("if (!(v5SingleLineView instanceof EditText)) {");

        final Path outRoot =
                CompilerTestHarness.compileGeneratedJavaWithXlintWerror(
                        tempFolder,
                        "mobi.parchment.sample.generated",
                        "SingleLineMatrixFactory",
                        combined);

        try (URLClassLoader loader = CompilerTestHarness.openStubClassLoader(outRoot)) {
            final Class<?> contextClass = loader.loadClass("android.content.Context");
            final Class<?> viewGroupClass = loader.loadClass("android.view.ViewGroup");
            final Class<?> textViewClass = loader.loadClass("android.widget.TextView");
            final Class<?> factoryClass =
                    loader.loadClass("mobi.parchment.sample.generated.SingleLineMatrixFactory");
            final Object factory = factoryClass.getField("INSTANCE").get(null);
            final Object context = contextClass.getConstructor().newInstance();
            final Object root =
                    factoryClass
                            .getMethod("createView", contextClass, viewGroupClass, int.class)
                            .invoke(factory, context, null, 0);
            final Method getChildAt = viewGroupClass.getMethod("getChildAt", int.class);
            final Method getEllipsize = textViewClass.getMethod("getEllipsize");

            // v1 (EditText, singleLine=true): ellipsize stays null.
            assertThat(getEllipsize.invoke(getChildAt.invoke(root, 0))).isNull();
            // v2 (EditText, singleLine=true + explicit ellipsize=end): END.
            assertThat(getEllipsize.invoke(getChildAt.invoke(root, 1)).toString()).isEqualTo("END");
            // v3 (TextView, singleLine=true): END.
            assertThat(getEllipsize.invoke(getChildAt.invoke(root, 2)).toString()).isEqualTo("END");
            // v4 (final CustomEditText, singleLine=true): ellipsize stays null.
            assertThat(getEllipsize.invoke(getChildAt.invoke(root, 3))).isNull();
            // v5 (final CustomTextView, singleLine=true): END.
            assertThat(getEllipsize.invoke(getChildAt.invoke(root, 4)).toString()).isEqualTo("END");
        }
    }
}
