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
 * Tests AOSP padding, margin, {@code style} {@code LayoutParams}, unresolved {@code ?attr}
 * fallback, and pre-attach RTL resolution parity.
 */
public final class LayoutCompilerPaddingAndMarginsTest {
    @Rule public final TemporaryFolder tempFolder = new TemporaryFolder();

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

        CompilerTestHarness.compileGeneratedJavaWithXlintWerror(
                tempFolder,
                "mobi.parchment.sample.generated",
                "AospOverrideZeroFactory",
                zeroOverrides);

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

        CompilerTestHarness.compileGeneratedJavaWithXlintWerror(
                tempFolder, "mobi.parchment.sample.generated", "AospPrecedenceFactory", complex);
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
        CompilerTestHarness.compileGeneratedJavaWithXlintWerror(
                tempFolder,
                "mobi.parchment.sample.generated",
                "StyleLiteralMarginFactory",
                literalMargin);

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
        CompilerTestHarness.compileGeneratedJavaWithXlintWerror(
                tempFolder,
                "mobi.parchment.sample.generated",
                "StyleRuntimeMarginFactory",
                runtimeMargin);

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
        CompilerTestHarness.compileGeneratedJavaWithXlintWerror(
                tempFolder, "mobi.parchment.sample.generated", "StyleNoMarginFactory", noMargin);
    }

    @Test
    public void paddingHandlesUnresolvedThemeAttrsMixedRejectionAndRtlPreAttachResolution()
            throws Exception {
        // 1. Mixing relative and physical horizontal padding is rejected strictly in all 4 pairs.
        CompilerTestHarness.assertStrictFailure(
                "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:paddingStart=\"12dp\"\n"
                        + "    android:paddingLeft=\"8dp\" />\n",
                "bad.xml:5:",
                "Cannot mix relative (paddingStart/paddingEnd) and physical"
                        + " (paddingLeft/paddingRight)");
        CompilerTestHarness.assertStrictFailure(
                "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:paddingStart=\"12dp\"\n"
                        + "    android:paddingRight=\"8dp\" />\n",
                "bad.xml:5:",
                "Cannot mix relative (paddingStart/paddingEnd) and physical"
                        + " (paddingLeft/paddingRight)");
        CompilerTestHarness.assertStrictFailure(
                "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:paddingEnd=\"12dp\"\n"
                        + "    android:paddingLeft=\"8dp\" />\n",
                "bad.xml:5:",
                "Cannot mix relative (paddingStart/paddingEnd) and physical"
                        + " (paddingLeft/paddingRight)");
        CompilerTestHarness.assertStrictFailure(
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
                CompilerTestHarness.compileGeneratedJavaWithXlintWerror(
                        tempFolder,
                        "mobi.parchment.sample.generated",
                        "PaddingHardeningFactory",
                        generated);

        try (URLClassLoader loader = CompilerTestHarness.openStubClassLoader(outRoot)) {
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
}
