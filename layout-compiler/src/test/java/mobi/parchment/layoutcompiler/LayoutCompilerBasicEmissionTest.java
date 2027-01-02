// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Path;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * Tests deterministic code generation, sample layout compilation, import minimalism, identifier
 * validation, and {@code LayoutInflater} fallback mode.
 */
public final class LayoutCompilerBasicEmissionTest {
    @Rule public final TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    public void compilesSampleRecyclingCardDeterministicallyAndCleanly() throws IOException {
        final Path recyclingCard =
                CompilerTestHarness.sampleLayoutDir().resolve("recycling_card.xml");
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

        CompilerTestHarness.compileGeneratedJavaWithXlintWerror(
                tempFolder, "mobi.parchment.sample.generated", "RecyclingCardFactory", generated);
    }

    @Test
    public void compilesSampleArchivePrintRowAndPrintSelectionTileCleanly() throws IOException {
        final Path sampleLayoutDir = CompilerTestHarness.sampleLayoutDir();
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
        CompilerTestHarness.compileGeneratedJavaWithXlintWerror(
                tempFolder,
                "mobi.parchment.sample.generated",
                "ArchivePrintRowFactory",
                archiveRowSrc);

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
        CompilerTestHarness.compileGeneratedJavaWithXlintWerror(
                tempFolder,
                "mobi.parchment.sample.generated",
                "PrintSelectionTileFactory",
                selectionTileSrc);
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

        CompilerTestHarness.compileGeneratedJavaWithXlintWerror(
                tempFolder, "mobi.parchment.sample.generated", "SafeCardFactory", safe);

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
        CompilerTestHarness.compileGeneratedJavaWithXlintWerror(
                tempFolder, "mobi.parchment.sample.generated", "PlainViewFactory", plain);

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
        CompilerTestHarness.compileGeneratedJavaWithXlintWerror(
                tempFolder, "mobi.parchment.sample.generated", "StyledTextFactory", styledText);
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

        CompilerTestHarness.compileGeneratedJavaWithXlintWerror(
                tempFolder, "mobi.parchment.sample.generated", "ComplexRowFactory", fallbackSource);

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
}
