// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.lang.reflect.Method;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * Tests built-in widget emission ({@code ScrollView}, {@code HorizontalScrollView}, {@code Button},
 * {@code CheckBox}, {@code RadioButton}, {@code EditText}, {@code ProgressBar}, {@code
 * ImageButton}) and {@code defStyleAttr} fallback context identity and font preservation.
 */
public final class LayoutCompilerWidgetsAndDefStyleTest {
    @Rule public final TemporaryFolder tempFolder = new TemporaryFolder();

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

        CompilerTestHarness.compileGeneratedJavaWithXlintWerror(
                tempFolder, "mobi.parchment.sample.generated", "AllNewViewsFactory", generated);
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
                CompilerTestHarness.compileGeneratedJavaWithXlintWerror(
                        tempFolder,
                        "mobi.parchment.sample.generated",
                        "StyledContextIdentityFactory",
                        generated);

        try (URLClassLoader loader = CompilerTestHarness.openStubClassLoader(outRoot)) {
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
            CompilerTestHarness.collectStubViews(root, viewGroupClass, allViews);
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
                CompilerTestHarness.compileGeneratedJavaWithXlintWerror(
                        tempFolder,
                        "mobi.parchment.sample.generated",
                        "StyledFontResourceFactory",
                        generated);

        try (URLClassLoader loader = CompilerTestHarness.openStubClassLoader(outRoot)) {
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
}
