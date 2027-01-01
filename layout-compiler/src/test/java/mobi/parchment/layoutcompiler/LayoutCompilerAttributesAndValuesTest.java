// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URLClassLoader;
import java.nio.file.Path;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * Tests container and view attribute emission, runtime {@code ?attr/...} theme resolution, and
 * AAPT2 Unicode escape handling in string literals.
 */
public final class LayoutCompilerAttributesAndValuesTest {
    @Rule public final TemporaryFolder tempFolder = new TemporaryFolder();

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
                        "v6.setElevation(context.getResources().getDimension("
                                + "R.dimen.suite_space_sm));")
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

        CompilerTestHarness.compileGeneratedJavaWithXlintWerror(
                tempFolder, "mobi.parchment.sample.generated", "KitchenSinkFactory", generated);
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

        CompilerTestHarness.compileGeneratedJavaWithXlintWerror(
                tempFolder, "mobi.parchment.sample.generated", "ThemeAndAttrsFactory", generated);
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
                CompilerTestHarness.compileGeneratedJavaWithXlintWerror(
                        tempFolder,
                        "mobi.parchment.sample.generated",
                        "UnicodeEscapesFactory",
                        generated);

        try (URLClassLoader loader = CompilerTestHarness.openStubClassLoader(outRoot)) {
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
}
