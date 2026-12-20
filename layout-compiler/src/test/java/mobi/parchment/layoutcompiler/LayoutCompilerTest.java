// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public final class LayoutCompilerTest {
    @Rule public final TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    public void compilesSampleRecyclingCardDeterministicallyAndCleanly() throws IOException {
        final Path recyclingCard =
                Path.of("..", "sample", "src", "main", "res", "layout", "recycling_card.xml")
                        .toAbsolutePath()
                        .normalize();
        assertThat(recyclingCard).exists();

        final String generated =
                LayoutCompiler.compile(
                        recyclingCard,
                        "recycling_card",
                        "mobi.parchment.sample.generated",
                        "RecyclingCardFactory",
                        "mobi.parchment.sample",
                        false);
        final String secondPass =
                LayoutCompiler.compile(
                        recyclingCard,
                        "recycling_card",
                        "mobi.parchment.sample.generated",
                        "RecyclingCardFactory",
                        "mobi.parchment.sample",
                        false);

        assertThat(generated).isEqualTo(secondPass);
        assertThat(generated)
                .startsWith(
                        "// SPDX-License-Identifier: Apache-2.0\n"
                                + "// Copyright (C) 2014 Emir Hasanbegovic and Parchment"
                                + " contributors.\n\n"
                                + "package mobi.parchment.sample.generated;\n")
                .contains("public final class RecyclingCardFactory implements TypedViewFactory")
                .contains(
                        "public static final RecyclingCardFactory INSTANCE = new"
                                + " RecyclingCardFactory();")
                .contains("public RecyclingCardFactory() {}")
                .contains("Objects.requireNonNull(context, \"context\");")
                .contains(
                        "final mobi.parchment.TideCard root = new mobi.parchment.TideCard(context,"
                                + " null);")
                .contains("root.setOrientation(LinearLayout.VERTICAL);")
                .contains("root.setBackgroundResource(R.drawable.suite_panel);")
                .contains("createStyledTextView(context, R.style.SuiteHeading)")
                .contains("createStyledTextView(context, R.style.SuiteCaption)")
                .contains("applyStyleLayoutParams(context, R.style.SuiteHeading, v1Lp);")
                .contains("applyStyleLayoutParams(context, R.style.SuiteCaption, v3Lp);")
                .contains("v2.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);")
                .contains("v2.setScaleType(ImageView.ScaleType.FIT_XY);")
                .contains("applyTextColor(v3, context, R.color.suite_gold);")
                .contains("private static ViewGroup.LayoutParams createRootLayoutParams(")
                .contains("private static ViewGroup.MarginLayoutParams createChildLayoutParams(")
                .contains("private static TextView createStyledTextView(")
                .contains("android.R.attr.textViewStyle")
                .contains("private static void applyStyleLayoutParams(")
                .contains("private static int dpToPx(final Context context, final float dp)")
                .contains("private static void applyTextColor(")
                .contains("private static ColorStateList parseColorStateListXml(");

        // Background MUST always be applied before padding so drawable padding never clobbers it.
        assertThat(generated.indexOf("root.setBackgroundResource(R.drawable.suite_panel);"))
                .isLessThan(generated.indexOf("root.setPadding("));

        // Zero dead branches or unused helpers/imports emitted.
        assertThat(generated)
                .doesNotContain("if (dp == 0f)")
                .doesNotContain("spToPx")
                .doesNotContain("dpToPxFloat")
                .doesNotContain("spToPxFloat")
                .doesNotContain("applyTextAppearance")
                .doesNotContain("import android.view.Gravity;")
                .doesNotContain("import android.text.TextUtils;")
                .doesNotContain("import android.graphics.Typeface;")
                .doesNotContain("import android.graphics.drawable.ColorDrawable;")
                .doesNotContain("import android.view.LayoutInflater;")
                .doesNotContain("import android.widget.Space;");

        compileGeneratedJavaWithXlintWerror(
                "mobi.parchment.sample.generated", "RecyclingCardFactory", generated);
    }

    @Test
    public void compilesAllContainersAttributesAndHelpersWithZeroWarnings() throws IOException {
        final String xml =
                "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                    + "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                    + "    xmlns:tools=\"http://schemas.android.com/tools\"\n"
                    + "    android:id=\"@+id/root_row\"\n"
                    + "    android:layout_width=\"match_parent\"\n"
                    + "    android:layout_height=\"wrap_content\"\n"
                    + "    android:layout_marginHorizontal=\"8dp\"\n"
                    + "    android:layout_marginVertical=\"4dp\"\n"
                    + "    android:layout_marginStart=\"12dp\"\n"
                    + "    android:layout_marginEnd=\"12dp\"\n"
                    + "    android:layout_gravity=\"center_horizontal\"\n"
                    + "    android:layout_weight=\"1\"\n"
                    + "    android:orientation=\"horizontal\"\n"
                    + "    android:gravity=\"center_vertical|end\"\n"
                    + "    android:weightSum=\"2.5\"\n"
                    + "    android:baselineAligned=\"false\"\n"
                    + "    android:background=\"#abc\"\n"
                    + "    android:paddingStart=\"10dp\"\n"
                    + "    android:paddingEnd=\"10dp\"\n"
                    + "    android:paddingVertical=\"6dp\"\n"
                    + "    android:visibility=\"visible\"\n"
                    + "    android:contentDescription=\"@string/row_desc\"\n"
                    + "    android:importantForAccessibility=\"yes\"\n"
                    + "    android:alpha=\"0.95\"\n"
                    + "    android:elevation=\"4dp\"\n"
                    + "    android:minWidth=\"48dp\"\n"
                    + "    android:minHeight=\"48dp\"\n"
                    + "    android:clickable=\"true\"\n"
                    + "    android:enabled=\"true\"\n"
                    + "    android:focusable=\"false\"\n"
                    + "    tools:ignore=\"HardcodedText\">\n"
                    + "    <FrameLayout\n"
                    + "        android:layout_width=\"0dp\"\n"
                    + "        android:layout_height=\"wrap_content\"\n"
                    + "        android:layout_weight=\"1\"\n"
                    + "        android:layout_gravity=\"center_vertical|start\"\n"
                    + "        android:background=\"@null\">\n"
                    + "        <ImageView\n"
                    + "            android:id=\"@id/avatar\"\n"
                    + "            style=\"@style/Card.Avatar\"\n"
                    + "            android:layout_width=\"40dip\"\n"
                    + "            android:layout_height=\"40px\"\n"
                    + "            android:layout_gravity=\"center\"\n"
                    + "            android:scaleType=\"centerCrop\"\n"
                    + "            android:src=\"#80FF00AA\"\n"
                    + "            android:adjustViewBounds=\"true\"\n"
                    + "            android:maxWidth=\"80dp\"\n"
                    + "            android:maxHeight=\"80dp\" />\n"
                    + "    </FrameLayout>\n"
                    + "    <RelativeLayout\n"
                    + "        android:layout_width=\"wrap_content\"\n"
                    + "        android:layout_height=\"wrap_content\"\n"
                    + "        android:gravity=\"center\"\n"
                    + "        android:background=\"@color/bg_tint\"\n"
                    + "        android:paddingLeft=\"2px\"\n"
                    + "        android:paddingTop=\"1.5px\"\n"
                    + "        android:paddingRight=\"0.4px\"\n"
                    + "        android:paddingBottom=\"0dp\">\n"
                    + "        <TextView\n"
                    + "            android:id=\"@+id/title\"\n"
                    + "            android:layout_width=\"wrap_content\"\n"
                    + "            android:layout_height=\"14sp\"\n"
                    + "            android:layout_alignParentStart=\"true\"\n"
                    + "            android:layout_alignParentTop=\"true\"\n"
                    + "            android:layout_centerVertical=\"false\"\n"
                    + "            android:text=\"Hello &quot;World&quot;\\n\\@tag\"\n"
                    + "            android:hint=\"@string/hint_text\"\n"
                    + "            android:textAppearance=\"@style/Text.Title\"\n"
                    + "            android:textColor=\"#123456\"\n"
                    + "            android:textSize=\"16sp\"\n"
                    + "            android:maxLines=\"2\"\n"
                    + "            android:minLines=\"1\"\n"
                    + "            android:lines=\"2\"\n"
                    + "            android:singleLine=\"false\"\n"
                    + "            android:ellipsize=\"end\"\n"
                    + "            android:textAllCaps=\"true\"\n"
                    + "            android:includeFontPadding=\"false\"\n"
                    + "            android:fontFamily=\"sans-serif-medium\"\n"
                    + "            android:textStyle=\"bold|italic\"\n"
                    + "            android:lineSpacingExtra=\"2sp\"\n"
                    + "            android:lineSpacingMultiplier=\"1.2\" />\n"
                    + "        <TextView\n"
                    + "            android:id=\"@+id/subtitle\"\n"
                    + "            android:layout_width=\"wrap_content\"\n"
                    + "            android:layout_height=\"wrap_content\"\n"
                    + "            android:layout_below=\"@id/title\"\n"
                    + "            android:layout_alignStart=\"@id/title\"\n"
                    + "            android:layout_alignWithParentIfMissing=\"true\"\n"
                    + "            android:layout_marginTop=\"-4dp\"\n"
                    + "            android:textColor=\"@color/suite_gold\"\n"
                    + "            android:textSize=\"@dimen/caption_size\"\n"
                    + "            android:textStyle=\"italic\"\n"
                    + "            android:ellipsize=\"none\"\n"
                    + "            android:lineSpacingExtra=\"@dimen/line_extra\" />\n"
                    + "        <Space\n"
                    + "            android:layout_width=\"8dp\"\n"
                    + "            android:layout_height=\"@android:dimen/app_icon_size\"\n"
                    + "            android:layout_toEndOf=\"@id/title\"\n"
                    + "            android:layout_centerInParent=\"true\" />\n"
                    + "    </RelativeLayout>\n"
                    + "    <View\n"
                    + "        android:layout_width=\"1px\"\n"
                    + "        android:layout_height=\"match_parent\"\n"
                    + "        android:background=\"#f0f0\" />\n"
                    + "</LinearLayout>\n";

        final String generated =
                LayoutCompiler.compileXml(
                        xml,
                        "kitchen_sink",
                        "mobi.parchment.sample.generated",
                        "KitchenSinkFactory",
                        "mobi.parchment.sample",
                        false);

        assertThat(generated)
                .contains("private static ViewGroup.MarginLayoutParams createRootLayoutParams(")
                .contains("root.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);")
                .contains("root.setWeightSum(2.5f);")
                .contains("root.setBaselineAligned(false);")
                .contains("root.setBackgroundColor(0xFFAABBCC);")
                .contains("root.setPaddingRelative(")
                .contains("root.setElevation(dpToPxFloat(context, 4f));")
                .contains("new ImageView(context, null, 0, R.style.Card_Avatar)")
                .contains("applyStyleLayoutParams(context, R.style.Card_Avatar, v2Lp);")
                .contains("new ColorDrawable(0x80FF00AA)")
                .contains("v3.setPadding(2, 2, 1, 0);")
                .contains("applyTextAppearance(v4, context, R.style.Text_Title);")
                .contains("v4.setText(\"Hello \\\"World\\\"\\n@tag\");")
                .contains("v4.setTextColor(0xFF123456);")
                .contains("v4.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);")
                .contains("v4.setEllipsize(TextUtils.TruncateAt.END);")
                .contains(
                        "v4.setTypeface(Typeface.create(\"sans-serif-medium\", Typeface.NORMAL),"
                                + " Typeface.BOLD_ITALIC);")
                .contains("v4.setLineSpacing(spToPxFloat(context, 2f), 1.2f);")
                .contains("v4Lp.addRule(RelativeLayout.ALIGN_PARENT_START);")
                .contains("v4Lp.addRule(RelativeLayout.ALIGN_PARENT_TOP);")
                .doesNotContain("CENTER_VERTICAL);")
                .contains("v5Lp.topMargin = dpToPx(context, -4f);")
                .contains("v5Lp.addRule(RelativeLayout.BELOW, R.id.title);")
                .contains("v5Lp.addRule(RelativeLayout.ALIGN_START, R.id.title);")
                .contains("v5Lp.alignWithParent = true;")
                .contains("v5.setTypeface(v5.getTypeface(), Typeface.ITALIC);")
                .contains("v5.setEllipsize(null);")
                .contains("v5.getLineSpacingMultiplier()")
                .contains("final Space v6 = new Space(context);")
                .contains("v7.setBackgroundColor(0xFF00FF00);")
                .contains("private static int dpToPx(")
                .contains("private static int spToPx(")
                .contains("private static float dpToPxFloat(")
                .contains("private static float spToPxFloat(")
                .contains("private static void applyTextColor(")
                .contains("private static ColorStateList parseColorStateListXml(")
                .contains("private static void applyTextAppearance(")
                .contains("android.R.attr.textColorHighlight")
                .contains("android.R.attr.shadowColor")
                .contains("android.R.attr.elegantTextHeight")
                .contains("android.R.attr.fontFeatureSettings")
                .contains("if (textSize > 0)")
                .doesNotContain("if (dp == 0f)")
                .doesNotContain("if (sp == 0f)")
                .doesNotContain("createChildLayoutParams")
                .doesNotContain("createStyledTextView");

        // Style layout params MUST be applied before explicit XML overrides.
        assertThat(generated.indexOf("applyStyleLayoutParams(context, R.style.Card_Avatar, v2Lp);"))
                .isLessThan(generated.indexOf("v2Lp.gravity = Gravity.CENTER;"));

        compileGeneratedJavaWithXlintWerror(
                "mobi.parchment.sample.generated", "KitchenSinkFactory", generated);
    }

    @Test
    public void enforcesExactAospPaddingAndMarginPrecedenceAndRtlPreservation() throws IOException {
        final String xml =
                "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:padding=\"0dp\"\n"
                        + "    android:paddingHorizontal=\"16dp\"\n"
                        + "    android:paddingLeft=\"12dp\"\n"
                        + "    android:paddingTop=\"12dp\">\n"
                        + "    <View\n"
                        + "        android:layout_width=\"match_parent\"\n"
                        + "        android:layout_height=\"wrap_content\"\n"
                        + "        android:layout_margin=\"0dp\"\n"
                        + "        android:layout_marginHorizontal=\"20dp\"\n"
                        + "        android:layout_marginLeft=\"12dp\"\n"
                        + "        android:layout_marginStart=\"16dp\" />\n"
                        + "    <View\n"
                        + "        android:layout_width=\"match_parent\"\n"
                        + "        android:layout_height=\"wrap_content\"\n"
                        + "        android:layout_margin=\"-4dp\" />\n"
                        + "</LinearLayout>\n";

        final String zeroOverrides =
                LayoutCompiler.compileXml(
                        xml,
                        "aosp_override_zero",
                        "mobi.parchment.sample.generated",
                        "AospOverrideZeroFactory",
                        "mobi.parchment.sample",
                        false);

        // padding="0dp" overrides paddingHorizontal/Left/Top; layout_margin="0dp" overrides ALL
        // margin attrs including layout_marginStart; negative aggregate layout_margin="-4dp" is
        // ignored just like AOSP MarginLayoutParams.
        assertThat(zeroOverrides)
                .contains("root.setPadding(0, 0, 0, 0);")
                .contains("v1Lp.setMargins(0, 0, 0, 0);")
                .doesNotContain("setMarginStart")
                .doesNotContain("v2Lp")
                .doesNotContain("dpToPx")
                .doesNotContain("import android.util.TypedValue;");

        compileGeneratedJavaWithXlintWerror(
                "mobi.parchment.sample.generated", "AospOverrideZeroFactory", zeroOverrides);

        final String complexXml =
                "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:paddingHorizontal=\"12dp\"\n"
                        + "    android:paddingLeft=\"4dp\"\n"
                        + "    android:paddingVertical=\"8dp\"\n"
                        + "    android:paddingTop=\"2dp\">\n"
                        + "    <TextView\n"
                        + "        style=\"@style/SuiteHeading\"\n"
                        + "        android:layout_width=\"match_parent\"\n"
                        + "        android:layout_height=\"wrap_content\"\n"
                        + "        android:paddingTop=\"6dp\"\n"
                        + "        android:layout_margin=\"-4dp\"\n"
                        + "        android:layout_marginTop=\"-6dp\" />\n"
                        + "    <View\n"
                        + "        android:layout_width=\"match_parent\"\n"
                        + "        android:layout_height=\"wrap_content\"\n"
                        + "        android:paddingStart=\"14dp\"\n"
                        + "        android:paddingLeft=\"99dp\"\n"
                        + "        android:paddingRight=\"88dp\"\n"
                        + "        android:layout_margin=\"@dimen/suite_space_md\"\n"
                        + "        android:layout_marginTop=\"4dp\" />\n"
                        + "</LinearLayout>\n";

        final String complex =
                LayoutCompiler.compileXml(
                        complexXml,
                        "aosp_precedence",
                        "mobi.parchment.sample.generated",
                        "AospPrecedenceFactory",
                        "mobi.parchment.sample",
                        false);

        assertThat(complex)
                // paddingHorizontal (12dp) beats paddingLeft (4dp); paddingVertical (8dp) beats
                // paddingTop (2dp).
                .contains("final int rootPaddingHorizontal = dpToPx(context, 12f);")
                .contains("final int rootPaddingVertical = dpToPx(context, 8f);")
                .contains(
                        "root.setPadding(rootPaddingHorizontal, rootPaddingVertical,"
                                + " rootPaddingHorizontal, rootPaddingVertical);")
                // Vertical-only padding on styled view preserves RTL relative padding.
                .contains("if (v1.isPaddingRelative()) {")
                .contains(
                        "v1.setPaddingRelative(v1.getPaddingStart(), v1PaddingTop,"
                                + " v1.getPaddingEnd(), v1.getPaddingBottom());")
                .contains(
                        "v1.setPadding(v1.getPaddingLeft(), v1PaddingTop, v1.getPaddingRight(),"
                                + " v1.getPaddingBottom());")
                // Negative aggregate margin ignored; negative side margin applied.
                .contains("v1Lp.topMargin = dpToPx(context, -6f);")
                // paddingStart ignores paddingLeft/paddingRight.
                .contains(
                        "v2.setPaddingRelative(dpToPx(context, 14f), v2.getPaddingTop(),"
                                + " v2.getPaddingEnd(), v2.getPaddingBottom());")
                .doesNotContain("99f")
                .doesNotContain("88f")
                // Runtime @dimen aggregate margin checks >= 0 before falling back to side margin.
                .contains("if (v2LpMargin >= 0) {")
                .contains("v2Lp.setMargins(v2LpMargin, v2LpMargin, v2LpMargin, v2LpMargin);")
                .contains("v2Lp.topMargin = dpToPx(context, 4f);");

        compileGeneratedJavaWithXlintWerror(
                "mobi.parchment.sample.generated", "AospPrecedenceFactory", complex);
    }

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

        compileGeneratedJavaWithXlintWerror(
                "mobi.parchment.sample.generated", "TextOrderingFactory", generated);
    }

    @Test
    public void styleLayoutParamsWithExplicitXmlLayoutMarginRespectsAospPrecedence()
            throws IOException {
        // 1. style + literal non-negative layout_margin: emits applyStyleGravityAndWeight ONLY
        // (no applyStyleLayoutParams and no unused android.os.Build import).
        final String literalMarginXml =
                "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\">\n"
                        + "    <TextView\n"
                        + "        style=\"@style/SuiteHeading\"\n"
                        + "        android:layout_width=\"match_parent\"\n"
                        + "        android:layout_height=\"wrap_content\"\n"
                        + "        android:layout_margin=\"8dp\"\n"
                        + "        android:layout_gravity=\"center\" />\n"
                        + "</LinearLayout>\n";

        final String literalMargin =
                LayoutCompiler.compileXml(
                        literalMarginXml,
                        "style_literal_margin",
                        "mobi.parchment.sample.generated",
                        "StyleLiteralMarginFactory",
                        "mobi.parchment.sample",
                        false);

        assertThat(literalMargin)
                .contains("applyStyleGravityAndWeight(context, R.style.SuiteHeading, v1Lp);")
                .contains("v1Lp.setMargins(v1LpMargin, v1LpMargin, v1LpMargin, v1LpMargin);")
                .contains("private static void applyStyleGravityAndWeight(")
                .doesNotContain("applyStyleLayoutParams")
                .doesNotContain("import android.os.Build;");
        assertThat(
                        literalMargin.indexOf(
                                "applyStyleGravityAndWeight(context, R.style.SuiteHeading, v1Lp);"))
                .isLessThan(literalMargin.indexOf("v1Lp.gravity = Gravity.CENTER;"));
        compileGeneratedJavaWithXlintWerror(
                "mobi.parchment.sample.generated", "StyleLiteralMarginFactory", literalMargin);

        // 2. style + @dimen layout_margin: applyStyleGravityAndWeight in >= 0 branch,
        // applyStyleLayoutParams + fallback side margins in else branch, explicit weight after.
        final String runtimeMarginXml =
                "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\">\n"
                        + "    <TextView\n"
                        + "        style=\"@style/SuiteHeading\"\n"
                        + "        android:layout_width=\"0dp\"\n"
                        + "        android:layout_height=\"wrap_content\"\n"
                        + "        android:layout_margin=\"@dimen/suite_space_md\"\n"
                        + "        android:layout_marginTop=\"4dp\"\n"
                        + "        android:layout_weight=\"1\" />\n"
                        + "</LinearLayout>\n";

        final String runtimeMargin =
                LayoutCompiler.compileXml(
                        runtimeMarginXml,
                        "style_runtime_margin",
                        "mobi.parchment.sample.generated",
                        "StyleRuntimeMarginFactory",
                        "mobi.parchment.sample",
                        false);

        assertThat(runtimeMargin)
                .contains(
                        "final int v1LpMargin ="
                                + " context.getResources().getDimensionPixelSize("
                                + "R.dimen.suite_space_md);")
                .contains("if (v1LpMargin >= 0) {")
                .contains("applyStyleGravityAndWeight(context, R.style.SuiteHeading, v1Lp);")
                .contains("v1Lp.setMargins(v1LpMargin, v1LpMargin, v1LpMargin, v1LpMargin);")
                .contains("} else {")
                .contains("applyStyleLayoutParams(context, R.style.SuiteHeading, v1Lp);")
                .contains("v1Lp.topMargin = dpToPx(context, 4f);")
                .contains("private static void applyStyleGravityAndWeight(")
                .contains("private static void applyStyleLayoutParams(");
        final int ifIdx = runtimeMargin.indexOf("if (v1LpMargin >= 0) {");
        final int gravityWeightIdx =
                runtimeMargin.indexOf(
                        "applyStyleGravityAndWeight(context, R.style.SuiteHeading, v1Lp);");
        final int elseIdx = runtimeMargin.indexOf("} else {");
        final int fullStyleIdx =
                runtimeMargin.indexOf(
                        "applyStyleLayoutParams(context, R.style.SuiteHeading, v1Lp);");
        final int xmlWeightIdx = runtimeMargin.indexOf("v1Lp.weight = 1f;");
        assertThat(ifIdx).isPositive().isLessThan(gravityWeightIdx);
        assertThat(gravityWeightIdx).isLessThan(elseIdx);
        assertThat(elseIdx).isLessThan(fullStyleIdx);
        assertThat(fullStyleIdx).isLessThan(xmlWeightIdx);
        compileGeneratedJavaWithXlintWerror(
                "mobi.parchment.sample.generated", "StyleRuntimeMarginFactory", runtimeMargin);

        // 3. style without layout_margin: emits applyStyleLayoutParams and omits
        // applyStyleGravityAndWeight.
        final String noMarginXml =
                "<TextView xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    style=\"@style/SuiteHeading\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\" />\n";

        final String noMargin =
                LayoutCompiler.compileXml(
                        noMarginXml,
                        "style_no_margin",
                        "mobi.parchment.sample.generated",
                        "StyleNoMarginFactory",
                        "mobi.parchment.sample",
                        false);

        assertThat(noMargin)
                .contains("applyStyleLayoutParams(context, R.style.SuiteHeading, rootLp);")
                .contains("private static void applyStyleLayoutParams(")
                .doesNotContain("applyStyleGravityAndWeight");
        compileGeneratedJavaWithXlintWerror(
                "mobi.parchment.sample.generated", "StyleNoMarginFactory", noMargin);
    }

    @Test
    public void preventsJavadocInjectionAndValidatesDirectGeneratorArguments() throws IOException {
        final String simpleXml =
                "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\" />\n";
        final XmlElement parsed = LayoutXmlParser.parse("a*/ class Evil {} /*.xml", simpleXml);

        final String safe =
                LayoutJavaGenerator.generate(
                        parsed,
                        "a*/ class Evil {} /*.xml",
                        "safe_card",
                        "mobi.parchment.sample.generated",
                        "SafeCardFactory",
                        "mobi.parchment.sample");
        assertThat(safe)
                .contains("/** Generated {@link TypedViewFactory} for {@code safe_card.xml}. */")
                .doesNotContain("Evil");

        compileGeneratedJavaWithXlintWerror(
                "mobi.parchment.sample.generated", "SafeCardFactory", safe);

        // Direct calls to LayoutJavaGenerator and LayoutCompiler validate every identifier.
        assertThatThrownBy(() ->
                        LayoutJavaGenerator.generate(
                                parsed,
                                "a*/ class Evil {} /*",
                                "com.example.gen",
                                "SafeFactory",
                                "com.example"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() ->
                        LayoutJavaGenerator.generate(
                                parsed,
                                "safe_card",
                                "com.example; class Evil {}",
                                "SafeFactory",
                                "com.example"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() ->
                        LayoutJavaGenerator.generate(
                                parsed,
                                "safe_card",
                                "com.example.gen",
                                "SafeFactory {}",
                                "com.example"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() ->
                        LayoutJavaGenerator.generate(
                                parsed,
                                "safe_card",
                                "com.example.gen",
                                "SafeFactory",
                                "com.example; import evil.X"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() ->
                        LayoutJavaGenerator.generateInflaterFallback(
                                "../evil", "com.example.gen", "SafeFactory", "com.example"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() ->
                        LayoutCompiler.compileXml(
                                simpleXml,
                                "../evil",
                                "com.example.gen",
                                "SafeFactory",
                                "com.example",
                                false))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void keepsMinimalImportsForUnstyledAndStyledViews() throws IOException {
        final String plainViewXml =
                "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\" />\n";
        final String plain =
                LayoutCompiler.compileXml(
                        plainViewXml,
                        "plain_view",
                        "mobi.parchment.sample.generated",
                        "PlainViewFactory",
                        "mobi.parchment.sample",
                        false);
        assertThat(plain)
                .doesNotContain("createStyledTextView")
                .doesNotContain("applyStyleLayoutParams")
                .doesNotContain("applyTextColor")
                .doesNotContain("parseColorStateListXml")
                .doesNotContain("ContextThemeWrapper")
                .doesNotContain("ColorStateList")
                .doesNotContain("XmlResourceParser")
                .doesNotContain("TypedArray")
                .doesNotContain("android.os.Build")
                .doesNotContain("StateSet")
                .doesNotContain("android.util.Xml")
                .doesNotContain("android.graphics.Color")
                .doesNotContain("XmlPullParser");
        compileGeneratedJavaWithXlintWerror(
                "mobi.parchment.sample.generated", "PlainViewFactory", plain);

        final String styledTextXml =
                "<TextView xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    style=\"@style/SuiteHeading\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\" />\n";
        final String styledText =
                LayoutCompiler.compileXml(
                        styledTextXml,
                        "styled_text",
                        "mobi.parchment.sample.generated",
                        "StyledTextFactory",
                        "mobi.parchment.sample",
                        false);
        assertThat(styledText)
                .contains("createStyledTextView(context, R.style.SuiteHeading)")
                .contains("applyStyleLayoutParams(context, R.style.SuiteHeading, rootLp);")
                .contains("private static ViewGroup.MarginLayoutParams createRootLayoutParams(")
                .doesNotContain("applyTextColor")
                .doesNotContain("parseColorStateListXml")
                .doesNotContain("XmlResourceParser");
        compileGeneratedJavaWithXlintWerror(
                "mobi.parchment.sample.generated", "StyledTextFactory", styledText);
    }

    @Test
    public void omitsRedundantRImportWhenOutputPackageMatchesRPackage() {
        final String xml =
                "<TextView xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:id=\"@+id/label\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\" />\n";

        final String generated =
                LayoutCompiler.compileXml(
                        xml, "label", "com.example.app", "LabelFactory", "com.example.app", false);

        assertThat(generated)
                .contains("package com.example.app;")
                .contains("root.setId(R.id.label);")
                .doesNotContain("import com.example.app.R;");
    }

    @Test
    public void strictModeRejectsUnsupportedElementsWithExactFileAndLine() {
        assertStrictFailure(
                "<include xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    layout=\"@layout/other\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\" />\n",
                "bad.xml:4:",
                "Unsupported layout element <include>");

        assertStrictFailure(
                "<merge xmlns:android=\"http://schemas.android.com/apk/res/android\" />\n",
                "bad.xml:1:",
                "Unsupported layout element <merge>");

        assertStrictFailure(
                "<ViewGroup xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\" />\n",
                "bad.xml:3:",
                "Unsupported layout element <ViewGroup>");

        assertStrictFailure(
                "<fragment xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\" />\n",
                "bad.xml:3:",
                "Unsupported layout element <fragment>");

        assertStrictFailure(
                "<Button xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\" />\n",
                "bad.xml:3:",
                "Unsupported view element <Button>");

        assertStrictFailure(
                "<TextView xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                    + "    android:layout_width=\"match_parent\"\n"
                    + "    android:layout_height=\"wrap_content\">\n"
                    + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\" />\n"
                    + "</TextView>\n",
                "bad.xml:3:",
                "does not support child elements");
    }

    @Test
    public void strictModeRejectsUnsupportedAttributesAndApi26AndInvalidValues() {
        assertStrictFailure(
                "<mobi.parchment.TideCard"
                        + " xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    style=\"@style/SuitePanel\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\" />\n",
                "bad.xml:4:",
                "Unsupported attribute 'style' on custom view");

        assertStrictFailure(
                "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    xmlns:app=\"http://schemas.android.com/apk/res-auto\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    app:customAttr=\"true\" />\n",
                "bad.xml:5:",
                "Unsupported attribute 'app:customAttr'");

        assertStrictFailure(
                "<TextView xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:fontFamily=\"@font/inter_regular\" />\n",
                "bad.xml:4:",
                "require API 26+");

        assertStrictFailure(
                "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:focusable=\"auto\" />\n",
                "bad.xml:4:",
                "requires API 26+");

        assertStrictFailure(
                "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"-10dp\"\n"
                        + "    android:layout_height=\"wrap_content\" />\n",
                "bad.xml:3:",
                "android:layout_width");

        assertStrictFailure(
                "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"12pt\"\n"
                        + "    android:layout_height=\"wrap_content\" />\n",
                "bad.xml:3:",
                "android:layout_width");

        assertStrictFailure(
                "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:background=\"#12345\" />\n",
                "bad.xml:4:",
                "android:background");

        assertStrictFailure(
                "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:background=\"#12g456\" />\n",
                "bad.xml:4:",
                "android:background");

        final String hexColors =
                LayoutCompiler.compileXml(
                        "<LinearLayout"
                                + " xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                                + "    android:layout_width=\"match_parent\"\n"
                                + "    android:layout_height=\"wrap_content\"\n"
                                + "    android:background=\"#abc\">\n"
                                + "    <View android:layout_width=\"1dp\""
                                + " android:layout_height=\"1dp\" android:background=\"#80fA\" />\n"
                                + "    <View android:layout_width=\"1dp\""
                                + " android:layout_height=\"1dp\" android:background=\"#1a2B3c\""
                                + " />\n"
                                + "    <View android:layout_width=\"1dp\""
                                + " android:layout_height=\"1dp\" android:background=\"#89AbCdEf\""
                                + " />\n"
                                + "</LinearLayout>\n",
                        "hex_colors",
                        "mobi.parchment.generated",
                        "HexColorsFactory",
                        "mobi.parchment.sample",
                        false);
        assertThat(hexColors)
                .contains("root.setBackgroundColor(0xFFAABBCC);")
                .contains("v1.setBackgroundColor(0x8800FFAA);")
                .contains("v2.setBackgroundColor(0xFF1A2B3C);")
                .contains("v3.setBackgroundColor(0x89ABCDEF);");

        assertStrictFailure(
                "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:id=\"@+id/class\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\" />\n",
                "bad.xml:4:",
                "android:id");

        assertStrictFailure(
                "<FrameLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:orientation=\"vertical\" />\n",
                "bad.xml:4:",
                "Unsupported attribute 'android:orientation'");

        assertStrictFailure(
                "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\" />\n",
                "bad.xml:2:",
                "Missing required android:layout_width or android:layout_height");
    }

    @Test
    public void
            fallbackModeGeneratesLayoutInflaterFactoryForUnsupportedConstructsButStillFailsOnMalformedXml()
                    throws IOException {
        final String withInclude =
                "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\">\n"
                        + "    <include layout=\"@layout/other\" />\n"
                        + "</LinearLayout>\n";

        final String fallbackSource =
                LayoutCompiler.compileXml(
                        withInclude,
                        "complex_row",
                        "mobi.parchment.sample.generated",
                        "ComplexRowFactory",
                        "mobi.parchment.sample",
                        true);

        assertThat(fallbackSource)
                .contains("import android.view.LayoutInflater;")
                .contains("import mobi.parchment.sample.R;")
                .contains("public final class ComplexRowFactory implements TypedViewFactory")
                .contains(
                        "return LayoutInflater.from(context).inflate(R.layout.complex_row,"
                                + " parent, false);");

        compileGeneratedJavaWithXlintWerror(
                "mobi.parchment.sample.generated", "ComplexRowFactory", fallbackSource);

        final String malformed = "<LinearLayout><TextView></LinearLayout>";
        assertThatThrownBy(() ->
                        LayoutCompiler.compileXml(
                                malformed,
                                "broken",
                                "com.example.gen",
                                "BrokenFactory",
                                "com.example",
                                true))
                .isInstanceOf(LayoutCompilationException.class);

        final String xxe =
                "<?xml version=\"1.0\"?>\n"
                        + "<!DOCTYPE a [ <!ENTITY b SYSTEM \"file:///etc/passwd\"> ]>\n"
                        + "<View xmlns:android=\"http://schemas.android.com/apk/res/android\""
                        + " android:layout_width=\"match_parent\""
                        + " android:layout_height=\"wrap_content\" />\n";
        assertThatThrownBy(() ->
                        LayoutCompiler.compileXml(
                                xxe,
                                "xxe_row",
                                "com.example.gen",
                                "XxeRowFactory",
                                "com.example",
                                true))
                .isInstanceOf(LayoutCompilationException.class);
    }

    private static void assertStrictFailure(
            final String xml, final String expectedLocation, final String expectedMessage) {
        assertThatThrownBy(() ->
                        LayoutCompiler.compileXml(
                                xml, "bad", "com.example.gen", "BadFactory", "com.example", false))
                .isInstanceOf(LayoutCompilationException.class)
                .hasMessageContaining(expectedLocation)
                .hasMessageContaining(expectedMessage);
    }

    /**
     * Compiles generated Java source with {@code -Xlint:all -Werror} against minimal Android API 21
     * stubs to prove zero compiler warnings, zero unused imports, and zero type mismatches.
     */
    private void compileGeneratedJavaWithXlintWerror(
            final String packageName, final String className, final String generatedSource)
            throws IOException {
        final Path srcRoot = tempFolder.newFolder("javac-src-" + className).toPath();
        final Path outRoot = tempFolder.newFolder("javac-out-" + className).toPath();

        writeStubs(srcRoot);

        Path targetDir = srcRoot;
        for (final String segment : packageName.split("\\.", -1)) {
            targetDir = targetDir.resolve(segment);
        }
        Files.createDirectories(targetDir);
        final Path generatedFile = targetDir.resolve(className + ".java");
        Files.writeString(generatedFile, generatedSource, StandardCharsets.UTF_8);

        final List<Path> allSources = new ArrayList<>();
        try (var stream = Files.walk(srcRoot)) {
            stream.filter(p -> p.toString().endsWith(".java")).forEach(allSources::add);
        }

        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertThat(compiler).isNotNull();
        final DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        try (StandardJavaFileManager fileManager =
                compiler.getStandardFileManager(diagnostics, Locale.ROOT, StandardCharsets.UTF_8)) {
            final Iterable<? extends JavaFileObject> units =
                    fileManager.getJavaFileObjectsFromPaths(allSources);
            final List<String> options =
                    List.of(
                            "--release",
                            "17",
                            "-Xlint:all",
                            "-Werror",
                            "-d",
                            outRoot.toAbsolutePath().toString());
            final Boolean ok =
                    compiler.getTask(null, fileManager, diagnostics, options, null, units).call();
            final StringBuilder diagText = new StringBuilder();
            for (final Diagnostic<? extends JavaFileObject> d : diagnostics.getDiagnostics()) {
                diagText.append(d.getKind())
                        .append(": ")
                        .append(d.getSource() != null ? d.getSource().getName() : "<unknown>")
                        .append(':')
                        .append(d.getLineNumber())
                        .append(": ")
                        .append(d.getMessage(Locale.ROOT))
                        .append('\n');
            }
            assertThat(ok).as("javac diagnostics:\n%s", diagText).isTrue();
        }
    }

    private static void writeStubs(final Path root) throws IOException {
        writeSource(
                root,
                "org/xmlpull/v1/XmlPullParserException.java",
                "package org.xmlpull.v1;\n"
                        + "public class XmlPullParserException extends Exception {\n"
                        + "    private static final long serialVersionUID = 1L;\n"
                        + "}\n");
        writeSource(
                root,
                "org/xmlpull/v1/XmlPullParser.java",
                "package org.xmlpull.v1;\n"
                        + "import java.io.IOException;\n"
                        + "public interface XmlPullParser {\n"
                        + "    int END_DOCUMENT = 1;\n"
                        + "    int START_TAG = 2;\n"
                        + "    int END_TAG = 3;\n"
                        + "    int next() throws XmlPullParserException, IOException;\n"
                        + "    int getDepth();\n"
                        + "    String getName();\n"
                        + "}\n");
        writeSource(
                root,
                "android/R.java",
                "package android;\n"
                        + "public final class R {\n"
                        + "    public static final class attr {\n"
                        + "        public static final int textViewStyle = 16842884;\n"
                        + "        public static final int textSize = 16842901;\n"
                        + "        public static final int typeface = 16842902;\n"
                        + "        public static final int textStyle = 16842903;\n"
                        + "        public static final int textColor = 16842904;\n"
                        + "        public static final int textColorHighlight = 16842905;\n"
                        + "        public static final int textColorHint = 16842906;\n"
                        + "        public static final int textColorLink = 16842907;\n"
                        + "        public static final int layout_gravity = 16842931;\n"
                        + "        public static final int layout_margin = 16842998;\n"
                        + "        public static final int layout_marginLeft = 16842999;\n"
                        + "        public static final int layout_marginTop = 16843000;\n"
                        + "        public static final int layout_marginRight = 16843001;\n"
                        + "        public static final int layout_marginBottom = 16843002;\n"
                        + "        public static final int shadowColor = 16843105;\n"
                        + "        public static final int shadowDx = 16843106;\n"
                        + "        public static final int shadowDy = 16843107;\n"
                        + "        public static final int shadowRadius = 16843108;\n"
                        + "        public static final int layout_weight = 16843137;\n"
                        + "        public static final int color = 16843173;\n"
                        + "        public static final int alpha = 16843551;\n"
                        + "        public static final int textAllCaps = 16843660;\n"
                        + "        public static final int fontFamily = 16843692;\n"
                        + "        public static final int layout_marginStart = 16843701;\n"
                        + "        public static final int layout_marginEnd = 16843702;\n"
                        + "        public static final int elegantTextHeight = 16843869;\n"
                        + "        public static final int letterSpacing = 16843958;\n"
                        + "        public static final int fontFeatureSettings = 16843959;\n"
                        + "        public static final int layout_marginHorizontal = 16844091;\n"
                        + "        public static final int layout_marginVertical = 16844092;\n"
                        + "    }\n"
                        + "    public static final class dimen {\n"
                        + "        public static final int app_icon_size = 1;\n"
                        + "    }\n"
                        + "}\n");
        writeSource(
                root,
                "android/os/Build.java",
                "package android.os;\n"
                        + "public final class Build {\n"
                        + "    public static final class VERSION {\n"
                        + "        public static final int SDK_INT = Integer.parseInt(\"35\");\n"
                        + "    }\n"
                        + "    public static final class VERSION_CODES {\n"
                        + "        public static final int M = 23;\n"
                        + "        public static final int O = 26;\n"
                        + "    }\n"
                        + "}\n");
        writeSource(
                root,
                "android/util/AttributeSet.java",
                "package android.util;\n"
                        + "public interface AttributeSet {\n"
                        + "    int getAttributeCount();\n"
                        + "    int getAttributeNameResource(int index);\n"
                        + "    boolean getAttributeBooleanValue(int index, boolean defaultValue);\n"
                        + "}\n");
        writeSource(
                root,
                "android/util/DisplayMetrics.java",
                "package android.util;\npublic final class DisplayMetrics {}\n");
        writeSource(
                root,
                "android/util/StateSet.java",
                "package android.util;\n"
                        + "public final class StateSet {\n"
                        + "    public static int[] trimStateSet(int[] states, int newSize) { return"
                        + " states; }\n"
                        + "}\n");
        writeSource(
                root,
                "android/util/TypedValue.java",
                "package android.util;\n"
                    + "public final class TypedValue {\n"
                    + "    public static final int COMPLEX_UNIT_PX = 0;\n"
                    + "    public static final int COMPLEX_UNIT_DIP = 1;\n"
                    + "    public static final int COMPLEX_UNIT_SP = 2;\n"
                    + "    public static final int TYPE_STRING = 0x03;\n"
                    + "    public static final int TYPE_FIRST_COLOR_INT = 0x1c;\n"
                    + "    public static final int TYPE_LAST_COLOR_INT = 0x1f;\n"
                    + "    public int type;\n"
                    + "    public int data;\n"
                    + "    public int resourceId;\n"
                    + "    public static float applyDimension(int unit, float value, DisplayMetrics"
                    + " metrics) { return value; }\n"
                    + "}\n");
        writeSource(
                root,
                "android/util/Xml.java",
                "package android.util;\n"
                    + "import org.xmlpull.v1.XmlPullParser;\n"
                    + "public final class Xml {\n"
                    + "    public static AttributeSet asAttributeSet(XmlPullParser parser) { return"
                    + " null; }\n"
                    + "}\n");
        writeSource(
                root,
                "android/graphics/Color.java",
                "package android.graphics;\n"
                        + "public final class Color {\n"
                        + "    public static final int MAGENTA = 0xFFFF00FF;\n"
                        + "    public static int alpha(int color) { return color >>> 24; }\n"
                        + "}\n");
        writeSource(
                root,
                "android/content/res/ColorStateList.java",
                "package android.content.res;\n"
                        + "public final class ColorStateList {\n"
                        + "    public ColorStateList(int[][] states, int[] colors) {}\n"
                        + "}\n");
        writeSource(
                root,
                "android/content/res/TypedArray.java",
                "package android.content.res;\n"
                    + "public final class TypedArray {\n"
                    + "    public int getDimensionPixelSize(int index, int defValue) { return"
                    + " defValue; }\n"
                    + "    public int getInt(int index, int defValue) { return defValue; }\n"
                    + "    public int getColor(int index, int defValue) { return defValue; }\n"
                    + "    public String getString(int index) { return null; }\n"
                    + "    public ColorStateList getColorStateList(int index) { return null; }\n"
                    + "    public boolean hasValue(int index) { return false; }\n"
                    + "    public boolean getBoolean(int index, boolean defValue) { return"
                    + " defValue; }\n"
                    + "    public float getFloat(int index, float defValue) { return defValue; }\n"
                    + "    public void recycle() {}\n"
                    + "}\n");
        writeSource(
                root,
                "android/content/res/XmlResourceParser.java",
                "package android.content.res;\n"
                        + "import android.util.AttributeSet;\n"
                        + "import org.xmlpull.v1.XmlPullParser;\n"
                        + "public interface XmlResourceParser extends XmlPullParser, AttributeSet,"
                        + " AutoCloseable {\n"
                        + "    @Override void close();\n"
                        + "}\n");
        writeSource(
                root,
                "android/content/res/Resources.java",
                "package android.content.res;\n"
                    + "import android.util.DisplayMetrics;\n"
                    + "import android.util.TypedValue;\n"
                    + "public final class Resources {\n"
                    + "    public static final class Theme {\n"
                    + "        public boolean resolveAttribute(int resid, TypedValue outValue,"
                    + " boolean resolveRefs) { return false; }\n"
                    + "        public void applyStyle(int resId, boolean force) {}\n"
                    + "    }\n"
                    + "    public DisplayMetrics getDisplayMetrics() { return new DisplayMetrics();"
                    + " }\n"
                    + "    public int getDimensionPixelSize(int id) { return 0; }\n"
                    + "    public float getDimension(int id) { return 0f; }\n"
                    + "    public int getInteger(int id) { return 0; }\n"
                    + "    public void getValue(int id, TypedValue outValue, boolean resolveRefs)"
                    + " {}\n"
                    + "    public XmlResourceParser getXml(int id) { return null; }\n"
                    + "}\n");
        writeSource(
                root,
                "android/content/Context.java",
                "package android.content;\n"
                    + "import android.content.res.ColorStateList;\n"
                    + "import android.content.res.Resources;\n"
                    + "import android.content.res.TypedArray;\n"
                    + "import android.util.AttributeSet;\n"
                    + "public class Context {\n"
                    + "    public Resources getResources() { return new Resources(); }\n"
                    + "    public Resources.Theme getTheme() { return new Resources.Theme(); }\n"
                    + "    public CharSequence getText(int resId) { return \"\"; }\n"
                    + "    public String getString(int resId) { return \"\"; }\n"
                    + "    public ColorStateList getColorStateList(int id) { return new"
                    + " ColorStateList(new int[0][], new int[0]); }\n"
                    + "    public TypedArray obtainStyledAttributes(int resid, int[] attrs) {"
                    + " return new TypedArray(); }\n"
                    + "    public TypedArray obtainStyledAttributes(AttributeSet set, int[] attrs)"
                    + " { return new TypedArray(); }\n"
                    + "}\n");
        writeSource(
                root,
                "android/view/ContextThemeWrapper.java",
                "package android.view;\n"
                        + "import android.content.Context;\n"
                        + "public class ContextThemeWrapper extends Context {\n"
                        + "    public ContextThemeWrapper(Context base, int themeResId) {}\n"
                        + "}\n");
        writeSource(
                root,
                "android/graphics/Typeface.java",
                "package android.graphics;\n"
                    + "public final class Typeface {\n"
                    + "    public static final int NORMAL = 0;\n"
                    + "    public static final int BOLD = 1;\n"
                    + "    public static final int ITALIC = 2;\n"
                    + "    public static final int BOLD_ITALIC = 3;\n"
                    + "    public static final Typeface SANS_SERIF = new Typeface();\n"
                    + "    public static final Typeface SERIF = new Typeface();\n"
                    + "    public static final Typeface MONOSPACE = new Typeface();\n"
                    + "    public static Typeface create(String familyName, int style) { return new"
                    + " Typeface(); }\n"
                    + "    public static Typeface create(Typeface family, int style) { return new"
                    + " Typeface(); }\n"
                    + "}\n");
        writeSource(
                root,
                "android/graphics/drawable/Drawable.java",
                "package android.graphics.drawable;\npublic class Drawable {}\n");
        writeSource(
                root,
                "android/graphics/drawable/ColorDrawable.java",
                "package android.graphics.drawable;\n"
                        + "public class ColorDrawable extends Drawable {\n"
                        + "    public ColorDrawable(int color) {}\n"
                        + "}\n");
        writeSource(
                root,
                "android/text/TextUtils.java",
                "package android.text;\n"
                        + "public final class TextUtils {\n"
                        + "    public enum TruncateAt { START, MIDDLE, END, MARQUEE }\n"
                        + "}\n");
        writeSource(
                root,
                "android/view/Gravity.java",
                "package android.view;\n"
                        + "public final class Gravity {\n"
                        + "    public static final int TOP = 1;\n"
                        + "    public static final int BOTTOM = 2;\n"
                        + "    public static final int LEFT = 4;\n"
                        + "    public static final int RIGHT = 8;\n"
                        + "    public static final int START = 16;\n"
                        + "    public static final int END = 32;\n"
                        + "    public static final int CENTER = 64;\n"
                        + "    public static final int CENTER_VERTICAL = 128;\n"
                        + "    public static final int CENTER_HORIZONTAL = 256;\n"
                        + "    public static final int FILL = 512;\n"
                        + "    public static final int FILL_VERTICAL = 1024;\n"
                        + "    public static final int FILL_HORIZONTAL = 2048;\n"
                        + "    public static final int CLIP_VERTICAL = 4096;\n"
                        + "    public static final int CLIP_HORIZONTAL = 8192;\n"
                        + "}\n");
        writeSource(
                root,
                "android/view/View.java",
                "package android.view;\n"
                    + "import android.content.Context;\n"
                    + "import android.graphics.drawable.Drawable;\n"
                    + "import android.util.AttributeSet;\n"
                    + "public class View {\n"
                    + "    public static final int VISIBLE = 0;\n"
                    + "    public static final int INVISIBLE = 4;\n"
                    + "    public static final int GONE = 8;\n"
                    + "    public static final int IMPORTANT_FOR_ACCESSIBILITY_AUTO = 0;\n"
                    + "    public static final int IMPORTANT_FOR_ACCESSIBILITY_YES = 1;\n"
                    + "    public static final int IMPORTANT_FOR_ACCESSIBILITY_NO = 2;\n"
                    + "    public static final int IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS"
                    + " = 4;\n"
                    + "    public View(Context c) {}\n"
                    + "    public View(Context c, AttributeSet a) {}\n"
                    + "    public View(Context c, AttributeSet a, int d, int s) {}\n"
                    + "    public void setId(int id) {}\n"
                    + "    public void setLayoutParams(ViewGroup.LayoutParams lp) {}\n"
                    + "    public void setBackground(Drawable d) {}\n"
                    + "    public void setBackgroundResource(int resId) {}\n"
                    + "    public void setBackgroundColor(int color) {}\n"
                    + "    public void setPadding(int l, int t, int r, int b) {}\n"
                    + "    public void setPaddingRelative(int s, int t, int e, int b) {}\n"
                    + "    public boolean isPaddingRelative() { return false; }\n"
                    + "    public int getPaddingLeft() { return 0; }\n"
                    + "    public int getPaddingTop() { return 0; }\n"
                    + "    public int getPaddingRight() { return 0; }\n"
                    + "    public int getPaddingBottom() { return 0; }\n"
                    + "    public int getPaddingStart() { return 0; }\n"
                    + "    public int getPaddingEnd() { return 0; }\n"
                    + "    public void setVisibility(int v) {}\n"
                    + "    public void setContentDescription(CharSequence c) {}\n"
                    + "    public void setImportantForAccessibility(int mode) {}\n"
                    + "    public void setAlpha(float alpha) {}\n"
                    + "    public void setElevation(float elevation) {}\n"
                    + "    public void setMinimumWidth(int w) {}\n"
                    + "    public void setMinimumHeight(int h) {}\n"
                    + "    public void setClickable(boolean c) {}\n"
                    + "    public void setEnabled(boolean e) {}\n"
                    + "    public void setFocusable(boolean f) {}\n"
                    + "}\n");
        writeSource(
                root,
                "android/view/ViewGroup.java",
                "package android.view;\n"
                    + "import android.content.Context;\n"
                    + "import android.util.AttributeSet;\n"
                    + "public class ViewGroup extends View {\n"
                    + "    public ViewGroup(Context c) { super(c); }\n"
                    + "    public ViewGroup(Context c, AttributeSet a) { super(c, a); }\n"
                    + "    public ViewGroup(Context c, AttributeSet a, int d, int s) { super(c, a,"
                    + " d, s); }\n"
                    + "    public void addView(View child, LayoutParams params) {}\n"
                    + "    public static class LayoutParams {\n"
                    + "        public static final int MATCH_PARENT = -1;\n"
                    + "        public static final int WRAP_CONTENT = -2;\n"
                    + "        public LayoutParams(int w, int h) {}\n"
                    + "    }\n"
                    + "    public static class MarginLayoutParams extends LayoutParams {\n"
                    + "        public int leftMargin;\n"
                    + "        public int topMargin;\n"
                    + "        public int rightMargin;\n"
                    + "        public int bottomMargin;\n"
                    + "        public MarginLayoutParams(int w, int h) { super(w, h); }\n"
                    + "        public void setMargins(int l, int t, int r, int b) {}\n"
                    + "        public void setMarginStart(int s) {}\n"
                    + "        public void setMarginEnd(int e) {}\n"
                    + "    }\n"
                    + "}\n");
        writeSource(
                root,
                "android/view/LayoutInflater.java",
                "package android.view;\n"
                    + "import android.content.Context;\n"
                    + "public final class LayoutInflater {\n"
                    + "    public static LayoutInflater from(Context c) { return new"
                    + " LayoutInflater(); }\n"
                    + "    public View inflate(int res, ViewGroup root, boolean attach) { return"
                    + " new View(null); }\n"
                    + "}\n");
        writeSource(
                root,
                "android/widget/LinearLayout.java",
                "package android.widget;\n"
                    + "import android.content.Context;\n"
                    + "import android.util.AttributeSet;\n"
                    + "import android.view.ViewGroup;\n"
                    + "public class LinearLayout extends ViewGroup {\n"
                    + "    public static final int HORIZONTAL = 0;\n"
                    + "    public static final int VERTICAL = 1;\n"
                    + "    public LinearLayout(Context c) { super(c); }\n"
                    + "    public LinearLayout(Context c, AttributeSet a) { super(c, a); }\n"
                    + "    public LinearLayout(Context c, AttributeSet a, int d, int s) { super(c,"
                    + " a, d, s); }\n"
                    + "    public void setOrientation(int o) {}\n"
                    + "    public void setGravity(int g) {}\n"
                    + "    public void setWeightSum(float w) {}\n"
                    + "    public void setBaselineAligned(boolean b) {}\n"
                    + "    public static class LayoutParams extends ViewGroup.MarginLayoutParams"
                    + " {\n"
                    + "        public int gravity;\n"
                    + "        public float weight;\n"
                    + "        public LayoutParams(int w, int h) { super(w, h); }\n"
                    + "    }\n"
                    + "}\n");
        writeSource(
                root,
                "android/widget/FrameLayout.java",
                "package android.widget;\n"
                    + "import android.content.Context;\n"
                    + "import android.util.AttributeSet;\n"
                    + "import android.view.ViewGroup;\n"
                    + "public class FrameLayout extends ViewGroup {\n"
                    + "    public FrameLayout(Context c) { super(c); }\n"
                    + "    public FrameLayout(Context c, AttributeSet a, int d, int s) { super(c,"
                    + " a, d, s); }\n"
                    + "    public static class LayoutParams extends ViewGroup.MarginLayoutParams"
                    + " {\n"
                    + "        public int gravity;\n"
                    + "        public LayoutParams(int w, int h) { super(w, h); }\n"
                    + "    }\n"
                    + "}\n");
        writeSource(
                root,
                "android/widget/RelativeLayout.java",
                "package android.widget;\n"
                    + "import android.content.Context;\n"
                    + "import android.util.AttributeSet;\n"
                    + "import android.view.ViewGroup;\n"
                    + "public class RelativeLayout extends ViewGroup {\n"
                    + "    public static final int ABOVE = 2;\n"
                    + "    public static final int BELOW = 3;\n"
                    + "    public static final int START_OF = 16;\n"
                    + "    public static final int END_OF = 17;\n"
                    + "    public static final int LEFT_OF = 0;\n"
                    + "    public static final int RIGHT_OF = 1;\n"
                    + "    public static final int ALIGN_START = 18;\n"
                    + "    public static final int ALIGN_END = 19;\n"
                    + "    public static final int ALIGN_LEFT = 5;\n"
                    + "    public static final int ALIGN_TOP = 6;\n"
                    + "    public static final int ALIGN_RIGHT = 7;\n"
                    + "    public static final int ALIGN_BOTTOM = 8;\n"
                    + "    public static final int ALIGN_BASELINE = 4;\n"
                    + "    public static final int ALIGN_PARENT_START = 20;\n"
                    + "    public static final int ALIGN_PARENT_END = 21;\n"
                    + "    public static final int ALIGN_PARENT_LEFT = 9;\n"
                    + "    public static final int ALIGN_PARENT_TOP = 10;\n"
                    + "    public static final int ALIGN_PARENT_RIGHT = 11;\n"
                    + "    public static final int ALIGN_PARENT_BOTTOM = 12;\n"
                    + "    public static final int CENTER_IN_PARENT = 13;\n"
                    + "    public static final int CENTER_HORIZONTAL = 14;\n"
                    + "    public static final int CENTER_VERTICAL = 15;\n"
                    + "    public RelativeLayout(Context c) { super(c); }\n"
                    + "    public RelativeLayout(Context c, AttributeSet a, int d, int s) {"
                    + " super(c, a, d, s); }\n"
                    + "    public void setGravity(int g) {}\n"
                    + "    public static class LayoutParams extends ViewGroup.MarginLayoutParams"
                    + " {\n"
                    + "        public boolean alignWithParent;\n"
                    + "        public LayoutParams(int w, int h) { super(w, h); }\n"
                    + "        public void addRule(int verb) {}\n"
                    + "        public void addRule(int verb, int subject) {}\n"
                    + "    }\n"
                    + "}\n");
        writeSource(
                root,
                "android/widget/Space.java",
                "package android.widget;\n"
                    + "import android.content.Context;\n"
                    + "import android.util.AttributeSet;\n"
                    + "import android.view.View;\n"
                    + "public final class Space extends View {\n"
                    + "    public Space(Context c) { super(c); }\n"
                    + "    public Space(Context c, AttributeSet a, int d, int s) { super(c, a, d,"
                    + " s); }\n"
                    + "}\n");
        writeSource(
                root,
                "android/widget/ImageView.java",
                "package android.widget;\n"
                    + "import android.content.Context;\n"
                    + "import android.graphics.drawable.Drawable;\n"
                    + "import android.util.AttributeSet;\n"
                    + "import android.view.View;\n"
                    + "public class ImageView extends View {\n"
                    + "    public enum ScaleType { MATRIX, FIT_XY, FIT_START, FIT_CENTER, FIT_END,"
                    + " CENTER, CENTER_CROP, CENTER_INSIDE }\n"
                    + "    public ImageView(Context c) { super(c); }\n"
                    + "    public ImageView(Context c, AttributeSet a, int d, int s) { super(c, a,"
                    + " d, s); }\n"
                    + "    public void setScaleType(ScaleType st) {}\n"
                    + "    public void setImageResource(int resId) {}\n"
                    + "    public void setImageDrawable(Drawable d) {}\n"
                    + "    public void setAdjustViewBounds(boolean a) {}\n"
                    + "    public void setMaxWidth(int maxWidth) {}\n"
                    + "    public void setMaxHeight(int maxHeight) {}\n"
                    + "}\n");
        writeSource(
                root,
                "android/widget/TextView.java",
                "package android.widget;\n"
                    + "import android.content.Context;\n"
                    + "import android.content.res.ColorStateList;\n"
                    + "import android.graphics.Typeface;\n"
                    + "import android.text.TextUtils;\n"
                    + "import android.util.AttributeSet;\n"
                    + "import android.view.View;\n"
                    + "public class TextView extends View {\n"
                    + "    public TextView(Context c) { super(c); }\n"
                    + "    public TextView(Context c, AttributeSet a, int d, int s) { super(c, a,"
                    + " d, s); }\n"
                    + "    public void setGravity(int g) {}\n"
                    + "    public void setText(int resId) {}\n"
                    + "    public void setText(CharSequence text) {}\n"
                    + "    public void setHint(int resId) {}\n"
                    + "    public void setHint(CharSequence hint) {}\n"
                    + "    public void setTextAppearance(int resId) {}\n"
                    + "    public void setTextColor(int color) {}\n"
                    + "    public void setTextColor(ColorStateList colors) {}\n"
                    + "    public void setHighlightColor(int color) {}\n"
                    + "    public void setHintTextColor(ColorStateList colors) {}\n"
                    + "    public void setLinkTextColor(ColorStateList colors) {}\n"
                    + "    public void setShadowLayer(float radius, float dx, float dy, int color)"
                    + " {}\n"
                    + "    public void setTextSize(int unit, float size) {}\n"
                    + "    public void setMaxLines(int maxLines) {}\n"
                    + "    public void setMinLines(int minLines) {}\n"
                    + "    public void setLines(int lines) {}\n"
                    + "    public void setSingleLine(boolean singleLine) {}\n"
                    + "    public void setEllipsize(TextUtils.TruncateAt where) {}\n"
                    + "    public void setAllCaps(boolean allCaps) {}\n"
                    + "    public void setIncludeFontPadding(boolean include) {}\n"
                    + "    public void setTypeface(Typeface tf) {}\n"
                    + "    public void setTypeface(Typeface tf, int style) {}\n"
                    + "    public Typeface getTypeface() { return null; }\n"
                    + "    public void setElegantTextHeight(boolean elegant) {}\n"
                    + "    public void setLetterSpacing(float spacing) {}\n"
                    + "    public void setFontFeatureSettings(String settings) {}\n"
                    + "    public void setLineSpacing(float add, float mult) {}\n"
                    + "    public float getLineSpacingExtra() { return 0f; }\n"
                    + "    public float getLineSpacingMultiplier() { return 1f; }\n"
                    + "    public void setMaxWidth(int maxWidth) {}\n"
                    + "    public void setMaxHeight(int maxHeight) {}\n"
                    + "}\n");
        writeSource(
                root,
                "mobi/parchment/widget/adapterview/TypedViewFactory.java",
                "package mobi.parchment.widget.adapterview;\n"
                        + "import android.content.Context;\n"
                        + "import android.view.View;\n"
                        + "import android.view.ViewGroup;\n"
                        + "public interface TypedViewFactory {\n"
                        + "    View createView(Context context, ViewGroup parent, int viewType);\n"
                        + "}\n");
        writeSource(
                root,
                "mobi/parchment/TideCard.java",
                "package mobi.parchment;\n"
                        + "import android.content.Context;\n"
                        + "import android.util.AttributeSet;\n"
                        + "import android.widget.LinearLayout;\n"
                        + "public final class TideCard extends LinearLayout {\n"
                        + "    public TideCard(Context c, AttributeSet a) { super(c, a); }\n"
                        + "}\n");
        writeSource(
                root,
                "mobi/parchment/sample/R.java",
                "package mobi.parchment.sample;\n"
                        + "public final class R {\n"
                        + "    public static final class id {\n"
                        + "        public static final int recycling_day = 1;\n"
                        + "        public static final int recycling_chart = 2;\n"
                        + "        public static final int recycling_label = 3;\n"
                        + "        public static final int root_row = 4;\n"
                        + "        public static final int avatar = 5;\n"
                        + "        public static final int title = 6;\n"
                        + "        public static final int subtitle = 7;\n"
                        + "    }\n"
                        + "    public static final class drawable {\n"
                        + "        public static final int suite_panel = 1;\n"
                        + "    }\n"
                        + "    public static final class dimen {\n"
                        + "        public static final int suite_space_md = 1;\n"
                        + "        public static final int suite_space_sm = 2;\n"
                        + "        public static final int caption_size = 3;\n"
                        + "        public static final int line_extra = 4;\n"
                        + "    }\n"
                        + "    public static final class style {\n"
                        + "        public static final int SuiteHeading = 1;\n"
                        + "        public static final int SuiteCaption = 2;\n"
                        + "        public static final int Card_Avatar = 3;\n"
                        + "        public static final int Text_Title = 4;\n"
                        + "    }\n"
                        + "    public static final class color {\n"
                        + "        public static final int suite_gold = 1;\n"
                        + "        public static final int bg_tint = 2;\n"
                        + "    }\n"
                        + "    public static final class string {\n"
                        + "        public static final int row_desc = 1;\n"
                        + "        public static final int hint_text = 2;\n"
                        + "    }\n"
                        + "    public static final class layout {\n"
                        + "        public static final int complex_row = 1;\n"
                        + "    }\n"
                        + "}\n");
    }

    private static void writeSource(final Path root, final String relPath, final String content)
            throws IOException {
        final Path path = root.resolve(relPath);
        Files.createDirectories(path.getParent());
        Files.writeString(path, content, StandardCharsets.UTF_8);
    }
}
