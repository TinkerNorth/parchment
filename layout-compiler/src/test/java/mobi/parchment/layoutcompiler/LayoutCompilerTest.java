// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
                        "final mobi.parchment.ui.widget.TideCard root = new"
                                + " mobi.parchment.ui.widget.TideCard(context, null);")
                .contains("root.setOrientation(LinearLayout.VERTICAL);")
                .contains("root.setBackgroundResource(R.drawable.suite_focus_panel);")
                .contains("root.setFocusable(true);")
                .contains(
                        "final TextView v1 = new TextView(context, null, 0, R.style.SuiteHeading);")
                .contains(
                        "applyTextDefStyleFallback(v1, context, android.R.attr.textViewStyle,"
                                + " R.style.SuiteHeading);")
                .contains(
                        "final TextView v3 = new TextView(context, null, 0, R.style.SuiteCaption);")
                .contains(
                        "applyTextDefStyleFallback(v3, context, android.R.attr.textViewStyle,"
                                + " R.style.SuiteCaption);")
                .contains("applyStyleLayoutParams(context, R.style.SuiteHeading, v1Lp);")
                .contains("applyStyleLayoutParams(context, R.style.SuiteCaption, v3Lp);")
                .contains("v2.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);")
                .contains("v2.setScaleType(ImageView.ScaleType.FIT_XY);")
                .contains("applyTextColor(v3, context, R.color.suite_gold);")
                .contains("private static ViewGroup.LayoutParams createRootLayoutParams(")
                .contains("private static ViewGroup.MarginLayoutParams createChildLayoutParams(")
                .contains("private static void applyTextDefStyleFallback(")
                .contains("android.R.attr.textViewStyle")
                .contains("private static void applyStyleLayoutParams(")
                .contains("private static int dpToPx(final Context context, final float dp)")
                .contains("private static void applyTextColor(")
                .contains("private static ColorStateList parseColorStateListXml(");

        // Background MUST always be applied before padding so drawable padding never clobbers it.
        assertThat(generated.indexOf("root.setBackgroundResource(R.drawable.suite_focus_panel);"))
                .isLessThan(generated.indexOf("root.setPadding("));

        // Zero dead branches, zero ContextThemeWrapper pollution, and zero unused helpers/imports.
        assertThat(generated)
                .doesNotContain("wrapDefStyleAttr")
                .doesNotContain("ContextThemeWrapper")
                .doesNotContain("if (dp == 0f)")
                .doesNotContain("spToPx")
                .doesNotContain("dpToPxFloat")
                .doesNotContain("spToPxFloat")
                .doesNotContain("import android.animation.AnimatorInflater;")
                .doesNotContain("import android.widget.CompoundButton;")
                .doesNotContain("import android.text.TextUtils;")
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
                    + "            android:layout_centerInParent=\"true\"\n"
                    + "            android:elevation=\"@dimen/suite_space_sm\" />\n"
                    + "    </RelativeLayout>\n"
                    + "    <View\n"
                    + "        android:layout_width=\"1px\"\n"
                    + "        android:layout_height=\"match_parent\"\n"
                    + "        android:background=\"#f0f0\"\n"
                    + "        android:elevation=\"2sp\" />\n"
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
                .contains("v4.setTextSize(TypedValue.COMPLEX_UNIT_PX, spToPx(context, 16f));")
                .contains("v4.setEllipsize(TextUtils.TruncateAt.END);")
                .contains(
                        "v4.setTypeface(Typeface.create(\"sans-serif-medium\", Typeface.NORMAL),"
                                + " Typeface.BOLD_ITALIC);")
                .contains("v4.setLineSpacing(spToPx(context, 2f), 1.2f);")
                .contains("v4Lp.addRule(RelativeLayout.ALIGN_PARENT_START);")
                .contains("v4Lp.addRule(RelativeLayout.ALIGN_PARENT_TOP);")
                .doesNotContain("CENTER_VERTICAL);")
                .contains("v5Lp.topMargin = dpToPx(context, -4f);")
                .contains("v5Lp.addRule(RelativeLayout.BELOW, R.id.title);")
                .contains("v5Lp.addRule(RelativeLayout.ALIGN_START, R.id.title);")
                .contains("v5Lp.alignWithParent = true;")
                .contains(
                        "v5.setTextSize(TypedValue.COMPLEX_UNIT_PX,"
                                + " context.getResources().getDimensionPixelSize("
                                + "R.dimen.caption_size));")
                .contains("v5.setTypeface(v5.getTypeface(), Typeface.ITALIC);")
                .contains("v5.setEllipsize(null);")
                .contains(
                        "v5.setLineSpacing(context.getResources().getDimensionPixelSize("
                                + "R.dimen.line_extra), v5.getLineSpacingMultiplier());")
                .contains("final Space v6 = new Space(context);")
                .contains(
                        "v6.setElevation(context.getResources().getDimension(R.dimen.suite_space_sm));")
                .contains("v7.setBackgroundColor(0xFF00FF00);")
                .contains("v7.setElevation(spToPxFloat(context, 2f));")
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
                .contains("if (textSize >= 0)")
                .doesNotContain("if (dp == 0f)")
                .doesNotContain("if (sp == 0f)")
                .doesNotContain("createChildLayoutParams")
                .doesNotContain("wrapDefStyleAttr")
                .doesNotContain("ContextThemeWrapper");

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
                // paddingStart emits setPaddingRelative preserving existing end/top/bottom.
                .contains(
                        "v2.setPaddingRelative(dpToPx(context, 14f), v2.getPaddingTop(),"
                                + " v2.getPaddingEnd(), v2.getPaddingBottom());")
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
        // (no applyStyleLayoutParams and, on non-defStyleAttr views, no android.os.Build import).
        final String literalMarginXml =
                "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\">\n"
                        + "    <ImageView\n"
                        + "        style=\"@style/Card.Avatar\"\n"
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
                .contains("applyStyleGravityAndWeight(context, R.style.Card_Avatar, v1Lp);")
                .contains("v1Lp.setMargins(v1LpMargin, v1LpMargin, v1LpMargin, v1LpMargin);")
                .contains("private static void applyStyleGravityAndWeight(")
                .doesNotContain("applyStyleLayoutParams")
                .doesNotContain("import android.os.Build;");
        assertThat(
                        literalMargin.indexOf(
                                "applyStyleGravityAndWeight(context, R.style.Card_Avatar, v1Lp);"))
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
                .doesNotContain("wrapDefStyleAttr")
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
                .contains(
                        "final TextView root = new TextView(context, null, 0,"
                                + " R.style.SuiteHeading);")
                .contains(
                        "applyTextDefStyleFallback(root, context, android.R.attr.textViewStyle,"
                                + " R.style.SuiteHeading);")
                .contains("applyStyleLayoutParams(context, R.style.SuiteHeading, rootLp);")
                .contains("private static ViewGroup.MarginLayoutParams createRootLayoutParams(")
                .doesNotContain("wrapDefStyleAttr")
                .doesNotContain("ContextThemeWrapper")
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
                "<WebView xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\" />\n",
                "bad.xml:3:",
                "Unsupported view element <WebView>");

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
                "<mobi.parchment.ui.widget.TideCard"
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

    @Test
    public void compilesSampleArchivePrintRowAndPrintSelectionTileCleanly() throws IOException {
        final Path sampleLayoutDir =
                Path.of("..", "sample", "src", "main", "res", "layout")
                        .toAbsolutePath()
                        .normalize();
        final Path archivePrintRow = sampleLayoutDir.resolve("archive_print_row.xml");
        final Path printSelectionTile = sampleLayoutDir.resolve("print_selection_tile.xml");
        assertThat(archivePrintRow).exists();
        assertThat(printSelectionTile).exists();

        final String archiveRowSrc =
                LayoutCompiler.compile(
                        archivePrintRow,
                        "archive_print_row",
                        "mobi.parchment.sample.generated",
                        "ArchivePrintRowFactory",
                        "mobi.parchment.sample",
                        false);
        assertThat(archiveRowSrc)
                .contains("final Button v3 = new Button(context);")
                .contains("v3.setMinimumWidth(v3MinWidth);")
                .contains("v3.setMinWidth(v3MinWidth);")
                .contains("v3.setAllCaps(false);")
                .contains("v3.setText(R.string.archive_actions);")
                .contains("final Button v4 = new Button(context);")
                .contains("v4.setVisibility(View.GONE);");
        compileGeneratedJavaWithXlintWerror(
                "mobi.parchment.sample.generated", "ArchivePrintRowFactory", archiveRowSrc);

        final String selectionTileSrc =
                LayoutCompiler.compile(
                        printSelectionTile,
                        "print_selection_tile",
                        "mobi.parchment.sample.generated",
                        "PrintSelectionTileFactory",
                        "mobi.parchment.sample",
                        false,
                        name -> sampleLayoutDir.resolve(name + ".xml"));
        assertThat(selectionTileSrc)
                .contains(
                        "final FrameLayout root = new FrameLayout(context, null, 0,"
                                + " R.style.CoastCard);")
                .contains(
                        "root.setForeground(context.getDrawable(R.drawable.print_selection_frame));")
                .contains(
                        "final mobi.parchment.ui.widget.CoastImage v1 = new"
                                + " mobi.parchment.ui.widget.CoastImage(context, null);")
                .contains(
                        "final TextView v2 = new TextView(context, null, 0,"
                                + " R.style.CoastOverlayCaption);")
                .contains(
                        "applyTextDefStyleFallback(v2, context, android.R.attr.textViewStyle,"
                                + " R.style.CoastOverlayCaption);")
                .contains("applyStyleLayoutParams(context, R.style.CoastOverlayCaption, v2Lp);")
                .contains(
                        "final TextView v3 = new TextView(context, null, 0,"
                                + " R.style.CoastPlateIndex);")
                .contains(
                        "applyTextDefStyleFallback(v3, context, android.R.attr.textViewStyle,"
                                + " R.style.CoastPlateIndex);")
                .doesNotContain("wrapDefStyleAttr")
                .doesNotContain("ContextThemeWrapper")
                .contains("v4.setDuplicateParentStateEnabled(true);");
        compileGeneratedJavaWithXlintWerror(
                "mobi.parchment.sample.generated", "PrintSelectionTileFactory", selectionTileSrc);
    }

    @Test
    public void compilesAllEightNewViewsWithDefStyleAttrPreservationAndThemeStyles()
            throws IOException {
        final String xml =
                "<ScrollView xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    style=\"@style/SuiteHeading\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"match_parent\"\n"
                        + "    android:fillViewport=\"true\">\n"
                        + "    <LinearLayout\n"
                        + "        android:layout_width=\"match_parent\"\n"
                        + "        android:layout_height=\"wrap_content\"\n"
                        + "        android:layout_gravity=\"top\"\n"
                        + "        android:orientation=\"vertical\">\n"
                        + "        <Button\n"
                        + "            style=\"?android:attr/borderlessButtonStyle\"\n"
                        + "            android:layout_width=\"wrap_content\"\n"
                        + "            android:layout_height=\"wrap_content\"\n"
                        + "            android:text=\"Action\" />\n"
                        + "        <CheckBox\n"
                        + "            style=\"@style/SuiteBody\"\n"
                        + "            android:layout_width=\"wrap_content\"\n"
                        + "            android:layout_height=\"wrap_content\"\n"
                        + "            android:button=\"@drawable/suite_panel\"\n"
                        + "            android:checked=\"true\" />\n"
                        + "        <RadioButton\n"
                        + "            style=\"@style/SuiteBody\"\n"
                        + "            android:layout_width=\"wrap_content\"\n"
                        + "            android:layout_height=\"wrap_content\"\n"
                        + "            android:checked=\"false\" />\n"
                        + "        <EditText\n"
                        + "            style=\"@style/SuiteBody\"\n"
                        + "            android:layout_width=\"match_parent\"\n"
                        + "            android:layout_height=\"wrap_content\"\n"
                        + "            android:inputType=\"textCapSentences|textMultiLine\"\n"
                        + "            android:imeOptions=\"actionDone|flagNoExtractUi\"\n"
                        + "            android:selectAllOnFocus=\"true\"\n"
                        + "            android:fontFamily=\"sans-serif\"\n"
                        + "            android:maxLines=\"3\"\n"
                        + "            android:minEms=\"4\"\n"
                        + "            android:ems=\"10\"\n"
                        + "            android:maxEms=\"16\" />\n"
                        + "        <ProgressBar\n"
                        + "            style=\"?android:attr/progressBarStyleHorizontal\"\n"
                        + "            android:layout_width=\"match_parent\"\n"
                        + "            android:layout_height=\"wrap_content\"\n"
                        + "            android:indeterminate=\"false\"\n"
                        + "            android:max=\"100\"\n"
                        + "            android:progress=\"42\" />\n"
                        + "        <ProgressBar\n"
                        + "            android:layout_width=\"wrap_content\"\n"
                        + "            android:layout_height=\"wrap_content\"\n"
                        + "            android:indeterminate=\"true\"\n"
                        + "            android:max=\"50\"\n"
                        + "            android:progress=\"10\" />\n"
                        + "        <HorizontalScrollView\n"
                        + "            style=\"@style/SuiteHeading\"\n"
                        + "            android:layout_width=\"match_parent\"\n"
                        + "            android:layout_height=\"wrap_content\"\n"
                        + "            android:fillViewport=\"false\">\n"
                        + "            <ImageButton\n"
                        + "                style=\"@style/Card.Avatar\"\n"
                        + "                android:layout_width=\"48dp\"\n"
                        + "                android:layout_height=\"48dp\"\n"
                        + "                android:layout_gravity=\"center\"\n"
                        + "                android:src=\"@drawable/suite_panel\"\n"
                        + "                android:tint=\"@color/suite_gold\" />\n"
                        + "        </HorizontalScrollView>\n"
                        + "    </LinearLayout>\n"
                        + "</ScrollView>\n";

        final String generated =
                LayoutCompiler.compileXml(
                        xml,
                        "all_new_views",
                        "mobi.parchment.sample.generated",
                        "AllNewViewsFactory",
                        "mobi.parchment.sample",
                        false);

        assertThat(generated)
                .contains(
                        "applyScrollViewDefStyleFallback(root, context,"
                                + " android.R.attr.scrollViewStyle, R.style.SuiteHeading);")
                .contains("root.setFillViewport(true);")
                .contains(
                        "final int v2Style = resolveThemeResId(context,"
                                + " android.R.attr.borderlessButtonStyle);")
                .contains(
                        "applyTextDefStyleFallback(v2, context, android.R.attr.buttonStyle,"
                                + " v2Style);")
                .contains(
                        "if (v2Style != 0) {\n"
                                + "            applyStyleLayoutParams(context, v2Style, v2Lp);\n"
                                + "        }")
                .contains(
                        "applyTextDefStyleFallback(v3, context, android.R.attr.checkboxStyle,"
                                + " R.style.SuiteBody);")
                .contains(
                        "applyTextDefStyleFallback(v4, context, android.R.attr.radioButtonStyle,"
                                + " R.style.SuiteBody);")
                .contains(
                        "applyTextDefStyleFallback(v5, context, android.R.attr.editTextStyle,"
                                + " R.style.SuiteBody);")
                .contains("createStyledProgressBar(context, v6Style)")
                .contains(
                        "applyScrollViewDefStyleFallback(v8, context,"
                                + " android.R.attr.horizontalScrollViewStyle,"
                                + " R.style.SuiteHeading);")
                .contains(
                        "applyImageButtonDefStyleFallback(v9, context,"
                                + " android.R.attr.imageButtonStyle, R.style.Card_Avatar);")
                .doesNotContain("wrapDefStyleAttr")
                .doesNotContain("ContextThemeWrapper")
                .contains(
                        "v5.setInputType(InputType.TYPE_CLASS_TEXT |"
                                + " InputType.TYPE_TEXT_FLAG_CAP_SENTENCES |"
                                + " InputType.TYPE_TEXT_FLAG_MULTI_LINE);")
                .contains(
                        "v5.setImeOptions(EditorInfo.IME_ACTION_DONE |"
                                + " EditorInfo.IME_FLAG_NO_EXTRACT_UI);")
                .contains("v5.setSelectAllOnFocus(true);")
                .contains("v9.setImageTintList(v9Tint);")
                .contains("v9.setImageTintMode(PorterDuff.Mode.SRC_ATOP);");

        // Exact CompoundButton order: setButtonDrawable before setChecked.
        assertThat(generated.indexOf("v3.setButtonDrawable(R.drawable.suite_panel);"))
                .isPositive()
                .isLessThan(generated.indexOf("v3.setChecked(true);"));

        // Exact EditText order: setInputType before setTypeface and before setMaxLines;
        // setMaxEms -> setEms -> setMinEms.
        assertThat(generated.indexOf("v5.setInputType("))
                .isPositive()
                .isLessThan(generated.indexOf("v5.setTypeface("));
        assertThat(generated.indexOf("v5.setInputType("))
                .isLessThan(generated.indexOf("v5.setMaxLines(3);"));
        final int maxEmsIdx = generated.indexOf("v5.setMaxEms(16);");
        final int emsIdx = generated.indexOf("v5.setEms(10);");
        final int minEmsIdx = generated.indexOf("v5.setMinEms(4);");
        assertThat(maxEmsIdx).isPositive().isLessThan(emsIdx);
        assertThat(emsIdx).isLessThan(minEmsIdx);

        // Exact ProgressBar order: indeterminate(false) -> max -> progress;
        // and max -> progress -> indeterminate(true).
        final int v6IndetFalse = generated.indexOf("v6.setIndeterminate(false);");
        final int v6Max = generated.indexOf("v6.setMax(100);");
        final int v6Prog = generated.indexOf("v6.setProgress(42);");
        assertThat(v6IndetFalse).isPositive().isLessThan(v6Max);
        assertThat(v6Max).isLessThan(v6Prog);

        final int v7Max = generated.indexOf("v7.setMax(50);");
        final int v7Prog = generated.indexOf("v7.setProgress(10);");
        final int v7IndetTrue = generated.indexOf("v7.setIndeterminate(true);");
        assertThat(v7Max).isPositive().isLessThan(v7Prog);
        assertThat(v7Prog).isLessThan(v7IndetTrue);

        compileGeneratedJavaWithXlintWerror(
                "mobi.parchment.sample.generated", "AllNewViewsFactory", generated);
    }

    @Test
    public void compilesThemeAttributeResolutionAndAllNewAttributesWithZeroWarnings()
            throws IOException {
        final String xml =
                "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                    + "    android:layout_width=\"match_parent\"\n"
                    + "    android:layout_height=\"?android:attr/listPreferredItemHeight\"\n"
                    + "    android:layout_margin=\"?attr/sample_margin\"\n"
                    + "    android:background=\"?android:attr/selectableItemBackground\"\n"
                    + "    android:foreground=\"?android:selectableItemBackground\"\n"
                    + "    android:foregroundGravity=\"fill|clip_vertical\"\n"
                    + "    android:clipToPadding=\"false\"\n"
                    + "    android:clipChildren=\"false\"\n"
                    + "    android:layoutDirection=\"rtl\"\n"
                    + "    android:padding=\"?sample_padding\"\n"
                    + "    android:elevation=\"?attr/sample_elevation\"\n"
                    + "    android:tag=\"@string/row_desc\">\n"
                    + "    <TextView\n"
                    + "        style=\"@style/SuiteBody\"\n"
                    + "        android:id=\"@+id/title\"\n"
                    + "        android:layout_width=\"match_parent\"\n"
                    + "        android:layout_height=\"wrap_content\"\n"
                    + "        android:textAppearance=\"?android:attr/textAppearanceMedium\"\n"
                    + "        android:textColor=\"?android:attr/textColorPrimary\"\n"
                    + "        android:textSize=\"?attr/sample_text_size\"\n"
                    + "        android:textAlignment=\"viewStart\"\n"
                    + "        android:labelFor=\"@+id/subtitle\"\n"
                    + "        android:letterSpacing=\"0.05\"\n"
                    + "        android:lineSpacingExtra=\"?attr/sample_elevation\"\n"
                    + "        android:drawableStart=\"?android:attr/selectableItemBackground\"\n"
                    + "        android:drawableEnd=\"@drawable/suite_panel\"\n"
                    + "        android:drawablePadding=\"-2dp\"\n"
                    + "        android:duplicateParentState=\"true\"\n"
                    + "        android:tag=\"literal_tag\" />\n"
                    + "    <TextView\n"
                    + "        android:id=\"@+id/subtitle\"\n"
                    + "        android:layout_width=\"wrap_content\"\n"
                    + "        android:layout_height=\"wrap_content\"\n"
                    + "        android:drawableLeft=\"#FF00AA\"\n"
                    + "        android:drawableRight=\"@null\"\n"
                    + "        android:tag=\"@null\" />\n"
                    + "    <TextView\n"
                    + "        style=\"@style/SuiteCaption\"\n"
                    + "        android:layout_width=\"wrap_content\"\n"
                    + "        android:layout_height=\"wrap_content\"\n"
                    + "        android:drawableTop=\"@drawable/suite_panel\" />\n"
                    + "    <ImageView\n"
                    + "        android:layout_width=\"24dp\"\n"
                    + "        android:layout_height=\"24dp\"\n"
                    + "        android:src=\"?android:attr/selectableItemBackground\"\n"
                    + "        android:tint=\"?android:attr/textColorPrimary\" />\n"
                    + "    <CheckBox\n"
                    + "        android:layout_width=\"wrap_content\"\n"
                    + "        android:layout_height=\"wrap_content\"\n"
                    + "        android:button=\"?android:attr/selectableItemBackground\" />\n"
                    + "    <mobi.parchment.ui.widget.TideCard\n"
                    + "        android:layout_width=\"match_parent\"\n"
                    + "        android:layout_height=\"wrap_content\"\n"
                    + "        android:foreground=\"#40000000\"\n"
                    + "        android:foregroundGravity=\"center\"\n"
                    + "        android:minWidth=\"48dp\" />\n"
                    + "    <ImageView\n"
                    + "        style=\"@style/SuiteBody\"\n"
                    + "        android:layout_width=\"24dp\"\n"
                    + "        android:layout_height=\"24dp\"\n"
                    + "        android:layout_marginHorizontal=\"?attr/sample_margin\"\n"
                    + "        android:layout_marginVertical=\"?attr/sample_margin\"\n"
                    + "        android:layout_marginTop=\"?attr/sample_margin\"\n"
                    + "        android:tint=\"#800D47A1\" />\n"
                    + "    <Button\n"
                    + "        android:layout_width=\"wrap_content\"\n"
                    + "        android:layout_height=\"wrap_content\"\n"
                    + "        android:drawableStart=\"@drawable/suite_panel\" />\n"
                    + "    <TextView\n"
                    + "        android:layout_width=\"wrap_content\"\n"
                    + "        android:layout_height=\"wrap_content\"\n"
                    + "        android:drawableStart=\"@drawable/suite_panel\"\n"
                    + "        android:drawableTop=\"@drawable/suite_panel\"\n"
                    + "        android:drawableEnd=\"@drawable/suite_panel\"\n"
                    + "        android:drawableBottom=\"@drawable/suite_panel\" />\n"
                    + "</LinearLayout>\n";

        final String generated =
                LayoutCompiler.compileXml(
                        xml,
                        "theme_and_attrs",
                        "mobi.parchment.sample.generated",
                        "ThemeAndAttrsFactory",
                        "mobi.parchment.sample",
                        false);

        assertThat(generated)
                .contains("import android.graphics.PorterDuff;")
                .contains("resolveThemeDimenPx(context, android.R.attr.listPreferredItemHeight, 0)")
                .contains("resolveThemeDimenPx(context, R.attr.sample_margin, -1)")
                .contains("resolveThemeDimenPx(context, R.attr.sample_margin, 0)")
                .contains("resolveThemeDimenPx(context, R.attr.sample_padding, -1)")
                .contains("if (rootPadding >= 0) {")
                .contains(
                        "root.setElevation(resolveThemeDimenFloat(context,"
                                + " R.attr.sample_elevation));")
                .contains(
                        "applyThemeBackground(root, context,"
                                + " android.R.attr.selectableItemBackground);")
                .contains("root.setClipToPadding(false);")
                .contains("root.setClipChildren(false);")
                .contains("root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);")
                .contains("root.setTag(context.getText(R.string.row_desc));")
                .contains("if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {")
                .contains(
                        "root.setForeground(resolveThemeDrawable(context,"
                                + " android.R.attr.selectableItemBackground));")
                .contains("root.setForegroundGravity(Gravity.FILL | Gravity.CLIP_VERTICAL);")
                .contains(
                        "final Typeface v1StyleTypeface = v1.getTypeface();\n"
                                + "        applyThemeTextAppearance(v1, context,"
                                + " android.R.attr.textAppearanceMedium);\n"
                                + "        applyStyleTextAppearanceOverrides(v1, context,"
                                + " R.style.SuiteBody, v1StyleTypeface, false);")
                .contains("applyThemeTextColor(v1, context, android.R.attr.textColorPrimary);")
                .contains(
                        "final int v1TextSize = resolveThemeDimenPx(context,"
                                + " R.attr.sample_text_size, -1);")
                .contains("if (v1TextSize >= 0) {")
                .contains(
                        "applyDefaultTextSize(v1, context, android.R.attr.textViewStyle,"
                                + " R.style.SuiteBody, resolveThemeResId(context,"
                                + " android.R.attr.textAppearanceMedium));")
                .contains("v1.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);")
                .contains("v1.setLabelFor(R.id.subtitle);")
                .contains("v1.setLetterSpacing(0.05f);")
                .contains(
                        "v1.setLineSpacing(resolveThemeDimenPx(context, R.attr.sample_elevation,"
                                + " 0), v1.getLineSpacingMultiplier());")
                .contains("v1.getCompoundDrawablesRelative()")
                .contains("v1.setCompoundDrawablePadding(dpToPx(context, -2f));")
                .contains("v1.setDuplicateParentStateEnabled(true);")
                .contains("v1.setTag(\"literal_tag\");")
                .contains("v2.getCompoundDrawables()")
                .contains("v2.setTag(null);")
                .contains("v3.getCompoundDrawablesRelative()")
                .contains(
                        "v4.setImageDrawable(resolveThemeDrawable(context,"
                                + " android.R.attr.selectableItemBackground));")
                .contains("resolveThemeColorStateList(context, android.R.attr.textColorPrimary)")
                .contains("v4.setImageTintMode(PorterDuff.Mode.SRC_ATOP);")
                .contains(
                        "if (v7.getImageTintMode() == null) {\n"
                                + "            v7.setImageTintMode(PorterDuff.Mode.SRC_ATOP);\n"
                                + "        }")
                .contains("v8.getCompoundDrawablesRelative()")
                .doesNotContain("v9.getCompoundDrawablesRelative()")
                .contains(
                        "v5.setButtonDrawable(resolveThemeDrawable(context,"
                                + " android.R.attr.selectableItemBackground));")
                .contains("if (v6ForegroundView instanceof FrameLayout) {")
                .contains("if (v6MinWidthView instanceof TextView) {");

        // layoutDirection before padding; background before padding; foreground before
        // foregroundGravity.
        assertThat(generated.indexOf("root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);"))
                .isPositive()
                .isLessThan(generated.indexOf("root.setPadding("));
        assertThat(generated.indexOf("applyThemeBackground(root,"))
                .isPositive()
                .isLessThan(generated.indexOf("root.setPadding("));
        assertThat(generated.indexOf("root.setForeground("))
                .isPositive()
                .isLessThan(generated.indexOf("root.setForegroundGravity("));

        compileGeneratedJavaWithXlintWerror(
                "mobi.parchment.sample.generated", "ThemeAndAttrsFactory", generated);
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

        compileGeneratedJavaWithXlintWerror(
                "mobi.parchment.sample.generated", "TextRoundingFactory", generated);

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
        compileGeneratedJavaWithXlintWerror(
                "mobi.parchment.sample.generated", "FrameworkTextRoundingFactory", frameworkOnly);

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
        compileGeneratedJavaWithXlintWerror(
                "mobi.parchment.sample.generated", "ZeroTextSizeFactory", zeroSize);

        assertStrictFailure(
                "<TextView xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"wrap_content\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:textSize=\"-1sp\" />\n",
                "bad.xml:4:",
                "android:textSize");
    }

    @Test
    public void compilesStaticIncludeAndMergeInliningWithOverridesAndStyleLpSuppression()
            throws IOException {
        final Map<String, String> layouts = new HashMap<>();
        layouts.put(
                "styled_item",
                "<TextView xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:id=\"@+id/orig_id\"\n"
                        + "    style=\"@style/SuiteHeading\"\n"
                        + "    android:layout_width=\"wrap_content\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:layout_margin=\"16dp\"\n"
                        + "    android:visibility=\"visible\"\n"
                        + "    android:text=\"Item\" />\n");
        layouts.put(
                "merge_group",
                "<merge xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    xmlns:tools=\"http://schemas.android.com/tools\"\n"
                        + "    tools:parentTag=\"android.widget.LinearLayout\">\n"
                        + "    <View\n"
                        + "        android:layout_width=\"8dp\"\n"
                        + "        android:layout_height=\"8dp\" />\n"
                        + "    <include layout=\"@layout/styled_item\" />\n"
                        + "</merge>\n");

        final String rootXml =
                "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:orientation=\"vertical\">\n"
                        + "    <include\n"
                        + "        layout=\"@layout/styled_item\"\n"
                        + "        android:id=\"@+id/title\"\n"
                        + "        android:visibility=\"gone\" />\n"
                        + "    <include\n"
                        + "        layout=\"@layout/styled_item\"\n"
                        + "        android:id=\"@+id/subtitle\"\n"
                        + "        android:layout_width=\"match_parent\"\n"
                        + "        android:layout_height=\"48dp\" />\n"
                        + "    <include layout=\"@layout/merge_group\" />\n"
                        + "</LinearLayout>\n";

        final String generated =
                LayoutCompiler.compileXml(
                        rootXml,
                        "include_demo",
                        "mobi.parchment.sample.generated",
                        "IncludeDemoFactory",
                        "mobi.parchment.sample",
                        false,
                        layouts::get);

        // v1: id + visibility overridden, layout_* NOT overridden -> keeps 16dp margin + style LP!
        assertThat(generated)
                .contains("v1.setId(R.id.title);")
                .contains("v1.setVisibility(View.GONE);")
                .contains("applyStyleGravityAndWeight(context, R.style.SuiteHeading, v1Lp);")
                // v2: layout_width/height overridden -> replaces margin AND suppresses style LP!
                .contains("v2.setId(R.id.subtitle);")
                .contains(
                        "final TextView v2 = new TextView(context, null, 0, R.style.SuiteHeading);")
                .contains(
                        "applyTextDefStyleFallback(v2, context, android.R.attr.textViewStyle,"
                                + " R.style.SuiteHeading);")
                .doesNotContain("wrapDefStyleAttr")
                .doesNotContain("ContextThemeWrapper")
                .contains(
                        "root.addView(v2, new"
                                + " LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,"
                                + " dpToPx(context, 48f)));")
                .doesNotContain("v2Lp")
                // v3 & v4: inlined from merge_group (including nested include of styled_item!).
                .contains("final View v3 = new View(context);")
                .contains("v4.setId(R.id.orig_id);");

        compileGeneratedJavaWithXlintWerror(
                "mobi.parchment.sample.generated", "IncludeDemoFactory", generated);
    }

    @Test
    public void strictModeRejectsNewUnsupportedConstructsAndIncludeErrors() {
        assertStrictFailure(
                "<TextView xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:breakStrategy=\"high_quality\" />\n",
                "bad.xml:4:",
                "requires API 23+");

        assertStrictFailure(
                "<ProgressBar xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:minHeight=\"12dp\" />\n",
                "bad.xml:4:",
                "requires API 29+");

        assertStrictFailure(
                "<ProgressBar xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:minWidth=\"12dp\" />\n",
                "bad.xml:4:",
                "requires API 29+");

        assertStrictFailure(
                "<EditText xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:inputType=\"textEnableTextConversionSuggestions\" />\n",
                "bad.xml:4:",
                "requires API 33+");

        assertStrictFailure(
                "<EditText xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:inputType=\"textEnableTextSuggestionSelected\" />\n",
                "bad.xml:4:",
                "requires API 35+");

        assertStrictFailure(
                "<EditText xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:imeOptions=\"flagNoPersonalizedLearning\" />\n",
                "bad.xml:4:",
                "requires API 26+");

        assertStrictFailure(
                "<FrameLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:foregroundGravity=\"start\" />\n",
                "bad.xml:4:",
                "android:foregroundGravity");

        assertStrictFailure(
                "<TextView xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:drawableStart=\"@drawable/suite_panel\"\n"
                        + "    android:drawableLeft=\"@drawable/suite_panel\" />\n",
                "bad.xml:5:",
                "Cannot mix relative");

        assertStrictFailure(
                "<ScrollView xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"match_parent\">\n"
                        + "    <View android:layout_width=\"match_parent\""
                        + " android:layout_height=\"1dp\" />\n"
                        + "    <View android:layout_width=\"match_parent\""
                        + " android:layout_height=\"1dp\" />\n"
                        + "</ScrollView>\n",
                "bad.xml:3:",
                "can host at most 1 direct child");

        assertStrictFailure(
                "<HorizontalScrollView"
                    + " xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                    + "    android:layout_width=\"match_parent\"\n"
                    + "    android:layout_height=\"wrap_content\">\n"
                    + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\" />\n"
                    + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\" />\n"
                    + "</HorizontalScrollView>\n",
                "bad.xml:3:",
                "can host at most 1 direct child");

        assertStrictFailure(
                "<TextView xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:clipToPadding=\"false\" />\n",
                "bad.xml:4:",
                "Unsupported attribute 'android:clipToPadding'");

        assertStrictFailure(
                "<Button xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"wrap_content\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:checked=\"true\" />\n",
                "bad.xml:4:",
                "Unsupported attribute 'android:checked'");

        assertStrictFailure(
                "<Button xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"wrap_content\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:inputType=\"text\" />\n",
                "bad.xml:4:",
                "Unsupported attribute 'android:inputType'");

        // Java keywords cannot be valid Android layout names (including in <include>)
        assertThat(Identifiers.isValidLayoutName("class")).isFalse();
        assertThat(Identifiers.isValidLayoutName("default")).isFalse();
        assertThat(Identifiers.isValidLayoutName("null")).isFalse();
        assertThat(Identifiers.isValidLayoutName("true")).isFalse();
        assertThatThrownBy(() -> Identifiers.requireValidLayoutName("class"))
                .isInstanceOf(IllegalArgumentException.class);
        assertStrictFailure(
                "<FrameLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\">\n"
                        + "    <include layout=\"@layout/default\" />\n"
                        + "</FrameLayout>\n",
                "bad.xml:4:",
                "Unsupported value '@layout/default' for layout.");

        // Partial layout_* on <include> (missing layout_height)
        final Map<String, String> singleView =
                Map.of(
                        "leaf",
                        "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                                + "    android:layout_width=\"10dp\"\n"
                                + "    android:layout_height=\"10dp\" />\n",
                        "two_merge",
                        "<merge xmlns:android=\"http://schemas.android.com/apk/res/android\">\n"
                            + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\""
                            + " />\n"
                            + "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\""
                            + " />\n"
                            + "</merge>\n");

        assertThatThrownBy(() ->
                        LayoutCompiler.compileXml(
                                "<FrameLayout"
                                    + " xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                                    + "    android:layout_width=\"match_parent\"\n"
                                    + "    android:layout_height=\"wrap_content\">\n"
                                    + "    <include layout=\"@layout/leaf\""
                                    + " android:layout_width=\"match_parent\" />\n"
                                    + "</FrameLayout>\n",
                                "bad",
                                "com.example.gen",
                                "BadFactory",
                                "com.example",
                                false,
                                singleView::get))
                .isInstanceOf(LayoutCompilationException.class)
                .hasMessageContaining("bad.xml:4:")
                .hasMessageContaining(
                        "must specify both android:layout_width and android:layout_height");

        // <include> targeting <merge> with android:id rejected
        assertThatThrownBy(() ->
                        LayoutCompiler.compileXml(
                                "<LinearLayout"
                                    + " xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                                    + "    android:layout_width=\"match_parent\"\n"
                                    + "    android:layout_height=\"wrap_content\">\n"
                                    + "    <include layout=\"@layout/two_merge\""
                                    + " android:id=\"@+id/x\" />\n"
                                    + "</LinearLayout>\n",
                                "bad",
                                "com.example.gen",
                                "BadFactory",
                                "com.example",
                                false,
                                singleView::get))
                .isInstanceOf(LayoutCompilationException.class)
                .hasMessageContaining("bad.xml:4:")
                .hasMessageContaining("targeting <merge>");

        // ScrollView with <include> expanding <merge> to 2 children rejected
        assertThatThrownBy(() ->
                        LayoutCompiler.compileXml(
                                "<ScrollView"
                                    + " xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                                    + "    android:layout_width=\"match_parent\"\n"
                                    + "    android:layout_height=\"match_parent\">\n"
                                    + "    <include layout=\"@layout/two_merge\" />\n"
                                    + "</ScrollView>\n",
                                "bad",
                                "com.example.gen",
                                "BadFactory",
                                "com.example",
                                false,
                                singleView::get))
                .isInstanceOf(LayoutCompilationException.class)
                .hasMessageContaining("bad.xml:3:")
                .hasMessageContaining("can host at most 1 direct child");

        // <include> with @android:layout or path traversal or android:theme rejected
        assertStrictFailure(
                "<FrameLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\">\n"
                        + "    <include layout=\"@android:layout/simple_list_item_1\" />\n"
                        + "</FrameLayout>\n",
                "bad.xml:4:",
                "Unsupported framework layout reference");

        assertStrictFailure(
                "<FrameLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\">\n"
                        + "    <include layout=\"@layout/../evil\" />\n"
                        + "</FrameLayout>\n",
                "bad.xml:4:",
                "Unsupported value '@layout/../evil' for layout");

        assertStrictFailure(
                "<FrameLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                    + "    android:layout_width=\"match_parent\"\n"
                    + "    android:layout_height=\"wrap_content\">\n"
                    + "    <include layout=\"@layout/leaf\" android:theme=\"@style/SuiteBody\" />\n"
                    + "</FrameLayout>\n",
                "bad.xml:4:",
                "Unsupported attribute 'android:theme' on <include>");

        // Cyclic include (a -> b -> a) fails even in fallback mode!
        final Map<String, String> cyclic =
                Map.of(
                        "b_layout",
                        "<FrameLayout"
                                + " xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                                + "    android:layout_width=\"match_parent\"\n"
                                + "    android:layout_height=\"wrap_content\">\n"
                                + "    <include layout=\"@layout/a_layout\" />\n"
                                + "</FrameLayout>\n");
        final String aLayout =
                "<FrameLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\">\n"
                        + "    <include layout=\"@layout/b_layout\" />\n"
                        + "</FrameLayout>\n";
        assertThatThrownBy(() ->
                        LayoutCompiler.compileXml(
                                aLayout,
                                "a_layout",
                                "com.example.gen",
                                "ALayoutFactory",
                                "com.example",
                                true,
                                cyclic::get))
                .isInstanceOf(LayoutCompilationException.class)
                .hasMessageContaining("b_layout.xml:4:")
                .hasMessageContaining(
                        "Cyclic <include> detected: a_layout -> b_layout -> a_layout.");

        // Depth > 16 rejected cleanly
        final Map<String, String> deepChain = new HashMap<>();
        for (int i = 1; i <= 17; i++) {
            final String next =
                    i < 17
                            ? "    <include layout=\"@layout/d_" + (i + 1) + "\" />\n"
                            : "    <View android:layout_width=\"1dp\" android:layout_height=\"1dp\""
                                    + " />\n";
            deepChain.put(
                    "d_" + i,
                    "<FrameLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                            + "    android:layout_width=\"match_parent\"\n"
                            + "    android:layout_height=\"wrap_content\">\n"
                            + next
                            + "</FrameLayout>\n");
        }
        assertThatThrownBy(() ->
                        LayoutCompiler.compileXml(
                                "<FrameLayout"
                                    + " xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                                    + "    android:layout_width=\"match_parent\"\n"
                                    + "    android:layout_height=\"wrap_content\">\n"
                                    + "    <include layout=\"@layout/d_1\" />\n"
                                    + "</FrameLayout>\n",
                                "d_0",
                                "com.example.gen",
                                "D0Factory",
                                "com.example",
                                false,
                                deepChain::get))
                .isInstanceOf(LayoutCompilationException.class)
                .hasMessageContaining("Maximum <include> nesting depth (16) exceeded");

        // XXE inside included layout always fails even with fallbackToLayoutInflater = true!
        final Map<String, String> xxeInclude =
                Map.of(
                        "evil_inc",
                        "<?xml version=\"1.0\"?>\n"
                            + "<!DOCTYPE a [ <!ENTITY b SYSTEM \"file:///etc/passwd\"> ]>\n"
                            + "<View xmlns:android=\"http://schemas.android.com/apk/res/android\""
                            + " android:layout_width=\"1dp\" android:layout_height=\"1dp\" />\n");
        assertThatThrownBy(() ->
                        LayoutCompiler.compileXml(
                                "<FrameLayout"
                                    + " xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                                    + "    android:layout_width=\"match_parent\"\n"
                                    + "    android:layout_height=\"wrap_content\">\n"
                                    + "    <include layout=\"@layout/evil_inc\" />\n"
                                    + "</FrameLayout>\n",
                                "outer",
                                "com.example.gen",
                                "OuterFactory",
                                "com.example",
                                true,
                                xxeInclude::get))
                .isInstanceOf(LayoutCompilationException.class)
                .hasMessageContaining("evil_inc.xml:");
    }

    @Test
    public void styledDefStyleAttrViewsPreserveExactContextIdentityAndAvoidThemePollution()
            throws Exception {
        final String xml =
                "<ScrollView xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    style=\"@style/SuiteHeading\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"match_parent\">\n"
                        + "    <LinearLayout\n"
                        + "        android:layout_width=\"match_parent\"\n"
                        + "        android:layout_height=\"wrap_content\"\n"
                        + "        android:orientation=\"vertical\">\n"
                        + "        <TextView\n"
                        + "            style=\"@style/SuiteHeading\"\n"
                        + "            android:layout_width=\"wrap_content\"\n"
                        + "            android:layout_height=\"wrap_content\"\n"
                        + "            android:textSize=\"?attr/sample_text_size\" />\n"
                        + "        <Button\n"
                        + "            style=\"?android:attr/borderlessButtonStyle\"\n"
                        + "            android:layout_width=\"wrap_content\"\n"
                        + "            android:layout_height=\"wrap_content\" />\n"
                        + "        <CheckBox\n"
                        + "            style=\"@style/SuiteBody\"\n"
                        + "            android:layout_width=\"wrap_content\"\n"
                        + "            android:layout_height=\"wrap_content\" />\n"
                        + "        <RadioButton\n"
                        + "            style=\"@style/SuiteBody\"\n"
                        + "            android:layout_width=\"wrap_content\"\n"
                        + "            android:layout_height=\"wrap_content\" />\n"
                        + "        <EditText\n"
                        + "            style=\"@style/SuiteBody\"\n"
                        + "            android:layout_width=\"match_parent\"\n"
                        + "            android:layout_height=\"wrap_content\" />\n"
                        + "        <ProgressBar\n"
                        + "            style=\"?android:attr/progressBarStyleHorizontal\"\n"
                        + "            android:layout_width=\"match_parent\"\n"
                        + "            android:layout_height=\"wrap_content\" />\n"
                        + "        <ProgressBar\n"
                        + "            style=\"@style/SuiteBody\"\n"
                        + "            android:layout_width=\"wrap_content\"\n"
                        + "            android:layout_height=\"wrap_content\" />\n"
                        + "        <HorizontalScrollView\n"
                        + "            style=\"@style/SuiteHeading\"\n"
                        + "            android:layout_width=\"match_parent\"\n"
                        + "            android:layout_height=\"wrap_content\">\n"
                        + "            <ImageButton\n"
                        + "                style=\"@style/Card.Avatar\"\n"
                        + "                android:layout_width=\"48dp\"\n"
                        + "                android:layout_height=\"48dp\" />\n"
                        + "        </HorizontalScrollView>\n"
                        + "    </LinearLayout>\n"
                        + "</ScrollView>\n";

        final String generated =
                LayoutCompiler.compileXml(
                        xml,
                        "styled_context_identity",
                        "mobi.parchment.sample.generated",
                        "StyledContextIdentityFactory",
                        "mobi.parchment.sample",
                        false);

        assertThat(generated)
                .doesNotContain("wrapDefStyleAttr")
                .doesNotContain("ContextThemeWrapper")
                .contains("applyTextDefStyleFallback(")
                .contains("applyImageButtonDefStyleFallback(")
                .contains("applyScrollViewDefStyleFallback(")
                .contains("createStyledProgressBar(");

        final Path outRoot =
                compileGeneratedJavaWithXlintWerror(
                        "mobi.parchment.sample.generated",
                        "StyledContextIdentityFactory",
                        generated);

        try (URLClassLoader loader =
                new URLClassLoader(new URL[] {outRoot.toUri().toURL()}, null)) {
            final Class<?> contextClass = loader.loadClass("android.content.Context");
            final Class<?> viewClass = loader.loadClass("android.view.View");
            final Class<?> viewGroupClass = loader.loadClass("android.view.ViewGroup");
            final Object context = contextClass.getConstructor().newInstance();
            final Object theme = contextClass.getMethod("getTheme").invoke(context);
            theme.getClass().getField("resolveDefStyleAttrs").setBoolean(theme, true);

            final Class<?> factoryClass =
                    loader.loadClass(
                            "mobi.parchment.sample.generated.StyledContextIdentityFactory");
            final Object factory = factoryClass.getField("INSTANCE").get(null);
            final Method createView =
                    factoryClass.getMethod("createView", contextClass, viewGroupClass, int.class);
            final Object root = createView.invoke(factory, context, null, 0);

            // Every single styled view in the tree MUST retain the exact caller Context instance.
            final List<Object> allViews = new ArrayList<>();
            collectStubViews(root, viewGroupClass, allViews);
            assertThat(allViews).hasSize(11);
            final Method getContext = viewClass.getMethod("getContext");
            for (final Object view : allViews) {
                assertThat(getContext.invoke(view)).isSameAs(context);
            }

            // Caller's Resources.Theme MUST NEVER be mutated or polluted by widget styles.
            assertThat(theme.getClass().getField("applyStyleCount").getInt(theme)).isZero();
        }
    }

    @Test
    public void styledTextViewPreservesFontResourceTypefaceAcrossDefStyleTextAppearanceFallback()
            throws Exception {
        final String xml =
                "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:orientation=\"vertical\">\n"
                        + "    <TextView\n"
                        + "        style=\"@style/SuiteHeading\"\n"
                        + "        android:layout_width=\"match_parent\"\n"
                        + "        android:layout_height=\"wrap_content\" />\n"
                        + "    <TextView\n"
                        + "        style=\"@style/CoastOverlayCaption\"\n"
                        + "        android:layout_width=\"match_parent\"\n"
                        + "        android:layout_height=\"wrap_content\" />\n"
                        + "</LinearLayout>\n";

        final String generated =
                LayoutCompiler.compileXml(
                        xml,
                        "styled_font_resource",
                        "mobi.parchment.sample.generated",
                        "StyledFontResourceFactory",
                        "mobi.parchment.sample",
                        false);

        assertThat(generated)
                .contains("fontTf = ta.getFont(12);")
                .contains("view.setTypeface(fontTf, resolvedStyle);")
                .doesNotContain("Typeface.create(styleTypeface, Typeface.NORMAL)");

        final Path outRoot =
                compileGeneratedJavaWithXlintWerror(
                        "mobi.parchment.sample.generated", "StyledFontResourceFactory", generated);

        try (URLClassLoader loader =
                new URLClassLoader(new URL[] {outRoot.toUri().toURL()}, null)) {
            final Class<?> contextClass = loader.loadClass("android.content.Context");
            final Class<?> viewGroupClass = loader.loadClass("android.view.ViewGroup");
            final Class<?> textViewClass = loader.loadClass("android.widget.TextView");
            final Class<?> typefaceClass = loader.loadClass("android.graphics.Typeface");
            final Object context = contextClass.getConstructor().newInstance();
            final Object theme = contextClass.getMethod("getTheme").invoke(context);
            theme.getClass().getField("resolveDefStyleAttrs").setBoolean(theme, true);
            // Simulate Theme.Material (textAppearance=0x010301ed) vs Widget.TextView
            // (textAppearance=0x01030206) so applyTextDefStyleFallback runs
            // setTextAppearance + applyStyleTextAppearanceOverrides.
            theme.getClass().getField("baseTextAppearanceResId").setInt(theme, 0x010301ed);
            theme.getClass().getField("defStyleTextAppearanceResId").setInt(theme, 0x01030206);

            // Simulate @font/roboto_mono_semibold (weight 600 -> Typeface.BOLD style bit) and a
            // named string fontFamily ("sans-serif-medium") on the second TextView.
            final int boldStyle = typefaceClass.getField("BOLD").getInt(null);
            final Object semiBoldFont =
                    typefaceClass.getConstructor(int.class).newInstance(boldStyle);
            final Class<?> rStyleClass = loader.loadClass("mobi.parchment.sample.R$style");
            final int suiteHeadingId = rStyleClass.getField("SuiteHeading").getInt(null);
            final int coastCaptionId = rStyleClass.getField("CoastOverlayCaption").getInt(null);
            contextClass
                    .getMethod("registerStyleFont", int.class, typefaceClass)
                    .invoke(context, suiteHeadingId, semiBoldFont);
            contextClass
                    .getMethod("registerStyleFontFamily", int.class, String.class)
                    .invoke(context, coastCaptionId, "sans-serif-medium");

            final Class<?> factoryClass =
                    loader.loadClass("mobi.parchment.sample.generated.StyledFontResourceFactory");
            final Object factory = factoryClass.getField("INSTANCE").get(null);
            final Object root =
                    factoryClass
                            .getMethod("createView", contextClass, viewGroupClass, int.class)
                            .invoke(factory, context, null, 0);

            final Method getChildAt = viewGroupClass.getMethod("getChildAt", int.class);
            final Method getTypeface = textViewClass.getMethod("getTypeface");
            final Object headingView = getChildAt.invoke(root, 0);
            final Object captionView = getChildAt.invoke(root, 1);

            // Weight-600 @font resource with BOLD style bit MUST be preserved identically, NOT
            // downgraded via Typeface.create(semiBoldFont, Typeface.NORMAL).
            assertThat(getTypeface.invoke(headingView)).isSameAs(semiBoldFont);
            // String fontFamily fallback resolves cleanly via Typeface.create("sans-serif-medium",
            // Typeface.NORMAL) without losing family identity.
            final Object captionTf = getTypeface.invoke(captionView);
            assertThat(captionTf).isNotNull();
            assertThat(typefaceClass.getField("familyName").get(captionTf))
                    .isEqualTo("sans-serif-medium");
            assertThat(theme.getClass().getField("applyStyleCount").getInt(theme)).isZero();
        }
    }

    @Test
    public void paddingHandlesUnresolvedThemeAttrsMixedRejectionAndRtlPreAttachResolution()
            throws Exception {
        // 1. Mixing relative and physical horizontal padding is rejected strictly in all 4 pairs.
        assertStrictFailure(
                "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:paddingStart=\"12dp\"\n"
                        + "    android:paddingLeft=\"8dp\" />\n",
                "bad.xml:5:",
                "Cannot mix relative (paddingStart/paddingEnd) and physical"
                        + " (paddingLeft/paddingRight)");
        assertStrictFailure(
                "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:paddingStart=\"12dp\"\n"
                        + "    android:paddingRight=\"8dp\" />\n",
                "bad.xml:5:",
                "Cannot mix relative (paddingStart/paddingEnd) and physical"
                        + " (paddingLeft/paddingRight)");
        assertStrictFailure(
                "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:paddingEnd=\"12dp\"\n"
                        + "    android:paddingLeft=\"8dp\" />\n",
                "bad.xml:5:",
                "Cannot mix relative (paddingStart/paddingEnd) and physical"
                        + " (paddingLeft/paddingRight)");
        assertStrictFailure(
                "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:paddingEnd=\"12dp\"\n"
                        + "    android:paddingRight=\"8dp\" />\n",
                "bad.xml:5:",
                "Cannot mix relative (paddingStart/paddingEnd) and physical"
                        + " (paddingLeft/paddingRight)");

        // 2. Unresolved ?attr aggregate padding preserves existing style/9-patch padding and
        // falls back to side padding; partial paddingStart/paddingEnd resolves RTL physical edges
        // via Configuration.getLayoutDirection() (or explicit layoutDirection) before attach.
        final String xml =
                "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:orientation=\"vertical\">\n"
                        + "    <View\n"
                        + "        style=\"@style/SuiteHeading\"\n"
                        + "        android:layout_width=\"match_parent\"\n"
                        + "        android:layout_height=\"wrap_content\"\n"
                        + "        android:padding=\"?attr/sample_padding\" />\n"
                        + "    <View\n"
                        + "        style=\"@style/SuiteHeading\"\n"
                        + "        android:layout_width=\"match_parent\"\n"
                        + "        android:layout_height=\"wrap_content\"\n"
                        + "        android:padding=\"?attr/sample_padding\"\n"
                        + "        android:paddingTop=\"5px\" />\n"
                        + "    <View\n"
                        + "        style=\"@style/SuiteHeading\"\n"
                        + "        android:layout_width=\"match_parent\"\n"
                        + "        android:layout_height=\"wrap_content\"\n"
                        + "        android:paddingHorizontal=\"?attr/sample_padding\"\n"
                        + "        android:paddingVertical=\"?attr/sample_padding\" />\n"
                        + "    <View\n"
                        + "        android:layout_width=\"match_parent\"\n"
                        + "        android:layout_height=\"wrap_content\"\n"
                        + "        android:background=\"@drawable/suite_panel\"\n"
                        + "        android:paddingStart=\"16px\" />\n"
                        + "    <View\n"
                        + "        android:layout_width=\"match_parent\"\n"
                        + "        android:layout_height=\"wrap_content\"\n"
                        + "        android:background=\"@drawable/suite_panel\"\n"
                        + "        android:paddingEnd=\"18px\" />\n"
                        + "    <View\n"
                        + "        style=\"@style/SuiteCaption\"\n"
                        + "        android:layout_width=\"match_parent\"\n"
                        + "        android:layout_height=\"wrap_content\"\n"
                        + "        android:paddingStart=\"16px\" />\n"
                        + "    <FrameLayout\n"
                        + "        android:layout_width=\"match_parent\"\n"
                        + "        android:layout_height=\"wrap_content\"\n"
                        + "        android:layoutDirection=\"rtl\">\n"
                        + "        <View\n"
                        + "            android:layout_width=\"match_parent\"\n"
                        + "            android:layout_height=\"wrap_content\"\n"
                        + "            android:background=\"@drawable/suite_panel\"\n"
                        + "            android:paddingStart=\"16px\" />\n"
                        + "    </FrameLayout>\n"
                        + "</LinearLayout>\n";

        final String generated =
                LayoutCompiler.compileXml(
                        xml,
                        "padding_hardening",
                        "mobi.parchment.sample.generated",
                        "PaddingHardeningFactory",
                        "mobi.parchment.sample",
                        false);

        assertThat(generated)
                .contains("resolveThemeDimenPx(context, R.attr.sample_padding, -1)")
                .doesNotContain("resolveThemeDimenPx(context, R.attr.sample_padding, 0)")
                .contains("if (v1Padding >= 0) {")
                .contains("existingPaddingEnd(v4, context)")
                .contains("existingPaddingStart(v5, context)")
                .contains("context.getResources().getConfiguration().getLayoutDirection()")
                .contains("v8.isPaddingRelative() ? v8.getPaddingEnd() : v8.getPaddingLeft()");

        final Path outRoot =
                compileGeneratedJavaWithXlintWerror(
                        "mobi.parchment.sample.generated", "PaddingHardeningFactory", generated);

        try (URLClassLoader loader =
                new URLClassLoader(new URL[] {outRoot.toUri().toURL()}, null)) {
            final Class<?> contextClass = loader.loadClass("android.content.Context");
            final Class<?> viewClass = loader.loadClass("android.view.View");
            final Class<?> viewGroupClass = loader.loadClass("android.view.ViewGroup");
            final Class<?> factoryClass =
                    loader.loadClass("mobi.parchment.sample.generated.PaddingHardeningFactory");
            final Object factory = factoryClass.getField("INSTANCE").get(null);
            final Method createView =
                    factoryClass.getMethod("createView", contextClass, viewGroupClass, int.class);
            final Method getChildAt = viewGroupClass.getMethod("getChildAt", int.class);
            final Method getPaddingLeft = viewClass.getMethod("getPaddingLeft");
            final Method getPaddingTop = viewClass.getMethod("getPaddingTop");
            final Method getPaddingRight = viewClass.getMethod("getPaddingRight");
            final Method getPaddingBottom = viewClass.getMethod("getPaddingBottom");
            final Method getPaddingStart = viewClass.getMethod("getPaddingStart");
            final Method getPaddingEnd = viewClass.getMethod("getPaddingEnd");

            // LTR configuration (layoutDirection == 0), unresolved ?attr/sample_padding -> -1.
            final Object ltrContext = contextClass.getConstructor().newInstance();
            final Object ltrRoot = createView.invoke(factory, ltrContext, null, 0);

            // v1: unresolved ?attr padding preserves style padding (10, 20, 30, 40).
            final Object v1 = getChildAt.invoke(ltrRoot, 0);
            assertThat(getPaddingLeft.invoke(v1)).isEqualTo(10);
            assertThat(getPaddingTop.invoke(v1)).isEqualTo(20);
            assertThat(getPaddingRight.invoke(v1)).isEqualTo(30);
            assertThat(getPaddingBottom.invoke(v1)).isEqualTo(40);

            // v2: unresolved ?attr padding falls back to explicit paddingTop=5px, preserving rest.
            final Object v2 = getChildAt.invoke(ltrRoot, 1);
            assertThat(getPaddingLeft.invoke(v2)).isEqualTo(10);
            assertThat(getPaddingTop.invoke(v2)).isEqualTo(5);
            assertThat(getPaddingRight.invoke(v2)).isEqualTo(30);
            assertThat(getPaddingBottom.invoke(v2)).isEqualTo(40);

            // v3: unresolved ?attr paddingHorizontal + paddingVertical preserve (10, 20, 30, 40).
            final Object v3 = getChildAt.invoke(ltrRoot, 2);
            assertThat(getPaddingLeft.invoke(v3)).isEqualTo(10);
            assertThat(getPaddingTop.invoke(v3)).isEqualTo(20);
            assertThat(getPaddingRight.invoke(v3)).isEqualTo(30);
            assertThat(getPaddingBottom.invoke(v3)).isEqualTo(40);

            // v4 (LTR): background physical (10, 20, 30, 40) + paddingStart=16 -> end=30 (right).
            final Object v4Ltr = getChildAt.invoke(ltrRoot, 3);
            assertThat(getPaddingStart.invoke(v4Ltr)).isEqualTo(16);
            assertThat(getPaddingEnd.invoke(v4Ltr)).isEqualTo(30);

            // v5 (LTR): background physical (10, 20, 30, 40) + paddingEnd=18 -> start=10 (left).
            final Object v5Ltr = getChildAt.invoke(ltrRoot, 4);
            assertThat(getPaddingStart.invoke(v5Ltr)).isEqualTo(10);
            assertThat(getPaddingEnd.invoke(v5Ltr)).isEqualTo(18);

            // v6 (LTR): relative style (start=12, end=24) + paddingStart=16 -> end=24.
            final Object v6Ltr = getChildAt.invoke(ltrRoot, 5);
            assertThat(getPaddingStart.invoke(v6Ltr)).isEqualTo(16);
            assertThat(getPaddingEnd.invoke(v6Ltr)).isEqualTo(24);

            // v8 (explicit RTL ancestor on LTR device): end reads physical left (10)!
            final Object v7Ltr = getChildAt.invoke(ltrRoot, 6);
            final Object v8Ltr = getChildAt.invoke(v7Ltr, 0);
            assertThat(getPaddingStart.invoke(v8Ltr)).isEqualTo(16);
            assertThat(getPaddingEnd.invoke(v8Ltr)).isEqualTo(10);

            // RTL configuration (layoutDirection == 1).
            final Object rtlContext = contextClass.getConstructor().newInstance();
            final Object rtlResources = contextClass.getMethod("getResources").invoke(rtlContext);
            final Object rtlConfig =
                    rtlResources.getClass().getMethod("getConfiguration").invoke(rtlResources);
            rtlConfig.getClass().getField("layoutDirection").setInt(rtlConfig, 1);
            final Object rtlRoot = createView.invoke(factory, rtlContext, null, 0);

            // v4 (RTL): background physical (10, 20, 30, 40) + paddingStart=16 -> end=10 (left)!
            final Object v4Rtl = getChildAt.invoke(rtlRoot, 3);
            assertThat(getPaddingStart.invoke(v4Rtl)).isEqualTo(16);
            assertThat(getPaddingEnd.invoke(v4Rtl)).isEqualTo(10);

            // v5 (RTL): background physical (10, 20, 30, 40) + paddingEnd=18 -> start=30 (right)!
            final Object v5Rtl = getChildAt.invoke(rtlRoot, 4);
            assertThat(getPaddingStart.invoke(v5Rtl)).isEqualTo(30);
            assertThat(getPaddingEnd.invoke(v5Rtl)).isEqualTo(18);

            // v6 (RTL): relative style (start=12, end=24) + paddingStart=16 -> end=24!
            final Object v6Rtl = getChildAt.invoke(rtlRoot, 5);
            assertThat(getPaddingStart.invoke(v6Rtl)).isEqualTo(16);
            assertThat(getPaddingEnd.invoke(v6Rtl)).isEqualTo(24);
        }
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
        compileGeneratedJavaWithXlintWerror(
                "mobi.parchment.sample.generated", "SingleLineEditFactory", standaloneEdit);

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
                compileGeneratedJavaWithXlintWerror(
                        "mobi.parchment.sample.generated", "SingleLineMatrixFactory", combined);

        try (URLClassLoader loader =
                new URLClassLoader(new URL[] {outRoot.toUri().toURL()}, null)) {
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

    @Test
    public void unescapesAapt2UnicodeEscapesInStringLiterals() throws Exception {
        final String xml =
                "<TextView xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"wrap_content\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:text=\"Bullet \\u2022 caf\\u00e9 \\u0022q\\u0022"
                        + " \\u000aLine2 \\\\u2022 \\uD83D\\uDE00 \\u123 \\u123Z\"\n"
                        + "    android:hint=\"Dash \\u2014\"\n"
                        + "    android:contentDescription=\"\\u00A9 2026\"\n"
                        + "    android:tag=\"tag\\u003A1\" />\n";

        final String generated =
                LayoutCompiler.compileXml(
                        xml,
                        "unicode_escapes",
                        "mobi.parchment.sample.generated",
                        "UnicodeEscapesFactory",
                        "mobi.parchment.sample",
                        false);

        final Path outRoot =
                compileGeneratedJavaWithXlintWerror(
                        "mobi.parchment.sample.generated", "UnicodeEscapesFactory", generated);

        try (URLClassLoader loader =
                new URLClassLoader(new URL[] {outRoot.toUri().toURL()}, null)) {
            final Class<?> contextClass = loader.loadClass("android.content.Context");
            final Class<?> viewClass = loader.loadClass("android.view.View");
            final Class<?> viewGroupClass = loader.loadClass("android.view.ViewGroup");
            final Class<?> textViewClass = loader.loadClass("android.widget.TextView");
            final Class<?> factoryClass =
                    loader.loadClass("mobi.parchment.sample.generated.UnicodeEscapesFactory");
            final Object factory = factoryClass.getField("INSTANCE").get(null);
            final Object context = contextClass.getConstructor().newInstance();
            final Object root =
                    factoryClass
                            .getMethod("createView", contextClass, viewGroupClass, int.class)
                            .invoke(factory, context, null, 0);

            assertThat(textViewClass.getMethod("getText").invoke(root))
                    .isEqualTo(
                            "Bullet \u2022 caf\u00e9 \"q\" \nLine2 \\u2022 \uD83D\uDE00"
                                    + " \\u123 \\u123Z");
            assertThat(textViewClass.getMethod("getHint").invoke(root)).isEqualTo("Dash \u2014");
            assertThat(viewClass.getMethod("getContentDescription").invoke(root))
                    .isEqualTo("\u00A9 2026");
            assertThat(viewClass.getMethod("getTag").invoke(root)).isEqualTo("tag:1");
        }
    }

    private static void collectStubViews(
            final Object view, final Class<?> viewGroupClass, final List<Object> out)
            throws Exception {
        out.add(view);
        if (viewGroupClass.isInstance(view)) {
            final int count = (int) viewGroupClass.getMethod("getChildCount").invoke(view);
            final Method getChildAt = viewGroupClass.getMethod("getChildAt", int.class);
            for (int i = 0; i < count; i++) {
                collectStubViews(getChildAt.invoke(view, i), viewGroupClass, out);
            }
        }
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
    private Path compileGeneratedJavaWithXlintWerror(
            final String packageName, final String className, final String generatedSource)
            throws IOException {
        final Path srcRoot = tempFolder.newFolder("javac-src-" + className).toPath();
        final Path outRoot = tempFolder.newFolder("javac-out-" + className).toPath();
        return compileWithAndroidStubs(srcRoot, outRoot, packageName, className, generatedSource);
    }

    static Path compileWithAndroidStubs(
            final Path srcRoot,
            final Path outRoot,
            final String packageName,
            final String className,
            final String generatedSource)
            throws IOException {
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
        return outRoot;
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
                        + "        public static final int buttonStyle = 16842824;\n"
                        + "        public static final int checkboxStyle = 16842860;\n"
                        + "        public static final int editTextStyle = 16842862;\n"
                        + "        public static final int imageButtonStyle = 16842866;\n"
                        + "        public static final int progressBarStyle = 16842871;\n"
                        + "        public static final int progressBarStyleHorizontal = 16842872;\n"
                        + "        public static final int radioButtonStyle = 16842878;\n"
                        + "        public static final int scrollViewStyle = 16842880;\n"
                        + "        public static final int textViewStyle = 16842884;\n"
                        + "        public static final int textAppearance = 16842804;\n"
                        + "        public static final int textColorPrimary = 16842806;\n"
                        + "        public static final int textAppearanceMedium = 16842817;\n"
                        + "        public static final int listPreferredItemHeight = 16842829;\n"
                        + "        public static final int textSize = 16842901;\n"
                        + "        public static final int typeface = 16842902;\n"
                        + "        public static final int textStyle = 16842903;\n"
                        + "        public static final int textColor = 16842904;\n"
                        + "        public static final int textColorHighlight = 16842905;\n"
                        + "        public static final int textColorHint = 16842906;\n"
                        + "        public static final int textColorLink = 16842907;\n"
                        + "        public static final int gravity = 16842927;\n"
                        + "        public static final int layout_gravity = 16842931;\n"
                        + "        public static final int background = 16842964;\n"
                        + "        public static final int padding = 16842965;\n"
                        + "        public static final int paddingLeft = 16842966;\n"
                        + "        public static final int paddingTop = 16842967;\n"
                        + "        public static final int paddingRight = 16842968;\n"
                        + "        public static final int paddingBottom = 16842969;\n"
                        + "        public static final int focusable = 16842970;\n"
                        + "        public static final int focusableInTouchMode = 16842971;\n"
                        + "        public static final int scrollbars = 16842974;\n"
                        + "        public static final int clickable = 16842981;\n"
                        + "        public static final int layout_margin = 16842998;\n"
                        + "        public static final int layout_marginLeft = 16842999;\n"
                        + "        public static final int layout_marginTop = 16843000;\n"
                        + "        public static final int layout_marginRight = 16843001;\n"
                        + "        public static final int layout_marginBottom = 16843002;\n"
                        + "        public static final int button = 16843015;\n"
                        + "        public static final int scaleType = 16843037;\n"
                        + "        public static final int indeterminateOnly = 16843066;\n"
                        + "        public static final int indeterminateDrawable = 16843067;\n"
                        + "        public static final int progressDrawable = 16843068;\n"
                        + "        public static final int minWidth = 16843071;\n"
                        + "        public static final int minHeight = 16843072;\n"
                        + "        public static final int shadowColor = 16843105;\n"
                        + "        public static final int shadowDx = 16843106;\n"
                        + "        public static final int shadowDy = 16843107;\n"
                        + "        public static final int shadowRadius = 16843108;\n"
                        + "        public static final int layout_weight = 16843137;\n"
                        + "        public static final int color = 16843173;\n"
                        + "        public static final int selectableItemBackground = 16843534;\n"
                        + "        public static final int alpha = 16843551;\n"
                        + "        public static final int borderlessButtonStyle = 16843563;\n"
                        + "        public static final int horizontalScrollViewStyle = 16843603;\n"
                        + "        public static final int textAllCaps = 16843660;\n"
                        + "        public static final int fontFamily = 16843692;\n"
                        + "        public static final int paddingStart = 16843699;\n"
                        + "        public static final int paddingEnd = 16843700;\n"
                        + "        public static final int layout_marginStart = 16843701;\n"
                        + "        public static final int layout_marginEnd = 16843702;\n"
                        + "        public static final int stateListAnimator = 16843848;\n"
                        + "        public static final int elegantTextHeight = 16843869;\n"
                        + "        public static final int letterSpacing = 16843958;\n"
                        + "        public static final int fontFeatureSettings = 16843959;\n"
                        + "        public static final int breakStrategy = 16843997;\n"
                        + "        public static final int hyphenationFrequency = 16843998;\n"
                        + "        public static final int layout_marginHorizontal = 16844091;\n"
                        + "        public static final int layout_marginVertical = 16844092;\n"
                        + "        public static final int paddingHorizontal = 16844093;\n"
                        + "        public static final int paddingVertical = 16844094;\n"
                        + "        public static final int textFontWeight = 16844165;\n"
                        + "    }\n"
                        + "    public static final class id {\n"
                        + "        public static final int list = 1;\n"
                        + "    }\n"
                        + "    public static final class dimen {\n"
                        + "        public static final int app_icon_size = 1;\n"
                        + "    }\n"
                        + "    public static final class bool {\n"
                        + "        public static final int config_showNavigationBar = 1;\n"
                        + "    }\n"
                        + "    public static final class animator {\n"
                        + "        public static final int fade_in = 1;\n"
                        + "    }\n"
                        + "}\n");
        writeSource(
                root,
                "android/animation/StateListAnimator.java",
                "package android.animation;\npublic class StateListAnimator {}\n");
        writeSource(
                root,
                "android/animation/AnimatorInflater.java",
                "package android.animation;\n"
                        + "import android.content.Context;\n"
                        + "public final class AnimatorInflater {\n"
                        + "    public static StateListAnimator loadStateListAnimator(Context c, int"
                        + " id) { return new StateListAnimator(); }\n"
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
                        + "        public static final int P = 28;\n"
                        + "        public static final int Q = 29;\n"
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
                    + "    public static final int TYPE_NULL = 0x00;\n"
                    + "    public static final int TYPE_STRING = 0x03;\n"
                    + "    public static final int TYPE_DIMENSION = 0x05;\n"
                    + "    public static final int TYPE_FIRST_COLOR_INT = 0x1c;\n"
                    + "    public static final int TYPE_LAST_COLOR_INT = 0x1f;\n"
                    + "    public int type;\n"
                    + "    public int data;\n"
                    + "    public int resourceId;\n"
                    + "    public CharSequence string;\n"
                    + "    public static float applyDimension(int unit, float value, DisplayMetrics"
                    + " metrics) { return value; }\n"
                    + "    public static float complexToDimension(int data, DisplayMetrics metrics)"
                    + " { return data; }\n"
                    + "    public static int complexToDimensionPixelSize(int data, DisplayMetrics"
                    + " metrics) { return data; }\n"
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
                        + "    public static ColorStateList valueOf(int color) { return new"
                        + " ColorStateList(new int[0][], new int[0]); }\n"
                        + "}\n");
        writeSource(
                root,
                "android/content/res/Configuration.java",
                "package android.content.res;\n"
                        + "public final class Configuration {\n"
                        + "    public int layoutDirection;\n"
                        + "    public int getLayoutDirection() { return layoutDirection; }\n"
                        + "}\n");
        writeSource(
                root,
                "android/content/res/TypedArray.java",
                "package android.content.res;\n"
                    + "import android.graphics.Typeface;\n"
                    + "import android.graphics.drawable.Drawable;\n"
                    + "import android.util.TypedValue;\n"
                    + "public final class TypedArray {\n"
                    + "    public int textAppearanceResId;\n"
                    + "    public Typeface fontTypeface;\n"
                    + "    public String fontFamilyName;\n"
                    + "    public int getDimensionPixelSize(int index, int defValue) { return"
                    + " defValue; }\n"
                    + "    public int getResourceId(int index, int defValue) {\n"
                    + "        if (index == 0 && textAppearanceResId != 0) {\n"
                    + "            return textAppearanceResId;\n"
                    + "        }\n"
                    + "        return defValue;\n"
                    + "    }\n"
                    + "    public int getInt(int index, int defValue) { return defValue; }\n"
                    + "    public int getColor(int index, int defValue) { return defValue; }\n"
                    + "    public String getString(int index) {\n"
                    + "        if (index == 12 && fontFamilyName != null) {\n"
                    + "            return fontFamilyName;\n"
                    + "        }\n"
                    + "        return null;\n"
                    + "    }\n"
                    + "    public Typeface getFont(int index) {\n"
                    + "        if (index == 12) {\n"
                    + "            return fontTypeface;\n"
                    + "        }\n"
                    + "        return null;\n"
                    + "    }\n"
                    + "    public ColorStateList getColorStateList(int index) { return null; }\n"
                    + "    public Drawable getDrawable(int index) { return null; }\n"
                    + "    public boolean getValue(int index, TypedValue outValue) {\n"
                    + "        if (index == 0 && textAppearanceResId != 0) {\n"
                    + "            outValue.type = 1;\n"
                    + "            outValue.resourceId = textAppearanceResId;\n"
                    + "            outValue.data = textAppearanceResId;\n"
                    + "            return true;\n"
                    + "        }\n"
                    + "        return false;\n"
                    + "    }\n"
                    + "    public boolean hasValue(int index) {\n"
                    + "        if (index == 12) {\n"
                    + "            return fontTypeface != null || fontFamilyName != null;\n"
                    + "        }\n"
                    + "        return false;\n"
                    + "    }\n"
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
                    + "import android.util.AttributeSet;\n"
                    + "import android.util.DisplayMetrics;\n"
                    + "import android.util.TypedValue;\n"
                    + "public final class Resources {\n"
                    + "    public static class NotFoundException extends RuntimeException {\n"
                    + "        private static final long serialVersionUID = 1L;\n"
                    + "    }\n"
                    + "    public final Configuration configuration = new Configuration();\n"
                    + "    public static final class Theme {\n"
                    + "        public boolean resolveDefStyleAttrs;\n"
                    + "        public int applyStyleCount;\n"
                    + "        public int baseTextAppearanceResId;\n"
                    + "        public int defStyleTextAppearanceResId;\n"
                    + "        public boolean resolveAttribute(int resid, TypedValue outValue,"
                    + " boolean resolveRefs) {\n"
                    + "            if (resolveDefStyleAttrs) {\n"
                    + "                outValue.resourceId = resid;\n"
                    + "                return true;\n"
                    + "            }\n"
                    + "            return false;\n"
                    + "        }\n"
                    + "        public void applyStyle(int resId, boolean force) {\n"
                    + "            applyStyleCount++;\n"
                    + "        }\n"
                    + "        public void setTo(Theme other) {\n"
                    + "            this.resolveDefStyleAttrs = other.resolveDefStyleAttrs;\n"
                    + "            this.baseTextAppearanceResId = other.baseTextAppearanceResId;\n"
                    + "            this.defStyleTextAppearanceResId ="
                    + " other.defStyleTextAppearanceResId;\n"
                    + "        }\n"
                    + "        public TypedArray obtainStyledAttributes(AttributeSet set, int[]"
                    + " attrs, int defStyleAttr, int defStyleRes) {\n"
                    + "            TypedArray ta = new TypedArray();\n"
                    + "            if (attrs != null && attrs.length > 0 && attrs[0] =="
                    + " android.R.attr.textAppearance) {\n"
                    + "                ta.textAppearanceResId =\n"
                    + "                        applyStyleCount > 0 && defStyleTextAppearanceResId"
                    + " != 0\n"
                    + "                                ? defStyleTextAppearanceResId\n"
                    + "                                : baseTextAppearanceResId;\n"
                    + "            }\n"
                    + "            return ta;\n"
                    + "        }\n"
                    + "    }\n"
                    + "    public Configuration getConfiguration() { return configuration; }\n"
                    + "    public Theme newTheme() { return new Theme(); }\n"
                    + "    public DisplayMetrics getDisplayMetrics() { return new DisplayMetrics();"
                    + " }\n"
                    + "    public int getDimensionPixelSize(int id) { return 0; }\n"
                    + "    public float getDimension(int id) { return 0f; }\n"
                    + "    public int getInteger(int id) { return 0; }\n"
                    + "    public boolean getBoolean(int id) { return false; }\n"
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
                    + "import android.graphics.Typeface;\n"
                    + "import android.graphics.drawable.Drawable;\n"
                    + "import android.util.AttributeSet;\n"
                    + "import java.util.HashMap;\n"
                    + "import java.util.Map;\n"
                    + "public class Context {\n"
                    + "    public final Resources resources = new Resources();\n"
                    + "    public final Resources.Theme theme = new Resources.Theme();\n"
                    + "    private final Map<Integer, Typeface> styleFonts = new HashMap<>();\n"
                    + "    private final Map<Integer, String> styleFontFamilies = new"
                    + " HashMap<>();\n"
                    + "    public void registerStyleFont(int styleResId, Typeface tf) {\n"
                    + "        styleFonts.put(styleResId, tf);\n"
                    + "    }\n"
                    + "    public void registerStyleFontFamily(int styleResId, String family) {\n"
                    + "        styleFontFamilies.put(styleResId, family);\n"
                    + "    }\n"
                    + "    public Typeface resolveStyleFont(int styleResId) {\n"
                    + "        return styleFonts.get(styleResId);\n"
                    + "    }\n"
                    + "    public String resolveStyleFontFamily(int styleResId) {\n"
                    + "        return styleFontFamilies.get(styleResId);\n"
                    + "    }\n"
                    + "    public Resources getResources() { return resources; }\n"
                    + "    public Resources.Theme getTheme() { return theme; }\n"
                    + "    public CharSequence getText(int resId) { return \"\"; }\n"
                    + "    public String getString(int resId) { return \"\"; }\n"
                    + "    public Drawable getDrawable(int resId) { return new Drawable(); }\n"
                    + "    public ColorStateList getColorStateList(int id) { return new"
                    + " ColorStateList(new int[0][], new int[0]); }\n"
                    + "    public TypedArray obtainStyledAttributes(int resid, int[] attrs) {\n"
                    + "        TypedArray ta = new TypedArray();\n"
                    + "        ta.fontTypeface = styleFonts.get(resid);\n"
                    + "        ta.fontFamilyName = styleFontFamilies.get(resid);\n"
                    + "        return ta;\n"
                    + "    }\n"
                    + "    public TypedArray obtainStyledAttributes(AttributeSet set, int[] attrs)"
                    + " { return new TypedArray(); }\n"
                    + "    public TypedArray obtainStyledAttributes(AttributeSet set, int[] attrs,"
                    + " int defStyleAttr, int defStyleRes) {\n"
                    + "        return theme.obtainStyledAttributes(set, attrs, defStyleAttr,"
                    + " defStyleRes);\n"
                    + "    }\n"
                    + "}\n");
        writeSource(
                root,
                "android/graphics/PorterDuff.java",
                "package android.graphics;\n"
                        + "public final class PorterDuff {\n"
                        + "    public enum Mode { SRC_ATOP, SRC_IN, MULTIPLY }\n"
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
                    + "    public static final Typeface SANS_SERIF = new Typeface(NORMAL,"
                    + " \"sans-serif\");\n"
                    + "    public static final Typeface SERIF = new Typeface(NORMAL, \"serif\");\n"
                    + "    public static final Typeface MONOSPACE = new Typeface(NORMAL,"
                    + " \"monospace\");\n"
                    + "    private final int mStyle;\n"
                    + "    public final String familyName;\n"
                    + "    public Typeface() { this(NORMAL, null); }\n"
                    + "    public Typeface(int style) { this(style, null); }\n"
                    + "    public Typeface(int style, String familyName) {\n"
                    + "        this.mStyle = style;\n"
                    + "        this.familyName = familyName;\n"
                    + "    }\n"
                    + "    public int getStyle() { return mStyle; }\n"
                    + "    public static Typeface create(String familyName, int style) {\n"
                    + "        return new Typeface(style, familyName);\n"
                    + "    }\n"
                    + "    public static Typeface create(Typeface family, int style) {\n"
                    + "        if (family != null && family.mStyle == style) {\n"
                    + "            return family;\n"
                    + "        }\n"
                    + "        return new Typeface(style, family != null ? family.familyName :"
                    + " null);\n"
                    + "    }\n"
                    + "    public static Typeface create(Typeface family, int weight, boolean"
                    + " italic) {\n"
                    + "        int style = (weight >= 600 ? BOLD : NORMAL) | (italic ? ITALIC :"
                    + " NORMAL);\n"
                    + "        return new Typeface(style, family != null ? family.familyName :"
                    + " null);\n"
                    + "    }\n"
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
                "android/text/InputType.java",
                "package android.text;\n"
                        + "public interface InputType {\n"
                        + "    int TYPE_NULL = 0;\n"
                        + "    int TYPE_CLASS_TEXT = 1;\n"
                        + "    int TYPE_CLASS_NUMBER = 2;\n"
                        + "    int TYPE_CLASS_PHONE = 3;\n"
                        + "    int TYPE_CLASS_DATETIME = 4;\n"
                        + "    int TYPE_TEXT_FLAG_CAP_CHARACTERS = 4096;\n"
                        + "    int TYPE_TEXT_FLAG_CAP_WORDS = 8192;\n"
                        + "    int TYPE_TEXT_FLAG_CAP_SENTENCES = 16384;\n"
                        + "    int TYPE_TEXT_FLAG_AUTO_CORRECT = 32768;\n"
                        + "    int TYPE_TEXT_FLAG_AUTO_COMPLETE = 65536;\n"
                        + "    int TYPE_TEXT_FLAG_MULTI_LINE = 131072;\n"
                        + "    int TYPE_TEXT_FLAG_IME_MULTI_LINE = 262144;\n"
                        + "    int TYPE_TEXT_FLAG_NO_SUGGESTIONS = 524288;\n"
                        + "    int TYPE_TEXT_VARIATION_URI = 16;\n"
                        + "    int TYPE_TEXT_VARIATION_EMAIL_ADDRESS = 32;\n"
                        + "    int TYPE_TEXT_VARIATION_EMAIL_SUBJECT = 48;\n"
                        + "    int TYPE_TEXT_VARIATION_SHORT_MESSAGE = 64;\n"
                        + "    int TYPE_TEXT_VARIATION_LONG_MESSAGE = 80;\n"
                        + "    int TYPE_TEXT_VARIATION_PERSON_NAME = 96;\n"
                        + "    int TYPE_TEXT_VARIATION_POSTAL_ADDRESS = 112;\n"
                        + "    int TYPE_TEXT_VARIATION_PASSWORD = 128;\n"
                        + "    int TYPE_TEXT_VARIATION_VISIBLE_PASSWORD = 144;\n"
                        + "    int TYPE_TEXT_VARIATION_WEB_EDIT_TEXT = 160;\n"
                        + "    int TYPE_TEXT_VARIATION_FILTER = 176;\n"
                        + "    int TYPE_TEXT_VARIATION_PHONETIC = 192;\n"
                        + "    int TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS = 208;\n"
                        + "    int TYPE_TEXT_VARIATION_WEB_PASSWORD = 224;\n"
                        + "    int TYPE_NUMBER_FLAG_SIGNED = 4096;\n"
                        + "    int TYPE_NUMBER_FLAG_DECIMAL = 8192;\n"
                        + "    int TYPE_NUMBER_VARIATION_PASSWORD = 16;\n"
                        + "    int TYPE_DATETIME_VARIATION_DATE = 16;\n"
                        + "    int TYPE_DATETIME_VARIATION_TIME = 32;\n"
                        + "}\n");
        writeSource(
                root,
                "android/view/inputmethod/EditorInfo.java",
                "package android.view.inputmethod;\n"
                        + "public class EditorInfo {\n"
                        + "    public static final int IME_NULL = 0;\n"
                        + "    public static final int IME_ACTION_UNSPECIFIED = 0;\n"
                        + "    public static final int IME_ACTION_NONE = 1;\n"
                        + "    public static final int IME_ACTION_GO = 2;\n"
                        + "    public static final int IME_ACTION_SEARCH = 3;\n"
                        + "    public static final int IME_ACTION_SEND = 4;\n"
                        + "    public static final int IME_ACTION_NEXT = 5;\n"
                        + "    public static final int IME_ACTION_DONE = 6;\n"
                        + "    public static final int IME_ACTION_PREVIOUS = 7;\n"
                        + "    public static final int IME_FLAG_NO_FULLSCREEN = 0x02000000;\n"
                        + "    public static final int IME_FLAG_NAVIGATE_PREVIOUS = 0x04000000;\n"
                        + "    public static final int IME_FLAG_NAVIGATE_NEXT = 0x08000000;\n"
                        + "    public static final int IME_FLAG_NO_EXTRACT_UI = 0x10000000;\n"
                        + "    public static final int IME_FLAG_NO_ACCESSORY_ACTION = 0x20000000;\n"
                        + "    public static final int IME_FLAG_NO_ENTER_ACTION = 0x40000000;\n"
                        + "    public static final int IME_FLAG_FORCE_ASCII = 0x80000000;\n"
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
                    + "import android.animation.StateListAnimator;\n"
                    + "import android.content.Context;\n"
                    + "import android.graphics.drawable.Drawable;\n"
                    + "import android.util.AttributeSet;\n"
                    + "public class View {\n"
                    + "    public static final int VISIBLE = 0;\n"
                    + "    public static final int INVISIBLE = 4;\n"
                    + "    public static final int GONE = 8;\n"
                    + "    public static final int LAYOUT_DIRECTION_LTR = 0;\n"
                    + "    public static final int LAYOUT_DIRECTION_RTL = 1;\n"
                    + "    public static final int LAYOUT_DIRECTION_INHERIT = 2;\n"
                    + "    public static final int LAYOUT_DIRECTION_LOCALE = 3;\n"
                    + "    public static final int TEXT_ALIGNMENT_INHERIT = 0;\n"
                    + "    public static final int TEXT_ALIGNMENT_GRAVITY = 1;\n"
                    + "    public static final int TEXT_ALIGNMENT_TEXT_START = 2;\n"
                    + "    public static final int TEXT_ALIGNMENT_TEXT_END = 3;\n"
                    + "    public static final int TEXT_ALIGNMENT_CENTER = 4;\n"
                    + "    public static final int TEXT_ALIGNMENT_VIEW_START = 5;\n"
                    + "    public static final int TEXT_ALIGNMENT_VIEW_END = 6;\n"
                    + "    public static final int IMPORTANT_FOR_ACCESSIBILITY_AUTO = 0;\n"
                    + "    public static final int IMPORTANT_FOR_ACCESSIBILITY_YES = 1;\n"
                    + "    public static final int IMPORTANT_FOR_ACCESSIBILITY_NO = 2;\n"
                    + "    public static final int IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS"
                    + " = 4;\n"
                    + "    private final Context mContext;\n"
                    + "    private int mPaddingLeft;\n"
                    + "    private int mPaddingTop;\n"
                    + "    private int mPaddingRight;\n"
                    + "    private int mPaddingBottom;\n"
                    + "    private int mPaddingStart;\n"
                    + "    private int mPaddingEnd;\n"
                    + "    private boolean mPaddingRelative;\n"
                    + "    private CharSequence mContentDescription;\n"
                    + "    private Object mTag;\n"
                    + "    public View(Context c) { mContext = c; }\n"
                    + "    public View(Context c, AttributeSet a) { mContext = c; }\n"
                    + "    public View(Context c, AttributeSet a, int d, int s) {\n"
                    + "        mContext = c;\n"
                    + "        if (s == 1) {\n"
                    + "            mPaddingLeft = 10;\n"
                    + "            mPaddingTop = 20;\n"
                    + "            mPaddingRight = 30;\n"
                    + "            mPaddingBottom = 40;\n"
                    + "            mPaddingStart = 10;\n"
                    + "            mPaddingEnd = 30;\n"
                    + "        } else if (s == 2) {\n"
                    + "            mPaddingRelative = true;\n"
                    + "            mPaddingStart = 12;\n"
                    + "            mPaddingTop = 20;\n"
                    + "            mPaddingEnd = 24;\n"
                    + "            mPaddingBottom = 40;\n"
                    + "            mPaddingLeft = 12;\n"
                    + "            mPaddingRight = 24;\n"
                    + "        }\n"
                    + "    }\n"
                    + "    public final Context getContext() { return mContext; }\n"
                    + "    public void setId(int id) {}\n"
                    + "    public void setLayoutParams(ViewGroup.LayoutParams lp) {}\n"
                    + "    public void setBackground(Drawable d) {}\n"
                    + "    public void setBackgroundResource(int resId) {\n"
                    + "        if (resId == 1) {\n"
                    + "            mPaddingRelative = false;\n"
                    + "            mPaddingLeft = 10;\n"
                    + "            mPaddingTop = 20;\n"
                    + "            mPaddingRight = 30;\n"
                    + "            mPaddingBottom = 40;\n"
                    + "            mPaddingStart = 10;\n"
                    + "            mPaddingEnd = 30;\n"
                    + "        }\n"
                    + "    }\n"
                    + "    public void setBackgroundColor(int color) {}\n"
                    + "    public void setForeground(Drawable d) {}\n"
                    + "    public void setForegroundGravity(int g) {}\n"
                    + "    public void setPadding(int l, int t, int r, int b) {\n"
                    + "        mPaddingRelative = false;\n"
                    + "        mPaddingLeft = l;\n"
                    + "        mPaddingTop = t;\n"
                    + "        mPaddingRight = r;\n"
                    + "        mPaddingBottom = b;\n"
                    + "        mPaddingStart = l;\n"
                    + "        mPaddingEnd = r;\n"
                    + "    }\n"
                    + "    public void setPaddingRelative(int s, int t, int e, int b) {\n"
                    + "        mPaddingRelative = true;\n"
                    + "        mPaddingStart = s;\n"
                    + "        mPaddingTop = t;\n"
                    + "        mPaddingEnd = e;\n"
                    + "        mPaddingBottom = b;\n"
                    + "        mPaddingLeft = s;\n"
                    + "        mPaddingRight = e;\n"
                    + "    }\n"
                    + "    public boolean isPaddingRelative() { return mPaddingRelative; }\n"
                    + "    public int getPaddingLeft() { return mPaddingLeft; }\n"
                    + "    public int getPaddingTop() { return mPaddingTop; }\n"
                    + "    public int getPaddingRight() { return mPaddingRight; }\n"
                    + "    public int getPaddingBottom() { return mPaddingBottom; }\n"
                    + "    public int getPaddingStart() { return mPaddingStart; }\n"
                    + "    public int getPaddingEnd() { return mPaddingEnd; }\n"
                    + "    public void setVisibility(int v) {}\n"
                    + "    public void setContentDescription(CharSequence c) { mContentDescription"
                    + " = c; }\n"
                    + "    public CharSequence getContentDescription() { return"
                    + " mContentDescription; }\n"
                    + "    public void setImportantForAccessibility(int mode) {}\n"
                    + "    public void setAlpha(float alpha) {}\n"
                    + "    public void setElevation(float elevation) {}\n"
                    + "    public void setMinimumWidth(int w) {}\n"
                    + "    public void setMinimumHeight(int h) {}\n"
                    + "    public void setClickable(boolean c) {}\n"
                    + "    public void setLongClickable(boolean lc) {}\n"
                    + "    public void setEnabled(boolean e) {}\n"
                    + "    public void setFocusable(boolean f) {}\n"
                    + "    public void setFocusableInTouchMode(boolean f) {}\n"
                    + "    public void setNextFocusLeftId(int id) {}\n"
                    + "    public void setNextFocusRightId(int id) {}\n"
                    + "    public void setNextFocusUpId(int id) {}\n"
                    + "    public void setNextFocusDownId(int id) {}\n"
                    + "    public void setNextFocusForwardId(int id) {}\n"
                    + "    public void setScaleX(float scaleX) {}\n"
                    + "    public void setScaleY(float scaleY) {}\n"
                    + "    public void setPivotX(float pivotX) {}\n"
                    + "    public void setPivotY(float pivotY) {}\n"
                    + "    public void setStateListAnimator(StateListAnimator a) {}\n"
                    + "    public void setHorizontalScrollBarEnabled(boolean e) {}\n"
                    + "    public void setVerticalScrollBarEnabled(boolean e) {}\n"
                    + "    public void setDuplicateParentStateEnabled(boolean enabled) {}\n"
                    + "    public void setTag(Object tag) { mTag = tag; }\n"
                    + "    public Object getTag() { return mTag; }\n"
                    + "    public void setLayoutDirection(int dir) {}\n"
                    + "    public void setTextAlignment(int align) {}\n"
                    + "    public void setLabelFor(int id) {}\n"
                    + "}\n");
        writeSource(
                root,
                "android/view/ViewGroup.java",
                "package android.view;\n"
                    + "import android.content.Context;\n"
                    + "import android.util.AttributeSet;\n"
                    + "import java.util.ArrayList;\n"
                    + "import java.util.List;\n"
                    + "public class ViewGroup extends View {\n"
                    + "    public static final int FOCUS_BEFORE_DESCENDANTS = 0x20000;\n"
                    + "    public static final int FOCUS_AFTER_DESCENDANTS = 0x40000;\n"
                    + "    public static final int FOCUS_BLOCK_DESCENDANTS = 0x60000;\n"
                    + "    private final List<View> mChildren = new ArrayList<>();\n"
                    + "    public ViewGroup(Context c) { super(c); }\n"
                    + "    public ViewGroup(Context c, AttributeSet a) { super(c, a); }\n"
                    + "    public ViewGroup(Context c, AttributeSet a, int d, int s) { super(c, a,"
                    + " d, s); }\n"
                    + "    public void addView(View child, LayoutParams params) {"
                    + " mChildren.add(child); }\n"
                    + "    public int getChildCount() { return mChildren.size(); }\n"
                    + "    public View getChildAt(int index) { return mChildren.get(index); }\n"
                    + "    public void setClipToPadding(boolean clip) {}\n"
                    + "    public void setClipChildren(boolean clip) {}\n"
                    + "    public void setDescendantFocusability(int focusability) {}\n"
                    + "    public void setAddStatesFromChildren(boolean addsStates) {}\n"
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
                "android/widget/ScrollView.java",
                "package android.widget;\n"
                    + "import android.content.Context;\n"
                    + "import android.util.AttributeSet;\n"
                    + "public class ScrollView extends FrameLayout {\n"
                    + "    public ScrollView(Context c) { super(c); }\n"
                    + "    public ScrollView(Context c, AttributeSet a, int d, int s) { super(c, a,"
                    + " d, s); }\n"
                    + "    public void setFillViewport(boolean fill) {}\n"
                    + "}\n");
        writeSource(
                root,
                "android/widget/HorizontalScrollView.java",
                "package android.widget;\n"
                        + "import android.content.Context;\n"
                        + "import android.util.AttributeSet;\n"
                        + "public class HorizontalScrollView extends FrameLayout {\n"
                        + "    public HorizontalScrollView(Context c) { super(c); }\n"
                        + "    public HorizontalScrollView(Context c, AttributeSet a, int d, int s)"
                        + " { super(c, a, d, s); }\n"
                        + "    public void setFillViewport(boolean fill) {}\n"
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
                "android/widget/ProgressBar.java",
                "package android.widget;\n"
                        + "import android.content.Context;\n"
                        + "import android.util.AttributeSet;\n"
                        + "import android.view.View;\n"
                        + "public class ProgressBar extends View {\n"
                        + "    public ProgressBar(Context c) { super(c); }\n"
                        + "    public ProgressBar(Context c, AttributeSet a, int d, int s) {"
                        + " super(c, a, d, s); }\n"
                        + "    public void setIndeterminate(boolean ind) {}\n"
                        + "    public void setMax(int max) {}\n"
                        + "    public void setProgress(int p) {}\n"
                        + "}\n");
        writeSource(
                root,
                "android/widget/ImageView.java",
                "package android.widget;\n"
                    + "import android.content.Context;\n"
                    + "import android.content.res.ColorStateList;\n"
                    + "import android.graphics.PorterDuff;\n"
                    + "import android.graphics.drawable.Drawable;\n"
                    + "import android.util.AttributeSet;\n"
                    + "import android.view.View;\n"
                    + "public class ImageView extends View {\n"
                    + "    public enum ScaleType { MATRIX, FIT_XY, FIT_START, FIT_CENTER, FIT_END,"
                    + " CENTER, CENTER_CROP, CENTER_INSIDE }\n"
                    + "    public ImageView(Context c) { super(c); }\n"
                    + "    public ImageView(Context c, AttributeSet a) { super(c, a); }\n"
                    + "    public ImageView(Context c, AttributeSet a, int d, int s) { super(c, a,"
                    + " d, s); }\n"
                    + "    public void setScaleType(ScaleType st) {}\n"
                    + "    public void setImageResource(int resId) {}\n"
                    + "    public void setImageDrawable(Drawable d) {}\n"
                    + "    public void setImageTintList(ColorStateList tint) {}\n"
                    + "    public PorterDuff.Mode getImageTintMode() { return null; }\n"
                    + "    public void setImageTintMode(PorterDuff.Mode tintMode) {}\n"
                    + "    public void setAdjustViewBounds(boolean a) {}\n"
                    + "    public void setMaxWidth(int maxWidth) {}\n"
                    + "    public void setMaxHeight(int maxHeight) {}\n"
                    + "}\n");
        writeSource(
                root,
                "android/widget/ImageButton.java",
                "package android.widget;\n"
                        + "import android.content.Context;\n"
                        + "import android.util.AttributeSet;\n"
                        + "public class ImageButton extends ImageView {\n"
                        + "    public ImageButton(Context c) { super(c); }\n"
                        + "    public ImageButton(Context c, AttributeSet a, int d, int s) {"
                        + " super(c, a, d, s); }\n"
                        + "}\n");
        writeSource(
                root,
                "android/widget/TextView.java",
                "package android.widget;\n"
                    + "import android.content.Context;\n"
                    + "import android.content.res.ColorStateList;\n"
                    + "import android.graphics.Typeface;\n"
                    + "import android.graphics.drawable.Drawable;\n"
                    + "import android.text.TextUtils;\n"
                    + "import android.util.AttributeSet;\n"
                    + "import android.view.View;\n"
                    + "public class TextView extends View {\n"
                    + "    private CharSequence mText;\n"
                    + "    private CharSequence mHint;\n"
                    + "    private TextUtils.TruncateAt mEllipsize;\n"
                    + "    private Typeface mTypeface;\n"
                    + "    public TextView(Context c) { super(c); }\n"
                    + "    public TextView(Context c, AttributeSet a) { super(c, a); }\n"
                    + "    public TextView(Context c, AttributeSet a, int d, int s) {\n"
                    + "        super(c, a, d, s);\n"
                    + "        if (c != null && s != 0) {\n"
                    + "            Typeface font = c.resolveStyleFont(s);\n"
                    + "            if (font != null) {\n"
                    + "                mTypeface = font;\n"
                    + "            } else {\n"
                    + "                String family = c.resolveStyleFontFamily(s);\n"
                    + "                if (family != null) {\n"
                    + "                    mTypeface = Typeface.create(family, Typeface.NORMAL);\n"
                    + "                }\n"
                    + "            }\n"
                    + "        }\n"
                    + "    }\n"
                    + "    public void setGravity(int g) {}\n"
                    + "    public void setText(int resId) {}\n"
                    + "    public void setText(CharSequence text) { mText = text; }\n"
                    + "    public CharSequence getText() { return mText; }\n"
                    + "    public void setHint(int resId) {}\n"
                    + "    public void setHint(CharSequence hint) { mHint = hint; }\n"
                    + "    public CharSequence getHint() { return mHint; }\n"
                    + "    public void setTextAppearance(int resId) { mTypeface ="
                    + " Typeface.SANS_SERIF; }\n"
                    + "    public void setTextColor(int color) {}\n"
                    + "    public void setTextColor(ColorStateList colors) {}\n"
                    + "    public void setHighlightColor(int color) {}\n"
                    + "    public void setHintTextColor(ColorStateList colors) {}\n"
                    + "    public void setLinkTextColor(ColorStateList colors) {}\n"
                    + "    public void setShadowLayer(float radius, float dx, float dy, int color)"
                    + " {}\n"
                    + "    public int getShadowColor() { return 0; }\n"
                    + "    public float getShadowRadius() { return 0f; }\n"
                    + "    public float getShadowDx() { return 0f; }\n"
                    + "    public float getShadowDy() { return 0f; }\n"
                    + "    public void setTextSize(int unit, float size) {}\n"
                    + "    public void setMaxLines(int maxLines) {}\n"
                    + "    public void setMinLines(int minLines) {}\n"
                    + "    public void setLines(int lines) {}\n"
                    + "    public void setSingleLine(boolean singleLine) {}\n"
                    + "    public void setEllipsize(TextUtils.TruncateAt where) { mEllipsize ="
                    + " where; }\n"
                    + "    public TextUtils.TruncateAt getEllipsize() { return mEllipsize; }\n"
                    + "    public void setAllCaps(boolean allCaps) {}\n"
                    + "    public void setIncludeFontPadding(boolean include) {}\n"
                    + "    public void setTypeface(Typeface tf) { mTypeface = tf; }\n"
                    + "    public void setTypeface(Typeface tf, int style) {\n"
                    + "        mTypeface = style > 0 ? Typeface.create(tf, style) : tf;\n"
                    + "    }\n"
                    + "    public Typeface getTypeface() { return mTypeface; }\n"
                    + "    public void setBreakStrategy(int breakStrategy) {}\n"
                    + "    public void setHyphenationFrequency(int hyphenationFrequency) {}\n"
                    + "    public void setElegantTextHeight(boolean elegant) {}\n"
                    + "    public void setLetterSpacing(float spacing) {}\n"
                    + "    public void setFontFeatureSettings(String settings) {}\n"
                    + "    public void setLineSpacing(float add, float mult) {}\n"
                    + "    public float getLineSpacingExtra() { return 0f; }\n"
                    + "    public float getLineSpacingMultiplier() { return 1f; }\n"
                    + "    public void setMinWidth(int minWidth) {}\n"
                    + "    public void setMinHeight(int minHeight) {}\n"
                    + "    public void setMaxWidth(int maxWidth) {}\n"
                    + "    public void setMaxHeight(int maxHeight) {}\n"
                    + "    public void setEms(int ems) {}\n"
                    + "    public void setMinEms(int minEms) {}\n"
                    + "    public void setMaxEms(int maxEms) {}\n"
                    + "    public void setInputType(int type) {}\n"
                    + "    public void setImeOptions(int imeOptions) {}\n"
                    + "    public void setSelectAllOnFocus(boolean selectAll) {}\n"
                    + "    public Drawable[] getCompoundDrawables() { return new Drawable[4]; }\n"
                    + "    public Drawable[] getCompoundDrawablesRelative() { return new"
                    + " Drawable[4]; }\n"
                    + "    public void setCompoundDrawablesWithIntrinsicBounds(Drawable l, Drawable"
                    + " t, Drawable r, Drawable b) {}\n"
                    + "    public void setCompoundDrawablesRelativeWithIntrinsicBounds(Drawable s,"
                    + " Drawable t, Drawable e, Drawable b) {}\n"
                    + "    public void setCompoundDrawablePadding(int pad) {}\n"
                    + "}\n");
        writeSource(
                root,
                "android/widget/Button.java",
                "package android.widget;\n"
                        + "import android.content.Context;\n"
                        + "import android.util.AttributeSet;\n"
                        + "public class Button extends TextView {\n"
                        + "    public Button(Context c) { super(c); }\n"
                        + "    public Button(Context c, AttributeSet a, int d, int s) { super(c, a,"
                        + " d, s); }\n"
                        + "}\n");
        writeSource(
                root,
                "android/widget/CompoundButton.java",
                "package android.widget;\n"
                        + "import android.content.Context;\n"
                        + "import android.graphics.drawable.Drawable;\n"
                        + "import android.util.AttributeSet;\n"
                        + "public abstract class CompoundButton extends Button {\n"
                        + "    public CompoundButton(Context c) { super(c); }\n"
                        + "    public CompoundButton(Context c, AttributeSet a, int d, int s) {"
                        + " super(c, a, d, s); }\n"
                        + "    public void setButtonDrawable(int resId) {}\n"
                        + "    public void setButtonDrawable(Drawable d) {}\n"
                        + "    public void setChecked(boolean checked) {}\n"
                        + "}\n");
        writeSource(
                root,
                "android/widget/CheckBox.java",
                "package android.widget;\n"
                        + "import android.content.Context;\n"
                        + "import android.util.AttributeSet;\n"
                        + "public class CheckBox extends CompoundButton {\n"
                        + "    public CheckBox(Context c) { super(c); }\n"
                        + "    public CheckBox(Context c, AttributeSet a, int d, int s) { super(c,"
                        + " a, d, s); }\n"
                        + "}\n");
        writeSource(
                root,
                "android/widget/RadioButton.java",
                "package android.widget;\n"
                        + "import android.content.Context;\n"
                        + "import android.util.AttributeSet;\n"
                        + "public class RadioButton extends CompoundButton {\n"
                        + "    public RadioButton(Context c) { super(c); }\n"
                        + "    public RadioButton(Context c, AttributeSet a, int d, int s) {"
                        + " super(c, a, d, s); }\n"
                        + "}\n");
        writeSource(
                root,
                "android/widget/EditText.java",
                "package android.widget;\n"
                        + "import android.content.Context;\n"
                        + "import android.util.AttributeSet;\n"
                        + "public class EditText extends TextView {\n"
                        + "    public EditText(Context c) { super(c); }\n"
                        + "    public EditText(Context c, AttributeSet a) { super(c, a); }\n"
                        + "    public EditText(Context c, AttributeSet a, int d, int s) { super(c,"
                        + " a, d, s); }\n"
                        + "}\n");
        writeSource(
                root,
                "mobi/parchment/CustomTextView.java",
                "package mobi.parchment;\n"
                        + "import android.content.Context;\n"
                        + "import android.util.AttributeSet;\n"
                        + "import android.widget.TextView;\n"
                        + "public final class CustomTextView extends TextView {\n"
                        + "    public CustomTextView(Context c, AttributeSet a) { super(c, a); }\n"
                        + "}\n");
        writeSource(
                root,
                "mobi/parchment/CustomEditText.java",
                "package mobi.parchment;\n"
                        + "import android.content.Context;\n"
                        + "import android.util.AttributeSet;\n"
                        + "import android.widget.EditText;\n"
                        + "public final class CustomEditText extends EditText {\n"
                        + "    public CustomEditText(Context c, AttributeSet a) { super(c, a); }\n"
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
                "mobi/parchment/ui/widget/TideCard.java",
                "package mobi.parchment.ui.widget;\n"
                        + "import android.content.Context;\n"
                        + "import android.util.AttributeSet;\n"
                        + "import android.widget.LinearLayout;\n"
                        + "public final class TideCard extends LinearLayout {\n"
                        + "    public TideCard(Context c, AttributeSet a) { super(c, a); }\n"
                        + "}\n");
        writeSource(
                root,
                "mobi/parchment/ui/widget/CoastImage.java",
                "package mobi.parchment.ui.widget;\n"
                        + "import android.content.Context;\n"
                        + "import android.util.AttributeSet;\n"
                        + "import android.widget.ImageView;\n"
                        + "public final class CoastImage extends ImageView {\n"
                        + "    public CoastImage(Context c, AttributeSet a) { super(c, a); }\n"
                        + "}\n");
        writeSource(
                root,
                "mobi/parchment/sample/R.java",
                "package mobi.parchment.sample;\n"
                        + "public final class R {\n"
                        + "    public static final class attr {\n"
                        + "        public static final int sample_margin = 1;\n"
                        + "        public static final int sample_padding = 2;\n"
                        + "        public static final int sample_elevation = 3;\n"
                        + "        public static final int sample_text_size = 4;\n"
                        + "    }\n"
                        + "    public static final class id {\n"
                        + "        public static final int recycling_day = 1;\n"
                        + "        public static final int recycling_chart = 2;\n"
                        + "        public static final int recycling_label = 3;\n"
                        + "        public static final int root_row = 4;\n"
                        + "        public static final int avatar = 5;\n"
                        + "        public static final int title = 6;\n"
                        + "        public static final int subtitle = 7;\n"
                        + "        public static final int archive_grip = 8;\n"
                        + "        public static final int archive_print_title = 9;\n"
                        + "        public static final int archive_toggle = 10;\n"
                        + "        public static final int archive_confirm = 11;\n"
                        + "        public static final int demo_artwork = 12;\n"
                        + "        public static final int demo_caption = 13;\n"
                        + "        public static final int demo_index = 14;\n"
                        + "        public static final int print_selection_mark = 15;\n"
                        + "        public static final int orig_id = 16;\n"
                        + "    }\n"
                        + "    public static final class drawable {\n"
                        + "        public static final int suite_panel = 1;\n"
                        + "        public static final int suite_card = 2;\n"
                        + "        public static final int archive_grip = 3;\n"
                        + "        public static final int print_selection_frame = 4;\n"
                        + "        public static final int print_selection_mark = 5;\n"
                        + "        public static final int suite_focus_panel = 6;\n"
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
                        + "        public static final int SuiteBody = 3;\n"
                        + "        public static final int Card_Avatar = 4;\n"
                        + "        public static final int Text_Title = 5;\n"
                        + "        public static final int CoastCard = 6;\n"
                        + "        public static final int CoastOverlayCaption = 7;\n"
                        + "        public static final int CoastPlateIndex = 8;\n"
                        + "    }\n"
                        + "    public static final class color {\n"
                        + "        public static final int suite_gold = 1;\n"
                        + "        public static final int bg_tint = 2;\n"
                        + "        public static final int suite_surface = 3;\n"
                        + "    }\n"
                        + "    public static final class string {\n"
                        + "        public static final int row_desc = 1;\n"
                        + "        public static final int hint_text = 2;\n"
                        + "        public static final int archive_actions = 3;\n"
                        + "        public static final int archive_confirm = 4;\n"
                        + "    }\n"
                        + "    public static final class layout {\n"
                        + "        public static final int complex_row = 1;\n"
                        + "    }\n"
                        + "    public static final class bool {\n"
                        + "        public static final int is_tv = 1;\n"
                        + "        public static final int compact_mode = 2;\n"
                        + "    }\n"
                        + "    public static final class animator {\n"
                        + "        public static final int tv_card_focus_lift = 1;\n"
                        + "    }\n"
                        + "}\n");
    }

    @Test
    public void compilesAndroidTvFocusTransformAnimatorAndBoolRefAttributesCleanly()
            throws IOException {
        final String xml =
                "<FrameLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                    + "    android:id=\"@+id/root_row\"\n"
                    + "    android:layout_width=\"match_parent\"\n"
                    + "    android:layout_height=\"wrap_content\"\n"
                    + "    android:descendantFocusability=\"afterDescendants\"\n"
                    + "    android:addStatesFromChildren=\"@bool/is_tv\"\n"
                    + "    android:clipChildren=\"false\"\n"
                    + "    android:focusable=\"@bool/is_tv\"\n"
                    + "    android:focusableInTouchMode=\"@android:bool/config_showNavigationBar\"\n"
                    + "    android:longClickable=\"true\"\n"
                    + "    android:nextFocusLeft=\"@id/avatar\"\n"
                    + "    android:nextFocusRight=\"@id/title\"\n"
                    + "    android:nextFocusUp=\"@+id/subtitle\"\n"
                    + "    android:nextFocusDown=\"@android:id/list\"\n"
                    + "    android:nextFocusForward=\"@id/root_row\"\n"
                    + "    android:stateListAnimator=\"@animator/tv_card_focus_lift\"\n"
                    + "    android:scaleX=\"1.05\"\n"
                    + "    android:scaleY=\"1.05\"\n"
                    + "    android:transformPivotX=\"16dp\"\n"
                    + "    android:transformPivotY=\"@dimen/suite_space_md\">\n"
                    + "    <LinearLayout\n"
                    + "        android:layout_width=\"match_parent\"\n"
                    + "        android:layout_height=\"wrap_content\"\n"
                    + "        android:descendantFocusability=\"beforeDescendants\"\n"
                    + "        android:addStatesFromChildren=\"true\"\n"
                    + "        android:stateListAnimator=\"@null\">\n"
                    + "        <TextView\n"
                    + "            android:id=\"@+id/title\"\n"
                    + "            android:layout_width=\"wrap_content\"\n"
                    + "            android:layout_height=\"wrap_content\"\n"
                    + "            android:singleLine=\"@bool/compact_mode\"\n"
                    + "            android:textAllCaps=\"@bool/is_tv\"\n"
                    + "            android:transformPivotX=\"-4dp\"\n"
                    + "            android:transformPivotY=\"0dp\"\n"
                    + "            android:stateListAnimator=\"@android:animator/fade_in\" />\n"
                    + "        <ProgressBar\n"
                    + "            android:layout_width=\"wrap_content\"\n"
                    + "            android:layout_height=\"wrap_content\"\n"
                    + "            android:indeterminate=\"@bool/is_tv\"\n"
                    + "            android:max=\"100\"\n"
                    + "            android:progress=\"20\" />\n"
                    + "    </LinearLayout>\n"
                    + "    <RelativeLayout\n"
                    + "        android:layout_width=\"match_parent\"\n"
                    + "        android:layout_height=\"wrap_content\"\n"
                    + "        android:descendantFocusability=\"blocksDescendants\">\n"
                    + "        <View\n"
                    + "            android:id=\"@+id/avatar\"\n"
                    + "            android:layout_width=\"20dp\"\n"
                    + "            android:layout_height=\"20dp\"\n"
                    + "            android:layout_centerInParent=\"@bool/is_tv\" />\n"
                    + "    </RelativeLayout>\n"
                    + "</FrameLayout>\n";

        final String generated =
                LayoutCompiler.compileXml(
                        xml,
                        "tv_card",
                        "mobi.parchment.sample.generated",
                        "TvCardFactory",
                        "mobi.parchment.sample",
                        false);

        assertThat(generated)
                .contains("import android.animation.AnimatorInflater;")
                .contains("root.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);")
                .contains(
                        "root.setAddStatesFromChildren(context.getResources().getBoolean("
                                + "R.bool.is_tv));")
                .contains("root.setFocusable(context.getResources().getBoolean(R.bool.is_tv));")
                .contains(
                        "root.setFocusableInTouchMode(context.getResources().getBoolean("
                                + "android.R.bool.config_showNavigationBar));")
                .contains("root.setLongClickable(true);")
                .contains("root.setNextFocusLeftId(R.id.avatar);")
                .contains("root.setNextFocusRightId(R.id.title);")
                .contains("root.setNextFocusUpId(R.id.subtitle);")
                .contains("root.setNextFocusDownId(android.R.id.list);")
                .contains("root.setNextFocusForwardId(R.id.root_row);")
                .contains(
                        "root.setStateListAnimator(AnimatorInflater.loadStateListAnimator("
                                + "context, R.animator.tv_card_focus_lift));")
                .contains("root.setScaleX(1.05f);")
                .contains("root.setScaleY(1.05f);")
                .contains("root.setPivotX(dpToPxFloat(context, 16f));")
                .contains(
                        "root.setPivotY(context.getResources().getDimension("
                                + "R.dimen.suite_space_md));")
                .contains("v1.setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);")
                .contains("v1.setAddStatesFromChildren(true);")
                .contains("v1.setStateListAnimator(null);")
                .contains("v2.setPivotX(dpToPxFloat(context, -4f));")
                .contains("v2.setPivotY(0f);")
                .contains(
                        "v2.setStateListAnimator(AnimatorInflater.loadStateListAnimator("
                                + "context, android.R.animator.fade_in));")
                .contains(
                        "final boolean v2SingleLine = context.getResources().getBoolean("
                                + "R.bool.compact_mode);")
                .contains(
                        "final boolean v2AllCaps = context.getResources().getBoolean("
                                + "R.bool.is_tv);")
                .contains(
                        "final boolean v3Indeterminate = context.getResources().getBoolean("
                                + "R.bool.is_tv);")
                .contains("v4.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);")
                .contains(
                        "if (context.getResources().getBoolean(R.bool.is_tv)) {\n"
                                + "            v5Lp.addRule(RelativeLayout.CENTER_IN_PARENT);\n"
                                + "        }");

        // focusable MUST be emitted before focusableInTouchMode.
        assertThat(generated.indexOf("root.setFocusable("))
                .isLessThan(generated.indexOf("root.setFocusableInTouchMode("));

        compileGeneratedJavaWithXlintWerror(
                "mobi.parchment.sample.generated", "TvCardFactory", generated);
    }

    @Test
    public void rejectsDefaultFocusHighlightEnabledAndInvalidTvAttributeValues() {
        assertStrictFailure(
                "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:defaultFocusHighlightEnabled=\"false\" />\n",
                "bad.xml:4:",
                "Unsupported attribute 'android:defaultFocusHighlightEnabled' (requires API 26+)");

        assertStrictFailure(
                "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:descendantFocusability=\"invalidMode\" />\n",
                "bad.xml:4:",
                "android:descendantFocusability");

        assertStrictFailure(
                "<TextView xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"wrap_content\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:descendantFocusability=\"afterDescendants\" />\n",
                "bad.xml:4:",
                "Unsupported attribute 'android:descendantFocusability' on <TextView>");

        assertStrictFailure(
                "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"wrap_content\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:addStatesFromChildren=\"true\" />\n",
                "bad.xml:4:",
                "Unsupported attribute 'android:addStatesFromChildren' on <View>");

        assertStrictFailure(
                "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"wrap_content\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:stateListAnimator=\"@drawable/suite_panel\" />\n",
                "bad.xml:4:",
                "android:stateListAnimator");

        assertStrictFailure(
                "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"wrap_content\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:focusable=\"@bool/class\" />\n",
                "bad.xml:4:",
                "android:focusable");
    }

    private static void writeSource(final Path root, final String relPath, final String content)
            throws IOException {
        final Path path = root.resolve(relPath);
        Files.createDirectories(path.getParent());
        Files.writeString(path, content, StandardCharsets.UTF_8);
    }
}
