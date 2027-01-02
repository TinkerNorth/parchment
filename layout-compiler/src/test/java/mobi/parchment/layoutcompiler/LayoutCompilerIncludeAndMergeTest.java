// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * Tests static {@code <include>} and {@code <merge>} expansion, override merging, cycle/depth
 * enforcement, and structural validation in {@link IncludeExpander}.
 */
public final class LayoutCompilerIncludeAndMergeTest {
    @Rule public final TemporaryFolder tempFolder = new TemporaryFolder();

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
                        + "    xmlns:tools=\"http://schemas.android.com/tools\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\"\n"
                        + "    android:orientation=\"vertical\">\n"
                        + "    <include\n"
                        + "        layout=\"@layout/styled_item\"\n"
                        + "        android:id=\"@+id/title\"\n"
                        + "        android:visibility=\"gone\"\n"
                        + "        tools:visibility=\"visible\" />\n"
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

        CompilerTestHarness.compileGeneratedJavaWithXlintWerror(
                tempFolder, "mobi.parchment.sample.generated", "IncludeDemoFactory", generated);
    }

    @Test
    public void rejectsInvalidIncludeReferencesOverridesCyclesDepthAndXxe() {
        // Java keywords cannot be valid Android layout names (including in <include>)
        assertThat(Identifiers.isValidLayoutName("class")).isFalse();
        assertThat(Identifiers.isValidLayoutName("default")).isFalse();
        assertThat(Identifiers.isValidLayoutName("null")).isFalse();
        assertThat(Identifiers.isValidLayoutName("true")).isFalse();
        assertThatThrownBy(() -> Identifiers.requireValidLayoutName("class"))
                .isInstanceOf(IllegalArgumentException.class);
        CompilerTestHarness.assertStrictFailure(
                "<FrameLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\">\n"
                        + "    <include layout=\"@layout/default\" />\n"
                        + "</FrameLayout>\n",
                "bad.xml:4:",
                "Unsupported value '@layout/default' for layout.");

        final Map<String, String> singleView =
                Map.of(
                        "leaf",
                        "<View xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                                + "    android:layout_width=\"10dp\"\n"
                                + "    android:layout_height=\"10dp\" />\n",
                        "two_merge",
                        "<merge xmlns:android=\"http://schemas.android.com/apk/res/android\">\n"
                                + "    <View android:layout_width=\"1dp\""
                                + " android:layout_height=\"1dp\" />\n"
                                + "    <View android:layout_width=\"1dp\""
                                + " android:layout_height=\"1dp\" />\n"
                                + "</merge>\n");

        // Partial layout_* on <include> (missing layout_height)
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
        CompilerTestHarness.assertStrictFailure(
                "<FrameLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\">\n"
                        + "    <include layout=\"@android:layout/simple_list_item_1\" />\n"
                        + "</FrameLayout>\n",
                "bad.xml:4:",
                "Unsupported framework layout reference");

        CompilerTestHarness.assertStrictFailure(
                "<FrameLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\">\n"
                        + "    <include layout=\"@layout/../evil\" />\n"
                        + "</FrameLayout>\n",
                "bad.xml:4:",
                "Unsupported value '@layout/../evil' for layout");

        CompilerTestHarness.assertStrictFailure(
                "<FrameLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\">\n"
                        + "    <include layout=\"@layout/leaf\""
                        + " android:theme=\"@style/SuiteBody\" />\n"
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
                            : "    <View android:layout_width=\"1dp\""
                                    + " android:layout_height=\"1dp\" />\n";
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
                                + "<View"
                                + " xmlns:android=\"http://schemas.android.com/apk/res/android\""
                                + " android:layout_width=\"1dp\""
                                + " android:layout_height=\"1dp\" />\n");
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
    public void rejectsMalformedIncludeAndMergeStructureAndUnresolvedTargets() {
        // <include> must not contain children.
        CompilerTestHarness.assertStrictFailure(
                "<FrameLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\">\n"
                        + "    <include layout=\"@layout/leaf\">\n"
                        + "        <View android:layout_width=\"1dp\""
                        + " android:layout_height=\"1dp\" />\n"
                        + "    </include>\n"
                        + "</FrameLayout>\n",
                "bad.xml:4:",
                "Element <include> must not contain child elements.");

        // <include> missing layout attribute.
        CompilerTestHarness.assertStrictFailure(
                "<FrameLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\">\n"
                        + "    <include android:id=\"@+id/title\" />\n"
                        + "</FrameLayout>\n",
                "bad.xml:4:",
                "missing required layout=\"@layout/...\" attribute");

        // Unsupported attribute on <include>.
        CompilerTestHarness.assertStrictFailure(
                "<FrameLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\">\n"
                        + "    <include layout=\"@layout/leaf\" android:padding=\"8dp\" />\n"
                        + "</FrameLayout>\n",
                "bad.xml:4:",
                "Unsupported attribute 'android:padding' on <include>");

        // Missing resolver vs missing target layout.
        CompilerTestHarness.assertStrictFailure(
                "<FrameLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                        + "    android:layout_width=\"match_parent\"\n"
                        + "    android:layout_height=\"wrap_content\">\n"
                        + "    <include layout=\"@layout/missing_part\" />\n"
                        + "</FrameLayout>\n",
                "bad.xml:4:",
                "no include resolver configured");

        final Map<String, String> edgeLayouts =
                Map.of(
                        "bad_merge",
                        "<merge xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                                + "    android:padding=\"4dp\">\n"
                                + "    <View android:layout_width=\"1dp\""
                                + " android:layout_height=\"1dp\" />\n"
                                + "</merge>\n",
                        "root_include",
                        "<include xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                                + "    layout=\"@layout/bad_merge\" />\n");

        assertThatThrownBy(() ->
                        LayoutCompiler.compileXml(
                                "<FrameLayout"
                                    + " xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                                    + "    android:layout_width=\"match_parent\"\n"
                                    + "    android:layout_height=\"wrap_content\">\n"
                                    + "    <include layout=\"@layout/not_found\" />\n"
                                    + "</FrameLayout>\n",
                                "outer",
                                "com.example.gen",
                                "OuterFactory",
                                "com.example",
                                false,
                                edgeLayouts::get))
                .isInstanceOf(LayoutCompilationException.class)
                .hasMessageContaining("was not found");

        assertThatThrownBy(() ->
                        LayoutCompiler.compileXml(
                                "<FrameLayout"
                                    + " xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                                    + "    android:layout_width=\"match_parent\"\n"
                                    + "    android:layout_height=\"wrap_content\">\n"
                                    + "    <include layout=\"@layout/bad_merge\" />\n"
                                    + "</FrameLayout>\n",
                                "outer",
                                "com.example.gen",
                                "OuterFactory",
                                "com.example",
                                false,
                                edgeLayouts::get))
                .isInstanceOf(LayoutCompilationException.class)
                .hasMessageContaining("bad_merge.xml:2:")
                .hasMessageContaining("Unsupported attribute 'android:padding' on <merge>");

        assertThatThrownBy(() ->
                        LayoutCompiler.compileXml(
                                "<FrameLayout"
                                    + " xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                                    + "    android:layout_width=\"match_parent\"\n"
                                    + "    android:layout_height=\"wrap_content\">\n"
                                    + "    <include layout=\"@layout/root_include\" />\n"
                                    + "</FrameLayout>\n",
                                "outer",
                                "com.example.gen",
                                "OuterFactory",
                                "com.example",
                                false,
                                edgeLayouts::get))
                .isInstanceOf(LayoutCompilationException.class)
                .hasMessageContaining("root_include.xml:2:")
                .hasMessageContaining(
                        "Unsupported layout element <include> at root of included layout"
                                + " 'root_include'");
    }
}
